package com.wishwifi.oco.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wishwifi.oco.R
import com.wishwifi.oco.core.coding.CodingMode
import com.wishwifi.oco.core.coding.KiroSpecTemplates
import com.wishwifi.oco.core.coding.OpenCodeConfig
import com.wishwifi.oco.core.coding.SpecKind

/**
 * "Coding (PC)" tab: OCO's bridge to an OpenCode server on the user's PC.
 * - Server URL / token, Plan (read-only) vs Build (edits code) mode.
 * - Kiro-style spec workflow (requirements/bugfix → design → tasks).
 * - Every Build request goes through an approval dialog; Undo sends /undo.
 */
@Composable
fun CodingScreen(vm: AgentViewModel) {
    val coding by vm.coding.collectAsStateWithLifecycle()

    var serverUrl by remember { mutableStateOf(coding.config.baseUrl) }
    var token by remember { mutableStateOf(coding.config.token) }
    var mode by remember { mutableStateOf(coding.config.mode) }
    var specKind by remember { mutableStateOf(SpecKind.FEATURE) }
    var specTitle by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
    ) {
        Text(
            stringResource(R.string.coding_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            stringResource(R.string.coding_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = serverUrl,
            onValueChange = { serverUrl = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.coding_server_url)) },
            placeholder = { Text(stringResource(R.string.coding_server_url_placeholder)) },
            singleLine = true,
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.coding_token)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
        )
        Spacer(Modifier.height(8.dp))

        Text(
            stringResource(R.string.coding_mode),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeChip(
                selected = mode == CodingMode.PLAN,
                text = stringResource(R.string.coding_mode_plan),
                onClick = { mode = CodingMode.PLAN },
            )
            ModeChip(
                selected = mode == CodingMode.BUILD,
                text = stringResource(R.string.coding_mode_build),
                onClick = { mode = CodingMode.BUILD },
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.saveCodingConfig(OpenCodeConfig(serverUrl, token, mode)) }) {
                Text(stringResource(R.string.coding_save))
            }
            OutlinedButton(
                onClick = { vm.testCodingConnection(OpenCodeConfig(serverUrl, token, mode)) },
                enabled = !coding.testing,
            ) {
                Text(stringResource(R.string.coding_test))
            }
        }
        if (coding.connection.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                coding.connection,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.coding_safety_note),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(
                R.string.coding_session,
                coding.sessionId ?: stringResource(R.string.coding_session_none),
            ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))

        // Kiro-style spec workflow
        Text(
            stringResource(R.string.coding_spec_section),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            stringResource(R.string.coding_spec_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ModeChip(
                selected = specKind == SpecKind.FEATURE,
                text = stringResource(R.string.coding_spec_feature),
                onClick = { specKind = SpecKind.FEATURE },
            )
            ModeChip(
                selected = specKind == SpecKind.BUGFIX,
                text = stringResource(R.string.coding_spec_bugfix),
                onClick = { specKind = SpecKind.BUGFIX },
            )
        }
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = specTitle,
            onValueChange = { specTitle = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.coding_spec_title_hint)) },
            singleLine = true,
        )
        Spacer(Modifier.height(6.dp))
        Button(
            onClick = { vm.requestSpecWorkflow(specKind, specTitle) },
            enabled = !coding.busy,
        ) {
            Text(stringResource(R.string.coding_spec_run))
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))

        // Free-form request
        Text(
            stringResource(R.string.coding_prompt_section),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.coding_prompt_hint)) },
            maxLines = 4,
        )
        Spacer(Modifier.height(6.dp))
        Button(
            onClick = {
                val text = prompt.trim()
                if (text.isNotEmpty()) {
                    val full = if (mode == CodingMode.BUILD) KiroSpecTemplates.buildRequestPrompt(text) else text
                    vm.requestCodingChange(full, title = text)
                    prompt = ""
                }
            },
            enabled = !coding.busy && prompt.isNotBlank(),
        ) {
            Text(stringResource(R.string.coding_send))
        }

        if (coding.lastOutcome.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                coding.lastOutcome,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedButton(onClick = vm::undoCoding, enabled = !coding.busy) {
                Text(stringResource(R.string.coding_undo))
            }
            OutlinedButton(onClick = vm::abortCoding, enabled = !coding.busy) {
                Text(stringResource(R.string.coding_abort))
            }
            TextButton(onClick = vm::startNewCodingSession) {
                Text(stringResource(R.string.coding_new_session))
            }
        }

        if (coding.lastReply.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.coding_result_header),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(4.dp))
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    coding.lastReply.take(6000),
                    modifier = Modifier.padding(10.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Text(
            stringResource(R.string.coding_hooks_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            stringResource(R.string.coding_hooks_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.coding_not_affiliated),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
    }

    coding.pendingApproval?.let { approval ->
        CodingApprovalDialog(
            approval = approval,
            onApprove = vm::approveCoding,
            onReject = vm::rejectCoding,
        )
    }
}

@Composable
private fun ModeChip(selected: Boolean, text: String, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(text, color = fg, style = MaterialTheme.typography.labelMedium)
    }
}
