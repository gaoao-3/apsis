package dev.keycode.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import dev.keycode.app.data.AgyPluginInfo
import dev.keycode.app.data.AgyStorageReclaimPolicy
import dev.keycode.app.data.AgyStorageReclaimRunResult
import dev.keycode.app.data.HubCustomMarketplaceInfo
import dev.keycode.app.data.HubMarketplaceCatalog
import dev.keycode.app.data.HubMarketplaceItem
import dev.keycode.app.data.HubMarketplaceItemDetail
import dev.keycode.app.data.HubPermissionsState
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.ui.theme.KeyCodePalette
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import java.util.Locale

private val MARKETPLACE_CATEGORY_ZH = mapOf(
    "google-workspace" to "Google 办公",
    "build-with-google" to "Google 开发",
    "developer-tools" to "开发工具",
    "cloud-hosting-deployment" to "云部署",
    "productivity-project-management" to "效率协作",
    "design-creative-media" to "设计创意",
    "business" to "商业办公",
    "science" to "科研计算",
    "robotics" to "机器人硬件",
    "more" to "更多",
)

internal fun formatMarketplaceCategoryLabel(id: String, fallback: String): String =
    MARKETPLACE_CATEGORY_ZH[id] ?: fallback

internal fun filterMarketplaceItems(
    items: List<HubMarketplaceItem>,
    selectedCategory: String?, // null = all, "__featured__" = featured, "__installed__" = installed, else group id
    query: String,
): List<HubMarketplaceItem> {
    val q = query.trim().lowercase(Locale.US)
    return items.filter { item ->
        val catOk = when (selectedCategory) {
            null -> true
            "__featured__" -> item.featured
            "__installed__" -> item.installed
            else -> selectedCategory in item.categoryIds
        }
        val qOk = q.isEmpty() ||
            item.displayName.lowercase(Locale.US).contains(q) ||
            item.description.lowercase(Locale.US).contains(q) ||
            item.id.lowercase(Locale.US).contains(q) ||
            item.author.orEmpty().lowercase(Locale.US).contains(q)
        catOk && qOk
    }
}

@Composable
internal fun HubPluginLogoBox(
    logoUrl: String?,
    fallbackName: String,
    size: Dp = 36.dp,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(palette.well)
            .border(0.75.dp, palette.hairline, shape),
        contentAlignment = Alignment.Center,
    ) {
        val letter = fallbackName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "P"
        Text(
            text = letter,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = palette.secondaryText,
        )
        if (!logoUrl.isNullOrBlank()) {
            AsyncImage(
                model = logoUrl,
                contentDescription = fallbackName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(size - 10.dp)
                    .clip(RoundedCornerShape(6.dp)),
            )
        }
    }
}

