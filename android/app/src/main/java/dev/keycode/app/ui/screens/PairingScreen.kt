package dev.keycode.app.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import dev.keycode.app.BuildConfig
import dev.keycode.app.data.ConnectionCredentials
import dev.keycode.app.data.KeyCodeStore
import dev.keycode.app.data.ThemeMode
import dev.keycode.app.data.TsnetTunnel
import dev.keycode.app.ui.components.ApsisModalBottomSheet
import dev.keycode.app.ui.components.EditorialHairline
import dev.keycode.app.ui.components.EditorialNavigationRow
import dev.keycode.app.ui.components.EditorialSegmentedControl
import dev.keycode.app.ui.components.LocalLiquidBackdrop
import dev.keycode.app.ui.components.StatusDot
import dev.keycode.app.ui.components.TsnetTunnelCard
import dev.keycode.app.ui.components.apsisSheetCard
import dev.keycode.app.ui.components.hostDisplayName
import dev.keycode.app.ui.components.liquidGlassPill
import dev.keycode.app.ui.components.resolveHostBadgeColor
import dev.keycode.app.ui.components.springPress
import dev.keycode.app.ui.theme.LocalCodeFontFamily
import dev.keycode.app.ui.theme.LocalKeyCodePalette
import dev.keycode.app.ui.theme.MotionTokens
import kotlinx.coroutines.launch

private const val MODE_QUICK = 0
private const val MODE_MANUAL = 1
private const val MODE_APPROVAL = 2

private data class ProbeSuccessInfo(
    val hostname: String,
    val version: String,
    val latencyMs: Long,
)

