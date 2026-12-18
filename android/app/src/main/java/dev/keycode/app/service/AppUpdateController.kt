package dev.keycode.app.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import dev.keycode.app.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

data class AndroidReleaseInfo(
    val tagName: String,
    val version: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val apkUrl: String,
    val apkName: String,
    val sizeBytes: Long = 0L,
    val sha256Url: String? = null,
    val sha256: String? = null,
)

object AppUpdateHelper {
    const val DEFAULT_RELEASES_API_URL = "https://api.github.com/repos/gaoao-3/apsis/releases/latest"

    private val TRUSTED_HOSTS = setOf(
        "github.com",
        "api.github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com",
    )

    private val VERSION_REGEX = Regex("^v?(\\d+)\\.(\\d+)\\.(\\d+)(?:-([a-zA-Z]+)(\\d+)?)?")

    fun normalizeVersion(raw: String): String = raw.trim().removePrefix("v").removePrefix("V")

    fun compareVersions(aRaw: String, bRaw: String): Int {
        val am = VERSION_REGEX.find(aRaw.trim())
        val bm = VERSION_REGEX.find(bRaw.trim())
        if (am == null || bm == null) return normalizeVersion(aRaw).compareTo(normalizeVersion(bRaw))
        for (i in 1..3) {
            val av = am.groupValues[i].toIntOrNull() ?: 0
            val bv = bm.groupValues[i].toIntOrNull() ?: 0
            if (av != bv) return av.compareTo(bv)
        }
        val aSuffix = am.groupValues[4].lowercase(Locale.US)
        val bSuffix = bm.groupValues[4].lowercase(Locale.US)
        if (aSuffix == bSuffix) {
            val an = am.groupValues[5].toIntOrNull() ?: 0
            val bn = bm.groupValues[5].toIntOrNull() ?: 0
            return an.compareTo(bn)
        }
        if (aSuffix.isEmpty() && bSuffix.isNotEmpty()) return 1
        if (aSuffix.isNotEmpty() && bSuffix.isEmpty()) return -1
        return aSuffix.compareTo(bSuffix)
    }

    fun isNewer(candidate: String, current: String): Boolean = compareVersions(candidate, current) > 0

    fun isTrustedDownloadUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        val host = runCatching { java.net.URI(trimmed).host?.lowercase(Locale.US) }.getOrNull() ?: return false
        return host in TRUSTED_HOSTS || host.endsWith(".githubusercontent.com")
    }

    fun parseSha256ForFile(checksumText: String, targetFileName: String): String? {
        val targetLower = targetFileName.lowercase(Locale.US)
        val regex = Regex("^([0-9a-fA-F]{64})\\s+\\*?(.+)$")
        checksumText.lineSequence().forEach { line ->
            val match = regex.find(line.trim()) ?: return@forEach
            val hash = match.groupValues[1].lowercase(Locale.US)
            val file = match.groupValues[2].trim().substringAfterLast('/').lowercase(Locale.US)
            if (file == targetLower || file.endsWith(".apk")) {
                return hash
            }
        }
        return null
    }

    fun parseGitHubReleaseJson(rawJson: String): AndroidReleaseInfo? {
        val root = runCatching { Json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val tagName = root["tag_name"]?.jsonPrimitive?.content?.trim().orEmpty()
        if (tagName.isEmpty()) return null
        val assets = root["assets"]?.jsonArray.orEmpty()
        var apkUrl = ""
        var apkName = ""
        var apkSize = 0L
        var sha256Url: String? = null
        for (el in assets) {
            val obj = el.jsonObject
            val name = obj["name"]?.jsonPrimitive?.content?.trim().orEmpty()
            val url = obj["browser_download_url"]?.jsonPrimitive?.content?.trim().orEmpty()
            val lower = name.lowercase(Locale.US)
            if (lower.endsWith(".apk") && apkUrl.isEmpty()) {
                apkName = name
                apkUrl = url
                apkSize = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
            } else if ((lower.contains("sha256") || lower.endsWith(".sha256")) && sha256Url == null) {
                sha256Url = url
            }
        }
        if (apkUrl.isEmpty()) return null
        return AndroidReleaseInfo(
            tagName = tagName,
            version = normalizeVersion(tagName),
            title = root["name"]?.jsonPrimitive?.content?.trim()?.takeIf { it.isNotEmpty() } ?: tagName,
            notes = root["body"]?.jsonPrimitive?.content?.trim().orEmpty(),
            htmlUrl = root["html_url"]?.jsonPrimitive?.content?.trim().orEmpty(),
            apkUrl = apkUrl,
            apkName = apkName,
            sizeBytes = apkSize,
            sha256Url = sha256Url,
        )
    }
}

