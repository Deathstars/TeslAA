// SPDX-License-Identifier: AGPL-3.0-or-later
package com.ramproject.autobridge

import android.content.Context
import android.content.Intent
import android.os.Build
import com.teslahub.app.CarRestoreReceiver

class RamRestoreReceiver : CarRestoreReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        RamEngine.install(context)
        super.onReceive(context, intent)
    }
}
