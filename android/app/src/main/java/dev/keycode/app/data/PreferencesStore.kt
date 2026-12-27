package dev.keycode.app.data

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.keyCodeDataStore by preferencesDataStore(name = "keycode_prefs")

@Serializable
data class ConnectionCredentials(
    val baseUrl: String,
    val accessToken: String,
    val environmentId: String,
    val hostname: String,
    val label: String = "",
    val badgeColorHex: String = "",
    val addedAt: Long = System.currentTimeMillis(),
)

enum class ThemeMode { SYSTEM, DARK, LIGHT }

/**
 * 面板玻璃与亚克力材质风格（由主题包 manifest `materialStyle` 绑定，未声明或无主题包时默认 `LIQUID_GLASS`）：
 * - LIQUID_GLASS：Android 13+ 实时光学凸透镜折射 + 色散 + 方向性高光棱（极高通透度）
 * - Y2K_WINDOW：Y2K 双层硬质亚克力边线（外白硬框 + 内缩主题细线）+ 轻柔磨砂，清透零壁纸畸变
 * - FROSTED_BLUR：顺滑雾化背景毛玻璃（无边缘折射，沉静护眼）
 * - TRANSLUCENT：零模糊轻透半透明材质（最低 GPU 开销）
 */
enum class GlassMaterialMode(val key: String, val label: String, val subtitle: String) {
    LIQUID_GLASS("LIQUID_GLASS", "液态玻璃", "Android 13+ 实时光学透镜折射 + 方向性流光高光棱"),
    Y2K_WINDOW("Y2K_ACRYLIC", "Y2K 亚克力", "双层硬质亚克力边线 + 轻柔磨砂，清透零壁纸畸变"),
    FROSTED_BLUR("FROSTED_BLUR", "背景模糊", "顺滑雾化毛玻璃，沉静护眼阅读"),
    TRANSLUCENT("TRANSLUCENT", "半透明", "零模糊轻透材质，极致省电与 120Hz"),
    ;

    companion object {
        fun fromKeyOrNull(raw: String?): GlassMaterialMode? {
            val clean = raw?.trim()?.uppercase(java.util.Locale.US) ?: return null
            if (clean.isEmpty()) return null
            return when (clean) {
                "Y2K_ACRYLIC", "Y2K_WINDOW", "Y2K", "CANDY_ACRYLIC", "ACRYLIC_FRAME" -> Y2K_WINDOW
                "LIQUID_GLASS", "GLASS_LIGHT", "LIQUID", "GLASS" -> LIQUID_GLASS
                "FROSTED_BLUR", "FROST_GLASS", "FROSTED", "BLUR", "WASHI_FROST" -> FROSTED_BLUR
                "TRANSLUCENT", "FLAT", "MINIMAL" -> TRANSLUCENT
                else -> entries.firstOrNull { it.name == clean || it.key == clean }
            }
        }
    }
}

enum class ToolDisplayMode { ALL, HIDE_SUCCESS, MINIMAL, ZEN }

/**
 * 后台推送保活策略：
 * - SMART（推荐）：FCM 就绪时仅在任务运行/待审批期拉起轻量前台服务（结束 60s 后自动退下）；
 *   若尚未拿到 FCM 令牌（无代理/国内直连），自动启用轻量前台服务保活与切网秒重连。
 * - ALWAYS：始终保持轻量前台长连服务（不依赖 Google FCM）。
 * - FCM_ONLY：不挂前台服务，完全由 FCM 离线推送唤醒（最省电）。
 */
enum class KeepAliveMode { SMART, ALWAYS, FCM_ONLY }

