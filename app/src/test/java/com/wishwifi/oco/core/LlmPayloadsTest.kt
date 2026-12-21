package com.wishwifi.oco.core

import com.wishwifi.oco.llm.LlmPayloads
import com.wishwifi.oco.llm.ProviderKind
import com.wishwifi.oco.llm.ProviderSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmPayloadsTest {

    @Test
    fun openAiBodyCarriesModelAndBothMessages() {
        val body = LlmPayloads.openAiBody("llama-3.3-70b-versatile", "SYSTEM PROMPT", "USER REQUEST", maxTokens = 512)
        assertTrue(body.contains("\"model\":\"llama-3.3-70b-versatile\""))
        assertTrue(body.contains("\"role\":\"system\""))
        assertTrue(body.contains("SYSTEM PROMPT"))
        assertTrue(body.contains("\"role\":\"user\""))
        assertTrue(body.contains("USER REQUEST"))
        assertTrue(body.contains("\"max_tokens\":512"))
        assertTrue(body.contains("\"stream\":false"))
    }

    @Test
    fun parseOpenAiResponseReadsContentAndUsage() {
        val body = """
            {"id":"chatcmpl-1","choices":[{"index":0,"message":{"role":"assistant","content":" {\"say\":\"hi\",\"actions\":[]} "}}],
             "usage":{"prompt_tokens":120,"completion_tokens":30,"total_tokens":150}}
        """.trimIndent()
        val res = LlmPayloads.parseOpenAiResponse(body, "fallback")
        assertEquals("{\"say\":\"hi\",\"actions\":[]}", res.text)
        assertEquals(120, res.inputTokens)
        assertEquals(30, res.outputTokens)
        assertEquals(150, res.totalTokens)
    }

    @Test
    fun parseOpenAiResponseFallsBackToEstimatesWhenUsageIsMissing() {
        val body = """{"choices":[{"message":{"content":"12345678"}}]}"""
        val res = LlmPayloads.parseOpenAiResponse(body, "1234567890123456")
        assertEquals(4, res.inputTokens)
        assertEquals(2, res.outputTokens)
    }

    @Test
    fun providerErrorBodiesBecomeReadableExceptions() {
        val body = """{"error":{"message":"Invalid API key","type":"auth_error"}}"""
        val e = runCatching { LlmPayloads.parseOpenAiResponse(body) }.exceptionOrNull()
        assertTrue(e is IllegalStateException)
        assertTrue(e!!.message!!.contains("Invalid API key"))
        assertEquals("Invalid API key", LlmPayloads.extractErrorMessage(body))
        assertEquals("plain text error", LlmPayloads.extractErrorMessage("plain text error"))
        val g = runCatching {
            LlmPayloads.parseGeminiResponse("""{"error":{"message":"rate limited"}}""")
        }.exceptionOrNull()
        assertTrue(g is IllegalStateException)
        assertEquals("API error: rate limited", g!!.message)
    }

    @Test
    fun geminiBodyUsesSystemInstructionAndContents() {
        val body = LlmPayloads.geminiBody("SYS", "HELLO", maxTokens = 700)
        assertTrue(body.contains("\"system_instruction\""))
        assertTrue(body.contains("SYS"))
        assertTrue(body.contains("\"contents\""))
        assertTrue(body.contains("HELLO"))
        assertTrue(body.contains("\"maxOutputTokens\":700"))
    }

    @Test
    fun parseGeminiResponseReadsTextAndUsageMetadata() {
        val body = """
            {"candidates":[{"content":{"role":"model","parts":[{"text":"part1 "},{"text":"part2"}]}}],
             "usageMetadata":{"promptTokenCount":80,"candidatesTokenCount":20,"totalTokenCount":100}}
        """.trimIndent()
        val res = LlmPayloads.parseGeminiResponse(body, "fallback")
        assertEquals("part1 part2", res.text)
        assertEquals(80, res.inputTokens)
        assertEquals(20, res.outputTokens)
        assertEquals(100, res.totalTokens)
    }

    @Test
    fun estimateTokensIsReasonable() {
        assertEquals(0, LlmPayloads.estimateTokens(""))
        assertEquals(1, LlmPayloads.estimateTokens("abc"))
        assertEquals(25, LlmPayloads.estimateTokens("a".repeat(100)))
    }

    @Test
    fun providerSettingsFallBackToDefaults() {
        val s = ProviderSettings(ProviderKind.GEMINI)
        assertEquals("gemini-2.0-flash", s.effectiveModel)
        assertEquals("https://generativelanguage.googleapis.com/v1beta", s.effectiveBaseUrl)
        assertEquals(ProviderKind.GEMINI, ProviderKind.fromId("gemini"))
        assertEquals(ProviderKind.GEMINI, ProviderKind.fromId("unknown"))
        assertFalse(ProviderKind.GROQ.defaultBaseUrl.contains("google"))
    }
}
