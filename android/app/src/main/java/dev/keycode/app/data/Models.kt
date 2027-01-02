package dev.keycode.app.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * Accepts both integer and fractional JSON timestamps (e.g. Node `fs.statSync().mtimeMs`
 * floats like `1798807351774.7695` on Linux ns filesystems) without throwing `JsonDecodingException`.
 */
object LenientEpochMsSerializer : KSerializer<Long> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("LenientEpochMs", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Long) {
        encoder.encodeLong(value)
    }

    override fun deserialize(decoder: Decoder): Long {
        if (decoder is JsonDecoder) {
            val el = decoder.decodeJsonElement()
            if (el is JsonPrimitive) {
                el.longOrNull?.let { return it }
                el.doubleOrNull?.takeIf { it.isFinite() }?.let { return it.toLong() }
                el.contentOrNull?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { return it.toLong() }
            }
            return 0L
        }
        return runCatching { decoder.decodeLong() }.getOrElse { decoder.decodeDouble().toLong() }
    }
}

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
object LenientNullableEpochMsSerializer : KSerializer<Long?> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("LenientNullableEpochMs", PrimitiveKind.LONG)

    override fun serialize(encoder: Encoder, value: Long?) {
        if (value == null) encoder.encodeNull() else encoder.encodeLong(value)
    }

    override fun deserialize(decoder: Decoder): Long? {
        if (decoder is JsonDecoder) {
            val el = decoder.decodeJsonElement()
            if (el is JsonNull) return null
            if (el is JsonPrimitive) {
                el.longOrNull?.let { return it }
                el.doubleOrNull?.takeIf { it.isFinite() }?.let { return it.toLong() }
                el.contentOrNull?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { return it.toLong() }
            }
            return null
        }
        return if (!decoder.decodeNotNullMark()) {
            decoder.decodeNull()
        } else {
            runCatching { decoder.decodeLong() }.getOrElse { decoder.decodeDouble().toLong() }
        }
    }
}

@Serializable
data class HealthResponse(
    val ok: Boolean = false,
    val name: String = "",
    val version: String = "",
    val environmentId: String = "",
    val hostname: String = "",
    val urls: List<String> = emptyList(),
)

@Serializable
data class UsageDailyStat(
    val date: String = "",
    val input: Long = 0,
    val cached: Long = 0,
    val cacheWrite: Long = 0,
    val thinking: Long = 0,
    val output: Long = 0,
    val cost: Double = 0.0,
    val inputCost: Double = 0.0,
    val cacheReadCost: Double = 0.0,
    val cacheWriteCost: Double = 0.0,
    val outputCost: Double = 0.0,
    val cacheSavedCost: Double = 0.0,
    val total: Long = 0,
)

@Serializable
data class UsageProviderStat(
    val name: String = "",
    val totalTokens: Long = 0,
    val cachedTokens: Long = 0,
    val cacheHitRate: Double = 0.0,
    val costUsd: Double = 0.0,
    val cacheSavedUsd: Double = 0.0,
    val isSubscription: Boolean = false,
    val percentage: Double = 0.0,
)

@Serializable
data class UsageModelStat(
    val modelId: String = "",
    val provider: String = "",
    val totalTokens: Long = 0,
    val inputTokens: Long = 0,
    val cachedTokens: Long = 0,
    val cacheHitRate: Double = 0.0,
    val costUsd: Double = 0.0,
    val inputCostUsd: Double = 0.0,
    val cacheReadCostUsd: Double = 0.0,
    val cacheWriteCostUsd: Double = 0.0,
    val outputCostUsd: Double = 0.0,
    val cacheSavedUsd: Double = 0.0,
    val inputPerMillion: Double = 0.0,
    val cacheReadPerMillion: Double = 0.0,
    val cacheWritePerMillion: Double = 0.0,
    val outputPerMillion: Double = 0.0,
    val pricingKnown: Boolean = false,
    val percentage: Double = 0.0,
)

@Serializable
data class UsageThreadStat(
    val id: String = "",
    val title: String = "",
    val modelId: String = "",
    val totalTokens: Long = 0,
    val cachedTokens: Long = 0,
    val costUsd: Double = 0.0,
    val cacheSavedUsd: Double = 0.0,
    val external: Boolean = false,
    val source: String = "apsis",
)

@Serializable
data class UsageResponse(
    val rangeDays: Int = 30,
    val bucketUnit: String = "day",
    val scope: String = "all",
    val syncedLogFiles: Int = 0,
    val syncedLogSteps: Int = 0,
    val lastLogSyncAt: String? = null,
    val logSyncing: Boolean = false,
    val totalInput: Long = 0,
    val totalCached: Long = 0,
    val totalCacheWrite: Long = 0,
    val totalThinking: Long = 0,
    val totalResponse: Long = 0,
    val totalOutput: Long = 0,
    val totalProcessed: Long = 0,
    val totalCostUsd: Double = 0.0,
    val apiPaidCostUsd: Double = 0.0,
    val subscriptionCostUsd: Double = 0.0,
    val cacheSavedUsd: Double = 0.0,
    val totalInputCostUsd: Double = 0.0,
    val totalCacheReadCostUsd: Double = 0.0,
    val totalCacheWriteCostUsd: Double = 0.0,
    val totalOutputCostUsd: Double = 0.0,
    val overallCacheHitRate: Double = 0.0,
    val activeDays: Int = 0,
    val avgDailyTokens: Long = 0,
    val daily: List<UsageDailyStat> = emptyList(),
    val providers: List<UsageProviderStat> = emptyList(),
    val models: List<UsageModelStat> = emptyList(),
    val threads: List<UsageThreadStat> = emptyList(),
)

@Serializable
data class HostMemoryInfo(
    val totalBytes: Long = 0,
    val freeBytes: Long = 0,
    val usedBytes: Long = 0,
    val processRssBytes: Long = 0,
    val processHeapUsedBytes: Long = 0,
)

@Serializable
data class HostStatusResponse(
    val environmentId: String = "",
    val hostname: String = "",
    val platform: String = "",
    val release: String = "",
    val arch: String = "",
    val cpuCount: Int = 0,
    val cpuModel: String = "",
    val systemUptimeSeconds: Long = 0,
    val daemonUptimeSeconds: Long = 0,
    val loadAvg: List<Double> = emptyList(),
    val memory: HostMemoryInfo = HostMemoryInfo(),
    val nodeVersion: String = "",
    val port: Int = 3888,
    val advertiseUrls: List<String> = emptyList(),
    val threadsCount: Int = 0,
    val projectsCount: Int = 0,
    val devicesCount: Int = 0,
    val modelsCount: Int = 0,
    val defaultProvider: String = "",
)

@Serializable
data class PairExchangeResponse(
    val environmentId: String,
    val hostname: String,
    val deviceId: String,
    val label: String,
    val accessToken: String,
)

@Immutable
@Serializable
data class ProjectRecord(
    val id: String,
    val name: String,
    val rootPath: String,
    val defaultProvider: String? = null,
    val defaultModelId: String? = null,
    val hasFavicon: Boolean = false,
    val createdAt: String = "",
    val updatedAt: String = "",
)

@Immutable
@Serializable
data class ThreadPrBadge(
    val number: Int,
    val state: String = "OPEN",
    val isDraft: Boolean = false,
    val checksState: String = "none", // "success" | "failure" | "pending" | "none"
    val url: String? = null,
)

@Immutable
@Serializable
data class ThreadAutoResumeState(
    val reason: String = "usage_limit",
    val sourceError: String = "",
    val resetAt: String? = null,
    val resumeAt: String? = null,
    val prompt: String = "",
    val armed: Boolean = false,
    val updatedAt: String = "",
)

@Serializable
data class TodoSummary(
    val total: Int = 0,
    val completed: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val activeSubject: String? = null,
) {
    /** 已收尾条目数（已完成 + 已跳过），用于进度条与角标推进。 */
    val resolved: Int get() = (completed + skipped).coerceAtMost(total)

    /** 所有步骤均已完成或跳过且无失败项。 */
    val isAllResolved: Boolean
        get() = total > 0 && failed == 0 && resolved >= total
}

@Serializable
data class PendingUiFormOption(
    val value: String,
    val label: String,
)

@Serializable
data class PendingUiFormField(
    val id: String,
    val label: String,
    val description: String? = null,
    val kind: String = "single",
    val required: Boolean = false,
    val options: List<PendingUiFormOption> = emptyList(),
    val allowOther: Boolean = false,
)

@Serializable
data class PendingUiAutoReview(
    val decision: String = "",
    val mode: String = "",
    val trigger: String? = null,
    val reason: String? = null,
)

@Serializable
data class PendingUiRequest(
    val id: String,
    val threadId: String,
    val method: String,
    val title: String,
    val message: String? = null,
    val options: List<String> = emptyList(),
    val fields: List<PendingUiFormField> = emptyList(),
    val autoReview: PendingUiAutoReview? = null,
    val placeholder: String? = null,
    val prefill: String? = null,
    val createdAt: String = "",
)

@Immutable
@Serializable
data class ThreadSummary(
    val id: String,
    val projectId: String? = null,
    val projectName: String? = null,
    val title: String,
    val cwd: String,
    val worktreePath: String? = null,
    val branch: String? = null,
    val status: String = "idle",
    val isCompacting: Boolean = false,
    /** 会话引擎：`pi`（原有 RPC 引擎）或 `agy`（Antigravity CLI，ACP）。 */
    val engine: String = "pi",
    /** 关联的渠道 ID（如内置 `pi` / `agy` 或自定义渠道档案）。 */
    val channelId: String? = null,
    val agySessionId: String? = null,
    val harnessSessionId: String? = null,
    val agyAccount: String? = null,
    /** agy 会话模式：default / accept-edits / auto / plan。 */
    val agyMode: String? = null,
    /** 权限策略：follow（跟随全局）/ auto（全放行）/ ask（全部询问）。 */
    val agyPermission: String = "follow",
    val provider: String? = null,
    val modelId: String? = null,
    val thinkingLevel: String = "medium",
    val lastError: String? = null,
    val latestAssistantPreview: String? = null,
    val pendingRequest: PendingUiRequest? = null,
    val todoSummary: TodoSummary = TodoSummary(),
    val contextPercent: Double = 0.0,
    val cacheHitRate: Double = 0.0,
    val pinnedAt: String? = null,
    val archivedAt: String? = null,
    /** 稍后提醒截止时间戳（ISO-8601），未延后或已唤醒时为 null（Wave P1-B）。 */
    val snoozedUntil: String? = null,
    /** 429 / 配额限流后的自动续跑候选或已武装状态（Wave P1-B）。 */
    val autoResume: ThreadAutoResumeState? = null,
    /** 与当前分支关联的 PR 轻徽标（Wave P2-B）。 */
    val prBadge: ThreadPrBadge? = null,
    /** 关联 Swarm 蜂群实时摘要（coordinator 空闲但 worker 运行时仍展示蜂群活跃状态）。 */
    val swarmSummary: ThreadSwarmSummary? = null,
    /** 最近一次进入 running 状态的时间戳（ISO-8601），旧版 Daemon 未下发时为 null。 */
    val runningStartedAt: String? = null,
    /** 分叉来源会话 ID（非分叉会话为 null）。 */
    val parentThreadId: String? = null,
    /** 分叉截断节点消息 ID（全量分叉或非分叉会话为 null）。 */
    val forkedFromMessageId: String? = null,
    val updatedAt: String = "",
    val createdAt: String = "",
)

@Immutable
@Serializable
data class ModelDescriptor(
    val provider: String,
    val id: String,
    val name: String,
    val reasoning: Boolean = false,
    val supportsImage: Boolean = false,
    val contextWindow: Int = 128_000,
    val maxTokens: Int = 8192,
)

@Immutable
@Serializable
data class SlashCommandDescriptor(
    val name: String,
    val description: String = "",
    val source: String = "extension",
)

@Serializable
data class BootstrapResponse(
    val environmentId: String,
    val hostname: String,
    val homeDir: String = "",
    val projects: List<ProjectRecord> = emptyList(),
    val threads: List<ThreadSummary> = emptyList(),
    val models: List<ModelDescriptor> = emptyList(),
    val commands: List<SlashCommandDescriptor> = emptyList(),
    val agyCommands: List<SlashCommandDescriptor> = emptyList(),
    val agyAccounts: List<AgyAccountInfo> = emptyList(),
    val disabledAgyAccounts: List<AgyAccountInfo> = emptyList(),
    val defaultAgyAccountId: String? = null,
    val agyQuotaRefreshIntervalMinutes: Int = 30,
    val channels: List<AgentChannel> = emptyList(),
    val piProviders: List<PiModelProviderSummary> = emptyList(),
    val harnessModels: Map<String, List<AgyModelInfo>> = emptyMap(),
    val titleNaming: ThreadTitleNamingSettings = ThreadTitleNamingSettings(),
    val titleCandidateModels: List<ThreadTitleCandidateModel> = emptyList(),
)

@Immutable
@Serializable
data class AgyQuotaBucket(
    val bucketId: String,
    val displayName: String,
    val window: String = "other",
    val remainingFraction: Double = 0.0,
    val resetTime: String? = null,
    val description: String? = null,
)

@Immutable
@Serializable
data class AgyQuotaGroup(
    val displayName: String,
    val description: String? = null,
    val buckets: List<AgyQuotaBucket> = emptyList(),
)

