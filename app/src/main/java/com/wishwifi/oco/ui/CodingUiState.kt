package com.wishwifi.oco.ui

import com.wishwifi.oco.core.coding.CodingMode
import com.wishwifi.oco.core.coding.OpenCodeConfig

/** A PC code change waiting for the user's explicit approval (SafetyGate for Build mode). */
data class CodingApproval(
    val kind: String,
    val summary: String,
    val prompt: String,
    val mode: CodingMode,
)

/** State of the "Coding (PC)" tab — bridge to an OpenCode server on the user's PC. */
data class CodingUiState(
    val config: OpenCodeConfig = OpenCodeConfig(),
    val connection: String = "",
    val testing: Boolean = false,
    val busy: Boolean = false,
    val sessions: Int = -1,
    val sessionId: String? = null,
    val lastReply: String = "",
    val pendingApproval: CodingApproval? = null,
    val lastOutcome: String = "",
)
