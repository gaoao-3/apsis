#![deny(clippy::all)]

use apsis_core::agy_log::{
    extract_agy_conversation_db_rows as core_agy_log_extract_db_rows, now_utc_ms,
    read_agy_session_workspace_paths as core_agy_telemetry_read_workspace_paths,
    read_latest_agy_compaction_info as core_agy_telemetry_read_compaction,
    read_latest_agy_step_telemetry as core_agy_telemetry_read_latest,
    scan_agy_logs_incremental as core_agy_log_scan_incremental, AgyCompactionInfo,
    AgyConversationSummary, AgyLogCursorInput, AgyLogFileBatch, AgyLogLedgerRow, AgyLogRootTarget,
    AgyLogScanResult, AgyStepTelemetry, ContextBreakdownCategory,
};
use apsis_core::fs_ops::{
    stat_dir_tree as core_stat_dir_tree, stat_subdirs_parallel as core_stat_subdirs_parallel,
    DirStatResult, FsWatchEvent, FsWatchManager, FsWatchOptions,
};
use apsis_core::git::{
    git_commit_diff as core_git_commit_diff, git_commit_log as core_git_commit_log,
    git_list_branches as core_git_list_branches, git_status as core_git_status,
    git_working_tree_diff as core_git_working_tree_diff, GitCommitDiffResponse,
    GitCommitLogResponse, GitCommitSummary, GitDiffFile, GitStatusReport,
};
use apsis_core::preview_proxy::{
    discover_listening_ports as core_discover_listening_ports,
    rewrite_html_for_proxy as core_rewrite_html_for_proxy, PreviewWsManager, PreviewWsOpenOptions,
    PreviewWsOpenedInfo,
};
use apsis_core::pty::{PtyManager, PtyOpenOptions};
use apsis_core::search::{
    grep_files as core_grep_files, search_files as core_search_files, GrepOptions,
};
use apsis_core::voice::{
    opus_decode_frame as core_opus_decode_frame, opus_encode_frame as core_opus_encode_frame,
    pcm_analyze as core_pcm_analyze, pcm_resample as core_pcm_resample, VoiceCodec,
    VoicePipelineConfig, VoicePipelineManager, DEFAULT_OPUS_BITRATE_BPS, HUB_DOWNLINK_SAMPLE_RATE,
    HUB_UPLINK_SAMPLE_RATE,
};
use apsis_core::web_parser::{
    parse_html_document as core_parse_html_document, ParsedHtmlResult, ParsedWebLink,
};
use napi::bindgen_prelude::*;
use napi::threadsafe_function::{ErrorStrategy, ThreadsafeFunction, ThreadsafeFunctionCallMode};
use napi_derive::napi;
use std::path::Path;
use std::sync::OnceLock;

fn global_pty_manager() -> &'static PtyManager {
    static INSTANCE: OnceLock<PtyManager> = OnceLock::new();
    INSTANCE.get_or_init(PtyManager::new)
}

fn global_preview_ws_manager() -> &'static PreviewWsManager {
    static INSTANCE: OnceLock<PreviewWsManager> = OnceLock::new();
    INSTANCE.get_or_init(PreviewWsManager::new)
}

fn global_voice_manager() -> &'static VoicePipelineManager {
    static INSTANCE: OnceLock<VoicePipelineManager> = OnceLock::new();
    INSTANCE.get_or_init(VoicePipelineManager::new)
}

fn global_fs_watch_manager() -> &'static FsWatchManager {
    static INSTANCE: OnceLock<FsWatchManager> = OnceLock::new();
    INSTANCE.get_or_init(FsWatchManager::new)
}

#[napi(object)]
pub struct NativeInfo {
    pub version: String,
    pub platform: String,
    pub arch: String,
    pub features: Vec<String>,
}

#[napi(object)]
pub struct JsCodeSearchMatch {
    pub relative_path: String,
    pub line: u32,
    pub column: u32,
    pub line_text: String,
    pub match_text: String,
}

#[napi(object)]
pub struct JsGrepOptions {
    pub case_sensitive: Option<bool>,
    pub regex: Option<bool>,
    pub limit: Option<u32>,
    pub max_per_file: Option<u32>,
    pub max_file_bytes: Option<u32>,
}

#[napi(object)]
pub struct JsGrepResult {
    pub matches: Vec<JsCodeSearchMatch>,
    pub truncated: bool,
}

#[napi(object)]
pub struct JsPtyOpenOptions {
    pub cwd: String,
    pub cols: Option<u32>,
    pub rows: Option<u32>,
    pub shell: Option<String>,
}

#[napi(object)]
pub struct JsPtyOpenedInfo {
    pub session_id: String,
    pub pid: Option<u32>,
    pub cols: u32,
    pub rows: u32,
    pub shell: String,
}

#[napi(object)]
pub struct JsListeningPort {
    pub port: u32,
    pub host: String,
    pub pid: Option<u32>,
    pub process_name: String,
}

#[napi(object)]
pub struct JsPreviewWsOpenOptions {
    pub port: u32,
    pub self_port: Option<u32>,
    pub upstream_path_and_query: String,
    pub protocols: Option<Vec<String>>,
    pub cookie: Option<String>,
    pub connect_timeout_ms: Option<u32>,
}

#[napi(object)]
pub struct JsPreviewWsOpenedInfo {
    pub session_id: String,
    pub negotiated_protocol: Option<String>,
}

#[napi(object)]
pub struct JsPreviewWsCloseEvent {
    pub code: u32,
    pub reason: String,
}

#[napi]
pub fn native_info() -> NativeInfo {
    NativeInfo {
        version: apsis_core::NATIVE_VERSION.to_string(),
        platform: std::env::consts::OS.to_string(),
        arch: std::env::consts::ARCH.to_string(),
        features: apsis_core::enabled_features()
            .into_iter()
            .map(str::to_string)
            .collect(),
    }
}

