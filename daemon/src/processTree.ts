import { spawn } from "node:child_process";
import fs from "node:fs";

export interface ProcessTreeStats {
  readonly rootPid: number;
  readonly alive: boolean;
  readonly descendantPids: readonly number[];
  /** 含根进程在内的存活进程总数（根已退出时为 0）。 */
  readonly processCount: number;
  /** 根进程 + 全部子孙进程的常驻内存总和（字节）。 */
  readonly totalRssBytes: number;
}

export interface TerminateProcessTreeOptions {
  /** 进程启动时是否使用了 `detached: true`（拥有独立 POSIX 进程组 pgid === pid）。 */
  readonly detached?: boolean;
  /** 发送 SIGTERM 后等待优雅退出的宽限毫秒数，超时仍存活则升级 SIGKILL。 */
  readonly graceMs?: number;
  /**
   * 当根进程已经由 libuv `exit`/`close` 回调回收时置为 true：
   * 仅清扫 POSIX 进程组 `-rootPid`（若 detached），不再对已回收的 `rootPid` 扫描或发信号，避免 PID 复用误杀。
   */
  readonly skipRootSignaling?: boolean;
  /** 仅测试用：覆盖目标平台判断（默认 `process.platform`）。 */
  readonly platform?: NodeJS.Platform;
  /** 仅测试用：自定义 Windows `taskkill /PID <pid> /T [/F]` 执行器。 */
  readonly taskkillFn?: (pid: number, force: boolean) => void;
  /** 仅测试用：自定义信号发送器。 */
  readonly killFn?: (pid: number, signal: NodeJS.Signals | 0) => void;
  /** 仅测试用：自定义后代扫描器。 */
  readonly listDescendantsFn?: (rootPid: number) => readonly number[];
}

export interface TerminateProcessTreeResult {
  /** 首轮已发送 SIGTERM 的目标 PID（含子孙，去重）。 */
  readonly signaledPids: readonly number[];
  /** 若进程提前确认已退出，可取消 SIGKILL 兜底定时器。 */
  readonly cancelEscalation: () => void;
}

const LINUX_PAGE_SIZE_BYTES = 4096;

function defaultKill(pid: number, signal: NodeJS.Signals | 0): void {
  process.kill(pid, signal);
}

function isSafeTargetPid(pid: number): boolean {
  return Number.isInteger(pid) && pid > 1 && pid !== process.pid;
}

function isDeadProcState(state: string | null): boolean {
  return state === "Z" || state === "X" || state === "x";
}

function splitProcStatTail(statContent: string): string[] | null {
  const closeParen = statContent.lastIndexOf(")");
  if (closeParen < 0) return null;
  const tail = statContent.slice(closeParen + 1).trim();
  if (!tail) return null;
  return tail.split(/\s+/);
}

/**
 * 解析 Linux `/proc/<pid>/stat` 中的进程状态字母（如 `R`/`S`/`Z`/`X`）。
 * 注意 comm 字段被 `(...)` 包裹且内部可能包含空格甚至右括号，必须从最后一个 `)` 开始切片。
 */
export function parseProcStatState(statContent: string): string | null {
  const fields = splitProcStatTail(statContent);
  return fields?.[0] || null;
}

export function parseProcStatPpid(statContent: string): number | null {
  const fields = splitProcStatTail(statContent);
  if (!fields) return null;
  // tail 格式：<state(0)> <ppid(1)> <pgrp(2)> ...
  const ppid = Number(fields[1]);
  return Number.isInteger(ppid) && ppid >= 0 ? ppid : null;
}

export function parseProcStatPgrp(statContent: string): number | null {
  const fields = splitProcStatTail(statContent);
  if (!fields) return null;
  const pgrp = Number(fields[2]);
  return Number.isInteger(pgrp) && pgrp > 0 ? pgrp : null;
}

/**
 * 解析 Linux `/proc/<pid>/stat` 第 22 字段 `starttime`（tail 索引 19），用于防止 PID 复用误杀。
 */
export function parseProcStatStartTime(statContent: string): string | null {
  const fields = splitProcStatTail(statContent);
  return fields?.[19] || null;
}

function readProcStat(pid: number): string | null {
  if (process.platform !== "linux" || !Number.isInteger(pid) || pid <= 1) return null;
  try {
    return fs.readFileSync(`/proc/${pid}/stat`, "utf8");
  } catch {
    return null;
  }
}

function readProcStartTime(pid: number): string | null {
  const stat = readProcStat(pid);
  return stat ? parseProcStatStartTime(stat) : null;
}

