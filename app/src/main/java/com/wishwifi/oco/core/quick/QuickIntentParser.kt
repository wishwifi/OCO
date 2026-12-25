package com.wishwifi.oco.core.quick

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Turns a natural-language command (Korean or English) into a [QuickIntent] when it matches one of
 * the safe, official-intent quick actions. Pure Kotlin so every rule is unit-tested.
 *
 * Deliberately conservative: anything that doesn't clearly match returns `null` (then the full
 * build's screen agent — or the play build's help message — handles it).
 */
object QuickIntentParser {

    fun parse(
        raw: String,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): QuickIntent? {
        val q = raw.trim()
        if (q.isEmpty()) return null
        val lower = q.lowercase(Locale.ROOT)
        parseTimer(q, lower)?.let { return it }
        parseAlarm(q, lower)?.let { return it }
        parseDial(q, lower)?.let { return it }
        parseSms(q, lower)?.let { return it }
        parseEmail(q, lower)?.let { return it }
        parseMap(q, lower)?.let { return it }
        parseCalendar(q, lower, nowMillis, zone)?.let { return it }
        parseOpenApp(q, lower)?.let { return it }
        return null
    }

    // ------------------------------------------------------------------ timer

    private fun parseTimer(q: String, lower: String): QuickIntent.SetTimer? {
        val mentionsTimer = lower.contains("타이머") || Regex("\\btimer\\b").containsMatchIn(lower)
        if (!mentionsTimer) return null
        val seconds = parseDurationSeconds(lower) ?: return null
        if (seconds <= 0) return null
        return QuickIntent.SetTimer(seconds.coerceAtMost(24 * 3600), extractQuoted(q))
    }

