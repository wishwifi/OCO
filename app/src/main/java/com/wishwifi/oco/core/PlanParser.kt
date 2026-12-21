package com.wishwifi.oco.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** One model turn: what OCO says to the user plus the ordered list of screen actions to perform. */
data class AgentPlan(
    val say: String = "",
    val actions: List<AgentAction> = emptyList(),
    val parseError: String? = null,
) {
    val isDone: Boolean get() = actions.any { it.type == ActionType.DONE }
}

/**
 * Parses the strict-JSON plan the LLM is asked to emit:
 *
 * ```json
 * {"say": "Opening Settings.", "actions": [
 *   {"type": "tap", "node": 12, "summary": "Open Wi-Fi settings"},
 *   {"type": "wait", "ms": 500},
 *   {"type": "done", "text": "Done"}
 * ]}
 * ```
 *
 * Tolerant about code fences and surrounding prose; unknown action types are dropped.
 */
object PlanParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() && it != "null" }

    private fun JsonObject.int(key: String): Int? =
        (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }

    private fun JsonObject.long(key: String): Long? =
        (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }

    private fun JsonObject.numOrText(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    /** Strips ``` fences / prose and returns the outermost JSON object text, or null. */
    fun extractJsonObject(raw: String): String? {
        val noFence = raw.replace("```json", "", ignoreCase = true).replace("```", "")
        val start = noFence.indexOf('{')
        if (start < 0) return null
        val end = noFence.lastIndexOf('}')
        if (end <= start) return null
        return noFence.substring(start, end + 1)
    }

    fun parse(raw: String): AgentPlan {
        val text = extractJsonObject(raw)
            ?: return AgentPlan(parseError = "no JSON object found")
        return try {
            val root = json.parseToJsonElement(text) as? JsonObject
                ?: return AgentPlan(parseError = "response root is not an object")
            val say = root.str("say") ?: ""
            val array = (root["actions"] as? JsonArray) ?: JsonArray(emptyList())
            val actions = ArrayList<AgentAction>()
            for (element in array) {
                val obj = element as? JsonObject ?: continue
                toAction(obj)?.let { actions.add(it) }
            }
            AgentPlan(say = say, actions = actions)
        } catch (e: Exception) {
            AgentPlan(parseError = e.message ?: "malformed JSON")
        }
    }

    private fun toAction(o: JsonObject): AgentAction? {
        val type = when (o.str("type")?.lowercase()?.trim()) {
            "tap", "click" -> ActionType.TAP
            "type", "input", "set_text" -> ActionType.TYPE
            "scroll", "swipe" -> ActionType.SCROLL
            "back", "press_back" -> ActionType.BACK
            "home", "press_home" -> ActionType.HOME
            "open_app", "openapp", "launch", "open" -> ActionType.OPEN_APP
            "wait", "sleep", "delay" -> ActionType.WAIT
            "speak", "say" -> ActionType.SPEAK
            "done", "finish", "complete" -> ActionType.DONE
            else -> return null
        }
        return AgentAction(
            type = type,
            nodeId = o.int("node") ?: o.int("nodeId") ?: o.int("index"),
            text = o.str("text") ?: o.str("value"),
            direction = o.str("direction"),
            packageName = o.str("app") ?: o.str("package") ?: o.str("packageName"),
            ms = o.long("ms") ?: o.long("duration") ?: o.long("delay_ms"),
            summary = o.str("summary") ?: o.str("reason") ?: o.str("purpose"),
        )
    }
}
