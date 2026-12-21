package com.wishwifi.oco.core.coding

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Lightweight client for a PC-side OpenCode server (https://github.com/anomalyco/opencode, MIT).
 *
 * OpenCode runs on the user's PC (`opencode serve`), exposes an HTTP session API, and has two
 * agents: **plan** (read-only analysis) and **build** (full access, edits files). OCO never runs
 * code edits on its own: a BUILD request is only sent after the user approves it in the
 * [com.wishwifi.oco.core.SafetyCore]-style gate (see `AgentViewModel.requestCodingChange`).
 *
 * OCO is an independent project and is not affiliated with or endorsed by the OpenCode team.
 * The HTTP routes follow OpenCode's server API (`/session`, `/session/{id}/message`,
 * `/session/{id}/revert`, `/session/{id}/abort`) — if your OpenCode version differs, point the
 * bridge at its URL in docs/PC_CODING_BRIDGE.md.
 */
enum class CodingMode(val agent: String) { PLAN("plan"), BUILD("build") }

data class OpenCodeConfig(
    val baseUrl: String = "",
    val token: String = "",
    val mode: CodingMode = CodingMode.PLAN,
) {
    val normalizedUrl: String get() = OpenCodeCore.normalizeBaseUrl(baseUrl)
    val configured: Boolean get() = normalizedUrl.isNotEmpty()
}

data class OpenCodeSession(val id: String, val title: String = "")

/**
 * Pure request/response helpers (unit-tested, no network).
 */
