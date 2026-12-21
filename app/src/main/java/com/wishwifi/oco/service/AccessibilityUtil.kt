package com.wishwifi.oco.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Helpers for checking and opening Android's accessibility settings. */
object AccessibilityUtil {

    /** True when OCO's accessibility service is enabled in system settings. */
    fun isEnabled(context: Context): Boolean {
        val component = ComponentName(context, OcoAccessibilityService::class.java)
        val full = component.flattenToString()
        val short = component.flattenToShortString()
        val enabled = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        } catch (_: Throwable) {
            null
        } ?: return false
        return enabled.split(':').any { it.equals(full, ignoreCase = true) || it.equals(short, ignoreCase = true) }
    }

    /** True when the system has the service bound right now (the process is alive). */
    fun isConnected(): Boolean = OcoAccessibilityService.instance != null

    /** Opens Settings → Accessibility (called only after the user agreed in AccessibilityDisclosureDialog). */
    fun openAccessibilitySettings(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Throwable) {
            // Some OEM builds hide this screen; the user can still reach it from system settings.
        }
    }
}
