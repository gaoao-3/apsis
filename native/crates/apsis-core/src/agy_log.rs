use regex::Regex;
use rusqlite::types::ValueRef;
use rusqlite::{Connection, OpenFlags, OptionalExtension};
use serde_json::Value as JsonValue;
use std::collections::{BTreeMap, HashMap, HashSet};
use std::fs::{self, File};
use std::io::{BufRead, BufReader, Read};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::thread;
use std::time::{Duration, SystemTime, UNIX_EPOCH};

const SQLITE_MAGIC: &[u8; 16] = b"SQLite format 3\0";
const SQLITE_HEADER_BYTES: usize = 100;
const SQLITE_MIN_BYTES: u64 = 4096;
const SQLITE_WAL_HEADER_BYTES: u64 = 32;
const BUSY_TIMEOUT_MS: u64 = 600;
const INLINE_LOG_BLOB_BYTES: i64 = 128 * 1024;
const MAX_TRANSCRIPT_BYTES: u64 = 24 * 1024 * 1024;
const MAX_TELEMETRY_BLOB_BYTES: i64 = 1024 * 1024;

const TRAJECTORY_WORKSPACES_FN: u32 = 1;
const WORKSPACE_URI_FN: u32 = 1;
const TRAJECTORY_SESSION_ID_FN: u32 = 6;
const TRAJECTORY_WORKSPACE_URIS_FN: u32 = 7;

const CONTEXT_GROUP_TYPE_UNSPECIFIED: i32 = 0;
const CONTEXT_GROUP_TYPE_SYSTEM_PROMPT: i32 = 1;
const CONTEXT_GROUP_TYPE_TOOLS: i32 = 2;
const CONTEXT_GROUP_TYPE_RULES: i32 = 3;
const CONTEXT_GROUP_TYPE_MCP_TOOLS: i32 = 4;
const CONTEXT_GROUP_TYPE_SKILLS: i32 = 5;
const CONTEXT_GROUP_TYPE_SUBAGENTS: i32 = 6;
const CONTEXT_GROUP_TYPE_CHAT_MESSAGES: i32 = 7;

// ============================================================================
// Public Types
// ============================================================================

#[derive(Debug, Clone)]
pub struct AgyLogRootTarget {
    pub root_dir: String,
    pub agy_account_id: Option<String>,
}

#[derive(Debug, Clone)]
pub struct AgyLogCursorInput {
    pub file_path: String,
    pub size: u64,
    pub mtime_ns: String,
}

