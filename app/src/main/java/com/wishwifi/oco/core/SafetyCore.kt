package com.wishwifi.oco.core

/**
 * Safety model for OCO's screen actions — adapted from OpenPhoneUse's "the user is the gate" principle
 * (see NOTICE.md). Money, security, deletion, sending and changing settings must never happen silently:
 * OCO asks the user first, and password fields are always handed back to the user.
 */

/** What a step can do that may need the user's OK. Declared in order of severity. */
enum class RiskCategory { MONEY, SECURITY, DELETE, SEND, CHANGE }

/** An action the LLM asked OCO to perform on the phone. */
data class AgentAction(
    val type: ActionType,
    val nodeId: Int? = null,
    val text: String? = null,
    val direction: String? = null,
    val packageName: String? = null,
    val ms: Long? = null,
    val summary: String? = null,
)

enum class ActionType { TAP, TYPE, SCROLL, BACK, HOME, OPEN_APP, WAIT, SPEAK, DONE }

sealed class SafetyDecision {
    /** Execute right away. */
    data object Allow : SafetyDecision()

    /** Ask the user (Allow / Cancel) before executing. */
    data class Confirm(val category: RiskCategory, val summary: String) : SafetyDecision()

    /** Stop and ask the user to do this step themselves (e.g. type a password). */
    data class HandOffToUser(val reason: String) : SafetyDecision()
}

object SafetyPolicy {
    /** Categories that ALWAYS ask, whatever the settings say (the user's own guardrails). */
    val ALWAYS_CONFIRM: Set<RiskCategory> = setOf(RiskCategory.MONEY, RiskCategory.SECURITY, RiskCategory.DELETE)

    /**
     * Whether [category] asks the user. [confirmAll] is the "also ask before messages and setting
     * changes" setting (default ON). MONEY / SECURITY / DELETE always ask.
     */
    fun asks(category: RiskCategory, confirmAll: Boolean): Boolean =
        confirmAll || category in ALWAYS_CONFIRM
}

object SafetyCore {

    private val MONEY = words(
        "pay", "payment", "purchase", "buy", "checkout", "order", "transfer", "remit", "donate",
        "subscribe", "subscription", "billing", "withdraw", "top up", "top-up",
        "결제", "송금", "이체", "입금", "구매", "주문", "충전", "후원", "구독", "출금",
    )
    private val SECURITY = words(
        "password", "passcode", "pin", "lock screen", "screen lock", "encrypt", "two-factor", "2fa",
        "security", "permission", "sign out", "log out", "logout", "delete account", "factory reset",
        "비밀번호", "잠금", "보안", "권한", "로그아웃", "2단계", "암호",
    )
    private val DELETE = words(
        "delete", "remove", "erase", "clear all", "clear data", "uninstall", "wipe", "format", "reset",
        "삭제", "지우", "제거", "초기화", "비우",
    )
    private val SEND = words(
        "send", "post", "publish", "share", "reply", "submit", "tweet", "comment",
        "전송", "보내", "게시", "공유", "답장", "제출", "댓글",
    )
    private val CHANGE = words(
        "toggle", "turn on", "turn off", "enable", "disable", "settings", "setting", "change",
        "set ", "wi-fi", "wifi", "bluetooth", "airplane", "brightness", "volume", "ringtone",
        "wallpaper", "language", "changed",
        "켜기", "끄기", "설정", "변경", "와이파이", "블루투스", "밝기", "소리", "켜", "꺼",
    )

    private fun words(vararg list: String): List<String> = list.map { it.trim().lowercase() }

    private fun matches(haystack: String, keyword: String): Boolean {
        if (keyword.isEmpty()) return false
        val ascii = keyword.all { it.code < 128 }
        if (!ascii) return haystack.contains(keyword)
        // ASCII keywords: whole-word match (so "prepay" doesn't count as "pay", "set " matches "set").
        val trimmed = keyword.trim()
        val regex = Regex("(^|[^a-z0-9])" + Regex.escape(trimmed) + "([^a-z0-9]|$)")
        return regex.containsMatchIn(haystack)
    }

    private fun matchesAny(haystack: String, keywords: List<String>): Boolean =
        keywords.any { matches(haystack, it) }

    /** The most serious risk category of [action], or null when it can run without asking. */
    fun classify(action: AgentAction, targetLabel: String? = null): RiskCategory? {
        // Reading/observing/opening an app is never a risky action by itself.
        if (action.type == ActionType.SCROLL || action.type == ActionType.BACK || action.type == ActionType.HOME ||
            action.type == ActionType.WAIT || action.type == ActionType.SPEAK || action.type == ActionType.DONE ||
            action.type == ActionType.OPEN_APP
        ) return null

        val hay = listOfNotNull(action.summary, action.text, targetLabel)
            .joinToString(" ")
            .lowercase()
        if (hay.isBlank()) return null

        return when {
            matchesAny(hay, MONEY) -> RiskCategory.MONEY
            matchesAny(hay, SECURITY) -> RiskCategory.SECURITY
            matchesAny(hay, DELETE) -> RiskCategory.DELETE
            matchesAny(hay, SEND) -> RiskCategory.SEND
            matchesAny(hay, CHANGE) -> RiskCategory.CHANGE
            else -> null
        }
    }

    /**
     * The decision for one step.
     * - Typing into a password field is always handed to the user (OCO never types passwords).
     * - Otherwise the step's risk category decides Allow / Confirm using [SafetyPolicy].
     */
    fun evaluate(
        action: AgentAction,
        targetLabel: String? = null,
        targetIsPassword: Boolean = false,
        confirmAll: Boolean = true,
    ): SafetyDecision {
        if (action.type == ActionType.TYPE && targetIsPassword) {
            return SafetyDecision.HandOffToUser(targetLabel ?: "password")
        }
        val category = classify(action, targetLabel) ?: return SafetyDecision.Allow
        if (!SafetyPolicy.asks(category, confirmAll)) return SafetyDecision.Allow
        val summary = action.summary?.takeIf { it.isNotBlank() }
            ?: targetLabel?.takeIf { it.isNotBlank() }
            ?: defaultSummary(action)
        return SafetyDecision.Confirm(category, summary)
    }

    fun defaultSummary(action: AgentAction): String = when (action.type) {
        ActionType.TAP -> "Tap" + (action.nodeId?.let { " #$it" } ?: "")
        ActionType.TYPE -> "Type text" + (action.nodeId?.let { " into #$it" } ?: "")
        else -> action.type.name.lowercase()
    }
}
