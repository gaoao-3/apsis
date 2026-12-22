package dev.keycode.app.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * 多地址自动选路。
 *
 * 同一个 daemon 往往有好几个可达地址：局域网 IP、Tailscale IP、上次成功用过的地址。
 * 换网络（在家 / 蜂窝 / 公司 Wi-Fi）时该用哪个会变，所以连不上就并发探测一遍
 * `/health`，取响应最快的那个；不依赖用户手动改地址。
 *
 * 直连地址走 `NO_PROXY`，tailnet 地址（`100.64.0.0/10`、`fd7a:115c:a1e0::/48`、`*.ts.net`）
 * 在内置 `tsnet` 就绪时经本地 SOCKS5 代理探测。
 */
object EndpointProber {
    private const val PROBE_TIMEOUT_MS = 1_500L

    private val directClient: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .connectTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .proxy(Proxy.NO_PROXY)
            .build()
    }

    @Volatile
    private var cachedSocksPort: Int? = null

    @Volatile
    private var cachedSocksClient: OkHttpClient? = null

    private fun clientFor(socksPort: Int?): OkHttpClient {
        if (socksPort == null) return directClient
        cachedSocksClient?.takeIf { cachedSocksPort == socksPort }?.let { return it }
        val built =
            directClient
                .newBuilder()
                .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", socksPort)))
                .build()
        cachedSocksPort = socksPort
        cachedSocksClient = built
        return built
    }

    /** 判断主机名或 IP 是否属于 Tailscale tailnet（CGNAT 100.64.0.0/10、ULA fd7a:115c:a1e0::/48、*.ts.net）。 */
    fun isTailnetHost(host: String?): Boolean {
        val clean =
            host
                ?.trim()
                ?.removePrefix("[")
                ?.removeSuffix("]")
                ?.trimEnd('.')
                ?.lowercase()
                ?: return false
        if (clean.isEmpty()) return false
        if (clean == "ts.net" || clean.endsWith(".ts.net")) return true
        if (clean.startsWith("fd7a:115c:a1e0:")) return true
        val parts = clean.split('.')
        if (parts.size == 4) {
            val a = parts[0].toIntOrNull() ?: return false
            val b = parts[1].toIntOrNull() ?: return false
            val c = parts[2].toIntOrNull() ?: return false
            val d = parts[3].toIntOrNull() ?: return false
            if (a !in 0..255 || b !in 0..255 || c !in 0..255 || d !in 0..255) return false
            return a == 100 && b in 64..127
        }
        return false
    }

    fun isTailnetUrl(baseUrl: String): Boolean {
        val host = baseUrl.toHttpUrlOrNull()?.host ?: return false
        return isTailnetHost(host)
    }

    fun isSameHost(
        url: String,
        host: String?,
    ): Boolean {
        val urlHost =
            url
                .toHttpUrlOrNull()
                ?.host
                ?.trim()
                ?.removePrefix("[")
                ?.removeSuffix("]")
                ?.trimEnd('.')
                ?.lowercase()
                ?: return false
        val targetHost =
            host
                ?.trim()
                ?.removePrefix("[")
                ?.removeSuffix("]")
                ?.trimEnd('.')
                ?.lowercase()
                ?: return false
        if (urlHost.isEmpty() || targetHost.isEmpty()) return false
        return urlHost == targetHost
    }

    fun matchesEnvironment(
        health: HealthResponse,
        expectedEnvironmentId: String?,
    ): Boolean {
        val expected = expectedEnvironmentId?.trim().orEmpty()
        if (expected.isEmpty()) return true
        val actual = health.environmentId.trim()
        return actual.isEmpty() || actual == expected
    }

    /** 规范化并去重候选地址：去尾部斜杠、只留 http/https、去空。 */
    fun normalize(candidates: Iterable<String?>): List<String> {
        val seen = LinkedHashSet<String>()
        for (raw in candidates) {
            val url = raw?.trim()?.trimEnd('/') ?: continue
            if (url.isEmpty()) continue
            if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                continue
            }
            seen.add(url)
        }
        return seen.toList()
    }

    /** 单个地址是否在线（用于快速判断当前地址还能不能用）。 */
    suspend fun isReachable(
        baseUrl: String,
        socksPort: Int? = null,
        accessToken: String? = null,
    ): Boolean = probe(baseUrl, socksPort, accessToken) != null

    /** 探测一个地址；tailnet 地址在 [socksPort] 非空时自动经 SOCKS5 探测，其余走直连。 */
    suspend fun probe(
        baseUrl: String,
        socksPort: Int? = null,
        accessToken: String? = null,
    ): HealthResponse? {
        val effectivePort = if (socksPort != null && isTailnetUrl(baseUrl)) socksPort else null
        return executeProbe(clientFor(effectivePort), baseUrl, accessToken)
    }

    /** 强制通过指定 SOCKS5 端口探测（用于 `TsnetTunnel` 预热阶段验证数据通路）。 */
    suspend fun probeThroughSocks(
        port: Int,
        baseUrl: String,
        accessToken: String? = null,
    ): HealthResponse? = executeProbe(clientFor(port), baseUrl, accessToken)

    private fun executeProbe(
        httpClient: OkHttpClient,
        baseUrl: String,
        accessToken: String? = null,
    ): HealthResponse? {
        val url = "${baseUrl.trimEnd('/')}/health"
        return runCatching {
            val reqBuilder = Request.Builder().url(url).get()
            if (!accessToken.isNullOrBlank()) {
                reqBuilder.header("Authorization", "Bearer ${accessToken.trim()}")
            }
            httpClient
                .newCall(reqBuilder.build())
                .execute()
                .use { resp ->
                    if (!resp.isSuccessful) return@use null
                    KeyCodeJson.instance.decodeFromString(
                        HealthResponse.serializer(),
                        resp.body?.string().orEmpty(),
                    )
                }
        }.getOrNull()
    }

    /**
     * 并发探测所有候选，返回最快可达且 environmentId 匹配的地址与 `/health` 响应；全部失败返回 null。
     */
    suspend fun pickFastestWithHealth(
        candidates: Iterable<String?>,
        socksPort: Int? = null,
        excludeUrls: Set<String> = emptySet(),
        accessToken: String? = null,
        expectedEnvironmentId: String? = null,
    ): Pair<String, HealthResponse>? =
        coroutineScope {
            val excluded = normalize(excludeUrls).toSet()
            val urls = normalize(candidates).filterNot { it in excluded }
            if (urls.isEmpty()) return@coroutineScope null
            urls
                .map { url ->
                    async {
                        val started = System.nanoTime()
                        val health = probe(url, socksPort, accessToken)
                        if (health == null || !matchesEnvironment(health, expectedEnvironmentId)) {
                            null
                        } else {
                            Triple(url, health, System.nanoTime() - started)
                        }
                    }
                }.awaitAll()
                .filterNotNull()
                .minByOrNull { it.third }
                ?.let { it.first to it.second }
        }

    /**
     * 并发探测所有候选，返回最快可达的地址；全部失败返回 null。
     * 并发而不是串行，是为了在某个地址静默丢包时不被拖到超时。
     */
    suspend fun pickFastest(
        candidates: Iterable<String?>,
        socksPort: Int? = null,
        excludeUrls: Set<String> = emptySet(),
        accessToken: String? = null,
        expectedEnvironmentId: String? = null,
    ): String? =
        pickFastestWithHealth(
            candidates = candidates,
            socksPort = socksPort,
            excludeUrls = excludeUrls,
            accessToken = accessToken,
            expectedEnvironmentId = expectedEnvironmentId,
        )?.first

    /** 探测并同时返回 daemon 广播的其它地址，用于补充候选池。 */
    suspend fun probeWithUrls(
        baseUrl: String,
        socksPort: Int? = null,
        accessToken: String? = null,
    ): Pair<HealthResponse, List<String>>? {
        val health = probe(baseUrl, socksPort, accessToken) ?: return null
        return health to normalize(health.urls)
    }
}
