package com.wishwifi.oco.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class QuotaCoreTest {

    private val seoul = ZoneId.of("Asia/Seoul")
    private val utc = ZoneId.of("UTC")

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int, zone: ZoneId = seoul): Long =
        ZonedDateTime.of(year, month, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    @Test
    fun freshDayHasBaseAllowance() {
        val s = QuotaCore.empty(at(2026, 12, 22, 9, 0))
        assertEquals(QuotaPolicy.BASE_DAILY_TOKENS, s.totalTokens)
        assertEquals(QuotaPolicy.BASE_DAILY_TOKENS, s.remainingTokens)
        assertEquals(0, s.rewardsToday)
        assertFalse(s.isExhausted)
        assertTrue(s.canWatchReward)
        assertEquals(0f, s.usedRatio, 0.0001f)
    }

    @Test
    fun consumeDeductsAndClampsRemainingAtZero() {
        val now = at(2026, 12, 22, 9, 0)
        var s = QuotaCore.empty(now)
        s = QuotaCore.consume(s, 1_500, now)
        assertEquals(18_500, s.remainingTokens)
        assertEquals(1_500, s.usedTokens)
        s = QuotaCore.consume(s, 50_000, now)
        assertEquals(0, s.remainingTokens)
        assertTrue(s.isExhausted)
        assertEquals(1f, s.usedRatio, 0.0001f)
        // Ignoring non-positive values keeps the ledger intact.
        assertEquals(s, QuotaCore.consume(s, 0, now))
        assertEquals(s, QuotaCore.consume(s, -10, now))
    }

    @Test
    fun rolloverResetsAtLocalMidnightInSeoul() {
        val before = at(2026, 12, 22, 23, 59)
        val after = at(2026, 12, 23, 0, 1)
        val used = QuotaCore.consume(QuotaCore.empty(before), 12_000, before)
        assertEquals(used, QuotaCore.rollover(used, before))

        val next = QuotaCore.rollover(used, after)
        assertEquals("2026-12-23", next.day)
        assertEquals(0, next.usedTokens)
        assertEquals(0, next.bonusTokens)
        assertEquals(QuotaPolicy.BASE_DAILY_TOKENS, next.remainingTokens)
    }

    @Test
    fun rolloverFollowsTheGivenDeviceZoneInsteadOfAFixedZone() {
        // 20:00 UTC on Dec 22 is already Dec 23 05:00 in Seoul.
        val t = at(2026, 12, 22, 20, 0, utc)
        val state = QuotaState(day = "2026-12-22", usedTokens = 5_000)
        assertEquals("2026-12-22", QuotaCore.rollover(state, t, utc).day)
        assertEquals(15_000, QuotaCore.rollover(state, t, utc).remainingTokens)
        assertEquals("2026-12-23", QuotaCore.rollover(state, t, seoul).day)
        assertEquals(20_000, QuotaCore.rollover(state, t, seoul).remainingTokens)
    }

    @Test
    fun rewardAddsTokensAndCountsTheTopUp() {
        val now = at(2026, 12, 22, 10, 0)
        val result = QuotaCore.grantReward(QuotaCore.empty(now), now)
        assertTrue(result.granted)
        assertNull(result.reject)
        assertEquals(30_000, result.state.totalTokens)
        assertEquals(30_000, result.state.remainingTokens)
        assertEquals(1, result.state.rewardsToday)
        assertEquals(now, result.state.lastRewardAt)
    }

    @Test
    fun rewardIsRejectedAfterTheDailyLimit() {
        val now = at(2026, 12, 22, 10, 0)
        var s = QuotaCore.empty(now)
        repeat(QuotaPolicy.MAX_REWARDS_PER_DAY) { i ->
            val t = now + i * (QuotaPolicy.REWARD_COOLDOWN_MS + 1_000)
            val r = QuotaCore.grantReward(s, t)
            assertTrue(r.granted)
            s = r.state
        }
        assertFalse(s.canWatchReward)
        assertEquals(0, s.rewardsLeftToday)
        val rejected = QuotaCore.grantReward(s, now + 1_000_000)
        assertFalse(rejected.granted)
        assertEquals(RewardReject.DAILY_LIMIT_REACHED, rejected.reject)
        assertEquals(s, rejected.state)
        assertEquals(QuotaPolicy.BASE_DAILY_TOKENS + QuotaPolicy.MAX_REWARDS_PER_DAY * QuotaPolicy.REWARD_TOKENS, s.totalTokens)
    }

    @Test
    fun rewardRespectsTheCooldown() {
        val now = at(2026, 12, 22, 10, 0)
        val first = QuotaCore.grantReward(QuotaCore.empty(now), now).state
        val tooSoon = QuotaCore.grantReward(first, now + 5_000)
        assertFalse(tooSoon.granted)
        assertEquals(RewardReject.COOLDOWN, tooSoon.reject)
        assertEquals(first, tooSoon.state)

        val later = QuotaCore.grantReward(first, now + QuotaPolicy.REWARD_COOLDOWN_MS)
        assertTrue(later.granted)
        assertEquals(2, later.state.rewardsToday)
    }

    @Test
    fun rewardAfterMidnightStartsAFreshDailyCount() {
        val day1 = at(2026, 12, 22, 23, 30)
        var s = QuotaCore.empty(day1)
        repeat(QuotaPolicy.MAX_REWARDS_PER_DAY) { i ->
            s = QuotaCore.grantReward(s, day1 + i * (QuotaPolicy.REWARD_COOLDOWN_MS + 1_000)).state
        }
        assertFalse(s.canWatchReward)

        val day2 = at(2026, 12, 23, 0, 5)
        val fresh = QuotaCore.rollover(s, day2)
        assertEquals("2026-12-23", fresh.day)
        assertEquals(0, fresh.rewardsToday)
        assertTrue(fresh.canWatchReward)
        val r = QuotaCore.grantReward(s, day2)
        assertTrue(r.granted)
        assertEquals(1, r.state.rewardsToday)
        assertEquals(30_000, r.state.totalTokens)
    }

    @Test
    fun millisUntilResetCountsDownToLocalMidnight() {
        val now = at(2026, 12, 22, 23, 0, seoul)
        assertEquals(3_600_000L, QuotaCore.millisUntilReset(now, seoul))
        val noon = at(2026, 12, 22, 12, 0, utc)
        assertEquals(12 * 3_600_000L, QuotaCore.millisUntilReset(noon, utc))
    }

    @Test
    fun durationAndNumberFormatting() {
        val minutes = "%1\$d min"
        val hours = "%1\$d h"
        val both = "%1\$d h %2\$d min"
        assertEquals("45 min", QuotaText.formatDuration(45 * 60_000L, minutes, hours, both))
        assertEquals("2 h", QuotaText.formatDuration(120 * 60_000L, minutes, hours, both))
        assertEquals("2 h 5 min", QuotaText.formatDuration(125 * 60_000L, minutes, hours, both))
        // Rounds partial minutes up, like a countdown should.
        assertEquals("1 min", QuotaText.formatDuration(1_000L, minutes, hours, both))
        assertEquals("20,000", QuotaText.number(20_000))
        assertEquals("0", QuotaText.number(0))
    }
}