    internal fun parseDurationSeconds(lower: String): Int? {
        var total = 0L
        Regex("(\\d+)\\s*(?:시간|hours?|hrs?|h\\b)").findAll(lower).forEach {
            total += it.groupValues[1].toLong() * 3600
        }
        Regex("(\\d+)\\s*(?:분|minutes?|mins?|m\\b)").findAll(lower).forEach {
            total += it.groupValues[1].toLong() * 60
        }
        Regex("(\\d+)\\s*(?:초|seconds?|secs?|s\\b)").findAll(lower).forEach {
            total += it.groupValues[1].toLong()
        }
        if (total <= 0L) return null
        return total.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    // ------------------------------------------------------------------ alarm

    private fun parseAlarm(q: String, lower: String): QuickIntent.SetAlarm? {
        val mentionsAlarm = lower.contains("알람") || Regex("\\balarm\\b").containsMatchIn(lower)
        if (!mentionsAlarm) return null
        val (hour, minute) = parseTimeOfDay(q) ?: return null
        return QuickIntent.SetAlarm(hour, minute, extractQuoted(q))
    }

    /** Parses a clock time in Korean or English. Returns a 24-hour (hour, minute) pair. */
    internal fun parseTimeOfDay(text: String): Pair<Int, Int>? {
        // 1) "오후 7:30" / "7:30 pm" / "19:30"
        Regex("(새벽|아침|오전|점심|낮|오후|저녁|밤|am|pm|a\\.m\\.|p\\.m\\.)?\\s*(\\d{1,2}):(\\d{2})\\s*(am|pm|a\\.m\\.|p\\.m\\.)?", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val hour = m.groupValues[2].toIntOrNull() ?: return@let
                val minute = m.groupValues[3].toIntOrNull() ?: return@let
                val meridiem = m.groupValues[1].ifBlank { m.groupValues[4] }.ifBlank { null }
                normalizeTime(hour, minute, meridiem)?.let { return it }
            }
        // 2) Korean "7시", "오전 7시 30분", "저녁 7시"
        Regex("(새벽|아침|오전|점심|낮|오후|저녁|밤)?\\s*(\\d{1,2})\\s*시(?:\\s*(\\d{1,2})\\s*분)?")
            .find(text)?.let { m ->
                val hour = m.groupValues[2].toIntOrNull() ?: return@let
                val minute = m.groupValues[3].toIntOrNull() ?: 0
                val meridiem = m.groupValues[1].ifBlank { null }
                normalizeTime(hour, minute, meridiem)?.let { return it }
            }
        // 3) English "7 am", "7:30pm"
        Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|a\\.m\\.|p\\.m\\.)", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val hour = m.groupValues[1].toIntOrNull() ?: return@let
                val minute = m.groupValues[2].ifBlank { "0" }.toIntOrNull() ?: return@let
                normalizeTime(hour, minute, m.groupValues[3])?.let { return it }
            }
        return null
    }

    private fun normalizeTime(hour: Int, minute: Int, meridiem: String?): Pair<Int, Int>? {
        if (minute !in 0..59) return null
        if (hour !in 0..23) return null
        val m = meridiem?.lowercase(Locale.ROOT)
        val adjusted = when (m) {
            null -> hour
            "오후", "저녁", "밤", "pm", "p.m." -> if (hour < 12) hour + 12 else hour
            "오전", "새벽", "아침", "am", "a.m." -> if (hour == 12) 0 else hour
            "점심" -> if (hour in 1..5) hour + 12 else hour
            "낮" -> if (hour in 1..5) hour + 12 else hour
            else -> hour
        }
        if (adjusted !in 0..23) return null
        return adjusted to minute
    }

    // ------------------------------------------------------------------ dialer

    private fun parseDial(q: String, lower: String): QuickIntent.Dial? {
        val wantsDial = lower.contains("다이얼") || lower.contains("dial") ||
            lower.contains("전화") || Regex("\\bcall\\b").containsMatchIn(lower)
        if (!wantsDial) return null
        val match = Regex("(\\+?\\d[\\d\\-\\s]{5,}\\d)").find(q) ?: return null
        val number = match.groupValues[1].filter { it.isDigit() || it == '+' }
        val digits = number.count { it.isDigit() }
        if (digits < 7 || digits > 15) return null
        return QuickIntent.Dial(number)
    }

    // ------------------------------------------------------------------ SMS draft

    private fun parseSms(q: String, lower: String): QuickIntent.SmsDraft? {
        val mentionsSms = lower.contains("문자") || lower.contains("sms") ||
            Regex("\\b(text|message)\\b").containsMatchIn(lower)
        if (!mentionsSms) return null
        val wantsDraft = containsAny(lower, "초안", "보내", "써", "작성", "draft", "send", "write")
        if (!wantsDraft) return null

        var recipient: String? = null
        Regex("(\\+?\\d[\\d\\-]{5,}\\d)\\s*(?:에게|한테|로|으로)").find(q)?.let {
            recipient = it.groupValues[1]
        }
        if (recipient == null) {
            Regex("([가-힣A-Za-z0-9]{1,20})\\s*(?:에게|한테)").find(q)?.let {
                recipient = it.groupValues[1]
            }
        }
        if (recipient == null) {
            Regex("(?:text|message|sms)\\s+to\\s+([A-Za-z0-9+][A-Za-z0-9+\\- ]{0,19})", RegexOption.IGNORE_CASE)
                .find(q)?.let { m ->
                    val raw = m.groupValues[1]
                    recipient = raw.substringBefore(" saying", raw).substringBefore(" about", raw).trim()
                }
        }
        recipient = recipient?.trim()?.takeIf { it.isNotBlank() && it.lowercase() !in SMS_STOPWORDS }

        val body = extractQuoted(q)
            ?: Regex("[:：]\\s*(.+)$").find(q)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() && !it.contains("문자") }
            ?: Regex("saying\\s+(.+)$", RegexOption.IGNORE_CASE).find(q)?.groupValues?.get(1)?.trim()
        return QuickIntent.SmsDraft(recipient = recipient, body = body)
    }

    private val SMS_STOPWORDS = setOf("초안", "문자", "메시지", "보내줘", "보내", "써줘", "작성", "draft", "text", "message")

    // ------------------------------------------------------------------ e-mail draft

    private fun parseEmail(q: String, lower: String): QuickIntent.EmailDraft? {
        val mentionsMail = lower.contains("이메일") || lower.contains("메일") ||
            Regex("\\b(e-?mail|mail)\\b").containsMatchIn(lower)
        if (!mentionsMail) return null
        val wantsDraft = containsAny(lower, "초안", "보내", "써", "작성", "draft", "send", "write", "compose")
        if (!wantsDraft) return null
        val to = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}").find(q)?.value
        val subject = Regex("(?:제목|subject)\\s*[:：]?\\s*(.+?)(?:\\s*(?:내용|본문|body).*|$)", RegexOption.IGNORE_CASE)
            .find(q)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() }
        val body = extractQuoted(q)
            ?: Regex("(?:내용|본문|body)\\s*[:：]?\\s*(.+)$", RegexOption.IGNORE_CASE).find(q)?.groupValues?.get(1)?.trim()
        return QuickIntent.EmailDraft(to = to, subject = subject, body = body)
    }

    // ------------------------------------------------------------------ maps

    private fun parseMap(q: String, lower: String): QuickIntent.MapSearch? {
        val hasMap = lower.contains("지도") || lower.contains("길찾기") || lower.contains("길 찾") ||
            lower.contains("길찾아") || lower.contains("navigate") || lower.contains("directions") ||
            Regex("\\bmaps?\\b").containsMatchIn(lower)
        if (!hasMap) return null
        val place = extractMapPlace(q) ?: return null
        if (place.isBlank()) return null
        return QuickIntent.MapSearch(place)
    }

    private fun extractMapPlace(q: String): String? {
        val text = q.trim().trimEnd('?', '.', '!')

        // "구글 지도에서 강남역 찾아줘"
        Regex("(?:구글|네이버|카카오|google|naver|kakao)?\\s*지도에서\\s+(.+)", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            val place = cleanPlace(m.groupValues[1])
            if (place.isNotBlank()) return place
        }
        // "강남역 지도에서 찾아줘" / "강남역을 지도에서 검색"
        Regex("(.+?)\\s*(?:을|를)?\\s*지도에서", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            val place = cleanPlace(m.groupValues[1])
            if (place.isNotBlank()) return place
        }
        // "강남역 찾아줘" with only "지도" elsewhere is not handled here; English patterns below.
        Regex("(?:find|search|search for|show|open|look up|locate)\\s+(.+?)\\s+(?:on|in)\\s+(?:google\\s+|naver\\s+)?maps?", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val place = cleanPlace(m.groupValues[1])
                if (place.isNotBlank()) return place
            }
        Regex("(?:navigate|directions|route|go)\\s+to\\s+(.+?)(?:\\s+(?:on|in|via)\\s+maps?)?$", RegexOption.IGNORE_CASE)
            .find(text)?.let { m ->
                val place = cleanPlace(m.groupValues[1])
                if (place.isNotBlank()) return place
            }
        Regex("(?:maps?|지도)\\s+(?:for|of)\\s+(.+)", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            val place = cleanPlace(m.groupValues[1])
            if (place.isNotBlank()) return place
        }
        Regex("(.+?)\\s+(?:on|in)\\s+(?:google\\s+|naver\\s+)?maps?", RegexOption.IGNORE_CASE).find(text)?.let { m ->
            val place = cleanPlace(m.groupValues[1])
            if (place.isNotBlank()) return place
        }
        return null
    }

    internal fun cleanPlace(raw: String): String {
        var s = raw.trim().trim('"', '\'', '“', '”', '‘', '’', '?', '!', '.', ',').replace(Regex("\\s+"), " ")
        for (word in listOf("찾아줘", "찾아 봐", "찾아봐", "찾아", "검색해줘", "검색해", "검색", "보여줘", "보여", "열어줘", "열어", "알려줘", "알려", "가줘", "길찾기", "길 찾아줘", "길 찾기", "까지")) {
            val idx = s.indexOf(word)
            if (idx > 0) {
                s = s.substring(0, idx).trim()
                break
            } else if (idx == 0) {
                return ""
            }
        }
        var changed = true
        while (changed && s.isNotEmpty()) {
            changed = false
            for (p in listOf("에서", "까지", "으로", "을", "를", "은", "는")) {
                if (s.endsWith(p) && s.length > p.length) {
                    s = s.dropLast(p.length).trim()
                    changed = true
                }
            }
        }
        return s.trim()
    }

    // ------------------------------------------------------------------ calendar

    private fun parseCalendar(q: String, lower: String, nowMillis: Long, zone: ZoneId): QuickIntent.CalendarEvent? {
        val mentionsCal = lower.contains("일정") || lower.contains("캘린더") || lower.contains("스케줄") ||
            Regex("\\b(calendar|schedule|event)\\b").containsMatchIn(lower)
        if (!mentionsCal) return null
        val wantsAdd = containsAny(lower, "추가", "등록", "잡아", "만들", "초안", "넣어", "add", "create", "new", "draft", "insert")
        if (!wantsAdd) return null
        val title = extractQuoted(q) ?: extractCalendarTitle(q) ?: "일정"
        val start = parseCalendarStart(q, nowMillis, zone)
        return QuickIntent.CalendarEvent(title = title, startMillis = start)
    }

    private fun extractCalendarTitle(q: String): String? {
        Regex("(?:제목|title)\\s*[:：]\\s*(.+)$", RegexOption.IGNORE_CASE).find(q)?.let {
            return it.groupValues[1].trim().take(80)
        }
        var s = q
        val timeExpr = Regex(
            "(?:\\d{1,2}\\s*월\\s*\\d{1,2}\\s*일|오늘|내일|모레|today|tomorrow|새벽|아침|오전|점심|낮|오후|저녁|밤|" +
                "\\d{1,2}\\s*시(?:\\s*\\d{1,2}\\s*분)?|\\d{1,2}:\\d{2}\\s*(?:am|pm)?|\\d{1,2}\\s*(?:am|pm))",
            RegexOption.IGNORE_CASE,
        )
        s = timeExpr.replace(s, " ")
        val words = listOf(
            "캘린더", "일정", "스케줄", "추가해줘", "추가", "등록해줘", "등록", "잡아줘", "잡아",
            "만들어줘", "만들어", "넣어줘", "넣어", "초안", "제목",
            "calendar", "schedule", "event", "add", "create", "new", "draft", "insert", "to", "on", "at", "for", "the", "a", "an",
        )
        for (w in words) {
            s = if (w.all { it.code < 128 }) {
                Regex("(?i)(^|[^a-z])${Regex.escape(w)}([^a-z]|$)").replace(s) { m ->
                    m.groupValues[1] + " " + m.groupValues[2]
                }
            } else {
                s.replace(w, " ")
            }
        }
        s = s.replace(Regex("\\s+"), " ").trim().trim(':', ',', '.', '?', '!')
        s = s.replace(Regex("^(에|에서)\\s*"), "").replace(Regex("\\s*(에|에서|에다)$"), "").trim()
        return s.takeIf { it.isNotBlank() && it.length <= 60 }
    }

    private fun parseCalendarStart(q: String, nowMillis: Long, zone: ZoneId): Long? {
        val (hour, minute) = parseTimeOfDay(q) ?: return null
        val base = Instant.ofEpochMilli(nowMillis).atZone(zone)
        val lower = q.lowercase(Locale.ROOT)
        val explicitDay = when {
            lower.contains("모레") -> 2
            lower.contains("내일") || lower.contains("tomorrow") -> 1
            lower.contains("오늘") || lower.contains("today") -> 0
            else -> null
        }
        // Explicit "M월 D일" (e.g. "12월 27일 3시") wins over today/tomorrow.
        Regex("(\\d{1,2})\\s*월\\s*(\\d{1,2})\\s*일").find(q)?.let { m ->
            val month = m.groupValues[1].toIntOrNull()
            val day = m.groupValues[2].toIntOrNull()
            if (month != null && day != null) {
                runCatching {
                    var date = LocalDate.of(base.year, month, day)
                    if (date.isBefore(base.toLocalDate())) date = LocalDate.of(base.year + 1, month, day)
                    return date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()
                }
            }
        }
        var candidate = base.toLocalDate()
            .plusDays((explicitDay ?: 0).toLong())
            .atTime(hour, minute)
            .atZone(zone)
        if (explicitDay == null && !candidate.isAfter(base)) candidate = candidate.plusDays(1)
        return candidate.toInstant().toEpochMilli()
    }

    // ------------------------------------------------------------------ open app

    private fun parseOpenApp(q: String, lower: String): QuickIntent.OpenApp? {
        val entry = AppCatalog.findInQuery(q)
        val explicitOpen = lower.contains("열어") || lower.contains("실행") || lower.contains("켜줘") ||
            lower.contains("앱 ") || Regex("\\b(open|launch|start)\\b").containsMatchIn(lower)
        if (entry != null && (explicitOpen || AppCatalog.isExactAlias(q))) {
            return QuickIntent.OpenApp(entry.displayName, entry.packageName)
        }
        if (!explicitOpen) return null
        val text = q.trim().trimEnd('?', '.', '!')
        val m = Regex("(?:open|launch|start)\\s+(?:the\\s+)?(.+?)(?:\\s+app)?$", RegexOption.IGNORE_CASE).find(text)
            ?: Regex("(.+?)\\s*(?:앱\\s*)?(?:열어줘|열어|실행해줘|실행)\\s*$").find(text)
        val name = m?.groupValues?.get(1)?.trim()?.removeSuffix("앱")?.trim()
        if (name.isNullOrBlank() || name.length > 20) return null
        // Don't treat arbitrary sentences with "열어줘" (e.g. "문 좀 열어줘") as app names unless it
        // looks like a short app name / has an app word.
        val looksLikeApp = lower.contains("앱") || name.length <= 12
        if (!looksLikeApp) return null
        return QuickIntent.OpenApp(name, null)
    }

    // ------------------------------------------------------------------ shared helpers

    private fun containsAny(text: String, vararg keys: String): Boolean = keys.any { text.contains(it) }

    internal fun extractQuoted(text: String): String? {
        Regex("[\"“”]([^\"“”]{2,200})[\"“”]").find(text)?.let { return it.groupValues[1].trim() }
        Regex("(?:^|[\\s:,(])['‘’]([^'‘’]{2,200})['‘’](?=$|[\\s.,?!:;)\\]가-힣])").find(text)?.let {
            return it.groupValues[1].trim()
        }
        return null
    }
}