#[napi]
pub fn search_files(root: String, query: String, limit: Option<u32>) -> Vec<String> {
    core_search_files(Path::new(&root), &query, limit.unwrap_or(50) as usize)
}

#[napi]
pub fn grep_files(root: String, query: String, options: Option<JsGrepOptions>) -> JsGrepResult {
    let opts = options.map_or_else(GrepOptions::default, |o| GrepOptions {
        case_sensitive: o.case_sensitive.unwrap_or(false),
        regex: o.regex.unwrap_or(false),
        limit: o.limit.unwrap_or(80) as usize,
        max_per_file: o.max_per_file.unwrap_or(12) as usize,
        max_file_bytes: o.max_file_bytes.map(u64::from).unwrap_or(512 * 1024),
    });

    let res = core_grep_files(Path::new(&root), &query, opts);
    JsGrepResult {
        matches: res
            .matches
            .into_iter()
            .map(|m| JsCodeSearchMatch {
                relative_path: m.relative_path,
                line: m.line,
                column: m.column,
                line_text: m.line_text,
                match_text: m.match_text,
            })
            .collect(),
        truncated: res.truncated,
    }
}

#[napi]
pub fn pty_open(
    env: Env,
    options: JsPtyOpenOptions,
    on_data: JsFunction,
    on_exit: JsFunction,
) -> Result<JsPtyOpenedInfo> {
    let mut tsfn_data: ThreadsafeFunction<String, ErrorStrategy::Fatal> =
        on_data.create_threadsafe_function(0, |ctx| Ok(vec![ctx.value]))?;
    let mut tsfn_exit: ThreadsafeFunction<i32, ErrorStrategy::Fatal> =
        on_exit.create_threadsafe_function(0, |ctx| Ok(vec![ctx.value]))?;

    let _ = tsfn_data.unref(&env);
    let _ = tsfn_exit.unref(&env);

    let opened = global_pty_manager()
        .open(
            PtyOpenOptions {
                cwd: options.cwd,
                cols: options.cols.unwrap_or(88).clamp(20, 240) as u16,
                rows: options.rows.unwrap_or(26).clamp(8, 120) as u16,
                shell: options.shell,
                extra_env: Vec::new(),
            },
            move |chunk| {
                let _ = tsfn_data.call(chunk, ThreadsafeFunctionCallMode::NonBlocking);
            },
            move |code| {
                let _ = tsfn_exit.call(code, ThreadsafeFunctionCallMode::NonBlocking);
            },
        )
        .map_err(|msg| Error::new(Status::GenericFailure, msg))?;

    Ok(JsPtyOpenedInfo {
        session_id: opened.session_id,
        pid: opened.pid,
        cols: u32::from(opened.cols),
        rows: u32::from(opened.rows),
        shell: opened.shell,
    })
}

#[napi]
pub fn pty_write(session_id: String, data: String) -> bool {
    global_pty_manager().write(&session_id, data.as_bytes())
}

#[napi]
pub fn pty_resize(session_id: String, cols: u32, rows: u32) -> bool {
    global_pty_manager().resize(
        &session_id,
        cols.clamp(20, 240) as u16,
        rows.clamp(8, 120) as u16,
    )
}

#[napi]
pub fn pty_signal(session_id: String, signal: String) -> bool {
    global_pty_manager().send_signal(&session_id, &signal)
}

#[napi]
pub fn pty_kill(session_id: String) -> bool {
    global_pty_manager().kill(&session_id)
}

#[napi]
pub fn pty_dispose_all() -> u32 {
    global_pty_manager().dispose_all() as u32
}

#[napi]
pub fn pty_active_count() -> u32 {
    global_pty_manager().active_count() as u32
}

// ============================================================================
// Stage 2: Preview Proxy (HTML+WS HMR Rewriter, Native Port Discovery, Full-Duplex WS Tunnel)
// ============================================================================

#[napi]
pub fn rewrite_html_for_proxy(
    html: String,
    proxy_prefix: String,
    preview_token: Option<String>,
) -> String {
    core_rewrite_html_for_proxy(&html, &proxy_prefix, preview_token.as_deref())
}

#[napi]
pub fn discover_listening_ports() -> Option<Vec<JsListeningPort>> {
    core_discover_listening_ports().map(|list| {
        list.into_iter()
            .map(|p| JsListeningPort {
                port: u32::from(p.port),
                host: p.host,
                pid: p.pid,
                process_name: p.process_name,
            })
            .collect()
    })
}

pub struct PreviewWsOpenTask {
    options: Option<PreviewWsOpenOptions>,
    tsfn_text: Option<ThreadsafeFunction<String, ErrorStrategy::Fatal>>,
    tsfn_binary: Option<ThreadsafeFunction<Buffer, ErrorStrategy::Fatal>>,
    tsfn_close: Option<ThreadsafeFunction<JsPreviewWsCloseEvent, ErrorStrategy::Fatal>>,
}

impl Task for PreviewWsOpenTask {
    type Output = PreviewWsOpenedInfo;
    type JsValue = JsPreviewWsOpenedInfo;

    fn compute(&mut self) -> Result<Self::Output> {
        let options = self
            .options
            .take()
            .ok_or_else(|| Error::new(Status::GenericFailure, "missing preview ws options"))?;
        let tsfn_text = self
            .tsfn_text
            .take()
            .ok_or_else(|| Error::new(Status::GenericFailure, "missing on_text callback"))?;
        let tsfn_binary = self
            .tsfn_binary
            .take()
            .ok_or_else(|| Error::new(Status::GenericFailure, "missing on_binary callback"))?;
        let tsfn_close = self
            .tsfn_close
            .take()
            .ok_or_else(|| Error::new(Status::GenericFailure, "missing on_close callback"))?;

        global_preview_ws_manager()
            .open(
                options,
                move |text| {
                    let _ = tsfn_text.call(text, ThreadsafeFunctionCallMode::NonBlocking);
                },
                move |bytes| {
                    let _ = tsfn_binary.call(bytes.into(), ThreadsafeFunctionCallMode::NonBlocking);
                },
                move |code, reason| {
                    let _ = tsfn_close.call(
                        JsPreviewWsCloseEvent {
                            code: u32::from(code),
                            reason,
                        },
                        ThreadsafeFunctionCallMode::NonBlocking,
                    );
                },
            )
            .map_err(|msg| Error::new(Status::GenericFailure, msg))
    }