sealed class AppUpdateState {
    data object Idle : AppUpdateState()
    data class Checking(val manual: Boolean) : AppUpdateState()
    data class UpToDate(val checkedAtMs: Long) : AppUpdateState()
    data class Available(val release: AndroidReleaseInfo) : AppUpdateState()
    data class Downloading(
        val release: AndroidReleaseInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : AppUpdateState() {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Verifying(val release: AndroidReleaseInfo) : AppUpdateState()
    data class NeedsInstallPermission(val release: AndroidReleaseInfo, val apkFile: File) : AppUpdateState()
    data class ReadyToInstall(val release: AndroidReleaseInfo, val apkFile: File) : AppUpdateState()
    data class Failed(val message: String, val release: AndroidReleaseInfo? = null) : AppUpdateState()
}

/**
 * Apsis Android 应用内更新控制器（参考 Kettu AppUpdateController）：
 * - 对接 GitHub Releases (`gaoao-3/apsis`)，自动 6 小时节流或手动触发检查；
 * - 流式下载 APK 并实时回报进度，若有 SHA256SUMS 资产则自动校验；
 * - 自动引导未知来源安装权限，并在返回前台时自动续拉系统安装器。
 */
class AppUpdateController(
    private val context: Context,
    private val releasesApiUrl: String = AppUpdateHelper.DEFAULT_RELEASES_API_URL,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val updatesDir = File(context.cacheDir, "updates")

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    private val _availableRelease = MutableStateFlow<AndroidReleaseInfo?>(null)
    val availableRelease: StateFlow<AndroidReleaseInfo?> = _availableRelease.asStateFlow()

    private val _dialogVisible = MutableStateFlow(false)
    val dialogVisible: StateFlow<Boolean> = _dialogVisible.asStateFlow()

    private var activeJob: Job? = null

    init {
        cleanupStaleApks()
    }

    fun cleanupStaleApks() {
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (!updatesDir.exists()) return@runCatching
                val current = BuildConfig.VERSION_NAME
                updatesDir.listFiles()?.forEach { file ->
                    val prefix = when {
                        file.name.startsWith("Apsis-") -> "Apsis-"
                        file.name.startsWith("KeyCode-") -> "KeyCode-"
                        else -> null
                    }
                    if (file.name.endsWith(".part")) {
                        file.delete()
                    } else if (prefix != null && file.name.endsWith(".apk")) {
                        val ver = file.name.removePrefix(prefix).removeSuffix(".apk")
                        if (!AppUpdateHelper.isNewer(ver, current)) {
                            file.delete()
                        }
                    }
                }
            }
        }
    }

