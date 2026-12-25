package com.wishwifi.oco.ui

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wishwifi.oco.R
import com.wishwifi.oco.ads.AdBannerPlaceholder
import com.wishwifi.oco.ads.AdBannerTopBar
import com.wishwifi.oco.core.LocalGovMatch
import com.wishwifi.oco.core.QuotaCore
import com.wishwifi.oco.core.QuotaPolicy
import com.wishwifi.oco.core.QuotaState
import com.wishwifi.oco.core.QuotaText
import com.wishwifi.oco.service.AccessibilityUtil
import kotlinx.coroutines.delay

/**
 * Root screen: AdMob banner pinned at the very top → quota HUD → tabs → current screen.
 */
@Composable
fun OcoRoot(vm: AgentViewModel, onVoiceClick: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity

    val ui by vm.ui.collectAsStateWithLifecycle()
    val quotaState by vm.quota.state.collectAsStateWithLifecycle()
    val accessibilityOn by vm.accessibilityEnabled.collectAsStateWithLifecycle()
    val adsAllowed by vm.adsAllowed.collectAsStateWithLifecycle()
    val facts by vm.facts.collectAsStateWithLifecycle()
    val notes by vm.notes.collectAsStateWithLifecycle()

    var tab by remember { mutableIntStateOf(0) }
    var prefill by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // 1) Slim banner ad at the very top (only after UMP consent is resolved).
        if (adsAllowed) AdBannerTopBar() else AdBannerPlaceholder()

        // 2) Daily token quota HUD + always-available Stop button while running.
        QuotaBar(
            state = quotaState,
            running = ui.running,
            onReward = vm::onRewardButtonClicked,
            onStop = vm::stop,
        )

        ui.notice?.let { NoticeBar(text = it, onDismiss = vm::dismissNotice) }

        // 3) Tabs
        TabSwitcher(current = tab, onSelect = { tab = it })

        Box(Modifier.weight(1f)) {
            when (tab) {
                0 -> AgentScreen(
                    vm = vm,
                    ui = ui,
                    accessibilityOn = accessibilityOn,
                    prefill = prefill,
                    onPrefillConsumed = { prefill = null },
                    onVoiceClick = onVoiceClick,
                    onMinimize = { activity?.moveTaskToBack(true) },
                )
                1 -> MemoryScreen(vm = vm, facts = facts, notes = notes)
                2 -> PromptsScreen(onUse = { text -> prefill = text; tab = 0 })
                3 -> CodingScreen(vm = vm)
                else -> SettingsScreen(vm = vm)
            }
        }
    }

    // 4) Dialogs
    if (ui.showRewardDialog) {
        RewardOptInDialog(
            state = quotaState,
            onWatch = { activity?.let { vm.watchRewardAd(it) } },
            onDismiss = vm::dismissRewardDialog,
        )
    }
    ui.pendingConfirmation?.let { confirmation ->
        SafetyConfirmDialog(
            confirmation = confirmation,
            onAllow = {
                vm.answerConfirmation(true)
                // Return to the app OCO was working on so it can perform the approved step.
                activity?.moveTaskToBack(true)
            },
            onDeny = { vm.answerConfirmation(false) },
        )
    }
}

