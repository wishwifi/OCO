package com.wishwifi.oco.data

import android.content.Context
import com.wishwifi.oco.core.QuotaCore
import com.wishwifi.oco.core.QuotaState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persistent daily token quota.
 *
 * - Stored in private SharedPreferences (survives app restarts / reboots).
 * - Resets automatically at **local midnight** in the device's own time zone
 *   ([QuotaCore.rollover] uses `ZoneId.systemDefault()` — never a hard-coded zone), so OCO works the
 *   same for users in Seoul, New York, London or anywhere else.
 * - Bonus tokens are added ONLY from AdMob's `onUserEarnedReward` callback (see
 *   [com.wishwifi.oco.ads.RewardedAdManager]), never from a plain button tap.
 */
class DailyQuotaManager(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadAndRoll())
    val state: StateFlow<QuotaState> = _state.asStateFlow()

    private fun load(): QuotaState = QuotaState(
        day = prefs.getString(KEY_DAY, "") ?: "",
        usedTokens = prefs.getInt(KEY_USED, 0),
        bonusTokens = prefs.getInt(KEY_BONUS, 0),
        rewardsToday = prefs.getInt(KEY_REWARDS, 0),
        lastRewardAt = prefs.getLong(KEY_LAST_REWARD_AT, 0L),
    )

    private fun loadAndRoll(): QuotaState = QuotaCore.rollover(load(), clock())

    private fun persist(s: QuotaState) {
        prefs.edit()
            .putString(KEY_DAY, s.day)
            .putInt(KEY_USED, s.usedTokens)
            .putInt(KEY_BONUS, s.bonusTokens)
            .putInt(KEY_REWARDS, s.rewardsToday)
            .putLong(KEY_LAST_REWARD_AT, s.lastRewardAt)
            .apply()
    }

    /** Rolls the ledger over at local midnight if the day has changed. Cheap; call before reading. */
    @Synchronized
    fun refresh(): QuotaState {
        val next = QuotaCore.rollover(_state.value, clock())
        if (next != _state.value) {
            _state.value = next
            persist(next)
        }
        return next
    }

    /** Deducts tokens reported by a model response (input + output). */
    @Synchronized
    fun consume(tokens: Int): QuotaState {
        val next = QuotaCore.consume(_state.value, tokens, clock())
        _state.value = next
        persist(next)
        return next
    }

    /**
     * Adds a rewarded-ad top-up. The caller must be AdMob's earned-reward callback.
     * Returns the reward result so the UI can explain a rejection (daily limit / cooldown).
     */
    @Synchronized
    fun grantReward(): QuotaCore.RewardResult {
        val result = QuotaCore.grantReward(_state.value, clock())
        _state.value = result.state
        persist(result.state)
        return result
    }

    private companion object {
        const val PREFS_NAME = "oco_quota"
        const val KEY_DAY = "day"
        const val KEY_USED = "used_tokens"
        const val KEY_BONUS = "bonus_tokens"
        const val KEY_REWARDS = "rewards_today"
        const val KEY_LAST_REWARD_AT = "last_reward_at"
    }
}
