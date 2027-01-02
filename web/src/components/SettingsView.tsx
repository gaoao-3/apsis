import { useCallback, useEffect, useRef, useState } from "react";
import {
  Activity,
  AlertTriangle,
  Bot,
  Check,
  CheckCircle2,
  Cpu,
  Database,
  ExternalLink,
  FileCode2,
  GitBranch,
  HardDrive,
  Layers,
  Loader2,
  Plug,
  Plus,
  Puzzle,
  RefreshCw,
  Save,
  Server,
  Settings,
  Shield,
  Sparkles,
  Star,
  Trash2,
  UserCheck,
  UserPlus,
  Users,
  X,
  XCircle,
  Zap,
} from "lucide-react";
import type { ApsisApiClient } from "../lib/api";
import { appConfirm, appPrompt } from "./AppDialog";
import { formatBytes, formatRelativeTime } from "../lib/format";
import type {
  AgyCapabilitiesOverview,
  AgyCustomizationContent,
  AgyQuotaResponse,
  AntigravityRuntimeResponse,
  ChannelRecord,
  DatabaseCompactResponse,
  DatabaseStatsResponse,
  DeviceJoinRequest,
  DeviceRecord,
  DoctorReport,
  HostStatusResponse,
  HubAccountsStateResponse,
  HubControlPlaneState,
  HubPermissionsState,
  ProcessReportResponse,
  ThreadTitleCandidateModel,
  ThreadTitleNamingSettings,
  VcsProviderStatus,
} from "../types/api";

type SettingsSection = "channels" | "accounts" | "permissions" | "antigravity" | "system";

interface SettingsViewProps {
  api: ApsisApiClient;
  channels: ChannelRecord[];
  onChannelsUpdated: (channels: ChannelRecord[]) => void;
  onRefreshBootstrap: () => void;
}

const SECTIONS: Array<{
  id: SettingsSection;
  label: string;
  shortLabel: string;
  desc: string;
  icon: typeof Settings;
}> = [
  { id: "channels", label: "Agent 渠道", shortLabel: "渠道", desc: "引擎探测、默认渠道与自动命名", icon: Bot },
  { id: "accounts", label: "账号与额度", shortLabel: "账号", desc: "Hub 多账号切换与实时额度", icon: Users },
  { id: "permissions", label: "权限与控制面", shortLabel: "权限", desc: "全局预设、规则名单与偏好", icon: Shield },
  { id: "antigravity", label: "Antigravity 管理", shortLabel: "Agy", desc: "运行时、MCP、插件与存储", icon: Sparkles },
  { id: "system", label: "宿主机与平台", shortLabel: "宿主机", desc: "系统状态、VCS 与环境体检", icon: Server },
];

export function SettingsView({
  api,
  channels: initialChannels,
  onChannelsUpdated,
  onRefreshBootstrap,
}: SettingsViewProps) {
  const [section, setSection] = useState<SettingsSection>("channels");
  const [toast, setToast] = useState<{ kind: "ok" | "err"; text: string } | null>(null);

  const notify = useCallback((text: string, kind: "ok" | "err" = "ok") => {
    setToast({ kind, text });
    window.setTimeout(() => {
      setToast((prev) => (prev?.text === text ? null : prev));
    }, 3500);
  }, []);

  return (
    <div className="atelier-canvas flex h-full min-w-0 flex-1 flex-col overflow-hidden md:flex-row">
      {/* Desktop Left Section Nav */}
      <aside className="hidden w-[232px] shrink-0 flex-col border-r border-[var(--border-subtle)] bg-[var(--bg-shell)] p-3 md:flex">
        <div className="mb-3 flex items-center gap-2 px-2 py-1">
          <div className="flex h-8 w-8 items-center justify-center rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]">
            <Settings className="h-4 w-4" />
          </div>
          <div>
            <h1 className="text-sm font-semibold text-[var(--fg-primary)]">控制中心与设置</h1>
            <p className="text-[11px] text-[var(--fg-muted)]">宿主机全局配置</p>
          </div>
        </div>

        <nav className="space-y-1">
          {SECTIONS.map((item) => {
            const Icon = item.icon;
            const active = section === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setSection(item.id)}
                className={`flex w-full items-start gap-2.5 rounded-xl px-2.5 py-2.5 text-left transition ${
                  active
                    ? "bg-[var(--accent-soft)] text-[var(--fg-primary)] ring-1 ring-[var(--accent-border)]"
                    : "text-[var(--fg-secondary)] hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
                }`}
              >
                <Icon className={`mt-0.5 h-4 w-4 shrink-0 ${active ? "text-[var(--accent)]" : "text-[var(--fg-muted)]"}`} />
                <div className="min-w-0">
                  <div className="text-[13px] font-medium leading-tight">{item.label}</div>
                  <div className="mt-0.5 truncate text-[11px] text-[var(--fg-muted)]">{item.desc}</div>
                </div>
              </button>
            );
          })}
        </nav>
      </aside>

      {/* Mobile Horizontal Section Bar */}
      <header className="luminous-glass safe-top flex shrink-0 flex-col gap-2 border-x-0 border-t-0 px-3 py-2.5 md:hidden">
        <div className="flex items-center gap-2">
          <Settings className="h-4 w-4 text-[var(--accent)]" />
          <h1 className="text-sm font-semibold text-[var(--fg-primary)]">控制中心与设置</h1>
        </div>
        <div className="grid grid-cols-5 gap-1 pb-0.5">
          {SECTIONS.map((item) => {
            const Icon = item.icon;
            const active = section === item.id;
            return (
              <button
                key={item.id}
                type="button"
                onClick={() => setSection(item.id)}
                className={`inline-flex min-w-0 items-center justify-center gap-1 rounded-xl px-1.5 py-1.5 text-[11px] font-medium transition ${
                  active
                    ? "bg-[var(--accent-soft)] text-[var(--accent)] ring-1 ring-[var(--accent-border)]"
                    : "border border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
                }`}
              >
                <Icon className="h-3.5 w-3.5 shrink-0" />
                <span className="truncate">{item.shortLabel}</span>
              </button>
            );
          })}
        </div>
      </header>

      {/* Main Settings Content */}
      <main className="relative min-h-0 flex-1 overflow-y-auto px-3.5 py-4 sm:px-6 sm:py-6">
        {toast && (
          <div
            className={`animate-bloom sticky top-0 z-30 mx-auto mb-4 flex max-w-4xl items-center justify-between gap-2 rounded-2xl border px-3.5 py-2 text-xs shadow-lg backdrop-blur-md ${
              toast.kind === "err"
                ? "border-[var(--danger)]/40 bg-[var(--danger-soft)] text-[var(--danger)]"
                : "border-[var(--accent-border)] bg-[var(--bg-glass-strong)] text-[var(--fg-primary)]"
            }`}
          >
            <span>{toast.text}</span>
            <button type="button" onClick={() => setToast(null)} className="text-[var(--fg-muted)]">
              <X className="h-3.5 w-3.5" />
            </button>
          </div>
        )}

        <div className="mx-auto max-w-4xl space-y-5 pb-6">
          {section === "channels" && (
            <ChannelsPanel
              api={api}
              channels={initialChannels}
              onChannelsUpdated={onChannelsUpdated}
              onNotify={notify}
            />
          )}
          {section === "accounts" && (
            <AccountsQuotaPanel api={api} onNotify={notify} onRefreshBootstrap={onRefreshBootstrap} />
          )}
          {section === "permissions" && <PermissionsControlPanel api={api} onNotify={notify} />}
          {section === "antigravity" && <AntigravityCenterPanel api={api} onNotify={notify} />}
          {section === "system" && <SystemHostPanel api={api} onNotify={notify} />}
        </div>
      </main>
    </div>
  );
}

// ============================================================================
// 1. Agent 渠道 & 自动标题命名
// ============================================================================