#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct AgyConversationSummary {
    pub title: Option<String>,
    pub workspace_name: Option<String>,
    pub root_conversation_id: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AgyLogLedgerRow {
    pub message_id: String,
    pub agy_session_id: String,
    pub thread_title: String,
    pub agy_account: Option<String>,
    pub model_id: Option<String>,
    pub input_tokens: u64,
    pub cached_tokens: u64,
    pub cache_write_tokens: u64,
    pub thinking_tokens: u64,
    pub response_tokens: u64,
    pub output_tokens: u64,
    pub created_at: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AgyLogFileBatch {
    pub file_path: String,
    pub size: u64,
    pub mtime_ns: String,
    pub rows: Vec<AgyLogLedgerRow>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AgyLogScanResult {
    pub scanned_files: u32,
    pub skipped_files: u32,
    pub batches: Vec<AgyLogFileBatch>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ContextBreakdownCategory {
    pub id: String,
    pub label: String,
    pub tokens: u64,
}

#[derive(Debug, Clone, PartialEq)]
pub struct AgyStepTelemetry {
    pub step_index: u32,
    pub is_compaction: bool,
    pub model: Option<String>,
    pub input_tokens: u64,
    pub cache_read_tokens: u64,
    pub output_tokens: u64,
    pub thinking_tokens: u64,
    pub response_tokens: u64,
    pub ttft_ms: Option<f64>,
    pub streaming_ms: Option<f64>,
    pub speed_tps: Option<f64>,
    pub max_context_tokens: u64,
    pub estimated_context_used: u64,
    pub breakdown: Vec<ContextBreakdownCategory>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AgyCompactionInfo {
    pub step_index: u32,
    pub tokens_before: Option<u64>,
    pub tokens_after: Option<u64>,
    pub summary_excerpt: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RawContextGroupItem {
    pub label: String,
    pub tokens: u64,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RawContextGroup {
    pub name: String,
    pub tokens: u64,
    pub group_type: Option<i32>,
    pub is_fixed: Option<bool>,
    pub items: Vec<RawContextGroupItem>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DecodedTrajectoryWorkspaceUris {
    pub session_id: Option<String>,
    pub workspace_paths: Vec<String>,
}

// ============================================================================
// Model Enums & Resolution (1:1 parity with daemon/src/agy/agyLogSync.ts)
// ============================================================================

fn known_model_enum(num: u32) -> Option<&'static str> {
    match num {
        246 => Some("gemini-2.5-pro"),
        281 => Some("claude-4-sonnet"),
        282 => Some("claude-4-sonnet-thinking"),
        290 => Some("claude-4-opus"),
        291 => Some("claude-4-opus-thinking"),
        312 => Some("gemini-2.5-flash"),
        313 => Some("gemini-2.5-flash-thinking"),
        330 => Some("gemini-2.5-flash-lite"),
        333 => Some("claude-sonnet-4-5"),
        334 => Some("claude-sonnet-4-5-thinking"),
        340 => Some("claude-haiku-4-5"),
        341 => Some("claude-haiku-4-5-thinking"),
        342 => Some("gpt-oss-120b-medium"),
        1320 => Some("gemini-3.8-flash-low"),
        1322 => Some("gemini-3.8-flash-tiered"),
        1402 => Some("claude-opus-5-5"),
        1417..=1419 => Some("gemini-4-argon"),
        1427 | 1437 => Some("gemini-4-carbon"),
        1525..=1527 => Some("gemini-4-hydrogen"),
        1532 | 1533 => Some("gemini-4-neon"),
        1537 => Some("gemini-pro-orchestrator-neon"),
        1667 => Some("gemini-pro-orchestrator"),
        1669 => Some("gemini-4-hydrogen-orchestrator"),
        1681 => Some("gemini-pro-orchestrator-argon"),
        _ => None,
    }
}

fn placeholder_model(upper_key: &str) -> Option<&'static str> {
    match upper_key {
        "MODEL_PLACEHOLDER_M532"
        | "MODEL_PLACEHOLDER_M534"
        | "MODEL_PLACEHOLDER_M535"
        | "MODEL_PLACEHOLDER_M537" => Some("gemini-4-neon"),
        "MODEL_PLACEHOLDER_M525" | "MODEL_PLACEHOLDER_M528" | "MODEL_PLACEHOLDER_M530" => {
            Some("gemini-4-hydrogen")
        }
        "MODEL_PLACEHOLDER_M427" => Some("gemini-4-carbon"),
        "MODEL_PLACEHOLDER_M417" | "MODEL_PLACEHOLDER_M418" | "MODEL_PLACEHOLDER_M419" => {
            Some("gemini-4-argon")
        }
        "MODEL_PLACEHOLDER_M667" => Some("gemini-pro-orchestrator"),
        "MODEL_PLACEHOLDER_M669" => Some("gemini-4-hydrogen-orchestrator"),
        "MODEL_PLACEHOLDER_M681" => Some("gemini-pro-orchestrator-argon"),
        "MODEL_PLACEHOLDER_M318" | "MODEL_PLACEHOLDER_M320" | "MODEL_PLACEHOLDER_M322" => {
            Some("gemini-3.8-flash")
        }
        "MODEL_PLACEHOLDER_M406" => Some("claude-opus-5-5-max"),
        "MODEL_PLACEHOLDER_M402" => Some("claude-opus-5-5-high"),
        "MODEL_PLACEHOLDER_M401" => Some("claude-opus-5-5-medium"),
        "MODEL_PLACEHOLDER_M400" => Some("claude-opus-5-5-low"),
        "MODEL_PLACEHOLDER_M368" => Some("claude-opus-5-5"),
        "MODEL_PLACEHOLDER_M407" => Some("claude-sonnet-5-5-max"),
        "MODEL_PLACEHOLDER_M405" => Some("claude-sonnet-5-5-high"),
        "MODEL_PLACEHOLDER_M404" => Some("claude-sonnet-5-5-medium"),
        "MODEL_PLACEHOLDER_M403" => Some("claude-sonnet-5-5-low"),
        "MODEL_PLACEHOLDER_M26" => Some("claude-opus-4-6-thinking"),
        "MODEL_PLACEHOLDER_M35" => Some("claude-sonnet-4-6"),
        "MODEL_PLACEHOLDER_M12" => Some("claude-opus-4-5-thinking"),
        "MODEL_PLACEHOLDER_M11" => Some("claude-opus-4-5"),
        "MODEL_PLACEHOLDER_M37" | "MODEL_PLACEHOLDER_M36" => Some("gemini-3.1-pro"),
        "MODEL_PLACEHOLDER_M50" => Some("gemini-3.1-flash-lite"),
        "MODEL_PLACEHOLDER_M47" | "MODEL_PLACEHOLDER_M18" => Some("gemini-3-flash"),
        "MODEL_GOOGLE_GEMINI_2_5_PRO" => Some("gemini-2.5-pro"),
        "MODEL_GOOGLE_GEMINI_2_5_FLASH" | "MODEL_GOOGLE_GEMINI_2_5_FLASH_THINKING" => {
            Some("gemini-2.5-flash")
        }
        "MODEL_GOOGLE_GEMINI_2_5_FLASH_LITE" => Some("gemini-2.5-flash-lite"),
        "MODEL_OPENAI_GPT_OSS_120B_MEDIUM" => Some("gpt-oss-120b-medium"),
        _ => None,
    }
}

pub fn decode_model_enum(raw: u64) -> Option<String> {
    let num = raw as u32;
    if num == 0 {
        return None;
    }
    if let Some(known) = known_model_enum(num) {
        return Some(known.to_string());
    }
    let key = if num >= 1000 {
        format!("MODEL_PLACEHOLDER_M{}", num - 1000)
    } else {
        format!("MODEL_PLACEHOLDER_M{num}")
    };
    if let Some(mapped) = placeholder_model(&key) {
        Some(mapped.to_string())
    } else {
        Some(key)
    }
}

pub fn is_agy_placeholder_model(model: Option<&str>) -> bool {
    let Some(s) = model else {
        return false;
    };
    let trimmed = s.trim().as_bytes();
    let prefix = b"model_placeholder_";
    if trimmed.len() <= prefix.len() {
        return false;
    }
    if !trimmed[..prefix.len()].eq_ignore_ascii_case(prefix) {
        return false;
    }
    trimmed[prefix.len()..]
        .iter()
        .all(|b| b.is_ascii_alphanumeric() || *b == b'_')
}

fn re_display_paren_suffix() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"\s*\([^)]*\)\s*$").expect("valid regex"))
}

fn slugify_display_base(base: &str) -> String {
    let mut out = String::with_capacity(base.len());
    let mut prev_dash = false;
    for ch in base.to_lowercase().chars() {
        if ch.is_ascii_lowercase() || ch.is_ascii_digit() || ch == '.' {
            out.push(ch);
            prev_dash = false;
        } else if !prev_dash {
            out.push('-');
            prev_dash = true;
        }
    }
    out.trim_matches('-').to_string()
}

pub fn resolve_agy_log_model_name(
    response_model: Option<&str>,
    model: Option<&str>,
    extra_model_enum: Option<&str>,
    display_name: Option<&str>,
    placeholder_map: Option<&HashMap<String, String>>,
) -> Option<String> {
    fn clean(v: Option<&str>) -> &str {
        v.map(str::trim).unwrap_or("")
    }
    let response = clean(response_model);
    if !response.is_empty() && !is_agy_placeholder_model(Some(response)) {
        return Some(response.to_string());
    }

    let candidates = [clean(model), clean(extra_model_enum), response];
    for cand in candidates {
        if cand.is_empty() {
            continue;
        }
        let upper = cand.to_uppercase();
        if let Some(dynamic) = placeholder_map.and_then(|m| m.get(&upper)) {
            if !dynamic.is_empty() && !is_agy_placeholder_model(Some(dynamic)) {
                return Some(dynamic.clone());
            }
        }
        if let Some(mapped) = placeholder_model(&upper) {
            return Some(mapped.to_string());
        }
        if !is_agy_placeholder_model(Some(cand)) && !upper.starts_with("MODEL_") {
            return Some(cand.to_string());
        }
    }

    let display = clean(display_name);
    if !display.is_empty() {
        let stripped = re_display_paren_suffix().replace(display, "");
        let base = stripped.trim();
        if !base.is_empty() {
            return Some(slugify_display_base(base));
        }
    }

    candidates
        .into_iter()
        .find(|c| !c.is_empty())
        .map(str::to_string)
}

// ============================================================================
// Lightweight Protobuf Wire Decoder
// ============================================================================

#[inline]
fn read_varint(buf: &[u8], off: &mut usize, limit: usize) -> u64 {
    if *off >= limit {
        return 0;
    }
    let first = buf[*off];
    if first < 0x80 {
        *off += 1;
        return u64::from(first);
    }
    let mut value: u64 = 0;
    let mut shift: u32 = 0;
    for _ in 0..10 {
        if *off >= limit {
            return value;
        }
        let byte = buf[*off];
        *off += 1;
        value |= u64::from(byte & 0x7f).wrapping_shl(shift);
        if (byte & 0x80) == 0 {
            return value;
        }
        shift += 7;
    }
    // Skip abnormally long varint bytes until terminating byte or limit.
    while *off < limit {
        let byte = buf[*off];
        *off += 1;
        if (byte & 0x80) == 0 {
            break;
        }
    }
    value
}

#[inline]
fn read_sub_limit(buf: &[u8], off: &mut usize, limit: usize) -> usize {
    let len = (read_varint(buf, off, limit) as u32) as usize;
    limit.min(off.saturating_add(len))
}

#[inline]
fn read_string(buf: &[u8], off: &mut usize, limit: usize) -> String {
    let end = read_sub_limit(buf, off, limit);
    let text = if end > *off {
        String::from_utf8_lossy(&buf[*off..end]).into_owned()
    } else {
        String::new()
    };
    *off = end;
    text
}

fn skip_field(buf: &[u8], off: &mut usize, wire_type: u32, limit: usize) {
    skip_field_depth(buf, off, wire_type, limit, 0);
}

fn skip_field_depth(buf: &[u8], off: &mut usize, wire_type: u32, limit: usize, depth: u8) {
    match wire_type {
        0 => {
            let _ = read_varint(buf, off, limit);
        }
        1 => {
            *off = limit.min(off.saturating_add(8));
        }
        2 => {
            *off = read_sub_limit(buf, off, limit);
        }
        3 => {
            if depth >= 16 {
                *off = limit;
                return;
            }
            while *off < limit {
                let tag = read_varint(buf, off, limit) as u32;
                let wt = tag & 7;
                if wt == 4 {
                    break;
                }
                skip_field_depth(buf, off, wt, limit, depth + 1);
            }
        }
        4 => {}
        5 => {
            *off = limit.min(off.saturating_add(4));
        }
        _ => {
            *off = limit;
        }
    }
}

fn read_timestamp_ms(buf: &[u8], off: &mut usize, limit: usize) -> Option<i64> {
    let end = read_sub_limit(buf, off, limit);
    let mut seconds: i64 = 0;
    let mut nanos: i32 = 0;
    while *off < end {
        let tag = read_varint(buf, off, end) as u32;
        let fn_num = tag >> 3;
        let wt = tag & 7;
        if fn_num == 1 && wt == 0 {
            seconds = read_varint(buf, off, end) as i64;
        } else if fn_num == 2 && wt == 0 {
            nanos = read_varint(buf, off, end) as i32;
        } else {
            skip_field(buf, off, wt, end);
        }
    }
    *off = end;
    if seconds <= 0 {
        return None;
    }
    let ms = seconds
        .saturating_mul(1000)
        .saturating_add(i64::from(nanos.div_euclid(1_000_000)));
    Some(ms)
}

#[inline]
fn js_round(x: f64) -> f64 {
    (x + 0.5).floor()
}

fn read_duration_ms(buf: &[u8], off: &mut usize, limit: usize) -> Option<f64> {
    let end = read_sub_limit(buf, off, limit);
    let mut seconds: i64 = 0;
    let mut nanos: i32 = 0;
    while *off < end {
        let tag = read_varint(buf, off, end) as u32;
        let fn_num = tag >> 3;
        let wt = tag & 7;
        if fn_num == 0 {
            break;
        }
        if fn_num == 1 && wt == 0 {
            seconds = read_varint(buf, off, end) as i64;
        } else if fn_num == 2 && wt == 0 {
            nanos = read_varint(buf, off, end) as i32;
        } else {
            skip_field(buf, off, wt, end);
        }
    }
    *off = end;
    let ms = (seconds as f64) * 1000.0 + js_round(f64::from(nanos) / 1_000_000.0);
    if ms.is_finite() && ms >= 0.0 {
        Some(ms)
    } else {
        None
    }
}

#[derive(Debug, Clone)]
struct DecodedModelUsage {
    model: Option<String>,
    input_tokens: u64,
    output_tokens: u64,
    cache_read_tokens: u64,
    thinking_tokens: u64,
    response_tokens: u64,
    request_id: Option<String>,
}

fn decode_model_usage(
    buf: &[u8],
    off: &mut usize,
    limit: usize,
    decode_enum_model: bool,
) -> DecodedModelUsage {
    let end = read_sub_limit(buf, off, limit);
    let mut model: Option<String> = None;
    let mut input_tokens: u64 = 0;
    let mut output_tokens: u64 = 0;
    let mut cache_read_tokens: u64 = 0;
    let mut thinking_tokens: u64 = 0;
    let mut response_tokens: u64 = 0;
    let mut request_id: Option<String> = None;

    while *off < end {
        let tag = read_varint(buf, off, end) as u32;
        let fn_num = tag >> 3;
        let wt = tag & 7;
        if fn_num == 0 {
            break;
        }
        if fn_num == 1 && wt == 0 && decode_enum_model {
            model = decode_model_enum(read_varint(buf, off, end));
        } else if fn_num == 1 && wt == 2 {
            let text = read_string(buf, off, end);
            let trimmed = text.trim();
            if !trimmed.is_empty() {
                model = Some(trimmed.to_string());
            }
        } else if fn_num == 2 && wt == 0 {
            input_tokens = read_varint(buf, off, end);
        } else if fn_num == 3 && wt == 0 {
            output_tokens = read_varint(buf, off, end);
        } else if fn_num == 5 && wt == 0 {
            cache_read_tokens = read_varint(buf, off, end);
        } else if (fn_num == 7 || fn_num == 11) && wt == 2 {
            let text = read_string(buf, off, end);
            let trimmed = text.trim();
            if !trimmed.is_empty() && request_id.is_none() {
                request_id = Some(trimmed.to_string());
            }
        } else if fn_num == 9 && wt == 0 {
            thinking_tokens = read_varint(buf, off, end);
        } else if fn_num == 10 && wt == 0 {
            response_tokens = read_varint(buf, off, end);
        } else {
            skip_field(buf, off, wt, end);
        }
    }
    *off = end;
    if response_tokens == 0 && output_tokens > 0 {
        response_tokens = output_tokens.saturating_sub(thinking_tokens);
    }
    DecodedModelUsage {
        model,
        input_tokens,
        output_tokens,
        cache_read_tokens,
        thinking_tokens,
        response_tokens,
        request_id,
    }
}

#[derive(Debug, Clone)]
struct DecodedStepMeta {
    created_at_ms: Option<i64>,
    finished_generating_at_ms: Option<i64>,
    completed_at_ms: Option<i64>,
    model_usage: Option<DecodedModelUsage>,
    generator_model: Option<String>,
    step_index: i64,
    gen_metadata_idx: Option<i64>,
    origin_cascade_id: Option<String>,
}

fn decode_step_metadata_blob(
    raw: Option<&[u8]>,
    fallback_idx: i64,
    decode_enum_model: bool,
) -> DecodedStepMeta {
    let Some(buf) = raw else {
        return DecodedStepMeta {
            created_at_ms: None,
            finished_generating_at_ms: None,
            completed_at_ms: None,
            model_usage: None,
            generator_model: None,
            step_index: fallback_idx,
            gen_metadata_idx: None,
            origin_cascade_id: None,
        };
    };
    if buf.is_empty() {
        return DecodedStepMeta {
            created_at_ms: None,
            finished_generating_at_ms: None,
            completed_at_ms: None,
            model_usage: None,
            generator_model: None,
            step_index: fallback_idx,
            gen_metadata_idx: None,
            origin_cascade_id: None,
        };
    }

    let mut off = 0usize;
    let limit = buf.len();
    let mut created_at_ms = None;
    let mut finished_generating_at_ms = None;
    let mut completed_at_ms = None;
    let mut model_usage = None;
    let mut generator_model = None;
    let mut step_index = fallback_idx;
    let mut gen_metadata_idx = None;
    let mut origin_cascade_id = None;

    while off < limit {
        let tag = read_varint(buf, &mut off, limit) as u32;
        let fn_num = tag >> 3;
        let wt = tag & 7;
        if fn_num == 0 {
            break;
        }
        if fn_num == 1 && wt == 2 {
            created_at_ms = read_timestamp_ms(buf, &mut off, limit);
        } else if fn_num == 7 && wt == 2 {
            finished_generating_at_ms = read_timestamp_ms(buf, &mut off, limit);
        } else if fn_num == 8 && wt == 2 {
            completed_at_ms = read_timestamp_ms(buf, &mut off, limit);
        } else if fn_num == 9 && wt == 2 {
            model_usage = Some(decode_model_usage(buf, &mut off, limit, decode_enum_model));
        } else if fn_num == 11 && wt == 0 {
            generator_model = decode_model_enum(read_varint(buf, &mut off, limit));
        } else if fn_num == 20 && wt == 2 {
            let sub_end = read_sub_limit(buf, &mut off, limit);
            while off < sub_end {
                let s_tag = read_varint(buf, &mut off, sub_end) as u32;
                let s_fn = s_tag >> 3;
                let s_wt = s_tag & 7;
                if s_fn == 0 {
                    break;
                }
                if s_fn == 2 && s_wt == 0 {
                    step_index = i64::from(read_varint(buf, &mut off, sub_end) as u32);
                } else if s_fn == 3 && s_wt == 0 {
                    gen_metadata_idx = Some(i64::from(read_varint(buf, &mut off, sub_end) as u32));
                } else if s_fn == 4 && s_wt == 2 {
                    let cid = read_string(buf, &mut off, sub_end).trim().to_lowercase();
                    if !cid.is_empty() {
                        origin_cascade_id = Some(cid);
                    }
                } else {
                    skip_field(buf, &mut off, s_wt, sub_end);
                }
            }
            off = sub_end;
        } else {
            skip_field(buf, &mut off, wt, limit);
        }
    }

    DecodedStepMeta {
        created_at_ms,
        finished_generating_at_ms,
        completed_at_ms,
        model_usage,
        generator_model,
        step_index,
        gen_metadata_idx,
        origin_cascade_id,
    }
}

#[derive(Debug, Clone)]
struct DecodedContextMeta {
    estimated_tokens_used: u64,
    max_context_tokens: u64,
    groups: Vec<RawContextGroup>,
}

fn decode_context_group_item(buf: &[u8], off: &mut usize, limit: usize) -> RawContextGroupItem {
    let end = read_sub_limit(buf, off, limit);
    let mut label = String::new();
    let mut tokens: u64 = 0;
    while *off < end {
        let tag = read_varint(buf, off, end) as u32;
        let fn_num = tag >> 3;
        let wt = tag & 7;
        if fn_num == 0 {
            break;
        }
        if fn_num == 1 && wt == 2 {
            label = read_string(buf, off, end).trim().to_string();
        } else if fn_num == 3 && wt == 0 {
            tokens = (read_varint(buf, off, end) as i32).max(0) as u64;
        } else {
            skip_field(buf, off, wt, end);
        }
    }
    *off = end;
    RawContextGroupItem { label, tokens }
}

fn decode_context_group(buf: &[u8], off: &mut usize, limit: usize) -> RawContextGroup {
    let end = read_sub_limit(buf, off, limit);
    let mut name = String::new();
    let mut group_type: Option<i32> = None;
    let mut is_fixed: Option<bool> = None;
    let mut tokens: u64 = 0;
    let mut items = Vec::new();
    while *off < end {
        let tag = read_varint(buf, off, end) as u32;
        let fn_num = tag >> 3;
        let wt = tag & 7;
        if fn_num == 0 {
            break;
        }
        if fn_num == 1 && wt == 2 {
            name = read_string(buf, off, end).trim().to_string();
        } else if fn_num == 2 && wt == 0 {
            group_type = Some(read_varint(buf, off, end) as i32);
        } else if fn_num == 3 && wt == 0 {
            is_fixed = Some(read_varint(buf, off, end) != 0);
        } else if fn_num == 4 && wt == 0 {
            tokens = (read_varint(buf, off, end) as i32).max(0) as u64;
        } else if fn_num == 5 && wt == 2 {
            items.push(decode_context_group_item(buf, off, end));
        } else {
            skip_field(buf, off, wt, end);
        }
    }
    *off = end;
    RawContextGroup {
        name,
        tokens,
        group_type,
        is_fixed,
        items,
    }
}

fn decode_context_window_meta(
    buf: &[u8],
    off: &mut usize,
    limit: usize,
) -> Option<DecodedContextMeta> {
    let end = read_sub_limit(buf, off, limit);
    let mut estimated_tokens_used: u64 = 0;
    let mut max_context_tokens: u64 = 0;
    let mut groups = Vec::new();

    while *off < end {
        let tag = read_varint(buf, off, end) as u32;
        let fn_num = tag >> 3;
        let wt = tag & 7;
        if fn_num == 0 {
            break;
        }
        if fn_num == 1 && wt == 0 {
            estimated_tokens_used = (read_varint(buf, off, end) as i32).max(0) as u64;
        } else if fn_num == 4 && wt == 0 {
            max_context_tokens = (read_varint(buf, off, end) as i32).max(0) as u64;
        } else if fn_num == 3 && wt == 2 {
            let tb_end = read_sub_limit(buf, off, end);
            while *off < tb_end {
                let tb_tag = read_varint(buf, off, tb_end) as u32;
                let tb_fn = tb_tag >> 3;
                let tb_wt = tb_tag & 7;
                if tb_fn == 0 {
                    break;
                }
                if tb_fn == 1 && tb_wt == 2 {
                    groups.push(decode_context_group(buf, off, tb_end));
                } else {
                    skip_field(buf, off, tb_wt, tb_end);
                }
            }
            *off = tb_end;
        } else {
            skip_field(buf, off, wt, end);
        }
    }
    *off = end;
    if groups.is_empty() && estimated_tokens_used == 0 && max_context_tokens == 0 {
        return None;
    }
    Some(DecodedContextMeta {
        estimated_tokens_used,
        max_context_tokens,
        groups,
    })
}

fn decode_string_map_entry(buf: &[u8], off: &mut usize, limit: usize) -> (String, String) {
    let end = read_sub_limit(buf, off, limit);
    let mut key = String::new();
    let mut val = String::new();
    while *off < end {
        let tag = read_varint(buf, off, end) as u32;
        let fn_num = tag >> 3;
        let wt = tag & 7;
        if fn_num == 1 && wt == 2 {
            key = read_string(buf, off, end);
        } else if fn_num == 2 && wt == 2 {
            val = read_string(buf, off, end);
        } else {
            skip_field(buf, off, wt, end);
        }
    }
    *off = end;
    (key, val)
}

#[derive(Debug, Clone)]
struct DecodedGenMeta {
    model: Option<String>,
    response_model: Option<String>,
    model_display_name: Option<String>,
    usage: Option<DecodedModelUsage>,
    extra_meta: HashMap<String, String>,
    ttft_ms: Option<f64>,
    streaming_ms: Option<f64>,
    context_window: Option<DecodedContextMeta>,
}

fn decode_gen_metadata_blob(raw: &[u8], decode_enum_model: bool) -> Option<DecodedGenMeta> {
    if raw.is_empty() {
        return None;
    }
    let mut off = 0usize;
    let limit = raw.len();

    while off < limit {
        let tag = read_varint(raw, &mut off, limit) as u32;
        let fn_num = tag >> 3;
        let wt = tag & 7;
        if fn_num == 0 {
            break;
        }
        if fn_num == 1 && wt == 2 {
            let end = read_sub_limit(raw, &mut off, limit);
            let mut model = None;
            let mut response_model = None;
            let mut model_display_name = None;
            let mut usage = None;
            let mut extra_meta = HashMap::new();
            let mut ttft_ms = None;
            let mut streaming_ms = None;
            let mut context_window = None;

            while off < end {
                let c_tag = read_varint(raw, &mut off, end) as u32;
                let c_fn = c_tag >> 3;
                let c_wt = c_tag & 7;
                if c_fn == 0 {
                    break;
                }
                if c_fn == 3 && c_wt == 0 {
                    model = decode_model_enum(read_varint(raw, &mut off, end));
                } else if c_fn == 4 && c_wt == 2 {
                    usage = Some(decode_model_usage(raw, &mut off, end, decode_enum_model));
                } else if c_fn == 9 && c_wt == 2 {
                    let cs_end = read_sub_limit(raw, &mut off, end);
                    while off < cs_end {
                        let cs_tag = read_varint(raw, &mut off, cs_end) as u32;
                        let cs_fn = cs_tag >> 3;
                        let cs_wt = cs_tag & 7;
                        if cs_fn == 0 {
                            break;
                        }
                        if cs_fn == 10 && cs_wt == 2 {
                            context_window = decode_context_window_meta(raw, &mut off, cs_end);
                        } else {
                            skip_field(raw, &mut off, cs_wt, cs_end);
                        }
                    }
                    off = cs_end;
                } else if c_fn == 11 && c_wt == 2 {
                    ttft_ms = read_duration_ms(raw, &mut off, end);
                } else if c_fn == 12 && c_wt == 2 {
                    streaming_ms = read_duration_ms(raw, &mut off, end);
                } else if c_fn == 19 && c_wt == 2 {
                    let text = read_string(raw, &mut off, end);
                    let trimmed = text.trim();
                    if !trimmed.is_empty() {
                        response_model = Some(trimmed.to_string());
                    }
                } else if c_fn == 20 && c_wt == 2 {
                    let (k, v) = decode_string_map_entry(raw, &mut off, end);
                    if !k.is_empty() {
                        extra_meta.insert(k, v);
                    }
                } else if c_fn == 21 && c_wt == 2 {
                    let text = read_string(raw, &mut off, end);
                    let trimmed = text.trim();
                    if !trimmed.is_empty() {
                        model_display_name = Some(trimmed.to_string());
                    }
                } else {
                    skip_field(raw, &mut off, c_wt, end);
                }
            }
            return Some(DecodedGenMeta {
                model,
                response_model,
                model_display_name,
                usage,
                extra_meta,
                ttft_ms,
                streaming_ms,
                context_window,
            });
        }
        skip_field(raw, &mut off, wt, limit);
    }
    None
}

// ============================================================================
// ISO-8601 UTC Formatting & Parsing
// ============================================================================

pub fn format_iso8601_utc_ms(ms: i64) -> String {
    let total_secs = ms.div_euclid(1000);
    let millis = ms.rem_euclid(1000) as u32;
    let days = total_secs.div_euclid(86_400);
    let secs_of_day = total_secs.rem_euclid(86_400) as u32;
    let hour = secs_of_day / 3600;
    let minute = (secs_of_day % 3600) / 60;
    let second = secs_of_day % 60;

    // Howard Hinnant's civil_from_days algorithm.
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = (z - era * 146_097) as u64;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let y = (yoe as i64) + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let year = if m <= 2 { y + 1 } else { y };

    format!("{year:04}-{m:02}-{d:02}T{hour:02}:{minute:02}:{second:02}.{millis:03}Z")
}

fn is_leap_year(year: i64) -> bool {
    (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)
}

fn days_in_month(year: i64, month: u32) -> u32 {
    match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 => {
            if is_leap_year(year) {
                29
            } else {
                28
            }
        }
        _ => 0,
    }
}

fn days_from_civil(year: i64, month: u32, day: u32) -> i64 {
    let y = if month <= 2 { year - 1 } else { year };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = (y - era * 400) as u64;
    let m = u64::from(month);
    let d = u64::from(day);
    let doy = (153 * (if m > 2 { m - 3 } else { m + 9 }) + 2) / 5 + d - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146_097 + (doe as i64) - 719_468
}

fn parse_ascii_digits(bytes: &[u8]) -> Option<u32> {
    if bytes.is_empty() {
        return None;
    }
    let mut acc: u32 = 0;
    for &b in bytes {
        if !b.is_ascii_digit() {
            return None;
        }
        acc = acc.checked_mul(10)?.checked_add(u32::from(b - b'0'))?;
    }
    Some(acc)
}

pub fn parse_iso8601_ms(input: &str) -> Option<i64> {
    let s = input.trim();
    let b = s.as_bytes();
    if b.len() < 10 || b[4] != b'-' || b[7] != b'-' {
        return None;
    }
    let year = i64::from(parse_ascii_digits(&b[0..4])?);
    let month = parse_ascii_digits(&b[5..7])?;
    let day = parse_ascii_digits(&b[8..10])?;
    if !(1..=12).contains(&month) || day < 1 || day > days_in_month(year, month) {
        return None;
    }

    let mut hour: u32 = 0;
    let mut minute: u32 = 0;
    let mut second: u32 = 0;
    let mut millis: u32 = 0;
    let mut tz_offset_secs: i64 = 0;

    if b.len() > 10 {
        if b[10] != b'T' && b[10] != b't' && b[10] != b' ' {
            return None;
        }
        if b.len() < 16 || b[13] != b':' {
            return None;
        }
        hour = parse_ascii_digits(&b[11..13])?;
        minute = parse_ascii_digits(&b[14..16])?;
        let mut pos = 16;
        if pos < b.len() && b[pos] == b':' {
            if pos + 3 > b.len() {
                return None;
            }
            second = parse_ascii_digits(&b[pos + 1..pos + 3])?;
            pos += 3;
            if pos < b.len() && (b[pos] == b'.' || b[pos] == b',') {
                pos += 1;
                let frac_start = pos;
                while pos < b.len() && b[pos].is_ascii_digit() {
                    pos += 1;
                }
                let frac = &b[frac_start..pos];
                if frac.is_empty() {
                    return None;
                }
                let mut m = 0u32;
                for i in 0..3 {
                    let digit = if i < frac.len() {
                        u32::from(frac[i] - b'0')
                    } else {
                        0
                    };
                    m = m * 10 + digit;
                }
                millis = m;
            }
        }
        if hour > 23 || minute > 59 || second > 59 {
            return None;
        }

        if pos < b.len() {
            match b[pos] {
                b'Z' | b'z' => {
                    if pos + 1 != b.len() {
                        return None;
                    }
                }
                b'+' | b'-' => {
                    let sign: i64 = if b[pos] == b'+' { 1 } else { -1 };
                    pos += 1;
                    let rest = &b[pos..];
                    let (tz_h, tz_m) = if rest.len() == 5 && rest[2] == b':' {
                        (
                            parse_ascii_digits(&rest[0..2])?,
                            parse_ascii_digits(&rest[3..5])?,
                        )
                    } else if rest.len() == 4 {
                        (
                            parse_ascii_digits(&rest[0..2])?,
                            parse_ascii_digits(&rest[2..4])?,
                        )
                    } else if rest.len() == 2 {
                        (parse_ascii_digits(&rest[0..2])?, 0)
                    } else {
                        return None;
                    };
                    if tz_h > 23 || tz_m > 59 {
                        return None;
                    }
                    tz_offset_secs = sign * (i64::from(tz_h) * 3600 + i64::from(tz_m) * 60);
                }
                _ => return None,
            }
        }
    }

    let days = days_from_civil(year, month, day);
    let secs = days * 86_400
        + i64::from(hour) * 3600
        + i64::from(minute) * 60
        + i64::from(second)
        - tz_offset_secs;
    Some(secs * 1000 + i64::from(millis))
}

pub fn now_utc_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

// ============================================================================
// SQLite Safety & Stat Helpers
// ============================================================================

#[cfg(unix)]
fn metadata_mtime_ns(meta: &fs::Metadata) -> i128 {
    use std::os::unix::fs::MetadataExt;
    i128::from(meta.mtime()) * 1_000_000_000 + i128::from(meta.mtime_nsec())
}

#[cfg(not(unix))]
fn metadata_mtime_ns(meta: &fs::Metadata) -> i128 {
    meta.modified()
        .ok()
        .and_then(|st| st.duration_since(UNIX_EPOCH).ok())
        .map(|d| d.as_nanos() as i128)
        .unwrap_or(0)
}

fn append_path_suffix(path: &Path, suffix: &str) -> PathBuf {
    let mut os = path.as_os_str().to_os_string();
    os.push(suffix);
    PathBuf::from(os)
}

/// Fast header check matching `agyLogSync.ts` `isSqliteReadyForRead`.
fn is_sqlite_log_ready(path: &Path) -> bool {
    let Ok(meta) = fs::metadata(path) else {
        return false;
    };
    if !meta.is_file() || meta.len() < SQLITE_MIN_BYTES {
        return false;
    }
    let Ok(mut f) = File::open(path) else {
        return false;
    };
    let mut header = [0u8; 16];
    f.read_exact(&mut header).is_ok() && &header == SQLITE_MAGIC
}

/// Strict 100-byte SQLite header + journal + WAL readiness check matching `telemetryReader.ts`.
pub fn is_sqlite_ready_for_read(db_path: &Path) -> bool {
    let Ok(info) = fs::metadata(db_path) else {
        return false;
    };
    if !info.is_file() || info.len() < SQLITE_MIN_BYTES {
        return false;
    }
    let journal_path = append_path_suffix(db_path, "-journal");
    if let Ok(journal) = fs::metadata(&journal_path) {
        if journal.len() > 0 {
            return false;
        }
    }

    let Ok(mut f) = File::open(db_path) else {
        return false;
    };
    let mut header = [0u8; SQLITE_HEADER_BYTES];
    if f.read_exact(&mut header).is_err() {
        return false;
    }
    if &header[0..16] != SQLITE_MAGIC {
        return false;
    }
    let write_version = header[18];
    let read_version = header[19];
    let page_count = u32::from_be_bytes([header[28], header[29], header[30], header[31]]);
    let schema_cookie = u32::from_be_bytes([header[40], header[41], header[42], header[43]]);
    if page_count >= 2 && schema_cookie > 0 {
        return true;
    }
    if write_version == 2 && read_version == 2 {
        let wal_path = append_path_suffix(db_path, "-wal");
        if let Ok(wal) = fs::metadata(&wal_path) {
            return wal.len() > SQLITE_WAL_HEADER_BYTES;
        }
    }
    false
}

#[derive(Debug, Clone, Copy)]
struct FileStatWithWal {
    size: u64,
    mtime_ns: i128,
}

fn stat_sqlite_with_wal(path: &Path) -> Option<FileStatWithWal> {
    let main = fs::metadata(path).ok()?;
    if !main.is_file() {
        return None;
    }
    let mut size = main.len();
    let mut mtime_ns = metadata_mtime_ns(&main);

    let wal_path = append_path_suffix(path, "-wal");
    if let Ok(wal) = fs::metadata(&wal_path) {
        // Ignore 0-byte -wal (SQLite may create empty -wal on read-only open).
        if wal.is_file() && wal.len() > 0 {
            size = size.saturating_add(wal.len());
            let wal_mtime = metadata_mtime_ns(&wal);
            if wal_mtime > mtime_ns {
                mtime_ns = wal_mtime;
            }
        }
    }
    Some(FileStatWithWal { size, mtime_ns })
}

fn open_read_only_sqlite(path: &Path) -> Option<Connection> {
    let flags = OpenFlags::SQLITE_OPEN_READ_ONLY | OpenFlags::SQLITE_OPEN_NO_MUTEX;
    let conn = Connection::open_with_flags(path, flags).ok()?;
    let _ = conn.busy_timeout(Duration::from_millis(BUSY_TIMEOUT_MS));
    Some(conn)
}

// ============================================================================
// Percent Decoding & Workspace URI Decoding
// ============================================================================

fn hex_nibble(b: u8) -> Option<u8> {
    match b {
        b'0'..=b'9' => Some(b - b'0'),
        b'a'..=b'f' => Some(b - b'a' + 10),
        b'A'..=b'F' => Some(b - b'A' + 10),
        _ => None,
    }
}

fn strict_percent_decode_utf8(input: &str) -> Result<String, ()> {
    let bytes = input.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0usize;
    while i < bytes.len() {
        if bytes[i] == b'%' {
            if i + 2 >= bytes.len() {
                return Err(());
            }
            let hi = hex_nibble(bytes[i + 1]).ok_or(())?;
            let lo = hex_nibble(bytes[i + 2]).ok_or(())?;
            out.push((hi << 4) | lo);
            i += 3;
        } else {
            out.push(bytes[i]);
            i += 1;
        }
    }
    String::from_utf8(out).map_err(|_| ())
}

pub fn decode_workspace_uri_to_path(uri_text: &str) -> Option<String> {
    let trimmed = uri_text.trim();
    if trimmed.is_empty() {
        return None;
    }
    if trimmed.len() < 7 || !trimmed.as_bytes()[..7].eq_ignore_ascii_case(b"file://") {
        return Some(trimmed.to_string());
    }
    let parsed = url::Url::parse(trimmed).ok()?;
    if let Ok(path_buf) = parsed.to_file_path() {
        if let Some(s) = path_buf.to_str() {
            return Some(s.to_string());
        }
    }
    let raw_pathname = parsed.path();
    match strict_percent_decode_utf8(raw_pathname) {
        Ok(decoded) => Some(decoded),
        Err(()) => Some(raw_pathname.to_string()),
    }
}

fn parse_workspace_basename(raw: &str) -> Option<String> {
    if raw.trim().is_empty() {
        return None;
    }
    let decode_uri = |uri: &str| -> Option<String> {
        let trimmed = uri.trim();
        if trimmed.is_empty() {
            return None;
        }
        let pathname = if trimmed.len() >= 7
            && trimmed.as_bytes()[..7].eq_ignore_ascii_case(b"file://")
        {
            let parsed = url::Url::parse(trimmed).ok()?;
            strict_percent_decode_utf8(parsed.path()).ok()?
        } else {
            trimmed.to_string()
        };
        let stripped = pathname.trim_end_matches('/');
        stripped
            .rsplit('/')
            .next()
            .filter(|s| !s.is_empty())
            .map(str::to_string)
    };

    if let Ok(parsed) = serde_json::from_str::<JsonValue>(raw) {
        match parsed {
            JsonValue::Array(arr) => {
                for item in arr {
                    if let Some(s) = item.as_str() {
                        if let Some(base) = decode_uri(s) {
                            return Some(base);
                        }
                    }
                }
                return None;
            }
            JsonValue::String(s) => return decode_uri(&s),
            _ => {}
        }
    }
    decode_uri(raw)
}

// ============================================================================
// Part 1: Conversation Summaries & Incremental Log Scanner
// ============================================================================

fn read_text_col(row: &rusqlite::Row<'_>, idx: usize) -> Option<String> {
    match row.get_ref(idx).ok()? {
        ValueRef::Text(b) => Some(String::from_utf8_lossy(b).into_owned()),
        _ => None,
    }
}

pub fn read_conversation_summaries(root_dir: &Path) -> HashMap<String, AgyConversationSummary> {
    let mut map = HashMap::new();
    let summary_db = root_dir.join("conversation_summaries.db");
    if !is_sqlite_log_ready(&summary_db) {
        return map;
    }
    let Some(conn) = open_read_only_sqlite(&summary_db) else {
        return map;
    };

    let mut has_parent = false;
    if let Ok(mut pragma_stmt) = conn.prepare("PRAGMA table_info(conversation_summaries)") {
        if let Ok(mut rows) = pragma_stmt.query([]) {
            while let Ok(Some(row)) = rows.next() {
                if let Some(col_name) = read_text_col(row, 1) {
                    if col_name.eq_ignore_ascii_case("parent_conversation_id") {
                        has_parent = true;
                        break;
                    }
                }
            }
        }
    }

    let sql = if has_parent {
        "SELECT conversation_id, title, workspace_uris, parent_conversation_id FROM conversation_summaries"
    } else {
        "SELECT conversation_id, title, workspace_uris FROM conversation_summaries"
    };

    struct RawEntry {
        title: Option<String>,
        workspace_name: Option<String>,
        parent_id: Option<String>,
    }

    let mut raw_by_id: HashMap<String, RawEntry> = HashMap::new();
    let Ok(mut stmt) = conn.prepare(sql) else {
        return map;
    };
    let Ok(mut rows) = stmt.query([]) else {
        return map;
    };

    while let Ok(Some(row)) = rows.next() {
        let Some(cid_raw) = read_text_col(row, 0) else {
            continue;
        };
        let id = cid_raw.trim().to_lowercase();
        if id.is_empty() {
            continue;
        }
        let title = read_text_col(row, 1).and_then(|t| {
            let trimmed = t.trim();
            if trimmed.is_empty() {
                None
            } else {
                Some(trimmed.to_string())
            }
        });
        let workspace_name = read_text_col(row, 2).and_then(|w| parse_workspace_basename(&w));
        let parent_id = if has_parent {
            read_text_col(row, 3).and_then(|p| {
                let trimmed = p.trim();
                if trimmed.is_empty() {
                    None
                } else {
                    Some(trimmed.to_lowercase())
                }
            })
        } else {
            None
        };
        raw_by_id.insert(
            id,
            RawEntry {
                title,
                workspace_name,
                parent_id,
            },
        );
    }

    for (id, entry) in &raw_by_id {
        let mut root_id: Option<String> = None;
        if let Some(ref pid) = entry.parent_id {
            let mut cursor: Option<&str> = Some(pid.as_str());
            let mut visited: HashSet<&str> = HashSet::new();
            visited.insert(id.as_str());
            for _depth in 0..8 {
                let Some(cur) = cursor else {
                    break;
                };
                if visited.contains(cur) {
                    break;
                }
                visited.insert(cur);
                root_id = Some(cur.to_string());
                cursor = raw_by_id.get(cur).and_then(|e| e.parent_id.as_deref());
            }
        }
        let root_info = root_id.as_deref().and_then(|rid| raw_by_id.get(rid));
        map.insert(
            id.clone(),
            AgyConversationSummary {
                title: root_info
                    .and_then(|r| r.title.clone())
                    .or_else(|| entry.title.clone()),
                workspace_name: root_info
                    .and_then(|r| r.workspace_name.clone())
                    .or_else(|| entry.workspace_name.clone()),
                root_conversation_id: root_id,
            },
        );
    }

    map
}

fn build_placeholder_map<'a>(
    gens: impl Iterator<Item = &'a DecodedGenMeta>,
) -> HashMap<String, String> {
    let mut map: HashMap<String, String> = HashMap::new();
    let mut authoritative: HashSet<String> = HashSet::new();
    for gen in gens {
        let resolved = resolve_agy_log_model_name(
            gen.response_model.as_deref(),
            gen.usage
                .as_ref()
                .and_then(|u| u.model.as_deref())
                .or(gen.model.as_deref()),
            gen.extra_meta.get("model_enum").map(String::as_str),
            gen.model_display_name.as_deref(),
            None,
        );
        let Some(resolved) = resolved else {
            continue;
        };
        if is_agy_placeholder_model(Some(&resolved)) {
            continue;
        }
        let has_response = gen
            .response_model
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty())
            .is_some_and(|s| !is_agy_placeholder_model(Some(s)));

        let raws = [
            gen.extra_meta.get("model_enum").map(String::as_str),
            gen.model.as_deref(),
            gen.usage.as_ref().and_then(|u| u.model.as_deref()),
        ];
        for raw in raws.into_iter().flatten() {
            if !is_agy_placeholder_model(Some(raw)) {
                continue;
            }
            let key = raw.trim().to_uppercase();
            if !map.contains_key(&key) || (has_response && !authoritative.contains(&key)) {
                map.insert(key.clone(), resolved.clone());
                if has_response {
                    authoritative.insert(key);
                }
            }
        }
    }
    map
}

