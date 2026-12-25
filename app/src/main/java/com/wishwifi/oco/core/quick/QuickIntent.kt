package com.wishwifi.oco.core.quick

import java.net.URLEncoder

/**
 * Quick actions that OCO can perform through **official Android intents only** — no accessibility
 * service, no screen scraping, no root, no third-party API. They work in both the `play` and
 * `full` flavors and never need an LLM call (so they cost no tokens).
 *
 * Every intent opens the system app for the action and leaves the final step to the user:
 * - dialer is pre-filled with `ACTION_DIAL` (never `ACTION_CALL` — nothing is dialed automatically)
 * - SMS / e-mail are pre-filled drafts (`ACTION_SENDTO`) — the user taps Send
 * - alarm / timer open the system clock editor (`AlarmClock.ACTION_SET_ALARM / ACTION_SET_TIMER`)
 * - calendar opens the event editor (`ACTION_INSERT` on `CalendarContract.Events`)
 * - maps opens a `geo:0,0?q=` search
 * - app launch uses the launcher intent of the package
 */
sealed class QuickIntent {
    data class OpenApp(val appName: String, val packageName: String?) : QuickIntent()
    data class SetAlarm(val hour: Int, val minute: Int, val label: String? = null) : QuickIntent()
    data class SetTimer(val seconds: Int, val label: String? = null) : QuickIntent()
    data class Dial(val number: String) : QuickIntent()
    data class SmsDraft(val recipient: String? = null, val body: String? = null) : QuickIntent()
    data class EmailDraft(val to: String? = null, val subject: String? = null, val body: String? = null) : QuickIntent()
    data class MapSearch(val query: String) : QuickIntent()
    data class CalendarEvent(val title: String, val startMillis: Long? = null) : QuickIntent()
}

/** Android intent action / extra names as plain strings so specs are unit-testable on the JVM. */
object QuickIntentActions {
    const val MAIN = "android.intent.action.MAIN"
    const val SET_ALARM = "android.intent.action.SET_ALARM"
    const val SET_TIMER = "android.intent.action.SET_TIMER"
    const val DIAL = "android.intent.action.DIAL"
    const val SENDTO = "android.intent.action.SENDTO"
    const val VIEW = "android.intent.action.VIEW"
    const val INSERT = "android.intent.action.INSERT"
    const val CALENDAR_EVENTS_URI = "content://com.android.calendar/events"

    const val ALARM_HOUR = "android.intent.extra.alarm.HOUR"
    const val ALARM_MINUTES = "android.intent.extra.alarm.MINUTES"
    const val ALARM_MESSAGE = "android.intent.extra.alarm.MESSAGE"
    const val ALARM_LENGTH = "android.intent.extra.alarm.LENGTH"
    const val EXTRA_SUBJECT = "android.intent.extra.SUBJECT"
    const val EXTRA_TEXT = "android.intent.extra.TEXT"
    const val SMS_BODY = "sms_body"
    const val CAL_TITLE = "title"
    const val CAL_BEGIN = "beginTime"
    const val APP_NAME = "app_name"
}

object QuickIntentKinds {
    const val OPEN_APP = "open_app"
    const val ALARM = "alarm"
    const val TIMER = "timer"
    const val DIAL = "dial"
    const val SMS = "sms"
    const val EMAIL = "email"
    const val MAP = "map"
    const val CALENDAR = "calendar"
}

/** Pure description of the official Android intent that [QuickIntent] turns into. */
data class QuickIntentSpec(
    val kind: String,
    val action: String,
    val dataUri: String? = null,
    val stringExtras: Map<String, String> = emptyMap(),
    val intExtras: Map<String, Int> = emptyMap(),
    val longExtras: Map<String, Long> = emptyMap(),
    val packageName: String? = null,
)

private fun encode(value: String): String =
    URLEncoder.encode(value, "UTF-8").replace("+", "%20")

