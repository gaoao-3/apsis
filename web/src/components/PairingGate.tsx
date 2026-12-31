import { useEffect, useState, type FormEvent } from "react";
import { ArrowRight, CheckCircle2, KeyRound, Link2, Loader2, Server, Sparkles, Terminal } from "lucide-react";
import { ApsisApiClient } from "../lib/api";
import { parsePairingInput } from "../lib/format";
import type { SavedSessionCreds } from "../types/api";

interface PairingGateProps {
  initialBaseUrl?: string;
  onConnected: (creds: SavedSessionCreds) => void;
}

export function PairingGate({ initialBaseUrl, onConnected }: PairingGateProps) {
  const defaultOrigin = initialBaseUrl || window.location.origin;
  const [baseUrl, setBaseUrl] = useState(defaultOrigin);
  const [showCustomUrl, setShowCustomUrl] = useState(false);
  const [credentialInput, setCredentialInput] = useState("");
  const [deviceLabel, setDeviceLabel] = useState("Apsis Web");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [hostHealth, setHostHealth] = useState<{ ok: boolean; version?: string; env?: string } | null>(null);

  useEffect(() => {
    let active = true;
    setHostHealth(null);
    const timer = window.setTimeout(() => {
      ApsisApiClient.checkHealth(baseUrl)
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

  async function handleSubmit(e: FormEvent) {
    e.preventDefault();
    setError(null);
    const parsed = parsePairingInput(credentialInput);
    if (!parsed) {
      setError("请输入 12 位配对码、apsis://pair 链接或已有 kc_ 令牌");
      return;
    }

    const targetUrl = (parsed.baseUrl || baseUrl || window.location.origin).replace(/\/+$/, "");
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

  return (
    <div className="atelier-canvas safe-top safe-bottom flex h-dvh w-full items-center justify-center overflow-y-auto px-4 py-6 sm:p-6">
      <div className="luminous-glass animate-bloom my-auto w-full max-w-[460px] rounded-3xl p-5 shadow-2xl sm:p-7">
        <div className="mb-6 flex items-center gap-3.5">
          <div className="flex h-12 w-12 items-center justify-center rounded-2xl border border-[var(--border-strong)] bg-[var(--bg-card-alt)] shadow-inner">
            <img src="/apsis-icon.svg" alt="Apsis" className="h-7 w-7" />
          </div>
          <div>
            <div className="flex items-center gap-2">
              <h1 className="text-lg font-semibold tracking-tight text-[var(--fg-primary)]">Apsis Web</h1>
              <span className="rounded-full border border-[var(--accent-border)] bg-[var(--accent-soft)] px-2 py-0.5 text-[11px] font-medium text-[var(--accent)]">
                Workbench
              </span>
            </div>
            <p className="text-xs text-[var(--fg-secondary)]">宿主机 AI 编程智能体与实时开发工作台</p>
          </div>
        </div>

        <div className="mb-5 flex items-center justify-between rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-card-alt)]/70 px-3.5 py-2.5 text-xs">
          <div className="flex min-w-0 items-center gap-2">
            <Server className="h-3.5 w-3.5 shrink-0 text-[var(--fg-muted)]" />
            <span className="truncate font-mono-tabular text-[var(--fg-secondary)]">{baseUrl}</span>
          </div>
          <div className="flex shrink-0 items-center gap-2">
            {hostHealth?.ok ? (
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

        <form onSubmit={handleSubmit} className="space-y-4">
          {showCustomUrl && (
            <label className="block space-y-1.5">
              <span className="flex items-center gap-1.5 text-xs font-medium text-[var(--fg-secondary)]">
                <Link2 className="h-3.5 w-3.5" />
                Daemon 地址
              </span>
              <input
                type="url"
                value={baseUrl}
                onChange={(e) => setBaseUrl(e.target.value)}
                placeholder="http://127.0.0.1:3888"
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
              autoFocus
              value={credentialInput}
              onChange={(e) => setCredentialInput(e.target.value)}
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

          <button
            type="submit"
            disabled={busy || !credentialInput.trim()}
            className="flex w-full items-center justify-center gap-2 rounded-xl bg-[var(--accent)] px-4 py-2.5 text-sm font-medium text-white shadow-sm transition hover:bg-[var(--accent-hover)] disabled:cursor-not-allowed disabled:opacity-50"
          >
            {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : <Sparkles className="h-4 w-4" />}
            <span>{busy ? "正在连接宿主机…" : "连接并进入工作台"}</span>
            {!busy && <ArrowRight className="h-4 w-4" />}
          </button>
        </form>

        <div className="mt-5 rounded-2xl border border-[var(--border-subtle)] bg-[var(--bg-code)]/80 p-3.5 text-xs text-[var(--fg-secondary)]">
          <div className="mb-1.5 flex items-center gap-1.5 font-medium text-[var(--fg-primary)]">
            <Terminal className="h-3.5 w-3.5 text-[var(--accent)]" />
            如何获取一次性配对码？
          </div>
          <p className="leading-relaxed text-[var(--fg-muted)]">
            在宿主机终端运行下方命令，或从 Android 端「设置 → 宿主机 → 生成配对码」直接复制：
          </p>
          <code className="mt-2 block select-all rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-canvas)] px-2.5 py-1.5 font-mono-tabular text-[11.5px] text-[var(--fg-primary)]">
            cd daemon &amp;&amp; node src/index.ts pair --label &quot;Apsis Web&quot;
          </code>
        </div>
      </div>
    </div>
  );
}
