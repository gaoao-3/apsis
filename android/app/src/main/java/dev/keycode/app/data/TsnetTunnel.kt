package dev.keycode.app.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import tsnetbridge.Tsnetbridge
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * 内置 Tailscale 隧道。
 *
 * 用 tsnet（userspace netstack）在 App 进程里跑一个 tailnet 节点，**不申请 VpnService**，
 * 因此不占 Android 唯一的 VPN 槽，也能和别的 VPN 共存。
 *
 * Go 侧在 127.0.0.1 上开一个 SOCKS5 代理，[KeyCodeApi] 的 ProxySelector 仅把 tailnet 目标
 * 路由到它，局域网和 127.0.0.1（adb reverse）继续走直连。
 */
object TsnetTunnel {
    private const val TAG = "TsnetTunnel"
    private const val NODE_NAME = "keycode-phone"

    /** 数据通路建好前 Dial 会超时，实测需要 30–60s，这里给足预算。 */
    private const val READY_TIMEOUT_MS = 60_000L
    private const val NODE_UP_TIMEOUT_MS = 60_000L
    private const val LOGIN_WAIT_TIMEOUT_MS = 180_000L
    private const val READY_POLL_MS = 2_000L

    enum class Phase { STOPPED, STARTING, NEEDS_LOGIN, READY, FAILED }

    data class Status(
        val phase: Phase = Phase.STOPPED,
        val authUrl: String? = null,
        val address: String? = null,
        val proxyPort: Int? = null,
        val message: String? = null,
    )

    private val generation = AtomicInteger(0)
    private val _statusFlow = MutableStateFlow(Status())
    val statusFlow: StateFlow<Status> = _statusFlow.asStateFlow()

    fun status(): Status = _statusFlow.value

    fun logs(): String = runCatching { Tsnetbridge.logs() }.getOrDefault("")

    /**
     * 启动隧道并等到 SOCKS 代理可用。
     * 返回可用的 SOCKS 端口；需要浏览器授权且在等待窗口内未完成时返回 null，
     * 并通过 [statusFlow] 暴露 `authUrl`。
     */
    suspend fun ensureStarted(
        context: Context,
        authKey: String,
        /** daemon 的候选地址（tailnet 地址优先）；用来预热并判断数据通路是否真的通了。 */
        probeCandidates: List<String> = emptyList(),
    ): Int? =
        withContext(Dispatchers.IO) {
            val current = _statusFlow.value
            if (current.phase == Phase.READY && current.proxyPort != null) {
                return@withContext current.proxyPort
            }
            if (current.phase == Phase.FAILED) {
                // 清理上次失败可能残留的 Go 侧节点实例，确保重试时新 authKey 能生效。
                runCatching { Tsnetbridge.stop() }
            }
            val gen = generation.get()
            val dir = File(context.filesDir, "tsnet").apply { mkdirs() }
            updateStatus(gen, Status(phase = Phase.STARTING, message = "正在启动 tailnet 节点…"))

            val authUrl =
                runCatching { Tsnetbridge.start(dir.absolutePath, NODE_NAME, authKey) }
                    .getOrElse { err ->
                        Log.w(TAG, "tsnet start failed", err)
                        Log.w(TAG, logs().ifBlank { "(no logs)" })
                        runCatching { Tsnetbridge.stop() }
                        updateStatus(gen, Status(phase = Phase.FAILED, message = err.message ?: "启动失败"))
                        return@withContext null
                    }
            if (gen != generation.get()) return@withContext null

            val nodeUp =
                if (!authUrl.isNullOrBlank()) {
                    updateStatus(
                        gen,
                        Status(
                            phase = Phase.NEEDS_LOGIN,
                            authUrl = authUrl,
                            message = "请在浏览器打开链接完成授权，授权后将自动继续连接",
                        ),
                    )
                    awaitRunning(LOGIN_WAIT_TIMEOUT_MS, gen)
                } else {
                    awaitRunning(NODE_UP_TIMEOUT_MS, gen)
                }
            if (gen != generation.get()) return@withContext null

            if (!nodeUp) {
                val bridgeState = runCatching { Tsnetbridge.status() }.getOrDefault("?")
                val pendingUrl =
                    if (bridgeState == "needs-login") {
                        runCatching { Tsnetbridge.authURL() }.getOrNull()?.takeIf { it.isNotBlank() } ?: authUrl
                    } else {
                        null
                    }
                if (!pendingUrl.isNullOrBlank()) {
                    updateStatus(
                        gen,
                        Status(
                            phase = Phase.NEEDS_LOGIN,
                            authUrl = pendingUrl,
                            message = "等待浏览器授权超时，请重新点击启动或再次授权",
                        ),
                    )
                } else {
                    updateStatus(
                        gen,
                        Status(
                            phase = Phase.FAILED,
                            message = "tailnet 节点未就绪（状态 $bridgeState）",
                        ),
                    )
                }
                Log.w(TAG, "node not running:\n" + logs().ifBlank { "(no logs)" })
                if (pendingUrl.isNullOrBlank()) {
                    runCatching { Tsnetbridge.stop() }
                }
                return@withContext null
            }

            val port =
                runCatching { Tsnetbridge.startProxy().toInt() }
                    .getOrElse { err ->
                        Log.w(TAG, "proxy start failed", err)
                        runCatching { Tsnetbridge.stop() }
                        updateStatus(gen, Status(phase = Phase.FAILED, message = err.message ?: "代理启动失败"))
                        return@withContext null
                    }
            if (gen != generation.get()) return@withContext null

            val address = runCatching { Tsnetbridge.address() }.getOrNull()?.takeIf { it.isNotBlank() }
            // 本节点自己的地址不是 daemon，只探测实际的目标候选地址（兼容非 3888 端口）。
            val targets =
                EndpointProber
                    .normalize(probeCandidates)
                    .filter { !EndpointProber.isSameHost(it, address) && EndpointProber.isTailnetUrl(it) }

            if (targets.isNotEmpty()) {
                updateStatus(
                    gen,
                    Status(
                        phase = Phase.STARTING,
                        address = address,
                        proxyPort = port,
                        message = "节点已上线，正在预热到宿主机的 tailnet 通路…",
                    ),
                )
            }

            val reachable =
                if (targets.isEmpty()) {
                    address != null
                } else {
                    awaitReachable(port, targets, gen)
                }
            if (gen != generation.get()) return@withContext null

            val finalMessage =
                when {
                    targets.isNotEmpty() && !reachable -> "节点已上线，目标主机暂未响应（可检查宿主机是否在线）"
                    else -> null
                }
            updateStatus(
                gen,
                Status(
                    phase = Phase.READY,
                    address = address,
                    proxyPort = port,
                    message = finalMessage,
                ),
            )
            Log.d(
                TAG,
                "ready=true reachable=$reachable address=$address targets=${targets.size} " +
                    "status=${runCatching { Tsnetbridge.status() }.getOrDefault("?")}",
            )
            if (targets.isNotEmpty() && !reachable) {
                Log.w(TAG, "tunnel peer not reachable yet:\n" + logs().ifBlank { "(no logs)" })
            }
            port
        }