@Composable
fun PairingScreen(
    store: KeyCodeStore,
    initialUrl: String = "",
    initialCode: String = "",
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val state by store.state.collectAsState()
    val palette = LocalKeyCodePalette.current
    val dark = palette.canvas.luminance() < 0.18f

    var mode by remember {
        mutableIntStateOf(if (initialUrl.isNotBlank() || initialCode.isNotBlank()) MODE_MANUAL else MODE_QUICK)
    }
    var hostUrl by remember { mutableStateOf(initialUrl.trim()) }
    var code by remember { mutableStateOf(initialCode.trim().uppercase()) }
    var discoveredCandidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var prefillNotice by remember {
        mutableStateOf(
            if (initialUrl.isNotBlank() || initialCode.isNotBlank()) "已从配对深链自动填入地址与配对码" else null,
        )
    }
    var probing by remember { mutableStateOf(false) }
    var probeSuccess by remember { mutableStateOf<ProbeSuccessInfo?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var connecting by remember { mutableStateOf(false) }
    var showGuideSheet by remember { mutableStateOf(false) }

    val savedHosts = remember(state.preferences.savedHosts) {
        state.preferences.savedHosts.filter { it.baseUrl.isNotBlank() && it.accessToken.isNotBlank() }
    }

    LaunchedEffect(initialUrl, initialCode) {
        if (initialUrl.isNotBlank() || initialCode.isNotBlank()) {
            if (initialUrl.isNotBlank()) hostUrl = initialUrl.trim()
            if (initialCode.isNotBlank()) code = initialCode.trim().uppercase()
            prefillNotice = "已从配对深链自动填入地址与配对码"
            probeSuccess = null
            errorMsg = null
            mode = MODE_MANUAL
        }
    }

    fun clearFeedback() {
        probeSuccess = null
        errorMsg = null
    }

    fun applyParsedSnippet(
        parsed: ParsedPairingSnippet,
        autoSwitchToManual: Boolean,
        fromDeepLinkLabel: Boolean = false,
    ): Boolean {
        if (parsed.source == PairingParseSource.NONE) return false
        if (parsed.candidateUrls.isNotEmpty()) {
            discoveredCandidates = (parsed.candidateUrls + discoveredCandidates).distinct().take(6)
        }
        when (parsed.source) {
            PairingParseSource.DEEP_LINK -> {
                parsed.url?.let { hostUrl = it }
                parsed.code?.let { code = it }
                prefillNotice = if (fromDeepLinkLabel) {
                    "已从二维码识别配对信息"
                } else {
                    "已从剪贴板识别 apsis:// 配对链接"
                }
            }
            PairingParseSource.TERMINAL_OUTPUT -> {
                parsed.url?.let { hostUrl = it }
                parsed.code?.let { code = it }
                prefillNotice = "已从终端输出提取地址与配对码"
            }
            PairingParseSource.URL_ONLY -> {
                parsed.url?.let { hostUrl = it }
                prefillNotice = "已填入服务器地址，请补充一次性配对码"
            }
            PairingParseSource.CODE_ONLY -> {
                parsed.code?.let { code = it }
                prefillNotice = "已填入配对码，请补充服务器地址"
            }
            PairingParseSource.NONE -> Unit
        }
        clearFeedback()
        if (autoSwitchToManual) mode = MODE_MANUAL
        return true
    }

    fun submitPair(targetUrl: String, targetCode: String) {
        val normalizedUrl = PairingInputHelper.normalizeHostUrl(targetUrl)
        val cleanCode = targetCode.trim().uppercase()
        if (normalizedUrl.isBlank() || cleanCode.isBlank()) {
            errorMsg = "请填写服务器地址和一次性配对码"
            mode = MODE_MANUAL
            return
        }
        hostUrl = normalizedUrl
        code = cleanCode
        scope.launch {
            connecting = true
            clearFeedback()
            val res = store.pairWithHost(normalizedUrl, cleanCode)
            connecting = false
            res.onFailure {
                errorMsg = it.message ?: "配对失败，请核对地址与配对码"
                mode = MODE_MANUAL
            }
        }
    }

    fun probeCurrentHost() {
        val normalizedUrl = PairingInputHelper.normalizeHostUrl(hostUrl)
        if (normalizedUrl.isBlank()) {
            errorMsg = "请先填写服务器地址再测试连通性"
            return
        }
        hostUrl = normalizedUrl
        scope.launch {
            probing = true
            clearFeedback()
            val started = SystemClock.elapsedRealtime()
            runCatching { store.api.probeHealth(normalizedUrl) }
                .onSuccess { health ->
                    val rtt = (SystemClock.elapsedRealtime() - started).coerceAtLeast(1L)
                    probeSuccess = ProbeSuccessInfo(
                        hostname = health.hostname.ifBlank { PairingInputHelper.extractHost(normalizedUrl) },
                        version = health.version.ifBlank { "unknown" },
                        latencyMs = rtt,
                    )
                    if (health.urls.isNotEmpty()) {
                        discoveredCandidates = (health.urls.map { PairingInputHelper.normalizeHostUrl(it) } + discoveredCandidates)
                            .filter { it.isNotBlank() }
                            .distinct()
                            .take(6)
                    }
                }
                .onFailure {
                    errorMsg = "无法连接主机：${it.message ?: "请检查地址与网络"}"
                }
            probing = false
        }
    }

    fun copyCommand(label: String, text: String) {
        copyPairingText(context, label, text)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        Toast.makeText(context, "已复制：$text", Toast.LENGTH_SHORT).show()
    }

    fun pasteFromClipboard() {
        val clip = readPairingClipboardText(context)
        if (clip.isEmpty()) {
            Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
            return
        }
        val parsed = PairingInputHelper.extractFromRawInput(clip)
        if (applyParsedSnippet(parsed, autoSwitchToManual = true)) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            val toastMsg = when (parsed.source) {
                PairingParseSource.DEEP_LINK -> "已识别配对链接"
                PairingParseSource.TERMINAL_OUTPUT -> "已提取终端配对凭证"
                PairingParseSource.URL_ONLY -> "已填入服务器地址"
                PairingParseSource.CODE_ONLY -> "已填入配对码"
                PairingParseSource.NONE -> ""
            }
            if (toastMsg.isNotEmpty()) Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "未识别到配对链接或终端输出", Toast.LENGTH_SHORT).show()
        }
    }

    val scanLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val content = result.contents ?: return@rememberLauncherForActivityResult
        val parsed = PairingInputHelper.extractFromRawInput(content)
        if (!parsed.url.isNullOrBlank() && !parsed.code.isNullOrBlank()) {
            applyParsedSnippet(parsed, autoSwitchToManual = true, fromDeepLinkLabel = true)
            submitPair(parsed.url, parsed.code)
        } else {
            mode = MODE_MANUAL
            errorMsg = "二维码格式不是有效的 Apsis 配对链接"
        }
    }

    val launchScanner: () -> Unit = {
        val opts = ScanOptions().apply {
            setPrompt("对准电脑终端里的 Apsis 配对二维码")
            setBeepEnabled(false)
            setOrientationLocked(true)
        }
        scanLauncher.launch(opts)
    }

    val camPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchScanner()
        else Toast.makeText(context, "需要相机权限才能扫描二维码", Toast.LENGTH_SHORT).show()
    }

    val startScanFlow: () -> Unit = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            launchScanner()
        } else {
            camPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val tsnetStatus = state.tsnetStatus
    val tsnetEnabled = state.preferences.tsnetEnabled
    val tsnetReady = tsnetStatus.phase == TsnetTunnel.Phase.READY
    val errorHint = remember(hostUrl, errorMsg, tsnetEnabled, tsnetReady) {
        PairingInputHelper.buildErrorHint(
            url = hostUrl,
            errorMessage = errorMsg,
            tsnetEnabled = tsnetEnabled,
            tsnetReady = tsnetReady,
        )
    }

    val orbitalMood = when {
        connecting || probing -> PairingOrbitalMood.ACTIVE
        probeSuccess != null -> PairingOrbitalMood.ONLINE
        tsnetReady -> PairingOrbitalMood.TAILNET
        else -> PairingOrbitalMood.IDLE
    }
    val statusTag = when {
        connecting -> "PAIRING IN PROGRESS"
        probing -> "PROBING HOST..."
        probeSuccess != null -> "HOST ONLINE · ${probeSuccess!!.latencyMs}ms"
        tsnetReady -> "TAILNET READY"
        else -> "LOCAL · TAILNET · USB"
    }

    val onHintAction: (PairingHintAction) -> Unit = { action ->
        when (action) {
            PairingHintAction.ENABLE_TSNET -> {
                scope.launch {
                    store.prefs.setTsnetEnabled(true)
                    store.startTsnetTunnel()
                }
                Toast.makeText(context, "正在开启内置 Tailscale 隧道…", Toast.LENGTH_SHORT).show()
            }
            PairingHintAction.COPY_ADB_REVERSE -> {
                copyCommand("adb reverse", PairingInputHelper.CLI_ADB_REVERSE_COMMAND)
            }
            PairingHintAction.NONE -> Unit
        }
    }

    val pairingBackdrop = rememberLayerBackdrop {
        drawRect(if (dark) Color(0xFF070A12) else Color(0xFFEEF4FF))
        drawContent()
    }
    var liveBackdropReady by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(580L)
        liveBackdropReady = true
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 底层空间极光与精密星图画布（启航动效落稳后再接通离屏折射，确保冷启首帧 0 着色器卡顿）
        PairingSpatialBackdrop(
            dark = dark,
            mood = orbitalMood,
            modifier = Modifier
                .fillMaxSize()
                .then(if (liveBackdropReady) Modifier.layerBackdrop(pairingBackdrop) else Modifier),
        )

        // 上层悬浮控制台
        CompositionLocalProvider(LocalLiquidBackdrop provides if (liveBackdropReady) pairingBackdrop else null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 540.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    PairingTopBar(
                        dark = dark,
                        tsnetStatus = tsnetStatus,
                        tsnetEnabled = tsnetEnabled,
                        themeMode = state.preferences.themeMode,
                        onCycleTheme = {
                            val next = when (state.preferences.themeMode) {
                                ThemeMode.SYSTEM -> ThemeMode.LIGHT
                                ThemeMode.LIGHT -> ThemeMode.DARK
                                ThemeMode.DARK -> ThemeMode.SYSTEM
                            }
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { store.prefs.setThemeMode(next) }
                        },
                        onOpenGuide = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showGuideSheet = true
                        },
                    )

                    PairingPrismaticHeroStage(
                        dark = dark,
                        mood = orbitalMood,
                        statusTag = statusTag,
                        onEmblemTap = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                    )

                    if (savedHosts.isNotEmpty()) {
                        SavedHostsReconnectCard(
                            dark = dark,
                            savedHosts = savedHosts,
                            onReconnect = { host ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                scope.launch { store.prefs.switchHost(host) }
                            },
                            onRemove = { host ->
                                scope.launch {
                                    store.prefs.removeHost(host.environmentId)
                                    Toast.makeText(context, "已移除 ${hostDisplayName(host)}", Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }

                    // 主控制舱（Real Liquid Glass 折射表面 + 顶部棱镜流光细线）
                    val deckShape = RoundedCornerShape(26.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(MotionTokens.ExpandSpring)
                            .pairingGlassCard(shape = deckShape, dark = dark, elevated = true)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        EditorialSegmentedControl(
                            items = listOf("快捷配对", "手动配置", "免密审批"),
                            selectedIndex = mode,
                            onSelect = { mode = it },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        AnimatedContent(
                            targetState = mode,
                            transitionSpec = {
                                fadeIn(MotionTokens.ContentEnterFadeTween) togetherWith
                                    fadeOut(MotionTokens.ContentExitFadeTween)
                            },
                            label = "pairing-mode-content",
                        ) { targetMode ->
                            when (targetMode) {
                                MODE_QUICK -> {
                                    PairingQuickModeContent(
                                        dark = dark,
                                        connecting = connecting,
                                        errorMsg = errorMsg,
                                        errorHint = errorHint,
                                        onScanClick = startScanFlow,
                                        onPasteClick = { pasteFromClipboard() },
                                        onCopyPairCommand = {
                                            copyCommand("pair command", PairingInputHelper.CLI_PAIR_COMMAND)
                                        },
                                        onHintAction = onHintAction,
                                    )
                                }
                                MODE_APPROVAL -> {
                                    dev.keycode.app.ui.components.PasswordlessJoinSection(
                                        store = store,
                                        initialUrl = hostUrl,
                                        showHostAliasField = false,
                                        onUrlChange = { hostUrl = it },
                                        onJoined = { creds ->
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            Toast.makeText(
                                                context,
                                                "审批通过，已连接 ${creds.hostname}",
                                                Toast.LENGTH_SHORT,
                                            ).show()
                                        },
                                    )
                                }
                                else -> {
                                    PairingManualModeContent(
                                        dark = dark,
                                        hostUrl = hostUrl,
                                        code = code,
                                        prefillNotice = prefillNotice,
                                        discoveredCandidates = discoveredCandidates,
                                        probing = probing,
                                        probeSuccess = probeSuccess,
                                        connecting = connecting,
                                        errorMsg = errorMsg,
                                        errorHint = errorHint,
                                        onHostUrlChange = { next ->
                                            val parsed = PairingInputHelper.extractFromRawInput(next)
                                            if (parsed.source == PairingParseSource.DEEP_LINK || parsed.source == PairingParseSource.TERMINAL_OUTPUT) {
                                                applyParsedSnippet(parsed, autoSwitchToManual = false)
                                            } else {
                                                hostUrl = next
                                                clearFeedback()
                                                prefillNotice = null
                                            }
                                        },
                                        onCodeChange = { next ->
                                            val parsed = PairingInputHelper.extractFromRawInput(next)
                                            if (parsed.source == PairingParseSource.DEEP_LINK || parsed.source == PairingParseSource.TERMINAL_OUTPUT) {
                                                applyParsedSnippet(parsed, autoSwitchToManual = false)
                                            } else {
                                                code = next.uppercase()
                                                errorMsg = null
                                                prefillNotice = null
                                            }
                                        },
                                        onApplyPreset = { presetUrl ->
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            hostUrl = presetUrl
                                            clearFeedback()
                                        },
                                        onPasteClick = { pasteFromClipboard() },
                                        onProbeClick = { probeCurrentHost() },
                                        onSubmitClick = { submitPair(hostUrl, code) },
                                        onHintAction = onHintAction,
                                    )
                                }
                            }
                        }
                    }

                    // 内置 Tailscale 玻璃控制卡
                    val tsnetShape = RoundedCornerShape(22.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(MotionTokens.ExpandSpring)
                            .pairingGlassCard(shape = tsnetShape, dark = dark),
                    ) {
                        TsnetTunnelCard(
                            store = store,
                            tsnetStatus = tsnetStatus,
                            enabled = tsnetEnabled,
                            savedAuthKey = state.preferences.tsnetAuthKey,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                        )
                    }

                    // 底部指南入口玻璃卡
                    val guideShape = RoundedCornerShape(20.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pairingGlassCard(shape = guideShape, dark = dark),
                    ) {
                        EditorialNavigationRow(
                            icon = Icons.Rounded.Terminal,
                            title = "电脑端配对指南",
                            subtitle = "启动命令、配对码与连接方式",
                            onClick = { showGuideSheet = true },
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                }
            }
        }
    }

    if (showGuideSheet) {
        PairingGuideBottomSheet(
            onCopyCommand = { label, cmd -> copyCommand(label, cmd) },
            onDismiss = { showGuideSheet = false },
        )
    }
}

@Composable
private fun PairingTopBar(
    dark: Boolean,
    tsnetStatus: TsnetTunnel.Status,
    tsnetEnabled: Boolean,
    themeMode: ThemeMode,
    onCycleTheme: () -> Unit,
    onOpenGuide: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val showTailnetBadge = tsnetEnabled || tsnetStatus.phase != TsnetTunnel.Phase.STOPPED
    val pillBase = if (dark) Color(0xFF141B2D) else Color.White

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        if (showTailnetBadge) {
            val (dotColor, label) = when (tsnetStatus.phase) {
                TsnetTunnel.Phase.READY -> palette.success to (
                    tsnetStatus.address?.takeIf { it.isNotBlank() }?.let { "Tailnet 就绪 · $it" } ?: "Tailnet 已就绪"
                )
                TsnetTunnel.Phase.STARTING -> palette.warning to "Tailnet 连接中…"
                TsnetTunnel.Phase.NEEDS_LOGIN -> palette.warning to "Tailnet 需授权"
                TsnetTunnel.Phase.FAILED -> palette.danger to "Tailnet 异常"
                TsnetTunnel.Phase.STOPPED -> palette.mutedText to "Tailnet 已暂停"
            }
            Row(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .liquidGlassPill(dark = dark, baseColor = pillBase, enableLens = true)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                StatusDot(dotColor)
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = LocalCodeFontFamily.current,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = palette.foreground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .liquidGlassPill(dark = dark, baseColor = pillBase, enableLens = true)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(
                    text = "APSIS // v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = LocalCodeFontFamily.current,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.5.sp,
                    ),
                    color = palette.secondaryText,
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val (themeIcon, themeDesc) = when (themeMode) {
                ThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto to "主题：跟随系统"
                ThemeMode.LIGHT -> Icons.Rounded.LightMode to "主题：浅色"
                ThemeMode.DARK -> Icons.Rounded.DarkMode to "主题：深色"
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .springPress(0.90f)
                    .liquidGlassPill(dark = dark, baseColor = pillBase, enableLens = true)
                    .clickable(onClick = onCycleTheme),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = themeIcon,
                    contentDescription = themeDesc,
                    tint = palette.foreground,
                    modifier = Modifier.size(18.dp),
                )
            }

            Row(
                modifier = Modifier
                    .springPress(0.94f)
                    .liquidGlassPill(dark = dark, baseColor = pillBase, enableLens = true)
                    .clickable(onClick = onOpenGuide)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = null,
                    tint = if (dark) Color(0xFF7DD3FC) else Color(0xFF2563EB),
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = "指南",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
            }
        }
    }
}

@Composable
private fun SavedHostsReconnectCard(
    dark: Boolean,
    savedHosts: List<ConnectionCredentials>,
    onReconnect: (ConnectionCredentials) -> Unit,
    onRemove: (ConnectionCredentials) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .pairingGlassCard(shape = RoundedCornerShape(22.dp), dark = dark),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "已保存主机",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = palette.secondaryText,
            )
            Text(
                text = "${savedHosts.size} 台",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                color = palette.mutedText,
            )
        }
        savedHosts.forEachIndexed { index, host ->
            EditorialHairline(startIndent = 16.dp, endIndent = 16.dp)
            val dotColor = resolveHostBadgeColor(host.badgeColorHex, palette.accent)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onReconnect(host) }
                    .padding(start = 16.dp, end = 8.dp, top = 11.dp, bottom = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatusDot(color = dotColor, modifier = Modifier.size(8.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = hostDisplayName(host),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = host.baseUrl,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                        color = palette.mutedText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = palette.accentSoft,
                    modifier = Modifier
                        .springPress(0.94f)
                        .clickable { onReconnect(host) },
                ) {
                    Text(
                        text = "重连",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.onAccentSoft,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                IconButton(
                    onClick = { onRemove(host) },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "移除主机",
                        tint = palette.mutedText,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (index == savedHosts.lastIndex) {
                Spacer(Modifier.height(2.dp))
            }
        }
    }
}

@Composable
private fun PairingQuickModeContent(
    dark: Boolean,
    connecting: Boolean,
    errorMsg: String?,
    errorHint: PairingErrorHint?,
    onScanClick: () -> Unit,
    onPasteClick: () -> Unit,
    onCopyPairCommand: () -> Unit,
    onHintAction: (PairingHintAction) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val scanShape = RoundedCornerShape(20.dp)
    val scanBrush = Brush.linearGradient(
        colors = if (dark) {
            listOf(Color(0xFF162447), Color(0xFF1D1B4B))
        } else {
            listOf(Color(0xFFE4EEFF), Color(0xFFD8E4FF))
        },
    )
    val scanBorder = Brush.linearGradient(
        colors = listOf(
            Color(0xFF38BDF8).copy(alpha = if (dark) 0.72f else 0.58f),
            Color(0xFF818CF8).copy(alpha = if (dark) 0.52f else 0.42f),
        ),
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. 主卡片：全息扫描舱
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .springPress(0.97f)
                .clip(scanShape)
                .background(scanBrush)
                .border(1.1.dp, scanBorder, scanShape)
                .clickable(enabled = !connecting, onClick = onScanClick)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AnimatedQrViewfinderBox(dark = dark, connecting = connecting)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = if (connecting) "正在建立加密连接…" else "扫描终端二维码",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.2).sp,
                    ),
                    color = palette.foreground,
                )
                Text(
                    text = "对准终端二维码，一键加密绑定",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.linearGradient(listOf(Color(0xFF2563EB), Color(0xFF0EA5E9))),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        // 2. 双列 Bento 玻璃瓷砖
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PairingBentoTile(
                dark = dark,
                icon = Icons.Rounded.ContentPaste,
                iconTint = if (dark) Color(0xFF7DD3FC) else Color(0xFF2563EB),
                title = "剪贴板识别",
                subtitle = "深链 / 终端输出",
                monoSubtitle = false,
                trailingCopy = false,
                enabled = !connecting,
                onClick = onPasteClick,
                modifier = Modifier.weight(1f),
            )
            PairingBentoTile(
                dark = dark,
                icon = Icons.Rounded.Terminal,
                iconTint = if (dark) Color(0xFFA5B4FC) else Color(0xFF4F46E5),
                title = "复制配对命令",
                subtitle = "index.ts pair",
                monoSubtitle = true,
                trailingCopy = true,
                enabled = true,
                onClick = onCopyPairCommand,
                modifier = Modifier.weight(1f),
            )
        }

        if (errorMsg != null) {
            PairingFeedbackBanner(
                probing = false,
                probeSuccess = null,
                errorMsg = errorMsg,
                errorHint = errorHint,
                onHintAction = onHintAction,
            )
        }
    }
}

