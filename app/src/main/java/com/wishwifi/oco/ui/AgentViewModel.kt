package com.wishwifi.oco.ui

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wishwifi.oco.BuildConfig
import com.wishwifi.oco.MainActivity
import com.wishwifi.oco.R
import com.wishwifi.oco.ads.ConsentManager
import com.wishwifi.oco.ads.RewardedAdManager
import com.wishwifi.oco.agent.AgentPrompt
import com.wishwifi.oco.core.coding.CodingMode
import com.wishwifi.oco.core.coding.KiroSpecTemplates
import com.wishwifi.oco.core.coding.OpenCodeClient
import com.wishwifi.oco.core.coding.OpenCodeConfig
import com.wishwifi.oco.core.coding.SpecKind
import com.wishwifi.oco.core.ActionType
import com.wishwifi.oco.core.AgentAction
import com.wishwifi.oco.core.LocalGovHandoff
import com.wishwifi.oco.core.LocalGovMatch
import com.wishwifi.oco.core.MemoryFormat
import com.wishwifi.oco.core.PlanParser
import com.wishwifi.oco.core.QuotaCore
import com.wishwifi.oco.core.QuotaPolicy
import com.wishwifi.oco.core.QuotaState
import com.wishwifi.oco.core.QuotaText
import com.wishwifi.oco.core.RewardReject
import com.wishwifi.oco.core.RiskCategory
import com.wishwifi.oco.core.SafetyCore
import com.wishwifi.oco.core.SafetyDecision
import com.wishwifi.oco.core.ScreenNode
import com.wishwifi.oco.core.ScreenSummary
import com.wishwifi.oco.core.quick.QuickIntent
import com.wishwifi.oco.core.quick.QuickIntentParser
import com.wishwifi.oco.data.ConversationStore
import com.wishwifi.oco.data.DailyQuotaManager
import com.wishwifi.oco.data.MemoryStore
import com.wishwifi.oco.data.SettingsStore
import com.wishwifi.oco.llm.LlmFailoverPolicy
import com.wishwifi.oco.llm.LlmProvider
import com.wishwifi.oco.llm.LlmProviderFactory
import com.wishwifi.oco.llm.ProviderKind
import com.wishwifi.oco.llm.ProviderSettings
import com.wishwifi.oco.quick.QuickIntentExecutor
import com.wishwifi.oco.service.AccessibilityUtil
import com.wishwifi.oco.service.OcoAccessibilityService
import com.wishwifi.oco.voice.SpeechInput
import com.wishwifi.oco.voice.TtsEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

enum class ChatRole { USER, AGENT, SYSTEM }

data class ChatMessage(val id: Long, val role: ChatRole, val text: String)

data class PendingConfirmation(val category: RiskCategory, val summary: String)

data class OcoUiState(
    val messages: List<ChatMessage> = emptyList(),
    val running: Boolean = false,
    val status: String = "",
    val pendingConfirmation: PendingConfirmation? = null,
    val showRewardDialog: Boolean = false,
    val notice: String? = null,
    /** Small label under the chat: which provider/model answered the last AI request. */
    val servedBy: String? = null,
    /** Local-government AI search hand-off card for the current question (official site only). */
    val handoff: LocalGovMatch? = null,
)

/**
 * Holds OCO's UI state and runs the screen-agent loop:
 * read screen → ask LLM for JSON plan → safety gate → execute via accessibility service → repeat.
 */
class AgentViewModel(app: Application) : AndroidViewModel(app) {

    val quota = DailyQuotaManager(app)
    val settings = SettingsStore(app)
    private val memoryStore = MemoryStore(app)
    private val chatStore = ConversationStore(app)
    private val quickExecutor = QuickIntentExecutor(app)
    private val tts = TtsEngine(app)
    val speech = SpeechInput(app)
    val rewardedAds = RewardedAdManager(app)

    private val _ui = MutableStateFlow(OcoUiState())
    val ui: StateFlow<OcoUiState> = _ui.asStateFlow()

    private val _accessibilityEnabled = MutableStateFlow(false)
    val accessibilityEnabled: StateFlow<Boolean> = _accessibilityEnabled.asStateFlow()

