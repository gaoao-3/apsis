import fs from "node:fs";
import type { DaemonEventBus } from "../pi/runtime.ts";
import type { ThreadSummary, ThreadSwarmSummary } from "../types.ts";
import {
  hydrateThreadSummariesWithSwarm,
  invalidateSwarmSummaryCache,
  locateSwarmDirForConversation,
  readThreadSwarmSummary,
  resolveBrainRoots,
} from "./HubSwarmReader.ts";

export interface SwarmWatchThreadLookup {
  listThreadSummaries(includeArchived?: boolean): ThreadSummary[];
  getThreadSummary(threadId: string): ThreadSummary | null;
}

export interface SwarmUpdatedPayload {
  readonly threadId: string;
  readonly coordinatorConvId: string;
  readonly headSeq: number;
  readonly summary: ThreadSwarmSummary;
  readonly updatedAtMs: number;
}

export interface SwarmWatchServiceOptions {
  readonly db: SwarmWatchThreadLookup;
  readonly eventBus: Pick<DaemonEventBus, "broadcastAll" | "broadcastThread">;
  /** Optional explicit brain roots (primarily for deterministic unit tests). */
  readonly brainRoots?: readonly string[];
  /** Debounce for fs.watch bursts inside `.system_generated/swarm/` (default 250ms). */
  readonly debounceMs?: number;
  /** Interval for checking worker transcript transitions / late swarm dir creation on subscribed threads (default 2000ms). */
  readonly threadPollMs?: number;
  /** Interval for checking non-subscribed active swarms for Sidebar updates (default 4000ms). */
  readonly backgroundPollMs?: number;
  /** Grace window before closing a per-thread watcher after last client detaches (default 10s). */
  readonly idleGraceMs?: number;
  /** Debounce window for global `shell.snapshot` broadcasts triggered by swarm changes (default 600ms). */
  readonly shellDebounceMs?: number;
}

interface ObservedSwarmState {
  readonly summaryFp: string;
  readonly detailFp: string;
  readonly summary: ThreadSwarmSummary | null;
}

interface WatchedThreadEntry {
  readonly threadId: string;
  refCount: number;
  watchedDir: string | null;
  watcher: fs.FSWatcher | null;
  debounceTimer: ReturnType<typeof setTimeout> | null;
  pollTimer: ReturnType<typeof setInterval> | null;
  idleTimer: ReturnType<typeof setTimeout> | null;
}

function buildSummaryFingerprint(summary: ThreadSwarmSummary | null): string {
  if (!summary) return "none";
  return JSON.stringify([
    summary.coordinatorConvId ?? null,
    summary.title,
    summary.active,
    summary.workingCount,
    summary.waitingCount,
    summary.stoppedCount ?? 0,
    summary.stuckCount ?? 0,
    summary.quotaCount ?? 0,
    summary.errorCount,
    summary.totalWorkers,
    summary.stallAlert ?? false,
    summary.quotaAlert ?? false,
    summary.needsYou ?? false,
    summary.closed ?? false,
    summary.attentionCount ?? 0,
    summary.headSeq ?? 0,
    summary.activeWorkers ?? [],
    summary.headline ?? null,
  ]);
}

function buildDetailFingerprint(summary: ThreadSwarmSummary | null): string {
  if (!summary) return "none";
  return `${buildSummaryFingerprint(summary)}|${summary.updatedAtMs ?? 0}`;
}

/**
 * Live Swarm filesystem & status watcher.
 *
 * Keeps Web & Android UIs synchronized in real time when the coordinator sleeps (`IDLE` / `swarm_wait`)
 * while workers continue posting to `board.jsonl`, updating `members.json` / `plan.json`,
 * or changing status in their `transcript.jsonl`:
 *
 * - Per-thread reference-counted `fs.watch` + worker-transcript poll emits thread-scoped `swarm.updated`
 *   events over both WS and SSE (`CompositeEventBus.broadcastThread`).
 * - Lightweight background Sidebar poller emits debounced `shell.snapshot` (and SSE `thread.updated`)
 *   whenever any thread's `ThreadSwarmSummary` changes on disk.
 * - Emits `thread.settled` alerts when a sleeping coordinator's swarm finishes (`closed`/settled)
 *   or hits a new stall/quota/error alert.
 */
