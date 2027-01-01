use grep_matcher::Matcher;
use grep_regex::RegexMatcherBuilder;
use grep_searcher::{BinaryDetection, Searcher, SearcherBuilder, Sink, SinkMatch};
use ignore::WalkBuilder;
use std::io;
use std::path::Path;

const IGNORED_DIRS: &[&str] = &[
    ".git",
    "node_modules",
    ".gradle",
    "build",
    "dist",
    ".next",
    "target",
];

const MAX_REGEX_QUERY_LEN: usize = 200;
const MAX_LINE_CHARS: usize = 240;

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CodeSearchMatch {
    pub relative_path: String,
    pub line: u32,
    pub column: u32,
    pub line_text: String,
    pub match_text: String,
}

#[derive(Debug, Clone)]
pub struct GrepOptions {
    pub case_sensitive: bool,
    pub regex: bool,
    pub limit: usize,
    pub max_per_file: usize,
    pub max_file_bytes: u64,
}

impl Default for GrepOptions {
    fn default() -> Self {
        Self {
            case_sensitive: false,
            regex: false,
            limit: 80,
            max_per_file: 12,
            max_file_bytes: 512 * 1024,
        }
    }
}

#[derive(Debug, Clone)]
pub struct GrepResult {
    pub matches: Vec<CodeSearchMatch>,
    pub truncated: bool,
}

fn build_walker(root: &Path) -> ignore::Walk {
    WalkBuilder::new(root)
        .standard_filters(false)
        .git_ignore(true)
        .git_global(true)
        .git_exclude(true)
        .ignore(true)
        .parents(true)
        .require_git(true)
        .hidden(false)
        .max_depth(Some(13))
        .sort_by_file_name(|a, b| a.cmp(b))
        .filter_entry(|entry| {
            if entry.depth() == 0 {
                return true;
            }
            let is_dir = entry
                .file_type()
                .map(|ft| ft.is_dir())
                .unwrap_or(false);
            if is_dir {
                if let Some(name) = entry.file_name().to_str() {
                    if IGNORED_DIRS.contains(&name) {
                        return false;
                    }
                }
            }
            true
        })
        .build()
}

fn normalize_rel_path(root: &Path, entry_path: &Path) -> Option<String> {
    let rel = entry_path.strip_prefix(root).ok()?;
    let rel_str = rel.to_string_lossy().replace('\\', "/");
    let trimmed = rel_str.trim_start_matches("./");
    if trimmed.is_empty() {
        None
    } else {
        Some(trimmed.to_string())
    }
}

/// Fast workspace file path search using ripgrep's `ignore` walker.
pub fn search_files(root: &Path, query: &str, limit: usize) -> Vec<String> {
    let clamped_limit = limit.clamp(1, 500);
    if !root.exists() {
        return Vec::new();
    }
    let needle = query.trim().to_lowercase();
    let mut results = Vec::with_capacity(clamped_limit.min(64));

    for dent in build_walker(root) {
        let Ok(entry) = dent else { continue };
        if !entry
            .file_type()
            .map(|ft| ft.is_file())
            .unwrap_or(false)
        {
            continue;
        }
        let Some(rel) = normalize_rel_path(root, entry.path()) else {
            continue;
        };
        if needle.is_empty() || rel.to_lowercase().contains(&needle) {
            results.push(rel);
            if results.len() >= clamped_limit {
                break;
            }
        }
    }

    results
}

struct CollectingSink<'a, M: Matcher> {
    matcher: &'a M,
    rel_path: &'a str,
    matches: &'a mut Vec<CodeSearchMatch>,
    limit: usize,
    max_per_file: usize,
    file_hits: usize,
    truncated: &'a mut bool,
}

impl<'a, M: Matcher> Sink for CollectingSink<'a, M> {
    type Error = io::Error;

    fn matched(&mut self, _searcher: &Searcher, mat: &SinkMatch<'_>) -> Result<bool, Self::Error> {
        if self.matches.len() >= self.limit {
            *self.truncated = true;
            return Ok(false);
        }

        let mut raw = mat.bytes();
        if raw.ends_with(b"\n") {
            raw = &raw[..raw.len() - 1];
        }
        if raw.ends_with(b"\r") {
            raw = &raw[..raw.len() - 1];
        }

        let (column, match_text) = match self.matcher.find(raw) {
            Ok(Some(span)) => {
                let prefix_chars = String::from_utf8_lossy(&raw[..span.start()])
                    .chars()
                    .count();
                let matched = String::from_utf8_lossy(&raw[span.start()..span.end()]).into_owned();
                ((prefix_chars + 1) as u32, matched)
            }
            _ => (1, String::new()),
        };

        let line_text: String = String::from_utf8_lossy(raw)
            .chars()
            .take(MAX_LINE_CHARS)
            .collect();

        self.matches.push(CodeSearchMatch {
            relative_path: self.rel_path.to_string(),
            line: mat.line_number().unwrap_or(1) as u32,
            column,
            line_text,
            match_text,
        });

        self.file_hits += 1;
        if self.file_hits >= self.max_per_file {
            return Ok(false);
        }
        Ok(true)
    }
}

