use portable_pty::{native_pty_system, ChildKiller, CommandBuilder, MasterPty, PtySize};
use std::collections::HashMap;
use std::io::{Read, Write};
use std::path::Path;
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex};
use std::thread;

#[derive(Debug, Clone)]
pub struct PtyOpenOptions {
    pub cwd: String,
    pub cols: u16,
    pub rows: u16,
    pub shell: Option<String>,
    pub extra_env: Vec<(String, String)>,
}

#[derive(Debug, Clone)]
pub struct PtyOpenedInfo {
    pub session_id: String,
    pub pid: Option<u32>,
    pub cols: u16,
    pub rows: u16,
    pub shell: String,
}

struct PtySession {
    master: Mutex<Box<dyn MasterPty + Send>>,
    writer: Mutex<Box<dyn Write + Send>>,
    killer: Mutex<Box<dyn ChildKiller + Send + Sync>>,
}

#[derive(Clone)]
pub struct PtyManager {
    sessions: Arc<Mutex<HashMap<String, Arc<PtySession>>>>,
    seq: Arc<AtomicU64>,
}

impl Default for PtyManager {
    fn default() -> Self {
        Self::new()
    }
}

impl PtyManager {
    pub fn new() -> Self {
        Self {
            sessions: Arc::new(Mutex::new(HashMap::new())),
            seq: Arc::new(AtomicU64::new(1)),
        }
    }

    pub fn open<FData, FExit>(
        &self,
        opts: PtyOpenOptions,
        on_data: FData,
        on_exit: FExit,
    ) -> Result<PtyOpenedInfo, String>
    where
        FData: Fn(String) + Send + 'static,
        FExit: Fn(i32) + Send + 'static,
    {
        let cols = opts.cols.clamp(20, 240);
        let rows = opts.rows.clamp(8, 120);
        let pty_system = native_pty_system();
        let pair = pty_system
            .openpty(PtySize {
                rows,
                cols,
                pixel_width: 0,
                pixel_height: 0,
            })
            .map_err(|e| format!("openpty failed: {e}"))?;

        let (shell, shell_args) = resolve_shell(opts.shell.as_deref());
        let mut cmd = CommandBuilder::new(&shell);
        for arg in &shell_args {
            cmd.arg(arg);
        }

        let cwd_path = Path::new(&opts.cwd);
        if cwd_path.is_dir() {
            cmd.cwd(cwd_path);
        } else if let Ok(cur) = std::env::current_dir() {
            cmd.cwd(cur);
        }

        cmd.env("TERM", "xterm-256color");
        cmd.env("COLORTERM", "truecolor");
        cmd.env("FORCE_COLOR", "1");
        cmd.env("CLICOLOR_FORCE", "1");
        if std::env::var_os("LANG").is_none() {
            cmd.env("LANG", "C.UTF-8");
        }
        for (k, v) in &opts.extra_env {
            cmd.env(k, v);
        }

        let mut child = pair
            .slave
            .spawn_command(cmd)
            .map_err(|e| format!("spawn shell `{shell}` failed: {e}"))?;
        let pid = child.process_id();
        let killer = child.clone_killer();

        // Crucial on POSIX: close slave fd in parent immediately so reader receives EOF on exit.
        drop(pair.slave);

        let mut reader = pair
            .master
            .try_clone_reader()
            .map_err(|e| format!("clone pty reader failed: {e}"))?;
        let writer = pair
            .master
            .take_writer()
            .map_err(|e| format!("take pty writer failed: {e}"))?;

        let id_num = self.seq.fetch_add(1, Ordering::Relaxed);
        let session_id = format!("npty_{id_num}");

        let session = Arc::new(PtySession {
            master: Mutex::new(pair.master),
            writer: Mutex::new(writer),
            killer: Mutex::new(killer),
        });

        {
            let mut guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
            guard.insert(session_id.clone(), Arc::clone(&session));
        }

        let sessions_ref = Arc::clone(&self.sessions);
        let sid_for_thread = session_id.clone();

        thread::Builder::new()
            .name(format!("apsis-pty-{id_num}"))
            .spawn(move || {
                let mut buf = [0u8; 4096];
                let mut utf8_pending = Vec::<u8>::new();
                loop {
                    match reader.read(&mut buf) {
                        Ok(0) => break,
                        Ok(n) => {
                            let text = decode_utf8_stream(&mut utf8_pending, &buf[..n]);
                            if !text.is_empty() {
                                on_data(text);
                            }
                        }
                        Err(_) => break,
                    }
                }
                if !utf8_pending.is_empty() {
                    let tail = String::from_utf8_lossy(&utf8_pending).into_owned();
                    if !tail.is_empty() {
                        on_data(tail);
                    }
                }

                let exit_code = match child.wait() {
                    Ok(status) => status.exit_code() as i32,
                    Err(_) => -1,
                };

                {
                    let mut guard = sessions_ref.lock().unwrap_or_else(|e| e.into_inner());
                    guard.remove(&sid_for_thread);
                }

                on_exit(exit_code);
            })
            .map_err(|e| format!("spawn pty reader thread failed: {e}"))?;

        Ok(PtyOpenedInfo {
            session_id,
            pid,
            cols,
            rows,
            shell,
        })
    }

