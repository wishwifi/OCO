package com.wishwifi.oco

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import com.wishwifi.oco.ads.ConsentManager
import com.wishwifi.oco.ui.AgentViewModel
import com.wishwifi.oco.ui.OcoRoot
import com.wishwifi.oco.ui.theme.OcoTheme

class MainActivity : ComponentActivity() {

    private val vm: AgentViewModel by viewModels()

    private val audioPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.toggleVoiceInput() else vm.showNotice(getString(R.string.voice_permission_needed))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // UMP (GDPR/EEA consent) is resolved before any ad is requested.
        ConsentManager.requestConsent(this) { vm.onConsentFinished() }
        setContent {
            OcoTheme {
                OcoRoot(vm = vm, onVoiceClick = { requestVoice() })
            }
        }
    }

    private fun requestVoice() {
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) vm.toggleVoiceInput() else audioPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    override fun onResume() {
        super.onResume()
        vm.refreshAccessibility()
    }
}
