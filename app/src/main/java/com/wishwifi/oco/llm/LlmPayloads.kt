package com.wishwifi.oco.llm

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/**
 * Request bodies and response parsers for the supported providers. Pure Kotlin so every payload
 * is unit-tested without network access.
 */
object LlmPayloads {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Rough token estimate when a provider omits usage numbers. ~4 characters per token. */
    fun estimateTokens(text: String): Int = (text.length / 4).coerceAtLeast(if (text.isEmpty()) 0 else 1)

    // ---------- OpenAI-compatible (OpenAI, Groq, OpenRouter) ----------

    fun openAiBody(model: String, systemPrompt: String, userMessage: String, maxTokens: Int = 1024): String =
        buildJsonObject {
            put("model", model)
            put("messages", buildJsonArray {
                add(buildJsonObject { put("role", "system"); put("content", systemPrompt) })
                add(buildJsonObject { put("role", "user"); put("content", userMessage) })
            })
            put("max_tokens", maxTokens)
            put("temperature", 0.1)
            put("stream", false)
        }.toString()

    fun parseOpenAiResponse(body: String, fallbackText: String = ""): LlmResponse {
        val root = json.parseToJsonElement(body) as? JsonObject
            ?: throw IllegalStateException("Unexpected response: not a JSON object")
        errorMessage(root)?.let { throw IllegalStateException("API error: $it") }
        val choices = root["choices"] as? JsonArray
            ?: throw IllegalStateException("Response has no choices")
        val message = (choices.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
        val content = (message?.get("content") as? JsonPrimitive)?.contentOrNull ?: ""
        val usage = root["usage"] as? JsonObject
        val promptTokens = (usage?.get("prompt_tokens") as? JsonPrimitive)?.intOrNull
            ?: estimateTokens(fallbackText)
        val completionTokens = (usage?.get("completion_tokens") as? JsonPrimitive)?.intOrNull
            ?: estimateTokens(content)
        return LlmResponse(content.trim(), promptTokens, completionTokens)
    }

    // ---------- Google Gemini ----------

    fun geminiBody(systemPrompt: String, userMessage: String, maxTokens: Int = 1024): String =
        buildJsonObject {
            put("system_instruction", buildJsonObject {
                put("parts", buildJsonArray { add(buildJsonObject { put("text", systemPrompt) }) })
            })
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray { add(buildJsonObject { put("text", userMessage) }) })
                })
            })
            put("generationConfig", buildJsonObject {
                put("temperature", 0.1)
                put("maxOutputTokens", maxTokens)
            })
        }.toString()

    fun parseGeminiResponse(body: String, fallbackText: String = ""): LlmResponse {
        val root = json.parseToJsonElement(body) as? JsonObject
            ?: throw IllegalStateException("Unexpected response: not a JSON object")
        errorMessage(root)?.let { throw IllegalStateException("API error: $it") }
        val candidates = root["candidates"] as? JsonArray
            ?: throw IllegalStateException("Response has no candidates")
        val content = (candidates.firstOrNull() as? JsonObject)?.get("content") as? JsonObject
        val parts = content?.get("parts") as? JsonArray ?: JsonArray(emptyList())
        val text = parts.mapNotNull { (it as? JsonObject)?.get("text")?.let { t -> (t as? JsonPrimitive)?.contentOrNull } }
            .joinToString("")
        val usage = root["usageMetadata"] as? JsonObject
        val promptTokens = (usage?.get("promptTokenCount") as? JsonPrimitive)?.intOrNull
            ?: estimateTokens(fallbackText)
        val outputTokens = (usage?.get("candidatesTokenCount") as? JsonPrimitive)?.intOrNull
            ?: estimateTokens(text)
        return LlmResponse(text.trim(), promptTokens, outputTokens)
    }

    /** Extracts `error.message` from a provider error body, or null when the body has no error. */
    fun errorMessage(root: JsonObject): String? {
        val err = root["error"] ?: return null
        return when (err) {
            is JsonObject -> (err["message"] as? JsonPrimitive)?.contentOrNull ?: err.toString()
            is JsonPrimitive -> err.contentOrNull
            else -> err.toString()
        }
    }

    /** Best-effort human-readable message from an HTTP error body (JSON or plain text). */
    fun extractErrorMessage(body: String): String {
        if (body.isBlank()) return "(empty body)"
        return try {
            val root = json.parseToJsonElement(body) as? JsonObject
            root?.let { errorMessage(it) } ?: body.take(300)
        } catch (_: Exception) {
            body.take(300)
        }
    }
}
