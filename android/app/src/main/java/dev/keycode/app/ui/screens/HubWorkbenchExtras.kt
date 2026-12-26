package dev.keycode.app.ui.screens

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.keycode.app.data.HubArtifactSnapshotItem
import dev.keycode.app.data.HubChapterTitleItem
import dev.keycode.app.data.HubMcpResourceInfo
import dev.keycode.app.data.HubNativeMemoryItem
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.components.ApsisModalBottomSheet
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

// ── M6.4a: Sandboxed Interactive MCP App WebView Sheet (`ui://`) ──

private class RestrictedMcpAppJsBridge(
    private val store: KeyCodeStore,
    private val serverName: String,
    private val resourceUri: String,
    private val cascadeId: String?,
    private val scope: CoroutineScope,
    private val onStatus: (String) -> Unit,
    private val onEvaluateJs: (String) -> Unit,
) {
    @Suppress("unused")
    @JavascriptInterface
    fun callTool(callbackId: String, toolName: String, argumentsJson: String?) {
        val creds = store.currentCreds()
        if (creds == null) {
            deliverResult(callbackId, ok = false, payload = """{"error":"未连接开发主机"}""")
            return
        }
        onStatus("正在调用 $serverName/$toolName…")
        scope.launch {
            runCatching {
                store.api.callHubMcpAppTool(
                    creds = creds,
                    serverName = serverName,
                    toolName = toolName,
                    argumentsJson = argumentsJson?.takeIf { it.isNotBlank() } ?: "{}",
                    cascadeId = cascadeId,
                    appResourceUri = resourceUri,
                )
            }.onSuccess { res ->
                onStatus("完成：$toolName")
                deliverResult(callbackId, ok = true, payload = res.callToolResultJson)
            }.onFailure { err ->
                onStatus("失败：${err.message ?: "工具调用错误"}")
                deliverResult(callbackId, ok = false, payload = JSONObject.quote(err.message ?: "工具调用失败"))
            }
        }
    }

    private fun deliverResult(callbackId: String, ok: Boolean, payload: String) {
        val safeId = JSONObject.quote(callbackId)
        val safePayload = JSONObject.quote(payload)
        scope.launch(Dispatchers.Main) {
            onEvaluateJs("window.__apsisMcpResolve && window.__apsisMcpResolve($safeId, $ok, $safePayload);")
        }
    }
}

