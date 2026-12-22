// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.net.URI

class DuckDnsTest {
    private val host = "phone-test.duckdns.org"
    private val token = "only-a-test-token"
    private val digest = "a".repeat(43)
    private val address = "192.168.43.1"
    private val endpoint = "https://www.duckdns.org/update?domains=phone-test&token=$token&"

    private inner class Fixture {
        val updates = mutableListOf<String>()
        val questions = mutableListOf<Pair<String, Int>>()
        val delays = mutableListOf<Long>()
        var update: (String) -> String = { "OK\n" }
        var lookup: (String, Int) -> String = { name, type -> reply(name, type) }
        fun request(target: String): String {
            val uri = URI(target)
            assertEquals("https", uri.scheme)
            return when (uri.host) {
                "www.duckdns.org" -> {
                    assertEquals("/update", uri.path)
                    updates.add(target)
                    update(target)
                }
                "dns.google" -> {
                    assertEquals("/resolve", uri.path)
                    val args = uri.query.split("&").associate { it.substringBefore('=') to it.substringAfter('=') }
                    assertEquals(setOf("name", "type", "edns_client_subnet"), args.keys)
                    assertEquals("0.0.0.0/0", args["edns_client_subnet"])
                    val name = args.getValue("name")
                    val type = args.getValue("type").toInt()
                    questions.add(name to type)
                    lookup(name, type)
                }
                else -> throw AssertionError("Unexpected destination")
            }
        }
    }

    private fun reply(name: String, type: Int, vararg values: String): String {
        val answers = JSONArray()
        for (value in values) answers.put(JSONObject().put("name", "$name.").put("type", type).put("data", value))
        val question = JSONObject().put("name", "$name.").put("type", type)
        return JSONObject().put("Status", 0).put("TC", false)
            .put("Question", JSONArray().put(question)).put("Answer", answers).toString()
    }

    private fun client(f: Fixture, domain: String = host, key: String = token) =
        DuckDns(key, domain, f::request) { f.delays.add(it) }

    @Test fun readOnlyDnsTestNeverWritesOrNeedsToken() {
        val f = Fixture()
        f.lookup = { name, type -> if (type == 1) reply(name, type, address) else reply(name, type) }
        val read = DuckDns(null, host, f::request)
        read.checkAddress(address)
        assertThrows(SetupProblem::class.java) { read.checkAddress("10.2.3.4") }
        assertThrows(SetupProblem::class.java) { read.pointTo(address) }
        assertTrue(f.updates.isEmpty())
    }

    @Test fun acceptsOneDedicatedNameOnly() {
        assertEquals(host, DuckDns.normalize(" Phone-Test "))
        assertEquals(host, DuckDns.normalize("PHONE-TEST.DUCKDNS.ORG"))
        for (name in listOf("", "-bad", "bad-", "a".repeat(64), "*.duckdns.org", "m.y.duckdns.org",
                "other.example", "a,b", "x&domains=b", "a%2Cb", "https://name.duckdns.org",
                "name.duckdns.org:8765", "name.duckdns.org.evil", "name.duckdns.org/path")) {
            assertThrows(SetupProblem::class.java) { DuckDns.normalize(name) }
        }
        val f = Fixture()
        assertThrows(SetupProblem::class.java) { client(f, key = "$token&ip=") }
        assertTrue(f.updates.isEmpty())
    }

    @Test fun refusesNonPrivateOrAmbiguousAddressesBeforeAnyRequest() {
        val f = Fixture()
        val dns = client(f)
        for (invalid in listOf("", "localhost", "100.64.0.1", "127.0.0.1", "169.254.77.1",
                "172.32.0.1", "192.168.0.999", "010.0.0.1", "10.0.0", "10.0.0.+1", "10.0.0.1&clear=true",
                "10.0.0.1:8765", "10.0.0.1 ", "2001:db8::1", "8.8.8.8")) {
            assertThrows(SetupProblem::class.java) { dns.pointTo(invalid) }
        }
        assertTrue(f.questions.isEmpty())
        assertTrue(f.updates.isEmpty())
    }

