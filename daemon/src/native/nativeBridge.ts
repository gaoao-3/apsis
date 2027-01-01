import fs from "node:fs";
import { createRequire } from "node:module";
import path from "node:path";
import { fileURLToPath } from "node:url";

export interface NativeRuntimeInfo {
  readonly version: string;
  readonly platform: string;
  readonly arch: string;
  readonly features: readonly string[];
  readonly addonPath: string;
}

export interface NativeCodeSearchMatch {
  readonly relativePath: string;
  readonly line: number;
  readonly column: number;
  readonly lineText: string;
  readonly matchText: string;
}

export interface NativeGrepOptions {
  readonly caseSensitive?: boolean;
  readonly regex?: boolean;
  readonly limit?: number;
  readonly maxPerFile?: number;
  readonly maxFileBytes?: number;
}

export interface NativeGrepResult {
  readonly matches: readonly NativeCodeSearchMatch[];
  readonly truncated: boolean;
}

export interface NativePtyOpenOptions {
  readonly cwd: string;
  readonly cols?: number;
  readonly rows?: number;
  readonly shell?: string;
}

export interface NativePtyHandle {
  readonly sessionId: string;
  readonly pid: number | null;
  readonly cols: number;
  readonly rows: number;
  readonly shell: string;
  write(data: string): boolean;
  resize(cols: number, rows: number): boolean;
  sendSignal(signal: "SIGINT" | "SIGTERM"): boolean;
  kill(): boolean;
}

export interface NativeListeningPort {
  readonly port: number;
  readonly host: string;
  readonly pid: number | null;
  readonly processName: string;
}

export interface NativePreviewWsOpenOptions {
  readonly port: number;
  readonly selfPort?: number;
  readonly upstreamPathAndQuery: string;
  readonly protocols?: readonly string[];
  readonly cookie?: string | null;
  readonly connectTimeoutMs?: number;
}

export interface NativePreviewWsHandle {
  readonly sessionId: string;
  readonly negotiatedProtocol: string | null;
  sendText(text: string): boolean;
  sendBinary(data: Buffer): boolean;
  close(code?: number, reason?: string): boolean;
}

export interface NativeGitFileChange {
  readonly path: string;
  readonly status: string;
  readonly staged: boolean;
  readonly unstaged: boolean;
  readonly insertions: number;
  readonly deletions: number;
}

export interface NativeGitStatusReport {
  readonly isRepo: boolean;
  readonly repoRoot: string | null;
  readonly branch: string | null;
  readonly isWorktree: boolean;
  readonly ahead: number;
  readonly behind: number;
  readonly files: NativeGitFileChange[];
}

export interface NativeGitDiffFile {
  readonly path: string;
  readonly status: "modified" | "added" | "deleted" | "renamed" | "untracked";
  readonly patch: string;
  readonly insertions: number;
  readonly deletions: number;
}

export interface NativeGitCommitSummary {
  readonly hash: string;
  readonly shortHash: string;
  readonly subject: string;
  readonly body: string;
  readonly authorName: string;
  readonly authorEmail: string;
  readonly authoredAt: string;
  readonly refs: string[];
  readonly filesChanged: number;
  readonly additions: number;
  readonly deletions: number;
}

export interface NativeGitCommitLogResponse {
  readonly isRepo: boolean;
  readonly branch: string | null;
  readonly commits: NativeGitCommitSummary[];
}

export interface NativeGitCommitDiffResponse {
  readonly commit: NativeGitCommitSummary;
  readonly files: NativeGitDiffFile[];
}

export interface NativePcmAnalysis {
  readonly samples: number;
  readonly durationMs: number;
  readonly rms: number;
  readonly peak: number;
  readonly dbFs: number;
  readonly isSpeech: boolean;
  readonly clippedSamples: number;
}

export interface NativeVoiceSessionOptions {
  readonly codec?: "pcm" | "opus";
  readonly uplinkInputRate?: number;
  readonly downlinkRate?: number;
  readonly opusBitrate?: number;
  readonly enableDsp?: boolean;
  readonly vadThresholdDb?: number;
}

export interface NativeVoiceUplinkResult {
  readonly pcm16k: Buffer;
  readonly rms: number;
  readonly peak: number;
  readonly dbFs: number;
  readonly speechActive: boolean;
  readonly durationMs: number;
}

export interface NativeVoiceDownlinkResult {
  readonly packets: Buffer[];
  readonly rms: number;
  readonly peak: number;
  readonly durationMs: number;
}

export interface NativeVoiceSessionHandle {
  readonly sessionId: string;
  readonly codec: "pcm" | "opus";
  readonly uplinkInputRate: number;
  readonly uplinkOutputRate: number;
  readonly downlinkRate: number;
  readonly opusBitrate: number;
  readonly opusFrameMs: number;
  readonly dspEnabled: boolean;
  processUplink(chunk: Uint8Array): NativeVoiceUplinkResult;
  processDownlink(pcm: Uint8Array): NativeVoiceDownlinkResult;
  resetDownlink(): boolean;
  flushDownlink(): Buffer[];
  close(): boolean;
}

