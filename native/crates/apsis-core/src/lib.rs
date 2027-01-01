pub mod git;
pub mod preview_proxy;
pub mod pty;
pub mod search;
pub mod voice;

pub const NATIVE_VERSION: &str = env!("CARGO_PKG_VERSION");

pub fn enabled_features() -> Vec<&'static str> {
    vec![
        "portable-pty",
        "ripgrep-search",
        "preview-ws-hmr",
        "native-port-discovery",
        "gix-git",
        "voice-dsp-opus",
    ]
}