@Immutable
@Serializable
data class AgyQuotaCredit(
    val creditType: String,
    val creditAmount: String? = null,
    val minimumCreditAmountForUsage: String? = null,
)

@Immutable
@Serializable
data class AgyModelQuotaItem(
    val modelId: String,
    val label: String,
    val remainingFraction: Double,
    val resetTime: String? = null,
    val tagTitle: String? = null,
)

@Immutable
@Serializable
data class AgyBankedQuotaReset(
    val resetId: String = "",
    val displayLabel: String = "额度重置券",
    val remainingCount: Int = 0,
    val claimable: Boolean = true,
    val expireTime: String? = null,
    val bucketIds: List<String> = emptyList(),
)

@Immutable
@Serializable
data class AgyAccountQuota(
    val accountId: String,
    val planTier: String? = null,
    val planTierId: String? = null,
    val projectId: String? = null,
    val groups: List<AgyQuotaGroup> = emptyList(),
    val credits: List<AgyQuotaCredit> = emptyList(),
    val checkedAt: String = "",
    val error: String? = null,
    val source: String? = null,
    val latencyMs: Long? = null,
    val planName: String? = null,
    val availablePromptCredits: Int? = null,
    val availableFlowCredits: Int? = null,
    val modelQuotas: List<AgyModelQuotaItem> = emptyList(),
    val bankedResets: List<AgyBankedQuotaReset> = emptyList(),
)

@Serializable
data class AgyQuotaResponse(
    val quota: AgyAccountQuota? = null,
    val quotas: List<AgyAccountQuota> = emptyList(),
    val accounts: List<AgyAccountInfo> = emptyList(),
    val refreshIntervalMinutes: Int? = null,
)

@Immutable
@Serializable
data class AgyAccountInfo(
    val id: String,
    val email: String,
    val tokenUpdatedAt: String? = null,
    val enabled: Boolean = true,
    val isDefault: Boolean = false,
    val label: String? = null,
    val disabledAt: String? = null,
    /** `ok` / `disabled` / `unknown`：来自 daemon 记录的真实回合结果。 */
    val healthStatus: String = "unknown",
    val healthError: String? = null,
    val healthCheckedAt: String? = null,
    val quota: AgyAccountQuota? = null,
) {
    /** 优先展示用户备注，未设置时退回邮箱。 */
    fun displayName(): String = label?.trim()?.takeIf { it.isNotEmpty() } ?: email
}

@Serializable
data class AgyAccountsResponse(
    val accounts: List<AgyAccountInfo> = emptyList(),
    val disabledAccounts: List<AgyAccountInfo> = emptyList(),
    val defaultAccountId: String? = null,
    val quotaRefreshIntervalMinutes: Int? = null,
    val refreshIntervalMinutes: Int? = null,
    val channels: List<AgentChannel>? = null,
)

@Immutable
@Serializable
data class AgyModelInfo(
    val modelId: String,
    val name: String,
    val contextWindow: Int = 0,
)

@Immutable
@Serializable
data class AgyModeInfo(
    val id: String,
    val name: String = "",
    val description: String? = null,
)

@Serializable
data class AgyModesResponse(
    val modes: List<AgyModeInfo> = emptyList(),
    val sandboxAvailable: Boolean = false,
)

/** 子代理的完整原生对话（只读）。 */
@Immutable
@Serializable
data class AgySubagentStep(
    val kind: String,
    val text: String,
    val sender: String? = null,
    val toolName: String? = null,
    val toolArgs: String? = null,
    val status: String? = null,
    val truncated: Boolean = false,
)

@Immutable
@Serializable
data class AgySubagentTelemetry(
    val model: String? = null,
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val cacheReadTokens: Long = 0L,
    val durationMs: Long? = null,
)

@Immutable
@Serializable
data class AgySubagentSummary(
    val childId: String = "",
    val parentId: String = "",
    val directParentId: String = "",
    val depth: Int = 1,
    val status: String = "unknown",
    val title: String? = null,
    val agentName: String? = null,
    val preview: String? = null,
    val stepCount: Int = 0,
    val killed: Boolean = false,
    val updatedAt: String? = null,
    val hasTranscript: Boolean = false,
)

@Immutable
@Serializable
data class AgySubagentListResponse(
    val threadId: String = "",
    val parentId: String? = null,
    val subagents: List<AgySubagentSummary> = emptyList(),
)

@Immutable
@Serializable
data class ManagedProcessItem(
    val threadId: String = "",
    val engine: String = "",
    val pid: Int = 0,
    val busy: Boolean = false,
    val hasSubagentActivity: Boolean = false,
    val processCount: Int = 0,
    val descendantCount: Int = 0,
    val rssBytes: Long = 0L,
    val idleMs: Long = 0L,
)

@Immutable
@Serializable
data class AutoRecycleStatsDto(
    val enabled: Boolean = true,
    val subagentIdleReapMs: Long = 180_000L,
    val normalIdleReapMs: Long = 600_000L,
    val maxIdleAgySessions: Int = 2,
    val autoRecycledSessions: Int = 0,
    val autoReclaimedRssBytes: Long = 0L,
    val lastAutoRecycledAt: String? = null,
)

@Immutable
@Serializable
data class ProcessReportResponse(
    val sessions: List<ManagedProcessItem> = emptyList(),
    val totalSessions: Int = 0,
    val idleSessions: Int = 0,
    val totalProcesses: Int = 0,
    val totalRssBytes: Long = 0L,
    val autoRecycle: AutoRecycleStatsDto? = null,
)

@Immutable
@Serializable
data class ProcessRecycleResponse(
    val recycledSessions: Int = 0,
    val reclaimedProcesses: Int = 0,
    val reclaimedRssBytes: Long = 0L,
    val threadId: String? = null,
)

@Immutable
@Serializable
data class AgySubagentTranscript(
    val childId: String = "",
    val parentId: String = "",
    val directParentId: String? = null,
    val depth: Int = 1,
    val title: String? = null,
    val agentName: String? = null,
    val stepCount: Int = 0,
    val killed: Boolean = false,
    val updatedAt: String? = null,
    val status: String = "unknown",
    val telemetry: AgySubagentTelemetry? = null,
    val hasTruncatedSteps: Boolean = false,
    val fullLoaded: Boolean = false,
    val steps: List<AgySubagentStep> = emptyList(),
    val member: SwarmMemberInfo? = null,
)

@Serializable
data class ThreadSwitchResponse(
    val thread: ThreadSummary,
)

@Serializable
data class AgyModelsResponse(
    val models: List<AgyModelInfo> = emptyList(),
)

@Immutable
@Serializable
data class ChannelConfig(
    val binPath: String? = null,
    val extraArgs: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
    val defaultProvider: String? = null,
    val defaultModelId: String? = null,
    val defaultThinkingLevel: String? = null,
    val defaultMode: String? = null,
    val defaultPermission: String? = null,
    val defaultAccountId: String? = null,
)

@Immutable
@Serializable
data class ChannelCapabilities(
    val streaming: Boolean = true,
    val steering: Boolean = false,
    val compact: Boolean = false,
    val multiAccount: Boolean = false,
    val apiProviders: Boolean = false,
    val modes: Boolean = false,
    val permissions: Boolean = false,
)

@Immutable
@Serializable
data class ChannelProbeResult(
    val available: Boolean = false,
    val binPath: String = "",
    val version: String? = null,
    val latencyMs: Long = 0,
    val checkedAt: String = "",
    val detail: String? = null,
    val error: String? = null,
)

@Immutable
@Serializable
data class AgentChannel(
    val id: String,
    val driver: String = "pi",
    val name: String,
    val description: String = "",
    val enabled: Boolean = true,
    val isDefault: Boolean = false,
    val isBuiltin: Boolean = false,
    val sortOrder: Int = 0,
    val config: ChannelConfig = ChannelConfig(),
    val capabilities: ChannelCapabilities = ChannelCapabilities(),
    val lastProbe: ChannelProbeResult? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
)

@Serializable
data class ChannelsResponse(
    val channels: List<AgentChannel> = emptyList(),
)

@Serializable
data class ChannelActionResponse(
    val channel: AgentChannel,
    val channels: List<AgentChannel> = emptyList(),
)

@Serializable
data class ChannelProbeResponse(
    val channel: AgentChannel,
    val probe: ChannelProbeResult,
    val channels: List<AgentChannel> = emptyList(),
)

@Serializable
data class ChannelDraftProbeResponse(
    val probe: ChannelProbeResult,
)

@Immutable
@Serializable
data class PiModelEntry(
    val id: String,
    val name: String? = null,
    val reasoning: Boolean? = null,
    val input: List<String>? = null,
    val contextWindow: Int? = null,
    val maxTokens: Int? = null,
)

@Immutable
@Serializable
data class PiModelProviderSummary(
    val id: String,
    val api: String = "openai-completions",
    val baseUrl: String = "",
    val hasApiKey: Boolean = false,
    val apiKeyPreview: String? = null,
    val authHeader: Boolean? = null,
    val headers: Map<String, String>? = null,
    val models: List<PiModelEntry> = emptyList(),
    val authStatus: String = "missing",
)

@Serializable
data class PiProvidersResponse(
    val providers: List<PiModelProviderSummary> = emptyList(),
    val modelsFilePath: String = "",
)

@Serializable
data class PiProviderActionResponse(
    val provider: PiModelProviderSummary,
    val providers: List<PiModelProviderSummary> = emptyList(),
)

@Immutable
@Serializable
data class PiModelProviderTestResult(
    val ok: Boolean = false,
    val statusCode: Int? = null,
    val latencyMs: Long = 0,
    val discoveredModels: List<PiModelEntry> = emptyList(),
    val error: String? = null,
)

@Serializable
data class CatalogResponse(
    val models: List<ModelDescriptor> = emptyList(),
    val commands: List<SlashCommandDescriptor> = emptyList(),
    val agyCommands: List<SlashCommandDescriptor> = emptyList(),
)

@Immutable
@Serializable
data class ToolCallRecord(
    val toolCallId: String,
    val toolName: String,
    val argsSummary: String = "",
    val argsJson: String = "",
    val status: String = "running",
    val resultText: String? = null,
    val durationMs: Long? = null,
    /** agy 子代理 / 后台任务元数据；普通工具调用为 null。 */
    val taskKind: String? = null,
    val taskId: String? = null,
    val taskAction: String? = null,
    val taskLabel: String? = null,
    val subagentIds: List<String>? = null,
    /** agy 用 `BypassSandbox: true` 把命令放到宿主机执行——绕过了终端沙盒，界面必须标出来。 */
    val bypassedSandbox: Boolean = false,
)

@Immutable
@Serializable
data class RevertAffectedFile(
    val uri: String = "",
    val path: String = "",
    val lastTouchedStepIndex: Int? = null,
    val actionType: String? = null,
)

@Immutable
@Serializable
data class RevertPreviewResponse(
    val messageId: String = "",
    val stepIndex: Int = 0,
    val conversationOnly: Boolean = true,
    val messagesToRemove: Int = 0,
    val targetRole: String = "assistant",
    val targetPreview: String = "",
    val prefillText: String? = null,
    val affectedFiles: List<RevertAffectedFile> = emptyList(),
)

@Immutable
@Serializable
data class RevertResultResponse(
    val ok: Boolean = true,
    val removedMessages: Int = 0,
    val prefillText: String? = null,
    val conversationOnly: Boolean = true,
    val stepIndex: Int = 0,
)

@Immutable
@Serializable
data class AttachmentRef(
    val id: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long = 0,
    val path: String = "",
)

@Immutable
@Serializable
data class MessageUsage(
    val inputTokens: Int = 0,
    val cachedTokens: Int = 0,
    val outputTokens: Int = 0,
    val costUsd: Double = 0.0,
)

@Immutable
@Serializable
data class ThreadMessage(
    val id: String,
    val threadId: String,
    val role: String,
    val text: String = "",
    val thinking: String? = null,
    val toolCalls: List<ToolCallRecord> = emptyList(),
    val attachments: List<AttachmentRef> = emptyList(),
    val usage: MessageUsage? = null,
    val createdAt: String = "",
    /** Local-only delivery state: "sending" / "failed" for optimistic bubbles, null once the daemon owns it. */
    val status: String? = null,
)

@Immutable
@Serializable
data class TodoItem(
    val id: Int,
    val subject: String,
    val description: String = "",
    val activeForm: String = "",
    val status: String = "pending",
) {
    val isCompleted: Boolean get() = status == "completed"
    val isSkipped: Boolean get() = status == "skipped"
    val isFailed: Boolean get() = status == "failed"
    val isInProgress: Boolean get() = status == "in_progress"
    val isResolved: Boolean get() = isCompleted || isSkipped
}

@Immutable
@Serializable
data class ContextBreakdownCategory(
    val id: String = "",
    val label: String = "",
    val tokens: Int = 0,
)

@Immutable
@Serializable
data class ContextStats(
    val contextTokens: Int = 0,
    val contextWindow: Int = 128_000,
    val contextPercent: Double = 0.0,
    val contextWindowSource: String? = null,
    val turnInputTokens: Int = 0,
    val turnCachedTokens: Int = 0,
    val turnCacheWriteTokens: Int = 0,
    val turnThinkingTokens: Int = 0,
    val turnResponseTokens: Int = 0,
    val turnCacheHitRate: Double = 0.0,
    val totalInputTokens: Int = 0,
    val totalCachedTokens: Int = 0,
    val totalCacheWriteTokens: Int = 0,
    val totalThinkingTokens: Int = 0,
    val totalOutputTokens: Int = 0,
    val cumulativeCacheHitRate: Double = 0.0,
    val totalCostUsd: Double = 0.0,
    val lastRequestAt: String? = null,
    val cacheTtlMs: Long = 300_000L,
    val lastTurnSpeedTps: Double? = null,
    val lastTurnTtftMs: Long? = null,
    val breakdownSource: String? = null,
    val breakdown: List<ContextBreakdownCategory> = emptyList(),
)

