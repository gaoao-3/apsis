import { useState } from "react";
import {
  Check,
  Loader2,
  Pencil,
  Plus,
  RefreshCw,
  Server,
  Trash2,
  Wifi,
  WifiOff,
  X,
} from "lucide-react";
import {
  HOST_BADGE_COLORS,
  computeFleetSummary,
  displayHostName,
  type EnvironmentRuntimeState,
  type SavedEnvironmentHost,
} from "../lib/environments";
import { appConfirm } from "./AppDialog";

interface HostFleetModalProps {
  hosts: SavedEnvironmentHost[];
  activeEnvId: string | null;
  runtimeByEnv: Record<string, EnvironmentRuntimeState>;
  onClose: () => void;
  onAddHost: () => void;
  onActivateHost: (envId: string) => void;
  onRefreshHost: (envId: string) => Promise<void>;
  onUpdateHostMeta: (envId: string, patch: { label?: string; badgeColorHex?: string }) => void;
  onRemoveHost: (envId: string) => void;
}

export function HostFleetModal({
  hosts,
  activeEnvId,
  runtimeByEnv,
  onClose,
  onAddHost,
  onActivateHost,
  onRefreshHost,
  onUpdateHostMeta,
  onRemoveHost,
}: HostFleetModalProps) {
  const [editingEnvId, setEditingEnvId] = useState<string | null>(null);
  const [draftLabel, setDraftLabel] = useState("");
  const [refreshingId, setRefreshingId] = useState<string | null>(null);

  const fleet = computeFleetSummary(hosts, runtimeByEnv);

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center overflow-y-auto bg-black/55 p-4 backdrop-blur-xs"
      onClick={onClose}
    >
      <div
        className="luminous-glass animate-bloom my-auto flex max-h-[86dvh] w-full max-w-xl flex-col rounded-3xl p-5 shadow-2xl"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="mb-4 flex items-center justify-between gap-3">
          <div className="min-w-0">
            <div className="flex items-center gap-2">
              <Server className="h-4 w-4 text-[var(--accent)]" />
              <h2 className="text-sm font-semibold text-[var(--fg-primary)]">多宿主机舰队 · 同时在线管理</h2>
            </div>
            <p className="mt-0.5 text-xs text-[var(--fg-muted)]">
              已在线 {fleet.onlineHosts}/{fleet.totalHosts} 台 · 共 {fleet.totalThreads} 个会话
              {fleet.runningCount > 0 ? ` · ${fleet.runningCount} 运行中` : ""}
              {fleet.attentionCount > 0 ? ` · ${fleet.attentionCount} 待处理` : ""}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="rounded-xl p-1.5 text-[var(--fg-muted)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        <div className="flex-1 space-y-2.5 overflow-y-auto pr-0.5">
          {hosts.map((host) => {
            const rt = runtimeByEnv[host.id];
            const metrics = fleet.perHost[host.id];
            const isActive = host.id === activeEnvId;
            const isEditing = editingEnvId === host.id;
            const name = displayHostName(host, rt?.bootstrap?.hostname);

            return (
              <div
                key={host.id}
                className={`rounded-2xl border p-3.5 transition ${
                  isActive
                    ? "border-[var(--accent-border)] bg-[var(--accent-soft)]/55"
                    : "border-[var(--border-subtle)] bg-[var(--bg-card)]/85"
                }`}
              >
                <div className="flex items-start justify-between gap-2.5">
                  <div className="flex min-w-0 flex-1 items-start gap-2.5">
                    <span
                      className="mt-1 h-3 w-3 shrink-0 rounded-full ring-2 ring-white/15"
                      style={{ backgroundColor: host.badgeColorHex }}
                    />
                    <div className="min-w-0 flex-1">
                      <div className="flex flex-wrap items-center gap-1.5">
                        <span className="truncate text-sm font-semibold text-[var(--fg-primary)]">{name}</span>
                        {isActive && (
                          <span className="rounded-full border border-[var(--accent-border)] bg-[var(--accent-soft)] px-1.5 py-px text-[10px] font-medium text-[var(--accent)]">
                            当前聚焦
                          </span>
                        )}
                        {metrics?.online ? (
                          <span className="inline-flex items-center gap-1 rounded-full bg-[var(--success)]/12 px-1.5 py-px text-[10px] font-medium text-[var(--success)]">
                            <Wifi className="h-2.5 w-2.5" />
                            在线{metrics.latencyMs !== null ? ` · ${metrics.latencyMs}ms` : ""}
                          </span>
                        ) : metrics?.connecting ? (
                          <span className="inline-flex items-center gap-1 rounded-full bg-[var(--warning-soft)] px-1.5 py-px text-[10px] font-medium text-[var(--warning)]">
                            <Loader2 className="h-2.5 w-2.5 animate-spin" />
                            连接中
                          </span>
                        ) : (
                          <span className="inline-flex items-center gap-1 rounded-full bg-[var(--danger-soft)] px-1.5 py-px text-[10px] font-medium text-[var(--danger)]">
                            <WifiOff className="h-2.5 w-2.5" />
                            离线
                          </span>
                        )}
                      </div>

                      <div className="mt-0.5 truncate font-mono-tabular text-[11px] text-[var(--fg-muted)]">
                        {host.baseUrl}
                        {rt?.bootstrap?.hostname && rt.bootstrap.hostname !== name ? ` · ${rt.bootstrap.hostname}` : ""}
                      </div>

                      <div className="mt-1.5 flex flex-wrap items-center gap-2 text-[11px] text-[var(--fg-secondary)]">
                        <span>{metrics?.projectCount ?? 0} 个工作区</span>
                        <span>·</span>
                        <span>{metrics?.threadCount ?? 0} 个会话</span>
                        {(metrics?.running ?? 0) > 0 && (
                          <span className="rounded-md bg-[var(--accent-soft)] px-1.5 py-px font-medium text-[var(--accent)]">
                            {metrics.running} 运行中
                          </span>
                        )}
                        {(metrics?.attention ?? 0) > 0 && (
                          <span className="rounded-md bg-[var(--warning-soft)] px-1.5 py-px font-medium text-[var(--warning)]">
                            {metrics.attention} 待处理
                          </span>
                        )}
                      </div>

                      {rt?.lastError && (
                        <div className="mt-1.5 rounded-lg bg-[var(--danger-soft)] px-2 py-1 text-[11px] text-[var(--danger)]">
                          {rt.authFailed ? "访问令牌已失效，请重新配对或移除" : rt.lastError}
                        </div>
                      )}
                    </div>
                  </div>

                  <div className="flex shrink-0 items-center gap-1">
                    {!isActive && (
                      <button
                        type="button"
                        onClick={() => {
                          onActivateHost(host.id);
                          onClose();
                        }}
                        className="rounded-lg border border-[var(--border-strong)] bg-[var(--bg-card)] px-2.5 py-1 text-[11px] font-medium text-[var(--fg-primary)] transition hover:border-[var(--accent-border)] hover:text-[var(--accent)]"
                      >
                        聚焦
                      </button>
                    )}
                    <button
                      type="button"
                      title="重新探测并刷新状态"
                      onClick={() => {
                        setRefreshingId(host.id);
                        void onRefreshHost(host.id).finally(() => setRefreshingId((cur) => (cur === host.id ? null : cur)));
                      }}
                      className="rounded-lg p-1.5 text-[var(--fg-muted)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
                    >
                      <RefreshCw className={`h-3.5 w-3.5 ${refreshingId === host.id ? "animate-spin" : ""}`} />
                    </button>
                    <button
                      type="button"
                      title="修改备注与徽章色"
                      onClick={() => {
                        if (isEditing) {
                          setEditingEnvId(null);
                        } else {
                          setEditingEnvId(host.id);
                          setDraftLabel(host.label);
                        }
                      }}
                      className="rounded-lg p-1.5 text-[var(--fg-muted)] transition hover:bg-[var(--bg-card-alt)] hover:text-[var(--fg-primary)]"
                    >
                      <Pencil className="h-3.5 w-3.5" />
                    </button>
                    <button
                      type="button"
                      title="移除此宿主机"
                      onClick={async () => {
                        if (await appConfirm(`确认移除宿主机「${name}」？（不影响宿主机本地数据）`)) {
                          onRemoveHost(host.id);
                        }
                      }}
                      className="rounded-lg p-1.5 text-[var(--fg-muted)] transition hover:bg-[var(--danger-soft)] hover:text-[var(--danger)]"
                    >
                      <Trash2 className="h-3.5 w-3.5" />
                    </button>
                  </div>
                </div>

                {isEditing && (
                  <div className="mt-3 space-y-2.5 border-t border-[var(--border-subtle)] pt-3">
                    <div className="flex items-center gap-2">
                      <input
                        type="text"
                        value={draftLabel}
                        onChange={(e) => setDraftLabel(e.target.value)}
                        placeholder={`自定义别名（留空显示 ${rt?.bootstrap?.hostname || host.hostname}）`}
                        className="min-w-0 flex-1 rounded-xl border border-[var(--border-strong)] bg-[var(--bg-card)] px-2.5 py-1.5 text-xs text-[var(--fg-primary)] outline-none focus:border-[var(--accent)]"
                      />
                      <button
                        type="button"
                        onClick={() => {
                          onUpdateHostMeta(host.id, { label: draftLabel });
                          setEditingEnvId(null);
                        }}
                        className="inline-flex items-center gap-1 rounded-xl bg-[var(--accent)] px-3 py-1.5 text-xs font-medium text-white hover:bg-[var(--accent-hover)]"
                      >
                        <Check className="h-3.5 w-3.5" />
                        保存
                      </button>
                    </div>
                    <div className="flex items-center gap-2">
                      <span className="text-[11px] text-[var(--fg-muted)]">徽章颜色：</span>
                      <div className="flex items-center gap-1.5">
                        {HOST_BADGE_COLORS.map((hex) => (
                          <button
                            key={hex}
                            type="button"
                            onClick={() => onUpdateHostMeta(host.id, { badgeColorHex: hex })}
                            className={`h-5 w-5 rounded-full transition ${
                              host.badgeColorHex.toUpperCase() === hex.toUpperCase()
                                ? "scale-110 ring-2 ring-[var(--fg-primary)] ring-offset-2 ring-offset-[var(--bg-card)]"
                                : "opacity-75 hover:opacity-100"
                            }`}
                            style={{ backgroundColor: hex }}
                          />
                        ))}
                      </div>
                    </div>
                  </div>
                )}
              </div>
            );
          })}
        </div>

        <div className="mt-4 flex items-center justify-between gap-2 border-t border-[var(--border-subtle)] pt-3.5">
          <span className="text-[11px] text-[var(--fg-muted)]">
            每台宿主机通过独立 WebSocket 同时保活，点击任意会话即可秒切
          </span>
          <button
            type="button"
            onClick={() => {
              onClose();
              onAddHost();
            }}
            className="inline-flex shrink-0 items-center gap-1.5 rounded-xl bg-[var(--accent)] px-3.5 py-2 text-xs font-medium text-white shadow-xs transition hover:bg-[var(--accent-hover)]"
          >
            <Plus className="h-3.5 w-3.5" />
            添加宿主机
          </button>
        </div>
      </div>
    </div>
  );
}