/**
 * 解析 Linux `/proc/<pid>/statm` 的第 2 列（resident pages）并换算为字节。
 */
export function parseProcStatmRssBytes(
  statmContent: string,
  pageSizeBytes = LINUX_PAGE_SIZE_BYTES,
): number {
  const parts = statmContent.trim().split(/\s+/);
  const residentPages = Number(parts[1]);
  if (!Number.isFinite(residentPages) || residentPages <= 0) return 0;
  return residentPages * pageSizeBytes;
}

/**
 * 解析 Linux `/proc/<pid>/status` 的 `VmRSS: <N> kB` 行（与内核页大小无关，兼容 16KB/64KB ARM64）。
 */
export function parseProcStatusVmRssBytes(statusContent: string): number | null {
  const match = /^VmRSS:\s*(\d+)\s*kB$/m.exec(statusContent);
  if (!match) return null;
  const kb = Number(match[1]);
  return Number.isFinite(kb) && kb >= 0 ? kb * 1024 : null;
}

/**
 * 在 Linux 上通过 `/proc` 极速扫描 `rootPid` 的全部存活子孙 PID（过滤 `Z`/`X` 僵尸态，无需 fork `ps`）。
 * 返回顺序为后序（最深层子孙在前），便于自底向上安全回收，防止父进程先退出导致孤儿化。
 */
export function listDescendantPids(rootPid: number): number[] {
  if (!Number.isInteger(rootPid) || rootPid <= 1) return [];
  if (process.platform !== "linux") return [];

  let entries: string[];
  try {
    entries = fs.readdirSync("/proc");
  } catch {
    return [];
  }

  const childrenByParent = new Map<number, number[]>();
  const deadPids = new Set<number>();
  for (const name of entries) {
    if (!/^\d+$/.test(name)) continue;
    const pid = Number(name);
    if (!Number.isInteger(pid) || pid <= 1) continue;
    let stat: string;
    try {
      stat = fs.readFileSync(`/proc/${pid}/stat`, "utf8");
    } catch {
      continue;
    }
    if (isDeadProcState(parseProcStatState(stat))) {
      deadPids.add(pid);
    }
    const ppid = parseProcStatPpid(stat);
    if (ppid === null) continue;
    let list = childrenByParent.get(ppid);
    if (!list) {
      list = [];
      childrenByParent.set(ppid, list);
    }
    list.push(pid);
  }

  const result: number[] = [];
  const visited = new Set<number>([rootPid]);
  const walk = (parentPid: number): void => {
    const children = childrenByParent.get(parentPid);
    if (!children) return;
    for (const childPid of children) {
      if (visited.has(childPid)) continue;
      visited.add(childPid);
      walk(childPid);
      if (!deadPids.has(childPid)) {
        result.push(childPid);
      }
    }
  };
  walk(rootPid);
  return result;
}

export function isProcessAlive(
  pid: number,
  killFn: (pid: number, signal: NodeJS.Signals | 0) => void = defaultKill,
): boolean {
  if (!Number.isInteger(pid) || pid <= 1) return false;
  let permDenied = false;
  try {
    killFn(pid, 0);
  } catch (err) {
    // EPERM 说明进程存在但无权发信号；ESRCH 说明已退出
    const code = (err as NodeJS.ErrnoException | undefined)?.code;
    if (code !== "EPERM") return false;
    permDenied = true;
  }
  // Linux 下已退出但尚未被 waitpid 回收的僵尸进程（state=Z/X）对 kill(pid, 0) 仍返回成功，需视为已结束
  if (killFn === defaultKill && process.platform === "linux") {
    try {
      const state = parseProcStatState(fs.readFileSync(`/proc/${pid}/stat`, "utf8"));
      if (isDeadProcState(state)) return false;
    } catch {
      // hidepid=2 环境下对 EPERM 进程不可读 /proc/<pid>/stat，仍视为存活
      return permDenied;
    }
  }
  return true;
}

export function readProcessRssBytes(pid: number): number {
  if (process.platform !== "linux" || !Number.isInteger(pid) || pid <= 1) return 0;
  try {
    const vmRss = parseProcStatusVmRssBytes(fs.readFileSync(`/proc/${pid}/status`, "utf8"));
    if (vmRss !== null) return vmRss;
  } catch {
    /* fallback to statm */
  }
  try {
    return parseProcStatmRssBytes(fs.readFileSync(`/proc/${pid}/statm`, "utf8"));
  } catch {
    return 0;
  }
}