    fn resolve(&mut self, _env: Env, output: Self::Output) -> Result<Self::JsValue> {
        Ok(JsPreviewWsOpenedInfo {
            session_id: output.session_id,
            negotiated_protocol: output.negotiated_protocol,
        })
    }
}

#[napi]
pub fn preview_ws_open(
    env: Env,
    options: JsPreviewWsOpenOptions,
    on_text: JsFunction,
    on_binary: JsFunction,
    on_close: JsFunction,
) -> Result<AsyncTask<PreviewWsOpenTask>> {
    if options.port > u32::from(u16::MAX) {
        return Err(Error::new(Status::InvalidArg, "invalid port"));
    }

    let mut tsfn_text: ThreadsafeFunction<String, ErrorStrategy::Fatal> =
        on_text.create_threadsafe_function(0, |ctx| Ok(vec![ctx.value]))?;
    let mut tsfn_binary: ThreadsafeFunction<Buffer, ErrorStrategy::Fatal> =
        on_binary.create_threadsafe_function(0, |ctx| Ok(vec![ctx.value]))?;
    let mut tsfn_close: ThreadsafeFunction<JsPreviewWsCloseEvent, ErrorStrategy::Fatal> =
        on_close.create_threadsafe_function(0, |ctx| Ok(vec![ctx.value]))?;

    let _ = tsfn_text.unref(&env);
    let _ = tsfn_binary.unref(&env);
    let _ = tsfn_close.unref(&env);

    Ok(AsyncTask::new(PreviewWsOpenTask {
        options: Some(PreviewWsOpenOptions {
            port: options.port as u16,
            self_port: options.self_port.unwrap_or(0).min(u32::from(u16::MAX)) as u16,
            upstream_path_and_query: options.upstream_path_and_query,
            protocols: options.protocols.unwrap_or_default(),
            cookie: options.cookie,
            connect_timeout_ms: u64::from(options.connect_timeout_ms.unwrap_or(3000)),
        }),
        tsfn_text: Some(tsfn_text),
        tsfn_binary: Some(tsfn_binary),
        tsfn_close: Some(tsfn_close),
    }))
}

#[napi]
pub fn preview_ws_send_text(session_id: String, text: String) -> bool {
    global_preview_ws_manager().send_text(&session_id, text)
}

#[napi]
pub fn preview_ws_send_binary(session_id: String, data: Buffer) -> bool {
    global_preview_ws_manager().send_binary(&session_id, data.to_vec())
}

#[napi]
pub fn preview_ws_close(session_id: String, code: Option<u32>, reason: Option<String>) -> bool {
    let close_code = code.unwrap_or(1000).min(u32::from(u16::MAX)) as u16;
    global_preview_ws_manager().close(&session_id, close_code, reason.unwrap_or_default())
}

#[napi]
pub fn preview_ws_dispose_all() -> u32 {
    global_preview_ws_manager().dispose_all() as u32
}

#[napi]
pub fn preview_ws_active_count() -> u32 {
    global_preview_ws_manager().active_count() as u32
}

// ============================================================================
// Stage 3: Native Read-Only Git Acceleration via `gix` (gitoxide)
// ============================================================================

#[napi(object)]
pub struct JsGitFileChange {
    pub path: String,
    pub status: String,
    pub staged: bool,
    pub unstaged: bool,
    pub insertions: u32,
    pub deletions: u32,
}

#[napi(object)]
pub struct JsGitStatusReport {
    pub is_repo: bool,
    pub repo_root: Option<String>,
    pub branch: Option<String>,
    pub is_worktree: bool,
    pub ahead: u32,
    pub behind: u32,
    pub files: Vec<JsGitFileChange>,
}

#[napi(object)]
pub struct JsGitDiffFile {
    pub path: String,
    pub status: String,
    pub patch: String,
    pub insertions: u32,
    pub deletions: u32,
}

#[napi(object)]
pub struct JsGitCommitSummary {
    pub hash: String,
    pub short_hash: String,
    pub subject: String,
    pub body: String,
    pub author_name: String,
    pub author_email: String,
    pub authored_at: String,
    pub refs: Vec<String>,
    pub files_changed: u32,
    pub additions: u32,
    pub deletions: u32,
}

#[napi(object)]
pub struct JsGitCommitLogResponse {
    pub is_repo: bool,
    pub branch: Option<String>,
    pub commits: Vec<JsGitCommitSummary>,
}

#[napi(object)]
pub struct JsGitCommitDiffResponse {
    pub commit: JsGitCommitSummary,
    pub files: Vec<JsGitDiffFile>,
}

fn map_diff_file(f: GitDiffFile) -> JsGitDiffFile {
    JsGitDiffFile {
        path: f.path,
        status: f.status,
        patch: f.patch,
        insertions: f.insertions,
        deletions: f.deletions,
    }
}

fn map_commit_summary(c: GitCommitSummary) -> JsGitCommitSummary {
    JsGitCommitSummary {
        hash: c.hash,
        short_hash: c.short_hash,
        subject: c.subject,
        body: c.body,
        author_name: c.author_name,
        author_email: c.author_email,
        authored_at: c.authored_at,
        refs: c.refs,
        files_changed: c.files_changed,
        additions: c.additions,
        deletions: c.deletions,
    }
}

pub struct GitStatusTask {
    cwd: String,
}

impl Task for GitStatusTask {
    type Output = GitStatusReport;
    type JsValue = JsGitStatusReport;

    fn compute(&mut self) -> Result<Self::Output> {
        Ok(core_git_status(Path::new(&self.cwd)))
    }

