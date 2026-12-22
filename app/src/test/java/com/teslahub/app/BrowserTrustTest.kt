// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import java.util.Base64
import org.junit.Assert.*
import org.junit.Test

class BrowserTrustTest {
    private val day = 86_400_000L
    private var now = 1_800_000_000_000L
    private val first = token(1)
    private val second = token(2)
    private fun token(seed: Int) = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(ByteArray(32) { (it + seed).toByte() })

    private var disk: Map<String, *> = emptyMap<String, Any>()
    private var writesSucceed = true
    private fun restart() = BrowserTrust({ disk }, { name, hashes ->
        if (writesSucceed) disk = mapOf("cookie_name" to name) + hashes
        writesSucceed
    }, { now })

    @Test fun onePhoneKeepsItsOwnCookieNameAndMultipleBrowsersWithoutSavingTokens() {
        val original = restart()
        assertTrue(original.remember(first))
        assertTrue(original.remember(second))
        assertFalse(disk.toString().contains(first))
        assertFalse(disk.toString().contains(second))
        val reopened = restart()
        assertEquals(original.cookieName, reopened.cookieName)
        assertEquals(2, reopened.count())
        assertTrue(reopened.accepts(first))
        assertTrue(reopened.accepts(second))
        assertFalse(reopened.accepts(token(3)))
        val otherPhone = BrowserTrust.inMemory()
        assertNotEquals(original.cookieName, otherPhone.cookieName)
        assertFalse(otherPhone.accepts(first))
    }

    @Test fun onlySuccessfulOpensSlideTheYearlyExpiryAndOldEntriesArePruned() {
        val trust = restart()
        assertTrue(trust.remember(first))
        assertTrue(trust.remember(second))
        now += 364 * day
        assertTrue(trust.accepts(first))
        assertTrue(trust.accepts(second))
        assertTrue(trust.remember(second))
        now += day
        val restored = restart()
        assertFalse(restored.accepts(first))
        assertTrue(restored.accepts(second))
        assertEquals(1, restored.count())
        assertTrue(restored.remember(token(3)))
        assertEquals(2, disk.values.filterIsInstance<Long>().size)
        now += 364 * day
        assertFalse(restored.accepts(second))
        assertTrue(restored.accepts(token(3)))
    }

    @Test fun clearSurvivesRestartAndPreservesThePhonesCookieName() {
        val trust = restart()
        assertTrue(trust.remember(first))
        assertTrue(trust.remember(second))
        assertTrue(trust.clear())
        assertEquals(0, trust.count())
        val restored = restart()
        assertEquals(trust.cookieName, restored.cookieName)
        assertFalse(restored.accepts(first))
        assertFalse(restored.accepts(second))
    }

    @Test fun malformedTokensAndFutureDatesCannotEstablishTrust() {
        val trust = restart()
        for (bad in listOf("", first.drop(1), first + "=", first.dropLast(1) + ";", " ".repeat(43))) {
            assertFalse(trust.remember(bad))
            assertFalse(trust.accepts(bad))
        }
        assertEquals(0, trust.count())
        assertTrue(trust.remember(first))
        now -= day
        assertFalse(trust.accepts(first))
        assertEquals(0, trust.count())
    }

    @Test fun readOrWriteFailuresFailClosedEvenForExistingTrust() {
        val trust = restart()
        assertTrue(trust.remember(first))
        writesSucceed = false
        assertFalse(trust.remember(second))
        assertFalse(trust.accepts(first))
        assertFalse(trust.accepts(second))
        assertEquals(0, trust.count())
        assertFalse(trust.clear())
        writesSucceed = true
        assertTrue(trust.clear())
        assertFalse(restart().accepts(first))
        val broken = BrowserTrust({ error("read failed") }, { _, _ -> error("write failed") })
        assertFalse(broken.accepts(first))
        assertFalse(broken.remember(first))
        assertFalse(broken.clear())
    }
}
