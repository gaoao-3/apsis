package dev.keycode.app.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tsnetbridge.Tsnetbridge
import java.io.File

/**
 * 内置 Tailscale 隧道。
 *
 * 用 tsnet（userspace netstack）在 App 进程里跑一个 tailnet 节点，**不申请 VpnService**，
 * 因此不占 Android 唯一的 VPN 槽，也能和别的 VPN 共存。
 *
 * Go 侧在 127.0.0.1 上开一个 SOCKS5 代理，[KeyCodeApi] 的 ProxySelector 指向它，
 * 于是所有 API / WebSocket 连接都从 tailnet 内部发起。
 */
object TsnetTunnel {
    private const val TAG = "TsnetTunnel"
    private const val NODE_NAME = "keycode-phone"

    /** 数据通路建好前 Dial 会超时，实测需要 30–60s，这里给足预算。 */
    private const val READY_TIMEOUT_MS = 90_000L
    private const val READY_POLL_MS = 2_000L

    enum class Phase { STOPPED, STARTING, NEEDS_LOGIN, READY, FAILED }

    data class Status(
        val phase: Phase = Phase.STOPPED,
        val authUrl: String? = null,
        val address: String? = null,
        val proxyPort: Int? = null,
        val message: String? = null,
    )

    private var status = Status()

    fun status(): Status = status

    /**
     * 启动隧道并等到数据通路可用。
     * 返回可用的 SOCKS 端口；需要交互登录时返回 null 并通过 [status] 暴露 AuthURL。
     */
    suspend fun ensureStarted(
        context: Context,
        authKey: String,
        probeUrl: String? = null,
    ): Int? =
        withContext(Dispatchers.IO) {
            status.proxyPort?.let { return@withContext it }
            val dir = File(context.filesDir, "tsnet").apply { mkdirs() }
            status = Status(phase = Phase.STARTING)

            val authUrl =
                runCatching { Tsnetbridge.start(dir.absolutePath, NODE_NAME, authKey) }
                    .getOrElse { err ->
                        Log.w(TAG, "tsnet start failed", err)
                        status = Status(phase = Phase.FAILED, message = err.message)
                        return@withContext null
                    }

            if (!authUrl.isNullOrBlank()) {
                status = Status(phase = Phase.NEEDS_LOGIN, authUrl = authUrl)
                return@withContext null
            }

            val port =
                runCatching { Tsnetbridge.startProxy().toInt() }
                    .getOrElse { err ->
                        Log.w(TAG, "proxy start failed", err)
                        status = Status(phase = Phase.FAILED, message = err.message)
                        return@withContext null
                    }
            val address = runCatching { Tsnetbridge.address() }.getOrNull()?.takeIf { it.isNotBlank() }

            // 只有探测成功后数据通路才算真的可用：status 变 running 时 Dial 仍可能超时。
            val target = probeUrl ?: address?.let { "http://$it:3888" }
            val ready = target != null && awaitReachable(port, target)
            status =
                if (ready) {
                    Status(phase = Phase.READY, address = address, proxyPort = port)
                } else {
                    // 代理已起但路径未就绪：保留端口，让上层继续重试。
                    Status(
                        phase = Phase.STARTING,
                        address = address,
                        proxyPort = port,
                        message = "tailnet 数据通路尚未就绪",
                    )
                }
            status.proxyPort
        }

    /** 通过 SOCKS 代理反复探测，直到成功或超时。 */
    private suspend fun awaitReachable(
        port: Int,
        url: String,
    ): Boolean {
        val deadline = System.currentTimeMillis() + READY_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (EndpointProber.probeThroughSocks(port, url) != null) return true
            delay(READY_POLL_MS)
        }
        return false
    }

    /** 记下节点地址对应的 baseUrl，便于自动选路复用。 */
    fun tailnetBaseUrl(): String? = status.address?.let { "http://$it:3888" }

    fun stop() {
        runCatching { Tsnetbridge.stop() }
        status = Status()
    }

    /** 进程重启后 Go 侧状态已丢，这里同步一下（App 冷启动时调用）。 */
    fun syncAfterProcessStart() {
        if (status.proxyPort != null) {
            runCatching { Tsnetbridge.stop() }
        }
        status = Status()
    }
}
