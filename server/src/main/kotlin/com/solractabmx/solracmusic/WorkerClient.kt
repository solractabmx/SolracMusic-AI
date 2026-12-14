package com.solractabmx.solracmusic

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.Parameters
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import java.io.Closeable

class WorkerClient(
    private val baseUrl: String,
    private val apiKey: String
) : Closeable {
    private val client = HttpClient(CIO) {
        install(HttpTimeout) {
            requestTimeoutMillis = 3_700_000
            connectTimeoutMillis = 15_000
            socketTimeoutMillis = 3_700_000
        }
    }

    val configured: Boolean get() = baseUrl.isNotBlank()

    suspend fun generateMusic(prompt: String, durationSeconds: Int): ByteArray {
        require(configured) { "AI_WORKER_URL is not configured" }
        val response = client.post("$baseUrl/v1/music/generate") {
            header(HttpHeaders.Accept, "audio/wav")
            if (apiKey.isNotBlank()) header("X-Worker-Key", apiKey)
            setBody(FormDataContent(Parameters.build {
                append("prompt", prompt)
                append("duration_seconds", durationSeconds.toString())
            }))
        }
        if (!response.status.isSuccess()) {
            val detail = runCatching { response.bodyAsBytes().decodeToString() }.getOrDefault("Worker error")
            throw IllegalStateException("AI worker returned ${response.status.value}: ${detail.take(500)}")
        }
        return response.bodyAsBytes()
    }

    override fun close() { client.close() }
}
