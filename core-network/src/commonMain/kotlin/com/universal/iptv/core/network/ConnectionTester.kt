package com.universal.iptv.core.network

import kotlin.time.TimeSource

data class ConnectionTestResult(
    val ok: Boolean,
    val httpStatus: Int? = null,
    val latencyMs: Long? = null,
    val message: String
)

/** Safe, user-facing connectivity diagnostics — never echoes credentials. */
class ConnectionTester(private val http: HttpEngine) {

    suspend fun test(url: String, headers: Map<String, String> = emptyMap()): ConnectionTestResult {
        val mark = TimeSource.Monotonic.markNow()
        return try {
            http.getText(url, headers)
            ConnectionTestResult(ok = true, httpStatus = 200, latencyMs = mark.elapsedNow().inWholeMilliseconds, message = "Connection OK")
        } catch (e: NetError) {
            val status = (e as? NetError.Http)?.status
            ConnectionTestResult(
                ok = false,
                httpStatus = status,
                latencyMs = mark.elapsedNow().inWholeMilliseconds,
                message = e.message ?: "Connection failed"
            )
        } catch (t: Throwable) {
            ConnectionTestResult(ok = false, latencyMs = mark.elapsedNow().inWholeMilliseconds, message = t.message ?: "Connection failed")
        }
    }
}
