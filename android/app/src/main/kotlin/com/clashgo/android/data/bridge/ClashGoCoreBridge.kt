package com.clashgo.android.data.bridge

import com.clashgo.android.domain.model.ChainProxyContext
import com.clashgo.android.domain.model.OfflineProxySnapshot
import com.clashgo.android.domain.model.RuleOverrideContext
import com.clashgo.android.service.ProfileFileOps
import com.clashgo.android.util.AppLogger
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

data class AgeKeyPair(val secretKey: String, val publicKey: String)

@Serializable
data class CoreFetchProgress(
    val action: String,
    val args: List<String> = emptyList(),
    val progress: Int = -1,
    val max: Int = -1,
)

@Serializable
data class CoreFetchResult(
    val upload: Long = 0,
    val download: Long = 0,
    val total: Long = 0,
    val expire: Long = 0,
    val fileName: String = "",
    val builtinChainProxyNames: List<String> = emptyList(),
)

@Serializable
private data class TransformCheck(val hasCycle: Boolean = false)

@Serializable
private data class OfflineDelaySnapshot(val delays: Map<String, Int> = emptyMap())

class ClashGoCoreError(message: String) : RuntimeException(message)

object ClashGoCoreBridge {

    private val tokenSeq = AtomicInteger(1)
    private val json = Json { ignoreUnknownKeys = true }
    private val nativeInitLock = Any()

    @Volatile
    private var nativeReady = false

    @Volatile
    private var nativeHomeDir: String? = null

    // 48MB 的 libmihomo.so 不在类初始化或主线程加载：后台预载与 Application 初始化并行，
    // 其余 JNI 入口统一先调 ensureNativeReady()，尚未加载完时在调用方自己的线程上等待。
    fun init(homeDir: String) {
        nativeHomeDir = homeDir
        thread(isDaemon = true, name = "clashgo-jni-init") {
            runCatching { ensureNativeReady() }
                .onFailure { AppLogger.error(TAG, "Failed to load native core libraries", it) }
        }
    }

    private fun ensureNativeReady() {
        if (nativeReady) return
        synchronized(nativeInitLock) {
            if (nativeReady) return
            val dir = nativeHomeDir ?: error("ClashGoCoreBridge.init must be called before JNI access")
            // 加载顺序不能换：桥接库链接了 mihomo 库里的符号，必须先把 mihomo 库装进来。
            System.loadLibrary("mihomo")
            System.loadLibrary("clashgo_jni")
            nativeCoreInit(dir)
            nativeReady = true
        }
    }

