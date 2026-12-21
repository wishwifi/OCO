package com.wishwifi.oco.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanParserTest {

    @Test
    fun parsesAStrictJsonPlan() {
        val raw = """
            {"say":"Opening Settings.","actions":[
              {"type":"tap","node":12,"summary":"Open Wi-Fi settings"},
              {"type":"scroll","direction":"forward"},
              {"type":"wait","ms":600},
              {"type":"done","text":"Done"}
            ]}
        """.trimIndent()
        val plan = PlanParser.parse(raw)
        assertNull(plan.parseError)
        assertEquals("Opening Settings.", plan.say)
        assertEquals(4, plan.actions.size)
        assertTrue(plan.isDone)

        val tap = plan.actions[0]
        assertEquals(ActionType.TAP, tap.type)
        assertEquals(12, tap.nodeId)
        assertEquals("Open Wi-Fi settings", tap.summary)

        assertEquals(ActionType.SCROLL, plan.actions[1].type)
        assertEquals("forward", plan.actions[1].direction)
        assertEquals(ActionType.WAIT, plan.actions[2].type)
        assertEquals(600L, plan.actions[2].ms)
        assertEquals(ActionType.DONE, plan.actions[3].type)
        assertEquals("Done", plan.actions[3].text)
    }

    @Test
    fun toleratesCodeFencesAndSurroundingProse() {
        val raw = """
            Sure! Here is the plan:
            ```json
            {"say":"Hi","actions":[{"type":"open_app","app":"com.android.settings","summary":"Open Settings"},{"type":"type","node":"3","text":"hello","summary":"Type greeting"}]}
            ```
            Let me know.
        """.trimIndent()
        val plan = PlanParser.parse(raw)
        assertNull(plan.parseError)
        assertEquals(2, plan.actions.size)
        assertEquals(ActionType.OPEN_APP, plan.actions[0].type)
        assertEquals("com.android.settings", plan.actions[0].packageName)
        assertEquals(ActionType.TYPE, plan.actions[1].type)
        assertEquals(3, plan.actions[1].nodeId) // "3" accepted as a number too
        assertEquals("hello", plan.actions[1].text)
        assertFalse(plan.isDone)
    }

    @Test
    fun unknownActionTypesAreDroppedButValidOnesSurvive() {
        val raw = """{"say":"x","actions":[{"type":"teleport"},{"type":"back"},{"type":"finish"}]}"""
        val plan = PlanParser.parse(raw)
        assertNull(plan.parseError)
        assertEquals(2, plan.actions.size)
        assertEquals(ActionType.BACK, plan.actions[0].type)
        assertEquals(ActionType.DONE, plan.actions[1].type)
        assertTrue(plan.isDone)
    }

    @Test
    fun malformedOrMissingJsonReportsAnError() {
        assertNotNull(PlanParser.parse("I cannot do that").parseError)
        assertNotNull(PlanParser.parse("{\"say\": \"oops\"").parseError)
        assertNotNull(PlanParser.parse("[1,2,3]").parseError)
        assertTrue(PlanParser.parse("nonsense").actions.isEmpty())
    }

    @Test
    fun missingFieldsFallBackToDefaults() {
        val plan = PlanParser.parse("""{"actions":[{"type":"home"}]}""")
        assertNull(plan.parseError)
        assertEquals("", plan.say)
        assertEquals(1, plan.actions.size)
        assertNull(plan.actions[0].nodeId)
        assertNull(plan.actions[0].text)
        assertEquals(ActionType.HOME, plan.actions[0].type)
    }

    @Test
    fun extractsTheOutermostJsonObject() {
        val ex = PlanParser.extractJsonObject("prefix {\"a\":{\"b\":1}} suffix")
        assertEquals("{\"a\":{\"b\":1}}", ex)
        assertNull(PlanParser.extractJsonObject("no braces here"))
    }
}