fn match_gen_metadata<'a>(
    meta: &DecodedStepMeta,
    gen_map: &'a BTreeMap<i64, DecodedGenMeta>,
) -> Option<&'a DecodedGenMeta> {
    let step_usage = meta.model_usage.as_ref()?;
    let candidate = gen_map.get(&meta.gen_metadata_idx.unwrap_or(0))?;
    let gen_usage = candidate.usage.as_ref()?;
    if let (Some(sr), Some(gr)) = (
        step_usage.request_id.as_deref(),
        gen_usage.request_id.as_deref(),
    ) {
        return if sr == gr { Some(candidate) } else { None };
    }
    let has_tokens = step_usage.input_tokens > 0
        || step_usage.output_tokens > 0
        || step_usage.cache_read_tokens > 0;
    if has_tokens
        && step_usage.input_tokens == gen_usage.input_tokens
        && step_usage.output_tokens == gen_usage.output_tokens
        && step_usage.cache_read_tokens == gen_usage.cache_read_tokens
    {
        Some(candidate)
    } else {
        None
    }
}

struct ExtractedStep {
    step_index: i64,
    at_ms: i64,
    model: Option<String>,
    input_tokens: u64,
    cached_tokens: u64,
    cache_write_tokens: u64,
    thinking_tokens: u64,
    response_tokens: u64,
    output_tokens: u64,
}

fn infer_step_models(steps: &[ExtractedStep]) -> Vec<Option<String>> {
    let mut models: Vec<Option<String>> = steps.iter().map(|s| s.model.clone()).collect();
    let is_resolved = |m: &Option<String>| -> bool {
        m.as_deref()
            .is_some_and(|s| !s.is_empty() && !is_agy_placeholder_model(Some(s)))
    };
    for i in 0..models.len() {
        if is_resolved(&models[i]) {
            continue;
        }
        let mut inferred: Option<String> = None;
        for prev in (0..i).rev() {
            if is_resolved(&models[prev]) {
                inferred = models[prev].clone();
                break;
            }
        }
        if inferred.is_none() {
            for next in (i + 1)..models.len() {
                if is_resolved(&models[next]) {
                    inferred = models[next].clone();
                    break;
                }
            }
        }
        if inferred.is_some() {
            models[i] = inferred;
        }
    }
    models
}

fn to_ledger_rows(
    steps: &[ExtractedStep],
    session_id: &str,
    agy_account_id: Option<&str>,
    summary: Option<&AgyConversationSummary>,
) -> Vec<AgyLogLedgerRow> {
    let norm_cid = session_id.to_lowercase();
    let effective_session_id = summary
        .and_then(|s| s.root_conversation_id.as_deref())
        .filter(|s| !s.is_empty())
        .unwrap_or(&norm_cid);
    let models = infer_step_models(steps);

    let title_opt = summary
        .and_then(|s| s.title.as_deref())
        .filter(|s| !s.is_empty());
    let ws_opt = summary
        .and_then(|s| s.workspace_name.as_deref())
        .filter(|s| !s.is_empty());
    let display_title = if let Some(t) = title_opt {
        t.to_string()
    } else if let Some(ws) = ws_opt {
        format!("{ws} · Antigravity")
    } else {
        let short: String = effective_session_id.chars().take(8).collect();
        format!("Antigravity {short}")
    };

    steps
        .iter()
        .enumerate()
        .map(|(i, s)| AgyLogLedgerRow {
            message_id: format!("agylog:{norm_cid}:{}", s.step_index),
            agy_session_id: effective_session_id.to_string(),
            thread_title: display_title.clone(),
            agy_account: agy_account_id.map(str::to_string),
            model_id: models[i].clone(),
            input_tokens: s.input_tokens,
            cached_tokens: s.cached_tokens,
            cache_write_tokens: s.cache_write_tokens,
            thinking_tokens: s.thinking_tokens,
            response_tokens: s.response_tokens,
            output_tokens: s.output_tokens,
            created_at: format_iso8601_utc_ms(s.at_ms),
        })
        .collect()
}