export interface NativeDirStat {
  readonly path: string;
  readonly name: string;
  readonly bytes: number;
  readonly fileCount: number;
  readonly dirCount: number;
  readonly maxMtimeMs: number;
}

export interface NativeFsWatchOptions {
  readonly root: string;
  readonly debounceMs?: number;
  readonly maxPathsPerEvent?: number;
}

export interface NativeFsWatchEvent {
  readonly watchId: string;
  readonly root: string;
  readonly changedPaths: string[];
  readonly gitChanged: boolean;
  readonly overflow: boolean;
}

export interface NativeFsWatchHandle {
  readonly watchId: string;
  readonly root: string;
  readonly watchedDirCount: number;
  close(): boolean;
}

export interface NativeParsedWebLink {
  readonly text: string;
  readonly url: string;
}

export interface NativeParsedHtmlResult {
  readonly title: string;
  readonly siteName: string;
  readonly description: string;
  readonly author: string;
  readonly publishedAt: string;
  readonly imageUrl: string;
  readonly lang: string;
  readonly excerpt: string;
  readonly markdown: string;
  readonly headings: string[];
  readonly links: NativeParsedWebLink[];
  readonly charCount: number;
  readonly wordCount: number;
  readonly readingMinutes: number;
  readonly truncated: boolean;
}

export interface NativeAgyLogRootTarget {
  readonly rootDir: string;
  readonly agyAccountId?: string | null;
}

export interface NativeAgyLogCursorInput {
  readonly filePath: string;
  readonly size: number;
  readonly mtimeNs: string;
}

export interface NativeAgyLogLedgerRow {
  readonly messageId: string;
  readonly agySessionId: string;
  readonly threadTitle: string;
  readonly agyAccount: string | null;
  readonly modelId: string | null;
  readonly inputTokens: number;
  readonly cachedTokens: number;
  readonly cacheWriteTokens: number;
  readonly thinkingTokens: number;
  readonly responseTokens: number;
  readonly outputTokens: number;
  readonly createdAt: string;
}

export interface NativeAgyLogFileBatch {
  readonly filePath: string;
  readonly size: number;
  readonly mtimeNs: string;
  readonly rows: NativeAgyLogLedgerRow[];
}

export interface NativeAgyLogScanResult {
  readonly scannedFiles: number;
  readonly skippedFiles: number;
  readonly batches: NativeAgyLogFileBatch[];
}

export interface NativeAgyConversationSummary {
  readonly title?: string | null;
  readonly workspaceName?: string | null;
  readonly rootConversationId?: string | null;
}

export interface NativeAgyContextBreakdownCategory {
  readonly id: string;
  readonly label: string;
  readonly tokens: number;
}

export interface NativeAgyStepTelemetry {
  readonly stepIndex: number;
  readonly isCompaction: boolean;
  readonly model: string | null;
  readonly inputTokens: number;
  readonly cacheReadTokens: number;
  readonly outputTokens: number;
  readonly thinkingTokens: number;
  readonly responseTokens: number;
  readonly ttftMs: number | null;
  readonly streamingMs: number | null;
  readonly speedTps: number | null;
  readonly maxContextTokens: number;
  readonly estimatedContextUsed: number;
  readonly breakdown: NativeAgyContextBreakdownCategory[];
}

export interface NativeAgyCompactionInfo {
  readonly stepIndex: number;
  readonly tokensBefore: number | null;
  readonly tokensAfter: number | null;
  readonly summaryExcerpt: string | null;
}

interface RawNativeAgyLogLedgerRow {
  messageId: string;
  agySessionId: string;
  threadTitle: string;
  agyAccount?: string | null;
  modelId?: string | null;
  inputTokens: number;
  cachedTokens: number;
  cacheWriteTokens: number;
  thinkingTokens: number;
  responseTokens: number;
  outputTokens: number;
  createdAt: string;
}