    @Test fun updatesTheExplicitPrivateAddressAndWaitsForOneMatchingA() {
        val f = Fixture()
        var attempt = 0
        f.lookup = { name, type ->
            assertEquals(host, name)
            if (type == 28) reply(name, type)
            else when (++attempt) {
                1 -> reply(name, type, "192.168.0.1")
                2 -> reply(name, type, address, "192.168.0.1")
                else -> reply(name.uppercase(), type, address)
            }
        }
        client(f).pointTo(address)
        assertEquals(listOf(endpoint + "ip=$address"), f.updates)
        assertEquals(listOf(28, 1, 1, 1), f.questions.map { it.second })
        assertEquals(2, f.delays.size)
    }

    @Test fun existingIpv6OrFailedPreflightMakesNoChange() {
        for (response in listOf(reply(host, 28, "2001:db8::1"), reply("unrelated.example", 28),
                reply(host, 16), """{"Status":0}""", """{"Status":2}""",
                """{"Status":0,"TC":true}""", "unexpected")) {
            val f = Fixture()
            f.lookup = { _, _ -> response }
            assertThrows(SetupProblem::class.java) { client(f).pointTo(address) }
            assertTrue(f.updates.isEmpty())
        }
    }

    @Test fun handlesProviderFailuresWithoutDisclosingCredentials() {
        for (bad in listOf("KO", "OK but unexpected", "")) {
            val f = Fixture()
            f.update = { if (bad.isEmpty()) throw IOException("failed $it") else bad }
            val failure = assertThrows(SetupProblem::class.java) { client(f).pointTo(address) }
            assertFalse(failure.message.orEmpty().contains(token))
            assertFalse(failure.message.orEmpty().contains("https://"))
            assertNull(failure.cause)
        }
    }

    @Test fun publishesOnlyTxtThenChecksTheRealChallengeAndClearsOnlyTxt() {
        val f = Fixture()
        var challengeQueries = 0
        f.lookup = { name, type ->
            assertEquals(16, type)
            when {
                name == "_acme-challenge.$host" && ++challengeQueries == 1 -> JSONObject(reply(name, type)).put("Status", 3).toString()
                f.updates.isEmpty() -> reply(name, type)
                else -> reply(name, type, "\"$digest\"")
            }
        }
        val dns = client(f)
        dns.publish(digest)
        assertEquals(2, challengeQueries)
        assertTrue(f.delays.isNotEmpty())
        dns.clear(digest)
        dns.clear(digest)
        assertEquals(listOf(endpoint + "txt=$digest", endpoint + "txt=$digest&clear=true"), f.updates)
        assertTrue(f.questions.all { it.first.endsWith(".$host") })
        assertNotEquals(f.questions.first().first, f.questions.last().first)
    }

    @Test fun neverChangesAnUnrelatedTxtOrClearsARecordWeDidNotWrite() {
        val f = Fixture()
        f.lookup = { name, type -> reply(name, type, "unrelated") }
        val dns = client(f)
        assertThrows(SetupProblem::class.java) { dns.publish("bad&clear=true") }
        assertTrue(f.questions.isEmpty())
        assertThrows(SetupProblem::class.java) { dns.publish(digest) }
        dns.clear(digest)
        f.lookup = { name, type -> reply(name, type, digest) }
        dns.publish(digest)
        dns.clear(digest)
        assertTrue(f.updates.isEmpty())
    }

    @Test fun cleanupChecksOwnershipEvenAfterVerificationTimesOut() {
        val f = Fixture()
        val dns = client(f)
        assertThrows(SetupProblem::class.java) { dns.publish(digest) }
        assertTrue(f.delays.sum() in 1000L..90000L)
        f.lookup = { name, type -> reply(name, type, "changed") }
        dns.clear(digest)
        f.lookup = { _, _ -> throw IOException() }
        dns.clear(digest)
        assertEquals(listOf(endpoint + "txt=$digest"), f.updates)
        f.lookup = { name, type -> reply(name, type, digest) }
        dns.clear("b".repeat(43))
        assertEquals(1, f.updates.size)
        dns.clear(digest)
        assertEquals(endpoint + "txt=$digest&clear=true", f.updates.last())
    }
}