fn read_idx_col(row: &rusqlite::Row<'_>, col: usize) -> Option<i64> {
    match row.get_ref(col).ok()? {
        ValueRef::Integer(n) => Some(n),
        ValueRef::Real(f) if f.is_finite() => Some(f as i64),
        ValueRef::Text(b) => std::str::from_utf8(b)
            .ok()
            .and_then(|s| s.trim().parse::<f64>().ok())
            .filter(|f| f.is_finite())
            .map(|f| f as i64),
        _ => None,
    }
}

fn read_agy_sqlite_metadata_rows(
    conn: &Connection,
    table: &str,
    column: &str,
) -> rusqlite::Result<Vec<(i64, Vec<u8>)>> {
    let sql = format!(
        "SELECT rowid AS row_id, idx, \
          CASE typeof({column}) \
            WHEN 'null' THEN NULL \
            WHEN 'blob' THEN CASE WHEN length({column}) > {INLINE_LOG_BLOB_BYTES} THEN 1 ELSE {column} END \
            ELSE 0 \
          END AS data \
        FROM {table} ORDER BY rowid ASC"
    );
    let mut scan_stmt = conn.prepare(&sql)?;
    let mut rows = scan_stmt.query([])?;
    let mut entries: Vec<(i64, Vec<u8>)> = Vec::new();
    let mut oversized: Vec<(i64, i64)> = Vec::new();

    while let Some(row) = rows.next()? {
        let data_ref = row.get_ref(2)?;
        match data_ref {
            ValueRef::Null => continue,
            ValueRef::Integer(0) => continue,
            ValueRef::Integer(1) => {
                if let (Ok(ValueRef::Integer(row_id)), Some(idx)) =
                    (row.get_ref(0), read_idx_col(row, 1))
                {
                    oversized.push((row_id, idx));
                }
            }
            ValueRef::Blob(bytes) => {
                if let Some(idx) = read_idx_col(row, 1) {
                    entries.push((idx, bytes.to_vec()));
                }
            }
            _ => continue,
        }
    }
    drop(rows);
    drop(scan_stmt);

    if !oversized.is_empty() {
        let fetch_sql = format!("SELECT {column} AS data FROM {table} WHERE rowid = ?1");
        let mut fetch_stmt = conn.prepare(&fetch_sql)?;
        for (row_id, idx) in oversized {
            if let Ok(Some(blob)) = fetch_stmt
                .query_row([row_id], |r| match r.get_ref(0)? {
                    ValueRef::Blob(b) => Ok(Some(b.to_vec())),
                    _ => Ok(None),
                })
                .optional()
                .map(Option::flatten)
            {
                entries.push((idx, blob));
            }
        }
    }

    entries.sort_by_key(|(idx, _)| *idx);
    Ok(entries)
}

pub fn extract_agy_conversation_db_rows(
    file: &Path,
    session_id: &str,
    agy_account_id: Option<&str>,
    fallback_at_ms: i64,
    summary: Option<&AgyConversationSummary>,
) -> Option<Vec<AgyLogLedgerRow>> {
    let norm_cid = session_id.to_lowercase();
    let conn = open_read_only_sqlite(file)?;

    let mut gen_map: BTreeMap<i64, DecodedGenMeta> = BTreeMap::new();
    if let Ok(gen_rows) = read_agy_sqlite_metadata_rows(&conn, "gen_metadata", "data") {
        for (idx, blob) in gen_rows {
            if let Some(decoded) = decode_gen_metadata_blob(&blob, true) {
                gen_map.insert(idx, decoded);
            }
        }
    }

    let placeholder_map = build_placeholder_map(gen_map.values());

    let step_rows = match read_agy_sqlite_metadata_rows(&conn, "steps", "metadata") {
        Ok(rows) => rows,
        Err(_) => return Some(Vec::new()),
    };

    let mut extracted = Vec::new();
    for (idx, blob) in step_rows {
        let meta = decode_step_metadata_blob(Some(&blob), idx, true);
        if let Some(ref origin) = meta.origin_cascade_id {
            if origin != &norm_cid {
                continue;
            }
        }
        let Some(ref usage) = meta.model_usage else {
            continue;
        };
        let input_tokens = usage.input_tokens;
        let output_tokens = usage.output_tokens;
        let cached_tokens = usage.cache_read_tokens;
        if input_tokens == 0 && output_tokens == 0 && cached_tokens == 0 {
            continue;
        }

        let gen = match_gen_metadata(&meta, &gen_map);
        let model = resolve_agy_log_model_name(
            gen.and_then(|g| g.response_model.as_deref()),
            usage
                .model
                .as_deref()
                .or(meta.generator_model.as_deref())
                .or_else(|| gen.and_then(|g| g.model.as_deref())),
            gen.and_then(|g| g.extra_meta.get("model_enum").map(String::as_str)),
            gen.and_then(|g| g.model_display_name.as_deref()),
            Some(&placeholder_map),
        );
        let at_ms = meta
            .finished_generating_at_ms
            .or(meta.completed_at_ms)
            .or(meta.created_at_ms)
            .unwrap_or(fallback_at_ms);

        extracted.push(ExtractedStep {
            step_index: meta.step_index,
            at_ms,
            model,
            input_tokens,
            cached_tokens,
            cache_write_tokens: 0,
            thinking_tokens: usage.thinking_tokens,
            response_tokens: usage.response_tokens,
            output_tokens,
        });
    }

    Some(to_ledger_rows(&extracted, &norm_cid, agy_account_id, summary))
}

fn json_non_neg_int(val: Option<&JsonValue>) -> u64 {
    let Some(JsonValue::Number(n)) = val else {
        return 0;
    };
    if let Some(u) = n.as_u64() {
        return u;
    }
    if let Some(i) = n.as_i64() {
        return if i > 0 { i as u64 } else { 0 };
    }
    if let Some(f) = n.as_f64() {
        if f.is_finite() && f > 0.0 {
            return f.trunc() as u64;
        }
    }
    0
}

fn json_step_index(val: Option<&JsonValue>) -> Option<i64> {
    let JsonValue::Number(n) = val? else {
        return None;
    };
    if let Some(i) = n.as_i64() {
        return Some(i);
    }
    if let Some(u) = n.as_u64() {
        return i64::try_from(u).ok();
    }
    n.as_f64().filter(|f| f.is_finite()).map(|f| f.trunc() as i64)
}

pub fn extract_agy_transcript_fallback_rows(
    file: &Path,
    session_id: &str,
    agy_account_id: Option<&str>,
    fallback_at_ms: i64,
    summary: Option<&AgyConversationSummary>,
) -> Vec<AgyLogLedgerRow> {
    let Ok(f) = File::open(file) else {
        return Vec::new();
    };
    let mut reader = BufReader::with_capacity(64 * 1024, f);
    let mut line_buf = Vec::with_capacity(4096);
    let mut extracted = Vec::new();
    let mut line_index: i64 = 0;

    loop {
        line_buf.clear();
        if line_buf.capacity() > 256 * 1024 {
            line_buf.shrink_to(4096);
        }
        let Ok(n) = reader.read_until(b'\n', &mut line_buf) else {
            break;
        };
        if n == 0 {
            break;
        }
        let line = String::from_utf8_lossy(&line_buf);
        if !line.contains("_tokens\"") {
            continue;
        }
        let Ok(JsonValue::Object(rec)) = serde_json::from_str::<JsonValue>(line.trim()) else {
            continue;
        };

        let input_tokens = json_non_neg_int(rec.get("input_tokens"));
        let output_tokens = json_non_neg_int(rec.get("output_tokens"));
        let cached_tokens = json_non_neg_int(rec.get("cache_read_tokens"));
        let cw = json_non_neg_int(rec.get("cache_write_tokens"));
        let cache_write_tokens = if cw > 0 {
            cw
        } else {
            json_non_neg_int(rec.get("cache_creation_tokens"))
        };
        if input_tokens == 0
            && output_tokens == 0
            && cached_tokens == 0
            && cache_write_tokens == 0
        {
            continue;
        }

        let thinking_tokens = json_non_neg_int(rec.get("thinking_tokens"));
        let rt = json_non_neg_int(rec.get("response_tokens"));
        let response_tokens = if rt > 0 {
            rt
        } else {
            output_tokens.saturating_sub(thinking_tokens)
        };
        let step_index = match json_step_index(rec.get("step_index")) {
            Some(idx) => idx,
            None => {
                let idx = line_index;
                line_index += 1;
                idx
            }
        };
        let model = resolve_agy_log_model_name(
            rec.get("response_model").and_then(JsonValue::as_str),
            rec.get("model").and_then(JsonValue::as_str),
            None,
            rec.get("model_display_name").and_then(JsonValue::as_str),
            None,
        );
        let at_ms = rec
            .get("created_at")
            .and_then(JsonValue::as_str)
            .and_then(parse_iso8601_ms)
            .unwrap_or(fallback_at_ms);

        extracted.push(ExtractedStep {
            step_index,
            at_ms,
            model,
            input_tokens,
            cached_tokens,
            cache_write_tokens,
            thinking_tokens,
            response_tokens,
            output_tokens,
        });
    }

    to_ledger_rows(&extracted, session_id, agy_account_id, summary)
}

fn is_session_uuid_bytes(b: &[u8]) -> bool {
    if b.len() != 36 {
        return false;
    }
    for (i, &ch) in b.iter().enumerate() {
        if matches!(i, 8 | 13 | 18 | 23) {
            if ch != b'-' {
                return false;
            }
        } else if !ch.is_ascii_hexdigit() {
            return false;
        }
    }
    true
}

fn extract_session_db_id(file_name: &str) -> Option<String> {
    let b = file_name.as_bytes();
    if b.len() != 39 {
        return None;
    }
    if !b[36..39].eq_ignore_ascii_case(b".db") || !is_session_uuid_bytes(&b[..36]) {
        return None;
    }
    Some(file_name[..36].to_ascii_lowercase())
}

enum ScanWorkKind {
    ConversationDb,
    TranscriptJsonl,
}

struct ScanWorkItem {
    kind: ScanWorkKind,
    file_path: PathBuf,
    file_path_str: String,
    session_id: String,
    agy_account_id: Option<String>,
    size: u64,
    mtime_ns_str: String,
    fallback_at_ms: i64,
    summaries: Arc<HashMap<String, AgyConversationSummary>>,
}

fn execute_scan_work_item(item: &ScanWorkItem) -> Option<AgyLogFileBatch> {
    let summary = item.summaries.get(&item.session_id);
    match item.kind {
        ScanWorkKind::ConversationDb => {
            let rows = extract_agy_conversation_db_rows(
                &item.file_path,
                &item.session_id,
                item.agy_account_id.as_deref(),
                item.fallback_at_ms,
                summary,
            )?;
            Some(AgyLogFileBatch {
                file_path: item.file_path_str.clone(),
                size: item.size,
                mtime_ns: item.mtime_ns_str.clone(),
                rows,
            })
        }
        ScanWorkKind::TranscriptJsonl => {
            let rows = extract_agy_transcript_fallback_rows(
                &item.file_path,
                &item.session_id,
                item.agy_account_id.as_deref(),
                item.fallback_at_ms,
                summary,
            );
            Some(AgyLogFileBatch {
                file_path: item.file_path_str.clone(),
                size: item.size,
                mtime_ns: item.mtime_ns_str.clone(),
                rows,
            })
        }
    }
}

pub fn scan_agy_logs_incremental(
    roots: &[AgyLogRootTarget],
    cursors: &[AgyLogCursorInput],
) -> AgyLogScanResult {
    let cursor_map: HashMap<&str, (u64, &str)> = cursors
        .iter()
        .map(|c| (c.file_path.as_str(), (c.size, c.mtime_ns.as_str())))
        .collect();

    let mut ready_db_sessions: HashSet<String> = HashSet::new();
    let mut scanned_files: u32 = 0;
    let mut skipped_files: u32 = 0;
    let mut work_items: Vec<ScanWorkItem> = Vec::new();

    for target in roots {
        let root_path = Path::new(&target.root_dir);
        let summaries = Arc::new(read_conversation_summaries(root_path));

        // 1. Scan conversations/<uuid>.db
        let conv_dir = root_path.join("conversations");
        if let Ok(rd) = fs::read_dir(&conv_dir) {
            for entry in rd.flatten() {
                let Ok(ft) = entry.file_type() else {
                    continue;
                };
                if ft.is_dir() {
                    continue;
                }
                let file_name = entry.file_name();
                let Some(name_str) = file_name.to_str() else {
                    continue;
                };
                let Some(session_id) = extract_session_db_id(name_str) else {
                    continue;
                };
                let file_path = entry.path();
                let Some(stat) = stat_sqlite_with_wal(&file_path) else {
                    continue;
                };

                scanned_files = scanned_files.saturating_add(1);
                ready_db_sessions.insert(session_id.clone());

                let file_path_str = file_path.to_string_lossy().into_owned();
                let mtime_ns_str = stat.mtime_ns.to_string();
                if let Some(&(prev_size, prev_mtime)) = cursor_map.get(file_path_str.as_str()) {
                    if prev_size == stat.size && prev_mtime == mtime_ns_str {
                        skipped_files = skipped_files.saturating_add(1);
                        continue;
                    }
                }

                if !is_sqlite_log_ready(&file_path) {
                    skipped_files = skipped_files.saturating_add(1);
                    continue;
                }

                let fallback_at_ms = (stat.mtime_ns / 1_000_000) as i64;
                work_items.push(ScanWorkItem {
                    kind: ScanWorkKind::ConversationDb,
                    file_path,
                    file_path_str,
                    session_id,
                    agy_account_id: target.agy_account_id.clone(),
                    size: stat.size,
                    mtime_ns_str,
                    fallback_at_ms,
                    summaries: Arc::clone(&summaries),
                });
            }
        }

        // 2. Fallback scan brain/<uuid>/.system_generated/logs/transcript.jsonl
        let brain_dir = root_path.join("brain");
        if let Ok(rd) = fs::read_dir(&brain_dir) {
            for entry in rd.flatten() {
                let Ok(ft) = entry.file_type() else {
                    continue;
                };
                if !ft.is_dir() && !ft.is_symlink() {
                    continue;
                }
                let dir_name = entry.file_name();
                let Some(name_str) = dir_name.to_str() else {
                    continue;
                };
                if !is_session_uuid_bytes(name_str.as_bytes()) {
                    continue;
                }
                let session_id = name_str.to_ascii_lowercase();
                if ready_db_sessions.contains(&session_id) {
                    continue;
                }

                let file_path = entry
                    .path()
                    .join(".system_generated")
                    .join("logs")
                    .join("transcript.jsonl");
                let Ok(meta) = fs::metadata(&file_path) else {
                    continue;
                };
                if !meta.is_file() {
                    continue;
                }
                let size = meta.len();
                if size == 0 || size > MAX_TRANSCRIPT_BYTES {
                    continue;
                }

                scanned_files = scanned_files.saturating_add(1);
                let file_path_str = file_path.to_string_lossy().into_owned();
                let mtime_ns = metadata_mtime_ns(&meta);
                let mtime_ns_str = mtime_ns.to_string();
                if let Some(&(prev_size, prev_mtime)) = cursor_map.get(file_path_str.as_str()) {
                    if prev_size == size && prev_mtime == mtime_ns_str {
                        skipped_files = skipped_files.saturating_add(1);
                        continue;
                    }
                }

                let fallback_at_ms = (mtime_ns / 1_000_000) as i64;
                work_items.push(ScanWorkItem {
                    kind: ScanWorkKind::TranscriptJsonl,
                    file_path,
                    file_path_str,
                    session_id,
                    agy_account_id: target.agy_account_id.clone(),
                    size,
                    mtime_ns_str,
                    fallback_at_ms,
                    summaries: Arc::clone(&summaries),
                });
            }
        }
    }

    if work_items.is_empty() {
        return AgyLogScanResult {
            scanned_files,
            skipped_files,
            batches: Vec::new(),
        };
    }

    if work_items.len() <= 2 {
        let batches = work_items
            .iter()
            .filter_map(execute_scan_work_item)
            .collect();
        return AgyLogScanResult {
            scanned_files,
            skipped_files,
            batches,
        };
    }

    let hw_threads = thread::available_parallelism()
        .map(|n| n.get())
        .unwrap_or(4);
    let worker_count = hw_threads.clamp(4, 8).min(work_items.len());
    let next_idx = AtomicUsize::new(0);
    let slots: Vec<Mutex<Option<AgyLogFileBatch>>> =
        (0..work_items.len()).map(|_| Mutex::new(None)).collect();

    thread::scope(|scope| {
        for _ in 0..worker_count {
            let next_ref = &next_idx;
            let items_ref = &work_items;
            let slots_ref = &slots;
            scope.spawn(move || loop {
                let i = next_ref.fetch_add(1, Ordering::Relaxed);
                if i >= items_ref.len() {
                    break;
                }
                if let Some(batch) = execute_scan_work_item(&items_ref[i]) {
                    if let Ok(mut guard) = slots_ref[i].lock() {
                        *guard = Some(batch);
                    }
                }
            });
        }
    });

    let batches = slots
        .into_iter()
        .filter_map(|slot| slot.into_inner().ok().flatten())
        .collect();

    AgyLogScanResult {
        scanned_files,
        skipped_files,
        batches,
    }
}