interface RawNativeAddon {
  nativeInfo(): {
    version: string;
    platform: string;
    arch: string;
    features: string[];
  };
  searchFiles(root: string, query: string, limit?: number): string[];
  grepFiles(
    root: string,
    query: string,
    options?: {
      caseSensitive?: boolean;
      regex?: boolean;
      limit?: number;
      maxPerFile?: number;
      maxFileBytes?: number;
    },
  ): {
    matches: Array<{
      relativePath: string;
      line: number;
      column: number;
      lineText: string;
      matchText: string;
    }>;
    truncated: boolean;
  };
  ptyOpen(
    options: { cwd: string; cols?: number; rows?: number; shell?: string },
    onData: (chunk: string) => void,
    onExit: (code: number) => void,
  ): {
    sessionId: string;
    pid?: number | null;
    cols: number;
    rows: number;
    shell: string;
  };
  ptyWrite(sessionId: string, data: string): boolean;
  ptyResize(sessionId: string, cols: number, rows: number): boolean;
  ptySignal(sessionId: string, signal: string): boolean;
  ptyKill(sessionId: string): boolean;
  ptyDisposeAll(): number;
  ptyActiveCount(): number;
  rewriteHtmlForProxy?: (html: string, proxyPrefix: string, previewToken?: string | null) => string;
  discoverListeningPorts?: () => Array<{
    port: number;
    host: string;
    pid?: number | null;
    processName: string;
  }> | null;
  previewWsOpen?: (
    options: {
      port: number;
      selfPort?: number;
      upstreamPathAndQuery: string;
      protocols?: string[];
      cookie?: string | null;
      connectTimeoutMs?: number;
    },
    onText: (text: string) => void,
    onBinary: (data: Buffer) => void,
    onClose: (ev: { code: number; reason: string }) => void,
  ) => Promise<{
    sessionId: string;
    negotiatedProtocol?: string | null;
  }>;
  previewWsSendText?: (sessionId: string, text: string) => boolean;
  previewWsSendBinary?: (sessionId: string, data: Buffer) => boolean;
  previewWsClose?: (sessionId: string, code?: number, reason?: string) => boolean;
  previewWsDisposeAll?: () => number;
  previewWsActiveCount?: () => number;
  gitStatus?: (cwd: string) => Promise<{
    isRepo: boolean;
    repoRoot?: string | null;
    branch?: string | null;
    isWorktree: boolean;
    ahead: number;
    behind: number;
    files: NativeGitFileChange[];
  }>;
  gitWorkingTreeDiff?: (cwd: string) => Promise<
    Array<{
      path: string;
      status: string;
      patch: string;
      insertions: number;
      deletions: number;
    }>
  >;
  gitCommitLog?: (
    cwd: string,
    limit?: number,
  ) => Promise<{
    isRepo: boolean;
    branch?: string | null;
    commits: NativeGitCommitSummary[];
  }>;
  gitCommitDiff?: (
    cwd: string,
    sha: string,
  ) => Promise<{
    commit: NativeGitCommitSummary;
    files: Array<{
      path: string;
      status: string;
      patch: string;
      insertions: number;
      deletions: number;
    }>;
  }>;
  gitListBranches?: (cwd: string) => Promise<string[]>;
  voicePcmAnalyze?: (
    pcm: Buffer,
    sampleRate?: number,
    vadThresholdDb?: number,
  ) => NativePcmAnalysis;
  voicePcmResample?: (pcm: Buffer, fromRate: number, toRate: number) => Buffer;
  voiceOpusEncodeFrame?: (pcm: Buffer, sampleRate: number, bitrateBps?: number) => Buffer;
  voiceOpusDecodeFrame?: (opus: Buffer, sampleRate: number) => Buffer;
  voiceSessionOpen?: (options?: {
    codec?: string;
    uplinkInputRate?: number;
    downlinkRate?: number;
    opusBitrate?: number;
    enableDsp?: boolean;
    vadThresholdDb?: number;
  }) => {
    sessionId: string;
    codec: string;
    uplinkInputRate: number;
    uplinkOutputRate: number;
    downlinkRate: number;
    opusBitrate: number;
    opusFrameMs: number;
    dspEnabled: boolean;
  };
  voiceSessionProcessUplink?: (sessionId: string, chunk: Buffer) => NativeVoiceUplinkResult;
  voiceSessionProcessDownlink?: (sessionId: string, pcm: Buffer) => NativeVoiceDownlinkResult;
  voiceSessionResetDownlink?: (sessionId: string) => boolean;
  voiceSessionFlushDownlink?: (sessionId: string) => Buffer[];
  voiceSessionClose?: (sessionId: string) => boolean;
  voiceSessionDisposeAll?: () => number;
  voiceSessionActiveCount?: () => number;
  fsStatDir?: (dirPath: string, maxDepth?: number) => NativeDirStat;
  fsStatDirAsync?: (dirPath: string, maxDepth?: number) => Promise<NativeDirStat>;
  fsStatSubdirs?: (parentDir: string, maxDepth?: number) => NativeDirStat[];
  fsStatSubdirsAsync?: (parentDir: string, maxDepth?: number) => Promise<NativeDirStat[]>;
  fsWatchOpen?: (
    options: NativeFsWatchOptions,
    onEvent: (event: NativeFsWatchEvent) => void,
  ) => {
    watchId: string;
    root: string;
    watchedDirCount: number;
  };
  fsWatchClose?: (watchId: string) => boolean;
  fsWatchDisposeAll?: () => number;
  fsWatchActiveCount?: () => number;
  webParseHtml?: (html: string, baseUrl: string, maxChars?: number) => NativeParsedHtmlResult;
  webParseHtmlAsync?: (
    html: string,
    baseUrl: string,
    maxChars?: number,
  ) => Promise<NativeParsedHtmlResult>;
  agyLogScanIncrementalAsync?: (
    roots: Array<{ rootDir: string; agyAccountId?: string | null }>,
    cursors: Array<{ filePath: string; size: number; mtimeNs: string }>,
  ) => Promise<{
    scannedFiles: number;
    skippedFiles: number;
    batches: Array<{
      filePath: string;
      size: number;
      mtimeNs: string;
      rows: RawNativeAgyLogLedgerRow[];
    }>;
  }>;
  agyLogExtractDbRows?: (
    file: string,
    sessionId: string,
    agyAccountId: string | null | undefined,
    fallbackAtMs: number,
    summary?: {
      title?: string | null;
      workspaceName?: string | null;
      rootConversationId?: string | null;
    } | null,
  ) => RawNativeAgyLogLedgerRow[] | null;
  agyTelemetryReadLatestAsync?: (
    homePath: string,
    sessionId: string,
    profileDir?: string | null,
  ) => Promise<{
    stepIndex: number;
    isCompaction: boolean;
    model?: string | null;
    inputTokens: number;
    cacheReadTokens: number;
    outputTokens: number;
    thinkingTokens: number;
    responseTokens: number;
    ttftMs?: number | null;
    streamingMs?: number | null;
    speedTps?: number | null;
    maxContextTokens: number;
    estimatedContextUsed: number;
    breakdown: Array<{ id: string; label: string; tokens: number }>;
  } | null>;
  agyTelemetryReadCompactionAsync?: (
    homePath: string,
    sessionId: string,
    profileDir?: string | null,
    minStepIndex?: number | null,
  ) => Promise<{
    stepIndex: number;
    tokensBefore?: number | null;
    tokensAfter?: number | null;
    summaryExcerpt?: string | null;
  } | null>;
  agyTelemetryReadWorkspacePathsAsync?: (
    profileDir: string | null | undefined,
    sessionId: string,
    homePath?: string | null,
  ) => Promise<string[] | null>;
}