    fn resolve(&mut self, _env: Env, output: Self::Output) -> Result<Self::JsValue> {
        Ok(JsGitStatusReport {
            is_repo: output.is_repo,
            repo_root: output.repo_root,
            branch: output.branch,
            is_worktree: output.is_worktree,
            ahead: output.ahead,
            behind: output.behind,
            files: output
                .files
                .into_iter()
                .map(|f| JsGitFileChange {
                    path: f.path,
                    status: f.status,
                    staged: f.staged,
                    unstaged: f.unstaged,
                    insertions: f.insertions,
                    deletions: f.deletions,
                })
                .collect(),
        })
    }
}

#[napi]
pub fn git_status(cwd: String) -> AsyncTask<GitStatusTask> {
    AsyncTask::new(GitStatusTask { cwd })
}

pub struct GitWorkingTreeDiffTask {
    cwd: String,
}

impl Task for GitWorkingTreeDiffTask {
    type Output = Vec<GitDiffFile>;
    type JsValue = Vec<JsGitDiffFile>;

    fn compute(&mut self) -> Result<Self::Output> {
        Ok(core_git_working_tree_diff(Path::new(&self.cwd)))
    }

    fn resolve(&mut self, _env: Env, output: Self::Output) -> Result<Self::JsValue> {
        Ok(output.into_iter().map(map_diff_file).collect())
    }
}

#[napi]
pub fn git_working_tree_diff(cwd: String) -> AsyncTask<GitWorkingTreeDiffTask> {
    AsyncTask::new(GitWorkingTreeDiffTask { cwd })
}

pub struct GitCommitLogTask {
    cwd: String,
    limit: usize,
}

impl Task for GitCommitLogTask {
    type Output = GitCommitLogResponse;
    type JsValue = JsGitCommitLogResponse;

    fn compute(&mut self) -> Result<Self::Output> {
        Ok(core_git_commit_log(Path::new(&self.cwd), self.limit))
    }

    fn resolve(&mut self, _env: Env, output: Self::Output) -> Result<Self::JsValue> {
        Ok(JsGitCommitLogResponse {
            is_repo: output.is_repo,
            branch: output.branch,
            commits: output.commits.into_iter().map(map_commit_summary).collect(),
        })
    }
}

#[napi]
pub fn git_commit_log(cwd: String, limit: Option<u32>) -> AsyncTask<GitCommitLogTask> {
    AsyncTask::new(GitCommitLogTask {
        cwd,
        limit: limit.unwrap_or(30) as usize,
    })
}

pub struct GitCommitDiffTask {
    cwd: String,
    sha: String,
}

impl Task for GitCommitDiffTask {
    type Output = GitCommitDiffResponse;
    type JsValue = JsGitCommitDiffResponse;

    fn compute(&mut self) -> Result<Self::Output> {
        core_git_commit_diff(Path::new(&self.cwd), &self.sha)
            .map_err(|msg| Error::new(Status::GenericFailure, msg))
    }

    fn resolve(&mut self, _env: Env, output: Self::Output) -> Result<Self::JsValue> {
        Ok(JsGitCommitDiffResponse {
            commit: map_commit_summary(output.commit),
            files: output.files.into_iter().map(map_diff_file).collect(),
        })
    }
}

#[napi]
pub fn git_commit_diff(cwd: String, sha: String) -> AsyncTask<GitCommitDiffTask> {
    AsyncTask::new(GitCommitDiffTask { cwd, sha })
}

pub struct GitListBranchesTask {
    cwd: String,
}

impl Task for GitListBranchesTask {
    type Output = Vec<String>;
    type JsValue = Vec<String>;

    fn compute(&mut self) -> Result<Self::Output> {
        Ok(core_git_list_branches(Path::new(&self.cwd)))
    }

    fn resolve(&mut self, _env: Env, output: Self::Output) -> Result<Self::JsValue> {
        Ok(output)
    }
}

#[napi]
pub fn git_list_branches(cwd: String) -> AsyncTask<GitListBranchesTask> {
    AsyncTask::new(GitListBranchesTask { cwd })
}

// ============================================================================
// Stage 4: Voice PCM / DSP / Pure-Rust Opus Acceleration (`rusty-opus`)
// ============================================================================

#[napi(object)]
pub struct JsPcmAnalysis {
    pub samples: u32,
    pub duration_ms: f64,
    pub rms: f64,
    pub peak: f64,
    pub db_fs: f64,
    pub is_speech: bool,
    pub clipped_samples: u32,
}

#[napi(object)]
pub struct JsVoiceSessionOptions {
    pub codec: Option<String>,
    pub uplink_input_rate: Option<u32>,
    pub downlink_rate: Option<u32>,
    pub opus_bitrate: Option<u32>,
    pub enable_dsp: Option<bool>,
    pub vad_threshold_db: Option<f64>,
}

#[napi(object)]
pub struct JsVoiceSessionOpenedInfo {
    pub session_id: String,
    pub codec: String,
    pub uplink_input_rate: u32,
    pub uplink_output_rate: u32,
    pub downlink_rate: u32,
    pub opus_bitrate: u32,
    pub opus_frame_ms: u32,
    pub dsp_enabled: bool,
}

#[napi(object)]
pub struct JsVoiceUplinkResult {
    #[napi(js_name = "pcm16k")]
    pub pcm16k: Buffer,
    pub rms: f64,
    pub peak: f64,
    pub db_fs: f64,
    pub speech_active: bool,
    pub duration_ms: f64,
}

#[napi(object)]
pub struct JsVoiceDownlinkResult {
    pub packets: Vec<Buffer>,
    pub rms: f64,
    pub peak: f64,
    pub duration_ms: f64,
}