// ============================================================================
// Part 2: Context Breakdown Classification & 2% Calibration
// ============================================================================

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum ContextBucket {
    System = 0,
    ToolsMcp = 1,
    Conversation = 2,
    ToolOutputs = 3,
    Thinking = 4,
}

const CONTEXT_BUCKETS: [(ContextBucket, &str, &str); 5] = [
    (ContextBucket::System, "system", "系统指令与规则"),
    (ContextBucket::ToolsMcp, "tools_mcp", "工具与 MCP 定义"),
    (
        ContextBucket::Conversation,
        "conversation",
        "对话历史（用户/助手）",
    ),
    (ContextBucket::ToolOutputs, "tool_outputs", "工具调用与输出"),
    (ContextBucket::Thinking, "thinking", "思考 / 推理残留"),
];

fn re_leading_idx() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^\d+\s*:\s*").expect("valid regex"))
}

fn re_chat_system() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"^(?:system_?message|system|instruction|rule|prompt)$").expect("valid regex")
    })
}

fn re_thinking() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"think|reason|thought").expect("valid regex"))
}

fn re_chat_tool_output() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(
            r"^(?:generic|tool_?(?:result|output|response|call)|function_?response|command_?output|run_?command|read_?file|view_?file|write_?file|edit_?file|grep_?search|find_?by_?name|list_?dir|mcp_?tool|browser|code_?action)|tool_?(?:result|output|response)|function_?response|command_?output",
        )
        .expect("valid regex")
    })
}

fn re_fixed_tools_mcp() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"mcp|skill|subagent|schema|declaration|tool_?def|definition|plugin")
            .expect("valid regex")
    })
}

fn re_group_system() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"system|instruction|rule|prompt|memory|context_file|workspace|persona|identity")
            .expect("valid regex")
    })
}

fn re_group_tools_exact() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^(?:built[-_ ]?in[-_ ]?)?tools?$").expect("valid regex"))
}

fn re_group_tool_outputs() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| {
        Regex::new(r"tool|command|bash|file|search|output|result|diff|browser|artifact")
            .expect("valid regex")
    })
}

fn re_chat_messages_name() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"^chat\s*messages?$").expect("valid regex"))
}

fn classify_chat_message_item_label(label: &str) -> ContextBucket {
    let trimmed = label.trim();
    let stripped = re_leading_idx().replace(trimmed, "");
    let normalized = stripped.to_lowercase();
    if normalized.is_empty() {
        return ContextBucket::Conversation;
    }
    if re_chat_system().is_match(&normalized) {
        return ContextBucket::System;
    }
    if re_thinking().is_match(&normalized) {
        return ContextBucket::Thinking;
    }
    if re_chat_tool_output().is_match(&normalized) {
        return ContextBucket::ToolOutputs;
    }
    ContextBucket::Conversation
}

fn classify_fixed_item_label(label: &str) -> ContextBucket {
    let lower = label.trim().to_lowercase();
    if re_fixed_tools_mcp().is_match(&lower) {
        return ContextBucket::ToolsMcp;
    }
    if re_thinking().is_match(&lower) {
        return ContextBucket::Thinking;
    }
    ContextBucket::System
}

fn classify_context_group_fallback(g: &RawContextGroup) -> ContextBucket {
    if let Some(gt) = g.group_type {
        match gt {
            CONTEXT_GROUP_TYPE_SYSTEM_PROMPT | CONTEXT_GROUP_TYPE_RULES => {
                return ContextBucket::System;
            }
            CONTEXT_GROUP_TYPE_TOOLS
            | CONTEXT_GROUP_TYPE_MCP_TOOLS
            | CONTEXT_GROUP_TYPE_SKILLS
            | CONTEXT_GROUP_TYPE_SUBAGENTS => {
                return ContextBucket::ToolsMcp;
            }
            CONTEXT_GROUP_TYPE_CHAT_MESSAGES => {
                return ContextBucket::Conversation;
            }
            CONTEXT_GROUP_TYPE_UNSPECIFIED => {
                return if g.is_fixed == Some(false) {
                    ContextBucket::Conversation
                } else {
                    ContextBucket::System
                };
            }
            _ => {}
        }
    }

    let lower = g.name.trim().to_lowercase();
    if re_group_system().is_match(&lower) {
        return ContextBucket::System;
    }
    if lower == "unspecified" {
        return if g.is_fixed == Some(false) {
            ContextBucket::Conversation
        } else {
            ContextBucket::System
        };
    }
    if re_group_tools_exact().is_match(&lower)
        || re_fixed_tools_mcp().is_match(&lower)
        || (g.is_fixed == Some(true) && lower.contains("tool"))
    {
        return ContextBucket::ToolsMcp;
    }
    if re_thinking().is_match(&lower) {
        return ContextBucket::Thinking;
    }
    if re_group_tool_outputs().is_match(&lower) {
        return ContextBucket::ToolOutputs;
    }
    if g.is_fixed == Some(true) {
        ContextBucket::System
    } else {
        ContextBucket::Conversation
    }
}

pub fn normalize_agy_context_breakdown(
    raw_groups: &[RawContextGroup],
) -> Vec<ContextBreakdownCategory> {
    let mut totals = [0u64; 5];

    for g in raw_groups {
        if g.tokens == 0 {
            continue;
        }
        let lower = g.name.trim().to_lowercase();
        let is_chat_messages_group = g.group_type == Some(CONTEXT_GROUP_TYPE_CHAT_MESSAGES)
            || (g.group_type.is_none()
                && g.is_fixed != Some(true)
                && re_chat_messages_name().is_match(&lower));
        let is_unspecified_group = g.group_type == Some(CONTEXT_GROUP_TYPE_UNSPECIFIED)
            || (g.group_type.is_none() && lower == "unspecified");
        let valid_items: Vec<&RawContextGroupItem> =
            g.items.iter().filter(|it| it.tokens > 0).collect();

        if (is_chat_messages_group || is_unspecified_group) && !valid_items.is_empty() {
            let item_sum: u64 = valid_items.iter().map(|it| it.tokens).sum();
            if item_sum <= g.tokens {
                for it in &valid_items {
                    let bucket = if is_chat_messages_group {
                        classify_chat_message_item_label(&it.label)
                    } else {
                        classify_fixed_item_label(&it.label)
                    };
                    totals[bucket as usize] = totals[bucket as usize].saturating_add(it.tokens);
                }
                let remainder = g.tokens - item_sum;
                if remainder > 0 {
                    let default_bucket = if is_chat_messages_group {
                        ContextBucket::Conversation
                    } else {
                        classify_context_group_fallback(g)
                    };
                    totals[default_bucket as usize] =
                        totals[default_bucket as usize].saturating_add(remainder);
                }
            } else {
                let mut allocated: u64 = 0;
                for (i, it) in valid_items.iter().enumerate() {
                    let bucket = if is_chat_messages_group {
                        classify_chat_message_item_label(&it.label)
                    } else {
                        classify_fixed_item_label(&it.label)
                    };
                    let remaining = g.tokens.saturating_sub(allocated);
                    let share = if i == valid_items.len() - 1 {
                        remaining
                    } else {
                        let scaled =
                            js_round((it.tokens as f64 / item_sum as f64) * (g.tokens as f64));
                        remaining.min(scaled.max(0.0) as u64)
                    };
                    allocated = allocated.saturating_add(share);
                    totals[bucket as usize] = totals[bucket as usize].saturating_add(share);
                }
            }
            continue;
        }

        let bucket = classify_context_group_fallback(g);
        totals[bucket as usize] = totals[bucket as usize].saturating_add(g.tokens);
    }

    CONTEXT_BUCKETS
        .iter()
        .filter_map(|&(bucket, id, label)| {
            let tokens = totals[bucket as usize];
            if tokens > 0 {
                Some(ContextBreakdownCategory {
                    id: id.to_string(),
                    label: label.to_string(),
                    tokens,
                })
            } else {
                None
            }
        })
        .collect()
}

pub fn calibrate_context_breakdown(
    categories: Vec<ContextBreakdownCategory>,
    actual_total_tokens: u64,
) -> Vec<ContextBreakdownCategory> {
    if categories.is_empty() || actual_total_tokens == 0 {
        return categories;
    }
    let raw_sum: u64 = categories.iter().map(|c| c.tokens).sum();
    if raw_sum == 0 {
        return categories;
    }
    let ratio = actual_total_tokens as f64 / raw_sum as f64;
    if (ratio - 1.0).abs() <= 0.02 {
        return categories;
    }
    categories
        .into_iter()
        .map(|mut item| {
            let scaled = js_round(item.tokens as f64 * ratio).max(0.0) as u64;
            item.tokens = scaled.max(1);
            item
        })
        .collect()
}

// ============================================================================
// Part 3: Telemetry Reader (Latest Step, Compaction Info, Workspace Paths)
// ============================================================================

fn is_valid_session_id(session_id: &str) -> bool {
    !session_id.is_empty()
        && session_id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'.' | b'_' | b'-'))
}

pub fn resolve_agy_conversation_db_path(
    home_path: &str,
    session_id: &str,
    profile_dir: Option<&str>,
) -> PathBuf {
    if let Some(p) = profile_dir.map(str::trim).filter(|s| !s.is_empty()) {
        let managed = Path::new(p)
            .join("antigravity-acp")
            .join("conversations")
            .join(format!("{session_id}.db"));
        if managed.exists() {
            return managed;
        }
    }
    Path::new(home_path)
        .join(".gemini")
        .join("antigravity-cli")
        .join("conversations")
        .join(format!("{session_id}.db"))
}

fn read_opt_blob(row: &rusqlite::Row<'_>, col: usize) -> Option<Vec<u8>> {
    match row.get_ref(col).ok()? {
        ValueRef::Blob(b) => Some(b.to_vec()),
        _ => None,
    }
}

pub fn read_latest_agy_step_telemetry(
    home_path: &str,
    session_id: &str,
    profile_dir: Option<&str>,
) -> Option<AgyStepTelemetry> {
    let profile_non_empty = profile_dir.map(str::trim).is_some_and(|s| !s.is_empty());
    if (home_path.is_empty() && !profile_non_empty) || !is_valid_session_id(session_id) {
        return None;
    }
    let db_path = resolve_agy_conversation_db_path(home_path, session_id, profile_dir);
    if !is_sqlite_ready_for_read(&db_path) {
        return None;
    }

    let conn = open_read_only_sqlite(&db_path)?;

    let mut step_stmt = conn
        .prepare(
            "SELECT idx, step_type, \
               CASE WHEN typeof(metadata) = 'blob' AND length(metadata) <= ?1 THEN metadata ELSE NULL END AS metadata \
             FROM steps ORDER BY idx DESC LIMIT 20",
        )
        .ok()?;
    let mut step_rows: Vec<(i64, i64, Option<Vec<u8>>)> = Vec::new();
    {
        let mut rows = step_stmt.query([MAX_TELEMETRY_BLOB_BYTES]).ok()?;
        while let Ok(Some(row)) = rows.next() {
            let idx = row.get::<_, i64>(0).unwrap_or(0);
            let step_type = row.get::<_, i64>(1).unwrap_or(0);
            let metadata = read_opt_blob(row, 2);
            step_rows.push((idx, step_type, metadata));
        }
    }
    if step_rows.is_empty() {
        return None;
    }

    let get_gen_by_idx = |gen_idx: i64| -> Option<DecodedGenMeta> {
        let mut stmt = conn
            .prepare(
                "SELECT CASE WHEN typeof(data) = 'blob' AND length(data) <= ?1 THEN data ELSE NULL END AS data \
                 FROM gen_metadata WHERE idx = ?2",
            )
            .ok()?;
        let blob = stmt
            .query_row(rusqlite::params![MAX_TELEMETRY_BLOB_BYTES, gen_idx], |r| {
                Ok(read_opt_blob(r, 0))
            })
            .optional()
            .ok()??;
        decode_gen_metadata_blob(&blob?, false)
    };

    let get_latest_gen = || -> Option<DecodedGenMeta> {
        let mut stmt = conn
            .prepare(
                "SELECT CASE WHEN typeof(data) = 'blob' AND length(data) <= ?1 THEN data ELSE NULL END AS data \
                 FROM gen_metadata ORDER BY idx DESC LIMIT 1",
            )
            .ok()?;
        let blob = stmt
            .query_row([MAX_TELEMETRY_BLOB_BYTES], |r| Ok(read_opt_blob(r, 0)))
            .optional()
            .ok()??;
        decode_gen_metadata_blob(&blob?, false)
    };

    for (idx, step_type, metadata) in step_rows {
        let step_meta = decode_step_metadata_blob(metadata.as_deref(), idx, false);
        let step_usage = step_meta.model_usage.as_ref();
        if step_usage.is_none() && step_meta.gen_metadata_idx.is_none() {
            continue;
        }

        let matched_gen = get_gen_by_idx(step_meta.gen_metadata_idx.unwrap_or(0));
        let matched_ok = match (&matched_gen, step_usage) {
            (Some(_), None) => true,
            (Some(mg), Some(su)) => {
                if let (Some(sr), Some(gr)) = (
                    su.request_id.as_deref(),
                    mg.usage.as_ref().and_then(|u| u.request_id.as_deref()),
                ) {
                    sr == gr
                } else if let Some(gu) = &mg.usage {
                    su.input_tokens == gu.input_tokens && su.output_tokens == gu.output_tokens
                } else {
                    false
                }
            }
            (None, _) => false,
        };
        let gen = if matched_ok {
            matched_gen
        } else {
            get_latest_gen()
        };

        let Some(usage) = step_usage.or_else(|| gen.as_ref().and_then(|g| g.usage.as_ref())) else {
            continue;
        };

        let raw_input = usage.input_tokens;
        let cache_read_tokens = usage.cache_read_tokens;
        let input_tokens = if cache_read_tokens > 0 && raw_input >= cache_read_tokens {
            raw_input - cache_read_tokens
        } else {
            raw_input
        };
        let output_tokens = usage.output_tokens;
        let thinking_tokens = usage.thinking_tokens;
        let response_tokens = if usage.response_tokens > 0 {
            usage.response_tokens
        } else {
            output_tokens.saturating_sub(thinking_tokens)
        };

        let streaming_ms = gen.as_ref().and_then(|g| g.streaming_ms);
        let ttft_ms = gen.as_ref().and_then(|g| g.ttft_ms);
        let speed_tps = match streaming_ms {
            Some(ms) if ms > 0.0 && output_tokens > 0 => {
                Some(js_round((output_tokens as f64 / (ms / 1000.0)) * 10.0) / 10.0)
            }
            _ => None,
        };

        let ctx_meta = gen.as_ref().and_then(|g| g.context_window.as_ref());
        let raw_breakdown = ctx_meta
            .map(|c| normalize_agy_context_breakdown(&c.groups))
            .unwrap_or_default();
        let api_input_total = input_tokens.saturating_add(cache_read_tokens);
        let breakdown = calibrate_context_breakdown(raw_breakdown, api_input_total);

        // telemetryReader.ts resolves gen.model as `responseModel ?? gen.usage?.model ?? null`,
        // then final model as `gen?.model ?? usage.model ?? null`.
        let gen_model = gen.as_ref().and_then(|g| {
            g.response_model
                .clone()
                .or_else(|| g.usage.as_ref().and_then(|u| u.model.clone()))
        });
        let model = gen_model.or_else(|| usage.model.clone());

        return Some(AgyStepTelemetry {
            step_index: step_meta.step_index.clamp(0, i64::from(u32::MAX)) as u32,
            is_compaction: step_type == 23,
            model,
            input_tokens,
            cache_read_tokens,
            output_tokens,
            thinking_tokens,
            response_tokens,
            ttft_ms,
            streaming_ms,
            speed_tps,
            max_context_tokens: ctx_meta.map(|c| c.max_context_tokens).unwrap_or(0),
            estimated_context_used: ctx_meta.map(|c| c.estimated_tokens_used).unwrap_or(0),
            breakdown,
        });
    }

    None
}

fn re_compaction_heading() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"(?m)^#+\s*").expect("valid regex"))
}

fn re_whitespace() -> &'static Regex {
    static RE: OnceLock<Regex> = OnceLock::new();
    RE.get_or_init(|| Regex::new(r"\s+").expect("valid regex"))
}

pub fn extract_compaction_summary_text(raw_payload: Option<&[u8]>) -> Option<String> {
    let buf = raw_payload?;
    if buf.is_empty() {
        return None;
    }
    let mut off = 0usize;
    let limit = buf.len();
    while off < limit {
        let tag = read_varint(buf, &mut off, limit);
        let fn_num = (tag >> 3) as u32;
        let wt = (tag & 7) as u32;
        if fn_num == 0 {
            break;
        }
        if fn_num == 30 && wt == 2 {
            let sub_end = read_sub_limit(buf, &mut off, limit);
            while off < sub_end {
                let s_tag = read_varint(buf, &mut off, sub_end);
                let s_fn = (s_tag >> 3) as u32;
                let s_wt = (s_tag & 7) as u32;
                if s_fn == 0 {
                    break;
                }
                if s_fn == 5 && s_wt == 2 {
                    let raw_text = read_string(buf, &mut off, sub_end);
                    let trimmed = raw_text.trim();
                    if trimmed.is_empty() {
                        return None;
                    }
                    let no_headings = re_compaction_heading().replace_all(trimmed, "");
                    let collapsed = re_whitespace().replace_all(&no_headings, " ");
                    let cleaned = collapsed.trim();
                    if cleaned.is_empty() {
                        return None;
                    }
                    if cleaned.chars().count() > 240 {
                        let prefix: String = cleaned.chars().take(240).collect();
                        return Some(format!("{prefix}…"));
                    }
                    return Some(cleaned.to_string());
                }
                skip_field(buf, &mut off, s_wt, sub_end);
            }
            return None;
        }
        skip_field(buf, &mut off, wt, limit);
    }
    None
}

