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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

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
            LOOKUP_URLS.firstNotNullOfOrNull { url ->
                try {
                    val response = client.get(url)
                    if (response.status != HttpStatusCode.OK) {
                        AppLogger.warn("ExitIp", "Unexpected lookup response from $url: ${response.status}")
                        null
                    } else {
                        parseExitIpResponse(response.bodyAsText())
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
        // 不使用 cloudflare.com 等常见分流域名：订阅规则可能把它们固定到独立策略组，
        // 切主节点后仍返回旧出口。这里选少见分流、返回 IP + 国家代码的轻量接口。
        val LOOKUP_URLS = listOf(
            "https://ipwho.is/",
            "https://api.country.is/",
            "https://ipinfo.io/json",
        )
        const val LOOKUP_TIMEOUT_MILLIS = 6_000L
    }
}

internal fun parseExitIpResponse(body: String): ExitIpInfo? {
    val json = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
    val ip = json.stringValue("ip")
        ?.trim()
        ?.takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) }
        ?: return null
    val countryCode = COUNTRY_KEYS.firstNotNullOfOrNull { key ->
        json.stringValue(key)
            ?.trim()
            ?.uppercase()
            ?.takeIf { it.length == 2 && it.all { char -> char in 'A'..'Z' } && it != "XX" && it != "ZZ" }
    }.orEmpty()
    return ExitIpInfo(ip = ip, countryCode = countryCode)
}

private fun JsonObject.stringValue(key: String): String? =
    get(key)?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }

private val COUNTRY_KEYS = listOf("country_code", "cc", "country")
