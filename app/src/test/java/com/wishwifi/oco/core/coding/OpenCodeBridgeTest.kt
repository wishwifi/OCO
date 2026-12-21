package com.wishwifi.oco.core.coding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenCodeBridgeTest {

    @Test
    fun normalizeBaseUrlAddsSchemeAndStripsTrailingSlash() {
        assertEquals("http://192.168.0.10:4096", OpenCodeCore.normalizeBaseUrl("192.168.0.10:4096/"))
        assertEquals("https://pc.tailnet.ts.net", OpenCodeCore.normalizeBaseUrl("  https://pc.tailnet.ts.net/// "))
        assertEquals("", OpenCodeCore.normalizeBaseUrl("   "))
        assertTrue(OpenCodeConfig().configured.not())
        assertTrue(OpenCodeConfig(baseUrl = "localhost:4096").configured)
    }

    @Test
    fun authHeaderUsesBearerPrefixOnce() {
        assertEquals("Bearer secret-token", OpenCodeCore.authHeader("secret-token"))
        assertEquals("Bearer secret-token", OpenCodeCore.authHeader("Bearer secret-token"))
        assertEquals("Bearer secret-token", OpenCodeCore.authHeader("  bearer  secret-token "))
        assertNull(OpenCodeCore.authHeader("   "))
    }

    @Test
    fun endpointUrlsAreBuiltFromTheNormalizedBase() {
        val base = "http://192.168.0.10:4096/"
        assertEquals("http://192.168.0.10:4096/session", OpenCodeCore.sessionsUrl(base))
        assertEquals("http://192.168.0.10:4096/session/abc-123/message", OpenCodeCore.messageUrl(base, "abc-123"))
        assertEquals("http://192.168.0.10:4096/session/abc-123/revert", OpenCodeCore.revertUrl(base, "abc-123"))
        assertEquals("http://192.168.0.10:4096/session/abc-123/abort", OpenCodeCore.abortUrl(base, "abc-123"))
    }

    @Test
    fun sendMessageBodySelectsTheOpencodeAgent() {
        val plan = OpenCodeCore.sendMessageBody("Explain the login flow", CodingMode.PLAN)
        assertTrue(plan.contains("\"agent\":\"plan\""))
        assertTrue(plan.contains("\"type\":\"text\""))
        assertTrue(plan.contains("Explain the login flow"))

        val build = OpenCodeCore.sendMessageBody("Fix the bug", CodingMode.BUILD)
        assertTrue(build.contains("\"agent\":\"build\""))
        assertFalse(build.contains("\"agent\":\"plan\""))
    }

    @Test
    fun createSessionBodyAlwaysHasATitle() {
        assertEquals("{\"title\":\"OCO session\"}", OpenCodeCore.createSessionBody("  "))
        assertEquals("{\"title\":\"My task\"}", OpenCodeCore.createSessionBody("My task"))
    }

    @Test
    fun parseSessionsAcceptsArrayWrapperAndGarbage() {
        val arr = OpenCodeCore.parseSessions("""[{"id":"s1","title":"One"},{"id":"s2","title":"Two"}]""")
        assertEquals(2, arr.size)
        assertEquals("s1", arr[0].id)
        assertEquals("Two", arr[1].title)

        val wrapped = OpenCodeCore.parseSessions("""{"sessions":[{"id":"abc"}]}""")
        assertEquals(1, wrapped.size)
        assertEquals("", wrapped[0].title)

        val dataWrapped = OpenCodeCore.parseSessions("""{"data":[{"id":"x"},{"title":"no id"}]}""")
        assertEquals(1, dataWrapped.size)

        assertTrue(OpenCodeCore.parseSessions("not json").isEmpty())
        assertTrue(OpenCodeCore.parseSessions("{}").isEmpty())
    }

    @Test
    fun parseReplyTextJoinsPartsAndFallsBackToRawText() {
        val parts = """{"id":"m1","parts":[{"type":"text","text":"Hello"},{"type":"text","text":"world"},{"type":"step-start"}]}"""
        assertEquals("Hello\nworld", OpenCodeCore.parseReplyText(parts))

        val content = """{"content":"Done!"}"""
        assertEquals("Done!", OpenCodeCore.parseReplyText(content))

        assertEquals("plain reply", OpenCodeCore.parseReplyText("plain reply"))
        assertEquals("{}", OpenCodeCore.parseReplyText("{}"))
    }

    @Test
    fun parseErrorExtractsMessageFromCommonShapes() {
        assertEquals("Unauthorized", OpenCodeCore.parseError("""{"error":"Unauthorized"}"""))
        assertEquals("Not found", OpenCodeCore.parseError("""{"message":"Not found"}"""))
        assertEquals("bad request", OpenCodeCore.parseError("""{"error":{"message":"bad request"}}"""))
        assertEquals("oops", OpenCodeCore.parseError("oops"))
        assertEquals("(empty body)", OpenCodeCore.parseError("   "))
    }
}
