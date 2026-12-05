package com.nexus.studio.network

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Result of one bridge execution — mirrors /v1/exec response. */
data class ExecResult(
    val execId: String,
    val status: String,       // completed|failed|timeout|cancelled
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val stdoutTruncated: Boolean,
    val stderrTruncated: Boolean,
    val durationMs: Long,
    val cwd: String,
)

class ExecBridge(
    private val urlProvider: () -> String,
    private val tokenProvider: () -> String,
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(310, TimeUnit.SECONDS)   // bridge max timeout is 300s
        .build()

    private fun base(): String =
        urlProvider().trim().trimEnd('/').removeSuffix("/v1")

    private fun authed(url: String, body: String): Request =
        Request.Builder().url(url)
            .header("Content-Type", "application/json")
            .header("X-Nexus-Token", tokenProvider())
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

    /** Run a command on the bridge. Throws on transport/HTTP errors. */
    suspend fun exec(command: String, cwd: String, timeoutSec: Int,
                     execId: String): ExecResult = withContext(Dispatchers.IO) {
        val body = JsonObject().apply {
            addProperty("command", command)
            if (cwd.isNotBlank()) addProperty("cwd", cwd)
            addProperty("timeoutSec", timeoutSec)
            addProperty("execId", execId)
        }
        http.newCall(authed("${base()}/v1/exec", body.toString())).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching {
                    JsonParser.parseString(text).asJsonObject
                        .getAsJsonObject("error")?.get("message")?.asString
                }.getOrNull() ?: "HTTP ${resp.code}"
                throw ExecException(resp.code, msg)
            }
            val o = JsonParser.parseString(text).asJsonObject
            ExecResult(
                execId = o.get("execId")?.asString ?: execId,
                status = o.get("status")?.asString ?: "failed",
                exitCode = o.get("exitCode")?.asInt ?: -1,
                stdout = o.get("stdout")?.asString ?: "",
                stderr = o.get("stderr")?.asString ?: "",
                stdoutTruncated = o.get("stdoutTruncated")?.asBoolean ?: false,
                stderrTruncated = o.get("stderrTruncated")?.asBoolean ?: false,
                durationMs = o.get("durationMs")?.asLong ?: 0,
                cwd = o.get("cwd")?.asString ?: cwd,
            )
        }
    }

    /** Ask the bridge to kill a running execution (best-effort). */
    suspend fun cancel(execId: String) = withContext(Dispatchers.IO) {
        runCatching {
            val body = JsonObject().apply { addProperty("execId", execId) }
            http.newCall(authed("${base()}/v1/exec/cancel", body.toString()))
                .execute().use { it.close() }
        }
    }

    class ExecException(val code: Int, message: String) : Exception(message)
}
