package com.wishwifi.oco.core.coding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KiroSpecTemplatesTest {

    @Test
    fun featureSpecHasThreeDocumentsInOrder() {
        val docs = KiroSpecTemplates.documents(SpecKind.FEATURE, "Add dark mode")
        assertEquals(listOf("requirements.md", "design.md", "tasks.md"), docs.map { it.fileName })
        assertTrue(docs[0].content.startsWith("# Requirements — Add dark mode"))
        assertTrue(docs[0].content.contains("Acceptance Criteria"))
        assertTrue(docs[0].content.contains("THE SYSTEM SHALL"))
        assertTrue(docs[1].content.contains("requirements.md"))
        assertTrue(docs[2].content.contains("- [ ]"))
        assertTrue(docs[2].content.contains("requirements.md"))
    }

    @Test
    fun bugfixSpecStartsWithBugfixDocument() {
        val docs = KiroSpecTemplates.documents(SpecKind.BUGFIX, "Login button misaligned", "Tapping login does nothing on small screens")
        assertEquals(listOf("bugfix.md", "design.md", "tasks.md"), docs.map { it.fileName })
        assertTrue(docs[0].content.startsWith("# Bugfix Spec — Login button misaligned"))
        assertTrue(docs[0].content.contains("Steps to Reproduce"))
        assertTrue(docs[0].content.contains("Expected vs Actual"))
        assertTrue(docs[0].content.contains("Tapping login does nothing on small screens"))
        assertTrue(docs[1].content.contains("bugfix.md"))
    }

    @Test
    fun slugifyProducesASafeFolderName() {
        assertEquals("add-dark-mode", KiroSpecTemplates.slugify("Add dark mode!"))
        assertEquals("login-button-misaligned", KiroSpecTemplates.slugify("  Login   Button misaligned "))
        assertEquals("spec", KiroSpecTemplates.slugify("***"))
        assertEquals("fix", KiroSpecTemplates.slugify("Fix 타이틀"))
        assertEquals("fix", KiroSpecTemplates.slugify("Fix "))
    }

    @Test
    fun workflowPromptReferencesTheKiroSequence() {
        val prompt = KiroSpecTemplates.workflowPrompt(SpecKind.FEATURE, "Add dark mode", "Only for the settings screen")
        assertTrue(prompt.contains(".kiro/specs/add-dark-mode"))
        assertTrue(prompt.contains("requirements.md"))
        assertTrue(prompt.contains("design.md"))
        assertTrue(prompt.contains("tasks.md"))
        assertTrue(prompt.contains("PLAN mode first"))
        assertTrue(prompt.contains("Only for the settings screen"))

        val bugfix = KiroSpecTemplates.workflowPrompt(SpecKind.BUGFIX, "Crash on start")
        assertTrue(bugfix.contains("bugfix.md"))
        assertFalse(bugfix.contains("requirements.md"))
    }

    @Test
    fun buildRequestPromptCarriesGuidelines() {
        val prompt = KiroSpecTemplates.buildRequestPrompt("Fix the login button")
        assertTrue(prompt.contains("Fix the login button"))
        assertTrue(prompt.contains("BUILD mode"))
        assertTrue(prompt.contains("do not modify secrets", ignoreCase = true))
        assertTrue(prompt.contains("lint")
            || prompt.contains("tests"))
    }

    @Test
    fun hookExamplesCoverPreToolUseSaveAndCompletion() {
        assertEquals(3, KiroSpecTemplates.HOOK_EXAMPLES.size)
        val events = KiroSpecTemplates.HOOK_EXAMPLES.joinToString(" | ") { it.event }
        assertTrue(events.contains("PreToolUse"))
        assertTrue(events.contains("File save"))
        assertTrue(events.contains("Before task complete"))
        assertTrue(KiroSpecTemplates.HOOK_EXAMPLES[0].command.contains("rm -rf"))
    }
}