data class AppPreferences(
    val credentials: ConnectionCredentials? = null,
    val backgroundNotificationsEnabled: Boolean = true,
    val keepAliveMode: KeepAliveMode = KeepAliveMode.SMART,
    val notifyOnComplete: Boolean = true,
    val notifyOnError: Boolean = true,
    val notifyOnApproval: Boolean = true,
    val notifySound: Boolean = true,
    /** Android 16+ 流体云 / 实况通知总开关。 */
    val liveUpdatesEnabled: Boolean = true,
    /** 锁屏/胶囊展示会话详情（关闭则仅显示脱敏计数）。 */
    val liveUpdatesShowDetails: Boolean = true,
    /** 屏幕刷新率策略：auto（120Hz LTPO 智能高刷）或 system（跟随系统）。 */
    val frameRateMode: String = "auto",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColors: Boolean = false,
    /** 覆盖基础主题的强调色 ARGB（null 表示沿用默认）。 */
    val accentOverrideArgb: Long? = null,
    val contrastBoost: Float = 0f,
    val oledPureBlack: Boolean = false,
    /** 简约主题系统 v2：深色 / 浅色独立预设 ID 与三色种子覆盖（背景 / 前景 / 强调色）。 */
    val darkThemePresetId: String = dev.keycode.app.ui.theme.DEFAULT_DARK_PRESET_ID,
    val lightThemePresetId: String = dev.keycode.app.ui.theme.DEFAULT_LIGHT_PRESET_ID,
    val darkSeedBgArgb: Long? = null,
    val darkSeedFgArgb: Long? = null,
    val darkSeedPrimaryArgb: Long? = null,
    val lightSeedBgArgb: Long? = null,
    val lightSeedFgArgb: Long? = null,
    val lightSeedPrimaryArgb: Long? = null,
    /** 当前激活的 Apsis 子主题包 ID（空字符串表示关闭，沿用默认主题）。 */
    val activeThemePackId: String = "",
    /** 是否展示底栏上沿扒栏挂件（若主题包包含 composer_peek）。 */
    val themePackShowComposerPeek: Boolean = true,
    /** 是否优先使用子主题包的备选头像（如 Q 版/第二立绘）。 */
    val themePackUseAltAvatar: Boolean = false,
    /** 是否应用子主题包自带的配色色板。 */
    val themePackApplyPalette: Boolean = true,
    /** 是否同步应用子主题包的字体预设或包内自定义字体。 */
    val themePackApplyTypography: Boolean = true,
    /** 互动环境粒子强度（OFF / GENTLE / VIVID）。 */
    val themePackEnvironmentLevel: String = "GENTLE",
    /** 是否启用 2.5D 陀螺仪视差微动。 */
    val themePackParallaxEnabled: Boolean = true,
    /** 收藏的子主题包 ID 集合（用于一键切换与冷启动随机轮换）。 */
    val favoriteThemePackIds: Set<String> = emptySet(),
    /** 每次冷启动自动从收藏的主题包中随机轮换一套（Kmeer 经典玩法）。 */
    val themePackAutoRotateOnLaunch: Boolean = false,
    /** 用户添加的在线主题工坊 JSON 订阅源 URL 集合。 */
    val themeWorkshopFeedUrls: Set<String> = emptySet(),
    /** UI 字体预设：apsis_mono_hybrid / apsis_dot_hybrid / apsis_mono_full / apsis_dot_full / system / sans / serif / mono / custom。 */
    val uiFontPreset: String = "apsis_mono_hybrid",
    /** 全局字重偏移（-100 纤细 / 0 标准 / +100 微粗 / +200 加粗 / +300 特粗）。 */
    val fontWeightOffset: Int = 0,
    /** 全局字号缩放倍率（0.88 紧凑 / 0.94 偏小 / 1.00 标准 / 1.08 偏大 / 1.16 特大）。 */
    val fontSizeScale: Float = 1.0f,
    /** 导入的自定义 UI 字体文件路径（位于 filesDir/fonts）。 */
    val customUiFontPath: String = "",
    /** 导入的自定义代码字体文件路径（位于 filesDir/fonts）。 */
    val customCodeFontPath: String = "",
    val toolDisplayMode: ToolDisplayMode = ToolDisplayMode.ALL,
    val showThinking: Boolean = true,
    val chatFontSize: String = "medium",
    val hapticFeedbackEnabled: Boolean = true,
    val codeBlockWrap: Boolean = false,
    val keepScreenOnWhileStreaming: Boolean = true,
    val composerEnterBehavior: String = "send",
    val defaultWorkspaceMode: String = "root",
    val worktreeStartFromOriginPolicy: String = "origin",
    val worktreeSubmodulePolicy: String = "inherit",
    val worktreeBranchNamingStrategy: String = "static",
    val worktreeBranchPrefix: String = "kc",
    val savedHosts: List<ConnectionCredentials> = emptyList(),
    /** 按主机 environmentId 隔离的自动选路候选地址池（来自带鉴权 /health 广播）。 */
    val endpointCandidatesByHost: Map<String, List<String>> = emptyMap(),
    /** 是否启用内置 Tailscale（tsnet，不占 VPN 槽）。 */
    val tsnetEnabled: Boolean = false,
    /** 内置节点用的预授权 key；空表示走交互式登录。 */
    val tsnetAuthKey: String = "",
    val collapsedProjects: Set<String> = emptySet(),
    /** 语音识别引擎：local（本地下载离线模型）/ system（系统端侧优先）/ whisper（OpenAI 兼容 API）。 */
    val voiceEngine: String = "system",
    /** 本地离线语音模型 ID（见 OfflineVoiceModelManager.CATALOG）。 */
    val voiceLocalModelId: String = "sensevoice-small-int8",
    /** 离线模型下载线路：hf-mirror / huggingface。 */
    val voiceDownloadMirror: String = "hf-mirror",
    /** 语音识别语言：zh-CN / en-US / ja-JP / auto。 */
    val voiceLanguage: String = "zh-CN",
    /** 持续听写（停顿不中断，自动续接下一段）。 */
    val voiceContinuous: Boolean = true,
    /** 语音识别完成后是否直接发送消息（默认关闭，填入输入框供核对）。 */
    val voiceAutoSend: Boolean = false,
    /** Whisper 兼容接口地址（默认 Groq 极速免费档）。 */
    val voiceWhisperEndpoint: String = "https://api.groq.com/openai/v1/audio/transcriptions",
    /** Whisper 兼容接口 API Key。 */
    val voiceWhisperApiKey: String = "",
    /** Whisper 模型名称。 */
    val voiceWhisperModel: String = "whisper-large-v3-turbo",
    /** Whisper 编程热词提示词，提升中英代码混排识别率。 */
    val voiceWhisperPrompt: String = "中英文编程对话：Git, Worktree, Kotlin, Compose, TypeScript, API, Daemon, Bug, PR",
    /** 聊天页右侧弹出式 Todo 标签的垂直停靠位置（-0.62 靠上 ~ 0.56 靠下；默认 -0.24 停靠右缘中上避让带）。 */
    val sideTodoVerticalBias: Float = -0.24f,
    /** 待办全部完成后彻底隐藏右侧边缘标签（false 则保留 6dp 极细绿条）。 */
    val hideCompletedSideTodo: Boolean = false,
    /** 子代理全部完成后彻底隐藏右侧边缘子代理标签（false 则保留历史入口）。 */
    val hideCompletedSideSubagents: Boolean = false,
    /** 抽屉线程行密度：compact（单行紧凑）/ detailed（双行折叠元信息）。 */
    val drawerRowDensity: String = "compact",
    /** 抽屉线程行标题最大显示行数（1 或 2）。 */
    val threadRowTitleMaxLines: Int = 1,
    /** 抽屉线程行第二行启用的元信息槽位（branch / worktree / model / todos / context）。 */
    val threadRowMetaSlots: Set<String> = dev.keycode.app.ui.components.ThreadRowMetaSlot.DEFAULT_KEYS,
    /** 抽屉线程行运行中是否显示等宽实时秒表。 */
    val threadRowShowElapsedTimer: Boolean = true,
    /** 运行中发送消息时的默认行为：steer（实时引导）/ queue（排队发送）；长按发送键可单次反转。 */
    val followUpBehavior: String = "steer",
    /** 打开会话时定位到用户最后一条消息置顶（便于从头阅读长回复）。 */
    val openThreadAtLastUserMessage: Boolean = false,
    /** AI 回复流式输出时按 320ms 节流轻触反馈。 */
    val streamingHapticsEnabled: Boolean = false,
    /** 发送图片附件前自动将最长边等比缩放至 2000px 以内。 */
    val resizeImageAttachments: Boolean = true,
) {
    fun endpointCandidatesFor(environmentId: String?): List<String> {
        val id = environmentId?.trim().orEmpty()
        if (id.isEmpty()) return emptyList()
        return endpointCandidatesByHost[id].orEmpty()
    }
}

