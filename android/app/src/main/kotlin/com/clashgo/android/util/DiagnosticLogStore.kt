package com.clashgo.android.util

import com.clashgo.android.domain.model.LogLevel
import com.clashgo.android.domain.model.LogMessage
import com.clashgo.android.domain.model.LogSource
import java.io.File
import java.io.Writer
import java.time.Instant
import java.util.concurrent.ExecutionException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

// 文件按上限保存全部级别的日志供导出，内存只留最近 MAX_LOGS 条供页面查看。
// 内存队列、磁盘写入、清空与导出全部排在同一串行队列执行：append 调用方只做脱敏/格式化并入队，锁内只有纯内存操作。
class DiagnosticLogStore(private val onStorageError: (Throwable) -> Unit = {}) {
    private class Channel {
        val buffer = ArrayDeque<LogEntry>()
        var file: FileLogStore? = null
    }

    private val channels = LogSource.entries.associateWith { Channel() }
    private val nextId = AtomicLong()
    // 队列满时由调用线程直接执行，给极端日志风暴一个自然背压，而不是无界堆积耗光内存。
    private val diskExecutor = ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        LinkedBlockingQueue(QUEUE_CAPACITY),
        { runnable -> Thread(runnable, "diagnostic-log-io").apply { isDaemon = true } },
        { runnable, _ -> runnable.run() },
    )
    private val _revision = MutableStateFlow(0L)
    val revision = _revision.asStateFlow()
    private val _coreConnected = MutableStateFlow(false)
    val coreConnected = _coreConnected.asStateFlow()

    // 启动恢复同样排在串行队列首位异步执行，不在主线程读 256KB 文件并解析；随后的 append/clear/export
    // 都排在它之后，启动日志不会漏写，恢复完成后 bump revision 让日志页刷新出历史内容。
    fun initialize(directory: File) {
        diskExecutor.execute {
            channels.forEach { (source, channel) ->
                val file = FileLogStore(File(directory, fileName(source)))
                synchronized(channel) {
                    channel.file?.close()
                    channel.file = file
                    channel.buffer.clear()
                }
                runCatching {
                    val restored = LogFormatter.parse(file.readTail(RESTORE_BYTES)).takeLast(MAX_LOGS)
                    synchronized(channel) {
                        restored.forEach { channel.buffer.addLast(it.copy(id = nextId.getAndIncrement())) }
                    }
                }.onFailure(onStorageError)
            }
            _revision.update { it + 1 }
        }
    }

    fun append(
        source: LogSource,
        level: LogLevel,
        tag: String,
        message: String,
        receivedAt: Instant = Instant.now(),
    ): LogEntry {
        // 脱敏与格式化放在锁外，并发日志调用各自完成 CPU 工作。
        val entry = LogEntry(nextId.getAndIncrement(), LogMessage(level, LogRedactor.redact(message)), receivedAt, tag)
        val formatted = LogFormatter.format(entry)
        val channel = channels.getValue(source)
        diskExecutor.execute {
            synchronized(channel) {
                channel.buffer.addLast(entry)
                while (channel.buffer.size > MAX_LOGS) channel.buffer.removeFirst()
            }
            val file = synchronized(channel) { channel.file }
            if (file != null) runCatching { file.append(formatted) }.onFailure(onStorageError)
            _revision.update { it + 1 }
        }
        return entry
    }

    fun snapshot(source: LogSource, minimumLevel: LogLevel): List<LogEntry> {
        val channel = channels.getValue(source)
        return synchronized(channel) { channel.buffer.filter { it.message.type >= minimumLevel } }
    }

    // 导出是日志唯一的外发出口：文件里可能有升级前未脱敏的记录，逐行再过一遍。返回写出的行数。
    // 排在同一磁盘队列尾部执行，保证读到的是当前已落盘的完整文件。
    fun export(source: LogSource, output: Writer): Int {
        val channel = channels.getValue(source)
        val bytes = submitDisk {
            val file = synchronized(channel) { channel.file } ?: return@submitDisk ByteArray(0)
            file.readBytes()
        }
        var lines = 0
        bytes.inputStream().bufferedReader(Charsets.UTF_8).useLines { sequence ->
            sequence.forEach {
                output.appendLine(LogRedactor.redact(it))
                lines++
            }
        }
        return lines
    }

    // 与排队的 append 串行执行，避免 clear 之后才落盘的旧日志重新出现在文件里。
    fun clear(source: LogSource) {
        val channel = channels.getValue(source)
        submitDisk {
            val file = synchronized(channel) { channel.file }
            if (file != null) runCatching { file.clear() }.onFailure(onStorageError)
            synchronized(channel) { channel.buffer.clear() }
        }
        _revision.update { it + 1 }
    }

    fun setCoreConnected(connected: Boolean) {
        _coreConnected.value = connected
    }

    private fun <T> submitDisk(block: () -> T): T {
        return try {
            diskExecutor.submit<T>(block).get()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IllegalStateException("Interrupted while accessing log storage", e)
        } catch (e: ExecutionException) {
            throw (e.cause ?: e)
        }
    }

    private companion object {
        const val MAX_LOGS = 500
        const val QUEUE_CAPACITY = 4096
        // 足够恢复 MAX_LOGS 条，启动耗时不随文件大小增长。
        const val RESTORE_BYTES = 256L * 1024L

        fun fileName(source: LogSource) = when (source) {
            LogSource.Application -> "clashgo.log"
            LogSource.Core -> "core.log"
        }
    }
}
