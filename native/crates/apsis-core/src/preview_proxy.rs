use futures_util::{SinkExt, StreamExt};
use regex::{Captures, Regex};
use std::collections::HashMap;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::Duration;
use tokio::runtime::Runtime;
use tokio::sync::mpsc;
use tokio_tungstenite::tungstenite::client::IntoClientRequest;
use tokio_tungstenite::tungstenite::http::header::{COOKIE, HOST, ORIGIN, SEC_WEBSOCKET_PROTOCOL};
use tokio_tungstenite::tungstenite::http::HeaderValue;
use tokio_tungstenite::tungstenite::protocol::frame::coding::CloseCode;
use tokio_tungstenite::tungstenite::protocol::CloseFrame;
use tokio_tungstenite::tungstenite::Message;

pub const PREVIEW_COOKIE_NAME: &str = "apsis_preview_token";
pub const PREVIEW_WS_TOKEN_PARAM: &str = "__apsis_pt";

/// Host sensitive service/DB/proxy ports blocked from loopback preview proxying (SSRF protection).
pub const BLOCKED_PROXY_PORTS: &[u16] = &[
    22, 25, 53, 80, 111, 443, 631, 2375, 2376, 3306, 5353, 5432, 6379, 7890, 7891, 9090, 9222,
    11211, 27017,
];

pub fn validate_proxy_port(port: u16, self_port: u16) -> Result<(), String> {
    if port < 1024 {
        return Err("仅允许代理 1024-65535 范围的本机端口".to_string());
    }
    if self_port > 0 && port == self_port {
        return Err("禁止递归代理 Apsis 守护进程自身端口".to_string());
    }
    if BLOCKED_PROXY_PORTS.contains(&port) {
        return Err(format!(
            "端口 {port} 属于受保护的宿主机敏感服务端口，已禁止代理访问"
        ));
    }
    Ok(())
}

/// Strips Apsis preview proxy auth params (`__apsis_pt`, and `token` ONLY when it is an Apsis
/// `pv_...` / `kc_...` credential) while preserving upstream query params like Vite's `?token=...`.
pub fn sanitize_upstream_path_and_query(raw: &str) -> String {
    let trimmed = raw.trim();
    let normalized = if trimmed.is_empty() {
        "/"
    } else if trimmed.starts_with('/') {
        trimmed
    } else {
        return format!("/{trimmed}");
    };

    let Some(q_idx) = normalized.find('?') else {
        return normalized.to_string();
    };
    let path_part = &normalized[..q_idx];
    let query_part = &normalized[q_idx + 1..];
    if query_part.is_empty() {
        return path_part.to_string();
    }

    let kept: Vec<&str> = query_part
        .split('&')
        .filter(|pair| {
            if pair.is_empty() {
                return false;
            }
            let (k, v) = match pair.split_once('=') {
                Some((key, val)) => (key, val),
                None => (*pair, ""),
            };
            if k == PREVIEW_WS_TOKEN_PARAM {
                return false;
            }
            if k == "token" && (v.starts_with("pv_") || v.starts_with("kc_")) {
                return false;
            }
            true
        })
        .collect();

    if kept.is_empty() {
        path_part.to_string()
    } else {
        format!("{path_part}?{}", kept.join("&"))
    }
}

/// Strips Apsis's HttpOnly preview cookie before forwarding Cookie header upstream.
pub fn strip_preview_cookie(cookie_header: &str) -> String {
    cookie_header
        .split(';')
        .map(str::trim)
        .filter(|part| {
            !part.is_empty() && !part.starts_with(&format!("{PREVIEW_COOKIE_NAME}="))
        })
        .collect::<Vec<_>>()
        .join("; ")
}

fn json_quote_js(s: &str) -> String {
    let mut out = String::with_capacity(s.len() + 2);
    out.push('"');
    for ch in s.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '<' => out.push_str("\\u003c"),
            '>' => out.push_str("\\u003e"),
            '&' => out.push_str("\\u0026"),
            c => out.push(c),
        }
    }
    out.push('"');
    out
}