@Composable
private fun QuotaBar(
    state: QuotaState,
    running: Boolean,
    onReward: () -> Unit,
    onStop: () -> Unit,
) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    val resetIn = remember(now, state.day) {
        QuotaText.formatDuration(
            QuotaCore.millisUntilReset(now),
            context.getString(R.string.time_minutes),
            context.getString(R.string.time_hours),
            context.getString(R.string.time_hours_minutes),
        )
    }
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(
                        R.string.quota_remaining,
                        QuotaText.number(state.remainingTokens),
                        QuotaText.number(state.totalTokens),
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (running) {
                    Button(
                        onClick = onStop,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = Color.White,
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Text("■ " + stringResource(R.string.stop_button))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { (1f - state.usedRatio).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = if (state.isExhausted) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surface,
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (state.isExhausted) stringResource(R.string.quota_exhausted_badge)
                        else stringResource(R.string.quota_resets_in, resetIn),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.isExhausted) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = stringResource(R.string.quota_reset_time, QuotaCore.zoneLabel()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = onReward,
                    enabled = state.canWatchReward,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (state.canWatchReward) {
                            stringResource(R.string.quota_reward_button, QuotaText.number(QuotaPolicy.REWARD_TOKENS))
                        } else {
                            stringResource(R.string.quota_reward_limit, state.rewardsToday, QuotaPolicy.MAX_REWARDS_PER_DAY)
                        },
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeBar(text: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.secondary,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onDismiss() },
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            color = MaterialTheme.colorScheme.onSecondary,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun TabSwitcher(current: Int, onSelect: (Int) -> Unit) {
    val titles = listOf(
        R.string.tab_agent,
        R.string.tab_memory,
        R.string.tab_prompts,
        R.string.coding_tab,
        R.string.tab_settings,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        titles.forEachIndexed { index, titleRes ->
            val selected = current == index
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(titleRes),
                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun AccessibilityCard(onEnableClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                stringResource(R.string.accessibility_card_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.accessibility_card_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onEnableClick) { Text(stringResource(R.string.accessibility_card_button)) }
        }
    }
}

@Composable
private fun MessageBubble(msg: ChatMessage) {
    val isUser = msg.role == ChatRole.USER
    val bg = when (msg.role) {
        ChatRole.USER -> MaterialTheme.colorScheme.primary
        ChatRole.AGENT -> MaterialTheme.colorScheme.surface
        ChatRole.SYSTEM -> MaterialTheme.colorScheme.surfaceVariant
    }
    val fg = when (msg.role) {
        ChatRole.USER -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
    ) {
        Surface(
            color = bg,
            shape = RoundedCornerShape(12.dp),
            tonalElevation = 1.dp,
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Text(
                text = msg.text,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = fg,
            )
        }
    }
}

@Composable
private fun AgentScreen(
    vm: AgentViewModel,
    ui: OcoUiState,
    accessibilityOn: Boolean,
    prefill: String?,
    onPrefillConsumed: () -> Unit,
    onVoiceClick: () -> Unit,
    onMinimize: () -> Unit,
) {
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var showDisclosure by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val voiceListening by vm.voiceListening.collectAsStateWithLifecycle()
    val voiceResult by vm.voiceResult.collectAsStateWithLifecycle()

    LaunchedEffect(prefill) {
        if (prefill != null) {
            input = prefill
            onPrefillConsumed()
        }
    }
    LaunchedEffect(voiceResult) {
        voiceResult?.let {
            input = it
            vm.consumeVoiceResult()
        }
    }
    LaunchedEffect(ui.messages.size) {
        if (ui.messages.isNotEmpty()) listState.animateScrollToItem(ui.messages.size - 1)
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp),
    ) {
        // "play" flavor ships without the accessibility service (see app/src/play/AndroidManifest.xml
        // and docs/PLAY_STORE_CHECKLIST.md), so there is nothing to enable here — the card would
        // otherwise promise a feature this build can't deliver.
        if (!accessibilityOn && com.wishwifi.oco.BuildConfig.ACCESSIBILITY_AUTOMATION_ENABLED) {
            AccessibilityCard(onEnableClick = { showDisclosure = true })
        }

        // Persistent on-device chat history: start a new conversation or delete everything saved.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = { vm.newConversation() },
                enabled = !ui.running && ui.messages.size > 1,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(stringResource(R.string.chat_new), style = MaterialTheme.typography.labelMedium)
            }
            TextButton(
                onClick = { showClearDialog = true },
                enabled = !ui.running && ui.messages.size > 1,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(
                    stringResource(R.string.chat_clear),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(ui.messages, key = { it.id }) { msg -> MessageBubble(msg) }
        }

        if (ui.running && ui.status.isNotBlank()) {
            Text(
                text = ui.status,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        // Small label: which provider/model answered the last AI request (after any failover).
        ui.servedBy?.let { model ->
            Text(
                text = stringResource(R.string.served_by_label, model),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Local-government AI search hand-off: open the official site + copy the question.
        ui.handoff?.let { match ->
            HandoffCard(
                match = match,
                onOpenSite = { vm.openHandoffSite(match.entry.aiSearchUrl) },
                onOpenHomepage = { vm.openHandoffSite(match.entry.homepageUrl) },
                onCopyQuestion = vm::copyHandoffQuestion,
                onDismiss = vm::dismissHandoff,
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text(stringResource(R.string.chat_input_hint)) },
                maxLines = 3,
                enabled = !ui.running,
            )
            Spacer(Modifier.width(6.dp))
            OutlinedButton(onClick = onVoiceClick, enabled = !ui.running) {
                Text(if (voiceListening) "●" else "🎤")
            }
            Spacer(Modifier.width(6.dp))
            Button(
                onClick = {
                    val text = input.trim()
                    if (text.isNotEmpty()) {
                        input = ""
                        vm.sendCommand(text)
                        // Step aside so OCO can see and act on the screen underneath.
                        if (vm.ui.value.running) onMinimize()
                    }
                },
                enabled = !ui.running && input.isNotBlank(),
            ) {
                Text(stringResource(R.string.send))
            }
        }
    }

    if (showDisclosure) {
        AccessibilityDisclosureDialog(
            onAgree = {
                showDisclosure = false
                AccessibilityUtil.openAccessibilitySettings(context)
            },
            onDecline = { showDisclosure = false },
        )
    }

    if (showClearDialog) {
        ClearConversationDialog(
            onConfirm = {
                showClearDialog = false
                vm.clearConversation()
            },
            onDismiss = { showClearDialog = false },
        )
    }
}

/**
 * Card shown when the user asks about a supported city: opens the city's official site and copies
 * the question to the clipboard. OCO never calls or scrapes the city's internal API.
 */
@Composable
private fun HandoffCard(
    match: LocalGovMatch,
    onOpenSite: () -> Unit,
    onOpenHomepage: () -> Unit,
    onCopyQuestion: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                text = match.entry.city + " · " + match.entry.aiServiceName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = match.entry.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.gov_question_label, match.question),
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = onOpenSite,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(stringResource(R.string.gov_open_site), style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = onCopyQuestion,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(stringResource(R.string.gov_copy_question), style = MaterialTheme.typography.labelMedium)
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (match.entry.homepageUrl != match.entry.aiSearchUrl) {
                    TextButton(
                        onClick = onOpenHomepage,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(stringResource(R.string.gov_open_homepage), style = MaterialTheme.typography.labelSmall)
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(stringResource(R.string.gov_dismiss), style = MaterialTheme.typography.labelSmall)
                }
            }
            Text(
                text = stringResource(R.string.gov_disclaimer),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
