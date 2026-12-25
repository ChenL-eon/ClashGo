package com.clashgo.android.platform

import android.os.SystemClock
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit

data class NetworkInfoData(
    val localIp: String = "0.0.0.0",
    val interfaceName: String = "--",
)

class PlatformSystemInfo {

    private var prevCpuTime = 0L
    private var prevRealTime = 0L
    private var lastCpuPercent = -1f
    private var lastSampledPid = -1
    private var nextRootStatAtMillis = 0L

    // 优先挑 198.18/198.19 网段的地址：那是 mihomo 虚拟网卡自己的网段，代理在跑时它才是要显示的那张网卡。
    // 没有就退回第一张可用网卡。枚举网卡会阻塞，只能在 IO 线程调用。
    fun getNetworkInfo(): NetworkInfoData = runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return NetworkInfoData()
        var fallback: NetworkInfoData? = null
        for (intf in interfaces) {
            if (intf.isLoopback || !intf.isUp) continue
            for (addr in intf.inetAddresses) {
                if (addr !is Inet4Address || addr.isLoopbackAddress) continue
                val ip = addr.hostAddress ?: continue
                val info = NetworkInfoData(localIp = ip, interfaceName = intf.name)
                if (ip.startsWith("198.18.") || ip.startsWith("198.19.")) return info
                if (fallback == null) fallback = info
            }
        }
        fallback ?: NetworkInfoData()
    }.getOrDefault(NetworkInfoData())

    @Synchronized
    fun getCpuUsage(pid: Int = -1): Float {
        if (pid <= 0) return -1f
        if (pid != lastSampledPid) {
            lastSampledPid = pid
            prevCpuTime = 0L
            prevRealTime = 0L
            lastCpuPercent = -1f
            nextRootStatAtMillis = 0L
        }
        val line = readProcStat(pid) ?: return lastCpuPercent
        val parsed = parseProcStat(line)
        if (parsed >= 0f) lastCpuPercent = parsed
        return lastCpuPercent
    }

    // ROOT 模式下 mihomo 是别的用户的进程，直接读会被 Android 10+ 的 hidepid 挡住。
    // 借 su 读的频率限到 10s 一次（两次采样间隔内差分仍是该区间的平均 CPU 占用），其余轮次返回上次数值避免 UI 抖动。
    private fun readProcStat(pid: Int): String? {
        runCatching {
            File("/proc/$pid/stat").bufferedReader().use { it.readLine() }
        }.getOrNull()?.let { return it }

        val now = SystemClock.elapsedRealtime()
        if (now < nextRootStatAtMillis) return null
        nextRootStatAtMillis = now + ROOT_STAT_INTERVAL_MS
        return readStatAsRoot(pid)
    }

    private fun readStatAsRoot(pid: Int): String? {
        var process: Process? = null
        return try {
            val started = ProcessBuilder("su", "-c", "cat /proc/$pid/stat")
                .redirectErrorStream(true)
                .start()
            process = started
            // /proc/<pid>/stat 不足 1KB，不会撑满管道缓冲，先限时等待退出再读不会死锁。
            if (!started.waitFor(ROOT_STAT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                started.destroyForcibly()
                return null
            }
            if (started.exitValue() != 0) return null
            started.inputStream.bufferedReader().use { it.readLine() }
        } catch (_: Exception) {
            process?.destroyForcibly()
            null
        } finally {
            process?.inputStream?.let { runCatching { it.close() } }
            process?.errorStream?.let { runCatching { it.close() } }
            process?.outputStream?.let { runCatching { it.close() } }
        }
    }

    // 从 ')' 之后开始切字段：进程名本身可能带空格和括号，从行首数下标会错位。
    // 占用率要靠两次采样相减，所以首次调用只留基准、返回 -1 表示还没有结果。
    private fun parseProcStat(line: String): Float = runCatching {
        val parts = line.substringAfterLast(')').trim().split(" ")
        if (parts.size < 13) return -1f
        val cpuTime = parts[11].toLong() + parts[12].toLong()
        val realTime = SystemClock.elapsedRealtime()

        if (prevCpuTime == 0L) {
            prevCpuTime = cpuTime
            prevRealTime = realTime
            return -1f
        }

        val cpuDiff = cpuTime - prevCpuTime
        val timeDiff = realTime - prevRealTime
        prevCpuTime = cpuTime
        prevRealTime = realTime

        // 内核记的是时钟节拍，Android 上固定 100 Hz，一拍 10 毫秒，乘 10 换成毫秒再算占比。
        if (timeDiff == 0L) 0f
        else (cpuDiff.toFloat() * MILLIS_PER_TICK / timeDiff * 100).coerceIn(0f, 100f)
    }.getOrDefault(-1f)

    private companion object {
        const val MILLIS_PER_TICK = 10
        const val ROOT_STAT_INTERVAL_MS = 10_000L
        const val ROOT_STAT_TIMEOUT_SECONDS = 3L
    }
}