export class SwarmWatchService {
  private readonly db: SwarmWatchThreadLookup;
  private readonly eventBus: Pick<DaemonEventBus, "broadcastAll" | "broadcastThread">;
  private readonly brainRoots?: readonly string[];
  private readonly debounceMs: number;
  private readonly threadPollMs: number;
  private readonly backgroundPollMs: number;
  private readonly idleGraceMs: number;
  private readonly shellDebounceMs: number;

  private readonly watchedThreads = new Map<string, WatchedThreadEntry>();
  private readonly lastObserved = new Map<string, ObservedSwarmState>();
  private backgroundTimer: ReturnType<typeof setInterval> | null = null;
  private shellSnapshotTimer: ReturnType<typeof setTimeout> | null = null;
  private disposed = false;

  constructor(opts: SwarmWatchServiceOptions) {
    this.db = opts.db;
    this.eventBus = opts.eventBus;
    this.brainRoots = opts.brainRoots;
    this.debounceMs = Math.max(40, Math.min(5_000, Math.round(opts.debounceMs ?? 250)));
    this.threadPollMs = Math.max(150, Math.min(30_000, Math.round(opts.threadPollMs ?? 2_000)));
    this.backgroundPollMs = Math.max(250, Math.min(60_000, Math.round(opts.backgroundPollMs ?? 4_000)));
    this.idleGraceMs = Math.max(0, Math.round(opts.idleGraceMs ?? 10_000));
    this.shellDebounceMs = Math.max(50, Math.min(5_000, Math.round(opts.shellDebounceMs ?? 600)));
  }

  start(): void {
    if (this.disposed || this.backgroundTimer) return;
    // Seed initial observations silently so startup never triggers spurious settle alerts
    this.seedInitialStates();
    this.backgroundTimer = setInterval(() => {
      this.pollBackgroundThreads();
    }, this.backgroundPollMs);
    this.backgroundTimer.unref?.();
  }

  stop(): void {
    if (this.backgroundTimer) {
      clearInterval(this.backgroundTimer);
      this.backgroundTimer = null;
    }
    if (this.shellSnapshotTimer) {
      clearTimeout(this.shellSnapshotTimer);
      this.shellSnapshotTimer = null;
    }
  }

  retainThread(threadId: string): boolean {
    if (this.disposed || !threadId) return false;
    const existing = this.watchedThreads.get(threadId);
    if (existing) {
      existing.refCount += 1;
      if (existing.idleTimer) {
        clearTimeout(existing.idleTimer);
        existing.idleTimer = null;
      }
      this.ensureDirWatcher(existing);
      return true;
    }

    const thread = this.db.getThreadSummary(threadId);
    if (!thread || thread.engine !== "agy") return false;

    const entry: WatchedThreadEntry = {
      threadId,
      refCount: 1,
      watchedDir: null,
      watcher: null,
      debounceTimer: null,
      pollTimer: null,
      idleTimer: null,
    };
    this.watchedThreads.set(threadId, entry);
    this.ensureDirWatcher(entry);

    // Seed baseline if unseen, or immediately check for fresh changes
    if (!this.lastObserved.has(threadId)) {
      this.observeThread(thread, true);
    } else {
      this.observeThread(thread, false);
    }

    entry.pollTimer = setInterval(() => {
      if (this.disposed) return;
      const cur = this.watchedThreads.get(threadId);
      if (!cur) return;
      this.ensureDirWatcher(cur);
      const t = this.db.getThreadSummary(threadId);
      if (t && t.engine === "agy") {
        const hadSwarm = Boolean(this.lastObserved.get(t.id)?.summary);
        this.observeThread(t, false, { bypassCache: hadSwarm || t.status === "running" });
      }
    }, this.threadPollMs);
    entry.pollTimer.unref?.();
    return true;
  }

  releaseThread(threadId: string): void {
    if (!threadId) return;
    const entry = this.watchedThreads.get(threadId);
    if (!entry) return;
    entry.refCount = Math.max(0, entry.refCount - 1);
    if (entry.refCount > 0) return;

    if (entry.idleTimer) {
      clearTimeout(entry.idleTimer);
      entry.idleTimer = null;
    }
    if (this.idleGraceMs === 0) {
      this.closeWatchedThread(threadId);
    } else {
      entry.idleTimer = setTimeout(() => {
        entry.idleTimer = null;
        const cur = this.watchedThreads.get(threadId);
        if (cur && cur.refCount === 0) {
          this.closeWatchedThread(threadId);
        }
      }, this.idleGraceMs);
      entry.idleTimer.unref?.();
    }
  }

