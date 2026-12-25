package com.wishwifi.oco.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalGovHandoffTest {

    @Test
    fun allSixCitiesArePresentWithOfficialHttpsPages() {
        assertEquals(6, LocalGovHandoff.entries.size)
        val ids = LocalGovHandoff.entries.map { it.id }.toSet()
        assertEquals(setOf("gwangmyeong", "suwon", "yongin", "seongnam", "asan", "guri"), ids)
        for (entry in LocalGovHandoff.entries) {
            assertTrue(entry.homepageUrl.startsWith("https://"))
            assertTrue(entry.aiSearchUrl.startsWith("https://"))
            assertTrue("${entry.homepageUrl} must be an official go.kr site", entry.homepageUrl.contains(".go.kr"))
            assertTrue("${entry.aiSearchUrl} must be an official go.kr site", entry.aiSearchUrl.contains(".go.kr"))
            assertTrue(entry.aiServiceName.isNotBlank())
            assertTrue(entry.note.isNotBlank())
            // Hand-off only: no hidden API endpoints.
            assertFalse(entry.aiSearchUrl.contains("/api/", ignoreCase = true))
            assertFalse(entry.homepageUrl.contains("?", ignoreCase = true).and(entry.homepageUrl.contains("api", true)))
        }
        assertEquals("https://aibot.suwon.go.kr", LocalGovHandoff.byId("suwon")!!.aiSearchUrl)
        assertEquals("https://www.yongin.go.kr/chat", LocalGovHandoff.byId("yongin")!!.aiSearchUrl)
    }

    @Test
    fun eachCityQuestionMatchesTheRightEntry() {
        val cases = mapOf(
            "광명시 민원 어떻게 신청해?" to "gwangmyeong",
            "수원시 여권 사전예약 알려줘" to "suwon",
            "용인시 지방세 납부 방법" to "yongin",
            "성남시 기초연금 신청 조건" to "seongnam",
            "아산시 자동차세 언제까지 내?" to "asan",
            "구리시 전입신고 서류" to "guri",
        )
        for ((question, id) in cases) {
            val match = LocalGovHandoff.find(question)
            assertNotNull("expected a hand-off for: $question", match)
            assertEquals(id, match!!.entry.id)
            assertEquals(question, match.question)
        }
    }

    @Test
    fun matchKeepsOriginalQuestionForCopy() {
        val match = LocalGovHandoff.find("  수원시 주민등록 등본은 어디서 떼요?  ")
        assertNotNull(match)
        assertEquals("수원시 주민등록 등본은 어디서 떼요?", LocalGovHandoff.copyText(match!!.question))
    }

    @Test
    fun firstMentionedCityWins() {
        val match = LocalGovHandoff.find("수원에서 성남까지 버스 노선 알려줘")
        assertNotNull(match)
        assertEquals("suwon", match!!.entry.id)
        assertEquals("수원", match.matchedAlias)
    }

    @Test
    fun englishCityNamesAndUnrelatedText() {
        assertEquals("suwon", LocalGovHandoff.find("Suwon passport reservation")!!.entry.id)
        assertNull(LocalGovHandoff.find("오늘 날씨 어때"))
        assertNull(LocalGovHandoff.find("이 문장은 아무 도시도 없어"))
        assertNull(LocalGovHandoff.find(""))
    }

    @Test
    fun falseFriendsDoNotTriggerHandoff() {
        assertNull(LocalGovHandoff.find("아산병원 예약 어떻게 해?"))
        assertEquals("asan", LocalGovHandoff.find("아산시 자동차세 문의")!!.entry.id)
    }
}