    private val _adsAllowed = MutableStateFlow(false)
    val adsAllowed: StateFlow<Boolean> = _adsAllowed.asStateFlow()

    private val _facts = MutableStateFlow<List<String>>(emptyList())
    val facts: StateFlow<List<String>> = _facts.asStateFlow()

    private val _notes = MutableStateFlow("")
    val notes: StateFlow<String> = _notes.asStateFlow()

    private val _testResult = MutableStateFlow<String?>(null)
    val testResult: StateFlow<String?> = _testResult.asStateFlow()

    private val _voiceResult = MutableStateFlow<String?>(null)
    val voiceResult: StateFlow<String?> = _voiceResult.asStateFlow()

    val voiceListening: StateFlow<Boolean> get() = speech.listening

    private var runJob: Job? = null
    private var confirmDeferred: CompletableDeferred<Boolean>? = null
    private var messageId = 0L

    init {
        // Restore the previous conversation from the on-device chat log (files/chats/).
        val restored = chatStore.load().mapNotNull { stored ->
            val role = runCatching { ChatRole.valueOf(stored.role) }.getOrNull() ?: return@mapNotNull null
            ChatMessage(nextId(), role, stored.text)
        }
        _ui.value = OcoUiState(
            messages = restored.ifEmpty {
                listOf(ChatMessage(nextId(), ChatRole.AGENT, str(R.string.welcome_message)))
            },
        )
        refreshAccessibility()
        refreshMemory()
        // Local-midnight rollover while the app stays open + refresh ad readiness.
        viewModelScope.launch {
            while (isActive) {
                quota.refresh()
                if (ConsentManager.canRequestAds(getApplication())) rewardedAds.preload()
                delay(20_000)
            }
        }
    }

    private fun str(@StringRes id: Int, vararg args: Any): String =
        getApplication<Application>().getString(id, *args)

    private fun nextId(): Long = ++messageId

    private fun addMessage(role: ChatRole, text: String) {
        if (text.isBlank()) return
        _ui.update { it.copy(messages = (it.messages + ChatMessage(nextId(), role, text)).takeLast(MAX_MESSAGES)) }
        // Persist to the on-device chat log (secrets are masked by ConversationFormat).
        runCatching { chatStore.append(role.name, text) }
    }

    /** "새 대화": archives the current chat and starts a fresh one. */
    fun newConversation() {
        if (_ui.value.running) return
        runCatching { chatStore.newConversation() }
        resetConversation(str(R.string.chat_new_done))
    }

    /** "대화 지우기": deletes every saved chat message from this device. */
    fun clearConversation() {
        if (_ui.value.running) return
        runCatching { chatStore.clearAll() }
        resetConversation(str(R.string.chat_cleared))
    }

    private fun resetConversation(notice: String) {
        messageId = 0
        _ui.update {
            it.copy(
                messages = listOf(ChatMessage(nextId(), ChatRole.AGENT, str(R.string.welcome_message))),
                handoff = null,
                servedBy = null,
            )
        }
        showNotice(notice)
    }

    // ------------------------------------------------------------------ local government AI search hand-off

    fun dismissHandoff() {
        _ui.update { it.copy(handoff = null) }
    }

    /** Opens the official city page in the browser — OCO never calls the city's internal API. */
    fun openHandoffSite(url: String) {
        val app = getApplication<Application>()
        try {
            app.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Throwable) {
            showNotice(str(R.string.gov_open_failed))
        }
    }

