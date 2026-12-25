package com.wishwifi.oco.core

import com.wishwifi.oco.llm.FallbackLlmProvider
import com.wishwifi.oco.llm.LlmCandidate
import com.wishwifi.oco.llm.LlmFailoverPolicy
import com.wishwifi.oco.llm.LlmFallbackPlan
import com.wishwifi.oco.llm.LlmHttpException
import com.wishwifi.oco.llm.LlmProvider
import com.wishwifi.oco.llm.LlmProviderFactory
import com.wishwifi.oco.llm.LlmResponse
import com.wishwifi.oco.llm.ProviderKind
import com.wishwifi.oco.llm.ProviderSettings
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

class LlmFallbackTest {

    private class FakeProvider(
        override val kind: ProviderKind,
        private val answer: () -> Result<LlmResponse>,
    ) : LlmProvider {
        var calls = 0
        override suspend fun complete(systemPrompt: String, userMessage: String): Result<LlmResponse> {
            calls++
            return answer()
        }
    }

    private fun candidate(
        kind: ProviderKind,
        model: String,
        answer: () -> Result<LlmResponse>,
    ): Pair<LlmCandidate, FakeProvider> {
        val settings = ProviderSettings(kind = kind, apiKey = "key", model = model)
        val fake = FakeProvider(kind, answer)
        return LlmCandidate(settings, fake, LlmFallbackPlan.label(settings)) to fake
    }

    private fun ok(text: String = "{\"say\":\"ok\",\"actions\":[]}") =
        Result.success(LlmResponse(text, inputTokens = 10, outputTokens = 5))

    @Test
    fun rateLimitedProviderFallsBackToNextKey() = runTest {
        val (a, fakeA) = candidate(ProviderKind.GEMINI, "gemini-2.0-flash") {
            Result.failure(LlmHttpException(ProviderKind.GEMINI, 429, "Gemini HTTP 429: quota exceeded"))
        }
        val (b, fakeB) = candidate(ProviderKind.GROQ, "llama-3.3-70b-versatile") { ok() }

        val chain = FallbackLlmProvider(ProviderKind.GEMINI, listOf(a, b))
        val response = chain.complete("sys", "user").getOrThrow()

        assertEquals("{\"say\":\"ok\",\"actions\":[]}", response.text)
        assertEquals("Groq · llama-3.3-70b-versatile", response.servedBy)
        assertEquals(listOf("Gemini · gemini-2.0-flash"), response.failedOverFrom)
        assertEquals(1, fakeA.calls)
        assertEquals(1, fakeB.calls)
    }

    @Test
    fun serverErrorAndTimeoutAlsoFallBackInOrder() = runTest {
        val (a, _) = candidate(ProviderKind.GEMINI, "gemini-2.0-flash") {
            Result.failure(LlmHttpException(ProviderKind.GEMINI, 503, "Gemini HTTP 503: unavailable"))
        }
        val (b, _) = candidate(ProviderKind.GROQ, "llama-3.3-70b-versatile") {
            Result.failure(SocketTimeoutException("read timed out"))
        }
        val (c, fakeC) = candidate(ProviderKind.OPENROUTER, "meta-llama/llama-3.3-70b-instruct:free") { ok("third") }

        val chain = FallbackLlmProvider(ProviderKind.GEMINI, listOf(a, b, c))
        val response = chain.complete("sys", "user").getOrThrow()

        assertEquals("third", response.text)
        assertEquals("OpenRouter · meta-llama/llama-3.3-70b-instruct:free", response.servedBy)
        assertEquals(
            listOf("Gemini · gemini-2.0-flash", "Groq · llama-3.3-70b-versatile"),
            response.failedOverFrom,
        )
        assertEquals(1, fakeC.calls)
    }