/// Ripgrep-powered in-process workspace code search (binary-safe, gitignore-aware).
pub fn grep_files(root: &Path, query: &str, opts: GrepOptions) -> GrepResult {
    let trimmed = query.trim();
    if trimmed.is_empty() || !root.exists() {
        return GrepResult {
            matches: Vec::new(),
            truncated: false,
        };
    }
    if opts.regex && trimmed.len() > MAX_REGEX_QUERY_LEN {
        return GrepResult {
            matches: Vec::new(),
            truncated: false,
        };
    }

    let limit = opts.limit.clamp(1, 200);
    let max_per_file = opts.max_per_file.clamp(1, 64);

    let matcher = match RegexMatcherBuilder::new()
        .case_insensitive(!opts.case_sensitive)
        .fixed_strings(!opts.regex)
        .build(trimmed)
    {
        Ok(m) => m,
        Err(_) => {
            return GrepResult {
                matches: Vec::new(),
                truncated: false,
            };
        }
    };

    let mut searcher = SearcherBuilder::new()
        .binary_detection(BinaryDetection::quit(b'\x00'))
        .line_number(true)
        .build();

    let mut matches = Vec::with_capacity(limit.min(64));
    let mut truncated = false;

    for dent in build_walker(root) {
        if truncated {
            break;
        }
        let Ok(entry) = dent else { continue };
        if !entry
            .file_type()
            .map(|ft| ft.is_file())
            .unwrap_or(false)
        {
            continue;
        }
        let Ok(meta) = entry.metadata() else { continue };
        if meta.len() == 0 || meta.len() > opts.max_file_bytes {
            continue;
        }
        let Some(rel) = normalize_rel_path(root, entry.path()) else {
            continue;
        };

        let mut sink = CollectingSink {
            matcher: &matcher,
            rel_path: &rel,
            matches: &mut matches,
            limit,
            max_per_file,
            file_hits: 0,
            truncated: &mut truncated,
        };
        let _ = searcher.search_path(&matcher, entry.path(), &mut sink);
    }

    GrepResult { matches, truncated }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;
    use tempfile::tempdir;

    #[test]
    fn search_files_and_grep_respect_ignored_dirs_binary_and_utf8() {
        let dir = tempdir().unwrap();
        let root = dir.path();

        let deep = root.join("android/app/src/main/java/dev/keycode");
        fs::create_dir_all(&deep).unwrap();
        fs::write(
            deep.join("WorkspaceFilesScreen.kt"),
            "package dev.keycode\nfun Screen() {\n    val banner = \"你好 Apsis Rust Kernel\"\n}\n",
        )
        .unwrap();

        fs::create_dir_all(root.join("node_modules/pkg")).unwrap();
        fs::write(
            root.join("node_modules/pkg/index.js"),
            "const banner = 'Apsis Rust Kernel';\n",
        )
        .unwrap();

        // Binary file with NUL byte must be skipped
        fs::write(
            root.join("asset.bin"),
            [0x89u8, 0x50, 0x4e, 0x47, 0x00, b'A', b'p', b's', b'i', b's'],
        )
        .unwrap();

        fs::create_dir_all(root.join("src")).unwrap();
        fs::write(
            root.join("src/demo.ts"),
            "export const VERSION = 'v0.9.42';\nexport const name = 'apsis';\n",
        )
        .unwrap();

        // File search
        let files = search_files(root, "WorkspaceFiles", 20);
        assert_eq!(
            files,
            vec!["android/app/src/main/java/dev/keycode/WorkspaceFilesScreen.kt"]
        );
        assert!(search_files(root, "index.js", 20).is_empty());

        // Case-insensitive literal grep
        let res = grep_files(root, "apsis", GrepOptions::default());
        assert!(!res.truncated);
        assert_eq!(res.matches.len(), 2);
        assert!(res
            .matches
            .iter()
            .all(|m| !m.relative_path.contains("node_modules") && !m.relative_path.ends_with(".bin")));

        // Case-sensitive grep & UTF-8 char column accuracy
        let cs = grep_files(
            root,
            "Apsis Rust",
            GrepOptions {
                case_sensitive: true,
                ..Default::default()
            },
        );
        assert_eq!(cs.matches.len(), 1);
        assert_eq!(cs.matches[0].line, 3);
        assert_eq!(cs.matches[0].match_text, "Apsis Rust");
        // `    val banner = "你好 ` is 21 chars before `Apsis Rust` -> 1-based column 22
        assert_eq!(cs.matches[0].column, 22);

        // Regex grep
        let re = grep_files(
            root,
            r"v0\.9\.\d+",
            GrepOptions {
                regex: true,
                ..Default::default()
            },
        );
        assert_eq!(re.matches.len(), 1);
        assert_eq!(re.matches[0].match_text, "v0.9.42");

        // Truncation check
        let limited = grep_files(
            root,
            "a",
            GrepOptions {
                limit: 1,
                ..Default::default()
            },
        );
        assert_eq!(limited.matches.len(), 1);
        assert!(limited.truncated);
    }
}