/// Rewrites root-relative HTML attributes and injects the lightweight Apsis Proxy Shim
/// covering `fetch`, `XHR`, DOM media/script/link attributes, `window.WebSocket` (Vite/Next HMR),
/// and `window.EventSource`.
pub fn rewrite_html_for_proxy(
    html: &str,
    proxy_prefix: &str,
    preview_token: Option<&str>,
) -> String {
    let clean_prefix = proxy_prefix.trim_end_matches('/');
    let prefix_slash = format!("{clean_prefix}/");

    static ATTR_RE: OnceLock<Regex> = OnceLock::new();
    let attr_re = ATTR_RE.get_or_init(|| {
        Regex::new(r#"(?i)(\b(?:src|href|action|poster)\s*=\s*)(["'])(/[^"']*)(["'])"#)
            .expect("valid attr regex")
    });

    let rewritten = attr_re.replace_all(html, |caps: &Captures<'_>| {
        let attr = &caps[1];
        let q1 = &caps[2];
        let target = &caps[3];
        let q2 = &caps[4];
        if q1 != q2 || target.starts_with("//") {
            return caps[0].to_string();
        }
        if target == clean_prefix || target.starts_with(&prefix_slash) {
            return caps[0].to_string();
        }
        format!("{attr}{q1}{clean_prefix}{target}{q2}")
    });

    // Extract target port from `/api/preview/proxy/<port>` for localhost WS URL rewriting.
    let target_port_str = clean_prefix
        .rsplit('/')
        .next()
        .filter(|seg| seg.chars().all(|c| c.is_ascii_digit()))
        .unwrap_or("");

    let js_prefix = json_quote_js(clean_prefix);
    let js_port = json_quote_js(target_port_str);
    let js_token = json_quote_js(preview_token.unwrap_or(""));

    let shim = format!(
        r#"<script data-apsis-proxy>(function(){{if(window.__apsisProxyShim)return;window.__apsisProxyShim=1;var P={js_prefix};var TP={js_port};var PT={js_token};function rw(u){{if(typeof u!=="string")return u;if(u.indexOf(P+"/")===0||u===P)return u;if(u.length>0&&u[0]==="/"&&u[1]!=="/")return P+u;return u;}}function rwWs(u){{if(typeof u!=="string")return u;try{{var loc=window.location;var baseProto=loc.protocol==="https:"?"wss:":"ws:";var parsed=new URL(u,baseProto+"//"+loc.host+loc.pathname);if(parsed.protocol!=="ws:"&&parsed.protocol!=="wss:")return u;var h=parsed.hostname.toLowerCase();var isLocal=(h==="localhost"||h==="127.0.0.1"||h==="0.0.0.0"||h==="::1"||h==="[::1]")&&(!TP||String(parsed.port||"")===TP);var isSameHost=parsed.host===loc.host;if(!isLocal&&!isSameHost)return u;var np=parsed.pathname||"/";if(np.indexOf(P+"/")!==0&&np!==P)np=P+(np[0]==="/"?np:"/"+np);var next=new URL(baseProto+"//"+loc.host+np+parsed.search);if(PT&&!next.searchParams.has("{PREVIEW_WS_TOKEN_PARAM}"))next.searchParams.set("{PREVIEW_WS_TOKEN_PARAM}",PT);return next.toString();}}catch(e){{return u;}}}}var f=window.fetch;if(typeof f==="function"){{window.fetch=function(i,n){{if(typeof i==="string")return f.call(this,rw(i),n);if(i&&typeof i.url==="string"){{var next=rw(i.url);if(next!==i.url)return f.call(this,new Request(next,i),n);}}return f.call(this,i,n);}};}}var xo=XMLHttpRequest.prototype.open;XMLHttpRequest.prototype.open=function(m,u){{var args=Array.prototype.slice.call(arguments);if(typeof u==="string")args[1]=rw(u);return xo.apply(this,args);}};if(typeof window.WebSocket==="function"){{var OrigWS=window.WebSocket;var PatchedWS=function(url,protocols){{var nextUrl=rwWs(typeof url==="string"?url:String(url));return arguments.length>1?new OrigWS(nextUrl,protocols):new OrigWS(nextUrl);}};PatchedWS.prototype=OrigWS.prototype;PatchedWS.CONNECTING=OrigWS.CONNECTING;PatchedWS.OPEN=OrigWS.OPEN;PatchedWS.CLOSING=OrigWS.CLOSING;PatchedWS.CLOSED=OrigWS.CLOSED;window.WebSocket=PatchedWS;}}if(typeof window.EventSource==="function"){{var OrigES=window.EventSource;var PatchedES=function(url,cfg){{var nextUrl=rw(typeof url==="string"?url:String(url));return arguments.length>1?new OrigES(nextUrl,cfg):new OrigES(nextUrl);}};PatchedES.prototype=OrigES.prototype;window.EventSource=PatchedES;}}var sa=Element.prototype.setAttribute;Element.prototype.setAttribute=function(k,v){{if(typeof k==="string"&&typeof v==="string"){{var lk=k.toLowerCase();if(lk==="src"||lk==="href"||lk==="poster"||lk==="action")v=rw(v);}}return sa.call(this,k,v);}};function patchProp(proto,prop){{try{{var d=Object.getOwnPropertyDescriptor(proto,prop);if(d&&d.set){{Object.defineProperty(proto,prop,{{configurable:true,enumerable:d.enumerable,get:d.get,set:function(v){{return d.set.call(this,typeof v==="string"?rw(v):v);}}}});}}}}catch(e){{}}}}if(typeof HTMLImageElement!=="undefined")patchProp(HTMLImageElement.prototype,"src");if(typeof HTMLScriptElement!=="undefined")patchProp(HTMLScriptElement.prototype,"src");if(typeof HTMLLinkElement!=="undefined")patchProp(HTMLLinkElement.prototype,"href");if(typeof HTMLMediaElement!=="undefined")patchProp(HTMLMediaElement.prototype,"src");}})();</script>"#
    );

    static HEAD_RE: OnceLock<Regex> = OnceLock::new();
    let head_re = HEAD_RE.get_or_init(|| Regex::new(r"(?i)<head\b[^>]*>").expect("valid head regex"));

    if let Some(m) = head_re.find(&rewritten) {
        let mut out = String::with_capacity(rewritten.len() + shim.len());
        out.push_str(&rewritten[..m.end()]);
        out.push_str(&shim);
        out.push_str(&rewritten[m.end()..]);
        out
    } else {
        format!("{shim}{rewritten}")
    }
}