    fun checkForUpdates(manual: Boolean = false) {
        val current = _state.value
        if (current is AppUpdateState.Downloading || current is AppUpdateState.Verifying) {
            if (manual) _dialogVisible.value = true
            return
        }
        if (current is AppUpdateState.Checking) return

        val now = System.currentTimeMillis()
        if (!manual) {
            val last = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
            if (now - last < AUTO_CHECK_INTERVAL_MS) return
        }

        activeJob?.cancel()
        activeJob = scope.launch {
            _state.value = AppUpdateState.Checking(manual)
            val result = withContext(Dispatchers.IO) { fetchLatestRelease() }
            result.onSuccess { remote ->
                prefs.edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply()
                if (remote != null && AppUpdateHelper.isNewer(remote.version, BuildConfig.VERSION_NAME)) {
                    _availableRelease.value = remote
                    _state.value = AppUpdateState.Available(remote)
                    val skipped = prefs.getString(KEY_SKIPPED_VERSION, null)
                    if (manual || skipped != remote.version) {
                        _dialogVisible.value = true
                    }
                } else {
                    _availableRelease.value = null
                    _state.value = AppUpdateState.UpToDate(System.currentTimeMillis())
                }
            }.onFailure { err ->
                if (err is CancellationException) return@onFailure
                if (manual) {
                    _state.value = AppUpdateState.Failed(
                        message = err.message ?: "检查更新失败，请检查网络连接。",
                        release = _availableRelease.value,
                    )
                    _dialogVisible.value = true
                } else {
                    _state.value = _availableRelease.value?.let { AppUpdateState.Available(it) } ?: AppUpdateState.Idle
                }
            }
        }
    }

    fun openDialog() {
        val known = _availableRelease.value
        if (_state.value is AppUpdateState.Idle && known != null) {
            _state.value = AppUpdateState.Available(known)
        }
        _dialogVisible.value = true
    }

    fun dismissDialog() {
        _dialogVisible.value = false
    }

    fun skipVersion(version: String) {
        prefs.edit().putString(KEY_SKIPPED_VERSION, version).apply()
        _dialogVisible.value = false
    }

    fun cancelDownload() {
        activeJob?.cancel()
        activeJob = null
        val release = _availableRelease.value
        _state.value = if (release != null) AppUpdateState.Available(release) else AppUpdateState.Idle
    }

    fun downloadAndInstall(release: AndroidReleaseInfo) {
        if (!AppUpdateHelper.isTrustedDownloadUrl(release.apkUrl)) {
            _state.value = AppUpdateState.Failed("更新包来源不受信任，已拒绝下载。", release)
            return
        }
        activeJob?.cancel()
        _dialogVisible.value = true
        activeJob = scope.launch {
            val targetApk = File(updatesDir, "Apsis-${release.version}.apk")
            val expectedSha = release.sha256 ?: withContext(Dispatchers.IO) { fetchSha256IfAvailable(release) }

            val cachedOk = withContext(Dispatchers.IO) {
                if (targetApk.isFile && targetApk.length() > 0L) {
                    if (expectedSha != null) {
                        computeFileSha256(targetApk).equals(expectedSha, ignoreCase = true)
                    } else {
                        release.sizeBytes > 0L && targetApk.length() == release.sizeBytes
                    }
                } else {
                    false
                }
            }
            if (cachedOk) {
                launchOrAskPermission(release, targetApk)
                return@launch
            }

            _state.value = AppUpdateState.Downloading(release, 0L, release.sizeBytes)
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    updatesDir.mkdirs()
                    val partFile = File(updatesDir, "Apsis-${release.version}.apk.part")
                    if (partFile.exists()) partFile.delete()

                    val req = Request.Builder()
                        .url(release.apkUrl)
                        .header("User-Agent", "Apsis-Android/${BuildConfig.VERSION_NAME}")
                        .get()
                        .build()

                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                        val finalUrl = resp.request.url.toString()
                        if (!AppUpdateHelper.isTrustedDownloadUrl(finalUrl)) {
                            throw SecurityException("重定向到了不受信任的下载地址")
                        }
                        val body = resp.body ?: throw IllegalStateException("响应为空")
                        val total = body.contentLength().takeIf { it > 0L } ?: release.sizeBytes
                        val digest = MessageDigest.getInstance("SHA-256")
                        var downloaded = 0L
                        var lastEmit = 0L
                        val buf = ByteArray(16 * 1024)

                        body.byteStream().use { input ->
                            FileOutputStream(partFile).use { output ->
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    output.write(buf, 0, n)
                                    digest.update(buf, 0, n)
                                    downloaded += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit >= 120L || downloaded == total) {
                                        lastEmit = now
                                        _state.value = AppUpdateState.Downloading(
                                            release = release,
                                            downloadedBytes = downloaded,
                                            totalBytes = maxOf(total, downloaded),
                                        )
                                    }
                                }
                                output.flush()
                            }
                        }