@Immutable
@Serializable
data class LiveStreamState(
    val activeMessageId: String? = null,
    val text: String = "",
    val thinking: String = "",
    val toolCalls: List<ToolCallRecord> = emptyList(),
)

@Immutable
@Serializable
data class ThreadDetail(
    val thread: ThreadSummary,
    val messages: List<ThreadMessage> = emptyList(),
    val todos: List<TodoItem> = emptyList(),
    val contextStats: ContextStats = ContextStats(),
    val liveStream: LiveStreamState? = null,
    val availableThinkingLevels: List<String> = emptyList(),
    val sseSeq: Long = 0L,
    // 服务端只下发最近一页消息；hasMoreHistory 为真时还有更早的历史需要分页拉取。
    val hasMoreHistory: Boolean = false,
    val totalMessages: Int = 0,
)

@Immutable
@Serializable
data class ThreadMessagesPage(
    val messages: List<ThreadMessage> = emptyList(),
    val hasMoreHistory: Boolean = false,
    val totalMessages: Int = 0,
)

@Serializable
data class HostFolderEntry(
    val name: String,
    val fullPath: String,
    val isGitRepo: Boolean = false,
)

@Serializable
data class BrowseFoldersResponse(
    val currentPath: String,
    val parentPath: String? = null,
    val entries: List<HostFolderEntry> = emptyList(),
)

@Serializable
data class FileEntry(
    val name: String,
    val relativePath: String,
    val kind: String,
    val sizeBytes: Long = 0,
)

@Serializable
data class FileTreeResponse(
    val root: String,
    val path: String = "",
    val entries: List<FileEntry> = emptyList(),
)

@Serializable
data class FilePreviewResponse(
    val relativePath: String,
    val name: String,
    val isBinary: Boolean = false,
    val truncated: Boolean = false,
    val sizeBytes: Long = 0,
    val content: String? = null,
    val sha256: String? = null,
)

@Serializable
data class FileWriteResponse(
    val ok: Boolean = true,
    val relativePath: String = "",
    val sizeBytes: Long = 0,
    val sha256: String = "",
)

@Serializable
data class WorkspaceEntryActionResponse(
    val ok: Boolean = true,
    val relativePath: String = "",
    val kind: String = "file",
)

@Serializable
data class WorkspaceRenameResponse(
    val ok: Boolean = true,
    val fromPath: String = "",
    val toPath: String = "",
    val kind: String = "file",
)

@Serializable
data class GitStageResponse(
    val ok: Boolean = true,
    val path: String? = null,
    val staged: Boolean = true,
    val status: GitStatusReport? = null,
)

@Serializable
data class CodeSearchMatch(
    val relativePath: String,
    val line: Int = 1,
    val column: Int = 1,
    val lineText: String = "",
    val matchText: String = "",
)

@Serializable
data class CodeSearchResponse(
    val query: String = "",
    val matches: List<CodeSearchMatch> = emptyList(),
    val truncated: Boolean = false,
    val engine: String = "node",
    val durationMs: Long = 0,
)

@Serializable
data class GitFileChange(
    val path: String,
    val status: String,
    val staged: Boolean = false,
    val unstaged: Boolean = false,
    val insertions: Int = 0,
    val deletions: Int = 0,
)

@Serializable
data class GitStatusReport(
    val isRepo: Boolean = false,
    val repoRoot: String? = null,
    val branch: String? = null,
    val isWorktree: Boolean = false,
    val ahead: Int = 0,
    val behind: Int = 0,
    val files: List<GitFileChange> = emptyList(),
)

@Serializable
data class GitStatusResponse(
    val status: GitStatusReport = GitStatusReport(),
    val branches: List<String> = emptyList(),
)

@Serializable
data class GitDiffFile(
    val path: String,
    val status: String = "modified",
    val patch: String = "",
    val insertions: Int = 0,
    val deletions: Int = 0,
)

@Serializable
data class GitDiffResponse(
    val files: List<GitDiffFile> = emptyList(),
)

@Serializable
data class GitCommitResponse(
    val ok: Boolean = false,
    val hash: String = "",
    val summary: String = "",
)

@Serializable
data class GitUndoCommitResponse(
    val ok: Boolean = true,
    val undoneSubject: String = "",
    val output: String = "",
)

@Immutable
@Serializable
data class GitCommitSummary(
    val hash: String = "",
    val shortHash: String = "",
    val subject: String = "",
    val body: String = "",
    val authorName: String = "",
    val authorEmail: String = "",
    val authoredAt: String = "",
    val refs: List<String> = emptyList(),
    val filesChanged: Int = 0,
    val additions: Int = 0,
    val deletions: Int = 0,
)

@Serializable
data class GitCommitLogResponse(
    val isRepo: Boolean = false,
    val branch: String? = null,
    val commits: List<GitCommitSummary> = emptyList(),
)

@Serializable
data class GitCommitDiffResponse(
    val commit: GitCommitSummary = GitCommitSummary(),
    val files: List<GitDiffFile> = emptyList(),
)

@Serializable
data class BashResponse(
    val output: String = "",
    val exitCode: Int = 0,
    val cwd: String? = null,
    val durationMs: Long? = null,
)

@Immutable
@Serializable
data class DiscoveredLocalServer(
    val port: Int,
    val url: String = "",
    val processName: String = "",
    val pid: Int? = null,
    val cwd: String? = null,
    val projectName: String? = null,
    val title: String? = null,
    val statusCode: Int = 200,
    val contentType: String? = null,
)

@Serializable
data class PreviewPortsResponse(
    val servers: List<DiscoveredLocalServer> = emptyList(),
)

@Immutable
@Serializable
data class ParsedWebLink(
    val text: String = "",
    val url: String = "",
)

@Immutable
@Serializable
data class ParsedWebPage(
    val url: String = "",
    val finalUrl: String = "",
    val title: String = "",
    val siteName: String = "",
    val description: String = "",
    val author: String = "",
    val publishedAt: String = "",
    val imageUrl: String = "",
    val lang: String = "",
    val excerpt: String = "",
    val markdown: String = "",
    val headings: List<String> = emptyList(),
    val links: List<ParsedWebLink> = emptyList(),
    val charCount: Int = 0,
    val wordCount: Int = 0,
    val readingMinutes: Int = 1,
    val truncated: Boolean = false,
    val statusCode: Int = 200,
    val contentType: String = "text/html",
    val source: String = "server-fetch",
    val fetchedAt: String = "",
)

@Serializable
data class SettledAlertEvent(
    val threadId: String,
    val kind: String,
    val title: String,
    val body: String,
    val requestId: String? = null,
    val requestMethod: String? = null,
    val occurredAtMs: Long = 0L,
)

@Serializable
data class MissedSettledResponse(
    val nowMs: Long = 0L,
    val events: List<SettledAlertEvent> = emptyList(),
)

@Serializable
data class SseReadyEvent(
    val threadId: String = "",
    val seq: Long = 0L,
    val thread: ThreadSummary? = null,
    val liveStream: LiveStreamState? = null,
)

@Serializable
data class ThreadUpdatedEvent(
    val threadId: String = "",
    val thread: ThreadSummary? = null,
)

@Serializable
data class DaemonUpdateCheckResponse(
    val currentVersion: String = "",
    val gitBranch: String? = null,
    val gitCommit: String? = null,
    val workingTreeClean: Boolean = false,
    val latestVersion: String? = null,
    val latestTag: String? = null,
    val releaseUrl: String? = null,
    val releaseNotes: String? = null,
    val updateAvailable: Boolean = false,
    val canSelfUpdate: Boolean = false,
    val reason: String? = null,
    val checkedAt: String = "",
)

@Serializable
data class DaemonUpdateApplyResponse(
    val ok: Boolean = false,
    val updated: Boolean = false,
    val previousCommit: String? = null,
    val currentCommit: String? = null,
    val restarting: Boolean = false,
    val message: String = "",
)

@Immutable
@Serializable
data class ArtifactVersionMeta(
    val version: Int = 1,
    val note: String? = null,
    val sizeBytes: Int = 0,
    val createdAt: String = "",
)

@Immutable
@Serializable
data class ArtifactSummary(
    val id: String,
    val title: String,
    val kind: String = "html",
    val threadId: String? = null,
    val workspaceCwd: String? = null,
    val currentVersion: Int = 1,
    val latestNote: String? = null,
    val sizeBytes: Int = 0,
    val createdAt: String = "",
    val updatedAt: String = "",
)

@Immutable
@Serializable
data class ArtifactDetail(
    val id: String,
    val title: String,
    val kind: String = "html",
    val threadId: String? = null,
    val workspaceCwd: String? = null,
    val currentVersion: Int = 1,
    val latestNote: String? = null,
    val sizeBytes: Int = 0,
    val createdAt: String = "",
    val updatedAt: String = "",
    val version: Int = 1,
    val content: String = "",
    val note: String? = null,
    val versions: List<ArtifactVersionMeta> = emptyList(),
)

@Serializable
data class ArtifactListResponse(
    val artifacts: List<ArtifactSummary> = emptyList(),
)

@Serializable
data class ArtifactDetailResponse(
    val artifact: ArtifactDetail,
)

@Immutable
@Serializable
data class PushStatusResponse(
    val configured: Boolean = false,
    val projectId: String? = null,
    val clientEmail: String? = null,
    val serviceAccountPath: String = "",
    val registeredDevices: Int = 0,
    val hasCurrentDeviceToken: Boolean = false,
    val lastSentAt: String? = null,
    val lastError: String? = null,
)

@Immutable
@Serializable
data class PushTestResponse(
    val ok: Boolean = false,
    val attempted: Int = 0,
    val delivered: Int = 0,
    val pruned: Int = 0,
    val error: String? = null,
)

// --- P1-1: 交互式 PTY 流式终端 ---

@Immutable
@Serializable
data class TerminalSnapshotResponse(
    val sessionId: String = "",
    val threadId: String = "",
    val cwd: String = "",
    val running: Boolean = false,
    val exitCode: Int? = null,
    val cols: Int = 88,
    val rows: Int = 26,
    val buffer: String = "",
    val delta: String = "",
    val fullReset: Boolean = false,
    val seq: Int = 0,
    val startedAt: String = "",
)

// --- P1-2: 电脑端会话接力导入 ---

@Immutable
@Serializable
data class ExternalSessionItem(
    val externalId: String,
    val source: String,
    val engine: String,
    val title: String,
    val preview: String = "",
    val cwd: String = "",
    val modelId: String? = null,
    val messageCount: Int = 0,
    val updatedAt: String = "",
    val importedThreadId: String? = null,
)

@Serializable
data class ExternalSessionsResponse(
    val sessions: List<ExternalSessionItem> = emptyList(),
)

@Serializable
data class ExternalSessionImportResponse(
    val thread: ThreadSummary,
    val importedMessages: Int = 0,
    val alreadyImported: Boolean = false,
)

// --- P1-3: 定时巡检任务（ScheduledTaskService） ---

@Immutable
@Serializable
data class ScheduledTaskItem(
    val id: String,
    val name: String,
    val projectId: String? = null,
    val cwd: String = "",
    val cronExpr: String,
    val actionType: String = "shell",
    val payload: String,
    val enabled: Boolean = true,
    val notifyMode: String = "on_error",
    val threadId: String? = null,
    val lastRunAt: String? = null,
    val lastStatus: String = "idle",
    val lastSummary: String? = null,
    val nextRunAt: String? = null,
    val createdAt: String = "",
    val updatedAt: String = "",
)

@Serializable
data class ScheduledTasksResponse(
    val tasks: List<ScheduledTaskItem> = emptyList(),
)

@Serializable
data class ScheduledTaskMutationResponse(
    val task: ScheduledTaskItem,
)

@Immutable
@Serializable
data class ScheduledTaskRunItem(
    val id: String,
    val taskId: String,
    val status: String = "running",
    val exitCode: Int? = null,
    val output: String = "",
    val startedAt: String = "",
    val finishedAt: String? = null,
    val durationMs: Long? = null,
)

@Serializable
data class ScheduledTaskRunsResponse(
    val runs: List<ScheduledTaskRunItem> = emptyList(),
)

@Serializable
data class ScheduledTaskRunNowResponse(
    val run: ScheduledTaskRunItem,
)

// --- P2-1: Turn Checkpoints & Rollback ---

@Immutable
@Serializable
data class TurnCheckpointItem(
    val id: String,
    val threadId: String,
    val messageId: String? = null,
    val seq: Int = 0,
    val label: String = "",
    val kind: String = "turn",
    val treeSha: String = "",
    val baseHead: String? = null,
    val branch: String? = null,
    val fileCount: Int = 0,
    val createdAt: String = "",
)

@Serializable
data class TurnCheckpointsResponse(
    val checkpoints: List<TurnCheckpointItem> = emptyList(),
)

@Serializable
data class TurnCheckpointCreateResponse(
    val checkpoint: TurnCheckpointItem,
    val checkpoints: List<TurnCheckpointItem> = emptyList(),
)

