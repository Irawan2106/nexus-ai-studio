package com.nexus.studio.network

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Url
import java.util.concurrent.TimeUnit

interface GitHubApi {
    @GET("user")
    suspend fun me(): JsonObject

    @GET("user/repos")
    suspend fun repos(@Query("per_page") perPage: Int = 50, @Query("sort") sort: String = "updated"): JsonArray

    @POST("user/repos")
    suspend fun createRepo(@Body body: JsonObject): JsonObject

    @PUT("repos/{owner}/{repo}/contents/{path}")
    suspend fun putFile(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("path") path: String,
        @Query("message") message: String,
        @Body body: JsonObject,
    ): JsonObject

    @POST("repos/{owner}/{repo}/actions/workflows/{workflow}/dispatches")
    suspend fun dispatchWorkflow(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("workflow") workflow: String,
        @Body body: JsonObject,
    ): Response<Void>

    @GET("repos/{owner}/{repo}/actions/runs")
    suspend fun runs(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Query("per_page") perPage: Int = 10,
    ): JsonObject

    @GET("repos/{owner}/{repo}/actions/runs/{runId}")
    suspend fun run(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("runId") runId: Long,
    ): JsonObject

    @GET("repos/{owner}/{repo}/actions/runs/{runId}/jobs")
    suspend fun jobs(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("runId") runId: Long,
    ): JsonObject

    @GET("repos/{owner}/{repo}/actions/jobs/{jobId}/logs")
    suspend fun jobLogs(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("jobId") jobId: Long,
    ): ResponseBody

    @GET("repos/{owner}/{repo}/actions/artifacts")
    suspend fun artifacts(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
    ): JsonObject

    @GET("repos/{owner}/{repo}/actions/artifacts/{artifactId}/{fmt}")
    suspend fun artifactZip(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("artifactId") artifactId: Long,
        @Path("fmt") fmt: String = "zip",
    ): ResponseBody

    @GET("repos/{owner}/{repo}/contents/{path}")
    suspend fun contents(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("path") path: String,
        @Query("ref") ref: String? = null,
    ): com.google.gson.JsonElement

    @GET("repos/{owner}/{repo}/git/ref/{ref}")
    suspend fun gitRef(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("ref") ref: String,
    ): JsonObject

    @GET("repos/{owner}/{repo}/commits")
    suspend fun commits(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Query("path") path: String? = null,
        @Query("per_page") perPage: Int = 5,
    ): JsonArray

    @GET("repos/{owner}/{repo}/commits/{sha}")
    suspend fun commitDetail(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("sha") sha: String,
    ): JsonObject

    @GET("repos/{owner}/{repo}/git/trees/{sha}")
    suspend fun tree(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("sha") sha: String,
        @Query("recursive") recursive: String = "1",
    ): JsonObject
}

/** One rendered line of a unified diff (Observer File Inspector). */
data class DiffLine(
    val kind: Char,      // ' ' context | '+' added | '-' removed | '@' hunk header
    val oldNo: Int,      // 0 = none
    val newNo: Int,
    val text: String,
    /** GITHUB_PATCH | LOCALLY_COMPUTED_DIFF — every diff declares its source. */
    val source: String = "GITHUB_PATCH",
)

class GitHubClient(private val tokenProvider: () -> String) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .addInterceptor(Interceptor { chain ->
            val token = tokenProvider()
            val req = if (token.isNotBlank())
                chain.request().newBuilder().header("Authorization", "Bearer $token").build()
            else chain.request()
            chain.proceed(req)
        })
        .build()

    val api: GitHubApi = Retrofit.Builder()
        .baseUrl("https://api.github.com/")
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(GitHubApi::class.java)

    /** POST helper for endpoints returning 204 (workflow dispatch). */
    suspend fun dispatch(owner: String, repo: String, ref: String = "main") {
        val body = JsonObject().apply { addProperty("ref", ref) }
        val resp = api.dispatchWorkflow(owner, repo, "build.yml", body)
        if (!resp.isSuccessful) throw Exception("dispatch failed: HTTP ${resp.code()}")
    }
}