  /** Force an immediate check for a thread (useful for tests or after interactive actions). */
  checkThreadNow(threadId: string): boolean {
    if (this.disposed) return false;
    const thread = this.db.getThreadSummary(threadId);
    if (!thread || thread.engine !== "agy" || !thread.agySessionId) return false;
    return this.observeThread(thread, false, { bypassCache: true });
  }

  activeWatchCount(): number {
    return this.watchedThreads.size;
  }

  disposeAll(): void {
    this.disposed = true;
    this.stop();
    for (const tid of [...this.watchedThreads.keys()]) {
      this.closeWatchedThread(tid);
    }
    this.lastObserved.clear();
  }

  private seedInitialStates(): void {
    let threads: ThreadSummary[];
    try {
      threads = this.db.listThreadSummaries(false);
    } catch {
      return;
    }
    for (const t of threads) {
      if (t.engine !== "agy" || !t.agySessionId) continue;
      this.observeThread(t, true);
    }
  }

  private pollBackgroundThreads(): void {
    if (this.disposed) return;
    let threads: ThreadSummary[];
    try {
      threads = this.db.listThreadSummaries(false);
    } catch {
      return;
    }
    const activeIds = new Set<string>();
    for (const t of threads) {
      activeIds.add(t.id);
      if (t.engine !== "agy" || !t.agySessionId) continue;
      if (this.watchedThreads.has(t.id)) continue; // already monitored on faster per-thread cycle
      const prev = this.lastObserved.get(t.id);
      const shouldBypass = Boolean(prev?.summary && !prev.summary.closed) || t.status === "running";
      this.observeThread(t, !prev, { bypassCache: shouldBypass });
    }
    for (const cachedTid of [...this.lastObserved.keys()]) {
      if (!activeIds.has(cachedTid) && !this.watchedThreads.has(cachedTid)) {
        this.lastObserved.delete(cachedTid);
      }
    }
  }

  private ensureDirWatcher(entry: WatchedThreadEntry): void {
    if (this.disposed) return;
    const thread = this.db.getThreadSummary(entry.threadId);
    const convId = thread?.agySessionId?.trim();
    if (!convId) return;

    const roots = resolveBrainRoots(this.brainRoots);
    if (roots.length === 0) return;
    const located = locateSwarmDirForConversation(convId, roots, { skipWorkerScan: true });
    if (!located) return;
    if (entry.watchedDir === located.swarmDir && entry.watcher) return;

    if (entry.watcher) {
      try {
        entry.watcher.close();
      } catch {
        // ignore
      }
      entry.watcher = null;
      entry.watchedDir = null;
    }

    try {
      const watcher = fs.watch(located.swarmDir, () => {
        this.scheduleWatchedThreadCheck(entry);
      });
      watcher.on("error", () => {
        // Fall back cleanly to poll timer if directory disappears or OS watch fails
        try {
          watcher.close();
        } catch {
          // ignore
        }
        if (entry.watcher === watcher) {
          entry.watcher = null;
          entry.watchedDir = null;
        }
      });
      entry.watcher = watcher;
      entry.watchedDir = located.swarmDir;
    } catch {
      // fs.watch unavailable -> pollTimer handles updates
    }
  }

  private scheduleWatchedThreadCheck(entry: WatchedThreadEntry): void {
    if (this.disposed || entry.debounceTimer) return;
    entry.debounceTimer = setTimeout(() => {
      entry.debounceTimer = null;
      if (this.disposed) return;
      const t = this.db.getThreadSummary(entry.threadId);
      if (t && t.engine === "agy") {
        this.observeThread(t, false, { bypassCache: true });
      }
    }, this.debounceMs);
    entry.debounceTimer.unref?.();
  }

  private closeWatchedThread(threadId: string): void {
    const entry = this.watchedThreads.get(threadId);
    if (!entry) return;
    this.watchedThreads.delete(threadId);
    if (entry.debounceTimer) {
      clearTimeout(entry.debounceTimer);
      entry.debounceTimer = null;
    }
    if (entry.pollTimer) {
      clearInterval(entry.pollTimer);
      entry.pollTimer = null;
    }
    if (entry.idleTimer) {
      clearTimeout(entry.idleTimer);
      entry.idleTimer = null;
    }
    if (entry.watcher) {
      try {
        entry.watcher.close();
      } catch {
        // ignore
      }
      entry.watcher = null;
    }
    entry.watchedDir = null;
  }

