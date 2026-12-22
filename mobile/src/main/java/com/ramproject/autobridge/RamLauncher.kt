// SPDX-License-Identifier: AGPL-3.0-or-later
package com.ramproject.autobridge

import android.os.Bundle
import com.teslahub.app.MainActivity

class RamLauncher : MainActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        RamEngine.install(this)
        super.onCreate(savedInstanceState)
    }
}
