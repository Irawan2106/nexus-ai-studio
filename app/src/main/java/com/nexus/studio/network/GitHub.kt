package com.nexus.studio.network

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody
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
    ): com.google.gson.JsonElement

    @GET("repos/{owner}/{repo}/git/ref/{ref}")
    suspend fun gitRef(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("ref") ref: String,
    ): JsonObject

    @GET("repos/{owner}/{repo}/git/trees/{sha}")
    suspend fun tree(
        @Path("owner") owner: String,
        @Path("repo") repo: String,
        @Path("sha") sha: String,
        @Query("recursive") recursive: String = "1",
    ): JsonObject
}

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

    suspend fun sendChat(baseUrl: String, apiKey: String, model: String, messages: List<Pair<String, String>>): String {
        val msgs = com.google.gson.JsonArray()
        messages.forEach { (role, content) ->
            msgs.add(JsonObject().apply {
                addProperty("role", role)
                addProperty("content", content)
            })
        }
        val body = JsonObject().apply {
            addProperty("model", model.ifBlank { "gpt-4o-mini" })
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
}