    pub fn write(&self, session_id: &str, data: &[u8]) -> bool {
        let session = {
            let guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
            guard.get(session_id).cloned()
        };
        let Some(session) = session else {
            return false;
        };
        let mut writer = session.writer.lock().unwrap_or_else(|e| e.into_inner());
        if writer.write_all(data).is_err() {
            return false;
        }
        let _ = writer.flush();
        true
    }

    pub fn resize(&self, session_id: &str, cols: u16, rows: u16) -> bool {
        let session = {
            let guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
            guard.get(session_id).cloned()
        };
        let Some(session) = session else {
            return false;
        };
        let master = session.master.lock().unwrap_or_else(|e| e.into_inner());
        master
            .resize(PtySize {
                rows: rows.clamp(8, 120),
                cols: cols.clamp(20, 240),
                pixel_width: 0,
                pixel_height: 0,
            })
            .is_ok()
    }

    pub fn send_signal(&self, session_id: &str, signal: &str) -> bool {
        match signal.to_ascii_uppercase().as_str() {
            "SIGINT" => self.write(session_id, b"\x03"),
            "SIGTERM" | "SIGKILL" => self.kill(session_id),
            _ => false,
        }
    }

    pub fn kill(&self, session_id: &str) -> bool {
        let session = {
            let mut guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
            guard.remove(session_id)
        };
        let Some(session) = session else {
            return false;
        };
        let mut killer = session.killer.lock().unwrap_or_else(|e| e.into_inner());
        let _ = killer.kill();
        true
    }

    pub fn dispose_all(&self) -> usize {
        let drained: Vec<Arc<PtySession>> = {
            let mut guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
            guard.drain().map(|(_, s)| s).collect()
        };
        let count = drained.len();
        for session in drained {
            let mut killer = session.killer.lock().unwrap_or_else(|e| e.into_inner());
            let _ = killer.kill();
        }
        count
    }

    pub fn active_count(&self) -> usize {
        let guard = self.sessions.lock().unwrap_or_else(|e| e.into_inner());
        guard.len()
    }
}

fn resolve_shell(override_shell: Option<&str>) -> (String, Vec<String>) {
    if let Some(custom) = override_shell {
        let trimmed = custom.trim();
        if !trimmed.is_empty() && Path::new(trimmed).exists() {
            #[cfg(windows)]
            return (trimmed.to_string(), Vec::new());
            #[cfg(not(windows))]
            return (trimmed.to_string(), vec!["-i".to_string()]);
        }
    }

    #[cfg(windows)]
    {
        if let Ok(comspec) = std::env::var("COMSPEC") {
            if !comspec.trim().is_empty() {
                return (comspec, Vec::new());
            }
        }
        return ("cmd.exe".to_string(), Vec::new());
    }

    #[cfg(not(windows))]
    {
        if let Ok(env_shell) = std::env::var("SHELL") {
            let trimmed = env_shell.trim();
            if !trimmed.is_empty() && Path::new(trimmed).exists() {
                return (trimmed.to_string(), vec!["-i".to_string()]);
            }
        }
        if Path::new("/bin/bash").exists() {
            return ("/bin/bash".to_string(), vec!["-i".to_string()]);
        }
        ("/bin/sh".to_string(), vec!["-i".to_string()])
    }
}

