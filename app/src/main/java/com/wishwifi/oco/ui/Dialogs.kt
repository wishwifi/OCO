package com.wishwifi.oco.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wishwifi.oco.R
import com.wishwifi.oco.core.QuotaPolicy
import com.wishwifi.oco.core.QuotaState
import com.wishwifi.oco.core.QuotaText
import com.wishwifi.oco.core.RiskCategory
import com.wishwifi.oco.core.coding.CodingMode

/**
 * Rewarded-ad opt-in dialog.
 * - Explains the exact bonus (+10,000 tokens), that watching is optional, and that the daily
 *   allowance resets at midnight even if the user skips the ad.
 * - No cash value, no "free money" language — AdMob rewarded-ad policy.
 */
@Composable
fun RewardOptInDialog(
    state: QuotaState,
    onWatch: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.reward_dialog_title)) },
        text = {
            Column {
                Text(
                    stringResource(R.string.reward_dialog_body, QuotaText.number(QuotaPolicy.REWARD_TOKENS)),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(
                        R.string.reward_dialog_footnote,
                        state.rewardsToday,
                        QuotaPolicy.MAX_REWARDS_PER_DAY,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(onClick = onWatch, enabled = state.canWatchReward) {
                Text(stringResource(R.string.reward_dialog_watch, QuotaText.number(QuotaPolicy.REWARD_TOKENS)))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.reward_dialog_later)) }
        },
    )
}

/** Safety gate dialog: shown before money / security / delete / send / change actions. */
@Composable
fun SafetyConfirmDialog(
    confirmation: PendingConfirmation,
    onAllow: () -> Unit,
    onDeny: () -> Unit,
) {
    val riskLabel = stringResource(riskLabelRes(confirmation.category))
    AlertDialog(
        onDismissRequest = onDeny,
        title = { Text(stringResource(R.string.confirm_dialog_title)) },
        text = { Text(stringResource(R.string.confirm_dialog_body, riskLabel, confirmation.summary)) },
        confirmButton = {
            Button(onClick = onAllow) { Text(stringResource(R.string.confirm_dialog_allow)) }
        },
        dismissButton = {
            TextButton(onClick = onDeny) { Text(stringResource(R.string.confirm_dialog_deny)) }
        },
    )
}

fun riskLabelRes(category: RiskCategory): Int = when (category) {
    RiskCategory.MONEY -> R.string.risk_money
    RiskCategory.SECURITY -> R.string.risk_security
    RiskCategory.DELETE -> R.string.risk_delete
    RiskCategory.SEND -> R.string.risk_send
    RiskCategory.CHANGE -> R.string.risk_change
}

/** Safety gate before a Build-mode request is sent to the PC's OpenCode server. */
@Composable
fun CodingApprovalDialog(
    approval: CodingApproval,
    onApprove: () -> Unit,
    onReject: () -> Unit,
) {
    val modeLabel = if (approval.mode == CodingMode.BUILD) {
        stringResource(R.string.coding_mode_build)
    } else {
        stringResource(R.string.coding_mode_plan)
    }
    AlertDialog(
        onDismissRequest = onReject,
        title = { Text(stringResource(R.string.coding_approval_title)) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    stringResource(
                        R.string.coding_approval_body,
                        approval.kind,
                        modeLabel,
                        approval.summary.take(400),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            Button(onClick = onApprove) { Text(stringResource(R.string.coding_approval_approve)) }
        },
        dismissButton = {
            TextButton(onClick = onReject) { Text(stringResource(R.string.coding_approval_reject)) }
        },
    )
}

/** Confirmation before “대화 지우기” deletes the saved chat history on this device. */
@Composable
fun ClearConversationDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_clear_title)) },
        text = { Text(stringResource(R.string.chat_clear_body)) },
        confirmButton = {
            Button(onClick = onConfirm) { Text(stringResource(R.string.chat_clear_confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.chat_clear_cancel)) }
        },
    )
}

/**
 * Accessibility service disclosure — shown BEFORE the user is sent to system accessibility
 * settings (Google Play policy for AccessibilityService usage).
 */
@Composable
fun AccessibilityDisclosureDialog(
    onAgree: () -> Unit,
    onDecline: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDecline,
        title = { Text(stringResource(R.string.accessibility_dialog_title)) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    stringResource(R.string.accessibility_dialog_body),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            Button(onClick = onAgree) { Text(stringResource(R.string.accessibility_dialog_agree)) }
        },
        dismissButton = {
            TextButton(onClick = onDecline) { Text(stringResource(R.string.accessibility_dialog_decline)) }
        },
    )
}