let attemptedLoad = false;
let cachedAddon: RawNativeAddon | null = null;
let cachedAddonPath: string | null = null;
let cachedLoadError: string | null = null;

function candidateAddonPaths(): string[] {
  const fileName = `apsis-native.${process.platform}-${process.arch}.node`;
  const here = path.dirname(fileURLToPath(import.meta.url));
  const out: string[] = [];
  const envOverride = process.env.APSIS_NATIVE_ADDON_PATH?.trim();
  if (envOverride) {
    out.push(path.resolve(envOverride));
  }
  // Repo layout: daemon/src/native -> ../../../native/
  out.push(path.resolve(here, "../../../native", fileName));
  // Alternate layout: daemon/dist/native -> ../../native/
  out.push(path.resolve(here, "../../native", fileName));
  return out;
}

function isNativeDisabled(): boolean {
  const raw = process.env.APSIS_DISABLE_NATIVE?.trim().toLowerCase();
  return raw === "1" || raw === "true" || raw === "yes";
}

export function resetNativeBridgeCacheForTests(): void {
  attemptedLoad = false;
  cachedAddon = null;
  cachedAddonPath = null;
  cachedLoadError = null;
}

export function getNativeLoadError(): string | null {
  loadNativeAddon();
  return cachedLoadError;
}

function loadNativeAddon(): RawNativeAddon | null {
  if (isNativeDisabled()) {
    return null;
  }
  if (attemptedLoad) {
    return cachedAddon;
  }
  attemptedLoad = true;

  const req = createRequire(import.meta.url);
  for (const candidate of candidateAddonPaths()) {
    if (!fs.existsSync(candidate)) continue;
    try {
      const loaded = req(candidate) as Partial<RawNativeAddon>;
      if (
        typeof loaded.nativeInfo === "function" &&
        typeof loaded.searchFiles === "function" &&
        typeof loaded.grepFiles === "function" &&
        typeof loaded.ptyOpen === "function"
      ) {
        cachedAddon = loaded as RawNativeAddon;
        cachedAddonPath = candidate;
        cachedLoadError = null;
        return cachedAddon;
      }
      cachedLoadError = `Native addon at ${candidate} missing expected N-API exports`;
    } catch (err) {
      cachedLoadError = err instanceof Error ? err.message : String(err);
    }
  }
  return null;
}

export function getNativeRuntimeInfo(): NativeRuntimeInfo | null {
  const addon = loadNativeAddon();
  if (!addon || !cachedAddonPath) return null;
  try {
    const info = addon.nativeInfo();
    return {
      version: info.version,
      platform: info.platform,
      arch: info.arch,
      features: info.features,
      addonPath: cachedAddonPath,
    };
  } catch {
    return null;
  }
}

export function nativeSearchFiles(root: string, query: string, limit = 50): string[] | null {
  const addon = loadNativeAddon();
  if (!addon) return null;
  try {
    return addon.searchFiles(root, query, limit);
  } catch {
    return null;
  }
}

export function nativeGrepFiles(
  root: string,
  query: string,
  opts: NativeGrepOptions = {},
): NativeGrepResult | null {
  const addon = loadNativeAddon();
  if (!addon) return null;
  try {
    return addon.grepFiles(root, query, {
      caseSensitive: opts.caseSensitive ?? false,
      regex: opts.regex ?? false,
      limit: opts.limit ?? 80,
      maxPerFile: opts.maxPerFile ?? 12,
      maxFileBytes: opts.maxFileBytes ?? 512 * 1024,
    });
  } catch {
    return null;
  }
}