@Composable
internal fun HubMarketplaceTabContent(
    modifier: Modifier,
    catalog: HubMarketplaceCatalog?,
    loading: Boolean,
    errorMsg: String?,
    mutatingIds: Set<String>,
    onRetry: () -> Unit,
    onInstallOrUpgrade: (HubMarketplaceItem) -> Unit,
    onOpenDetail: (HubMarketplaceItem) -> Unit,
    onOpenCustomMarketplaces: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<String?>(null) }

    when {
        loading && catalog == null -> {
            Box(
                modifier = modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                    Text(
                        text = "正在加载 Antigravity 官方插件商店…",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                }
            }
            return
        }

        errorMsg != null && catalog == null -> {
            Box(
                modifier = modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = errorMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.danger,
                    )
                    HubTonalMiniButton(label = "重试", emphasized = false, onClick = onRetry)
                }
            }
            return
        }

        catalog != null && !catalog.hubConnected -> {
            Box(
                modifier = modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 24.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Storefront,
                        contentDescription = null,
                        tint = palette.mutedText,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        text = "未连接到本机 Antigravity Hub",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.foreground,
                    )
                    Text(
                        text = "请在宿主机运行 `agy --hub` 后点击刷新，即可浏览和一键安装 111 个官方及自定义市场插件。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                    HubTonalMiniButton(label = "重新检测", emphasized = true, onClick = onRetry)
                }
            }
            return
        }
    }

    val safeCatalog = catalog ?: return
    val filtered = remember(safeCatalog.items, selectedCategory, searchQuery) {
        filterMarketplaceItems(safeCatalog.items, selectedCategory, searchQuery)
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 顶部状态与自定义市场入口
        item(key = "mp-header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "官方与合作商店 · ${filtered.size}/${safeCatalog.totalCount}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = palette.mutedText,
                )
                val customCount = safeCatalog.customMarketplaces.size
                HubTonalMiniButton(
                    label = if (customCount > 0) "自定义市场 ($customCount)" else "+ 自定义市场",
                    emphasized = false,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onOpenCustomMarketplaces()
                    },
                )
            }
        }

        // 极简发丝线搜索栏
        item(key = "mp-search") {
            val shape = RoundedCornerShape(11.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(palette.well)
                    .border(0.75.dp, palette.hairline, shape)
                    .padding(horizontal = 11.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = palette.mutedText,
                    modifier = Modifier.size(16.dp),
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "搜索 111 个官方插件（如 Context7、Firebase、Linear）…",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.mutedText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(color = palette.foreground),
                        cursorBrush = SolidColor(palette.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "清除",
                        tint = palette.mutedText,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { searchQuery = "" },
                    )
                }
            }
        }

        // 分类筛选横排（静墨低对比选中态）
        item(key = "mp-categories") {
            val pills = buildList<Pair<String?, String>> {
                add(null to "全部")
                if (safeCatalog.featuredIds.isNotEmpty()) add("__featured__" to "精选")
                val installedCnt = safeCatalog.items.count { it.installed }
                if (installedCnt > 0) add("__installed__" to "已安装 $installedCnt")
                safeCatalog.groups.forEach { g ->
                    add(g.id to "${formatMarketplaceCategoryLabel(g.id, g.displayName)} ${g.count}")
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                pills.forEach { (catKey, label) ->
                    val active = selectedCategory == catKey
                    val shape = RoundedCornerShape(999.dp)
                    Box(
                        modifier = Modifier
                            .clip(shape)
                            .background(if (active) palette.selected else palette.well)
                            .border(0.75.dp, if (active) palette.border else palette.hairline, shape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                selectedCategory = catKey
                            }
                            .padding(horizontal = 11.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                fontFeatureSettings = "tnum",
                            ),
                            color = if (active) palette.foreground else palette.secondaryText,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "mp-empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.card)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(14.dp))
                        .padding(20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "未找到匹配的插件",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.mutedText,
                    )
                }
            }
        } else {
            items(filtered, key = { it.id }) { item ->
                val busy = item.id in mutatingIds
                val cardShape = RoundedCornerShape(14.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(palette.card)
                        .border(0.75.dp, palette.hairline, cardShape)
                        .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onOpenDetail(item)
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    HubPluginLogoBox(
                        logoUrl = item.logoUrl,
                        fallbackName = item.displayName,
                        size = 38.dp,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = item.displayName,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 14.sp,
                                ),
                                color = palette.foreground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (item.featured) {
                                HubMicroBadge("精选", palette.foreground)
                            } else if (item.marketplace.contains("official", ignoreCase = true)) {
                                HubMicroBadge("官方", palette.secondaryText)
                            }
                            if (item.requiresOAuthHint) {
                                HubMicroBadge("OAuth", palette.mutedText)
                            }
                        }
                        if (item.description.isNotBlank()) {
                            Text(
                                text = item.description,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                ),
                                color = palette.mutedText,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val metaLine = buildList {
                            item.version?.takeIf { it.isNotBlank() }?.let { add("v$it") }
                            item.author?.takeIf { it.isNotBlank() }?.let { add(it) }
                        }.joinToString(" · ")
                        if (metaLine.isNotBlank()) {
                            Text(
                                text = metaLine,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = palette.mutedText.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    when {
                        busy -> {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        }

                        item.updateAvailable -> {
                            HubTonalMiniButton(
                                label = "升级",
                                emphasized = true,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onInstallOrUpgrade(item)
                                },
                            )
                        }

                        item.installed -> {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(palette.well)
                                    .border(0.75.dp, palette.hairline, RoundedCornerShape(999.dp))
                                    .padding(horizontal = 9.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = palette.success,
                                    modifier = Modifier.size(12.dp),
                                )
                                Text(
                                    text = "已装",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = palette.secondaryText,
                                )
                            }
                        }

                        else -> {
                            HubTonalMiniButton(
                                label = "安装",
                                emphasized = true,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onInstallOrUpgrade(item)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun HubMarketplaceDetailSheet(
    store: KeyCodeStore,
    item: HubMarketplaceItem,
    busy: Boolean,
    onInstallOrUpgrade: (HubMarketplaceItem) -> Unit,
    onUninstall: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var detail by remember(item.id) { mutableStateOf<HubMarketplaceItemDetail?>(null) }
    var loading by remember(item.id) { mutableStateOf(true) }

    LaunchedEffect(item.id) {
        loading = true
        val creds = store.currentCreds()
        if (creds != null) {
            runCatching { store.api.fetchHubMarketplaceItem(creds, item.id) }
                .onSuccess { detail = it }
        }
        loading = false
    }

    val effective = detail?.item ?: item

    ApsisModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HubPluginLogoBox(
                    logoUrl = effective.logoUrl,
                    fallbackName = effective.displayName,
                    size = 46.dp,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = effective.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    val sub = buildList {
                        effective.version?.takeIf { it.isNotBlank() }?.let { add("v$it") }
                        effective.author?.takeIf { it.isNotBlank() }?.let { add(it) }
                        add(if (effective.marketplace.contains("official", ignoreCase = true)) "官方源" else "合作源")
                    }.joinToString(" · ")
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = palette.mutedText,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.mutedText)
                }
            }

            if (effective.description.isNotBlank()) {
                Text(
                    text = effective.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.foreground,
                )
            }

            if (effective.requiresOAuthHint) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.well)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                        .padding(11.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = palette.secondaryText,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "此插件涉及云端账号 OAuth 授权。安装后若需登录，请按 agy --hub 官方授权码流程在浏览器打开登录链接并粘贴一次性授权码完成绑定。",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }
            }

            if ((detail?.sidecarsCount ?: 0) > 0) {
                Text(
                    text = "注：此插件包含 ${detail?.sidecarsCount} 个 Sidecar 组件；根据官方文档，agy --hub 模式仅运行其技能与 MCP 工具，不启动桌面端 Sidecar 面板。",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
            }

            // 链接行
            val links = listOfNotNull(
                effective.homepage?.takeIf { it.startsWith("http") }?.let { "主页" to it },
                effective.repository?.takeIf { it.startsWith("http") }?.let { "源码仓库" to it },
            )
            if (links.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    links.forEach { (label, url) ->
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(palette.well)
                                .border(0.75.dp, palette.hairline, RoundedCornerShape(999.dp))
                                .clickable {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    }.onFailure {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText(label, url))
                                        Toast.makeText(context, "已复制链接：$url", Toast.LENGTH_SHORT).show()
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = palette.secondaryText, modifier = Modifier.size(13.dp))
                            Text(label, style = MaterialTheme.typography.labelSmall, color = palette.foreground)
                        }
                    }
                }
            }

            // 已安装扩展内容（技能 / MCP / README）
            if (loading) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                    Text("正在拉取详情…", style = MaterialTheme.typography.labelSmall, color = palette.mutedText)
                }
            } else if (detail != null) {
                val d = detail!!
                if (d.skills.isNotEmpty() || d.mcpServers.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        d.skills.take(12).forEach { sk -> HubMicroBadge("技能 $sk", palette.secondaryText) }
                        d.mcpServers.forEach { m -> HubMicroBadge("MCP $m", palette.secondaryText) }
                    }
                }
                if (!d.readme.isNullOrBlank()) {
                    HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
                    Text(
                        text = "插件说明（README）",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.mutedText,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.well)
                            .border(0.75.dp, palette.hairline, RoundedCornerShape(12.dp))
                            .padding(12.dp),
                    ) {
                        MarkdownView(text = d.readme)
                    }
                }
            }

            // 底部操作按钮
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (effective.installed && !effective.isBuiltin) {
                    val pluginKey = effective.installedPluginName ?: effective.id.substringAfterLast('/')
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.dangerSoft)
                            .border(0.75.dp, palette.danger.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                            .clickable(enabled = !busy) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onUninstall(pluginKey)
                            }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (busy) "处理中…" else "卸载插件",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                            color = palette.danger,
                        )
                    }
                }
                if (!effective.installed || effective.updateAvailable) {
                    Box(
                        modifier = Modifier
                            .weight(1.4f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.selected)
                            .border(0.75.dp, palette.border, RoundedCornerShape(12.dp))
                            .clickable(enabled = !busy) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onInstallOrUpgrade(effective)
                            }
                            .padding(vertical = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = when {
                                busy -> "正在安装…"
                                effective.updateAvailable -> "升级至 v${effective.latestVersion ?: "最新版"}"
                                else -> "一键安装插件"
                            },
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun HubPluginReadmeDialog(
    plugin: AgyPluginInfo,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.82f)
                .apsisSheetCard(accentBorder = palette.hairline)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                HubPluginLogoBox(
                    logoUrl = plugin.logoUrl,
                    fallbackName = plugin.displayName ?: plugin.name,
                    size = 34.dp,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = plugin.displayName ?: plugin.name,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildList {
                            if (plugin.version.isNotBlank()) add("v${plugin.version}")
                            if (plugin.isBuiltin) add("内置插件")
                        }.joinToString(" · ").ifBlank { plugin.name },
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.mutedText,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.mutedText)
                }
            }
            HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                MarkdownView(text = plugin.readme ?: plugin.description ?: "暂无说明文档")
            }
        }
    }
}