fn sum_step_context_tokens(raw_meta: Option<&[u8]>, idx: i64) -> Option<u64> {
    let meta = decode_step_metadata_blob(raw_meta, idx, false);
    let usage = meta.model_usage?;
    let raw_input = usage.input_tokens;
    let cache_read = usage.cache_read_tokens;
    if raw_input == 0 && cache_read == 0 {
        return None;
    }
    let non_cached = if cache_read > 0 && raw_input >= cache_read {
        raw_input - cache_read
    } else {
        raw_input
    };
    let total = non_cached.saturating_add(cache_read);
    if total > 0 {
        Some(total)
    } else {
        None
    }
}

pub fn read_latest_agy_compaction_info(
    home_path: &str,
    session_id: &str,
    profile_dir: Option<&str>,
    min_step_index: Option<i64>,
) -> Option<AgyCompactionInfo> {
    let profile_non_empty = profile_dir.map(str::trim).is_some_and(|s| !s.is_empty());
    if (home_path.is_empty() && !profile_non_empty) || !is_valid_session_id(session_id) {
        return None;
    }
    let db_path = resolve_agy_conversation_db_path(home_path, session_id, profile_dir);
    if !is_sqlite_ready_for_read(&db_path) {
        return None;
    }

    let conn = open_read_only_sqlite(&db_path)?;
    let min_idx = min_step_index.unwrap_or(-1);

    let mut comp_stmt = conn
        .prepare(
            "SELECT idx, \
               CASE WHEN typeof(metadata) = 'blob' AND length(metadata) <= ?1 THEN metadata ELSE NULL END AS metadata, \
               CASE WHEN typeof(step_payload) = 'blob' AND length(step_payload) <= ?1 THEN step_payload ELSE NULL END AS step_payload \
             FROM steps \
             WHERE step_type = 23 AND idx > ?2 \
             ORDER BY idx DESC LIMIT 1",
        )
        .ok()?;
    let (comp_idx, comp_meta, comp_payload) = comp_stmt
        .query_row(rusqlite::params![MAX_TELEMETRY_BLOB_BYTES, min_idx], |r| {
            Ok((
                r.get::<_, i64>(0)?,
                read_opt_blob(r, 1),
                read_opt_blob(r, 2),
            ))
        })
        .optional()
        .ok()??;

    let mut tokens_before = sum_step_context_tokens(comp_meta.as_deref(), comp_idx);
    if tokens_before.is_none() {
        if let Ok(mut prev_stmt) = conn.prepare(
            "SELECT idx, \
               CASE WHEN typeof(metadata) = 'blob' AND length(metadata) <= ?1 THEN metadata ELSE NULL END AS metadata \
             FROM steps \
             WHERE step_type = 15 AND idx < ?2 \
             ORDER BY idx DESC LIMIT 5",
        ) {
            if let Ok(mut rows) =
                prev_stmt.query(rusqlite::params![MAX_TELEMETRY_BLOB_BYTES, comp_idx])
            {
                while let Ok(Some(row)) = rows.next() {
                    let c_idx = row.get::<_, i64>(0).unwrap_or(0);
                    let c_meta = read_opt_blob(row, 1);
                    tokens_before = sum_step_context_tokens(c_meta.as_deref(), c_idx);
                    if tokens_before.is_some() {
                        break;
                    }
                }
            }
        }
    }

    let mut tokens_after: Option<u64> = None;
    if let Ok(mut next_stmt) = conn.prepare(
        "SELECT idx, \
           CASE WHEN typeof(metadata) = 'blob' AND length(metadata) <= ?1 THEN metadata ELSE NULL END AS metadata \
         FROM steps \
         WHERE step_type = 15 AND idx > ?2 \
         ORDER BY idx ASC LIMIT 5",
    ) {
        if let Ok(mut rows) = next_stmt.query(rusqlite::params![MAX_TELEMETRY_BLOB_BYTES, comp_idx])
        {
            while let Ok(Some(row)) = rows.next() {
                let c_idx = row.get::<_, i64>(0).unwrap_or(0);
                let c_meta = read_opt_blob(row, 1);
                tokens_after = sum_step_context_tokens(c_meta.as_deref(), c_idx);
                if tokens_after.is_some() {
                    break;
                }
            }
        }
    }

    Some(AgyCompactionInfo {
        step_index: comp_idx.clamp(0, i64::from(u32::MAX)) as u32,
        tokens_before,
        tokens_after,
        summary_excerpt: extract_compaction_summary_text(comp_payload.as_deref()),
    })
}

pub fn decode_agy_trajectory_workspace_uris(raw: &[u8]) -> Option<DecodedTrajectoryWorkspaceUris> {
    if raw.is_empty() {
        return None;
    }
    let mut off = 0usize;
    let limit = raw.len();
    let mut session_id: Option<String> = None;
    let mut workspace_paths: Vec<String> = Vec::new();
    let mut seen_paths: HashSet<String> = HashSet::new();

    let mut push_uri = |uri_text: &str| {
        if let Some(decoded) = decode_workspace_uri_to_path(uri_text) {
            if seen_paths.insert(decoded.clone()) {
                workspace_paths.push(decoded);
            }
        }
    };

    while off < limit {
        let tag = read_varint(raw, &mut off, limit) as u32;
        let fn_num = tag >> 3;
        let wt = tag & 7;
        if fn_num == 0 {
            break;
        }
        if fn_num == TRAJECTORY_SESSION_ID_FN && wt == 2 {
            let val = read_string(raw, &mut off, limit);
            let trimmed = val.trim();
            if !trimmed.is_empty() && session_id.is_none() {
                session_id = Some(trimmed.to_string());
            }
        } else if fn_num == TRAJECTORY_WORKSPACES_FN && wt == 2 {
            let end = read_sub_limit(raw, &mut off, limit);
            while off < end {
                let n_tag = read_varint(raw, &mut off, end) as u32;
                let n_fn = n_tag >> 3;
                let n_wt = n_tag & 7;
                if n_fn == 0 {
                    break;
                }
                if n_fn == WORKSPACE_URI_FN && n_wt == 2 {
                    let uri = read_string(raw, &mut off, end);
                    push_uri(&uri);
                } else {
                    skip_field(raw, &mut off, n_wt, end);
                }
            }
            off = end;
        } else if fn_num == TRAJECTORY_WORKSPACE_URIS_FN && wt == 2 {
            let uri = read_string(raw, &mut off, limit);
            push_uri(&uri);
        } else {
            skip_field(raw, &mut off, wt, limit);
        }
    }

    Some(DecodedTrajectoryWorkspaceUris {
        session_id,
        workspace_paths,
    })
}

pub fn read_agy_session_workspace_paths(
    profile_dir: Option<&str>,
    session_id: &str,
    home_path: Option<&str>,
) -> Option<Vec<String>> {
    if !is_valid_session_id(session_id) {
        return None;
    }

    let mut bases: Vec<PathBuf> = Vec::new();
    if let Some(p) = profile_dir.map(str::trim).filter(|s| !s.is_empty()) {
        bases.push(
            Path::new(p)
                .join("antigravity-acp")
                .join("conversations")
                .join(session_id),
        );
    }
    if let Some(h) = home_path.map(str::trim).filter(|s| !s.is_empty()) {
        bases.push(
            Path::new(h)
                .join(".gemini")
                .join("antigravity-cli")
                .join("conversations")
                .join(session_id),
        );
    }

    for base in &bases {
        let meta_path = append_path_suffix(base, ".meta");
        if meta_path.exists() {
            if let Ok(raw) = fs::read_to_string(&meta_path) {
                if let Ok(JsonValue::Object(obj)) = serde_json::from_str::<JsonValue>(&raw) {
                    if let Some(cwd) = obj.get("cwd").and_then(JsonValue::as_str) {
                        if let Some(decoded) = decode_workspace_uri_to_path(cwd) {
                            return Some(vec![decoded]);
                        }
                    }
                }
            }
        }
    }

    let db_path = resolve_agy_conversation_db_path(home_path.unwrap_or(""), session_id, profile_dir);
    if !is_sqlite_ready_for_read(&db_path) {
        return None;
    }

    let conn = open_read_only_sqlite(&db_path)?;
    let mut stmt = conn
        .prepare("SELECT data FROM trajectory_metadata_blob WHERE length(data) <= ?1 LIMIT 2")
        .ok()?;
    let mut blobs: Vec<Option<Vec<u8>>> = Vec::new();
    {
        let mut rows = stmt.query([MAX_TELEMETRY_BLOB_BYTES]).ok()?;
        while let Ok(Some(row)) = rows.next() {
            blobs.push(read_opt_blob(row, 0));
        }
    }
    if blobs.len() != 1 {
        return None;
    }
    let blob = blobs[0].as_deref()?;
    let decoded = decode_agy_trajectory_workspace_uris(blob)?;
    if decoded.workspace_paths.is_empty() {
        return None;
    }
    if let Some(ref decoded_sid) = decoded.session_id {
        if decoded_sid != session_id {
            return None;
        }
    }
    Some(decoded.workspace_paths)
}

// ============================================================================
// Unit Tests
// ============================================================================

#[cfg(test)]
mod tests {
    use super::*;
    use tempfile::TempDir;

    fn encode_varint(mut v: u64) -> Vec<u8> {
        let mut out = Vec::new();
        while v >= 0x80 {
            out.push(((v & 0x7f) as u8) | 0x80);
            v >>= 7;
        }
        out.push(v as u8);
        out
    }

    fn pb_varint(field_num: u32, value: u64) -> Vec<u8> {
        let mut out = encode_varint(u64::from(field_num << 3));
        out.extend(encode_varint(value));
        out
    }

    fn pb_bytes(field_num: u32, payload: &[u8]) -> Vec<u8> {
        let mut out = encode_varint(u64::from((field_num << 3) | 2));
        out.extend(encode_varint(payload.len() as u64));
        out.extend_from_slice(payload);
        out
    }

    fn pb_string(field_num: u32, text: &str) -> Vec<u8> {
        pb_bytes(field_num, text.as_bytes())
    }

    fn concat_bytes(parts: &[&[u8]]) -> Vec<u8> {
        let total = parts.iter().map(|p| p.len()).sum();
        let mut out = Vec::with_capacity(total);
        for p in parts {
            out.extend_from_slice(p);
        }
        out
    }

    fn encode_context_group(
        name: &str,
        group_type: Option<i32>,
        is_fixed: Option<bool>,
        tokens: u64,
        items: &[(&str, u64)],
    ) -> Vec<u8> {
        let mut out = pb_string(1, name);
        if let Some(gt) = group_type {
            if gt != 0 {
                out.extend(pb_varint(2, gt as u64));
            }
        }
        if is_fixed == Some(true) {
            out.extend(pb_varint(3, 1));
        }
        out.extend(pb_varint(4, tokens));
        for &(label, t) in items {
            let item = concat_bytes(&[&pb_string(1, label), &pb_varint(3, t)]);
            out.extend(pb_bytes(5, &item));
        }
        out
    }

    #[test]
    fn model_enum_and_placeholder_resolution_parity() {
        assert_eq!(
            decode_model_enum(1537).as_deref(),
            Some("gemini-pro-orchestrator-neon")
        );
        assert_eq!(
            decode_model_enum(1667).as_deref(),
            Some("gemini-pro-orchestrator")
        );
        assert_eq!(
            decode_model_enum(1669).as_deref(),
            Some("gemini-4-hydrogen-orchestrator")
        );
        assert_eq!(
            decode_model_enum(1681).as_deref(),
            Some("gemini-pro-orchestrator-argon")
        );
        assert_eq!(decode_model_enum(1532).as_deref(), Some("gemini-4-neon"));
        assert_eq!(decode_model_enum(1999).as_deref(), Some("MODEL_PLACEHOLDER_M999"));
        assert_eq!(decode_model_enum(0), None);

        assert_eq!(
            resolve_agy_log_model_name(None, Some("MODEL_PLACEHOLDER_M532"), None, None, None)
                .as_deref(),
            Some("gemini-4-neon")
        );
        assert_eq!(
            resolve_agy_log_model_name(None, Some("MODEL_PLACEHOLDER_M402"), None, None, None)
                .as_deref(),
            Some("claude-opus-5-5-high")
        );
        assert_eq!(
            resolve_agy_log_model_name(
                Some("claude-opus-4-6"),
                Some("MODEL_PLACEHOLDER_M999"),
                None,
                None,
                None
            )
            .as_deref(),
            Some("claude-opus-4-6")
        );
        assert_eq!(
            resolve_agy_log_model_name(None, None, None, Some("Gemini 4 Neon (XHigh)"), None)
                .as_deref(),
            Some("gemini-4-neon")
        );
        assert!(is_agy_placeholder_model(Some("MODEL_PLACEHOLDER_M999")));
        assert!(is_agy_placeholder_model(Some("model_placeholder_m12")));
        assert!(!is_agy_placeholder_model(Some("gemini-4-neon")));
    }

    #[test]
    fn iso8601_format_and_parse_roundtrip() {
        assert_eq!(format_iso8601_utc_ms(0), "1970-01-01T00:00:00.000Z");
        assert_eq!(
            format_iso8601_utc_ms(1_709_164_800_000),
            "2024-02-29T00:00:00.000Z"
        );
        assert_eq!(
            format_iso8601_utc_ms(1_709_251_199_999),
            "2024-02-29T23:59:59.999Z"
        );
        assert_eq!(
            parse_iso8601_ms("2024-02-29T23:59:59.999Z"),
            Some(1_709_251_199_999)
        );
        assert_eq!(
            parse_iso8601_ms("2026-04-15T12:34:56.7+08:00"),
            parse_iso8601_ms("2026-04-15T04:34:56.700Z")
        );
        assert_eq!(
            parse_iso8601_ms("2026-04-15T12:34:56.123456Z"),
            parse_iso8601_ms("2026-04-15T12:34:56.123Z")
        );
        assert_eq!(parse_iso8601_ms("2023-02-29T00:00:00Z"), None);
    }

    #[test]
    fn extract_db_rows_filters_cloned_steps_handles_large_blobs_and_orchestrator_enums() {
        let tmp = TempDir::new().unwrap();
        let db_path = tmp.path().join("big.db");
        let conn = Connection::open(&db_path).unwrap();
        conn.execute_batch(
            "CREATE TABLE gen_metadata (idx INTEGER PRIMARY KEY, data BLOB);
             CREATE TABLE steps (idx INTEGER PRIMARY KEY, metadata BLOB);",
        )
        .unwrap();

        // >128 KiB gen_metadata blob
        let big_pad = vec![0x41u8; 140 * 1024];
        let big_gen = pb_bytes(
            1,
            &concat_bytes(&[
                &pb_bytes(99, &big_pad),
                &pb_bytes(4, &concat_bytes(&[&pb_varint(2, 1200), &pb_varint(3, 300)])),
                &pb_string(19, "claude-opus-4-6"),
            ]),
        );
        conn.execute(
            "INSERT INTO gen_metadata (idx, data) VALUES (?1, ?2)",
            rusqlite::params![0i64, big_gen],
        )
        .unwrap();

        let ts_sec = 1_750_000_000u64;
        // Step 1: matches gen_metadata (resolves MODEL_PLACEHOLDER_M999 -> claude-opus-4-6)
        let step1 = concat_bytes(&[
            &pb_bytes(7, &pb_varint(1, ts_sec)),
            &pb_bytes(
                9,
                &concat_bytes(&[
                    &pb_string(1, "MODEL_PLACEHOLDER_M999"),
                    &pb_varint(2, 1200),
                    &pb_varint(3, 300),
                ]),
            ),
            &pb_bytes(
                20,
                &concat_bytes(&[
                    &pb_varint(2, 1),
                    &pb_varint(3, 0),
                    &pb_string(4, "sess-big"),
                ]),
            ),
        ]);
        // Step 2: cloned from another cascade -> MUST be skipped
        let step2_cloned = concat_bytes(&[
            &pb_bytes(7, &pb_varint(1, ts_sec + 1)),
            &pb_bytes(
                9,
                &concat_bytes(&[
                    &pb_varint(1, 1532),
                    &pb_varint(2, 9_000_000),
                    &pb_varint(3, 900_000),
                ]),
            ),
            &pb_bytes(
                20,
                &concat_bytes(&[
                    &pb_varint(2, 2),
                    &pb_string(4, "99999999-9999-9999-9999-999999999999"),
                ]),
            ),
        ]);
        // Step 3: Orchestrator enum 1537
        let step3_orch = concat_bytes(&[
            &pb_bytes(7, &pb_varint(1, ts_sec + 2)),
            &pb_bytes(
                9,
                &concat_bytes(&[
                    &pb_varint(1, 1537),
                    &pb_varint(2, 500),
                    &pb_varint(3, 120),
                    &pb_varint(5, 800),
                ]),
            ),
            &pb_bytes(20, &pb_varint(2, 3)),
        ]);

        conn.execute(
            "INSERT INTO steps (idx, metadata) VALUES (1, ?1)",
            rusqlite::params![step1],
        )
        .unwrap();
        conn.execute(
            "INSERT INTO steps (idx, metadata) VALUES (2, ?1)",
            rusqlite::params![step2_cloned],
        )
        .unwrap();
        conn.execute(
            "INSERT INTO steps (idx, metadata) VALUES (3, ?1)",
            rusqlite::params![step3_orch],
        )
        .unwrap();
        drop(conn);

        let rows = extract_agy_conversation_db_rows(&db_path, "sess-big", None, 1_750_000_000_000, None)
            .expect("should extract");
        assert_eq!(rows.len(), 2);
        assert_eq!(rows[0].message_id, "agylog:sess-big:1");
        assert_eq!(rows[0].input_tokens, 1200);
        assert_eq!(rows[0].output_tokens, 300);
        assert_eq!(rows[0].response_tokens, 300);
        assert_eq!(rows[0].model_id.as_deref(), Some("claude-opus-4-6"));
        assert_eq!(rows[0].created_at, format_iso8601_utc_ms((ts_sec as i64) * 1000));

        assert_eq!(rows[1].message_id, "agylog:sess-big:3");
        assert_eq!(
            rows[1].model_id.as_deref(),
            Some("gemini-pro-orchestrator-neon")
        );
        assert_eq!(rows[1].cached_tokens, 800);
    }