#[napi]
pub fn voice_pcm_analyze(
    pcm: Buffer,
    sample_rate: Option<u32>,
    vad_threshold_db: Option<f64>,
) -> JsPcmAnalysis {
    let res = core_pcm_analyze(
        pcm.as_ref(),
        sample_rate.unwrap_or(HUB_UPLINK_SAMPLE_RATE),
        vad_threshold_db.unwrap_or(-42.0),
    );
    JsPcmAnalysis {
        samples: res.samples,
        duration_ms: res.duration_ms,
        rms: res.rms,
        peak: res.peak,
        db_fs: res.db_fs,
        is_speech: res.is_speech,
        clipped_samples: res.clipped_samples,
    }
}

#[napi]
pub fn voice_pcm_resample(pcm: Buffer, from_rate: u32, to_rate: u32) -> Buffer {
    core_pcm_resample(pcm.as_ref(), from_rate, to_rate).into()
}

#[napi]
pub fn voice_opus_encode_frame(
    pcm: Buffer,
    sample_rate: u32,
    bitrate_bps: Option<u32>,
) -> Result<Buffer> {
    core_opus_encode_frame(
        pcm.as_ref(),
        sample_rate,
        bitrate_bps.unwrap_or(DEFAULT_OPUS_BITRATE_BPS),
    )
    .map(Into::into)
    .map_err(|msg| Error::new(Status::GenericFailure, msg))
}

#[napi]
pub fn voice_opus_decode_frame(opus: Buffer, sample_rate: u32) -> Result<Buffer> {
    core_opus_decode_frame(opus.as_ref(), sample_rate)
        .map(Into::into)
        .map_err(|msg| Error::new(Status::GenericFailure, msg))
}

#[napi]
pub fn voice_session_open(
    options: Option<JsVoiceSessionOptions>,
) -> Result<JsVoiceSessionOpenedInfo> {
    let cfg = options.map_or_else(VoicePipelineConfig::default, |o| VoicePipelineConfig {
        codec: VoiceCodec::parse(o.codec.as_deref()),
        uplink_input_rate: o.uplink_input_rate.unwrap_or(HUB_UPLINK_SAMPLE_RATE),
        downlink_rate: o.downlink_rate.unwrap_or(HUB_DOWNLINK_SAMPLE_RATE),
        opus_bitrate: o.opus_bitrate.unwrap_or(DEFAULT_OPUS_BITRATE_BPS),
        enable_dsp: o.enable_dsp.unwrap_or(false),
        vad_threshold_db: o.vad_threshold_db.unwrap_or(-42.0),
    });

    let opened = global_voice_manager()
        .open(cfg)
        .map_err(|msg| Error::new(Status::GenericFailure, msg))?;

    Ok(JsVoiceSessionOpenedInfo {
        session_id: opened.session_id,
        codec: opened.codec,
        uplink_input_rate: opened.uplink_input_rate,
        uplink_output_rate: opened.uplink_output_rate,
        downlink_rate: opened.downlink_rate,
        opus_bitrate: opened.opus_bitrate,
        opus_frame_ms: opened.opus_frame_ms,
        dsp_enabled: opened.dsp_enabled,
    })
}

#[napi]
pub fn voice_session_process_uplink(
    session_id: String,
    chunk: Buffer,
) -> Result<JsVoiceUplinkResult> {
    let res = global_voice_manager()
        .process_uplink(&session_id, chunk.as_ref())
        .map_err(|msg| Error::new(Status::GenericFailure, msg))?;
    Ok(JsVoiceUplinkResult {
        pcm16k: res.pcm16k.into(),
        rms: res.rms,
        peak: res.peak,
        db_fs: res.db_fs,
        speech_active: res.speech_active,
        duration_ms: res.duration_ms,
    })
}

#[napi]
pub fn voice_session_process_downlink(
    session_id: String,
    pcm: Buffer,
) -> Result<JsVoiceDownlinkResult> {
    let res = global_voice_manager()
        .process_downlink(&session_id, pcm.as_ref())
        .map_err(|msg| Error::new(Status::GenericFailure, msg))?;
    Ok(JsVoiceDownlinkResult {
        packets: res.packets.into_iter().map(Into::into).collect(),
        rms: res.rms,
        peak: res.peak,
        duration_ms: res.duration_ms,
    })
}

#[napi]
pub fn voice_session_reset_downlink(session_id: String) -> bool {
    global_voice_manager().reset_downlink(&session_id)
}

#[napi]
pub fn voice_session_flush_downlink(session_id: String) -> Result<Vec<Buffer>> {
    global_voice_manager()
        .flush_downlink(&session_id)
        .map(|list| list.into_iter().map(Into::into).collect())
        .map_err(|msg| Error::new(Status::GenericFailure, msg))
}

#[napi]
pub fn voice_session_close(session_id: String) -> bool {
    global_voice_manager().close(&session_id)
}

#[napi]
pub fn voice_session_dispose_all() -> u32 {
    global_voice_manager().dispose_all() as u32
}

#[napi]
pub fn voice_session_active_count() -> u32 {
    global_voice_manager().active_count() as u32
}

// ============================================================================
// Stage 5: Native Parallel Directory Scanner & Workspace File Watcher (notify)
// ============================================================================

#[napi(object)]
pub struct JsDirStat {
    pub path: String,
    pub name: String,
    pub bytes: f64,
    pub file_count: f64,
    pub dir_count: f64,
    pub max_mtime_ms: f64,
}

impl From<DirStatResult> for JsDirStat {
    fn from(r: DirStatResult) -> Self {
        Self {
            path: r.path,
            name: r.name,
            bytes: r.bytes as f64,
            file_count: r.file_count as f64,
            dir_count: r.dir_count as f64,
            max_mtime_ms: r.max_mtime_ms,
        }
    }
}

#[napi(object)]
pub struct JsFsWatchOptions {
    pub root: String,
    pub debounce_ms: Option<u32>,
    pub max_paths_per_event: Option<u32>,
}

#[napi(object)]
pub struct JsFsWatchOpenedInfo {
    pub watch_id: String,
    pub root: String,
    pub watched_dir_count: u32,
}