function ChannelsPanel({
  api,
  channels,
  onChannelsUpdated,
  onNotify,
}: {
  api: ApsisApiClient;
  channels: ChannelRecord[];
  onChannelsUpdated: (channels: ChannelRecord[]) => void;
  onNotify: (text: string, kind?: "ok" | "err") => void;
}) {
  const [probingAll, setProbingAll] = useState(false);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [showNew, setShowNew] = useState(false);
  const [newDriver, setNewDriver] = useState<"pi" | "agy" | "claude" | "codex">("claude");
  const [newName, setNewName] = useState("");
  const [newBin, setNewBin] = useState("");
  const [newDesc, setNewDesc] = useState("");

  const [titleSettings, setTitleSettings] = useState<ThreadTitleNamingSettings | null>(null);
  const [titleCandidates, setTitleCandidates] = useState<ThreadTitleCandidateModel[]>([]);
  const [savingTitle, setSavingTitle] = useState(false);

  const onChannelsUpdatedRef = useRef(onChannelsUpdated);
  onChannelsUpdatedRef.current = onChannelsUpdated;

  useEffect(() => {
    let cancelled = false;
    void api
      .listChannels()
      .then((res) => {
        if (!cancelled) onChannelsUpdatedRef.current(res.channels);
      })
      .catch(() => null);
    void api
      .getTitleNaming(false)
      .then((res) => {
        if (cancelled) return;
        setTitleSettings(res.settings);
        setTitleCandidates(res.candidates);
      })
      .catch(() => null);
    return () => {
      cancelled = true;
    };
  }, [api]);

  async function handleProbeAll() {
    setProbingAll(true);
    try {
      const res = await api.probeAllChannels();
      onChannelsUpdated(res.channels);
      onNotify("已完成全部渠道环境探测");
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "探测失败", "err");
    } finally {
      setProbingAll(false);
    }
  }

  async function handleCreateChannel() {
    if (!newName.trim()) {
      onNotify("请输入渠道名称", "err");
      return;
    }
    setBusyId("__new__");
    try {
      const res = await api.createChannel({
        driver: newDriver,
        name: newName.trim(),
        description: newDesc.trim() || undefined,
        enabled: true,
        config: newBin.trim() ? { binPath: newBin.trim() } : {},
      });
      onChannelsUpdated(res.channels);
      setShowNew(false);
      setNewName("");
      setNewBin("");
      setNewDesc("");
      onNotify(`已创建渠道「${res.channel.name}」`);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "创建渠道失败", "err");
    } finally {
      setBusyId(null);
    }
  }

  async function handleSaveTitleNaming() {
    if (!titleSettings) return;
    setSavingTitle(true);
    try {
      const res = await api.updateTitleNaming(titleSettings);
      setTitleSettings(res.settings);
      onNotify("已保存会话自动命名设置");
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "保存失败", "err");
    } finally {
      setSavingTitle(false);
    }
  }

  return (
    <div className="space-y-5">
      <SectionHeader
        title="Agent 渠道管理"
        subtitle="管理本机 Pi / Antigravity / Claude Code / Codex CLI 驱动渠道、健康探测与默认引擎"
        actions={
          <div className="flex items-center gap-2">
            <button
              type="button"
              disabled={probingAll}
              onClick={() => void handleProbeAll()}
              className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-secondary)] hover:text-[var(--fg-primary)] disabled:opacity-50"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${probingAll ? "animate-spin" : ""}`} />
              全部重探
            </button>
            <button
              type="button"
              onClick={() => setShowNew((v) => !v)}
              className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3 py-1.5 text-xs font-medium text-white hover:bg-[var(--accent-hover)]"
            >
              <Plus className="h-3.5 w-3.5" />
              新建渠道
            </button>
          </div>
        }
      />

      {showNew && (
        <div className="luminous-glass animate-bloom space-y-3 rounded-2xl p-4 text-xs">
          <div className="flex items-center justify-between font-semibold text-[var(--fg-primary)]">
            <span>新建自定义 Agent 渠道</span>
            <button type="button" onClick={() => setShowNew(false)} className="text-[var(--fg-muted)]">
              <X className="h-4 w-4" />
            </button>
          </div>
          <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
            <label className="space-y-1">
              <span className="text-[var(--fg-muted)]">驱动类型</span>
              <select
                value={newDriver}
                onChange={(e) => setNewDriver(e.target.value as "pi" | "agy" | "claude" | "codex")}
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
              >
                <option value="agy">Antigravity (agy)</option>
                <option value="pi">Pi Agent (pi)</option>
                <option value="claude">Claude Code (claude)</option>
                <option value="codex">OpenAI Codex (codex)</option>
              </select>
            </label>
            <label className="space-y-1">
              <span className="text-[var(--fg-muted)]">渠道名称</span>
              <input
                type="text"
                value={newName}
                onChange={(e) => setNewName(e.target.value)}
                placeholder="例如：Claude Code 生产环境"
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
              />
            </label>
            <label className="space-y-1">
              <span className="text-[var(--fg-muted)]">自定义二进制路径（可选）</span>
              <input
                type="text"
                value={newBin}
                onChange={(e) => setNewBin(e.target.value)}
                placeholder="留空自动从 PATH 探测"
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 font-mono-tabular text-xs text-[var(--fg-primary)] outline-none"
              />
            </label>
            <label className="space-y-1">
              <span className="text-[var(--fg-muted)]">备注说明（可选）</span>
              <input
                type="text"
                value={newDesc}
                onChange={(e) => setNewDesc(e.target.value)}
                placeholder="用途说明"
                className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
              />
            </label>
          </div>
          <div className="flex justify-end gap-2 pt-1">
            <button
              type="button"
              onClick={() => setShowNew(false)}
              className="rounded-xl border border-[var(--border-subtle)] px-3 py-1.5 text-[var(--fg-secondary)]"
            >
              取消
            </button>
            <button
              type="button"
              disabled={busyId === "__new__"}
              onClick={() => void handleCreateChannel()}
              className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3.5 py-1.5 font-medium text-white disabled:opacity-50"
            >
              {busyId === "__new__" && <Loader2 className="h-3.5 w-3.5 animate-spin" />}
              创建渠道
            </button>
          </div>
        </div>
      )}

      <div className="space-y-2.5">
        {channels.map((ch) => {
          const probe = ch.lastProbe;
          const ok = probe?.available;
          const isBusy = busyId === ch.id;
          return (
            <div
              key={ch.id}
              className="luminous-glass flex flex-col justify-between gap-3 rounded-2xl p-4 sm:flex-row sm:items-center"
            >
              <div className="min-w-0 space-y-1">
                <div className="flex flex-wrap items-center gap-2">
                  <span
                    className={`h-2 w-2 shrink-0 rounded-full ${
                      ok ? "bg-[var(--success)]" : probe ? "bg-[var(--danger)]" : "bg-[var(--fg-muted)]"
                    }`}
                  />
                  <span className="text-sm font-semibold text-[var(--fg-primary)]">{ch.name}</span>
                  <span className="rounded-md bg-[var(--bg-card-alt)] px-1.5 py-0.5 font-mono-tabular text-[10.5px] uppercase text-[var(--fg-secondary)]">
                    {ch.driver}
                  </span>
                  {ch.isDefault && (
                    <span className="inline-flex items-center gap-1 rounded-md border border-[var(--accent-border)] bg-[var(--accent-soft)] px-1.5 py-0.5 text-[10.5px] font-medium text-[var(--accent)]">
                      <Star className="h-2.5 w-2.5 fill-current" />
                      默认
                    </span>
                  )}
                  {!ch.enabled && (
                    <span className="rounded-md bg-[var(--bg-card-alt)] px-1.5 py-0.5 text-[10.5px] text-[var(--fg-muted)]">
                      已停用
                    </span>
                  )}
                </div>
                <div className="text-xs text-[var(--fg-secondary)]">
                  {probe?.detail || probe?.error || ch.description || "尚未探测"}
                </div>
                {(probe?.version || probe?.binPath) && (
                  <div className="flex flex-wrap gap-x-3 gap-y-0.5 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                    {probe.version && <span>v {probe.version}</span>}
                    {probe.binPath && <span className="truncate max-w-full">{probe.binPath}</span>}
                  </div>
                )}
              </div>

              <div className="flex flex-wrap shrink-0 items-center gap-1.5 text-xs">
                <button
                  type="button"
                  disabled={isBusy}
                  onClick={async () => {
                    setBusyId(ch.id);
                    try {
                      const res = await api.probeChannel(ch.id);
                      onChannelsUpdated(res.channels);
                      onNotify(`渠道「${ch.name}」探测完成`);
                    } catch (err) {
                      onNotify(err instanceof Error ? err.message : "探测失败", "err");
                    } finally {
                      setBusyId(null);
                    }
                  }}
                  className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                >
                  {isBusy ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : "探测"}
                </button>

                {!ch.isDefault && ch.enabled && (
                  <button
                    type="button"
                    disabled={isBusy}
                    onClick={async () => {
                      setBusyId(ch.id);
                      try {
                        const res = await api.setDefaultChannel(ch.id);
                        onChannelsUpdated(res.channels);
                        onNotify(`已将「${ch.name}」设为默认渠道`);
                      } catch (err) {
                        onNotify(err instanceof Error ? err.message : "设置默认失败", "err");
                      } finally {
                        setBusyId(null);
                      }
                    }}
                    className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-[var(--fg-secondary)] hover:text-[var(--accent)]"
                  >
                    设为默认
                  </button>
                )}

                <button
                  type="button"
                  disabled={isBusy}
                  onClick={async () => {
                    setBusyId(ch.id);
                    try {
                      const res = await api.updateChannel(ch.id, { enabled: !ch.enabled });
                      onChannelsUpdated(res.channels);
                      onNotify(`已${ch.enabled ? "停用" : "启用"}「${ch.name}」`);
                    } catch (err) {
                      onNotify(err instanceof Error ? err.message : "更新失败", "err");
                    } finally {
                      setBusyId(null);
                    }
                  }}
                  className={`rounded-xl border px-2.5 py-1.5 font-medium transition ${
                    ch.enabled
                      ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-muted)]"
                  }`}
                >
                  {ch.enabled ? "已启用" : "启用"}
                </button>

                {!ch.isBuiltin && !ch.isDefault && (
                  <button
                    type="button"
                    disabled={isBusy}
                    title="删除渠道"
                    onClick={async () => {
                      if (!(await appConfirm(`确认删除渠道「${ch.name}」？`))) return;
                      setBusyId(ch.id);
                      try {
                        const res = await api.deleteChannel(ch.id);
                        onChannelsUpdated(res.channels);
                        onNotify(`已删除渠道「${ch.name}」`);
                      } catch (err) {
                        onNotify(err instanceof Error ? err.message : "删除失败", "err");
                      } finally {
                        setBusyId(null);
                      }
                    }}
                    className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-muted)] hover:text-[var(--danger)]"
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                )}
              </div>
            </div>
          );
        })}
      </div>

      {/* Auto Thread Title Naming */}
      {titleSettings && (
        <div className="luminous-glass space-y-3 rounded-2xl p-4 text-xs">
          <div className="flex items-center justify-between">
            <div>
              <h3 className="text-sm font-semibold text-[var(--fg-primary)]">会话自动命名策略</h3>
              <p className="text-[11.5px] text-[var(--fg-muted)]">首条消息发送后自动提炼对话标题的方式</p>
            </div>
            <button
              type="button"
              disabled={savingTitle}
              onClick={() => void handleSaveTitleNaming()}
              className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3 py-1.5 font-medium text-white hover:bg-[var(--accent-hover)] disabled:opacity-50"
            >
              {savingTitle ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Save className="h-3.5 w-3.5" />}
              保存
            </button>
          </div>

          <div className="flex flex-wrap gap-1.5">
            {(
              [
                ["smart", "智能首句提炼（零成本）"],
                ["model", "AI 模型总结"],
                ["manual", "手动命名"],
              ] as const
            ).map(([m, label]) => (
              <button
                key={m}
                type="button"
                onClick={() => setTitleSettings({ ...titleSettings, mode: m })}
                className={`rounded-xl border px-3 py-1.5 font-medium transition ${
                  titleSettings.mode === m
                    ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                    : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
                }`}
              >
                {label}
              </button>
            ))}
          </div>

          {titleSettings.mode === "model" && (
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <label className="space-y-1">
                <span className="text-[var(--fg-muted)]">总结所用模型</span>
                <select
                  value={titleSettings.modelId ? `${titleSettings.provider || ""}|${titleSettings.modelId}` : ""}
                  onChange={(e) => {
                    const [prov, mod] = e.target.value.split("|");
                    const found = titleCandidates.find((c) => c.provider === prov && c.modelId === mod);
                    setTitleSettings({
                      ...titleSettings,
                      provider: prov || null,
                      modelId: mod || null,
                      channelId: found?.channelId ?? null,
                    });
                  }}
                  className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
                >
                  <option value="">自动推荐轻量模型</option>
                  {titleCandidates.map((c) => (
                    <option key={`${c.provider}:${c.modelId}:${c.channelId || ""}`} value={`${c.provider}|${c.modelId}`}>
                      {c.name} ({c.agentLabel || c.provider})
                    </option>
                  ))}
                </select>
              </label>
              <label className="space-y-1">
                <span className="text-[var(--fg-muted)]">自定义命名提示词（可选）</span>
                <input
                  type="text"
                  value={titleSettings.customPrompt ?? ""}
                  onChange={(e) => setTitleSettings({ ...titleSettings, customPrompt: e.target.value || null })}
                  placeholder="例如：用 12 字以内中文概括核心任务"
                  className="w-full rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
                />
              </label>
            </div>
          )}
        </div>
      )}
    </div>
  );
}

// ============================================================================
// 2. Antigravity Hub 多账号与实时额度
// ============================================================================