export function nativeOpenPty(
  opts: NativePtyOpenOptions,
  onData: (chunk: string) => void,
  onExit: (exitCode: number) => void,
): NativePtyHandle | null {
  const addon = loadNativeAddon();
  if (!addon) return null;
  try {
    const opened = addon.ptyOpen(
      {
        cwd: opts.cwd,
        cols: opts.cols,
        rows: opts.rows,
        shell: opts.shell,
      },
      onData,
      onExit,
    );
    const sid = opened.sessionId;
    return {
      sessionId: sid,
      pid: opened.pid ?? null,
      cols: opened.cols,
      rows: opened.rows,
      shell: opened.shell,
      write: (data: string) => addon.ptyWrite(sid, data),
      resize: (cols: number, rows: number) => addon.ptyResize(sid, cols, rows),
      sendSignal: (signal: "SIGINT" | "SIGTERM") => addon.ptySignal(sid, signal),
      kill: () => addon.ptyKill(sid),
    };
  } catch {
    return null;
  }
}

export function nativeDisposeAllPtys(): number {
  const addon = loadNativeAddon();
  if (!addon) return 0;
  try {
    return addon.ptyDisposeAll();
  } catch {
    return 0;
  }
}

export function nativeActivePtyCount(): number {
  const addon = loadNativeAddon();
  if (!addon) return 0;
  try {
    return addon.ptyActiveCount();
  } catch {
    return 0;
  }
}

export function nativeRewriteHtmlForProxy(
  html: string,
  proxyPrefix: string,
  previewToken?: string | null,
): string | null {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.rewriteHtmlForProxy !== "function") return null;
  try {
    return addon.rewriteHtmlForProxy(html, proxyPrefix, previewToken ?? undefined);
  } catch {
    return null;
  }
}

export function nativeDiscoverListeningPorts(): NativeListeningPort[] | null {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.discoverListeningPorts !== "function") return null;
  try {
    const raw = addon.discoverListeningPorts();
    if (!Array.isArray(raw)) return null;
    return raw.map((item) => ({
      port: item.port,
      host: item.host,
      pid: item.pid ?? null,
      processName: item.processName,
    }));
  } catch {
    return null;
  }
}

export function isNativePreviewWsAvailable(): boolean {
  const addon = loadNativeAddon();
  return Boolean(
    addon &&
      typeof addon.previewWsOpen === "function" &&
      typeof addon.previewWsSendText === "function" &&
      typeof addon.previewWsSendBinary === "function" &&
      typeof addon.previewWsClose === "function",
  );
}

export async function nativePreviewWsOpen(
  opts: NativePreviewWsOpenOptions,
  onText: (text: string) => void,
  onBinary: (data: Buffer) => void,
  onClose: (code: number, reason: string) => void,
): Promise<NativePreviewWsHandle | null> {
  const addon = loadNativeAddon();
  if (
    !addon ||
    typeof addon.previewWsOpen !== "function" ||
    typeof addon.previewWsSendText !== "function" ||
    typeof addon.previewWsSendBinary !== "function" ||
    typeof addon.previewWsClose !== "function"
  ) {
    return null;
  }
  const sendTextFn = addon.previewWsSendText;
  const sendBinaryFn = addon.previewWsSendBinary;
  const closeFn = addon.previewWsClose;
  const opened = await addon.previewWsOpen(
    {
      port: opts.port,
      selfPort: opts.selfPort,
      upstreamPathAndQuery: opts.upstreamPathAndQuery,
      protocols: opts.protocols ? [...opts.protocols] : undefined,
      cookie: opts.cookie ?? undefined,
      connectTimeoutMs: opts.connectTimeoutMs,
    },
    onText,
    onBinary,
    (ev) => onClose(ev.code, ev.reason),
  );
  const sid = opened.sessionId;
  return {
    sessionId: sid,
    negotiatedProtocol: opened.negotiatedProtocol ?? null,
    sendText: (text: string) => sendTextFn(sid, text),
    sendBinary: (data: Buffer) => sendBinaryFn(sid, data),
    close: (code?: number, reason?: string) => closeFn(sid, code, reason),
  };
}

export function nativePreviewWsDisposeAll(): number {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.previewWsDisposeAll !== "function") return 0;
  try {
    return addon.previewWsDisposeAll();
  } catch {
    return 0;
  }
}

export function nativePreviewWsActiveCount(): number {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.previewWsActiveCount !== "function") return 0;
  try {
    return addon.previewWsActiveCount();
  } catch {
    return 0;
  }
}

function normalizeGitDiffStatus(raw: string): NativeGitDiffFile["status"] {
  if (raw === "added" || raw === "deleted" || raw === "renamed" || raw === "untracked") {
    return raw;
  }
  return "modified";
}

export async function nativeGitStatus(cwd: string): Promise<NativeGitStatusReport | null> {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.gitStatus !== "function") return null;
  try {
    const raw = await addon.gitStatus(cwd);
    return {
      isRepo: raw.isRepo,
      repoRoot: raw.repoRoot ?? null,
      branch: raw.branch ?? null,
      isWorktree: raw.isWorktree,
      ahead: raw.ahead,
      behind: raw.behind,
      files: raw.files,
    };
  } catch {
    return null;
  }
}

export async function nativeGitWorkingTreeDiff(cwd: string): Promise<NativeGitDiffFile[] | null> {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.gitWorkingTreeDiff !== "function") return null;
  try {
    const raw = await addon.gitWorkingTreeDiff(cwd);
    return raw.map((f) => ({
      path: f.path,
      status: normalizeGitDiffStatus(f.status),
      patch: f.patch,
      insertions: f.insertions,
      deletions: f.deletions,
    }));
  } catch {
    return null;
  }
}

