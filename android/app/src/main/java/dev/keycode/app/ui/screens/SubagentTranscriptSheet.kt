package dev.keycode.app.ui.screens

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Outbox
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.keycode.app.data.AgySubagentStep
import dev.keycode.app.data.AgySubagentTelemetry
import dev.keycode.app.data.AgySubagentTranscript
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.UiMaterialStyle
import dev.keycode.app.ui.components.ApsisModalBottomSheet
import dev.keycode.app.ui.components.HakimiAvatarMood
import dev.keycode.app.ui.components.HakimiGeminiAvatar
import dev.keycode.app.ui.components.LocalUiMaterialStyle
import dev.keycode.app.ui.components.MarkdownView
import dev.keycode.app.ui.components.SubagentCapsuleEntry
import dev.keycode.app.ui.components.hakimiAnimeCard
import dev.keycode.app.ui.components.hakimiTokens
import dev.keycode.app.ui.components.retroHardBox
import dev.keycode.app.ui.components.retroLcdTokens
import dev.keycode.app.ui.components.toolDisplayName
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Locale

private val TIMESTAMP_LINE_REGEX = Regex("""^\s*(?:Created At|Completed At)\s*:\s*(\S+)\s*$""", RegexOption.IGNORE_CASE)
private val BRAIN_PATH_REGEX = Regex("""/(?:[^\s"'`]+/)*(?:\.gemini/antigravity-cli/brain/[^/\s"'`]+/|\.local/state/[^\s"'`]+/brain/[^/\s"'`]+/)([^\s"'`.,;!?)]+)""")
private val LONG_ABS_PATH_REGEX = Regex("""/(?:home|Users|var|tmp|opt|srv|mnt)/[^\s"'`]{28,}""")
private val IMAGE_SAVED_REGEX = Regex("""Generated image is saved at\s+([^\s"'`]+?)(?:\.(?=\s|$)|$)""", RegexOption.IGNORE_CASE)
private val IMAGE_FILE_REGEX = Regex("""([A-Za-z0-9._-]+\.(?:png|jpe?g|webp|gif|svg))""", RegexOption.IGNORE_CASE)
private val MESSAGE_SENT_REGEX = Regex("""^Message sent to\s+"?([^"\n]+?)"?\.?$""", RegexOption.IGNORE_CASE)

