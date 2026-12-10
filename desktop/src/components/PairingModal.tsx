import React, { useEffect, useState } from "react";
import { Check, Link2, Plus, Server, Trash2, Wifi, X } from "lucide-react";
import type { HostProfile } from "../types";
import { exchangePairingCode, probeHostHealth } from "../lib/api";
import { normalizeBaseUrl, parsePairingLink } from "../lib/pairing";

interface PairingModalProps {
  open: boolean;
  canClose: boolean;
  hosts: readonly HostProfile[];
  activeHostId: string | null;
  initialDeepLink?: string | null;
  onClose: () => void;
  onSaveHost: (host: HostProfile) => void;
  onSelectHost: (id: string) => void;
  onDeleteHost: (id: string) => void;
}

export const PairingModal: React.FC<PairingModalProps> = ({
  open,
  canClose,
  hosts,
  activeHostId,
  initialDeepLink,
  onClose,
  onSaveHost,
  onSelectHost,
  onDeleteHost,
}) => {
  const [mode, setMode] = useState<"pair" | "token">("pair");
  const [pairLinkInput, setPairLinkInput] = useState("");
  const [baseUrl, setBaseUrl] = useState("http://100.120.121.32:3888");
  const [code, setCode] = useState("");
  const [manualToken, setManualToken] = useState("");
  const [label, setLabel] = useState("Windows Desktop");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [probeMsg, setProbeMsg] = useState<string | null>(null);

  useEffect(() => {
    if (!initialDeepLink) return;
    const parsed = parsePairingLink(initialDeepLink);
    if (parsed) {
      setMode("pair");
      setPairLinkInput(initialDeepLink);
      setBaseUrl(parsed.url);
      setCode(parsed.code);
      setError(null);
    }
  }, [initialDeepLink]);

  if (!open) return null;

  const handleLinkPaste = (val: string) => {
    setPairLinkInput(val);
    const parsed = parsePairingLink(val);
    if (parsed) {
      setBaseUrl(parsed.url);
      setCode(parsed.code);
      setError(null);
    }
  };

  const handleProbe = async () => {
    setProbeMsg(null);
    setError(null);
    const clean = normalizeBaseUrl(baseUrl);
    if (!clean) {
      setError("请先填写宿主机地址");
      return;
    }
    setBusy(true);
    try {
      const res = await probeHostHealth(clean, mode === "token" ? manualToken.trim() : undefined);
      setProbeMsg(`可达 · ${res.latencyMs}ms${res.hostname ? ` · ${res.hostname}` : ""}`);
    } catch (err) {
      setError(err instanceof Error ? err.message : "连接探测失败");
    } finally {
      setBusy(false);
    }
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setError(null);
    setProbeMsg(null);
    const cleanUrl = normalizeBaseUrl(baseUrl);
    if (!cleanUrl) {
      setError("请输入宿主机 URL，例如 http://100.x.x.x:3888");
      return;
    }

    setBusy(true);
    try {
      if (mode === "pair") {
        if (!code.trim()) {
          setError("请输入配对码，或在上方粘贴 keycode://pair 深链");
          setBusy(false);
          return;
        }
        const exchanged = await exchangePairingCode(cleanUrl, code.trim(), label.trim() || "Windows Desktop");
        const host: HostProfile = {
          id: exchanged.environmentId || `host-${Date.now()}`,
          name: exchanged.hostname || new URL(cleanUrl).host,
          baseUrl: cleanUrl,
          accessToken: exchanged.accessToken,
          hostname: exchanged.hostname,
          environmentId: exchanged.environmentId,
          updatedAt: new Date().toISOString(),
        };
        onSaveHost(host);
        setCode("");
        setPairLinkInput("");
        onClose();
      } else {
        if (!manualToken.trim()) {
          setError("请输入 Access Token");
          setBusy(false);
          return;
        }
        const health = await probeHostHealth(cleanUrl, manualToken.trim());
        const host: HostProfile = {
          id: health.environmentId || `host-${Date.now()}`,
          name: health.hostname || label.trim() || new URL(cleanUrl).host,
          baseUrl: cleanUrl,
          accessToken: manualToken.trim(),
          hostname: health.hostname,
          environmentId: health.environmentId,
          updatedAt: new Date().toISOString(),
        };
        onSaveHost(host);
        setManualToken("");
        onClose();
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : "配对失败");
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="modal-backdrop" onClick={() => canClose && onClose()}>
      <div className="modal-card" onClick={(e) => e.stopPropagation()}>
        <div className="modal-head">
          <h3 style={{ display: "flex", alignItems: "center", gap: 8 }}>
            <Server size={17} /> 宿主机连接与配对
          </h3>
          {canClose && (
            <button className="icon-btn" onClick={onClose} aria-label="关闭">
              <X size={16} />
            </button>
          )}
        </div>

        {hosts.length > 0 && (
          <div style={{ display: "flex", flexDirection: "column", gap: 6 }}>
            <div style={{ fontSize: 12, fontWeight: 600, color: "var(--text-muted)" }}>已保存宿主机</div>
            {hosts.map((h) => {
              const selected = h.id === activeHostId;
              return (
                <div
                  key={h.id}
                  style={{
                    display: "flex",
                    alignItems: "center",
                    justifyContent: "space-between",
                    gap: 10,
                    padding: "8px 10px",
                    borderRadius: 9,
                    border: `1px solid ${selected ? "var(--accent)" : "var(--border)"}`,
                    background: selected ? "var(--accent-bg)" : "var(--bg-card)",
                  }}
                >
                  <div
                    style={{ flex: 1, minWidth: 0, cursor: "pointer" }}
                    onClick={() => {
                      onSelectHost(h.id);
                      onClose();
                    }}
                  >
                    <div style={{ fontWeight: 600, fontSize: 13 }}>{h.name}</div>
                    <div className="mono" style={{ fontSize: 11.5, color: "var(--text-muted)" }}>
                      {h.baseUrl}
                    </div>
                  </div>
                  <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
                    {selected ? (
                      <span style={{ fontSize: 11.5, color: "var(--accent)", display: "inline-flex", alignItems: "center", gap: 4 }}>
                        <Check size={14} /> 当前
                      </span>
                    ) : (
                      <button
                        className="btn btn-sm"
                        onClick={() => {
                          onSelectHost(h.id);
                          onClose();
                        }}
                      >
                        切换
                      </button>
                    )}
                    <button
                      className="icon-btn"
                      title="删除宿主机"
                      onClick={() => onDeleteHost(h.id)}
                    >
                      <Trash2 size={14} />
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        )}

        <div style={{ display: "flex", gap: 6 }}>
          <button
            type="button"
            className={`btn btn-sm ${mode === "pair" ? "btn-primary" : ""}`}
            onClick={() => setMode("pair")}
          >
            <Link2 size={13} /> 配对码 / 深链接入
          </button>
          <button
            type="button"
            className={`btn btn-sm ${mode === "token" ? "btn-primary" : ""}`}
            onClick={() => setMode("token")}
          >
            <Plus size={13} /> 直接填 Access Token
          </button>
        </div>

        <form onSubmit={handleSubmit} style={{ display: "flex", flexDirection: "column", gap: 10 }}>
          {mode === "pair" && (
            <div className="field">
              <label>一键粘贴配对深链（在宿主机运行 npx tsx src/index.ts pair 生成）</label>
              <input
                value={pairLinkInput}
                onChange={(e) => handleLinkPaste(e.target.value)}
                placeholder="keycode://pair?url=http%3A%2F%2F100.x.x.x%3A3888&code=XXXX-YYYY"
              />
            </div>
          )}

          <div className="field">
            <label>宿主机地址（Tailscale / LAN / HTTPS）</label>
            <div style={{ display: "flex", gap: 6 }}>
              <input
                value={baseUrl}
                onChange={(e) => setBaseUrl(e.target.value)}
                placeholder="http://100.120.121.32:3888"
              />
              <button type="button" className="btn" onClick={handleProbe} disabled={busy}>
                <Wifi size={14} /> 测活
              </button>
            </div>
          </div>

          {mode === "pair" ? (
            <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: 10 }}>
              <div className="field">
                <label>配对码</label>
                <input
                  value={code}
                  onChange={(e) => setCode(e.target.value)}
                  placeholder="例如 4_0E-HXLKPAC"
                />
              </div>
              <div className="field">
                <label>本机备注名</label>
                <input
                  value={label}
                  onChange={(e) => setLabel(e.target.value)}
                  placeholder="Windows Desktop"
                />
              </div>
            </div>
          ) : (
            <div className="field">
              <label>Bearer Access Token</label>
              <input
                type="password"
                value={manualToken}
                onChange={(e) => setManualToken(e.target.value)}
                placeholder="粘贴已有设备访问令牌"
              />
            </div>
          )}

          {probeMsg && (
            <div style={{ fontSize: 12, color: "var(--success)" }}>{probeMsg}</div>
          )}
          {error && (
            <div style={{ fontSize: 12, color: "var(--danger)" }}>{error}</div>
          )}

          <div style={{ display: "flex", justifyContent: "flex-end", gap: 8, marginTop: 4 }}>
            {canClose && (
              <button type="button" className="btn" onClick={onClose}>
                取消
              </button>
            )}
            <button type="submit" className="btn btn-primary" disabled={busy}>
              {busy ? "连接中…" : mode === "pair" ? "完成配对并连接" : "验证并连接"}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
};