@Immutable
@Serializable
data class CheckpointDiffSummary(
    val checkpointId: String = "",
    val treeSha: String = "",
    val filesChanged: Int = 0,
    val insertions: Int = 0,
    val deletions: Int = 0,
    val statText: String = "",
    val diffPreview: String = "",
)

@Serializable
data class CheckpointRestoreResponse(
    val restored: TurnCheckpointItem,
    val safetyCheckpoint: TurnCheckpointItem? = null,
    val removedFiles: Int = 0,
    val restoredFiles: Int = 0,
    val checkpoints: List<TurnCheckpointItem> = emptyList(),
)

// --- P2-2: Message Queue & Thread Fork ---

@Immutable
@Serializable
data class QueuedMessageItem(
    val id: String,
    val threadId: String,
    val text: String = "",
    val mode: String = "follow_up",
    val attachmentIds: List<String> = emptyList(),
    val position: Int = 0,
    val createdAt: String = "",
)

@Serializable
data class QueuedMessagesResponse(
    val items: List<QueuedMessageItem> = emptyList(),
)

@Serializable
data class EnqueueMessageResponse(
    val item: QueuedMessageItem,
    val items: List<QueuedMessageItem> = emptyList(),
)

@Serializable
data class ForkThreadResponse(
    val thread: ThreadSummary,
    val copiedMessages: Int = 0,
    val sourceThreadId: String = "",
    val upToMessageId: String? = null,
    val nativeForked: Boolean = false,
    val worktreeCreated: Boolean = false,
    val hubWorktreeCreated: Boolean = false,
    val worktreeFallback: Boolean = false,
    val worktreeMeta: WorktreeOperationMeta? = null,
)

@Immutable
@Serializable
data class ThreadMarkdownExportResponse(
    val threadId: String = "",
    val title: String = "",
    val filename: String = "",
    val source: String = "local",
    val markdown: String = "",
)

// --- P2-3: Engine & Host Doctor ---

@Immutable
@Serializable
data class DoctorCheckItem(
    val id: String,
    val category: String = "engine",
    val name: String = "",
    val status: String = "ok",
    val summary: String = "",
    val detail: String? = null,
    val version: String? = null,
    val path: String? = null,
    val fixCommand: String? = null,
)

@Immutable
@Serializable
data class DoctorReport(
    val checkedAt: String = "",
    val overallStatus: String = "ok",
    val okCount: Int = 0,
    val warnCount: Int = 0,
    val errorCount: Int = 0,
    val checks: List<DoctorCheckItem> = emptyList(),
)

// --- Wave 3: SQLite Storage Health & On-Demand Compaction ---

@Immutable
@Serializable
data class DatabaseStorageStatsDto(
    val pageCount: Long = 0L,
    val pageSize: Long = 4096L,
    val freelistCount: Long = 0L,
    val dbLogicalBytes: Long = 0L,
    val messageCount: Int = 0,
    val uncompressedToolCallCount: Int = 0,
    val uncompressedThinkingCount: Int = 0,
    val uncompressedArtifactVersionCount: Int = 0,
    val artifactCount: Int = 0,
    val softDeletedArtifactCount: Int = 0,
    val softDeletedArtifactVersionCount: Int = 0,
    val softDeletedArtifactBytes: Long = 0L,
    val stalePairingTokenCount: Int = 0,
    val deviceCount: Int = 0,
    val ftsHealthy: Boolean = true,
    val ftsVersion: String = "ext-v2",
)

@Immutable
@Serializable
data class DatabaseStatsResponse(
    val dbFileBytes: Long = 0L,
    val walFileBytes: Long = 0L,
    val shmFileBytes: Long = 0L,
    val stats: DatabaseStorageStatsDto = DatabaseStorageStatsDto(),
)

@Immutable
@Serializable
data class DatabaseCompactionResultDto(
    val compressedMessages: Int = 0,
    val compressedThinking: Int = 0,
    val compressedArtifacts: Int = 0,
    val purgedArtifacts: Int = 0,
    val purgedArtifactVersions: Int = 0,
    val purgedPairingTokens: Int = 0,
    val purgedStaleRecords: Int = 0,
    val ftsRebuilt: Boolean = false,
    val savedBytes: Long = 0L,
    val pageCountBefore: Long = 0L,
    val pageCountAfter: Long = 0L,
    val freelistBefore: Long = 0L,
    val freelistAfter: Long = 0L,
    val vacuumed: Boolean = false,
)

@Immutable
@Serializable
data class DatabaseCompactResponse(
    val ok: Boolean = true,
    val result: DatabaseCompactionResultDto = DatabaseCompactionResultDto(),
    val dbFileBytes: Long = 0L,
    val walFileBytes: Long = 0L,
    val shmFileBytes: Long = 0L,
    val stats: DatabaseStorageStatsDto = DatabaseStorageStatsDto(),
)

// --- P2-4: Project Script Actions & Git Branch/Sync/Stash/Discard ---

@Immutable
@Serializable
data class ProjectActionItem(
    val id: String,
    val label: String,
    val command: String,
    val source: String = "script",
    val description: String? = null,
)

@Serializable
data class ProjectActionsResponse(
    val actions: List<ProjectActionItem> = emptyList(),
)

@Immutable
@Serializable
data class GitStashEntry(
    val ref: String,
    val summary: String = "",
    val relativeTime: String = "",
)

@Serializable
data class GitStashesResponse(
    val stashes: List<GitStashEntry> = emptyList(),
)

@Serializable
data class GitStashDiffResponse(
    val ref: String = "",
    val files: List<GitDiffFile> = emptyList(),
)

@Serializable
data class GitSyncActionResponse(
    val ok: Boolean = true,
    val branch: String? = null,
    val output: String = "",
    val stashes: List<GitStashEntry> = emptyList(),
)

@Serializable
data class GitDiscardResponse(
    val ok: Boolean = true,
    val path: String = "",
    val kind: String = "restored",
)

// --- P3-1: GitHub PR & CI Loop ---

@Immutable
@Serializable
data class GitHubPrChecksSummary(
    val pass: Int = 0,
    val fail: Int = 0,
    val pending: Int = 0,
    val state: String = "none",
)

@Immutable
@Serializable
data class GitHubPrItem(
    val number: Int,
    val title: String = "",
    val state: String = "OPEN",
    val isDraft: Boolean = false,
    val headRefName: String = "",
    val baseRefName: String = "",
    val author: String = "",
    val url: String = "",
    val updatedAt: String = "",
    val additions: Int = 0,
    val deletions: Int = 0,
    val changedFiles: Int = 0,
    val reviewDecision: String? = null,
    val checks: GitHubPrChecksSummary = GitHubPrChecksSummary(),
)

@Immutable
@Serializable
data class GitHubWorkflowRunItem(
    val databaseId: Long,
    val displayTitle: String = "",
    val workflowName: String = "",
    val headBranch: String = "",
    val headSha: String = "",
    val status: String = "",
    val conclusion: String = "",
    val event: String = "",
    val createdAt: String = "",
    val updatedAt: String = "",
    val url: String = "",
)

@Immutable
@Serializable
data class GitHubRepoMeta(
    val nameWithOwner: String = "",
    val defaultBranch: String = "main",
    val url: String = "",
)

@Serializable
data class GitHubOverviewResponse(
    val provider: String = "github",
    val available: Boolean = false,
    val reason: String? = null,
    val repo: GitHubRepoMeta? = null,
    val currentBranch: String? = null,
    val currentBranchPr: GitHubPrItem? = null,
    val prs: List<GitHubPrItem> = emptyList(),
    val runs: List<GitHubWorkflowRunItem> = emptyList(),
    val fetchedAt: String = "",
)

@Immutable
@Serializable
data class GitHubRunJobSummary(
    val name: String = "",
    val status: String = "",
    val conclusion: String = "",
)

@Serializable
data class GitHubRunFailedLogResponse(
    val runId: Long,
    val displayTitle: String = "",
    val workflowName: String = "",
    val headBranch: String = "",
    val headSha: String = "",
    val conclusion: String = "",
    val url: String = "",
    val failedJobs: List<GitHubRunJobSummary> = emptyList(),
    val logTail: String = "",
    val truncated: Boolean = false,
)

@Serializable
data class GitHubCreatePrResult(
    val ok: Boolean = true,
    val url: String = "",
    val number: Int? = null,
    val title: String = "",
    val message: String = "",
)

@Serializable
data class GitHubMergePrResult(
    val ok: Boolean = true,
    val number: Int = 0,
    val method: String = "squash",
    val message: String = "",
)

// --- Wave P2-B: Cross-Project PR Inbox & File-Level Viewed Tracking ---

@Immutable
@Serializable
data class PullRequestInboxItem(
    val provider: String = "github",
    val projectId: String = "",
    val projectName: String = "",
    val hasFavicon: Boolean = false,
    val repo: String = "",
    val repoUrl: String = "",
    val number: Int = 0,
    val title: String = "",
    val state: String = "OPEN",
    val isDraft: Boolean = false,
    val headRefName: String = "",
    val baseRefName: String = "",
    val headSha: String? = null,
    val author: String = "",
    val labels: List<String> = emptyList(),
    val url: String = "",
    val updatedAt: String = "",
    val additions: Int = 0,
    val deletions: Int = 0,
    val changedFiles: Int = 0,
    val viewedCount: Int = 0,
    val reviewDecision: String? = null,
    val checks: GitHubPrChecksSummary = GitHubPrChecksSummary(),
    val linkedThreadId: String? = null,
)

@Immutable
@Serializable
data class PullRequestInboxProjectStatus(
    val provider: String? = null,
    val projectId: String = "",
    val projectName: String = "",
    val hasFavicon: Boolean = false,
    val repo: String? = null,
    val available: Boolean = false,
    val reason: String? = null,
    val prCount: Int = 0,
)

@Serializable
data class PullRequestInboxResponse(
    val state: String = "open",
    val pulls: List<PullRequestInboxItem> = emptyList(),
    val projects: List<PullRequestInboxProjectStatus> = emptyList(),
    val totalOpen: Int = 0,
    val fetchedAt: String = "",
    val cached: Boolean = false,
)

@Immutable
@Serializable
data class PullRequestDetailPr(
    val number: Int = 0,
    val title: String = "",
    val body: String = "",
    val state: String = "OPEN",
    val isDraft: Boolean = false,
    val headRefName: String = "",
    val baseRefName: String = "",
    val headSha: String? = null,
    val author: String = "",
    val labels: List<String> = emptyList(),
    val url: String = "",
    val updatedAt: String = "",
    val additions: Int = 0,
    val deletions: Int = 0,
    val changedFiles: Int = 0,
    val reviewDecision: String? = null,
    val checks: GitHubPrChecksSummary = GitHubPrChecksSummary(),
)

@Immutable
@Serializable
data class PullRequestReviewFileItem(
    val path: String = "",
    val previousPath: String? = null,
    val status: String = "modified",
    val additions: Int = 0,
    val deletions: Int = 0,
    val blobSha: String = "",
    val patch: String = "",
    val truncated: Boolean = false,
    val viewed: Boolean = false,
    val viewedHeadSha: String? = null,
    val staleSinceViewed: Boolean = false,
)

@Immutable
@Serializable
data class PullRequestCommentItem(
    val id: String = "",
    val author: String = "",
    val body: String = "",
    val createdAt: String = "",
    val url: String? = null,
    val reviewState: String? = null,
)

@Serializable
data class PullRequestFilesDetailResponse(
    val provider: String = "github",
    val projectId: String = "",
    val projectName: String = "",
    val repo: GitHubRepoMeta = GitHubRepoMeta(),
    val pr: PullRequestDetailPr = PullRequestDetailPr(),
    val headSha: String = "",
    val viewedCount: Int = 0,
    val linkedThreadId: String? = null,
    val files: List<PullRequestReviewFileItem> = emptyList(),
    val comments: List<PullRequestCommentItem> = emptyList(),
    val fetchedAt: String = "",
)

@Serializable
data class PullRequestViewedUpdateResponse(
    val viewedCount: Int = 0,
    val viewedPaths: List<String> = emptyList(),
)

/** Wave P12-1: 切换 PR / MR 的草稿（Draft）与就绪（Ready）状态结果。 */
@Serializable
data class PullRequestDraftUpdateResponse(
    val ok: Boolean = true,
    val isDraft: Boolean = false,
    val message: String = "",
)

/** Wave P12-1: 重跑失败 CI 工作流 / Pipeline 响应。 */
@Serializable
data class WorkflowRerunResponse(
    val ok: Boolean = true,
    val runId: Long = 0L,
    val message: String = "",
)

// --- Wave P3: Cross-Platform Issue Inbox & Comments ---

@Immutable
@Serializable
data class IssueInboxItem(
    val provider: String = "github",
    val projectId: String = "",
    val projectName: String = "",
    val hasFavicon: Boolean = false,
    val repo: String = "",
    val repoUrl: String = "",
    val number: Int = 0,
    val title: String = "",
    val state: String = "OPEN",
    val author: String = "",
    val labels: List<String> = emptyList(),
    val assignees: List<String> = emptyList(),
    val commentsCount: Int = 0,
    val url: String = "",
    val updatedAt: String = "",
    val createdAt: String = "",
    val bodyPreview: String = "",
)

