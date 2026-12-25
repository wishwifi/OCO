package com.wishwifi.oco.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wishwifi.oco.BuildConfig
import com.wishwifi.oco.R
import com.wishwifi.oco.ads.AdIds
import com.wishwifi.oco.ads.ConsentManager
import com.wishwifi.oco.llm.ProviderKind
import com.wishwifi.oco.llm.ProviderSettings

@Composable
fun SettingsScreen(vm: AgentViewModel) {
    val context = LocalContext.current
    val activity = context as? Activity
    val saved = remember { vm.settings.provider() }
    val savedFallbacks = remember { vm.settings.fallbacks() }
    val savedGroq = savedFallbacks.firstOrNull { it.kind == ProviderKind.GROQ }
    val savedOpenRouter = savedFallbacks.firstOrNull { it.kind == ProviderKind.OPENROUTER }

    var kind by remember { mutableStateOf(saved.kind) }
    var apiKey by remember { mutableStateOf(saved.apiKey) }
    var model by remember { mutableStateOf(saved.model) }
    var baseUrl by remember { mutableStateOf(saved.baseUrl) }
    var groqKey by remember { mutableStateOf(savedGroq?.apiKey ?: "") }
    var groqModel by remember { mutableStateOf(savedGroq?.model ?: "") }
    var openRouterKey by remember { mutableStateOf(savedOpenRouter?.apiKey ?: "") }
    var openRouterModel by remember { mutableStateOf(savedOpenRouter?.model ?: "") }
    var ttsEnabled by remember { mutableStateOf(vm.settings.ttsEnabled) }
    var confirmAll by remember { mutableStateOf(vm.settings.confirmSensitive) }
    val testResult by vm.testResult.collectAsStateWithLifecycle()

    fun selectKind(option: ProviderKind) {
        val modelIsDefault = model.isBlank() || ProviderKind.entries.any { it.defaultModel == model }
        kind = option
        if (modelIsDefault) model = option.defaultModel
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
    ) {
        Text(
            stringResource(R.string.settings_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))

        Text(
            stringResource(R.string.settings_provider),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(4.dp))
        ProviderKind.entries.forEach { option ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selectKind(option) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = kind == option, onClick = { selectKind(option) })
                Text(option.displayName, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(8.dp))

        if (kind != ProviderKind.LOCAL) {
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.settings_api_key)) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            Text(
                stringResource(R.string.settings_api_key_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.settings_model)) },
                placeholder = { Text(kind.defaultModel) },
                singleLine = true,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.settings_base_url)) },
                placeholder = { Text(kind.defaultBaseUrl) },
                singleLine = true,
            )
            if (kind == ProviderKind.OPENAI_COMPATIBLE) {
                Text(
                    stringResource(R.string.settings_base_url_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    vm.saveProvider(ProviderSettings(kind, apiKey, model, baseUrl))
                }) {
                    Text(stringResource(R.string.settings_save))
                }
                OutlinedButton(onClick = {
                    vm.testConnection(ProviderSettings(kind, apiKey, model, baseUrl))
                }) {
                    Text(stringResource(R.string.settings_test))
                }
            }
            testResult?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            Text(
                stringResource(R.string.local_model_not_connected),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Button(onClick = { vm.saveProvider(ProviderSettings(kind, "", "", "")) }) {
                Text(stringResource(R.string.settings_save))
            }
        }

        // Backup free API keys — automatic failover on 429 / 5xx / timeout (LlmFallback).
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.settings_fallback_section),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            stringResource(R.string.settings_fallback_note),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = groqKey,
            onValueChange = { groqKey = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.settings_fallback_groq_key)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = groqModel,
            onValueChange = { groqModel = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.settings_fallback_model)) },
            placeholder = { Text(ProviderKind.GROQ.defaultModel) },
            singleLine = true,
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = openRouterKey,
            onValueChange = { openRouterKey = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.settings_fallback_openrouter_key)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = openRouterModel,
            onValueChange = { openRouterModel = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.settings_fallback_model)) },
            placeholder = { Text(ProviderKind.OPENROUTER.defaultModel) },
            singleLine = true,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            vm.saveFallbacks(groqKey, groqModel, openRouterKey, openRouterModel)
        }) {
            Text(stringResource(R.string.settings_save))
        }

        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.settings_confirm_note),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.settings_tts),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            Switch(
                checked = ttsEnabled,
                onCheckedChange = {
                    ttsEnabled = it
                    vm.setTtsEnabled(it)
                },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.settings_confirm_all),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            Switch(
                checked = confirmAll,
                onCheckedChange = {
                    confirmAll = it
                    vm.setConfirmSensitive(it)
                },
            )
        }

        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.settings_ads_section),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = if (AdIds.usingTestIds) {
                stringResource(R.string.settings_ads_test_mode)
            } else {
                stringResource(R.string.settings_ads_prod_mode)
            },
            style = MaterialTheme.typography.bodySmall,
        )
        if (ConsentManager.isPrivacyOptionsRequired(context)) {
            TextButton(onClick = {
                activity?.let { a -> ConsentManager.showPrivacyOptions(a) { vm.onConsentFinished() } }
            }) {
                Text(stringResource(R.string.settings_privacy_options))
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.settings_local_note),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(context.getString(R.string.settings_privacy_url))))
            }
        }) {
            Text(stringResource(R.string.settings_privacy_button))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.settings_version, BuildConfig.VERSION_NAME),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
    }
}
