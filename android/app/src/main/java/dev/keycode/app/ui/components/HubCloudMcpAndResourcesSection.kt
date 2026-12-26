package dev.keycode.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keycode.app.data.HubCloudMcpCatalog
import dev.keycode.app.data.HubCloudMcpItem
import dev.keycode.app.data.HubMcpResourceInfo
import dev.keycode.app.data.HubMcpResourcePreview
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.util.Locale

/**
 * Milestone 3 · 云端 MCP 市场（99 个官方远端/本地模板）与实时 MCP Resources 浏览器。
 * 统一沿用 Apsis「静墨 · 纸影」Onyx 单色卡片与发丝线边框体系。
 */
@Composable
internal fun HubCloudMcpStoreContent(
    modifier: Modifier,
    catalog: HubCloudMcpCatalog?,
    loading: Boolean,
    errorMsg: String?,
    mutatingIds: Set<String>,
    onRetry: () -> Unit,
    onInstallItem: (HubCloudMcpItem) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    var searchQuery by remember { mutableStateOf("") }
    var kindFilter by remember { mutableStateOf("all") } // "all" | "remote" | "local"

    val items = catalog?.items.orEmpty()
    val filtered = remember(items, searchQuery, kindFilter) {
        val q = searchQuery.trim().lowercase(Locale.US)
        items.filter { item ->
            val kindOk = kindFilter == "all" || item.kind == kindFilter
            val queryOk = q.isEmpty() ||
                item.id.lowercase(Locale.US).contains(q) ||
                item.title.lowercase(Locale.US).contains(q) ||
                item.description.lowercase(Locale.US).contains(q) ||
                item.serverUrl.orEmpty().lowercase(Locale.US).contains(q)
            kindOk && queryOk
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "cloud-mcp-search") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = {
                        Text(
                            "搜索 ${catalog?.totalCount ?: 99} 个官方远端 / 本地 MCP 模板…",
                            fontSize = 12.5.sp,
                            color = palette.mutedText,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = palette.mutedText,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "清除",
                                    tint = palette.mutedText,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.foreground,
                        unfocusedBorderColor = palette.hairline,
                        focusedTextColor = palette.foreground,
                        unfocusedTextColor = palette.foreground,
                        cursorColor = palette.foreground,
                    ),
                    shape = RoundedCornerShape(12.dp),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(
                        Triple("all", "全部", catalog?.totalCount ?: 0),
                        Triple("remote", "远端 HTTPS", catalog?.remoteCount ?: 0),
                        Triple("local", "本地 CLI", catalog?.localCount ?: 0),
                    ).forEach { (id, label, count) ->
                        val active = kindFilter == id
                        Surface(
                            modifier = Modifier.clickable { kindFilter = id },
                            shape = RoundedCornerShape(999.dp),
                            color = if (active) palette.selected else palette.well,
                            border = BorderStroke(
                                width = if (active) 1.dp else 0.75.dp,
                                color = if (active) palette.foreground else palette.hairline,
                            ),
                        ) {
                            Text(
                                text = if (count > 0) "$label $count" else label,
                                fontSize = 11.5.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) palette.foreground else palette.secondaryText,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }
        }

        if (loading && items.isEmpty()) {
            item(key = "cloud-mcp-loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = palette.foreground,
                    )
                }
            }
        } else if (!errorMsg.isNullOrBlank() && items.isEmpty()) {
            item(key = "cloud-mcp-error") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.well,
                    border = BorderStroke(0.75.dp, palette.hairline),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(errorMsg, fontSize = 12.5.sp, color = palette.danger)
                        OutlinedButton(onClick = onRetry) {
                            Text("重试", fontSize = 12.sp, color = palette.foreground)
                        }
                    }
                }
            }
        } else if (catalog != null && !catalog.hubConnected) {
            item(key = "cloud-mcp-offline") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.well,
                    border = BorderStroke(0.75.dp, palette.hairline),
                ) {
                    Text(
                        text = "Antigravity Hub 当前离线，请先在宿主机启动 Hub 后浏览 99 个云端 MCP 模板。",
                        fontSize = 12.5.sp,
                        color = palette.mutedText,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        } else if (filtered.isEmpty()) {
            item(key = "cloud-mcp-empty") {
                Text(
                    text = "没有匹配的云端 MCP 模板。",
                    fontSize = 12.5.sp,
                    color = palette.mutedText,
                    modifier = Modifier.padding(vertical = 20.dp),
                )
            }
        } else {
            items(filtered, key = { it.id }) { item ->
                val busy = "cloud-mcp:${item.id}" in mutatingIds
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = palette.card,
                    border = BorderStroke(0.75.dp, palette.hairline),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = if (item.kind == "remote") Icons.Rounded.Cloud else Icons.Rounded.Terminal,
                                contentDescription = null,
                                tint = palette.secondaryText,
                                modifier = Modifier.size(16.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = if (item.kind == "remote") "远端 HTTPS" else "本地 · ${item.runner ?: "CLI"}",
                                        fontSize = 10.5.sp,
                                        color = palette.mutedText,
                                    )
                                    if (item.requiresOAuth) {
                                        Text(
                                            text = "· 需 OAuth",
                                            fontSize = 10.5.sp,
                                            color = palette.secondaryText,
                                        )
                                    }
                                    if (item.variables.isNotEmpty()) {
                                        Text(
                                            text = "· ${item.variables.size} 项配置",
                                            fontSize = 10.5.sp,
                                            color = palette.secondaryText,
                                        )
                                    }
                                }
                            }
                            if (item.installed) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = palette.well,
                                    border = BorderStroke(0.75.dp, palette.hairline),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = palette.success,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text("已安装", fontSize = 11.sp, color = palette.secondaryText)
                                    }
                                }
                            } else {
                                Button(
                                    onClick = { onInstallItem(item) },
                                    enabled = !busy,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.foreground,
                                        contentColor = palette.canvas,
                                    ),
                                    modifier = Modifier.height(30.dp),
                                ) {
                                    if (busy) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(12.dp),
                                            strokeWidth = 1.6.dp,
                                            color = palette.canvas,
                                        )
                                    } else {
                                        Text("安装", fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }

                        if (item.description.isNotBlank()) {
                            Text(
                                text = item.description,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                                color = palette.secondaryText,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        val endpointLine = item.serverUrl ?: item.commandPreview
                        if (!endpointLine.isNullOrBlank()) {
                            Text(
                                text = endpointLine,
                                fontSize = 10.5.sp,
                                fontFamily = codeFont,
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

/**
 * 安装带变量占位的本地/远端云端 MCP 模板弹窗（对齐 Hub Web `mPd` 变量替换流）。
 */
@Composable
internal fun HubCloudMcpInstallDialog(
    item: HubCloudMcpItem,
    busy: Boolean,
    onConfirm: (Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val values = remember(item.id) {
        mutableStateMapOf<String, String>().apply {
            item.variables.forEach { put(it.key, "") }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = palette.card,
        title = {
            Text(
                text = "配置并安装 ${item.title}",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.foreground,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "请填写该 MCP 模板所需的环境变量或连接参数（留空项将保持空字符串）：",
                    fontSize = 12.sp,
                    color = palette.secondaryText,
                )
                item.variables.forEach { v ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        OutlinedTextField(
                            value = values[v.key].orEmpty(),
                            onValueChange = { values[v.key] = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text(v.title, fontSize = 12.sp) },
                            visualTransformation = if (v.secret) {
                                PasswordVisualTransformation()
                            } else {
                                VisualTransformation.None
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = palette.foreground,
                                unfocusedBorderColor = palette.hairline,
                                focusedTextColor = palette.foreground,
                                unfocusedTextColor = palette.foreground,
                            ),
                            shape = RoundedCornerShape(10.dp),
                        )
                        if (v.description.isNotBlank()) {
                            Text(
                                text = v.description,
                                fontSize = 10.5.sp,
                                color = palette.mutedText,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = { onConfirm(values.toMap()) },
            ) {
                Text(
                    text = if (busy) "安装中…" else "写入并启用",
                    color = palette.foreground,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text("取消", color = palette.mutedText)
            }
        },
    )
}

/**
 * MCP Tab 内嵌的「实时 MCP Resources」折叠浏览卡片。
 * 展示 Hub `ListMcpResources` 返回的全部活资源（如 `skill://`、`ui://`），支持按服务过滤、点击预览与一键引用到对话。
 */
@Composable
internal fun HubMcpResourcesCard(
    resources: List<HubMcpResourceInfo>,
    loading: Boolean,
    hubConnected: Boolean,
    onRefresh: () -> Unit,
    onSelectResource: (HubMcpResourceInfo) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    var expanded by remember { mutableStateOf(false) }
    var filterQuery by remember { mutableStateOf("") }

    val filtered = remember(resources, filterQuery) {
        val q = filterQuery.trim().lowercase(Locale.US)
        if (q.isEmpty()) resources
        else resources.filter {
            it.name.lowercase(Locale.US).contains(q) ||
                it.serverName.lowercase(Locale.US).contains(q) ||
                it.uri.lowercase(Locale.US).contains(q) ||
                it.description.lowercase(Locale.US).contains(q)
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = palette.card,
        border = BorderStroke(0.75.dp, palette.hairline),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Description,
                    contentDescription = null,
                    tint = palette.foreground,
                    modifier = Modifier.size(16.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "可用 MCP 资源 (${resources.size})",
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.foreground,
                    )
                    Text(
                        text = if (!hubConnected) {
                            "Hub 离线"
                        } else if (resources.isEmpty()) {
                            "当前已连接 MCP 未暴露只读资源"
                        } else {
                            "点击展开只读预览或一键引用为对话上下文"
                        },
                        fontSize = 11.sp,
                        color = palette.mutedText,
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = !loading,
                    modifier = Modifier.size(28.dp),
                ) {
                    if (loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 1.8.dp,
                            color = palette.foreground,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "刷新资源",
                            tint = palette.secondaryText,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier.size(18.dp),
                )
            }

            if (expanded) {
                Spacer(modifier = Modifier.height(10.dp))
                if (resources.size > 6) {
                    OutlinedTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        singleLine = true,
                        placeholder = { Text("过滤资源名或 URI…", fontSize = 12.sp, color = palette.mutedText) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.foreground,
                            unfocusedBorderColor = palette.hairline,
                            focusedTextColor = palette.foreground,
                            unfocusedTextColor = palette.foreground,
                        ),
                        shape = RoundedCornerShape(10.dp),
                    )
                }

                if (filtered.isEmpty()) {
                    Text(
                        text = "暂无匹配资源。",
                        fontSize = 12.sp,
                        color = palette.mutedText,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        filtered.take(40).forEach { res ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onSelectResource(res) },
                                shape = RoundedCornerShape(10.dp),
                                color = palette.well,
                                border = BorderStroke(0.75.dp, palette.hairline),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = res.title ?: res.name,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = palette.foreground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = res.serverName.substringBefore('_'),
                                            fontSize = 10.5.sp,
                                            fontFamily = codeFont,
                                            color = palette.mutedText,
                                        )
                                    }
                                    Text(
                                        text = res.uri,
                                        fontSize = 10.5.sp,
                                        fontFamily = codeFont,
                                        color = palette.mutedText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (res.description.isNotBlank()) {
                                        Text(
                                            text = res.description,
                                            fontSize = 11.5.sp,
                                            color = palette.secondaryText,
                                            maxLines = 2,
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
    }
}

/**
 * 单个 MCP Resource 只读预览与一键引用弹窗。
 */
@Composable
internal fun HubMcpResourcePreviewDialog(
    store: KeyCodeStore,
    resource: HubMcpResourceInfo,
    workspacePath: String?,
    onAttachToChat: ((HubMcpResourceInfo) -> Unit)?,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val codeFont = LocalCodeFontFamily.current
    val context = LocalContext.current

    var loading by remember(resource.uri) { mutableStateOf(true) }
    var preview by remember(resource.uri) { mutableStateOf<HubMcpResourcePreview?>(null) }
    var errorMsg by remember(resource.uri) { mutableStateOf<String?>(null) }
    var openInteractiveApp by remember(resource.uri) { mutableStateOf(false) }

    LaunchedEffect(resource.uri, resource.serverName) {
        loading = true
        errorMsg = null
        val creds = store.currentCreds()
        if (creds == null) {
            errorMsg = "连接已断开"
            loading = false
            return@LaunchedEffect
        }
        runCatching {
            store.api.previewHubMcpResource(
                creds = creds,
                serverName = resource.serverName,
                uri = resource.uri,
                name = resource.name,
                cwd = workspacePath,
            )
        }.onSuccess { preview = it }
            .onFailure { errorMsg = it.message ?: "读取资源预览失败" }
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.card,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = resource.title ?: resource.name,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${resource.serverName} · ${resource.mimeType ?: "resource"}",
                    fontSize = 11.sp,
                    fontFamily = codeFont,
                    color = palette.mutedText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = palette.well,
                    border = BorderStroke(0.75.dp, palette.hairline),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Link,
                            contentDescription = null,
                            tint = palette.mutedText,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = resource.uri,
                            fontSize = 11.sp,
                            fontFamily = codeFont,
                            color = palette.secondaryText,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (resource.description.isNotBlank()) {
                    Text(
                        text = resource.description,
                        fontSize = 12.sp,
                        color = palette.secondaryText,
                        lineHeight = 17.sp,
                    )
                }

                HorizontalDivider(thickness = 0.75.dp, color = palette.hairline)

                if (loading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = palette.foreground,
                        )
                    }
                } else if (!errorMsg.isNullOrBlank()) {
                    Text(errorMsg!!, fontSize = 12.sp, color = palette.danger)
                } else {
                    val content = preview?.content
                    if (!content.isNullOrBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = palette.well,
                            border = BorderStroke(0.75.dp, palette.hairline),
                        ) {
                            Text(
                                text = content.take(4500),
                                fontSize = 11.5.sp,
                                fontFamily = codeFont,
                                lineHeight = 16.5.sp,
                                color = palette.foreground,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    } else {
                        Text(
                            text = "该 MCP 资源将在发送消息时由 Hub 实时拉取注入模型上下文；点击下方「引用到对话」即可作为原生 MCP 上下文附件携带。",
                            fontSize = 12.sp,
                            color = palette.mutedText,
                            lineHeight = 17.sp,
                        )
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (resource.isAppUi) {
                    TextButton(
                        onClick = { openInteractiveApp = true },
                    ) {
                        Text(
                            "交互打开",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                        )
                    }
                }
                TextButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("MCP Resource URI", resource.uri))
                        Toast.makeText(context, "已复制资源 URI", Toast.LENGTH_SHORT).show()
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        tint = palette.secondaryText,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("复制 URI", fontSize = 12.sp, color = palette.secondaryText)
                }
                if (onAttachToChat != null) {
                    TextButton(
                        onClick = { onAttachToChat(resource) },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = palette.foreground,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            "引用到对话",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.foreground,
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = palette.mutedText)
            }
        },
    )

    if (openInteractiveApp) {
        dev.keycode.app.ui.screens.HubMcpAppWebViewSheet(
            store = store,
            resource = resource,
            onDismiss = { openInteractiveApp = false },
        )
    }
}
