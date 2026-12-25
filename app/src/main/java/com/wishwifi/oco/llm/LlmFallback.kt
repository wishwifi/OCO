package com.wishwifi.oco.llm

import kotlinx.coroutines.CancellationException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

/** HTTP error from a provider, with the status code so the failover policy can inspect it. */
class LlmHttpException(
    val provider: ProviderKind,
    val statusCode: Int,
    message: String,
) : Exception(message)

/**
 * Decides when OCO should silently try the next configured free API key:
 * - HTTP 429 (free-tier quota / rate limit)
 * - HTTP 408 or any 5xx (temporary server error)
 * - timeouts (OkHttp read/connect timeout)
 *
 * Auth errors (401/403), bad requests (400), empty keys and other failures stop the chain — the
 * user gets the friendly error message immediately.
 */
object LlmFailoverPolicy {
    fun shouldFallback(error: Throwable): Boolean = when (error) {
        is LlmHttpException -> error.statusCode == 429 || error.statusCode == 408 || error.statusCode in 500..599
        is SocketTimeoutException -> true
        is InterruptedIOException -> true
        else -> false
    }

    fun isRateLimited(error: Throwable): Boolean = error is LlmHttpException && error.statusCode == 429
}

data class LlmCandidate(
    val settings: ProviderSettings,
    val provider: LlmProvider,
    /** Human label shown in the UI, e.g. "Groq · llama-3.3-70b-versatile". */
    val label: String,
)

/**
 * Wraps an ordered list of providers (primary first, then backup keys the user entered) and moves
 * to the next one automatically when the current one fails with a retryable error.
 */
class FallbackLlmProvider(
    override val kind: ProviderKind,
    private val candidates: List<LlmCandidate>,
) : LlmProvider {

    val labels: List<String> get() = candidates.map { it.label }

    override suspend fun complete(systemPrompt: String, userMessage: String): Result<LlmResponse> {
        if (candidates.isEmpty()) {
            return Result.failure(IllegalStateException("No AI provider configured."))
        }
        val failed = ArrayList<String>()
        var lastError: Throwable? = null
        for ((index, candidate) in candidates.withIndex()) {
            val result = candidate.provider.complete(systemPrompt, userMessage)
            val error = result.exceptionOrNull()
            if (error == null) {
                val response = result.getOrThrow()
                return Result.success(
                    response.copy(
                        servedBy = response.servedBy ?: candidate.label,
                        failedOverFrom = failed.toList(),
                    ),
                )
            }
            if (error is CancellationException) throw error
            lastError = error
            val isLast = index == candidates.lastIndex
            if (isLast || !LlmFailoverPolicy.shouldFallback(error)) {
                return Result.failure(error)
            }
            failed.add(candidate.label)
        }
        return Result.failure(lastError ?: IllegalStateException("No AI provider configured."))
    }
}

/** Pure ordering / de-duplication of the primary provider plus backup keys. */
object LlmFallbackPlan {
    /** Backup providers are tried in this fixed order (free tiers): Groq → OpenRouter. */
    val BACKUP_ORDER: List<ProviderKind> = listOf(ProviderKind.GROQ, ProviderKind.OPENROUTER)

    /**
     * Primary provider first (when it has a key, or is the local model), then any backup key the user
     * saved, in [BACKUP_ORDER]. Duplicate kinds and empty keys are skipped.
     */
    fun ordered(primary: ProviderSettings, backups: List<ProviderSettings>): List<ProviderSettings> {
        val out = LinkedHashMap<ProviderKind, ProviderSettings>()
        if (primary.kind == ProviderKind.LOCAL || primary.apiKey.isNotBlank()) {
            out[primary.kind] = primary
        }
        for (kind in BACKUP_ORDER) {
            val backup = backups.firstOrNull { it.kind == kind && it.apiKey.isNotBlank() } ?: continue
            if (!out.containsKey(kind)) out[kind] = backup
        }
        for (backup in backups) {
            if (backup.apiKey.isNotBlank() && !out.containsKey(backup.kind)) out[backup.kind] = backup
        }
        return out.values.toList()
    }

    fun label(settings: ProviderSettings): String {
        val name = when (settings.kind) {
            ProviderKind.GEMINI -> "Gemini"
            ProviderKind.GROQ -> "Groq"
            ProviderKind.OPENROUTER -> "OpenRouter"
            ProviderKind.OPENAI_COMPATIBLE -> "OpenAI-compatible"
            ProviderKind.LOCAL -> "On-device"
        }
        return "$name · ${settings.effectiveModel}"
    }
}
