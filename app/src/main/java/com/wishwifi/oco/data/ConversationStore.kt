package com.wishwifi.oco.data

import android.content.Context
import com.wishwifi.oco.core.ConversationFormat
import com.wishwifi.oco.core.StoredMessage
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Persistent chat history on the device (app-private `files/chats/`):
 *
 * - `conversation.json` — the current conversation (newest [ConversationFormat.MAX_MESSAGES] messages),
 *   restored when the app starts again so the user can continue where they left off.
 * - `daily/YYYY-MM-DD.json` — per-day log of chat messages (newest 500 per day).
 * - `archive/chat-<timestamp>.json` — previous conversations saved by "새 대화".
 *
 * Nothing leaves the device. Every message is masked with [ConversationFormat.maskSensitive]
 * before it is written. "대화 지우기" deletes all of these files.
 */
class ConversationStore(
    private val dir: File,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "chats"))

    private val currentFile = File(dir, "conversation.json")
    private val archiveDir = File(dir, "archive")
    private val dailyDir = File(dir, "daily")
    private val lock = Any()
    private var cache: MutableList<StoredMessage>? = null

    val conversationFile: File get() = currentFile

    fun archivedFiles(): List<File> = archiveDir.listFiles()?.sortedBy { it.name } ?: emptyList()

    fun dailyFiles(): List<File> = dailyDir.listFiles()?.sortedBy { it.name } ?: emptyList()

    /** Restores the current conversation (empty when none was stored yet). */
    fun load(): List<StoredMessage> = synchronized(lock) {
        ensureLoaded().toList()
    }

    /** Appends one message (masked) to the current conversation and the daily log. */
    fun append(role: String, text: String, now: Long = clock()): List<StoredMessage> = synchronized(lock) {
        val list = ensureLoaded()
        val updated = ConversationFormat.append(list, role, text, now)
        if (updated.size == list.size && (text.isBlank())) return list
        cache = updated.toMutableList()
        dir.mkdirs()
        currentFile.writeText(ConversationFormat.encode(updated))
        val last = updated.lastOrNull()
        if (last != null && updated.size > 0) appendDaily(last)
        updated.toList()
    }

    /**
     * "새 대화": archives the current conversation to `archive/chat-<timestamp>.json` and starts a
     * clean one. Returns the archive file, or null when there was nothing to archive.
     */
    fun newConversation(now: Long = clock()): File? = synchronized(lock) {
        val list = ensureLoaded().toList()
        var archived: File? = null
        if (list.isNotEmpty()) {
            archiveDir.mkdirs()
            val stamp = Instant.ofEpochMilli(now).atZone(zone()).toLocalDateTime()
                .format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
            var file = File(archiveDir, "chat-$stamp.json")
            var n = 1
            while (file.exists()) {
                file = File(archiveDir, "chat-$stamp-$n.json")
                n++
            }
            file.writeText(ConversationFormat.encode(list))
            archived = file
        }
        cache = mutableListOf()
        if (currentFile.exists()) currentFile.delete()
        archived
    }

    /** "대화 지우기": deletes the current conversation, the archives and the daily log files. */
    fun clearAll(): Unit = synchronized(lock) {
        cache = mutableListOf()
        if (currentFile.exists()) currentFile.delete()
        archiveDir.listFiles()?.forEach { it.delete() }
        dailyDir.listFiles()?.forEach { it.delete() }
    }

    private fun ensureLoaded(): MutableList<StoredMessage> {
        cache?.let { return it }
        val loaded = if (currentFile.isFile) {
            runCatching { ConversationFormat.decode(currentFile.readText()) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val mutable = loaded.takeLast(ConversationFormat.MAX_MESSAGES).toMutableList()
        cache = mutable
        return mutable
    }

    private fun appendDaily(entry: StoredMessage) {
        dailyDir.mkdirs()
        val date = Instant.ofEpochMilli(entry.ts).atZone(zone()).toLocalDate()
        val file = File(dailyDir, "$date.json")
        val existing = if (file.isFile) {
            runCatching { ConversationFormat.decode(file.readText()) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val updated = (existing + entry).takeLast(ConversationFormat.MAX_DAILY_MESSAGES)
        file.writeText(ConversationFormat.encode(updated))
    }

}
