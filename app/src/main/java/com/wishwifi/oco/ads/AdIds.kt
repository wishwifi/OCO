package com.wishwifi.oco.ads

import com.wishwifi.oco.BuildConfig

/**
 * AdMob unit IDs come from BuildConfig.
 *
 * By default they are Google's **official test IDs** so QA builds never send real impressions and
 * never touch the production account (this also protects the wishwifi.com AdSense/AdMob account
 * from invalid-traffic flags). Production IDs are injected from `local.properties` or GitHub
 * Secrets — see app/build.gradle.kts and docs/PLAY_STORE_CHECKLIST.md.
 */
object AdIds {
    val appId: String get() = BuildConfig.ADMOB_APP_ID
    val banner: String get() = BuildConfig.ADMOB_BANNER_ID
    val rewarded: String get() = BuildConfig.ADMOB_REWARDED_ID
    val usingTestIds: Boolean get() = BuildConfig.ADMOB_USING_TEST_IDS
}
