package com.wishwifi.oco.core

import com.wishwifi.oco.data.ConversationStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneId

class ConversationFormatTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val seoul = ZoneId.of("Asia/Seoul")

    @Test
    fun encodeDecodeRoundTrip() {
        val messages = listOf(
            StoredMessage("USER", "알람 7시 맞춰줘", 1000L),
            StoredMessage("AGENT", "▸ 시계 앱에서 알람 07:00을 열었어요", 1001L),
            StoredMessage("SYSTEM", "메모", 1002L),
        )
        val encoded = ConversationFormat.encode(messages)
        assertEquals(messages, ConversationFormat.decode(encoded))
    }

    @Test
    fun decodeToleratesBlankAndCorruptFiles() {
        assertTrue(ConversationFormat.decode("").isEmpty())
        assertTrue(ConversationFormat.decode("not json at all").isEmpty())
        assertTrue(ConversationFormat.decode("{\"unexpected\":true}").isEmpty())
    }

    @Test
    fun appendKeepsOnlyTheNewestMessages() {
        var list = emptyList<StoredMessage>()
        for (i in 1..5) {
            list = ConversationFormat.append(list, "USER", "message $i", i.toLong(), max = 3)
        }
        assertEquals(listOf("message 3", "message 4", "message 5"), list.map { it.text })
        assertEquals(3, list.first().ts)
    }

    @Test
    fun appendMasksSecretsBeforeSaving() {
        val out = ConversationFormat.append(emptyList(), "USER", "비밀번호는 1234야", 1L)
        assertEquals(1, out.size)
        val saved = out.first().text
        assertTrue(saved.contains("••••"))
        assertFalse(saved.contains("1234"))
    }

    @Test
    fun maskSensitiveHidesSecretsButKeepsNormalText() {
        val ko = ConversationFormat.maskSensitive("내 비밀번호는 abc1234 이야")
        assertFalse(ko.contains("abc1234"))
        assertTrue(ko.contains("••••"))

        val en = ConversationFormat.maskSensitive("my password is hunter2")
        assertFalse(en.contains("hunter2"))
        assertTrue(en.contains("••••"))

        val rrn = ConversationFormat.maskSensitive("주민번호 900101-1234567")
        assertFalse(rrn.contains("900101"))
        assertTrue(rrn.contains("••••"))

        val card = ConversationFormat.maskSensitive("카드 4111-1111-1111-1111")
        assertFalse(card.contains("4111"))
        assertTrue(card.contains("••••"))

        val plain = "오늘 날씨 어때? 2026-12-26 전화번호 010-1234-5678"
        assertEquals(plain, ConversationFormat.maskSensitive(plain))
    }

    @Test
    fun storePersistsRestoresArchivesAndClears() {
        val dir = temp.newFolder("chats")
        val clock = { 1_800_000_000_000L }
        val store = ConversationStore(dir, clock = { clock() }, zone = { seoul })

        assertTrue(store.load().isEmpty())
        store.append("USER", "내 비밀번호: 9999", now = 1_800_000_000_000L)
        store.append("AGENT", "확인했어요", now = 1_800_000_001_000L)

        // A brand-new store (what happens after an app restart) restores the chat from disk.
        val reopened = ConversationStore(dir, clock = { clock() }, zone = { seoul })
        val restored = reopened.load()
        assertEquals(2, restored.size)
        assertEquals("USER", restored[0].role)
        assertEquals("AGENT", restored[1].role)
        assertFalse(restored[0].text.contains("9999"))
        assertTrue(restored[0].text.contains("••••"))
        assertTrue(reopened.dailyFiles().isNotEmpty())

        // "새 대화": archive the current chat and start clean.
        val archived: File? = reopened.newConversation(now = 1_800_000_010_000L)
        assertNotNull(archived)
        assertTrue(archived!!.isFile)
        assertTrue(archived.name.startsWith("chat-"))
        assertEquals(1, reopened.archivedFiles().size)
        assertFalse(reopened.conversationFile.exists())
        assertTrue(reopened.load().isEmpty())
        assertEquals(2, ConversationFormat.decode(archived.readText()).size)

        // New messages continue in the fresh conversation.
        reopened.append("USER", "다시 시작", now = 1_800_000_020_000L)
        assertEquals(1, reopened.load().size)

        // "대화 지우기": everything on disk is removed.
        reopened.clearAll()
        assertTrue(reopened.load().isEmpty())
        assertTrue(reopened.archivedFiles().isEmpty())
        assertTrue(reopened.dailyFiles().isEmpty())
        assertFalse(reopened.conversationFile.exists())

        val again = ConversationStore(dir, zone = { seoul })
        assertTrue(again.load().isEmpty())
        assertNull(again.archivedFiles().firstOrNull())
    }
}