    @Test
    fun nonRetryableAuthErrorStopsTheChain() = runTest {
        val (a, fakeA) = candidate(ProviderKind.GEMINI, "gemini-2.0-flash") {
            Result.failure(LlmHttpException(ProviderKind.GEMINI, 401, "Gemini HTTP 401: invalid key"))
        }
        val (b, fakeB) = candidate(ProviderKind.GROQ, "llama-3.3-70b-versatile") { ok() }

        val chain = FallbackLlmProvider(ProviderKind.GEMINI, listOf(a, b))
        val result = chain.complete("sys", "user")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is LlmHttpException)
        assertEquals(1, fakeA.calls)
        assertEquals(0, fakeB.calls)
    }

    @Test
    fun singleKeyRateLimitReturnsFriendlyRateLimitError() = runTest {
        val (a, _) = candidate(ProviderKind.GEMINI, "gemini-2.0-flash") {
            Result.failure(LlmHttpException(ProviderKind.GEMINI, 429, "Gemini HTTP 429: quota exceeded"))
        }
        val chain = FallbackLlmProvider(ProviderKind.GEMINI, listOf(a))
        val result = chain.complete("sys", "user")
        assertTrue(result.isFailure)
        assertTrue(LlmFailoverPolicy.isRateLimited(result.exceptionOrNull()!!))
        assertTrue(result.exceptionOrNull()!!.message!!.contains("429"))
    }

    @Test
    fun failoverPolicyClassifiesErrors() {
        assertTrue(LlmFailoverPolicy.shouldFallback(LlmHttpException(ProviderKind.GEMINI, 429, "x")))
        assertTrue(LlmFailoverPolicy.shouldFallback(LlmHttpException(ProviderKind.GEMINI, 500, "x")))
        assertTrue(LlmFailoverPolicy.shouldFallback(LlmHttpException(ProviderKind.GEMINI, 503, "x")))
        assertTrue(LlmFailoverPolicy.shouldFallback(LlmHttpException(ProviderKind.GEMINI, 408, "x")))
        assertTrue(LlmFailoverPolicy.shouldFallback(SocketTimeoutException("timeout")))
        assertFalse(LlmFailoverPolicy.shouldFallback(LlmHttpException(ProviderKind.GEMINI, 401, "x")))
        assertFalse(LlmFailoverPolicy.shouldFallback(LlmHttpException(ProviderKind.GEMINI, 400, "x")))
        assertFalse(LlmFailoverPolicy.shouldFallback(IllegalStateException("bad")))
        assertTrue(LlmFailoverPolicy.isRateLimited(LlmHttpException(ProviderKind.GEMINI, 429, "x")))
        assertFalse(LlmFailoverPolicy.isRateLimited(LlmHttpException(ProviderKind.GEMINI, 500, "x")))
    }

    @Test
    fun planOrdersPrimaryThenBackupsAndSkipsEmptyKeys() {
        val gemini = ProviderSettings(ProviderKind.GEMINI, apiKey = "g-key")
        val groq = ProviderSettings(ProviderKind.GROQ, apiKey = "gr-key")
        val openRouterEmpty = ProviderSettings(ProviderKind.OPENROUTER, apiKey = "")

        val ordered = LlmFallbackPlan.ordered(gemini, listOf(groq, openRouterEmpty))
        assertEquals(listOf(ProviderKind.GEMINI, ProviderKind.GROQ), ordered.map { it.kind })

        // Backup order is fixed: Groq → OpenRouter, even if the list is given in another order.
        val openRouter = ProviderSettings(ProviderKind.OPENROUTER, apiKey = "or-key")
        val geminiNoKey = ProviderSettings(ProviderKind.GEMINI, apiKey = "")
        val backupOnly = LlmFallbackPlan.ordered(geminiNoKey, listOf(openRouter, groq))
        assertEquals(listOf(ProviderKind.GROQ, ProviderKind.OPENROUTER), backupOnly.map { it.kind })

        // A primary key wins over a backup key of the same provider.
        val primaryGroq = ProviderSettings(ProviderKind.GROQ, apiKey = "primary")
        val deduped = LlmFallbackPlan.ordered(primaryGroq, listOf(ProviderSettings(ProviderKind.GROQ, apiKey = "backup"), openRouter))
        assertEquals(listOf(ProviderKind.GROQ, ProviderKind.OPENROUTER), deduped.map { it.kind })
        assertEquals("primary", deduped.first().apiKey)

        // Local model stays first.
        val local = LlmFallbackPlan.ordered(ProviderSettings(ProviderKind.LOCAL), listOf(groq))
        assertEquals(listOf(ProviderKind.LOCAL, ProviderKind.GROQ), local.map { it.kind })

        assertTrue(LlmFallbackPlan.ordered(ProviderSettings(ProviderKind.GEMINI, apiKey = ""), listOf(openRouterEmpty)).isEmpty())
    }

    @Test
    fun labelsAndFactoryChain() {
        val label = LlmFallbackPlan.label(ProviderSettings(ProviderKind.GEMINI))
        assertEquals("Gemini · gemini-2.0-flash", label)
        assertEquals("Groq · llama-3.3-70b-versatile", LlmFallbackPlan.label(ProviderSettings(ProviderKind.GROQ)))

        assertNull(
            LlmProviderFactory.createChain(
                ProviderSettings(ProviderKind.GEMINI, apiKey = ""),
                listOf(ProviderSettings(ProviderKind.GROQ, apiKey = "")),
            ),
        )
        val onlyPrimary = LlmProviderFactory.createChain(
            ProviderSettings(ProviderKind.GEMINI, apiKey = "k"),
            listOf(ProviderSettings(ProviderKind.GROQ, apiKey = "")),
        ) as FallbackLlmProvider
        assertEquals(listOf("Gemini · gemini-2.0-flash"), onlyPrimary.labels)

        val withBackup = LlmProviderFactory.createChain(
            ProviderSettings(ProviderKind.GEMINI, apiKey = "k"),
            listOf(ProviderSettings(ProviderKind.GROQ, apiKey = "k2"), ProviderSettings(ProviderKind.OPENROUTER, apiKey = "k3")),
        ) as FallbackLlmProvider
        assertEquals(
            listOf("Gemini · gemini-2.0-flash", "Groq · llama-3.3-70b-versatile", "OpenRouter · meta-llama/llama-3.3-70b-instruct:free"),
            withBackup.labels,
        )
    }
}
