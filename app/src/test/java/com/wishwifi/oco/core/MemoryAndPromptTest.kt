package com.wishwifi.oco.core

import com.wishwifi.oco.data.PromptLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryAndPromptTest {

    @Test
    fun factLineRoundTripsDateAndTags() {
        val line = MemoryFormat.factLine("2026-12-22", "User prefers dark mode", listOf("pref", "ui"))
        assertEquals("- [2026-12-22] `pref,ui` User prefers dark mode", line)
        assertTrue(MemoryFormat.isFactLine(line))
        assertEquals("User prefers dark mode", MemoryFormat.parseFact(line))
        assertEquals(listOf("pref", "ui"), MemoryFormat.parseTags(line))
    }

    @Test
    fun factLineWithoutTagsParsesCleanly() {
        val line = MemoryFormat.factLine("2026-12-22", "  Mom's birthday is May 3  ")
        assertEquals("- [2026-12-22] Mom's birthday is May 3", line)
        assertEquals("Mom's birthday is May 3", MemoryFormat.parseFact(line))
        assertNull(MemoryFormat.parseTags(line))
        assertNull(MemoryFormat.parseFact("# Memory"))
    }

    @Test
    fun listFactsIgnoresHeadersAndBlankLines() {
        val doc = MemoryFormat.MEMORY_HEADER + "\n" +
            MemoryFormat.factLine("2026-12-21", "First fact") + "\n" +
            "Some note that is not a fact\n" +
            MemoryFormat.factLine("2026-12-22", "Second fact") + "\n"
        val facts = MemoryFormat.listFacts(doc)
        assertEquals(2, facts.size)
        assertTrue(facts[0].contains("First fact"))
        assertTrue(facts[1].contains("Second fact"))
    }

    @Test
    fun clipLatestKeepsTheNewestText() {
        val text = "old " + "x".repeat(100) + " newest"
        val clipped = MemoryFormat.clipLatest(text, 20)
        assertTrue(clipped.startsWith("…[truncated]…"))
        assertTrue(clipped.endsWith("newest"))
        assertEquals("short", MemoryFormat.clipLatest("short", 20))
    }

    @Test
    fun searchIsCaseInsensitiveAndLimited() {
        val text = "wifi password note\nnothing here\nwifi again\nWIFI upper"
        val hits = MemoryFormat.searchLines(text, "wifi")
        assertEquals(3, hits.size)
        assertEquals(1, MemoryFormat.searchLines(text, "wifi", limit = 1).size)
        assertTrue(MemoryFormat.searchLines(text, "   ").isEmpty())
    }

    @Test
    fun promptLibraryHasCategoriesAndSearch() {
        assertTrue(PromptLibrary.categories.size >= 4)
        assertTrue(PromptLibrary.all().size >= 15)
        assertEquals(PromptLibrary.all().size, PromptLibrary.flat().size)
        val wifi = PromptLibrary.search("wi-fi")
        assertFalse(wifi.isEmpty())
        assertTrue(wifi.any { it.text.contains("Wi-Fi", ignoreCase = true) })
        // Blank query returns everything, and searching is case-insensitive.
        assertEquals(PromptLibrary.all().size, PromptLibrary.search("").size)
        assertEquals(PromptLibrary.search("WI-FI").size, PromptLibrary.search("wi-fi").size)
        assertTrue(PromptLibrary.search("this-phrase-does-not-exist").isEmpty())
    }
}