@Composable
internal fun HubCustomMarketplacesDialog(
    marketplaces: List<HubCustomMarketplaceInfo>,
    busy: Boolean,
    onAdd: (source: String, gitRef: String, autoSync: Boolean) -> Unit,
    onSync: (name: String) -> Unit,
    onRemove: (name: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    var sourceDraft by remember { mutableStateOf("") }
    var gitRefDraft by remember { mutableStateOf("") }
    var autoSyncDraft by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("自定义插件市场源") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "添加自定义 Git 仓库作为插件市场源，添加后将出现在「插件商店」列表中。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
                if (marketplaces.isNotEmpty()) {
                    marketplaces.forEach { mp ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.well)
                                .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = mp.name,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.foreground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = mp.source.ifBlank { "${mp.pluginCount} 个插件" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.mutedText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(
                                onClick = { onSync(mp.name) },
                                enabled = !busy,
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(Icons.Rounded.Sync, contentDescription = "同步", tint = palette.secondaryText, modifier = Modifier.size(16.dp))
                            }
                            IconButton(
                                onClick = { onRemove(mp.name) },
                                enabled = !busy,
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "移除", tint = palette.danger, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = sourceDraft,
                    onValueChange = { sourceDraft = it },
                    label = { Text("Git 仓库 URL 或本地路径") },
                    placeholder = { Text("https://github.com/org/plugins.git") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = gitRefDraft,
                    onValueChange = { gitRefDraft = it },
                    label = { Text("分支 / Tag（可选）") },
                    placeholder = { Text("main") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("自动同步上游更新", style = MaterialTheme.typography.bodySmall, color = palette.foreground)
                    Switch(
                        checked = autoSyncDraft,
                        onCheckedChange = { autoSyncDraft = it },
                        colors = onyxSwitchColors(palette),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && sourceDraft.isNotBlank(),
                onClick = {
                    onAdd(sourceDraft.trim(), gitRefDraft.trim(), autoSyncDraft)
                    sourceDraft = ""
                    gitRefDraft = ""
                },
            ) {
                Text(if (busy) "添加中…" else "添加源")
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text("关闭")
            }
        },
    )
}

@Composable
internal fun HubPermissionsSectionCard(
    permissions: HubPermissionsState?,
    loading: Boolean,
    updating: Boolean,
    onSelectPreset: (String) -> Unit,
    onRevokeGrant: (grantId: String, pluginName: String) -> Unit,
    onRefresh: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val cardShape = RoundedCornerShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(palette.card)
            .border(0.75.dp, palette.hairline, cardShape)
            .padding(14.dp),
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
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = palette.secondaryText,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Hub 全局权限策略",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val connected = permissions?.hubConnected == true
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(if (connected) palette.success else palette.mutedText),
                )
                Text(
                    text = if (connected) "Hub 直连" else "Hub 离线",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.mutedText,
                )
                if (loading || updating) {
                    CircularProgressIndicator(strokeWidth = 1.8.dp, modifier = Modifier.size(13.dp))
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "刷新权限",
                        tint = palette.mutedText,
                        modifier = Modifier
                            .size(15.dp)
                            .clickable(onClick = onRefresh),
                    )
                }
            }
        }

        if (permissions == null || !permissions.hubConnected) {
            Text(
                text = "宿主机 `agy --hub` 未运行时无法读取或修改全局权限预设。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
            )
            return
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            permissions.availablePresets.forEach { preset ->
                val selected = permissions.globalPreset == preset.id
                val rowShape = RoundedCornerShape(11.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(rowShape)
                        .background(if (selected) palette.selected else palette.well)
                        .border(0.75.dp, if (selected) palette.border else palette.hairline, rowShape)
                        .clickable(enabled = !updating && !selected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectPreset(preset.id)
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.5.dp)) {
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = palette.foreground,
                        )
                        Text(
                            text = preset.description,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = palette.mutedText,
                        )
                    }
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "当前生效",
                            tint = palette.foreground,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = palette.hairline, thickness = 0.75.dp)

        Text(
            text = "插件权限授权审计（${permissions.pluginGrants.size}）",
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = FontWeight.Medium,
                fontFeatureSettings = "tnum",
            ),
            color = palette.mutedText,
        )
        if (permissions.pluginGrants.isEmpty()) {
            Text(
                text = "当前暂无已授予的插件持久权限。",
                style = MaterialTheme.typography.bodySmall,
                color = palette.mutedText,
            )
        } else {
            permissions.pluginGrants.forEach { grant ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.well)
                        .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = grant.pluginName,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.foreground,
                        )
                        Text(
                            text = grant.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.mutedText,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "撤销",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = palette.danger,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.dangerSoft)
                            .clickable(enabled = !updating) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onRevokeGrant(grant.id, grant.pluginName)
                            }
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun HubTonalMiniButton(
    label: String,
    emphasized: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (emphasized) palette.selected else palette.well)
            .border(0.75.dp, if (emphasized) palette.border else palette.hairline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (emphasized) palette.foreground else palette.secondaryText,
            maxLines = 1,
        )
    }
}

