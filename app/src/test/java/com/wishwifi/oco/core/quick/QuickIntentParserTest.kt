package com.wishwifi.oco.core.quick

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class QuickIntentParserTest {

    private val seoul = ZoneId.of("Asia/Seoul")
    private val now: Long = ZonedDateTime.of(2026, 12, 26, 7, 50, 0, 0, seoul).toInstant().toEpochMilli()

    private fun parse(text: String) = QuickIntentParser.parse(text, now, seoul)

    // ------------------------------------------------------------ alarm & timer

    @Test
    fun koreanAlarmParsesHourAndMinute() {
        val intent = parse("알람 7시 맞춰줘") as QuickIntent.SetAlarm
        assertEquals(7, intent.hour)
        assertEquals(0, intent.minute)
        val spec = intent.toSpec()
        assertEquals(QuickIntentKinds.ALARM, spec.kind)
        assertEquals(QuickIntentActions.SET_ALARM, spec.action)
        assertEquals(7, spec.intExtras[QuickIntentActions.ALARM_HOUR])
        assertEquals(0, spec.intExtras[QuickIntentActions.ALARM_MINUTES])
    }

    @Test
    fun afternoonTimesBecome24Hour() {
        val ko = parse("오후 7시 30분 알람 맞춰줘") as QuickIntent.SetAlarm
        assertEquals(19, ko.hour)
        assertEquals(30, ko.minute)

        val en = parse("set an alarm for 6:45 am") as QuickIntent.SetAlarm
        assertEquals(6, en.hour)
        assertEquals(45, en.minute)

        val evening = parse("저녁 8시 알람") as QuickIntent.SetAlarm
        assertEquals(20, evening.hour)
        assertEquals(0, evening.minute)
    }

    @Test
    fun timerParsesKoreanAndEnglishDurations() {
        val ko = parse("타이머 5분 맞춰줘") as QuickIntent.SetTimer
        assertEquals(300, ko.seconds)

        val mixed = parse("타이머 1분 30초") as QuickIntent.SetTimer
        assertEquals(90, mixed.seconds)

        val en = parse("set a timer for 1 hour 30 minutes") as QuickIntent.SetTimer
        assertEquals(5400, en.seconds)
        assertEquals(5400, en.toSpec().intExtras[QuickIntentActions.ALARM_LENGTH])
        assertEquals(QuickIntentActions.SET_TIMER, en.toSpec().action)
    }

    // ------------------------------------------------------------ phone / sms / email

    @Test
    fun dialUsesActionDialNeverActionCall() {
        val intent = parse("010-1234-5678로 전화 걸어줘") as QuickIntent.Dial
        assertEquals("01012345678", intent.number)
        val spec = intent.toSpec()
        assertEquals(QuickIntentActions.DIAL, spec.action)
        assertTrue(spec.action != "android.intent.action.CALL")
        assertEquals("tel:01012345678", spec.dataUri)
    }

    @Test
    fun smsDraftExtractsRecipientAndBody() {
        val intent = parse("엄마에게 '저녁 먹었어?'라고 문자 보내줘") as QuickIntent.SmsDraft
        assertEquals("엄마", intent.recipient)
        assertEquals("저녁 먹었어?", intent.body)
        val spec = intent.toSpec()
        assertEquals(QuickIntentActions.SENDTO, spec.action)
        assertTrue(spec.dataUri!!.startsWith("smsto:"))
        assertEquals("저녁 먹었어?", spec.stringExtras[QuickIntentActions.SMS_BODY])
    }

    @Test
    fun smsDraftWithoutRecipientStillOpensComposer() {
        val intent = parse("문자 초안 써줘") as QuickIntent.SmsDraft
        assertNull(intent.recipient)
        assertNull(intent.body)
        assertEquals("smsto:", intent.toSpec().dataUri)
    }

    @Test
    fun emailDraftExtractsAddress() {
        val intent = parse("test@example.com으로 이메일 초안 보내줘") as QuickIntent.EmailDraft
        assertEquals("test@example.com", intent.to)
        val spec = intent.toSpec()
        assertEquals(QuickIntentActions.SENDTO, spec.action)
        assertEquals("mailto:test@example.com", spec.dataUri)
    }

    // ------------------------------------------------------------ maps

    @Test
    fun koreanMapSearchExtractsPlace() {
        val intent = parse("구글 지도에서 강남역 찾아줘") as QuickIntent.MapSearch
        assertEquals("강남역", intent.query)
        val spec = intent.toSpec()
        assertEquals(QuickIntentActions.VIEW, spec.action)
        assertEquals("geo:0,0?q=%EA%B0%95%EB%82%A8%EC%97%AD", spec.dataUri)

        val reordered = parse("강남역을 지도에서 찾아줘") as QuickIntent.MapSearch
        assertEquals("강남역", reordered.query)
    }

    @Test
    fun englishMapSearchExtractsPlace() {
        val intent = parse("find Gangnam Station on Google Maps") as QuickIntent.MapSearch
        assertEquals("Gangnam Station", intent.query)
        assertTrue(intent.toSpec().dataUri!!.startsWith("geo:0,0?q=Gangnam%20Station"))
    }

    // ------------------------------------------------------------ calendar

    @Test
    fun calendarEventParsesTitleAndTime() {
        val intent = parse("내일 오후 3시에 치과 일정 추가해줘") as QuickIntent.CalendarEvent
        assertEquals("치과", intent.title)
        val expected = ZonedDateTime.of(2026, 12, 27, 15, 0, 0, 0, seoul).toInstant().toEpochMilli()
        assertEquals(expected, intent.startMillis)
        val spec = intent.toSpec()
        assertEquals(QuickIntentActions.INSERT, spec.action)
        assertEquals(QuickIntentActions.CALENDAR_EVENTS_URI, spec.dataUri)
        assertEquals("치과", spec.stringExtras[QuickIntentActions.CAL_TITLE])
        assertEquals(expected, spec.longExtras[QuickIntentActions.CAL_BEGIN])
    }

    @Test
    fun calendarWithoutTimeOpensDraftOnly() {
        val intent = parse("캘린더에 \"운동\" 일정 추가") as QuickIntent.CalendarEvent
        assertEquals("운동", intent.title)
    }

    // ------------------------------------------------------------ open app

    @Test
    fun openAppRecognisesCatalogAliases() {
        val yt = parse("유튜브 열어줘") as QuickIntent.OpenApp
        assertEquals("com.google.android.youtube", yt.packageName)
        assertEquals(QuickIntentKinds.OPEN_APP, yt.toSpec().kind)
        assertEquals("com.google.android.youtube", yt.toSpec().packageName)

        val kakao = parse("open kakaotalk") as QuickIntent.OpenApp
        assertEquals("com.kakao.talk", kakao.packageName)

        val maps = parse("지도 앱 열어줘") as QuickIntent.OpenApp
        assertEquals("com.google.android.apps.maps", maps.packageName)
    }

    // ------------------------------------------------------------ non-matches

    @Test
    fun ordinarySentencesDoNotMatchQuickIntents() {
        assertNull(parse("오늘 날씨 어때"))
        assertNull(parse("화면 켜줘"))
        assertNull(parse("이 문장은 아무 동작도 아니야"))
        assertNotNull(parse("알람 6시"))
    }
}
