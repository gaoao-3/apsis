use notify::{Event, EventKind, RecommendedWatcher, RecursiveMode, Watcher};
use std::collections::{BTreeSet, HashMap};
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, AtomicUsize, Ordering};
use std::sync::{mpsc, Arc, Mutex};
use std::thread::{self, JoinHandle};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

const DEFAULT_STAT_MAX_DEPTH: usize = 5;
const DEFAULT_DEBOUNCE_MS: u64 = 250;
const MIN_DEBOUNCE_MS: u64 = 50;
const MAX_DEBOUNCE_MS: u64 = 5_000;
const DEFAULT_MAX_PATHS_PER_EVENT: usize = 64;
#[cfg(target_os = "linux")]
const MAX_LINUX_WATCHED_DIRS: usize = 4_096;

/// Noise directories never watched or surfaced by workspace file watchers.
const IGNORED_WATCH_DIRS: &[&str] = &[
    "node_modules",
    "target",
    "dist",
    "build",
    ".gradle",
    ".next",
    ".nuxt",
    ".vite",
    ".turbo",
    ".parcel-cache",
    "__pycache__",
    ".pytest_cache",
    ".mypy_cache",
    ".ruff_cache",
    ".cache",
    ".idea",
    ".vscode",
    ".codegraph",
    ".svelte-kit",
    ".output",
    "Pods",
    "DerivedData",
];

// ============================================================================
// Part 1: High-Speed Parallel Directory Size & Mtime Scanner
// ============================================================================

#[derive(Debug, Clone, PartialEq)]
pub struct DirStatResult {
    pub path: String,
    pub name: String,
    pub bytes: u64,
    pub file_count: u64,
    pub dir_count: u64,
    pub max_mtime_ms: f64,
}

fn system_time_to_ms(st: SystemTime) -> f64 {
    match st.duration_since(UNIX_EPOCH) {
        Ok(d) => d.as_secs_f64() * 1000.0,
        Err(_) => 0.0,
    }
}

fn metadata_mtime_ms(meta: &fs::Metadata) -> f64 {
    meta.modified().map(system_time_to_ms).unwrap_or(0.0)
}

fn walk_dir_tree_iterative(root: &Path, max_depth: usize) -> (u64, u64, u64, f64) {
    let root_meta = match fs::symlink_metadata(root) {
        Ok(m) if !m.file_type().is_symlink() => m,
        _ => return (0, 0, 0, 0.0),
    };

    if root_meta.is_file() {
        return (root_meta.len(), 1, 0, metadata_mtime_ms(&root_meta));
    }
    if !root_meta.is_dir() {
        return (0, 0, 0, 0.0);
    }

    let mut total_bytes: u64 = 0;
    let mut file_count: u64 = 0;
    let mut dir_count: u64 = 0;
    let mut max_mtime_ms: f64 = metadata_mtime_ms(&root_meta);

    // Match TS `dirSizeAndMtime(targetDir, depth = 0)` semantics:
    // depth 0..=max_depth are inspected; subdirs whose next depth > max_depth are skipped.
    let mut stack: Vec<(PathBuf, usize)> = vec![(root.to_path_buf(), 0)];
    while let Some((cur_dir, depth)) = stack.pop() {
        if depth > max_depth {
            continue;
        }
        let entries = match fs::read_dir(&cur_dir) {
            Ok(rd) => rd,
            Err(_) => continue,
        };
        for entry in entries.flatten() {
            let ftype = match entry.file_type() {
                Ok(t) => t,
                Err(_) => continue,
            };
            if ftype.is_symlink() {
                continue;
            }
            let full = entry.path();
            if ftype.is_file() {
                if let Ok(meta) = entry.metadata() {
                    total_bytes = total_bytes.saturating_add(meta.len());
                    file_count = file_count.saturating_add(1);
                    let mt = metadata_mtime_ms(&meta);
                    if mt > max_mtime_ms {
                        max_mtime_ms = mt;
                    }
                }
            } else if ftype.is_dir() {
                dir_count = dir_count.saturating_add(1);
                if let Ok(meta) = entry.metadata() {
                    let mt = metadata_mtime_ms(&meta);
                    if mt > max_mtime_ms {
                        max_mtime_ms = mt;
                    }
                }
                if depth < max_depth {
                    stack.push((full, depth + 1));
                }
            }
        }
    }

    (total_bytes, file_count, dir_count, max_mtime_ms)
}

