import { useEffect, useMemo, useRef, useState } from "react";
import {
  AlertTriangle,
  AudioWaveform,
  ChevronDown,
  Keyboard,
  Loader2,
  Mic,
  MicOff,
  Phone,
  PhoneOff,
  Send,
  Volume2,
  VolumeX,
  X,
  Zap,
} from "lucide-react";
import {
  DEFAULT_HUB_VOICE_PRESETS,
  formatVoiceBitrateKbps,
  formatWebVoiceDuration,
  formatWebVoiceTransportBadge,
  type WebVoiceCallSnapshot,
} from "../lib/voiceCall";
import type { HubVoicePreset } from "../types/api";

const PLAYBACK_SPEEDS = [0.8, 1.0, 1.25, 1.5] as const;

function rgbCss(rgb: readonly [number, number, number], alpha = 1): string {
  return alpha >= 1
    ? `rgb(${rgb[0]}, ${rgb[1]}, ${rgb[2]})`
    : `rgba(${rgb[0]}, ${rgb[1]}, ${rgb[2]}, ${alpha})`;
}

function resolvePreset(voices: readonly HubVoicePreset[], name: string): HubVoicePreset {
  const pool = voices.length > 0 ? voices : DEFAULT_HUB_VOICE_PRESETS;
  return pool.find((v) => v.name === name) ?? pool[0] ?? DEFAULT_HUB_VOICE_PRESETS[0];
}

function phaseLabel(snapshot: WebVoiceCallSnapshot, canUseOpus: boolean): string {
  switch (snapshot.phase) {
    case "connecting":
      return snapshot.statusMessage || "正在接入 Hub 语音…";
    case "listening":
      return snapshot.muted
        ? snapshot.hasMicAccess
          ? "麦克风已静音（可继续收听或发文字指令）"
          : "收听 + 文字指令模式"
        : snapshot.statusMessage || "正在聆听…";
    case "speaking":
      return `${snapshot.voiceName} 正在语音回复…`;
    case "retrying":
      return snapshot.statusMessage || "网络波动，正在重连…";
    case "ended":
      return snapshot.statusMessage || "通话已结束";
    case "error":
      return snapshot.errorMessage || snapshot.statusMessage || "语音通话出现异常";
    case "idle":
    default:
      return canUseOpus && snapshot.lowBandwidthOpus
        ? "准备就绪，支持浏览器端 Opus 24k 低带宽与 Rust DSP 降噪"
        : "准备就绪，支持 48kHz 原生采集与 Rust DSP 实时降噪";
  }
}

function VoiceBitratePill({
  uplinkKbps,
  downlinkKbps,
  compact = false,
  className = "",
}: {
  uplinkKbps: number;
  downlinkKbps: number;
  compact?: boolean;
  className?: string;
}) {
  return (
    <span
      className={`inline-flex shrink-0 items-center whitespace-nowrap rounded-full border border-[var(--border-subtle)] bg-[var(--bg-card)]/90 font-mono-tabular text-[var(--fg-secondary)] ${
        compact ? "gap-1 px-1.5 py-0.5 text-[9.5px] leading-none" : "gap-1.5 px-2.5 py-0.5 text-[10.5px]"
      } ${className}`}
      title="实时上行 / 下行音频码率（WebSocket 二进制帧）"
    >
      <span className="inline-flex items-center gap-0.5">
        <span className="text-[var(--accent)]">↑</span>
        <span>{formatVoiceBitrateKbps(uplinkKbps)}</span>
      </span>
      <span className="opacity-35">/</span>
      <span className="inline-flex items-center gap-0.5">
        <span className="text-[var(--success)]">↓</span>
        <span>{formatVoiceBitrateKbps(downlinkKbps)}</span>
      </span>
      <span className={compact ? "text-[9px] text-[var(--fg-muted)]" : "text-[10px] text-[var(--fg-muted)]"}>
        kbps
      </span>
    </span>
  );
}