// ============================================================================
// Native Linux Listening Socket Discovery (/proc/net/tcp + /proc/net/tcp6)
// ============================================================================

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct NativeListeningPort {
    pub port: u16,
    pub host: String,
    pub pid: Option<u32>,
    pub process_name: String,
}

#[derive(Debug, Clone)]
struct ProcTcpEntry {
    port: u16,
    host: String,
    inode: u64,
}

fn is_local_ipv4_hex(hex_ip: &str) -> Option<&'static str> {
    if hex_ip.len() != 8 {
        return None;
    }
    let val = u32::from_str_radix(hex_ip, 16).ok()?;
    if val == 0 {
        return Some("0.0.0.0");
    }
    // Little-endian on x86_64/arm64 Linux: 127.0.0.1 is 0100007F -> low byte 0x7F
    let bytes = val.to_ne_bytes();
    if bytes[0] == 127 {
        return Some("127.0.0.1");
    }
    None
}

fn is_local_ipv6_hex(hex_ip: &str) -> Option<&'static str> {
    if hex_ip.len() != 32 {
        return None;
    }
    if hex_ip.bytes().all(|b| b == b'0') {
        return Some("::");
    }
    // ::1 in Linux /proc/net/tcp6 (four 32-bit words in host endianness)
    if hex_ip.eq_ignore_ascii_case("00000000000000000000000001000000")
        || hex_ip.eq_ignore_ascii_case("00000000000000000000000000000001")
    {
        return Some("::1");
    }
    // IPv4-mapped loopback ::ffff:127.0.0.1
    let upper = hex_ip.to_ascii_uppercase();
    if upper.starts_with("0000000000000000FFFF0000") || upper.starts_with("00000000000000000000FFFF")
    {
        if is_local_ipv4_hex(&upper[24..32]).is_some() {
            return Some("127.0.0.1");
        }
    }
    None
}