#[napi(object)]
pub struct JsFsWatchEvent {
    pub watch_id: String,
    pub root: String,
    pub changed_paths: Vec<String>,
    pub git_changed: bool,
    pub overflow: bool,
}

impl From<FsWatchEvent> for JsFsWatchEvent {
    fn from(ev: FsWatchEvent) -> Self {
        Self {
            watch_id: ev.watch_id,
            root: ev.root,
            changed_paths: ev.changed_paths,
            git_changed: ev.git_changed,
            overflow: ev.overflow,
        }
    }
}

#[napi]
pub fn fs_stat_dir(dir_path: String, max_depth: Option<u32>) -> JsDirStat {
    core_stat_dir_tree(Path::new(&dir_path), max_depth.map(|d| d as usize)).into()
}

pub struct FsStatDirTask {
    dir_path: String,
    max_depth: Option<usize>,
}

impl Task for FsStatDirTask {
    type Output = DirStatResult;
    type JsValue = JsDirStat;

    fn compute(&mut self) -> Result<Self::Output> {
        Ok(core_stat_dir_tree(Path::new(&self.dir_path), self.max_depth))
    }

    fn resolve(&mut self, _env: Env, output: Self::Output) -> Result<Self::JsValue> {
        Ok(output.into())
    }
}

#[napi]
pub fn fs_stat_dir_async(
    dir_path: String,
    max_depth: Option<u32>,
) -> AsyncTask<FsStatDirTask> {
    AsyncTask::new(FsStatDirTask {
        dir_path,
        max_depth: max_depth.map(|d| d as usize),
    })
}

#[napi]
pub fn fs_stat_subdirs(parent_dir: String, max_depth: Option<u32>) -> Vec<JsDirStat> {
    core_stat_subdirs_parallel(Path::new(&parent_dir), max_depth.map(|d| d as usize))
        .into_iter()
        .map(Into::into)
        .collect()
}

pub struct FsStatSubdirsTask {
    parent_dir: String,
    max_depth: Option<usize>,
}

impl Task for FsStatSubdirsTask {
    type Output = Vec<DirStatResult>;
    type JsValue = Vec<JsDirStat>;

    fn compute(&mut self) -> Result<Self::Output> {
        Ok(core_stat_subdirs_parallel(
            Path::new(&self.parent_dir),
            self.max_depth,
        ))
    }

    fn resolve(&mut self, _env: Env, output: Self::Output) -> Result<Self::JsValue> {
        Ok(output.into_iter().map(Into::into).collect())
    }
}

#[napi]
pub fn fs_stat_subdirs_async(
    parent_dir: String,
    max_depth: Option<u32>,
) -> AsyncTask<FsStatSubdirsTask> {
    AsyncTask::new(FsStatSubdirsTask {
        parent_dir,
        max_depth: max_depth.map(|d| d as usize),
    })
}

#[napi]
pub fn fs_watch_open(
    env: Env,
    options: JsFsWatchOptions,
    on_event: JsFunction,
) -> Result<JsFsWatchOpenedInfo> {
    let mut tsfn: ThreadsafeFunction<JsFsWatchEvent, ErrorStrategy::Fatal> =
        on_event.create_threadsafe_function(0, |ctx| Ok(vec![ctx.value]))?;
    let _ = tsfn.unref(&env);

    let opened = global_fs_watch_manager()
        .open(
            FsWatchOptions {
                root: options.root,
                debounce_ms: options.debounce_ms.map(u64::from),
                max_paths_per_event: options.max_paths_per_event.map(|n| n as usize),
            },
            move |ev| {
                let _ = tsfn.call(ev.into(), ThreadsafeFunctionCallMode::NonBlocking);
            },
        )
        .map_err(|msg| Error::new(Status::GenericFailure, msg))?;

    Ok(JsFsWatchOpenedInfo {
        watch_id: opened.watch_id,
        root: opened.root,
        watched_dir_count: opened.watched_dir_count,
    })
}

#[napi]
pub fn fs_watch_close(watch_id: String) -> bool {
    global_fs_watch_manager().close(&watch_id)
}

#[napi]
pub fn fs_watch_dispose_all() -> u32 {
    global_fs_watch_manager().dispose_all() as u32
}

#[napi]
pub fn fs_watch_active_count() -> u32 {
    global_fs_watch_manager().active_count() as u32
}

// ============================================================================
// Stage 6: Native WHATWG HTML5 Web Parser (html5ever / scraper)
// ============================================================================

#[napi(object)]
pub struct JsParsedWebLink {
    pub text: String,
    pub url: String,
}

impl From<ParsedWebLink> for JsParsedWebLink {
    fn from(link: ParsedWebLink) -> Self {
        Self {
            text: link.text,
            url: link.url,
        }
    }
}

#[napi(object)]
pub struct JsParsedHtmlResult {
    pub title: String,
    pub site_name: String,
    pub description: String,
    pub author: String,
    pub published_at: String,
    pub image_url: String,
    pub lang: String,
    pub excerpt: String,
    pub markdown: String,
    pub headings: Vec<String>,
    pub links: Vec<JsParsedWebLink>,
    pub char_count: u32,
    pub word_count: u32,
    pub reading_minutes: u32,
    pub truncated: bool,
}

impl From<ParsedHtmlResult> for JsParsedHtmlResult {
    fn from(r: ParsedHtmlResult) -> Self {
        Self {
            title: r.title,
            site_name: r.site_name,
            description: r.description,
            author: r.author,
            published_at: r.published_at,
            image_url: r.image_url,
            lang: r.lang,
            excerpt: r.excerpt,
            markdown: r.markdown,
            headings: r.headings,
            links: r.links.into_iter().map(Into::into).collect(),
            char_count: r.char_count,
            word_count: r.word_count,
            reading_minutes: r.reading_minutes,
            truncated: r.truncated,
        }
    }
}

#[napi]
pub fn web_parse_html(
    html: String,
    base_url: String,
    max_chars: Option<u32>,
) -> JsParsedHtmlResult {
    core_parse_html_document(&html, &base_url, max_chars.map(|n| n as usize)).into()
}