export interface HubVoiceCallModalProps {
  open: boolean;
  threadTitle: string;
  hostLabel: string;
  snapshot: WebVoiceCallSnapshot;
  voices: readonly HubVoicePreset[];
  hubVoiceReady: boolean;
  serverSupportsOpus?: boolean;
  healthLoading?: boolean;
  onSelectVoice: (voiceName: string) => void;
  onSelectSpeed: (speed: number) => void;
  onToggleDsp: (enabled: boolean) => void;
  onToggleLowBandwidthOpus: (enabled: boolean) => void;
  onStartCall: () => void;
  onHangup: () => void;
  onToggleMute: () => void;
  onToggleSpeakerMute: () => void;
  onSendText: (text: string) => void;
  onMinimize: () => void;
  onClose: () => void;
}

export function HubVoiceCallModal({
  open,
  threadTitle,
  hostLabel,
  snapshot,
  voices,
  hubVoiceReady,
  serverSupportsOpus = true,
  healthLoading = false,
  onSelectVoice,
  onSelectSpeed,
  onToggleDsp,
  onToggleLowBandwidthOpus,
  onStartCall,
  onHangup,
  onToggleMute,
  onToggleSpeakerMute,
  onSendText,
  onMinimize,
  onClose,
}: HubVoiceCallModalProps) {
  const [showTextInput, setShowTextInput] = useState(false);
  const [textDraft, setTextDraft] = useState("");
  const transcriptBoxRef = useRef<HTMLDivElement | null>(null);
  const stickTeleprompterRef = useRef(true);
  const transcriptEndRef = useRef<HTMLDivElement | null>(null);

  const voicePool = voices.length > 0 ? voices : DEFAULT_HUB_VOICE_PRESETS;
  const activePreset = useMemo(
    () => resolvePreset(voicePool, snapshot.voiceName),
    [voicePool, snapshot.voiceName],
  );

  // Auto-open text input bar when browser lacks mic permission during an active call
  useEffect(() => {
    if (snapshot.isLive && !snapshot.hasMicAccess) {
      setShowTextInput(true);
    }
  }, [snapshot.isLive, snapshot.hasMicAccess]);

  useEffect(() => {
    if (!stickTeleprompterRef.current) return;
    transcriptEndRef.current?.scrollIntoView({ behavior: "smooth", block: "end" });
  }, [snapshot.lines]);

  useEffect(() => {
    if (!open) return;
    const onKeyDown = (ev: KeyboardEvent) => {
      if (ev.key === "Escape") {
        if (snapshot.isLive) onMinimize();
        else onClose();
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, snapshot.isLive, onMinimize, onClose]);

  if (!open) return null;

  const energy = snapshot.isLive ? Math.max(snapshot.micLevel, snapshot.agentLevel) : 0;
  const orbScale = 1 + energy * 0.14;
  const ringScale = 1.08 + energy * 0.28;
  const canUseOpus = snapshot.webOpusSupported && serverSupportsOpus;
  const opusUnavailableReason = !snapshot.webOpusSupported
    ? snapshot.webOpusUnsupportedReason || "当前浏览器不支持 WebCodecs Opus"
    : !serverSupportsOpus
      ? "当前宿主机未启用 Rust 原生 Opus 编解码"
      : null;

  const transportBadge = snapshot.isLive
    ? formatWebVoiceTransportBadge({
        captureSampleRate: snapshot.captureSampleRate,
        negotiatedCodec: snapshot.negotiatedCodec,
        negotiatedOpusBitrate: snapshot.negotiatedOpusBitrate,
        negotiatedDsp: snapshot.negotiatedDsp,
      })
    : canUseOpus && snapshot.lowBandwidthOpus
      ? snapshot.dspEnabled
        ? "Opus 24k · Rust DSP 就绪"
        : "Opus 24k · 低带宽就绪"
      : snapshot.dspEnabled
        ? "48k→16k · Rust DSP 就绪"
        : "48k→16k · PCM 直通";

  const statusDotClass =
    snapshot.phase === "listening" || snapshot.phase === "speaking"
      ? "bg-[var(--success)] living-dot"
      : snapshot.phase === "connecting" || snapshot.phase === "retrying"
        ? "bg-[var(--warning)] living-dot"
        : snapshot.phase === "error"
          ? "bg-[var(--danger)]"
          : "bg-[var(--fg-muted)]";

  const handleSubmitText = () => {
    const clean = textDraft.trim();
    if (!clean || !snapshot.isLive) return;
    onSendText(clean);
    setTextDraft("");
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-3 backdrop-blur-sm sm:p-4"
      onClick={() => (snapshot.isLive ? onMinimize() : onClose())}
      role="dialog"
      aria-modal="true"
      aria-label="Hub 实时语音通话"
    >
      <div
        className="luminous-glass animate-bloom relative flex max-h-[92dvh] w-full max-w-[440px] flex-col overflow-hidden rounded-3xl border border-[var(--border-strong)] shadow-2xl"
        style={{
          backgroundImage: `radial-gradient(320px 220px at 50% 14%, ${rgbCss(activePreset.coreRgb, 0.16)}, transparent 72%)`,
        }}
        onClick={(e) => e.stopPropagation()}
      >
        {/* Header */}
        <div className="flex shrink-0 items-start justify-between gap-2 border-b border-[var(--border-subtle)] px-4 py-3.5 sm:px-5">
          <div className="min-w-0 flex-1">
            <div className="flex items-center gap-2">
              <span className={`h-2 w-2 shrink-0 rounded-full ${statusDotClass}`} />
              <h2 className="truncate text-sm font-semibold text-[var(--fg-primary)]">
                Hub 实时语音通话
              </h2>
              {snapshot.isLive && (
                <span className="inline-flex shrink-0 items-center gap-1 rounded-full border border-[var(--border-subtle)] bg-[var(--bg-card)]/90 px-2 py-0.5 font-mono-tabular text-[10.5px] font-medium text-[var(--fg-secondary)]">
                  <span>{formatWebVoiceDuration(snapshot.elapsedSeconds)}</span>
                  {snapshot.rttMs !== null && (
                    <>
                      <span className="opacity-40">·</span>
                      <span>{snapshot.rttMs}ms</span>
                    </>
                  )}
                </span>
              )}
            </div>
            <p className="mt-0.5 truncate text-[11.5px] text-[var(--fg-muted)]">
              {hostLabel ? `${hostLabel} · ` : ""}
              {threadTitle || "Antigravity Hub 会话"}
            </p>
          </div>

          <div className="flex shrink-0 items-center gap-1">
            {snapshot.isLive && (
              <button
                type="button"
                title="收起为悬浮条（保持通话在线）"
                onClick={onMinimize}
                className="inline-flex h-8 w-8 items-center justify-center rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] transition hover:border-[var(--border-strong)] hover:text-[var(--fg-primary)]"
              >
                <ChevronDown className="h-4 w-4" />
              </button>
            )}
            <button
              type="button"
              title={snapshot.isLive ? "收起弹窗（通话保持在线）" : "关闭弹窗"}
              onClick={() => (snapshot.isLive ? onMinimize() : onClose())}
              className="inline-flex h-8 w-8 items-center justify-center rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] transition hover:border-[var(--border-strong)] hover:text-[var(--fg-primary)]"
            >
              <X className="h-4 w-4" />
            </button>
          </div>
        </div>

        {/* Scrollable Content */}
        <div className="flex-1 space-y-4 overflow-y-auto px-4 py-4 sm:px-5">
          {/* Luminous 3-stop Voice Orb Stage */}
          <div className="flex flex-col items-center text-center">
            <div className="relative flex h-36 w-36 items-center justify-center">
              {/* Outer acoustic halo */}
              <div
                className="pointer-events-none absolute inset-2 rounded-full transition-transform duration-100 ease-out"
                style={{
                  transform: `scale(${ringScale.toFixed(3)})`,
                  background: `radial-gradient(circle, ${rgbCss(activePreset.coreRgb, snapshot.isLive ? 0.26 + energy * 0.28 : 0.12)} 0%, transparent 72%)`,
                }}
              />
              {/* Pulsing ring while live */}
              {snapshot.isLive && (
                <div
                  className="pointer-events-none absolute inset-4 rounded-full border transition-transform duration-150"
                  style={{
                    transform: `scale(${(1.03 + energy * 0.18).toFixed(3)})`,
                    borderColor: rgbCss(activePreset.glintRgb, 0.34 + energy * 0.4),
                  }}
                />
              )}
              {/* Core 3-stop luminous orb */}
              <div
                className="relative flex h-24 w-24 items-center justify-center rounded-full transition-transform duration-100 ease-out"
                style={{
                  transform: `scale(${orbScale.toFixed(3)})`,
                  background: `radial-gradient(circle at 34% 28%, ${rgbCss(activePreset.glintRgb)} 0%, ${rgbCss(activePreset.coreRgb)} 46%, ${rgbCss(activePreset.deepRgb)} 100%)`,
                  boxShadow: `0 10px 34px -6px ${rgbCss(activePreset.coreRgb, snapshot.isLive ? 0.52 + energy * 0.3 : 0.3)}, inset 0 1px 10px ${rgbCss(activePreset.glintRgb, 0.65)}`,
                }}
              >
                {snapshot.phase === "connecting" || snapshot.phase === "retrying" ? (
                  <Loader2 className="h-7 w-7 animate-spin text-white/90" />
                ) : snapshot.isLive && snapshot.muted ? (
                  <MicOff className="h-6 w-6 text-white/90" />
                ) : snapshot.isLive ? (
                  <div className="flex items-end gap-1" aria-hidden="true">
                    {[0.65, 1.0, 0.78].map((weight, idx) => {
                      const barPx = Math.round(10 + energy * 22 * weight);
                      return (
                        <span
                          key={idx}
                          className="w-1.5 rounded-full bg-white/92 transition-[height] duration-75"
                          style={{ height: `${barPx}px` }}
                        />
                      );
                    })}
                  </div>
                ) : (
                  <AudioWaveform className="h-7 w-7 text-white/90" />
                )}
              </div>
            </div>

            {/* Active Voice Name + Transport Badge */}
            <div className="mt-1 flex flex-wrap items-center justify-center gap-1.5">
              <span className="text-base font-semibold tracking-tight text-[var(--fg-primary)]">
                {activePreset.name}
              </span>
              <span className="rounded-full border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-0.5 text-[11px] text-[var(--fg-secondary)]">
                {activePreset.toneLabel}
              </span>
              <span
                className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 font-mono-tabular text-[10.5px] font-medium ${
                  snapshot.isLive && (snapshot.negotiatedDsp || snapshot.negotiatedCodec === "opus")
                    ? "border-[var(--success)]/40 bg-[var(--success-soft)] text-[var(--success)]"
                    : "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                }`}
              >
                {transportBadge}
              </span>
            </div>

            {snapshot.isLive && (
              <VoiceBitratePill
                uplinkKbps={snapshot.uplinkKbps}
                downlinkKbps={snapshot.downlinkKbps}
                className="mt-1.5"
              />
            )}

            <p
              className={`mt-1.5 max-w-[340px] text-xs leading-relaxed ${
                snapshot.phase === "error" ? "text-[var(--danger)]" : "text-[var(--fg-secondary)]"
              }`}
            >
              {phaseLabel(snapshot, canUseOpus)}
            </p>

            {!healthLoading && !hubVoiceReady && !snapshot.isLive && (
              <div className="mt-2 inline-flex items-center gap-1.5 rounded-xl border border-[var(--warning)]/35 bg-[var(--warning-soft)] px-2.5 py-1 text-[11px] text-[var(--warning)]">
                <AlertTriangle className="h-3.5 w-3.5 shrink-0" />
                <span>当前宿主机 Antigravity Hub 语音服务未就绪（仍可尝试连接）</span>
              </div>
            )}
          </div>

          {/* AskQuestion Progress Banner */}
          {snapshot.activeAskQuestion && (
            <div className="flex items-center justify-between gap-2 rounded-2xl border border-[var(--warning)]/35 bg-[var(--warning-soft)] px-3 py-2 text-xs text-[var(--warning)]">
              <span className="font-medium">
                交互确认进行中 · Step #{snapshot.activeAskQuestion.cascadeStepIndex}
              </span>
              <span className="font-mono-tabular text-[11px] opacity-90">
                已答 {snapshot.activeAskQuestion.answersCount}
              </span>
            </div>
          )}

          {/* Live Bilingual Teleprompter */}
          <div className="rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-code)]/80 p-3">
            <div className="mb-1.5 flex items-center justify-between text-[10.5px] font-medium text-[var(--fg-muted)]">
              <span>实时双语提词器</span>
              <span className="font-mono-tabular">
                {snapshot.lines.length > 0 ? `${snapshot.lines.length} 条记录` : "待机"}
              </span>
            </div>
            <div
              ref={transcriptBoxRef}
              onScroll={() => {
                const el = transcriptBoxRef.current;
                if (!el) return;
                stickTeleprompterRef.current = el.scrollHeight - el.scrollTop - el.clientHeight < 44;
              }}
              className="max-h-36 min-h-[72px] space-y-2 overflow-y-auto pr-1 text-xs leading-relaxed"
            >
              {snapshot.lines.length === 0 ? (
                <p className="py-3 text-center text-[11.5px] text-[var(--fg-muted)]">
                  开启通话后，你与 {activePreset.name} 的实时字幕会在此滚动显示；也可随时在通话中发送文字指令。
                </p>
              ) : (
                snapshot.lines.map((line) => (
                  <div key={line.id} className="flex items-start gap-2">
                    <span
                      className="mt-0.5 inline-flex shrink-0 items-center gap-1 rounded-md border px-1.5 py-0.5 text-[10px] font-semibold text-[var(--fg-primary)]"
                      style={
                        line.speaker === "agent"
                          ? {
                              backgroundColor: rgbCss(activePreset.coreRgb, 0.18),
                              borderColor: rgbCss(activePreset.coreRgb, 0.36),
                            }
                          : {
                              borderColor: "var(--border-subtle)",
                              backgroundColor: "var(--bg-card)",
                            }
                      }
                    >
                      {line.speaker === "agent" ? (
                        <>
                          <span
                            className="h-1.5 w-1.5 rounded-full"
                            style={{ backgroundColor: rgbCss(activePreset.coreRgb) }}
                          />
                          <span>{activePreset.name}</span>
                        </>
                      ) : (
                        <span className="text-[var(--fg-secondary)]">你</span>
                      )}
                    </span>
                    <p
                      className={`min-w-0 flex-1 break-words ${
                        line.interim
                          ? "italic text-[var(--fg-muted)]"
                          : "text-[var(--fg-primary)]"
                      }`}
                    >
                      {line.text}
                    </p>
                  </div>
                ))
              )}
              <div ref={transcriptEndRef} />
            </div>
          </div>

          {/* 9 Official Voice Presets Selector */}
          <div className="space-y-1.5">
            <div className="flex items-center justify-between text-[11px] text-[var(--fg-muted)]">
              <span>音色选择（通话中切换保留字幕）</span>
              <span>{voicePool.length} 款官方音色</span>
            </div>
            <div className="flex gap-1.5 overflow-x-auto pb-1 [scrollbar-width:none]">
              {voicePool.map((preset) => {
                const selected = preset.name === activePreset.name;
                return (
                  <button
                    key={preset.name}
                    type="button"
                    onClick={() => onSelectVoice(preset.name)}
                    className={`inline-flex shrink-0 items-center gap-1.5 rounded-xl border px-2.5 py-1.5 text-xs font-medium transition ${
                      selected
                        ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--fg-primary)]"
                        : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:border-[var(--border-strong)] hover:text-[var(--fg-primary)]"
                    }`}
                  >
                    <span
                      className="h-2.5 w-2.5 shrink-0 rounded-full"
                      style={{
                        background: `radial-gradient(circle at 35% 30%, ${rgbCss(preset.glintRgb)}, ${rgbCss(preset.coreRgb)} 65%, ${rgbCss(preset.deepRgb)})`,
                      }}
                    />
                    <span>{preset.name}</span>
                  </button>
                );
              })}
            </div>
          </div>

          {/* Playback Speed + Codec/DSP Transport Toggles */}
          <div className="space-y-2">
            <div className="flex items-center justify-between gap-2">
              <span className="text-[11px] text-[var(--fg-muted)]">播报语速</span>
              <div className="inline-flex items-center gap-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-0.5">
                {PLAYBACK_SPEEDS.map((spd) => {
                  const active = Math.abs(snapshot.playbackSpeed - spd) < 0.04;
                  return (
                    <button
                      key={spd}
                      type="button"
                      onClick={() => onSelectSpeed(spd)}
                      className={`rounded-lg px-2 py-1 font-mono-tabular text-[11px] font-medium transition ${
                        active
                          ? "bg-[var(--accent-soft)] text-[var(--accent)]"
                          : "text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
                      }`}
                    >
                      {spd === 1 ? "1.0" : spd}×
                    </button>
                  );
                })}
              </div>
            </div>

            <div className="grid grid-cols-2 gap-2">
              <button
                type="button"
                disabled={!canUseOpus}
                onClick={() => onToggleLowBandwidthOpus(!snapshot.lowBandwidthOpus)}
                title={
                  opusUnavailableReason ??
                  "使用浏览器 WebCodecs 原生 Opus 24kbps 双向压缩（约节省 90% 带宽，切换时保留字幕）"
                }
                className={`inline-flex items-center justify-center gap-1.5 rounded-xl border px-2.5 py-1.5 text-[11.5px] font-medium transition disabled:cursor-not-allowed disabled:opacity-45 ${
                  canUseOpus && snapshot.lowBandwidthOpus
                    ? "border-[var(--success)]/40 bg-[var(--success-soft)] text-[var(--success)]"
                    : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                }`}
              >
                <Zap className="h-3.5 w-3.5 shrink-0" />
                <span className="truncate">
                  {!canUseOpus
                    ? "Opus 不可用"
                    : snapshot.lowBandwidthOpus
                      ? "Opus 24k 低带宽"
                      : "Opus 低带宽 · 关"}
                </span>
              </button>

              <button
                type="button"
                onClick={() => onToggleDsp(!snapshot.dspEnabled)}
                title="启用 Rust Stage 4 音频内核：80Hz 高通去直流 + 自适应 AGC + 限幅器 + VAD"
                className={`inline-flex items-center justify-center gap-1.5 rounded-xl border px-2.5 py-1.5 text-[11.5px] font-medium transition ${
                  snapshot.dspEnabled
                    ? "border-[var(--success)]/40 bg-[var(--success-soft)] text-[var(--success)]"
                    : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                }`}
              >
                <AudioWaveform className="h-3.5 w-3.5 shrink-0" />
                <span className="truncate">Rust DSP {snapshot.dspEnabled ? "已开" : "关闭"}</span>
              </button>
            </div>
          </div>

          {/* Optional Quick Text-into-Call Bar */}
          {showTextInput && (() => {
            const canSendText =
              snapshot.isLive && snapshot.phase !== "connecting" && snapshot.phase !== "retrying";
            return (
              <form
                className="flex items-center gap-2"
                onSubmit={(ev) => {
                  ev.preventDefault();
                  if (canSendText) handleSubmitText();
                }}
              >
                <input
                  type="text"
                  value={textDraft}
                  onChange={(ev) => setTextDraft(ev.target.value)}
                  disabled={!canSendText}
                  placeholder={
                    canSendText
                      ? "向通话中的 AI 发送文字指令…"
                      : snapshot.isLive
                        ? "语音通道连接中，请稍候…"
                        : "接通语音后可在此发送文字指令"
                  }
                  className="min-w-0 flex-1 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] placeholder:text-[var(--fg-muted)] focus:border-[var(--accent-border)] focus:outline-none disabled:opacity-50"
                />
                <button
                  type="submit"
                  disabled={!canSendText || !textDraft.trim()}
                  className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-xl bg-[var(--accent)] text-white transition hover:bg-[var(--accent-hover)] disabled:opacity-40"
                  aria-label="发送文字指令"
                >
                  <Send className="h-4 w-4" />
                </button>
              </form>
            );
          })()}
        </div>

        {/* Bottom 4-Button Tactile Control Dock */}
        <div className="flex shrink-0 items-center justify-evenly border-t border-[var(--border-subtle)] bg-[var(--bg-card)]/75 px-4 py-3.5 sm:px-5">
          <button
            type="button"
            onClick={onToggleSpeakerMute}
            title={snapshot.speakerMuted ? "取消扬声器静音" : "扬声器静音"}
            className={`flex h-11 w-11 items-center justify-center rounded-2xl border transition ${
              snapshot.speakerMuted
                ? "border-[var(--warning)]/40 bg-[var(--warning-soft)] text-[var(--warning)]"
                : "border-[var(--border-subtle)] bg-[var(--bg-card-alt)] text-[var(--fg-secondary)] hover:border-[var(--border-strong)] hover:text-[var(--fg-primary)]"
            }`}
          >
            {snapshot.speakerMuted ? <VolumeX className="h-4.5 w-4.5" /> : <Volume2 className="h-4.5 w-4.5" />}
          </button>

          <button
            type="button"
            disabled={!snapshot.isLive}
            onClick={onToggleMute}
            title={snapshot.muted ? "取消麦克风静音" : "麦克风静音"}
            className={`flex h-11 w-11 items-center justify-center rounded-2xl border transition disabled:opacity-40 ${
              snapshot.isLive && snapshot.muted
                ? "border-[var(--danger)]/45 bg-[var(--danger-soft)] text-[var(--danger)]"
                : "border-[var(--border-subtle)] bg-[var(--bg-card-alt)] text-[var(--fg-secondary)] hover:border-[var(--border-strong)] hover:text-[var(--fg-primary)]"
            }`}
          >
            {snapshot.muted ? <MicOff className="h-4.5 w-4.5" /> : <Mic className="h-4.5 w-4.5" />}
          </button>

          {snapshot.isLive ? (
            <button
              type="button"
              onClick={onHangup}
              title="挂断语音通话"
              aria-label="挂断语音通话"
              className="flex h-14 w-14 items-center justify-center rounded-full bg-rose-500 text-white shadow-lg shadow-rose-500/30 transition hover:bg-rose-400 active:scale-95"
            >
              <PhoneOff className="h-5.5 w-5.5" />
            </button>
          ) : (
            <button
              type="button"
              onClick={onStartCall}
              title="开始实时语音通话"
              aria-label="开始实时语音通话"
              className="flex h-14 w-14 items-center justify-center rounded-full bg-emerald-500 text-white shadow-lg shadow-emerald-500/30 transition hover:bg-emerald-400 active:scale-95"
            >
              <Phone className="h-5.5 w-5.5" />
            </button>
          )}

          <button
            type="button"
            onClick={() => setShowTextInput((v) => !v)}
            title={showTextInput ? "收起文字指令输入" : "在通话中发送文字指令"}
            className={`flex h-11 w-11 items-center justify-center rounded-2xl border transition ${
              showTextInput
                ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                : "border-[var(--border-subtle)] bg-[var(--bg-card-alt)] text-[var(--fg-secondary)] hover:border-[var(--border-strong)] hover:text-[var(--fg-primary)]"
            }`}
          >
            <Keyboard className="h-4.5 w-4.5" />
          </button>
        </div>
      </div>
    </div>
  );
}

export interface HubVoiceCallMiniPillProps {
  snapshot: WebVoiceCallSnapshot;
  voices: readonly HubVoicePreset[];
  onExpand: () => void;
  onToggleMute: () => void;
  onHangup: () => void;
}

export function HubVoiceCallMiniPill({
  snapshot,
  voices,
  onExpand,
  onToggleMute,
  onHangup,
}: HubVoiceCallMiniPillProps) {
  if (!snapshot.isLive) return null;
  const preset = resolvePreset(voices, snapshot.voiceName);
  const energy = Math.max(snapshot.micLevel, snapshot.agentLevel);
  const latestLine = snapshot.lines[snapshot.lines.length - 1];
  const subtitle = latestLine?.text || phaseLabel(snapshot, snapshot.webOpusSupported);

  return (
    <div className="luminous-glass animate-bloom fixed right-3 bottom-32 z-40 flex max-w-[calc(100vw-1.5rem)] items-center gap-2 rounded-full border border-[var(--accent-border)] py-1.5 pr-2 pl-2.5 shadow-2xl md:right-5 md:bottom-5">
      <button
        type="button"
        onClick={onExpand}
        className="flex min-w-0 items-center gap-2 text-left"
        title="展开语音通话控制面板"
      >
        <span
          className="h-7 w-7 shrink-0 rounded-full transition-transform duration-100"
          style={{
            transform: `scale(${(1 + energy * 0.14).toFixed(3)})`,
            background: `radial-gradient(circle at 35% 30%, ${rgbCss(preset.glintRgb)}, ${rgbCss(preset.coreRgb)} 55%, ${rgbCss(preset.deepRgb)})`,
            boxShadow: `0 0 14px ${rgbCss(preset.coreRgb, 0.45 + energy * 0.35)}`,
          }}
        />
        <div className="min-w-0">
          <div className="flex items-center gap-1.5 text-xs font-semibold text-[var(--fg-primary)]">
            <span className="shrink-0">{preset.name}</span>
            <span className="shrink-0 font-mono-tabular text-[10.5px] font-medium text-[var(--success)]">
              {formatWebVoiceDuration(snapshot.elapsedSeconds)}
            </span>
            <VoiceBitratePill
              uplinkKbps={snapshot.uplinkKbps}
              downlinkKbps={snapshot.downlinkKbps}
              compact
            />
          </div>
          <div className="max-w-[180px] truncate text-[10.5px] text-[var(--fg-muted)] sm:max-w-[230px]">
            {subtitle}
          </div>
        </div>
      </button>

      <button
        type="button"
        onClick={onToggleMute}
        title={snapshot.muted ? "取消静音" : "静音"}
        className={`flex h-8 w-8 shrink-0 items-center justify-center rounded-full border transition ${
          snapshot.muted
            ? "border-[var(--danger)]/45 bg-[var(--danger-soft)] text-[var(--danger)]"
            : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
        }`}
      >
        {snapshot.muted ? <MicOff className="h-3.5 w-3.5" /> : <Mic className="h-3.5 w-3.5" />}
      </button>

      <button
        type="button"
        onClick={onHangup}
        title="挂断通话"
        aria-label="挂断通话"
        className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-rose-500 text-white transition hover:bg-rose-400"
      >
        <PhoneOff className="h-3.5 w-3.5" />
      </button>
    </div>
  );
}
