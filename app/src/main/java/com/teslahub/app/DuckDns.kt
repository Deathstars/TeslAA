// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.util.Locale
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

/** One dedicated DuckDNS label, with an account token kept only for the current operation. */
internal class DuckDns(
    private val token: String?,
    domain: String,
    private val get: (String) -> String = { fetch(it) },
    private val pause: (Long) -> Unit = { Thread.sleep(it) }
) {
    private val host = normalize(domain)
    private val label = host.substringBefore('.')
    private var published: String? = null

    init {
        if (token != null && !token.matches(Regex("[A-Za-z0-9_-]{16,128}"))) {
            throw SetupProblem("Check your DuckDNS token and try again.")
        }
    }

    fun checkAddress(address: String) {
        if (records(host, AAAA).isNotEmpty()) throw SetupProblem("A conflicting IPv6 record exists. Use an IPv4-only name.")
        if (records(host, A) != setOf(address))
            throw SetupProblem("DNS does not match $address. Wait a minute and check again, or use DuckDNS over HTTP → Update IP. Use the direct IP until DNS matches.")
    }

    fun pointTo(address: String) {
        val parts = address.split('.')
        if (parts.size != 4 || parts.any {
                !it.matches(Regex("0|[1-9][0-9]{0,2}")) || it.toInt() > 255
            } || !LocalNetwork.isPrivate(InetAddress.getByAddress(
                ByteArray(4) { parts[it].toInt().toByte() }) as Inet4Address)) {
            throw SetupProblem("Use the phone’s ordinary private hotspot IPv4 address.")
        }
        if (records(host, AAAA).isNotEmpty()) {
            throw SetupProblem("This name already has an IPv6 address. Use a dedicated IPv4-only DuckDNS name.")
        }
        // DuckDNS would publish the phone's public IP if the ip parameter were absent.
        update("ip=$address")
        awaitRecord(host, A, address, "The public DNS answer does not yet match your hotspot. Check DuckDNS and retry later.")
    }

    fun publish(digest: String) {
        if (!digest.matches(Regex("[A-Za-z0-9_-]{43}"))) {
            throw SetupProblem("Invalid DNS verification value. Start certificate setup again.")
        }
        val existing = sharedTxt()
        if (existing.isEmpty()) {
            update("txt=$digest")
            published = digest
        } else if (existing != setOf(digest)) {
            throw SetupProblem("A TXT record is already in use. Choose a new dedicated DuckDNS name.")
        }
        awaitRecord("_acme-challenge.$host", TXT, digest,
            "The DNS verification record is not visible yet. Wait a few minutes before retrying.")
    }

    /** Best effort only. DuckDNS has no atomic compare-and-delete API. */
    fun clear(digest: String) {
        if (published != digest) return
        try {
            // Including txt selects DuckDNS's TXT endpoint. A bare clear would erase A and AAAA.
            if (sharedTxt() == setOf(digest)) {
                update("txt=$digest&clear=true")
                published = null
            }
        } catch (_: SetupProblem) {
            // Never clear a record if its owner cannot be confirmed.
        }
    }

    // DuckDNS shares one TXT across all sublabels. Fresh queries avoid cached old
    // values at cleanup and avoid filling the exact ACME name's negative cache.
    private fun sharedTxt() = records("check-${UUID.randomUUID()}.$host", TXT)

    private fun update(parameter: String) {
        if (token == null) throw SetupProblem("A DuckDNS token is required for changes.")
        val response = try {
            get("https://www.duckdns.org/update?domains=$label&token=$token&$parameter")
        } catch (_: Exception) {
            // An HTTP exception can contain the entire API URL including the token.
            throw SetupProblem("Could not reach DuckDNS securely. Check mobile data and retry.")
        }
        if (response.trim() != "OK") {
            throw SetupProblem("DuckDNS rejected this update. Check the registered name, token and address.")
        }
    }

    private fun records(name: String, type: Int): Set<String> {
        try {
            val body = get("https://dns.google/resolve?name=$name&type=$type&edns_client_subnet=0.0.0.0%2F0")
            val reply = JSONObject(body)
            check(!reply.getBoolean("TC"))
            // Even an empty answer must belong to the requested name and record type.
            val questions = reply.getJSONArray("Question")
            check(questions.length() == 1)
            val question = questions.getJSONObject(0)
            check(question.getInt("type") == type)
            check(question.getString("name").removeSuffix(".").equals(name, ignoreCase = true))
            val status = reply.getInt("Status")
            check(status == 0 || status == 3)
            if (!reply.has("Answer")) return emptySet()
            val answers = reply.getJSONArray("Answer")
            val values = mutableSetOf<String>()
            for (i in 0 until answers.length()) {
                val answer = answers.getJSONObject(i)
                check(status == 0 && answer.getInt("type") == type)
                check(answer.getString("name").removeSuffix(".").equals(name, ignoreCase = true))
                val data = answer.getString("data")
                if (type == TXT) {
                    data.removeSurrounding("\"").takeIf { it.isNotEmpty() }?.let(values::add)
                } else values.add(data)
            }
            return values
        } catch (_: Exception) {
            throw SetupProblem("Google Public DNS could not verify the record. Check connectivity and retry later.")
        }
    }

    private fun awaitRecord(name: String, type: Int, expected: String, failure: String) {
        // Wait before the first TXT query to avoid caching a premature negative response.
        var errors = 0
        for (delay in longArrayOf(if (type == TXT) 5000L else 0L, 4000, 8000, 16000, 20000, 22000)) {
            if (delay > 0) try {
                pause(delay)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                throw SetupProblem("DNS verification was interrupted.")
            }
            try {
                if (records(name, type) == setOf(expected)) return
            } catch (e: SetupProblem) {
                if (++errors >= 3) throw e
            }
        }
        throw SetupProblem(failure)
    }

    companion object {
        private const val A = 1
        private const val AAAA = 28
        private const val TXT = 16
        private const val SUFFIX = ".duckdns.org"

        fun normalize(input: String): String {
            val name = input.trim()
            if (!name.matches(Regex("[a-zA-Z0-9.-]{1,75}"))) throw invalidName()
            val sub = name.lowercase(Locale.ROOT).removeSuffix(SUFFIX)
            if (!sub.matches(Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?"))) throw invalidName()
            return sub + SUFFIX
        }

        private fun invalidName() = SetupProblem("Enter one registered DuckDNS name without a scheme, port or path.")

        private fun fetch(target: String): String {
            val connection = URL(target).openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = 6000
                connection.readTimeout = 8000
                connection.requestMethod = "GET"
                check(connection.responseCode == 200)
                return connection.inputStream.use { stream ->
                    val bytes = ByteArray(32 * 1024 + 1)
                    var count = 0
                    while (count < bytes.size) {
                        val n = stream.read(bytes, count, bytes.size - count)
                        if (n < 0) break
                        check(n != 0)
                        count += n
                    }
                    check(count in 1 until bytes.size)
                    String(bytes, 0, count, Charsets.UTF_8)
                }
            } finally {
                connection.disconnect()
            }
        }
    }
}