pub struct WebParseHtmlTask {
    html: String,
    base_url: String,
    max_chars: Option<usize>,
}

impl Task for WebParseHtmlTask {
    type Output = ParsedHtmlResult;
    type JsValue = JsParsedHtmlResult;

    fn compute(&mut self) -> Result<Self::Output> {
        Ok(core_parse_html_document(
            &self.html,
            &self.base_url,
            self.max_chars,
        ))
    }

    fn resolve(&mut self, _env: Env, output: Self::Output) -> Result<Self::JsValue> {
        Ok(output.into())
    }
}

#[napi]
pub fn web_parse_html_async(
    html: String,
    base_url: String,
    max_chars: Option<u32>,
) -> AsyncTask<WebParseHtmlTask> {
    AsyncTask::new(WebParseHtmlTask {
        html,
        base_url,
        max_chars: max_chars.map(|n| n as usize),
    })
}

// ============================================================================
// Stage 7A: Native Antigravity Log Scanner & Telemetry Reader (`rusqlite`)
// ============================================================================

#[napi(object)]
pub struct JsAgyLogRootTarget {
    pub root_dir: String,
    pub agy_account_id: Option<String>,
}

#[napi(object)]
pub struct JsAgyLogCursorInput {
    pub file_path: String,
    pub size: f64,
    pub mtime_ns: String,
}

#[napi(object)]
pub struct JsAgyConversationSummary {
    pub title: Option<String>,
    pub workspace_name: Option<String>,
    pub root_conversation_id: Option<String>,
}

#[napi(object)]
pub struct JsAgyLogLedgerRow {
    pub message_id: String,
    pub agy_session_id: String,
    pub thread_title: String,
    pub agy_account: Option<String>,
    pub model_id: Option<String>,
    pub input_tokens: f64,
    pub cached_tokens: f64,
    pub cache_write_tokens: f64,
    pub thinking_tokens: f64,
    pub response_tokens: f64,
    pub output_tokens: f64,
    pub created_at: String,
}

impl From<AgyLogLedgerRow> for JsAgyLogLedgerRow {
    fn from(r: AgyLogLedgerRow) -> Self {
        Self {
            message_id: r.message_id,
            agy_session_id: r.agy_session_id,
            thread_title: r.thread_title,
            agy_account: r.agy_account,
            model_id: r.model_id,
            input_tokens: r.input_tokens as f64,
            cached_tokens: r.cached_tokens as f64,
            cache_write_tokens: r.cache_write_tokens as f64,
            thinking_tokens: r.thinking_tokens as f64,
            response_tokens: r.response_tokens as f64,
            output_tokens: r.output_tokens as f64,
            created_at: r.created_at,
        }
    }
}

#[napi(object)]
pub struct JsAgyLogFileBatch {
    pub file_path: String,
    pub size: f64,
    pub mtime_ns: String,
    pub rows: Vec<JsAgyLogLedgerRow>,
}

impl From<AgyLogFileBatch> for JsAgyLogFileBatch {
    fn from(b: AgyLogFileBatch) -> Self {
        Self {
            file_path: b.file_path,
            size: b.size as f64,
            mtime_ns: b.mtime_ns,
            rows: b.rows.into_iter().map(Into::into).collect(),
        }
    }
}

#[napi(object)]
pub struct JsAgyLogScanResult {
    pub scanned_files: u32,
    pub skipped_files: u32,
    pub batches: Vec<JsAgyLogFileBatch>,
}

impl From<AgyLogScanResult> for JsAgyLogScanResult {
    fn from(r: AgyLogScanResult) -> Self {
        Self {
            scanned_files: r.scanned_files,
            skipped_files: r.skipped_files,
            batches: r.batches.into_iter().map(Into::into).collect(),
        }
    }
}

#[napi(object)]
pub struct JsContextBreakdownCategory {
    pub id: String,
    pub label: String,
    pub tokens: f64,
}

impl From<ContextBreakdownCategory> for JsContextBreakdownCategory {
    fn from(c: ContextBreakdownCategory) -> Self {
        Self {
            id: c.id,
            label: c.label,
            tokens: c.tokens as f64,
        }
    }
}

#[napi(object)]
pub struct JsAgyStepTelemetry {
    pub step_index: u32,
    pub is_compaction: bool,
    pub model: Option<String>,
    pub input_tokens: f64,
    pub cache_read_tokens: f64,
    pub output_tokens: f64,
    pub thinking_tokens: f64,
    pub response_tokens: f64,
    pub ttft_ms: Option<f64>,
    pub streaming_ms: Option<f64>,
    pub speed_tps: Option<f64>,
    pub max_context_tokens: f64,
    pub estimated_context_used: f64,
    pub breakdown: Vec<JsContextBreakdownCategory>,
}

impl From<AgyStepTelemetry> for JsAgyStepTelemetry {
    fn from(t: AgyStepTelemetry) -> Self {
        Self {
            step_index: t.step_index,
            is_compaction: t.is_compaction,
            model: t.model,
            input_tokens: t.input_tokens as f64,
            cache_read_tokens: t.cache_read_tokens as f64,
            output_tokens: t.output_tokens as f64,
            thinking_tokens: t.thinking_tokens as f64,
            response_tokens: t.response_tokens as f64,
            ttft_ms: t.ttft_ms,
            streaming_ms: t.streaming_ms,
            speed_tps: t.speed_tps,
            max_context_tokens: t.max_context_tokens as f64,
            estimated_context_used: t.estimated_context_used as f64,
            breakdown: t.breakdown.into_iter().map(Into::into).collect(),
        }
    }
}

#[napi(object)]
pub struct JsAgyCompactionInfo {
    pub step_index: u32,
    pub tokens_before: Option<f64>,
    pub tokens_after: Option<f64>,
    pub summary_excerpt: Option<String>,
}