@Composable
internal fun HubMicroBadge(
    text: String,
    tint: Color,
) {
    val palette = LocalKeyCodePalette.current
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum",
        ),
        color = tint,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(palette.well)
            .border(0.6.dp, palette.hairline, RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
    )
}

@Composable
internal fun onyxSwitchColors(palette: KeyCodePalette): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = palette.foreground,
    checkedTrackColor = palette.selected,
    checkedBorderColor = palette.foreground.copy(alpha = 0.28f),
    uncheckedThumbColor = palette.mutedText,
    uncheckedTrackColor = palette.well,
    uncheckedBorderColor = palette.hairline,
    disabledCheckedThumbColor = palette.mutedText,
    disabledCheckedTrackColor = palette.well,
    disabledUncheckedThumbColor = palette.mutedText.copy(alpha = 0.5f),
    disabledUncheckedTrackColor = palette.well,
)

internal fun formatReclaimIntervalLabel(hours: Int): String =
    when {
        hours < 24 -> "每 ${hours} 时"
        hours % 24 == 0 -> if (hours == 24) "每天" else "每 ${hours / 24} 天"
        else -> "每 ${hours} 时"
    }

internal fun formatReclaimModeLabel(mode: String): String =
    when (mode) {
        "compact" -> "仅压缩"
        "clean" -> "深度清理"
        else -> "压缩+清理"
    }

