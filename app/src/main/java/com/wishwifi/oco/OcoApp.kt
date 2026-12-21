package com.wishwifi.oco

import android.app.Application

/**
 * OCO application.
 *
 * Mobile Ads is initialized by Play Services from the manifest `APPLICATION_ID` meta-data
 * (injected from BuildConfig / local.properties). Ads are only *requested* after UMP consent
 * has been resolved in MainActivity — see `ads/ConsentManager.kt`.
 */
class OcoApp : Application()
