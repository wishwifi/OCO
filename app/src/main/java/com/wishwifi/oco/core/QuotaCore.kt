package com.wishwifi.oco.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Token quota policy for OCO.
 *
 * Free users get [BASE_DAILY_TOKENS] tokens every local calendar day. The allowance resets at
 * **local midnight** (the device's own time zone — not a hard-coded zone), and a user can top up
 * by voluntarily watching a rewarded ad ([REWARD_TOKENS] per ad, at most [MAX_REWARDS_PER_DAY]
 * top-ups per day, with a short cooldown between them).
 *
 * All functions in this file are pure Kotlin (no Android imports) so the rules are unit-tested.
 */
object QuotaPolicy {
    const val BASE_DAILY_TOKENS = 20_000
    const val REWARD_TOKENS = 10_000
    const val MAX_REWARDS_PER_DAY = 5
    const val REWARD_COOLDOWN_MS = 60_000L

    /** The zone whose midnight resets the daily allowance: always the device's current zone. */
    fun zone(): ZoneId = ZoneId.systemDefault()
}

/** Today's quota ledger. [day] is an ISO local date ("2026-12-22") in the device time zone. */
data class QuotaState(
    val day: String,
    val usedTokens: Int = 0,
    val bonusTokens: Int = 0,
    val rewardsToday: Int = 0,
    val lastRewardAt: Long = 0L,
) {
    val totalTokens: Int get() = QuotaPolicy.BASE_DAILY_TOKENS + bonusTokens
    val remainingTokens: Int get() = (totalTokens - usedTokens).coerceAtLeast(0)
    val usedRatio: Float get() = if (totalTokens <= 0) 1f else (usedTokens.toFloat() / totalTokens).coerceIn(0f, 1f)
    val isExhausted: Boolean get() = remainingTokens <= 0
    val canWatchReward: Boolean get() = rewardsToday < QuotaPolicy.MAX_REWARDS_PER_DAY
    val rewardsLeftToday: Int get() = (QuotaPolicy.MAX_REWARDS_PER_DAY - rewardsToday).coerceAtLeast(0)
}

enum class RewardReject { DAILY_LIMIT_REACHED, COOLDOWN }

object QuotaCore {

    fun localDate(now: Long, zone: ZoneId = QuotaPolicy.zone()): String =
        Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toString()

    fun zoneLabel(now: Long = System.currentTimeMillis(), zone: ZoneId = QuotaPolicy.zone()): String =
        Instant.ofEpochMilli(now).atZone(zone).format(DateTimeFormatter.ofPattern("zzz", Locale.getDefault()))

    /** Midnight rollover: a ledger from an earlier local day becomes a fresh allowance. */
    fun rollover(state: QuotaState, now: Long, zone: ZoneId = QuotaPolicy.zone()): QuotaState {
        val today = localDate(now, zone)
        return if (state.day == today) state else QuotaState(day = today)
    }

    fun empty(now: Long, zone: ZoneId = QuotaPolicy.zone()): QuotaState = QuotaState(day = localDate(now, zone))

    /** Deducts tokens actually used by a model call (input + output). */
    fun consume(state: QuotaState, tokens: Int, now: Long, zone: ZoneId = QuotaPolicy.zone()): QuotaState {
        val s = rollover(state, now, zone)
        if (tokens <= 0) return s
        return s.copy(usedTokens = s.usedTokens + tokens)
    }

    /** Why a reward cannot be granted right now, or null if it can. */
    fun rewardReject(state: QuotaState, now: Long): RewardReject? {
        if (state.rewardsToday >= QuotaPolicy.MAX_REWARDS_PER_DAY) return RewardReject.DAILY_LIMIT_REACHED
        if (state.lastRewardAt > 0 && now >= state.lastRewardAt &&
            now - state.lastRewardAt < QuotaPolicy.REWARD_COOLDOWN_MS
        ) {
            return RewardReject.COOLDOWN
        }
        return null
    }

    data class RewardResult(val state: QuotaState, val granted: Boolean, val reject: RewardReject? = null)

    /**
     * Grants a rewarded-ad top-up. Call this **only** from AdMob's `onUserEarnedReward` callback
     * (the ad was watched to the end); never from a button tap or ad-dismiss event.
     */
    fun grantReward(state: QuotaState, now: Long, zone: ZoneId = QuotaPolicy.zone()): RewardResult {
        val s = rollover(state, now, zone)
        rewardReject(s, now)?.let { return RewardResult(s, granted = false, reject = it) }
        return RewardResult(
            state = s.copy(
                bonusTokens = s.bonusTokens + QuotaPolicy.REWARD_TOKENS,
                rewardsToday = s.rewardsToday + 1,
                lastRewardAt = now,
            ),
            granted = true,
        )
    }

    /** Time until the next local midnight, when the allowance resets. */
    fun millisUntilReset(now: Long, zone: ZoneId = QuotaPolicy.zone()): Long {
        val zoned = Instant.ofEpochMilli(now).atZone(zone)
        val nextMidnight = zoned.toLocalDate().plusDays(1).atStartOfDay(zone)
        return (nextMidnight.toInstant().toEpochMilli() - now).coerceAtLeast(0)
    }
}

/** Formatting helpers shared by the HUD and tests. */
object QuotaText {
    fun number(n: Int): String = String.format(Locale.US, "%,d", n)

    fun formatDuration(millis: Long, minutesFmt: String, hoursFmt: String, hoursMinutesFmt: String): String {
        val totalMinutes = ((millis + 59_999) / 60_000).coerceAtLeast(0)
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        return when {
            h <= 0L -> String.format(Locale.US, minutesFmt, m.toInt())
            m == 0L -> String.format(Locale.US, hoursFmt, h.toInt())
            else -> String.format(Locale.US, hoursMinutesFmt, h.toInt(), m.toInt())
        }
    }
}