private fun formatReclaimBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
        safe >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
        safe >= 1024L -> String.format(Locale.US, "%.0f KB", safe / 1024.0)
        else -> "$safe B"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgyStorageReclaimCard(
    policy: AgyStorageReclaimPolicy,
    saving: Boolean,
    running: Boolean,
    result: AgyStorageReclaimRunResult?,
    onUpdatePolicy: (AgyStorageReclaimPolicy) -> Unit,
    onDryRun: () -> Unit,
    onRequestRunNow: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val haptic = LocalHapticFeedback.current
    val cardShape = RoundedCornerShape(16.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(palette.card)
            .border(0.75.dp, palette.hairline, cardShape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        // Header + 自动回收总开关
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = null,
                        tint = palette.secondaryText,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "旧会话自动回收",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    if (saving) {
                        CircularProgressIndicator(
                            strokeWidth = 1.6.dp,
                            color = palette.foreground,
                            modifier = Modifier.size(12.dp),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (policy.enabled) palette.success else palette.mutedText),
                    )
                    Text(
                        text = if (policy.enabled) {
                            "已开启 · ${formatReclaimIntervalLabel(policy.intervalHours)}巡检 · ${formatReclaimModeLabel(policy.mode)}"
                        } else {
                            "未开启自动巡检 · 可先预演或手动立即回收"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontFeatureSettings = "tnum",
                        ),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Switch(
                checked = policy.enabled,
                onCheckedChange = { checked ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onUpdatePolicy(policy.copy(enabled = checked))
                },
                enabled = !saving && !running,
                colors = onyxSwitchColors(palette),
            )
        }

        // 上次执行记录（有历史记录时显示）
        policy.lastRunSummary?.takeIf { it.isNotBlank() }?.let { lastSummary ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.well)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (policy.lastRunStatus == "error") palette.danger else palette.success),
                )
                Text(
                    text = buildString {
                        append("上次：")
                        append(lastSummary)
                        policy.lastRunAt?.take(10)?.let { append(" · $it") }
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontFeatureSettings = "tnum",
                    ),
                    color = palette.secondaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 策略参数组（单色 Onyx 胶囊）
        ReclaimOptionRow(
            label = "回收策略",
            options = listOf(
                "compact" to "仅压缩",
                "clean" to "深度清理",
                "compact_and_clean" to "压缩+清理",
            ),
            selectedValue = policy.mode,
            enabled = !saving && !running,
            onSelect = { mode ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onUpdatePolicy(policy.copy(mode = mode))
            },
        )

        ReclaimOptionRow(
            label = "过期天数",
            options = listOf(7 to "7天", 14 to "14天", 30 to "30天", 60 to "60天"),
            selectedValue = policy.maxAgeDays,
            enabled = !saving && !running,
            onSelect = { days ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onUpdatePolicy(policy.copy(maxAgeDays = days))
            },
        )

        ReclaimOptionRow(
            label = "保留最近",
            options = listOf(10 to "10个", 20 to "20个", 50 to "50个"),
            selectedValue = policy.keepRecentCount,
            enabled = !saving && !running,
            onSelect = { keep ->
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onUpdatePolicy(policy.copy(keepRecentCount = keep))
            },
        )

        if (policy.enabled) {
            ReclaimOptionRow(
                label = "巡检周期",
                options = listOf(12 to "12时", 24 to "每天", 72 to "3天", 168 to "7天"),
                selectedValue = policy.intervalHours,
                enabled = !saving && !running,
                onSelect = { hours ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onUpdatePolicy(policy.copy(intervalHours = hours))
                },
            )
        }

        Text(
            text = "自动保护运行中与已置顶会话，仅回收本地运行态 .db / brain 缓存，Apsis 聊天记录完整保留。",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, lineHeight = 15.sp),
            color = palette.mutedText,
        )

        // 预演回收 & 立即回收按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(palette.well)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(11.dp))
                    .clickable(enabled = !running) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onDryRun()
                    }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (running) "执行中…" else "预演回收",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = palette.secondaryText,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(11.dp))
                    .background(palette.selected)
                    .border(0.75.dp, palette.foreground.copy(alpha = 0.22f), RoundedCornerShape(11.dp))
                    .clickable(enabled = !running) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onRequestRunNow()
                    }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (running) "回收中…" else "立即回收",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
            }
        }

        // 预演 / 执行结果回执
        if (result != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .background(palette.well)
                    .border(0.75.dp, palette.hairline, RoundedCornerShape(11.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = (if (result.dryRun) "预演结果：" else "已完成：") + result.summary,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum",
                        lineHeight = 16.sp,
                    ),
                    color = palette.foreground,
                )
                if (result.sampleItems.isNotEmpty()) {
                    result.sampleItems.take(5).forEach { cand ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = cand.title.ifBlank { cand.id.take(10) },
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = palette.secondaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = formatReclaimBytes(cand.sizeBytes),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontFeatureSettings = "tnum",
                                ),
                                color = palette.mutedText,
                            )
                        }
                    }
                    if (result.sampleItems.size > 5) {
                        Text(
                            text = "…等共 ${result.matchedMainCount + result.orphanBrainCount} 项",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontFeatureSettings = "tnum",
                            ),
                            color = palette.mutedText,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> ReclaimOptionRow(
    label: String,
    options: List<Pair<T, String>>,
    selectedValue: T,
    enabled: Boolean,
    onSelect: (T) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = palette.mutedText,
            modifier = Modifier.width(52.dp),
        )
        FlowRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            options.forEach { (value, text) ->
                val selected = value == selectedValue
                val shape = RoundedCornerShape(8.dp)
                Box(
                    modifier = Modifier
                        .clip(shape)
                        .background(if (selected) palette.selected else palette.well)
                        .border(
                            0.75.dp,
                            if (selected) palette.foreground.copy(alpha = 0.24f) else palette.hairline,
                            shape,
                        )
                        .clickable(enabled = enabled) { onSelect(value) }
                        .padding(horizontal = 9.dp, vertical = 4.5.dp),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            fontFeatureSettings = "tnum",
                        ),
                        color = if (selected) palette.foreground else palette.secondaryText,
                    )
                }
            }
        }
    }
}
