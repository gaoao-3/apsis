import { useEffect, useRef, useState, type FormEvent } from "react";
import {
  ArrowRight,
  Check,
  CheckCircle2,
  Copy,
  KeyRound,
  Link2,
  Loader2,
  Server,
  ShieldCheck,
  Sparkles,
  Terminal,
  X,
} from "lucide-react";
import { ApsisApiClient } from "../lib/api";
import { copyTextToClipboard, parsePairingInput } from "../lib/format";
import type { DeviceJoinRequest, SavedSessionCreds } from "../types/api";

interface PairingGateProps {
  initialBaseUrl?: string;
  mode?: "initial" | "add";
  onCancel?: () => void;
  onConnected: (creds: SavedSessionCreds) => void;
}

export function PairingGate({
  initialBaseUrl,
  mode = "initial",
  onCancel,
  onConnected,
}: PairingGateProps) {
  const isAddMode = mode === "add";
  const defaultOrigin = initialBaseUrl !== undefined ? initialBaseUrl : isAddMode ? "" : window.location.origin;
  const [baseUrl, setBaseUrl] = useState(defaultOrigin);
  const [showCustomUrl, setShowCustomUrl] = useState(isAddMode);
  const [authTab, setAuthTab] = useState<"code" | "approval">("code");
  const [copiedCli, setCopiedCli] = useState(false);
  const [credentialInput, setCredentialInput] = useState("");
  const [deviceLabel, setDeviceLabel] = useState("Apsis Web");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [hostHealth, setHostHealth] = useState<{ ok: boolean; version?: string; env?: string } | null>(null);
  const [pendingJoin, setPendingJoin] = useState<{
    targetUrl: string;
    request: DeviceJoinRequest;
    pollSecret: string;
    environmentId: string;
    hostname: string;
  } | null>(null);
  const [remainingSec, setRemainingSec] = useState<number>(0);

  useEffect(() => {
    if (!pendingJoin) {
      setRemainingSec(0);
      return;
    }
    const updateCountdown = () => {
      const ms = Date.parse(pendingJoin.request.expiresAt) - Date.now();
      setRemainingSec(Math.max(0, Math.ceil(ms / 1000)));
    };
    updateCountdown();
    const tick = window.setInterval(updateCountdown, 1000);
    return () => window.clearInterval(tick);
  }, [pendingJoin]);

  const onConnectedRef = useRef(onConnected);
  onConnectedRef.current = onConnected;

  useEffect(() => {
    if (!pendingJoin) return;
    let cancelled = false;
    let timer: number | null = null;
    const poll = async () => {
      try {
        const res = await ApsisApiClient.pollDeviceJoin(
          pendingJoin.targetUrl,
          pendingJoin.request.id,
          pendingJoin.pollSecret,
        );
        if (cancelled) return;
        if (res.status === "approved" && res.accessToken) {
          setPendingJoin(null);
          onConnectedRef.current({
            baseUrl: pendingJoin.targetUrl,
            token: res.accessToken,
            hostname: res.hostname || pendingJoin.hostname,
            environmentId: res.environmentId || pendingJoin.environmentId,
            deviceLabel: res.label || pendingJoin.request.deviceLabel || "Apsis Web",
          });
          return;
        }
        if (res.status === "denied") {
          setPendingJoin(null);
          setError("入网请求已被受信任设备拒绝");
          return;
        }
        if (res.status === "expired") {
          setPendingJoin(null);
          setError("入网审批已超时过期，请重新发起请求");
          return;
        }
      } catch (err) {
        if (cancelled) return;
        setPendingJoin(null);
        setError(err instanceof Error ? err.message : "轮询审批状态失败");
        return;
      }
      if (!cancelled) {
        timer = window.setTimeout(() => void poll(), 1500);
      }
    };
    timer = window.setTimeout(() => void poll(), 1200);
    return () => {
      cancelled = true;
      if (timer !== null) window.clearTimeout(timer);
    };
  }, [pendingJoin]);

  useEffect(() => {
    const trimmed = baseUrl.trim();
    if (!trimmed) {
      setHostHealth(null);
      return;
    }
    let active = true;
    setHostHealth(null);
    const timer = window.setTimeout(() => {
      ApsisApiClient.checkHealth(trimmed)
        .then((res) => {
          if (active) setHostHealth({ ok: res.ok, version: res.version, env: res.environmentId });
        })
        .catch(() => {
          if (active) setHostHealth({ ok: false });
        });
    }, 180);
    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [baseUrl]);

  function handleCredentialChange(raw: string) {
    setCredentialInput(raw);
    const parsed = parsePairingInput(raw);
    if (parsed?.baseUrl) {
      setBaseUrl(parsed.baseUrl);
    }
  }

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    const parsed = parsePairingInput(credentialInput);
    if (!parsed) {
      setError("请输入 12 位配对码、apsis://pair 链接或已有 kc_ 令牌");
      return;
    }

    const rawUrl = parsed.baseUrl || baseUrl.trim() || (mode === "add" ? "" : window.location.origin);
    const targetUrl = rawUrl.replace(/\/+$/, "");
    if (!targetUrl) {
      setError("请填写目标宿主机 Daemon 地址（或粘贴包含地址的 apsis://pair 深链）");
      return;
    }
    setBusy(true);
    try {
      if (parsed.kind === "token") {
        const health = await ApsisApiClient.checkHealth(targetUrl, parsed.value);
        if (!health.hostname) {
          throw new Error("认证令牌无效，请检查后重试");
        }
        onConnected({
          baseUrl: targetUrl,
          token: parsed.value,
          hostname: health.hostname,
          environmentId: health.environmentId,
          deviceLabel: deviceLabel.trim() || "Apsis Web",
        });
      } else {
        const exchanged = await ApsisApiClient.exchangePairCode(
          targetUrl,
          parsed.value,
          deviceLabel.trim() || "Apsis Web",
        );
        onConnected({
          baseUrl: targetUrl,
          token: exchanged.accessToken,
          hostname: exchanged.hostname,
          environmentId: exchanged.environmentId,
          deviceLabel: exchanged.label,
        });
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "连接失败，请检查配对码与宿主机状态");
    } finally {
      setBusy(false);
    }
  }

  async function handleRequestApproval(e: FormEvent) {
    e.preventDefault();
    setError(null);
    const targetUrl = (baseUrl.trim() || (!isAddMode ? window.location.origin : "")).replace(/\/+$/, "");
    if (!targetUrl) {
      setError("请先填写目标宿主机 Daemon 地址");
      return;
    }
    setBusy(true);
    try {
      const ua = typeof navigator !== "undefined" ? navigator.userAgent : "";
      const platform = /Android/i.test(ua)
        ? "Web (Android)"
        : /iPhone|iPad/i.test(ua)
          ? "Web (iOS)"
          : /Mac/i.test(ua)
            ? "Web (macOS)"
            : /Windows/i.test(ua)
              ? "Web (Windows)"
              : "Web (Linux)";
      const created = await ApsisApiClient.requestDeviceJoin(
        targetUrl,
        deviceLabel.trim() || "Apsis Web",
        platform,
      );
      setPendingJoin({
        targetUrl,
        request: created.request,
        pollSecret: created.pollSecret,
        environmentId: created.environmentId,
        hostname: created.hostname,
      });
    } catch (err) {
      setError(err instanceof Error ? err.message : "发起入网审批请求失败，请检查宿主机是否已升级并在线");
    } finally {
      setBusy(false);
    }
  }

  const card = (
    <div
      className="luminous-glass animate-bloom my-auto w-full max-w-[460px] rounded-3xl p-5 shadow-2xl sm:p-7"
      onClick={(e) => e.stopPropagation()}
    >
      <div className="mb-5 flex items-center justify-between gap-3">
        <div className="flex min-w-0 items-center gap-3.5">
          <div className="flex h-11 w-11 shrink-0 items-center justify-center rounded-2xl border border-[var(--border-strong)] bg-[var(--bg-card-alt)] shadow-inner sm:h-12 sm:w-12">
            <img src="/apsis-icon.svg" alt="Apsis" className="h-6 w-6 sm:h-7 sm:w-7" />
          </div>
          <div className="min-w-0">
            <div className="flex items-center gap-2">
              <h1 className="truncate text-base font-semibold tracking-tight text-[var(--fg-primary)] sm:text-lg">
                {isAddMode ? "添加宿主机" : "Apsis Web"}
              </h1>
              <span className="shrink-0 rounded-full border border-[var(--accent-border)] bg-[var(--accent-soft)] px-2 py-0.5 text-[11px] font-medium text-[var(--accent)]">
                {isAddMode ? "多机聚合" : "Workbench"}
              </span>
            </div>
            <p className="truncate text-xs text-[var(--fg-secondary)]">
              {isAddMode
                ? "连接另一台电脑或服务器，所有宿主机将同时保持在线"
                : "宿主机 AI 编程智能体与实时开发工作台"}
            </p>
          </div>
        </div>
        {isAddMode && onCancel && (
          <button
            type="button"
            title="关闭"
            onClick={onCancel}
            className="shrink-0 rounded-xl p-1.5 text-[var(--fg-muted)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        )}
      </div>

      <div className="mb-4 flex items-center justify-between gap-2 rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)]/70 px-3.5 py-2.5 text-xs">
        <div className="flex min-w-0 items-center gap-2">
          <Server className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
          <span className="truncate font-mono-tabular text-[var(--fg-secondary)]">
            {baseUrl.trim() || "请填写或从深链识别地址"}
          </span>
        </div>
        <div className="flex shrink-0 items-center gap-2">
          {!baseUrl.trim() ? (
            <span className="text-[var(--fg-muted)]">待输入</span>
          ) : hostHealth?.ok ? (
            <span className="inline-flex items-center gap-1 text-[var(--success)]">
              <CheckCircle2 className="h-3.5 w-3.5" />
              在线
            </span>
          ) : hostHealth === null ? (
            <span className="inline-flex items-center gap-1 text-[var(--fg-muted)]">
              <Loader2 className="h-3 w-3 animate-spin" />
              探测中
            </span>
          ) : (
            <span className="text-[var(--danger)]">未连通</span>
          )}
          <button
            type="button"
            onClick={() => setShowCustomUrl((v) => !v)}
            className="rounded-lg px-2 py-0.5 text-[11px] text-[var(--fg-muted)] transition hover:bg-[var(--bg-card)] hover:text-[var(--fg-primary)]"
          >
            {showCustomUrl ? "收起" : "修改地址"}
          </button>
        </div>
      </div>

      {/* Mode Switcher: Pair Code vs Passwordless Trusted-Device Approval */}
      <div className="mb-4 grid grid-cols-2 gap-1 rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)]/80 p-1 text-xs">
        <button
          type="button"
          onClick={() => {
            setAuthTab("code");
            setPendingJoin(null);
            setError(null);
          }}
          className={`flex items-center justify-center gap-1.5 rounded-xl py-2 font-medium transition ${
            authTab === "code"
              ? "bg-[var(--bg-card)] text-[var(--fg-primary)] shadow-xs ring-1 ring-[var(--border-strong)]"
              : "text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
          }`}
        >
          <KeyRound className="h-3.5 w-3.5" />
          配对码 / 深链
        </button>
        <button
          type="button"
          onClick={() => {
            setAuthTab("approval");
            setError(null);
            if (!baseUrl.trim()) setShowCustomUrl(true);
          }}
          className={`flex items-center justify-center gap-1.5 rounded-xl py-2 font-medium transition ${
            authTab === "approval"
              ? "bg-[var(--bg-card)] text-[var(--accent)] shadow-xs ring-1 ring-[var(--accent-border)]"
              : "text-[var(--fg-muted)] hover:text-[var(--fg-primary)]"
          }`}
        >
          <ShieldCheck className="h-3.5 w-3.5" />
          免密审批入网
        </button>
      </div>

      {authTab === "approval" ? (
        pendingJoin ? (
          <div className="space-y-4">
            <div className="rounded-2xl border border-[var(--accent-border)] bg-[var(--accent-soft)]/50 p-4 text-center">
              <div className="flex items-center justify-center gap-1.5 text-xs font-medium text-[var(--accent)]">
                <ShieldCheck className="h-4 w-4" />
                <span>等待受信任设备审批 · {pendingJoin.hostname}</span>
              </div>
              <div className="mt-3 select-all font-mono-tabular text-3xl font-bold tracking-[0.22em] text-[var(--fg-primary)]">
                {pendingJoin.request.verificationCode}
              </div>
              <p className="mt-2 text-xs leading-relaxed text-[var(--fg-secondary)]">
                请在已连接此宿主机的手机或网页端核对上方 6 位验证码，点击「批准入网」后本页面将自动进入工作台。
              </p>
              <div className="mt-3 inline-flex items-center gap-2 rounded-full border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-1 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                <Loader2 className="h-3 w-3 animate-spin text-[var(--accent)]" />
                <span>
                  剩余 {Math.floor(remainingSec / 60)}:
                  {String(remainingSec % 60).padStart(2, "0")}
                </span>
              </div>
            </div>

            <button
              type="button"
              onClick={() => setPendingJoin(null)}
              className="w-full rounded-xl border border-[var(--border-subtle)] py-2.5 text-xs font-medium text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
            >
              取消等待并返回修改
            </button>
          </div>
        ) : (
          <form onSubmit={handleRequestApproval} className="space-y-4">
            {(showCustomUrl || !baseUrl.trim()) && (
              <label className="block space-y-1.5">
                <span className="flex items-center gap-1.5 text-xs font-medium text-[var(--fg-secondary)]">
                  <Link2 className="h-3.5 w-3.5" />
                  宿主机 Daemon 地址
                </span>
                <input
                  type="url"
                  value={baseUrl}
                  onChange={(e) => setBaseUrl(e.target.value)}
                  placeholder="http://192.168.1.20:3888 或 Tailscale 地址"
                  className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3.5 py-2.5 text-sm font-mono-tabular text-[var(--fg-primary)] outline-none transition focus:border-[var(--accent)]"
                />
              </label>
            )}

            <label className="block space-y-1.5">
              <span className="text-xs font-medium text-[var(--fg-secondary)]">本机设备名称</span>
              <input
                type="text"
                value={deviceLabel}
                onChange={(e) => setDeviceLabel(e.target.value)}
                placeholder="例如：MacBook Chrome / iPad Safari"
                className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3.5 py-2 text-sm text-[var(--fg-primary)] outline-none transition focus:border-[var(--accent)]"
              />
            </label>

            <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)]/60 px-3.5 py-2.5 text-xs leading-relaxed text-[var(--fg-secondary)]">
              无需复制配对码或登录宿主机终端。发起后系统会生成 6 位核验码，并实时推送至已配对的手机或浏览器一键放行。
            </div>

            {error && (
              <div className="rounded-xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-3.5 py-2.5 text-xs text-[var(--danger)]">
                {error}
              </div>
            )}

            <div className={isAddMode && onCancel ? "flex items-center gap-2" : ""}>
              {isAddMode && onCancel && (
                <button
                  type="button"
                  onClick={onCancel}
                  className="rounded-xl border border-[var(--border-subtle)] px-4 py-2.5 text-xs font-medium text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
                >
                  取消
                </button>
              )}
              <button
                type="submit"
                disabled={busy || (!baseUrl.trim() && isAddMode)}
                className="flex flex-1 items-center justify-center gap-2 rounded-xl bg-[var(--accent)] px-4 py-2.5 text-sm font-medium text-white shadow-sm transition hover:bg-[var(--accent-hover)] disabled:cursor-not-allowed disabled:opacity-50"
              >
                {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : <ShieldCheck className="h-4 w-4" />}
                <span>{busy ? "正在向宿主机发送请求…" : "发起免密入网审批"}</span>
                {!busy && <ArrowRight className="h-4 w-4" />}
              </button>
            </div>
          </form>
        )
      ) : (
        <form onSubmit={handleSubmit} className="space-y-4">
          {showCustomUrl && (
            <label className="block space-y-1.5">
              <span className="flex items-center gap-1.5 text-xs font-medium text-[var(--fg-secondary)]">
                <Link2 className="h-3.5 w-3.5" />
                宿主机 Daemon 地址
              </span>
              <input
                type="url"
                value={baseUrl}
                onChange={(e) => setBaseUrl(e.target.value)}
                placeholder="http://192.168.1.20:3888 或 Tailscale 地址"
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3.5 py-2.5 text-sm font-mono-tabular text-[var(--fg-primary)] outline-none transition focus:border-[var(--accent)]"
              />
            </label>
          )}

          <label className="block space-y-1.5">
            <span className="flex items-center gap-1.5 text-xs font-medium text-[var(--fg-secondary)]">
              <KeyRound className="h-3.5 w-3.5" />
              配对码 / 配对深链 / 访问令牌
            </span>
            <input
              type="text"
              autoFocus={!isAddMode}
              value={credentialInput}
              onChange={(e) => handleCredentialChange(e.target.value)}
              placeholder="粘贴 12 位配对码、apsis://pair?... 或 kc_..."
              className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3.5 py-2.5 text-sm font-mono-tabular text-[var(--fg-primary)] placeholder:font-sans placeholder:text-[var(--fg-muted)] outline-none transition focus:border-[var(--accent)]"
            />
          </label>

          <label className="block space-y-1.5">
            <span className="text-xs font-medium text-[var(--fg-secondary)]">设备标签</span>
            <input
              type="text"
              value={deviceLabel}
              onChange={(e) => setDeviceLabel(e.target.value)}
              placeholder="Apsis Web"
              className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3.5 py-2 text-sm text-[var(--fg-primary)] outline-none transition focus:border-[var(--accent)]"
            />
          </label>

          {error && (
            <div className="rounded-xl border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-3.5 py-2.5 text-xs text-[var(--danger)]">
              {error}
            </div>
          )}

          <div className={isAddMode && onCancel ? "flex items-center gap-2" : ""}>
            {isAddMode && onCancel && (
              <button
                type="button"
                onClick={onCancel}
                className="rounded-xl border border-[var(--border-subtle)] px-4 py-2.5 text-xs font-medium text-[var(--fg-secondary)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
              >
                取消
              </button>
            )}
            <button
              type="submit"
              disabled={busy || !credentialInput.trim()}
              className="flex flex-1 items-center justify-center gap-2 rounded-xl bg-[var(--accent)] px-4 py-2.5 text-sm font-medium text-white shadow-sm transition hover:bg-[var(--accent-hover)] disabled:cursor-not-allowed disabled:opacity-50"
            >
              {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : <Sparkles className="h-4 w-4" />}
              <span>
                {busy
                  ? "正在连接宿主机…"
                  : isAddMode
                    ? "连接并加入工作台"
                    : "连接并进入工作台"}
              </span>
              {!busy && <ArrowRight className="h-4 w-4" />}
            </button>
          </div>
        </form>
      )}

      {authTab === "code" && (
        <div className="mt-4 rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-code)]/80 p-3.5 text-xs text-[var(--fg-secondary)]">
          <div className="mb-1.5 flex items-center gap-1.5 font-medium text-[var(--fg-primary)]">
            <Terminal className="h-3.5 w-3.5 text-[var(--accent)]" />
            如何获取目标宿主机配对码？
          </div>
          <p className="leading-relaxed text-[var(--fg-muted)]">
            在目标机器终端运行下方命令，或在已连接设备的「生成配对码」中直接复制{" "}
            <span className="font-mono-tabular text-[var(--fg-primary)]">apsis://pair</span> 深链：
          </p>
          <div className="mt-2 flex items-center gap-2 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-2.5 py-1.5">
            <code className="min-w-0 flex-1 select-all break-all font-mono-tabular text-[11.5px] text-[var(--fg-primary)]">
              cd daemon &amp;&amp; node src/index.ts pair --label &quot;Apsis Web&quot;
            </code>
            <button
              type="button"
              onClick={() => {
                void copyTextToClipboard('cd daemon && node src/index.ts pair --label "Apsis Web"').then((ok) => {
                  if (!ok) return;
                  setCopiedCli(true);
                  window.setTimeout(() => setCopiedCli(false), 1400);
                });
              }}
              title="复制配对命令"
              className="inline-flex shrink-0 items-center gap-1 rounded-md border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-1 text-[11px] text-[var(--fg-secondary)] transition hover:border-[var(--accent-border)] hover:text-[var(--fg-primary)]"
            >
              {copiedCli ? <Check className="h-3 w-3 text-[var(--success)]" /> : <Copy className="h-3 w-3" />}
              <span>{copiedCli ? "已复制" : "复制"}</span>
            </button>
          </div>
        </div>
      )}
    </div>
  );

  if (isAddMode) {
    return (
      <div
        role="dialog"
        aria-modal="true"
        aria-label="添加新宿主机"
        className="fixed inset-0 z-50 flex items-center justify-center overflow-y-auto bg-black/55 p-4 backdrop-blur-xs"
        onClick={onCancel}
      >
        {card}
      </div>
    );
  }

  return (
    <div className="atelier-canvas safe-top safe-bottom flex h-dvh w-full items-center justify-center overflow-y-auto px-4 pt-[max(1.5rem,env(safe-area-inset-top))] pb-[max(1.5rem,env(safe-area-inset-bottom))] sm:p-6">
      {card}
    </div>
  );
}
