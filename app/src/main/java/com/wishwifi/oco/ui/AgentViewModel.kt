package com.wishwifi.oco.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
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
import com.wishwifi.oco.data.DailyQuotaManager
import com.wishwifi.oco.data.MemoryStore
import com.wishwifi.oco.data.SettingsStore
import com.wishwifi.oco.llm.LlmProvider
import com.wishwifi.oco.llm.LlmProviderFactory
import com.wishwifi.oco.llm.ProviderKind
import com.wishwifi.oco.llm.ProviderSettings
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
)

/**
 * Holds OCO's UI state and runs the screen-agent loop:
 * read screen → ask LLM for JSON plan → safety gate → execute via accessibility service → repeat.
 */
class AgentViewModel(app: Application) : AndroidViewModel(app) {

    val quota = DailyQuotaManager(app)
    val settings = SettingsStore(app)
    private val memoryStore = MemoryStore(app)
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
        _ui.value = OcoUiState(
            messages = listOf(ChatMessage(nextId(), ChatRole.AGENT, str(R.string.welcome_message))),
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
        _ui.update { it.copy(messages = (it.messages + ChatMessage(nextId(), role, text)).takeLast(200)) }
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
        addMessage(ChatRole.USER, command)
        if (quota.state.value.isExhausted) {
            addMessage(ChatRole.SYSTEM, str(R.string.msg_quota_exhausted))
            _ui.update { it.copy(showRewardDialog = true) }
            return
        }
        val provider = LlmProviderFactory.create(settings.provider())
        if (provider == null) {
            addMessage(ChatRole.SYSTEM, str(R.string.msg_no_provider))
            return
        }
        if (!BuildConfig.ACCESSIBILITY_AUTOMATION_ENABLED) {
            // "play" flavor: the accessibility service is not declared in this build (see
            // app/src/play/AndroidManifest.xml). Say so clearly instead of silently doing nothing.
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
                    addMessage(ChatRole.SYSTEM, str(R.string.msg_llm_error, e.message ?: e.javaClass.simpleName))
                    break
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

    fun setTtsEnabled(enabled: Boolean) {
        settings.ttsEnabled = enabled
    }

    fun setConfirmSensitive(enabled: Boolean) {
        settings.confirmSensitive = enabled
    }

    fun testConnection(provider: ProviderSettings) {
        val llm = LlmProviderFactory.create(provider)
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
                onSuccess = { str(R.string.settings_test_ok, elapsed, it.text.take(60)) },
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
    }
}