class PreferencesStore(
    private val context: Context,
) {
    private object Keys {
        val BASE_URL = stringPreferencesKey("base_url")
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val ENV_ID = stringPreferencesKey("env_id")
        val HOSTNAME = stringPreferencesKey("hostname")
        val BG_NOTIFICATIONS = booleanPreferencesKey("bg_notifications")
        val KEEP_ALIVE_MODE = stringPreferencesKey("keep_alive_mode")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLORS = booleanPreferencesKey("dynamic_colors")
        val TOOL_DISPLAY = stringPreferencesKey("tool_display")
        val SHOW_THINKING = booleanPreferencesKey("show_thinking")
        val NOTIFY_COMPLETE = booleanPreferencesKey("notify_complete")
        val NOTIFY_ERROR = booleanPreferencesKey("notify_error")
        val NOTIFY_APPROVAL = booleanPreferencesKey("notify_approval")
        val NOTIFY_SOUND = booleanPreferencesKey("notify_sound")
        val LIVE_UPDATES_ENABLED = booleanPreferencesKey("live_updates_enabled")
        val LIVE_UPDATES_SHOW_DETAILS = booleanPreferencesKey("live_updates_show_details")
        val FRAME_RATE_MODE = stringPreferencesKey("frame_rate_mode")
        val ACCENT_OVERRIDE_ARGB = longPreferencesKey("accent_override_argb")
        val CONTRAST_BOOST = floatPreferencesKey("contrast_boost")
        val OLED_PURE_BLACK = booleanPreferencesKey("oled_pure_black")
        val DARK_THEME_PRESET_ID = stringPreferencesKey("dark_theme_preset_id")
        val LIGHT_THEME_PRESET_ID = stringPreferencesKey("light_theme_preset_id")
        val DARK_SEED_BG_ARGB = longPreferencesKey("dark_seed_bg_argb")
        val DARK_SEED_FG_ARGB = longPreferencesKey("dark_seed_fg_argb")
        val DARK_SEED_PRIMARY_ARGB = longPreferencesKey("dark_seed_primary_argb")
        val LIGHT_SEED_BG_ARGB = longPreferencesKey("light_seed_bg_argb")
        val LIGHT_SEED_FG_ARGB = longPreferencesKey("light_seed_fg_argb")
        val LIGHT_SEED_PRIMARY_ARGB = longPreferencesKey("light_seed_primary_argb")
        val ACTIVE_THEME_PACK_ID = stringPreferencesKey("active_theme_pack_id")
        val THEME_PACK_SHOW_COMPOSER_PEEK = booleanPreferencesKey("theme_pack_show_composer_peek")
        val THEME_PACK_USE_ALT_AVATAR = booleanPreferencesKey("theme_pack_use_alt_avatar")
        val THEME_PACK_APPLY_PALETTE = booleanPreferencesKey("theme_pack_apply_palette")
        val THEME_PACK_APPLY_TYPOGRAPHY = booleanPreferencesKey("theme_pack_apply_typography")
        val THEME_PACK_ENVIRONMENT_LEVEL = stringPreferencesKey("theme_pack_environment_level")
        val THEME_PACK_PARALLAX_ENABLED = booleanPreferencesKey("theme_pack_parallax_enabled")
        val FAVORITE_THEME_PACK_IDS = stringSetPreferencesKey("favorite_theme_pack_ids")
        val THEME_PACK_AUTO_ROTATE = booleanPreferencesKey("theme_pack_auto_rotate")
        val THEME_WORKSHOP_FEED_URLS = stringSetPreferencesKey("theme_workshop_feed_urls")
        val UI_FONT_PRESET = stringPreferencesKey("ui_font_preset")
        val FONT_WEIGHT_OFFSET = intPreferencesKey("font_weight_offset")
        val FONT_SIZE_SCALE = floatPreferencesKey("font_size_scale")
        val CUSTOM_UI_FONT_PATH = stringPreferencesKey("custom_ui_font_path")
        val CUSTOM_CODE_FONT_PATH = stringPreferencesKey("custom_code_font_path")
        val CHAT_FONT_SIZE = stringPreferencesKey("chat_font_size")
        val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback")
        val CODE_BLOCK_WRAP = booleanPreferencesKey("code_block_wrap")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val COMPOSER_ENTER_BEHAVIOR = stringPreferencesKey("composer_enter_behavior")
        val DEFAULT_WORKSPACE_MODE = stringPreferencesKey("default_workspace_mode")
        val WORKTREE_START_FROM_ORIGIN = booleanPreferencesKey("worktree_start_from_origin")
        val WORKTREE_START_FROM_ORIGIN_POLICY = stringPreferencesKey("worktree_start_from_origin_policy")
        val WORKTREE_SUBMODULE_POLICY = stringPreferencesKey("worktree_submodule_policy")
        val WORKTREE_BRANCH_NAMING_STRATEGY = stringPreferencesKey("worktree_branch_naming_strategy")
        val WORKTREE_BRANCH_PREFIX = stringPreferencesKey("worktree_branch_prefix")
        val SAVED_HOSTS = stringPreferencesKey("saved_hosts")
        val ENDPOINT_CANDIDATES = stringSetPreferencesKey("endpoint_candidates")
        val ENDPOINT_CANDIDATES_BY_HOST = stringPreferencesKey("endpoint_candidates_by_host")
        val TSNET_ENABLED = booleanPreferencesKey("tsnet_enabled")
        val TSNET_AUTH_KEY = stringPreferencesKey("tsnet_auth_key")
        val COLLAPSED_PROJECTS = stringSetPreferencesKey("collapsed_projects")
        val VOICE_ENGINE = stringPreferencesKey("voice_engine")
        val VOICE_LOCAL_MODEL_ID = stringPreferencesKey("voice_local_model_id")
        val VOICE_DOWNLOAD_MIRROR = stringPreferencesKey("voice_download_mirror")
        val VOICE_LANGUAGE = stringPreferencesKey("voice_language")
        val VOICE_CONTINUOUS = booleanPreferencesKey("voice_continuous")
        val VOICE_AUTO_SEND = booleanPreferencesKey("voice_auto_send")
        val OFFLINE_OUTBOX_JSON = stringPreferencesKey("offline_outbox_json")
        val THREAD_DRAFTS_JSON = stringPreferencesKey("thread_drafts_json")
        val THREAD_BOOKMARKS_JSON = stringPreferencesKey("thread_bookmarks_json")
        val VOICE_WHISPER_ENDPOINT = stringPreferencesKey("voice_whisper_endpoint")
        val VOICE_WHISPER_API_KEY = stringPreferencesKey("voice_whisper_api_key")
        val VOICE_WHISPER_MODEL = stringPreferencesKey("voice_whisper_model")
        val VOICE_WHISPER_PROMPT = stringPreferencesKey("voice_whisper_prompt")
        val SIDE_TODO_VERTICAL_BIAS = floatPreferencesKey("side_todo_vertical_bias")
        val HIDE_COMPLETED_SIDE_TODO = booleanPreferencesKey("hide_completed_side_todo")
        val HIDE_COMPLETED_SIDE_SUBAGENTS = booleanPreferencesKey("hide_completed_side_subagents")
        val DRAWER_ROW_DENSITY = stringPreferencesKey("drawer_row_density")
        val THREAD_ROW_TITLE_MAX_LINES = intPreferencesKey("thread_row_title_max_lines")
        val THREAD_ROW_META_SLOTS = stringSetPreferencesKey("thread_row_meta_slots")
        val THREAD_ROW_SHOW_ELAPSED_TIMER = booleanPreferencesKey("thread_row_show_elapsed_timer")
        val FOLLOW_UP_BEHAVIOR = stringPreferencesKey("follow_up_behavior")
        val OPEN_THREAD_AT_LAST_USER_MESSAGE = booleanPreferencesKey("open_thread_at_last_user_message")
        val STREAMING_HAPTICS_ENABLED = booleanPreferencesKey("streaming_haptics_enabled")
        val RESIZE_IMAGE_ATTACHMENTS = booleanPreferencesKey("resize_image_attachments")
    }

    internal companion object {
        fun applyAccentOverrideArgb(prefs: MutablePreferences, argb: Long?) {
            if (argb == null) prefs -= Keys.ACCENT_OVERRIDE_ARGB else prefs[Keys.ACCENT_OVERRIDE_ARGB] = argb
        }

        fun applyMinimalThemePreset(prefs: MutablePreferences, isDark: Boolean, presetId: String) {
            prefs[Keys.DYNAMIC_COLORS] = false
            if (isDark) {
                prefs[Keys.DARK_THEME_PRESET_ID] = presetId
                prefs -= Keys.DARK_SEED_BG_ARGB
                prefs -= Keys.DARK_SEED_FG_ARGB
                prefs -= Keys.DARK_SEED_PRIMARY_ARGB
            } else {
                prefs[Keys.LIGHT_THEME_PRESET_ID] = presetId
                prefs -= Keys.LIGHT_SEED_BG_ARGB
                prefs -= Keys.LIGHT_SEED_FG_ARGB
                prefs -= Keys.LIGHT_SEED_PRIMARY_ARGB
            }
        }

        fun applyMinimalThemeSeed(
            prefs: MutablePreferences,
            isDark: Boolean,
            slot: String,
            argb: Long?,
        ) {
            if (argb != null) prefs[Keys.DYNAMIC_COLORS] = false
            val key = when {
                isDark && slot == "bg" -> Keys.DARK_SEED_BG_ARGB
                isDark && slot == "fg" -> Keys.DARK_SEED_FG_ARGB
                isDark && slot == "primary" -> Keys.DARK_SEED_PRIMARY_ARGB
                !isDark && slot == "bg" -> Keys.LIGHT_SEED_BG_ARGB
                !isDark && slot == "fg" -> Keys.LIGHT_SEED_FG_ARGB
                else -> Keys.LIGHT_SEED_PRIMARY_ARGB
            }
            if (argb == null) prefs -= key else prefs[key] = argb
        }

        fun applyResetMinimalThemeSeeds(prefs: MutablePreferences, isDark: Boolean) {
            if (isDark) {
                prefs -= Keys.DARK_SEED_BG_ARGB
                prefs -= Keys.DARK_SEED_FG_ARGB
                prefs -= Keys.DARK_SEED_PRIMARY_ARGB
            } else {
                prefs -= Keys.LIGHT_SEED_BG_ARGB
                prefs -= Keys.LIGHT_SEED_FG_ARGB
                prefs -= Keys.LIGHT_SEED_PRIMARY_ARGB
            }
        }
    }

    val flow: Flow<AppPreferences> =
        context.keyCodeDataStore.data.map { prefs ->
            val url = prefs[Keys.BASE_URL]?.trim().orEmpty()
            val token = SecureTokenCipher.decrypt(prefs[Keys.ACCESS_TOKEN]?.trim().orEmpty())
            val creds =
                if (url.isNotEmpty() && token.isNotEmpty()) {
                    ConnectionCredentials(
                        baseUrl = url,
                        accessToken = token,
                        environmentId = prefs[Keys.ENV_ID].orEmpty(),
                        hostname = prefs[Keys.HOSTNAME].orEmpty(),
                    )
                } else {
                    null
                }
            val savedHostsRaw = prefs[Keys.SAVED_HOSTS].orEmpty()
            val parsedHosts =
                if (savedHostsRaw.isNotBlank()) {
                    runCatching {
                        outboxJson.decodeFromString<List<ConnectionCredentials>>(savedHostsRaw).map { host ->
                            host.copy(accessToken = SecureTokenCipher.decrypt(host.accessToken))
                        }
                    }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            val enrichedCreds = creds?.let { c ->
                val matched = parsedHosts.firstOrNull { it.environmentId == c.environmentId || it.baseUrl == c.baseUrl }
                if (matched != null) {
                    c.copy(
                        label = matched.label,
                        badgeColorHex = matched.badgeColorHex,
                        addedAt = matched.addedAt,
                    )
                } else {
                    c
                }
            }
            val allHosts =
                if (enrichedCreds != null && parsedHosts.none { it.environmentId == enrichedCreds.environmentId || it.baseUrl == enrichedCreds.baseUrl }) {
                    listOf(enrichedCreds) + parsedHosts
                } else if (parsedHosts.isNotEmpty()) {
                    parsedHosts
                } else if (enrichedCreds != null) {
                    listOf(enrichedCreds)
                } else {
                    emptyList()
                }
            AppPreferences(
                credentials = enrichedCreds,
                backgroundNotificationsEnabled = prefs[Keys.BG_NOTIFICATIONS] ?: true,
                keepAliveMode =
                    prefs[Keys.KEEP_ALIVE_MODE]?.let {
                        runCatching { KeepAliveMode.valueOf(it) }.getOrNull()
                    } ?: KeepAliveMode.SMART,
                notifyOnComplete = prefs[Keys.NOTIFY_COMPLETE] ?: true,
                notifyOnError = prefs[Keys.NOTIFY_ERROR] ?: true,
                notifyOnApproval = prefs[Keys.NOTIFY_APPROVAL] ?: true,
                notifySound = prefs[Keys.NOTIFY_SOUND] ?: true,
                liveUpdatesEnabled = prefs[Keys.LIVE_UPDATES_ENABLED] ?: true,
                liveUpdatesShowDetails = prefs[Keys.LIVE_UPDATES_SHOW_DETAILS] ?: true,
                frameRateMode = prefs[Keys.FRAME_RATE_MODE] ?: "auto",
                themeMode =
                    prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                        ?: ThemeMode.SYSTEM,
                dynamicColors = prefs[Keys.DYNAMIC_COLORS] ?: false,
                accentOverrideArgb = prefs[Keys.ACCENT_OVERRIDE_ARGB],
                contrastBoost = (prefs[Keys.CONTRAST_BOOST] ?: 0f).coerceIn(0f, 1f),
                oledPureBlack = prefs[Keys.OLED_PURE_BLACK] ?: false,
                darkThemePresetId = prefs[Keys.DARK_THEME_PRESET_ID]?.takeIf { it.isNotBlank() }
                    ?: dev.keycode.app.ui.theme.DEFAULT_DARK_PRESET_ID,
                lightThemePresetId = prefs[Keys.LIGHT_THEME_PRESET_ID]?.takeIf { it.isNotBlank() }
                    ?: dev.keycode.app.ui.theme.DEFAULT_LIGHT_PRESET_ID,
                darkSeedBgArgb = prefs[Keys.DARK_SEED_BG_ARGB],
                darkSeedFgArgb = prefs[Keys.DARK_SEED_FG_ARGB],
                darkSeedPrimaryArgb = prefs[Keys.DARK_SEED_PRIMARY_ARGB],
                lightSeedBgArgb = prefs[Keys.LIGHT_SEED_BG_ARGB],
                lightSeedFgArgb = prefs[Keys.LIGHT_SEED_FG_ARGB],
                lightSeedPrimaryArgb = prefs[Keys.LIGHT_SEED_PRIMARY_ARGB],
                activeThemePackId = dev.keycode.app.ui.theme.migrateLegacyThemePackId(
                    prefs[Keys.ACTIVE_THEME_PACK_ID].orEmpty(),
                ),
                themePackShowComposerPeek = prefs[Keys.THEME_PACK_SHOW_COMPOSER_PEEK] ?: true,
                themePackUseAltAvatar = prefs[Keys.THEME_PACK_USE_ALT_AVATAR] ?: false,
                themePackApplyPalette = prefs[Keys.THEME_PACK_APPLY_PALETTE] ?: true,
                themePackApplyTypography = prefs[Keys.THEME_PACK_APPLY_TYPOGRAPHY] ?: true,
                themePackEnvironmentLevel = prefs[Keys.THEME_PACK_ENVIRONMENT_LEVEL] ?: "GENTLE",
                themePackParallaxEnabled = prefs[Keys.THEME_PACK_PARALLAX_ENABLED] ?: true,
                favoriteThemePackIds = (prefs[Keys.FAVORITE_THEME_PACK_IDS] ?: emptySet())
                    .map { dev.keycode.app.ui.theme.migrateLegacyThemePackId(it) }
                    .filter { it.isNotBlank() }
                    .toSet(),
                themePackAutoRotateOnLaunch = prefs[Keys.THEME_PACK_AUTO_ROTATE] ?: false,
                themeWorkshopFeedUrls = (prefs[Keys.THEME_WORKSHOP_FEED_URLS] ?: emptySet())
                    .map { it.trim() }
                    .filter { it.startsWith("http://") || it.startsWith("https://") }
                    .toSet(),
                uiFontPreset = prefs[Keys.UI_FONT_PRESET] ?: "apsis_mono_hybrid",
                fontWeightOffset = (prefs[Keys.FONT_WEIGHT_OFFSET] ?: 0).coerceIn(-100, 300),
                fontSizeScale = (prefs[Keys.FONT_SIZE_SCALE] ?: 1.0f).coerceIn(0.85f, 1.20f),
                customUiFontPath = prefs[Keys.CUSTOM_UI_FONT_PATH].orEmpty(),
                customCodeFontPath = prefs[Keys.CUSTOM_CODE_FONT_PATH].orEmpty(),
                toolDisplayMode =
                    prefs[Keys.TOOL_DISPLAY]?.let {
                        runCatching { ToolDisplayMode.valueOf(it) }.getOrNull()
                    } ?: ToolDisplayMode.ALL,
                showThinking = prefs[Keys.SHOW_THINKING] ?: true,
                chatFontSize = prefs[Keys.CHAT_FONT_SIZE] ?: "medium",
                hapticFeedbackEnabled = prefs[Keys.HAPTIC_FEEDBACK] ?: true,
                codeBlockWrap = prefs[Keys.CODE_BLOCK_WRAP] ?: false,
                keepScreenOnWhileStreaming = prefs[Keys.KEEP_SCREEN_ON] ?: true,
                composerEnterBehavior = prefs[Keys.COMPOSER_ENTER_BEHAVIOR] ?: "send",
                defaultWorkspaceMode = prefs[Keys.DEFAULT_WORKSPACE_MODE] ?: "root",
                worktreeStartFromOriginPolicy =
                    prefs[Keys.WORKTREE_START_FROM_ORIGIN_POLICY]
                        ?.takeIf { it == "origin" || it == "inherit" || it == "local" }
                        ?: when (prefs[Keys.WORKTREE_START_FROM_ORIGIN]) {
                            true -> "origin"
                            false -> "local"
                            null -> "origin"
                        },
                worktreeSubmodulePolicy = prefs[Keys.WORKTREE_SUBMODULE_POLICY] ?: "inherit",
                worktreeBranchNamingStrategy = prefs[Keys.WORKTREE_BRANCH_NAMING_STRATEGY] ?: "static",
                worktreeBranchPrefix = prefs[Keys.WORKTREE_BRANCH_PREFIX] ?: "kc",
                savedHosts = allHosts,
                endpointCandidatesByHost = run {
                    val rawByHost = prefs[Keys.ENDPOINT_CANDIDATES_BY_HOST].orEmpty()
                    val parsed =
                        if (rawByHost.isNotBlank()) {
                            runCatching {
                                outboxJson.decodeFromString<Map<String, List<String>>>(rawByHost)
                            }.getOrDefault(emptyMap())
                        } else {
                            emptyMap()
                        }
                    if (parsed.isNotEmpty()) {
                        parsed
                    } else if (allHosts.size <= 1 && !enrichedCreds?.environmentId.isNullOrBlank()) {
                        val legacy = prefs[Keys.ENDPOINT_CANDIDATES] ?: emptySet()
                        val normalized = EndpointProber.normalize(legacy)
                        if (normalized.isNotEmpty()) {
                            mapOf(enrichedCreds!!.environmentId to normalized)
                        } else {
                            emptyMap()
                        }
                    } else {
                        emptyMap()
                    }
                },
            tsnetEnabled = prefs[Keys.TSNET_ENABLED] ?: false,
            tsnetAuthKey = SecureTokenCipher.decrypt(prefs[Keys.TSNET_AUTH_KEY].orEmpty()),
                collapsedProjects = prefs[Keys.COLLAPSED_PROJECTS] ?: emptySet(),
                voiceEngine = prefs[Keys.VOICE_ENGINE] ?: "system",
                voiceLocalModelId = prefs[Keys.VOICE_LOCAL_MODEL_ID] ?: "sensevoice-small-int8",
                voiceDownloadMirror = prefs[Keys.VOICE_DOWNLOAD_MIRROR] ?: "hf-mirror",
                voiceLanguage = prefs[Keys.VOICE_LANGUAGE] ?: "zh-CN",
                voiceContinuous = prefs[Keys.VOICE_CONTINUOUS] ?: true,
                voiceAutoSend = prefs[Keys.VOICE_AUTO_SEND] ?: false,
                voiceWhisperEndpoint = prefs[Keys.VOICE_WHISPER_ENDPOINT]
                    ?: "https://api.groq.com/openai/v1/audio/transcriptions",
                voiceWhisperApiKey = prefs[Keys.VOICE_WHISPER_API_KEY].orEmpty(),
                voiceWhisperModel = prefs[Keys.VOICE_WHISPER_MODEL] ?: "whisper-large-v3-turbo",
                voiceWhisperPrompt = prefs[Keys.VOICE_WHISPER_PROMPT]
                    ?: "中英文编程对话：Git, Worktree, Kotlin, Compose, TypeScript, API, Daemon, Bug, PR",
                sideTodoVerticalBias = (prefs[Keys.SIDE_TODO_VERTICAL_BIAS] ?: -0.24f).coerceIn(-0.62f, 0.56f),
                hideCompletedSideTodo = prefs[Keys.HIDE_COMPLETED_SIDE_TODO] ?: false,
                hideCompletedSideSubagents = prefs[Keys.HIDE_COMPLETED_SIDE_SUBAGENTS] ?: false,
                drawerRowDensity = prefs[Keys.DRAWER_ROW_DENSITY] ?: "compact",
                threadRowTitleMaxLines = (prefs[Keys.THREAD_ROW_TITLE_MAX_LINES] ?: 1).coerceIn(1, 2),
                threadRowMetaSlots = dev.keycode.app.ui.components.ThreadRowMetaSlot.normalize(prefs[Keys.THREAD_ROW_META_SLOTS]),
                threadRowShowElapsedTimer = prefs[Keys.THREAD_ROW_SHOW_ELAPSED_TIMER] ?: true,
                followUpBehavior = prefs[Keys.FOLLOW_UP_BEHAVIOR] ?: "steer",
                openThreadAtLastUserMessage = prefs[Keys.OPEN_THREAD_AT_LAST_USER_MESSAGE] ?: false,
                streamingHapticsEnabled = prefs[Keys.STREAMING_HAPTICS_ENABLED] ?: false,
                resizeImageAttachments = prefs[Keys.RESIZE_IMAGE_ATTACHMENTS] ?: true,
            )
        }

    /** 按主机 environmentId 隔离记录自动选路候选地址（去重、限长，并清理旧全局键）。 */
    suspend fun saveEndpointCandidates(
        environmentId: String,
        urls: Collection<String>,
    ) {
        val envId = environmentId.trim()
        if (envId.isEmpty() || urls.isEmpty()) return
        context.keyCodeDataStore.edit { prefs ->
            val rawByHost = prefs[Keys.ENDPOINT_CANDIDATES_BY_HOST].orEmpty()
            val current =
                if (rawByHost.isNotBlank()) {
                    runCatching {
                        outboxJson.decodeFromString<Map<String, List<String>>>(rawByHost)
                    }.getOrDefault(emptyMap())
                } else {
                    emptyMap()
                }
            val merged = EndpointProber.normalize((current[envId].orEmpty()) + urls).takeLast(12)
            val updated = current.toMutableMap().apply { put(envId, merged) }
            prefs[Keys.ENDPOINT_CANDIDATES_BY_HOST] = outboxJson.encodeToString(updated)
            prefs -= Keys.ENDPOINT_CANDIDATES
        }
    }

    suspend fun setTsnetEnabled(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.TSNET_ENABLED] = enabled }
    }

    suspend fun setSideTodoVerticalBias(bias: Float) {
        context.keyCodeDataStore.edit { it[Keys.SIDE_TODO_VERTICAL_BIAS] = bias.coerceIn(-0.62f, 0.56f) }
    }

    suspend fun setHideCompletedSideTodo(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.HIDE_COMPLETED_SIDE_TODO] = enabled }
    }

    suspend fun setHideCompletedSideSubagents(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.HIDE_COMPLETED_SIDE_SUBAGENTS] = enabled }
    }

    suspend fun setTsnetAuthKey(key: String) {
        context.keyCodeDataStore.edit { it[Keys.TSNET_AUTH_KEY] = SecureTokenCipher.encrypt(key.trim()) }
    }

    suspend fun saveCredentials(creds: ConnectionCredentials) {
        context.keyCodeDataStore.edit { prefs ->
            val encToken = SecureTokenCipher.encrypt(creds.accessToken)
            prefs[Keys.BASE_URL] = creds.baseUrl.trimEnd('/')
            prefs[Keys.ACCESS_TOKEN] = encToken
            prefs[Keys.ENV_ID] = creds.environmentId
            prefs[Keys.HOSTNAME] = creds.hostname

            val raw = prefs[Keys.SAVED_HOSTS].orEmpty()
            val existing =
                if (raw.isNotBlank()) {
                    runCatching { outboxJson.decodeFromString<List<ConnectionCredentials>>(raw) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            val prevMeta = existing.firstOrNull { it.environmentId == creds.environmentId || it.baseUrl == creds.baseUrl }
            val filtered = existing.filterNot { it.environmentId == creds.environmentId || it.baseUrl == creds.baseUrl }
            val encryptedEntry = creds.copy(
                accessToken = encToken,
                label = creds.label.ifBlank { prevMeta?.label.orEmpty() },
                badgeColorHex = creds.badgeColorHex.ifBlank { prevMeta?.badgeColorHex.orEmpty() },
            )
            // existing 中的 token 已加密保存，避免重复加密
            val updated = listOf(encryptedEntry) + filtered
            prefs[Keys.SAVED_HOSTS] = outboxJson.encodeToString(updated)
        }
    }

    suspend fun updateHostProfile(environmentId: String, label: String, badgeColorHex: String) {
        context.keyCodeDataStore.edit { prefs ->
            val raw = prefs[Keys.SAVED_HOSTS].orEmpty()
            val existing =
                if (raw.isNotBlank()) {
                    runCatching { outboxJson.decodeFromString<List<ConnectionCredentials>>(raw) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            val hasEntry = existing.any { it.environmentId == environmentId }
            val updated = if (hasEntry) {
                existing.map { host ->
                    if (host.environmentId == environmentId) {
                        host.copy(label = label.trim(), badgeColorHex = badgeColorHex.trim())
                    } else {
                        host
                    }
                }
            } else {
                val url = prefs[Keys.BASE_URL]?.trim().orEmpty()
                val encToken = prefs[Keys.ACCESS_TOKEN]?.trim().orEmpty()
                val curEnv = prefs[Keys.ENV_ID].orEmpty()
                val curHost = prefs[Keys.HOSTNAME].orEmpty()
                if (curEnv == environmentId && url.isNotEmpty() && encToken.isNotEmpty()) {
                    listOf(
                        ConnectionCredentials(
                            baseUrl = url,
                            accessToken = encToken,
                            environmentId = curEnv,
                            hostname = curHost,
                            label = label.trim(),
                            badgeColorHex = badgeColorHex.trim(),
                        ),
                    ) + existing
                } else {
                    existing
                }
            }
            prefs[Keys.SAVED_HOSTS] = outboxJson.encodeToString(updated)
        }
    }

    suspend fun switchHost(target: ConnectionCredentials) {
        context.keyCodeDataStore.edit { prefs ->
            prefs[Keys.BASE_URL] = target.baseUrl.trimEnd('/')
            prefs[Keys.ACCESS_TOKEN] = SecureTokenCipher.encrypt(target.accessToken)
            prefs[Keys.ENV_ID] = target.environmentId
            prefs[Keys.HOSTNAME] = target.hostname
        }
    }

    suspend fun removeHost(environmentId: String) {
        context.keyCodeDataStore.edit { prefs ->
            val raw = prefs[Keys.SAVED_HOSTS].orEmpty()
            val existing =
                if (raw.isNotBlank()) {
                    runCatching { Json.decodeFromString<List<ConnectionCredentials>>(raw) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            val filtered = existing.filterNot { it.environmentId == environmentId }
            prefs[Keys.SAVED_HOSTS] = Json.encodeToString(filtered)

            val rawByHost = prefs[Keys.ENDPOINT_CANDIDATES_BY_HOST].orEmpty()
            if (rawByHost.isNotBlank()) {
                val parsedByHost =
                    runCatching {
                        outboxJson.decodeFromString<Map<String, List<String>>>(rawByHost)
                    }.getOrDefault(emptyMap())
                if (parsedByHost.containsKey(environmentId)) {
                    val updatedByHost = parsedByHost.toMutableMap().apply { remove(environmentId) }
                    prefs[Keys.ENDPOINT_CANDIDATES_BY_HOST] = outboxJson.encodeToString(updatedByHost)
                }
            }

            val currentEnvId = prefs[Keys.ENV_ID]
            if (currentEnvId == environmentId) {
                val next = filtered.firstOrNull()
                if (next != null) {
                    prefs[Keys.BASE_URL] = next.baseUrl
                    prefs[Keys.ACCESS_TOKEN] = SecureTokenCipher.encrypt(next.accessToken)
                    prefs[Keys.ENV_ID] = next.environmentId
                    prefs[Keys.HOSTNAME] = next.hostname
                } else {
                    prefs -= Keys.BASE_URL
                    prefs -= Keys.ACCESS_TOKEN
                    prefs -= Keys.ENV_ID
                    prefs -= Keys.HOSTNAME
                }
            }
        }
    }

    suspend fun clearCredentials() {
        context.keyCodeDataStore.edit { prefs ->
            prefs -= Keys.BASE_URL
            prefs -= Keys.ACCESS_TOKEN
            prefs -= Keys.ENV_ID
            prefs -= Keys.HOSTNAME
        }
    }

    suspend fun setCollapsedProjects(ids: Set<String>) {
        context.keyCodeDataStore.edit { it[Keys.COLLAPSED_PROJECTS] = ids }
    }

    suspend fun setDrawerRowDensity(density: String) {
        val normalized = if (density.equals("detailed", ignoreCase = true)) "detailed" else "compact"
        context.keyCodeDataStore.edit { it[Keys.DRAWER_ROW_DENSITY] = normalized }
    }

    suspend fun setBackgroundNotifications(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.BG_NOTIFICATIONS] = enabled }
    }

    suspend fun setKeepAliveMode(mode: KeepAliveMode) {
        context.keyCodeDataStore.edit { it[Keys.KEEP_ALIVE_MODE] = mode.name }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.keyCodeDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDynamicColors(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.DYNAMIC_COLORS] = enabled }
    }

    suspend fun setToolDisplayMode(mode: ToolDisplayMode) {
        context.keyCodeDataStore.edit { it[Keys.TOOL_DISPLAY] = mode.name }
    }

    suspend fun setShowThinking(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.SHOW_THINKING] = enabled }
    }

    suspend fun setNotifyOnComplete(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.NOTIFY_COMPLETE] = enabled }
    }

    suspend fun setNotifyOnError(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.NOTIFY_ERROR] = enabled }
    }

    suspend fun setNotifyOnApproval(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.NOTIFY_APPROVAL] = enabled }
    }

    suspend fun setNotifySound(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.NOTIFY_SOUND] = enabled }
    }

    suspend fun setChatFontSize(size: String) {
        context.keyCodeDataStore.edit { it[Keys.CHAT_FONT_SIZE] = size }
    }

    suspend fun setHapticFeedback(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.HAPTIC_FEEDBACK] = enabled }
    }

    suspend fun setCodeBlockWrap(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.CODE_BLOCK_WRAP] = enabled }
    }

    suspend fun setKeepScreenOnWhileStreaming(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.KEEP_SCREEN_ON] = enabled }
    }

    suspend fun setComposerEnterBehavior(behavior: String) {
        context.keyCodeDataStore.edit { it[Keys.COMPOSER_ENTER_BEHAVIOR] = behavior }
    }

    suspend fun setDefaultWorkspaceMode(mode: String) {
        context.keyCodeDataStore.edit { it[Keys.DEFAULT_WORKSPACE_MODE] = mode }
    }

    suspend fun setWorktreeStartFromOriginPolicy(policy: String) {
        val normalized = when (policy) {
            "origin", "inherit", "local" -> policy
            else -> "origin"
        }
        context.keyCodeDataStore.edit {
            it[Keys.WORKTREE_START_FROM_ORIGIN_POLICY] = normalized
            when (normalized) {
                "origin" -> it[Keys.WORKTREE_START_FROM_ORIGIN] = true
                "local" -> it[Keys.WORKTREE_START_FROM_ORIGIN] = false
                else -> it -= Keys.WORKTREE_START_FROM_ORIGIN
            }
        }
    }

    suspend fun setWorktreeSubmodulePolicy(policy: String) {
        context.keyCodeDataStore.edit { it[Keys.WORKTREE_SUBMODULE_POLICY] = policy }
    }

    suspend fun setWorktreeBranchNamingStrategy(strategy: String) {
        context.keyCodeDataStore.edit { it[Keys.WORKTREE_BRANCH_NAMING_STRATEGY] = strategy }
    }

    suspend fun setWorktreeBranchPrefix(prefix: String) {
        context.keyCodeDataStore.edit { it[Keys.WORKTREE_BRANCH_PREFIX] = prefix }
    }

    suspend fun setLiveUpdatesEnabled(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.LIVE_UPDATES_ENABLED] = enabled }
    }

    suspend fun setLiveUpdatesShowDetails(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.LIVE_UPDATES_SHOW_DETAILS] = enabled }
    }

    suspend fun setFrameRateMode(mode: String) {
        context.keyCodeDataStore.edit { it[Keys.FRAME_RATE_MODE] = mode }
    }

    suspend fun setAccentOverrideArgb(argb: Long?) {
        context.keyCodeDataStore.edit { applyAccentOverrideArgb(it, argb) }
    }

    suspend fun setContrastBoost(boost: Float) {
        context.keyCodeDataStore.edit { it[Keys.CONTRAST_BOOST] = boost.coerceIn(0f, 1f) }
    }

    suspend fun setOledPureBlack(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.OLED_PURE_BLACK] = enabled }
    }

    suspend fun setMinimalThemePreset(isDark: Boolean, presetId: String) {
        context.keyCodeDataStore.edit { applyMinimalThemePreset(it, isDark, presetId) }
    }

    suspend fun setMinimalThemeSeed(
        isDark: Boolean,
        slot: String, // "bg" | "fg" | "primary"
        argb: Long?,
    ) {
        context.keyCodeDataStore.edit { prefs ->
            applyMinimalThemeSeed(prefs, isDark, slot, argb)
        }
    }

    suspend fun resetMinimalThemeSeeds(isDark: Boolean) {
        context.keyCodeDataStore.edit { prefs ->
            applyResetMinimalThemeSeeds(prefs, isDark)
        }
    }

    suspend fun activateThemePack(
        packId: String,
        suggestedMode: ThemeMode? = null,
    ) {
        context.keyCodeDataStore.edit {
            it[Keys.ACTIVE_THEME_PACK_ID] = packId
            suggestedMode?.let { mode -> it[Keys.THEME_MODE] = mode.name }
            it[Keys.THEME_PACK_SHOW_COMPOSER_PEEK] = true
            it[Keys.THEME_PACK_USE_ALT_AVATAR] = false
        }
    }

    suspend fun clearThemePack() {
        context.keyCodeDataStore.edit {
            it[Keys.ACTIVE_THEME_PACK_ID] = ""
        }
    }

    suspend fun setThemePackShowComposerPeek(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.THEME_PACK_SHOW_COMPOSER_PEEK] = enabled }
    }

    suspend fun setThemePackUseAltAvatar(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.THEME_PACK_USE_ALT_AVATAR] = enabled }
    }

    suspend fun setThemePackApplyPalette(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.THEME_PACK_APPLY_PALETTE] = enabled }
    }

    suspend fun setThemePackApplyTypography(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.THEME_PACK_APPLY_TYPOGRAPHY] = enabled }
    }

    suspend fun setThemePackEnvironmentLevel(levelKey: String) {
        context.keyCodeDataStore.edit { it[Keys.THEME_PACK_ENVIRONMENT_LEVEL] = levelKey.trim() }
    }

    suspend fun setThemePackParallaxEnabled(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.THEME_PACK_PARALLAX_ENABLED] = enabled }
    }

    suspend fun toggleFavoriteThemePack(packId: String) {
        val target = dev.keycode.app.ui.theme.migrateLegacyThemePackId(packId)
        if (target.isBlank()) return
        context.keyCodeDataStore.edit { prefs ->
            val current = (prefs[Keys.FAVORITE_THEME_PACK_IDS] ?: emptySet())
                .map { dev.keycode.app.ui.theme.migrateLegacyThemePackId(it) }
                .filter { it.isNotBlank() }
                .toSet()
            prefs[Keys.FAVORITE_THEME_PACK_IDS] = if (target in current) current - target else current + target
        }
    }

    suspend fun removeFavoriteThemePack(packId: String) {
        val target = dev.keycode.app.ui.theme.migrateLegacyThemePackId(packId)
        if (target.isBlank()) return
        context.keyCodeDataStore.edit { prefs ->
            val raw = prefs[Keys.FAVORITE_THEME_PACK_IDS] ?: return@edit
            val current = raw
                .map { dev.keycode.app.ui.theme.migrateLegacyThemePackId(it) }
                .filter { it.isNotBlank() }
                .toSet()
            if (target in current || current != raw) {
                prefs[Keys.FAVORITE_THEME_PACK_IDS] = current - target
            }
        }
    }

    suspend fun setThemePackAutoRotateOnLaunch(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.THEME_PACK_AUTO_ROTATE] = enabled }
    }

    suspend fun addThemeWorkshopFeedUrl(url: String) {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return
        context.keyCodeDataStore.edit { prefs ->
            val current = prefs[Keys.THEME_WORKSHOP_FEED_URLS] ?: emptySet()
            prefs[Keys.THEME_WORKSHOP_FEED_URLS] = current + clean
        }
    }

    suspend fun removeThemeWorkshopFeedUrl(url: String) {
        val clean = url.trim()
        context.keyCodeDataStore.edit { prefs ->
            val current = prefs[Keys.THEME_WORKSHOP_FEED_URLS] ?: return@edit
            prefs[Keys.THEME_WORKSHOP_FEED_URLS] = current - clean
        }
    }

    suspend fun setUiFontPreset(preset: String) {
        context.keyCodeDataStore.edit { it[Keys.UI_FONT_PRESET] = preset }
    }

    suspend fun setFontWeightOffset(offset: Int) {
        context.keyCodeDataStore.edit { it[Keys.FONT_WEIGHT_OFFSET] = offset.coerceIn(-100, 300) }
    }

    suspend fun setFontSizeScale(scale: Float) {
        context.keyCodeDataStore.edit { it[Keys.FONT_SIZE_SCALE] = scale.coerceIn(0.85f, 1.20f) }
    }

    suspend fun setCustomUiFontPath(path: String) {
        context.keyCodeDataStore.edit { it[Keys.CUSTOM_UI_FONT_PATH] = path }
    }

    suspend fun setCustomCodeFontPath(path: String) {
        context.keyCodeDataStore.edit { it[Keys.CUSTOM_CODE_FONT_PATH] = path }
    }

    suspend fun setVoiceEngine(engine: String) {
        context.keyCodeDataStore.edit { it[Keys.VOICE_ENGINE] = engine }
    }

    suspend fun setVoiceLocalModelId(modelId: String) {
        context.keyCodeDataStore.edit { it[Keys.VOICE_LOCAL_MODEL_ID] = modelId }
    }

    suspend fun setVoiceDownloadMirror(mirror: String) {
        context.keyCodeDataStore.edit { it[Keys.VOICE_DOWNLOAD_MIRROR] = mirror }
    }

    suspend fun setVoiceLanguage(language: String) {
        context.keyCodeDataStore.edit { it[Keys.VOICE_LANGUAGE] = language }
    }

    suspend fun setVoiceContinuous(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.VOICE_CONTINUOUS] = enabled }
    }

    suspend fun setVoiceAutoSend(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.VOICE_AUTO_SEND] = enabled }
    }

    suspend fun setVoiceWhisperEndpoint(endpoint: String) {
        context.keyCodeDataStore.edit { it[Keys.VOICE_WHISPER_ENDPOINT] = endpoint.trim() }
    }

    suspend fun setVoiceWhisperApiKey(apiKey: String) {
        context.keyCodeDataStore.edit { it[Keys.VOICE_WHISPER_API_KEY] = apiKey.trim() }
    }

    suspend fun setVoiceWhisperModel(model: String) {
        context.keyCodeDataStore.edit { it[Keys.VOICE_WHISPER_MODEL] = model.trim() }
    }

    suspend fun setVoiceWhisperPrompt(prompt: String) {
        context.keyCodeDataStore.edit { it[Keys.VOICE_WHISPER_PROMPT] = prompt }
    }

    suspend fun setFollowUpBehavior(behavior: String) {
        val clean = if (behavior.trim().equals("queue", ignoreCase = true)) "queue" else "steer"
        context.keyCodeDataStore.edit { it[Keys.FOLLOW_UP_BEHAVIOR] = clean }
    }

    suspend fun setOpenThreadAtLastUserMessage(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.OPEN_THREAD_AT_LAST_USER_MESSAGE] = enabled }
    }

    suspend fun setStreamingHapticsEnabled(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.STREAMING_HAPTICS_ENABLED] = enabled }
    }

    suspend fun setResizeImageAttachments(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.RESIZE_IMAGE_ATTACHMENTS] = enabled }
    }

    suspend fun setThreadRowTitleMaxLines(lines: Int) {
        context.keyCodeDataStore.edit { it[Keys.THREAD_ROW_TITLE_MAX_LINES] = lines.coerceIn(1, 2) }
    }

    suspend fun setThreadRowMetaSlots(slots: Set<String>) {
        val clean = dev.keycode.app.ui.components.ThreadRowMetaSlot.normalize(slots)
        context.keyCodeDataStore.edit { it[Keys.THREAD_ROW_META_SLOTS] = clean }
    }

    suspend fun setThreadRowShowElapsedTimer(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.THREAD_ROW_SHOW_ELAPSED_TIMER] = enabled }
    }

    suspend fun applyThreadRowPreset(preset: dev.keycode.app.ui.components.ThreadRowPreset) {
        context.keyCodeDataStore.edit {
            it[Keys.DRAWER_ROW_DENSITY] = preset.density.key
            it[Keys.THREAD_ROW_TITLE_MAX_LINES] = preset.titleMaxLines
            it[Keys.THREAD_ROW_META_SLOTS] = preset.slots
            it[Keys.THREAD_ROW_SHOW_ELAPSED_TIMER] = preset.showElapsedTimer
        }
    }

    private val outboxJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    suspend fun loadOfflineOutbox(): List<OfflineOutboxItem> {
        val raw = context.keyCodeDataStore.data.first()[Keys.OFFLINE_OUTBOX_JSON].orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            outboxJson.decodeFromString<List<OfflineOutboxItem>>(raw)
        }.getOrDefault(emptyList())
    }

    suspend fun saveOfflineOutbox(items: List<OfflineOutboxItem>) {
        val encoded = if (items.isEmpty()) {
            ""
        } else {
            outboxJson.encodeToString(items.take(30))
        }
        context.keyCodeDataStore.edit {
            if (encoded.isEmpty()) it -= Keys.OFFLINE_OUTBOX_JSON else it[Keys.OFFLINE_OUTBOX_JSON] = encoded
        }
    }

    suspend fun loadThreadDrafts(): Map<String, String> {
        val raw = context.keyCodeDataStore.data.first()[Keys.THREAD_DRAFTS_JSON].orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            normalizeThreadDraftsMap(outboxJson.decodeFromString<Map<String, String>>(raw))
        }.getOrDefault(emptyMap())
    }

    suspend fun saveThreadDrafts(drafts: Map<String, String>) {
        val normalized = normalizeThreadDraftsMap(drafts)
        val encoded = if (normalized.isEmpty()) "" else outboxJson.encodeToString(normalized)
        context.keyCodeDataStore.edit {
            if (encoded.isEmpty()) it -= Keys.THREAD_DRAFTS_JSON else it[Keys.THREAD_DRAFTS_JSON] = encoded
        }
    }

    /** Wave P12-3: 读取按会话 ID 存储的关键回复书签（消息 ID 列表）。 */
    suspend fun loadThreadBookmarks(): Map<String, List<String>> {
        val raw = context.keyCodeDataStore.data.first()[Keys.THREAD_BOOKMARKS_JSON].orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            normalizeThreadBookmarksMap(outboxJson.decodeFromString<Map<String, List<String>>>(raw))
        }.getOrDefault(emptyMap())
    }

    suspend fun saveThreadBookmarks(bookmarks: Map<String, List<String>>) {
        val normalized = normalizeThreadBookmarksMap(bookmarks)
        val encoded = if (normalized.isEmpty()) "" else outboxJson.encodeToString(normalized)
        context.keyCodeDataStore.edit {
            if (encoded.isEmpty()) it -= Keys.THREAD_BOOKMARKS_JSON else it[Keys.THREAD_BOOKMARKS_JSON] = encoded
        }
    }
}

