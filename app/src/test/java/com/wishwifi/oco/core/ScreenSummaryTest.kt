package com.wishwifi.oco.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenSummaryTest {

    private fun node(
        text: String? = null,
        desc: String? = null,
        hint: String? = null,
        cls: String? = "android.widget.Button",
        clickable: Boolean = false,
        editable: Boolean = false,
        scrollable: Boolean = false,
        password: Boolean = false,
        enabled: Boolean = true,
        bounds: ScreenRect = ScreenRect(100, 200, 300, 280),
        path: List<Int> = listOf(0, 1),
        viewId: String? = "com.example:id/primary_action",
    ) = ScreenNode(
        windowId = 7, path = path, className = cls, text = text, contentDescription = desc, hint = hint,
        viewId = viewId, bounds = bounds, clickable = clickable, editable = editable,
        scrollable = scrollable, password = password, enabled = enabled,
    )

    @Test
    fun rendersNumberedElementsWithClassLabelAttributesAndPosition() {
        val nodes = listOf(
            node(text = "Pay now", clickable = true),
            node(text = null, desc = "Settings", cls = "android.widget.ImageView", clickable = true, bounds = ScreenRect(0, 0, 96, 96), viewId = null),
            node(text = "", hint = "Search", cls = "android.widget.EditText", editable = true, bounds = ScreenRect(10, 100, 410, 160), viewId = null),
        )
        val out = ScreenSummary.render(nodes)
        assertTrue(out.startsWith("Screen elements"))
        assertTrue(out.contains("[0] Button \"Pay now\" (clickable) {primary_action} @200,240"))
        assertTrue(out.contains("[1] ImageView \"Settings\" (clickable) @48,48"))
        assertTrue(out.contains("[2] EditText \"Search\" (editable)"))
    }

    @Test
    fun marksPasswordScrollableAndDisabledAttributes() {
        val text = ScreenSummary.renderNode(
            5,
            node(text = "••••", cls = "android.widget.EditText", editable = true, password = true, clickable = true, scrollable = true, enabled = false),
        )
        assertTrue(text.startsWith("[5] EditText \"••••\""))
        assertTrue(text.contains("clickable"))
        assertTrue(text.contains("editable"))
        assertTrue(text.contains("scrollable"))
        assertTrue(text.contains("password"))
        assertTrue(text.contains("disabled"))
    }

    @Test
    fun emptySnapshotRendersNothing() {
        assertEquals("", ScreenSummary.render(emptyList()))
    }

    @Test
    fun longScreensAreCutAtTheBudget() {
        val nodes = (0 until 200).map { i ->
            node(text = "Row number $i with a fairly long label so the budget fills quickly", clickable = true, path = listOf(i))
        }
        val out = ScreenSummary.render(nodes, maxChars = 800)
        assertTrue(out.length < 1100)
        assertTrue(out.contains("more elements omitted"))
        assertTrue(out.contains("[0]"))
        assertFalse(out.contains("[199]"))
    }

    @Test
    fun labelFallsBackFromTextToDescriptionToHint() {
        assertEquals("Hello", node(text = "Hello", desc = "Desc", hint = "Hint").label)
        assertEquals("Desc", node(text = "  ", desc = "Desc", hint = "Hint").label)
        assertEquals("Hint", node(desc = null, hint = "Hint").label)
        assertEquals("", node().label)
        // Newlines in labels are flattened for the model's single-line listing.
        assertEquals("a b", node(text = "a\nb").label)
    }

    @Test
    fun shortClassNameHandlesNulls() {
        assertEquals("View", ScreenSummary.shortClassName(null))
        assertEquals("TextView", ScreenSummary.shortClassName("android.widget.TextView"))
        assertEquals("TextView", ScreenSummary.shortClassName("TextView"))
    }

    @Test
    fun rectHelpers() {
        val r = ScreenRect(10, 20, 110, 220)
        assertEquals(60, r.centerX)
        assertEquals(120, r.centerY)
        assertEquals(100, r.width)
        assertEquals(200, r.height)
        assertTrue(r.contains(60, 120))
        assertFalse(r.contains(500, 120))
    }
}
