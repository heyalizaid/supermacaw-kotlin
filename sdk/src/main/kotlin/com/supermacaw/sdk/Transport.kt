package com.supermacaw.sdk

import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlin.random.Random
import org.json.JSONException
import org.json.JSONObject

private const val ENDPOINT = "https://api.supermacaw.com/api/mobile/v1/events"
internal class Response(val status: Int, val body: String = "", val retryAfter: String? = null)
internal fun interface Transport {
    fun post(key: String, body: String): Response
}

internal object HttpsTransport : Transport {
    override fun post(key: String, body: String): Response {
        val connection = URL(ENDPOINT).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json")
            val bytes = body.toByteArray()
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            if (status != 200) return Response(status, retryAfter = connection.getHeaderField("Retry-After"))
            val result = connection.inputStream.bufferedReader().use { reader ->
                val buffer = CharArray(8193)
                var length = 0
                while (length < buffer.size) {
                    val count = reader.read(buffer, length, buffer.size - length)
                    if (count < 0) break
                    length += count
                }
                if (length == buffer.size) throw SuperMacawException(ErrorCode.RESPONSE)
                String(buffer, 0, length)
            }
            return Response(status, result)
        } finally {
            connection.disconnect()
        }
    }
}

internal suspend fun deliver(
    transport: Transport,
    key: String,
    body: String,
    installId: String,
    requireConsent: () -> Unit,
): Receipt {
    for (attempt in 0..2) {
        currentCoroutineContext().ensureActive()
        requireConsent()
        val response = try {
            transport.post(key, body)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            throw SuperMacawException(ErrorCode.NETWORK)
        }
        currentCoroutineContext().ensureActive()
        if (response?.status == 200) return parseReceipt(response.body, installId)
        val status = response?.status
        val retryAfter = response?.retryAfter?.toLongOrNull()
        if (attempt == 2 || (status != null && status != 429 && status !in 500..599) ||
            (response?.retryAfter != null && (retryAfter == null || retryAfter !in 0..8))
        ) {
            throw SuperMacawException(if (status == null) ErrorCode.NETWORK else ErrorCode.REJECTED, status)
        }
        delay(maxOf((retryAfter ?: 0L) * 1000L, (300L shl attempt) + Random.nextLong(200L)))
    }
    throw SuperMacawException(ErrorCode.NETWORK)
}

private fun parseReceipt(body: String, installId: String): Receipt {
    val data = try { JSONObject(body) } catch (_: JSONException) { throw SuperMacawException(ErrorCode.RESPONSE) }
    fun invalid(): Nothing = throw SuperMacawException(ErrorCode.RESPONSE)
    fun flag(key: String) = data.opt(key) as? Boolean ?: invalid()
    if (data.opt("installId") != installId || !data.has("clickId")) invalid()
    val clickId = if (data.isNull("clickId")) null else (data.opt("clickId") as? String) ?: invalid()
    val attributed = flag("attributed")
    if ((clickId != null && !uuid.matches(clickId)) || attributed != (clickId != null)) invalid()
    return Receipt(installId, attributed, clickId, flag("firstOpen"), flag("verified"))
}