@Immutable
@Serializable
data class IssueInboxProjectStatus(
    val provider: String? = null,
    val projectId: String = "",
    val projectName: String = "",
    val hasFavicon: Boolean = false,
    val repo: String? = null,
    val available: Boolean = false,
    val reason: String? = null,
    val issueCount: Int = 0,
)

@Serializable
data class IssueInboxResponse(
    val state: String = "open",
    val issues: List<IssueInboxItem> = emptyList(),
    val projects: List<IssueInboxProjectStatus> = emptyList(),
    val totalOpen: Int = 0,
    val fetchedAt: String = "",
    val cached: Boolean = false,
)

@Immutable
@Serializable
data class IssueDetailItem(
    val number: Int = 0,
    val title: String = "",
    val state: String = "OPEN",
    val author: String = "",
    val labels: List<String> = emptyList(),
    val assignees: List<String> = emptyList(),
    val commentsCount: Int = 0,
    val url: String = "",
    val updatedAt: String = "",
    val createdAt: String = "",
    val bodyPreview: String = "",
    val body: String = "",
)

@Immutable
@Serializable
data class IssueCommentItem(
    val id: String = "",
    val author: String = "",
    val body: String = "",
    val createdAt: String = "",
    val url: String? = null,
)

@Serializable
data class IssueDetailResponse(
    val provider: String = "github",
    val projectId: String = "",
    val projectName: String = "",
    val repo: GitHubRepoMeta = GitHubRepoMeta(),
    val issue: IssueDetailItem = IssueDetailItem(),
    val comments: List<IssueCommentItem> = emptyList(),
    val fetchedAt: String = "",
)

@Serializable
data class IssuePostCommentResponse(
    val ok: Boolean = true,
    val comment: IssueCommentItem = IssueCommentItem(),
)

@Serializable
data class CreatedVcsIssueSummary(
    val number: Int = 0,
    val title: String = "",
    val state: String = "OPEN",
    val author: String = "",
    val labels: List<String> = emptyList(),
    val url: String = "",
    val createdAt: String = "",
    val updatedAt: String = "",
    val bodyPreview: String = "",
)

@Serializable
data class CreateIssueResponse(
    val ok: Boolean = true,
    val provider: String = "github",
    val projectId: String = "",
    val repo: String = "",
    val issue: CreatedVcsIssueSummary = CreatedVcsIssueSummary(),
)

@Serializable
data class PrReviewSubmitResponse(
    val ok: Boolean = true,
    val event: String = "comment",
    val message: String = "",
)

@Serializable
data class IssueStateUpdateResponse(
    val ok: Boolean = true,
    val state: String = "OPEN",
    val message: String = "",
)

@Serializable
data class CloneProjectResponse(
    val project: ProjectRecord,
    val clonedPath: String = "",
    val repoSlug: String = "",
    val cloneUrl: String = "",
    val provider: String? = null,
    val alreadyExisted: Boolean = false,
)

// --- P3-2: Global Activity Inbox & Local Offline Outbox ---

@Immutable
@Serializable
data class ActivityItem(
    val id: String,
    val kind: String,
    val severity: String = "info",
    val title: String = "",
    val subtitle: String = "",
    val threadId: String? = null,
    val projectName: String? = null,
    val badge: String = "",
    val timestamp: String = "",
)

@Serializable
data class ActivityFeedResponse(
    val attentionCount: Int = 0,
    val runningCount: Int = 0,
    val queuedCount: Int = 0,
    val items: List<ActivityItem> = emptyList(),
    val generatedAt: String = "",
)

@Immutable
@Serializable
data class OfflineOutboxItem(
    val id: String,
    val threadId: String,
    val text: String,
    val mode: String = "auto",
    val createdAt: String = "",
)

// --- P3-4: Git Worktree Manager & Global Full-Text Search ---

@Immutable
@Serializable
data class WorktreeSetupScriptResult(
    val ran: Boolean = false,
    val ok: Boolean = true,
    val command: String = "",
    val output: String? = null,
    val error: String? = null,
)

@Immutable
@Serializable
data class WorktreeOperationMeta(
    val startedFromOrigin: Boolean = false,
    val resolvedBaseRef: String = "",
    val submodulesStatus: String = "not_needed",
    val submodulesWarning: String? = null,
    val setupScript: WorktreeSetupScriptResult? = null,
    val transferredChanges: Boolean = false,
    val transferWarning: String? = null,
)

@Immutable
@Serializable
data class GitWorktreeItem(
    val path: String,
    val head: String = "",
    val branch: String? = null,
    val isMain: Boolean = false,
    val isBare: Boolean = false,
    val isDetached: Boolean = false,
    val isCurrent: Boolean = false,
    val isManaged: Boolean = true,
    val dirtyCount: Int = 0,
    val locked: Boolean = false,
    val prunable: Boolean = false,
    val threadId: String? = null,
    val threadTitle: String? = null,
    val linkedThreadCount: Int = 0,
)

@Serializable
data class GitWorktreesResponse(
    val isRepo: Boolean = false,
    val mainRoot: String? = null,
    val worktrees: List<GitWorktreeItem> = emptyList(),
    val branches: List<String> = emptyList(),
    val hasSetupScript: Boolean = false,
    val setupScriptPreview: String? = null,
    val repoSubmodulePolicy: String? = null,
)

@Serializable
data class ProjectWorktreeOptionsResponse(
    val isRepo: Boolean = false,
    val mainRoot: String? = null,
    val currentBranch: String? = null,
    val branches: List<String> = emptyList(),
    val worktrees: List<GitWorktreeItem> = emptyList(),
    val hasSetupScript: Boolean = false,
    val setupScriptPreview: String? = null,
    val repoSubmodulePolicy: String? = null,
)

@Serializable
data class DeleteThreadResponse(
    val ok: Boolean = true,
    val worktreeRemoved: Boolean = false,
    val branchDeleted: Boolean = false,
    val worktreeError: String? = null,
)

@Serializable
data class WorktreeThreadResult(
    val thread: ThreadSummary,
    val worktreeMeta: WorktreeOperationMeta? = null,
)

@Serializable
data class GitWorktreeMergeResponse(
    val ok: Boolean = true,
    val sourceBranch: String = "",
    val targetBranch: String = "",
    val output: String = "",
)

@Serializable
data class GitWorktreeRemoveResponse(
    val ok: Boolean = true,
    val removedPath: String = "",
    val mainRoot: String = "",
    val branchDeleted: Boolean = false,
)

@Immutable
@Serializable
data class GlobalSearchHit(
    val kind: String, // "thread" | "message" | "artifact" | "hub_session"
    val id: String,
    val threadId: String? = null,
    val externalId: String? = null,
    val threadTitle: String = "",
    val projectName: String? = null,
    val role: String? = null,
    val artifactId: String? = null,
    val artifactKind: String? = null,
    val snippet: String = "",
    val timestamp: String = "",
)

@Serializable
data class GlobalSearchResponse(
    val query: String = "",
    val total: Int = 0,
    val hits: List<GlobalSearchHit> = emptyList(),
)

// --- Antigravity 能力中心 (MCP / Plugins / Rules & Skills / Storage & CLI) ---

@Immutable
@Serializable
data class AgyMcpServerInfo(
    val name: String,
    val transport: String = "stdio", // "stdio" | "http" | "sse" | "plugin"
    val commandOrUrl: String = "",
    val args: List<String> = emptyList(),
    val enabled: Boolean = true,
    val envKeys: List<String> = emptyList(),
    val source: String = "global",
    val readOnly: Boolean = false,
    val runtimeStatus: String? = null, // "ready" | "error" | "connecting" | "disabled" | "unknown"
    val serverVersion: String? = null,
    val toolsCount: Int? = null,
    val toolNames: List<String> = emptyList(),
    val toolErrors: List<String> = emptyList(),
    val hubServerName: String? = null,
    val hasAuthToken: Boolean = false,
    val authUrl: String? = null,
    val supportsOAuth: Boolean = false,
    val canHubToggle: Boolean = false,
)

@Immutable
@Serializable
data class AgyPluginInfo(
    val name: String,
    val enabled: Boolean = true,
    val version: String = "",
    val source: String = "",
    val path: String = "",
    val skills: List<String> = emptyList(),
    val rules: List<String> = emptyList(),
    val mcpServers: List<String> = emptyList(),
    val hooks: List<String> = emptyList(),
    val displayName: String? = null,
    val description: String? = null,
    val readme: String? = null,
    val logoUrl: String? = null,
    val isBuiltin: Boolean = false,
    val marketplaceId: String? = null,
    val updateAvailableVersion: String? = null,
    val sidecarsCount: Int = 0,
    val homepage: String? = null,
    val repository: String? = null,
)

@Immutable
@Serializable
data class AgyCustomizationItem(
    val kind: String = "rule", // "rule" | "skill" | "hook" | "agent" | "command"
    val name: String = "",
    val description: String = "",
    val scope: String = "global", // "workspace" | "global" | "plugin" | "builtin"
    val path: String = "",
    val sizeBytes: Long = 0L,
    val editable: Boolean = false,
    val hubStatus: String? = null, // "enabled" | "disabled" | "error"
    val pluginName: String? = null,
)

@Immutable
@Serializable
data class HubAuthAccountInfo(
    val accountId: String = "",
    val label: String? = null,
    val email: String? = null,
    val isDefault: Boolean = false,
)

@Immutable
@Serializable
data class HubAuthProviderInfo(
    val plugin: String = "",
    val provider: String = "",
    val type: String = "oauth2",
    val displayName: String = "",
    val accounts: List<HubAuthAccountInfo> = emptyList(),
)

@Immutable
@Serializable
data class HubOAuthStartResponse(
    val serverName: String = "",
    val authUrl: String = "",
    val accountId: String? = null,
    val mode: Int = 2,
)

@Immutable
@Serializable
data class HubBackgroundTaskInfo(
    val taskId: String = "",
    val conversationId: String = "",
    val stepIndex: Int = 0,
    val toolName: String = "",
    val title: String = "",
    val startedAt: String? = null,
    val isDaemon: Boolean = false,
)

@Serializable
data class HubBackgroundTasksResponse(
    val hubConnected: Boolean = false,
    val tasks: List<HubBackgroundTaskInfo> = emptyList(),
)

@Immutable
@Serializable
data class AgyCustomizationContentResponse(
    val path: String = "",
    val name: String = "",
    val kind: String = "rule",
    val scope: String = "global",
    val editable: Boolean = false,
    val content: String = "",
    val sizeBytes: Long = 0L,
    val truncated: Boolean = false,
)

@Serializable
data class AgyCustomizationWriteResponse(
    val ok: Boolean = true,
    val path: String = "",
    val sizeBytes: Long = 0L,
)

@Immutable
@Serializable
data class AgyStoredConversationInfo(
    val id: String = "",
    val title: String = "",
    val sizeBytes: Long = 0L,
    val updatedAt: String? = null,
    val isSubagent: Boolean = false,
)

@Immutable
@Serializable
data class AgyStorageReclaimPolicy(
    val enabled: Boolean = false,
    val mode: String = "compact_and_clean",
    val maxAgeDays: Int = 14,
    val keepRecentCount: Int = 20,
    val minSizeMb: Int = 0,
    val intervalHours: Int = 24,
    val protectPinned: Boolean = true,
    val lastRunAt: String? = null,
    val lastRunStatus: String? = null,
    val lastRunSummary: String? = null,
    val lastFreedBytes: Long = 0L,
    val lastReclaimedCount: Int = 0,
)

@Immutable
@Serializable
data class AgyStorageReclaimPolicyResponse(
    val ok: Boolean = true,
    val policy: AgyStorageReclaimPolicy = AgyStorageReclaimPolicy(),
)

@Immutable
@Serializable
data class AgyStorageReclaimCandidate(
    val id: String = "",
    val title: String = "",
    val sizeBytes: Long = 0L,
    val updatedAt: String? = null,
    val isSubagent: Boolean = false,
    val action: String = "clean",
)

@Immutable
@Serializable
data class AgyStorageReclaimRunResult(
    val ok: Boolean = true,
    val dryRun: Boolean = true,
    val mode: String = "compact_and_clean",
    val dataDirs: List<String> = emptyList(),
    val matchedMainCount: Int = 0,
    val matchedSubagentCount: Int = 0,
    val orphanBrainCount: Int = 0,
    val estimatedFreedBytes: Long = 0L,
    val freedBytes: Long = 0L,
    val compactOutput: String? = null,
    val cleanOutput: String? = null,
    val summary: String = "",
    val sampleItems: List<AgyStorageReclaimCandidate> = emptyList(),
    val policy: AgyStorageReclaimPolicy = AgyStorageReclaimPolicy(),
)

@Immutable
@Serializable
data class AgyStorageSummary(
    val dataDir: String? = null,
    val totalBytes: Long = 0L,
    val conversationCount: Int = 0,
    val subagentCount: Int = 0,
    val topConversations: List<AgyStoredConversationInfo> = emptyList(),
    val reclaimPolicy: AgyStorageReclaimPolicy? = null,
)

@Immutable
@Serializable
data class AgyCapabilitiesOverview(
    val cliVersion: String? = null,
    val homePath: String = "",
    val workspacePath: String? = null,
    val mcpServers: List<AgyMcpServerInfo> = emptyList(),
    val plugins: List<AgyPluginInfo> = emptyList(),
    val customizations: List<AgyCustomizationItem> = emptyList(),
    val storage: AgyStorageSummary = AgyStorageSummary(),
    val hubConnected: Boolean = false,
    val hubPermissionPreset: String? = null,
    val authProviders: List<HubAuthProviderInfo> = emptyList(),
    val backgroundTasks: List<HubBackgroundTaskInfo> = emptyList(),
)

