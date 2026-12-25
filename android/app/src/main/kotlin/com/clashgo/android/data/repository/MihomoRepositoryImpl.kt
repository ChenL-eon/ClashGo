package com.clashgo.android.data.repository

import com.clashgo.android.data.api.MihomoApiClient
import com.clashgo.android.data.api.MihomoWebSocket
import com.clashgo.android.domain.model.ConnectionsResponse
import com.clashgo.android.domain.model.DelayResult
import com.clashgo.android.domain.model.DnsQueryResponse
import com.clashgo.android.domain.model.GroupsResponse
import com.clashgo.android.domain.model.LogEvent
import com.clashgo.android.domain.model.MemoryData
import com.clashgo.android.domain.model.MihomoConfig
import com.clashgo.android.domain.model.MihomoVersion
import com.clashgo.android.domain.model.ProvidersResponse
import com.clashgo.android.domain.model.ProxiesResponse
import com.clashgo.android.domain.model.RuleProvidersResponse
import com.clashgo.android.domain.model.RulesResponse
import com.clashgo.android.domain.model.TrafficData
import com.clashgo.android.domain.model.TestedDelay
import com.clashgo.android.domain.repository.MihomoRepository
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class MihomoRepositoryImpl(
    private val apiClient: MihomoApiClient,
    private val webSocket: MihomoWebSocket,
) : MihomoRepository {

    override val connectionState: StateFlow<Boolean> get() = webSocket.connectionState

    private val delaySemaphore = Semaphore(DELAY_CONCURRENCY)
    private val delayStateLock = Any()
    private val activeDelayTests = mutableMapOf<String, Int>()
    private var closed = false
    private var delayRevision = 0L
    private val _testingNodes = MutableStateFlow<Set<String>>(emptySet())
    override val testingNodes: StateFlow<Set<String>> = _testingNodes.asStateFlow()
    private val _delayResults = MutableStateFlow<Map<String, TestedDelay>>(persistentMapOf())
    override val delayResults: StateFlow<Map<String, TestedDelay>> = _delayResults.asStateFlow()

    override fun trafficFlow(): Flow<TrafficData> = webSocket.trafficFlow()
    override fun logsFlow(level: String): Flow<LogEvent> = webSocket.logsFlow(level)
    override fun memoryFlow(): Flow<MemoryData> = webSocket.memoryFlow()

    override suspend fun getVersion(): Result<MihomoVersion> = io { apiClient.getVersion() }
    override suspend fun getConfig(): Result<MihomoConfig> = io { apiClient.getConfig() }
    override suspend fun getProxies(): Result<ProxiesResponse> = io { apiClient.getProxies() }
    override suspend fun getGroups(): Result<GroupsResponse> = io { apiClient.getGroups() }
    override suspend fun selectProxy(group: String, name: String): Result<Unit> = io { apiClient.selectProxy(group, name) }
    override suspend fun unfixProxy(group: String): Result<Unit> = io { apiClient.unfixProxy(group) }
    override suspend fun getProxyDelay(
        name: String,
        testUrl: String,
        timeout: Int,
    ): Result<DelayResult> =
        testDelay(name) { apiClient.getProxyDelay(name, testUrl, timeout) }

    override suspend fun getProviderProxyDelay(
        provider: String,
        name: String,
        testUrl: String,
        timeout: Int,
    ): Result<DelayResult> =
        testDelay(name) { apiClient.getProviderProxyDelay(provider, name, testUrl, timeout) }

    // 固定 worker 从共享索引队列取节点，不为几千个节点各建一个 Deferred；
    // 并发预算仍由 testDelay 内的全局信号量统一控制（与单测、定时测速共享）。
    override suspend fun testDelays(
        nodes: Collection<String>,
        providerOf: Map<String, String>,
        testUrl: String,
    ) {
        val queue = nodes.distinct()
        if (queue.isEmpty()) return
        val nextIndex = AtomicInteger(0)
        coroutineScope {
            repeat(minOf(DELAY_CONCURRENCY, queue.size)) {
                launch {
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val index = nextIndex.getAndIncrement()
                        if (index >= queue.size) break
                        val name = queue[index]
                        val provider = providerOf[name]
                        if (provider != null) {
                            getProviderProxyDelay(provider, name, testUrl)
                        } else {
                            getProxyDelay(name, testUrl)
                        }
                    }
                }
            }
        }
    }

    // 单测、批测与后台测速共用并发预算，拿到名额后才显示节点进度。
    private suspend fun testDelay(name: String, block: suspend () -> DelayResult): Result<DelayResult> =
        delaySemaphore.withPermit {
            synchronized(delayStateLock) {
                if (closed) throw CancellationException("Mihomo repository is closed")
                activeDelayTests[name] = (activeDelayTests[name] ?: 0) + 1
                _testingNodes.value = activeDelayTests.keys.toPersistentSet()
            }
            try {
                io { block() }.also { result ->
                    synchronized(delayStateLock) {
                        if (!closed) {
                            val measured = result.getOrNull()?.delay?.takeIf { it > 0 }
                            // 测不通时保留最后一次有效值：一次网络抖动不该让列表里所有节点
                            // 同时变成 -1（隐藏不可用节点会把它们全部抹掉）。
                            val previous = _delayResults.value[name]
                            val delay = measured ?: previous?.delay?.takeIf { it > 0 } ?: -1
                            _delayResults.value = _delayResults.value.toPersistentMap()
                                .putting(name, TestedDelay(delay, ++delayRevision, failed = measured == null))
                        }
                    }
                }
            } finally {
                synchronized(delayStateLock) {
                    val count = (activeDelayTests[name] ?: 0) - 1
                    if (count > 0) activeDelayTests[name] = count else activeDelayTests.remove(name)
                    _testingNodes.value = activeDelayTests.keys.toPersistentSet()
                }
            }
        }

    override suspend fun getRules(): Result<RulesResponse> = io { apiClient.getRules() }
    override fun connectionsFlow(): Flow<ConnectionsResponse> = webSocket.connectionsFlow()
    override suspend fun getConnections(): Result<ConnectionsResponse> = io { apiClient.getConnections() }
    override suspend fun closeAllConnections(): Result<Unit> = io { apiClient.closeAllConnections() }
    override suspend fun closeConnection(id: String): Result<Unit> = io { apiClient.closeConnection(id) }
    override suspend fun getProviders(): Result<ProvidersResponse> = io { apiClient.getProviders() }
    override suspend fun updateProvider(name: String): Result<Unit> = io { apiClient.updateProvider(name) }
    override suspend fun getRuleProviders(): Result<RuleProvidersResponse> =
        io { apiClient.getRuleProviders() }

    override suspend fun updateRuleProvider(name: String): Result<Unit> = io { apiClient.updateRuleProvider(name) }
    override suspend fun queryDns(name: String, type: String): Result<DnsQueryResponse> = io { apiClient.queryDns(name, type) }
    override suspend fun flushFakeIp(): Result<Unit> = io { apiClient.flushFakeIp() }
    override suspend fun flushDnsCache(): Result<Unit> = io { apiClient.flushDnsCache() }

    override fun close() {
        synchronized(delayStateLock) {
            closed = true
            activeDelayTests.clear()
            _testingNodes.value = emptySet()
            _delayResults.value = emptyMap()
        }
        apiClient.close()
        webSocket.close()
    }

    // Ktor 的 body() 反序列化在调用方上下文执行，主线程调用时几千节点的 JSON 会直接卡住动画帧。
    // runCatching 会吞掉 CancellationException，取消 loadJob 时必须再抛出去，否则旧请求会跑完把界面写成旧订阅。
    private suspend inline fun <T> io(crossinline block: suspend () -> T): Result<T> =
        withContext(Dispatchers.IO) {
            try {
                Result.success(block())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private companion object {
        // 单测、批测与后台测速共用；MihomoApiClient 的 OkHttp Dispatcher 每主机并发
        // 不低于此值，离线侧对齐 offlineTestConcurrency。
        const val DELAY_CONCURRENCY = 16
    }
}