/// Computes total size, file/dir counts, and newest mtime (ms) of a single directory tree.
/// Skips symlinks and respects `max_depth` (default 5).
pub fn stat_dir_tree(target_dir: &Path, max_depth: Option<usize>) -> DirStatResult {
    let depth = max_depth.unwrap_or(DEFAULT_STAT_MAX_DEPTH).min(64);
    let (bytes, file_count, dir_count, max_mtime_ms) = walk_dir_tree_iterative(target_dir, depth);
    let name = target_dir
        .file_name()
        .and_then(|s| s.to_str())
        .unwrap_or("")
        .to_string();
    DirStatResult {
        path: target_dir.to_string_lossy().into_owned(),
        name,
        bytes,
        file_count,
        dir_count,
        max_mtime_ms,
    }
}

/// Scans all direct non-symlink subdirectories of `parent_dir` in parallel across a bounded
/// worker pool (up to 8 threads), returning one `DirStatResult` per child directory.
/// Ideal for scanning `~/.gemini/antigravity-cli/brain/<uuid>/` with hundreds of sessions.
pub fn stat_subdirs_parallel(parent_dir: &Path, max_depth: Option<usize>) -> Vec<DirStatResult> {
    let depth = max_depth.unwrap_or(DEFAULT_STAT_MAX_DEPTH).min(64);
    let entries = match fs::read_dir(parent_dir) {
        Ok(rd) => rd,
        Err(_) => return Vec::new(),
    };

    let mut subdirs: Vec<(String, PathBuf)> = Vec::new();
    for entry in entries.flatten() {
        let ftype = match entry.file_type() {
            Ok(t) => t,
            Err(_) => continue,
        };
        if !ftype.is_dir() || ftype.is_symlink() {
            continue;
        }
        let name = entry.file_name().to_string_lossy().into_owned();
        subdirs.push((name, entry.path()));
    }

    if subdirs.is_empty() {
        return Vec::new();
    }

    // Small directory sets finish faster inline without spawning worker threads.
    if subdirs.len() <= 4 {
        return subdirs
            .into_iter()
            .map(|(name, p)| {
                let (bytes, file_count, dir_count, max_mtime_ms) =
                    walk_dir_tree_iterative(&p, depth);
                DirStatResult {
                    path: p.to_string_lossy().into_owned(),
                    name,
                    bytes,
                    file_count,
                    dir_count,
                    max_mtime_ms,
                }
            })
            .collect();
    }

    let hw_threads = thread::available_parallelism()
        .map(|n| n.get())
        .unwrap_or(4);
    let worker_count = hw_threads.clamp(2, 8).min(subdirs.len());
    let next_idx = AtomicUsize::new(0);
    let results: Vec<Mutex<Option<DirStatResult>>> =
        (0..subdirs.len()).map(|_| Mutex::new(None)).collect();

    thread::scope(|scope| {
        for _ in 0..worker_count {
            let next_ref = &next_idx;
            let subdirs_ref = &subdirs;
            let results_ref = &results;
            scope.spawn(move || loop {
                let i = next_ref.fetch_add(1, Ordering::Relaxed);
                if i >= subdirs_ref.len() {
                    break;
                }
                let (ref name, ref p) = subdirs_ref[i];
                let (bytes, file_count, dir_count, max_mtime_ms) =
                    walk_dir_tree_iterative(p, depth);
                let item = DirStatResult {
                    path: p.to_string_lossy().into_owned(),
                    name: name.clone(),
                    bytes,
                    file_count,
                    dir_count,
                    max_mtime_ms,
                };
                if let Ok(mut slot) = results_ref[i].lock() {
                    *slot = Some(item);
                }
            });
        }
    });

    results
        .into_iter()
        .filter_map(|slot| slot.into_inner().ok().flatten())
        .collect()
}

