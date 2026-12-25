package com.clashgo.android.util

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets

class FileLogStore(
    private val logFile: File,
    private val maxSizeBytes: Long = MAX_LOG_SIZE_BYTES,
) {
    private val lock = Any()
    private var output: BufferedOutputStream? = null
    private var approxSizeBytes = -1L

    fun append(line: String): Unit = synchronized(lock) {
        val bytes = (line + "\n").toByteArray(StandardCharsets.UTF_8)
        val stream = ensureOutput()
        stream.write(bytes)
        // 每条 flush 进内核页缓存，进程被杀不丢最后几行；相比反复开关文件只多一次 write 系统调用。
        stream.flush()
        approxSizeBytes += bytes.size
        if (approxSizeBytes > maxSizeBytes) trimToMaxSize()
    }

    fun readTail(maxBytes: Long): String = synchronized(lock) {
        output?.flush()
        if (!logFile.exists()) return@synchronized ""
        readTailBytes(maxBytes).toString(StandardCharsets.UTF_8)
    }

    fun readBytes(): ByteArray = synchronized(lock) {
        output?.flush()
        if (logFile.exists()) logFile.readBytes() else ByteArray(0)
    }

    fun clear() = synchronized(lock) {
        closeOutput()
        if (logFile.exists()) logFile.writeText("")
        approxSizeBytes = 0L
    }

    fun close() = synchronized(lock) {
        closeOutput()
    }

    private fun ensureOutput(): BufferedOutputStream {
        output?.let { return it }
        logFile.parentFile?.mkdirs()
        if (approxSizeBytes < 0L) approxSizeBytes = logFile.length()
        return BufferedOutputStream(FileOutputStream(logFile, true), BUFFER_SIZE_BYTES)
            .also { output = it }
    }

    private fun closeOutput() {
        runCatching { output?.close() }
        output = null
    }

    // 长度在内存里累计，避免每条日志都 stat 文件；只有超过上限才回读并截断。
    private fun trimToMaxSize() {
        closeOutput()
        logFile.writeBytes(readTailBytes(maxSizeBytes / 2))
        approxSizeBytes = logFile.length()
    }

    // 从尾部回读固定字节窗口，不把整个文件读进堆。窗口起点会切在半行中间，故丢掉首行残段；
    // UTF-8 多字节序列里不会出现 0x0A，按字节找换行是安全的。
    private fun readTailBytes(maxBytes: Long): ByteArray {
        if (maxBytes <= 0L) return ByteArray(0)
        val length = logFile.length()
        val start = (length - maxBytes).coerceAtLeast(0L)
        val bytes = ByteArray((length - start).toInt())
        RandomAccessFile(logFile, "r").use { input ->
            input.seek(start)
            input.readFully(bytes)
        }
        if (start == 0L) return bytes
        val firstBreak = bytes.indexOf('\n'.code.toByte())
        return if (firstBreak >= 0) bytes.copyOfRange(firstBreak + 1, bytes.size) else bytes
    }

    companion object {
        const val MAX_LOG_SIZE_BYTES = 5L * 1024L * 1024L
        private const val BUFFER_SIZE_BYTES = 32 * 1024
    }
}
