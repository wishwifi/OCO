package com.wishwifi.oco.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One persisted chat message. Role is stored as its enum name ("USER", "AGENT", "SYSTEM"). */
@Serializable
data class StoredMessage(
    val role: String,
    val text: String,
    val ts: Long,
)

/**
 * Pure helpers for the persistent conversation log (JSON files under `files/chats/`).
 *
 * - keeps the most recent [MAX_MESSAGES] messages (rolling window)
 * - masks anything that looks like a password / PIN / verification code / resident number /
 *   card number before a message is written to disk (OCO never stores secrets the user typed by
 *   mistake in chat)
 */
object ConversationFormat {
    const val MAX_MESSAGES = 200
    const val MAX_DAILY_MESSAGES = 500

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun encode(messages: List<StoredMessage>): String = json.encodeToString(messages)

    /** Tolerant decode: blank or corrupt content becomes an empty list instead of crashing. */
    fun decode(text: String): List<StoredMessage> {
        if (text.isBlank()) return emptyList()
        return try {
            val list = json.decodeFromString<List<StoredMessage>>(text)
            list.filter { it.role.isNotBlank() && it.text.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Appends one masked message and keeps only the newest [max] messages. */
    fun append(
        existing: List<StoredMessage>,
        role: String,
        text: String,
        ts: Long,
        mask: Boolean = true,
        max: Int = MAX_MESSAGES,
    ): List<StoredMessage> {
        val clean = if (mask) maskSensitive(text) else text
        if (clean.isBlank()) return existing.takeLast(max)
        return (existing + StoredMessage(role = role, text = clean, ts = ts)).takeLast(max)
    }

    private val SECRET_WORD = Regex(
        "(?i)((?:(?:비밀번호|비번|패스워드|암호|인증번호|otp)\\s*(?:는|은|이|가|:|=|：)?\\s*)|" +
            "(?:(?<![a-z])(?:password|passcode|passwd|pwd|pin|otp)\\s*(?:(?:is|was|are)\\s+|[:=：]\\s*)?))" +
            "([A-Za-z0-9!@#$%^&*._\\-]{4,})",
    )
    private val RESIDENT_NUMBER = Regex("(?<!\\d)\\d{6}\\s?[-]?\\s?\\d{7}(?!\\d)")
    private val CARD_NUMBER = Regex("(?<!\\d)(?:\\d[ -]?){13,19}(?!\\d)")

    /** Replaces secrets with bullets. Leaves ordinary text (and ORDINARY long numbers) untouched. */
    fun maskSensitive(text: String): String {
        var out = SECRET_WORD.replace(text, { m -> m.groupValues[1] + "••••" })
        out = RESIDENT_NUMBER.replace(out, "••••••-•••••••")
        out = CARD_NUMBER.replace(out) { m ->
            val digits = m.value.count { it.isDigit() }
            if (digits in 13..19) "••••-••••-••••-••••" else m.value
        }
        return out
    }
}