fn parse_proc_net_tcp_table(content: &str, ipv6: bool) -> Vec<ProcTcpEntry> {
    let mut entries = Vec::new();
    for line in content.lines().skip(1) {
        let cols: Vec<&str> = line.split_whitespace().collect();
        if cols.len() < 10 {
            continue;
        }
        // State "0A" == TCP_LISTEN
        if cols[3] != "0A" {
            continue;
        }
        let Some((ip_hex, port_hex)) = cols[1].split_once(':') else {
            continue;
        };
        let Ok(port) = u16::from_str_radix(port_hex, 16) else {
            continue;
        };
        if port < 1024 {
            continue;
        }
        let host = if ipv6 {
            is_local_ipv6_hex(ip_hex)
        } else {
            is_local_ipv4_hex(ip_hex)
        };
        let Some(host_str) = host else {
            continue;
        };
        let inode = cols[9].parse::<u64>().unwrap_or(0);
        entries.push(ProcTcpEntry {
            port,
            host: host_str.to_string(),
            inode,
        });
    }
    entries
}

#[cfg(target_os = "linux")]
pub fn discover_listening_ports() -> Option<Vec<NativeListeningPort>> {
    let mut raw = Vec::new();
    if let Ok(v4) = std::fs::read_to_string("/proc/net/tcp") {
        raw.extend(parse_proc_net_tcp_table(&v4, false));
    }
    if let Ok(v6) = std::fs::read_to_string("/proc/net/tcp6") {
        raw.extend(parse_proc_net_tcp_table(&v6, true));
    }
    if raw.is_empty() {
        return Some(Vec::new());
    }

    // Build inode -> (pid, process_name) map by scanning /proc/<pid>/fd
    let target_inodes: std::collections::HashSet<u64> =
        raw.iter().map(|e| e.inode).filter(|&i| i > 0).collect();
    let mut inode_map: HashMap<u64, (u32, String)> = HashMap::new();

    if !target_inodes.is_empty() {
        if let Ok(proc_dir) = std::fs::read_dir("/proc") {
            for entry in proc_dir.flatten() {
                if inode_map.len() >= target_inodes.len() {
                    break;
                }
                let fname = entry.file_name();
                let Some(pid) = fname.to_str().and_then(|s| s.parse::<u32>().ok()) else {
                    continue;
                };
                let fd_dir = entry.path().join("fd");
                let Ok(fds) = std::fs::read_dir(&fd_dir) else {
                    continue;
                };
                let mut comm_cache: Option<String> = None;
                for fd_entry in fds.flatten() {
                    let Ok(link) = std::fs::read_link(fd_entry.path()) else {
                        continue;
                    };
                    let Some(link_str) = link.to_str() else {
                        continue;
                    };
                    if let Some(rest) = link_str.strip_prefix("socket:[").and_then(|s| s.strip_suffix(']')) {
                        if let Ok(inode) = rest.parse::<u64>() {
                            if target_inodes.contains(&inode) && !inode_map.contains_key(&inode) {
                                let name = comm_cache.get_or_insert_with(|| {
                                    std::fs::read_to_string(entry.path().join("comm"))
                                        .map(|s| s.trim().to_string())
                                        .ok()
                                        .filter(|s| !s.is_empty())
                                        .unwrap_or_else(|| "server".to_string())
                                });
                                inode_map.insert(inode, (pid, name.clone()));
                            }
                        }
                    }
                }
            }
        }
    }

    let mut by_port: HashMap<u16, NativeListeningPort> = HashMap::new();
    for entry in raw {
        let (pid, process_name) = inode_map
            .get(&entry.inode)
            .map(|(p, n)| (Some(*p), n.clone()))
            .unwrap_or((None, "server".to_string()));
        let replace = match by_port.get(&entry.port) {
            None => true,
            Some(prev) => prev.pid.is_none() && pid.is_some(),
        };
        if replace {
            by_port.insert(
                entry.port,
                NativeListeningPort {
                    port: entry.port,
                    host: entry.host,
                    pid,
                    process_name,
                },
            );
        }
    }

    let mut out: Vec<NativeListeningPort> = by_port.into_values().collect();
    out.sort_by_key(|p| p.port);
    Some(out)
}

#[cfg(not(target_os = "linux"))]
pub fn discover_listening_ports() -> Option<Vec<NativeListeningPort>> {
    None
}