    #[test]
    fn conversation_summaries_parent_chain_depth_8_and_cycle_safe() {
        let tmp = TempDir::new().unwrap();
        let db_path = tmp.path().join("conversation_summaries.db");
        let conn = Connection::open(&db_path).unwrap();
        conn.execute_batch(
            "CREATE TABLE conversation_summaries (
                conversation_id TEXT PRIMARY KEY,
                title TEXT,
                workspace_uris TEXT,
                parent_conversation_id TEXT
            );",
        )
        .unwrap();
        conn.execute(
            "INSERT INTO conversation_summaries VALUES ('root-id', 'Root Session', '[\"file:///home/hina/%E6%95%B0%E6%8D%AE%E7%9B%98/keycode\"]', NULL)",
            [],
        )
        .unwrap();
        conn.execute(
            "INSERT INTO conversation_summaries VALUES ('mid-id', 'Mid Session', '', 'root-id')",
            [],
        )
        .unwrap();
        conn.execute(
            "INSERT INTO conversation_summaries VALUES ('leaf-id', 'Leaf Session', '', 'mid-id')",
            [],
        )
        .unwrap();
        // Cycle: cyc-a -> cyc-b -> cyc-a
        conn.execute(
            "INSERT INTO conversation_summaries VALUES ('cyc-a', 'Cycle A', '', 'cyc-b')",
            [],
        )
        .unwrap();
        conn.execute(
            "INSERT INTO conversation_summaries VALUES ('cyc-b', 'Cycle B', '', 'cyc-a')",
            [],
        )
        .unwrap();
        drop(conn);

        let summaries = read_conversation_summaries(tmp.path());
        let leaf = summaries.get("leaf-id").expect("leaf");
        assert_eq!(leaf.root_conversation_id.as_deref(), Some("root-id"));
        assert_eq!(leaf.title.as_deref(), Some("Root Session"));
        assert_eq!(leaf.workspace_name.as_deref(), Some("keycode"));

