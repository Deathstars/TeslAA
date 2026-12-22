// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.content.Context
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

/** One phone's trusted browsers. Only token digests and last successful use times are retained. */
internal class BrowserTrust(
    private val load: () -> Map<String, *>,
    private val save: (String, Map<String, Long>) -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis
) {
    // Each phone serves the same bookmark, so a generic cookie name would overwrite the other phone's token.
    val cookieName: String
    private var records: Map<String, Long> = emptyMap()
    private var available = true

    init {
        val fresh = "ram_trust_" + UUID.randomUUID().toString().replace("-", "")
        cookieName = try {
            val data = load()
            val name = data[NAME] as? String
            if (name != null && COOKIE.matches(name)) {
                records = buildMap {
                    for ((key, time) in data) {
                        if (VALUE.matches(key) && time is Long && time >= 0) put(key, time)
                    }
                }
                name
            } else {
                available = save(fresh, emptyMap())
                fresh
            }
        } catch (_: Exception) {
            available = false
            fresh
        }
    }

    private fun digest(value: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    private fun valid(time: Long, now: Long) = now >= time && now - time < LIFETIME

    @Synchronized fun accepts(value: String): Boolean {
        if (!available || !VALUE.matches(value)) return false
        return try {
            val last = records[digest(value)] ?: return false
            valid(last, clock())
        } catch (_: Exception) { false }
    }

    // Call only after a successful PIN entry or a verified returning browser opens projection.
    @Synchronized fun remember(value: String): Boolean {
        if (!available || !VALUE.matches(value)) return false
        return try {
            val now = clock()
            if (now < 0) return false
            persist(records.filterValues { valid(it, now) } + (digest(value) to now))
        } catch (_: Exception) { false }
    }

    @Synchronized fun clear(): Boolean = persist(emptyMap())

    @Synchronized fun count(): Int {
        if (!available) return 0
        return try {
            val now = clock()
            records.values.count { valid(it, now) }
        } catch (_: Exception) { 0 }
    }

    // SharedPreferences can expose a failed write in its in-memory cache. Only publish confirmed saves.
    private fun persist(next: Map<String, Long>): Boolean {
        available = try { save(cookieName, next) } catch (_: Exception) { false }
        records = if (available) next else emptyMap()
        return available
    }

    companion object {
        private const val NAME = "cookie_name"
        private const val LIFETIME = 365L * 24 * 60 * 60 * 1000
        private val COOKIE = Regex("ram_trust_[0-9a-f]{32}")
        private val VALUE = Regex("[A-Za-z0-9_-]{43}")
        private var phone: BrowserTrust? = null

        /** Called only in the controller process. The application disables Android backup. */
        @Synchronized fun onPhone(context: Context): BrowserTrust {
            phone?.let { return it }
            val app = context.applicationContext
            val prefs by lazy { app.getSharedPreferences("ram_browser_trust_v1", Context.MODE_PRIVATE) }
            return BrowserTrust({ prefs.all }, { name, entries ->
                val editor = prefs.edit().clear().putString(NAME, name)
                for ((key, time) in entries) editor.putLong(key, time)
                editor.commit()
            }).also { phone = it }
        }

        fun inMemory() = BrowserTrust({ emptyMap<String, Any>() }, { _, _ -> true })
    }
}
