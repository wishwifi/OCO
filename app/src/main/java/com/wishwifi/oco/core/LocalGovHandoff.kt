package com.wishwifi.oco.core

/**
 * Hand-off to official Korean local-government AI search / chatbot pages.
 *
 * OCO never calls, scrapes, reverse-engineers or bypasses a municipal website's internal API
 * (no hidden endpoints, no CORS proxies, no request replay). When the user asks a question about
 * one of these cities, OCO only:
 *   1. offers a button that opens the **official** site / AI search page in the browser, and
 *   2. a button that copies the user's question to the clipboard so they can paste it there.
 *
 * URLs below are the official public pages (verified from the cities' own sites / official press
 * releases in December 2026):
 * - 광명시  https://www.gm.go.kr/pt/index.do — homepage AI search / 챗봇 '광명톡' (AI search added May 2026)
 * - 수원시  https://aibot.suwon.go.kr — 'AI 새빛봇' (launched 2026-12-15)
 * - 용인시  https://www.yongin.go.kr/chat — AI 민원상담 챗봇 '조아용'; homepage 지능형 검색
 * - 성남시  https://www.seongnam.go.kr/index — homepage 'AI 검색' (redesigned 2026-07-20)
 * - 아산시  https://asan.go.kr/main/index.php — homepage AI 기반 검색 (live 2026-12-01)
 * - 구리시  https://www.guri.go.kr/www/index.do — AI 챗봇 '구리봇' (trial since 2026-10)
 */
data class LocalGovEntry(
    val id: String,
    val city: String,
    val aliases: List<String>,
    val homepageUrl: String,
    val aiSearchUrl: String,
    val aiServiceName: String,
    val note: String,
    /** Phrases that contain an alias but are not about the city (e.g. 아산병원). */
    val falseFriends: List<String> = emptyList(),
)

data class LocalGovMatch(
    val entry: LocalGovEntry,
    val question: String,
    val matchedAlias: String,
)

object LocalGovHandoff {

    val entries: List<LocalGovEntry> = listOf(
        LocalGovEntry(
            id = "gwangmyeong",
            city = "광명시",
            aliases = listOf("광명시", "광명", "gwangmyeong"),
            homepageUrl = "https://www.gm.go.kr/pt/index.do",
            aiSearchUrl = "https://www.gm.go.kr/pt/index.do",
            aiServiceName = "AI 검색 · 챗봇 '광명톡'",
            note = "광명시 공식 홈페이지의 AI 검색 또는 챗봇 '광명톡'에서 질문을 붙여넣어 물어보세요.",
        ),
        LocalGovEntry(
            id = "suwon",
            city = "수원시",
            aliases = listOf("수원시", "수원", "suwon"),
            homepageUrl = "https://www.suwon.go.kr",
            aiSearchUrl = "https://aibot.suwon.go.kr",
            aiServiceName = "AI 새빛봇",
            note = "수원특례시 공식 생성형 AI 챗봇 'AI 새빛봇'에서 질문을 붙여넣어 물어보세요.",
        ),
        LocalGovEntry(
            id = "yongin",
            city = "용인시",
            aliases = listOf("용인시", "용인", "yongin"),
            homepageUrl = "https://www.yongin.go.kr/index.do",
            aiSearchUrl = "https://www.yongin.go.kr/chat",
            aiServiceName = "AI 민원상담 챗봇 '조아용'",
            note = "용인특례시 공식 AI 민원상담 챗봇 '조아용' 또는 홈페이지 지능형 검색에서 질문을 붙여넣어 물어보세요.",
        ),
        LocalGovEntry(
            id = "seongnam",
            city = "성남시",
            aliases = listOf("성남시", "성남", "seongnam"),
            homepageUrl = "https://www.seongnam.go.kr/index",
            aiSearchUrl = "https://www.seongnam.go.kr/index",
            aiServiceName = "홈페이지 AI 검색",
            note = "성남시 공식 홈페이지 첫 화면의 'AI 검색' 버튼을 누르고 질문을 붙여넣어 물어보세요.",
        ),
        LocalGovEntry(
            id = "asan",
            city = "아산시",
            aliases = listOf("아산시", "아산", "asan"),
            homepageUrl = "https://asan.go.kr/main/index.php",
            aiSearchUrl = "https://asan.go.kr/main/index.php",
            aiServiceName = "홈페이지 AI 검색",
            note = "아산시 공식 홈페이지의 AI 기반 검색창에 질문을 붙여넣어 물어보세요.",
            falseFriends = listOf("아산병원"),
        ),
        LocalGovEntry(
            id = "guri",
            city = "구리시",
            aliases = listOf("구리시", "구리", "guri"),
            homepageUrl = "https://www.guri.go.kr/www/index.do",
            aiSearchUrl = "https://www.guri.go.kr/www/index.do",
            aiServiceName = "AI 챗봇 '구리봇'",
            note = "구리시 공식 홈페이지 상단 AI 검색창이나 '구리봇' 아이콘을 열고 질문을 붙여넣어 물어보세요.",
        ),
    )

    /**
     * Returns the matching city when [query] mentions one of the supported cities. If several are
     * mentioned, the one that appears first in the sentence wins.
     */
    fun find(query: String): LocalGovMatch? {
        val clean = query.trim()
        if (clean.isEmpty()) return null
        val lower = clean.lowercase()
        var best: LocalGovMatch? = null
        var bestIndex = Int.MAX_VALUE
        var bestAliasLen = 0
        for (entry in entries) {
            for (alias in entry.aliases) {
                val idx = lower.indexOf(alias)
                if (idx < 0) continue
                // Skip false friends such as "아산병원".
                val blocked = entry.falseFriends.any { ff ->
                    val ffIdx = lower.indexOf(ff)
                    ffIdx >= 0 && idx >= ffIdx && idx < ffIdx + ff.length
                }
                if (blocked) continue
                if (idx < bestIndex || (idx == bestIndex && alias.length > bestAliasLen)) {
                    best = LocalGovMatch(entry, clean, alias)
                    bestIndex = idx
                    bestAliasLen = alias.length
                }
            }
        }
        return best
    }

    /** Exact text placed on the clipboard for the user to paste into the official page. */
    fun copyText(question: String): String = question.trim()

    fun byId(id: String): LocalGovEntry? = entries.firstOrNull { it.id == id }
}