function AccountsQuotaPanel({
  api,
  onNotify,
  onRefreshBootstrap,
}: {
  api: ApsisApiClient;
  onNotify: (text: string, kind?: "ok" | "err") => void;
  onRefreshBootstrap: () => void;
}) {
  const [hubState, setHubState] = useState<HubAccountsStateResponse | null>(null);
  const [hubUnavailable, setHubUnavailable] = useState(false);
  const [legacyAccounts, setLegacyAccounts] = useState<
    Array<{ id: string; email?: string | null; label?: string | null; enabled?: boolean; isDefault?: boolean }>
  >([]);
  const [managedAuth, setManagedAuth] = useState<{
    signedIn: boolean;
    email?: string | null;
    method?: string | null;
  } | null>(null);
  const [quotaData, setQuotaData] = useState<AgyQuotaResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [refreshingQuota, setRefreshingQuota] = useState(false);
  const [busyKey, setBusyKey] = useState<string | null>(null);
  const [loginLabel, setLoginLabel] = useState("");
  const [authCodeInput, setAuthCodeInput] = useState("");

  const loadAll = useCallback(async () => {
    setLoading(true);
    try {
      const [hubRes, qRes, legacyRes, rtRes] = await Promise.allSettled([
        api.getHubAccounts(),
        api.getAgyQuota(false),
        api.getLegacyAgyAccounts(),
        api.getAgyRuntime(),
      ]);
      if (hubRes.status === "fulfilled") {
        setHubState(hubRes.value);
        setHubUnavailable(false);
      } else {
        setHubState(null);
        setHubUnavailable(true);
      }
      if (qRes.status === "fulfilled") {
        setQuotaData(qRes.value);
      }
      if (legacyRes.status === "fulfilled") {
        const merged = [
          ...(legacyRes.value.accounts ?? []).map((a) => ({ ...a, enabled: true })),
          ...(legacyRes.value.disabledAccounts ?? []).map((a) => ({ ...a, enabled: false })),
        ];
        setLegacyAccounts(merged);
      }
      if (rtRes.status === "fulfilled" && rtRes.value.auth) {
        const a = rtRes.value.auth;
        setManagedAuth({
          signedIn: Boolean(a.signedIn ?? a.loggedIn),
          email: a.email ?? rtRes.value.runtime?.signedInEmail ?? null,
          method: a.authMethod ?? a.method ?? null,
        });
      }
    } finally {
      setLoading(false);
    }
  }, [api]);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  async function handleRefreshQuota() {
    setRefreshingQuota(true);
    try {
      const res = await api.refreshAgyQuota();
      setQuotaData(res);
      onNotify("已刷新实时额度");
    } catch (err) {
      onNotify(err instanceof Error ? err.message : "刷新额度失败", "err");
    } finally {
      setRefreshingQuota(false);
    }
  }

  return (
    <div className="space-y-5">
      <SectionHeader
        title="账号与实时额度"
        subtitle="Antigravity Hub 多账号热切换、远程 OAuth 登录与模型配额监控"
        actions={
          <button
            type="button"
            disabled={refreshingQuota}
            onClick={() => void handleRefreshQuota()}
            className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3 py-1.5 text-xs font-medium text-white hover:bg-[var(--accent-hover)] disabled:opacity-50"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${refreshingQuota ? "animate-spin" : ""}`} />
            强制刷新额度
          </button>
        }
      />

      {loading && !hubState && !quotaData ? (
        <LoadingBlock text="正在读取账号与实时额度…" />
      ) : (
        <>
          {/* Hub Multi-Account Switcher */}
          <div className="luminous-glass space-y-3.5 rounded-2xl p-4">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div>
                <h3 className="text-sm font-semibold text-[var(--fg-primary)]">Antigravity Hub 账号池</h3>
                <p className="text-[11.5px] text-[var(--fg-muted)]">
                  切换当前宿主机活跃 Google / Workspace 账号，实时生效于后续会话
                </p>
              </div>
              {!hubState?.pendingLogin?.active && !hubUnavailable && (
                <div className="flex w-full items-center gap-1.5 sm:w-auto">
                  <input
                    type="text"
                    value={loginLabel}
                    onChange={(e) => setLoginLabel(e.target.value)}
                    placeholder="备注标签（可选）"
                    className="min-w-0 flex-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent-border)] sm:w-44 sm:flex-initial"
                  />
                  <button
                    type="button"
                    disabled={busyKey === "__login__"}
                    onClick={async () => {
                      setBusyKey("__login__");
                      try {
                        const next = await api.startHubAccountLogin(loginLabel);
                        setHubState(next);
                        setLoginLabel("");
                        onNotify("已生成远程 OAuth 授权链接");
                      } catch (err) {
                        onNotify(err instanceof Error ? err.message : "启动登录失败", "err");
                      } finally {
                        setBusyKey(null);
                      }
                    }}
                    className="inline-flex shrink-0 items-center gap-1.5 rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] px-3 py-1.5 text-xs font-medium text-[var(--accent)]"
                  >
                    <UserPlus className="h-3.5 w-3.5" />
                    添加账号
                  </button>
                </div>
              )}
            </div>

            {hubUnavailable && (
              <div className="space-y-2.5 text-xs">
                {managedAuth?.signedIn && (
                  <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)]/50 p-3">
                    <div className="min-w-0">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="truncate text-sm font-medium text-[var(--fg-primary)]">
                          {managedAuth.email || "已登录 Antigravity 托管账号"}
                        </span>
                        <span className="inline-flex items-center gap-1 rounded-md bg-[var(--success-soft)] px-1.5 py-0.5 text-[10.5px] font-medium text-[var(--success)]">
                          <UserCheck className="h-3 w-3" />
                          当前活跃
                        </span>
                      </div>
                      <div className="mt-0.5 text-[11px] text-[var(--fg-muted)]">
                        认证方式：{managedAuth.method || "OAuth"}（重启新版 Daemon 后将自动开启 Hub 多账号热切池）
                      </div>
                    </div>
                  </div>
                )}

                {legacyAccounts.length > 0 && (
                  <div className="space-y-1.5">
                    {legacyAccounts.map((acc) => (
                      <div
                        key={acc.id}
                        className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2.5"
                      >
                        <div className="min-w-0">
                          <div className="flex flex-wrap items-center gap-1.5">
                            <span className="truncate font-medium text-[var(--fg-primary)]">
                              {acc.email || acc.label || acc.id}
                            </span>
                            {acc.isDefault && (
                              <span className="rounded bg-[var(--accent-soft)] px-1.5 py-0.5 text-[10px] text-[var(--accent)]">
                                默认
                              </span>
                            )}
                          </div>
                          <div className="font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">{acc.id}</div>
                        </div>
                        <div className="flex items-center gap-1.5">
                          {!acc.isDefault && acc.enabled && (
                            <button
                              type="button"
                              onClick={async () => {
                                await api.setLegacyAgyAccountDefault(acc.id);
                                await loadAll();
                                onNotify("已切换默认账号");
                              }}
                              className="rounded-lg border border-[var(--border-subtle)] px-2.5 py-1 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--accent)]"
                            >
                              设为默认
                            </button>
                          )}
                          <button
                            type="button"
                            onClick={async () => {
                              await api.toggleLegacyAgyAccount(acc.id, !acc.enabled);
                              await loadAll();
                              onNotify(acc.enabled ? "已停用账号" : "已启用账号");
                            }}
                            className={`rounded-lg border px-2.5 py-1 text-[11px] ${
                              acc.enabled
                                ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                                : "border-[var(--border-subtle)] text-[var(--fg-muted)]"
                            }`}
                          >
                            {acc.enabled ? "已启用" : "已停用"}
                          </button>
                        </div>
                      </div>
                    ))}
                  </div>
                )}

                {!managedAuth?.signedIn && legacyAccounts.length === 0 && (
                  <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3 text-[var(--fg-muted)]">
                    当前运行中的 Daemon 尚未启用 `/api/hub/accounts` 多账号热切接口（使用本分支启动 Daemon 即可解锁）；下方实时额度仍正常可用。
                  </div>
                )}
              </div>
            )}

            {/* Pending OAuth Login Flow */}
            {hubState?.pendingLogin?.active && (
              <div className="space-y-2.5 rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] p-3.5 text-xs">
                <div className="flex items-center justify-between font-medium text-[var(--accent)]">
                  <span>正在添加新账号（请打开下方链接授权后贴回回调链接或授权码）</span>
                  <button
                    type="button"
                    onClick={async () => {
                      const next = await api.cancelHubAccountLogin();
                      setHubState(next);
                    }}
                    className="text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                  >
                    取消
                  </button>
                </div>
                <a
                  href={hubState.pendingLogin.authUrl}
                  target="_blank"
                  rel="noreferrer"
                  className="inline-flex items-center gap-1.5 break-all rounded-lg bg-[var(--bg-card)] px-3 py-2 font-mono-tabular text-[11px] text-[var(--accent)] underline"
                >
                  <ExternalLink className="h-3.5 w-3.5 shrink-0" />
                  打开 Google OAuth 授权页
                </a>
                <div className="flex flex-col gap-2 sm:flex-row">
                  <input
                    type="text"
                    value={authCodeInput}
                    onChange={(e) => setAuthCodeInput(e.target.value)}
                    placeholder="粘贴浏览器跳转后的回调 URL 或授权码…"
                    className="flex-1 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 font-mono-tabular text-xs text-[var(--fg-primary)] outline-none"
                  />
                  <button
                    type="button"
                    disabled={busyKey === "__submit_code__" || !authCodeInput.trim()}
                    onClick={async () => {
                      setBusyKey("__submit_code__");
                      try {
                        const next = await api.submitHubAccountLoginCode(authCodeInput.trim());
                        setHubState(next);
                        setAuthCodeInput("");
                        onRefreshBootstrap();
                        onNotify("新账号登录成功");
                      } catch (err) {
                        onNotify(err instanceof Error ? err.message : "提交授权码失败", "err");
                      } finally {
                        setBusyKey(null);
                      }
                    }}
                    className="rounded-xl bg-[var(--accent)] px-4 py-2 font-medium text-white disabled:opacity-50"
                  >
                    提交授权
                  </button>
                </div>
              </div>
            )}

            {/* Account List */}
            {hubState && hubState.accounts.length > 0 && (
              <div className="space-y-2">
                {hubState.accounts.map((acc) => (
                  <div
                    key={acc.id}
                    className={`flex flex-col justify-between gap-2.5 rounded-xl border p-3 sm:flex-row sm:items-center ${
                      acc.isActive
                        ? "border-[var(--accent-border)] bg-[var(--accent-soft)]/50"
                        : "border-[var(--border-subtle)] bg-[var(--bg-card)]"
                    }`}
                  >
                    <div className="min-w-0">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="truncate text-sm font-medium text-[var(--fg-primary)]">{acc.email}</span>
                        {acc.label && (
                          <span className="rounded-md bg-[var(--bg-card-alt)] px-1.5 py-0.5 text-[10.5px] text-[var(--fg-secondary)]">
                            {acc.label}
                          </span>
                        )}
                        <span className="rounded-md bg-[var(--bg-card-alt)] px-1.5 py-0.5 text-[10px] uppercase text-[var(--fg-muted)]">
                          {acc.accountType}
                        </span>
                        {acc.isActive && (
                          <span className="inline-flex items-center gap-1 rounded-md bg-[var(--success-soft)] px-1.5 py-0.5 text-[10.5px] font-medium text-[var(--success)]">
                            <UserCheck className="h-3 w-3" />
                            当前活跃
                          </span>
                        )}
                      </div>
                      <div className="mt-0.5 text-[11px] text-[var(--fg-muted)]">
                        最近使用：{formatRelativeTime(acc.lastUsedAt)}
                      </div>
                    </div>

                    <div className="flex shrink-0 items-center gap-1.5 text-xs">
                      {!acc.isActive && (
                        <button
                          type="button"
                          disabled={busyKey === acc.id}
                          onClick={async () => {
                            setBusyKey(acc.id);
                            try {
                              const next = await api.switchHubAccount(acc.email);
                              setHubState(next);
                              onRefreshBootstrap();
                              void handleRefreshQuota();
                              onNotify(`已切换到 ${acc.email}`);
                            } catch (err) {
                              onNotify(err instanceof Error ? err.message : "切号失败", "err");
                            } finally {
                              setBusyKey(null);
                            }
                          }}
                          className="rounded-xl bg-[var(--accent)] px-3 py-1.5 font-medium text-white hover:bg-[var(--accent-hover)] disabled:opacity-50"
                        >
                          {busyKey === acc.id ? "切换中…" : "切换账号"}
                        </button>
                      )}
                      <button
                        type="button"
                        onClick={async () => {
                          const nextLabel = await appPrompt({
                            title: "修改账号备注标签",
                            message: acc.email,
                            defaultValue: acc.label ?? "",
                            placeholder: "输入备注标签（留空清空）",
                            confirmLabel: "保存",
                          });
                          if (nextLabel === null) return;
                          try {
                            const next = await api.updateHubAccountLabel(acc.email, nextLabel.trim() || null);
                            setHubState(next);
                            onNotify("已更新账号标签");
                          } catch (err) {
                            onNotify(err instanceof Error ? err.message : "修改失败", "err");
                          }
                        }}
                        className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
                      >
                        备注
                      </button>
                      {!acc.isActive && (
                        <button
                          type="button"
                          onClick={async () => {
                            if (!(await appConfirm(`确认移除账号 ${acc.email}？`))) return;
                            try {
                              const next = await api.removeHubAccount(acc.email);
                              setHubState(next);
                              onNotify(`已移除 ${acc.email}`);
                            } catch (err) {
                              onNotify(err instanceof Error ? err.message : "移除失败", "err");
                            }
                          }}
                          className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-muted)] hover:text-[var(--danger)]"
                        >
                          <Trash2 className="h-3.5 w-3.5" />
                        </button>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>

          {/* Real-time Quotas */}
          {quotaData && (
            <div className="space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2 px-1 text-xs">
                <span className="font-semibold text-[var(--fg-primary)]">模型配额与自动巡检</span>
                <div className="flex items-center gap-2 text-[var(--fg-muted)]">
                  <span>自动刷新周期：</span>
                  <select
                    value={quotaData.refreshIntervalMinutes}
                    onChange={async (e) => {
                      const mins = Number(e.target.value);
                      try {
                        const res = await api.updateAgyQuotaSettings(mins);
                        setQuotaData((prev) =>
                          prev ? { ...prev, refreshIntervalMinutes: res.refreshIntervalMinutes } : prev,
                        );
                        onNotify(mins === 0 ? "已切换为仅手动刷新额度" : `已设为每 ${mins} 分钟自动刷新`);
                      } catch (err) {
                        onNotify(err instanceof Error ? err.message : "更新周期失败", "err");
                      }
                    }}
                    className="h-7 rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 text-xs leading-tight text-[var(--fg-primary)] outline-none"
                  >
                    <option value={0}>仅手动</option>
                    <option value={15}>15 分钟</option>
                    <option value={30}>30 分钟</option>
                    <option value={60}>1 小时</option>
                    <option value={180}>3 小时</option>
                  </select>
                </div>
              </div>

              {quotaData.quotas.length === 0 ? (
                <div className="luminous-glass rounded-2xl p-6 text-center text-xs text-[var(--fg-muted)]">
                  暂无额度快照，点击右上角「强制刷新额度」拉取实时数据
                </div>
              ) : (
                quotaData.quotas.map((q) => {
                  const matchedLegacy = legacyAccounts.find((a) => a.id === q.accountId);
                  const matchedHub = hubState?.accounts.find(
                    (a) => a.email === q.accountId || a.label === q.accountId,
                  );
                  const activeHubAcc = hubState?.accounts.find((a) => a.isActive);
                  const displayAccountTitle =
                    matchedLegacy?.email ||
                    matchedHub?.email ||
                    (q.source === "hub" && quotaData.quotas.length === 1 && activeHubAcc?.email
                      ? activeHubAcc.email
                      : null) ||
                    (quotaData.quotas.length === 1 && managedAuth?.email ? managedAuth.email : null) ||
                    matchedLegacy?.label ||
                    q.accountId;
                  return (
                  <div key={q.accountId} className="luminous-glass space-y-4 rounded-2xl p-4 text-xs">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div className="flex min-w-0 flex-wrap items-center gap-2">
                        <span
                          className="truncate text-sm font-semibold text-[var(--fg-primary)]"
                          title={displayAccountTitle !== q.accountId ? `${displayAccountTitle} (${q.accountId})` : q.accountId}
                        >
                          {displayAccountTitle}
                        </span>
                        {(q.planName || q.planTier) && (
                          <span className="rounded-full border border-[var(--accent-border)] bg-[var(--accent-soft)] px-2 py-0.5 text-[11px] font-medium text-[var(--accent)]">
                            {q.planName || q.planTier}
                          </span>
                        )}
                        {q.source && (
                          <span className="rounded-md bg-[var(--bg-card-alt)] px-1.5 py-0.5 font-mono-tabular text-[10px] text-[var(--fg-muted)]">
                            {q.source}
                            {q.latencyMs ? ` · ${q.latencyMs}ms` : ""}
                          </span>
                        )}
                      </div>
                      <span className="text-[11px] text-[var(--fg-muted)]">
                        更新于 {formatRelativeTime(q.checkedAt)}
                      </span>
                    </div>

                    {q.error && (
                      <div className="rounded-xl bg-[var(--danger-soft)] px-3 py-2 text-[var(--danger)]">
                        {q.error}
                      </div>
                    )}

                    {(q.availablePromptCredits != null || q.availableFlowCredits != null) && (
                      <div className="grid grid-cols-2 gap-2.5">
                        {q.availablePromptCredits != null && (
                          <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2">
                            <div className="text-[11px] text-[var(--fg-muted)]">Prompt Credits</div>
                            <div className="mt-0.5 font-mono-tabular text-base font-semibold text-[var(--fg-primary)]">
                              {q.availablePromptCredits.toLocaleString()}
                            </div>
                          </div>
                        )}
                        {q.availableFlowCredits != null && (
                          <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2">
                            <div className="text-[11px] text-[var(--fg-muted)]">Flow Credits</div>
                            <div className="mt-0.5 font-mono-tabular text-base font-semibold text-[var(--fg-primary)]">
                              {q.availableFlowCredits.toLocaleString()}
                            </div>
                          </div>
                        )}
                      </div>
                    )}

                    {/* Quota Groups */}
                    {q.groups.length > 0 && (
                      <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
                        {q.groups.flatMap((g) =>
                          g.buckets.map((b) => {
                            const pct = Math.round(Math.max(0, Math.min(1, b.remainingFraction)) * 100);
                            const barColor =
                              pct >= 50 ? "bg-[var(--success)]" : pct >= 20 ? "bg-[var(--warning)]" : "bg-[var(--danger)]";
                            return (
                              <div
                                key={`${g.displayName}:${b.bucketId}`}
                                className="space-y-1.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3"
                              >
                                <div className="flex items-center justify-between gap-2">
                                  <span className="truncate font-medium text-[var(--fg-primary)]">
                                    {b.displayName || g.displayName}
                                  </span>
                                  <span className="shrink-0 font-mono-tabular font-semibold text-[var(--fg-primary)]">
                                    {pct}%
                                  </span>
                                </div>
                                <div className="h-1.5 w-full overflow-hidden rounded-full bg-[var(--bg-card-alt)]">
                                  <div style={{ width: `${pct}%` }} className={`h-full rounded-full ${barColor}`} />
                                </div>
                                <div className="flex items-center justify-between text-[10.5px] text-[var(--fg-muted)]">
                                  <span>{b.window}</span>
                                  <span>
                                    {b.resetTime ? `重置：${new Date(b.resetTime).toLocaleString()}` : "满额待用"}
                                  </span>
                                </div>
                              </div>
                            );
                          }),
                        )}
                      </div>
                    )}

                    {/* Model Quotas */}
                    {q.modelQuotas && q.modelQuotas.length > 0 && (
                      <div className="space-y-2">
                        <div className="text-[11px] font-semibold text-[var(--fg-muted)]">分模型剩余额度</div>
                        <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                          {q.modelQuotas.map((m) => {
                            const pct = Math.round(Math.max(0, Math.min(1, m.remainingFraction)) * 100);
                            return (
                              <div
                                key={m.modelId}
                                className="flex items-center justify-between gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2"
                              >
                                <span className="truncate font-mono-tabular text-[var(--fg-primary)]">
                                  {m.label || m.modelId}
                                </span>
                                <span className="shrink-0 font-mono-tabular font-semibold text-[var(--accent)]">
                                  {pct}%
                                </span>
                              </div>
                            );
                          })}
                        </div>
                      </div>
                    )}

                    {/* Banked Quota Resets */}
                    {q.bankedResets && q.bankedResets.length > 0 && (
                      <div className="space-y-2">
                        <div className="text-[11px] font-semibold text-[var(--fg-muted)]">可用额度重置券</div>
                        <div className="flex flex-wrap gap-2">
                          {q.bankedResets.map((r) => (
                            <button
                              key={r.resetId}
                              type="button"
                              disabled={!r.claimable || busyKey === r.resetId}
                              onClick={async () => {
                                if (!(await appConfirm(`确认使用重置券「${r.displayLabel}」？`))) return;
                                setBusyKey(r.resetId);
                                try {
                                  await api.claimAgyQuotaReset(r.resetId);
                                  await handleRefreshQuota();
                                  onNotify("已领取并重置额度");
                                } catch (err) {
                                  onNotify(err instanceof Error ? err.message : "领取失败", "err");
                                } finally {
                                  setBusyKey(null);
                                }
                              }}
                              className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)] px-3 py-1.5 font-medium text-[var(--accent)] disabled:opacity-45"
                            >
                              <Zap className="h-3.5 w-3.5" />
                              {r.displayLabel} (剩余 {r.remainingCount})
                            </button>
                          ))}
                        </div>
                      </div>
                    )}
                  </div>
                  );
                })
              )}
            </div>
          )}
        </>
      )}
    </div>
  );
}

// ============================================================================
// 3. 权限预设与 Hub 控制面
// ============================================================================

function PermissionsControlPanel({
  api,
  onNotify,
}: {
  api: ApsisApiClient;
  onNotify: (text: string, kind?: "ok" | "err") => void;
}) {
  const [perms, setPerms] = useState<HubPermissionsState | null>(null);
  const [control, setControl] = useState<HubControlPlaneState | null>(null);
  const [allowText, setAllowText] = useState("");
  const [askText, setAskText] = useState("");
  const [denyText, setDenyText] = useState("");
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const [p, cp] = await Promise.all([
        api.getAgyPermissions().catch(() => null),
        api.getHubControlPlane().catch(() => null),
      ]);
      if (p) {
        setPerms(p);
        setAllowText((p.grants?.allow ?? []).join("\n"));
        setAskText((p.grants?.ask ?? []).join("\n"));
        setDenyText((p.grants?.deny ?? []).join("\n"));
      }
      if (cp) setControl(cp);
    } finally {
      setLoading(false);
    }
  }, [api]);

  useEffect(() => {
    void load();
  }, [load]);

  const parseLines = (raw: string) =>
    raw
      .split(/\r?\n/)
      .map((s) => s.trim())
      .filter(Boolean);

  if (loading && !perms && !control) {
    return <LoadingBlock text="正在读取权限与 Hub 控制面配置…" />;
  }

  return (
    <div className="space-y-5">
      <SectionHeader
        title="权限策略与控制面"
        subtitle="配置 Antigravity Hub 全局审批预设、工具白/黑名单、插件授权与 AI Credits 偏好"
        actions={
          <button
            type="button"
            onClick={() => void load()}
            className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          >
            <RefreshCw className="h-3.5 w-3.5" />
            刷新
          </button>
        }
      />

      {perms && (
        <>
          {!perms.hubConnected && (
            <div className="rounded-2xl border border-[var(--warning)]/40 bg-[var(--warning-soft)] px-4 py-3 text-xs text-[var(--warning)]">
              当前 Antigravity Hub 未在线，权限修改需等 Hub 启动连接后生效。
            </div>
          )}

          {/* Global Permission Presets */}
          <div className="luminous-glass space-y-3 rounded-2xl p-4">
            <h3 className="text-sm font-semibold text-[var(--fg-primary)]">全局权限预设</h3>
            <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
              {perms.availablePresets.map((opt) => {
                const active = perms.globalPreset === opt.id;
                return (
                  <button
                    key={opt.id}
                    type="button"
                    disabled={!perms.hubConnected || saving}
                    onClick={async () => {
                      setSaving(true);
                      try {
                        const updated = await api.updateAgyPermissions({ globalPreset: opt.id });
                        setPerms(updated);
                        onNotify(`已切换全局权限预设为「${opt.label}」`);
                      } catch (err) {
                        onNotify(err instanceof Error ? err.message : "更新权限预设失败", "err");
                      } finally {
                        setSaving(false);
                      }
                    }}
                    className={`flex flex-col items-start gap-1 rounded-xl border p-3 text-left transition disabled:opacity-50 ${
                      active
                        ? "border-[var(--accent-border)] bg-[var(--accent-soft)]"
                        : "border-[var(--border-subtle)] bg-[var(--bg-card)] hover:border-[var(--border-strong)]"
                    }`}
                  >
                    <div className="flex w-full items-center justify-between text-xs font-semibold text-[var(--fg-primary)]">
                      <span>{opt.label}</span>
                      {active && <Check className="h-3.5 w-3.5 text-[var(--accent)]" />}
                    </div>
                    <p className="text-[11.5px] text-[var(--fg-muted)]">{opt.description}</p>
                  </button>
                );
              })}
            </div>
          </div>

          {/* Artifact Review Mode */}
          {perms.availableArtifactReviewModes && perms.availableArtifactReviewModes.length > 0 && (
            <div className="luminous-glass space-y-2.5 rounded-2xl p-4 text-xs">
              <h3 className="text-sm font-semibold text-[var(--fg-primary)]">计划 / 产物审阅模式</h3>
              <div className="grid grid-cols-1 gap-2 sm:grid-cols-3">
                {perms.availableArtifactReviewModes.map((mode) => {
                  const active = perms.artifactReviewMode === mode.id;
                  return (
                    <button
                      key={mode.id}
                      type="button"
                      disabled={!perms.hubConnected || saving}
                      onClick={async () => {
                        setSaving(true);
                        try {
                          const updated = await api.updateAgyPermissions({ artifactReviewMode: mode.id });
                          setPerms(updated);
                          onNotify(`产物审阅模式已切换为「${mode.label}」`);
                        } catch (err) {
                          onNotify(err instanceof Error ? err.message : "更新失败", "err");
                        } finally {
                          setSaving(false);
                        }
                      }}
                      className={`w-full rounded-xl border px-3 py-2 text-left transition ${
                        active
                          ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                          : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
                      }`}
                    >
                      <div className="font-medium">{mode.label}</div>
                      <div className="text-[10.5px] opacity-80">{mode.description}</div>
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          {/* Fine-grained Allow / Ask / Deny Rules */}
          <div className="luminous-glass space-y-3 rounded-2xl p-4 text-xs">
            <div className="flex items-center justify-between">
              <div>
                <h3 className="text-sm font-semibold text-[var(--fg-primary)]">精细规则名单（每行一条）</h3>
                <p className="text-[11px] text-[var(--fg-muted)]">控制特定命令或工具自动放行、每次询问或直接拒绝</p>
              </div>
              <button
                type="button"
                disabled={!perms.hubConnected || saving}
                onClick={async () => {
                  setSaving(true);
                  try {
                    const updated = await api.updateAgyPermissions({
                      grants: {
                        allow: parseLines(allowText),
                        ask: parseLines(askText),
                        deny: parseLines(denyText),
                      },
                    });
                    setPerms(updated);
                    onNotify("已保存精细权限名单");
                  } catch (err) {
                    onNotify(err instanceof Error ? err.message : "保存失败", "err");
                  } finally {
                    setSaving(false);
                  }
                }}
                className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3 py-1.5 font-medium text-white disabled:opacity-50"
              >
                <Save className="h-3.5 w-3.5" />
                保存名单
              </button>
            </div>

            <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
              <label className="space-y-1">
                <span className="font-medium text-[var(--success)]">允许放行 (Allow)</span>
                <textarea
                  rows={4}
                  value={allowText}
                  onChange={(e) => setAllowText(e.target.value)}
                  placeholder="例如：git status"
                  className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-code)] p-2.5 font-mono-tabular text-[11.5px] text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
                />
              </label>
              <label className="space-y-1">
                <span className="font-medium text-[var(--warning)]">每次询问 (Ask)</span>
                <textarea
                  rows={4}
                  value={askText}
                  onChange={(e) => setAskText(e.target.value)}
                  placeholder="例如：git push"
                  className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-code)] p-2.5 font-mono-tabular text-[11.5px] text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
                />
              </label>
              <label className="space-y-1">
                <span className="font-medium text-[var(--danger)]">禁止执行 (Deny)</span>
                <textarea
                  rows={4}
                  value={denyText}
                  onChange={(e) => setDenyText(e.target.value)}
                  placeholder="例如：rm -rf /"
                  className="w-full rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-code)] p-2.5 font-mono-tabular text-[11.5px] text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
                />
              </label>
            </div>
          </div>

          {/* Plugin Grants */}
          {perms.pluginGrants.length > 0 && (
            <div className="luminous-glass space-y-2.5 rounded-2xl p-4 text-xs">
              <h3 className="text-sm font-semibold text-[var(--fg-primary)]">
                已授予的插件权限 ({perms.pluginGrants.length})
              </h3>
              <div className="space-y-1.5">
                {perms.pluginGrants.map((g) => (
                  <div
                    key={g.id}
                    className="flex items-center justify-between gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2"
                  >
                    <div className="min-w-0">
                      <div className="font-medium text-[var(--fg-primary)]">{g.pluginName}</div>
                      <div className="truncate text-[11px] text-[var(--fg-muted)]">
                        {g.scope} · {g.description}
                      </div>
                    </div>
                    <button
                      type="button"
                      onClick={async () => {
                        try {
                          const next = await api.revokePluginGrant({
                            grantId: g.id,
                            pluginName: g.pluginName,
                            scope: g.scope,
                          });
                          setPerms(next);
                          onNotify(`已撤销 ${g.pluginName} 授权`);
                        } catch (err) {
                          onNotify(err instanceof Error ? err.message : "撤销失败", "err");
                        }
                      }}
                      className="shrink-0 rounded-lg border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-2.5 py-1 text-[11px] text-[var(--danger)]"
                    >
                      撤销
                    </button>
                  </div>
                ))}
              </div>
            </div>
          )}
        </>
      )}

      {/* Hub Control Plane Preferences */}
      {control && (
        <div className="luminous-glass space-y-3.5 rounded-2xl p-4 text-xs">
          <div className="flex items-center justify-between">
            <div>
              <h3 className="text-sm font-semibold text-[var(--fg-primary)]">Hub 控制面偏好</h3>
              <p className="text-[11px] text-[var(--fg-muted)]">
                {control.planName ? `当前方案：${control.planName}` : "AI Credits、回复语言与排队投递策略"}
              </p>
            </div>
            {control.availableCreditsCount > 0 && (
              <span className="rounded-full bg-[var(--accent-soft)] px-2.5 py-1 font-mono-tabular text-[11px] font-medium text-[var(--accent)]">
                Credits: {control.availableCreditsCount.toLocaleString()}
              </span>
            )}
          </div>

          <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
            <div className="flex items-center justify-between rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2.5">
              <div>
                <div className="font-medium text-[var(--fg-primary)]">启用 AI Credits</div>
                <div className="text-[10.5px] text-[var(--fg-muted)]">配额不足时按量抵扣</div>
              </div>
              <button
                type="button"
                disabled={!control.hubConnected}
                onClick={async () => {
                  try {
                    const next = await api.updateHubControlPlane({
                      useAiCredits: !control.settings.useAiCredits,
                    });
                    setControl(next);
                    onNotify("已更新 AI Credits 开关");
                  } catch (err) {
                    onNotify(err instanceof Error ? err.message : "更新失败", "err");
                  }
                }}
                className={`rounded-lg px-2.5 py-1 font-medium ${
                  control.settings.useAiCredits
                    ? "bg-[var(--accent)] text-white"
                    : "bg-[var(--bg-card-alt)] text-[var(--fg-muted)]"
                }`}
              >
                {control.settings.useAiCredits ? "已开启" : "已关闭"}
              </button>
            </div>

            <label className="space-y-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2">
              <span className="text-[11px] text-[var(--fg-muted)]">默认回复语言</span>
              <select
                disabled={!control.hubConnected}
                value={control.settings.responseLanguage}
                onChange={async (e) => {
                  try {
                    const next = await api.updateHubControlPlane({ responseLanguage: e.target.value });
                    setControl(next);
                    onNotify("已更新默认回复语言");
                  } catch (err) {
                    onNotify(err instanceof Error ? err.message : "更新失败", "err");
                  }
                }}
                className="w-full bg-transparent text-xs font-medium text-[var(--fg-primary)] outline-none"
              >
                {control.supportedLanguages.map((l) => (
                  <option key={l.code} value={l.code}>
                    {l.label}
                  </option>
                ))}
              </select>
            </label>

            <label className="space-y-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2">
              <span className="text-[11px] text-[var(--fg-muted)]">运行中消息投递策略</span>
              <select
                disabled={!control.hubConnected}
                value={control.settings.queuedMessageDeliveryStrategy}
                onChange={async (e) => {
                  try {
                    const next = await api.updateHubControlPlane({
                      queuedMessageDeliveryStrategy: e.target.value,
                    });
                    setControl(next);
                    onNotify("已更新排队消息策略");
                  } catch (err) {
                    onNotify(err instanceof Error ? err.message : "更新失败", "err");
                  }
                }}
                className="w-full bg-transparent text-xs font-medium text-[var(--fg-primary)] outline-none"
              >
                <option value="queue">排队等待本轮结束 (Queue)</option>
                <option value="steer">立即插话引导 (Steer)</option>
              </select>
            </label>
          </div>
        </div>
      )}
    </div>
  );
}

// ============================================================================
// 4. Antigravity 能力中心（Runtime / MCP / Plugins / Rules & Skills / Storage）
// ============================================================================

function AntigravityCenterPanel({
  api,
  onNotify,
}: {
  api: ApsisApiClient;
  onNotify: (text: string, kind?: "ok" | "err") => void;
}) {
  const [subTab, setSubTab] = useState<"mcp" | "plugins" | "customizations" | "storage">("mcp");
  const [runtime, setRuntime] = useState<AntigravityRuntimeResponse | null>(null);
  const [caps, setCaps] = useState<AgyCapabilitiesOverview | null>(null);
  const [loading, setLoading] = useState(true);
  const [busyKey, setBusyKey] = useState<string | null>(null);

  const [showAddMcp, setShowAddMcp] = useState(false);
  const [mcpName, setMcpName] = useState("");
  const [mcpTransport, setMcpTransport] = useState<"stdio" | "http">("stdio");
  const [mcpCmd, setMcpCmd] = useState("");
  const [mcpArgs, setMcpArgs] = useState("");

  const [custFilter, setCustFilter] = useState<"all" | "rule" | "skill" | "hook" | "agent">("all");
  const [editingCust, setEditingCust] = useState<AgyCustomizationContent | null>(null);
  const [editDraft, setEditDraft] = useState("");
  const [reclaimPreview, setReclaimPreview] = useState<string | null>(null);

  const load = useCallback(
    async (force = false) => {
      setLoading(true);
      try {
        const [rt, cap] = await Promise.all([
          api.getAgyRuntime().catch(() => null),
          api.getAgyCapabilities(force).catch(() => null),
        ]);
        if (rt) setRuntime(rt);
        if (cap) setCaps(cap);
      } finally {
        setLoading(false);
      }
    },
    [api],
  );

  useEffect(() => {
    void load(false);
  }, [load]);

  const installPhase = runtime?.runtime.install?.phase ?? runtime?.runtime.installStage ?? null;
  const isInstallingRuntime = Boolean(
    runtime?.runtime.installing ||
      (installPhase && !["idle", "done", "completed", "error", "failed", "cancelled"].includes(installPhase)),
  );
  useEffect(() => {
    if (!isInstallingRuntime) return;
    const timer = window.setInterval(() => {
      void api
        .getAgyRuntime()
        .then((res) => setRuntime(res))
        .catch(() => null);
    }, 2000);
    return () => window.clearInterval(timer);
  }, [api, isInstallingRuntime]);

  if (loading && !caps && !runtime) {
    return <LoadingBlock text="正在扫描 Antigravity 运行时、MCP、插件与规则…" />;
  }

  const filteredCusts = (caps?.customizations ?? []).filter(
    (c) => custFilter === "all" || c.kind === custFilter,
  );

  return (
    <div className="space-y-4">
      <SectionHeader
        title="Antigravity 能力中心"
        subtitle="托管运行时版本、MCP 服务开关、插件生态、Rules/Skills 编辑与会话磁盘回收"
        actions={
          <button
            type="button"
            disabled={loading}
            onClick={() => void load(true)}
            className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          >
            <RefreshCw className={`h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} />
            刷新扫描
          </button>
        }
      />

      {/* Managed Runtime Status Card */}
      <div className="luminous-glass flex flex-col justify-between gap-3 rounded-2xl p-4 text-xs sm:flex-row sm:items-center">
        <div className="space-y-1">
          <div className="flex flex-wrap items-center gap-2">
            <span
              className={`h-2 w-2 rounded-full ${
                caps?.hubConnected ? "bg-[var(--success)]" : "bg-[var(--warning)]"
              }`}
            />
            <span className="text-sm font-semibold text-[var(--fg-primary)]">
              Antigravity CLI{" "}
              {caps?.cliVersion ||
                runtime?.runtime.activeVersion ||
                runtime?.runtime.managedVersion ||
                runtime?.runtime.version ||
                "未检测到版本"}
            </span>
            <span className="rounded-md bg-[var(--bg-card-alt)] px-2 py-0.5 text-[10.5px] text-[var(--fg-secondary)]">
              {caps?.hubConnected ? "Hub 控制面在线" : "离线扫描模式"}
            </span>
            {isInstallingRuntime && (
              <span className="rounded-md bg-[var(--accent-soft)] px-2 py-0.5 font-mono-tabular text-[10.5px] text-[var(--accent)]">
                安装中 {runtime?.runtime.install?.percent ?? runtime?.runtime.installProgress ?? 0}%
              </span>
            )}
            {runtime?.runtime.updateAvailable && runtime.runtime.latestVersion && (
              <span className="rounded-md bg-[var(--accent-soft)] px-2 py-0.5 font-mono-tabular text-[10.5px] text-[var(--accent)]">
                可更新 → {runtime.runtime.latestVersion}
              </span>
            )}
          </div>
          <div className="font-mono-tabular text-[11px] text-[var(--fg-muted)]">
            {runtime?.runtime.executablePath || runtime?.runtime.binaryPath || caps?.homePath}
          </div>
        </div>
        <div className="flex shrink-0 items-center gap-2">
          <button
            type="button"
            disabled={busyKey === "__check_rt__"}
            onClick={async () => {
              setBusyKey("__check_rt__");
              try {
                const res = await api.checkAgyRuntimeUpdate();
                setRuntime(res);
                onNotify(
                  res.runtime.updateAvailable
                    ? `发现新版本 ${res.runtime.latestVersion}`
                    : "当前已是最新 Antigravity 版本",
                );
              } catch (err) {
                onNotify(err instanceof Error ? err.message : "检查更新失败", "err");
              } finally {
                setBusyKey(null);
              }
            }}
            className="rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          >
            检查更新
          </button>
          {(runtime?.runtime.updateAvailable || runtime?.runtime.installed === false) && (
            <button
              type="button"
              disabled={isInstallingRuntime}
              onClick={async () => {
                try {
                  const res = await api.installAgyRuntime(Boolean(runtime?.runtime.installed));
                  setRuntime(res);
                  onNotify(runtime?.runtime.installed ? "已启动后台更新任务" : "已启动后台安装任务");
                } catch (err) {
                  onNotify(err instanceof Error ? err.message : "启动安装/更新失败", "err");
                }
              }}
              className="rounded-xl bg-[var(--accent)] px-3 py-1.5 font-medium text-white disabled:opacity-50"
            >
              {isInstallingRuntime ? "安装中…" : runtime?.runtime.installed ? "立即更新" : "一键安装"}
            </button>
          )}
        </div>
      </div>

      {/* Sub-Tabs */}
      <div className="flex flex-wrap gap-1.5 text-xs">
        {(
          [
            ["mcp", `MCP 服务 (${caps?.mcpServers.length ?? 0})`, Plug],
            ["plugins", `插件 (${caps?.plugins.length ?? 0})`, Puzzle],
            ["customizations", `规则与技能 (${caps?.customizations.length ?? 0})`, FileCode2],
            ["storage", "存储与回收", HardDrive],
          ] as const
        ).map(([id, label, Icon]) => (
          <button
            key={id}
            type="button"
            onClick={() => setSubTab(id)}
            className={`inline-flex items-center gap-1.5 rounded-xl border px-3 py-1.5 font-medium transition ${
              subTab === id
                ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-secondary)]"
            }`}
          >
            <Icon className="h-3.5 w-3.5" />
            {label}
          </button>
        ))}
      </div>

      {/* MCP Servers */}
      {subTab === "mcp" && (
        <div className="space-y-3">
          <div className="flex justify-end">
            <button
              type="button"
              onClick={() => setShowAddMcp((v) => !v)}
              className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent-soft)] px-3 py-1.5 text-xs font-medium text-[var(--accent)]"
            >
              <Plus className="h-3.5 w-3.5" />
              新增 MCP 服务
            </button>
          </div>

          {showAddMcp && (
            <div className="luminous-glass space-y-3 rounded-2xl p-4 text-xs">
              <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
                <input
                  type="text"
                  value={mcpName}
                  onChange={(e) => setMcpName(e.target.value)}
                  placeholder="服务名（例如：github-mcp）"
                  className="rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
                />
                <select
                  value={mcpTransport}
                  onChange={(e) => setMcpTransport(e.target.value as "stdio" | "http")}
                  className="rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 text-xs text-[var(--fg-primary)] outline-none"
                >
                  <option value="stdio">stdio（本地命令）</option>
                  <option value="http">http（远程端点 URL）</option>
                </select>
                <input
                  type="text"
                  value={mcpCmd}
                  onChange={(e) => setMcpCmd(e.target.value)}
                  placeholder={mcpTransport === "stdio" ? "命令（如 npx）" : "https://..."}
                  className="rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 font-mono-tabular text-xs text-[var(--fg-primary)] outline-none"
                />
                {mcpTransport === "stdio" && (
                  <input
                    type="text"
                    value={mcpArgs}
                    onChange={(e) => setMcpArgs(e.target.value)}
                    placeholder="参数（空格分隔，如 -y @modelcontextprotocol/server-xxx）"
                    className="rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-2 font-mono-tabular text-xs text-[var(--fg-primary)] outline-none"
                  />
                )}
              </div>
              <div className="flex justify-end gap-2">
                <button
                  type="button"
                  onClick={() => setShowAddMcp(false)}
                  className="rounded-xl border border-[var(--border-subtle)] px-3 py-1.5 text-[var(--fg-secondary)]"
                >
                  取消
                </button>
                <button
                  type="button"
                  onClick={async () => {
                    if (!mcpName.trim() || !mcpCmd.trim()) return;
                    try {
                      await api.addAgyMcpServer({
                        name: mcpName.trim(),
                        transport: mcpTransport,
                        commandOrUrl: mcpCmd.trim(),
                        args: mcpArgs.trim() ? mcpArgs.trim().split(/\s+/) : undefined,
                      });
                      setShowAddMcp(false);
                      setMcpName("");
                      setMcpCmd("");
                      setMcpArgs("");
                      await load(true);
                      onNotify("已添加 MCP 服务");
                    } catch (err) {
                      onNotify(err instanceof Error ? err.message : "添加失败", "err");
                    }
                  }}
                  className="rounded-xl bg-[var(--accent)] px-3.5 py-1.5 font-medium text-white"
                >
                  添加
                </button>
              </div>
            </div>
          )}

          <div className="space-y-2">
            {(caps?.mcpServers ?? []).map((srv) => (
              <div
                key={`${srv.source}:${srv.name}`}
                className="luminous-glass flex flex-col justify-between gap-2.5 rounded-2xl p-3.5 text-xs sm:flex-row sm:items-center"
              >
                <div className="min-w-0 space-y-1">
                  <div className="flex flex-wrap items-center gap-2">
                    <span
                      className={`h-2 w-2 rounded-full ${
                        srv.runtimeStatus === "ready"
                          ? "bg-[var(--success)]"
                          : srv.runtimeStatus === "error"
                            ? "bg-[var(--danger)]"
                            : srv.enabled
                              ? "bg-[var(--accent)]"
                              : "bg-[var(--fg-muted)]"
                      }`}
                    />
                    <span className="text-sm font-semibold text-[var(--fg-primary)]">{srv.name}</span>
                    <span className="rounded bg-[var(--bg-card-alt)] px-1.5 py-0.5 font-mono-tabular text-[10px] uppercase text-[var(--fg-muted)]">
                      {srv.transport}
                    </span>
                    {typeof srv.toolsCount === "number" && (
                      <span className="rounded bg-[var(--bg-card-alt)] px-1.5 py-0.5 font-mono-tabular text-[10px] text-[var(--fg-secondary)]">
                        {srv.toolsCount} tools
                      </span>
                    )}
                  </div>
                  <div className="truncate font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                    {srv.commandOrUrl} {srv.args.join(" ")}
                  </div>
                </div>

                <div className="flex shrink-0 items-center gap-1.5">
                  <button
                    type="button"
                    disabled={busyKey === `mcp:${srv.name}`}
                    onClick={async () => {
                      setBusyKey(`mcp:${srv.name}`);
                      try {
                        await api.toggleAgyMcpServer(srv.name, !srv.enabled, srv.hubServerName);
                        await load(true);
                        onNotify(`已${srv.enabled ? "停用" : "启用"} MCP「${srv.name}」`);
                      } catch (err) {
                        onNotify(err instanceof Error ? err.message : "切换失败", "err");
                      } finally {
                        setBusyKey(null);
                      }
                    }}
                    className={`rounded-xl border px-3 py-1.5 font-medium ${
                      srv.enabled
                        ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                        : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-muted)]"
                    }`}
                  >
                    {srv.enabled ? "已启用" : "已停用"}
                  </button>
                  {!srv.readOnly && (
                    <button
                      type="button"
                      onClick={async () => {
                        if (!(await appConfirm(`确认移除 MCP 服务「${srv.name}」？`))) return;
                        try {
                          await api.removeAgyMcpServer(srv.name);
                          await load(true);
                          onNotify(`已移除 MCP「${srv.name}」`);
                        } catch (err) {
                          onNotify(err instanceof Error ? err.message : "移除失败", "err");
                        }
                      }}
                      className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-1.5 text-[var(--fg-muted)] hover:text-[var(--danger)]"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  )}
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* Plugins */}
      {subTab === "plugins" && (
        <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2">
          {(caps?.plugins ?? []).map((p) => (
            <div key={p.name} className="luminous-glass flex flex-col justify-between gap-3 rounded-2xl p-4 text-xs">
              <div className="space-y-1">
                <div className="flex items-center justify-between gap-2">
                  <span className="truncate text-sm font-semibold text-[var(--fg-primary)]">
                    {p.displayName || p.name}
                  </span>
                  <span className="shrink-0 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                    v{p.version}
                  </span>
                </div>
                {p.description && <p className="line-clamp-2 text-[11.5px] text-[var(--fg-secondary)]">{p.description}</p>}
                <div className="flex flex-wrap gap-1.5 pt-1 text-[10.5px] text-[var(--fg-muted)]">
                  {p.skills.length > 0 && <span>{p.skills.length} Skills</span>}
                  {p.rules.length > 0 && <span>{p.rules.length} Rules</span>}
                  {p.mcpServers.length > 0 && <span>{p.mcpServers.length} MCP</span>}
                  {p.hooks.length > 0 && <span>{p.hooks.length} Hooks</span>}
                </div>
              </div>
              <div className="flex items-center justify-between border-t border-[var(--border-subtle)] pt-2.5">
                <span className="text-[11px] text-[var(--fg-muted)]">{p.source}</span>
                <button
                  type="button"
                  disabled={busyKey === `plg:${p.name}`}
                  onClick={async () => {
                    setBusyKey(`plg:${p.name}`);
                    try {
                      await api.toggleAgyPlugin(p.name, !p.enabled);
                      await load(true);
                      onNotify(`已${p.enabled ? "停用" : "启用"}插件「${p.displayName || p.name}」`);
                    } catch (err) {
                      onNotify(err instanceof Error ? err.message : "切换插件失败", "err");
                    } finally {
                      setBusyKey(null);
                    }
                  }}
                  className={`rounded-xl border px-3 py-1 font-medium ${
                    p.enabled
                      ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-muted)]"
                  }`}
                >
                  {p.enabled ? "已启用" : "已停用"}
                </button>
              </div>
            </div>
          ))}
        </div>
      )}

      {/* Rules & Skills */}
      {subTab === "customizations" && (
        <div className="space-y-3 text-xs">
          <div className="flex flex-wrap gap-1.5">
            {(["all", "rule", "skill", "hook", "agent"] as const).map((k) => (
              <button
                key={k}
                type="button"
                onClick={() => setCustFilter(k)}
                className={`rounded-lg px-2.5 py-1 font-medium ${
                  custFilter === k ? "bg-[var(--accent-soft)] text-[var(--accent)]" : "bg-[var(--bg-card)] text-[var(--fg-muted)]"
                }`}
              >
                {k === "all" ? "全部" : k.toUpperCase()}
              </button>
            ))}
          </div>

          <div className="space-y-1.5">
            {filteredCusts.slice(0, 60).map((item) => (
              <button
                key={item.path}
                type="button"
                onClick={async () => {
                  try {
                    const content = await api.readAgyCustomization(item.path);
                    setEditingCust(content);
                    setEditDraft(content.content);
                  } catch (err) {
                    onNotify(err instanceof Error ? err.message : "读取文件失败", "err");
                  }
                }}
                className="flex w-full items-center justify-between gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3.5 py-2.5 text-left transition hover:border-[var(--accent-border)]"
              >
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="truncate font-medium text-[var(--fg-primary)]">{item.name}</span>
                    <span className="rounded bg-[var(--bg-card-alt)] px-1.5 py-0.5 text-[10px] uppercase text-[var(--fg-muted)]">
                      {item.kind}
                    </span>
                    <span className="rounded bg-[var(--bg-card-alt)] px-1.5 py-0.5 text-[10px] text-[var(--fg-muted)]">
                      {item.scope}
                    </span>
                  </div>
                  {item.description && (
                    <div className="mt-0.5 truncate text-[11px] text-[var(--fg-muted)]">{item.description}</div>
                  )}
                </div>
                <span className="shrink-0 font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                  {formatBytes(item.sizeBytes)}
                </span>
              </button>
            ))}
          </div>
        </div>
      )}

      {/* Storage & Reclaim */}
      {subTab === "storage" && caps?.storage && (
        <div className="luminous-glass space-y-4 rounded-2xl p-4 text-xs">
          <div className="grid grid-cols-3 gap-2.5">
            <MiniStat label="磁盘占用" value={formatBytes(caps.storage.totalBytes)} />
            <MiniStat label="主会话数" value={String(caps.storage.conversationCount)} />
            <MiniStat label="子代理目录" value={String(caps.storage.subagentCount)} />
          </div>
          <div className="flex flex-wrap items-center gap-2">
            <button
              type="button"
              onClick={async () => {
                try {
                  const res = await api.runAgyStorageReclaim(true);
                  setReclaimPreview(JSON.stringify(res, null, 2));
                } catch (err) {
                  onNotify(err instanceof Error ? err.message : "预检失败", "err");
                }
              }}
              className="rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
            >
              回收预检 (Dry Run)
            </button>
            <button
              type="button"
              onClick={async () => {
                if (!(await appConfirm("确认按当前回收策略清理超期旧会话与孤立缓存？"))) return;
                try {
                  const res = await api.runAgyStorageReclaim(false);
                  setReclaimPreview(JSON.stringify(res, null, 2));
                  await load(true);
                  onNotify("旧会话存储回收完成");
                } catch (err) {
                  onNotify(err instanceof Error ? err.message : "回收失败", "err");
                }
              }}
              className="rounded-xl bg-[var(--accent)] px-3 py-1.5 font-medium text-white"
            >
              执行回收
            </button>
          </div>
          {reclaimPreview && (
            <pre className="max-h-48 overflow-auto rounded-xl bg-[var(--bg-code)] p-3 font-mono-tabular text-[11px] text-[var(--fg-secondary)]">
              {reclaimPreview}
            </pre>
          )}
        </div>
      )}

      {/* Customization Viewer / Editor Modal */}
      {editingCust && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/55 p-4 backdrop-blur-xs"
          onClick={() => setEditingCust(null)}
        >
          <div
            className="luminous-glass animate-bloom flex max-h-[85dvh] w-full max-w-2xl flex-col rounded-2xl p-4 shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="mb-2 flex items-center justify-between gap-2">
              <div className="min-w-0">
                <div className="truncate text-sm font-semibold">{editingCust.name}</div>
                <div className="truncate font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                  {editingCust.path}
                </div>
              </div>
              <button type="button" onClick={() => setEditingCust(null)} className="text-[var(--fg-muted)]">
                <X className="h-4 w-4" />
              </button>
            </div>
            {editingCust.truncated && (
              <div className="mb-2 rounded-xl border border-[var(--warning)]/40 bg-[var(--warning-soft)] px-3 py-1.5 text-[11.5px] text-[var(--warning)]">
                文件超过 256 KB，当前内容已截断；为防止覆盖丢失原文件，已自动锁定为只读，请在宿主机编辑器中修改。
              </div>
            )}
            <textarea
              readOnly={!editingCust.editable || editingCust.truncated}
              value={editDraft}
              onChange={(e) => setEditDraft(e.target.value)}
              rows={16}
              className="min-h-0 flex-1 resize-none rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-code)] p-3 font-mono-tabular text-xs leading-relaxed text-[var(--fg-primary)] outline-none"
            />
            <div className="mt-3 flex items-center justify-between text-xs">
              <span className="text-[var(--fg-muted)]">
                {editingCust.truncated
                  ? "已截断（只读保护）"
                  : editingCust.editable
                    ? "可编辑文件"
                    : "只读（插件或内置定义）"}
              </span>
              {editingCust.editable && !editingCust.truncated && (
                <button
                  type="button"
                  onClick={async () => {
                    try {
                      await api.saveAgyCustomization(editingCust.path, editDraft);
                      setEditingCust(null);
                      onNotify("已保存规则/技能文件");
                    } catch (err) {
                      onNotify(err instanceof Error ? err.message : "保存失败", "err");
                    }
                  }}
                  className="inline-flex items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3.5 py-1.5 font-medium text-white"
                >
                  <Save className="h-3.5 w-3.5" />
                  保存修改
                </button>
              )}
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

// ============================================================================
// 5. 宿主机、VCS 平台凭证与环境体检
// ============================================================================

function SystemHostPanel({
  api,
  onNotify,
}: {
  api: ApsisApiClient;
  onNotify: (text: string, kind?: "ok" | "err") => void;
}) {
  const [host, setHost] = useState<HostStatusResponse | null>(null);
  const [dbStats, setDbStats] = useState<DatabaseStatsResponse | null>(null);
  const [dbUnavailable, setDbUnavailable] = useState(false);
  const [dbRetentionDays, setDbRetentionDays] = useState<number>(7);
  const [dbCompacting, setDbCompacting] = useState<"incremental" | "vacuum" | "fts" | null>(null);
  const [lastCompactSummary, setLastCompactSummary] = useState<{
    beforeBytes: number;
    afterBytes: number;
    res: DatabaseCompactResponse["result"];
  } | null>(null);
  const [vcs, setVcs] = useState<VcsProviderStatus[]>([]);
  const [doctor, setDoctor] = useState<DoctorReport | null>(null);
  const [procs, setProcs] = useState<ProcessReportResponse | null>(null);
  const [devices, setDevices] = useState<DeviceRecord[]>([]);
  const [pendingJoins, setPendingJoins] = useState<DeviceJoinRequest[]>([]);
  const [currentDeviceId, setCurrentDeviceId] = useState<string | null>(null);
  const [deviceBusyId, setDeviceBusyId] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [runningDoctor, setRunningDoctor] = useState(false);
  const [tokenInputs, setTokenInputs] = useState<Record<string, string>>({});
  const [hostInputs, setHostInputs] = useState<Record<string, string>>({});

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const [h, dbS, v, d, p, dev] = await Promise.all([
        api.getHostStatus().catch(() => null),
        api.getDatabaseStats().catch(() => null),
        api.getVcsProviders().catch(() => null),
        api.getDoctorReport().catch(() => null),
        api.getProcessReport().catch(() => null),
        api.listDevices().catch(() => null),
      ]);
      if (h) setHost(h);
      if (dbS) {
        setDbStats(dbS);
        setDbUnavailable(false);
      } else {
        setDbUnavailable(true);
      }
      if (v) {
        setVcs(v.providers);
        const hMap: Record<string, string> = {};
        for (const item of v.providers) hMap[item.id] = item.host ?? "";
        setHostInputs(hMap);
      }
      if (d) setDoctor(d);
      if (p) setProcs(p);
      if (dev) {
        setCurrentDeviceId(dev.currentDeviceId);
        setDevices(dev.devices ?? []);
        setPendingJoins(dev.pendingRequests ?? []);
      }
    } finally {
      setLoading(false);
    }
  }, [api]);

  useEffect(() => {
    void load();
  }, [load]);

  if (loading && !host) {
    return <LoadingBlock text="正在读取宿主机状态、VCS 平台与环境体检…" />;
  }

  const memPct = host ? Math.round((host.memory.usedBytes / Math.max(1, host.memory.totalBytes)) * 100) : 0;

  return (
    <div className="space-y-5">
      <SectionHeader
        title="宿主机、VCS 与环境体检"
        subtitle="实时硬件负载、GitHub / GitLab / Forgejo 凭证、环境依赖体检与进程回收"
        actions={
          <button
            type="button"
            onClick={async () => {
              try {
                const res = await api.recycleIdleProcesses();
                onNotify(`已回收 ${res.recycledSessions ?? 0} 个空闲会话进程`);
                const p = await api.getProcessReport().catch(() => null);
                if (p) setProcs(p);
              } catch (err) {
                onNotify(err instanceof Error ? err.message : "回收进程失败", "err");
              }
            }}
            className="inline-flex items-center gap-1.5 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-3 py-1.5 text-xs text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          >
            <Activity className="h-3.5 w-3.5 text-[var(--accent)]" />
            回收空闲进程
          </button>
        }
      />

      {/* Host Status */}
      {host && (
        <div className="luminous-glass space-y-3 rounded-2xl p-4 text-xs">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <Cpu className="h-4 w-4 text-[var(--accent)]" />
              <span className="text-sm font-semibold text-[var(--fg-primary)]">{host.hostname}</span>
              <span className="rounded bg-[var(--bg-card-alt)] px-1.5 py-0.5 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                {host.platform}/{host.arch} · Node {host.nodeVersion}
              </span>
            </div>
            <span className="font-mono-tabular text-[11px] text-[var(--fg-muted)]">
              Daemon 运行 {Math.floor(host.daemonUptimeSeconds / 3600)}h {Math.floor((host.daemonUptimeSeconds % 3600) / 60)}m
            </span>
          </div>

          <div className="grid grid-cols-2 gap-2.5 sm:grid-cols-4">
            <MiniStat label="CPU 核心" value={`${host.cpuCount} 核`} />
            <MiniStat label="内存占用" value={`${memPct}%`} sub={formatBytes(host.memory.usedBytes)} />
            <MiniStat label="活跃项目 / 会话" value={`${host.projectsCount} / ${host.threadsCount}`} />
            <MiniStat
              label="已配对设备"
              value={`${host.devicesCount} 台`}
              sub={(() => {
                const count = procs?.totalSessions ?? procs?.totalActiveSessions ?? procs?.totalProcesses;
                return count != null ? `进程会话 ${count}` : undefined;
              })()}
            />
          </div>

          <div className="space-y-1">
            <div className="flex justify-between text-[11px] text-[var(--fg-muted)]">
              <span>内存使用率 ({formatBytes(host.memory.usedBytes)} / {formatBytes(host.memory.totalBytes)})</span>
              <span>Daemon RSS {formatBytes(host.memory.processRssBytes)}</span>
            </div>
            <div className="h-1.5 w-full overflow-hidden rounded-full bg-[var(--bg-card-alt)]">
              <div style={{ width: `${memPct}%` }} className="h-full rounded-full bg-[var(--accent)]" />
            </div>
          </div>

          {host.advertiseUrls.length > 0 && (
            <div className="flex flex-wrap gap-1.5 pt-1">
              {host.advertiseUrls.map((u) => (
                <span
                  key={u}
                  className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2 py-0.5 font-mono-tabular text-[11px] text-[var(--fg-secondary)]"
                >
                  {u}
                </span>
              ))}
            </div>
          )}
        </div>
      )}

      {/* SQLite Database Health & Compaction */}
      <div className="luminous-glass space-y-3 rounded-2xl p-4 text-xs">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex flex-wrap items-center gap-2">
            <Database className="h-4 w-4 text-[var(--accent)]" />
            <span className="text-sm font-semibold text-[var(--fg-primary)]">SQLite 数据库与存储瘦身</span>
            {dbStats && (
              <span
                className={`rounded-full px-2 py-0.5 font-mono-tabular text-[10.5px] font-medium ${
                  dbStats.stats.ftsHealthy
                    ? "bg-[var(--success-soft)] text-[var(--success)]"
                    : "bg-[var(--warning-soft)] text-[var(--warning)]"
                }`}
              >
                FTS5 {dbStats.stats.ftsVersion} · {dbStats.stats.ftsHealthy ? "正常" : "需重建"}
              </span>
            )}
          </div>
          <button
            type="button"
            disabled={dbCompacting !== null}
            onClick={async () => {
              try {
                const fresh = await api.getDatabaseStats();
                setDbStats(fresh);
                setDbUnavailable(false);
              } catch {
                setDbUnavailable(true);
                onNotify("读取数据库状态失败（确认 Daemon 已重启升级）", "err");
              }
            }}
            className="inline-flex items-center gap-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)] disabled:opacity-50"
          >
            <RefreshCw className="h-3 w-3" />
            刷新
          </button>
        </div>

        {dbStats ? (
          <>
            {(() => {
              const s = dbStats.stats;
              const totalBytes = dbStats.dbFileBytes + dbStats.walFileBytes;
              const uncompTotal =
                s.uncompressedToolCallCount + s.uncompressedThinkingCount + s.uncompressedArtifactVersionCount;
              const pendingOps = uncompTotal + s.stalePairingTokenCount;
              return (
                <>
                  <div className="grid grid-cols-2 gap-2.5 sm:grid-cols-4">
                    <MiniStat
                      label="磁盘占用 (DB+WAL)"
                      value={formatBytes(totalBytes)}
                      sub={`主库 ${formatBytes(dbStats.dbFileBytes)} · WAL ${formatBytes(dbStats.walFileBytes)}`}
                    />
                    <MiniStat
                      label="消息 / 产物"
                      value={`${s.messageCount} / ${s.artifactCount}`}
                      sub={`空闲页 ${s.freelistCount} 页`}
                    />
                    <MiniStat
                      label="可回收软删产物"
                      value={formatBytes(s.softDeletedArtifactBytes)}
                      sub={`${s.softDeletedArtifactCount} 个 (${s.softDeletedArtifactVersionCount} 版本)`}
                    />
                    <MiniStat
                      label="待压缩 / 过期令牌"
                      value={`${pendingOps} 项`}
                      sub={`未压缩 ${uncompTotal} · 过期配对码 ${s.stalePairingTokenCount}`}
                    />
                  </div>

                  <div className="flex flex-wrap items-center justify-between gap-2.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2.5">
                    <label className="flex items-center gap-2 text-[11.5px] text-[var(--fg-secondary)]">
                      <span className="shrink-0">软删产物保留</span>
                      <select
                        value={dbRetentionDays}
                        disabled={dbCompacting !== null}
                        onChange={(e) => setDbRetentionDays(Number(e.target.value))}
                        className="rounded-lg border border-[var(--border-strong)] bg-[var(--bg-card-alt)] px-2 py-1 font-mono-tabular text-[11px] text-[var(--fg-primary)] outline-none"
                      >
                        <option value={7}>保留 7 天（推荐）</option>
                        <option value={30}>保留 30 天</option>
                        <option value={0}>立即清空全部软删</option>
                      </select>
                    </label>

                    <div className="flex flex-wrap items-center gap-1.5">
                      {!s.ftsHealthy && (
                        <button
                          type="button"
                          disabled={dbCompacting !== null}
                          onClick={async () => {
                            setDbCompacting("fts");
                            const beforeBytes = dbStats.dbFileBytes + dbStats.walFileBytes;
                            try {
                              const out = await api.compactDatabase({
                                vacuum: false,
                                deletedArtifactRetentionDays: dbRetentionDays,
                                rebuildFts: true,
                              });
                              setDbStats({
                                dbFileBytes: out.dbFileBytes,
                                walFileBytes: out.walFileBytes,
                                shmFileBytes: out.shmFileBytes,
                                stats: out.stats,
                              });
                              setLastCompactSummary({
                                beforeBytes,
                                afterBytes: out.dbFileBytes + out.walFileBytes,
                                res: out.result,
                              });
                              onNotify("FTS5 索引已重建完成");
                            } catch (err) {
                              onNotify(err instanceof Error ? err.message : "重建 FTS5 失败", "err");
                            } finally {
                              setDbCompacting(null);
                            }
                          }}
                          className="inline-flex items-center gap-1 rounded-xl border border-[var(--warning)]/40 bg-[var(--warning-soft)] px-2.5 py-1.5 text-[11.5px] font-medium text-[var(--warning)] disabled:opacity-50"
                        >
                          {dbCompacting === "fts" ? (
                            <Loader2 className="h-3.5 w-3.5 animate-spin" />
                          ) : (
                            <RefreshCw className="h-3.5 w-3.5" />
                          )}
                          重建 FTS5
                        </button>
                      )}
                      <button
                        type="button"
                        disabled={dbCompacting !== null}
                        onClick={async () => {
                          setDbCompacting("incremental");
                          const beforeBytes = dbStats.dbFileBytes + dbStats.walFileBytes;
                          try {
                            const out = await api.compactDatabase({
                              vacuum: false,
                              deletedArtifactRetentionDays: dbRetentionDays,
                              purgePairingTokens: true,
                              purgeStaleRecords: true,
                            });
                            setDbStats({
                              dbFileBytes: out.dbFileBytes,
                              walFileBytes: out.walFileBytes,
                              shmFileBytes: out.shmFileBytes,
                              stats: out.stats,
                            });
                            setLastCompactSummary({
                              beforeBytes,
                              afterBytes: out.dbFileBytes + out.walFileBytes,
                              res: out.result,
                            });
                            const freed = Math.max(0, beforeBytes - (out.dbFileBytes + out.walFileBytes));
                            onNotify(
                              freed > 0
                                ? `增量瘦身完成，回收磁盘 ${formatBytes(freed)}`
                                : "增量瘦身与 WAL 截断已完成",
                            );
                          } catch (err) {
                            onNotify(err instanceof Error ? err.message : "增量瘦身失败", "err");
                          } finally {
                            setDbCompacting(null);
                          }
                        }}
                        className="inline-flex items-center gap-1 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card-alt)] px-3 py-1.5 text-[11.5px] font-medium text-[var(--fg-primary)] hover:border-[var(--accent-border)] disabled:opacity-50"
                      >
                        {dbCompacting === "incremental" ? (
                          <Loader2 className="h-3.5 w-3.5 animate-spin text-[var(--accent)]" />
                        ) : (
                          <Zap className="h-3.5 w-3.5 text-[var(--accent)]" />
                        )}
                        增量瘦身
                      </button>
                      <button
                        type="button"
                        disabled={dbCompacting !== null}
                        onClick={async () => {
                          const ok = await appConfirm(
                            dbRetentionDays === 0
                              ? "执行深度 VACUUM 并物理清空全部软删除产物？期间数据库将短暂独占 1 秒左右。"
                              : `执行深度 VACUUM 并清理 ${dbRetentionDays} 天前的软删除产物？期间数据库将短暂独占 1 秒左右。`,
                          );
                          if (!ok) return;
                          setDbCompacting("vacuum");
                          const beforeBytes = dbStats.dbFileBytes + dbStats.walFileBytes;
                          try {
                            const out = await api.compactDatabase({
                              vacuum: true,
                              deletedArtifactRetentionDays: dbRetentionDays,
                              purgePairingTokens: true,
                              purgeStaleRecords: true,
                            });
                            setDbStats({
                              dbFileBytes: out.dbFileBytes,
                              walFileBytes: out.walFileBytes,
                              shmFileBytes: out.shmFileBytes,
                              stats: out.stats,
                            });
                            setLastCompactSummary({
                              beforeBytes,
                              afterBytes: out.dbFileBytes + out.walFileBytes,
                              res: out.result,
                            });
                            const freed = Math.max(0, beforeBytes - (out.dbFileBytes + out.walFileBytes));
                            onNotify(
                              freed > 0
                                ? `深度 VACUUM 完成，共回收 ${formatBytes(freed)}`
                                : "深度 VACUUM 与 FTS5 重建已完成",
                            );
                          } catch (err) {
                            onNotify(err instanceof Error ? err.message : "深度 VACUUM 失败", "err");
                          } finally {
                            setDbCompacting(null);
                          }
                        }}
                        className="inline-flex items-center gap-1 rounded-xl bg-[var(--accent)] px-3 py-1.5 text-[11.5px] font-medium text-white disabled:opacity-50"
                      >
                        {dbCompacting === "vacuum" ? (
                          <Loader2 className="h-3.5 w-3.5 animate-spin" />
                        ) : (
                          <HardDrive className="h-3.5 w-3.5" />
                        )}
                        深度 VACUUM
                      </button>
                    </div>
                  </div>

                  {lastCompactSummary && (
                    <div className="rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)]/35 px-3 py-2 font-mono-tabular text-[11px] text-[var(--fg-secondary)]">
                      上次瘦身：{formatBytes(lastCompactSummary.beforeBytes)} → {formatBytes(lastCompactSummary.afterBytes)} · 压缩{" "}
                      {lastCompactSummary.res.compressedMessages +
                        lastCompactSummary.res.compressedThinking +
                        lastCompactSummary.res.compressedArtifacts}{" "}
                      条 · 清理软删产物 {lastCompactSummary.res.purgedArtifacts} 个 / 过期配对码{" "}
                      {lastCompactSummary.res.purgedPairingTokens} 条
                      {lastCompactSummary.res.vacuumed ? " · 已 VACUUM" : ""}
                      {lastCompactSummary.res.ftsRebuilt ? " · FTS5 已重建" : ""}
                    </div>
                  )}
                </>
              );
            })()}
          </>
        ) : (
          <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2.5 text-[11.5px] text-[var(--fg-muted)]">
            {dbUnavailable
              ? "当前运行中的宿主机 Daemon 尚未启用数据库统计接口（重启 keycode.service 后即可在此查看体积与一键瘦身）。"
              : "正在读取 SQLite 存储统计…"}
          </div>
        )}
      </div>

      {/* Trusted Devices & Join Approvals (Milestone 3) */}
      <div className="luminous-glass space-y-3 rounded-2xl p-4 text-xs">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div className="flex items-center gap-2">
            <Shield className="h-4 w-4 text-[var(--accent)]" />
            <span className="text-sm font-semibold text-[var(--fg-primary)]">受信任设备与入网审批</span>
            <span className="rounded-full bg-[var(--bg-card-alt)] px-2 py-0.5 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
              {devices.length} 台已授权
            </span>
            {pendingJoins.length > 0 && (
              <span className="rounded-full bg-[var(--warning-soft)] px-2 py-0.5 font-mono-tabular text-[10.5px] font-semibold text-[var(--warning)]">
                {pendingJoins.length} 待审批
              </span>
            )}
          </div>
          <button
            type="button"
            onClick={() => void load()}
            className="inline-flex items-center gap-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1 text-[var(--fg-secondary)] hover:text-[var(--fg-primary)]"
          >
            <RefreshCw className="h-3 w-3" />
            刷新
          </button>
        </div>

        {pendingJoins.length > 0 && (
          <div className="space-y-2 rounded-xl border border-[var(--accent-border)] bg-[var(--accent-soft)]/35 p-3">
            <div className="text-[11px] font-semibold text-[var(--accent)]">待审批新设备入网请求</div>
            {pendingJoins.map((req) => (
              <div
                key={req.id}
                className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2.5"
              >
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <span className="font-semibold text-[var(--fg-primary)]">{req.deviceLabel}</span>
                    <span className="rounded-md border border-[var(--accent-border)] bg-[var(--accent-soft)] px-2 py-0.5 font-mono-tabular text-[11px] font-bold tracking-wider text-[var(--accent)]">
                      {req.verificationCode}
                    </span>
                  </div>
                  <div className="mt-0.5 truncate text-[11px] text-[var(--fg-muted)]">
                    {req.clientPlatform} · {req.remoteIp} · {formatRelativeTime(req.createdAt)}
                  </div>
                </div>
                <div className="flex shrink-0 items-center gap-1.5">
                  <button
                    type="button"
                    disabled={deviceBusyId === req.id}
                    onClick={async () => {
                      setDeviceBusyId(req.id);
                      try {
                        const res = await api.denyDeviceJoin(req.id);
                        setPendingJoins(res.pendingRequests);
                        onNotify(`已拒绝「${req.deviceLabel}」入网`);
                      } catch (err) {
                        onNotify(err instanceof Error ? err.message : "操作失败", "err");
                      } finally {
                        setDeviceBusyId(null);
                      }
                    }}
                    className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-card-alt)] px-2.5 py-1 text-[11px] text-[var(--fg-secondary)] hover:text-[var(--danger)] disabled:opacity-50"
                  >
                    拒绝
                  </button>
                  <button
                    type="button"
                    disabled={deviceBusyId === req.id}
                    onClick={async () => {
                      setDeviceBusyId(req.id);
                      try {
                        const res = await api.approveDeviceJoin(req.id);
                        setPendingJoins(res.pendingRequests);
                        setDevices(res.devices);
                        onNotify(`已批准「${req.deviceLabel}」入网`);
                      } catch (err) {
                        onNotify(err instanceof Error ? err.message : "批准失败", "err");
                      } finally {
                        setDeviceBusyId(null);
                      }
                    }}
                    className="rounded-lg bg-[var(--accent)] px-3 py-1 text-[11px] font-medium text-white disabled:opacity-50"
                  >
                    批准入网
                  </button>
                </div>
              </div>
            ))}
          </div>
        )}

        {devices.length === 0 ? (
          <div className="py-3 text-center text-[var(--fg-muted)]">
            暂无已配对设备记录（或宿主机 Daemon 尚未升级到支持设备列表接口的版本）
          </div>
        ) : (
          <div className="space-y-1.5">
            {devices.map((dev) => {
              const isCurrent = dev.id === currentDeviceId;
              return (
                <div
                  key={dev.id}
                  className="flex items-center justify-between gap-2 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2"
                >
                  <div className="min-w-0">
                    <div className="flex items-center gap-1.5">
                      <span className="truncate font-medium text-[var(--fg-primary)]">{dev.label}</span>
                      {isCurrent && (
                        <span className="shrink-0 rounded-full bg-[var(--accent-soft)] px-2 py-px text-[10px] font-medium text-[var(--accent)]">
                          当前设备
                        </span>
                      )}
                    </div>
                    <div className="mt-0.5 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                      最近活跃 {formatRelativeTime(dev.lastSeenAt)} · 加入 {formatRelativeTime(dev.createdAt)}
                    </div>
                  </div>
                  {!isCurrent && (
                    <button
                      type="button"
                      disabled={deviceBusyId === dev.id}
                      onClick={async () => {
                        if (!(await appConfirm(`确定撤销设备「${dev.label}」的访问令牌？该设备将立即失去访问权限。`))) {
                          return;
                        }
                        setDeviceBusyId(dev.id);
                        try {
                          const res = await api.revokeDevice(dev.id);
                          setDevices(res.devices);
                          onNotify(`已撤销设备「${dev.label}」的授权`);
                        } catch (err) {
                          onNotify(err instanceof Error ? err.message : "撤销失败", "err");
                        } finally {
                          setDeviceBusyId(null);
                        }
                      }}
                      className="shrink-0 rounded-lg border border-[var(--danger)]/35 bg-[var(--danger-soft)] px-2.5 py-1 text-[11px] text-[var(--danger)] disabled:opacity-50"
                    >
                      撤销授权
                    </button>
                  )}
                </div>
              );
            })}
          </div>
        )}
      </div>

      {/* VCS Providers */}
      {vcs.length > 0 && (
        <div className="space-y-2.5">
          <div className="flex items-center gap-2 px-1 text-xs font-semibold text-[var(--fg-primary)]">
            <GitBranch className="h-3.5 w-3.5 text-[var(--accent)]" />
            版本控制平台凭证（PR &amp; Issues 收件箱）
          </div>
          {vcs.map((p) => (
            <div key={p.id} className="luminous-glass space-y-2.5 rounded-2xl p-4 text-xs">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-2">
                  <span
                    className={`h-2 w-2 rounded-full ${
                      p.authenticated ? "bg-[var(--success)]" : "bg-[var(--fg-muted)]"
                    }`}
                  />
                  <span className="text-sm font-semibold text-[var(--fg-primary)]">{p.name}</span>
                  <span className="text-[11px] text-[var(--fg-muted)]">{p.statusMessage}</span>
                </div>
                <button
                  type="button"
                  onClick={async () => {
                    try {
                      const res = await api.updateVcsProvider(p.id, { enabled: !p.enabled });
                      setVcs(res.providers);
                      onNotify(`已${p.enabled ? "停用" : "启用"} ${p.name}`);
                    } catch (err) {
                      onNotify(err instanceof Error ? err.message : "更新失败", "err");
                    }
                  }}
                  className={`rounded-xl border px-3 py-1 font-medium ${
                    p.enabled
                      ? "border-[var(--accent-border)] bg-[var(--accent-soft)] text-[var(--accent)]"
                      : "border-[var(--border-subtle)] bg-[var(--bg-card)] text-[var(--fg-muted)]"
                  }`}
                >
                  {p.enabled ? "已启用" : "未启用"}
                </button>
              </div>

              <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
                {p.supportsHost && (
                  <input
                    type="text"
                    value={hostInputs[p.id] ?? ""}
                    onChange={(e) => setHostInputs((prev) => ({ ...prev, [p.id]: e.target.value }))}
                    placeholder={`自定义域名（默认 ${p.defaultHost}）`}
                    className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-1.5 font-mono-tabular text-xs text-[var(--fg-primary)] outline-none"
                  />
                )}
                <div className="flex gap-1.5">
                  <input
                    type="password"
                    value={tokenInputs[p.id] ?? ""}
                    onChange={(e) => setTokenInputs((prev) => ({ ...prev, [p.id]: e.target.value }))}
                    placeholder={p.hasToken ? `已保存令牌 ${p.tokenPreview || "••••"}（输入新值覆盖）` : "输入 Personal Access Token…"}
                    className="flex-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-1.5 font-mono-tabular text-xs text-[var(--fg-primary)] outline-none"
                  />
                  <button
                    type="button"
                    onClick={async () => {
                      try {
                        const res = await api.updateVcsProvider(p.id, {
                          host: p.supportsHost ? (hostInputs[p.id]?.trim() || null) : undefined,
                          token: tokenInputs[p.id]?.trim() || undefined,
                        });
                        setVcs(res.providers);
                        setTokenInputs((prev) => ({ ...prev, [p.id]: "" }));
                        onNotify(`已保存 ${p.name} 凭证配置`);
                      } catch (err) {
                        onNotify(err instanceof Error ? err.message : "保存失败", "err");
                      }
                    }}
                    className="rounded-xl bg-[var(--accent)] px-3 py-1.5 font-medium text-white"
                  >
                    保存
                  </button>
                </div>
              </div>
            </div>
          ))}
        </div>
      )}

      {/* Doctor Report */}
      {doctor && (
        <div className="luminous-glass space-y-3 rounded-2xl p-4 text-xs">
          <div className="flex items-center justify-between">
            <div className="flex items-center gap-2">
              <Layers className="h-4 w-4 text-[var(--accent)]" />
              <span className="text-sm font-semibold text-[var(--fg-primary)]">环境依赖体检</span>
              <span className="font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                正常 {doctor.okCount} · 警告 {doctor.warnCount} · 异常 {doctor.errorCount}
              </span>
            </div>
            <button
              type="button"
              disabled={runningDoctor}
              onClick={async () => {
                setRunningDoctor(true);
                try {
                  setDoctor(await api.getDoctorReport());
                  onNotify("环境体检已完成");
                } finally {
                  setRunningDoctor(false);
                }
              }}
              className="inline-flex items-center gap-1 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-2.5 py-1 text-[var(--fg-secondary)]"
            >
              <RefreshCw className={`h-3 w-3 ${runningDoctor ? "animate-spin" : ""}`} />
              重检
            </button>
          </div>

          <div className="grid grid-cols-1 gap-2 sm:grid-cols-2">
            {doctor.checks.map((chk) => (
              <div
                key={chk.id}
                className="flex items-start gap-2.5 rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] p-3"
              >
                {chk.status === "ok" ? (
                  <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-[var(--success)]" />
                ) : chk.status === "warn" ? (
                  <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-[var(--warning)]" />
                ) : (
                  <XCircle className="mt-0.5 h-4 w-4 shrink-0 text-[var(--danger)]" />
                )}
                <div className="min-w-0">
                  <div className="flex items-center gap-1.5">
                    <span className="font-medium text-[var(--fg-primary)]">{chk.name}</span>
                    {chk.version && (
                      <span className="truncate font-mono-tabular text-[10px] text-[var(--fg-muted)]">
                        {chk.version}
                      </span>
                    )}
                  </div>
                  <div className="mt-0.5 text-[11px] text-[var(--fg-secondary)]">{chk.summary}</div>
                  {chk.detail && (
                    <div className="mt-0.5 break-all font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">
                      {chk.detail}
                    </div>
                  )}
                </div>
              </div>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}

// ============================================================================
// Shared UI Helpers
// ============================================================================

function SectionHeader({
  title,
  subtitle,
  actions,
}: {
  title: string;
  subtitle: string;
  actions?: React.ReactNode;
}) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-3">
      <div>
        <h2 className="text-base font-semibold tracking-tight text-[var(--fg-primary)]">{title}</h2>
        <p className="mt-0.5 text-xs text-[var(--fg-muted)]">{subtitle}</p>
      </div>
      {actions}
    </div>
  );
}

function MiniStat({ label, value, sub }: { label: string; value: string; sub?: string }) {
  return (
    <div className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-card)] px-3 py-2.5">
      <div className="text-[11px] text-[var(--fg-muted)]">{label}</div>
      <div className="mt-0.5 font-mono-tabular text-sm font-semibold text-[var(--fg-primary)]">{value}</div>
      {sub && <div className="mt-0.5 font-mono-tabular text-[10.5px] text-[var(--fg-muted)]">{sub}</div>}
    </div>
  );
}

function LoadingBlock({ text }: { text: string }) {
  return (
    <div className="flex items-center justify-center py-20 text-xs text-[var(--fg-muted)]">
      <Loader2 className="mr-2 h-4 w-4 animate-spin text-[var(--accent)]" />
      {text}
    </div>
  );
}
