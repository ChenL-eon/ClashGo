package com.clashgo.android.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clashgo.android.data.api.MihomoConnectionManager
import com.clashgo.android.data.api.RuleLatencyTester
import com.clashgo.android.data.repository.OverrideJsonStore
import com.clashgo.android.domain.model.ConnectionInfo
import com.clashgo.android.domain.model.MihomoConfig
import com.clashgo.android.domain.model.ProvidersResponse
import com.clashgo.android.domain.model.Subscription
import com.clashgo.android.domain.model.SubscriptionInfo
import com.clashgo.android.domain.model.TunOverride
import com.clashgo.android.domain.repository.ExitIpRepository
import com.clashgo.android.domain.repository.MihomoRepository
import com.clashgo.android.platform.PlatformSystemInfo
import com.clashgo.android.platform.ProxyServiceBridge
import com.clashgo.android.platform.ProxyServiceController
import com.clashgo.android.platform.ProxyState
import com.clashgo.android.platform.TunMode
import com.clashgo.android.platform.showToast
import com.clashgo.android.util.FormatUtils
import com.clashgo.android.util.AppLogger
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class HomeUiState(
    val isRunning: Boolean = false,
    val isStarting: Boolean = false,
    val isStopping: Boolean = false,
    val mode: String = "rule",
    val tunStack: String = "",
    val tunMode: TunMode = TunMode.Vpn,
    val ipv6: Boolean = false,
    val config: MihomoConfig? = null,
    val latencyBaidu: Int = -1,
    val latencyCloudflare: Int = -1,
    val latencyGoogle: Int = -1,
    val isTestingLatency: Boolean = false,
    val latencyViaRules: Boolean = true,
    val exitIp: String = "",
    val exitCountryCode: String = "",
    val profileName: String = "",
    val errorMessage: String = "",
    val needsVpnPermission: Boolean = false,
)

@Immutable
data class TrafficHistory(
    val up: ImmutableList<Long> = persistentListOf(),
    val down: ImmutableList<Long> = persistentListOf(),
    val seq: Int = 0,
)

@Immutable
data class SpeedSnapshot(
    val uploadSpeed: String = "-- B/s",
    val downloadSpeed: String = "-- B/s",
    val history: TrafficHistory = TrafficHistory(),
)

enum class LatencyProbe(val url: String) {
    Baidu("http://www.baidu.com"),
    Cloudflare("http://www.cloudflare.com/cdn-cgi/trace"),
    Google("http://www.google.com/generate_204"),
}

@Immutable
data class MemorySnapshot(
    val ramUsage: String = "-- MB",
    val ramTotal: String = "-- MB",
)

@Immutable
data class ConnectionRate(
    val id: String,
    val host: String,
    val node: String,
    val uploadRate: Long,
    val downloadRate: Long,
)

@Immutable
data class SystemInfoSnapshot(
    val localIp: String = "0.0.0.0",
    val interfaceName: String = "--",
    val cpuUsage: String = "--%",
)