        let cyc_a = summaries.get("cyc-a").expect("cyc-a");
        assert_eq!(cyc_a.root_conversation_id.as_deref(), Some("cyc-b"));
    }

    #[test]
    fn incremental_scan_parallel_cursors_zero_byte_wal_and_transcript_fallback() {
        let tmp = TempDir::new().unwrap();
        let root = tmp.path().join("antigravity-cli");
        let conv_dir = root.join("conversations");
        let brain_dir = root.join("brain");
        fs::create_dir_all(&conv_dir).unwrap();
        fs::create_dir_all(&brain_dir).unwrap();

        let db_sid = "11111111-2222-3333-4444-555555555555";
        let ext_sid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee";

        // Summary DB
        {
            let sconn = Connection::open(root.join("conversation_summaries.db")).unwrap();
            sconn
                .execute_batch(
                    "CREATE TABLE conversation_summaries (
                        conversation_id TEXT PRIMARY KEY,
                        title TEXT,
                        workspace_uris TEXT
                    );",
                )
                .unwrap();
            sconn
                .execute(
                    "INSERT INTO conversation_summaries VALUES (?1, 'DB Title', '[\"file:///ws/app\"]')",
                    [db_sid],
                )
                .unwrap();
            sconn
                .execute(
                    "INSERT INTO conversation_summaries VALUES (?1, 'Transcript Title', '[\"file:///ws/cli\"]')",
                    [ext_sid],
                )
                .unwrap();
        }

        // DB file + 0-byte -wal (must be ignored by stat_sqlite_with_wal)
        let db_path = conv_dir.join(format!("{db_sid}.db"));
        {
            let conn = Connection::open(&db_path).unwrap();
            conn.execute_batch("CREATE TABLE steps (idx INTEGER PRIMARY KEY, metadata BLOB);")
                .unwrap();
            let meta = concat_bytes(&[
                &pb_bytes(7, &pb_varint(1, 1_750_000_000)),
                &pb_bytes(
                    9,
                    &concat_bytes(&[
                        &pb_string(1, "MODEL_PLACEHOLDER_M532"),
                        &pb_varint(2, 1000),
                        &pb_varint(3, 200),
                        &pb_varint(5, 500),
                    ]),
                ),
                &pb_bytes(20, &pb_varint(2, 1)),
            ]);
            conn.execute("INSERT INTO steps VALUES (1, ?1)", rusqlite::params![meta])
                .unwrap();
        }
        let stat_without_wal = stat_sqlite_with_wal(&db_path).unwrap();
        fs::write(append_path_suffix(&db_path, "-wal"), b"").unwrap();
        let stat_with_zero_wal = stat_sqlite_with_wal(&db_path).unwrap();
        assert_eq!(stat_without_wal.size, stat_with_zero_wal.size);
        assert_eq!(stat_without_wal.mtime_ns, stat_with_zero_wal.mtime_ns);

        // Brain transcript for db_sid MUST be skipped because ready_db_sessions has db_sid
        let db_brain = brain_dir
            .join(db_sid)
            .join(".system_generated")
            .join("logs");
        fs::create_dir_all(&db_brain).unwrap();
        fs::write(
            db_brain.join("transcript.jsonl"),
            "{\"input_tokens\":999,\"output_tokens\":999,\"model\":\"gemini-4-neon\"}\n",
        )
        .unwrap();

        // Brain transcript for ext_sid MUST be scanned
        let ext_brain = brain_dir
            .join(ext_sid)
            .join(".system_generated")
            .join("logs");
        fs::create_dir_all(&ext_brain).unwrap();
        fs::write(
            ext_brain.join("transcript.jsonl"),
            "{\"event\":\"ignore\"}\n\
             {\"step_index\":5,\"model\":\"gemini-4-hydrogen\",\"input_tokens\":2000,\"output_tokens\":400,\"cache_read_tokens\":100,\"cache_creation_tokens\":50,\"created_at\":\"2026-04-01T10:00:00.000Z\"}\n",
        )
        .unwrap();

        let targets = vec![AgyLogRootTarget {
            root_dir: root.to_string_lossy().into_owned(),
            agy_account_id: Some("acct-1".to_string()),
        }];

        let first = scan_agy_logs_incremental(&targets, &[]);
        assert_eq!(first.scanned_files, 2);
        assert_eq!(first.skipped_files, 0);
        assert_eq!(first.batches.len(), 2);

        let all_rows: Vec<&AgyLogLedgerRow> =
            first.batches.iter().flat_map(|b| b.rows.iter()).collect();
        assert_eq!(all_rows.len(), 2);
        let db_row = all_rows
            .iter()
            .find(|r| r.agy_session_id == db_sid)
            .expect("db row");
        assert_eq!(db_row.thread_title, "DB Title");
        assert_eq!(db_row.model_id.as_deref(), Some("gemini-4-neon"));
        assert_eq!(db_row.agy_account.as_deref(), Some("acct-1"));

        let ext_row = all_rows
            .iter()
            .find(|r| r.agy_session_id == ext_sid)
            .expect("ext row");
        assert_eq!(ext_row.message_id, format!("agylog:{ext_sid}:5"));
        assert_eq!(ext_row.thread_title, "Transcript Title");
        assert_eq!(ext_row.cache_write_tokens, 50);
        assert_eq!(ext_row.created_at, "2026-04-01T10:00:00.000Z");

        // Second scan with cursors -> 100% skipped
        let cursors: Vec<AgyLogCursorInput> = first
            .batches
            .iter()
            .map(|b| AgyLogCursorInput {
                file_path: b.file_path.clone(),
                size: b.size,
                mtime_ns: b.mtime_ns.clone(),
            })
            .collect();
        let second = scan_agy_logs_incremental(&targets, &cursors);
        assert_eq!(second.scanned_files, 2);
        assert_eq!(second.skipped_files, 2);
        assert!(second.batches.is_empty());
    }

    #[test]
    fn sqlite_100_byte_header_journal_and_wal_readiness_checks() {
        let tmp = TempDir::new().unwrap();
        let db_path = tmp.path().join("ready.db");

        // Empty/small file -> not ready
        fs::write(&db_path, b"not sqlite").unwrap();
        assert!(!is_sqlite_ready_for_read(&db_path));

        // Real initialized SQLite DB with table -> ready
        fs::remove_file(&db_path).unwrap();
        {
            let conn = Connection::open(&db_path).unwrap();
            conn.execute_batch("CREATE TABLE t (id INTEGER PRIMARY KEY);")
                .unwrap();
        }
        assert!(is_sqlite_ready_for_read(&db_path));

        // Non-empty -journal -> NOT ready
        let journal = append_path_suffix(&db_path, "-journal");
        fs::write(&journal, vec![1u8; 512]).unwrap();
        assert!(!is_sqlite_ready_for_read(&db_path));
        fs::remove_file(&journal).unwrap();
        assert!(is_sqlite_ready_for_read(&db_path));

        // Synthetic 1-page WAL-mode header (page_count=1, schema_cookie=0, write/read=2)
        let wal_db = tmp.path().join("wal_init.db");
        let mut raw = vec![0u8; 4096];
        raw[0..16].copy_from_slice(SQLITE_MAGIC);
        raw[18] = 2;
        raw[19] = 2;
        raw[28..32].copy_from_slice(&1u32.to_be_bytes());
        raw[40..44].copy_from_slice(&0u32.to_be_bytes());
        fs::write(&wal_db, &raw).unwrap();
        assert!(!is_sqlite_ready_for_read(&wal_db));
        // 32-byte WAL header alone -> not ready
        fs::write(append_path_suffix(&wal_db, "-wal"), vec![0u8; 32]).unwrap();
        assert!(!is_sqlite_ready_for_read(&wal_db));
        // >32-byte WAL -> ready
        fs::write(append_path_suffix(&wal_db, "-wal"), vec![0u8; 64]).unwrap();
        assert!(is_sqlite_ready_for_read(&wal_db));
    }

    #[test]
    fn context_breakdown_160_classification_conservation_and_2pct_calibration() {
        let tmp = TempDir::new().unwrap();
        let profile_dir = tmp.path().join("profile");
        let conv_dir = profile_dir.join("antigravity-acp").join("conversations");
        fs::create_dir_all(&conv_dir).unwrap();
        let sid = "sess-ctx-160";

        let groups_bytes = concat_bytes(&[
            &pb_bytes(
                1,
                &encode_context_group(
                    "System Prompt",
                    Some(1),
                    Some(true),
                    4362,
                    &[("identity", 99), ("artifacts", 1177), ("guidelines", 3086)],
                ),
            ),
            &pb_bytes(
                1,
                &encode_context_group(
                    "Mcp Tools",
                    Some(4),
                    Some(true),
                    196,
                    &[("mcp_servers", 196)],
                ),
            ),
            &pb_bytes(
                1,
                &encode_context_group(
                    "Subagents",
                    Some(6),
                    Some(true),
                    606,
                    &[("subagents", 606)],
                ),
            ),
            &pb_bytes(
                1,
                &encode_context_group("Skills", Some(5), Some(true), 3541, &[("skills", 3541)]),
            ),
            &pb_bytes(
                1,
                &encode_context_group("Rules", Some(3), Some(true), 606, &[("user_rules", 606)]),
            ),
            &pb_bytes(
                1,
                &encode_context_group(
                    "Unspecified",
                    Some(0),
                    Some(true),
                    4575,
                    &[("acp_system_prompt", 4575)],
                ),
            ),
            &pb_bytes(
                1,
                &encode_context_group(
                    "Tools",
                    Some(2),
                    Some(true),
                    10255,
                    &[("read_file", 254), ("run_command", 10001)],
                ),
            ),
            &pb_bytes(
                1,
                &encode_context_group(
                    "Chat Messages",
                    Some(7),
                    Some(false),
                    69012,
                    &[
                        ("0: USER_INPUT", 174),
                        ("1: SYSTEM_MESSAGE", 1700),
                        ("2: SYSTEM_MESSAGE", 418),
                        ("3: PLANNER_RESPONSE", 21456),
                        ("4: GENERIC", 45264),
                    ],
                ),
            ),
        ]);

        let ctx_meta = concat_bytes(&[
            &pb_varint(1, 93153),
            &pb_bytes(3, &groups_bytes),
            &pb_varint(4, 512000),
        ]);
        let usage = concat_bytes(&[
            &pb_varint(2, 13229),
            &pb_varint(3, 5446),
            &pb_varint(5, 79924),
            &pb_varint(9, 3061),
            &pb_varint(10, 2385),
        ]);
        let ttft = concat_bytes(&[&pb_varint(1, 1), &pb_varint(2, 250_000_000)]);
        let streaming = concat_bytes(&[&pb_varint(1, 10), &pb_varint(2, 0)]);
        let gen_blob = pb_bytes(
            1,
            &concat_bytes(&[
                &pb_bytes(4, &usage),
                &pb_bytes(9, &pb_bytes(10, &ctx_meta)),
                &pb_bytes(11, &ttft),
                &pb_bytes(12, &streaming),
                &pb_string(19, "gemini-pro-orchestrator-neon"),
            ]),
        );
        let step_meta = concat_bytes(&[
            &pb_bytes(9, &usage),
            &pb_bytes(20, &concat_bytes(&[&pb_varint(2, 4), &pb_varint(3, 0)])),
        ]);

        {
            let conn = Connection::open(conv_dir.join(format!("{sid}.db"))).unwrap();
            conn.execute_batch(
                "CREATE TABLE steps (idx INTEGER PRIMARY KEY, step_type INTEGER, metadata BLOB);
                 CREATE TABLE gen_metadata (idx INTEGER PRIMARY KEY, data BLOB);",
            )
            .unwrap();
            conn.execute(
                "INSERT INTO gen_metadata (idx, data) VALUES (0, ?1)",
                rusqlite::params![gen_blob],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO steps (idx, step_type, metadata) VALUES (4, 15, ?1)",
                rusqlite::params![step_meta],
            )
            .unwrap();
        }

        let tel = read_latest_agy_step_telemetry(
            &tmp.path().to_string_lossy(),
            sid,
            Some(&profile_dir.to_string_lossy()),
        )
        .expect("telemetry");
        assert_eq!(tel.step_index, 4);
        assert!(!tel.is_compaction);
        assert_eq!(tel.model.as_deref(), Some("gemini-pro-orchestrator-neon"));
        assert_eq!(tel.input_tokens, 13229);
        assert_eq!(tel.cache_read_tokens, 79924);
        assert_eq!(tel.output_tokens, 5446);
        assert_eq!(tel.thinking_tokens, 3061);
        assert_eq!(tel.response_tokens, 2385);
        assert_eq!(tel.ttft_ms, Some(1250.0));
        assert_eq!(tel.streaming_ms, Some(10000.0));
        assert_eq!(tel.speed_tps, Some(544.6));
        assert_eq!(tel.max_context_tokens, 512000);
        assert_eq!(tel.estimated_context_used, 93153);
        let pairs: Vec<(&str, u64)> = tel
            .breakdown
            .iter()
            .map(|b| (b.id.as_str(), b.tokens))
            .collect();
        assert_eq!(
            pairs,
            vec![
                ("system", 11661),
                ("tools_mcp", 14598),
                ("conversation", 21630),
                ("tool_outputs", 45264),
            ]
        );

        // 2% calibration check: within 2% unchanged, outside 2% scaled
        let unchanged = calibrate_context_breakdown(tel.breakdown.clone(), 94000);
        assert_eq!(unchanged, tel.breakdown);
        let scaled = calibrate_context_breakdown(tel.breakdown.clone(), 186306);
        assert_eq!(scaled[0].tokens, 11661 * 2);

        // Larger items conservation
        let larger = normalize_agy_context_breakdown(&[RawContextGroup {
            name: "Chat Messages".to_string(),
            tokens: 1000,
            group_type: Some(7),
            is_fixed: None,
            items: vec![
                RawContextGroupItem {
                    label: "0: USER_INPUT".to_string(),
                    tokens: 300,
                },
                RawContextGroupItem {
                    label: "1: SYSTEM_MESSAGE".to_string(),
                    tokens: 300,
                },
                RawContextGroupItem {
                    label: "2: GENERIC".to_string(),
                    tokens: 600,
                },
            ],
        }]);
        assert_eq!(larger.iter().map(|c| c.tokens).sum::<u64>(), 1000);
    }

    #[test]
    fn compaction_info_before_after_min_step_and_240_char_truncation() {
        let tmp = TempDir::new().unwrap();
        let profile_dir = tmp.path().join("profile");
        let conv_dir = profile_dir.join("antigravity-acp").join("conversations");
        fs::create_dir_all(&conv_dir).unwrap();
        let sid = "sess-compact";

        let prev_meta = pb_bytes(
            9,
            &concat_bytes(&[&pb_varint(2, 120_000), &pb_varint(5, 100_000)]),
        );
        let next_meta = pb_bytes(
            9,
            &concat_bytes(&[&pb_varint(2, 20_000), &pb_varint(5, 15_000)]),
        );
        let long_summary = format!("## Summary\n\n{}\n### Next", "a".repeat(260));
        let payload = pb_bytes(30, &pb_string(5, &long_summary));

        {
            let conn = Connection::open(conv_dir.join(format!("{sid}.db"))).unwrap();
            conn.execute_batch(
                "CREATE TABLE steps (idx INTEGER PRIMARY KEY, step_type INTEGER, metadata BLOB, step_payload BLOB);",
            )
            .unwrap();
            conn.execute(
                "INSERT INTO steps VALUES (10, 15, ?1, NULL)",
                rusqlite::params![prev_meta],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO steps VALUES (12, 23, NULL, ?1)",
                rusqlite::params![payload],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO steps VALUES (14, 15, ?1, NULL)",
                rusqlite::params![next_meta],
            )
            .unwrap();
        }

        let info = read_latest_agy_compaction_info(
            &tmp.path().to_string_lossy(),
            sid,
            Some(&profile_dir.to_string_lossy()),
            None,
        )
        .expect("compaction info");
        assert_eq!(info.step_index, 12);
        // raw_input 120_000 >= cache_read 100_000 -> non_cached 20_000 + 100_000 = 120_000
        assert_eq!(info.tokens_before, Some(120_000));
        assert_eq!(info.tokens_after, Some(20_000));
        let excerpt = info.summary_excerpt.expect("excerpt");
        assert!(excerpt.starts_with("Summary aaaa"));
        assert!(excerpt.ends_with('…'));
        assert_eq!(excerpt.chars().count(), 241);

        // min_step_index = 12 -> None
        let none_after = read_latest_agy_compaction_info(
            &tmp.path().to_string_lossy(),
            sid,
            Some(&profile_dir.to_string_lossy()),
            Some(12),
        );
        assert!(none_after.is_none());
    }

    #[test]
    fn workspace_uri_percent_decoding_chinese_spaces_uppercase_meta_and_db() {
        let sid = "sess-zh-1";
        let encoded_zh = "file:///home/hina/%E6%95%B0%E6%8D%AE%E7%9B%98/projects/keycode";
        let blob1 = concat_bytes(&[
            &pb_bytes(1, &pb_string(1, encoded_zh)),
            &pb_string(6, sid),
            &pb_string(7, encoded_zh),
        ]);
        let decoded1 = decode_agy_trajectory_workspace_uris(&blob1).unwrap();
        assert_eq!(decoded1.session_id.as_deref(), Some(sid));
        assert_eq!(
            decoded1.workspace_paths,
            vec!["/home/hina/数据盘/projects/keycode"]
        );

        let mixed = concat_bytes(&[
            &pb_string(6, sid),
            &pb_string(7, "file:///tmp/my%20repo/100%25%20%E4%B8%AD%E6%96%87"),
            &pb_string(7, "file:///home/hina/数据盘/repo"),
            &pb_string(7, "FILE:///home/hina/%E6%95%B0%E6%8D%AE%E7%9B%98"),
            &pb_string(7, "/home/hina/数据盘/repo"),
            &pb_string(7, "file:///tmp/100%/repo"),
        ]);
        let decoded_mixed = decode_agy_trajectory_workspace_uris(&mixed).unwrap();
        assert_eq!(
            decoded_mixed.workspace_paths,
            vec![
                "/tmp/my repo/100% 中文",
                "/home/hina/数据盘/repo",
                "/home/hina/数据盘",
                "/tmp/100%/repo",
            ]
        );

        // End-to-end .meta priority + .db fallback
        let tmp = TempDir::new().unwrap();
        let profile_dir = tmp.path().join("profile");
        let conv_dir = profile_dir.join("antigravity-acp").join("conversations");
        fs::create_dir_all(&conv_dir).unwrap();

        let sid_db = "sess-zh-db";
        {
            let conn = Connection::open(conv_dir.join(format!("{sid_db}.db"))).unwrap();
            conn.execute_batch("CREATE TABLE trajectory_metadata_blob (data BLOB);")
                .unwrap();
            let blob = concat_bytes(&[
                &pb_bytes(1, &pb_string(1, encoded_zh)),
                &pb_string(6, sid_db),
                &pb_string(7, encoded_zh),
            ]);
            conn.execute(
                "INSERT INTO trajectory_metadata_blob (data) VALUES (?1)",
                rusqlite::params![blob],
            )
            .unwrap();
        }
        assert_eq!(
            read_agy_session_workspace_paths(Some(&profile_dir.to_string_lossy()), sid_db, None),
            Some(vec!["/home/hina/数据盘/projects/keycode".to_string()])
        );

        // .meta overrides .db when present
        fs::write(
            conv_dir.join(format!("{sid_db}.meta")),
            format!("{{\"cwd\":\"{encoded_zh}\"}}"),
        )
        .unwrap();
        assert_eq!(
            read_agy_session_workspace_paths(Some(&profile_dir.to_string_lossy()), sid_db, None),
            Some(vec!["/home/hina/数据盘/projects/keycode".to_string()])
        );

        let sid_meta_plain = "sess-zh-plain";
        fs::write(
            conv_dir.join(format!("{sid_meta_plain}.meta")),
            "{\"cwd\":\"/home/hina/数据盘/projects/keycode\"}",
        )
        .unwrap();
        assert_eq!(
            read_agy_session_workspace_paths(
                Some(&profile_dir.to_string_lossy()),
                sid_meta_plain,
                None
            ),
            Some(vec!["/home/hina/数据盘/projects/keycode".to_string()])
        );

        // Broken .meta falls back to .db; mismatched sessionId in .db returns None; >1 rows returns None
        let sid_broken_meta = "sess-broken-meta";
        fs::write(conv_dir.join(format!("{sid_broken_meta}.meta")), "{broken json").unwrap();
        {
            let conn = Connection::open(conv_dir.join(format!("{sid_broken_meta}.db"))).unwrap();
            conn.execute_batch("CREATE TABLE trajectory_metadata_blob (data BLOB);")
                .unwrap();
            let blob = concat_bytes(&[
                &pb_string(6, sid_broken_meta),
                &pb_string(7, "file:///tmp/fallback-ws"),
            ]);
            conn.execute(
                "INSERT INTO trajectory_metadata_blob (data) VALUES (?1)",
                rusqlite::params![blob],
            )
            .unwrap();
        }
        assert_eq!(
            read_agy_session_workspace_paths(
                Some(&profile_dir.to_string_lossy()),
                sid_broken_meta,
                None
            ),
            Some(vec!["/tmp/fallback-ws".to_string()])
        );

        let sid_mismatch = "sess-mismatch";
        {
            let conn = Connection::open(conv_dir.join(format!("{sid_mismatch}.db"))).unwrap();
            conn.execute_batch("CREATE TABLE trajectory_metadata_blob (data BLOB);")
                .unwrap();
            let blob = concat_bytes(&[
                &pb_string(6, "other-session"),
                &pb_string(7, "file:///tmp/other"),
            ]);
            conn.execute(
                "INSERT INTO trajectory_metadata_blob (data) VALUES (?1)",
                rusqlite::params![blob],
            )
            .unwrap();
        }
        assert_eq!(
            read_agy_session_workspace_paths(
                Some(&profile_dir.to_string_lossy()),
                sid_mismatch,
                None
            ),
            None
        );

        let sid_multi_row = "sess-multi-row";
        {
            let conn = Connection::open(conv_dir.join(format!("{sid_multi_row}.db"))).unwrap();
            conn.execute_batch("CREATE TABLE trajectory_metadata_blob (data BLOB);")
                .unwrap();
            let blob = concat_bytes(&[
                &pb_string(6, sid_multi_row),
                &pb_string(7, "file:///tmp/a"),
            ]);
            conn.execute(
                "INSERT INTO trajectory_metadata_blob (data) VALUES (?1)",
                rusqlite::params![blob],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO trajectory_metadata_blob (data) VALUES (?1)",
                rusqlite::params![blob],
            )
            .unwrap();
        }
        assert_eq!(
            read_agy_session_workspace_paths(
                Some(&profile_dir.to_string_lossy()),
                sid_multi_row,
                None
            ),
            None
        );
    }

    #[test]
    fn parallel_multi_root_scan_preserves_ready_db_sessions_and_infers_step_models() {
        let tmp = TempDir::new().unwrap();
        let root1 = tmp.path().join("antigravity-cli");
        let root2 = tmp.path().join("antigravity-acp");
        fs::create_dir_all(root1.join("conversations")).unwrap();
        fs::create_dir_all(root2.join("brain")).unwrap();

        // Create 8 DB sessions in root1 to exercise multi-threaded std::thread::scope extraction.
        let mut sids = Vec::new();
        for i in 0..8u32 {
            let sid = format!("{i:08x}-1111-2222-3333-444444444444");
            let db_path = root1.join("conversations").join(format!("{sid}.db"));
            let conn = Connection::open(&db_path).unwrap();
            conn.execute_batch(
                "CREATE TABLE gen_metadata (idx INTEGER PRIMARY KEY, data BLOB);
                 CREATE TABLE steps (idx INTEGER PRIMARY KEY, metadata BLOB);",
            )
            .unwrap();
            // Step 1 has unknown placeholder, Step 2 has resolved model -> Step 1 infers forward;
            // Step 3 has unknown placeholder -> Step 3 infers backward.
            let s1 = concat_bytes(&[
                &pb_bytes(7, &pb_varint(1, 1_750_000_000 + u64::from(i))),
                &pb_bytes(
                    9,
                    &concat_bytes(&[
                        &pb_string(1, "MODEL_PLACEHOLDER_M999"),
                        &pb_varint(2, 100),
                        &pb_varint(3, 10),
                    ]),
                ),
                &pb_bytes(20, &pb_varint(2, 1)),
            ]);
            let s2 = concat_bytes(&[
                &pb_bytes(7, &pb_varint(1, 1_750_000_010 + u64::from(i))),
                &pb_bytes(
                    9,
                    &concat_bytes(&[
                        &pb_varint(1, 1667),
                        &pb_varint(2, 200),
                        &pb_varint(3, 20),
                    ]),
                ),
                &pb_bytes(20, &pb_varint(2, 2)),
            ]);
            let s3 = concat_bytes(&[
                &pb_bytes(7, &pb_varint(1, 1_750_000_020 + u64::from(i))),
                &pb_bytes(
                    9,
                    &concat_bytes(&[
                        &pb_string(1, "MODEL_PLACEHOLDER_M998"),
                        &pb_varint(2, 300),
                        &pb_varint(3, 30),
                    ]),
                ),
                &pb_bytes(20, &pb_varint(2, 3)),
            ]);
            conn.execute("INSERT INTO steps VALUES (1, ?1)", rusqlite::params![s1])
                .unwrap();
            conn.execute("INSERT INTO steps VALUES (2, ?1)", rusqlite::params![s2])
                .unwrap();
            conn.execute("INSERT INTO steps VALUES (3, ?1)", rusqlite::params![s3])
                .unwrap();
            sids.push(sid);
        }

        // In root2/brain, place a duplicate transcript for sids[0] (must be skipped via ready_db_sessions!)
        // plus a 0-byte transcript (must be skipped) and 1 valid unique transcript.
        let dup_log = root2
            .join("brain")
            .join(&sids[0])
            .join(".system_generated")
            .join("logs");
        fs::create_dir_all(&dup_log).unwrap();
        fs::write(
            dup_log.join("transcript.jsonl"),
            "{\"input_tokens\":5000,\"output_tokens\":500,\"model\":\"gemini-4-neon\"}\n",
        )
        .unwrap();

        let empty_sid = "deadbeef-0000-0000-0000-000000000000";
        let empty_log = root2
            .join("brain")
            .join(empty_sid)
            .join(".system_generated")
            .join("logs");
        fs::create_dir_all(&empty_log).unwrap();
        fs::write(empty_log.join("transcript.jsonl"), "").unwrap();

        let uniq_sid = "cafebabe-1111-2222-3333-444444444444";
        let uniq_log = root2
            .join("brain")
            .join(uniq_sid)
            .join(".system_generated")
            .join("logs");
        fs::create_dir_all(&uniq_log).unwrap();
        fs::write(
            uniq_log.join("transcript.jsonl"),
            "{\"input_tokens\":777,\"output_tokens\":88,\"model\":\"gemini-4-carbon\"}\n",
        )
        .unwrap();

        let roots = vec![
            AgyLogRootTarget {
                root_dir: root1.to_string_lossy().into_owned(),
                agy_account_id: None,
            },
            AgyLogRootTarget {
                root_dir: root2.to_string_lossy().into_owned(),
                agy_account_id: Some("shadow".to_string()),
            },
        ];
        let res = scan_agy_logs_incremental(&roots, &[]);
        assert_eq!(res.scanned_files, 9); // 8 DBs + 1 unique transcript (dup & 0-byte excluded)
        assert_eq!(res.skipped_files, 0);
        assert_eq!(res.batches.len(), 9);

        let total_rows: usize = res.batches.iter().map(|b| b.rows.len()).sum();
        assert_eq!(total_rows, 8 * 3 + 1);
        for batch in &res.batches {
            if batch.rows.len() == 3 {
                // Verify forward & backward model inference resolved all 3 steps
                for row in &batch.rows {
                    assert_eq!(row.model_id.as_deref(), Some("gemini-pro-orchestrator"));
                }
            }
        }
    }

    #[test]
    fn telemetry_handles_inclusive_input_tokens_compaction_flag_and_malformed_blobs() {
        let tmp = TempDir::new().unwrap();
        let home = tmp.path();
        let conv_dir = home
            .join(".gemini")
            .join("antigravity-cli")
            .join("conversations");
        fs::create_dir_all(&conv_dir).unwrap();
        let sid = "sess-edge";

        // rawInput (50000) >= cacheRead (40000) -> inputTokens must split to 10000 (non-cached)
        let usage = concat_bytes(&[
            &pb_varint(2, 50_000),
            &pb_varint(3, 1_000),
            &pb_varint(5, 40_000),
            &pb_varint(9, 400),
        ]);
        let step_meta = concat_bytes(&[
            &pb_bytes(9, &usage),
            &pb_bytes(20, &concat_bytes(&[&pb_varint(2, 9), &pb_varint(3, 0)])),
        ]);
        let gen_blob = pb_bytes(
            1,
            &concat_bytes(&[
                &pb_bytes(4, &usage),
                &pb_string(19, "claude-opus-4-6"),
            ]),
        );

        {
            let conn = Connection::open(conv_dir.join(format!("{sid}.db"))).unwrap();
            conn.execute_batch(
                "CREATE TABLE steps (idx INTEGER PRIMARY KEY, step_type INTEGER, metadata BLOB);
                 CREATE TABLE gen_metadata (idx INTEGER PRIMARY KEY, data BLOB);",
            )
            .unwrap();
            conn.execute(
                "INSERT INTO gen_metadata (idx, data) VALUES (0, ?1)",
                rusqlite::params![gen_blob],
            )
            .unwrap();
            conn.execute(
                "INSERT INTO steps (idx, step_type, metadata) VALUES (9, 23, ?1)",
                rusqlite::params![step_meta],
            )
            .unwrap();
            // Step 10 has corrupted/truncated metadata -> skipped safely without panic
            conn.execute(
                "INSERT INTO steps (idx, step_type, metadata) VALUES (10, 15, ?1)",
                rusqlite::params![vec![0xffu8, 0xff, 0xff, 0xff, 0x0a, 0x7f]],
            )
            .unwrap();
        }

        let tel = read_latest_agy_step_telemetry(&home.to_string_lossy(), sid, None)
            .expect("telemetry");
        assert_eq!(tel.step_index, 9);
        assert!(tel.is_compaction);
        assert_eq!(tel.input_tokens, 10_000);
        assert_eq!(tel.cache_read_tokens, 40_000);
        assert_eq!(tel.thinking_tokens, 400);
        assert_eq!(tel.response_tokens, 600);
        assert_eq!(tel.model.as_deref(), Some("claude-opus-4-6"));

        // Invalid sessionId rejected cleanly
        assert!(read_latest_agy_step_telemetry(&home.to_string_lossy(), "../escape", None).is_none());
        assert!(read_latest_agy_compaction_info(&home.to_string_lossy(), "bad/id", None, None).is_none());
        assert!(read_agy_session_workspace_paths(None, "bad id", Some(&home.to_string_lossy())).is_none());
    }
}
