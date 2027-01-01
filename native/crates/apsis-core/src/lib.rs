pub mod agy_log;
pub mod fs_ops;
pub mod git;
pub mod preview_proxy;
pub mod pty;
pub mod search;
pub mod voice;
pub mod web_parser;

pub const NATIVE_VERSION: &str = env!("CARGO_PKG_VERSION");

pub fn enabled_features() -> Vec<&'static str> {
    vec![
        "portable-pty",
        "ripgrep-search",
        "preview-ws-hmr",
        "native-port-discovery",
        "gix-git",
        "voice-dsp-opus",
        "fs-watch",
        "parallel-dir-scan",
        "html5-web-parser",
        "agy-log-scanner",
    ]
}
