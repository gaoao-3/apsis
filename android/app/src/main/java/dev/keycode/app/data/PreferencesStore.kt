package dev.keycode.app.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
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
    val addedAt: Long = System.currentTimeMillis(),
)

enum class ThemeMode { SYSTEM, DARK, LIGHT }

enum class ToolDisplayMode { ALL, HIDE_SUCCESS, MINIMAL, ZEN }

data class AppPreferences(
    val credentials: ConnectionCredentials? = null,
    val backgroundNotificationsEnabled: Boolean = true,
    val notifyOnComplete: Boolean = true,
    val notifyOnError: Boolean = true,
    val notifyOnApproval: Boolean = true,
    val notifySound: Boolean = true,
    val notifyVibration: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val themePreset: ThemePreset = ThemePreset.T3_CODE,
    val dynamicColors: Boolean = true,
    val toolDisplayMode: ToolDisplayMode = ToolDisplayMode.ALL,
    val showThinking: Boolean = true,
    val chatFontSize: String = "medium",
    val hapticFeedbackEnabled: Boolean = true,
    val codeBlockWrap: Boolean = false,
    val keepScreenOnWhileStreaming: Boolean = true,
    val composerEnterBehavior: String = "send",
    val defaultWorkspaceMode: String = "root",
    val defaultRuntimeMode: String = "full-access",
    val responseStreamingMode: String = "stream",
    val autoArchiveInactive: Boolean = true,
    val inactiveDays: Int = 7,
    val worktreeStartFromOrigin: Boolean = true,
    val worktreeSubmodulePolicy: String = "inherit",
    val worktreeBranchNamingStrategy: String = "static",
    val worktreeBranchPrefix: String = "kc",
    val savedHosts: List<ConnectionCredentials> = emptyList(),
    /** 自动选路的候选地址（租户内多个可达地址，来自 daemon 的 /health 广播）。 */
    val endpointCandidates: List<String> = emptyList(),
    /** 是否启用内置 Tailscale（tsnet，不占 VPN 槽）。 */
    val tsnetEnabled: Boolean = false,
    /** 内置节点用的预授权 key；空表示走交互式登录。 */
    val tsnetAuthKey: String = "",
    val renderMath: Boolean = true,
    val collapsedProjects: Set<String> = emptySet(),
)