export async function nativeGitCommitLog(
  cwd: string,
  limit = 30,
): Promise<NativeGitCommitLogResponse | null> {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.gitCommitLog !== "function") return null;
  try {
    const raw = await addon.gitCommitLog(cwd, limit);
    return {
      isRepo: raw.isRepo,
      branch: raw.branch ?? null,
      commits: raw.commits,
    };
  } catch {
    return null;
  }
}

export async function nativeGitCommitDiff(
  cwd: string,
  sha: string,
): Promise<NativeGitCommitDiffResponse | null> {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.gitCommitDiff !== "function") return null;
  // Let domain errors (invalid SHA / non-repo / commit not found) propagate identically to CLI path
  const raw = await addon.gitCommitDiff(cwd, sha);
  return {
    commit: raw.commit,
    files: raw.files.map((f) => ({
      path: f.path,
      status: normalizeGitDiffStatus(f.status),
      patch: f.patch,
      insertions: f.insertions,
      deletions: f.deletions,
    })),
  };
}

export async function nativeGitListBranches(cwd: string): Promise<string[] | null> {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.gitListBranches !== "function") return null;
  try {
    return await addon.gitListBranches(cwd);
  } catch {
    return null;
  }
}

function asNodeBuffer(data: Uint8Array): Buffer {
  return Buffer.isBuffer(data)
    ? data
    : Buffer.from(data.buffer, data.byteOffset, data.byteLength);
}

export function isNativeVoiceAvailable(): boolean {
  const addon = loadNativeAddon();
  return Boolean(
    addon &&
      typeof addon.voiceSessionOpen === "function" &&
      typeof addon.voiceSessionProcessUplink === "function" &&
      typeof addon.voiceSessionProcessDownlink === "function" &&
      typeof addon.voiceSessionClose === "function",
  );
}

export function nativeVoiceAnalyzePcm(
  pcm: Uint8Array,
  sampleRate = 16_000,
  vadThresholdDb = -42.0,
): NativePcmAnalysis | null {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.voicePcmAnalyze !== "function") return null;
  try {
    return addon.voicePcmAnalyze(asNodeBuffer(pcm), sampleRate, vadThresholdDb);
  } catch {
    return null;
  }
}

export function nativeVoiceResamplePcm(
  pcm: Uint8Array,
  fromRate: number,
  toRate: number,
): Buffer | null {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.voicePcmResample !== "function") return null;
  try {
    return addon.voicePcmResample(asNodeBuffer(pcm), fromRate, toRate);
  } catch {
    return null;
  }
}

export function nativeVoiceOpusEncodeFrame(
  pcm: Uint8Array,
  sampleRate: number,
  bitrateBps = 24_000,
): Buffer | null {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.voiceOpusEncodeFrame !== "function") return null;
  return addon.voiceOpusEncodeFrame(asNodeBuffer(pcm), sampleRate, bitrateBps);
}

export function nativeVoiceOpusDecodeFrame(
  opus: Uint8Array,
  sampleRate: number,
): Buffer | null {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.voiceOpusDecodeFrame !== "function") return null;
  return addon.voiceOpusDecodeFrame(asNodeBuffer(opus), sampleRate);
}

export function nativeVoiceOpenSession(
  opts: NativeVoiceSessionOptions = {},
): NativeVoiceSessionHandle | null {
  const addon = loadNativeAddon();
  if (
    !addon ||
    typeof addon.voiceSessionOpen !== "function" ||
    typeof addon.voiceSessionProcessUplink !== "function" ||
    typeof addon.voiceSessionProcessDownlink !== "function" ||
    typeof addon.voiceSessionResetDownlink !== "function" ||
    typeof addon.voiceSessionFlushDownlink !== "function" ||
    typeof addon.voiceSessionClose !== "function"
  ) {
    return null;
  }
  const opened = addon.voiceSessionOpen({
    codec: opts.codec,
    uplinkInputRate: opts.uplinkInputRate,
    downlinkRate: opts.downlinkRate,
    opusBitrate: opts.opusBitrate,
    enableDsp: opts.enableDsp,
    vadThresholdDb: opts.vadThresholdDb,
  });
  const sid = opened.sessionId;
  const processUplinkFn = addon.voiceSessionProcessUplink;
  const processDownlinkFn = addon.voiceSessionProcessDownlink;
  const resetDownlinkFn = addon.voiceSessionResetDownlink;
  const flushDownlinkFn = addon.voiceSessionFlushDownlink;
  const closeFn = addon.voiceSessionClose;
  return {
    sessionId: sid,
    codec: opened.codec === "opus" ? "opus" : "pcm",
    uplinkInputRate: opened.uplinkInputRate,
    uplinkOutputRate: opened.uplinkOutputRate,
    downlinkRate: opened.downlinkRate,
    opusBitrate: opened.opusBitrate,
    opusFrameMs: opened.opusFrameMs,
    dspEnabled: opened.dspEnabled,
    processUplink: (chunk: Uint8Array) => processUplinkFn(sid, asNodeBuffer(chunk)),
    processDownlink: (pcm: Uint8Array) => processDownlinkFn(sid, asNodeBuffer(pcm)),
    resetDownlink: () => resetDownlinkFn(sid),
    flushDownlink: () => flushDownlinkFn(sid),
    close: () => closeFn(sid),
  };
}

