package com.wishwifi.oco.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform

/**
 * Google User Messaging Platform (UMP) — consent for ads in the EEA, UK and Switzerland (GDPR/ePrivacy).
 *
 * Flow (called from MainActivity.onCreate):
 *  1. `requestConsentInfoUpdate` fetches consent requirements for the user's region.
 *  2. `loadAndShowConsentFormIfRequired` shows Google's consent form when required (no-op elsewhere).
 *  3. Ads are requested only after the callback, and only when `canRequestAds()` is true.
 *
 * To go live in the EEA/UK, create a GDPR message in AdMob (Privacy & messaging → GDPR) and publish
 * it; the SDK then serves that form here. A "Privacy options" entry can be shown again from Settings
 * via [showPrivacyOptions] when [isPrivacyOptionsRequired] is true (see docs/PLAY_STORE_CHECKLIST.md).
 */
object ConsentManager {
    private const val TAG = "OcoConsent"

    fun requestConsent(activity: Activity, onFinished: (String?) -> Unit) {
        val params = ConsentRequestParameters.Builder().build()
        val info: ConsentInformation = UserMessagingPlatform.getConsentInformation(activity)
        info.requestConsentInfoUpdate(
            activity,
            params,
            ConsentInformation.OnConsentInfoUpdateSuccessListener {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                    if (formError != null) Log.w(TAG, "Consent form error: ${formError.message}")
                    onFinished(formError?.message)
                }
            },
            ConsentInformation.OnConsentInfoUpdateFailureListener { requestError ->
                Log.w(TAG, "Consent info update failed: ${requestError.message}")
                onFinished(requestError.message)
            },
        )
    }

    /** True when the app has completed the consent steps it needs and may request ads. */
    fun canRequestAds(context: Context): Boolean =
        runCatching { UserMessagingPlatform.getConsentInformation(context).canRequestAds() }.getOrDefault(false)

    fun isPrivacyOptionsRequired(context: Context): Boolean = runCatching {
        UserMessagingPlatform.getConsentInformation(context).privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }.getOrDefault(false)

    /** Re-opens the consent form ("Privacy & cookie settings") — required by Google for EEA users. */
    fun showPrivacyOptions(activity: Activity, onFinished: (String?) -> Unit = {}) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { formError -> onFinished(formError?.message) }
    }
}