    private fun updateStatus(
        gen: Int,
        next: Status,
    ) {
        if (gen == generation.get()) {
            _statusFlow.value = next
        }
    }

    /** 等 Go 侧 backend 进入 running（或超时 / 被停止）。 */
    private suspend fun awaitRunning(
        timeoutMs: Long,
        gen: Int,
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && gen == generation.get()) {
            val st = runCatching { Tsnetbridge.status() }.getOrNull()
            if (st == "running") return true
            if (st == "needs-login" && _statusFlow.value.phase != Phase.NEEDS_LOGIN) {
                val url = runCatching { Tsnetbridge.authURL() }.getOrNull()?.takeIf { it.isNotBlank() }
                if (url != null) {
                    updateStatus(
                        gen,
                        Status(
                            phase = Phase.NEEDS_LOGIN,
                            authUrl = url,
                            message = "请在浏览器打开链接完成授权，授权后将自动继续连接",
                        ),
                    )
                }
            }
            delay(500)
        }
        return false
    }

    /** 通过 SOCKS 代理反复探测候选地址，任一可用即算数据通路就绪。 */
    private suspend fun awaitReachable(
        port: Int,
        candidates: List<String>,
        gen: Int,
    ): Boolean {
        val urls = EndpointProber.normalize(candidates)
        if (urls.isEmpty()) return false
        val deadline = System.currentTimeMillis() + READY_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline && gen == generation.get()) {
            for (url in urls) {
                if (gen != generation.get()) return false
                if (EndpointProber.probeThroughSocks(port, url) != null) return true
            }
            delay(READY_POLL_MS)
        }
        return false
    }

    /** 本节点在 tailnet 里的 IP/主机名（用于从探测候选池中排除自己）。 */
    fun selfAddress(): String? = _statusFlow.value.address

    /** 本节点在 tailnet 里的地址（仅用于从探测候选池中排除自己）。 */
    fun selfBaseUrl(): String? = _statusFlow.value.address?.let { "http://$it:3888" }

    fun stop() {
        generation.incrementAndGet()
        runCatching { Tsnetbridge.stop() }
        _statusFlow.value = Status()
    }

    /** 进程重启后 Go 侧状态已丢，这里同步一下（App 冷启动时调用）。 */
    fun syncAfterProcessStart() {
        generation.incrementAndGet()
        if (_statusFlow.value.proxyPort != null) {
            runCatching { Tsnetbridge.stop() }
        }
        _statusFlow.value = Status()
    }
}
