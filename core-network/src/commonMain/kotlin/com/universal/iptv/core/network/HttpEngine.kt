package com.universal.iptv.core.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpMethod
import io.ktor.http.isSuccess
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray

expect fun createPlatformHttpClient(config: HttpClientConfig<*>.() -> Unit): HttpClient

sealed class NetError(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidUrl(val url: String) : NetError("Invalid URL: $url")
    class Http(val status: Int, val url: String, val snippet: String? = null) :
        NetError("HTTP $status${if (status == 401 || status == 403) " (not authorized)" else ""} — $url")

    class Timeout(val url: String) : NetError("Connection timed out — $url")
    class DnsFailure(val url: String) : NetError("Cannot resolve host — $url")
    class Connection(val url: String, cause: Throwable?) :
        NetError("Network error: ${cause?.message ?: "connection failed"} — $url", cause)
}

/** Shared HTTP surface with consistent timeouts and human-readable error mapping. */
class HttpEngine(
    private val client: HttpClient = HttpEngineDefaults.client(),
    private val maxTextBytes: Int = 32 * 1024 * 1024
) {

    suspend fun getText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = maxTextBytes
    ): String = requestText(url, HttpMethod.Get, headers, null, maxBytes)

    suspend fun postText(url: String, body: String, headers: Map<String, String> = emptyMap()): String =
        requestText(url, HttpMethod.Post, headers, body)

    suspend fun requestText(
        url: String,
        method: HttpMethod,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        maxBytes: Int = maxTextBytes
    ): String = execute(url) {
        val response: HttpResponse = client.request(url) {
            this.method = method
            headers.forEach { (k, v) -> header(k, v) }
            if (body != null) setBody(body)
        }
        val text = response.bodyAsChannel().readRemaining(maxBytes.toLong()).readByteArray().decodeToString()
        if (!response.status.isSuccess()) {
            throw NetError.Http(response.status.value, url, text.take(200).ifBlank { null })
        }
        text
    }

    /** Returns true only when the request completed successfully; used by diagnostics. */
    suspend fun isReachable(url: String, headers: Map<String, String> = emptyMap()): Boolean =
        runCatching { getText(url, headers) }.isSuccess

    private suspend fun <T> execute(url: String, block: suspend () -> T): T {
        if (!isPlausibleUrl(url)) throw NetError.InvalidUrl(url)
        return try {
            block()
        } catch (e: NetError) {
            throw e
        } catch (t: Throwable) {
            throw classify(url, t)
        }
    }

    private fun isPlausibleUrl(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)

    private fun classify(url: String, t: Throwable): NetError {
        var current: Throwable? = t
        var depth = 0
        while (current != null && depth < 8) {
            val name = current::class.simpleName.orEmpty()
            val message = current.message.orEmpty()
            when {
                name.contains("Timeout") || message.contains("timed out", ignoreCase = true) ->
                    return NetError.Timeout(url)
                name.contains("UnknownHost") || name.contains("Unresolved") ||
                    message.contains("Unable to resolve host", ignoreCase = true) ||
                    message.contains("No address associated", ignoreCase = true) ->
                    return NetError.DnsFailure(url)
                name.contains("IllegalArgument") && message.contains("URL", ignoreCase = true) ->
                    return NetError.InvalidUrl(url)
            }
            current = current.cause
            depth++
        }
        return NetError.Connection(url, t)
    }
}

object HttpEngineDefaults {
    fun client(
        requestTimeoutMs: Long = 30_000,
        connectTimeoutMs: Long = 15_000
    ): HttpClient = createPlatformHttpClient {
        install(HttpTimeout) {
            requestTimeoutMillis = requestTimeoutMs
            connectTimeoutMillis = connectTimeoutMs
            socketTimeoutMillis = requestTimeoutMs
        }
        followRedirects = true
    }
}