/**
 * 统计以 `rootPid` 为根的整棵进程树（含子代理、MCP 子进程、工具子 shell）的存活数与 RSS 内存。
 */
export function inspectProcessTree(rootPid: number): ProcessTreeStats {
  const alive = isProcessAlive(rootPid);
  if (!alive) {
    return {
      rootPid,
      alive: false,
      descendantPids: [],
      processCount: 0,
      totalRssBytes: 0,
    };
  }
  const descendantPids = listDescendantPids(rootPid);
  let totalRssBytes = readProcessRssBytes(rootPid);
  for (const childPid of descendantPids) {
    totalRssBytes += readProcessRssBytes(childPid);
  }
  return {
    rootPid,
    alive: true,
    descendantPids,
    processCount: 1 + descendantPids.length,
    totalRssBytes,
  };
}

function trySignal(
  killFn: (pid: number, signal: NodeJS.Signals | 0) => void,
  targetPid: number,
  signal: NodeJS.Signals,
): boolean {
  try {
    killFn(targetPid, signal);
    return true;
  } catch {
    return false;
  }
}

/**
 * 安全回收整棵代理/子代理进程树：
 * 1. 先快照当前全部子孙 PID 及其 `starttime`（防止根退出孤儿化，也防止宽限期内 PID 复用误杀）；
 * 2. 对 POSIX 进程组（`-pid`）及自行脱离进程组（`setsid`）的子孙发送 `SIGTERM`（不向同组重复发两次 SIGTERM）；
 * 3. 在 `graceMs` 后核对 `starttime` 并对残留进程统一升级 `SIGKILL`（定时器 `.unref()`，绝不阻塞 daemon 退出）。
 */
