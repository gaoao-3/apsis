import fs from "node:fs";
import path from "node:path";
import {
  isNativeFsWatchAvailable,
  nativeFsWatchOpen,
  type NativeFsWatchEvent,
  type NativeFsWatchHandle,
} from "../native/nativeBridge.ts";
import type { DaemonEventBus } from "../pi/runtime.ts";

export interface WorkspaceWatchThreadLookup {
  getThreadSummary(threadId: string): { readonly cwd: string; readonly worktreePath: string | null } | null;
}

export interface WorkspaceChangedPayload {
  readonly threadId: string;
  readonly cwd: string;
  readonly paths: readonly string[];
  readonly gitChanged: boolean;
  readonly overflow: boolean;
  readonly at: string;
}

export interface WorkspaceWatchServiceOptions {
  readonly db: WorkspaceWatchThreadLookup;
  readonly eventBus: Pick<DaemonEventBus, "broadcastThread">;
  /** Debounce interval forwarded to Rust notify watcher (default 260ms). */
  readonly debounceMs?: number;
  /** Grace window before closing an OS watcher after the last subscriber detaches (default 12s). */
  readonly idleGraceMs?: number;
  /** Max relative paths per event batch (default 48). */
  readonly maxPathsPerEvent?: number;
}

interface ActiveRootWatch {
  readonly canonicalRoot: string;
  readonly threadIds: Set<string>;
  handle: NativeFsWatchHandle | null;
  idleTimer: ReturnType<typeof setTimeout> | null;
}

function resolveCanonicalDir(rawPath: string | null | undefined): string | null {
  const trimmed = rawPath?.trim();
  if (!trimmed) return null;
  try {
    const resolved = fs.realpathSync(trimmed);
    const stat = fs.statSync(resolved);
    return stat.isDirectory() ? resolved : null;
  } catch {
    return null;
  }
}

/**
 * Reference-counted native workspace file watcher powered by Rust Stage 5 `notify`.
 *
 * - Shares a single OS watcher across all threads / clients viewing the same workspace directory.
 * - Retains/releases watchers automatically when clients subscribe/unsubscribe to threads over WS or SSE.
 * - Emits debounced `workspace.changed` events (`paths`, `gitChanged`, `overflow`) so Web & Android
 *   file trees and Git panels stay live without polling.
 * - Degrades cleanly to a no-op when `APSIS_DISABLE_NATIVE=1` or the native addon is absent.
 */
export class WorkspaceWatchService {
  private readonly db: WorkspaceWatchThreadLookup;
  private readonly eventBus: Pick<DaemonEventBus, "broadcastThread">;
  private readonly debounceMs: number;
  private readonly idleGraceMs: number;
  private readonly maxPathsPerEvent: number;

  private readonly threadRefCounts = new Map<string, number>();
  private readonly threadToRoot = new Map<string, string>();
  private readonly rootWatches = new Map<string, ActiveRootWatch>();
  private disposed = false;

  constructor(opts: WorkspaceWatchServiceOptions) {
    this.db = opts.db;
    this.eventBus = opts.eventBus;
    this.debounceMs = Math.max(50, Math.min(5_000, Math.round(opts.debounceMs ?? 260)));
    this.idleGraceMs = Math.max(0, Math.round(opts.idleGraceMs ?? 12_000));
    this.maxPathsPerEvent = Math.max(8, Math.min(256, Math.round(opts.maxPathsPerEvent ?? 48)));
  }

