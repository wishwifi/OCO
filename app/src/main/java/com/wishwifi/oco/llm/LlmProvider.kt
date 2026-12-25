package com.wishwifi.oco.llm

/**
 * Multi-LLM adapter — the provider interface is adapted from tokenarc/open-jarvis's `LLMProvider`
 * (see NOTICE.md), extended with token usage and local-model extension points.
 *
 * OCO is free to run: there is no paid OCO server. The user brings their own free API key
 * (Gemini, Groq, OpenRouter, any OpenAI-compatible endpoint) or plugs in an on-device model.
 */
enum class ProviderKind(
    val id: String,
    val displayName: String,
    val defaultModel: String,
    val defaultBaseUrl: String,
) {
    GEMINI("gemini", "Google Gemini (free API key)", "gemini-2.0-flash", "https://generativelanguage.googleapis.com/v1beta"),
    GROQ("groq", "Groq (free tier)", "llama-3.3-70b-versatile", "https://api.groq.com/openai/v1"),
    OPENROUTER("openrouter", "OpenRouter (free models)", "meta-llama/llama-3.3-70b-instruct:free", "https://openrouter.ai/api/v1"),
    OPENAI_COMPATIBLE("openai", "OpenAI-compatible server", "gpt-4o-mini", "https://api.openai.com/v1"),
    LOCAL("local", "On-device model (LiteRT-LM / Gemma, experimental)", "local", "local://");

    companion object {
        fun fromId(id: String?): ProviderKind = entries.firstOrNull { it.id == id } ?: GEMINI
    }
}

data class LlmResponse(
    val text: String,
    val inputTokens: Int,
    val outputTokens: Int,
    /** Which provider/model actually answered (e.g. "Groq · llama-3.3-70b-versatile"), when known. */
    val servedBy: String? = null,
    /** Providers that failed with a retryable error (429 / 5xx / timeout) before this answer. */
    val failedOverFrom: List<String> = emptyList(),
) {
    val totalTokens: Int get() = inputTokens + outputTokens
}

interface LlmProvider {
    val kind: ProviderKind

    /** Sends one system prompt + user message and returns the model's text and token usage. */
    suspend fun complete(systemPrompt: String, userMessage: String): Result<LlmResponse>
}

data class ProviderSettings(
    val kind: ProviderKind = ProviderKind.GEMINI,
    val apiKey: String = "",
    val model: String = "",
    val baseUrl: String = "",
) {
    val effectiveModel: String get() = model.ifBlank { kind.defaultModel }
    val effectiveBaseUrl: String get() = baseUrl.ifBlank { kind.defaultBaseUrl }
}
