package com.wishwifi.oco.core

/**
 * Pure formatting helpers for the local memory store (MEMORY.md + daily notes),
 * adapted from MobileClaw's `MemoryStore` layout (see NOTICE.md).
 */
object MemoryFormat {
    const val MAX_MEMORY_CHARS = 8_000
    const val MAX_DAILY_CHARS = 2_000
    const val MEMORY_HEADER = "# Memory\n\nDurable facts and preferences.\n\n"
    const val FACT_PREFIX = "- "

    fun factLine(date: String, fact: String, tags: List<String> = emptyList()): String {
        val tagPart = if (tags.isEmpty()) "" else " `" + tags.joinToString(",") + "`"
        return "$FACT_PREFIX[$date]$tagPart ${fact.trim()}"
    }

    fun isFactLine(line: String): Boolean = line.trimStart().startsWith(FACT_PREFIX)

    fun factTag(line: String): String? {
        val v = line.trim()
        if (!isFactLine(v)) return null
        return v.substring(2).trim()
    }

    /** Anti-formatting tag found in a fact line, if any: `[2026-12-22] \`tag1,tag2\` fact`. */
    fun parseTags(line: String): List<String>? {
        val m = Regex("`([^`]*)`").find(line) ?: return null
        return m.groupValues[1].split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }

    /** The fact text without the date and tag prefix. */
    fun parseFact(line: String): String? {
        val t = factTag(line) ?: return null
        return t.replaceFirst(Regex("^\\[[^\\]]*\\]\\s*"), "")
            .replaceFirst(Regex("^`[^`]*`\\s*"), "")
            .trim()
    }

    /** Clips [text] to the last [max] characters (the newest lines), keeping a truncation marker. */
    fun clipLatest(text: String, max: Int): String =
        if (text.length <= max) text else "…[truncated]…\n" + text.takeLast(max)

    /** Case-insensitive line search across memory text, returning (line, score) pairs. */
    fun searchLines(text: String, query: String, limit: Int = 20): List<String> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.lowercase().contains(q) }
            .take(limit)
            .toList()
    }

    /** Lines that look like durable facts, newest last. */
    fun listFacts(memoryText: String): List<String> =
        memoryText.lineSequence().map { it.trim() }.filter { isFactLine(it) }.toList()
}
