// SPDX-License-Identifier: AGPL-3.0-or-later
package com.ramproject.autobridge

import android.os.Build
import androidx.annotation.RequiresApi
import com.teslahub.app.CarCompanionService

@RequiresApi(Build.VERSION_CODES.S)
class RamCompanionService : CarCompanionService() {
    override fun onCreate() {
        RamEngine.install(this)
        super.onCreate()
    }
}