// ============================================================================
// Full-Duplex Rust WebSocket Proxy Tunnel (Vite / Next.js HMR & App WS)
// ============================================================================

fn shared_tokio_runtime() -> &'static Runtime {
    static RT: OnceLock<Runtime> = OnceLock::new();
    RT.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .thread_name("apsis-ws-proxy")
            .build()
            .expect("build apsis tokio runtime")
    })
}

#[derive(Debug, Clone)]
pub struct PreviewWsOpenOptions {
    pub port: u16,
    pub self_port: u16,
    pub upstream_path_and_query: String,
    pub protocols: Vec<String>,
    pub cookie: Option<String>,
    pub connect_timeout_ms: u64,
}

#[derive(Debug, Clone)]
pub struct PreviewWsOpenedInfo {
    pub session_id: String,
    pub negotiated_protocol: Option<String>,
}

enum WsOutbound {
    Text(String),
    Binary(Vec<u8>),
    Close(u16, String),
}

struct ActiveWsSession {
    tx: mpsc::Sender<WsOutbound>,
}

#[derive(Clone)]
pub struct PreviewWsManager {
    sessions: Arc<Mutex<HashMap<String, ActiveWsSession>>>,
    seq: Arc<AtomicU64>,
}

impl Default for PreviewWsManager {
    fn default() -> Self {
        Self::new()
    }
}

impl PreviewWsManager {
    pub fn new() -> Self {
        Self {
            sessions: Arc::new(Mutex::new(HashMap::new())),
            seq: Arc::new(AtomicU64::new(1)),
        }
    }

    pub fn open<FText, FBin, FClose>(
        &self,
        opts: PreviewWsOpenOptions,
        on_text: FText,
        on_binary: FBin,
        on_close: FClose,
    ) -> Result<PreviewWsOpenedInfo, String>
    where
        FText: Fn(String) + Send + 'static,
        FBin: Fn(Vec<u8>) + Send + 'static,
        FClose: Fn(u16, String) + Send + 'static,
    {
        validate_proxy_port(opts.port, opts.self_port)?;

        let clean_path = sanitize_upstream_path_and_query(&opts.upstream_path_and_query);
        let url = format!("ws://127.0.0.1:{}{}", opts.port, clean_path);
        let mut req = url
            .into_client_request()
            .map_err(|e| format!("invalid upstream ws url: {e}"))?;

        let host_val = format!("localhost:{}", opts.port);
        if let Ok(hv) = HeaderValue::from_str(&host_val) {
            req.headers_mut().insert(HOST, hv);
        }
        let origin_val = format!("http://localhost:{}", opts.port);
        if let Ok(ov) = HeaderValue::from_str(&origin_val) {
            req.headers_mut().insert(ORIGIN, ov);
        }
        let filtered_protocols: Vec<&str> = opts
            .protocols
            .iter()
            .map(|s| s.trim())
            .filter(|s| !s.is_empty())
            .collect();
        if !filtered_protocols.is_empty() {
            if let Ok(pv) = HeaderValue::from_str(&filtered_protocols.join(", ")) {
                req.headers_mut().insert(SEC_WEBSOCKET_PROTOCOL, pv);
            }
        }
        if let Some(raw_cookie) = opts.cookie.as_deref() {
            let cleaned = strip_preview_cookie(raw_cookie);
            if !cleaned.is_empty() {
                if let Ok(cv) = HeaderValue::from_str(&cleaned) {
                    req.headers_mut().insert(COOKIE, cv);
                }
            }
        }

        let timeout_ms = opts.connect_timeout_ms.clamp(500, 15_000);
        let rt = shared_tokio_runtime();

        let (ws_stream, response) = rt.block_on(async {
            tokio::time::timeout(
                Duration::from_millis(timeout_ms),
                tokio_tungstenite::connect_async(req),
            )
            .await
            .map_err(|_| format!("连接远端 WebSocket localhost:{} 超时", opts.port))?
            .map_err(|e| format!("连接远端 WebSocket localhost:{} 失败: {e}", opts.port))
        })?;

        let negotiated_protocol = response
            .headers()
            .get(SEC_WEBSOCKET_PROTOCOL)
            .and_then(|v| v.to_str().ok())
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty());

