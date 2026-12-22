// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Run with -e drive first, then -e drive next to exercise an actual process restart. */
class BrowserDriveTest {
    @Test fun browserCanRememberPhoneAcrossDrives() {
        val context = InstrumentationRegistry.getInstrumentation().context
        check(context.packageName == "com.teslahub.app.test")
        val drive = InstrumentationRegistry.getArguments().getString("drive")
        val jar = context.getSharedPreferences("simulated_browser", Context.MODE_PRIVATE)
        val trust = BrowserTrust.onPhone(context)
        val access = ProjectionAccess(trust)
        if (drive != "next") {
            assertTrue(access.forgetAll())
            access.setReady(true)
            assertEquals(ProjectionAccess.Result.NeedsPin, access.open(null, "test-car", null))
            val paired = access.open(null, "test-car", checkNotNull(access.pairingCode())) as ProjectionAccess.Result.Opened
            val credential = checkNotNull(paired.trusted)
            val phoneData = context.getSharedPreferences("ram_browser_trust_v1", Context.MODE_PRIVATE).all
            assertFalse(phoneData.toString().contains(credential))
            assertTrue(jar.edit().putString("cookie", access.cookieName + "=" + credential)
                .putInt("process", android.os.Process.myPid()).commit())
            access.setReady(false)
            if (drive == "first") return
        } else {
            assertNotEquals(jar.getInt("process", -1), android.os.Process.myPid())
        }
        try {
            val cookie = checkNotNull(jar.getString("cookie", null))
            assertEquals(ProjectionAccess.Result.Waiting, access.open(cookie, "new-ip", null))
            access.setReady(true)
            assertTrue(access.open(cookie, "new-ip", null) is ProjectionAccess.Result.Opened)
            assertNull(access.pairingCode())
            assertTrue(access.forgetAll())
            assertEquals(ProjectionAccess.Result.NeedsPin, access.open(cookie, "new-ip", null))
        } finally {
            jar.edit().clear().commit()
            access.setReady(false)
            access.forgetAll()
        }
    }
}