class PreferencesStore(
    private val context: Context,
) {
    private object Keys {
        val BASE_URL = stringPreferencesKey("base_url")
        val ACCESS_TOKEN = stringPreferencesKey("access_token")
        val ENV_ID = stringPreferencesKey("env_id")
        val HOSTNAME = stringPreferencesKey("hostname")
        val BG_NOTIFICATIONS = booleanPreferencesKey("bg_notifications")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val THEME_PRESET = stringPreferencesKey("theme_preset")
        val DYNAMIC_COLORS = booleanPreferencesKey("dynamic_colors")
        val TOOL_DISPLAY = stringPreferencesKey("tool_display")
        val SHOW_THINKING = booleanPreferencesKey("show_thinking")
        val NOTIFY_COMPLETE = booleanPreferencesKey("notify_complete")
        val NOTIFY_ERROR = booleanPreferencesKey("notify_error")
        val NOTIFY_APPROVAL = booleanPreferencesKey("notify_approval")
        val NOTIFY_SOUND = booleanPreferencesKey("notify_sound")
        val NOTIFY_VIBRATION = booleanPreferencesKey("notify_vibration")
        val CHAT_FONT_SIZE = stringPreferencesKey("chat_font_size")
        val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback")
        val CODE_BLOCK_WRAP = booleanPreferencesKey("code_block_wrap")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val COMPOSER_ENTER_BEHAVIOR = stringPreferencesKey("composer_enter_behavior")
        val DEFAULT_WORKSPACE_MODE = stringPreferencesKey("default_workspace_mode")
        val DEFAULT_RUNTIME_MODE = stringPreferencesKey("default_runtime_mode")
        val RESPONSE_STREAMING_MODE = stringPreferencesKey("response_streaming_mode")
        val AUTO_ARCHIVE_INACTIVE = booleanPreferencesKey("auto_archive_inactive")
        val INACTIVE_DAYS = intPreferencesKey("inactive_days")
        val WORKTREE_START_FROM_ORIGIN = booleanPreferencesKey("worktree_start_from_origin")
        val WORKTREE_SUBMODULE_POLICY = stringPreferencesKey("worktree_submodule_policy")
        val WORKTREE_BRANCH_NAMING_STRATEGY = stringPreferencesKey("worktree_branch_naming_strategy")
        val WORKTREE_BRANCH_PREFIX = stringPreferencesKey("worktree_branch_prefix")
        val SAVED_HOSTS = stringPreferencesKey("saved_hosts")
        val ENDPOINT_CANDIDATES = stringSetPreferencesKey("endpoint_candidates")
        val TSNET_ENABLED = booleanPreferencesKey("tsnet_enabled")
        val TSNET_AUTH_KEY = stringPreferencesKey("tsnet_auth_key")
        val RENDER_MATH = booleanPreferencesKey("render_math")
        val COLLAPSED_PROJECTS = stringSetPreferencesKey("collapsed_projects")
    }

    val flow: Flow<AppPreferences> =
        context.keyCodeDataStore.data.map { prefs ->
            val url = prefs[Keys.BASE_URL]?.trim().orEmpty()
            val token = prefs[Keys.ACCESS_TOKEN]?.trim().orEmpty()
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
                    runCatching { Json.decodeFromString<List<ConnectionCredentials>>(savedHostsRaw) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            val allHosts =
                if (creds != null && parsedHosts.none { it.environmentId == creds.environmentId || it.baseUrl == creds.baseUrl }) {
                    listOf(creds) + parsedHosts
                } else if (parsedHosts.isNotEmpty()) {
                    parsedHosts
                } else if (creds != null) {
                    listOf(creds)
                } else {
                    emptyList()
                }
            AppPreferences(
                credentials = creds,
                backgroundNotificationsEnabled = prefs[Keys.BG_NOTIFICATIONS] ?: true,
                notifyOnComplete = prefs[Keys.NOTIFY_COMPLETE] ?: true,
                notifyOnError = prefs[Keys.NOTIFY_ERROR] ?: true,
                notifyOnApproval = prefs[Keys.NOTIFY_APPROVAL] ?: true,
                notifySound = prefs[Keys.NOTIFY_SOUND] ?: true,
                notifyVibration = prefs[Keys.NOTIFY_VIBRATION] ?: true,
                themeMode =
                    prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                        ?: ThemeMode.SYSTEM,
                themePreset =
                    prefs[Keys.THEME_PRESET]?.let {
                        runCatching { ThemePreset.valueOf(it) }.getOrNull()
                    } ?: ThemePreset.T3_CODE,
                dynamicColors = prefs[Keys.DYNAMIC_COLORS] ?: true,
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
                defaultRuntimeMode = prefs[Keys.DEFAULT_RUNTIME_MODE] ?: "full-access",
                responseStreamingMode = prefs[Keys.RESPONSE_STREAMING_MODE] ?: "stream",
                autoArchiveInactive = prefs[Keys.AUTO_ARCHIVE_INACTIVE] ?: true,
                inactiveDays = prefs[Keys.INACTIVE_DAYS] ?: 7,
                worktreeStartFromOrigin = prefs[Keys.WORKTREE_START_FROM_ORIGIN] ?: true,
                worktreeSubmodulePolicy = prefs[Keys.WORKTREE_SUBMODULE_POLICY] ?: "inherit",
                worktreeBranchNamingStrategy = prefs[Keys.WORKTREE_BRANCH_NAMING_STRATEGY] ?: "static",
                worktreeBranchPrefix = prefs[Keys.WORKTREE_BRANCH_PREFIX] ?: "kc",
                savedHosts = allHosts,
                endpointCandidates = (prefs[Keys.ENDPOINT_CANDIDATES] ?: emptySet()).toList(),
            tsnetEnabled = prefs[Keys.TSNET_ENABLED] ?: false,
            tsnetAuthKey = prefs[Keys.TSNET_AUTH_KEY].orEmpty(),
                collapsedProjects = prefs[Keys.COLLAPSED_PROJECTS] ?: emptySet(),
                renderMath = prefs[Keys.RENDER_MATH] ?: true,
            )
        }

    /** 记录自动选路的候选地址（去重、限长，避免历史无限膨胀）。 */
    suspend fun saveEndpointCandidates(urls: Collection<String>) {
        if (urls.isEmpty()) return
        context.keyCodeDataStore.edit { prefs ->
            val merged = LinkedHashSet(prefs[Keys.ENDPOINT_CANDIDATES] ?: emptySet())
            merged.addAll(urls)
            prefs[Keys.ENDPOINT_CANDIDATES] = merged.toList().takeLast(12).toSet()
        }
    }

    suspend fun setTsnetEnabled(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.TSNET_ENABLED] = enabled }
    }

    suspend fun setTsnetAuthKey(key: String) {
        context.keyCodeDataStore.edit { it[Keys.TSNET_AUTH_KEY] = key.trim() }
    }

    suspend fun saveCredentials(creds: ConnectionCredentials) {
        context.keyCodeDataStore.edit { prefs ->
            prefs[Keys.BASE_URL] = creds.baseUrl.trimEnd('/')
            prefs[Keys.ACCESS_TOKEN] = creds.accessToken
            prefs[Keys.ENV_ID] = creds.environmentId
            prefs[Keys.HOSTNAME] = creds.hostname

            val raw = prefs[Keys.SAVED_HOSTS].orEmpty()
            val existing =
                if (raw.isNotBlank()) {
                    runCatching { Json.decodeFromString<List<ConnectionCredentials>>(raw) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            val filtered = existing.filterNot { it.environmentId == creds.environmentId || it.baseUrl == creds.baseUrl }
            val updated = listOf(creds) + filtered
            prefs[Keys.SAVED_HOSTS] = Json.encodeToString(updated)
        }
    }

    suspend fun switchHost(target: ConnectionCredentials) {
        context.keyCodeDataStore.edit { prefs ->
            prefs[Keys.BASE_URL] = target.baseUrl.trimEnd('/')
            prefs[Keys.ACCESS_TOKEN] = target.accessToken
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

            val currentEnvId = prefs[Keys.ENV_ID]
            if (currentEnvId == environmentId) {
                val next = filtered.firstOrNull()
                if (next != null) {
                    prefs[Keys.BASE_URL] = next.baseUrl
                    prefs[Keys.ACCESS_TOKEN] = next.accessToken
                    prefs[Keys.ENV_ID] = next.environmentId
                    prefs[Keys.HOSTNAME] = next.hostname
                } else {
                    prefs.remove(Keys.BASE_URL)
                    prefs.remove(Keys.ACCESS_TOKEN)
                    prefs.remove(Keys.ENV_ID)
                    prefs.remove(Keys.HOSTNAME)
                }
            }
        }
    }

    suspend fun clearCredentials() {
        context.keyCodeDataStore.edit { prefs ->
            prefs.remove(Keys.BASE_URL)
            prefs.remove(Keys.ACCESS_TOKEN)
            prefs.remove(Keys.ENV_ID)
            prefs.remove(Keys.HOSTNAME)
        }
    }

    suspend fun setRenderMath(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.RENDER_MATH] = enabled }
    }

    suspend fun setCollapsedProjects(ids: Set<String>) {
        context.keyCodeDataStore.edit { it[Keys.COLLAPSED_PROJECTS] = ids }
    }

    suspend fun setBackgroundNotifications(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.BG_NOTIFICATIONS] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.keyCodeDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setThemePreset(preset: ThemePreset) {
        context.keyCodeDataStore.edit { it[Keys.THEME_PRESET] = preset.name }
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

    suspend fun setNotifyVibration(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.NOTIFY_VIBRATION] = enabled }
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

    suspend fun setDefaultRuntimeMode(mode: String) {
        context.keyCodeDataStore.edit { it[Keys.DEFAULT_RUNTIME_MODE] = mode }
    }

    suspend fun setResponseStreamingMode(mode: String) {
        context.keyCodeDataStore.edit { it[Keys.RESPONSE_STREAMING_MODE] = mode }
    }

    suspend fun setAutoArchiveInactive(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.AUTO_ARCHIVE_INACTIVE] = enabled }
    }

    suspend fun setInactiveDays(days: Int) {
        context.keyCodeDataStore.edit { it[Keys.INACTIVE_DAYS] = days.coerceIn(1, 90) }
    }

    suspend fun setWorktreeStartFromOrigin(enabled: Boolean) {
        context.keyCodeDataStore.edit { it[Keys.WORKTREE_START_FROM_ORIGIN] = enabled }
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
}
