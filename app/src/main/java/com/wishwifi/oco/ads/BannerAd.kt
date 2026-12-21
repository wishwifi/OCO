package com.wishwifi.oco.ads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView

/**
 * The slim AdMob banner pinned at the very top of the app (the "banner right under the status bar"
 * layout the user asked for). Uses an anchored adaptive banner (~50–60dp tall).
 *
 * Never covers content, never overlaps interactive controls, and has no "click here" nudges —
 * AdMob policy forbids incentivised or accidental banner clicks.
 */
@Composable
fun AdBannerTopBar(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val widthDp = LocalConfiguration.current.screenWidthDp
    Surface(modifier = modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            AndroidView(
                modifier = Modifier.fillMaxWidth(),
                factory = { ctx ->
                    AdView(ctx).apply {
                        adUnitId = AdIds.banner
                        setAdSize(
                            runCatching {
                                AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(ctx, widthDp)
                            }.getOrNull() ?: AdSize.BANNER,
                        )
                        loadAd(AdRequest.Builder().build())
                    }
                },
                onRelease = { view ->
                    runCatching { view.destroy() }
                },
            )
        }
    }
}

/** Placeholder kept while UMP consent is being resolved, so the layout doesn't jump. */
@Composable
fun AdBannerPlaceholder(modifier: Modifier = Modifier) {
    Surface(modifier = modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp),
        )
    }
}