  private observeThread(
    thread: ThreadSummary,
    seedOnly: boolean,
    opts: { readonly bypassCache?: boolean } = {},
  ): boolean {
    const convId = thread.agySessionId?.trim();
    if (!convId) return false;

    const summary = readThreadSwarmSummary(convId, {
      ...(this.brainRoots ? { brainRoots: this.brainRoots } : {}),
      bypassCache: opts.bypassCache ?? Boolean(this.brainRoots),
    });
    const summaryFp = buildSummaryFingerprint(summary);
    const detailFp = buildDetailFingerprint(summary);
    const prev = this.lastObserved.get(thread.id);

    this.lastObserved.set(thread.id, { summaryFp, detailFp, summary });
    if (seedOnly || !prev) return false;

    const summaryChanged = prev.summaryFp !== summaryFp;
    const detailChanged = prev.detailFp !== detailFp;
    if (!summaryChanged && !detailChanged) return false;

    invalidateSwarmSummaryCache(convId);
    if (summary?.coordinatorConvId && summary.coordinatorConvId !== convId) {
      invalidateSwarmSummaryCache(summary.coordinatorConvId);
    }

    if (summary) {
      const payload: SwarmUpdatedPayload = {
        threadId: thread.id,
        coordinatorConvId: summary.coordinatorConvId ?? convId,
        headSeq: summary.headSeq ?? 0,
        summary,
        updatedAtMs: Math.trunc(summary.updatedAtMs ?? Date.now()),
      };
      this.eventBus.broadcastThread(thread.id, {
        type: "swarm.updated",
        payload,
      });
    }

    if (summaryChanged) {
      this.scheduleShellSnapshot();
      this.maybeEmitSwarmSettleAlert(thread, prev.summary, summary);
    }

    return true;
  }

  private maybeEmitSwarmSettleAlert(
    thread: ThreadSummary,
    prev: ThreadSwarmSummary | null,
    next: ThreadSwarmSummary | null,
  ): void {
    if (!prev || !next) return;
    // Only synthesize Swarm settle alerts when coordinator itself is not currently streaming a turn
    if (thread.status === "running") return;

    const newQuota = !prev.quotaAlert && Boolean(next.quotaAlert);
    const newStall = !prev.stallAlert && Boolean(next.stallAlert);
    const newError = next.errorCount > prev.errorCount;
    if (newQuota || newStall || newError) {
      const reason = newQuota
        ? "蜂群成员触发额度受限，请检查或切换模型"
        : newStall
          ? "蜂群疑似停滞，请打开看板查看进展"
          : "蜂群成员执行出错，请打开看板排查";
      this.eventBus.broadcastAll({
        type: "thread.settled",
        payload: {
          threadId: thread.id,
          kind: "failed",
          title: next.title || thread.title,
          body: reason,
        },
      });
      return;
    }

    const becameClosed = !prev.closed && Boolean(next.closed);
    const workersAllDone =
      prev.active &&
      !next.active &&
      next.totalWorkers > 0 &&
      next.errorCount === 0 &&
      !next.stallAlert;

    if (becameClosed || workersAllDone) {
      this.eventBus.broadcastAll({
        type: "thread.settled",
        payload: {
          threadId: thread.id,
          kind: "completed",
          title: next.title || thread.title,
          body: next.headline ? `蜂群已完成：${next.headline}` : "蜂群协同任务已完成",
        },
      });
    }
  }

  private scheduleShellSnapshot(): void {
    if (this.disposed || this.shellSnapshotTimer) return;
    this.shellSnapshotTimer = setTimeout(() => {
      this.shellSnapshotTimer = null;
      if (this.disposed) return;
      try {
        const raw = this.db.listThreadSummaries(false);
        const hydrated = hydrateThreadSummariesWithSwarm(raw, {
          ...(this.brainRoots ? { brainRoots: this.brainRoots } : {}),
        });
        this.eventBus.broadcastAll({
          type: "shell.snapshot",
          payload: { threads: hydrated },
        });
      } catch {
        // ignore transient DB read issues
      }
    }, this.shellDebounceMs);
    this.shellSnapshotTimer.unref?.();
  }
}
