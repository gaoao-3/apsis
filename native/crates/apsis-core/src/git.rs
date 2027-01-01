use gix::bstr::{BString, ByteSlice};
use gix::date::time::format::ISO8601_STRICT;
use gix::diff::blob::unified_diff::{ConsumeBinaryHunk, ContextSize};
use gix::diff::blob::{diff_with_slider_heuristics, Algorithm, InternedInput, UnifiedDiff};
use gix::diff::index::ChangeRef as IndexChangeRef;
use gix::diff::tree_with_rewrites::Change as TreeChange;
use gix::hash::ObjectId;
use gix::revision::walk::{CommitTimeOrder, Sorting};
use gix::status::index_worktree::Item as IndexWorktreeItem;
use gix::status::plumbing::index_as_worktree::{Change as WorktreeChange, EntryStatus};
use gix::status::{Item as StatusItem, UntrackedFiles};
use std::collections::{BTreeMap, HashMap};
use std::fs;
use std::path::Path;

const MAX_PATCH_BYTES: usize = 120_000;
const MAX_UNTRACKED_PREVIEW_BYTES: u64 = 128_000;
const BINARY_SNIFF_BYTES: usize = 8_000;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GitFileChange {
    pub path: String,
    pub status: String,
    pub staged: bool,
    pub unstaged: bool,
    pub insertions: u32,
    pub deletions: u32,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GitStatusReport {
    pub is_repo: bool,
    pub repo_root: Option<String>,
    pub branch: Option<String>,
    pub is_worktree: bool,
    pub ahead: u32,
    pub behind: u32,
    pub files: Vec<GitFileChange>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GitDiffFile {
    pub path: String,
    pub status: String,
    pub patch: String,
    pub insertions: u32,
    pub deletions: u32,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GitCommitSummary {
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

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GitCommitLogResponse {
    pub is_repo: bool,
    pub branch: Option<String>,
    pub commits: Vec<GitCommitSummary>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GitCommitDiffResponse {
    pub commit: GitCommitSummary,
    pub files: Vec<GitDiffFile>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum TreeIndexKind {
    Addition,
    Deletion,
    Modification,
    Rename,
    Copy,
}

#[derive(Debug, Default)]
struct PathChangeState {
    staged_code: Option<char>,
    unstaged_code: Option<char>,
    untracked: bool,
    tree_index_kind: Option<TreeIndexKind>,
    tree_head_blob_id: Option<ObjectId>,
    index_blob_id: Option<ObjectId>,
    renamed_from: Option<String>,
}

fn empty_status_report() -> GitStatusReport {
    GitStatusReport {
        is_repo: false,
        repo_root: None,
        branch: None,
        is_worktree: false,
        ahead: 0,
        behind: 0,
        files: Vec::new(),
    }
}

fn open_repo(cwd: &Path) -> Option<gix::Repository> {
    if !cwd.exists() {
        return None;
    }
    let discovered = gix::discover(cwd).ok()?;
    let mut repo = if let Some(workdir) = discovered.workdir() {
        gix::open(workdir).unwrap_or(discovered)
    } else {
        discovered
    };
    repo.object_cache_size_if_unset(4 * 1024 * 1024);
    Some(repo)
}

fn normalize_repo_root(workdir: &Path) -> String {
    let raw = workdir.to_string_lossy();
    if raw.len() > 1 {
        raw.trim_end_matches(['/', '\\']).to_string()
    } else {
        raw.into_owned()
    }
}

fn detect_is_worktree(repo: &gix::Repository) -> bool {
    let git_dir = fs::canonicalize(repo.git_dir()).unwrap_or_else(|_| repo.git_dir().to_path_buf());
    let common_dir =
        fs::canonicalize(repo.common_dir()).unwrap_or_else(|_| repo.common_dir().to_path_buf());
    git_dir != common_dir
}

fn resolve_head_branch_and_id(repo: &gix::Repository) -> (Option<String>, Option<ObjectId>) {
    let Ok(mut head) = repo.head() else {
        return (None, None);
    };
    if head.is_detached() {
        let id = head.try_peel_to_id().ok().flatten().map(|i| i.detach());
        return (Some("HEAD (detached)".to_string()), id);
    }
    let branch = head
        .referent_name()
        .map(|name| name.shorten().to_str_lossy().into_owned());
    let id = head.try_peel_to_id().ok().flatten().map(|i| i.detach());
    (branch, id)
}

fn compute_ahead_behind(repo: &gix::Repository) -> (u32, u32) {
    let Ok(head) = repo.head() else {
        return (0, 0);
    };
    let Some(mut local_ref) = head.try_into_referent() else {
        return (0, 0);
    };
    let Some(Ok(tracking_name)) = local_ref.remote_tracking_ref_name(gix::remote::Direction::Fetch)
    else {
        return (0, 0);
    };
    let Ok(Some(mut tracking_ref)) = repo.try_find_reference(tracking_name.as_ref()) else {
        return (0, 0);
    };
    let Ok(local_id) = local_ref.peel_to_id().map(|id| id.detach()) else {
        return (0, 0);
    };
    let Ok(upstream_id) = tracking_ref.peel_to_id().map(|id| id.detach()) else {
        return (0, 0);
    };
    if local_id == upstream_id {
        return (0, 0);
    }

    let ahead = repo
        .rev_walk([local_id])
        .with_hidden([upstream_id])
        .all()
        .ok()
        .map(|walk| walk.filter_map(Result::ok).count() as u32)
        .unwrap_or(0);
    let behind = repo
        .rev_walk([upstream_id])
        .with_hidden([local_id])
        .all()
        .ok()
        .map(|walk| walk.filter_map(Result::ok).count() as u32)
        .unwrap_or(0);
    (ahead, behind)
}

fn is_binary_bytes(data: &[u8]) -> bool {
    let limit = data.len().min(BINARY_SNIFF_BYTES);
    data[..limit].contains(&0)
}

fn truncate_utf8_bytes(s: String, max_bytes: usize) -> String {
    if s.len() <= max_bytes {
        return s;
    }
    let mut end = max_bytes;
    while end > 0 && !s.is_char_boundary(end) {
        end -= 1;
    }
    s[..end].to_string()
}

fn read_blob_bytes(repo: &gix::Repository, id: ObjectId) -> Vec<u8> {
    match repo.find_object(id) {
        Ok(obj) => obj.detach().data,
        Err(_) => Vec::new(),
    }
}

fn read_worktree_bytes(workdir: &Path, rel_path: &str) -> Option<Vec<u8>> {
    let full = workdir.join(rel_path);
    let meta = fs::symlink_metadata(&full).ok()?;
    if meta.file_type().is_symlink() {
        return fs::read_link(&full)
            .ok()
            .map(|target| target.to_string_lossy().as_bytes().to_vec());
    }
    if meta.is_file() {
        return fs::read(&full).ok();
    }
    None
}

fn compute_line_stats(old_bytes: &[u8], new_bytes: &[u8]) -> (u32, u32) {
    if old_bytes == new_bytes {
        return (0, 0);
    }
    if is_binary_bytes(old_bytes) || is_binary_bytes(new_bytes) {
        return (0, 0);
    }
    let input = InternedInput::new(old_bytes, new_bytes);
    let diff = diff_with_slider_heuristics(Algorithm::Histogram, &input);
    (diff.count_additions(), diff.count_removals())
}

fn build_unified_patch(
    old_path: &str,
    new_path: &str,
    status: &str,
    old_bytes: &[u8],
    new_bytes: &[u8],
) -> (String, u32, u32) {
    let mut header = String::with_capacity(256);
    header.push_str(&format!("diff --git a/{old_path} b/{new_path}\n"));
    match status {
        "added" => header.push_str("new file mode 100644\n"),
        "deleted" => header.push_str("deleted file mode 100644\n"),
        "renamed" => {
            header.push_str(&format!("rename from {old_path}\n"));
            header.push_str(&format!("rename to {new_path}\n"));
        }
        _ => {}
    }

    if is_binary_bytes(old_bytes) || is_binary_bytes(new_bytes) {
        header.push_str(&format!(
            "Binary files a/{old_path} and b/{new_path} differ\n"
        ));
        return (truncate_utf8_bytes(header, MAX_PATCH_BYTES), 0, 0);
    }

    if old_bytes == new_bytes {
        return (truncate_utf8_bytes(header, MAX_PATCH_BYTES), 0, 0);
    }

    let input = InternedInput::new(old_bytes, new_bytes);
    let diff = diff_with_slider_heuristics(Algorithm::Histogram, &input);
    let insertions = diff.count_additions();
    let deletions = diff.count_removals();

    if status == "added" {
        header.push_str("--- /dev/null\n");
    } else {
        header.push_str(&format!("--- a/{old_path}\n"));
    }
    if status == "deleted" {
        header.push_str("+++ /dev/null\n");
    } else {
        header.push_str(&format!("+++ b/{new_path}\n"));
    }

    let rendered = UnifiedDiff::new(
        &diff,
        &input,
        ConsumeBinaryHunk::new(Vec::<u8>::new(), "\n"),
        ContextSize::symmetrical(3),
    )
    .consume()
    .unwrap_or_default();

    let hunks_text = String::from_utf8_lossy(&rendered);
    header.push_str(&hunks_text);
    (
        truncate_utf8_bytes(header, MAX_PATCH_BYTES),
        insertions,
        deletions,
    )
}

fn collect_status_map(repo: &gix::Repository) -> Result<BTreeMap<String, PathChangeState>, String> {
    let platform = repo
        .status(gix::progress::Discard)
        .map_err(|e| format!("gix status init failed: {e}"))?
        .untracked_files(UntrackedFiles::Files);

    let iter = platform
        .into_iter(Vec::<BString>::new())
        .map_err(|e| format!("gix status iter failed: {e}"))?;

    let mut map: BTreeMap<String, PathChangeState> = BTreeMap::new();

    for item_res in iter {
        let Ok(item) = item_res else {
            continue;
        };
        match item {
            StatusItem::TreeIndex(change) => match change {
                IndexChangeRef::Addition { location, .. } => {
                    let p = location.to_str_lossy().into_owned();
                    let entry = map.entry(p).or_default();
                    entry.staged_code = Some('A');
                    entry.tree_index_kind = Some(TreeIndexKind::Addition);
                }
                IndexChangeRef::Deletion { location, id, .. } => {
                    let p = location.to_str_lossy().into_owned();
                    let entry = map.entry(p).or_default();
                    entry.staged_code = Some('D');
                    entry.tree_index_kind = Some(TreeIndexKind::Deletion);
                    entry.tree_head_blob_id = Some(id.into_owned());
                }
                IndexChangeRef::Modification {
                    location,
                    previous_id,
                    ..
                } => {
                    let p = location.to_str_lossy().into_owned();
                    let entry = map.entry(p).or_default();
                    entry.staged_code = Some('M');
                    entry.tree_index_kind = Some(TreeIndexKind::Modification);
                    entry.tree_head_blob_id = Some(previous_id.into_owned());
                }
                IndexChangeRef::Rewrite {
                    source_location,
                    source_id,
                    location,
                    copy,
                    ..
                } => {
                    let p = location.to_str_lossy().into_owned();
                    let entry = map.entry(p).or_default();
                    entry.staged_code = Some(if copy { 'C' } else { 'R' });
                    entry.tree_index_kind = Some(if copy {
                        TreeIndexKind::Copy
                    } else {
                        TreeIndexKind::Rename
                    });
                    entry.tree_head_blob_id = Some(source_id.into_owned());
                    entry.renamed_from = Some(source_location.to_str_lossy().into_owned());
                }
            },
            StatusItem::IndexWorktree(iw_item) => match iw_item {
                IndexWorktreeItem::DirectoryContents { entry, .. } => {
                    if matches!(entry.status, gix::dir::entry::Status::Untracked) {
                        let p = entry.rela_path.to_str_lossy().into_owned();
                        if !p.is_empty() {
                            let state = map.entry(p).or_default();
                            state.untracked = true;
                        }
                    }
                }
                IndexWorktreeItem::Modification {
                    rela_path,
                    status,
                    entry: idx_entry,
                    ..
                } => {
                    let code = match status {
                        EntryStatus::NeedsUpdate(_) => continue,
                        EntryStatus::Conflict { .. } => {
                            let p = rela_path.to_str_lossy().into_owned();
                            let state = map.entry(p).or_default();
                            state.staged_code = Some('U');
                            state.unstaged_code = Some('U');
                            state.index_blob_id = Some(idx_entry.id);
                            continue;
                        }
                        EntryStatus::IntentToAdd => 'A',
                        EntryStatus::Change(ch) => match ch {
                            WorktreeChange::Removed => 'D',
                            WorktreeChange::Type { .. } => 'T',
                            WorktreeChange::Modification { .. }
                            | WorktreeChange::SubmoduleModification(_) => 'M',
                        },
                    };
                    let p = rela_path.to_str_lossy().into_owned();
                    let state = map.entry(p).or_default();
                    state.unstaged_code = Some(code);
                    state.index_blob_id = Some(idx_entry.id);
                }
                IndexWorktreeItem::Rewrite { dirwalk_entry, .. } => {
                    let p = dirwalk_entry.rela_path.to_str_lossy().into_owned();
                    if !p.is_empty() {
                        let state = map.entry(p).or_default();
                        state.unstaged_code = Some('R');
                    }
                }
            },
        }
    }

    Ok(map)
}

fn effective_head_blob_id(state: &PathChangeState) -> Option<ObjectId> {
    match state.tree_index_kind {
        Some(TreeIndexKind::Addition) => None,
        Some(_) => state.tree_head_blob_id,
        None => state.index_blob_id,
    }
}

pub fn git_status(cwd: &Path) -> GitStatusReport {
    let Some(repo) = open_repo(cwd) else {
        return empty_status_report();
    };
    let Some(workdir) = repo.workdir() else {
        return empty_status_report();
    };

    let repo_root = normalize_repo_root(workdir);
    let is_worktree = detect_is_worktree(&repo);
    let (branch, _) = resolve_head_branch_and_id(&repo);
    let (ahead, behind) = compute_ahead_behind(&repo);

    let map = match collect_status_map(&repo) {
        Ok(m) => m,
        Err(_) => BTreeMap::new(),
    };

    let mut files = Vec::with_capacity(map.len());
    for (file_path, state) in map {
        let is_pure_untracked =
            state.untracked && state.staged_code.is_none() && state.unstaged_code.is_none();
        if is_pure_untracked {
            files.push(GitFileChange {
                path: file_path,
                status: "??".to_string(),
                staged: false,
                unstaged: true,
                insertions: 0,
                deletions: 0,
            });
            continue;
        }

        let x = state.staged_code.unwrap_or('.');
        let y = state.unstaged_code.unwrap_or('.');
        if x == '.' && y == '.' {
            continue;
        }

        let old_bytes = effective_head_blob_id(&state)
            .map(|id| read_blob_bytes(&repo, id))
            .unwrap_or_default();
        let new_bytes = read_worktree_bytes(workdir, &file_path).unwrap_or_default();
        let (insertions, deletions) = compute_line_stats(&old_bytes, &new_bytes);

        files.push(GitFileChange {
            path: file_path,
            status: format!("{x}{y}"),
            staged: x != '.',
            unstaged: y != '.',
            insertions,
            deletions,
        });
    }

    GitStatusReport {
        is_repo: true,
        repo_root: Some(repo_root),
        branch,
        is_worktree,
        ahead,
        behind,
        files,
    }
}

pub fn git_working_tree_diff(cwd: &Path) -> Vec<GitDiffFile> {
    let Some(repo) = open_repo(cwd) else {
        return Vec::new();
    };
    let Some(workdir) = repo.workdir() else {
        return Vec::new();
    };

    let Ok(map) = collect_status_map(&repo) else {
        return Vec::new();
    };

    let mut tracked_files = Vec::new();
    let mut untracked_paths = Vec::new();

    for (file_path, state) in map {
        let is_pure_untracked =
            state.untracked && state.staged_code.is_none() && state.unstaged_code.is_none();
        if is_pure_untracked {
            untracked_paths.push(file_path);
            continue;
        }

        let head_blob_id = effective_head_blob_id(&state);
        let old_bytes = head_blob_id
            .map(|id| read_blob_bytes(&repo, id))
            .unwrap_or_default();
        let disk_bytes_opt = read_worktree_bytes(workdir, &file_path);
        let new_bytes = disk_bytes_opt.clone().unwrap_or_default();

        let file_status = if state.renamed_from.is_some() {
            "renamed"
        } else if head_blob_id.is_none() {
            "added"
        } else if disk_bytes_opt.is_none() {
            "deleted"
        } else {
            "modified"
        };

        // If a tracked file was modified in index and reverted back to HEAD in worktree,
        // `git diff HEAD` produces no patch for it.
        if file_status == "modified" && old_bytes == new_bytes {
            continue;
        }

        let old_path = state.renamed_from.as_deref().unwrap_or(&file_path);
        let (patch, insertions, deletions) =
            build_unified_patch(old_path, &file_path, file_status, &old_bytes, &new_bytes);

        tracked_files.push(GitDiffFile {
            path: file_path,
            status: file_status.to_string(),
            patch,
            insertions,
            deletions,
        });
    }

    for rel_path in untracked_paths {
        let abs = workdir.join(&rel_path);
        let mut patch = "(新文件)".to_string();
        let mut insertions: u32 = 0;

        if let Ok(meta) = fs::metadata(&abs) {
            if meta.is_file() && meta.len() <= MAX_UNTRACKED_PREVIEW_BYTES {
                if let Ok(buf) = fs::read(&abs) {
                    if buf.contains(&0) {
                        patch = "(二进制新文件)".to_string();
                    } else {
                        let text = String::from_utf8_lossy(&buf);
                        let lines: Vec<&str> = text
                            .split('\n')
                            .map(|line| line.strip_suffix('\r').unwrap_or(line))
                            .collect();
                        insertions = lines.len() as u32;
                        let mut out = String::with_capacity(buf.len() + lines.len() + 128);
                        out.push_str(&format!("diff --git a/{rel_path} b/{rel_path}\n"));
                        out.push_str("new file mode 100644\n");
                        out.push_str("--- /dev/null\n");
                        out.push_str(&format!("+++ b/{rel_path}\n"));
                        out.push_str(&format!("@@ -0,0 +1,{} @@", lines.len()));
                        for line in &lines {
                            out.push('\n');
                            out.push('+');
                            out.push_str(line);
                        }
                        patch = truncate_utf8_bytes(out, MAX_PATCH_BYTES);
                    }
                }
            }
        }

        tracked_files.push(GitDiffFile {
            path: rel_path,
            status: "untracked".to_string(),
            patch,
            insertions,
            deletions: 0,
        });
    }

    tracked_files
}

fn build_ref_decorations(repo: &gix::Repository) -> HashMap<ObjectId, Vec<String>> {
    let mut map: HashMap<ObjectId, Vec<String>> = HashMap::new();
    let head = repo.head().ok();
    let head_branch_full = head
        .as_ref()
        .and_then(|h| h.referent_name().map(|n| n.as_bstr().to_owned()));
    let head_detached_id = head.and_then(|mut h| {
        if h.is_detached() {
            h.try_peel_to_id().ok().flatten().map(|i| i.detach())
        } else {
            None
        }
    });

    if let Some(id) = head_detached_id {
        map.entry(id).or_default().push("HEAD".to_string());
    }

    let Ok(refs) = repo.references() else {
        return map;
    };
    let Ok(all_refs) = refs.all() else {
        return map;
    };

    let mut head_entries: Vec<(ObjectId, String)> = Vec::new();
    let mut other_entries: Vec<(ObjectId, String)> = Vec::new();

    for reference_res in all_refs {
        let Ok(mut r) = reference_res else {
            continue;
        };
        let full_name = r.name().as_bstr().to_owned();
        let full_str = full_name.to_str_lossy();
        if full_str.ends_with("/HEAD") {
            continue;
        }
        let Some(target_id) = r.peel_to_id().ok().map(|id| id.detach()) else {
            continue;
        };
        if let Some(short) = full_str.strip_prefix("refs/heads/") {
            if head_branch_full.as_ref() == Some(&full_name) {
                head_entries.push((target_id, format!("HEAD -> {short}")));
            } else {
                other_entries.push((target_id, short.to_string()));
            }
        } else if let Some(short) = full_str.strip_prefix("refs/remotes/") {
            other_entries.push((target_id, short.to_string()));
        } else if let Some(short) = full_str.strip_prefix("refs/tags/") {
            other_entries.push((target_id, format!("tag: {short}")));
        }
    }

    for (id, label) in head_entries {
        map.entry(id).or_default().push(label);
    }
    other_entries.sort_by(|a, b| a.1.cmp(&b.1));
    for (id, label) in other_entries {
        map.entry(id).or_default().push(label);
    }

    map
}

fn diff_tree_changes_for_commit(
    repo: &gix::Repository,
    commit: &gix::Commit<'_>,
    include_merges: bool,
) -> Vec<TreeChange> {
    let parent_ids: Vec<ObjectId> = commit.parent_ids().map(|id| id.detach()).collect();
    if parent_ids.len() > 1 && !include_merges {
        return Vec::new();
    }
    let Ok(new_tree) = commit.tree() else {
        return Vec::new();
    };
    let old_tree = parent_ids
        .first()
        .and_then(|pid| repo.find_commit(*pid).ok())
        .and_then(|parent| parent.tree().ok());

    repo.diff_tree_to_tree(old_tree.as_ref(), Some(&new_tree), None)
        .unwrap_or_default()
}

fn summarize_tree_changes(repo: &gix::Repository, changes: &[TreeChange]) -> (u32, u32, u32) {
    let mut files_changed: u32 = 0;
    let mut additions: u32 = 0;
    let mut deletions: u32 = 0;

    for change in changes {
        match change {
            TreeChange::Addition { entry_mode, id, .. } => {
                if entry_mode.is_tree() {
                    continue;
                }
                files_changed += 1;
                let new_bytes = read_blob_bytes(repo, *id);
                let (ins, del) = compute_line_stats(&[], &new_bytes);
                additions += ins;
                deletions += del;
            }
            TreeChange::Deletion { entry_mode, id, .. } => {
                if entry_mode.is_tree() {
                    continue;
                }
                files_changed += 1;
                let old_bytes = read_blob_bytes(repo, *id);
                let (ins, del) = compute_line_stats(&old_bytes, &[]);
                additions += ins;
                deletions += del;
            }
            TreeChange::Modification {
                entry_mode,
                previous_id,
                id,
                ..
            } => {
                if entry_mode.is_tree() {
                    continue;
                }
                files_changed += 1;
                let old_bytes = read_blob_bytes(repo, *previous_id);
                let new_bytes = read_blob_bytes(repo, *id);
                let (ins, del) = compute_line_stats(&old_bytes, &new_bytes);
                additions += ins;
                deletions += del;
            }
            TreeChange::Rewrite {
                entry_mode,
                source_id,
                id,
                ..
            } => {
                if entry_mode.is_tree() {
                    continue;
                }
                files_changed += 1;
                let old_bytes = read_blob_bytes(repo, *source_id);
                let new_bytes = read_blob_bytes(repo, *id);
                let (ins, del) = compute_line_stats(&old_bytes, &new_bytes);
                additions += ins;
                deletions += del;
            }
        }
    }

    (files_changed, additions, deletions)
}

fn render_tree_changes_as_diff_files(
    repo: &gix::Repository,
    changes: &[TreeChange],
) -> Vec<GitDiffFile> {
    let mut files = Vec::new();
    for change in changes {
        match change {
            TreeChange::Addition {
                location,
                entry_mode,
                id,
                ..
            } => {
                if entry_mode.is_tree() {
                    continue;
                }
                let path = location.to_str_lossy().into_owned();
                let new_bytes = read_blob_bytes(repo, *id);
                let (patch, insertions, deletions) =
                    build_unified_patch(&path, &path, "added", &[], &new_bytes);
                files.push(GitDiffFile {
                    path,
                    status: "added".to_string(),
                    patch,
                    insertions,
                    deletions,
                });
            }
            TreeChange::Deletion {
                location,
                entry_mode,
                id,
                ..
            } => {
                if entry_mode.is_tree() {
                    continue;
                }
                let path = location.to_str_lossy().into_owned();
                let old_bytes = read_blob_bytes(repo, *id);
                let (patch, insertions, deletions) =
                    build_unified_patch(&path, &path, "deleted", &old_bytes, &[]);
                files.push(GitDiffFile {
                    path,
                    status: "deleted".to_string(),
                    patch,
                    insertions,
                    deletions,
                });
            }
            TreeChange::Modification {
                location,
                entry_mode,
                previous_id,
                id,
                ..
            } => {
                if entry_mode.is_tree() {
                    continue;
                }
                let path = location.to_str_lossy().into_owned();
                let old_bytes = read_blob_bytes(repo, *previous_id);
                let new_bytes = read_blob_bytes(repo, *id);
                let (patch, insertions, deletions) =
                    build_unified_patch(&path, &path, "modified", &old_bytes, &new_bytes);
                files.push(GitDiffFile {
                    path,
                    status: "modified".to_string(),
                    patch,
                    insertions,
                    deletions,
                });
            }
            TreeChange::Rewrite {
                source_location,
                source_id,
                location,
                entry_mode,
                id,
                ..
            } => {
                if entry_mode.is_tree() {
                    continue;
                }
                let old_path = source_location.to_str_lossy().into_owned();
                let new_path = location.to_str_lossy().into_owned();
                let old_bytes = read_blob_bytes(repo, *source_id);
                let new_bytes = read_blob_bytes(repo, *id);
                let (patch, insertions, deletions) =
                    build_unified_patch(&old_path, &new_path, "renamed", &old_bytes, &new_bytes);
                files.push(GitDiffFile {
                    path: new_path,
                    status: "renamed".to_string(),
                    patch,
                    insertions,
                    deletions,
                });
            }
        }
    }
    files
}

fn build_commit_summary(
    repo: &gix::Repository,
    commit: &gix::Commit<'_>,
    ref_map: &HashMap<ObjectId, Vec<String>>,
    changes: &[TreeChange],
) -> GitCommitSummary {
    let hash = commit.id.to_hex().to_string();
    let short_hash = commit
        .short_id()
        .map(|p| p.to_string())
        .unwrap_or_else(|_| hash.chars().take(7).collect());

    let raw_msg = commit
        .message_raw()
        .map(|m| m.to_str_lossy().into_owned())
        .unwrap_or_default();
    let (subject, body) = match raw_msg.split_once('\n') {
        Some((first, rest)) => (first.trim().to_string(), rest.trim().to_string()),
        None => (raw_msg.trim().to_string(), String::new()),
    };

    let (author_name, author_email, authored_at) = match commit.author() {
        Ok(sig) => {
            let time_str = sig
                .time()
                .map(|t| t.format_or_unix(ISO8601_STRICT))
                .unwrap_or_default();
            (
                sig.name.to_str_lossy().into_owned(),
                sig.email.to_str_lossy().into_owned(),
                time_str,
            )
        }
        Err(_) => (String::new(), String::new(), String::new()),
    };

    let refs = ref_map.get(&commit.id).cloned().unwrap_or_default();
    let (files_changed, additions, deletions) = summarize_tree_changes(repo, changes);

    GitCommitSummary {
        hash,
        short_hash,
        subject,
        body,
        author_name,
        author_email,
        authored_at,
        refs,
        files_changed,
        additions,
        deletions,
    }
}

pub fn git_commit_log(cwd: &Path, limit: usize) -> GitCommitLogResponse {
    let Some(repo) = open_repo(cwd) else {
        return GitCommitLogResponse {
            is_repo: false,
            branch: None,
            commits: Vec::new(),
        };
    };

    let (branch, head_id) = resolve_head_branch_and_id(&repo);
    let Some(head_oid) = head_id else {
        return GitCommitLogResponse {
            is_repo: true,
            branch,
            commits: Vec::new(),
        };
    };

    let safe_limit = limit.clamp(1, 100);
    let ref_map = build_ref_decorations(&repo);
    let Ok(walk) = repo
        .rev_walk([head_oid])
        .sorting(Sorting::ByCommitTime(CommitTimeOrder::NewestFirst))
        .all()
    else {
        return GitCommitLogResponse {
            is_repo: true,
            branch,
            commits: Vec::new(),
        };
    };

    let mut commits = Vec::new();
    for info_res in walk.take(safe_limit) {
        let Ok(info) = info_res else {
            continue;
        };
        let Ok(commit) = info.object() else {
            continue;
        };
        let changes = diff_tree_changes_for_commit(&repo, &commit, false);
        commits.push(build_commit_summary(&repo, &commit, &ref_map, &changes));
    }

    GitCommitLogResponse {
        is_repo: true,
        branch,
        commits,
    }
}

fn is_valid_commit_sha(raw: &str) -> bool {
    let len = raw.len();
    (4..=40).contains(&len) && raw.bytes().all(|b| b.is_ascii_hexdigit())
}

pub fn git_commit_diff(cwd: &Path, sha: &str) -> Result<GitCommitDiffResponse, String> {
    let clean_sha = sha.trim();
    if !is_valid_commit_sha(clean_sha) {
        return Err("无效的提交哈希".to_string());
    }
    let Some(repo) = open_repo(cwd) else {
        return Err("当前目录不是 Git 仓库".to_string());
    };
    let obj_id = repo
        .rev_parse_single(clean_sha.as_bytes().as_bstr())
        .map_err(|_| "未找到指定提交".to_string())?;
    let commit = obj_id
        .object()
        .and_then(|o| o.peel_to_commit())
        .map_err(|_| "未找到指定提交".to_string())?;

    let ref_map = build_ref_decorations(&repo);
    let changes = diff_tree_changes_for_commit(&repo, &commit, false);
    let summary = build_commit_summary(&repo, &commit, &ref_map, &changes);
    let files = render_tree_changes_as_diff_files(&repo, &changes);

    Ok(GitCommitDiffResponse {
        commit: summary,
        files,
    })
}

pub fn git_list_branches(cwd: &Path) -> Vec<String> {
    let Some(repo) = open_repo(cwd) else {
        return Vec::new();
    };
    let Ok(refs) = repo.references() else {
        return Vec::new();
    };

    let mut out = Vec::new();
    for prefix in ["refs/heads/", "refs/remotes/origin/"] {
        let Ok(iter) = refs.prefixed(prefix) else {
            continue;
        };
        for r in iter.flatten() {
            let short = r.name().shorten().to_str_lossy();
            if !short.is_empty() && !short.ends_with("/HEAD") {
                out.push(short.into_owned());
            }
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::process::Command;

    fn run_git(dir: &Path, args: &[&str]) {
        let output = Command::new("git")
            .args(args)
            .current_dir(dir)
            .env("GIT_AUTHOR_NAME", "Apsis Rust Tester")
            .env("GIT_AUTHOR_EMAIL", "rust@apsis.dev")
            .env("GIT_COMMITTER_NAME", "Apsis Rust Tester")
            .env("GIT_COMMITTER_EMAIL", "rust@apsis.dev")
            .output()
            .expect("spawn git");
        assert!(
            output.status.success(),
            "git {:?} failed: {}",
            args,
            String::from_utf8_lossy(&output.stderr)
        );
    }

    #[test]
    fn non_repo_directory_returns_is_repo_false() {
        let tmp = tempfile::tempdir().unwrap();
        let st = git_status(tmp.path());
        assert!(!st.is_repo);
        assert!(st.repo_root.is_none());
        assert!(st.files.is_empty());
        assert!(git_working_tree_diff(tmp.path()).is_empty());
        assert!(!git_commit_log(tmp.path(), 10).is_repo);
        assert!(git_list_branches(tmp.path()).is_empty());
    }

    #[test]
    fn status_diff_log_branches_and_worktree_match_git_semantics() {
        let tmp = tempfile::tempdir().unwrap();
        let bare = tmp.path().join("origin.git");
        let repo_dir = tmp.path().join("repo");
        let wt_dir = tmp.path().join("wt-feature");
        fs::create_dir_all(&bare).unwrap();
        fs::create_dir_all(&repo_dir).unwrap();

        run_git(&bare, &["init", "--bare", "-b", "main"]);
        run_git(&repo_dir, &["init", "-b", "main"]);
        run_git(&repo_dir, &["remote", "add", "origin", bare.to_str().unwrap()]);

        // Unborn HEAD returns is_repo=true, branch="main", empty commits
        let unborn_log = git_commit_log(&repo_dir, 10);
        assert!(unborn_log.is_repo);
        assert_eq!(unborn_log.branch.as_deref(), Some("main"));
        assert!(unborn_log.commits.is_empty());

        // Commit 1 (root)
        fs::write(
            repo_dir.join("hello.ts"),
            "export const a = 1;\nexport const b = 2;\n",
        )
        .unwrap();
        fs::write(repo_dir.join("keep.txt"), "unchanged\n").unwrap();
        run_git(&repo_dir, &["add", "."]);
        run_git(&repo_dir, &["commit", "-m", "feat: initial hello"]);
        run_git(&repo_dir, &["push", "-u", "origin", "main"]);

        // Commit 2 (ahead = 1 over origin/main, with body & tag)
        fs::write(
            repo_dir.join("hello.ts"),
            "export const a = 1;\nexport const b = 42;\nexport const c = 3;\n",
        )
        .unwrap();
        fs::write(repo_dir.join("notes.md"), "# Notes\nLine 2\n").unwrap();
        run_git(&repo_dir, &["add", "."]);
        run_git(
            &repo_dir,
            &[
                "commit",
                "-m",
                "fix: bump b and add notes",
                "-m",
                "Detailed commit body line",
            ],
        );
        run_git(&repo_dir, &["tag", "v0.1.0"]);

        // Create a linked worktree to verify is_worktree=true
        run_git(
            &repo_dir,
            &["worktree", "add", "-b", "feat/wt-test", wt_dir.to_str().unwrap()],
        );
        let wt_status = git_status(&wt_dir);
        assert!(wt_status.is_repo);
        assert!(wt_status.is_worktree);
        assert_eq!(wt_status.branch.as_deref(), Some("feat/wt-test"));

        // Make staged, unstaged, deleted, and untracked changes in main repo
        fs::write(repo_dir.join("staged_new.txt"), "line1\nline2\n").unwrap();
        run_git(&repo_dir, &["add", "staged_new.txt"]);
        fs::write(
            repo_dir.join("hello.ts"),
            "export const a = 1;\nexport const b = 99;\nexport const c = 3;\n",
        )
        .unwrap();
        fs::remove_file(repo_dir.join("keep.txt")).unwrap();
        fs::write(repo_dir.join("untracked.txt"), "brand new\nsecond line").unwrap();
        fs::write(repo_dir.join("raw.bin"), [0u8, 1, 2, 3]).unwrap();

        let st = git_status(&repo_dir);
        assert!(st.is_repo);
        assert!(!st.is_worktree);
        assert_eq!(st.branch.as_deref(), Some("main"));
        assert_eq!(st.ahead, 1);
        assert_eq!(st.behind, 0);

        let find_file = |p: &str| st.files.iter().find(|f| f.path == p).cloned();
        let staged_new = find_file("staged_new.txt").expect("staged_new.txt");
        assert!(staged_new.staged);
        assert!(!staged_new.unstaged);
        assert_eq!(staged_new.status, "A.");
        assert_eq!(staged_new.insertions, 2);

        let modified = find_file("hello.ts").expect("hello.ts");
        assert!(!modified.staged);
        assert!(modified.unstaged);
        assert_eq!(modified.status, ".M");
        assert_eq!(modified.insertions, 1);
        assert_eq!(modified.deletions, 1);

        let deleted = find_file("keep.txt").expect("keep.txt");
        assert_eq!(deleted.status, ".D");
        assert_eq!(deleted.deletions, 1);

        let untracked = find_file("untracked.txt").expect("untracked.txt");
        assert_eq!(untracked.status, "??");
        assert!(!untracked.staged);
        assert!(untracked.unstaged);

        // Subdirectory cwd still reports full repo status (matching `git status --porcelain=v2`)
        let sub_dir = repo_dir.join("nested/sub");
        fs::create_dir_all(&sub_dir).unwrap();
        let sub_st = git_status(&sub_dir);
        assert!(sub_st.is_repo);
        assert_eq!(sub_st.repo_root, st.repo_root);
        assert!(sub_st.files.iter().any(|f| f.path == "hello.ts"));
        assert!(sub_st.files.iter().any(|f| f.path == "staged_new.txt"));

        // Working tree diff
        let diffs = git_working_tree_diff(&repo_dir);
        let diff_hello = diffs.iter().find(|f| f.path == "hello.ts").expect("diff hello");
        assert_eq!(diff_hello.status, "modified");
        assert_eq!(diff_hello.insertions, 1);
        assert_eq!(diff_hello.deletions, 1);
        assert!(diff_hello.patch.contains("@@ "));
        assert!(diff_hello.patch.contains("-export const b = 42;"));
        assert!(diff_hello.patch.contains("+export const b = 99;"));

        let diff_untracked = diffs
            .iter()
            .find(|f| f.path == "untracked.txt")
            .expect("diff untracked");
        assert_eq!(diff_untracked.status, "untracked");
        assert_eq!(diff_untracked.insertions, 2);
        assert!(diff_untracked.patch.contains("+brand new"));

        let diff_bin = diffs.iter().find(|f| f.path == "raw.bin").expect("diff bin");
        assert_eq!(diff_bin.status, "untracked");
        assert_eq!(diff_bin.patch, "(二进制新文件)");

        // Commit log & commit diff
        let log = git_commit_log(&repo_dir, 10);
        assert!(log.is_repo);
        assert_eq!(log.branch.as_deref(), Some("main"));
        assert_eq!(log.commits.len(), 2);

        let latest = &log.commits[0];
        assert_eq!(latest.subject, "fix: bump b and add notes");
        assert_eq!(latest.body, "Detailed commit body line");
        assert_eq!(latest.author_name, "Apsis Rust Tester");
        assert_eq!(latest.files_changed, 2);
        assert_eq!(latest.additions, 4);
        assert_eq!(latest.deletions, 1);
        assert!(latest.refs.iter().any(|r| r.contains("tag: v0.1.0")));
        assert!(latest.refs.iter().any(|r| r == "HEAD -> main"));
        assert!(latest.authored_at.contains('T'));

        let latest_diff = git_commit_diff(&repo_dir, &latest.short_hash).expect("commit diff");
        assert_eq!(latest_diff.commit.hash, latest.hash);
        assert_eq!(latest_diff.files.len(), 2);
        let notes_diff = latest_diff
            .files
            .iter()
            .find(|f| f.path == "notes.md")
            .expect("notes.md");
        assert_eq!(notes_diff.status, "added");
        assert_eq!(notes_diff.insertions, 2);

        // Root commit diff
        let root_diff = git_commit_diff(&repo_dir, &log.commits[1].hash).expect("root diff");
        assert_eq!(root_diff.files.len(), 2);

        // Invalid SHA rejected
        assert!(git_commit_diff(&repo_dir, "--help").is_err());

        // Branches list
        let branches = git_list_branches(&repo_dir);
        assert!(branches.contains(&"main".to_string()));
        assert!(branches.contains(&"feat/wt-test".to_string()));
        assert!(branches.contains(&"origin/main".to_string()));
    }
}