        let id_num = self.seq.fetch_add(1, Ordering::Relaxed);
        let session_id = format!("npws_{id_num}");
        let (tx, mut rx) = mpsc::channel::<WsOutbound>(256);

        {
            let mut guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
            guard.insert(session_id.clone(), ActiveWsSession { tx });
        }

        let sessions_ref = Arc::clone(&self.sessions);
        let sid_for_task = session_id.clone();

        rt.spawn(async move {
            let (mut ws_write, mut ws_read) = ws_stream.split();
            let mut close_code: u16 = 1000;
            let mut close_reason = String::new();

            loop {
                tokio::select! {
                    outbound = rx.recv() => {
                        match outbound {
                            Some(WsOutbound::Text(text)) => {
                                if ws_write.send(Message::Text(text.into())).await.is_err() {
                                    break;
                                }
                            }
                            Some(WsOutbound::Binary(bytes)) => {
                                if ws_write.send(Message::Binary(bytes.into())).await.is_err() {
                                    break;
                                }
                            }
                            Some(WsOutbound::Close(code, reason)) => {
                                close_code = code;
                                close_reason = reason.clone();
                                let frame = CloseFrame {
                                    code: CloseCode::from(code),
                                    reason: reason.into(),
                                };
                                let _ = ws_write.send(Message::Close(Some(frame))).await;
                                break;
                            }
                            None => {
                                let _ = ws_write.send(Message::Close(None)).await;
                                break;
                            }
                        }
                    }
                    inbound = ws_read.next() => {
                        match inbound {
                            Some(Ok(Message::Text(text))) => {
                                on_text(text.to_string());
                            }
                            Some(Ok(Message::Binary(bytes))) => {
                                on_binary(bytes.to_vec());
                            }
                            Some(Ok(Message::Ping(payload))) => {
                                let _ = ws_write.send(Message::Pong(payload)).await;
                            }
                            Some(Ok(Message::Pong(_))) => {}
                            Some(Ok(Message::Close(frame))) => {
                                if let Some(cf) = frame {
                                    close_code = u16::from(cf.code);
                                    close_reason = cf.reason.to_string();
                                }
                                break;
                            }
                            Some(Ok(Message::Frame(_))) => {}
                            Some(Err(_)) | None => {
                                close_code = 1006;
                                break;
                            }
                        }
                    }
                }
            }

            {
                let mut guard = sessions_ref.lock().unwrap_or_else(|e| e.into_inner());
                guard.remove(&sid_for_task);
            }
            on_close(close_code, close_reason);
        });

