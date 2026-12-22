// SPDX-License-Identifier: AGPL-3.0-or-later
package com.ramproject.autobridge

import android.content.Context
import androidx.annotation.MainThread
import com.andrerinas.openheadunit.automation.TeslaHubPhoneEngine
import com.teslahub.app.AndroidAutoController

/** The launcher, car connection or a restore broadcast can be first in the main process.
 * Register the controller once, without opening an activity or starting projection.
 */
internal object RamEngine {
    private var installed = false

    @MainThread
    fun install(context: Context) {
        if (installed) return
        val app = context.applicationContext
        AndroidAutoController.install(app, TeslaHubPhoneEngine(app))
        installed = true
    }
}
