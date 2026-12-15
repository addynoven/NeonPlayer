package com.lostf1sh.pixelplayeross.data.canvas

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class CanvasResponse(val code: Int, val body: String?, private val headers: okhttp3.Headers) {
    val isSuccess: Boolean get() = code in 200..299
    fun header(name: String): String? = headers[name]
    fun headers(name: String): List<String> = headers.values(name)
}

/**
 * Small OkHttp wrapper standing in for the ktor client Metrolist's artwork code uses.
 * Bodies longer than [maxBytes] come back as null (the same contract as Metrolist's `readTextLimited`).
 */
internal class CanvasHttp(base: OkHttpClient, private val userAgent: String? = null, followRedirects: Boolean = true) {
    private val client = base.newBuilder()
        .followRedirects(followRedirects)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun get(
        url: String,
        query: List<Pair<String, String>> = emptyList(),
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = 256 * 1024,
    ): CanvasResponse {
        val httpUrl = url.toHttpUrl().newBuilder().apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        return execute(Request.Builder().url(httpUrl).headers(headers).get().build(), maxBytes)
    }

    suspend fun post(
        url: String,
        body: RequestBody,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = 256 * 1024,
    ): CanvasResponse = execute(Request.Builder().url(url).headers(headers).post(body).build(), maxBytes)

    private fun Request.Builder.headers(headers: Map<String, String>): Request.Builder {
        userAgent?.let { header("User-Agent", it) }
        headers.forEach { (k, v) -> header(k, v) }
        return this
    }

    private suspend fun execute(request: Request, maxBytes: Int): CanvasResponse =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        response.use {
                            val result = try {
                                val source = it.body?.source()
                                val text = if (source == null) {
                                    null
                                } else {
                                    source.request(maxBytes + 1L)
                                    if (source.buffer.size > maxBytes) null else source.buffer.readUtf8()
                                }
                                CanvasResponse(it.code, text, it.headers)
                            } catch (e: IOException) {
                                if (cont.isActive) cont.resumeWithException(e)
                                return
                            }
                            if (cont.isActive) cont.resume(result)
                        }
                    }
                },
            )
        }
}
