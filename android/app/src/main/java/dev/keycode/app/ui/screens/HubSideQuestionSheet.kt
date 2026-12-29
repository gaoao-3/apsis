package dev.keycode.app.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.HubSideQuestionItem
import dev.keycode.app.data.HubSideQuestionMessage
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.ApsisModalBottomSheet
import dev.keycode.app.ui.components.MarkdownView
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal fun formatSideQuestionInsertSnippet(question: String, answer: String): String {
    val q = question.trim().take(240)
    val a = answer.trim().take(1200)
    return buildString {
        if (q.isNotEmpty()) {
            append("侧聊追问：")
            append(q)
            append("\n\n")
        }
        append(a)
    }.trim()
}

/**
 * 侧聊（Hub Side Question Sheet，`StartCascade` with `baseTrajectoryIdentifier`）。
 * 复用主会话上下文发起独立旁支追问，不改动主会话历史；结论可一键插回主输入框。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HubSideQuestionSheet(
    store: KeyCodeStore,
    threadId: String,
    initialSideId: String? = null,
    initialDraft: String = "",
    onInsertToMainComposer: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val listState = rememberLazyListState()

    var items by remember(threadId) { mutableStateOf<List<HubSideQuestionItem>>(emptyList()) }
    var activeSideId by remember(threadId, initialSideId) { mutableStateOf<String?>(initialSideId) }
    var activeMessages by remember(threadId) { mutableStateOf<List<HubSideQuestionMessage>>(emptyList()) }
    var activeStatus by remember(threadId) { mutableStateOf("idle") }
    var loading by remember(threadId) { mutableStateOf(true) }
    var sending by remember { mutableStateOf(false) }
    var draft by remember(threadId, initialDraft) { mutableStateOf(initialDraft) }
    val expandedThinking = remember(threadId) { mutableStateMapOf<String, Boolean>() }

    fun syncItemSnapshot(sideId: String, status: String, messages: List<HubSideQuestionMessage>) {
        val lastAssistant = messages.lastOrNull { it.role != "user" && it.text.isNotBlank() }?.text?.take(140).orEmpty()
        items = items.map {
            if (it.sideId == sideId) {
                it.copy(
                    status = status,
                    messages = messages,
                    messageCount = messages.size,
                    lastAssistantPreview = lastAssistant.ifBlank { it.lastAssistantPreview },
                )
            } else {
                it
            }
        }
    }

    LaunchedEffect(threadId, initialSideId) {
        val creds = store.currentCreds() ?: run {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        runCatching { store.api.fetchHubSideQuestions(creds, threadId) }
            .onSuccess { res ->
                items = res.items
                val target = when {
                    !initialSideId.isNullOrBlank() -> res.items.firstOrNull { it.sideId == initialSideId }
                    initialDraft.isBlank() && activeSideId == null -> res.items.lastOrNull()
                    else -> null
                }
                if (target != null) {
                    activeSideId = target.sideId
                    activeMessages = target.messages
                    activeStatus = target.status
                }
            }
            .onFailure {
                Toast.makeText(context, it.message ?: "读取侧聊记录失败", Toast.LENGTH_SHORT).show()
            }
        loading = false
    }

    // Refresh detail on tab switch (when switching to an existing side chat), and poll while running.
    LaunchedEffect(threadId, activeSideId) {
        val sid = activeSideId ?: return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        val detail = runCatching { store.api.fetchHubSideQuestionDetail(creds, threadId, sid) }.getOrNull()
        if (detail != null && activeSideId == sid) {
            val shouldKeepLocalPending =
                activeStatus == "running" &&
                    detail.messages.size < activeMessages.size
            if (!shouldKeepLocalPending) {
                activeMessages = detail.messages
                activeStatus = detail.status
                syncItemSnapshot(sid, detail.status, detail.messages)
            }
        }
    }

    LaunchedEffect(threadId, activeSideId, activeStatus) {
        val sid = activeSideId ?: return@LaunchedEffect
        if (activeStatus != "running") return@LaunchedEffect
        val creds = store.currentCreds() ?: return@LaunchedEffect
        while (isActive) {
            delay(1500L)
            val detail = runCatching { store.api.fetchHubSideQuestionDetail(creds, threadId, sid) }.getOrNull()
            if (detail != null && activeSideId == sid) {
                val shouldKeepLocalPending =
                    detail.status != "error" &&
                        activeStatus == "running" &&
                        detail.messages.size < activeMessages.size
                if (!shouldKeepLocalPending) {
                    activeMessages = detail.messages
                    activeStatus = detail.status
                    syncItemSnapshot(sid, detail.status, detail.messages)
                }
                if (detail.status != "running") break
            }
        }
    }

    LaunchedEffect(activeMessages.size) {
        if (activeMessages.isNotEmpty()) {
            listState.animateScrollToItem(activeMessages.lastIndex)
        }
    }

    ApsisModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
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
                    Icon(Icons.Rounded.Forum, contentDescription = null, tint = palette.accent, modifier = Modifier.size(19.dp))
                    Column {
                        Text(
                            text = "侧聊",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = "共享当前上下文独立提问，不改动主会话历史",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.secondaryText, modifier = Modifier.size(18.dp))
                }
            }

            // Side-chat tabs + New button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val isNew = activeSideId == null
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isNew) palette.selected else palette.well)
                        .border(0.75.dp, if (isNew) palette.border else palette.hairline, RoundedCornerShape(999.dp))
                        .clickable {
                            activeSideId = null
                            activeMessages = emptyList()
                            activeStatus = "idle"
                        }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = palette.foreground, modifier = Modifier.size(13.dp))
                    Text("新侧聊", style = MaterialTheme.typography.labelSmall, color = palette.foreground)
                }

                items.forEach { sq ->
                    val picked = activeSideId == sq.sideId
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (picked) palette.selected else palette.well)
                            .border(0.75.dp, if (picked) palette.border else palette.hairline, RoundedCornerShape(999.dp))
                            .clickable {
                                activeSideId = sq.sideId
                                activeMessages = sq.messages
                                activeStatus = sq.status
                            }
                            .padding(start = 10.dp, end = if (picked) 6.dp else 10.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            text = sq.title.take(18),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (picked) palette.foreground else palette.secondaryText,
                            maxLines = 1,
                        )
                        if (picked) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "删除此侧聊",
                                tint = palette.mutedText,
                                modifier = Modifier
                                    .size(14.dp)
                                    .clickable {
                                        val creds = store.currentCreds() ?: return@clickable
                                        scope.launch {
                                            runCatching { store.api.deleteHubSideQuestion(creds, threadId, sq.sideId) }
                                                .onSuccess {
                                                    val remaining = items.filterNot { it.sideId == sq.sideId }
                                                    items = remaining
                                                    val next = remaining.lastOrNull()
                                                    activeSideId = next?.sideId
                                                    activeMessages = next?.messages.orEmpty()
                                                    activeStatus = next?.status ?: "idle"
                                                }
                                                .onFailure {
                                                    Toast.makeText(context, it.message ?: "删除侧聊失败", Toast.LENGTH_SHORT).show()
                                                }
                                        }
                                    },
                            )
                        }
                    }
                }
            }

            // Messages area
            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                if (loading) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp).align(Alignment.Center))
                } else if (activeMessages.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.card)
                            .border(0.75.dp, palette.hairline, RoundedCornerShape(16.dp))
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Forum, contentDescription = null, tint = palette.accent, modifier = Modifier.size(19.dp))
                        }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "共享上下文的旁支提问",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = palette.foreground,
                            )
                            Text(
                                text = "复用主会话上下文随时查细节、做分析，不打断主线程也不写入主对话记录；有用的结论可一键插回主输入框。",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.mutedText,
                            )
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                "解释上一轮改动的核心逻辑与影响面",
                                "检查当前改动是否存在潜在边界问题",
                                "用 3 句话总结当前进度与下一步建议",
                            ).forEach { starter ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.well)
                                        .border(0.6.dp, palette.hairline, RoundedCornerShape(10.dp))
                                        .clickable { draft = starter }
                                        .padding(horizontal = 11.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = starter,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.secondaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Send,
                                        contentDescription = "填入问题",
                                        tint = palette.mutedText,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 12.dp),
                    ) {
                        itemsIndexed(activeMessages, key = { idx, it -> "${it.id}:$idx" }) { idx, msg ->
                            val isUser = msg.role == "user"
                            val hasThinking = !isUser && !msg.thinking.isNullOrBlank()
                            val thinkingExpanded = expandedThinking[msg.id] == true
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isUser) palette.well else palette.card)
                                    .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (isUser) "追问" else "侧聊回答",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (isUser) palette.mutedText else palette.accent,
                                    )
                                    if (!isUser && msg.text.isNotBlank()) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(7.dp))
                                                .background(palette.accentSoft)
                                                .clickable {
                                                    val prevQ = activeMessages
                                                        .take(idx)
                                                        .lastOrNull { it.role == "user" }
                                                        ?.text
                                                        .orEmpty()
                                                    onInsertToMainComposer(formatSideQuestionInsertSnippet(prevQ, msg.text))
                                                    Toast.makeText(context, "已插入主输入框", Toast.LENGTH_SHORT).show()
                                                    onDismiss()
                                                }
                                                .padding(horizontal = 7.dp, vertical = 3.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(Icons.AutoMirrored.Rounded.Reply, contentDescription = null, tint = palette.accent, modifier = Modifier.size(12.dp))
                                            Text("插入主框", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp), color = palette.accent)
                                        }
                                    }
                                }
                                if (hasThinking) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(palette.well)
                                            .clickable { expandedThinking[msg.id] = !thinkingExpanded }
                                            .padding(horizontal = 8.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = if (thinkingExpanded) "收起思考过程" else "查看思考过程",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.mutedText,
                                        )
                                        Icon(
                                            imageVector = if (thinkingExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                            contentDescription = null,
                                            tint = palette.mutedText,
                                            modifier = Modifier.size(15.dp),
                                        )
                                    }
                                    AnimatedVisibility(visible = thinkingExpanded) {
                                        Text(
                                            text = msg.thinking.orEmpty(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.mutedText,
                                            modifier = Modifier.padding(horizontal = 4.dp),
                                        )
                                    }
                                }
                                when {
                                    isUser -> Text(
                                        text = msg.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.foreground,
                                    )
                                    msg.text.isNotBlank() -> MarkdownView(
                                        text = msg.text,
                                        fontSize = 13.5.sp,
                                        wrapCode = true,
                                    )
                                    activeStatus == "running" -> Text(
                                        text = "思考中…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.mutedText,
                                    )
                                    else -> Text(
                                        text = "（无文本输出）",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.mutedText,
                                    )
                                }
                            }
                        }
                        if (activeStatus == "running") {
                            item(key = "sq-running") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                                ) {
                                    CircularProgressIndicator(strokeWidth = 1.8.dp, modifier = Modifier.size(14.dp))
                                    Text("侧聊推理中…", style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                                }
                            }
                        } else if (activeStatus == "error") {
                            item(key = "sq-error") {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.dangerSoft)
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = palette.danger,
                                        modifier = Modifier.size(15.dp),
                                    )
                                    Text(
                                        text = "侧聊执行异常或暂时无法读取记录，可重试提问。",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.danger,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Input Composer
            val inputShape = RoundedCornerShape(12.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .clip(inputShape)
                    .background(palette.well)
                    .border(0.75.dp, palette.hairline, inputShape)
                    .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    if (draft.isEmpty()) {
                        Text(
                            text = if (activeSideId == null) "发起新的侧聊…" else "继续在此侧聊追问…",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        maxLines = 4,
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
                        cursorBrush = SolidColor(palette.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                IconButton(
                    enabled = draft.isNotBlank() && !sending,
                    onClick = {
                        val prevDraft = draft
                        val q = draft.trim()
                        val creds = store.currentCreds() ?: return@IconButton
                        sending = true
                        draft = ""
                        scope.launch {
                            val currentSid = activeSideId
                            if (currentSid == null) {
                                runCatching { store.api.createHubSideQuestion(creds, threadId, q) }
                                    .onSuccess { created ->
                                        activeSideId = created.sideId
                                        activeMessages = created.messages
                                        activeStatus = created.status
                                        items = items + HubSideQuestionItem(
                                            sideId = created.sideId,
                                            title = created.title.ifBlank { q.take(36) },
                                            status = created.status,
                                            messageCount = created.messages.size,
                                            messages = created.messages,
                                        )
                                    }
                                    .onFailure {
                                        if (draft.isBlank()) draft = prevDraft
                                        Toast.makeText(context, it.message ?: "创建侧聊失败", Toast.LENGTH_LONG).show()
                                    }
                            } else {
                                runCatching { store.api.sendHubSideQuestionMessage(creds, threadId, currentSid, q) }
                                    .onSuccess { updated ->
                                        activeMessages = updated.messages
                                        activeStatus = updated.status
                                        syncItemSnapshot(currentSid, updated.status, updated.messages)
                                    }
                                    .onFailure {
                                        if (draft.isBlank()) draft = prevDraft
                                        Toast.makeText(context, it.message ?: "发送失败", Toast.LENGTH_LONG).show()
                                    }
                            }
                            sending = false
                        }
                    },
                    modifier = Modifier.size(32.dp),
                ) {
                    if (sending) {
                        CircularProgressIndicator(strokeWidth = 1.8.dp, modifier = Modifier.size(16.dp))
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "发送追问",
                            tint = if (draft.isNotBlank()) palette.accent else palette.mutedText,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
