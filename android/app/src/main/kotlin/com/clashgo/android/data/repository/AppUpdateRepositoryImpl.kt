package com.clashgo.android.data.repository

import com.clashgo.android.domain.model.AppUpdateInfo
import com.clashgo.android.domain.model.AppUpdateResult
import com.clashgo.android.domain.model.UpdateChannel
import com.clashgo.android.domain.repository.AppUpdateRepository
import com.clashgo.android.util.AppLogger
import io.ktor.client.HttpClient
import io.ktor.client.engine.ProxyBuilder
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AppUpdateRepositoryImpl(
    private val proxyResolver: SubscriptionProxyResolver,
) : AppUpdateRepository {
    override suspend fun checkForUpdate(
        currentVersion: String,
        channel: UpdateChannel,
    ): AppUpdateResult = withContext(Dispatchers.IO) {
        try {
            val installedVersion = requireNotNull(parseVersion(currentVersion))
            val proxyUrl = proxyResolver.resolve()
            HttpClient(OkHttp) {
                engine { proxy = proxyUrl?.let { ProxyBuilder.http(Url(it)) } }
                install(HttpTimeout) {
                    connectTimeoutMillis = 10_000
                    socketTimeoutMillis = 10_000
                    requestTimeoutMillis = 15_000
                }
                // 手动处理 releases/latest 的重定向，其余请求直接读 200 响应。
                followRedirects = false
                defaultRequest {
                    header("User-Agent", "ClashGo")
                }
            }.use { client ->
                val releases = parseFeed(client.fetch(RELEASES_FEED_URL))
                val candidate = when (channel) {
                    UpdateChannel.STABLE -> releases
                        .filter { it.version.betaNumber == null }
                        .maxByOrNull { it.version }
                        ?: client.fetchLatestStable()
                    UpdateChannel.TEST -> releases.maxByOrNull { it.version }
                }
                requireNotNull(candidate) { "No published release for channel $channel" }
                if (candidate.version > installedVersion) {
                    AppUpdateResult.Available(candidate.info)
                } else {
                    AppUpdateResult.UpToDate
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.error("AppUpdate", "Failed to check for updates", e)
            AppUpdateResult.Failed
        }
    }

    private suspend fun HttpClient.fetch(url: String): String {
        val response = get(url)
        check(response.status == HttpStatusCode.OK) { "Unexpected release response: ${response.status}" }
        return response.bodyAsText()
    }

    private suspend fun HttpClient.fetchLatestStable(): RemoteRelease? {
        val response = get("$RELEASES_WEB_URL/latest")
        check(response.status.value in 300..399) { "Unexpected latest release response: ${response.status}" }
        val tag = response.headers[HttpHeaders.Location]
            ?.substringAfter("/releases/tag/", missingDelimiterValue = "")
            ?.substringBefore("?")
            ?.substringBefore("#")
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val version = parseVersion(tag)?.takeIf { it.betaNumber == null } ?: return null
        return RemoteRelease(
            version = version,
            info = AppUpdateInfo(tag.removePrefix("v"), "$RELEASES_WEB_URL/tag/$tag", ""),
        )
    }

    private companion object {
        // GitHub 未鉴权 API 按出口 IP 限制 60 次/小时，共享代理节点常返回 403；
        // releases.atom 与 /releases/latest 属于网页入口，不受该配额影响。
        const val RELEASES_WEB_URL = "https://github.com/ChenL-eon/ClashGo/releases"
        const val RELEASES_FEED_URL = "$RELEASES_WEB_URL.atom"
    }
}

private fun parseFeed(xml: String): List<RemoteRelease> =
    FEED_ENTRY_PATTERN.findAll(xml).mapNotNull { parseFeedEntry(it.groupValues[1]) }.toList()

private fun parseFeedEntry(entry: String): RemoteRelease? {
    val link = ENTRY_LINK_PATTERN.find(entry)?.groupValues?.get(1) ?: return null
    val tag = link.substringAfter("/releases/tag/", missingDelimiterValue = "")
        .substringBefore("?")
        .substringBefore("#")
        .takeIf { it.isNotBlank() }
        ?: return null
    val version = parseVersion(tag) ?: return null
    val rawNotes = ENTRY_CONTENT_PATTERN.find(entry)?.groupValues?.get(1).orEmpty()
    return RemoteRelease(
        version = version,
        info = AppUpdateInfo(
            latestVersion = tag.removePrefix("v"),
            releaseUrl = link,
            releaseNotes = releaseNotesFromHtml(rawNotes),
        ),
    )
}

private fun releaseNotesFromHtml(rawHtml: String): String {
    val html = decodeEntities(rawHtml)
    val text = html
        .replace(Regex("""<hr\s*/?>""", RegexOption.IGNORE_CASE), "\n---\n")
        .replace(Regex("""<li[^>]*>""", RegexOption.IGNORE_CASE), "\n- ")
        .replace(Regex("""</li\s*>""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""<h[1-6][^>]*>""", RegexOption.IGNORE_CASE), "\n## ")
        .replace(Regex("""</h[1-6]\s*>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""</p\s*>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""</?(?:ul|ol|div)[^>]*>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""<[^>]+>"""), "")
    return decodeEntities(text)
        .lineSequence()
        .map { it.trimEnd() }
        .filter { it.isNotBlank() }
        .joinToString("\n")
}

private fun decodeEntities(text: String): String = ENTITY_PATTERN.replace(text) { match ->
    val entity = match.groupValues[1]
    when {
        entity == "lt" -> "<"
        entity == "gt" -> ">"
        entity == "quot" -> "\""
        entity == "apos" -> "'"
        entity == "amp" -> "&"
        entity == "nbsp" -> " "
        entity.startsWith("#x", ignoreCase = true) ->
            entity.drop(2).toIntOrNull(16)?.let(::codePointToString) ?: match.value
        entity.startsWith("#") ->
            entity.drop(1).toIntOrNull()?.let(::codePointToString) ?: match.value
        else -> match.value
    }
}

private fun codePointToString(codePoint: Int): String =
    if (Character.isValidCodePoint(codePoint)) String(Character.toChars(codePoint)) else ""

private val FEED_ENTRY_PATTERN = Regex("""<entry>(.*?)</entry>""", RegexOption.DOT_MATCHES_ALL)
private val ENTRY_LINK_PATTERN = Regex("""<link\b[^>]*\bhref="([^"]+)"[^>]*/?>""")
private val ENTRY_CONTENT_PATTERN = Regex("""<content[^>]*>(.*?)</content>""", RegexOption.DOT_MATCHES_ALL)
private val ENTITY_PATTERN = Regex("""&(#x[0-9a-fA-F]+|#\d+|lt|gt|quot|apos|amp|nbsp);""")

private data class RemoteRelease(val version: ParsedVersion, val info: AppUpdateInfo)

private data class ParsedVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val betaNumber: Int?,
) : Comparable<ParsedVersion> {
    override fun compareTo(other: ParsedVersion): Int {
        val core = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })
        if (core != 0) return core
        // 同版本稳定版高于测试版，测试序号按数值比较。
        return when {
            betaNumber == null && other.betaNumber == null -> 0
            betaNumber == null -> 1
            other.betaNumber == null -> -1
            else -> betaNumber.compareTo(other.betaNumber)
        }
    }
}

private fun parseVersion(raw: String): ParsedVersion? {
    val match = VERSION_PATTERN.matchEntire(raw.removePrefix("v")) ?: return null
    val beta = match.groupValues[4].takeIf { it.isNotEmpty() }
    return ParsedVersion(
        major = match.groupValues[1].toIntOrNull() ?: return null,
        minor = match.groupValues[2].toIntOrNull() ?: return null,
        patch = match.groupValues[3].toIntOrNull() ?: return null,
        betaNumber = if (beta != null) beta.toIntOrNull() ?: return null else null,
    )
}

private val VERSION_PATTERN = Regex("""(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-beta([1-9]\d*))?""")
