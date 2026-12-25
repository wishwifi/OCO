package com.wishwifi.oco.llm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Shared HTTP client (generous read timeout: some free tiers are slow on the first token). */
object LlmClient {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    internal fun jsonBody(body: String) = body.toRequestBody(JSON_MEDIA)
}

/** HTTP provider for Gemini, Groq, OpenRouter and any OpenAI-compatible server. */
class HttpLlmProvider(
    override val kind: ProviderKind,
    private val apiKey: String,
    private val model: String,
    private val baseUrl: String,
    private val client: OkHttpClient = LlmClient.client,
) : LlmProvider {

    override suspend fun complete(systemPrompt: String, userMessage: String): Result<LlmResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val key = apiKey.trim()
                if (key.isEmpty()) {
                    throw IllegalStateException("API key is empty — add it in Settings.")
                }
                val root = baseUrl.trim().trimEnd('/')
                val effectiveModel = model.ifBlank { kind.defaultModel }
                val url: String
                val body: String
                val builder: Request.Builder
                when (kind) {
                    ProviderKind.GEMINI -> {
                        url = "$root/models/$effectiveModel:generateContent"
                        body = LlmPayloads.geminiBody(systemPrompt, userMessage)
                        builder = Request.Builder().url(url)
                            .header("x-goog-api-key", key)
                    }
                    else -> {
                        url = "$root/chat/completions"
                        body = LlmPayloads.openAiBody(effectiveModel, systemPrompt, userMessage)
                        builder = Request.Builder().url(url)
                            .header("Authorization", "Bearer $key")
                        if (kind == ProviderKind.OPENROUTER) {
                            builder.header("HTTP-Referer", "https://wishwifi.com")
                            builder.header("X-Title", "OCO")
                        }
                    }
                }
                val request = builder
                    .header("Content-Type", "application/json")
                    .post(LlmClient.jsonBody(body))
                    .build()

                client.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw LlmHttpException(
                            provider = kind,
                            statusCode = response.code,
                            message = "${kind.displayName} HTTP ${response.code}: ${LlmPayloads.extractErrorMessage(text)}",
                        )
                    }
                    val fallback = "$systemPrompt\n$userMessage"
                    if (kind == ProviderKind.GEMINI) {
                        LlmPayloads.parseGeminiResponse(text, fallback)
                    } else {
                        LlmPayloads.parseOpenAiResponse(text, fallback)
                    }
                }
            }
        }
}

/**
 * Extension point for on-device models (LiteRT-LM / Gemma `.litertlm` files, or MediaPipe `.task` models).
 * Implement this interface and pass an instance to [LocalModelProvider] to run OCO fully offline.
 */
interface LocalInference {
    val modelName: String
    suspend fun generate(systemPrompt: String, userMessage: String): LlmResponse
}

/**
 * Placeholder local provider. Until a [LocalInference] implementation is attached, calls fail with a
 * clear message telling the user to add a free cloud API key instead. No network call is made.
 */
class LocalModelProvider(private val inference: LocalInference? = null) : LlmProvider {
    override val kind: ProviderKind = ProviderKind.LOCAL

    override suspend fun complete(systemPrompt: String, userMessage: String): Result<LlmResponse> {
        val engine = inference ?: return Result.failure(
            IllegalStateException("The on-device model isn't connected yet. Add a free API key (Gemini, Groq, OpenRouter) in Settings for now."),
        )
        return withContext(Dispatchers.Default) {
            runCatching { engine.generate(systemPrompt, userMessage) }
        }
    }
}

object LlmProviderFactory {
    /** Returns null when the selected cloud provider has no API key yet (the UI tells the user to add one). */
    fun create(settings: ProviderSettings, client: OkHttpClient = LlmClient.client): LlmProvider? {
        if (settings.kind == ProviderKind.LOCAL) return LocalModelProvider()
        val key = settings.apiKey.trim()
        if (key.isEmpty()) return null
        return HttpLlmProvider(
            kind = settings.kind,
            apiKey = key,
            model = settings.effectiveModel,
            baseUrl = settings.effectiveBaseUrl,
            client = client,
        )
    }

    /**
     * Builds the automatic-failover chain: primary provider first, then any backup API keys the
     * user saved (Groq → OpenRouter). Returns null when no provider has a key at all.
     */
    fun createChain(
        primary: ProviderSettings,
        backups: List<ProviderSettings>,
        client: OkHttpClient = LlmClient.client,
    ): LlmProvider? {
        val candidates = LlmFallbackPlan.ordered(primary, backups).mapNotNull { settings ->
            val provider = create(settings, client) ?: return@mapNotNull null
            LlmCandidate(settings = settings, provider = provider, label = LlmFallbackPlan.label(settings))
        }
        if (candidates.isEmpty()) return null
        return FallbackLlmProvider(candidates.first().settings.kind, candidates)
    }
}
