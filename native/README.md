# Apsis Native Kernel (`native/`)

Rust + `napi-rs` in-process native accelerator workspace for Apsis Daemon.

## Crates

- **`crates/apsis-core`**: Pure Rust system kernel (decoupled from Node.js so it can also power standalone Rust binaries in the future):
  - `pty`: Cross-platform native PTY session manager powered by `portable-pty` (Linux / macOS / Windows ConPTY) with UTF-8 multi-byte chunk boundary buffering.
  - `search`: In-process ripgrep-powered workspace file finder & content grep (`ignore` + `grep-searcher` + `grep-regex`).
  - `preview_proxy`: Full-duplex WebSocket HMR tunnel (`tokio-tungstenite`, preserving Vite 6+ `vite-hmr` subprotocol & `?token=` while forging loopback `Host`/`Origin` and stripping Apsis preview auth), native HTML proxy rewriter (with `WebSocket` + `EventSource` shim), and Linux `/proc/net/tcp` zero-subprocess listening port discovery.
  - `git`: In-process pure-Rust read-only Git accelerator powered by `gix` (gitoxide + `imara-diff`) for zero-subprocess `gitStatus`, `gitWorkingTreeDiff`, `gitCommitLog`, `gitCommitDiff`, and `gitListBranches` executed asynchronously on libuv worker threads.
  - `voice`: Pure-Rust real-time voice DSP & Opus codec pipeline powered by `rusty-opus` (SIMD-accelerated RFC 6716 VoIP Opus encoder/decoder, streaming Catmull-Rom cubic resampler, 80 Hz DC-blocking high-pass filter, noise-aware AGC + soft-knee limiter, hangover VAD, and atomic barge-in reset).
- **`crates/apsis-napi`**: Thin N-API v2 bindings (`napi` / `napi-derive`) exporting `apsis-core` directly into Node.js with zero IPC overhead.

## Build & Test

```bash
# Run pure Rust unit tests
cd native && cargo test --workspace

# Build release .node addon (outputs native/apsis-native.<platform>-<arch>.node)
cd native && npm run build
```

Apsis Daemon automatically probes and loads `native/apsis-native.<platform>-<arch>.node` at runtime and gracefully falls back to the existing TypeScript implementation when absent (or when `APSIS_DISABLE_NATIVE=1` is set).
