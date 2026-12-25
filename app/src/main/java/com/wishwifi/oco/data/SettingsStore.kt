package com.wishwifi.oco.data

import android.content.Context
import com.wishwifi.oco.core.coding.CodingMode
import com.wishwifi.oco.core.coding.OpenCodeConfig
import com.wishwifi.oco.llm.ProviderKind
import com.wishwifi.oco.llm.ProviderSettings

/**
 * Local-only app settings. The user's API key never leaves the device except in requests to the
 * provider they selected (BYOK — bring your own key).
 */
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("oco_settings", Context.MODE_PRIVATE)

    fun provider(): ProviderSettings = ProviderSettings(
        kind = ProviderKind.fromId(prefs.getString(KEY_KIND, null)),
        apiKey = prefs.getString(KEY_API_KEY, "") ?: "",
        model = prefs.getString(KEY_MODEL, "") ?: "",
        baseUrl = prefs.getString(KEY_BASE_URL, "") ?: "",
    )

    fun saveProvider(s: ProviderSettings) {
        prefs.edit()
            .putString(KEY_KIND, s.kind.id)
            .putString(KEY_API_KEY, s.apiKey.trim())
            .putString(KEY_MODEL, s.model.trim())
            .putString(KEY_BASE_URL, s.baseUrl.trim())
            .apply()
    }

    /** Backup free API keys used when the main provider is rate-limited / errors (see LlmFallback). */
    fun fallbacks(): List<ProviderSettings> = listOf(
        ProviderSettings(
            kind = ProviderKind.GROQ,
            apiKey = prefs.getString(KEY_FB_GROQ_KEY, "") ?: "",
            model = prefs.getString(KEY_FB_GROQ_MODEL, "") ?: "",
            baseUrl = "",
        ),
        ProviderSettings(
            kind = ProviderKind.OPENROUTER,
            apiKey = prefs.getString(KEY_FB_OPENROUTER_KEY, "") ?: "",
            model = prefs.getString(KEY_FB_OPENROUTER_MODEL, "") ?: "",
            baseUrl = "",
        ),
    )

    fun saveFallbacks(groq: ProviderSettings, openRouter: ProviderSettings) {
        prefs.edit()
            .putString(KEY_FB_GROQ_KEY, groq.apiKey.trim())
            .putString(KEY_FB_GROQ_MODEL, groq.model.trim())
            .putString(KEY_FB_OPENROUTER_KEY, openRouter.apiKey.trim())
            .putString(KEY_FB_OPENROUTER_MODEL, openRouter.model.trim())
            .apply()
    }

    /** "Also ask before messages and setting changes" (MONEY/SECURITY/DELETE always ask regardless). */
    var confirmSensitive: Boolean
        get() = prefs.getBoolean(KEY_CONFIRM_ALL, true)
        set(value) = prefs.edit().putBoolean(KEY_CONFIRM_ALL, value).apply()

    var ttsEnabled: Boolean
        get() = prefs.getBoolean(KEY_TTS, false)
        set(value) = prefs.edit().putBoolean(KEY_TTS, value).apply()

    /** PC coding bridge (OpenCode server) settings — stored on device only. */
    fun coding(): OpenCodeConfig = OpenCodeConfig(
        baseUrl = prefs.getString(KEY_CODING_URL, "") ?: "",
        token = prefs.getString(KEY_CODING_TOKEN, "") ?: "",
        mode = if (prefs.getString(KEY_CODING_MODE, null) == CodingMode.BUILD.agent) CodingMode.BUILD else CodingMode.PLAN,
    )

    fun saveCoding(config: OpenCodeConfig) {
        prefs.edit()
            .putString(KEY_CODING_URL, config.normalizedUrl)
            .putString(KEY_CODING_TOKEN, config.token.trim())
            .putString(KEY_CODING_MODE, config.mode.agent)
            .apply()
    }

    private companion object {
        const val KEY_KIND = "provider_kind"
        const val KEY_API_KEY = "provider_api_key"
        const val KEY_MODEL = "provider_model"
        const val KEY_BASE_URL = "provider_base_url"
        const val KEY_CONFIRM_ALL = "confirm_sensitive"
        const val KEY_TTS = "tts_enabled"
        const val KEY_CODING_URL = "coding_server_url"
        const val KEY_CODING_TOKEN = "coding_token"
        const val KEY_CODING_MODE = "coding_mode"
        const val KEY_FB_GROQ_KEY = "fallback_groq_key"
        const val KEY_FB_GROQ_MODEL = "fallback_groq_model"
        const val KEY_FB_OPENROUTER_KEY = "fallback_openrouter_key"
        const val KEY_FB_OPENROUTER_MODEL = "fallback_openrouter_model"
    }
}
