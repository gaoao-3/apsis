import React, { useEffect, useState } from "react";
import { Palette, X } from "lucide-react";
import type { DesktopSettings, ThemeMode, ThemePaletteId } from "../types";

interface SettingsModalProps {
  open: boolean;
  settings: DesktopSettings;
  onChange: (next: DesktopSettings) => void;
  onClose: () => void;
}

const PALETTES: { id: ThemePaletteId; name: string; desc: string }[] = [
  { id: "apsis", name: "Apsis 默认", desc: "冷静深空蓝 / 晴空浅灰" },
  { id: "washi", name: "和纸苔庭", desc: "清雅和纸 / 苔庭夜雨琥珀" },
  { id: "orbit", name: "星穹星轨", desc: "星穹浅紫 / 深空天文台金" },
];

export const SettingsModal: React.FC<SettingsModalProps> = ({ open, settings, onChange, onClose }) => {
  const [appInfo, setAppInfo] = useState<{ version: string; platform: string; arch: string; electron: string } | null>(
    null,
  );

  useEffect(() => {
    if (!open || !window.apsisDesktop) return;
    void window.apsisDesktop.getAppInfo().then(setAppInfo).catch(() => {});
  }, [open]);

  if (!open) return null;

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal-card" onClick={(e) => e.stopPropagation()}>
        <div className="modal-head">
          <h3 style={{ display: "flex", alignItems: "center", gap: 7 }}>
            <Palette size={16} /> 桌面端外观与偏好设置
          </h3>
          <button className="icon-btn" onClick={onClose} aria-label="关闭">
            <X size={16} />
          </button>
        </div>

        <div className="field">
          <label>深浅模式</label>
          <div style={{ display: "flex", gap: 6 }}>
            {(
              [
                ["dark", "深色"],
                ["light", "浅色"],
                ["system", "跟随系统"],
              ] as [ThemeMode, string][]
            ).map(([mode, label]) => (
              <button
                key={mode}
                type="button"
                className={`btn btn-sm ${settings.themeMode === mode ? "btn-primary" : ""}`}
                style={{ flex: 1 }}
                onClick={() => onChange({ ...settings, themeMode: mode })}
              >
                {label}
              </button>
            ))}
          </div>
        </div>

        <div className="field">
          <label>主题配色</label>
          <div style={{ display: "grid", gridTemplateColumns: "repeat(3, 1fr)", gap: 8 }}>
            {PALETTES.map((p) => (
              <button
                key={p.id}
                type="button"
                onClick={() => onChange({ ...settings, themePalette: p.id })}
                style={{
                  padding: "10px 9px",
                  borderRadius: 10,
                  textAlign: "left",
                  border: `1px solid ${settings.themePalette === p.id ? "var(--accent)" : "var(--border)"}`,
                  background: settings.themePalette === p.id ? "var(--accent-bg)" : "var(--bg-card)",
                }}
              >
                <div style={{ fontWeight: 650, fontSize: 12.5 }}>{p.name}</div>
                <div style={{ fontSize: 11, color: "var(--text-muted)", marginTop: 3 }}>{p.desc}</div>
              </button>
            ))}
          </div>
        </div>

        <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
          <label style={{ display: "flex", alignItems: "center", gap: 8, cursor: "pointer" }}>
            <input
              type="checkbox"
              checked={settings.notificationsEnabled}
              onChange={(e) => onChange({ ...settings, notificationsEnabled: e.target.checked })}
            />
            <span>后台任务完成 / 等待审批时发送 Windows 桌面通知</span>
          </label>
          <label style={{ display: "flex", alignItems: "center", gap: 8, cursor: "pointer" }}>
            <input
              type="checkbox"
              checked={settings.sendOnEnter}
              onChange={(e) => onChange({ ...settings, sendOnEnter: e.target.checked })}
            />
            <span>按 Enter 直接发送消息（取消勾选则用 Ctrl+Enter 发送）</span>
          </label>
          <label style={{ display: "flex", alignItems: "center", gap: 8, cursor: "pointer" }}>
            <input
              type="checkbox"
              checked={settings.showArchivedThreads}
              onChange={(e) => onChange({ ...settings, showArchivedThreads: e.target.checked })}
            />
            <span>在左侧会话列表显示已归档会话</span>
          </label>
        </div>

        <div
          className="mono"
          style={{
            padding: "8px 10px",
            borderRadius: 8,
            background: "var(--bg-card)",
            border: "1px solid var(--border)",
            fontSize: 11.5,
            color: "var(--text-muted)",
          }}
        >
          Apsis Desktop {appInfo ? `v${appInfo.version} · ${appInfo.platform}/${appInfo.arch} · Electron ${appInfo.electron}` : "v0.9.54"}
        </div>
      </div>
    </div>
  );
};
