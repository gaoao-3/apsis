package dev.keycode.app.data

import android.os.SystemClock
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
 * 探测走直连（NO_PROXY），避免被系统代理搞成"看似可达"。
 */
object EndpointProber {
    private const val PROBE_TIMEOUT_MS = 1_500L

    private val client: OkHttpClient by lazy {
        OkHttpClient
            .Builder()
            .connectTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
            .proxy(Proxy.NO_PROXY)
            .build()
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
    suspend fun isReachable(baseUrl: String): Boolean = probe(baseUrl) != null

    /** 探测一个地址，返回耗时（毫秒），失败返回 null。 */
    suspend fun probe(baseUrl: String): HealthResponse? {
        val url = "$baseUrl/health"
        return runCatching {
            client
                .newCall(
                    Request
                        .Builder()
                        .url(url)
                        .get()
                        .build(),
                ).execute()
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
     * 并发探测所有候选，返回最快可达的地址；全部失败返回 null。
     * 并发而不是串行，是为了在某个地址静默丢包时不被拖到超时。
     */
    suspend fun pickFastest(candidates: Iterable<String?>): String? =
        coroutineScope {
            val urls = normalize(candidates)
            if (urls.isEmpty()) return@coroutineScope null
            urls
                .map { url ->
                    async {
                        val started = SystemClock.elapsedRealtime()
                        val health = probe(url)
                        if (health == null) null else url to (SystemClock.elapsedRealtime() - started)
                    }
                }.awaitAll()
                .filterNotNull()
                .minByOrNull { it.second }
                ?.first
        }

    /**
     * 通过 SOCKS5 代理探测（内置 Tailscale 的用户态节点只在代理内部可见）。
     * 用来判断 tailnet 数据通路是否真的建好了 —— `status()` 变 running 时仍可能 Dial 超时。
     */
    suspend fun probeThroughSocks(
        port: Int,
        baseUrl: String,
    ): HealthResponse? =
        runCatching {
            val socksClient =
                client
                    .newBuilder()
                    .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port)))
                    .build()
            socksClient
                .newCall(Request.Builder().url("$baseUrl/health").get().build())
                .execute()
                .use { resp ->
                    if (!resp.isSuccessful) return@use null
                    KeyCodeJson.instance.decodeFromString(
                        HealthResponse.serializer(),
                        resp.body?.string().orEmpty(),
                    )
                }
        }.getOrNull()

    /** 探测并同时返回 daemon 广播的其它地址，用于补充候选池。 */
    suspend fun probeWithUrls(baseUrl: String): Pair<HealthResponse, List<String>>? {
        val health = probe(baseUrl) ?: return null
        return health to normalize(health.urls)
    }
}