impl From<AgyCompactionInfo> for JsAgyCompactionInfo {
    fn from(c: AgyCompactionInfo) -> Self {
        Self {
            step_index: c.step_index,
            tokens_before: c.tokens_before.map(|v| v as f64),
            tokens_after: c.tokens_after.map(|v| v as f64),
            summary_excerpt: c.summary_excerpt,
        }
    }
}

pub struct AgyLogScanTask {
    roots: Vec<AgyLogRootTarget>,
    cursors: Vec<AgyLogCursorInput>,
}

impl Task for AgyLogScanTask {
    type Output = AgyLogScanResult;
    type JsValue = JsAgyLogScanResult;

    fn compute(&mut self) -> Result<Self::Output> {
        Ok(core_agy_log_scan_incremental(&self.roots, &self.cursors))
    }

    fn resolve(&mut self, _env: Env, output: Self::Output) -> Result<Self::JsValue> {
        Ok(output.into())
    }
}

#[napi]
pub fn agy_log_scan_incremental_async(
    roots: Vec<JsAgyLogRootTarget>,
    cursors: Vec<JsAgyLogCursorInput>,
) -> AsyncTask<AgyLogScanTask> {
    let core_roots = roots
        .into_iter()
        .map(|r| AgyLogRootTarget {
            root_dir: r.root_dir,
            agy_account_id: r.agy_account_id,
        })
        .collect();
    let core_cursors = cursors
        .into_iter()
        .filter_map(|c| {
            if !c.size.is_finite() || c.size < 0.0 {
                return None;
            }
            Some(AgyLogCursorInput {
                file_path: c.file_path,
                size: c.size.trunc() as u64,
                mtime_ns: c.mtime_ns,
            })
        })
        .collect();
    AsyncTask::new(AgyLogScanTask {
        roots: core_roots,
        cursors: core_cursors,
    })
}

#[napi]
pub fn agy_log_extract_db_rows(
    file: String,
    session_id: String,
    agy_account_id: Option<String>,
    fallback_at_ms: Option<f64>,
    summary: Option<JsAgyConversationSummary>,
) -> Option<Vec<JsAgyLogLedgerRow>> {
    let fallback_ms = fallback_at_ms
        .filter(|v| v.is_finite())
        .map(|v| v.trunc() as i64)
        .unwrap_or_else(now_utc_ms);
    let core_summary = summary.map(|s| AgyConversationSummary {
        title: s.title,
        workspace_name: s.workspace_name,
        root_conversation_id: s.root_conversation_id,
    });
    core_agy_log_extract_db_rows(
        Path::new(&file),
        &session_id,
        agy_account_id.as_deref(),
        fallback_ms,
        core_summary.as_ref(),
    )
    .map(|rows| rows.into_iter().map(Into::into).collect())
}

pub struct AgyTelemetryReadLatestTask {
    home_path: String,
    session_id: String,
    profile_dir: Option<String>,
}

impl Task for AgyTelemetryReadLatestTask {
    type Output = Option<AgyStepTelemetry>;
    type JsValue = Option<JsAgyStepTelemetry>;

    fn compute(&mut self) -> Result<Self::Output> {
        Ok(core_agy_telemetry_read_latest(
            &self.home_path,
            &self.session_id,
            self.profile_dir.as_deref(),
        ))
    }

    fn resolve(&mut self, _env: Env, output: Self::Output) -> Result<Self::JsValue> {
        Ok(output.map(Into::into))
    }
}

#[napi]
pub fn agy_telemetry_read_latest_async(
    home_path: String,
    session_id: String,
    profile_dir: Option<String>,
) -> AsyncTask<AgyTelemetryReadLatestTask> {
    AsyncTask::new(AgyTelemetryReadLatestTask {
        home_path,
        session_id,
        profile_dir,
    })
}

pub struct AgyTelemetryReadCompactionTask {
    home_path: String,
    session_id: String,
    profile_dir: Option<String>,
    min_step_index: Option<i64>,
}

impl Task for AgyTelemetryReadCompactionTask {
    type Output = Option<AgyCompactionInfo>;
    type JsValue = Option<JsAgyCompactionInfo>;

    fn compute(&mut self) -> Result<Self::Output> {
        Ok(core_agy_telemetry_read_compaction(
            &self.home_path,
            &self.session_id,
            self.profile_dir.as_deref(),
            self.min_step_index,
        ))
    }

    fn resolve(&mut self, _env: Env, output: Self::Output) -> Result<Self::JsValue> {
        Ok(output.map(Into::into))
    }
}

#[napi]
pub fn agy_telemetry_read_compaction_async(
    home_path: String,
    session_id: String,
    profile_dir: Option<String>,
    min_step_index: Option<i32>,
) -> AsyncTask<AgyTelemetryReadCompactionTask> {
    AsyncTask::new(AgyTelemetryReadCompactionTask {
        home_path,
        session_id,
        profile_dir,
        min_step_index: min_step_index.map(i64::from),
    })
}

pub struct AgyTelemetryReadWorkspacePathsTask {
    profile_dir: Option<String>,
    session_id: String,
    home_path: Option<String>,
}

impl Task for AgyTelemetryReadWorkspacePathsTask {
    type Output = Option<Vec<String>>;
    type JsValue = Option<Vec<String>>;

    fn compute(&mut self) -> Result<Self::Output> {
        Ok(core_agy_telemetry_read_workspace_paths(
            self.profile_dir.as_deref(),
            &self.session_id,
            self.home_path.as_deref(),
        ))
    }

    fn resolve(&mut self, _env: Env, output: Self::Output) -> Result<Self::JsValue> {
        Ok(output)
    }
}

#[napi]
pub fn agy_telemetry_read_workspace_paths_async(
    profile_dir: Option<String>,
    session_id: String,
    home_path: Option<String>,
) -> AsyncTask<AgyTelemetryReadWorkspacePathsTask> {
    AsyncTask::new(AgyTelemetryReadWorkspacePathsTask {
        profile_dir,
        session_id,
        home_path,
    })
}
