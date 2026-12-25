package com.clashgo.android.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clashgo.android.domain.model.LogLevel
import com.clashgo.android.domain.model.LogSource
import com.clashgo.android.util.AppLogger
import com.clashgo.android.util.DiagnosticLogStore
import com.clashgo.android.util.LogEntry
import java.io.Writer
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class LogUiState(
    val source: LogSource = LogSource.Application,
    val isConnected: Boolean = false,
    val minimumLevel: LogLevel = LogLevel.Info,
)

@Immutable
data class LogExport(val source: LogSource, val fileName: String)

class LogViewModel(private val store: DiagnosticLogStore = AppLogger.logs) : ViewModel() {
    private val _uiState = MutableStateFlow(LogUiState())
    val uiState: StateFlow<LogUiState> = _uiState.asStateFlow()
    private val _logs = MutableStateFlow<ImmutableList<LogEntry>>(persistentListOf())
    val logs: StateFlow<ImmutableList<LogEntry>> = _logs.asStateFlow()
    private var observingJob: Job? = null
    private var refreshJob: Job? = null
    private var lastRevision = -1L

    fun startObserving() {
        if (observingJob != null) return
        observingJob = viewModelScope.launch {
            launch {
                store.coreConnected.collect { connected ->
                    if (_uiState.value.isConnected != connected) {
                        _uiState.value = _uiState.value.copy(isConnected = connected)
                    }
                }
            }
            launch {
                publishSnapshot(force = true)
                // 不用 debounce：持续刷屏会让 debounce 永远等不到静默期。改成空闲挂起、有更新后用固定窗口合并，
                // 空闲零唤醒，高频率日志也能按固定节奏上屏。
                while (isActive) {
                    store.revision.first { it != lastRevision }
                    delay(REFRESH_WINDOW_MS)
                    publishSnapshot(force = true)
                }
            }
        }
    }

    fun stopObserving() {
        observingJob?.cancel()
        observingJob = null
        refreshJob?.cancel()
        refreshJob = null
    }

    fun setSource(source: LogSource) {
        if (_uiState.value.source == source) return
        _uiState.value = _uiState.value.copy(source = source)
        requestRefresh(force = true)
    }

    fun setMinimumLevel(level: LogLevel) {
        if (_uiState.value.minimumLevel == level) return
        _uiState.value = _uiState.value.copy(minimumLevel = level)
        requestRefresh(force = true)
    }

    private fun requestRefresh(force: Boolean = false) {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch { publishSnapshot(force = force) }
    }

    private suspend fun publishSnapshot(force: Boolean) {
        val source = _uiState.value.source
        val minimumLevel = _uiState.value.minimumLevel
        val revision = store.revision.value
        if (!force && lastRevision == revision) return
        val snapshot = withContext(Dispatchers.Default) {
            store.snapshot(source, minimumLevel).asReversed().toPersistentList()
        }
        // 过滤条件在快照期间被切换过则丢弃旧结果；revision 记快照前的版本，期间新到的日志下一轮再补刷。
        if (_uiState.value.source != source || _uiState.value.minimumLevel != minimumLevel) return
        lastRevision = revision
        _logs.value = snapshot
    }

    suspend fun clearLogs(): Result<Unit> {
        val source = _uiState.value.source
        return withContext(Dispatchers.IO) { runCatching { store.clear(source) } }
            .onSuccess { publishSnapshot(force = true) }
            .onFailure { AppLogger.error("LogExport", "Failed to clear $source logs", it) }
    }

    fun prepareExport(): LogExport {
        val source = _uiState.value.source
        return LogExport(
            source = source,
            fileName = "ClashGo-${source.name.lowercase(Locale.ROOT)}-${LocalDateTime.now().format(EXPORT_TIME_FORMAT)}.txt",
        )
    }

    // 在 IO 线程调用：导出已保存的完整日志文件，与页面的等级筛选无关。
    fun writeExport(export: LogExport, output: Writer) {
        output.appendLine("ClashGo ${export.source.name} logs")
        output.appendLine(AppLogger.environment())
        output.appendLine("Time zone: ${ZoneId.systemDefault()}; exported at ${LocalDateTime.now()}")
        output.appendLine()
        val lines = store.export(export.source, output)
        if (lines == 0) output.appendLine("No log entries.")
        AppLogger.info("LogExport", "Exported $lines lines of ${export.source} logs")
    }

    private companion object {
        const val REFRESH_WINDOW_MS = 80L
        val EXPORT_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)
    }
}