// --- Antigravity Hub 插件商店、自定义市场与全局权限 ---

@Immutable
@Serializable
data class HubMarketplaceGroup(
    val id: String = "",
    val displayName: String = "",
    val description: String = "",
    val count: Int = 0,
)

@Immutable
@Serializable
data class HubMarketplaceItem(
    val id: String = "",
    val marketplace: String = "",
    val displayName: String = "",
    val description: String = "",
    val logoUrl: String? = null,
    val version: String? = null,
    val author: String? = null,
    val homepage: String? = null,
    val repository: String? = null,
    val featured: Boolean = false,
    val categoryIds: List<String> = emptyList(),
    val installed: Boolean = false,
    val installedPluginName: String? = null,
    val installedVersion: String? = null,
    val updateAvailable: Boolean = false,
    val latestVersion: String? = null,
    val isBuiltin: Boolean = false,
    val requiresOAuthHint: Boolean = false,
)

@Immutable
@Serializable
data class HubCustomMarketplaceInfo(
    val name: String = "",
    val source: String = "",
    val gitRef: String = "",
    val autoSync: Boolean = false,
    val pluginCount: Int = 0,
    val lastSyncedAt: String? = null,
    val error: String? = null,
)

@Immutable
@Serializable
data class HubMarketplaceCatalog(
    val hubConnected: Boolean = false,
    val totalCount: Int = 0,
    val featuredIds: List<String> = emptyList(),
    val groups: List<HubMarketplaceGroup> = emptyList(),
    val items: List<HubMarketplaceItem> = emptyList(),
    val customMarketplaces: List<HubCustomMarketplaceInfo> = emptyList(),
    val fetchedAt: String = "",
)

@Immutable
@Serializable
data class HubMarketplaceItemDetail(
    val item: HubMarketplaceItem = HubMarketplaceItem(),
    val readme: String? = null,
    val skills: List<String> = emptyList(),
    val mcpServers: List<String> = emptyList(),
    val sidecarsCount: Int = 0,
    val suggestedPrompts: List<String> = emptyList(),
    val authProviders: List<String> = emptyList(),
)

@Serializable
data class HubMarketplaceInstallResponse(
    val ok: Boolean = true,
    val id: String = "",
    val isUpgrade: Boolean = false,
    val requiresOAuthHint: Boolean = false,
)

@Serializable
data class HubPluginUninstallResponse(
    val ok: Boolean = true,
    val pluginId: String = "",
)

@Serializable
data class HubAddCustomMarketplaceResponse(
    val ok: Boolean = true,
    val marketplaces: List<HubCustomMarketplaceInfo> = emptyList(),
)

@Immutable
@Serializable
data class HubPermissionPresetOption(
    val id: String = "",
    val label: String = "",
    val description: String = "",
)

@Immutable
@Serializable
data class HubPluginPermissionGrant(
    val id: String = "",
    val pluginName: String = "",
    val scope: String = "",
    val description: String = "",
)

@Immutable
@Serializable
data class HubPermissionGrantsConfig(
    val allow: List<String> = emptyList(),
    val deny: List<String> = emptyList(),
    val ask: List<String> = emptyList(),
)

@Immutable
@Serializable
data class HubPermissionsState(
    val hubConnected: Boolean = false,
    val globalPreset: String? = null,
    val availablePresets: List<HubPermissionPresetOption> = emptyList(),
    val artifactReviewMode: String? = null,
    val availableArtifactReviewModes: List<HubPermissionPresetOption> = emptyList(),
    val grants: HubPermissionGrantsConfig = HubPermissionGrantsConfig(),
    val pluginGrants: List<HubPluginPermissionGrant> = emptyList(),
)

@Serializable
data class CompactAgyConversationsResult(
    val ok: Boolean = true,
    val dryRun: Boolean = false,
    val undo: Boolean = false,
    val output: String = "",
)

@Serializable
data class AgyChangelogResponse(
    val ok: Boolean = true,
    val changelog: String = "",
)

@Serializable
data class AgyActionOkResponse(
    val ok: Boolean = true,
    val name: String? = null,
    val enabled: Boolean? = null,
)

// --- Agent CLI Updates Management (agy / pi / claude / codex) ---

@Immutable
@Serializable
data class AgentUpdateActionResult(
    val driver: String,
    val ok: Boolean,
    val action: String = "update",
    val updated: Boolean = false,
    val previousVersion: String? = null,
    val currentVersion: String? = null,
    val command: String = "",
    val durationMs: Long = 0L,
    val recycledIdleSessions: Int = 0,
    val message: String = "",
    val output: String = "",
    val executedAt: String = "",
)

@Immutable
@Serializable
data class AgentUpdateInfo(
    val driver: String,
    val name: String,
    val description: String = "",
    val installed: Boolean = false,
    val binPath: String? = null,
    val installSource: String = "missing",
    val packageName: String? = null,
    val currentVersion: String? = null,
    val rawVersion: String? = null,
    val latestVersion: String? = null,
    val latestPublishedAt: String? = null,
    val updateCheckMode: String = "npm_registry",
    val updateAvailable: Boolean = false,
    val canUpdate: Boolean = false,
    val canInstall: Boolean = false,
    val updateCommand: String = "",
    val activeRunningThreads: Int = 0,
    val updating: Boolean = false,
    val changelogPreview: String? = null,
    val releaseUrl: String? = null,
    val checkError: String? = null,
    val lastResult: AgentUpdateActionResult? = null,
)

@Immutable
@Serializable
data class AgentUpdatesOverview(
    val checkedAt: String = "",
    val updatingDrivers: List<String> = emptyList(),
    val installedCount: Int = 0,
    val updatableCount: Int = 0,
    val agents: List<AgentUpdateInfo> = emptyList(),
)

@Serializable
data class AgentUpdateApplyResponse(
    val result: AgentUpdateActionResult,
    val agent: AgentUpdateInfo,
)

@Serializable
data class AgentUpdateAllResponse(
    val results: List<AgentUpdateActionResult> = emptyList(),
    val overview: AgentUpdatesOverview = AgentUpdatesOverview(),
)

// ── Pi 插件与扩展管理（settings.json packages / extensions / mcp / skills）──

@Immutable
@Serializable
data class PiPackageInfo(
    val source: String,
    val name: String,
    val kind: String = "npm",
    val installed: Boolean = false,
    val installedVersion: String? = null,
    val latestVersion: String? = null,
    val updateAvailable: Boolean = false,
    val description: String? = null,
    val installPath: String? = null,
    val homepage: String? = null,
    val checkError: String? = null,
)

@Immutable
@Serializable
data class PiLocalExtensionInfo(
    val name: String,
    val path: String,
    val sizeBytes: Long = 0L,
)

@Immutable
@Serializable
data class PiMcpServerSummary(
    val name: String,
    val command: String,
    val description: String? = null,
)

@Immutable
@Serializable
data class PiPackagesOverview(
    val agentDir: String = "",
    val piBin: String? = null,
    val checkedAt: String = "",
    val installedCount: Int = 0,
    val updatableCount: Int = 0,
    val packages: List<PiPackageInfo> = emptyList(),
    val localExtensions: List<PiLocalExtensionInfo> = emptyList(),
    val mcpServers: List<PiMcpServerSummary> = emptyList(),
    val skillsCount: Int = 0,
)

@Serializable
data class PiPackageActionResponse(
    val ok: Boolean = false,
    val action: String = "update",
    val source: String? = null,
    val updatedCount: Int = 0,
    val previousVersion: String? = null,
    val currentVersion: String? = null,
    val recycledIdleSessions: Int = 0,
    val command: String = "",
    val durationMs: Long = 0L,
    val message: String = "",
    val output: String = "",
    val overview: PiPackagesOverview = PiPackagesOverview(),
)

// ── 单实例 Antigravity 托管运行时与 ACP 原生认证 ──

@Immutable
@Serializable
data class AntigravityManagedConfig(
    val binaryPath: String = "",
    val authMethod: String = "oauth-personal",
    val gcpProject: String = "",
    val gcpLocation: String = "",
    val hasApiKey: Boolean = false,
)

@Immutable
@Serializable
data class AntigravityInstallProgress(
    val phase: String = "idle",
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val percent: Int = 0,
    val message: String? = null,
)

@Immutable
@Serializable
data class AntigravityRuntimeStatus(
    val source: String = "uninstalled",
    val installed: Boolean = false,
    val managedInstalled: Boolean = false,
    val managedVersion: String = "1.6.0",
    val activeVersion: String? = null,
    val latestVersion: String? = null,
    val updateAvailable: Boolean = false,
    val executablePath: String? = null,
    val harnessPath: String? = null,
    val profileDir: String = "",
    val signedIn: Boolean = false,
    val signedInEmail: String? = null,
    val platformSupported: Boolean = true,
    val downloadBytes: Long? = null,
    val config: AntigravityManagedConfig = AntigravityManagedConfig(),
    val install: AntigravityInstallProgress = AntigravityInstallProgress(),
    val configIssue: String? = null,
)

@Immutable
@Serializable
data class AntigravityAuthStatus(
    val phase: String = "idle",
    val flowId: String? = null,
    val authMethod: String = "oauth-personal",
    val usesBrowser: Boolean = true,
    val authMode: String? = null,
    val signedIn: Boolean = false,
    val authorizationUrl: String? = null,
    val expiresAt: String? = null,
    val message: String? = null,
)

@Serializable
data class AntigravityRuntimeResponse(
    val runtime: AntigravityRuntimeStatus = AntigravityRuntimeStatus(),
    val auth: AntigravityAuthStatus? = null,
)

@Serializable
data class AntigravityCancelInstallResponse(
    val cancelled: Boolean = false,
    val runtime: AntigravityRuntimeStatus = AntigravityRuntimeStatus(),
)

@Serializable
data class AntigravityAuthResponse(
    val auth: AntigravityAuthStatus = AntigravityAuthStatus(),
    val runtime: AntigravityRuntimeStatus? = null,
)

@Immutable
@Serializable
data class ThreadTitleNamingSettings(
    val mode: String = "smart",
    val channelId: String? = null,
    val provider: String? = null,
    val modelId: String? = null,
    val customPrompt: String? = null,
)

@Immutable
@Serializable
data class ThreadTitleCandidateModel(
    val provider: String = "",
    val modelId: String = "",
    val name: String = "",
    val source: String = "pi-provider",
    val channelId: String? = null,
    val agentLabel: String? = null,
    val recommended: Boolean = false,
)

@Serializable
data class TitleNamingSettingsResponse(
    val settings: ThreadTitleNamingSettings = ThreadTitleNamingSettings(),
    val candidates: List<ThreadTitleCandidateModel> = emptyList(),
)

@Serializable
data class SummarizeThreadTitleResponse(
    val thread: ThreadSummary? = null,
    val title: String = "",
    val source: String = "smart",
    val modelUsed: String? = null,
    val fallbackReason: String? = null,
)

// --- Milestone 3: Hub Battle Mode (Best of N), Cloud MCP Catalog & Live MCP Resources ---

@Immutable
@Serializable
data class HubBattleArmToolItem(
    val toolName: String = "",
    val summary: String = "",
    val status: String = "done", // "running" | "done" | "error"
)

@Immutable
@Serializable
data class HubBattleArmState(
    val conversationId: String = "",
    val index: Int = 0,
    val model: String = "",
    val modelLabel: String = "",
    val status: String = "idle", // "running" | "completed" | "idle" | "error" | "eliminated"
    val eliminated: Boolean = false,
    val armWorkspaceUri: String? = null,
    val assistantText: String = "",
    val thinkingText: String? = null,
    val recentTools: List<HubBattleArmToolItem> = emptyList(),
    val toolCount: Int = 0,
    val stepCount: Int = 0,
    val durationMs: Long = 0L,
    val filesChanged: Int = 0,
    val additions: Int = 0,
    val deletions: Int = 0,
    val error: String? = null,
)

@Immutable
@Serializable
data class HubBattleState(
    val active: Boolean = false,
    val battleId: String? = null,
    val sourceConversationId: String = "",
    val parentWorkspaceUri: String = "",
    val startStepIndex: Int = 0,
    val endType: String = "NONE",
    val winningConversationId: String? = null,
    val prompt: String? = null,
    val arms: List<HubBattleArmState> = emptyList(),
)

@Serializable
data class HubBattleEndResponse(
    val ok: Boolean = true,
    val mainConversationId: String = "",
    val winningModel: String? = null,
    val winningModelLabel: String? = null,
    val state: HubBattleState? = null,
)

@Immutable
@Serializable
data class HubCloudMcpVariable(
    val key: String = "",
    val title: String = "",
    val description: String = "",
    val secret: Boolean = false,
)

@Immutable
@Serializable
data class HubCloudMcpItem(
    val id: String = "",
    val title: String = "",
    val description: String = "",
    val link: String? = null,
    val readmeUrl: String? = null,
    val trustLevel: String? = null,
    val kind: String = "remote", // "remote" | "local"
    val serverUrl: String? = null,
    val authProviderType: String? = null,
    val runner: String? = null,
    val commandPreview: String? = null,
    val variables: List<HubCloudMcpVariable> = emptyList(),
    val installed: Boolean = false,
    val requiresOAuth: Boolean = false,
)

