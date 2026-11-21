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
        /** daemon 的候选地址（tailnet 地址优先）；用来判断数据通路是否真的通了。 */
        probeCandidates: List<String> = emptyList(),
    ): Int? =
        withContext(Dispatchers.IO) {
            status.proxyPort?.let { return@withContext it }
            val dir = File(context.filesDir, "tsnet").apply { mkdirs() }
            status = Status(phase = Phase.STARTING)

            val authUrl =
                runCatching { Tsnetbridge.start(dir.absolutePath, NODE_NAME, authKey) }
                    .getOrElse { err ->
                        Log.w(TAG, "tsnet start failed", err)
                        Log.w(TAG, runCatching { Tsnetbridge.logs() }.getOrDefault("(no logs)"))
                        status = Status(phase = Phase.FAILED, message = err.message)
                        return@withContext null
                    }

            if (!authUrl.isNullOrBlank()) {
                status = Status(phase = Phase.NEEDS_LOGIN, authUrl = authUrl)
                return@withContext null
            }

            // 节点可能还在 Starting（Start 只等到拿到登录 URL 或超时），这里等它真正 Running。
            val nodeUp = awaitRunning()
            if (!nodeUp) {
                status =
                    Status(
                        phase = Phase.STARTING,
                        message = "tailnet 节点尚未就绪（状态 ${runCatching { Tsnetbridge.status() }.getOrDefault("?")}）",
                    )
                Log.w(TAG, "node not running:\n" + runCatching { Tsnetbridge.logs() }.getOrDefault("(no logs)"))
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

            // 有 daemon 候选地址时，必须探测成功才算就绪（status 变 running 时 Dial 仍可能超时）；
            // 还没配对（没有候选）时，节点上线 + 代理就绪即视为可用，连通性留到配对时验证。
            val selfUrl = address?.let { "http://$it:3888" }
            // 本节点自己的地址不是 daemon，探测它永远不通（早期版本曾把两者搞混）。
            val targets = EndpointProber.normalize(probeCandidates).filter { it != selfUrl }
            val ready =
                if (targets.isEmpty()) {
                    address != null
                } else {
                    awaitReachable(port, targets)
                }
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
            Log.d(
                TAG,
                "ready=$ready address=$address candidates=${probeCandidates.size} " +
                    "status=${runCatching { Tsnetbridge.status() }.getOrDefault("?")}",
            )
            if (status.phase != Phase.READY) {
                // 把 Go 侧的 tsnet 日志打到 logcat，方便真机排查（gomobile 的 stderr 不进 logcat）。
                Log.w(TAG, "tunnel not ready:\n" + runCatching { Tsnetbridge.logs() }.getOrDefault("(no logs)"))
            }
            status.proxyPort
        }

    /** 等 Go 侧 backend 进入 running（或超时）。 */
    private suspend fun awaitRunning(): Boolean {
        val deadline = System.currentTimeMillis() + 60_000L
        while (System.currentTimeMillis() < deadline) {
            if (runCatching { Tsnetbridge.status() }.getOrNull() == "running") return true
            delay(500)
        }
        return false
    }

    /** 通过 SOCKS 代理反复探测候选地址，任一可用即算就绪。 */
    private suspend fun awaitReachable(
        port: Int,
        candidates: List<String>,
    ): Boolean {
        val urls = EndpointProber.normalize(candidates)
        if (urls.isEmpty()) return false
        val deadline = System.currentTimeMillis() + READY_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            for (url in urls) {
                if (EndpointProber.probeThroughSocks(port, url) != null) return true
            }
            delay(READY_POLL_MS)
        }
        return false
    }

    /** 本节点在 tailnet 里的地址（就绪后有效），用于给 daemon 候选池补一条。 */
    fun selfBaseUrl(): String? = status.address?.let { "http://$it:3888" }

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