    // 取消钩子必须在阻塞调用之前挂好：这个原生调用不响应协程取消，等它返回时下层已经清掉了取消登记表，
    // 那时再喊停就是空操作，锁会被一直占到超时。
    suspend fun fetchAndValid(
        workDir: String,
        url: String,
        force: Boolean,
        httpProxy: String?,
        userAgent: String,
        ageSecretKey: String,
        onProgress: suspend (CoreFetchProgress) -> Unit,
    ): CoreFetchResult = coroutineScope {
        val token = tokenSeq.getAndIncrement()
        val nativeDone = AtomicBoolean(false)
        val nativeStarted = AtomicBoolean(false)
        // UNDISPATCHED 保证 watcher 在进入阻塞 JNI 前已经停在 awaitCancellation；
        // nativeStarted 挡住 JNI 尚未开始的取消，避免在 Go 侧留下没有人消费的早到 token。
        val canceller = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (!nativeDone.get() && nativeStarted.get()) runCatching { nativeCancel(token) }
            }
        }
        val pollerJob = launchProgressPoller(this, token, onProgress)
        try {
            val raw = withContext(Dispatchers.IO) {
                ProfileFileOps.awaitGeodata()
                ensureNativeReady()
                currentCoroutineContext().ensureActive()
                nativeStarted.set(true)
                try {
                    nativeFetchAndValid(workDir, url, force, httpProxy, userAgent, token, ageSecretKey)
                } finally {
                    nativeDone.set(true)
                }
            }
            decodePayload(raw, CoreFetchResult.serializer())
        } finally {
            canceller.cancel()
            pollerJob.cancel()
        }
    }

    private fun launchProgressPoller(
        scope: CoroutineScope,
        token: Int,
        onProgress: suspend (CoreFetchProgress) -> Unit,
    ) = scope.launch(Dispatchers.IO) {
        ensureNativeReady()
        var last: String? = null
        while (isActive) {
            val current = nativeQueryProgress(token)
            if (current != null && current != last) {
                last = current
                runCatching { json.decodeFromString(CoreFetchProgress.serializer(), current) }
                    .onSuccess { onProgress(it) }
            }
            delay(PROGRESS_POLL_INTERVAL_MS)
        }
    }

    // Go 侧发布的是累积结果，这里只回传尚未见过的节点，避免同一批结果重复触发界面重组。
    private fun launchOfflineDelayPoller(
        scope: CoroutineScope,
        token: Int,
        onProgress: suspend (Map<String, Int>) -> Unit,
    ) = scope.launch(Dispatchers.IO) {
        ensureNativeReady()
        var last: String? = null
        var applied = emptyMap<String, Int>()
        while (isActive) {
            val current = nativeQueryProgress(token)
            if (current != null && current != last) {
                last = current
                runCatching { json.decodeFromString(OfflineDelaySnapshot.serializer(), current) }
                    .onSuccess { snapshot ->
                        val fresh = snapshot.delays.filter { (name, delay) -> applied[name] != delay }
                        if (fresh.isNotEmpty()) {
                            applied = snapshot.delays
                            onProgress(fresh)
                        }
                    }
            }
            delay(PROGRESS_POLL_INTERVAL_MS)
        }
    }

    @JvmStatic
    private external fun nativeCoreInit(homeDir: String)

    @JvmStatic
    private external fun nativeFetchAndValid(
        workDir: String,
        url: String,
        force: Boolean,
        httpProxy: String?,
        userAgent: String,
        token: Int,
        ageSecretKey: String,
    ): String?

    @JvmStatic
    private external fun nativeCancel(token: Int)

    @JvmStatic
    private external fun nativeQueryProgress(token: Int): String?

    fun generateAgeKeyPair(hybrid: Boolean = false): AgeKeyPair? {
        ensureNativeReady()
        val raw = (if (hybrid) nativeGenAgeHybridKeyPair() else nativeGenAgeKeyPair()) ?: return null
        if (raw.startsWith("error:")) return null
        val lines = raw.split("\n")
        if (lines.size < 2) return null
        val secret = lines[0].trim()
        val public = lines[1].trim()
        if (secret.isEmpty() || public.isEmpty()) return null
        return AgeKeyPair(secretKey = secret, publicKey = public)
    }

    // 把 age 加密的配置解到 target，未加密的原样复制；失败抛 ClashGoCoreError。
    fun decryptFile(source: File, target: File, secretKey: String) {
        ensureNativeReady()
        val raw = nativeDecryptFile(source.path, target.path, secretKey)
        if (raw != null && raw.startsWith("error:")) {
            throw ClashGoCoreError(raw.removePrefix("error:").trim())
        }
    }

    // 从 APK 里解出 xz 压缩的 asset 写到 target，失败抛 ClashGoCoreError。
    fun extractXzAsset(apkPath: String, entry: String, target: File) {
        ensureNativeReady()
        val raw = nativeExtractXzAsset(apkPath, entry, target.path)
        if (raw != null && raw.startsWith("error:")) {
            throw ClashGoCoreError(raw.removePrefix("error:").trim())
        }
    }

    @JvmStatic
    private external fun nativeExtractXzAsset(apkPath: String, entry: String, target: String): String?

    @JvmStatic
    private external fun nativeDecryptFile(source: String, target: String, secretKey: String): String?

    // 与运行时同一套变换与解析流程，失败抛 ClashGoCoreError；返回变换后的配置是否含链式代理循环引用。
    fun validateTransform(workDir: File, transform: File, ageSecretKey: String): Boolean {
        ProfileFileOps.awaitGeodata()
        ensureNativeReady()
        val raw = nativeValidateTransform(workDir.path, transform.path, ageSecretKey)
        return decodePayload(raw, TransformCheck.serializer()).hasCycle
    }

    // transform 为 null 时直接取订阅原文。
    fun chainProxyContext(workDir: File, transform: File?, ageSecretKey: String): ChainProxyContext {
        ensureNativeReady()
        return decodePayload(
            nativeChainProxyContext(workDir.path, transform?.path.orEmpty(), ageSecretKey),
            ChainProxyContext.serializer(),
        )
    }

    // transform 只带覆写与链式代理，得到的是规则覆写之前的基线。
    fun ruleContext(workDir: File, transform: File?, ageSecretKey: String): RuleOverrideContext {
        ensureNativeReady()
        return decodePayload(
            nativeRuleContext(workDir.path, transform?.path.orEmpty(), ageSecretKey),
            RuleOverrideContext.serializer(),
        )
    }

    // 停止态没有内核 API，用同一套变换与解析把订阅配置还原成代理页的数据快照。
    fun offlineProxySnapshot(workDir: File, transform: File?, ageSecretKey: String): OfflineProxySnapshot {
        ProfileFileOps.awaitGeodata()
        ensureNativeReady()
        return decodePayload(
            nativeOfflineProxySnapshot(workDir.path, transform?.path.orEmpty(), ageSecretKey),
            OfflineProxySnapshot.serializer(),
        )
    }

    // 离线测速在进程内直接拨测配置里的节点，与运行时 /proxies/{name}/delay 使用同一个 URLTest。
    // unifiedDelay 必须由调用方传入：离线解析不经过 executor.Initial，不能指望配置自己写进全局开关。
    // onProgress 只带本轮新测出的节点，调用方据此边测边回填界面。
    suspend fun testOfflineDelays(
        workDir: File,
        transform: File?,
        ageSecretKey: String,
        nodes: Collection<String>,
        testUrl: String,
        timeout: Int,
        unifiedDelay: Boolean,
        onProgress: suspend (Map<String, Int>) -> Unit = {},
    ): Map<String, Int> = coroutineScope {
        val token = tokenSeq.getAndIncrement()
        val nativeDone = AtomicBoolean(false)
        val nativeStarted = AtomicBoolean(false)
        val canceller = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (!nativeDone.get() && nativeStarted.get()) runCatching { nativeCancel(token) }
            }
        }
        val pollerJob = launchOfflineDelayPoller(this, token, onProgress)
        try {
            val raw = withContext(Dispatchers.IO) {
                ProfileFileOps.awaitGeodata()
                ensureNativeReady()
                currentCoroutineContext().ensureActive()
                val names = json.encodeToString(ListSerializer(String.serializer()), nodes.toList())
                nativeStarted.set(true)
                try {
                    nativeTestOfflineDelays(
                        workDir.path,
                        transform?.path.orEmpty(),
                        ageSecretKey,
                        names,
                        testUrl,
                        timeout,
                        unifiedDelay,
                        token,
                    )
                } finally {
                    nativeDone.set(true)
                }
            }
            if (raw == "error: canceled") throw CancellationException("offline delay test canceled")
            decodePayload(raw, OfflineDelaySnapshot.serializer()).delays
        } finally {
            canceller.cancel()
            pollerJob.cancel()
        }
    }

    private fun <T> decodePayload(raw: String?, serializer: KSerializer<T>): T {
        if (raw.isNullOrEmpty()) throw ClashGoCoreError("native returned empty result")
        if (raw.startsWith("error:")) throw ClashGoCoreError(raw.removePrefix("error:").trim())
        return runCatching { json.decodeFromString(serializer, raw) }
            .getOrElse { throw ClashGoCoreError("invalid native payload: $raw") }
    }

    @JvmStatic
    private external fun nativeValidateTransform(workDir: String, transform: String, secretKey: String): String?

    @JvmStatic
    private external fun nativeChainProxyContext(workDir: String, transform: String, secretKey: String): String?

    @JvmStatic
    private external fun nativeRuleContext(workDir: String, transform: String, secretKey: String): String?

    @JvmStatic
    private external fun nativeOfflineProxySnapshot(workDir: String, transform: String, secretKey: String): String?

    @JvmStatic
    private external fun nativeTestOfflineDelays(
        workDir: String,
        transform: String,
        secretKey: String,
        namesJson: String,
        testUrl: String,
        timeout: Int,
        unifiedDelay: Boolean,
        token: Int,
    ): String?

    @JvmStatic
    private external fun nativeGenAgeKeyPair(): String?

    @JvmStatic
    private external fun nativeGenAgeHybridKeyPair(): String?

    private const val PROGRESS_POLL_INTERVAL_MS = 150L
    private const val TAG = "ClashGoCoreBridge"
}