@Composable
private fun PairingBentoTile(
    dark: Boolean,
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    monoSubtitle: Boolean,
    trailingCopy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(18.dp)
    val bg = if (dark) Color(0xFF1A2236).copy(alpha = 0.72f) else Color(0xFFF3F6FD).copy(alpha = 0.90f)
    val border = if (dark) Color.White.copy(alpha = 0.11f) else Color(0xFF1E3A8A).copy(alpha = 0.10f)

    Column(
        modifier = modifier
            .springPress(0.96f)
            .clip(shape)
            .background(bg)
            .border(0.85.dp, border, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 13.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(iconTint.copy(alpha = if (dark) 0.18f else 0.13f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp),
                )
            }
            if (trailingCopy) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = "复制",
                    tint = palette.mutedText,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = palette.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = if (monoSubtitle) LocalCodeFontFamily.current else MaterialTheme.typography.labelSmall.fontFamily,
                    fontSize = if (monoSubtitle) 10.5.sp else 11.5.sp,
                ),
                color = if (monoSubtitle) iconTint else palette.mutedText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PairingManualModeContent(
    dark: Boolean,
    hostUrl: String,
    code: String,
    prefillNotice: String?,
    discoveredCandidates: List<String>,
    probing: Boolean,
    probeSuccess: ProbeSuccessInfo?,
    connecting: Boolean,
    errorMsg: String?,
    errorHint: PairingErrorHint?,
    onHostUrlChange: (String) -> Unit,
    onCodeChange: (String) -> Unit,
    onApplyPreset: (String) -> Unit,
    onPasteClick: () -> Unit,
    onProbeClick: () -> Unit,
    onSubmitClick: () -> Unit,
    onHintAction: (PairingHintAction) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val channelBadge = remember(hostUrl) { PairingInputHelper.detectChannelBadge(hostUrl) }
    val codeLength = code.trim().length
    val codeComplete = codeLength == 12

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = if (dark) Color(0xFF0C1220).copy(alpha = 0.65f) else Color.White.copy(alpha = 0.78f),
        unfocusedContainerColor = if (dark) Color(0xFF0C1220).copy(alpha = 0.44f) else Color(0xFFF6F9FF).copy(alpha = 0.75f),
        focusedBorderColor = if (dark) Color(0xFF38BDF8) else Color(0xFF2563EB),
        unfocusedBorderColor = if (dark) Color.White.copy(alpha = 0.14f) else Color(0xFF1E3A8A).copy(alpha = 0.16f),
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (!prefillNotice.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        Brush.horizontalGradient(
                            if (dark) {
                                listOf(Color(0xFF0E3A5E).copy(alpha = 0.85f), Color(0xFF27285E).copy(alpha = 0.85f))
                            } else {
                                listOf(Color(0xFFDBEAFE), Color(0xFFE0E7FF))
                            },
                        ),
                    )
                    .border(
                        0.75.dp,
                        Color(0xFF38BDF8).copy(alpha = if (dark) 0.42f else 0.35f),
                        RoundedCornerShape(12.dp),
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = if (dark) Color(0xFF7DD3FC) else Color(0xFF1D4ED8),
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = prefillNotice,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = if (dark) Color(0xFFE0F2FE) else Color(0xFF1E3A8A),
                )
            }
        }

        PairingPresetStrip(
            dark = dark,
            currentUrl = hostUrl,
            discoveredCandidates = discoveredCandidates,
            onApplyPreset = onApplyPreset,
        )

        OutlinedTextField(
            value = hostUrl,
            onValueChange = onHostUrlChange,
            label = { Text("服务器地址") },
            placeholder = { Text("http://100.x.x.x:3888 或 127.0.0.1:3888") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Dns,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                )
            },
            trailingIcon = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 6.dp),
                ) {
                    if (channelBadge != null) {
                        Text(
                            text = channelBadge,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (dark) Color(0xFFBAE6FD) else Color(0xFF1D4ED8),
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (dark) Color(0xFF0C4A6E).copy(alpha = 0.72f) else Color(0xFFDBEAFE),
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    if (hostUrl.isNotEmpty()) {
                        IconButton(
                            onClick = { onHostUrlChange("") },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "清除地址",
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onPasteClick,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = "粘贴",
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            },
            singleLine = true,
            colors = fieldColors,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Next,
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = code,
            onValueChange = onCodeChange,
            label = { Text("一次性配对码") },
            placeholder = { Text("运行 pair 获取 12 位配对码") },
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = LocalCodeFontFamily.current,
                letterSpacing = 1.2.sp,
                fontWeight = FontWeight.Medium,
            ),
            leadingIcon = {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    modifier = Modifier.size(19.dp),
                )
            },
            trailingIcon = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(end = 6.dp),
                ) {
                    if (codeLength > 0) {
                        Text(
                            text = "$codeLength/12",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = LocalCodeFontFamily.current,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = if (codeComplete) palette.success else palette.mutedText,
                        )
                        IconButton(
                            onClick = { onCodeChange("") },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "清除配对码",
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            },
            singleLine = true,
            colors = fieldColors,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Ascii,
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(
                onDone = {
                    if (hostUrl.isNotBlank() && code.isNotBlank() && !connecting) {
                        onSubmitClick()
                    }
                },
            ),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        PairingFeedbackBanner(
            probing = probing,
            probeSuccess = probeSuccess,
            errorMsg = errorMsg,
            errorHint = errorHint,
            onHintAction = onHintAction,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onProbeClick,
                enabled = !probing && !connecting,
                border = BorderStroke(
                    0.9.dp,
                    if (dark) Color.White.copy(alpha = 0.20f) else Color(0xFF1E3A8A).copy(alpha = 0.22f),
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.height(48.dp),
            ) {
                if (probing) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                        color = palette.accent,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text("测试连通")
            }

            // 渐变晶体主按钮
            val ctaShape = RoundedCornerShape(14.dp)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .springPress(0.96f)
                    .clip(ctaShape)
                    .background(
                        Brush.horizontalGradient(
                            if (connecting) {
                                listOf(Color(0xFF1D4ED8).copy(alpha = 0.72f), Color(0xFF0284C7).copy(alpha = 0.72f))
                            } else {
                                listOf(Color(0xFF2563EB), Color(0xFF0EA5E9))
                            },
                        ),
                    )
                    .border(0.85.dp, Color.White.copy(alpha = 0.28f), ctaShape)
                    .clickable(enabled = !connecting, onClick = onSubmitClick),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (connecting) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                        color = Color.White,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = if (connecting) "配对中…" else "连接并配对",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.5.sp,
                    ),
                    color = Color.White,
                )
            }
        }
    }
}

