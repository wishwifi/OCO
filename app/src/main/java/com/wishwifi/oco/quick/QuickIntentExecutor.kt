package com.wishwifi.oco.quick

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.wishwifi.oco.core.quick.AppCatalog
import com.wishwifi.oco.core.quick.QuickIntent
import com.wishwifi.oco.core.quick.QuickIntentActions
import com.wishwifi.oco.core.quick.QuickIntentKinds
import com.wishwifi.oco.core.quick.QuickIntentSpec
import com.wishwifi.oco.core.quick.toSpec

/**
 * Executes [QuickIntent]s using only official Android intents (no accessibility service, no
 * automation APIs). Used by both the `play` and `full` flavors.
 *
 * Safety rules baked in:
 * - [QuickIntent.Dial] uses `ACTION_DIAL` (pre-fills the dialer) — never `ACTION_CALL`.
 * - [QuickIntent.SmsDraft] / [QuickIntent.EmailDraft] use `ACTION_SENDTO` — an editable draft the
 *   user must send themselves.
 * - Alarm / timer / calendar open the system editor (`EXTRA_SKIP_UI=false`).
 */
class QuickIntentExecutor(private val context: Context) {

    sealed class Outcome {
        data class Launched(val spec: QuickIntentSpec, val packageLabel: String? = null) : Outcome()
        data class Failed(val reason: String) : Outcome()
    }

    fun execute(intent: QuickIntent): Outcome {
        val spec = intent.toSpec()
        if (spec.kind == QuickIntentKinds.OPEN_APP) return launchApp(spec)

        val androidIntent = Intent(spec.action).apply {
            spec.dataUri?.let { data = Uri.parse(it) }
            spec.stringExtras.forEach { (k, v) -> putExtra(k, v) }
            spec.intExtras.forEach { (k, v) -> putExtra(k, v) }
            spec.longExtras.forEach { (k, v) -> putExtra(k, v) }
            if (spec.action == QuickIntentActions.SET_ALARM || spec.action == QuickIntentActions.SET_TIMER) {
                // Show the clock app's editor so the user confirms the alarm/timer.
                putExtra("android.intent.extra.alarm.SKIP_UI", false)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(androidIntent)
            Outcome.Launched(spec)
        } catch (_: ActivityNotFoundException) {
            Outcome.Failed("no_activity")
        } catch (_: SecurityException) {
            Outcome.Failed("security")
        } catch (_: Throwable) {
            Outcome.Failed("error")
        }
    }

    private fun launchApp(spec: QuickIntentSpec): Outcome {
        val appName = spec.stringExtras[QuickIntentActions.APP_NAME].orEmpty()
        val candidates = buildList {
            spec.packageName?.takeIf { it.isNotBlank() }?.let { add(it) }
            resolveInstalledPackage(appName)?.let { if (it !in this) add(it) }
        }
        val pm = context.packageManager
        for (pkg in candidates) {
            val launch = try {
                pm.getLaunchIntentForPackage(pkg)
            } catch (_: Throwable) {
                null
            } ?: continue
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            return try {
                context.startActivity(launch)
                val label = AppCatalog.forPackage(pkg)?.displayName ?: appName
                Outcome.Launched(spec, label)
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
        }
        return Outcome.Failed("app_not_found")
    }

    /** Matches an app name (Korean or English) against the labels of installed launcher apps. */
    private fun resolveInstalledPackage(appName: String): String? {
        val needle = appName.trim().lowercase()
        if (needle.isEmpty()) return null
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            pm.queryIntentActivities(launcher, 0)
        } catch (_: Throwable) {
            emptyList()
        }
        // Exact label match first, then contains.
        val exact = resolved.firstOrNull { ri ->
            (ri.loadLabel(pm)?.toString() ?: "").lowercase() == needle
        }
        if (exact != null) return exact.activityInfo?.packageName
        return resolved.firstOrNull { ri ->
            val label = (ri.loadLabel(pm)?.toString() ?: "").lowercase()
            label.isNotEmpty() && (label.contains(needle) || needle.contains(label))
        }?.activityInfo?.packageName
    }
}
