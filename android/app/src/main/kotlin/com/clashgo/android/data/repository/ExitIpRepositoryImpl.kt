package com.clashgo.android.data.repository

import com.clashgo.android.domain.model.ExitIpInfo
import com.clashgo.android.domain.repository.ExitIpRepository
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

class ExitIpRepositoryImpl(
    private val proxyResolver: SubscriptionProxyResolver,
) : ExitIpRepository {
    override suspend fun lookup(): ExitIpInfo? = withContext(Dispatchers.IO) {
        val proxyUrl = proxyResolver.resolve() ?: return@withContext null
        val client = HttpClient(OkHttp) {
            engine { proxy = ProxyBuilder.http(Url(proxyUrl)) }
            install(HttpTimeout) {
                connectTimeoutMillis = LOOKUP_TIMEOUT_MILLIS
                socketTimeoutMillis = LOOKUP_TIMEOUT_MILLIS
                requestTimeoutMillis = LOOKUP_TIMEOUT_MILLIS
            }
            defaultRequest {
                header(HttpHeaders.UserAgent, "ClashGo")
            }
        }
        try {
            TRACE_URLS.firstNotNullOfOrNull { url ->
                try {
                    val response = client.get(url)
                    if (response.status != HttpStatusCode.OK) {
                        AppLogger.warn("ExitIp", "Unexpected trace response from $url: ${response.status}")
                        null
                    } else {
                        parseExitIpTrace(response.bodyAsText())
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.warn("ExitIp", "Failed to resolve exit IP from $url", e)
                    null
                }
            }
        } finally {
            client.close()
        }
    }

    private companion object {
        // 域名入口走订阅规则分流；IPv4 字面地址作为备用，尽量拿到较短的 IPv4 出口地址。
        val TRACE_URLS = listOf(
            "https://www.cloudflare.com/cdn-cgi/trace",
            "https://1.1.1.1/cdn-cgi/trace",
        )
        const val LOOKUP_TIMEOUT_MILLIS = 6_000L
    }
}

internal fun parseExitIpTrace(body: String): ExitIpInfo? {
    val values = body.lineSequence()
        .mapNotNull { line ->
            val separator = line.indexOf('=')
            if (separator <= 0) null else line.substring(0, separator) to line.substring(separator + 1)
        }
        .toMap()
    val ip = values["ip"]?.trim()
        ?.takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) }
        ?: return null
    val countryCode = values["loc"]?.trim()?.uppercase()
        ?.takeIf { it.length == 2 && it.all { char -> char in 'A'..'Z' } && it != "XX" && it != "ZZ" }
        .orEmpty()
    return ExitIpInfo(ip = ip, countryCode = countryCode)
}