@Composable
private fun PairingPresetStrip(
    dark: Boolean,
    currentUrl: String,
    discoveredCandidates: List<String>,
    onApplyPreset: (String) -> Unit,
) {
    val normalizedCurrent = PairingInputHelper.normalizeHostUrl(currentUrl)
    val extraCandidates = discoveredCandidates.filter { it.isNotBlank() }.distinct()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PairingPresetChip(
            dark = dark,
            label = "USB 本地",
            icon = Icons.Rounded.Usb,
            selected = PairingInputHelper.isLoopbackAddress(currentUrl),
            onClick = { onApplyPreset(PairingInputHelper.DEFAULT_LOCAL_URL) },
        )
        PairingPresetChip(
            dark = dark,
            label = "局域网",
            icon = Icons.Rounded.Wifi,
            selected = PairingInputHelper.detectChannelBadge(currentUrl) == "局域网",
            onClick = {
                val target = if (currentUrl.isBlank() || PairingInputHelper.isLoopbackAddress(currentUrl)) {
                    "http://192.168."
                } else {
                    currentUrl
                }
                onApplyPreset(target)
            },
        )
        PairingPresetChip(
            dark = dark,
            label = "Tailscale",
            icon = Icons.Rounded.Dns,
            selected = PairingInputHelper.isTailscaleAddress(currentUrl),
            onClick = {
                val target = if (currentUrl.isBlank() || PairingInputHelper.isLoopbackAddress(currentUrl)) {
                    "http://100."
                } else {
                    currentUrl
                }
                onApplyPreset(target)
            },
        )
        extraCandidates.forEach { candidate ->
            val shortLabel = candidate.removePrefix("http://").removePrefix("https://")
            PairingPresetChip(
                dark = dark,
                label = shortLabel,
                icon = null,
                selected = candidate.equals(normalizedCurrent, ignoreCase = true),
                onClick = { onApplyPreset(candidate) },
            )
        }
    }
}

