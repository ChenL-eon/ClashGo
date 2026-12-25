package com.clashgo.android.data.api

import com.clashgo.android.data.repository.MihomoRepositoryImpl
import com.clashgo.android.domain.repository.MihomoRepository
import com.clashgo.android.platform.ProxyServiceBridge
import com.clashgo.android.platform.ProxyServiceStatus
import com.clashgo.android.platform.ProxyState
import com.clashgo.android.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class MihomoConnectionManager(scope: CoroutineScope) {

    private val _repository = MutableStateFlow<MihomoRepository?>(null)
    val repository: StateFlow<MihomoRepository?> = _repository.asStateFlow()

    private val mutex = Mutex()
    private var current: MihomoRepository? = null
    private val coreLogs = CoreLogCollector(scope)

    init {
        scope.launch {
            ProxyServiceBridge.state
                // 只关心建连入参：errorMessage / errorNotified 等状态字段变化不该拆掉连接池与 WS 重建。
                .distinctUntilChangedBy { Triple(it.state, it.externalController, it.secret) }
                .collect { status ->
                    runCatching { applyStatus(status) }
                        .onFailure { AppLogger.error(TAG, "failed to apply proxy status ${status.state}", it) }
                }
        }
    }

    // 只停界面侧的内核日志订阅；代理服务、VPN 与内核进程不受影响。
    fun setUiVisible(visible: Boolean) {
        coreLogs.setVisible(visible)
    }

    private suspend fun applyStatus(status: ProxyServiceStatus) {
        val next: MihomoRepository? = when (status.state) {
            ProxyState.Running -> buildRepository(status)
            else -> null
        }
        replace(next)
    }

    // 先拿到锁再换字段和数据流，最后才关掉旧的：先发布新的能保证下游立刻看到。
    // Running 与外部控制地址 / secret 的转换由上游 distinctUntilChangedBy 去重，Stopped → Running 等状态跃迁照常重建。
    private suspend fun replace(next: MihomoRepository?) {
        mutex.withLock {
            val old = current
            current = next
            coreLogs.setRepository(next)
            _repository.value = next
            old?.close()
        }
    }

    private fun buildRepository(status: ProxyServiceStatus): MihomoRepository {
        val client = MihomoApiClient(
            baseUrl = "http://${status.externalController}",
            secret = status.secret,
        )
        val ws = MihomoWebSocket(client)
        return MihomoRepositoryImpl(client, ws)
    }

    private companion object {
        const val TAG = "MihomoConnectionManager"
    }
}