private const val MCP_APP_BRIDGE_SHIM = """
<script>
(function(){
  var pending = {};
  var seq = 0;
  window.__apsisMcpResolve = function(id, ok, raw) {
    var entry = pending[id];
    if (!entry) return;
    delete pending[id];
    try {
      var parsed = typeof raw === 'string' ? JSON.parse(raw) : raw;
      ok ? entry.resolve(parsed) : entry.reject(new Error(typeof parsed === 'string' ? parsed : JSON.stringify(parsed)));
    } catch (e) {
      ok ? entry.resolve(raw) : entry.reject(new Error(String(raw)));
    }
  };
  window.ApsisMcpApp = {
    callTool: function(toolName, args) {
      return new Promise(function(resolve, reject) {
        var id = 'cb_' + (++seq);
        pending[id] = { resolve: resolve, reject: reject };
        if (!window.__apsisMcpNative) { reject(new Error('Bridge unavailable')); return; }
        window.__apsisMcpNative.callTool(id, String(toolName || ''), JSON.stringify(args || {}));
      });
    }
  };
})();
</script>
"""

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun HubMcpAppWebViewSheet(
    store: KeyCodeStore,
    resource: HubMcpResourceInfo,
    cascadeId: String? = null,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val scope = rememberCoroutineScope()
    var html by remember(resource.uri) { mutableStateOf<String?>(null) }
    var loading by remember(resource.uri) { mutableStateOf(true) }
    var errorMsg by remember(resource.uri) { mutableStateOf<String?>(null) }
    var toolStatus by remember(resource.uri) { mutableStateOf("沙箱就绪 · 仅允许调用 ${resource.serverName}") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LaunchedEffect(resource.serverName, resource.uri) {
        val creds = store.currentCreds()
        if (creds == null) {
            errorMsg = "未连接到开发主机"
            loading = false
            return@LaunchedEffect
        }
        loading = true
        runCatching {
            store.api.fetchHubMcpAppResourceHtml(creds, resource.serverName, resource.uri)
        }.onSuccess { res ->
            html = res.html
        }.onFailure { err ->
            errorMsg = err.message ?: "加载交互式 MCP App 失败"
        }
        loading = false
    }

    ApsisModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Widgets, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Column {
                        Text(
                            text = resource.title ?: resource.name,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = toolStatus,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.secondaryText, modifier = Modifier.size(18.dp))
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(bottom = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.well)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp)),
            ) {
                when {
                    loading -> CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp).align(Alignment.Center))
                    errorMsg != null -> Text(errorMsg.orEmpty(), color = palette.danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.Center).padding(16.dp))
                    html.isNullOrBlank() -> Text("该 MCP 资源未返回 HTML 内容。", color = palette.mutedText, style = MaterialTheme.typography.bodySmall, modifier = Modifier.align(Alignment.Center))
                    else -> {
                        val wrappedHtml = remember(html) { "$MCP_APP_BRIDGE_SHIM\n${html.orEmpty()}" }
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = false
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    @Suppress("DEPRECATION")
                                    settings.allowFileAccessFromFileURLs = false
                                    @Suppress("DEPRECATION")
                                    settings.allowUniversalAccessFromFileURLs = false
                                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                            // Sandboxed: prevent top-level navigation to file:// or arbitrary origins
                                            val scheme = request?.url?.scheme?.lowercase()
                                            return scheme != "about" && scheme != "data"
                                        }
                                    }
                                    val bridge = RestrictedMcpAppJsBridge(
                                        store = store,
                                        serverName = resource.serverName,
                                        resourceUri = resource.uri,
                                        cascadeId = cascadeId,
                                        scope = scope,
                                        onStatus = { status ->
                                            scope.launch(Dispatchers.Main) { toolStatus = status }
                                        },
                                        onEvaluateJs = { js ->
                                            webViewRef?.evaluateJavascript(js, null)
                                        },
                                    )
                                    addJavascriptInterface(bridge, "__apsisMcpNative")
                                    webViewRef = this
                                    loadDataWithBaseURL("https://mcp-app.apsis.invalid/", wrappedHtml, "text/html", "UTF-8", null)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