// ============================================================================
// Part 2: Native Workspace File Watcher (notify + debounced batching)
// ============================================================================

#[derive(Debug, Clone)]
pub struct FsWatchOptions {
    pub root: String,
    pub debounce_ms: Option<u64>,
    pub max_paths_per_event: Option<usize>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct FsWatchOpenedInfo {
    pub watch_id: String,
    pub root: String,
    pub watched_dir_count: u32,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct FsWatchEvent {
    pub watch_id: String,
    pub root: String,
    pub changed_paths: Vec<String>,
    pub git_changed: bool,
    pub overflow: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum WatchPathDisposition {
    Ignore,
    WorkspaceFile,
    GitMeta,
}

fn is_ignored_dir_segment(segment: &str) -> bool {
    IGNORED_WATCH_DIRS.contains(&segment)
}

fn is_ignored_file_name(file_name: &str) -> bool {
    file_name == ".DS_Store"
        || file_name == "Thumbs.db"
        || file_name.ends_with(".swp")
        || file_name.ends_with(".swo")
        || file_name.ends_with(".swx")
        || file_name.ends_with('~')
        || file_name.ends_with(".tmp")
        || (file_name.starts_with('#') && file_name.ends_with('#'))
}

/// Classifies a normalized POSIX relative path inside a watched workspace root.
pub fn classify_watch_rel_path(rel_posix: &str) -> WatchPathDisposition {
    let trimmed = rel_posix.trim().trim_start_matches("./").trim_matches('/');
    if trimmed.is_empty() {
        return WatchPathDisposition::Ignore;
    }

    let segments: Vec<&str> = trimmed.split('/').filter(|s| !s.is_empty()).collect();
    if segments.is_empty() {
        return WatchPathDisposition::Ignore;
    }

    if segments[0] == ".git" {
        if segments.len() == 1 {
            return WatchPathDisposition::Ignore;
        }
        let last = *segments.last().unwrap_or(&"");
        if last.ends_with(".lock") {
            return WatchPathDisposition::Ignore;
        }
        let second = segments[1];
        if second == "HEAD"
            || second == "index"
            || second == "packed-refs"
            || second == "MERGE_HEAD"
            || second == "REBASE_HEAD"
            || second == "CHERRY_PICK_HEAD"
            || second == "COMMIT_EDITMSG"
            || second == "refs"
        {
            return WatchPathDisposition::GitMeta;
        }
        return WatchPathDisposition::Ignore;
    }

    for &seg in &segments {
        if is_ignored_dir_segment(seg) {
            return WatchPathDisposition::Ignore;
        }
    }

    if let Some(&last) = segments.last() {
        if is_ignored_file_name(last) {
            return WatchPathDisposition::Ignore;
        }
    }

    WatchPathDisposition::WorkspaceFile
}

fn path_to_rel_posix(root: &Path, abs: &Path) -> Option<String> {
    let rel = abs.strip_prefix(root).ok()?;
    let mut parts = Vec::new();
    for comp in rel.components() {
        let s = comp.as_os_str().to_str()?;
        if !s.is_empty() && s != "." {
            parts.push(s);
        }
    }
    if parts.is_empty() {
        None
    } else {
        Some(parts.join("/"))
    }
}

fn should_watch_event_kind(kind: &EventKind) -> bool {
    !matches!(kind, EventKind::Access(_))
}

#[cfg(target_os = "linux")]
fn register_linux_dirs_selectively(
    watcher: &mut RecommendedWatcher,
    root: &Path,
    start_dir: &Path,
    watched_count: &mut u32,
) {
    let mut stack = vec![start_dir.to_path_buf()];
    while let Some(dir) = stack.pop() {
        if (*watched_count as usize) >= MAX_LINUX_WATCHED_DIRS {
            break;
        }
        if watcher.watch(&dir, RecursiveMode::NonRecursive).is_ok() {
            *watched_count = watched_count.saturating_add(1);
        } else {
            continue;
        }

        let entries = match fs::read_dir(&dir) {
            Ok(rd) => rd,
            Err(_) => continue,
        };
        for entry in entries.flatten() {
            let ftype = match entry.file_type() {
                Ok(t) => t,
                Err(_) => continue,
            };
            if !ftype.is_dir() || ftype.is_symlink() {
                continue;
            }
            let name = entry.file_name();
            let name_str = name.to_string_lossy();
            let child_path = entry.path();

            if dir == root && name_str == ".git" {
                // Only watch `.git`, `.git/refs`, `.git/refs/heads`, `.git/refs/remotes` — never `.git/objects`.
                let _ = watcher.watch(&child_path, RecursiveMode::NonRecursive);
                *watched_count = watched_count.saturating_add(1);
                for sub in ["refs", "refs/heads", "refs/remotes", "refs/tags"] {
                    let p = child_path.join(sub);
                    if p.is_dir() && (*watched_count as usize) < MAX_LINUX_WATCHED_DIRS {
                        if watcher.watch(&p, RecursiveMode::NonRecursive).is_ok() {
                            *watched_count = watched_count.saturating_add(1);
                        }
                    }
                }
                continue;
            }

            if name_str == ".git" || is_ignored_dir_segment(&name_str) {
                continue;
            }

            stack.push(child_path);
        }
    }
}

enum WatchControlMsg {
    Notify(notify::Result<Event>),
    Stop,
}

struct ActiveWatch {
    stop_flag: Arc<AtomicBool>,
    tx: mpsc::Sender<WatchControlMsg>,
    join_handle: Option<JoinHandle<()>>,
}

pub struct FsWatchManager {
    next_id: AtomicU64,
    watches: Mutex<HashMap<String, ActiveWatch>>,
}

impl Default for FsWatchManager {
    fn default() -> Self {
        Self::new()
    }
}

impl FsWatchManager {
    pub fn new() -> Self {
        Self {
            next_id: AtomicU64::new(1),
            watches: Mutex::new(HashMap::new()),
        }
    }

    pub fn open<F>(&self, opts: FsWatchOptions, on_event: F) -> Result<FsWatchOpenedInfo, String>
    where
        F: Fn(FsWatchEvent) + Send + Sync + 'static,
    {
        let raw_root = opts.root.trim();
        if raw_root.is_empty() {
            return Err("watch root path is empty".to_string());
        }
        let canonical_root = fs::canonicalize(raw_root)
            .map_err(|e| format!("cannot access watch root '{raw_root}': {e}"))?;
        if !canonical_root.is_dir() {
            return Err(format!("watch root is not a directory: '{raw_root}'"));
        }

        let debounce_ms = opts
            .debounce_ms
            .unwrap_or(DEFAULT_DEBOUNCE_MS)
            .clamp(MIN_DEBOUNCE_MS, MAX_DEBOUNCE_MS);
        let max_paths = opts
            .max_paths_per_event
            .unwrap_or(DEFAULT_MAX_PATHS_PER_EVENT)
            .clamp(8, 512);

        let id_num = self.next_id.fetch_add(1, Ordering::Relaxed);
        let watch_id = format!("fsw_{id_num}");

        let (tx, rx) = mpsc::channel::<WatchControlMsg>();
        let cb_tx = tx.clone();
        let mut watcher = notify::recommended_watcher(move |res: notify::Result<Event>| {
            let _ = cb_tx.send(WatchControlMsg::Notify(res));
        })
        .map_err(|e| format!("failed to initialize OS file watcher: {e}"))?;

        let mut watched_dir_count: u32 = 0;
        #[cfg(target_os = "linux")]
        {
            register_linux_dirs_selectively(
                &mut watcher,
                &canonical_root,
                &canonical_root,
                &mut watched_dir_count,
            );
        }
        #[cfg(not(target_os = "linux"))]
        {
            watcher
                .watch(&canonical_root, RecursiveMode::Recursive)
                .map_err(|e| format!("failed to watch '{}': {e}", canonical_root.display()))?;
            watched_dir_count = 1;
        }

        let stop_flag = Arc::new(AtomicBool::new(false));
        let thread_stop = Arc::clone(&stop_flag);
        let thread_watch_id = watch_id.clone();
        let root_str = canonical_root.to_string_lossy().into_owned();
        let thread_root_str = root_str.clone();
        let thread_root = canonical_root.clone();
        let initial_watched = watched_dir_count;

        let join_handle = thread::Builder::new()
            .name(format!("apsis-fswatch-{id_num}"))
            .spawn(move || {
                // Move watcher into debouncer thread so it stays alive until Stop and can
                // dynamically register newly created Linux subdirectories.
                let mut _watcher = watcher;
                #[cfg(target_os = "linux")]
                let mut live_watched_dirs = initial_watched;
                #[cfg(not(target_os = "linux"))]
                let _ = initial_watched;

                let debounce = Duration::from_millis(debounce_ms);
                let max_batch_wait = Duration::from_millis(debounce_ms.saturating_mul(4).min(4_000));

                let mut pending_paths = BTreeSet::<String>::new();
                let mut pending_git = false;
                let mut pending_overflow = false;
                let mut batch_started: Option<Instant> = None;
                let mut last_activity: Option<Instant> = None;

                let flush = |paths: &mut BTreeSet<String>,
                             git_flag: &mut bool,
                             overflow_flag: &mut bool,
                             started: &mut Option<Instant>,
                             activity: &mut Option<Instant>| {
                    if paths.is_empty() && !*git_flag {
                        *started = None;
                        *activity = None;
                        return;
                    }
                    let ev = FsWatchEvent {
                        watch_id: thread_watch_id.clone(),
                        root: thread_root_str.clone(),
                        changed_paths: paths.iter().cloned().collect(),
                        git_changed: *git_flag,
                        overflow: *overflow_flag,
                    };
                    paths.clear();
                    *git_flag = false;
                    *overflow_flag = false;
                    *started = None;
                    *activity = None;
                    on_event(ev);
                };

                loop {
                    if thread_stop.load(Ordering::Relaxed) {
                        break;
                    }

                    let timeout = match last_activity {
                        Some(last) => {
                            let since_last = last.elapsed();
                            if since_last >= debounce {
                                flush(
                                    &mut pending_paths,
                                    &mut pending_git,
                                    &mut pending_overflow,
                                    &mut batch_started,
                                    &mut last_activity,
                                );
                                Duration::from_millis(250)
                            } else {
                                debounce.saturating_sub(since_last)
                            }
                        }
                        None => Duration::from_millis(250),
                    };

                    match rx.recv_timeout(timeout) {
                        Ok(WatchControlMsg::Stop) => break,
                        Ok(WatchControlMsg::Notify(Ok(event))) => {
                            if !should_watch_event_kind(&event.kind) {
                                continue;
                            }
                            let mut any_relevant = false;
                            for p in event.paths {
                                let Some(rel) = path_to_rel_posix(&thread_root, &p) else {
                                    continue;
                                };
                                match classify_watch_rel_path(&rel) {
                                    WatchPathDisposition::Ignore => continue,
                                    WatchPathDisposition::GitMeta => {
                                        pending_git = true;
                                        any_relevant = true;
                                    }
                                    WatchPathDisposition::WorkspaceFile => {
                                        any_relevant = true;
                                        #[cfg(target_os = "linux")]
                                        if matches!(event.kind, EventKind::Create(_)) && p.is_dir() {
                                            register_linux_dirs_selectively(
                                                &mut _watcher,
                                                &thread_root,
                                                &p,
                                                &mut live_watched_dirs,
                                            );
                                        }
                                        if pending_paths.len() < max_paths {
                                            pending_paths.insert(rel);
                                        } else {
                                            pending_overflow = true;
                                        }
                                    }
                                }
                            }
                            if any_relevant {
                                let now = Instant::now();
                                if batch_started.is_none() {
                                    batch_started = Some(now);
                                }
                                last_activity = Some(now);
                                if let Some(started) = batch_started {
                                    if started.elapsed() >= max_batch_wait {
                                        flush(
                                            &mut pending_paths,
                                            &mut pending_git,
                                            &mut pending_overflow,
                                            &mut batch_started,
                                            &mut last_activity,
                                        );
                                    }
                                }
                            }
                        }
                        Ok(WatchControlMsg::Notify(Err(_))) => {
                            // Ignore transient OS watch errors to preserve live watcher stability
                        }
                        Err(mpsc::RecvTimeoutError::Timeout) => {
                            if let Some(last) = last_activity {
                                if last.elapsed() >= debounce {
                                    flush(
                                        &mut pending_paths,
                                        &mut pending_git,
                                        &mut pending_overflow,
                                        &mut batch_started,
                                        &mut last_activity,
                                    );
                                }
                            }
                        }
                        Err(mpsc::RecvTimeoutError::Disconnected) => break,
                    }
                }
            })
            .map_err(|e| format!("failed to spawn fs watch debouncer thread: {e}"))?;

        let mut guard = self
            .watches
            .lock()
            .map_err(|_| "fs watch mutex poisoned".to_string())?;
        guard.insert(
            watch_id.clone(),
            ActiveWatch {
                stop_flag,
                tx,
                join_handle: Some(join_handle),
            },
        );

        Ok(FsWatchOpenedInfo {
            watch_id,
            root: root_str,
            watched_dir_count,
        })
    }

    pub fn close(&self, watch_id: &str) -> bool {
        let removed = self
            .watches
            .lock()
            .ok()
            .and_then(|mut map| map.remove(watch_id));
        let Some(mut active) = removed else {
            return false;
        };
        active.stop_flag.store(true, Ordering::Relaxed);
        let _ = active.tx.send(WatchControlMsg::Stop);
        if let Some(handle) = active.join_handle.take() {
            let _ = handle.join();
        }
        true
    }

    pub fn dispose_all(&self) -> usize {
        let drained: Vec<ActiveWatch> = self
            .watches
            .lock()
            .ok()
            .map(|mut map| map.drain().map(|(_, v)| v).collect())
            .unwrap_or_default();
        let count = drained.len();
        for active in &drained {
            active.stop_flag.store(true, Ordering::Relaxed);
            let _ = active.tx.send(WatchControlMsg::Stop);
        }
        for mut active in drained {
            if let Some(handle) = active.join_handle.take() {
                let _ = handle.join();
            }
        }
        count
    }

    pub fn active_count(&self) -> usize {
        self.watches.lock().map(|map| map.len()).unwrap_or(0)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::mpsc as std_mpsc;
    use tempfile::TempDir;

    #[test]
    fn classify_watch_rel_path_filters_noise_and_detects_git_meta() {
        assert_eq!(
            classify_watch_rel_path("src/app.tsx"),
            WatchPathDisposition::WorkspaceFile
        );
        assert_eq!(
            classify_watch_rel_path("node_modules/react/index.js"),
            WatchPathDisposition::Ignore
        );
        assert_eq!(
            classify_watch_rel_path("native/target/debug/apsis.rlib"),
            WatchPathDisposition::Ignore
        );
        assert_eq!(
            classify_watch_rel_path("src/.DS_Store"),
            WatchPathDisposition::Ignore
        );
        assert_eq!(
            classify_watch_rel_path("src/main.rs.swp"),
            WatchPathDisposition::Ignore
        );
        assert_eq!(
            classify_watch_rel_path(".git/HEAD"),
            WatchPathDisposition::GitMeta
        );
        assert_eq!(
            classify_watch_rel_path(".git/index"),
            WatchPathDisposition::GitMeta
        );
        assert_eq!(
            classify_watch_rel_path(".git/refs/heads/main"),
            WatchPathDisposition::GitMeta
        );
        assert_eq!(
            classify_watch_rel_path(".git/index.lock"),
            WatchPathDisposition::Ignore
        );
        assert_eq!(
            classify_watch_rel_path(".git/objects/ab/123456"),
            WatchPathDisposition::Ignore
        );
    }

    #[test]
    fn stat_subdirs_parallel_scans_multiple_session_dirs_accurately() {
        let tmp = TempDir::new().expect("tempdir");
        for i in 0..8 {
            let sub = tmp.path().join(format!("session-{i}"));
            let nested = sub.join("artifacts");
            fs::create_dir_all(&nested).unwrap();
            fs::write(sub.join("meta.json"), vec![b'a'; 100 + i * 10]).unwrap();
            fs::write(nested.join("log.txt"), vec![b'b'; 200]).unwrap();
        }

        let results = stat_subdirs_parallel(tmp.path(), Some(5));
        assert_eq!(results.len(), 8);

        let by_name: HashMap<String, DirStatResult> =
            results.into_iter().map(|r| (r.name.clone(), r)).collect();
        let s0 = by_name.get("session-0").expect("session-0");
        assert_eq!(s0.bytes, 300);
        assert_eq!(s0.file_count, 2);
        assert_eq!(s0.dir_count, 1);
        assert!(s0.max_mtime_ms > 1_600_000_000_000.0);

        let s7 = by_name.get("session-7").expect("session-7");
        assert_eq!(s7.bytes, 370);

        // Single tree stat matches total
        let whole = stat_dir_tree(tmp.path(), Some(5));
        assert_eq!(whole.file_count, 16);
        assert_eq!(whole.bytes, (0..8u64).map(|i| 300 + i * 10).sum::<u64>());
    }

    #[test]
    fn fs_watch_manager_debounces_workspace_and_git_changes_and_ignores_noise() {
        let tmp = TempDir::new().expect("tempdir");
        let src_dir = tmp.path().join("src");
        let nm_dir = tmp.path().join("node_modules/pkg");
        let git_dir = tmp.path().join(".git");
        fs::create_dir_all(&src_dir).unwrap();
        fs::create_dir_all(&nm_dir).unwrap();
        fs::create_dir_all(&git_dir).unwrap();

        let mgr = FsWatchManager::new();
        let (tx, rx) = std_mpsc::channel::<FsWatchEvent>();
        let opened = mgr
            .open(
                FsWatchOptions {
                    root: tmp.path().to_string_lossy().into_owned(),
                    debounce_ms: Some(80),
                    max_paths_per_event: Some(32),
                },
                move |ev| {
                    let _ = tx.send(ev);
                },
            )
            .expect("open watcher");
        assert_eq!(mgr.active_count(), 1);
        assert!(opened.watched_dir_count >= 1);

        // Write noise file in node_modules (must be ignored) + real workspace file + .git/HEAD
        fs::write(nm_dir.join("ignored.js"), "ignored").unwrap();
        fs::write(src_dir.join("hello.ts"), "export const x = 1;\n").unwrap();
        fs::write(git_dir.join("HEAD"), "ref: refs/heads/main\n").unwrap();

        let mut saw_hello = false;
        let mut saw_git = false;
        let mut saw_noise = false;
        let deadline = Instant::now() + Duration::from_secs(3);
        while Instant::now() < deadline && !(saw_hello && saw_git) {
            if let Ok(ev) = rx.recv_timeout(Duration::from_millis(250)) {
                for p in &ev.changed_paths {
                    if p == "src/hello.ts" {
                        saw_hello = true;
                    }
                    if p.contains("node_modules") {
                        saw_noise = true;
                    }
                }
                if ev.git_changed {
                    saw_git = true;
                }
            }
        }

        assert!(saw_hello, "expected src/hello.ts watch event");
        assert!(saw_git, "expected .git/HEAD git_changed flag");
        assert!(!saw_noise, "node_modules noise must never be emitted");

        assert!(mgr.close(&opened.watch_id));
        assert_eq!(mgr.active_count(), 0);
    }
}