  retainThread(threadId: string): boolean {
    if (this.disposed || !threadId) return false;
    const prevRefs = this.threadRefCounts.get(threadId) ?? 0;
    if (prevRefs > 0) {
      this.threadRefCounts.set(threadId, prevRefs + 1);
      return true;
    }

    if (!isNativeFsWatchAvailable()) return false;

    const thread = this.db.getThreadSummary(threadId);
    if (!thread) return false;
    const canonicalRoot = resolveCanonicalDir(thread.worktreePath || thread.cwd);
    if (!canonicalRoot) return false;

    this.threadRefCounts.set(threadId, 1);
    this.threadToRoot.set(threadId, canonicalRoot);

    let entry = this.rootWatches.get(canonicalRoot);
    if (entry) {
      if (entry.idleTimer) {
        clearTimeout(entry.idleTimer);
        entry.idleTimer = null;
      }
      entry.threadIds.add(threadId);
      return true;
    }

    entry = {
      canonicalRoot,
      threadIds: new Set([threadId]),
      handle: null,
      idleTimer: null,
    };
    this.rootWatches.set(canonicalRoot, entry);

    try {
      const handle = nativeFsWatchOpen(
        {
          root: canonicalRoot,
          debounceMs: this.debounceMs,
          maxPathsPerEvent: this.maxPathsPerEvent,
        },
        (ev) => this.handleNativeEvent(canonicalRoot, ev),
      );
      if (!handle) {
        this.rootWatches.delete(canonicalRoot);
        this.threadRefCounts.delete(threadId);
        this.threadToRoot.delete(threadId);
        return false;
      }
      entry.handle = handle;
      return true;
    } catch {
      this.rootWatches.delete(canonicalRoot);
      this.threadRefCounts.delete(threadId);
      this.threadToRoot.delete(threadId);
      return false;
    }
  }

  releaseThread(threadId: string): void {
    if (!threadId) return;
    const prevRefs = this.threadRefCounts.get(threadId) ?? 0;
    if (prevRefs <= 0) return;
    if (prevRefs > 1) {
      this.threadRefCounts.set(threadId, prevRefs - 1);
      return;
    }

    this.threadRefCounts.delete(threadId);
    const root = this.threadToRoot.get(threadId);
    this.threadToRoot.delete(threadId);
    if (!root) return;

    const entry = this.rootWatches.get(root);
    if (!entry) return;
    entry.threadIds.delete(threadId);

    if (entry.threadIds.size === 0) {
      if (entry.idleTimer) {
        clearTimeout(entry.idleTimer);
        entry.idleTimer = null;
      }
      if (this.idleGraceMs === 0) {
        this.closeRootWatch(root);
      } else {
        entry.idleTimer = setTimeout(() => {
          entry.idleTimer = null;
          const cur = this.rootWatches.get(root);
          if (cur && cur.threadIds.size === 0) {
            this.closeRootWatch(root);
          }
        }, this.idleGraceMs);
        entry.idleTimer.unref?.();
      }
    }
  }

  activeWatchCount(): number {
    return this.rootWatches.size;
  }

  watchedRoots(): string[] {
    return Array.from(this.rootWatches.keys()).sort();
  }

  disposeAll(): number {
    this.disposed = true;
    const roots = Array.from(this.rootWatches.keys());
    let closed = 0;
    for (const root of roots) {
      if (this.closeRootWatch(root)) closed += 1;
    }
    this.threadRefCounts.clear();
    this.threadToRoot.clear();
    return closed;
  }

  private closeRootWatch(canonicalRoot: string): boolean {
    const entry = this.rootWatches.get(canonicalRoot);
    if (!entry) return false;
    this.rootWatches.delete(canonicalRoot);
    if (entry.idleTimer) {
      clearTimeout(entry.idleTimer);
      entry.idleTimer = null;
    }
    if (entry.handle) {
      const h = entry.handle;
      entry.handle = null;
      try {
        h.close();
      } catch {
        // ignore
      }
    }
    return true;
  }

  private handleNativeEvent(canonicalRoot: string, ev: NativeFsWatchEvent): void {
    if (this.disposed) return;
    const entry = this.rootWatches.get(canonicalRoot);
    if (!entry || entry.threadIds.size === 0) return;

    const at = new Date().toISOString();
    const cwd = path.resolve(ev.root || canonicalRoot);
    for (const tid of entry.threadIds) {
      const payload: WorkspaceChangedPayload = {
        threadId: tid,
        cwd,
        paths: ev.changedPaths,
        gitChanged: ev.gitChanged,
        overflow: ev.overflow,
        at,
      };
      this.eventBus.broadcastThread(tid, {
        type: "workspace.changed",
        payload,
      });
    }
  }
}
