package com.wishwifi.oco.ads

import android.app.Activity
import android.content.Context
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.OnUserEarnedRewardListener
import com.google.android.gms.ads.rewarded.RewardedAd
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Rewarded ad wrapper.
 *
 * Policy compliance (AdMob):
 *  - The ad is shown ONLY after the user taps the explicit opt-in button in the reward dialog
 *    ("Watch ad · +10,000") — never forced, never auto-played on launch.
 *  - Tokens are granted ONLY from AdMob's `OnUserEarnedRewardListener` callback (the ad was watched
 *    to the end). The dismiss event never grants tokens.
 *  - The reward is an in-app usage allowance (no cash, no transferable value) and the dialog states
 *    clearly that skipping the ad still resets the allowance at midnight.
 *  - Loads only after UMP consent is resolved (`ConsentManager.canRequestAds`).
 */
class RewardedAdManager(context: Context) {

    private val appContext = context.applicationContext

    @Volatile
    private var rewardedAd: RewardedAd? = null

    @Volatile
    private var loading = false

    @Volatile
    var lastLoadError: String? = null
        private set

    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    fun preload() {
        if (rewardedAd != null || loading) return
        if (!ConsentManager.canRequestAds(appContext)) return
        loading = true
        RewardedAd.load(
            appContext,
            AdIds.rewarded,
            AdRequest.Builder().build(),
            object : RewardedAdLoadCallback() {
                override fun onAdLoaded(ad: RewardedAd) {
                    loading = false
                    rewardedAd = ad
                    lastLoadError = null
                    _ready.value = true
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    loading = false
                    lastLoadError = adError.message
                    _ready.value = false
                }
            },
        )
    }

    /**
     * Shows the loaded rewarded ad (must be called from an Activity, on the main thread).
     *
     * @param onEarned called once, from AdMob's reward callback — grant the tokens here.
     * @param onDismissed called when the ad closes; [earned] tells whether the reward was earned.
     * @param onProblem called with "loading" when no ad is ready yet, or the ad error message.
     */
    fun show(
        activity: Activity,
        onEarned: () -> Unit,
        onDismissed: (earned: Boolean) -> Unit,
        onProblem: (String) -> Unit,
    ) {
        val ad = rewardedAd
        if (ad == null) {
            preload()
            onProblem("loading")
            return
        }
        rewardedAd = null
        _ready.value = false

        var earned = false
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                onDismissed(earned)
                preload()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                onProblem(adError.message ?: "failed to show")
                preload()
            }
        }
        ad.show(
            activity,
            OnUserEarnedRewardListener {
                if (!earned) {
                    earned = true
                    onEarned()
                }
            },
        )
    }
}
