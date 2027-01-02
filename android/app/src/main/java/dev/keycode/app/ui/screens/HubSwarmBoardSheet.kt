package dev.keycode.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.Toast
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.keycode.app.data.AgySubagentStep
import dev.keycode.app.data.AgySubagentTranscript
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.SwarmAttentionItem
import dev.keycode.app.data.SwarmBoardPost
import dev.keycode.app.data.SwarmChannelInfo
import dev.keycode.app.data.SwarmMemberInfo
import dev.keycode.app.data.SwarmScreenshotItem
import dev.keycode.app.data.SwarmSnapshot
import dev.keycode.app.data.SwarmSummaryBrief
import dev.keycode.app.data.SwarmWorkstreamItem
import dev.keycode.app.ui.components.ApsisModalBottomSheet
import dev.keycode.app.ui.components.MarkdownView
import dev.keycode.app.ui.components.RunningPulse
import dev.keycode.app.ui.components.SwarmBoardDeepLink
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val SWARM_FENCED_CODE_RE = Regex("""```[\s\S]*?```|~~~[\s\S]*?~~~""")
private val SWARM_INLINE_CODE_RE = Regex("""`[^`\r\n]+`""")
private val SWARM_LINE_LEADING_MENTIONS_RE = Regex("""^(?:@(?:#?[\p{L}\p{N}_-]+)\s*[,:]?\s*)+""", RegexOption.IGNORE_CASE)
private val SWARM_LINE_TAG_PREFIX_RE = Regex("""^((?:\[(?:done|stall|quota|blocked)\]\s*)+)""", RegexOption.IGNORE_CASE)
private val SWARM_TAG_FALLBACK_RE = Regex("""\[(done|stall|quota|blocked)\]""", RegexOption.IGNORE_CASE)
private val SWARM_SEQ_REF_FALLBACK_RE = Regex("""(?:^|[^\p{L}\p{N}_&#/-])#([1-9]\d{0,7})(?![\p{L}\p{N}_-])""")
private val SWARM_CHANNEL_MENTION_FALLBACK_RE = Regex("""(?:^|[^\p{L}\p{N}_-])@#([a-z][a-z0-9-]{0,23})(?![\p{L}\p{N}_-])""", RegexOption.IGNORE_CASE)
private val SWARM_SCREENSHOT_LINE_RE = Regex("""^\s*Screenshot:\s*(.+?)\s*\|\s*(.+?)\s*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

internal fun stripSwarmMarkdownCodeSpans(text: String): String =
    SWARM_INLINE_CODE_RE.replace(SWARM_FENCED_CODE_RE.replace(text, " "), " ")

private val SwarmScreenshotBitmapCache = LruCache<String, ImageBitmap>(24)

private fun decodeSampledSwarmBitmap(bytes: ByteArray, maxDimPx: Int): ImageBitmap? {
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

internal fun formatSwarmMemberStatusLabel(status: String): String =
    when (status.lowercase(Locale.ROOT)) {
        "working" -> "执行中"
        "waiting" -> "待命"
        "stopped" -> "已暂停"
        "killed" -> "已结束"
        "stuck" -> "疑似卡住"
        "error" -> "报错"
        "quota" -> "额度受限"
        else -> status
    }

internal fun formatWorkstreamStateLabel(state: String): String =
    when (state.lowercase(Locale.ROOT)) {
        "queued" -> "排队"
        "active" -> "进行中"
        "blocked" -> "受阻"
        "review" -> "待审"
        "done" -> "完成"
        "failed" -> "失败"
        "stopped" -> "已暂停"
        else -> state
    }

internal fun formatSwarmTagLabel(tag: String): String =
    when (tag.lowercase(Locale.ROOT)) {
        "done" -> "已完成"
        "stall" -> "停滞"
        "quota" -> "额度"
        "blocked" -> "受阻"
        else -> tag
    }

internal fun formatSwarmControlSummary(post: SwarmBoardPost): String? {
    val c = post.control ?: return null
    val ch = c.channel.trimStart('#').ifBlank { "main" }
    val memberList = c.members.joinToString("、")
    return when (c.op.lowercase(Locale.ROOT)) {
        "create" -> buildString {
            append("${post.agent} 创建了频道 #$ch")
            if (!c.topic.isNullOrBlank()) append(" · ${c.topic}")
        }
        "archive" -> "${post.agent} 归档了频道 #$ch"
        "subscribe" -> if (memberList.isNotBlank()) "${post.agent} 将 $memberList 加入 #$ch" else "${post.agent} 订阅了 #$ch"
        "unsubscribe" -> if (memberList.isNotBlank()) "${post.agent} 将 $memberList 移出 #$ch" else "${post.agent} 退订了 #$ch"
        else -> post.text.ifBlank { "${post.agent} 更新了频道 #$ch" }
    }
}

internal fun resolvePostTags(post: SwarmBoardPost): List<String> {
    if (post.tags.isNotEmpty()) return post.tags.map { it.lowercase(Locale.ROOT) }.distinct()
    val cleaned = stripSwarmMarkdownCodeSpans(post.text)
    val found = LinkedHashSet<String>()
    for (rawLine in cleaned.lineSequence()) {
        val trimmed = rawLine.trim()
        if (trimmed.isEmpty()) continue
        val afterMentions = SWARM_LINE_LEADING_MENTIONS_RE.replace(trimmed, "")
        val prefix = SWARM_LINE_TAG_PREFIX_RE.find(afterMentions)?.groupValues?.getOrNull(1) ?: continue
        SWARM_TAG_FALLBACK_RE.findAll(prefix).forEach { m ->
            found.add(m.groupValues[1].lowercase(Locale.ROOT))
        }
    }
    return listOf("done", "stall", "quota", "blocked").filter { it in found }
}

internal fun resolvePostSeqRefs(post: SwarmBoardPost): List<Int> {
    if (post.seqRefs.isNotEmpty()) return post.seqRefs.filter { it > 0 && it != post.seq }.distinct()
    val cleaned = stripSwarmMarkdownCodeSpans(post.text)
    return SWARM_SEQ_REF_FALLBACK_RE.findAll(cleaned)
        .mapNotNull { it.groupValues[1].toIntOrNull() }
        .filter { it > 0 && it != post.seq }
        .distinct()
        .toList()
}

internal fun resolvePostChannelMentions(post: SwarmBoardPost): List<String> {
    if (post.channelMentions.isNotEmpty()) return post.channelMentions.map { it.trimStart('#').lowercase(Locale.ROOT) }.distinct()
    val cleaned = stripSwarmMarkdownCodeSpans(post.text)
    return SWARM_CHANNEL_MENTION_FALLBACK_RE.findAll(cleaned)
        .map { it.groupValues[1].lowercase(Locale.ROOT) }
        .distinct()
        .toList()
}

internal fun buildSwarmMentionFilterOptions(
    snapshot: SwarmSnapshot?,
    resolvedChannels: List<SwarmChannelInfo>,
): List<String> {
    val posts = snapshot?.posts.orEmpty()
    if (posts.isEmpty()) return emptyList()
    val knownMembers = LinkedHashSet<String>().apply {
        add("all")
        snapshot?.members.orEmpty().forEach { m ->
            val lower = m.name.trim().lowercase(Locale.ROOT)
            if (lower.isNotEmpty()) {
                add(lower)
                val dashIdx = lower.lastIndexOf('-')
                if (dashIdx > 0 && lower.substring(dashIdx + 1).all { it.isDigit() }) {
                    add(lower.substring(0, dashIdx))
                }
            }
        }
        posts.forEach { p ->
            val author = p.agent.trim().lowercase(Locale.ROOT)
            if (author.isNotEmpty()) add(author)
        }
    }
    val hasKnownMembers = snapshot?.members.orEmpty().isNotEmpty()
    val knownChannels = resolvedChannels
        .map { it.name.trim().trimStart('#').lowercase(Locale.ROOT) }
        .filter { it.isNotEmpty() }
        .toSet()
    val hasKnownChannels = knownChannels.isNotEmpty()

    val set = LinkedHashSet<String>()
    for (p in posts) {
        if (p.control != null) continue
        for (m in p.mentions) {
            val lower = m.trim().lowercase(Locale.ROOT)
            if (lower.isEmpty()) continue
            if (!hasKnownMembers || lower in knownMembers) set.add(lower)
        }
        for (ch in resolvePostChannelMentions(p)) {
            if (ch.isEmpty()) continue
            if (!hasKnownChannels || ch in knownChannels) set.add("#$ch")
        }
    }
    return set.toList().sorted()
}

internal fun formatSwarmSheetHeaderSubtitle(
    snapshot: SwarmSnapshot,
    liveWorkerTotal: Int = resolveSwarmLiveWorkerTotal(snapshot),
): String =
    buildList {
        if (liveWorkerTotal > 0) {
            add("${snapshot.workingCount}/$liveWorkerTotal 运行中")
            if (snapshot.waitingCount > 0) add("${snapshot.waitingCount} 待命")
        } else {
            val totalMembers = snapshot.members.size
            if (totalMembers > 0) {
                add("共 $totalMembers 成员")
            }
            val standbyCount = snapshot.members.count { !it.killed && it.status.equals("waiting", ignoreCase = true) }
            if (!snapshot.closed && standbyCount > 0) {
                add("$standbyCount 待命")
            }
        }
        if (snapshot.stoppedCount > 0) add("${snapshot.stoppedCount} 暂停")
        val alertCount = snapshot.errorCount + snapshot.stuckCount + snapshot.quotaCount
        if (alertCount > 0) add("$alertCount 告警")
        add("公告 #${snapshot.headSeq}")
    }.joinToString(" · ")

internal fun resolveSwarmToolExpandableDetail(
    step: AgySubagentStep,
    parsed: ParsedSubagentToolStep,
): String? {
    val parts = mutableListOf<String>()
    val rawArgs = step.toolArgs?.trim().orEmpty()
    val badge = parsed.argBadge?.trim().orEmpty()
    val headline = parsed.headline.trim()
    val detail = parsed.cleanDetail?.trim().orEmpty()
    if (rawArgs.isNotEmpty() && rawArgs != headline && (rawArgs != badge || detail.isEmpty())) {
        parts += "参数：$rawArgs"
    }
    if (detail.isNotEmpty()) {
        parts += detail
    }
    return parts.joinToString("\n\n").takeIf { it.isNotBlank() }
}

internal fun resolveSwarmLiveWorkerTotal(snapshot: SwarmSnapshot): Int {
    snapshot.totalWorkers?.let { return it.coerceAtLeast(0) }
    val nonRole = snapshot.members.filter {
        !it.killed &&
            !it.isRoleWorker &&
            !it.role.equals("monitor", ignoreCase = true) &&
            !it.role.equals("narrator", ignoreCase = true) &&
            !it.role.equals("coordinator", ignoreCase = true)
    }
    return if (nonRole.isNotEmpty()) nonRole.size else snapshot.members.count { !it.killed && !it.isRoleWorker }
}

internal fun resolveSwarmMentionFilterChipIndex(
    mentionFilter: String?,
    options: List<String>,
): Int {
    val target = mentionFilter?.trim()?.takeIf(String::isNotBlank) ?: return 0
    val matchedIdx = options.indexOfFirst { it.equals(target, ignoreCase = true) }
    return if (matchedIdx >= 0) matchedIdx + 1 else 0
}

internal fun resolveSwarmMemberSwitcherIndex(
    memberKey: String,
    members: List<SwarmMemberInfo>,
): Int {
    val target = memberKey.trim().takeIf(String::isNotBlank) ?: return -1
    return members.indexOfFirst { m ->
        val key = m.name.ifBlank { m.conversationId }
        key.equals(target, ignoreCase = true) || m.conversationId.equals(target, ignoreCase = true)
    }
}

internal fun resolveSwarmChannelList(snapshot: SwarmSnapshot): List<SwarmChannelInfo> {
    if (snapshot.channels.isNotEmpty()) return snapshot.channels
    val byChannel = LinkedHashMap<String, MutableList<SwarmBoardPost>>()
    for (p in snapshot.posts) {
        val ch = p.channel.trim().trimStart('#').ifBlank { "main" }
        byChannel.getOrPut(ch) { mutableListOf() }.add(p)
    }
    if (byChannel.isEmpty()) return emptyList()
    return byChannel.entries
        .sortedWith(compareBy<Map.Entry<String, MutableList<SwarmBoardPost>>> { it.key != "main" }.thenBy { it.key })
        .map { (name, list) ->
            SwarmChannelInfo(
                name = name,
                postCount = list.size,
                headSeq = list.maxOfOrNull { it.seq } ?: 0,
            )
        }
}

internal fun resolveSwarmTimelineScreenshots(snapshot: SwarmSnapshot): List<SwarmScreenshotItem> {
    if (snapshot.screenshots.isNotEmpty()) return snapshot.screenshots
    val fromPosts = mutableListOf<SwarmScreenshotItem>()
    for (post in snapshot.posts) {
        if (post.screenshots.isNotEmpty()) {
            fromPosts += post.screenshots
        } else {
            SWARM_SCREENSHOT_LINE_RE.findAll(post.text).forEachIndexed { idx, match ->
                val rawPath = match.groupValues[1].trim()
                val caption = match.groupValues[2].trim()
                val fileName = rawPath.substringAfterLast('/').substringAfterLast('\\').ifBlank { "screenshot_${post.seq}_$idx.png" }
                fromPosts += SwarmScreenshotItem(
                    id = "fallback-${post.seq}-$idx",
                    seq = post.seq,
                    agent = post.agent,
                    channel = post.channel.ifBlank { "main" },
                    caption = caption,
                    time = post.time,
                    fileName = fileName,
                    source = "post",
                )
            }
        }
    }
    return fromPosts
}

internal fun formatSwarmRelativeAge(timestampMs: Long?, nowMs: Long = System.currentTimeMillis()): String? {
    val ts = timestampMs?.takeIf { it > 0L } ?: return null
    val deltaSec = ((nowMs - ts) / 1000L).coerceAtLeast(0L)
    return when {
        deltaSec < 45L -> "刚刚"
        deltaSec < 3600L -> "${deltaSec / 60L}m 前"
        deltaSec < 86_400L -> "${deltaSec / 3600L}h 前"
        else -> "${deltaSec / 86_400L}d 前"
    }
}

internal fun resolveSwarmOverviewWorkstreams(snapshot: SwarmSnapshot): List<SwarmWorkstreamItem> {
    val existing = snapshot.overview?.workstreams.orEmpty()
    if (existing.isNotEmpty()) return existing
    val plan = snapshot.plan ?: return emptyList()
    if (plan.threads.isNotEmpty()) {
        return plan.threads.map { t ->
            SwarmWorkstreamItem(
                id = t.id.ifBlank { t.title },
                title = t.title.ifBlank { t.goal.ifBlank { "工作流" } },
                owners = t.tasks,
                state = t.status?.ifBlank { null } ?: "active",
                note = t.summary?.takeIf { it.isNotBlank() } ?: t.goal,
            )
        }
    }
    return plan.tasks.entries.map { (owner, desc) ->
        SwarmWorkstreamItem(
            id = "task-$owner",
            title = owner,
            owners = listOf(owner),
            state = "active",
            note = desc,
        )
    }
}

private fun memberStatusColor(status: String, palette: KeyCodePalette): Color =
    when (status.lowercase(Locale.ROOT)) {
        "working" -> palette.success
        "stuck", "quota" -> palette.warning
        "error" -> palette.danger
        "stopped" -> palette.secondaryText
        else -> palette.mutedText
    }

private fun workstreamStateColor(state: String, palette: KeyCodePalette): Color =
    when (state.lowercase(Locale.ROOT)) {
        "done" -> palette.success
        "failed" -> palette.danger
        "blocked" -> palette.warning
        "active", "review" -> palette.accent
        else -> palette.mutedText
    }

private data class AttentionEntry(
    val uniqueKey: String,
    val item: SwarmAttentionItem,
)

/**
 * Native Swarm Board Sheet (Contract v2):
 * - Overview (`plan.json` goal/threads/tasks + legacy `view.json` + stall/attention jump + quick roster)
 * - Members (all 7 states incl. `stopped`, model/workspace/channels/quota/step metadata + in-sheet Worker Drill-Down)
 * - Board (channel filter tabs + control lines + sort/filter + `#seq` jump & highlight + `@mention`/`@#channel`/tags + Markdown + coordinator message bar)
 * - Screenshot Timeline (authenticated thumbnails + fullscreen edge-to-edge pinch-to-zoom lightbox with prev/next compare)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HubSwarmBoardSheet(
    store: KeyCodeStore,
    threadId: String,
    initialTarget: SwarmBoardDeepLink? = null,
    onOpenMemberTranscript: (SwarmMemberInfo) -> Unit = {},
    onInsertSwarmPrompt: ((String) -> Unit)? = null,
    onSelectRecentSwarm: ((SwarmSummaryBrief) -> Boolean)? = null,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var previewSwarmConvId by remember(threadId) { mutableStateOf<String?>(null) }
    var snapshot by remember(threadId) { mutableStateOf<SwarmSnapshot?>(null) }
    var recentSwarms by remember(threadId) { mutableStateOf<List<SwarmSummaryBrief>>(emptyList()) }
    var loading by remember(threadId) { mutableStateOf(true) }
    var fetchError by remember(threadId) { mutableStateOf<String?>(null) }
    var reloadNonce by remember(threadId) { mutableIntStateOf(0) }

    var activeTab by remember(threadId) { mutableStateOf(initialTarget?.tab ?: "overview") } // overview | members | board | timeline
    var selectedChannel by remember(threadId) { mutableStateOf<String?>(initialTarget?.channel) } // null = All
    var mentionFilter by remember(threadId) { mutableStateOf<String?>(null) }
    var newestFirst by remember(threadId) { mutableStateOf(true) }
    var highlightSeq by remember(threadId) { mutableStateOf<Int?>(initialTarget?.seq) }
    var pendingScrollToSeq by remember(threadId) { mutableStateOf<Int?>(initialTarget?.seq) }
    var scrollJumpNonce by remember(threadId) { mutableIntStateOf(0) }
    var inspectingMemberKey by remember(threadId) { mutableStateOf<String?>(initialTarget?.member) }
    var lightboxIndex by remember(threadId) { mutableStateOf<Int?>(null) }

    // Non-jumping new-posts counter on Board tab
    var lastSeenHeadSeq by remember(threadId) { mutableIntStateOf(0) }
    var unreadNewPostsCount by remember(threadId) { mutableIntStateOf(0) }

    // Coordinator message composer on Board tab
    var boardMessageDraft by remember(threadId) { mutableStateOf("") }
    var sendingBoardMessage by remember(threadId) { mutableStateOf(false) }

    val overviewListState = rememberLazyListState()
    val membersListState = rememberLazyListState()
    val boardListState = rememberLazyListState()
    val timelineListState = rememberLazyListState()

    val isBoardScrolledAway by remember {
        derivedStateOf { boardListState.firstVisibleItemIndex > 1 }
    }

    // Apply updated deep-link targets if user taps another link while sheet reopens
    LaunchedEffect(initialTarget) {
        if (initialTarget == null) return@LaunchedEffect
        initialTarget.tab?.let { activeTab = it }
        if (!initialTarget.channel.isNullOrBlank()) {
            selectedChannel = initialTarget.channel
            activeTab = "board"
        }
        if (initialTarget.seq != null) {
            highlightSeq = initialTarget.seq
            pendingScrollToSeq = initialTarget.seq
            activeTab = "board"
        }
        if (!initialTarget.member.isNullOrBlank()) {
            inspectingMemberKey = initialTarget.member
        }
    }

    // Instant refresh on WS `swarm.updated` events
    LaunchedEffect(threadId) {
        store.swarmUpdates.collect { ev ->
            if (ev.threadId == threadId) {
                reloadNonce++
            }
        }
    }

    // Resilient snapshot loader with WS-triggered + gentle fallback polling
    LaunchedEffect(threadId, previewSwarmConvId, reloadNonce) {
        val creds = store.currentCreds() ?: run {
            fetchError = "未连接到宿主机"
            loading = false
            return@LaunchedEffect
        }
        val activePreviewId = previewSwarmConvId
        while (isActive) {
            runCatching {
                if (!activePreviewId.isNullOrBlank()) {
                    store.api.fetchHubSwarmSnapshotByConvId(creds, activePreviewId)
                } else {
                    store.api.fetchHubSwarmSnapshot(creds, threadId)
                }
            }
                .onSuccess { snap ->
                    val prevHead = lastSeenHeadSeq
                    if (prevHead > 0 && snap.headSeq > prevHead && activeTab == "board" && isBoardScrolledAway) {
                        unreadNewPostsCount += (snap.headSeq - prevHead)
                    } else if (!isBoardScrolledAway || activeTab != "board") {
                        unreadNewPostsCount = 0
                    }
                    lastSeenHeadSeq = snap.headSeq
                    snapshot = snap
                    fetchError = null
                    if (!snap.found && activePreviewId.isNullOrBlank()) {
                        recentSwarms = runCatching { store.api.fetchHubRecentSwarms(creds, 8) }.getOrDefault(emptyList())
                    }
                }
                .onFailure { err ->
                    fetchError = err.message ?: "刷新 Swarm 看板失败"
                }
            loading = false
            val isActiveSwarm = snapshot?.found == true && (snapshot!!.workingCount > 0 || !snapshot!!.closed)
            delay(if (isActiveSwarm) 3_000L else 8_000L)
        }
    }

    val snap = snapshot
    val memberMap = remember(snap?.members) {
        val map = LinkedHashMap<String, SwarmMemberInfo>()
        for (m in snap?.members.orEmpty()) {
            map[m.name] = m
            map[m.name.lowercase(Locale.ROOT)] = m
            if (m.conversationId.isNotBlank()) {
                map[m.conversationId.lowercase(Locale.ROOT)] = m
            }
        }
        map
    }
    val allAttention = remember(snap?.systemAttention, snap?.overview?.attention) {
        buildList {
            snap?.systemAttention.orEmpty().forEachIndexed { idx, item ->
                add(AttentionEntry("sys:${item.id.ifBlank { idx.toString() }}:$idx", item))
            }
            snap?.overview?.attention.orEmpty().forEachIndexed { idx, item ->
                add(AttentionEntry("ov:${item.id.ifBlank { idx.toString() }}:$idx", item))
            }
        }
    }
    val overviewWorkstreams = remember(snap?.overview, snap?.plan) {
        snap?.let { resolveSwarmOverviewWorkstreams(it) }.orEmpty()
    }
    val resolvedChannels = remember(snap?.channels, snap?.posts) {
        snap?.let { resolveSwarmChannelList(it) }.orEmpty()
    }
    val timelineScreenshots = remember(snap?.screenshots, snap?.posts) {
        snap?.let { resolveSwarmTimelineScreenshots(it) }.orEmpty()
    }
    val mentionFilterOptions = remember(snap?.posts, snap?.members, resolvedChannels) {
        buildSwarmMentionFilterOptions(snap, resolvedChannels)
    }
    val filteredPosts = remember(snap?.posts, selectedChannel, mentionFilter, newestFirst) {
        val base = snap?.posts.orEmpty()
        val byChannel = if (selectedChannel.isNullOrBlank()) {
            base
        } else {
            val targetCh = selectedChannel!!.trimStart('#').lowercase(Locale.ROOT)
            base.filter { it.channel.trimStart('#').ifBlank { "main" }.lowercase(Locale.ROOT) == targetCh }
        }
        val byMention = if (mentionFilter.isNullOrBlank()) {
            byChannel
        } else {
            val target = mentionFilter!!.lowercase(Locale.ROOT)
            if (target.startsWith("#")) {
                val chName = target.removePrefix("#")
                byChannel.filter { chName in resolvePostChannelMentions(it) || it.channel.equals(chName, ignoreCase = true) }
            } else {
                byChannel.filter { p ->
                    p.agent.equals(target, ignoreCase = true) ||
                        p.mentions.any { it.equals(target, ignoreCase = true) }
                }
            }
        }
        if (newestFirst) byMention.asReversed() else byMention
    }

    val jumpToSeq: (Int) -> Unit = { seq ->
        inspectingMemberKey = null
        selectedChannel = null
        mentionFilter = null
        highlightSeq = seq
        pendingScrollToSeq = seq
        scrollJumpNonce++
        activeTab = "board"
    }

    val openMemberDrillDown: (SwarmMemberInfo) -> Unit = { member ->
        val key = member.name.ifBlank { member.conversationId }
        if (key.isNotBlank()) {
            inspectingMemberKey = key
        } else {
            onOpenMemberTranscript(member)
        }
    }

    // Scroll back to top whenever sort order or channel/mention filters change (without racing jumpToSeq)
    var lastBoardFilterKey by remember(threadId, previewSwarmConvId) {
        mutableStateOf(Triple(newestFirst, selectedChannel, mentionFilter))
    }
    LaunchedEffect(activeTab, newestFirst, selectedChannel, mentionFilter) {
        val currentKey = Triple(newestFirst, selectedChannel, mentionFilter)
        if (currentKey != lastBoardFilterKey) {
            lastBoardFilterKey = currentKey
            if (activeTab == "board" && pendingScrollToSeq == null) {
                unreadNewPostsCount = 0
                boardListState.scrollToItem(0)
            }
        }
    }

    // Perform jump-and-scroll once filteredPosts contains pendingScrollToSeq; clear pendingScrollToSeq AFTER scroll finishes
    // so changing the state key doesn't cancel animateScrollToItem on the next frame.
    LaunchedEffect(activeTab, pendingScrollToSeq, scrollJumpNonce, filteredPosts.size) {
        val target = pendingScrollToSeq ?: return@LaunchedEffect
        if (activeTab != "board") return@LaunchedEffect
        val idx = filteredPosts.indexOfFirst { it.seq == target }
        if (idx >= 0) {
            try {
                boardListState.animateScrollToItem(idx)
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                boardListState.scrollToItem(idx)
            }
            if (pendingScrollToSeq == target) {
                pendingScrollToSeq = null
            }
        }
    }

    val liveWorkerTotal = remember(snap) { snap?.let { resolveSwarmLiveWorkerTotal(it) } ?: 0 }
    val inspectingMember = remember(inspectingMemberKey, memberMap) {
        val k = inspectingMemberKey ?: return@remember null
        memberMap[k] ?: memberMap[k.lowercase(Locale.ROOT)]
    }

    ApsisModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (inspectingMemberKey != null && snap?.found == true) {
                SwarmWorkerDrillDownPane(
                    store = store,
                    threadId = threadId,
                    previewSwarmConvId = previewSwarmConvId,
                    memberKey = inspectingMemberKey!!,
                    member = inspectingMember,
                    allMembers = snap.members,
                    planTasks = snap.plan?.tasks.orEmpty(),
                    palette = palette,
                    codeFont = codeFont,
                    context = context,
                    onBackToBoard = { inspectingMemberKey = null },
                    onSwitchMember = { nextKey -> inspectingMemberKey = nextKey },
                    onFilterBoardByMember = { memberName ->
                        inspectingMemberKey = null
                        selectedChannel = null
                        mentionFilter = memberName.lowercase(Locale.ROOT)
                        activeTab = "board"
                    },
                    onDismiss = onDismiss,
                )
            } else {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (previewSwarmConvId != null) {
                            IconButton(
                                onClick = {
                                    previewSwarmConvId = null
                                    snapshot = null
                                    loading = true
                                    fetchError = null
                                    inspectingMemberKey = null
                                    selectedChannel = null
                                    mentionFilter = null
                                    highlightSeq = null
                                    pendingScrollToSeq = null
                                    activeTab = "overview"
                                    lastSeenHeadSeq = 0
                                    unreadNewPostsCount = 0
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "返回近期记录",
                                    tint = palette.foreground,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            Icon(
                                Icons.Rounded.Groups,
                                contentDescription = null,
                                tint = palette.accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = snap?.takeIf { it.found }?.title?.ifBlank { "Swarm 蜂群看板" } ?: "Swarm 蜂群看板",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (previewSwarmConvId != null) {
                                    SwarmMicroPill("只读", palette.secondaryText)
                                }
                                if (snap?.found == true) {
                                    when {
                                        snap.closed -> SwarmMicroPill("已收官", palette.success)
                                        snap.stall != null -> SwarmMicroPill("停滞", palette.warning)
                                        snap.needsYou -> SwarmMicroPill("待介入", palette.accent)
                                    }
                                }
                            }
                            val sub = snap?.takeIf { it.found }?.let { s ->
                                formatSwarmSheetHeaderSubtitle(s, liveWorkerTotal)
                            } ?: "零 Sidecar 直读本机 Swarm 状态"
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = palette.mutedText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row {
                        IconButton(onClick = { reloadNonce++ }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = palette.secondaryText, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.secondaryText, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // Non-destructive error banner (preserves last good snapshot)
                if (!fetchError.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(palette.danger.copy(alpha = 0.12f))
                            .border(0.75.dp, palette.danger.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = palette.danger, modifier = Modifier.size(15.dp))
                        Text(
                            text = fetchError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.danger,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "重试",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.danger,
                            modifier = Modifier.clickable { reloadNonce++ },
                        )
                    }
                }

                if (loading && snap == null) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    }
                } else if (snap == null || !snap.found) {
                    // Empty state + clickable recent host swarms
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        item(key = "swarm-empty", contentType = "empty-hero") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(palette.card)
                                    .border(0.75.dp, palette.hairline, RoundedCornerShape(16.dp))
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(palette.accentSoft),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.Groups, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                                    }
                                    Column {
                                        Text(
                                            text = "当前会话尚未启动 Swarm 蜂群",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.foreground,
                                        )
                                        Text(
                                            text = "零 Sidecar 实时监控，支持计划总览 / 花名册 / 频道公告板 / 截图时间线",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.mutedText,
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    listOf("协调者", "并行子代理", "频道公告板").forEach { step ->
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(palette.well)
                                                .border(0.5.dp, palette.hairline, RoundedCornerShape(8.dp))
                                                .padding(vertical = 6.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(step, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp), color = palette.secondaryText)
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (onInsertSwarmPrompt != null) {
                                        Row(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(palette.accentSoft)
                                                .border(0.75.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                                .clickable { onInsertSwarmPrompt("/swarm ") }
                                                .padding(vertical = 9.dp),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Rounded.Edit, contentDescription = null, tint = palette.accent, modifier = Modifier.size(14.dp))
                                            Text(
                                                text = " 填入 /swarm",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = palette.accent,
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(palette.selected)
                                            .border(0.75.dp, palette.border, RoundedCornerShape(10.dp))
                                            .clickable {
                                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                cm?.setPrimaryClip(ClipData.newPlainText("Swarm Command", "/swarm "))
                                                Toast.makeText(context, "已复制 /swarm 指令，粘贴发送即可启动蜂群", Toast.LENGTH_SHORT).show()
                                            }
                                            .padding(vertical = 9.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = palette.foreground, modifier = Modifier.size(14.dp))
                                        Text(
                                            text = " 复制 /swarm",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                            color = palette.foreground,
                                        )
                                    }
                                }
                            }
                        }
                        if (recentSwarms.isNotEmpty()) {
                            item(key = "recent-header", contentType = "section-header") {
                                Text(
                                    text = "宿主机近期 Swarm 记录（${recentSwarms.size}）",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                    color = palette.mutedText,
                                )
                            }
                            items(
                                items = recentSwarms,
                                key = { it.coordinatorConvId },
                                contentType = { "recent-swarm" },
                            ) { sw ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(palette.card)
                                        .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                        .clickable {
                                            val navigated = onSelectRecentSwarm?.invoke(sw) == true
                                            if (!navigated && sw.coordinatorConvId.isNotBlank()) {
                                                previewSwarmConvId = sw.coordinatorConvId
                                                snapshot = null
                                                loading = true
                                                fetchError = null
                                                activeTab = "overview"
                                                selectedChannel = null
                                                mentionFilter = null
                                                highlightSeq = null
                                                pendingScrollToSeq = null
                                                inspectingMemberKey = null
                                                lastSeenHeadSeq = 0
                                                unreadNewPostsCount = 0
                                            }
                                        }
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = sw.title.ifBlank { "Swarm 蜂群" },
                                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = palette.foreground,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (sw.workingCount > 0) {
                                                SwarmMicroPill("${sw.workingCount} 运行中", palette.success)
                                            }
                                        }
                                        val age = formatSwarmRelativeAge(sw.updatedAtMs)
                                        Text(
                                            text = buildString {
                                                append("${sw.memberCount} 成员 · 公告 #${sw.headSeq}")
                                                if (age != null) append(" · $age")
                                            },
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = palette.mutedText,
                                        )
                                    }
                                    if (onSelectRecentSwarm != null) {
                                        Icon(
                                            Icons.Rounded.ChevronRight,
                                            contentDescription = "打开会话",
                                            tint = palette.mutedText,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // 4-Tab Switcher
                    val tabSpecs = listOf(
                        Triple("overview", "总览", allAttention.size),
                        Triple("members", "成员 ${snap.members.size}", 0),
                        Triple("board", "公告 ${snap.posts.size}", 0),
                        Triple("timeline", "截图 ${timelineScreenshots.size}", 0),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        tabSpecs.forEach { (id, label, badge) ->
                            val selected = activeTab == id
                            val shape = RoundedCornerShape(10.dp)
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(shape)
                                    .background(if (selected) palette.selected else palette.well)
                                    .border(0.75.dp, if (selected) palette.border else palette.hairline, shape)
                                    .clickable {
                                        activeTab = id
                                        if (id == "board") unreadNewPostsCount = 0
                                    }
                                    .padding(vertical = 7.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 11.5.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = if (selected) palette.foreground else palette.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (badge > 0) {
                                    Spacer(Modifier.width(3.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(palette.danger)
                                            .padding(horizontal = 4.dp, vertical = 0.5.dp),
                                    ) {
                                        Text(
                                            text = "$badge",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                            color = Color.White,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    when (activeTab) {
                        "overview" -> {
                            LazyColumn(
                                state = overviewListState,
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 24.dp),
                            ) {
                                if (snap.overview != null || snap.plan != null) {
                                    item(key = "ov-headline", contentType = "overview-hero") {
                                        val ov = snap.overview
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(palette.card)
                                                .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                                                .padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                if (!ov?.phaseLabel.isNullOrBlank()) {
                                                    val phaseText = if (ov?.phaseIndex != null && ov.phaseTotal != null && ov.phaseTotal > 0) {
                                                        "阶段 ${ov.phaseIndex}/${ov.phaseTotal} · ${ov.phaseLabel}"
                                                    } else {
                                                        ov?.phaseLabel.orEmpty()
                                                    }
                                                    SwarmMicroPill(phaseText, palette.accent)
                                                }
                                                val srcLabel = when (ov?.source) {
                                                    "plan" -> "plan.json"
                                                    "view" -> "view.json"
                                                    else -> if (snap.plan != null) "plan.json" else null
                                                }
                                                if (srcLabel != null) {
                                                    Text(
                                                        text = srcLabel,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontFamily = codeFont),
                                                        color = palette.mutedText,
                                                    )
                                                }
                                            }
                                            Text(
                                                text = ov?.headline?.takeIf { it.isNotBlank() }
                                                    ?: snap.plan?.goalTitle?.takeIf { it.isNotBlank() }
                                                    ?: snap.title.ifBlank { "Swarm 总览" },
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                                color = palette.foreground,
                                            )
                                            val goalSummary = ov?.summary?.takeIf { it.isNotBlank() }
                                                ?: snap.plan?.goalLine?.takeIf { it.isNotBlank() }
                                            if (!goalSummary.isNullOrBlank()) {
                                                Text(
                                                    text = goalSummary,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = palette.secondaryText,
                                                )
                                            }
                                            if (!ov?.runningSummary.isNullOrBlank() && ov?.runningSummary != goalSummary) {
                                                Text(
                                                    text = ov?.runningSummary.orEmpty(),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = palette.accent,
                                                )
                                            }
                                        }
                                    }
                                }

                                // Stall alert card
                                snap.stall?.let { stall ->
                                    item(key = "ov-stall", contentType = "stall-banner") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(palette.warning.copy(alpha = 0.12f))
                                                .border(0.75.dp, palette.warning.copy(alpha = 0.42f), RoundedCornerShape(12.dp))
                                                .clickable { if (stall.seq > 0) jumpToSeq(stall.seq) }
                                                .padding(12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = palette.warning, modifier = Modifier.size(16.dp))
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = "检测到蜂群停滞 · #${stall.seq} (${stall.agent})",
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = palette.foreground,
                                                )
                                                if (stall.text.isNotBlank()) {
                                                    Text(
                                                        text = stall.text,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = palette.secondaryText,
                                                        maxLines = 3,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            if (stall.seq > 0) {
                                                SwarmMicroPill("#${stall.seq}", palette.warning)
                                            }
                                        }
                                    }
                                }

                                if (allAttention.isNotEmpty()) {
                                    item(key = "ov-att-hdr", contentType = "section-header") {
                                        Text("需关注告警 (${allAttention.size})", style = MaterialTheme.typography.labelMedium, color = palette.warning)
                                    }
                                    items(
                                        items = allAttention,
                                        key = { it.uniqueKey },
                                        contentType = { "attention" },
                                    ) { entry ->
                                        val att = entry.item
                                        val tint = if (att.severity == "high") palette.danger else palette.warning
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(tint.copy(alpha = 0.10f))
                                                .border(0.75.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                                .clickable(enabled = att.targetSeq != null || !att.targetMember.isNullOrBlank()) {
                                                    when {
                                                        att.targetSeq != null -> jumpToSeq(att.targetSeq)
                                                        !att.targetMember.isNullOrBlank() -> {
                                                            val targetM = memberMap[att.targetMember] ?: memberMap[att.targetMember.lowercase(Locale.ROOT)]
                                                            if (targetM != null) openMemberDrillDown(targetM) else activeTab = "members"
                                                        }
                                                    }
                                                }
                                                .padding(12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(att.title, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                                                if (att.why.isNotBlank()) {
                                                    Text(att.why, style = MaterialTheme.typography.labelSmall, color = palette.secondaryText)
                                                }
                                            }
                                            val jumpBadge = when {
                                                att.targetSeq != null -> "#${att.targetSeq}"
                                                !att.targetMember.isNullOrBlank() -> "@${att.targetMember}"
                                                else -> null
                                            }
                                            if (jumpBadge != null) {
                                                SwarmMicroPill(jumpBadge, tint)
                                            }
                                        }
                                    }
                                }

                                if (overviewWorkstreams.isNotEmpty()) {
                                    item(key = "ov-ws-hdr", contentType = "section-header") {
                                        Text("工作流与任务分工 (${overviewWorkstreams.size})", style = MaterialTheme.typography.labelMedium, color = palette.mutedText)
                                    }
                                    items(
                                        items = overviewWorkstreams,
                                        key = { "ws:${it.id}" },
                                        contentType = { "workstream" },
                                    ) { ws ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(palette.card)
                                                .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = ws.title,
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = palette.foreground,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                SwarmMicroPill(
                                                    text = formatWorkstreamStateLabel(ws.state),
                                                    accent = workstreamStateColor(ws.state, palette),
                                                )
                                            }
                                            ws.progress?.takeIf { it.total > 0 }?.let { prog ->
                                                val frac = (prog.done.toFloat() / prog.total.toFloat()).coerceIn(0f, 1f)
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .height(4.dp)
                                                            .clip(CircleShape)
                                                            .background(palette.well),
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxWidth(frac)
                                                                .fillMaxHeight()
                                                                .clip(CircleShape)
                                                                .background(workstreamStateColor(ws.state, palette)),
                                                        )
                                                    }
                                                    Text(
                                                        text = prog.label?.takeIf { it.isNotBlank() } ?: "${prog.done}/${prog.total}",
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                                                        color = palette.mutedText,
                                                    )
                                                }
                                            }
                                            if (ws.note.isNotBlank()) {
                                                Text(ws.note, style = MaterialTheme.typography.labelSmall, color = palette.secondaryText)
                                            }
                                            if (ws.owners.isNotEmpty()) {
                                                FlowRow(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    ws.owners.forEach { owner ->
                                                        val m = memberMap[owner.lowercase(Locale.ROOT)]
                                                        val dotColor = m?.let { memberStatusColor(it.status, palette) } ?: palette.mutedText
                                                        val ownerTask = snap.plan?.tasks?.get(owner)?.takeIf { it.isNotBlank() }
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(7.dp))
                                                                .background(palette.well)
                                                                .border(0.5.dp, palette.hairline, RoundedCornerShape(7.dp))
                                                                .clickable {
                                                                    if (m != null) openMemberDrillDown(m) else activeTab = "members"
                                                                }
                                                                .padding(horizontal = 6.dp, vertical = 3.dp),
                                                        ) {
                                                            if (m?.status == "working") {
                                                                RunningPulse(color = dotColor, size = 6.dp)
                                                            } else {
                                                                Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                                                            }
                                                            Text(
                                                                text = if (m != null) "$owner · ${formatSwarmMemberStatusLabel(m.status)}" else owner,
                                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                                                                color = palette.foreground,
                                                            )
                                                            if (!ownerTask.isNullOrBlank()) {
                                                                Text(
                                                                    text = "— $ownerTask",
                                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                                    color = palette.mutedText,
                                                                    maxLines = 1,
                                                                    overflow = TextOverflow.Ellipsis,
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // Legacy Milestones & Risks
                                val milestones = snap.overview?.milestones.orEmpty()
                                val risks = snap.overview?.risks.orEmpty()
                                if (milestones.isNotEmpty()) {
                                    item(key = "ov-milestones", contentType = "milestones") {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(palette.card)
                                                .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.success, modifier = Modifier.size(14.dp))
                                                Text("关键里程碑", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = palette.success)
                                            }
                                            milestones.forEach { m ->
                                                Text("• $m", style = MaterialTheme.typography.labelSmall, color = palette.secondaryText)
                                            }
                                        }
                                    }
                                }
                                if (risks.isNotEmpty()) {
                                    item(key = "ov-risks", contentType = "risks") {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(palette.card)
                                                .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = palette.warning, modifier = Modifier.size(14.dp))
                                                Text("潜在风险", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = palette.warning)
                                            }
                                            risks.forEach { r ->
                                                Text("• $r", style = MaterialTheme.typography.labelSmall, color = palette.secondaryText)
                                            }
                                        }
                                    }
                                }

                                // Quick Live Roster Strip inside Overview
                                if (snap.members.isNotEmpty()) {
                                    item(key = "ov-roster", contentType = "quick-roster") {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text("成员实时状态 (${snap.members.size})", style = MaterialTheme.typography.labelMedium, color = palette.mutedText)
                                                Text(
                                                    text = "查看花名册 ›",
                                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                                    color = palette.accent,
                                                    modifier = Modifier.clickable { activeTab = "members" },
                                                )
                                            }
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                snap.members.forEach { m ->
                                                    val tone = memberStatusColor(m.status, palette)
                                                    Row(
                                                        modifier = Modifier
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(palette.card)
                                                            .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                                                            .clickable { openMemberDrillDown(m) }
                                                            .padding(horizontal = 9.dp, vertical = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                    ) {
                                                        if (m.status == "working") {
                                                            RunningPulse(color = tone, size = 6.5.dp)
                                                        } else {
                                                            Box(Modifier.size(6.5.dp).clip(CircleShape).background(tone))
                                                        }
                                                        Text(
                                                            text = m.name,
                                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontFamily = codeFont),
                                                            color = palette.foreground,
                                                        )
                                                        Text(
                                                            text = formatSwarmMemberStatusLabel(m.status),
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                            color = tone,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (snap.overview == null && snap.plan == null && allAttention.isEmpty() && snap.stall == null) {
                                    item(key = "ov-plain", contentType = "empty-overview") {
                                        Text(
                                            text = if (snap.narratorState == "absent") {
                                                "总览计划尚未生成，可切至「成员」或「公告」查看实时进度。"
                                            } else {
                                                "Narrator 总览尚未生成（状态：${snap.narratorState}），可切至「成员」或「公告」查看实时进度。"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.mutedText,
                                        )
                                    }
                                }
                            }
                        }

                        "members" -> {
                            LazyColumn(
                                state = membersListState,
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 24.dp),
                            ) {
                                items(
                                    items = snap.members,
                                    key = { it.name.ifBlank { it.conversationId } },
                                    contentType = { "member-card" },
                                ) { member ->
                                    val statusColor = memberStatusColor(member.status, palette)
                                    val assignedTask = member.task?.takeIf { it.isNotBlank() }
                                        ?: snap.plan?.tasks?.get(member.name)?.takeIf { it.isNotBlank() }
                                    val updatedRel = formatSwarmRelativeAge(member.updatedAtMs)
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(palette.card)
                                            .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                            .clickable { openMemberDrillDown(member) }
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                if (member.status == "working") {
                                                    RunningPulse(color = statusColor, size = 7.dp)
                                                } else {
                                                    Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                                                }
                                                Text(
                                                    text = member.name,
                                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold, fontFamily = codeFont),
                                                    color = palette.foreground,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = member.role,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = palette.mutedText,
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(palette.well)
                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                )
                                            }
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                if (member.unreadCount > 0) {
                                                    SwarmMicroPill("${member.unreadCount} 未读", palette.accent)
                                                }
                                                SwarmMicroPill(formatSwarmMemberStatusLabel(member.status), statusColor)
                                            }
                                        }

                                        if (!assignedTask.isNullOrBlank()) {
                                            Text(
                                                text = assignedTask,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.secondaryText,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }

                                        if (!member.quotaWarning.isNullOrBlank()) {
                                            Text(
                                                text = "⚠ ${member.quotaWarning}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.warning,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(palette.warning.copy(alpha = 0.12f))
                                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                            )
                                        }

                                        val detailText = member.lastError ?: member.activity
                                        if (!detailText.isNullOrBlank() && detailText != assignedTask) {
                                            val prefix = when {
                                                member.lastError != null -> ""
                                                member.activityKind == "thinking" -> "思考 · "
                                                member.background -> "后台 · "
                                                else -> ""
                                            }
                                            Text(
                                                text = "$prefix$detailText",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (member.lastError != null) palette.danger else palette.accent,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }

                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            if (!member.model.isNullOrBlank()) {
                                                val modelText = if (!member.desiredModel.isNullOrBlank() && member.desiredModel != member.model) {
                                                    "${member.model} → ${member.desiredModel}"
                                                } else {
                                                    member.model
                                                }
                                                SwarmMetaTag(modelText, palette, codeFont)
                                            }
                                            if (!member.workspaceMode.isNullOrBlank() && member.workspaceMode != "inherit") {
                                                SwarmMetaTag("ws:${member.workspaceMode}", palette, codeFont)
                                            }
                                            member.channels.forEach { ch ->
                                                SwarmMetaTag("#${ch.trimStart('#')}", palette, codeFont)
                                            }
                                            SwarmMetaTag("已读 #${member.lastReadSeq}", palette, codeFont)
                                            if (member.stepCount > 0) {
                                                SwarmMetaTag("${member.stepCount} 步", palette, codeFont)
                                            }
                                            if (member.waitSince != null && member.status == "waiting") {
                                                SwarmMetaTag("待自 #${member.waitSince}", palette, codeFont)
                                            }
                                            if (updatedRel != null) {
                                                SwarmMetaTag(updatedRel, palette, codeFont)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        "board" -> {
                            Column(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                // Channel Filter Strip
                                if (resolvedChannels.size > 1 || resolvedChannels.any { it.name != "main" || !it.topic.isNullOrBlank() }) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        SwarmFilterChip(
                                            label = "全部 (${snap.posts.size})",
                                            selected = selectedChannel == null,
                                            palette = palette,
                                            onClick = { selectedChannel = null },
                                        )
                                        resolvedChannels.forEach { ch ->
                                            val chLabel = buildString {
                                                append("#${ch.name}")
                                                if (ch.postCount > 0) append(" (${ch.postCount})")
                                                if (ch.archived) append(" · 已归档")
                                            }
                                            SwarmFilterChip(
                                                label = chLabel,
                                                selected = selectedChannel.equals(ch.name, ignoreCase = true),
                                                palette = palette,
                                                muted = ch.archived,
                                                onClick = {
                                                    selectedChannel = if (selectedChannel.equals(ch.name, ignoreCase = true)) null else ch.name
                                                },
                                            )
                                        }
                                    }
                                    val selectedChannelInfo = selectedChannel?.let { sel ->
                                        resolvedChannels.firstOrNull { it.name.equals(sel, ignoreCase = true) }
                                    }
                                    if (!selectedChannelInfo?.topic.isNullOrBlank()) {
                                        Text(
                                            text = "#${selectedChannelInfo?.name} · ${selectedChannelInfo?.topic}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.mutedText,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                // Mention filter + Sort toggle row
                                val mentionFilterListState = rememberLazyListState()
                                LaunchedEffect(mentionFilter, mentionFilterOptions) {
                                    val targetIdx = resolveSwarmMentionFilterChipIndex(mentionFilter, mentionFilterOptions)
                                    runCatching { mentionFilterListState.animateScrollToItem(targetIdx) }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    LazyRow(
                                        state = mentionFilterListState,
                                        modifier = Modifier.weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        item(key = "mention-all") {
                                            SwarmFilterChip(
                                                label = "全部提及",
                                                selected = mentionFilter == null,
                                                palette = palette,
                                                onClick = { mentionFilter = null },
                                            )
                                        }
                                        items(mentionFilterOptions, key = { "mention:$it" }) { opt ->
                                            val display = "@$opt"
                                            SwarmFilterChip(
                                                label = display,
                                                selected = mentionFilter.equals(opt, ignoreCase = true),
                                                palette = palette,
                                                onClick = {
                                                    mentionFilter = if (mentionFilter.equals(opt, ignoreCase = true)) null else opt
                                                },
                                            )
                                        }
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(palette.well)
                                            .border(0.5.dp, palette.hairline, RoundedCornerShape(8.dp))
                                            .clickable { newestFirst = !newestFirst }
                                            .padding(horizontal = 8.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(Icons.Rounded.SwapVert, contentDescription = null, tint = palette.secondaryText, modifier = Modifier.size(13.dp))
                                        Text(
                                            text = if (newestFirst) "最新" else "正序",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                            color = palette.secondaryText,
                                        )
                                    }
                                }

                                if (unreadNewPostsCount > 0) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(palette.accentSoft)
                                            .border(0.75.dp, palette.accent.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                                            .clickable {
                                                unreadNewPostsCount = 0
                                                scope.launch {
                                                    val targetIdx = if (newestFirst) 0 else (filteredPosts.size - 1).coerceAtLeast(0)
                                                    runCatching { boardListState.animateScrollToItem(targetIdx) }
                                                }
                                            }
                                            .padding(vertical = 5.dp),
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            text = "有 $unreadNewPostsCount 条新公告 · 点击跳转最新",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = palette.accent,
                                        )
                                    }
                                }

                                LazyColumn(
                                    state = boardListState,
                                    modifier = Modifier.fillMaxWidth().weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(bottom = 12.dp),
                                ) {
                                    if (filteredPosts.isEmpty()) {
                                        item(key = "board-empty", contentType = "empty") {
                                            Box(
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text("暂无匹配的公告消息", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                                            }
                                        }
                                    } else {
                                        items(
                                            items = filteredPosts,
                                            key = { it.seq },
                                            contentType = { if (it.control != null) "control" else "post" },
                                        ) { post ->
                                            val controlText = formatSwarmControlSummary(post)
                                            if (controlText != null) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(palette.well.copy(alpha = 0.7f))
                                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                ) {
                                                    Text(
                                                        text = "#${post.seq} · $controlText",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = palette.mutedText,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    val tLabel = formatSwarmRelativeAge(post.timeMs) ?: post.time
                                                    if (!tLabel.isNullOrBlank()) {
                                                        Text(
                                                            text = tLabel,
                                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                                                            color = palette.mutedText,
                                                        )
                                                    }
                                                }
                                            } else {
                                                val isHighlighted = highlightSeq == post.seq
                                                val authorMember = memberMap[post.agent] ?: memberMap[post.agent.lowercase(Locale.ROOT)]
                                                val tags = resolvePostTags(post)
                                                val seqRefs = resolvePostSeqRefs(post)
                                                val chMentions = resolvePostChannelMentions(post)
                                                val postChannel = post.channel.trimStart('#').ifBlank { "main" }
                                                val borderColor = if (isHighlighted) palette.accent else palette.hairline
                                                val cardBg = if (isHighlighted) palette.accentSoft.copy(alpha = 0.25f) else palette.card

                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .background(cardBg)
                                                        .border(if (isHighlighted) 1.25.dp else 0.75.dp, borderColor, RoundedCornerShape(12.dp))
                                                        .padding(12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        FlowRow(
                                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                                            modifier = Modifier.weight(1f),
                                                        ) {
                                                            Text(
                                                                text = "#${post.seq}",
                                                                style = MaterialTheme.typography.labelSmall.copy(
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    fontFamily = codeFont,
                                                                    fontFeatureSettings = "tnum",
                                                                ),
                                                                color = palette.accent,
                                                                modifier = Modifier
                                                                    .clip(RoundedCornerShape(6.dp))
                                                                    .background(palette.well)
                                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                                            )
                                                            Text(
                                                                text = post.agent,
                                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontFamily = codeFont),
                                                                color = palette.foreground,
                                                                modifier = Modifier.clickable(enabled = authorMember != null) {
                                                                    if (authorMember != null) openMemberDrillDown(authorMember)
                                                                },
                                                            )
                                                            if (authorMember != null) {
                                                                SwarmMetaTag(authorMember.role, palette, codeFont)
                                                            }
                                                            if (postChannel != "main" || selectedChannel == null && resolvedChannels.size > 1) {
                                                                SwarmMicroPill("#$postChannel", palette.secondaryText)
                                                            }
                                                            if (post.kind.equals("brief", ignoreCase = true)) {
                                                                SwarmMicroPill("任务单", palette.accent)
                                                            }
                                                            tags.forEach { tag ->
                                                                val tagColor = when (tag) {
                                                                    "done" -> palette.success
                                                                    "stall", "quota" -> palette.warning
                                                                    "blocked" -> palette.danger
                                                                    else -> palette.accent
                                                                }
                                                                SwarmMicroPill(formatSwarmTagLabel(tag), tagColor)
                                                            }
                                                        }
                                                        val timeStr = formatSwarmRelativeAge(post.timeMs) ?: post.time
                                                        if (!timeStr.isNullOrBlank()) {
                                                            Text(
                                                                text = timeStr,
                                                                style = MaterialTheme.typography.labelSmall.copy(
                                                                    fontSize = 10.sp,
                                                                    fontFamily = codeFont,
                                                                    fontFeatureSettings = "tnum",
                                                                ),
                                                                color = palette.mutedText,
                                                            )
                                                        }
                                                    }

                                                    if (post.mentions.isNotEmpty() || chMentions.isNotEmpty()) {
                                                        FlowRow(
                                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                                        ) {
                                                            post.mentions.forEach { m ->
                                                                val key = m.lowercase(Locale.ROOT)
                                                                Text(
                                                                    text = "@$m",
                                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontFamily = codeFont),
                                                                    color = palette.accent,
                                                                    modifier = Modifier
                                                                        .clip(RoundedCornerShape(6.dp))
                                                                        .background(palette.accentSoft)
                                                                        .clickable { mentionFilter = if (mentionFilter == key) null else key }
                                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                                )
                                                            }
                                                            chMentions.forEach { ch ->
                                                                val key = "#$ch"
                                                                Text(
                                                                    text = "@#$ch",
                                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontFamily = codeFont),
                                                                    color = palette.success,
                                                                    modifier = Modifier
                                                                        .clip(RoundedCornerShape(6.dp))
                                                                        .background(palette.success.copy(alpha = 0.14f))
                                                                        .clickable { mentionFilter = if (mentionFilter == key) null else key }
                                                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                                                )
                                                            }
                                                        }
                                                    }

                                                    HorizontalDivider(color = palette.hairline, thickness = 0.5.dp)
                                                    MarkdownView(
                                                        text = post.text,
                                                        wrapCode = true,
                                                        fontSize = 13.5.sp,
                                                    )

                                                    if (seqRefs.isNotEmpty()) {
                                                        FlowRow(
                                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                                        ) {
                                                            seqRefs.forEach { refSeq ->
                                                                Text(
                                                                    text = "跳转 #$refSeq ›",
                                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                                        fontSize = 10.5.sp,
                                                                        fontWeight = FontWeight.Medium,
                                                                        fontFamily = codeFont,
                                                                    ),
                                                                    color = palette.accent,
                                                                    modifier = Modifier
                                                                        .clip(RoundedCornerShape(6.dp))
                                                                        .background(palette.accentSoft)
                                                                        .clickable { jumpToSeq(refSeq) }
                                                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                                                )
                                                            }
                                                        }
                                                    }

                                                    if (post.screenshots.isNotEmpty()) {
                                                        Row(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .horizontalScroll(rememberScrollState()),
                                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                        ) {
                                                            post.screenshots.forEach { shot ->
                                                                SwarmScreenshotThumbCard(
                                                                    store = store,
                                                                    threadId = threadId,
                                                                    item = shot,
                                                                    palette = palette,
                                                                    compact = true,
                                                                    onClick = {
                                                                        val idx = timelineScreenshots.indexOfFirst { it.id == shot.id && shot.id.isNotBlank() }
                                                                        if (idx >= 0) lightboxIndex = idx
                                                                    },
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // Safe message / steer bar routed via Coordinator (hidden in read-only host Swarm preview)
                                if (previewSwarmConvId == null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = boardMessageDraft,
                                        onValueChange = { boardMessageDraft = it },
                                        placeholder = {
                                            Text("给协调者发消息或调整蜂群方向…", style = MaterialTheme.typography.bodySmall)
                                        },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier.weight(1f),
                                    )
                                    IconButton(
                                        enabled = boardMessageDraft.isNotBlank() && !sendingBoardMessage,
                                        onClick = {
                                            val textToSend = boardMessageDraft.trim()
                                            if (textToSend.isEmpty()) return@IconButton
                                            val creds = store.currentCreds() ?: return@IconButton
                                            sendingBoardMessage = true
                                            scope.launch {
                                                runCatching {
                                                    store.api.sendHubSwarmMessage(
                                                        creds = creds,
                                                        threadId = threadId,
                                                        text = textToSend,
                                                        target = "coordinator",
                                                        mode = "auto",
                                                    )
                                                }.onSuccess {
                                                    boardMessageDraft = ""
                                                    Toast.makeText(context, "已发送给协调者", Toast.LENGTH_SHORT).show()
                                                    reloadNonce++
                                                }.onFailure { err ->
                                                    Toast.makeText(context, err.message ?: "发送失败", Toast.LENGTH_SHORT).show()
                                                }
                                                sendingBoardMessage = false
                                            }
                                        },
                                    ) {
                                        if (sendingBoardMessage) {
                                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                        } else {
                                            Icon(
                                                Icons.AutoMirrored.Rounded.Send,
                                                contentDescription = "发送",
                                                tint = if (boardMessageDraft.isNotBlank()) palette.accent else palette.mutedText,
                                            )
                                        }
                                    }
                                }
                                }
                            }
                        }

                        else -> {
                            // Screenshot Timeline tab
                            LazyColumn(
                                state = timelineListState,
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                contentPadding = PaddingValues(bottom = 24.dp),
                            ) {
                                if (timelineScreenshots.isEmpty()) {
                                    item(key = "timeline-empty", contentType = "empty") {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(palette.card)
                                                .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                                                .padding(20.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Icon(Icons.Rounded.Image, contentDescription = null, tint = palette.mutedText, modifier = Modifier.size(28.dp))
                                            Text("暂无截图时间线", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                                            Text(
                                                text = "当成员在公告中附上 `Screenshot: <path> | <caption>` 时，会按时间顺序自动归档至此。",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = palette.mutedText,
                                            )
                                        }
                                    }
                                } else {
                                    itemsIndexed(
                                        items = timelineScreenshots,
                                        key = { idx, item -> item.id.ifBlank { "${item.seq}_${item.fileName}_$idx" } },
                                        contentType = { _, _ -> "timeline-card" },
                                    ) { idx, shot ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(palette.card)
                                                .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                                                .padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Row(
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.weight(1f),
                                                ) {
                                                    if (shot.seq > 0) {
                                                        Text(
                                                            text = "#${shot.seq}",
                                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold, fontFamily = codeFont),
                                                            color = palette.accent,
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(6.dp))
                                                                .background(palette.accentSoft)
                                                                .clickable { jumpToSeq(shot.seq) }
                                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                                        )
                                                    }
                                                    if (shot.agent.isNotBlank()) {
                                                        Text(
                                                            text = shot.agent,
                                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontFamily = codeFont),
                                                            color = palette.foreground,
                                                        )
                                                    }
                                                    if (shot.channel.isNotBlank() && shot.channel != "main") {
                                                        SwarmMetaTag("#${shot.channel.trimStart('#')}", palette, codeFont)
                                                    }
                                                    SwarmMetaTag(if (shot.source == "reel") "reel" else "post", palette, codeFont)
                                                }
                                                if (!shot.time.isNullOrBlank()) {
                                                    Text(
                                                        text = shot.time,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontFamily = codeFont),
                                                        color = palette.mutedText,
                                                    )
                                                }
                                            }
                                            SwarmScreenshotThumbCard(
                                                store = store,
                                                threadId = threadId,
                                                item = shot,
                                                palette = palette,
                                                compact = false,
                                                onClick = { lightboxIndex = idx },
                                            )
                                            if (shot.caption.isNotBlank()) {
                                                Text(
                                                    text = shot.caption,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = palette.secondaryText,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val openLightboxIdx = lightboxIndex
    if (openLightboxIdx != null && openLightboxIdx in timelineScreenshots.indices) {
        SwarmScreenshotLightboxDialog(
            store = store,
            threadId = threadId,
            screenshots = timelineScreenshots,
            initialIndex = openLightboxIdx,
            onJumpToSeq = { seq ->
                lightboxIndex = null
                jumpToSeq(seq)
            },
            onDismiss = { lightboxIndex = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwarmWorkerDrillDownPane(
    store: KeyCodeStore,
    threadId: String,
    previewSwarmConvId: String? = null,
    memberKey: String,
    member: SwarmMemberInfo?,
    allMembers: List<SwarmMemberInfo>,
    planTasks: Map<String, String>,
    palette: KeyCodePalette,
    codeFont: FontFamily,
    context: Context,
    onBackToBoard: () -> Unit,
    onSwitchMember: (String) -> Unit,
    onFilterBoardByMember: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var transcript by remember(threadId, previewSwarmConvId, memberKey) { mutableStateOf<AgySubagentTranscript?>(null) }
    var loading by remember(threadId, previewSwarmConvId, memberKey) { mutableStateOf(true) }
    var error by remember(threadId, previewSwarmConvId, memberKey) { mutableStateOf<String?>(null) }
    var loadFull by remember(threadId, previewSwarmConvId, memberKey) { mutableStateOf(false) }
    var refreshNonce by remember(threadId, previewSwarmConvId, memberKey) { mutableIntStateOf(0) }
    var steerDraft by remember(threadId, previewSwarmConvId, memberKey) { mutableStateOf("") }
    var sending by remember(threadId, previewSwarmConvId, memberKey) { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(threadId, previewSwarmConvId, memberKey) {
        if (previewSwarmConvId != null) return@LaunchedEffect
        store.swarmUpdates.collect { ev ->
            if (ev.threadId == threadId) refreshNonce++
        }
    }

    LaunchedEffect(threadId, previewSwarmConvId, memberKey, loadFull, refreshNonce) {
        val creds = store.currentCreds() ?: run {
            error = "未连接到宿主机"
            loading = false
            return@LaunchedEffect
        }
        val stepLimit = if (loadFull) 2000 else 120
        while (isActive) {
            runCatching {
                if (!previewSwarmConvId.isNullOrBlank()) {
                    store.api.fetchHubSwarmMemberTranscriptByConvId(
                        creds = creds,
                        coordinatorConvId = previewSwarmConvId,
                        memberKey = memberKey,
                        full = loadFull,
                        limit = stepLimit,
                    )
                } else {
                    store.api.fetchHubSwarmMemberTranscript(
                        creds = creds,
                        threadId = threadId,
                        memberKey = memberKey,
                        full = loadFull,
                        limit = stepLimit,
                        fallbackConversationId = member?.conversationId?.takeIf { it.isNotBlank() },
                    )
                }
            }.onSuccess { res ->
                transcript = res
                error = null
            }.onFailure { err ->
                if (transcript == null) {
                    error = err.message ?: "读取成员轨迹失败"
                }
            }
            loading = false
            val isLive = (transcript?.member?.status ?: member?.status) == "working" || transcript?.status == "running"
            delay(if (isLive) 2_000L else 6_000L)
        }
    }

    val resolvedMember = transcript?.member ?: member
    val displayName = resolvedMember?.name?.ifBlank { memberKey } ?: memberKey
    val status = resolvedMember?.status ?: transcript?.status ?: "waiting"
    val statusColor = memberStatusColor(status, palette)
    val assignedTask = resolvedMember?.task?.takeIf { it.isNotBlank() } ?: planTasks[displayName]
    val telemetryLine = remember(transcript?.telemetry) { formatSubagentTelemetryLine(transcript?.telemetry) }
    val steps = transcript?.steps.orEmpty()
    val canDirectMessage = previewSwarmConvId == null && resolvedMember != null && !resolvedMember.killed && !resolvedMember.isRoleWorker

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Top Navigation Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = onBackToBoard, modifier = Modifier.size(34.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回看板", tint = palette.foreground, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (status == "working") {
                        RunningPulse(color = statusColor, size = 7.dp)
                    } else {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                    }
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold, fontFamily = codeFont),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    SwarmMicroPill(formatSwarmMemberStatusLabel(status), statusColor)
                }
                val subLine = telemetryLine
                    ?: resolvedMember?.model?.let { "$it · ${steps.size} 步" }
                    ?: "${steps.size} 步"
                Text(
                    text = subLine,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont, fontFeatureSettings = "tnum"),
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = if (loadFull) "完整" else "精简",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = palette.accent,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.accentSoft)
                    .clickable { loadFull = !loadFull }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
            IconButton(onClick = { refreshNonce++ }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = palette.secondaryText, modifier = Modifier.size(17.dp))
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.secondaryText, modifier = Modifier.size(17.dp))
            }
        }

        // Sibling Swarm Member Switcher
        if (allMembers.size > 1) {
            val initialSelectedIdx = resolveSwarmMemberSwitcherIndex(memberKey, allMembers)
            val memberSwitcherListState = rememberLazyListState(
                initialFirstVisibleItemIndex = initialSelectedIdx.coerceAtLeast(0),
            )
            LaunchedEffect(memberKey, allMembers) {
                val targetIdx = resolveSwarmMemberSwitcherIndex(memberKey, allMembers)
                if (targetIdx >= 0) {
                    runCatching { memberSwitcherListState.animateScrollToItem(targetIdx) }
                }
            }
            LazyRow(
                state = memberSwitcherListState,
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                itemsIndexed(
                    items = allMembers,
                    key = { idx, m -> "drilldown-member:${m.conversationId.ifBlank { m.name }}:$idx" },
                ) { _, m ->
                    val k = m.name.ifBlank { m.conversationId }
                    val selected = k.equals(memberKey, ignoreCase = true) || m.conversationId.equals(memberKey, ignoreCase = true)
                    val tone = memberStatusColor(m.status, palette)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) palette.accentSoft else palette.well)
                            .border(
                                0.75.dp,
                                if (selected) palette.accent.copy(alpha = 0.50f) else palette.hairline,
                                RoundedCornerShape(9.dp),
                            )
                            .clickable(enabled = !selected) { onSwitchMember(k) }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(tone))
                        Text(
                            text = m.name,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = codeFont,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (selected) palette.foreground else palette.secondaryText,
                        )
                    }
                }
            }
        }

        // Member Context Summary Strip
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(palette.card)
                .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (!assignedTask.isNullOrBlank()) {
                Text(assignedTask, style = MaterialTheme.typography.labelSmall, color = palette.secondaryText)
            }
            if (!resolvedMember?.lastError.isNullOrBlank()) {
                Text(
                    text = resolvedMember?.lastError.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.danger,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    resolvedMember?.role?.let { SwarmMetaTag(it, palette, codeFont) }
                    resolvedMember?.workspaceMode?.takeIf { it != "inherit" }?.let { SwarmMetaTag("ws:$it", palette, codeFont) }
                    resolvedMember?.channels.orEmpty().forEach { SwarmMetaTag("#${it.trimStart('#')}", palette, codeFont) }
                }
                Text(
                    text = "看 TA 的公告 ›",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.accent,
                    modifier = Modifier.clickable { onFilterBoardByMember(displayName) },
                )
            }
        }

        // Steps Timeline (expanded by default!)
        if (loading && transcript == null) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
            }
        } else if (!error.isNullOrBlank() && transcript == null) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(error.orEmpty(), style = MaterialTheme.typography.bodySmall, color = palette.danger)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(7.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                if (steps.isEmpty()) {
                    item(key = "worker-empty", contentType = "empty") {
                        Box(modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                            Text("该成员尚未产生可见步骤轨迹", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                        }
                    }
                } else {
                    itemsIndexed(
                        items = steps,
                        key = { idx, step -> "${step.kind}_${step.toolName.orEmpty()}_$idx" },
                        contentType = { _, step -> step.kind },
                    ) { _, step ->
                        SwarmWorkerStepCard(step = step, palette = palette, codeFont = codeFont)
                    }
                }
            }
        }

        if (canDirectMessage) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = steerDraft,
                    onValueChange = { steerDraft = it },
                    placeholder = { Text("向 @$displayName 发送消息…", style = MaterialTheme.typography.bodySmall) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    enabled = steerDraft.isNotBlank() && !sending,
                    onClick = {
                        val msg = steerDraft.trim()
                        val creds = store.currentCreds() ?: return@IconButton
                        sending = true
                        scope.launch {
                            runCatching {
                                store.api.sendHubSwarmMessage(
                                    creds = creds,
                                    threadId = threadId,
                                    text = msg,
                                    target = displayName,
                                    mode = "auto",
                                )
                            }.onSuccess {
                                steerDraft = ""
                                Toast.makeText(context, "已发送给 @$displayName", Toast.LENGTH_SHORT).show()
                                refreshNonce++
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "发送失败", Toast.LENGTH_SHORT).show()
                            }
                            sending = false
                        }
                    },
                ) {
                    if (sending) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Icon(
                            Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "发送",
                            tint = if (steerDraft.isNotBlank()) palette.accent else palette.mutedText,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SwarmWorkerStepCard(
    step: AgySubagentStep,
    palette: KeyCodePalette,
    codeFont: FontFamily,
) {
    var expanded by remember(step) { mutableStateOf(false) }
    when (step.kind) {
        "user" -> {
            val isLong = step.text.length > 360
            val shownText = if (expanded || !isLong) step.text.take(4000) else "${step.text.take(360).trimEnd()}…"
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.accentSoft.copy(alpha = 0.35f))
                    .border(0.6.dp, palette.accent.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                    .clickable(enabled = isLong) { expanded = !expanded }
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("任务指令", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = palette.accent)
                    if (isLong) {
                        Text(
                            text = if (expanded) "收起" else "展开全文",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = palette.accent,
                        )
                    }
                }
                Text(
                    text = shownText,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.foreground,
                )
            }
        }
        "thinking" -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.well)
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text("思考过程", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium), color = palette.mutedText)
                Text(
                    text = step.text,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        "tool" -> {
            val parsed = remember(step) { parseSubagentToolStep(step) }
            val expandableDetail = remember(step, parsed) { resolveSwarmToolExpandableDetail(step, parsed) }
            val canExpand = !expandableDetail.isNullOrBlank()
            val tone = when (step.status) {
                "error" -> palette.danger
                "running" -> palette.accent
                else -> palette.secondaryText
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.card)
                    .border(0.6.dp, palette.hairline, RoundedCornerShape(10.dp))
                    .clickable(enabled = canExpand) { expanded = !expanded }
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = parsed.actionTitle,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = tone,
                            maxLines = 1,
                        )
                        if (!parsed.argBadge.isNullOrBlank() && !parsed.isReportBack && parsed.argBadge != parsed.headline) {
                            Text(
                                text = parsed.argBadge,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontFamily = codeFont),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(palette.well)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        parsed.durationMs?.let { ms ->
                            Text(
                                text = formatTreeDuration(ms),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontFamily = codeFont),
                                color = palette.mutedText,
                            )
                        }
                        if (canExpand) {
                            Text(
                                text = if (expanded) "收起" else "详情",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = palette.accent,
                            )
                        }
                    }
                }
                Text(
                    text = parsed.headline,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                    color = palette.secondaryText,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (expanded && !expandableDetail.isNullOrBlank()) {
                    HorizontalDivider(color = palette.hairline, thickness = 0.5.dp)
                    Text(
                        text = expandableDetail.take(3000),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = codeFont),
                        color = palette.mutedText,
                    )
                }
            }
        }
        else -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.card)
                    .border(0.6.dp, palette.hairline, RoundedCornerShape(10.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MarkdownView(
                    text = step.text,
                    wrapCode = true,
                    fontSize = 13.5.sp,
                )
            }
        }
    }
}

@Composable
private fun SwarmScreenshotThumbCard(
    store: KeyCodeStore,
    threadId: String,
    item: SwarmScreenshotItem,
    palette: KeyCodePalette,
    compact: Boolean,
    onClick: () -> Unit,
) {
    val cacheKey = "${threadId}|${item.id}|${item.assetUrl}|thumb"
    var bitmap by remember(cacheKey) { mutableStateOf(SwarmScreenshotBitmapCache.get(cacheKey)) }
    var failed by remember(cacheKey) { mutableStateOf(false) }
    var retryNonce by remember(cacheKey) { mutableIntStateOf(0) }

    LaunchedEffect(cacheKey, retryNonce) {
        if (bitmap != null) return@LaunchedEffect
        if (item.assetUrl.isBlank() && item.id.startsWith("fallback-")) {
            failed = true
            return@LaunchedEffect
        }
        val creds = store.currentCreds() ?: run {
            failed = true
            return@LaunchedEffect
        }
        failed = false
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = store.api.downloadHubSwarmScreenshotBytes(
                    creds = creds,
                    threadId = threadId,
                    screenshotId = item.id,
                    assetUrl = item.assetUrl.ifBlank { null },
                )
                decodeSampledSwarmBitmap(bytes, maxDimPx = if (compact) 480 else 1080)
            }.getOrNull()
        }
        if (decoded != null) {
            SwarmScreenshotBitmapCache.put(cacheKey, decoded)
            bitmap = decoded
        } else {
            failed = true
        }
    }

    val boxModifier = if (compact) {
        Modifier.width(136.dp).height(88.dp)
    } else {
        Modifier.fillMaxWidth().aspectRatio(16f / 10f)
    }

    Box(
        modifier = boxModifier
            .clip(RoundedCornerShape(10.dp))
            .background(palette.well)
            .border(0.6.dp, palette.hairline, RoundedCornerShape(10.dp))
            .clickable {
                if (failed) retryNonce++ else onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        when {
            bitmap != null -> {
                Image(
                    bitmap = bitmap!!,
                    contentDescription = item.caption.ifBlank { item.fileName },
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            failed -> {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.padding(8.dp),
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, tint = palette.mutedText, modifier = Modifier.size(18.dp))
                    Text(
                        text = item.fileName.ifBlank { "截图加载失败 · 点击重试" },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = palette.mutedText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            else -> {
                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun SwarmScreenshotLightboxDialog(
    store: KeyCodeStore,
    threadId: String,
    screenshots: List<SwarmScreenshotItem>,
    initialIndex: Int,
    onJumpToSeq: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var currentIndex by remember(initialIndex, screenshots.size) {
        mutableIntStateOf(initialIndex.coerceIn(0, (screenshots.size - 1).coerceAtLeast(0)))
    }
    val item = screenshots.getOrNull(currentIndex) ?: return
    val cacheKey = "${threadId}|${item.id}|${item.assetUrl}|full"
    var bitmap by remember(cacheKey) { mutableStateOf(SwarmScreenshotBitmapCache.get(cacheKey)) }
    var failed by remember(cacheKey) { mutableStateOf(false) }

    var scale by remember(cacheKey) { mutableFloatStateOf(1f) }
    var offsetX by remember(cacheKey) { mutableFloatStateOf(0f) }
    var offsetY by remember(cacheKey) { mutableFloatStateOf(0f) }

    LaunchedEffect(cacheKey) {
        if (bitmap != null) return@LaunchedEffect
        val creds = store.currentCreds() ?: run {
            failed = true
            return@LaunchedEffect
        }
        failed = false
        val decoded = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = store.api.downloadHubSwarmScreenshotBytes(
                    creds = creds,
                    threadId = threadId,
                    screenshotId = item.id,
                    assetUrl = item.assetUrl.ifBlank { null },
                )
                decodeSampledSwarmBitmap(bytes, maxDimPx = 2200)
            }.getOrNull()
        }
        if (decoded != null) {
            SwarmScreenshotBitmapCache.put(cacheKey, decoded)
            bitmap = decoded
        } else {
            failed = true
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.94f)),
        ) {
            // Zoomable Image Stage (transform deferred to Draw phase via graphicsLayer)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(cacheKey) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.2f) {
                                    scale = 1f
                                    offsetX = 0f
                                    offsetY = 0f
                                } else {
                                    scale = 2.4f
                                }
                            },
                        )
                    }
                    .pointerInput(cacheKey) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = nextScale
                            if (nextScale > 1f) {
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
                            contentDescription = item.caption.ifBlank { item.fileName },
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = offsetX
                                    translationY = offsetY
                                },
                        )
                    }
                    failed -> {
                        Text("无法加载原图", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.78f))
                    }
                    else -> {
                        CircularProgressIndicator(strokeWidth = 2.dp, color = Color.White)
                    }
                }
            }

            // Top Chrome Bar (Edge-to-Edge Safe Area)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .safeDrawingPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${currentIndex + 1} / ${screenshots.size} · ${item.agent.ifBlank { "worker" }}",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                    color = Color.White,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f)),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭大图", tint = Color.White)
                }
            }

            // Bottom Caption + Prev/Next Bar (Edge-to-Edge Safe Area)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (item.caption.isNotBlank()) {
                    Text(
                        text = item.caption,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (item.seq > 0) {
                        Text(
                            text = "查看公告 #${item.seq} ›",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color(0xFF93C5FD),
                            modifier = Modifier.clickable { onJumpToSeq(item.seq) },
                        )
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    if (screenshots.size > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(
                                enabled = currentIndex > 0,
                                onClick = { currentIndex = (currentIndex - 1).coerceAtLeast(0) },
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = if (currentIndex > 0) 0.18f else 0.06f)),
                            ) {
                                Icon(Icons.Rounded.ChevronLeft, contentDescription = "上一张", tint = Color.White)
                            }
                            IconButton(
                                enabled = currentIndex < screenshots.lastIndex,
                                onClick = { currentIndex = (currentIndex + 1).coerceAtMost(screenshots.lastIndex) },
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = if (currentIndex < screenshots.lastIndex) 0.18f else 0.06f)),
                            ) {
                                Icon(Icons.Rounded.ChevronRight, contentDescription = "下一张", tint = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwarmMicroPill(text: String, accent: Color) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
        color = accent,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(accent.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun SwarmMetaTag(text: String, palette: KeyCodePalette, codeFont: FontFamily) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.sp,
            fontFamily = codeFont,
            fontFeatureSettings = "tnum",
        ),
        color = palette.mutedText,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(palette.well)
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
    )
}

@Composable
private fun SwarmFilterChip(
    label: String,
    selected: Boolean,
    palette: KeyCodePalette,
    muted: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            fontFeatureSettings = "tnum",
        ),
        color = when {
            selected -> palette.accent
            muted -> palette.mutedText.copy(alpha = 0.65f)
            else -> palette.secondaryText
        },
        modifier = Modifier
            .clip(shape)
            .background(if (selected) palette.accentSoft else palette.well)
            .border(0.6.dp, if (selected) palette.accent.copy(alpha = 0.45f) else palette.hairline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
    )
}