interface AgentApi {
    @POST
    suspend fun chat(
        @Url url: String,
        @Header("Authorization") auth: String,
        @Body body: JsonObject,
    ): JsonObject

    @GET
    suspend fun models(
        @Url url: String,
        @Header("Authorization") auth: String,
    ): JsonObject
}

/** Free/cheap fallback models per provider host — used when the configured
 *  model is unavailable or its quota/credits run out. */
private fun freeModelsFor(baseUrl: String): List<String> {
    val u = baseUrl.lowercase()
    return when {
        u.contains("openrouter") -> listOf(
            "meta-llama/llama-3.3-70b-instruct:free",
            "deepseek/deepseek-chat-v3-0324:free",
            "google/gemini-2.0-flash-exp:free")
        // Groq retired llama-3.x for free/dev tier (Aug 2026) — gpt-oss is
        // the current production line; 20b first (faster/cheaper)
        u.contains("groq") -> listOf(
            "openai/gpt-oss-20b", "openai/gpt-oss-120b", "qwen/qwen3.8-27b")
        u.contains("generativelanguage") -> listOf(
            "gemini-2.5-flash-lite", "gemini-2.0-flash", "gemini-2.5-flash")
        u.contains("kilo.ai") -> listOf(
            "nvidia/nemotron-3-ultra-550b-a55b:free",
            "nvidia/nemotron-3.5-super-vl:free",
            "nvidia/nemotron-3.5-lightning:free",
            "baidu/ernie-5.5-flash-preview:free",
            "recursive/flint-v1.1:free")
        u.contains("x.ai") -> listOf("grok-3-mini", "grok-2-latest")
        u.contains("openai.com") -> listOf("gpt-4.1-mini", "gpt-4o-mini")
        u.contains("localhost") || u.contains("127.0.0.1") -> emptyList()
        else -> listOf("gpt-4o-mini")
    }
}

private fun isModelOrQuotaError(e: Exception): Boolean {
    val he = e as? retrofit2.HttpException
    // 402/429 = quota; 404 = model not found / endpoint moved — all worth
    // retrying with the provider's free-model fallback list
    if (he != null && (he.code() == 402 || he.code() == 429 || he.code() == 404)) return true
    val msg = (e.message ?: "") + " " + (he?.response()?.errorBody()?.string() ?: "")
    val l = msg.lowercase()
    return l.contains("quota") || l.contains("rate limit") || l.contains("insufficient") ||
        l.contains("credit") || l.contains("billing") ||
        (l.contains("model") &&
            (l.contains("not found") || l.contains("does not exist") || l.contains("unavailable")))
}

class AgentClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(900, TimeUnit.SECONDS)
        .build()

    val api: AgentApi = Retrofit.Builder()
        .baseUrl("https://api.openai.com/v1/")
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(AgentApi::class.java)

    /** Fetch the model list an OpenAI-compatible endpoint advertises (GET /models). */
    suspend fun listModels(baseUrl: String, apiKey: String): List<String> {
        var normalized = baseUrl.trim().trimEnd('/')
        if (!normalized.startsWith("http")) normalized = "https://$normalized"
        val auth = if (apiKey.isNotBlank()) "Bearer $apiKey" else ""
        val resp = api.models("$normalized/models", auth)
        val data = resp.getAsJsonArray("data") ?: return emptyList()
        return (0 until data.size()).mapNotNull {
            data.get(it).asJsonObject.get("id")?.asString
        }.distinct().sorted()
    }

    /**
     * Chat completion. `model == "auto"` picks the provider's free model;
     * otherwise the configured model is tried first and, on quota/model
     * errors, free fallbacks are attempted automatically.
     */
    suspend fun sendChat(baseUrl: String, apiKey: String, model: String, messages: List<Pair<String, String>>): String {
        val free = freeModelsFor(baseUrl)
        val candidates = when {
            model == AUTO_MODEL -> free.ifEmpty { listOf("gpt-4o-mini") }
            model.isBlank() -> free.ifEmpty { listOf("gpt-4o-mini") }
            else -> listOf(model) + free.filter { it != model }
        }.distinct()
        var lastErr: Exception? = null
        for (m in candidates) {
            try {
                return chatOnce(baseUrl, apiKey, m, messages)
            } catch (e: Exception) {
                lastErr = e
                if (!isModelOrQuotaError(e)) throw e
            }
        }
        throw lastErr ?: Exception("chat failed")
    }

    private suspend fun chatOnce(baseUrl: String, apiKey: String, model: String, messages: List<Pair<String, String>>): String {
        val msgs = com.google.gson.JsonArray()
        messages.forEach { (role, content) ->
            msgs.add(JsonObject().apply {
                addProperty("role", role)
                addProperty("content", content)
            })
        }
        val body = JsonObject().apply {
            addProperty("model", model)
            add("messages", msgs)
        }
        var normalized = baseUrl.trim().trimEnd('/')
        if (!normalized.startsWith("http")) normalized = "https://$normalized"
        val url = "$normalized/chat/completions"
        val auth = if (apiKey.isNotBlank()) "Bearer $apiKey" else ""
        val resp = api.chat(url, auth, body)
        return resp.getAsJsonArray("choices")
            .get(0).asJsonObject.getAsJsonObject("message")
            .get("content").asString
    }

    private val streamHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(900, TimeUnit.SECONDS)
        .build()

    /**
     * Streaming chat completion — same model fallback as [sendChat], but the
     * response body is consumed as SSE and [onChars] fires with the running
     * character count so callers can drive a live progress indicator.
     */
    suspend fun sendChatStream(
        baseUrl: String, apiKey: String, model: String,
        messages: List<Pair<String, String>>,
        onChars: (Int) -> Unit,
    ): String {
        val free = freeModelsFor(baseUrl)
        val candidates = when {
            model == AUTO_MODEL -> free.ifEmpty { listOf("gpt-4o-mini") }
            model.isBlank() -> free.ifEmpty { listOf("gpt-4o-mini") }
            else -> listOf(model) + free.filter { it != model }
        }.distinct()
        var lastErr: Exception? = null
        for (m in candidates) {
            try {
                return chatOnceStream(baseUrl, apiKey, m, messages, onChars)
            } catch (e: Exception) {
                lastErr = e
                if (!isModelOrQuotaError(e)) throw e
            }
        }
        throw lastErr ?: Exception("chat failed")
    }

    private suspend fun chatOnceStream(
        baseUrl: String, apiKey: String, model: String,
        messages: List<Pair<String, String>>,
        onChars: (Int) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val msgs = com.google.gson.JsonArray()
        messages.forEach { (role, content) ->
            msgs.add(JsonObject().apply {
                addProperty("role", role)
                addProperty("content", content)
            })
        }
        val body = JsonObject().apply {
            addProperty("model", model)
            addProperty("stream", true)
            add("messages", msgs)
        }
        var normalized = baseUrl.trim().trimEnd('/')
        if (!normalized.startsWith("http")) normalized = "https://$normalized"
        val req = Request.Builder()
            .url("$normalized/chat/completions")
            .header("Content-Type", "application/json")
            .apply { if (apiKey.isNotBlank()) header("Authorization", "Bearer $apiKey") }
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        streamHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                val code = resp.code
                resp.body?.close()
                throw retrofit2.HttpException(
                    retrofit2.Response.error<Any>(code, "".toResponseBody(null)))
            }
            val src = resp.body!!.source()
            val out = StringBuilder()
            while (true) {
                val line = src.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.removePrefix("data:").trim()
                if (data == "[DONE]") break
                try {
                    val choices = JsonParser.parseString(data).asJsonObject
                        .getAsJsonArray("choices") ?: continue
                    if (choices.size() == 0) continue
                    val delta = choices.get(0).asJsonObject
                        .getAsJsonObject("delta") ?: continue
                    val c = delta.get("content")
                        ?.takeIf { it.isJsonPrimitive }?.asString
                    if (!c.isNullOrEmpty()) {
                        out.append(c)
                        onChars(out.length)
                    }
                } catch (_: Exception) { /* keepalives / partial JSON */ }
            }
            out.toString()
        }
    }

    companion object { const val AUTO_MODEL = "auto" }
}