export function terminateProcessTree(
  rootPid: number | undefined,
  options: TerminateProcessTreeOptions = {},
): TerminateProcessTreeResult {
  if (!rootPid || !isSafeTargetPid(rootPid)) {
    return { signaledPids: [], cancelEscalation: () => {} };
  }

  const platform = options.platform ?? process.platform;
  const detached = options.detached ?? platform !== "win32";
  const rawGrace = options.graceMs ?? 1500;
  const graceMs = Number.isFinite(rawGrace) ? Math.max(0, rawGrace) : 1500;
  const skipRootSignaling = options.skipRootSignaling === true;
  const killFn = options.killFn ?? defaultKill;
  const listFn = options.listDescendantsFn ?? listDescendantPids;
  const useRealProcIdentity = killFn === defaultKill && platform === "linux";

  const signaled = new Set<number>();

  // 根进程已由 libuv 回收时，仅安全清扫 detached 进程组 `-rootPid`，绝不按已回收的 PID 重新扫树或发信号
  if (skipRootSignaling) {
    if (!detached || platform === "win32") {
      return { signaledPids: [], cancelEscalation: () => {} };
    }
    const groupHit = trySignal(killFn, -rootPid, "SIGTERM");
    if (!groupHit) {
      return { signaledPids: [], cancelEscalation: () => {} };
    }
    signaled.add(rootPid);
    let escalationTimer: NodeJS.Timeout | null = null;
    const escalateGroup = (): void => {
      escalationTimer = null;
      trySignal(killFn, -rootPid, "SIGKILL");
    };
    if (graceMs === 0) {
      escalateGroup();
    } else {
      escalationTimer = setTimeout(escalateGroup, graceMs);
      escalationTimer.unref();
    }
    return {
      signaledPids: [...signaled],
      cancelEscalation: () => {
        if (escalationTimer) {
          clearTimeout(escalationTimer);
          escalationTimer = null;
        }
      },
    };
  }

  // Windows 下 process.kill(pid, "SIGTERM") 会立刻强杀根进程并打断父子关系，导致 taskkill /T 漏杀子孙。
  // 因此在 Windows 上直接走 taskkill /PID <pid> /T（无窗口进程返回非 0 或宽限期到期后自动升级 /F）。
  if (platform === "win32" && (options.taskkillFn !== undefined || killFn === defaultKill)) {
    const runTaskkill = (pid: number, force: boolean, onGracefulFailed?: () => void): void => {
      if (options.taskkillFn) {
        options.taskkillFn(pid, force);
        return;
      }
      const args = force ? ["/PID", String(pid), "/T", "/F"] : ["/PID", String(pid), "/T"];
      try {
        const child = spawn("taskkill", args, { stdio: "ignore", windowsHide: true });
        child.on("error", () => {
          trySignal(killFn, pid, force ? "SIGKILL" : "SIGTERM");
        });
        if (!force && onGracefulFailed) {
          child.on("exit", (code) => {
            if (code !== 0) onGracefulFailed();
          });
        }
        child.unref();
      } catch {
        trySignal(killFn, pid, force ? "SIGKILL" : "SIGTERM");
      }
    };

    if (graceMs === 0) {
      runTaskkill(rootPid, true);
      signaled.add(rootPid);
      return { signaledPids: [...signaled], cancelEscalation: () => {} };
    }

    let forced = false;
    let escalationTimer: NodeJS.Timeout | null = null;
    const escalateWin = (): void => {
      if (escalationTimer) {
        clearTimeout(escalationTimer);
        escalationTimer = null;
      }
      if (forced) return;
      forced = true;
      if (isProcessAlive(rootPid, killFn)) {
        runTaskkill(rootPid, true);
      }
    };
    runTaskkill(rootPid, false, escalateWin);
    signaled.add(rootPid);
    escalationTimer = setTimeout(escalateWin, graceMs);
    escalationTimer.unref();
    return {
      signaledPids: [...signaled],
      cancelEscalation: () => {
        if (escalationTimer) {
          clearTimeout(escalationTimer);
          escalationTimer = null;
        }
      },
    };
  }

  const rootStartTime = useRealProcIdentity ? readProcStartTime(rootPid) : null;
  const descendants = [...new Set(listFn(rootPid))].filter(
    (p) => isSafeTargetPid(p) && p !== rootPid,
  );
  const startTimes = new Map<number, string | null>();
  if (useRealProcIdentity) {
    for (const childPid of descendants) {
      startTimes.set(childPid, readProcStartTime(childPid));
    }
  }

  // 1. 先向整组发 SIGTERM（覆盖同进程组内所有子代理 / 子 shell / MCP 子进程）
  let groupSignaled = false;
  if (detached && platform !== "win32") {
    groupSignaled = trySignal(killFn, -rootPid, "SIGTERM");
    if (groupSignaled) {
      signaled.add(rootPid);
    }
  }

  // 2. 向子孙发 SIGTERM：若已对进程组发过信号且在真实 Linux 上确认其仍在同一进程组，则避免重复发送第二次 SIGTERM
  for (const childPid of descendants) {
    if (groupSignaled && useRealProcIdentity) {
      const stat = readProcStat(childPid);
      if (stat && parseProcStatPgrp(stat) === rootPid) {
        signaled.add(childPid);
        continue;
      }
    }
    if (trySignal(killFn, childPid, "SIGTERM")) {
      signaled.add(childPid);
    }
  }

  // 3. 若未走进程组（非 detached / Windows / -rootPid 失败），直接向根进程发 SIGTERM
  if (!groupSignaled) {
    if (trySignal(killFn, rootPid, "SIGTERM")) {
      signaled.add(rootPid);
    }
  }

  const matchesIdentity = (pid: number, expectedStartTime: string | null | undefined): boolean => {
    if (!useRealProcIdentity || !expectedStartTime) return true;
    return readProcStartTime(pid) === expectedStartTime;
  };

  let escalationTimer: NodeJS.Timeout | null = null;
  const escalate = (): void => {
    escalationTimer = null;
    const rootStillSame =
      isProcessAlive(rootPid, killFn) && matchesIdentity(rootPid, rootStartTime);

    const latestDescendants = new Set<number>(descendants);
    if (rootStillSame) {
      for (const p of listFn(rootPid)) {
        if (isSafeTargetPid(p) && p !== rootPid) {
          latestDescendants.add(p);
        }
      }
    }

    let groupKilled = false;
    if (detached && platform !== "win32") {
      // 仅当根进程仍存活或之前确实在进程组内命中过目标时才升级 -rootPid，降低 PID 复用风险
      if (rootStillSame || groupSignaled) {
        groupKilled = trySignal(killFn, -rootPid, "SIGKILL");
      }
    }
    for (const childPid of latestDescendants) {
      const expected = startTimes.get(childPid);
      if (isProcessAlive(childPid, killFn) && matchesIdentity(childPid, expected)) {
        trySignal(killFn, childPid, "SIGKILL");
      }
    }
    if (rootStillSame && !groupKilled) {
      trySignal(killFn, rootPid, "SIGKILL");
    }
  };

  if (graceMs === 0) {
    escalate();
  } else {
    escalationTimer = setTimeout(escalate, graceMs);
    escalationTimer.unref();
  }

  return {
    signaledPids: [...signaled],
    cancelEscalation: () => {
      if (escalationTimer) {
        clearTimeout(escalationTimer);
        escalationTimer = null;
      }
    },
  };
}