    /** Copies the user's question so they can paste it into the official AI search page. */
    fun copyHandoffQuestion() {
        val match = _ui.value.handoff ?: return
        val app = getApplication<Application>()
        val clipboard = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard == null) {
            showNotice(str(R.string.gov_open_failed))
            return
        }
        clipboard.setPrimaryClip(
            ClipData.newPlainText("OCO question", LocalGovHandoff.copyText(match.question)),
        )
        showNotice(str(R.string.gov_copied))
    }

    // ------------------------------------------------------------------ quick intents (official Android intents)

    private fun executeQuickIntent(intent: QuickIntent) {
        when (val outcome = quickExecutor.execute(intent)) {
            is QuickIntentExecutor.Outcome.Launched -> {
                val summary = quickSummary(intent, outcome.packageLabel)
                addMessage(ChatRole.AGENT, str(R.string.quick_done, summary))
                val needsConfirm = intent is QuickIntent.SetAlarm || intent is QuickIntent.SetTimer ||
                    intent is QuickIntent.Dial || intent is QuickIntent.SmsDraft ||
                    intent is QuickIntent.EmailDraft || intent is QuickIntent.CalendarEvent
                if (needsConfirm) addMessage(ChatRole.SYSTEM, str(R.string.quick_confirm_hint))
            }
            is QuickIntentExecutor.Outcome.Failed -> {
                addMessage(ChatRole.SYSTEM, str(R.string.quick_failed, quickSummary(intent, null)))
            }
        }
    }

    private fun quickSummary(intent: QuickIntent, packageLabel: String? = null): String = when (intent) {
        is QuickIntent.OpenApp -> str(R.string.quick_summary_open_app, packageLabel ?: intent.appName)
        is QuickIntent.SetAlarm -> str(
            R.string.quick_summary_alarm,
            String.format(Locale.US, "%02d:%02d", intent.hour, intent.minute),
        )
        is QuickIntent.SetTimer -> str(R.string.quick_summary_timer, formatDurationShort(intent.seconds))
        is QuickIntent.Dial -> str(R.string.quick_summary_dial, intent.number)
        is QuickIntent.SmsDraft -> str(
            R.string.quick_summary_sms,
            intent.recipient?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
        )
        is QuickIntent.EmailDraft -> str(
            R.string.quick_summary_email,
            intent.to?.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
        )
        is QuickIntent.MapSearch -> str(R.string.quick_summary_map, intent.query)
        is QuickIntent.CalendarEvent -> str(R.string.quick_summary_calendar, intent.title)
    }

    private fun formatDurationShort(seconds: Int): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return buildString {
            if (h > 0) append(str(R.string.time_hours, h))
            if (m > 0) append(if (isNotEmpty()) " " else "").append(str(R.string.time_minutes, m))
            if (s > 0 || isEmpty()) append(if (isNotEmpty()) " " else "").append(str(R.string.time_seconds, s))
        }
    }

    fun showNotice(text: String) {
        _ui.update { it.copy(notice = text) }
        viewModelScope.launch {
            delay(6000)
            _ui.update { if (it.notice == text) it.copy(notice = null) else it }
        }
    }

    fun dismissNotice() {
        _ui.update { it.copy(notice = null) }
    }

    fun refreshAccessibility() {
        _accessibilityEnabled.value = AccessibilityUtil.isEnabled(getApplication())
    }

    fun refreshMemory() {
        viewModelScope.launch(Dispatchers.IO) {
            _facts.value = memoryStore.listFacts()
            _notes.value = memoryStore.readRecentNotes()
        }
    }

    // ------------------------------------------------------------------ consent & ads

    /** Called from MainActivity once UMP consent has been resolved. */
    fun onConsentFinished() {
        val allowed = ConsentManager.canRequestAds(getApplication())
        _adsAllowed.value = allowed
        if (allowed) rewardedAds.preload()
    }

    fun onRewardButtonClicked() {
        val reject = QuotaCore.rewardReject(quota.state.value, System.currentTimeMillis())
        when (reject) {
            RewardReject.DAILY_LIMIT_REACHED -> showNotice(str(R.string.reward_limit_reached))
            RewardReject.COOLDOWN -> showNotice(str(R.string.reward_cooldown))
            null -> _ui.update { it.copy(showRewardDialog = true) }
        }
    }

    fun dismissRewardDialog() {
        _ui.update { it.copy(showRewardDialog = false) }
    }

    /** User opted in to watch a rewarded ad. Tokens are granted only by AdMob's reward callback. */
    fun watchRewardAd(activity: Activity) {
        _ui.update { it.copy(showRewardDialog = false) }
        if (QuotaCore.rewardReject(quota.state.value, System.currentTimeMillis()) != null) {
            showNotice(str(R.string.reward_dialog_later))
            return
        }
        rewardedAds.show(
            activity = activity,
            onEarned = {
                val result = quota.grantReward()
                if (result.granted) {
                    val msg = str(R.string.reward_granted, QuotaText.number(QuotaPolicy.REWARD_TOKENS))
                    showNotice(msg)
                    addMessage(ChatRole.SYSTEM, msg)
                } else {
                    showNotice(rewardRejectText(result.reject))
                }
            },
            onDismissed = { earned ->
                if (!earned) showNotice(str(R.string.reward_not_earned))
            },
            onProblem = { kind ->
                showNotice(
                    if (kind == "loading") str(R.string.reward_loading) else str(R.string.reward_load_failed),
                )
            },
        )
    }

    private fun rewardRejectText(reject: RewardReject?): String = when (reject) {
        RewardReject.DAILY_LIMIT_REACHED -> str(R.string.reward_limit_reached)
        else -> str(R.string.reward_cooldown)
    }

    // ------------------------------------------------------------------ agent loop

    fun sendCommand(raw: String) {
        val command = raw.trim()
        if (command.isEmpty() || _ui.value.running) return
        _ui.update { it.copy(handoff = null) }
        addMessage(ChatRole.USER, command)

        // 1) Quick actions through official Android intents (app open / alarm / timer / dialer /
        //    SMS·email draft / maps / calendar). Works in both flavors and costs no tokens.
        val quick = QuickIntentParser.parse(command)
        if (quick != null) {
            executeQuickIntent(quick)
            return
        }

        // 2) Local-government AI search: hand off to the official site (open + copy question).
        //    Never calls or scrapes the city's API.
        val govMatch = LocalGovHandoff.find(command)
        if (govMatch != null) {
            _ui.update { it.copy(handoff = govMatch) }
            addMessage(
                ChatRole.AGENT,
                str(R.string.gov_handoff_message, govMatch.entry.city, govMatch.entry.aiServiceName),
            )
            return
        }

        if (quota.state.value.isExhausted) {
            addMessage(ChatRole.SYSTEM, str(R.string.msg_quota_exhausted))
            _ui.update { it.copy(showRewardDialog = true) }
            return
        }
        // Primary provider + any backup keys the user saved (auto-failover on 429 / 5xx / timeout).
        val provider = LlmProviderFactory.createChain(settings.provider(), settings.fallbacks())
        if (provider == null) {
            addMessage(ChatRole.SYSTEM, str(R.string.msg_no_provider))
            return
        }
        if (!BuildConfig.ACCESSIBILITY_AUTOMATION_ENABLED) {
            // "play" flavor: the accessibility service is not declared in this build (see
            // app/src/play/AndroidManifest.xml). Quick actions, voice, memory, PC coding and the
            // local-government hand-off above all work; anything else gets a clear, positive
            // explanation of what this build can do instead of a silent no-op.
            addMessage(ChatRole.SYSTEM, str(R.string.msg_automation_unavailable_play))
            return
        }
        runJob = viewModelScope.launch { runAgent(command, provider) }
    }

    /** The always-available Stop button (top bar). Cancels the running loop immediately. */
    fun stop() {
        runJob?.cancel()
        speech.stop()
        tts.stop()
    }

    fun answerConfirmation(allow: Boolean) {
        confirmDeferred?.complete(allow)
    }

    /** Puts OCO's own window back on screen (e.g. to show a confirmation dialog or the final answer). */
    private fun bringAppToFront() {
        val app = getApplication<Application>()
        try {
            app.startActivity(
                Intent(app, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
            )
        } catch (_: Throwable) {
            // Some OEMs restrict background launches; the confirmation waits until the user returns.
        }
    }

    private suspend fun askConfirmation(category: RiskCategory, summary: String): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        confirmDeferred = deferred
        _ui.update { it.copy(pendingConfirmation = PendingConfirmation(category, summary)) }
        bringAppToFront()
        return try {
            deferred.await()
        } finally {
            confirmDeferred = null
            _ui.update { it.copy(pendingConfirmation = null) }
        }
    }

    private suspend fun runAgent(command: String, provider: LlmProvider) {
        _ui.update { it.copy(running = true, status = str(R.string.status_reading)) }
        addMessage(ChatRole.SYSTEM, str(R.string.msg_task_started, command))
        val history = ArrayList<String>()
        var steps = 0
        var usedTotal = 0
        try {
            while (currentCoroutineContext().isActive && steps < MAX_STEPS) {
                steps++
                if (quota.state.value.isExhausted) {
                    addMessage(ChatRole.SYSTEM, str(R.string.msg_quota_exhausted))
                    _ui.update { it.copy(showRewardDialog = true) }
                    break
                }
                val service = OcoAccessibilityService.instance
                if (service == null) {
                    addMessage(ChatRole.SYSTEM, str(R.string.msg_accessibility_off))
                    break
                }
                _ui.update { it.copy(status = str(R.string.status_reading)) }
                val nodes = withContext(Dispatchers.Main) {
                    runCatching { service.snapshot() }.getOrDefault(emptyList())
                }
                if (nodes.isEmpty()) {
                    addMessage(ChatRole.SYSTEM, str(R.string.msg_no_screen))
                }
                val screenText = ScreenSummary.render(nodes)
                val memoryContext = withContext(Dispatchers.IO) { memoryStore.buildPromptContext() }

                _ui.update { it.copy(status = str(R.string.status_thinking, steps, MAX_STEPS)) }
                val response = provider.complete(
                    AgentPrompt.systemPrompt(memoryContext),
                    AgentPrompt.userMessage(command, screenText, history),
                ).getOrElse { e ->
                    if (e is CancellationException) throw e
                    val detail = e.message ?: e.javaClass.simpleName
                    if (LlmFailoverPolicy.isRateLimited(e)) {
                        addMessage(ChatRole.SYSTEM, str(R.string.msg_llm_rate_limited, detail))
                    } else {
                        addMessage(ChatRole.SYSTEM, str(R.string.msg_llm_error, detail))
                    }
                    break
                }
                if (response.servedBy != null) {
                    _ui.update { it.copy(servedBy = response.servedBy) }
                    if (response.failedOverFrom.isNotEmpty()) {
                        addMessage(
                            ChatRole.SYSTEM,
                            str(
                                R.string.msg_failover_used,
                                response.servedBy,
                                response.failedOverFrom.joinToString(", "),
                            ),
                        )
                    }
                }
                usedTotal += response.totalTokens
                quota.consume(response.totalTokens)

                val plan = PlanParser.parse(response.text)
                if (plan.parseError != null) {
                    history.add("invalid JSON response: ${plan.parseError}")
                    addMessage(ChatRole.SYSTEM, str(R.string.msg_parse_error, plan.parseError))
                    continue
                }
                if (plan.say.isNotBlank()) {
                    addMessage(ChatRole.AGENT, plan.say)
                    if (settings.ttsEnabled) tts.speak(plan.say)
                }
                if (plan.actions.isEmpty()) {
                    addMessage(ChatRole.SYSTEM, str(R.string.msg_no_actions))
                    break
                }

                var stopRun = false
                for (action in plan.actions) {
                    if (!currentCoroutineContext().isActive) break
                    if (action.type == ActionType.DONE) {
                        stopRun = true
                        break
                    }
                    val node: ScreenNode? = action.nodeId?.let { nodes.getOrNull(it) }
                    val targetLabel = node?.label?.takeIf { it.isNotBlank() }
                    val decision = SafetyCore.evaluate(
                        action = action,
                        targetLabel = targetLabel,
                        targetIsPassword = node?.password == true,
                        confirmAll = settings.confirmSensitive,
                    )
                    when (decision) {
                        is SafetyDecision.Allow -> Unit
                        is SafetyDecision.HandOffToUser -> {
                            addMessage(ChatRole.SYSTEM, str(R.string.msg_password_handoff))
                            stopRun = true
                        }
                        is SafetyDecision.Confirm -> {
                            _ui.update { it.copy(status = str(R.string.status_waiting_confirm)) }
                            val allowed = askConfirmation(decision.category, decision.summary)
                            _ui.update { it.copy(status = str(R.string.status_running)) }
                            if (!allowed) {
                                addMessage(ChatRole.SYSTEM, str(R.string.msg_cancelled))
                                stopRun = true
                            }
                        }
                    }
                    if (stopRun) break

                    val ok = executeAction(service, action, node)
                    val nameRes = actionNameRes(action.type)
                    if (ok) {
                        addMessage(ChatRole.SYSTEM, str(R.string.msg_action_done, str(nameRes), action.summary ?: targetLabel ?: ""))
                    } else {
                        addMessage(ChatRole.SYSTEM, str(R.string.msg_action_failed, str(nameRes)))
                    }
                    history.add(
                        "${action.type.name.lowercase()}(node=${action.nodeId ?: "-"}, ${action.summary ?: ""}) → ${if (ok) "ok" else "failed"}",
                    )
                    val pause = if (action.type == ActionType.WAIT) {
                        (action.ms ?: ACTION_PAUSE_MS).coerceIn(100, 5000)
                    } else ACTION_PAUSE_MS
                    delay(pause)
                }
                if (stopRun) break
            }
            if (steps >= MAX_STEPS) addMessage(ChatRole.SYSTEM, str(R.string.msg_max_steps, MAX_STEPS))
        } catch (e: CancellationException) {
            addMessage(ChatRole.SYSTEM, str(R.string.msg_stopped))
            throw e
        } finally {
            if (usedTotal > 0) addMessage(ChatRole.SYSTEM, str(R.string.msg_quota_used, QuotaText.number(usedTotal)))
            _ui.update { it.copy(running = false, status = "", pendingConfirmation = null) }
            runJob = null
            bringAppToFront()
        }
    }

    private suspend fun executeAction(
        service: OcoAccessibilityService,
        action: AgentAction,
        node: ScreenNode?,
    ): Boolean = when (action.type) {
        ActionType.TAP -> node != null && withContext(Dispatchers.Main) { service.click(node) }
        ActionType.TYPE -> node != null && action.text != null &&
            withContext(Dispatchers.Main) { service.type(node, action.text) }
        ActionType.SCROLL -> withContext(Dispatchers.Main) {
            service.scroll(action.direction?.lowercase() != "backward")
        }
        ActionType.BACK -> withContext(Dispatchers.Main) { service.pressBack() }
        ActionType.HOME -> withContext(Dispatchers.Main) { service.pressHome() }
        ActionType.OPEN_APP -> {
            val pkg = action.packageName?.trim()
            if (pkg.isNullOrEmpty()) false else withContext(Dispatchers.Main) { service.openApp(pkg) }
        }
        ActionType.WAIT -> true
        ActionType.SPEAK -> {
            tts.speak(action.text ?: "")
            true
        }
        ActionType.DONE -> true
    }

    @StringRes
    private fun actionNameRes(type: ActionType): Int = when (type) {
        ActionType.TAP -> R.string.action_tap
        ActionType.TYPE -> R.string.action_type
        ActionType.SCROLL -> R.string.action_scroll
        ActionType.BACK -> R.string.action_back
        ActionType.HOME -> R.string.action_home
        ActionType.OPEN_APP -> R.string.action_open_app
        ActionType.WAIT -> R.string.action_wait
        ActionType.SPEAK -> R.string.action_speak
        ActionType.DONE -> R.string.action_done
    }

    // ------------------------------------------------------------------ memory

    fun addMemoryFact(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            memoryStore.appendFact(clean)
            refreshMemory()
            showNotice(str(R.string.memory_fact_added))
        }
    }

    fun deleteMemoryFact(factLine: String) {
        val needle = MemoryFormat.parseFact(factLine) ?: factLine
        viewModelScope.launch(Dispatchers.IO) {
            memoryStore.deleteFactContaining(needle)
            refreshMemory()
        }
    }

    // ------------------------------------------------------------------ settings

    fun saveProvider(provider: ProviderSettings) {
        settings.saveProvider(provider)
        _testResult.value = null
        showNotice(str(R.string.settings_saved))
    }

    /** Saves the optional backup API keys used for automatic failover. */
    fun saveFallbacks(groqKey: String, groqModel: String, openRouterKey: String, openRouterModel: String) {
        settings.saveFallbacks(
            ProviderSettings(kind = ProviderKind.GROQ, apiKey = groqKey, model = groqModel, baseUrl = ""),
            ProviderSettings(kind = ProviderKind.OPENROUTER, apiKey = openRouterKey, model = openRouterModel, baseUrl = ""),
        )
        showNotice(str(R.string.settings_saved))
    }

    fun setTtsEnabled(enabled: Boolean) {
        settings.ttsEnabled = enabled
    }

    fun setConfirmSensitive(enabled: Boolean) {
        settings.confirmSensitive = enabled
    }

    fun testConnection(provider: ProviderSettings) {
        val llm = LlmProviderFactory.createChain(provider, settings.fallbacks())
        if (llm == null) {
            _testResult.value = str(R.string.settings_test_fail, str(R.string.msg_no_provider))
            return
        }
        _testResult.value = str(R.string.settings_testing)
        viewModelScope.launch {
            val start = System.currentTimeMillis()
            val result = llm.complete(
                "You are a connectivity test. Reply with the single word OK.",
                "ping",
            )
            val elapsed = (System.currentTimeMillis() - start).toInt()
            _testResult.value = result.fold(
                onSuccess = { res ->
                    val suffix = res.servedBy?.let { " [$it]" } ?: ""
                    str(R.string.settings_test_ok, elapsed, res.text.take(60) + suffix)
                },
                onFailure = { str(R.string.settings_test_fail, it.message ?: "error") },
            )
        }
    }

    // ------------------------------------------------------------------ voice

    fun toggleVoiceInput() {
        speech.toggle(
            onResult = { text -> _voiceResult.value = text },
            onError = { code ->
                val msg = when (code) {
                    SpeechInput.ERROR_UNAVAILABLE -> str(R.string.voice_unavailable)
                    SpeechInput.ERROR_PERMISSION -> str(R.string.voice_permission_needed)
                    else -> str(R.string.voice_error, code)
                }
                showNotice(msg)
            },
        )
    }

    fun consumeVoiceResult() {
        _voiceResult.value = null
    }

    // ------------------------------------------------------------------ PC coding bridge (OpenCode)

    private val _coding = MutableStateFlow(CodingUiState(config = settings.coding()))
    val coding: StateFlow<CodingUiState> = _coding.asStateFlow()

    fun saveCodingConfig(config: OpenCodeConfig) {
        settings.saveCoding(config)
        _coding.update { it.copy(config = settings.coding()) }
        showNotice(str(R.string.settings_saved))
    }

    /** Checks that the PC-side OpenCode server answers (lists its sessions). */
    fun testCodingConnection(config: OpenCodeConfig) {
        settings.saveCoding(config)
        _coding.update {
            it.copy(
                config = settings.coding(),
                testing = true,
                connection = str(R.string.coding_status_testing),
            )
        }
        viewModelScope.launch {
            val result = OpenCodeClient(config).listSessions()
            _coding.update { st ->
                result.fold(
                    onSuccess = { sessions ->
                        st.copy(
                            testing = false,
                            sessions = sessions.size,
                            connection = str(R.string.coding_status_ok, sessions.size.toString()),
                        )
                    },
                    onFailure = { e ->
                        st.copy(
                            testing = false,
                            sessions = -1,
                            connection = str(R.string.coding_status_fail, e.message ?: "error"),
                        )
                    },
                )
            }
        }
    }

    /**
     * SafetyGate for PC coding: PLAN requests (read-only) go straight to OpenCode; BUILD requests
     * (which may edit code on the PC) are queued in [CodingUiState.pendingApproval] and are sent
     * only after the user taps Approve ([approveCoding]).
     */
    fun requestCodingChange(prompt: String, title: String? = null, specKind: SpecKind? = null) {
        val config = _coding.value.config
        if (!config.configured) {
            showNotice(str(R.string.coding_no_server))
            return
        }
        val clean = prompt.trim()
        if (clean.isEmpty()) return
        val kindLabel = when (specKind) {
            SpecKind.FEATURE -> "Kiro feature spec"
            SpecKind.BUGFIX -> "Kiro bugfix spec"
            null -> "Coding request"
        }
        val approval = CodingApproval(
            kind = kindLabel,
            summary = title?.takeIf { it.isNotBlank() } ?: clean.take(140),
            prompt = clean,
            mode = config.mode,
        )
        if (config.mode == CodingMode.PLAN) {
            sendCodingNow(config, approval)
        } else {
            _coding.update { it.copy(pendingApproval = approval) }
        }
    }

    /** "Generate spec": builds a Kiro-style workflow prompt (first file → design → tasks). */
    fun requestSpecWorkflow(kind: SpecKind, title: String, details: String = "") {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            showNotice(str(R.string.coding_spec_title_hint))
            return
        }
        val prompt = KiroSpecTemplates.workflowPrompt(kind, cleanTitle, details)
        requestCodingChange(prompt, title = cleanTitle, specKind = kind)
    }

    /** The user approved a Build request: send it to the OpenCode server (reuses the session). */
    fun approveCoding() {
        val pending = _coding.value.pendingApproval ?: return
        _coding.update { it.copy(pendingApproval = null) }
        sendCodingNow(_coding.value.config, pending)
    }

    fun rejectCoding() {
        _coding.update { it.copy(pendingApproval = null) }
        showNotice(str(R.string.coding_rejected))
    }

    private fun sendCodingNow(config: OpenCodeConfig, approval: CodingApproval) {
        _coding.update { it.copy(busy = true, lastOutcome = str(R.string.coding_busy), lastReply = "") }
        viewModelScope.launch {
            val client = OpenCodeClient(config)
            try {
                var sid = _coding.value.sessionId
                if (sid.isNullOrBlank()) {
                    val created = client.createSession("OCO · ${approval.summary.take(40)}").getOrElse { e ->
                        _coding.update {
                            it.copy(busy = false, lastOutcome = str(R.string.coding_status_fail, e.message ?: "error"))
                        }
                        return@launch
                    }
                    sid = created.id
                    _coding.update { it.copy(sessionId = sid) }
                }
                if (sid.isNullOrBlank()) {
                    _coding.update {
                        it.copy(busy = false, lastOutcome = str(R.string.coding_status_fail, "no session id"))
                    }
                    return@launch
                }
                val reply = client.sendMessage(sid, approval.prompt, approval.mode).getOrElse { e ->
                    _coding.update {
                        it.copy(busy = false, lastOutcome = str(R.string.coding_status_fail, e.message ?: "error"))
                    }
                    return@launch
                }
                _coding.update {
                    it.copy(
                        busy = false,
                        lastReply = reply.ifBlank { str(R.string.coding_empty_reply) },
                        lastOutcome = "",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _coding.update {
                    it.copy(busy = false, lastOutcome = str(R.string.coding_status_fail, e.message ?: "error"))
                }
            }
        }
    }

    /** \"/undo\" — asks OpenCode to revert the last change of the current session. */
    fun undoCoding() {
        val sid = _coding.value.sessionId
        if (sid.isNullOrBlank()) {
            showNotice(str(R.string.coding_session_none))
            return
        }
        _coding.update { it.copy(busy = true, lastOutcome = str(R.string.coding_busy)) }
        viewModelScope.launch {
            val result = OpenCodeClient(_coding.value.config).undo(sid)
            _coding.update { st ->
                result.fold(
                    onSuccess = { st.copy(busy = false, lastOutcome = str(R.string.coding_undo_done, it.take(120))) },
                    onFailure = { e -> st.copy(busy = false, lastOutcome = str(R.string.coding_status_fail, e.message ?: "error")) },
                )
            }
        }
    }

    fun abortCoding() {
        val sid = _coding.value.sessionId
        if (sid.isNullOrBlank()) {
            showNotice(str(R.string.coding_session_none))
            return
        }
        viewModelScope.launch {
            val result = OpenCodeClient(_coding.value.config).abort(sid)
            _coding.update { st ->
                result.fold(
                    onSuccess = { st.copy(lastOutcome = str(R.string.coding_abort_done, it)) },
                    onFailure = { e -> st.copy(lastOutcome = str(R.string.coding_status_fail, e.message ?: "error")) },
                )
            }
        }
    }

    fun startNewCodingSession() {
        _coding.update { it.copy(sessionId = null, lastReply = "") }
    }

    override fun onCleared() {
        runJob?.cancel()
        speech.release()
        tts.release()
        super.onCleared()
    }

    private companion object {
        const val MAX_STEPS = 10
        const val ACTION_PAUSE_MS = 500L
        const val MAX_MESSAGES = 200
    }
}