@Immutable
@Serializable
data class HubCloudMcpCatalog(
    val hubConnected: Boolean = false,
    val totalCount: Int = 0,
    val remoteCount: Int = 0,
    val localCount: Int = 0,
    val items: List<HubCloudMcpItem> = emptyList(),
    val fetchedAt: String = "",
)

@Serializable
data class HubCloudMcpInstallResponse(
    val ok: Boolean = true,
    val id: String = "",
    val kind: String = "remote",
    val requiresOAuth: Boolean = false,
)

@Immutable
@Serializable
data class HubMcpResourceInfo(
    val uri: String = "",
    val name: String = "",
    val title: String? = null,
    val description: String = "",
    val mimeType: String? = null,
    val serverName: String = "",
    val isAppUi: Boolean = false,
    val promptToken: String = "",
)

@Serializable
data class HubMcpResourcesResponse(
    val hubConnected: Boolean = false,
    val resources: List<HubMcpResourceInfo> = emptyList(),
)

@Immutable
@Serializable
data class HubMcpResourcePreview(
    val uri: String = "",
    val serverName: String = "",
    val name: String = "",
    val mimeType: String? = null,
    val source: String = "metadata", // "app_html" | "local_skill" | "metadata"
    val content: String? = null,
    val promptToken: String = "",
)

// --- Antigravity Hub Orchestrator（规划/执行双模型配置） ---

@Immutable
@Serializable
data class HubOrchestratorSettings(
    val mode: String = "default", // "default" | "custom"
    val plannerModelId: String? = null,
    val executorModelId: String? = null,
)

@Immutable
@Serializable
data class HubOrchestratorModelCandidate(
    val modelId: String = "",
    val name: String = "",
    val planModel: String = "",
    val family: String = "",
    val thinking: String? = null,
)

@Immutable
@Serializable
data class HubOrchestratorModelOption(
    val modelId: String = "",
    val name: String = "",
    val planModel: String = "",
)

@Immutable
@Serializable
data class HubOrchestratorSettingsState(
    val hubConnected: Boolean = false,
    val enabled: Boolean = false,
    val settings: HubOrchestratorSettings = HubOrchestratorSettings(),
    val defaultPlannerModelId: String? = null,
    val defaultExecutorModelId: String? = null,
    val effectivePlannerModelId: String? = null,
    val effectivePlannerLabel: String? = null,
    val effectiveExecutorModelId: String? = null,
    val effectiveExecutorLabel: String? = null,
    val plannerCandidates: List<HubOrchestratorModelCandidate> = emptyList(),
    val executorCandidates: List<HubOrchestratorModelCandidate> = emptyList(),
    val orchestratorModels: List<HubOrchestratorModelOption> = emptyList(),
)

// --- Milestone 4: Hub Control Plane, 20K Token Base, Build-with-Google, Diagnostics, AI Feed & Commit ---

@Immutable
@Serializable
data class HubControlPlaneSettings(
    val useAiCredits: Boolean = false,
    val responseLanguage: String = "",
    val queuedMessageDeliveryStrategy: String = "queue", // "queue" | "steer"
)

@Immutable
@Serializable
data class HubControlPlaneLanguageOption(
    val code: String = "",
    val label: String = "",
)

@Immutable
@Serializable
data class HubControlPlaneSettingsState(
    val hubConnected: Boolean = false,
    val settings: HubControlPlaneSettings = HubControlPlaneSettings(),
    val availableCreditsCount: Int = 0,
    val availablePromptCredits: Int? = null,
    val availableFlowCredits: Int? = null,
    val planName: String? = null,
    val userTierName: String? = null,
    val sandboxAvailable: Boolean? = null,
    val supportedLanguages: List<HubControlPlaneLanguageOption> = emptyList(),
)

@Immutable
@Serializable
data class HubTokenBaseChildItem(
    val name: String = "",
    val numTokens: Int = 0,
    val scope: String? = null,
)

@Immutable
@Serializable
data class HubTokenBaseGroup(
    val name: String = "",
    val type: String = "",
    val source: String? = null,
    val numTokens: Int = 0,
    val items: List<HubTokenBaseChildItem> = emptyList(),
)

@Immutable
@Serializable
data class HubDuplicateSkillWarning(
    val name: String = "",
    val count: Int = 0,
    val totalTokens: Int = 0,
    val wastedTokens: Int = 0,
)

@Immutable
@Serializable
data class HubTokenBaseAudit(
    val hubConnected: Boolean = false,
    val customizationBudget: Int = 20_000,
    val remainingBudget: Int = 20_000,
    val usedBudget: Int = 0,
    val rulesBudget: Int = 20_000,
    val remainingRulesBudget: Int = 20_000,
    val groups: List<HubTokenBaseGroup> = emptyList(),
    val truncatedGroups: List<HubTokenBaseGroup> = emptyList(),
    val duplicateSkills: List<HubDuplicateSkillWarning> = emptyList(),
    val fetchedAt: String = "",
)

@Immutable
@Serializable
data class HubBuildWithGooglePlugin(
    val uid: String = "",
    val name: String = "",
    val description: String = "",
    val trustLevel: String? = null,
    val link: String? = null,
    val installed: Boolean = false,
)

@Immutable
@Serializable
data class HubBuildWithGoogleCatalog(
    val hubConnected: Boolean = false,
    val plugins: List<HubBuildWithGooglePlugin> = emptyList(),
    val fetchedAt: String = "",
)

@Immutable
@Serializable
data class HubFeedPostAction(
    val id: String = "",
    val label: String = "",
    val prompt: String = "",
    val kind: String = "send", // "send" | "done" | "other"
)

@Immutable
@Serializable
data class HubFeedPost(
    val threadId: String = "",
    val cascadeId: String = "",
    val headline: String = "",
    val actions: List<HubFeedPostAction> = emptyList(),
    val stepCount: Int = 0,
    val generated: Boolean = false,
    val fetchedAt: String = "",
)

@Serializable
data class HubFeedPostResponse(
    val post: HubFeedPost? = null,
)

@Serializable
data class HubFeedBatchResponse(
    val hubConnected: Boolean = false,
    val posts: List<HubFeedPost> = emptyList(),
)

@Immutable
@Serializable
data class HubDiagnosticsSnapshot(
    val hubConnected: Boolean = false,
    val sandboxAvailable: Boolean? = null,
    val antigravityHub: Boolean? = null,
    val appDataDir: String? = null,
    val subclientType: String? = null,
    val logs: List<String> = emptyList(),
    val fetchedAt: String = "",
)

@Immutable
@Serializable
data class HubGeneratedCommitMessage(
    val summary: String = "",
    val description: String? = null,
    val fullMessage: String = "",
    val repoRoot: String? = null,
)

// --- Milestone 5: Hub Full-Duplex Live Voice Call ---

@Immutable
@Serializable
data class HubVoicePresetDto(
    val name: String = "Fola",
    val toneLabel: String = "",
    val deepRgb: List<Int> = listOf(30, 46, 108),
    val coreRgb: List<Int> = listOf(104, 142, 228),
    val glintRgb: List<Int> = listOf(206, 222, 250),
)

@Immutable
@Serializable
data class HubVoiceHealthResponse(
    val hubConnected: Boolean = false,
    val ready: Boolean = false,
    val state: String = "offline",
    val voices: List<HubVoicePresetDto> = emptyList(),
    val defaultVoice: String = "Fola",
    val supportedCodecs: List<String> = emptyList(),
)

// --- Milestone 6: Engineering Workbench (Swarm, Side Question, PTY Terminal, MCP Apps, Native Memory, Chapters, Snapshots) ---

@Serializable
data class ThreadSwarmSummary(
    val title: String = "",
    val active: Boolean = false,
    val workingCount: Int = 0,
    val waitingCount: Int = 0,
    val stoppedCount: Int = 0,
    val stuckCount: Int = 0,
    val quotaCount: Int = 0,
    val errorCount: Int = 0,
    val totalCount: Int = 0,
    val totalWorkers: Int? = null,
    val coordinatorConvId: String? = null,
    val stallAlert: Boolean = false,
    val quotaAlert: Boolean = false,
    val needsYou: Boolean = false,
    val closed: Boolean = false,
    val attentionCount: Int = 0,
    val headSeq: Int = 0,
    val activeWorkers: List<String> = emptyList(),
    val headline: String? = null,
    @Serializable(with = LenientNullableEpochMsSerializer::class)
    val updatedAtMs: Long? = null,
) {
    val effectiveTotalWorkers: Int
        get() = (totalWorkers ?: totalCount).coerceAtLeast(workingCount + waitingCount + stoppedCount + stuckCount + errorCount)

    val hasAlert: Boolean
        get() = errorCount > 0 || stuckCount > 0 || quotaCount > 0 || stallAlert || quotaAlert || attentionCount > 0
}

@Serializable
data class SwarmChannelInfo(
    val name: String = "main",
    val topic: String? = null,
    val createdBy: String? = null,
    val archived: Boolean = false,
    val postCount: Int = 0,
    val headSeq: Int = 0,
    val subscriberCount: Int = 0,
    val updatedAt: String? = null,
)

@Serializable
data class SwarmScreenshotItem(
    val id: String = "",
    val seq: Int = 0,
    val agent: String = "",
    val channel: String = "main",
    val caption: String = "",
    val time: String? = null,
    val fileName: String = "",
    val mimeType: String = "image/png",
    val assetUrl: String = "",
    val source: String = "post", // "reel" | "post"
)

@Serializable
data class SwarmBoardControl(
    val op: String = "", // "create" | "archive" | "subscribe" | "unsubscribe"
    val channel: String = "",
    val topic: String? = null,
    val members: List<String> = emptyList(),
)

@Serializable
data class SwarmStallInfo(
    val seq: Int = 0,
    val agent: String = "",
    val text: String = "",
    val time: String? = null,
)

@Serializable
data class SwarmWorkstreamProgress(
    val done: Int = 0,
    val total: Int = 0,
    val label: String? = null,
)

@Serializable
data class SwarmMemberInfo(
    val name: String = "",
    val conversationId: String = "",
    val model: String? = null,
    val desiredModel: String? = null,
    val role: String = "worker",
    val isRoleWorker: Boolean = false,
    val status: String = "waiting", // working | waiting | stopped | killed | stuck | error | quota
    val wakeMode: String? = null,
    val unreadCount: Int = 0,
    val lastReadSeq: Int = 0,
    val lastPostSeq: Int? = null,
    val stepCount: Int = 0,
    val activity: String? = null,
    val activityKind: String? = null, // "tool" | "thinking" | null
    val background: Boolean = false,
    val lastError: String? = null,
    val quotaWarning: String? = null,
    val killed: Boolean = false,
    @Serializable(with = LenientNullableEpochMsSerializer::class)
    val updatedAtMs: Long? = null,
    val task: String? = null,
    val phase: String? = null,
    val waitSince: Int? = null,
    val workspaceMode: String? = null,
    val workspacePath: String? = null,
    val mentionsOnly: Boolean? = null,
    val channels: List<String> = emptyList(),
)

@Serializable
data class SwarmBoardPost(
    val seq: Int = 0,
    val agent: String = "",
    val text: String = "",
    val time: String? = null,
    @Serializable(with = LenientNullableEpochMsSerializer::class)
    val timeMs: Long? = null,
    val mentions: List<String> = emptyList(),
    val channelMentions: List<String> = emptyList(),
    val seqRefs: List<Int> = emptyList(),
    val tags: List<String> = emptyList(),
    val kind: String? = null,
    val channel: String = "main",
    val control: SwarmBoardControl? = null,
    val screenshots: List<SwarmScreenshotItem> = emptyList(),
)

@Immutable
@Serializable
data class SwarmAttentionItem(
    val id: String = "",
    val kind: String = "fyi",
    val severity: String = "med",
    val title: String = "",
    val why: String = "",
    val targetMember: String? = null,
    val targetSeq: Int? = null,
)

@Serializable
data class SwarmWorkstreamItem(
    val id: String = "",
    val title: String = "",
    val owners: List<String> = emptyList(),
    val state: String = "active",
    val note: String = "",
    val progress: SwarmWorkstreamProgress? = null,
)

@Serializable
data class SwarmOverviewData(
    val headline: String = "",
    val summary: String? = null,
    val runningSummary: String? = null,
    val source: String? = null,
    val phaseLabel: String? = null,
    val phaseIndex: Int? = null,
    val phaseTotal: Int? = null,
    val asOfSeq: Int = 0,
    val updatedAt: String? = null,
    val now: Map<String, String> = emptyMap(),
    val attention: List<SwarmAttentionItem> = emptyList(),
    val workstreams: List<SwarmWorkstreamItem> = emptyList(),
    val milestones: List<String> = emptyList(),
    val risks: List<String> = emptyList(),
)

@Serializable
data class SwarmPlanThread(
    val id: String = "",
    val title: String = "",
    val goal: String = "",
    val status: String? = null,
    val summary: String? = null,
    val tasks: List<String> = emptyList(),
)

@Serializable
data class SwarmPlanData(
    val goalTitle: String? = null,
    val goalLine: String? = null,
    val tasks: Map<String, String> = emptyMap(),
    val threads: List<SwarmPlanThread> = emptyList(),
    val updatedAt: String? = null,
)

@Immutable
@Serializable
data class SwarmMetaData(
    val version: Int? = null,
    val backend: String? = null,
    val swarmId: String? = null,
    val createdAt: String? = null,
    val title: String? = null,
)

