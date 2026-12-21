package com.wishwifi.oco.core

/** Screen-space rectangle in pixels (pure Kotlin so screen summaries can be unit-tested). */
data class ScreenRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val width: Int get() = right - left
    val height: Int get() = bottom - top
    fun contains(x: Int, y: Int): Boolean = x in left..right && y in top..bottom
}

/**
 * One readable element of the current screen, captured from the accessibility tree
 * (simplified from OpenPhoneUse's UiNode model — see NOTICE.md).
 * [windowId] + [path] let the service re-find the live node when performing the action.
 */
data class ScreenNode(
    val windowId: Int,
    val path: List<Int>,
    val className: String?,
    val text: String?,
    val contentDescription: String?,
    val hint: String?,
    val viewId: String?,
    val bounds: ScreenRect,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val password: Boolean,
    val enabled: Boolean,
) {
    /** What the element is called, for the model and for confirmation prompts. */
    val label: String
        get() = listOfNotNull(text, contentDescription, hint)
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            .orEmpty()
            .replace('\n', ' ')
            .take(120)
}

/**
 * Turns a snapshot of screen nodes into the numbered text the LLM sees.
 * The number in brackets is the node's index in the snapshot list — the same number the
 * model puts into `"node"` for tap/type actions.
 */
object ScreenSummary {

    const val DEFAULT_MAX_CHARS = 6000

    fun render(nodes: List<ScreenNode>, maxChars: Int = DEFAULT_MAX_CHARS): String = buildString {
        if (nodes.isEmpty()) return@buildString
        append("Screen elements (format: [id] Class \"label\" (attributes) @x,y):\n")
        for ((i, n) in nodes.withIndex()) {
            val line = renderNode(i, n)
            if (length + line.length + 1 > maxChars) {
                append("… (").append(nodes.size - i).append(" more elements omitted)\n")
                break
            }
            append(line).append('\n')
        }
    }

    fun renderNode(index: Int, n: ScreenNode): String {
        val cls = shortClassName(n.className)
        val attrs = buildList {
            if (n.clickable) add("clickable")
            if (n.editable) add("editable")
            if (n.scrollable) add("scrollable")
            if (n.password) add("password")
            if (!n.enabled) add("disabled")
        }.joinToString(",")
        val attrPart = if (attrs.isEmpty()) "" else " ($attrs)"
        val idPart = n.viewId?.substringAfterLast('/')?.takeIf { it.isNotBlank() }?.let { " {$it}" } ?: ""
        return "[$index] $cls \"${n.label}\"$attrPart$idPart @${n.bounds.centerX},${n.bounds.centerY}"
    }

    fun shortClassName(className: String?): String =
        className?.substringAfterLast('.')?.takeIf { it.isNotBlank() } ?: "View"
}
