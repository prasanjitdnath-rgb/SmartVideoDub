package com.smartvideodub.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class HttpException(val code: Int, message: String) : IOException(message)

object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .build()

    val JSON = "application/json; charset=utf-8".toMediaType()

    suspend fun send(req: Request): ByteArray = withContext(Dispatchers.IO) {
        client.newCall(req).execute().use { r ->
            val b = r.body?.bytes() ?: ByteArray(0)
            if (!r.isSuccessful) throw HttpException(r.code, "HTTP ${r.code}: ${apiMessage(b)}")
            b
        }
    }

    /** Retries rate-limit (429) and server (5xx) errors with a growing delay. */
    suspend fun sendRetry(req: Request, tries: Int = 4): ByteArray {
        var attempt = 0
        while (true) {
            try {
                return send(req)
            } catch (e: HttpException) {
                attempt++
                if ((e.code != 429 && e.code < 500) || attempt >= tries) throw e
                delay(8_000L * attempt)
            }
        }
    }

    suspend fun sendJson(req: Request): JSONObject = JSONObject(String(sendRetry(req)))

    fun apiMessage(b: ByteArray): String {
        val s = String(b)
        return try {
            val e = JSONObject(s).opt("error")
            when (e) {
                is JSONObject -> e.optString("message", s)
                is String -> e
                else -> s.take(300)
            }
        } catch (_: Exception) {
            s.take(300)
        }
    }
}