@Serializable
data class SwarmSnapshot(
    val found: Boolean = false,
    val coordinatorConvId: String? = null,
    val title: String = "",
    val headSeq: Int = 0,
    val workingCount: Int = 0,
    val waitingCount: Int = 0,
    val stoppedCount: Int = 0,
    val stuckCount: Int = 0,
    val quotaCount: Int = 0,
    val errorCount: Int = 0,
    val killedCount: Int = 0,
    val totalWorkers: Int? = null,
    val closed: Boolean = false,
    val needsYou: Boolean = false,
    val stall: SwarmStallInfo? = null,
    val openBoardUri: String? = null,
    val narratorState: String = "absent",
    val overview: SwarmOverviewData? = null,
    val plan: SwarmPlanData? = null,
    val swarmMeta: SwarmMetaData? = null,
    val systemAttention: List<SwarmAttentionItem> = emptyList(),
    val channels: List<SwarmChannelInfo> = emptyList(),
    val screenshots: List<SwarmScreenshotItem> = emptyList(),
    val hasMorePosts: Boolean = false,
    val members: List<SwarmMemberInfo> = emptyList(),
    val posts: List<SwarmBoardPost> = emptyList(),
    val fetchedAt: String = "",
)

@Serializable
data class SwarmUpdatedEvent(
    val threadId: String = "",
    val coordinatorConvId: String? = null,
    val headSeq: Int = 0,
    val summary: ThreadSwarmSummary? = null,
    @Serializable(with = LenientEpochMsSerializer::class)
    val updatedAtMs: Long = 0L,
)

@Serializable
data class SwarmResolveResponse(
    val found: Boolean = false,
    val action: String? = null,
    val coordinatorConvId: String? = null,
    val threadId: String? = null,
    val tab: String? = null,
    val channel: String? = null,
    val seq: Int? = null,
    val member: String? = null,
)

@Serializable
data class SwarmMessageResponse(
    val ok: Boolean = true,
    val target: String? = null,
    val mode: String? = null,
    val error: String? = null,
)

@Immutable
@Serializable
data class SwarmSummaryBrief(
    val coordinatorConvId: String = "",
    val title: String = "",
    val headSeq: Int = 0,
    val memberCount: Int = 0,
    val workingCount: Int = 0,
    @Serializable(with = LenientEpochMsSerializer::class)
    val updatedAtMs: Long = 0L,
)

@Serializable
data class SwarmsListResponse(
    val swarms: List<SwarmSummaryBrief> = emptyList(),
)

@Immutable
@Serializable
data class HubSideQuestionMessage(
    val id: String = "",
    val role: String = "user",
    val text: String = "",
    val thinking: String? = null,
    val createdAt: String? = null,
)

@Immutable
@Serializable
data class HubSideQuestionItem(
    val sideId: String = "",
    val title: String = "",
    val status: String = "idle",
    val messageCount: Int = 0,
    val lastAssistantPreview: String = "",
    val messages: List<HubSideQuestionMessage> = emptyList(),
)

@Serializable
data class HubSideQuestionsListResponse(
    val hubConnected: Boolean = false,
    val items: List<HubSideQuestionItem> = emptyList(),
)

@Serializable
data class HubSideQuestionDetailResponse(
    val sideId: String = "",
    val title: String = "",
    val status: String = "idle",
    val messages: List<HubSideQuestionMessage> = emptyList(),
)

@Immutable
@Serializable
data class HubTerminalInfo(
    val terminalId: String = "",
    val pid: Int? = null,
    val title: String = "Hub PTY",
    val cwd: String? = null,
    val conversationId: String? = null,
    val workspaceUri: String? = null,
    val running: Boolean = true,
    val exitCode: Int? = null,
)

@Serializable
data class HubTerminalsListResponse(
    val hubConnected: Boolean = false,
    val terminals: List<HubTerminalInfo> = emptyList(),
)

@Serializable
data class HubTerminalCreateResponse(
    val terminal: HubTerminalInfo,
)

@Immutable
@Serializable
data class HubMcpAppToolResult(
    val callToolResultJson: String = "{}",
)

@Immutable
@Serializable
data class HubMcpAppResourceHtml(
    val serverName: String = "",
    val uri: String = "",
    val html: String = "",
    val mimeType: String = "text/html",
    val metaJson: String? = null,
    val serverOrigin: String? = null,
)

@Immutable
@Serializable
data class HubNativeMemoryItem(
    val scope: String = "global",
    val path: String = "",
    val title: String = "",
    val sizeBytes: Int = 0,
    val etag: String? = null,
    val updatedAt: String? = null,
    val content: String? = null,
)

@Serializable
data class HubNativeMemoriesListResponse(
    val hubConnected: Boolean = false,
    val memoryRoot: String? = null,
    val items: List<HubNativeMemoryItem> = emptyList(),
)

@Immutable
@Serializable
data class HubNativeMemoryDetail(
    val scope: String = "global",
    val path: String = "",
    val content: String = "",
    val etag: String? = null,
    val updatedAt: String? = null,
)

@Serializable
data class HubNativeMemoryPutResponse(
    val ok: Boolean = true,
    val etag: String? = null,
)

@Immutable
@Serializable
data class HubChapterTitleItem(
    val index: Int = 1,
    val title: String = "",
    val startStepIndex: Int = 0,
    val endStepIndex: Int = 0,
    val messageId: String? = null,
    val preview: String = "",
)

@Serializable
data class HubChaptersResponse(
    val hubConnected: Boolean = false,
    val chapters: List<HubChapterTitleItem> = emptyList(),
)

@Immutable
@Serializable
data class HubArtifactSnapshotItem(
    val id: String = "",
    val uri: String = "",
    val name: String = "",
    val stepIndex: Int? = null,
    val updatedAt: String? = null,
    val contentPreview: String? = null,
)

@Serializable
data class HubArtifactSnapshotsResponse(
    val hubConnected: Boolean = false,
    val snapshots: List<HubArtifactSnapshotItem> = emptyList(),
)

@Serializable
data class HubDiscardFilesResponse(
    val ok: Boolean = true,
    val discardedCount: Int = 0,
)

@Immutable
@Serializable
data class VcsProviderStatus(
    val id: String = "",
    val name: String = "",
    val cliName: String = "",
    val enabled: Boolean = false,
    val installed: Boolean = false,
    val version: String? = null,
    val authenticated: Boolean = false,
    val account: String? = null,
    val statusMessage: String = "",
    val installHint: String = "",
    val host: String? = null,
    val defaultHost: String = "",
    val supportsHost: Boolean = false,
    val hasToken: Boolean = false,
    val tokenPreview: String? = null,
    val authSource: String = "none",
)

@Serializable
data class VcsProvidersResponse(
    val providers: List<VcsProviderStatus> = emptyList(),
    val fetchedAt: String = "",
)

@Immutable
@Serializable
data class HubAccountItemDto(
    val id: String = "",
    val email: String = "",
    val hd: String? = null,
    val accountType: String = "workspace",
    val label: String? = null,
    val addedAt: String = "",
    val lastUsedAt: String = "",
    val isActive: Boolean = false,
    val hasToken: Boolean = true,
)

@Immutable
@Serializable
data class HubPendingLoginDto(
    val active: Boolean = false,
    val authUrl: String = "",
    val label: String? = null,
    val startedAt: String = "",
    val expiresAt: String = "",
)

@Immutable
@Serializable
data class HubAccountsStateResponse(
    val accounts: List<HubAccountItemDto> = emptyList(),
    val activeAccount: HubAccountItemDto? = null,
    val pendingLogin: HubPendingLoginDto? = null,
    val availableModels: List<String> = emptyList(),
    val account: HubAccountItemDto? = null,
)

// --- Milestone 2: Linked Environments Cross-Host Handoff ---

@Immutable
@Serializable
data class HandoffUntrackedFileDto(
    val path: String = "",
    val contentBase64: String = "",
    val mode: String = "100644",
)

@Immutable
@Serializable
data class HandoffGitPackageDto(
    val isRepo: Boolean = false,
    val remoteOriginUrl: String? = null,
    val repoFingerprint: String? = null,
    val branch: String? = null,
    val headSha: String? = null,
    val upstreamRef: String? = null,
    val baseSha: String? = null,
    val aheadCommitsCount: Int = 0,
    val dirtyFilesCount: Int = 0,
    val untrackedFilesCount: Int = 0,
    val bundleBase64: String? = null,
    val uncommittedPatch: String? = null,
    val untrackedFiles: List<HandoffUntrackedFileDto> = emptyList(),
    val truncatedReasons: List<String> = emptyList(),
)

@Immutable
@Serializable
data class HandoffSourceInfoDto(
    val environmentId: String = "",
    val hostname: String = "",
    val threadId: String = "",
    val projectId: String? = null,
    val projectName: String? = null,
    val cwd: String = "",
    val branch: String? = null,
    val engine: String = "pi",
    val channelId: String? = null,
    val provider: String? = null,
    val modelId: String? = null,
    val thinkingLevel: String = "medium",
)

@Immutable
@Serializable
data class HandoffThreadMetaDto(
    val title: String = "",
    val engine: String = "pi",
    val provider: String? = null,
    val modelId: String? = null,
    val thinkingLevel: String = "medium",
)

@Immutable
@Serializable
data class HandoffMessageEntryDto(
    val role: String = "user",
    val text: String = "",
    val thinking: String? = null,
    val toolCalls: List<JsonElement> = emptyList(),
    val createdAt: String = "",
)

@Immutable
@Serializable
data class ThreadHandoffBundleDto(
    val schemaVersion: String = "apsis.handoff.v1",
    val exportedAt: String = "",
    val source: HandoffSourceInfoDto = HandoffSourceInfoDto(),
    val thread: HandoffThreadMetaDto = HandoffThreadMetaDto(),
    val messages: List<HandoffMessageEntryDto> = emptyList(),
    val todos: List<TodoItem> = emptyList(),
    val contextSeed: String? = null,
    val git: HandoffGitPackageDto = HandoffGitPackageDto(),
)

@Serializable
data class ThreadHandoffExportResponse(
    val bundle: ThreadHandoffBundleDto,
)

@Immutable
@Serializable
data class HandoffProjectMatchCandidateDto(
    val projectId: String = "",
    val name: String = "",
    val rootPath: String = "",
    val isGitRepo: Boolean = false,
    val remoteOriginUrl: String? = null,
    val repoFingerprint: String? = null,
    val currentBranch: String? = null,
    val matchKind: String = "available",
    val recommended: Boolean = false,
)

@Serializable
data class HandoffProjectMatchResponse(
    val candidates: List<HandoffProjectMatchCandidateDto> = emptyList(),
)

@Immutable
@Serializable
data class HandoffGitApplyReportDto(
    val isRepo: Boolean = false,
    val baseMatched: Boolean = false,
    val commitsFetched: Boolean = false,
    val appliedHeadSha: String? = null,
    val patchApplied: Boolean = false,
    val patchHasRejects: Boolean = false,
    val restoredUntrackedCount: Int = 0,
    val warnings: List<String> = emptyList(),
)

@Immutable
@Serializable
data class ThreadHandoffImportResultDto(
    val thread: ThreadSummary,
    val importedMessages: Int = 0,
    val importedTodos: Int = 0,
    val worktreeCreated: Boolean = false,
    val gitReport: HandoffGitApplyReportDto = HandoffGitApplyReportDto(),
)

// --- Milestone 3: Trusted Device Approval Join & Trusted Devices Management ---

@Immutable
@Serializable
data class DeviceRecordDto(
    val id: String = "",
    val label: String = "",
    val createdAt: String = "",
    val lastSeenAt: String = "",
)

@Immutable
@Serializable
data class DeviceJoinRequestDto(
    val id: String = "",
    val deviceLabel: String = "",
    val clientPlatform: String = "",
    val remoteIp: String = "",
    val verificationCode: String = "",
    val status: String = "pending",
    val createdAt: String = "",
    val expiresAt: String = "",
    val decidedAt: String? = null,
    val decidedByDeviceLabel: String? = null,
)

@Serializable
data class DeviceJoinCreateResponse(
    val request: DeviceJoinRequestDto,
    val pollSecret: String = "",
    val environmentId: String = "",
    val hostname: String = "",
)

@Serializable
data class DeviceJoinPollResponse(
    val status: String = "pending",
    val expiresAt: String? = null,
    val environmentId: String? = null,
    val hostname: String? = null,
    val deviceId: String? = null,
    val label: String? = null,
    val accessToken: String? = null,
)

@Serializable
data class DevicesListResponse(
    val currentDeviceId: String? = null,
    val devices: List<DeviceRecordDto> = emptyList(),
    val pendingRequests: List<DeviceJoinRequestDto> = emptyList(),
)

@Serializable
data class DeviceJoinApproveResponse(
    val request: DeviceJoinRequestDto,
    val devices: List<DeviceRecordDto> = emptyList(),
    val pendingRequests: List<DeviceJoinRequestDto> = emptyList(),
)

@Serializable
data class DeviceJoinDenyResponse(
    val request: DeviceJoinRequestDto,
    val pendingRequests: List<DeviceJoinRequestDto> = emptyList(),
)

@Serializable
data class DeviceRevokeResponse(
    val ok: Boolean = true,
    val devices: List<DeviceRecordDto> = emptyList(),
)

@Immutable
data class PendingHostJoinRequest(
    val host: ConnectionCredentials,
    val hostDisplayName: String,
    val request: DeviceJoinRequestDto,
)