// ── M6.4b: Native Memory CRUD Sheet (`ListNativeMemories` / `Get` / `Put` / `Delete` / `Clear`) ──

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HubNativeMemorySheet(
    store: KeyCodeStore,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var items by remember { mutableStateOf<List<HubNativeMemoryItem>>(emptyList()) }
    var memoryRoot by remember { mutableStateOf<String?>(null) }
    var hubConnected by remember { mutableStateOf(true) }
    var loading by remember { mutableStateOf(true) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    var editingScope by remember { mutableStateOf("global") }
    var editingPath by remember { mutableStateOf<String?>(null) }
    var editingContent by remember { mutableStateOf("") }
    var editingEtag by remember { mutableStateOf<String?>(null) }
    var editingIsNew by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var confirmClearAll by remember { mutableStateOf(false) }

    LaunchedEffect(reloadNonce) {
        val creds = store.currentCreds() ?: return@LaunchedEffect
        loading = true
        runCatching { store.api.fetchHubNativeMemories(creds) }
            .onSuccess { res ->
                hubConnected = res.hubConnected
                memoryRoot = res.memoryRoot
                items = res.items
            }
        loading = false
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Memory, contentDescription = null, tint = palette.accent, modifier = Modifier.size(19.dp))
                    Column {
                        Text(
                            text = "Hub 原生长期记忆库 (${items.size})",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = memoryRoot ?: if (hubConnected) "自动跨会话持久记忆" else "Hub 离线",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row {
                    IconButton(onClick = {
                        editingScope = "global"
                        editingPath = "notes/preference.md"
                        editingContent = "# 偏好记录\n\n"
                        editingEtag = null
                        editingIsNew = true
                    }) {
                        Icon(Icons.Rounded.Add, contentDescription = "新建记忆", tint = palette.foreground, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { reloadNonce++ }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = palette.secondaryText, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.secondaryText, modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (loading) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                }
            } else if (items.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.card)
                            .border(0.75.dp, palette.hairline, RoundedCornerShape(16.dp))
                            .padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.accentSoft),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Memory, contentDescription = null, tint = palette.accent, modifier = Modifier.size(20.dp))
                        }
                        Text(
                            text = if (hubConnected) "原生长期记忆库为空" else "Hub 离线",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = if (hubConnected) {
                                "记录项目约定、编码偏好或架构约束，Antigravity Hub 将在所有会话中自动检索生效。"
                            } else {
                                "宿主机 agy --hub 未运行时无法读取或写入原生记忆。"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                        )
                        if (hubConnected) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.selected)
                                    .border(0.75.dp, palette.border, RoundedCornerShape(10.dp))
                                    .clickable {
                                        editingScope = "global"
                                        editingPath = "notes/preference.md"
                                        editingContent = "# 偏好记录\n\n"
                                        editingEtag = null
                                        editingIsNew = true
                                    }
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, tint = palette.foreground, modifier = Modifier.size(15.dp))
                                Text("新建第一条记忆", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium), color = palette.foreground)
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(items, key = { "${it.scope}:${it.path}" }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                .clickable {
                                    val creds = store.currentCreds() ?: return@clickable
                                    scope.launch {
                                        runCatching { store.api.fetchHubNativeMemoryDetail(creds, item.scope, item.path) }
                                            .onSuccess { d ->
                                                editingScope = d.scope
                                                editingPath = d.path
                                                editingContent = d.content
                                                editingEtag = d.etag
                                                editingIsNew = false
                                            }
                                            .onFailure { Toast.makeText(context, it.message ?: "读取失败", Toast.LENGTH_SHORT).show() }
                                    }
                                }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Icon(Icons.Rounded.Description, contentDescription = null, tint = palette.secondaryText, modifier = Modifier.size(17.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.title, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                                Text(
                                    text = "${item.scope} · ${item.path}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = {
                                    val creds = store.currentCreds() ?: return@IconButton
                                    scope.launch {
                                        runCatching { store.api.deleteHubNativeMemory(creds, item.scope, item.path, item.etag) }
                                            .onSuccess {
                                                Toast.makeText(context, "已删除记忆", Toast.LENGTH_SHORT).show()
                                                reloadNonce++
                                            }
                                            .onFailure { Toast.makeText(context, it.message ?: "删除失败", Toast.LENGTH_SHORT).show() }
                                    }
                                },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除", tint = palette.danger, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                    item(key = "mem-clear") {
                        TextButton(onClick = { confirmClearAll = true }) {
                            Text("清空全部原生记忆", color = palette.danger, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }

    if (editingPath != null) {
        AlertDialog(
            onDismissRequest = { if (!saving) editingPath = null },
            title = { Text(if (editingIsNew) "新建原生记忆" else "编辑原生记忆") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editingPath.orEmpty(),
                        onValueChange = { if (editingIsNew) editingPath = it },
                        enabled = editingIsNew,
                        label = { Text("记忆路径") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = editingContent,
                        onValueChange = { editingContent = it },
                        label = { Text("Markdown 内容") },
                        minLines = 5,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !saving && !editingPath.isNullOrBlank(),
                    onClick = {
                        val creds = store.currentCreds() ?: return@Button
                        val targetPath = editingPath.orEmpty().trim()
                        saving = true
                        scope.launch {
                            runCatching {
                                store.api.putHubNativeMemory(creds, editingScope, targetPath, editingContent, editingEtag)
                            }.onSuccess {
                                Toast.makeText(context, "已保存记忆", Toast.LENGTH_SHORT).show()
                                editingPath = null
                                reloadNonce++
                            }.onFailure {
                                Toast.makeText(context, it.message ?: "保存失败", Toast.LENGTH_LONG).show()
                            }
                            saving = false
                        }
                    },
                ) {
                    Text(if (saving) "保存中…" else "保存")
                }
            },
            dismissButton = {
                TextButton(enabled = !saving, onClick = { editingPath = null }) { Text("取消") }
            },
        )
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text("清空原生记忆库？") },
            text = { Text("将删除宿主机 Hub 中全部长期记忆文件，此操作不可撤销。") },
            confirmButton = {
                Button(
                    onClick = {
                        val creds = store.currentCreds() ?: return@Button
                        confirmClearAll = false
                        scope.launch {
                            runCatching { store.api.clearHubNativeMemories(creds) }
                                .onSuccess {
                                    Toast.makeText(context, "已清空记忆库", Toast.LENGTH_SHORT).show()
                                    reloadNonce++
                                }
                                .onFailure { Toast.makeText(context, it.message ?: "清空失败", Toast.LENGTH_SHORT).show() }
                        }
                    },
                ) { Text("确认清空") }
            },
            dismissButton = { TextButton(onClick = { confirmClearAll = false }) { Text("取消") } },
        )
    }
}

// ── M6.4c: Long-Conversation Chapter Navigator (`GetChapterTitles`) ──

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HubChapterNavigatorSheet(
    store: KeyCodeStore,
    threadId: String,
    onJumpToMessageId: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    var chapters by remember(threadId) { mutableStateOf<List<HubChapterTitleItem>>(emptyList()) }
    var loading by remember(threadId) { mutableStateOf(true) }

    LaunchedEffect(threadId) {
        val creds = store.currentCreds() ?: return@LaunchedEffect
        loading = true
        runCatching { store.api.fetchHubChapters(creds, threadId) }
            .onSuccess { chapters = it.chapters }
        loading = false
    }

    ApsisModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.70f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Text("对话章节目录 (${chapters.size})", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.secondaryText, modifier = Modifier.size(18.dp))
                }
            }

            if (loading) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                }
            } else if (chapters.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("当前会话暂无可索引的对话章节。", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 20.dp),
                ) {
                    items(chapters, key = { it.index }) { ch ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                .clickable(enabled = !ch.messageId.isNullOrBlank()) {
                                    ch.messageId?.let { onJumpToMessageId(it) }
                                    onDismiss()
                                }
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(palette.accentSoft)
                                    .padding(horizontal = 7.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    text = "#${ch.index}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = LocalCodeFontFamily.current,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = palette.accent,
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                val displayTitle = if (ch.title.length >= 45 && !ch.title.endsWith("…")) "${ch.title.trimEnd()}…" else ch.title
                                Text(displayTitle, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (ch.preview.isNotBlank() && ch.preview != ch.title) {
                                    Text(ch.preview, style = MaterialTheme.typography.labelSmall, color = palette.mutedText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "跳转",
                                tint = palette.mutedText,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ── M6.4d: Hub Artifact Snapshots History Sheet (`GetArtifactSnapshots`) ──

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HubArtifactSnapshotsSheet(
    store: KeyCodeStore,
    threadId: String,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    var snapshots by remember(threadId) { mutableStateOf<List<HubArtifactSnapshotItem>>(emptyList()) }
    var loading by remember(threadId) { mutableStateOf(true) }

    LaunchedEffect(threadId) {
        val creds = store.currentCreds() ?: return@LaunchedEffect
        loading = true
        runCatching { store.api.fetchHubArtifactSnapshots(creds, threadId) }
            .onSuccess { snapshots = it.snapshots }
        loading = false
    }

    ApsisModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.72f)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Icon(Icons.Rounded.History, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Text("Hub 产物快照历史 (${snapshots.size})", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.secondaryText, modifier = Modifier.size(18.dp))
                }
            }

            if (loading) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
                }
            } else if (snapshots.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("当前会话尚未生成 Hub 产物快照。", style = MaterialTheme.typography.bodySmall, color = palette.mutedText)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 20.dp),
                ) {
                    items(snapshots, key = { it.id }) { snap ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.card)
                                .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(snap.name, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = palette.foreground)
                                snap.stepIndex?.let { idx ->
                                    Text("步骤 #$idx", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                                }
                            }
                            if (snap.uri.isNotBlank()) {
                                Text(
                                    text = snap.uri,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current, fontSize = 10.5.sp),
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (!snap.contentPreview.isNullOrBlank()) {
                                Text(
                                    text = snap.contentPreview,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.secondaryText,
                                    maxLines = 4,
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