export function nativeVoiceDisposeAll(): number {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.voiceSessionDisposeAll !== "function") return 0;
  try {
    return addon.voiceSessionDisposeAll();
  } catch {
    return 0;
  }
}

export function nativeVoiceActiveCount(): number {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.voiceSessionActiveCount !== "function") return 0;
  try {
    return addon.voiceSessionActiveCount();
  } catch {
    return 0;
  }
}

// ============================================================================
// Stage 5: Native Parallel Directory Scanner & Workspace File Watcher (notify)
// ============================================================================

export function isNativeFsWatchAvailable(): boolean {
  const addon = loadNativeAddon();
  return Boolean(addon && typeof addon.fsWatchOpen === "function");
}

export function nativeFsStatDir(dirPath: string, maxDepth = 5): NativeDirStat | null {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.fsStatDir !== "function") return null;
  try {
    return addon.fsStatDir(dirPath, maxDepth);
  } catch {
    return null;
  }
}

export async function nativeFsStatDirAsync(
  dirPath: string,
  maxDepth = 5,
): Promise<NativeDirStat | null> {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.fsStatDirAsync !== "function") return null;
  try {
    return await addon.fsStatDirAsync(dirPath, maxDepth);
  } catch {
    return null;
  }
}

export function nativeFsStatSubdirs(parentDir: string, maxDepth = 5): NativeDirStat[] | null {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.fsStatSubdirs !== "function") return null;
  try {
    return addon.fsStatSubdirs(parentDir, maxDepth);
  } catch {
    return null;
  }
}

export async function nativeFsStatSubdirsAsync(
  parentDir: string,
  maxDepth = 5,
): Promise<NativeDirStat[] | null> {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.fsStatSubdirsAsync !== "function") return null;
  try {
    return await addon.fsStatSubdirsAsync(parentDir, maxDepth);
  } catch {
    return null;
  }
}

export function nativeFsWatchOpen(
  options: NativeFsWatchOptions,
  onEvent: (event: NativeFsWatchEvent) => void,
): NativeFsWatchHandle | null {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.fsWatchOpen !== "function" || typeof addon.fsWatchClose !== "function") {
    return null;
  }
  const opened = addon.fsWatchOpen(options, onEvent);
  const wid = opened.watchId;
  const closeFn = addon.fsWatchClose;
  return {
    watchId: wid,
    root: opened.root,
    watchedDirCount: opened.watchedDirCount,
    close: () => closeFn(wid),
  };
}

export function nativeFsWatchDisposeAll(): number {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.fsWatchDisposeAll !== "function") return 0;
  try {
    return addon.fsWatchDisposeAll();
  } catch {
    return 0;
  }
}

export function nativeFsWatchActiveCount(): number {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.fsWatchActiveCount !== "function") return 0;
  try {
    return addon.fsWatchActiveCount();
  } catch {
    return 0;
  }
}

// ============================================================================
// Stage 6: Native WHATWG HTML5 Web Parser (html5ever / scraper)
// ============================================================================

export function isNativeWebParserAvailable(): boolean {
  const addon = loadNativeAddon();
  return Boolean(
    addon &&
      typeof addon.webParseHtml === "function" &&
      typeof addon.webParseHtmlAsync === "function",
  );
}

export function nativeWebParseHtml(
  html: string,
  baseUrl: string,
  maxChars?: number,
): NativeParsedHtmlResult | null {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.webParseHtml !== "function") return null;
  try {
    return addon.webParseHtml(html, baseUrl, maxChars);
  } catch {
    return null;
  }
}

export async function nativeWebParseHtmlAsync(
  html: string,
  baseUrl: string,
  maxChars?: number,
): Promise<NativeParsedHtmlResult | null> {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.webParseHtmlAsync !== "function") return null;
  try {
    return await addon.webParseHtmlAsync(html, baseUrl, maxChars);
  } catch {
    return null;
  }
}

// ============================================================================
// Stage 7A: Native Antigravity Log Scanner & SQLite/Protobuf Telemetry Reader
// ============================================================================

function normalizeAgyLogLedgerRow(raw: RawNativeAgyLogLedgerRow): NativeAgyLogLedgerRow {
  return {
    messageId: raw.messageId,
    agySessionId: raw.agySessionId,
    threadTitle: raw.threadTitle,
    agyAccount: raw.agyAccount ?? null,
    modelId: raw.modelId ?? null,
    inputTokens: raw.inputTokens,
    cachedTokens: raw.cachedTokens,
    cacheWriteTokens: raw.cacheWriteTokens,
    thinkingTokens: raw.thinkingTokens,
    responseTokens: raw.responseTokens,
    outputTokens: raw.outputTokens,
    createdAt: raw.createdAt,
  };
}