object OpenCodeCore {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Trims, strips trailing slashes and adds http:// when the user omitted the scheme. */
    fun normalizeBaseUrl(raw: String): String {
        var u = raw.trim()
        if (u.isEmpty()) return ""
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) u = "http://$u"
        return u.trimEnd('/')
    }

    fun authHeader(token: String): String? {
        val t = token.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
        return if (t.isEmpty()) null else "Bearer $t"
    }

    fun sessionsUrl(base: String): String = "${normalizeBaseUrl(base)}/session"
    fun sessionUrl(base: String, sessionId: String): String = "${normalizeBaseUrl(base)}/session/$sessionId"
    fun messageUrl(base: String, sessionId: String): String = "${sessionUrl(base, sessionId)}/message"
    fun revertUrl(base: String, sessionId: String): String = "${sessionUrl(base, sessionId)}/revert"
    fun abortUrl(base: String, sessionId: String): String = "${sessionUrl(base, sessionId)}/abort"

    fun createSessionBody(title: String): String = buildJsonObject {
        put("title", title.ifBlank { "OCO session" })
    }.toString()

    /** OpenCode picks its agent from `agent` ("plan" reads only, "build" may edit files). */
    fun sendMessageBody(prompt: String, mode: CodingMode): String = buildJsonObject {
        put("agent", mode.agent)
        put("parts", buildJsonArray {
            add(buildJsonObject {
                put("type", "text")
                put("text", prompt)
            })
        })
    }.toString()

    fun revertBody(): String = "{}"

    /** Accepts `[...]`, `{"sessions":[...]}` or `{"data":[...]}` from the sessions endpoint. */
    fun parseSessions(body: String): List<OpenCodeSession> {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull() ?: return emptyList()
        val array: JsonArray = when (root) {
            is JsonArray -> root
            is JsonObject -> (root["sessions"] as? JsonArray) ?: (root["data"] as? JsonArray) ?: JsonArray(emptyList())
            else -> JsonArray(emptyList())
        }
        return array.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = (o["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = (o["title"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            OpenCodeSession(id, title)
        }
    }

    /** Pulls the assistant text out of an OpenCode message reply (parts[].text), with lenient fallbacks. */
    fun parseReplyText(body: String): String {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull()
        if (root == null) return body.trim()
        val texts = ArrayList<String>()
        fun collect(o: JsonObject) {
            (o["parts"] as? JsonArray)?.forEach { p ->
                val part = p as? JsonObject ?: return@forEach
                val t = (part["text"] as? JsonPrimitive)?.contentOrNull
                if (!t.isNullOrBlank()) texts.add(t)
            }
            (o["content"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { texts.add(it) }
        }
        when (root) {
            is JsonObject -> {
                collect(root)
                (root["data"] as? JsonObject)?.let(::collect)
                if (texts.isEmpty()) {
                    (root["message"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { texts.add(it) }
                }
            }
            is JsonArray -> root.forEach { el -> (el as? JsonObject)?.let(::collect) }
            else -> Unit
        }
        val joined = texts.joinToString("\n").trim()
        return joined.ifEmpty { body.trim() }
    }

    /** Best-effort error text from an HTTP error body. */
    fun parseError(body: String): String {
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull()
        if (root is JsonObject) {
            (root["error"] as? JsonPrimitive)?.contentOrNull?.let { return it }
            (root["message"] as? JsonPrimitive)?.contentOrNull?.let { return it }
            (root["error"] as? JsonObject)?.let { e ->
                (e["message"] as? JsonPrimitive)?.contentOrNull?.let { return it }
            }
        }
        return body.take(200).ifBlank { "(empty body)" }
    }
}

/** Blocking-free OkHttp client (coroutines on IO dispatcher). */
class OpenCodeClient(
    private val config: OpenCodeConfig,
    private val http: OkHttpClient = sharedHttp,
) {
    private fun requestBuilder(url: String): Request.Builder {
        val b = Request.Builder().url(url)
        OpenCodeCore.authHeader(config.token)?.let { b.header("Authorization", it) }
        return b
    }

    private fun errorFor(code: Int, body: String): String = "HTTP $code: ${OpenCodeCore.parseError(body)}"

    suspend fun listSessions(): Result<List<OpenCodeSession>> = withContext(Dispatchers.IO) {
        runCatching {
            val base = config.normalizedUrl
            if (base.isEmpty()) throw IllegalStateException("Server URL is empty")
            val request = requestBuilder(OpenCodeCore.sessionsUrl(base)).get().build()
            http.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException(errorFor(resp.code, body))
                OpenCodeCore.parseSessions(body)
            }
        }
    }

    suspend fun createSession(title: String): Result<OpenCodeSession> = withContext(Dispatchers.IO) {
        runCatching {
            val base = config.normalizedUrl
            if (base.isEmpty()) throw IllegalStateException("Server URL is empty")
            val request = requestBuilder(OpenCodeCore.sessionsUrl(base))
                .post(OpenCodeCore.createSessionBody(title).toRequestBody(JSON))
                .build()
            http.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException(errorFor(resp.code, body))
                val parsed = OpenCodeCore.parseSessions(body).firstOrNull()
                val id = parsed?.id ?: runCatching {
                    ((Json.parseToJsonElement(body) as JsonObject)["id"] as? JsonPrimitive)?.contentOrNull
                }.getOrNull()
                OpenCodeSession(id ?: "", parsed?.title ?: title)
            }
        }
    }

    /** Sends a prompt using the configured agent (plan = read-only, build = may edit code). */
    suspend fun sendMessage(sessionId: String, prompt: String, mode: CodingMode): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val base = config.normalizedUrl
                if (base.isEmpty()) throw IllegalStateException("Server URL is empty")
                val request = requestBuilder(OpenCodeCore.messageUrl(base, sessionId))
                    .post(OpenCodeCore.sendMessageBody(prompt, mode).toRequestBody(JSON))
                    .build()
                http.newCall(request).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) throw IllegalStateException(errorFor(resp.code, body))
                    OpenCodeCore.parseReplyText(body)
                }
            }
        }

    /** `/undo` — reverts the last change made by the session. */
    suspend fun undo(sessionId: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = config.normalizedUrl
            if (base.isEmpty()) throw IllegalStateException("Server URL is empty")
            val request = requestBuilder(OpenCodeCore.revertUrl(base, sessionId))
                .post(OpenCodeCore.revertBody().toRequestBody(JSON))
                .build()
            http.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException(errorFor(resp.code, body))
                OpenCodeCore.parseReplyText(body).ifBlank { "ok" }
            }
        }
    }

    suspend fun abort(sessionId: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = config.normalizedUrl
            if (base.isEmpty()) throw IllegalStateException("Server URL is empty")
            val request = requestBuilder(OpenCodeCore.abortUrl(base, sessionId))
                .post("{}".toRequestBody(JSON))
                .build()
            http.newCall(request).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) throw IllegalStateException(errorFor(resp.code, body))
                "aborted"
            }
        }
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

        /** Long timeouts: a build-mode agent may think and run tests for a few minutes. */
        val sharedHttp: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(300, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()
        }
    }
}