internal fun normalizeThreadBookmarksMap(
    bookmarks: Map<String, List<String>>,
    maxThreads: Int = 80,
    maxPerThread: Int = 30,
): Map<String, List<String>> {
    if (bookmarks.isEmpty()) return emptyMap()
    val cleaned = LinkedHashMap<String, List<String>>()
    for ((k, ids) in bookmarks) {
        val key = k.trim()
        if (key.isEmpty()) continue
        val dedup = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct().takeLast(maxPerThread)
        if (dedup.isNotEmpty()) {
            cleaned[key] = dedup
        }
    }
    if (cleaned.size <= maxThreads) return cleaned
    val dropCount = cleaned.size - maxThreads
    val trimmed = LinkedHashMap<String, List<String>>(maxThreads)
    cleaned.entries.drop(dropCount).forEach { (k, v) -> trimmed[k] = v }
    return trimmed
}

internal fun normalizeThreadDraftsMap(
    drafts: Map<String, String>,
    maxThreads: Int = 50,
    maxCharsPerDraft: Int = 16_000,
): Map<String, String> {
    if (drafts.isEmpty()) return emptyMap()
    val cleaned = LinkedHashMap<String, String>()
    for ((k, v) in drafts) {
        val key = k.trim()
        if (key.isEmpty() || v.isBlank()) continue
        cleaned[key] = if (v.length > maxCharsPerDraft) v.take(maxCharsPerDraft) else v
    }
    if (cleaned.size <= maxThreads) return cleaned
    val dropCount = cleaned.size - maxThreads
    val trimmed = LinkedHashMap<String, String>(maxThreads)
    cleaned.entries.drop(dropCount).forEach { (k, v) -> trimmed[k] = v }
    return trimmed
}