/// Decodes arbitrary byte chunks into UTF-8 while buffering incomplete trailing multi-byte sequences.
pub fn decode_utf8_stream(pending: &mut Vec<u8>, chunk: &[u8]) -> String {
    pending.extend_from_slice(chunk);
    let mut out = String::new();

    loop {
        match std::str::from_utf8(pending) {
            Ok(valid) => {
                out.push_str(valid);
                pending.clear();
                break;
            }
            Err(err) => {
                let valid_up_to = err.valid_up_to();
                if valid_up_to > 0 {
                    if let Ok(prefix) = std::str::from_utf8(&pending[..valid_up_to]) {
                        out.push_str(prefix);
                    }
                }
                if let Some(bad_len) = err.error_len() {
                    out.push('\u{FFFD}');
                    pending.drain(..valid_up_to + bad_len);
                } else {
                    pending.drain(..valid_up_to);
                    break;
                }
            }
        }
    }

    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::time::{Duration, Instant};

    #[test]
    fn decode_utf8_stream_preserves_split_multibyte_chinese_chars() {
        let mut pending = Vec::new();
        let bytes = "你好Apsis世界".as_bytes();
        // Split right in the middle of the first 3-byte Chinese character
        let part1 = decode_utf8_stream(&mut pending, &bytes[..2]);
        assert_eq!(part1, "");
        assert_eq!(pending.len(), 2);
        let part2 = decode_utf8_stream(&mut pending, &bytes[2..]);
        assert_eq!(part2, "你好Apsis世界");
        assert!(pending.is_empty());
    }

    #[test]
    fn pty_manager_spawns_runs_command_interrupts_and_kills() {
        let mgr = PtyManager::new();
        let output = Arc::new(Mutex::new(String::new()));
        let exited = Arc::new(Mutex::new(None::<i32>));

        let out_cb = Arc::clone(&output);
        let exit_cb = Arc::clone(&exited);

        let opened = mgr
            .open(
                PtyOpenOptions {
                    cwd: std::env::temp_dir().to_string_lossy().into_owned(),
                    cols: 90,
                    rows: 28,
                    shell: None,
                    extra_env: Vec::new(),
                },
                move |chunk| {
                    out_cb.lock().unwrap().push_str(&chunk);
                },
                move |code| {
                    *exit_cb.lock().unwrap() = Some(code);
                },
            )
            .expect("open native PTY");

        assert!(mgr.active_count() >= 1);
        assert!(mgr.write(&opened.session_id, b"echo RUST_PTY\"\"_OK\r"));

        let deadline = Instant::now() + Duration::from_secs(4);
        while Instant::now() < deadline {
            if output.lock().unwrap().contains("RUST_PTY_OK") {
                break;
            }
            thread::sleep(Duration::from_millis(30));
        }
        assert!(
            output.lock().unwrap().contains("RUST_PTY_OK"),
            "expected RUST_PTY_OK in output, got: {}",
            output.lock().unwrap()
        );

        assert!(mgr.resize(&opened.session_id, 104, 34));

        // Interrupt a sleeping command with SIGINT and confirm shell stays alive
        assert!(mgr.write(&opened.session_id, b"sleep 30\r"));
        thread::sleep(Duration::from_millis(180));
        assert!(mgr.send_signal(&opened.session_id, "SIGINT"));
        thread::sleep(Duration::from_millis(180));
        assert!(mgr.write(&opened.session_id, b"echo AFTER_CTRL\"\"_C\r"));

        let deadline2 = Instant::now() + Duration::from_secs(4);
        while Instant::now() < deadline2 {
            if output.lock().unwrap().contains("AFTER_CTRL_C") {
                break;
            }
            thread::sleep(Duration::from_millis(30));
        }
        assert!(output.lock().unwrap().contains("AFTER_CTRL_C"));

        assert!(mgr.kill(&opened.session_id));
        let exit_deadline = Instant::now() + Duration::from_secs(3);
        while Instant::now() < exit_deadline && exited.lock().unwrap().is_none() {
            thread::sleep(Duration::from_millis(30));
        }
        assert!(exited.lock().unwrap().is_some());
    }
}
