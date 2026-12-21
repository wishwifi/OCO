package com.wishwifi.oco.data

import android.content.Context
import com.wishwifi.oco.core.MemoryFormat
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Local memory store — layout adapted from ChenKuanSun/MobileClaw's `MemoryStore` (MIT, see NOTICE.md):
 *
 * - `files/memory/MEMORY.md` — durable facts, loaded into the prompt when relevant
 * - `files/memory/daily/YYYY-MM-DD.md` — running daily notes (today + yesterday are read)
 *
 * Everything stays on the device; nothing is uploaded anywhere.
 */
class MemoryStore(context: Context, private val zone: () -> ZoneId = { ZoneId.systemDefault() }) {

    private val dir: File = File(context.applicationContext.filesDir, "memory").apply { mkdirs() }
    private val dailyDir: File = File(dir, "daily").apply { mkdirs() }
    private val lock = Any()

    val memoryFile: File get() = File(dir, "MEMORY.md")

    fun appendFact(fact: String, tags: List<String> = emptyList()): Boolean {
        val clean = fact.trim()
        if (clean.isEmpty()) return false
        synchronized(lock) {
            if (!memoryFile.exists()) memoryFile.writeText(MemoryFormat.MEMORY_HEADER)
            val date = LocalDate.now(zone()).toString()
            memoryFile.appendText(MemoryFormat.factLine(date, clean, tags) + "\n")
        }
        return true
    }

    fun listFacts(): List<String> = synchronized(lock) {
        if (!memoryFile.exists()) emptyList() else MemoryFormat.listFacts(memoryFile.readText())
    }

    fun deleteFactContaining(substring: String): Boolean {
        val needle = substring.trim()
        if (needle.isEmpty()) return false
        synchronized(lock) {
            if (!memoryFile.exists()) return false
            val lines = memoryFile.readLines()
            val kept = lines.filterNot { MemoryFormat.isFactLine(it) && it.contains(needle, ignoreCase = true) }
            if (kept.size == lines.size) return false
            memoryFile.writeText(kept.joinToString("\n") + "\n")
            return true
        }
    }

    fun appendDailyNote(note: String) {
        val clean = note.trim()
        if (clean.isEmpty()) return
        synchronized(lock) {
            val today = LocalDate.now(zone()).toString()
            val file = File(dailyDir, "$today.md")
            if (!file.exists()) file.writeText("# Daily Notes — $today\n\n")
            val time = LocalTime.now(zone()).format(DateTimeFormatter.ofPattern("HH:mm"))
            file.appendText("- [$time] $clean\n")
        }
    }

    fun readMemory(): String = synchronized(lock) {
        if (!memoryFile.exists()) "" else MemoryFormat.clipLatest(memoryFile.readText(), MemoryFormat.MAX_MEMORY_CHARS)
    }

    /** Today's + yesterday's notes, newest text clipped. */
    fun readRecentNotes(): String {
        synchronized(lock) {
            val today = LocalDate.now(zone())
            val sb = StringBuilder()
            for (date in listOf(today.minusDays(1), today)) {
                val file = File(dailyDir, "$date.md")
                if (file.exists()) {
                    sb.append(file.readText().trim())
                    sb.append("\n\n")
                }
            }
            val text = sb.toString().trim()
            return MemoryFormat.clipLatest(text, MemoryFormat.MAX_DAILY_CHARS)
        }
    }

    /** Simple case-insensitive search across durable facts and recent notes. */
    fun search(query: String): List<String> = synchronized(lock) {
        MemoryFormat.searchLines(readMemory() + "\n" + readRecentNotes(), query)
    }

    /** What gets injected into the system prompt. */
    fun buildPromptContext(): String {
        val facts = readMemory().trim()
        val notes = readRecentNotes().trim()
        return buildString {
            if (facts.isNotEmpty()) appendLine(facts)
            if (notes.isNotEmpty()) {
                appendLine()
                appendLine("Recent daily notes:")
                append(notes)
            }
        }.trim()
    }
}