fun QuickIntent.toSpec(): QuickIntentSpec = when (this) {
    is QuickIntent.OpenApp -> QuickIntentSpec(
        kind = QuickIntentKinds.OPEN_APP,
        action = QuickIntentActions.MAIN,
        packageName = packageName,
        stringExtras = mapOf(QuickIntentActions.APP_NAME to appName),
    )
    is QuickIntent.SetAlarm -> QuickIntentSpec(
        kind = QuickIntentKinds.ALARM,
        action = QuickIntentActions.SET_ALARM,
        intExtras = mapOf(
            QuickIntentActions.ALARM_HOUR to hour,
            QuickIntentActions.ALARM_MINUTES to minute,
        ),
        stringExtras = label?.takeIf { it.isNotBlank() }?.let { mapOf(QuickIntentActions.ALARM_MESSAGE to it) } ?: emptyMap(),
    )
    is QuickIntent.SetTimer -> QuickIntentSpec(
        kind = QuickIntentKinds.TIMER,
        action = QuickIntentActions.SET_TIMER,
        intExtras = mapOf(QuickIntentActions.ALARM_LENGTH to seconds),
        stringExtras = label?.takeIf { it.isNotBlank() }?.let { mapOf(QuickIntentActions.ALARM_MESSAGE to it) } ?: emptyMap(),
    )
    is QuickIntent.Dial -> QuickIntentSpec(
        kind = QuickIntentKinds.DIAL,
        action = QuickIntentActions.DIAL,
        dataUri = "tel:${number.filter { it.isDigit() || it == '+' }}",
    )
    is QuickIntent.SmsDraft -> QuickIntentSpec(
        kind = QuickIntentKinds.SMS,
        action = QuickIntentActions.SENDTO,
        // smsto: takes the recipient (number or contact name) and the prefilled body as extras.
        dataUri = "smsto:" + encode(recipient.orEmpty()).replace("%40", "@"),
        stringExtras = body?.takeIf { it.isNotBlank() }?.let {
            mapOf(QuickIntentActions.SMS_BODY to it, QuickIntentActions.EXTRA_TEXT to it)
        } ?: emptyMap(),
    )
    is QuickIntent.EmailDraft -> QuickIntentSpec(
        kind = QuickIntentKinds.EMAIL,
        action = QuickIntentActions.SENDTO,
        // Keep '@' literal in the mailto: address (RFC 6068); encode only unsafe characters.
        dataUri = "mailto:" + encode(to.orEmpty()).replace("%40", "@"),
        stringExtras = buildMap {
            subject?.takeIf { it.isNotBlank() }?.let { put(QuickIntentActions.EXTRA_SUBJECT, it) }
            body?.takeIf { it.isNotBlank() }?.let { put(QuickIntentActions.EXTRA_TEXT, it) }
        },
    )
    is QuickIntent.MapSearch -> QuickIntentSpec(
        kind = QuickIntentKinds.MAP,
        action = QuickIntentActions.VIEW,
        dataUri = "geo:0,0?q=${encode(query)}",
    )
    is QuickIntent.CalendarEvent -> QuickIntentSpec(
        kind = QuickIntentKinds.CALENDAR,
        action = QuickIntentActions.INSERT,
        dataUri = QuickIntentActions.CALENDAR_EVENTS_URI,
        stringExtras = mapOf(QuickIntentActions.CAL_TITLE to title),
        longExtras = startMillis?.let { mapOf(QuickIntentActions.CAL_BEGIN to it) } ?: emptyMap(),
    )
}

/** Well-known apps the parser can recognise by Korean or English name. */
object AppCatalog {
    data class AppEntry(val displayName: String, val packageName: String, val aliases: List<String>)

    val entries: List<AppEntry> = listOf(
        AppEntry("Settings", "com.android.settings", listOf("설정", "settings")),
        AppEntry("Chrome", "com.android.chrome", listOf("크롬", "chrome", "인터넷")),
        AppEntry("YouTube", "com.google.android.youtube", listOf("유튜브", "youtube")),
        AppEntry("Gmail", "com.google.android.gm", listOf("지메일", "gmail")),
        AppEntry("Google Maps", "com.google.android.apps.maps", listOf("구글지도", "구글 지도", "지도", "맵", "google maps", "maps")),
        AppEntry("Naver Map", "com.nhn.android.nmap", listOf("네이버지도", "네이버 지도", "naver map")),
        AppEntry("Messages", "com.google.android.apps.messaging", listOf("메시지", "메세지", "messages", "messaging")),
        AppEntry("Phone", "com.google.android.dialer", listOf("전화", "다이얼러", "phone", "dialer")),
        AppEntry("Calculator", "com.google.android.calculator", listOf("계산기", "calculator")),
        AppEntry("Clock", "com.google.android.deskclock", listOf("시계", "알람시계", "clock")),
        AppEntry("Photos", "com.google.android.apps.photos", listOf("사진", "포토", "photos", "갤러리")),
        AppEntry("Play Store", "com.android.vending", listOf("플레이스토어", "플레이 스토어", "구글플레이", "play store")),
        AppEntry("Camera", "com.sec.android.app.camera", listOf("카메라", "camera")),
        AppEntry("KakaoTalk", "com.kakao.talk", listOf("카카오톡", "카톡", "kakaotalk", "kakao")),
        AppEntry("Naver", "com.nhn.android.search", listOf("네이버", "naver")),
        AppEntry("Instagram", "com.instagram.android", listOf("인스타그램", "인스타", "instagram")),
        AppEntry("WhatsApp", "com.whatsapp", listOf("왓츠앱", "whatsapp")),
        AppEntry("Telegram", "org.telegram.messenger", listOf("텔레그램", "telegram")),
        AppEntry("Samsung Calculator", "com.sec.android.app.popupcalculator", listOf("삼성계산기")),
        AppEntry("Samsung Messages", "com.samsung.android.messaging", listOf("삼성메시지")),
        AppEntry("Calendar", "com.google.android.calendar", listOf("캘린더", "calendar")),
    )

    /** Longest alias in the query wins (so "네이버 지도" beats "네이버" and "구글 지도" beats "지도"). */
    fun findInQuery(query: String): AppEntry? {
        val lower = query.lowercase()
        var best: AppEntry? = null
        var bestLen = 0
        for (entry in entries) {
            for (alias in entry.aliases) {
                if (alias.isNotBlank() && lower.contains(alias) && alias.length > bestLen) {
                    best = entry
                    bestLen = alias.length
                }
            }
        }
        return best
    }

    /** True when the query is exactly an alias (e.g. the user just typed "유튜브"). */
    fun isExactAlias(query: String): Boolean {
        val lower = query.trim().lowercase()
        return entries.any { e -> e.aliases.any { it == lower } }
    }

    fun forPackage(packageName: String): AppEntry? = entries.firstOrNull { it.packageName == packageName }
}
