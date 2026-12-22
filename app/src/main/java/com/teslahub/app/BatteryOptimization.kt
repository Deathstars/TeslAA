// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.Toast
import androidx.annotation.StringRes

/** Android reports a restriction and a power exemption independently. OEM sleep lists can differ. */
internal enum class BatteryOptimization(
    @get:StringRes val label: Int, @get:StringRes val explanation: Int, private val color: Int
) {
    RESTRICTED(R.string.battery_restricted, R.string.battery_restricted_info, 0xffa02c24.toInt()),
    OPTIMIZED(R.string.battery_optimized, R.string.battery_optimized_info, 0xff996000.toInt()),
    UNRESTRICTED(R.string.battery_unrestricted, R.string.battery_unrestricted_info, 0xff00655e.toInt()),
    UNKNOWN(R.string.battery_unknown, R.string.battery_unknown_info, 0xff555f69.toInt());

    fun recommendOnce(autoStart: Boolean, shown: Boolean) =
        autoStart && !shown && (this == RESTRICTED || this == OPTIMIZED)

    fun status(context: Context) = SpannableString("● " + context.getString(label)).apply {
        setSpan(ForegroundColorSpan(color), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    fun details(context: Context): CharSequence {
        val hint = when {
            this == UNRESTRICTED -> null
            Build.MANUFACTURER.equals("Samsung", true) -> R.string.battery_samsung
            Build.MANUFACTURER.equals("OnePlus", true) -> R.string.battery_oneplus
            else -> null
        }
        return android.text.SpannableStringBuilder(status(context))
            .append("\n\n").append(context.getString(explanation)).apply {
                if (hint != null) append("\n\n").append(context.getString(hint))
            }
    }

    companion object {
        fun classify(restricted: Boolean?, exempt: Boolean?) = when {
            restricted == true -> RESTRICTED
            restricted == null || exempt == null -> UNKNOWN
            exempt -> UNRESTRICTED
            else -> OPTIMIZED
        }

        fun read(context: Context): BatteryOptimization {
            val restricted = if (Build.VERSION.SDK_INT >= 28) try {
                context.getSystemService(ActivityManager::class.java)?.isBackgroundRestricted
            } catch (_: RuntimeException) { null } else null
            val exempt = try {
                context.getSystemService(PowerManager::class.java)
                    ?.isIgnoringBatteryOptimizations(context.packageName)
            } catch (_: RuntimeException) { null }
            return classify(restricted, exempt)
        }

        fun openSettings(activity: Activity) {
            val uri = Uri.fromParts("package", activity.packageName, null)
            // This direct panel is optional on OEM builds. App info is the public fallback.
            val direct = Intent("android.settings.VIEW_ADVANCED_POWER_USAGE_DETAIL", uri)
                .setPackage("com.android.settings")
            try {
                activity.startActivity(direct)
                return
            } catch (_: RuntimeException) { /* No accessible per-app battery panel. */ }
            Toast.makeText(activity, R.string.battery_find, Toast.LENGTH_LONG).show()
            try {
                activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
            } catch (_: RuntimeException) {
                runCatching { activity.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }
        }
    }
}