                        _state.value = AppUpdateState.Verifying(release)
                        if (expectedSha != null) {
                            val actual = digest.digest().joinToString("") { "%02x".format(it) }
                            if (!actual.equals(expectedSha, ignoreCase = true)) {
                                partFile.delete()
                                throw SecurityException("安装包 SHA-256 校验失败，已丢弃文件。")
                            }
                        }

                        if (targetApk.exists()) targetApk.delete()
                        if (!partFile.renameTo(targetApk)) {
                            partFile.copyTo(targetApk, overwrite = true)
                            partFile.delete()
                        }
                        targetApk
                    }
                }
            }

            result.onSuccess { apkFile ->
                launchOrAskPermission(release, apkFile)
            }.onFailure { err ->
                if (err is CancellationException) return@onFailure
                _state.value = AppUpdateState.Failed(err.message ?: "下载安装包失败，请重试。", release)
            }
        }
    }

    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun onActivityResumed() {
        val current = _state.value
        if (current is AppUpdateState.NeedsInstallPermission && canRequestPackageInstalls()) {
            launchInstallerIntent(current.release, current.apkFile)
        }
    }

    fun retryInstall() {
        when (val current = _state.value) {
            is AppUpdateState.ReadyToInstall -> launchOrAskPermission(current.release, current.apkFile)
            is AppUpdateState.NeedsInstallPermission -> launchOrAskPermission(current.release, current.apkFile)
            is AppUpdateState.Available -> downloadAndInstall(current.release)
            is AppUpdateState.Failed -> current.release?.let { downloadAndInstall(it) } ?: checkForUpdates(manual = true)
            else -> Unit
        }
    }

    private fun launchOrAskPermission(release: AndroidReleaseInfo, apkFile: File) {
        if (!canRequestPackageInstalls()) {
            _state.value = AppUpdateState.NeedsInstallPermission(release, apkFile)
            return
        }
        launchInstallerIntent(release, apkFile)
    }

    private fun launchInstallerIntent(release: AndroidReleaseInfo, apkFile: File) {
        if (!apkFile.isFile) {
            _state.value = AppUpdateState.Available(release)
            return
        }
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        }.getOrElse { err ->
            _state.value = AppUpdateState.Failed(err.message ?: "无法准备安装包 URI。", release)
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
            _state.value = AppUpdateState.ReadyToInstall(release, apkFile)
        }.onFailure { err ->
            _state.value = AppUpdateState.Failed(err.message ?: "无法拉起系统安装器。", release)
        }
    }

    private fun canRequestPackageInstalls(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    private fun fetchLatestRelease(): Result<AndroidReleaseInfo?> = runCatching {
        val req = Request.Builder()
            .url(releasesApiUrl)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Apsis-Android/${BuildConfig.VERSION_NAME}")
            .header("Cache-Control", "no-cache")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 404) return@runCatching null
            if (!resp.isSuccessful) throw IllegalStateException("GitHub API HTTP ${resp.code}")
            val text = resp.body?.string().orEmpty()
            AppUpdateHelper.parseGitHubReleaseJson(text)
        }
    }

    private fun fetchSha256IfAvailable(release: AndroidReleaseInfo): String? {
        val url = release.sha256Url ?: return null
        if (!AppUpdateHelper.isTrustedDownloadUrl(url)) return null
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Apsis-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                AppUpdateHelper.parseSha256ForFile(body, release.apkName)
            }
        }.getOrNull()
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val PREFS_NAME = "keycode_app_update_prefs"
        private const val KEY_LAST_CHECK_MS = "last_check_ms"
        private const val KEY_SKIPPED_VERSION = "skipped_version"
        private const val AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L
    }
}
