// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import java.security.MessageDigest
import java.security.SecureRandom

/** A trusted browser can claim one session after the phone opens its listener. */
internal class ProjectionAccess(
    private val trust: BrowserTrust = BrowserTrust.inMemory(),
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    sealed interface Result {
        class Opened(val token: String, val trusted: String?) : Result
        object NeedsPin : Result
        object Invalid : Result
        object Throttled : Result
        object InUse : Result
        object Waiting : Result
        object Revoked : Result
        object StorageError : Result
    }

    val cookieName get() = trust.cookieName
    private val random = SecureRandom()
    private var ready = false
    private var code: String? = null
    private var codeUntil = 0L
    private var token = ""
    private var remote = ""
    private var expires = 0L
    private var failures = 0
    private var blockedUntil = 0L
    @Volatile var generation = 0L
        private set

    @Synchronized fun setReady(enabled: Boolean) {
        ready = enabled
        if (!enabled) forget()
    }

    // Only display a code after an unfamiliar browser requests access.
    @Synchronized fun pairingCode(): String? = code?.takeIf { clock() < codeUntil }
    @Synchronized fun hasOwner() = ready && token.isNotEmpty() && clock() < expires

    @Synchronized fun ownsGeneration(value: Long) = value == generation && hasOwner()

    @Synchronized fun forget() {
        generation++
        code = null
        codeUntil = 0L
        token = ""
        remote = ""
        expires = 0L
        failures = 0
        blockedUntil = 0L
    }

    @Synchronized fun forgetAll(): Boolean {
        forget()
        return trust.clear()
    }

    private fun nonce(bytes: Int) = java.util.Base64.getUrlEncoder().withoutPadding()
        .encodeToString(ByteArray(bytes).also(random::nextBytes))

    private fun cookieValue(cookie: String?, name: String): String? = cookie?.split(';')
        ?.firstOrNull { it.trimStart().startsWith("$name=") }?.trim()?.substringAfter('=')

    @Synchronized fun open(cookie: String?, address: String, supplied: String?, acceptedAt: Long = generation): Result {
        if (acceptedAt != generation) return Result.Revoked
        if (!ready) return Result.Waiting
        val now = clock()
        if (hasOwner()) {
            if (!permits(cookie, address)) return Result.InUse
            expires = now + 7_200_000L
            return Result.Opened(token, null)
        }
        var trusted = cookieValue(cookie, cookieName)?.takeIf { trust.accepts(it) }
        if (trusted == null) {
            if (now < blockedUntil) return Result.Throttled
            val expected = pairingCode()
            if (expected == null) {
                code = random.nextInt(1_000_000).toString().padStart(6, '0')
                codeUntil = now + 300_000L
                return Result.NeedsPin
            }
            if (supplied == null) return Result.NeedsPin
            if (supplied.length != 6 || !MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())) {
                if (++failures >= 5) {
                    failures = 0
                    blockedUntil = now + 60_000L
                    code = null
                    return Result.Throttled
                }
                return Result.Invalid
            }
            trusted = nonce(32)
        }
        if (!trust.remember(trusted)) return Result.StorageError
        code = null
        failures = 0
        blockedUntil = 0L
        token = nonce(24)
        expires = now + 7_200_000L
        remote = address
        return Result.Opened(token, trusted)
    }

    @Synchronized fun permits(cookie: String?, address: String): Boolean {
        if (!hasOwner() || address != remote) return false
        val value = cookieValue(cookie, "teslink_viewer") ?: return false
        return value.length == token.length && MessageDigest.isEqual(value.toByteArray(), token.toByteArray())
    }
}