@Composable
private fun PairingPresetChip(
    dark: Boolean,
    label: String,
    icon: ImageVector?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(10.dp)
    val bg = when {
        selected && dark -> Color(0xFF0E3A5E).copy(alpha = 0.85f)
        selected -> Color(0xFFDBEAFE)
        dark -> Color.White.copy(alpha = 0.06f)
        else -> Color(0xFFEFF4FC)
    }
    val border = when {
        selected -> Color(0xFF38BDF8).copy(alpha = if (dark) 0.58f else 0.48f)
        dark -> Color.White.copy(alpha = 0.12f)
        else -> Color(0xFF1E3A8A).copy(alpha = 0.10f)
    }
    val fg = when {
        selected && dark -> Color(0xFFE0F2FE)
        selected -> Color(0xFF1D4ED8)
        else -> palette.secondaryText
    }
    Row(
        modifier = Modifier
            .springPress(0.94f)
            .clip(shape)
            .background(bg)
            .border(0.75.dp, border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) (if (dark) Color(0xFF7DD3FC) else Color(0xFF2563EB)) else palette.mutedText,
                modifier = Modifier.size(14.dp),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun PairingFeedbackBanner(
    probing: Boolean,
    probeSuccess: ProbeSuccessInfo?,
    errorMsg: String?,
    errorHint: PairingErrorHint?,
    onHintAction: (PairingHintAction) -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    when {
        probing -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.cardAlt.copy(alpha = 0.72f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(14.dp),
                    color = palette.accent,
                )
                Text(
                    text = "正在探测主机连通性…",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                )
            }
        }
        probeSuccess != null -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.success.copy(alpha = 0.14f))
                    .border(0.75.dp, palette.success.copy(alpha = 0.36f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = palette.success,
                    modifier = Modifier.size(17.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "主机在线：${probeSuccess.hostname}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.success,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Daemon v${probeSuccess.version} · 延迟 ${probeSuccess.latencyMs}ms",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = LocalCodeFontFamily.current),
                        color = palette.secondaryText,
                    )
                }
            }
        }
        errorMsg != null -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(palette.dangerSoft)
                    .border(0.75.dp, palette.danger.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = palette.danger,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(17.dp),
                    )
                    Text(
                        text = errorMsg,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = palette.onDangerSoft,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (errorHint != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 25.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "${errorHint.title}：${errorHint.detail}",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.secondaryText,
                        )
                        if (errorHint.action != PairingHintAction.NONE) {
                            val actionLabel = when (errorHint.action) {
                                PairingHintAction.ENABLE_TSNET -> "开启内置 Tailscale"
                                PairingHintAction.COPY_ADB_REVERSE -> "复制 adb reverse"
                                PairingHintAction.NONE -> ""
                            }
                            TextButton(
                                onClick = { onHintAction(errorHint.action) },
                                modifier = Modifier.height(30.dp),
                            ) {
                                Text(
                                    text = actionLabel,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = palette.accent,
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
private fun PairingCommandRow(
    command: String,
    onCopy: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .springPress(0.98f)
            .clip(shape)
            .background(palette.codeBackground)
            .border(0.75.dp, palette.border, shape)
            .clickable(onClick = onCopy)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "$",
            style = MaterialTheme.typography.labelMedium.copy(
                fontFamily = LocalCodeFontFamily.current,
                fontWeight = FontWeight.Bold,
            ),
            color = palette.mutedText,
        )
        Text(
            text = command,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = LocalCodeFontFamily.current,
                fontWeight = FontWeight.Medium,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
            ),
            color = palette.accent,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = Icons.Rounded.ContentCopy,
            contentDescription = "复制命令",
            tint = palette.mutedText,
            modifier = Modifier.size(16.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PairingGuideBottomSheet(
    onCopyCommand: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    ApsisModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = "电脑端配对指南",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = palette.foreground,
                )
                Text(
                    text = "在主机 daemon/ 目录下执行以下命令，即可生成 30 分钟有效的配对二维码。",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }

            PairingGuideStepCard(
                step = "1",
                title = "启动本地 Daemon",
                description = "保持终端常驻运行，默认监听 3888 端口。",
                command = PairingInputHelper.CLI_SERVE_COMMAND,
                onCopy = { onCopyCommand("serve command", PairingInputHelper.CLI_SERVE_COMMAND) },
            )

            PairingGuideStepCard(
                step = "2",
                title = "生成配对码与二维码",
                description = "终端打印 12 位配对码、深链与二维码。",
                command = PairingInputHelper.CLI_PAIR_LABELED_COMMAND,
                onCopy = { onCopyCommand("pair command", PairingInputHelper.CLI_PAIR_LABELED_COMMAND) },
            )

            PairingGuideStepCard(
                step = "3",
                title = "USB 直连（可选）",
                description = "无局域网或 Tailscale 时映射端口，使用 127.0.0.1:3888。",
                command = PairingInputHelper.CLI_ADB_REVERSE_COMMAND,
                onCopy = { onCopyCommand("adb reverse", PairingInputHelper.CLI_ADB_REVERSE_COMMAND) },
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = palette.card,
                border = BorderStroke(0.75.dp, palette.border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "支持的连接方式",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = palette.foreground,
                    )
                    Text(
                        text = "• 局域网：同一 Wi-Fi 下填 192.168.x.x:3888\n" +
                            "• Tailscale：填 100.x.x.x:3888（可开启内置免装）\n" +
                            "• USB 调试：执行上方命令后填 127.0.0.1:3888",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryText,
                    )
                }
            }
        }
    }
}

@Composable
private fun PairingGuideStepCard(
    step: String,
    title: String,
    description: String,
    command: String,
    onCopy: () -> Unit,
) {
    val palette = LocalKeyCodePalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .apsisSheetCard(glassCornerRadius = 16.dp)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(palette.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = step,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = LocalCodeFontFamily.current,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = palette.onAccentSoft,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.foreground,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.mutedText,
                )
            }
        }
        PairingCommandRow(command = command, onCopy = onCopy)
    }
}

private fun readPairingClipboardText(context: Context): String {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
    val item = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return ""
    return item.coerceToText(context)?.toString()?.trim().orEmpty()
}

private fun copyPairingText(
    context: Context,
    label: String,
    text: String,
) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