class HomeViewModel(
    private val serviceController: ProxyServiceController,
    private val overrideStore: OverrideJsonStore,
    private val connectionManager: MihomoConnectionManager,
    private val latencyTester: RuleLatencyTester,
    private val exitIpRepository: ExitIpRepository,
    private val getActiveSubscriptionId: () -> String? = { null },
    private val activeSubscription: StateFlow<Subscription?> = MutableStateFlow(null).asStateFlow(),
    private val onLiveProviderInfo: (subscriptionId: String?, info: SubscriptionInfo?) -> Unit = { _, _ -> },
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState(mode = persistedMode()))
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _speedState = MutableStateFlow(SpeedSnapshot())
    val speedState: StateFlow<SpeedSnapshot> = _speedState.asStateFlow()

    private val _memoryState = MutableStateFlow(MemorySnapshot())
    val memoryState: StateFlow<MemorySnapshot> = _memoryState.asStateFlow()

    private val _systemInfoState = MutableStateFlow(SystemInfoSnapshot())
    val systemInfoState: StateFlow<SystemInfoSnapshot> = _systemInfoState.asStateFlow()

    private val _uptimeState = MutableStateFlow(-1L)
    val uptimeState: StateFlow<Long> = _uptimeState.asStateFlow()

    private val upHistory = ArrayDeque<Long>(TRAFFIC_HISTORY_CAPACITY)
    private val downHistory = ArrayDeque<Long>(TRAFFIC_HISTORY_CAPACITY)
    private var trafficSeq = 0

    private val _topConnectionRates = MutableStateFlow<ImmutableList<ConnectionRate>?>(null)
    val topConnectionRates: StateFlow<ImmutableList<ConnectionRate>?> = _topConnectionRates.asStateFlow()

    private var prevConnectionBytes = emptyMap<String, LongArray>()
    private var prevConnectionAtMillis = 0L

    private var repository: MihomoRepository? = null
    private var latencyJob: Job? = null
    private var connectionRateJob: Job? = null
    private var trafficJob: Job? = null
    private var memoryJob: Job? = null
    private var systemInfoJob: Job? = null
    private var runtimeConfigJob: Job? = null
    private var initialLoadJob: Job? = null
    private var exitIpJob: Job? = null
    private var providerTrafficJob: Job? = null
    private var providerTrafficRequestId = 0L
    private var repositorySubscriptionId: String? = null
    private var startTime: Long = 0
    private var uptimeJob: Job? = null
    private var mihomoPid: Int = -1
    private val systemInfo = PlatformSystemInfo()

    private val uiVisible = MutableStateFlow(false)

    private var lastErrorToast: String? = null

    init {
        viewModelScope.launch {
            serviceController.status.collect { status ->
                when (status.state) {
                    ProxyState.Starting -> {
                        _uiState.value = _uiState.value.copy(
                            isRunning = false,
                            isStarting = true,
                            isStopping = false,
                            tunMode = status.tunMode,
                        )
                    }

                    ProxyState.Running -> {
                        _uiState.value = _uiState.value.copy(
                            isStarting = false,
                            isRunning = true,
                            tunMode = status.tunMode,
                        )
                        startTime = if (status.startTime > 0) status.startTime else Clock.System.now().toEpochMilliseconds()
                        mihomoPid = status.mihomoPid
                    }

                    ProxyState.Stopping -> {
                        _uiState.value = _uiState.value.copy(isRunning = false, isStopping = true)
                    }

                    // 这两个分支整体重建状态来清掉运行期的热数据，因此每个要留下的字段都得显式带上。
                    // tunMode 漏了就退回构造默认的 VPN，用户选着 ROOT 却在首页看到 VPN。
                    ProxyState.Stopped -> {
                        _uiState.value = HomeUiState(
                            mode = persistedMode(),
                            profileName = _uiState.value.profileName,
                            tunMode = status.tunMode,
                        )
                        lastErrorToast = null
                        resetHotStates()
                    }

                    ProxyState.Error -> {
                        val message = status.errorMessage
                        if (message.isNotBlank() && !status.errorNotified && message != lastErrorToast) {
                            lastErrorToast = message
                            showToast(message, long = true)
                        }
                        _uiState.value = HomeUiState(
                            errorMessage = message,
                            mode = persistedMode(),
                            profileName = _uiState.value.profileName,
                            tunMode = status.tunMode,
                        )
                        resetHotStates()
                    }
                }
            }
        }
        viewModelScope.launch {
            connectionManager.repository.collect { repo ->
                repository = repo
                if (repo != null) {
                    connectToMihomo()
                } else {
                    disconnectStreams()
                }
            }
        }
        viewModelScope.launch {
            activeSubscription.collect { sub ->
                _uiState.value = _uiState.value.copy(profileName = sub?.name.orEmpty())
                if (repository != null && getActiveSubscriptionId() != repositorySubscriptionId) {
                    clearProviderTraffic()
                }
            }
        }
    }

    private fun connectToMihomo() {
        val repo = repository ?: return
        val subscriptionId = getActiveSubscriptionId()
        repositorySubscriptionId = subscriptionId
        startTrafficCollection()
        startMemoryCollection()
        startSystemInfoCollection()
        startRuntimeConfigRefresh()
        startUptimeCounter()
        initialLoadJob?.cancel()
        initialLoadJob = viewModelScope.launch {
            loadConfig(repo)
            if (repository === repo) testLatency()
        }
        refreshProviderTraffic(repo, subscriptionId)
    }

    private suspend fun loadConfig(repo: MihomoRepository) {
        repo.getConfig().onSuccess { config ->
            if (repository !== repo) return@onSuccess
            _uiState.update {
                it.copy(
                    isRunning = true,
                    mode = config.mode,
                    tunStack = config.tun?.stack ?: "",
                    ipv6 = config.ipv6,
                    config = config,
                )
            }
        }
    }

    fun refreshExitIp() {
        exitIpJob?.cancel()
        if (!_uiState.value.isRunning) {
            _uiState.update {
                if (it.exitIp.isEmpty() && it.exitCountryCode.isEmpty()) it
                else it.copy(exitIp = "", exitCountryCode = "")
            }
            return
        }
        _uiState.update { it.copy(exitIp = "", exitCountryCode = "") }
        exitIpJob = viewModelScope.launch {
            val info = exitIpRepository.lookup()
            if (_uiState.value.isRunning) {
                _uiState.update {
                    it.copy(
                        exitIp = info?.ip.orEmpty(),
                        exitCountryCode = info?.countryCode.orEmpty(),
                    )
                }
            }
        }
    }

    private fun refreshProviderTraffic(repo: MihomoRepository, subscriptionId: String?) {
        providerTrafficJob?.cancel()
        val requestId = ++providerTrafficRequestId
        providerTrafficJob = viewModelScope.launch {
            loadProviderTrafficSnapshot(repo, subscriptionId, requestId)
        }
    }

    private suspend fun loadProviderTrafficSnapshot(
        repo: MihomoRepository,
        subscriptionId: String?,
        requestId: Long,
    ) {
        val result = repo.getProviders()
        if (!isCurrentProviderTrafficRequest(repo, subscriptionId, requestId)) return
        result.onSuccess { providers ->
            if (isCurrentProviderTrafficRequest(repo, subscriptionId, requestId)) {
                onLiveProviderInfo(subscriptionId, aggregateProviderInfo(providers))
            }
        }.onFailure {
            AppLogger.warn("HomeViewModel", "Failed to load provider info", it)
        }
    }

    private fun isCurrentProviderTrafficRequest(
        repo: MihomoRepository,
        subscriptionId: String?,
        requestId: Long,
    ): Boolean = repository === repo &&
            repositorySubscriptionId == subscriptionId &&
            getActiveSubscriptionId() == subscriptionId &&
            providerTrafficRequestId == requestId

    private fun clearProviderTraffic() {
        providerTrafficJob?.cancel()
        providerTrafficRequestId++
    }

    // 必须把所有订阅源的用量加起来。用量信息是每个源各自解析响应头得来的，
    // 一份配置里有多个源时随便取第一个，拿到的是哪个全看遍历顺序。
    private fun aggregateProviderInfo(providers: ProvidersResponse): SubscriptionInfo? {
        val valid = providers.providers.values.mapNotNull { info ->
            info.subscriptionInfo?.takeIf { it.Total > 0 }
        }
        if (valid.isEmpty()) return null
        if (valid.size == 1) return valid.first()
        return SubscriptionInfo(
            Upload = valid.sumOf { it.Upload },
            Download = valid.sumOf { it.Download },
            Total = valid.sumOf { it.Total },
            Expire = valid.filter { it.Expire > 0 }.minOfOrNull { it.Expire } ?: 0,
        )
    }

    private fun startTrafficCollection() {
        trafficJob?.cancel()
        val repo = repository ?: return
        trafficJob = viewModelScope.launch {
            uiVisible.collectLatest { visible ->
                if (!visible) return@collectLatest
                primeTrafficHistory()
                repo.trafficFlow().collect { traffic ->
                    if (repository !== repo) return@collect
                    upHistory.addLast(traffic.up)
                    downHistory.addLast(traffic.down)
                    while (upHistory.size > TRAFFIC_HISTORY_CAPACITY) upHistory.removeFirst()
                    while (downHistory.size > TRAFFIC_HISTORY_CAPACITY) downHistory.removeFirst()
                    _speedState.value = SpeedSnapshot(
                        uploadSpeed = FormatUtils.formatSpeed(traffic.up),
                        downloadSpeed = FormatUtils.formatSpeed(traffic.down),
                        history = TrafficHistory(
                            up = upHistory.toPersistentList(),
                            down = downHistory.toPersistentList(),
                            seq = ++trafficSeq,
                        ),
                    )
                    if (!_uiState.value.isRunning) {
                        _uiState.value = _uiState.value.copy(isRunning = true)
                    }
                }
            }
        }
    }

    // 只在速度详情打开时才订阅：这条流每秒推送全部连接的完整列表，几百条常驻解析代价不小。
    fun startConnectionRateTracking() {
        val repo = repository ?: return
        if (connectionRateJob?.isActive == true) return
        prevConnectionBytes = emptyMap()
        prevConnectionAtMillis = 0L
        _topConnectionRates.value = null
        connectionRateJob = viewModelScope.launch {
            repo.connectionsFlow()
                .collect { response ->
                    if (repository !== repo) return@collect
                    updateConnectionRates(response.connections)
                }
        }
    }

    fun stopConnectionRateTracking() {
        connectionRateJob?.cancel()
        connectionRateJob = null
        prevConnectionBytes = emptyMap()
        prevConnectionAtMillis = 0L
        _topConnectionRates.value = null
    }

    // mihomo 每条连接只给累计字节数，不给速度，照累计量排序会让长连接永远压在最前面。
    // 所以拿前后两次快照相减再除以实际间隔。第一轮只留基准不出结果，否则会把历史总量当成瞬时速度。
    private fun updateConnectionRates(connections: List<ConnectionInfo>) {
        val now = Clock.System.now().toEpochMilliseconds()
        val snapshot = connections.associate { it.id to longArrayOf(it.upload, it.download) }
        val elapsedMillis = now - prevConnectionAtMillis
        if (prevConnectionAtMillis == 0L || elapsedMillis <= 0) {
            prevConnectionBytes = snapshot
            prevConnectionAtMillis = now
            return
        }

        val perSecond = elapsedMillis / 1000.0
        val rates = connections.mapNotNull { conn ->
            val prev = prevConnectionBytes[conn.id]
            val upDelta = (conn.upload - (prev?.get(0) ?: 0L)).coerceAtLeast(0L)
            val downDelta = (conn.download - (prev?.get(1) ?: 0L)).coerceAtLeast(0L)
            if (upDelta == 0L && downDelta == 0L) return@mapNotNull null
            ConnectionRate(
                id = conn.id,
                host = conn.metadata.host.ifEmpty {
                    "${conn.metadata.destinationIP}:${conn.metadata.destinationPort}"
                },
                node = conn.chains.firstOrNull().orEmpty(),
                uploadRate = (upDelta / perSecond).toLong(),
                downloadRate = (downDelta / perSecond).toLong(),
            )
        }

        prevConnectionBytes = snapshot
        prevConnectionAtMillis = now
        _topConnectionRates.value = rates
            .sortedByDescending { it.uploadRate + it.downloadRate }
            .take(TOP_CONNECTION_COUNT)
            .toPersistentList()
    }

    private fun startMemoryCollection() {
        memoryJob?.cancel()
        val repo = repository ?: return
        memoryJob = viewModelScope.launch {
            uiVisible.collectLatest { visible ->
                if (!visible) return@collectLatest
                repo.memoryFlow().collect { memory ->
                    if (repository !== repo) return@collect
                    _memoryState.value = MemorySnapshot(
                        ramUsage = FormatUtils.formatBytes(memory.inuse),
                        ramTotal = if (memory.oslimit > 0) FormatUtils.formatBytes(memory.oslimit) else "-- MB",
                    )
                }
            }
        }
    }

    // 这些轮询挂在 ViewModel 的作用域上，不感知首页是否显示。不按页面生命周期掐掉，
    // 就是在后台或其它 Tab 每天几万次读系统文件、打本地流量与内存请求。
    private fun pollWhileVisible(interval: Duration, block: suspend () -> Unit): Job =
        viewModelScope.launch {
            while (true) {
                uiVisible.first { it }
                block()
                delay(interval)
            }
        }

    fun setPageVisible(visible: Boolean) {
        uiVisible.value = visible
    }

    private fun startUptimeCounter() {
        uptimeJob?.cancel()
        uptimeJob = pollWhileVisible(1000.milliseconds) {
            _uptimeState.value = (Clock.System.now().toEpochMilliseconds() - startTime) / 1000
        }
    }

    private fun startSystemInfoCollection() {
        systemInfoJob?.cancel()
        systemInfoJob = pollWhileVisible(2000.milliseconds) {
            val snapshot = withContext(Dispatchers.IO) {
                val networkInfo = systemInfo.getNetworkInfo()
                val cpu = systemInfo.getCpuUsage(mihomoPid)
                SystemInfoSnapshot(
                    localIp = networkInfo.localIp,
                    interfaceName = networkInfo.interfaceName,
                    cpuUsage = if (cpu >= 0) "${cpu.toInt()}%" else "--%",
                )
            }
            _systemInfoState.value = snapshot
        }
    }

    // 配置变化经热重载完成，服务重载成功会 bump configRevision；本地切换 applyProxyRouting 已同步本地字段，
    // 不再每 2s 轮询 /configs。回到首页可见时先补拉一次，之后只响应重载事件。
    private fun startRuntimeConfigRefresh() {
        runtimeConfigJob?.cancel()
        runtimeConfigJob = viewModelScope.launch {
            uiVisible.collectLatest { visible ->
                if (!visible) return@collectLatest
                // 先记基线再补拉：补拉途中发生的 revision 递增会被随后的 StateFlow 回放捕获，不被漏掉。
                val baseline = ProxyServiceBridge.configRevision.value
                refreshRuntimeConfig()
                ProxyServiceBridge.configRevision.collect { revision ->
                    if (revision != baseline) refreshRuntimeConfig()
                }
            }
        }
    }

    private suspend fun refreshRuntimeConfig() {
        repository?.getConfig()?.onSuccess { config ->
            val current = _uiState.value
            if (!current.isRunning || current.config == config) return@onSuccess
            _uiState.value = current.copy(
                mode = config.mode,
                tunStack = config.tun?.stack ?: "",
                ipv6 = config.ipv6,
                config = config,
            )
        }
    }

    // 先用 0 填满窗口：横向间距按窗口容量算，点数不够时曲线只占右边一小条（每秒一点即头
    // 一分钟都这样）。没流量时填 0 也是如实反映。
    private fun primeTrafficHistory() {
        upHistory.clear()
        downHistory.clear()
        repeat(TRAFFIC_HISTORY_CAPACITY) {
            upHistory.addLast(0L)
            downHistory.addLast(0L)
        }
    }

    private fun resetHotStates() {
        exitIpJob?.cancel()
        upHistory.clear()
        downHistory.clear()
        trafficSeq = 0
        _speedState.value = SpeedSnapshot()
        _memoryState.value = MemorySnapshot()
        _systemInfoState.value = SystemInfoSnapshot()
        _uptimeState.value = -1L
    }

    fun startProxy() {
        if (!serviceController.hasVpnPermission()) {
            _uiState.value = _uiState.value.copy(needsVpnPermission = true)
            serviceController.requestVpnPermission()
            return
        }
        serviceController.start(getActiveSubscriptionId())
    }

    fun stopProxy() {
        serviceController.stop()
    }

    fun onActiveSubscriptionChanged() {
        serviceController.onActiveSubscriptionChanged()
    }

    private fun persistedMode(): String = overrideStore.load().mode?.takeIf { it.isNotBlank() } ?: "rule"

    // 停止状态下也能改：写设置和代理是否在跑没关系，重启的事交给控制器判断。
    // 别改成直接重启，那会把用户没打算启动的代理拉起来。
    fun switchMode(mode: String) = applyProxyRouting(mode, null)

    fun applyProxyRouting(mode: String?, tunStack: String?) {
        val stack = tunStack?.takeUnless { _uiState.value.tunMode == TunMode.RootTproxy }
        if (mode == null && stack == null) return
        val current = overrideStore.load()
        val next = current.copy(
            mode = mode ?: current.mode,
            tun = if (stack == null) current.tun else (current.tun ?: TunOverride()).copy(stack = stack),
        )
        if (next == current) return
        overrideStore.save(next)
        _uiState.value = _uiState.value.copy(mode = mode ?: _uiState.value.mode, tunStack = stack ?: _uiState.value.tunStack)
        serviceController.restartWhenReady(getActiveSubscriptionId())
    }

    fun testLatency() {
        if (latencyJob?.isActive == true) return
        if (repository == null) return
        _uiState.value = _uiState.value.copy(isTestingLatency = true)

        latencyJob = viewModelScope.launch {
            try {
                val viaRules = LatencyProbe.entries.map { probe ->
                    async {
                        val delay = latencyTester.measure(probe.url, LATENCY_TIMEOUT_MILLIS)
                        if (delay == RuleLatencyTester.Unavailable) {
                            fallbackProbe(probe)
                            false
                        } else {
                            applyLatency(probe, delay)
                            true
                        }
                    }
                }.awaitAll()
                _uiState.value = _uiState.value.copy(latencyViaRules = viaRules.all { it })
            } finally {
                _uiState.value = _uiState.value.copy(isTestingLatency = false)
            }
        }
    }

    private suspend fun fallbackProbe(probe: LatencyProbe) {
        val result = repository?.getProxyDelay("GLOBAL", probe.url, LATENCY_TIMEOUT_MILLIS.toInt())
        applyLatency(probe, result?.getOrNull()?.delay ?: -1)
    }

    private fun applyLatency(probe: LatencyProbe, delay: Int) {
        _uiState.update {
            when (probe) {
                LatencyProbe.Baidu -> it.copy(latencyBaidu = delay)
                LatencyProbe.Cloudflare -> it.copy(latencyCloudflare = delay)
                LatencyProbe.Google -> it.copy(latencyGoogle = delay)
            }
        }
    }

    private fun disconnectStreams() {
        initialLoadJob?.cancel()
        clearProviderTraffic()
        repositorySubscriptionId = null
        trafficJob?.cancel()
        memoryJob?.cancel()
        systemInfoJob?.cancel()
        runtimeConfigJob?.cancel()
        uptimeJob?.cancel()
        latencyJob?.cancel()
        exitIpJob?.cancel()
        _uiState.update { it.copy(isTestingLatency = false) }
        stopConnectionRateTracking()
        onLiveProviderInfo(null, null)
        mihomoPid = -1
    }

    companion object {
        const val TRAFFIC_HISTORY_CAPACITY = 60

        private const val LATENCY_TIMEOUT_MILLIS = 5000L

        private const val TOP_CONNECTION_COUNT = 5
    }
}