internal fun formatSubagentTelemetryLine(telemetry: AgySubagentTelemetry?): String? {
    if (telemetry == null) return null
    val parts = mutableListOf<String>()
    telemetry.model?.trim()?.takeIf { it.isNotEmpty() }?.let { parts += it }
    val totalTokens = telemetry.inputTokens + telemetry.outputTokens
    if (totalTokens > 0L) {
        val formatted = when {
            totalTokens >= 1_000_000L -> String.format(Locale.US, "%.2fM tok", totalTokens / 1_000_000.0)
            totalTokens >= 1_000L -> String.format(Locale.US, "%.1fK tok", totalTokens / 1_000.0)
            else -> "$totalTokens tok"
        }
        parts += formatted
    }
    if (telemetry.inputTokens > 0L && telemetry.cacheReadTokens > 0L) {
        val hitPct = ((telemetry.cacheReadTokens * 100.0) / telemetry.inputTokens).toInt().coerceIn(0, 100)
        parts += "缓存 $hitPct%"
    }
    telemetry.durationMs?.takeIf { it > 0L }?.let { ms ->
        parts += formatTreeDuration(ms)
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** 将内部冗长路径（如 /home/.../brain/<uuid>/file.jpg）收敛为清晰易读的文件名或末两级路径。 */
internal fun shortenSubagentPaths(text: String): String {
    if (text.isBlank()) return text
    val afterBrain = BRAIN_PATH_REGEX.replace(text) { m -> m.groupValues[1] }
    return LONG_ABS_PATH_REGEX.replace(afterBrain) { m ->
        val raw = m.value
        val trailingPunct = if (raw.endsWith(".") || raw.endsWith(",") || raw.endsWith(")")) raw.last().toString() else ""
        val clean = raw.removeSuffix(trailingPunct)
        val segments = clean.split('/').filter { it.isNotBlank() }
        val short = when {
            segments.size <= 2 -> clean
            IMAGE_FILE_REGEX.matches(segments.last()) -> segments.last()
            else -> "…/${segments.takeLast(2).joinToString("/")}"
        }
        short + trailingPunct
    }
}

/** 汉化常见内置子代理类型名，自定义角色名原样保留。 */
internal fun formatSubagentRoleLabel(raw: String?): String {
    val trimmed = raw?.trim().orEmpty()
    return when (trimmed.lowercase(Locale.ROOT)) {
        "" -> "子代理"
        "image-generator" -> "绘图代理"
        "research" -> "调研代理"
        "self" -> "通用代理"
        else -> trimmed
    }
}

/** 同名子代理自动追加 #1 / #2 序号区分，避免顶栏切换芯片全部同名。 */
internal fun buildDisambiguatedSubagentChips(
    entries: List<SubagentCapsuleEntry>,
): List<Pair<SubagentCapsuleEntry, String>> {
    val baseLabels = entries.map { formatSubagentRoleLabel(it.label) }
    val totals = baseLabels.groupingBy { it }.eachCount()
    val seen = mutableMapOf<String, Int>()
    return entries.mapIndexed { idx, entry ->
        val base = baseLabels[idx]
        val display = if ((totals[base] ?: 0) > 1) {
            val next = (seen[base] ?: 0) + 1
            seen[base] = next
            "$base #$next"
        } else {
            base
        }
        entry to display
    }
}

internal data class ParsedSubagentToolStep(
    val actionTitle: String,
    val argBadge: String?,
    val headline: String,
    val cleanDetail: String?,
    val artifactFileName: String?,
    val artifactFullPath: String? = null,
    val durationMs: Long?,
    val isImageAction: Boolean,
    val isReportBack: Boolean,
)

private val SubagentImageBitmapCache = LruCache<String, ImageBitmap>(20)

private fun decodeSampledImageBitmap(bytes: ByteArray, maxDimPx: Int): ImageBitmap? {
    if (bytes.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sampleSize = 1
    val longest = maxOf(bounds.outWidth, bounds.outHeight)
    while (longest / sampleSize > maxDimPx) {
        sampleSize *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
}

private data class LightboxImageTarget(
    val fileName: String,
    val assetPath: String,
)

private fun parseIsoInstantMs(raw: String): Long? =
    runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()

/**
 * 清洗子代理工具步输出：
 * - 剔除重复的 `Created At / Completed At` 原始时间戳行并自动换算耗时；
 * - 将 `generate_image` / `send_message` 等工具整理为一眼看懂的中文动作标题 + 关键结果摘要；
 * - 缩短冗长系统路径为文件名。
 */
internal fun parseSubagentToolStep(step: AgySubagentStep): ParsedSubagentToolStep {
    val rawTool = step.toolName.orEmpty().trim()
    val normTool = rawTool.lowercase(Locale.ROOT)
    val isImage = normTool == "generate_image" || normTool == "edit_image"
    val isSend = normTool == "send_message"

    var earliestStartMs: Long? = null
    var latestEndMs: Long? = null
    val keptLines = mutableListOf<String>()

    step.text.lineSequence().forEach { line ->
        val match = TIMESTAMP_LINE_REGEX.matchEntire(line)
        if (match != null) {
            val ts = parseIsoInstantMs(match.groupValues[1])
            if (ts != null) {
                if (line.trimStart().startsWith("Created", ignoreCase = true)) {
                    if (earliestStartMs == null || ts < earliestStartMs!!) earliestStartMs = ts
                } else {
                    if (latestEndMs == null || ts > latestEndMs!!) latestEndMs = ts
                }
            }
        } else {
            keptLines += line
        }
    }

    val durationMs = if (earliestStartMs != null && latestEndMs != null && latestEndMs!! >= earliestStartMs!!) {
        latestEndMs!! - earliestStartMs!!
    } else {
        null
    }

    val strippedRaw = keptLines.joinToString("\n").trim()
    val cleanShort = shortenSubagentPaths(strippedRaw)
    val rawArgs = step.toolArgs?.trim()?.takeIf { it.isNotEmpty() }
    val cleanArgs = rawArgs?.let { shortenSubagentPaths(it) }

    val actionTitle = when {
        isSend -> "回报主代理"
        isImage -> if (normTool == "edit_image") "编辑图片" else "生成图片"
        else -> toolDisplayName(rawTool)
    }

    if (step.status == "running") {
        val runningHeadline = when {
            isImage -> cleanArgs?.let { "正在绘制：$it" } ?: "正在生成图片，请稍候…"
            isSend -> "正在向主代理回报结果…"
            cleanArgs != null -> "正在执行：$cleanArgs"
            else -> "正在执行中…"
        }
        return ParsedSubagentToolStep(
            actionTitle = actionTitle,
            argBadge = cleanArgs,
            headline = runningHeadline,
            cleanDetail = null,
            artifactFileName = null,
            durationMs = durationMs,
            isImageAction = isImage,
            isReportBack = isSend,
        )
    }

    if (isImage) {
        val savedPath = IMAGE_SAVED_REGEX.find(strippedRaw)?.groupValues?.getOrNull(1)
        val fileName = savedPath?.substringAfterLast('/')
            ?: IMAGE_FILE_REGEX.find(cleanShort)?.groupValues?.getOrNull(1)
        val headline = when {
            step.status == "error" -> cleanShort.ifBlank { "图片生成失败" }
            fileName != null -> "已保存生成图片：$fileName"
            cleanShort.isNotBlank() -> cleanShort
            else -> "已完成图片生成"
        }
        return ParsedSubagentToolStep(
            actionTitle = actionTitle,
            argBadge = cleanArgs,
            headline = headline,
            cleanDetail = cleanShort.takeIf { it.isNotBlank() && it != headline && !IMAGE_SAVED_REGEX.containsMatchIn(strippedRaw) },
            artifactFileName = fileName,
            artifactFullPath = savedPath ?: fileName,
            durationMs = durationMs,
            isImageAction = true,
            isReportBack = false,
        )
    }

    if (isSend) {
        val sentMsg = cleanArgs?.trim('"', ' ')
        val headline = when {
            step.status == "error" -> cleanShort.ifBlank { "发送消息失败" }
            !sentMsg.isNullOrBlank() -> "已发回主代理：$sentMsg"
            MESSAGE_SENT_REGEX.matches(cleanShort) -> "已将执行结果发回主代理"
            cleanShort.isNotBlank() -> cleanShort
            else -> "已回报主代理"
        }
        val extraDetail = if (cleanShort.isNotBlank() && !MESSAGE_SENT_REGEX.matches(cleanShort) && cleanShort != headline) {
            cleanShort
        } else {
            null
        }
        val sentFileName = sentMsg?.let { IMAGE_FILE_REGEX.find(it)?.groupValues?.getOrNull(1) }
        val sentRawPath = rawArgs?.trim('"', ' ')?.takeIf { IMAGE_FILE_REGEX.containsMatchIn(it) }
        return ParsedSubagentToolStep(
            actionTitle = actionTitle,
            argBadge = null,
            headline = headline,
            cleanDetail = extraDetail,
            artifactFileName = sentFileName,
            artifactFullPath = sentRawPath ?: sentFileName,
            durationMs = durationMs,
            isImageAction = false,
            isReportBack = true,
        )
    }

    val firstMeaningfulLine = cleanShort
        .lineSequence()
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() }
        .orEmpty()
    val headline = when {
        firstMeaningfulLine.isNotEmpty() -> firstMeaningfulLine.take(160)
        cleanArgs != null -> cleanArgs
        else -> "已完成"
    }
    val hasMoreDetail = cleanShort.length > headline.length + 12 || cleanShort.count { it == '\n' } >= 2
    return ParsedSubagentToolStep(
        actionTitle = actionTitle,
        argBadge = cleanArgs,
        headline = headline,
        cleanDetail = if (hasMoreDetail) cleanShort else null,
        artifactFileName = IMAGE_FILE_REGEX.find(cleanShort)?.groupValues?.getOrNull(1),
        durationMs = durationMs,
        isImageAction = false,
        isReportBack = false,
    )
}

internal data class SubagentMissionSummary(
    val missionPrompt: String?,
    val missionStepIndex: Int?,
    val activityBadges: List<String>,
    val deliverables: List<String>,
    val deliverablePaths: Map<String, String> = emptyMap(),
)

/** 从子代理步骤流中提炼顶部「任务概览」：目标指令 + 执行动作统计 + 产出文件。 */
internal fun summarizeSubagentMission(steps: List<AgySubagentStep>): SubagentMissionSummary {
    var missionPrompt: String? = null
    var missionIdx: Int? = null
    val actionCounts = LinkedHashMap<String, Int>()
    val deliverables = LinkedHashSet<String>()
    val deliverablePaths = LinkedHashMap<String, String>()
    var thinkingCount = 0

    steps.forEachIndexed { idx, step ->
        when (step.kind) {
            "user" -> {
                if (missionPrompt == null && step.text.isNotBlank()) {
                    missionPrompt = shortenSubagentPaths(step.text.trim())
                    missionIdx = idx
                }
            }
            "thinking" -> {
                thinkingCount += 1
            }
            "tool" -> {
                val parsed = parseSubagentToolStep(step)
                actionCounts[parsed.actionTitle] = (actionCounts[parsed.actionTitle] ?: 0) + 1
                parsed.artifactFileName?.let { name ->
                    deliverables += name
                    if (!deliverablePaths.containsKey(name) || parsed.artifactFullPath?.startsWith("/") == true) {
                        deliverablePaths[name] = parsed.artifactFullPath ?: name
                    }
                }
            }
            "agent" -> {
                IMAGE_FILE_REGEX.findAll(step.text).forEach { m ->
                    val name = m.groupValues[1]
                    deliverables += name
                    deliverablePaths.putIfAbsent(name, name)
                }
            }
        }
    }

    val badges = mutableListOf<String>()
    actionCounts.forEach { (name, count) ->
        badges += if (count > 1) "$name ×$count" else name
    }
    if (thinkingCount > 0) {
        badges += if (thinkingCount > 1) "思考 ×$thinkingCount" else "思考"
    }
    return SubagentMissionSummary(
        missionPrompt = missionPrompt,
        missionStepIndex = missionIdx,
        activityBadges = badges,
        deliverables = deliverables.toList(),
        deliverablePaths = deliverablePaths,
    )
}

/**
 * 子代理的执行详情面板（只读，清晰可读的任务概览 + 去噪时间轴）：
 * - 顶部「任务概览卡」一眼看懂它在干什么、做了哪些步骤、产出了什么文件；
 * - 工具步自动剥离重复 `Created At / Completed At` 噪声并换算耗时徽章，缩短内部长路径；
 * - 同名子代理自动编号区分（如 绘图代理 #1 / #2），已完成子代理默认从顶部开始阅读而非直接滚底。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SubagentTranscriptSheet(
    store: KeyCodeStore,
    threadId: String,
    childId: String,
    title: String?,
    allSubagents: List<SubagentCapsuleEntry> = emptyList(),
    onSwitchSubagent: ((childId: String, title: String?) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f
    val materialStyle = LocalUiMaterialStyle.current
    val isRetro = materialStyle == UiMaterialStyle.RETRO_LCD
    val isHakimi = materialStyle == UiMaterialStyle.ANIME_HAKIMI
    val hakimi = hakimiTokens(dark)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var transcript by remember(childId) { mutableStateOf<AgySubagentTranscript?>(null) }
    var error by remember(childId) { mutableStateOf<String?>(null) }
    var waitingForInit by remember(childId) { mutableStateOf(false) }
    var loading by remember(childId) { mutableStateOf(true) }
    var loadFull by remember(childId) { mutableStateOf(false) }
    var refreshNonce by remember(childId) { mutableIntStateOf(0) }
    var lightboxTarget by remember(childId) { mutableStateOf<LightboxImageTarget?>(null) }
    // 仅运行中默认跟随最新；已完成子代理从顶部「任务概览」开始读，避免一打开就被滚到底部看不清前因后果
    val initialRunning = remember(childId, allSubagents) {
        allSubagents.firstOrNull { it.childId.equals(childId, ignoreCase = true) }?.isRunning == true
    }
    var autoFollow by remember(childId) { mutableStateOf(initialRunning) }

    LaunchedEffect(threadId, childId, refreshNonce, loadFull) {
        var initRetries = 0
        while (true) {
            val creds = store.currentCreds()
            if (creds == null) {
                error = "连接已断开"
                waitingForInit = false
                loading = false
                break
            }
            var shouldRetryNotFound = false
            runCatching { store.api.fetchAgySubagentTranscript(creds, threadId, childId, full = loadFull) }
                .onSuccess {
                    transcript = it
                    error = null
                    waitingForInit = false
                    initRetries = 0
                }.onFailure { err ->
                    val msg = err.message ?: "读取子代理对话失败"
                    val isStartupNotFound =
                        transcript == null &&
                            initRetries < 14 &&
                            (msg.contains("404") || msg.contains("尚未产生记录") || msg.contains("NOT_FOUND", ignoreCase = true))
                    if (isStartupNotFound) {
                        shouldRetryNotFound = true
                        waitingForInit = true
                        error = null
                        initRetries += 1
                    } else {
                        waitingForInit = false
                        error = msg
                    }
                }
            loading = false
            if (shouldRetryNotFound) {
                delay(1_500)
            } else if (transcript?.status == "running" && error == null) {
                delay(2_000)
            } else {
                break
            }
        }
    }

    val listState = rememberLazyListState()
    val steps = transcript?.steps.orEmpty()
    val isLiveRunning = transcript?.status == "running" || waitingForInit
    val mission = remember(steps) { summarizeSubagentMission(steps) }
    val timelineSteps = remember(steps, mission.missionStepIndex) {
        // 如果首条派发指令已在顶部「任务概览卡」展示，时间轴里跳过重复展示
        steps.mapIndexedNotNull { idx, step ->
            if (idx == mission.missionStepIndex && mission.missionPrompt != null) null else (idx to step)
        }
    }

    LaunchedEffect(timelineSteps.size, autoFollow, isLiveRunning) {
        if (autoFollow && isLiveRunning && timelineSteps.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(timelineSteps.size) }
        }
    }

    val siblingChips = remember(allSubagents) { buildDisambiguatedSubagentChips(allSubagents) }
    val matchedChipLabel = siblingChips.firstOrNull { it.first.childId.equals(childId, ignoreCase = true) }?.second
    val displayTitle = matchedChipLabel
        ?: formatSubagentRoleLabel(
            title?.takeIf { it.isNotBlank() }
                ?: transcript?.title?.takeIf { it.isNotBlank() }
                ?: transcript?.agentName?.takeIf { it.isNotBlank() },
        )
    val depth = transcript?.depth ?: allSubagents.firstOrNull { it.childId.equals(childId, ignoreCase = true) }?.depth ?: 1
    val telemetryLine = remember(transcript?.telemetry) { formatSubagentTelemetryLine(transcript?.telemetry) }
    val effectiveStatus = if (waitingForInit) "initializing" else transcript?.status

    ApsisModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.92f)
                    .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 顶部标题栏 + 哈基米状态表情 + 状态徽章 + 刷新/跟随控制
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (isHakimi) {
                    val subMood = when (effectiveStatus) {
                        "running", "initializing" -> HakimiAvatarMood.THINKING
                        "completed" -> HakimiAvatarMood.HAPPY
                        "failed", "killed" -> HakimiAvatarMood.HISSING
                        else -> HakimiAvatarMood.IDLE
                    }
                    HakimiGeminiAvatar(size = 34.dp, dark = dark, mood = subMood)
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (depth > 1) {
                            Text(
                                text = "L$depth 嵌套",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(palette.accentSoft)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val statusColor = when (effectiveStatus) {
                            "running", "initializing" -> palette.accent
                            "completed" -> palette.success
                            "killed" -> palette.warning
                            "failed" -> palette.danger
                            else -> palette.mutedText
                        }
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(statusColor),
                        )
                        Text(
                            text = statusLabel(effectiveStatus),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = statusColor,
                        )
                        val actionStepCount = steps.count { it.kind == "tool" || it.kind == "agent" }
                        Text(
                            text = "· ${childId.take(8)}" + if (actionStepCount > 0) " · $actionStepCount 个动作" else "",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                            color = palette.mutedText,
                        )
                    }
                }
                if (isLiveRunning) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = palette.accent,
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(
                    onClick = { autoFollow = !autoFollow },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Rounded.VerticalAlignBottom,
                        contentDescription = if (autoFollow) "已开启跟随最新" else "开启跟随最新",
                        tint = if (autoFollow) palette.accent else palette.mutedText,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = {
                        loading = true
                        refreshNonce += 1
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = "刷新",
                        tint = palette.mutedText,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = palette.mutedText,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }

            // 精简遥测条（模型 / Token / 缓存 / 耗时）+ 完整日志开关
            if (telemetryLine != null || transcript?.hasTruncatedSteps == true) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.cardAlt.copy(alpha = if (dark) 0.72f else 0.90f))
                        .border(0.75.dp, palette.separator, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = telemetryLine ?: "部分工具输出已截断",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                        color = palette.secondaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (transcript?.hasTruncatedSteps == true && transcript?.fullLoaded != true) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(palette.accentSoft)
                                .clickable {
                                    loadFull = true
                                    loading = true
                                }
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                Icons.Rounded.UnfoldMore,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "完整日志",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.accent,
                            )
                        }
                    } else if (transcript?.fullLoaded == true) {
                        Text(
                            text = "已载入完整版",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.success,
                        )
                    }
                }
            }

            // 同级子代理切换条（同名自动带 #1 / #2 区分）
            if (siblingChips.size > 1 && onSwitchSubagent != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    siblingChips.forEach { (entry, chipLabel) ->
                        val selected = entry.childId.equals(childId, ignoreCase = true)
                        val prefix = when {
                            entry.isRunning -> "● "
                            entry.isKilled -> "■ "
                            entry.isError -> "✕ "
                            else -> ""
                        }
                        val depthTag = if (entry.depth > 1) "L${entry.depth} " else ""
                        FilterChip(
                            selected = selected,
                            onClick = {
                                if (!selected) onSwitchSubagent(entry.childId, chipLabel)
                            },
                            label = {
                                Text(
                                    text = "$prefix$depthTag$chipLabel",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    ),
                                )
                            },
                        )
                    }
                }
            }

            if (waitingForInit && transcript == null) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(140.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                        Text(
                            text = "子代理已启动，正在等待首批日志落盘…",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                        )
                    }
                }
            } else if (loading && transcript == null) {
                Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                }
            } else if (error != null && transcript == null) {
                EmptyHint(error ?: "")
            } else if (steps.isEmpty()) {
                EmptyHint("子代理还没有输出内容")
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // 顶部「任务概览」卡：一眼看懂目标、动作统计和产出文件
                    if (mission.missionPrompt != null || mission.activityBadges.isNotEmpty() || mission.deliverables.isNotEmpty()) {
                        item(key = "mission_overview") {
                            SubagentMissionOverviewCard(
                                mission = mission,
                                dark = dark,
                                isHakimi = isHakimi,
                                isRetro = isRetro,
                                onOpenDeliverable = { fileName, assetPath ->
                                    lightboxTarget = LightboxImageTarget(fileName, assetPath)
                                },
                            )
                        }
                    }

                    // 清晰编号的执行步骤时间轴
                    var actionOrdinal = 0
                    itemsIndexed(
                        items = timelineSteps,
                        key = { _, (origIdx, step) -> "$origIdx:${step.kind}:${step.toolName.orEmpty()}" },
                    ) { _, (_, step) ->
                        val stepNumber = if (step.kind == "tool" || step.kind == "agent") {
                            actionOrdinal += 1
                            actionOrdinal
                        } else {
                            null
                        }
                        SubagentStepRow(
                            store = store,
                            threadId = threadId,
                            childId = childId,
                            step = step,
                            stepNumber = stepNumber,
                            dark = dark,
                            isRetro = isRetro,
                            isHakimi = isHakimi,
                            hakimiBorder = hakimi.inkOutline,
                            onOpenImage = { fileName, assetPath ->
                                lightboxTarget = LightboxImageTarget(fileName, assetPath)
                            },
                        )
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }

    lightboxTarget?.let { target ->
        SubagentImageLightboxDialog(
            store = store,
            threadId = threadId,
            childId = childId,
            fileName = target.fileName,
            assetPath = target.assetPath,
            onDismiss = { lightboxTarget = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubagentMissionOverviewCard(
    mission: SubagentMissionSummary,
    dark: Boolean,
    isHakimi: Boolean,
    isRetro: Boolean,
    onOpenDeliverable: (fileName: String, assetPath: String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val retro = retroLcdTokens(dark)
    val hakimi = hakimiTokens(dark)
    var promptExpanded by remember(mission.missionPrompt) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                when {
                    isRetro -> Modifier.retroHardBox(
                        cornerRadius = 7.dp,
                        backgroundColor = retro.card,
                        borderColor = retro.border,
                        shadowColor = retro.hardShadow,
                        borderWidth = 1.5.dp,
                        shadowOffsetX = 2.dp,
                        shadowOffsetY = 2.dp,
                    )
                    isHakimi -> Modifier.hakimiAnimeCard(
                        cornerRadius = 14.dp,
                        dark = dark,
                        backgroundColor = hakimi.cardBg,
                        accentBorder = hakimi.goldTrim,
                        shadowOffsetY = 2.dp,
                        showSparkle = false,
                    )
                    else -> Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.accentSoft.copy(alpha = if (dark) 0.42f else 0.55f))
                        .border(1.dp, palette.accent.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                },
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = palette.accent,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = "任务概览",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = palette.accent,
            )
        }

        mission.missionPrompt?.let { prompt ->
            val isLong = prompt.length > 130 || prompt.count { it == '\n' } >= 3
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = isLong) { promptExpanded = !promptExpanded },
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = prompt,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                    color = palette.foreground,
                    maxLines = if (promptExpanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isLong) {
                    Text(
                        text = if (promptExpanded) "收起任务指令" else "展开完整任务指令",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accent,
                    )
                }
            }
        }

        if (mission.activityBadges.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                mission.activityBadges.forEach { badge ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(palette.card.copy(alpha = if (dark) 0.85f else 0.95f))
                            .border(0.75.dp, palette.separator, RoundedCornerShape(999.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.secondaryText,
                        )
                    }
                }
            }
        }

        if (mission.deliverables.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "产出文件",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.mutedText,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    mission.deliverables.forEach { file ->
                        val assetPath = mission.deliverablePaths[file] ?: file
                        val isRasterImage = !file.endsWith(".svg", ignoreCase = true)
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.success.copy(alpha = if (dark) 0.16f else 0.12f))
                                .border(0.75.dp, palette.success.copy(alpha = 0.36f), RoundedCornerShape(8.dp))
                                .then(
                                    if (isRasterImage) {
                                        Modifier.clickable { onOpenDeliverable(file, assetPath) }
                                    } else {
                                        Modifier
                                    },
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = null,
                                tint = palette.success,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = file,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = LocalCodeFontFamily.current,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (isRasterImage) {
                                Icon(
                                    imageVector = Icons.Rounded.OpenInFull,
                                    contentDescription = "点击预览大图",
                                    tint = palette.success,
                                    modifier = Modifier.size(11.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    val palette = LocalKeyCodePalette.current
    Box(modifier = Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
        Text(text = text, style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
    }
}

@Composable
private fun SubagentStepRow(
    store: KeyCodeStore,
    threadId: String,
    childId: String,
    step: AgySubagentStep,
    stepNumber: Int?,
    dark: Boolean,
    isRetro: Boolean,
    isHakimi: Boolean,
    hakimiBorder: Color,
    onOpenImage: (fileName: String, assetPath: String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val retro = retroLcdTokens(dark)

    // 思考过程：轻量化次级折叠条，不与真实执行动作抢视觉焦点
    if (step.kind == "thinking") {
        var expanded by remember(step.text) { mutableStateOf(false) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(palette.cardAlt.copy(alpha = if (dark) 0.55f else 0.78f))
                .border(0.75.dp, palette.separator.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Psychology,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "思考过程 · ${step.text.length} 字",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = palette.mutedText,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier.size(15.dp),
                )
            }
            AnimatedVisibility(visible = expanded) {
                Text(
                    text = shortenSubagentPaths(step.text),
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                    color = palette.secondaryText,
                )
            }
        }
        return
    }

    // 工具执行动作卡：去噪时间戳 + 耗时徽章 + 一句话清晰结果 + 按需展开详情
    if (step.kind == "tool") {
        val isError = step.status == "error"
        val isRunning = step.status == "running"
        val parsed = remember(step.toolName, step.toolArgs, step.text, step.status) {
            parseSubagentToolStep(step)
        }
        var detailExpanded by remember(step.text) { mutableStateOf(false) }
        val accentCol = when {
            isError -> palette.danger
            isRunning -> palette.accent
            parsed.isReportBack -> palette.accent
            else -> palette.success
        }
        val actionIcon: ImageVector = when {
            isError -> Icons.Rounded.ErrorOutline
            parsed.isImageAction -> Icons.Rounded.Image
            parsed.isReportBack -> Icons.Rounded.Outbox
            step.toolName?.contains("command", ignoreCase = true) == true -> Icons.Rounded.Terminal
            else -> Icons.Rounded.Description
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (isRetro) {
                        Modifier.retroHardBox(
                            cornerRadius = 6.dp,
                            backgroundColor = retro.card,
                            borderColor = if (isError) palette.danger else retro.border,
                            shadowColor = retro.hardShadow,
                            borderWidth = 1.5.dp,
                            shadowOffsetX = 1.5.dp,
                            shadowOffsetY = 2.dp,
                        )
                    } else {
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.card)
                            .border(
                                width = if (isError || isRunning) 1.25.dp else 0.9.dp,
                                color = when {
                                    isError -> palette.danger.copy(alpha = 0.7f)
                                    isRunning -> palette.accent.copy(alpha = 0.7f)
                                    isHakimi -> hakimiBorder.copy(alpha = 0.35f)
                                    else -> palette.separator
                                },
                                shape = RoundedCornerShape(12.dp),
                            )
                    },
                )
                .clickable(enabled = parsed.cleanDetail != null) { detailExpanded = !detailExpanded }
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (stepNumber != null) {
                    Text(
                        text = String.format(Locale.US, "%02d", stepNumber),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = codeFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                        ),
                        color = palette.mutedText,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.cardAlt)
                            .padding(horizontal = 5.dp, vertical = 1.5.dp),
                    )
                }
                if (isRunning) {
                    CircularProgressIndicator(
                        strokeWidth = 1.8.dp,
                        color = palette.accent,
                        modifier = Modifier.size(13.dp),
                    )
                } else {
                    Icon(
                        imageVector = actionIcon,
                        contentDescription = null,
                        tint = accentCol,
                        modifier = Modifier.size(15.dp),
                    )
                }
                Text(
                    text = parsed.actionTitle,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (isError) palette.danger else palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!parsed.argBadge.isNullOrBlank() && !parsed.isReportBack) {
                    Text(
                        text = parsed.argBadge,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                parsed.durationMs?.takeIf { it > 0L }?.let { ms ->
                    Text(
                        text = formatTreeDuration(ms),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = codeFont,
                            fontSize = 10.5.sp,
                        ),
                        color = palette.mutedText,
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(palette.cardAlt)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
                Text(
                    text = when {
                        isRunning -> "执行中"
                        isError -> "失败"
                        else -> "完成"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = accentCol,
                )
            }

            // 清晰可读的一句话结果摘要（已剥离 Created At / Completed At 垃圾时间戳）
            Text(
                text = parsed.headline,
                style = MaterialTheme.typography.bodySmall.copy(
                    lineHeight = 18.sp,
                    fontWeight = if (parsed.artifactFileName != null || parsed.isReportBack) FontWeight.Medium else FontWeight.Normal,
                ),
                color = if (isError) palette.danger else palette.secondaryText,
                maxLines = if (detailExpanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
            )

            // 生成/编辑图片完成后直接展示内嵌缩略图预览（支持点击放大灯箱）
            val previewFileName = parsed.artifactFileName
            val previewAssetPath = parsed.artifactFullPath ?: previewFileName
            if (
                parsed.isImageAction &&
                step.status == "completed" &&
                !previewFileName.isNullOrBlank() &&
                !previewAssetPath.isNullOrBlank() &&
                !previewFileName.endsWith(".svg", ignoreCase = true)
            ) {
                SubagentInlineImagePreview(
                    store = store,
                    threadId = threadId,
                    childId = childId,
                    fileName = previewFileName,
                    assetPath = previewAssetPath,
                    dark = dark,
                    onOpenFullscreen = onOpenImage,
                )
            }

            // 如有额外详细输出，提供安静的展开开关
            if (parsed.cleanDetail != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = if (detailExpanded) "收起详细输出" else "查看详细输出",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.accent,
                    )
                    Icon(
                        imageVector = if (detailExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(14.dp),
                    )
                }
                AnimatedVisibility(visible = detailExpanded) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.codeBackground)
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = parsed.cleanDetail,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = codeFont,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp,
                            ),
                            color = palette.codeText,
                        )
                    }
                }
            }
        }
        return
    }

    // 派发 / 协同消息 或 子代理最终回复
    val isUser = step.kind == "user"
    val cleanBody = remember(step.text) { shortenSubagentPaths(step.text) }
    val headerLabel = when {
        isUser && !step.sender.isNullOrBlank() -> "协同消息 · ${step.sender}"
        isUser -> "后续指令"
        else -> "子代理最终回复"
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isRetro) {
                    Modifier.retroHardBox(
                        cornerRadius = 6.dp,
                        backgroundColor = retro.card,
                        borderColor = if (isUser) palette.accent else retro.border,
                        shadowColor = retro.hardShadow,
                        borderWidth = 1.5.dp,
                        shadowOffsetX = 1.5.dp,
                        shadowOffsetY = 2.dp,
                    )
                } else {
                    Modifier
                        .clip(RoundedCornerShape(13.dp))
                        .background(
                            if (isUser) palette.cardAlt else palette.success.copy(alpha = if (dark) 0.12f else 0.08f),
                        )
                        .border(
                            width = 1.dp,
                            color = if (isUser) palette.accent.copy(alpha = 0.4f) else palette.success.copy(alpha = 0.38f),
                            shape = RoundedCornerShape(13.dp),
                        )
                },
            )
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!isUser) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = palette.success,
                    modifier = Modifier.size(15.dp),
                )
            }
            Text(
                text = headerLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = if (isUser) palette.accent else palette.success,
            )
        }
        if (isUser) {
            Text(
                text = cleanBody,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Default,
                    lineHeight = 19.sp,
                ),
                color = palette.foreground,
            )
        } else {
            MarkdownView(
                text = cleanBody,
                fontSize = 13.5.sp,
                wrapCode = true,
            )
        }
    }
}

private fun statusLabel(status: String?): String =
    when (status) {
        "initializing" -> "启动中"
        "running" -> "运行中"
        "completed" -> "已完成"
        "killed" -> "已终止"
        "failed" -> "失败"
        else -> "状态未知"
    }

@Composable
private fun SubagentInlineImagePreview(
    store: KeyCodeStore,
    threadId: String,
    childId: String,
    fileName: String,
    assetPath: String,
    dark: Boolean,
    onOpenFullscreen: (fileName: String, assetPath: String) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val cacheKey = remember(threadId, childId, assetPath) { "thumb:$threadId:$childId:$assetPath" }
    var bitmap by remember(cacheKey) { mutableStateOf(SubagentImageBitmapCache.get(cacheKey)) }
    var loading by remember(cacheKey) { mutableStateOf(bitmap == null) }
    var unavailableNotFound by remember(cacheKey) { mutableStateOf(false) }
    var loadError by remember(cacheKey) { mutableStateOf<String?>(null) }
    var retryNonce by remember(cacheKey) { mutableIntStateOf(0) }

    LaunchedEffect(cacheKey, retryNonce) {
        val cached = SubagentImageBitmapCache.get(cacheKey)
        if (cached != null) {
            bitmap = cached
            loading = false
            unavailableNotFound = false
            loadError = null
            return@LaunchedEffect
        }
        loading = true
        unavailableNotFound = false
        loadError = null
        val creds = store.currentCreds()
        if (creds == null) {
            loading = false
            loadError = "未连接到宿主机"
            return@LaunchedEffect
        }
        val result = runCatching {
            val bytes = store.api.downloadAgySubagentAssetBytes(creds, threadId, childId, assetPath)
            withContext(Dispatchers.Default) {
                decodeSampledImageBitmap(bytes, maxDimPx = 640)
            } ?: error("图片解码失败")
        }
        result.onSuccess { decoded ->
            SubagentImageBitmapCache.put(cacheKey, decoded)
            bitmap = decoded
        }.onFailure { err ->
            val msg = err.message.orEmpty()
            if (msg.contains("(404)") || msg.contains("NOT_FOUND", ignoreCase = true)) {
                unavailableNotFound = true
            } else {
                loadError = "预览加载失败"
            }
        }
        loading = false
    }

    when {
        bitmap != null -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 128.dp, max = 216.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (dark) Color(0xFF141320) else palette.cardAlt)
                    .border(0.9.dp, palette.separator, RoundedCornerShape(10.dp))
                    .clickable { onOpenFullscreen(fileName, assetPath) },
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = bitmap!!,
                    contentDescription = fileName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 128.dp, max = 216.dp),
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.62f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "点击放大",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = Color.White,
                    )
                }
            }
        }

        loading -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.cardAlt.copy(alpha = if (dark) 0.55f else 0.85f))
                    .border(0.75.dp, palette.separator, RoundedCornerShape(10.dp)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = palette.accent,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "正在加载图片缩略图…",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
            }
        }

        unavailableNotFound -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.cardAlt.copy(alpha = if (dark) 0.45f else 0.72f))
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Image,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "重启宿主机服务后可在此直接预览缩略图",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        loadError != null -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.cardAlt.copy(alpha = if (dark) 0.45f else 0.72f))
                    .clickable { retryNonce += 1 }
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "$loadError · 点击重试",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = palette.accent,
                )
            }
        }
    }
}

@Composable
private fun SubagentImageLightboxDialog(
    store: KeyCodeStore,
    threadId: String,
    childId: String,
    fileName: String,
    assetPath: String,
    onDismiss: () -> Unit,
) {
    val fullKey = remember(threadId, childId, assetPath) { "full:$threadId:$childId:$assetPath" }
    val thumbKey = remember(threadId, childId, assetPath) { "thumb:$threadId:$childId:$assetPath" }
    var bitmap by remember(fullKey) {
        mutableStateOf(SubagentImageBitmapCache.get(fullKey) ?: SubagentImageBitmapCache.get(thumbKey))
    }
    var loading by remember(fullKey) { mutableStateOf(SubagentImageBitmapCache.get(fullKey) == null) }
    var errorMsg by remember(fullKey) { mutableStateOf<String?>(null) }
    var scale by remember(fullKey) { mutableFloatStateOf(1f) }
    var offsetX by remember(fullKey) { mutableFloatStateOf(0f) }
    var offsetY by remember(fullKey) { mutableFloatStateOf(0f) }

    LaunchedEffect(fullKey) {
        val cachedFull = SubagentImageBitmapCache.get(fullKey)
        if (cachedFull != null) {
            bitmap = cachedFull
            loading = false
            return@LaunchedEffect
        }
        val creds = store.currentCreds()
        if (creds == null) {
            loading = false
            errorMsg = "未连接到宿主机"
            return@LaunchedEffect
        }
        runCatching {
            val bytes = store.api.downloadAgySubagentAssetBytes(creds, threadId, childId, assetPath)
            withContext(Dispatchers.Default) {
                decodeSampledImageBitmap(bytes, maxDimPx = 1800)
            } ?: error("图片解码失败")
        }.onSuccess { decoded ->
            SubagentImageBitmapCache.put(fullKey, decoded)
            bitmap = decoded
            errorMsg = null
        }.onFailure { err ->
            val msg = err.message.orEmpty()
            errorMsg = if (msg.contains("(404)")) {
                "宿主机服务尚未加载图片预览接口，请重启 keycode 服务后重试"
            } else {
                "图片加载失败"
            }
        }
        loading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(fullKey) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.05f) {
                                    scale = 1f
                                    offsetX = 0f
                                    offsetY = 0f
                                } else {
                                    scale = 2.4f
                                }
                            },
                        )
                    }
                    .pointerInput(fullKey) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = nextScale
                            if (nextScale > 1.02f) {
                                offsetX += pan.x
                                offsetY += pan.y
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                when {
                    bitmap != null -> {
                        Image(
                            bitmap = bitmap!!,
                            contentDescription = fileName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(vertical = 64.dp, horizontal = 12.dp)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offsetX
                                    translationY = offsetY
                                },
                        )
                    }

                    loading -> {
                        CircularProgressIndicator(
                            strokeWidth = 2.5.dp,
                            color = Color.White,
                            modifier = Modifier.size(28.dp),
                        )
                    }

                    else -> {
                        Text(
                            text = errorMsg ?: "无法预览图片",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                    }
                }
            }

            // 顶部文件名与关闭栏
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.56f))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Image,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = LocalCodeFontFamily.current,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭预览",
                        tint = Color.White,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }

            if (bitmap != null) {
                Text(
                    text = if (scale > 1.05f) "双击还原 · 双指缩放" else "双击或双指缩放查看大图",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 22.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.5f))
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
    }
}