export function isNativeAgyLogScannerAvailable(): boolean {
  const addon = loadNativeAddon();
  return Boolean(
    addon &&
      typeof addon.agyLogScanIncrementalAsync === "function" &&
      typeof addon.agyLogExtractDbRows === "function" &&
      typeof addon.agyTelemetryReadLatestAsync === "function" &&
      typeof addon.agyTelemetryReadCompactionAsync === "function" &&
      typeof addon.agyTelemetryReadWorkspacePathsAsync === "function",
  );
}

export async function nativeAgyLogScanIncrementalAsync(
  roots: readonly NativeAgyLogRootTarget[],
  cursors: readonly NativeAgyLogCursorInput[],
): Promise<NativeAgyLogScanResult | null> {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.agyLogScanIncrementalAsync !== "function") return null;
  try {
    const raw = await addon.agyLogScanIncrementalAsync(
      roots.map((r) => ({
        rootDir: r.rootDir,
        agyAccountId: r.agyAccountId ?? undefined,
      })),
      cursors.map((c) => ({
        filePath: c.filePath,
        size: c.size,
        mtimeNs: c.mtimeNs,
      })),
    );
    return {
      scannedFiles: raw.scannedFiles,
      skippedFiles: raw.skippedFiles,
      batches: raw.batches.map((b) => ({
        filePath: b.filePath,
        size: b.size,
        mtimeNs: b.mtimeNs,
        rows: b.rows.map(normalizeAgyLogLedgerRow),
      })),
    };
  } catch {
    return null;
  }
}

export function nativeAgyLogExtractDbRows(
  file: string,
  sessionId: string,
  agyAccountId?: string | null,
  fallbackAtMs = Date.now(),
  summary?: NativeAgyConversationSummary | null,
): NativeAgyLogLedgerRow[] | null | undefined {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.agyLogExtractDbRows !== "function") return undefined;
  try {
    const raw = addon.agyLogExtractDbRows(
      file,
      sessionId,
      agyAccountId ?? undefined,
      Number.isFinite(fallbackAtMs) ? fallbackAtMs : Date.now(),
      summary
        ? {
            title: summary.title ?? undefined,
            workspaceName: summary.workspaceName ?? undefined,
            rootConversationId: summary.rootConversationId ?? undefined,
          }
        : undefined,
    );
    if (raw == null) return null;
    return raw.map(normalizeAgyLogLedgerRow);
  } catch {
    return undefined;
  }
}

export async function nativeAgyTelemetryReadLatestAsync(
  homePath: string,
  sessionId: string,
  profileDir?: string | null,
): Promise<NativeAgyStepTelemetry | null | undefined> {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.agyTelemetryReadLatestAsync !== "function") return undefined;
  try {
    const raw = await addon.agyTelemetryReadLatestAsync(
      homePath,
      sessionId,
      profileDir ?? undefined,
    );
    if (raw == null) return null;
    return {
      stepIndex: raw.stepIndex,
      isCompaction: raw.isCompaction,
      model: raw.model ?? null,
      inputTokens: raw.inputTokens,
      cacheReadTokens: raw.cacheReadTokens,
      outputTokens: raw.outputTokens,
      thinkingTokens: raw.thinkingTokens,
      responseTokens: raw.responseTokens,
      ttftMs: raw.ttftMs ?? null,
      streamingMs: raw.streamingMs ?? null,
      speedTps: raw.speedTps ?? null,
      maxContextTokens: raw.maxContextTokens,
      estimatedContextUsed: raw.estimatedContextUsed,
      breakdown: (raw.breakdown ?? []).map((item) => ({
        id: item.id,
        label: item.label,
        tokens: item.tokens,
      })),
    };
  } catch {
    return undefined;
  }
}

export async function nativeAgyTelemetryReadCompactionAsync(
  homePath: string,
  sessionId: string,
  profileDir?: string | null,
  minStepIndex?: number | null,
): Promise<NativeAgyCompactionInfo | null | undefined> {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.agyTelemetryReadCompactionAsync !== "function") return undefined;
  try {
    const normalizedMinStep =
      typeof minStepIndex === "number" && Number.isFinite(minStepIndex)
        ? Math.trunc(minStepIndex)
        : undefined;
    const raw = await addon.agyTelemetryReadCompactionAsync(
      homePath,
      sessionId,
      profileDir ?? undefined,
      normalizedMinStep,
    );
    if (raw == null) return null;
    return {
      stepIndex: raw.stepIndex,
      tokensBefore: raw.tokensBefore ?? null,
      tokensAfter: raw.tokensAfter ?? null,
      summaryExcerpt: raw.summaryExcerpt ?? null,
    };
  } catch {
    return undefined;
  }
}

export async function nativeAgyTelemetryReadWorkspacePathsAsync(
  profileDir: string | null | undefined,
  sessionId: string,
  homePath?: string | null,
): Promise<string[] | null | undefined> {
  const addon = loadNativeAddon();
  if (!addon || typeof addon.agyTelemetryReadWorkspacePathsAsync !== "function") return undefined;
  try {
    const raw = await addon.agyTelemetryReadWorkspacePathsAsync(
      profileDir ?? undefined,
      sessionId,
      homePath ?? undefined,
    );
    if (raw == null) return null;
    return [...raw];
  } catch {
    return undefined;
  }
}