        Ok(PreviewWsOpenedInfo {
            session_id,
            negotiated_protocol,
        })
    }

    pub fn send_text(&self, session_id: &str, text: String) -> bool {
        let tx = {
            let guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
            guard.get(session_id).map(|s| s.tx.clone())
        };
        match tx {
            Some(sender) => sender.try_send(WsOutbound::Text(text)).is_ok(),
            None => false,
        }
    }

    pub fn send_binary(&self, session_id: &str, bytes: Vec<u8>) -> bool {
        let tx = {
            let guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
            guard.get(session_id).map(|s| s.tx.clone())
        };
        match tx {
            Some(sender) => sender.try_send(WsOutbound::Binary(bytes)).is_ok(),
            None => false,
        }
    }

    pub fn close(&self, session_id: &str, code: u16, reason: String) -> bool {
        let session = {
            let mut guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
            guard.remove(session_id)
        };
        match session {
            Some(s) => {
                let _ = s.tx.try_send(WsOutbound::Close(code, reason));
                true
            }
            None => false,
        }
    }

    pub fn dispose_all(&self) -> usize {
        let drained: Vec<ActiveWsSession> = {
            let mut guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
            guard.drain().map(|(_, s)| s).collect()
        };
        let count = drained.len();
        for s in drained {
            let _ = s
                .tx
                .try_send(WsOutbound::Close(1001, "daemon shutdown".to_string()));
        }
        count
    }

    pub fn active_count(&self) -> usize {
        let guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
        guard.len()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::Instant;
    use tokio_tungstenite::tungstenite::handshake::server::{
        Request as ServerRequest, Response as ServerResponse,
    };

    #[test]
    fn sanitize_preserves_vite_token_and_strips_apsis_token() {
        assert_eq!(
            sanitize_upstream_path_and_query("/?token=vite_hmr_123&__apsis_pt=pv_secret"),
            "/?token=vite_hmr_123"
        );
        assert_eq!(
            sanitize_upstream_path_and_query("/_next/webpack-hmr?__apsis_pt=pv_xyz&page=/"),
            "/_next/webpack-hmr?page=/"
        );
        assert_eq!(
            sanitize_upstream_path_and_query("/?token=pv_legacy_token"),
            "/"
        );
        assert_eq!(
            strip_preview_cookie("sid=abc; apsis_preview_token=pv_123; theme=dark"),
            "sid=abc; theme=dark"
        );
    }

    #[test]
    fn validate_proxy_port_blocks_sensitive_and_self_ports() {
        assert!(validate_proxy_port(5173, 3888).is_ok());
        assert!(validate_proxy_port(3888, 3888).is_err());
        assert!(validate_proxy_port(5432, 3888).is_err());
        assert!(validate_proxy_port(6379, 3888).is_err());
        assert!(validate_proxy_port(80, 3888).is_err());
    }

    #[test]
    fn rewrite_html_rewrites_attrs_and_injects_websocket_hmr_shim() {
        let html = r#"<!doctype html><html><head><script type="module" src="/@vite/client"></script><link href="//cdn.example.com/a.css" rel="stylesheet"></head><body><img src="/logo.png"></body></html>"#;
        let out = rewrite_html_for_proxy(html, "/api/preview/proxy/5173", Some("pv_test123"));
        assert!(out.contains(r#"src="/api/preview/proxy/5173/@vite/client""#));
        assert!(out.contains(r#"src="/api/preview/proxy/5173/logo.png""#));
        assert!(out.contains(r#"href="//cdn.example.com/a.css""#));
        assert!(out.contains("window.WebSocket=PatchedWS"));
        assert!(out.contains("window.EventSource=PatchedES"));
        assert!(out.contains("pv_test123"));
    }

    #[test]
    fn parse_proc_net_tcp_parses_ipv4_and_ipv6_loopback_listeners() {
        let v4 = "\
  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode
   0: 0100007F:1435 00000000:0000 0A 00000000:00000000 00:00000000 00000000  1000        0 12345
   1: 00000000:0016 00000000:0000 0A 00000000:00000000 00:00000000 00000000     0        0 99999
   2: 0100007F:1436 0100007F:A1B2 01 00000000:00000000 00:00000000 00000000  1000        0 55555
";
        let parsed = parse_proc_net_tcp_table(v4, false);
        assert_eq!(parsed.len(), 1);
        assert_eq!(parsed[0].port, 0x1435); // 5173
        assert_eq!(parsed[0].host, "127.0.0.1");
        assert_eq!(parsed[0].inode, 12345);

        let v6 = "\
  sl  local_address                         remote_address                        st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode
   0: 00000000000000000000000001000000:0BB8 00000000000000000000000000000000:0000 0A 00000000:00000000 00:00000000 00000000  1000        0 67890
";
        let parsed6 = parse_proc_net_tcp_table(v6, true);
        assert_eq!(parsed6.len(), 1);
        assert_eq!(parsed6[0].port, 3000);
        assert_eq!(parsed6[0].host, "::1");
    }

    #[test]
    fn preview_ws_manager_tunnels_vite_hmr_subprotocol_and_frames_end_to_end() {
        let rt = shared_tokio_runtime();
        let captured_headers = Arc::new(Mutex::new((String::new(), String::new(), String::new(), String::new())));
        let cap_clone = Arc::clone(&captured_headers);

        // Start a mock Vite 6 HMR WebSocket server requiring vite-hmr subprotocol and localhost Origin
        let port: u16 = rt.block_on(async {
            let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
            let local_port = listener.local_addr().unwrap().port();
            tokio::spawn(async move {
                let (tcp, _) = listener.accept().await.unwrap();
                let ws = tokio_tungstenite::accept_hdr_async(
                    tcp,
                    move |req: &ServerRequest, mut resp: ServerResponse| {
                        let host = req.headers().get(HOST).and_then(|v| v.to_str().ok()).unwrap_or("").to_string();
                        let origin = req.headers().get(ORIGIN).and_then(|v| v.to_str().ok()).unwrap_or("").to_string();
                        let proto = req.headers().get(SEC_WEBSOCKET_PROTOCOL).and_then(|v| v.to_str().ok()).unwrap_or("").to_string();
                        let uri = req.uri().to_string();
                        *cap_clone.lock().unwrap() = (host, origin, proto.clone(), uri);
                        if proto.contains("vite-hmr") {
                            resp.headers_mut().insert(
                                SEC_WEBSOCKET_PROTOCOL,
                                HeaderValue::from_static("vite-hmr"),
                            );
                        }
                        Ok(resp)
                    },
                )
                .await
                .unwrap();

                let (mut tx, mut rx) = ws.split();
                // Push Vite HMR connected banner
                tx.send(Message::Text(r#"{"type":"connected"}"#.into()))
                    .await
                    .unwrap();
                while let Some(Ok(msg)) = rx.next().await {
                    match msg {
                        Message::Text(t) => {
                            let reply = format!("echo:{t}");
                            tx.send(Message::Text(reply.into())).await.unwrap();
                        }
                        Message::Binary(b) => {
                            tx.send(Message::Binary(b)).await.unwrap();
                        }
                        Message::Close(_) => break,
                        _ => {}
                    }
                }
            });
            local_port
        });

        let mgr = PreviewWsManager::new();
        let texts = Arc::new(Mutex::new(Vec::<String>::new()));
        let bins = Arc::new(Mutex::new(Vec::<Vec<u8>>::new()));
        let closed = Arc::new(Mutex::new(None::<u16>));

        let t_cb = Arc::clone(&texts);
        let b_cb = Arc::clone(&bins);
        let c_cb = Arc::clone(&closed);

        let opened = mgr
            .open(
                PreviewWsOpenOptions {
                    port,
                    self_port: 3888,
                    upstream_path_and_query: "/?token=vite_tok_99&__apsis_pt=pv_stripme".to_string(),
                    protocols: vec!["vite-hmr".to_string()],
                    cookie: Some("apsis_preview_token=pv_stripme; app_sid=ok".to_string()),
                    connect_timeout_ms: 3000,
                },
                move |txt| t_cb.lock().unwrap().push(txt),
                move |bin| b_cb.lock().unwrap().push(bin),
                move |code, _| *c_cb.lock().unwrap() = Some(code),
            )
            .expect("open preview ws tunnel");

        assert_eq!(opened.negotiated_protocol.as_deref(), Some("vite-hmr"));
        assert_eq!(mgr.active_count(), 1);

        let (host, origin, proto, uri) = captured_headers.lock().unwrap().clone();
        assert_eq!(host, format!("localhost:{port}"));
        assert_eq!(origin, format!("http://localhost:{port}"));
        assert_eq!(proto, "vite-hmr");
        assert_eq!(uri, "/?token=vite_tok_99");

        assert!(mgr.send_text(&opened.session_id, "ping-hmr".to_string()));
        assert!(mgr.send_binary(&opened.session_id, vec![1, 2, 3, 4]));

        let deadline = Instant::now() + Duration::from_secs(3);
        while Instant::now() < deadline {
            if texts.lock().unwrap().len() >= 2 && bins.lock().unwrap().len() >= 1 {
                break;
            }
            std::thread::sleep(Duration::from_millis(20));
        }

        let got_texts = texts.lock().unwrap().clone();
        assert!(got_texts.contains(&r#"{"type":"connected"}"#.to_string()));
        assert!(got_texts.contains(&"echo:ping-hmr".to_string()));
        assert_eq!(bins.lock().unwrap().clone(), vec![vec![1, 2, 3, 4]]);

        assert!(mgr.close(&opened.session_id, 1000, "done".to_string()));
        let close_deadline = Instant::now() + Duration::from_secs(2);
        while Instant::now() < close_deadline && closed.lock().unwrap().is_none() {
            std::thread::sleep(Duration::from_millis(20));
        }
        assert!(closed.lock().unwrap().is_some());
        assert_eq!(mgr.active_count(), 0);
    }
}
