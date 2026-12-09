package com.clashgo.android.ui.platform

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.caverock.androidsvg.SVG
import com.clashgo.android.ui.platform.IconLoader.FAILURE_RETRY_INTERVAL
import com.clashgo.android.ui.platform.IconLoader.setProxyResolver
import io.ktor.client.HttpClient
import io.ktor.client.engine.ProxyBuilder
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.Url
import java.io.ByteArrayInputStream
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

// 图标地址多在境外而本应用流量永远绕开代理，运行中必须显式走 mihomo 的本机端口，否则图标加载极慢。
// 失败的地址一分钟内不再重试，免得列表滚回来又放一遍失败请求。
object IconLoader {

    private const val MAX_ENTRIES = 64
    private const val MAX_FAILURE_ENTRIES = 128
    private const val MAX_PARALLEL_DOWNLOADS = 3
    private val FAILURE_RETRY_INTERVAL = 60.seconds
    private val PROXY_RESOLVE_CACHE_TTL = 10.seconds

    private val semaphore = Semaphore(MAX_PARALLEL_DOWNLOADS)
    private val mutex = Mutex()

    private val cache = LinkedHashMap<String, ImageBitmap>()

    private val failures = LinkedHashMap<String, TimeMark>()

    private var proxyResolver: (suspend () -> String?)? = null

    private var resolvedProxy: Pair<TimeMark, String?>? = null

    private var directClient: HttpClient? = null
    private var proxyClient: Pair<String, HttpClient>? = null

    fun setProxyResolver(resolver: suspend () -> String?) {
        proxyResolver = resolver
    }

    suspend fun loadIcon(url: String): ImageBitmap? {
        if (url.isEmpty()) return null

        mutex.withLock {
            val hit = cache.remove(url)
            if (hit != null) {
                cache[url] = hit
                return hit
            }
            val failedAt = failures[url]
            if (failedAt != null) {
                if (failedAt.elapsedNow() < FAILURE_RETRY_INTERVAL) return null
                failures.remove(url)
            }
        }

        return withContext(Dispatchers.IO) {
            val diskBytes = runCatching { IconDiskCache.get(url) }.getOrNull()
            if (diskBytes != null) {
                val bitmap = runCatching { diskBytes.decodeToImageBitmap() }.getOrNull()
                if (bitmap != null) {
                    put(url, bitmap)
                    return@withContext bitmap
                }
            }

            semaphore.withPermit {
                mutex.withLock { cache[url] }?.let { return@withPermit it }
                try {
                    val client = obtainClient()
                    val bytes = client.get(url).readRawBytes()
                    val bitmap = bytes.decodeToImageBitmap() ?: error("unsupported icon format")
                    runCatching { IconDiskCache.put(url, bytes) }
                    put(url, bitmap)
                    bitmap
                } catch (_: Exception) {
                    markFailed(url)
                    null
                }
            }
        }
    }

    private suspend fun obtainClient(): HttpClient {
        val proxyUrl = resolveProxy()
        return mutex.withLock {
            if (proxyUrl == null) {
                proxyClient?.second?.close()
                proxyClient = null
                directClient ?: buildClient(null).also { directClient = it }
            } else {
                val current = proxyClient
                if (current != null && current.first == proxyUrl) {
                    current.second
                } else {
                    current?.second?.close()
                    buildClient(proxyUrl).also { proxyClient = proxyUrl to it }
                }
            }
        }
    }

    private suspend fun resolveProxy(): String? {
        val resolver = proxyResolver ?: return null
        mutex.withLock {
            val cached = resolvedProxy
            if (cached != null && cached.first.elapsedNow() < PROXY_RESOLVE_CACHE_TTL) {
                return cached.second
            }
        }
        val resolved = runCatching { resolver() }.getOrNull()
        mutex.withLock { resolvedProxy = TimeSource.Monotonic.markNow() to resolved }
        return resolved
    }

    private fun buildClient(proxyUrl: String?) = HttpClient {
        install(HttpTimeout) {
            connectTimeoutMillis = 5_000
            requestTimeoutMillis = 15_000
        }
        if (proxyUrl != null) {
            engine { proxy = ProxyBuilder.http(Url(proxyUrl)) }
        }
    }

    private suspend fun put(url: String, bitmap: ImageBitmap) {
        mutex.withLock {
            cache[url] = bitmap
            while (cache.size > MAX_ENTRIES) {
                val eldest = cache.keys.iterator().next()
                cache.remove(eldest)
            }
        }
    }

    private suspend fun markFailed(url: String) {
        mutex.withLock {
            failures.remove(url)
            failures[url] = TimeSource.Monotonic.markNow()
            while (failures.size > MAX_FAILURE_ENTRIES) {
                val eldest = failures.keys.iterator().next()
                failures.remove(eldest)
            }
        }
    }
}

private fun ByteArray.decodeToImageBitmap(): ImageBitmap? =
    BitmapFactory.decodeByteArray(this, 0, size)?.asImageBitmap() ?: decodeSvg()

// 32dp 的组图标按三倍屏渲染，96px 再缩小不会发糊。
private const val SVG_EDGE_PX = 96f

// 订阅附带的组图标（AIsouler/MyClash 那一套）几乎都是 SVG，BitmapFactory 只认位图，
// 不补这一步的话 icon 字段拿到了也永远是空白。drawable 常写成 1024×1024，必须先按位图尺寸重设文档大小，
// 否则渲染仍按原尺寸落笔，96px 的位图里只剩左上角透明的一小块。
private fun ByteArray.decodeSvg(): ImageBitmap? = runCatching {
    val svg = SVG.getFromInputStream(ByteArrayInputStream(this))
    val width = svg.documentWidth.takeIf { it.isFinite() && it > 0f } ?: 1f
    val height = svg.documentHeight.takeIf { it.isFinite() && it > 0f } ?: width
    val scale = SVG_EDGE_PX / max(width, height)
    val pixelWidth = (width * scale).roundToInt().coerceAtLeast(1)
    val pixelHeight = (height * scale).roundToInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(pixelWidth, pixelHeight, Bitmap.Config.ARGB_8888)
    svg.setDocumentWidth(pixelWidth.toFloat())
    svg.setDocumentHeight(pixelHeight.toFloat())
    svg.renderToCanvas(Canvas(bitmap))
    bitmap.asImageBitmap()
}.getOrNull()
