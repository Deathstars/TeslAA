// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.BasicConstraints
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.pkcs.PKCS10CertificationRequest
import org.junit.Assert.*
import org.junit.Test
import org.shredzone.acme4j.Session
import org.shredzone.acme4j.connector.HttpConnector
import org.shredzone.acme4j.connector.NetworkSettings
import org.shredzone.acme4j.provider.GenericAcmeProvider
import org.shredzone.acme4j.toolbox.JSON
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import java.util.Date

/** The real acme4j client signs requests, but every connection terminates in memory. */
class AcmeIssuerTest {
    private val base = "https://acme.example.test"
    private val terms = "$base/terms"
    private val host = "car-example.duckdns.org"
    // Android instrumentation runs in the test package. No real network is used.
    private val account = if (System.getProperty("java.vm.name") == "Dalvik") DuckSetup.accountKey()
        else KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val events = mutableListOf<String>()
    private val published = mutableListOf<String>()
    private val cleared = mutableListOf<String>()
    private var reject = false
    private var chain: String? = null

    private fun issue(accepted: String = terms) = AcmeIssuer(
        Session(URI.create("$base/directory"), MemoryProvider())
    ).issue(host, account, accepted,
        { published.add(it); events.add("publish") },
        { cleared.add(it); events.add("clear") },
        {})

    @Test(timeout = 25000) fun freshOrderIssuesMatchingChainAndCleansDns() {
        val identity = issue()
        assertEquals(listOf("register", "publish", "trigger", "clear"), events)
        assertTrue(published.single().matches(Regex("[A-Za-z0-9_-]{43}")))
        assertEquals(published, cleared)
        assertEquals(2, identity.chain.size)
        val leaf = identity.chain.first()
        leaf.verify(identity.chain.last().publicKey)
        assertTrue(leaf.subjectAlternativeNames.any { it[0] == 2 && it[1] == host })
        val signature = Signature.getInstance(when (identity.key.algorithm) {
            "EC" -> "SHA256withECDSA"
            "RSA" -> "SHA256withRSA"
            else -> error("Unexpected server key type")
        })
        val sample = "local test".toByteArray()
        signature.initSign(identity.key)
        signature.update(sample)
        val proof = signature.sign()
        signature.initVerify(leaf.publicKey)
        signature.update(sample)
        assertTrue(signature.verify(proof))
    }

    @Test(timeout = 25000) fun invalidAuthorizationStillCleansDnsAndNeverFinalizes() {
        reject = true
        assertThrows(Exception::class.java) { issue() }
        assertEquals(listOf("register", "publish", "trigger", "clear"), events)
        assertEquals(published, cleared)
        assertNull(chain)
    }

    @Test(timeout = 5000) fun changedTermsStopBeforeRegistration() {
        assertThrows(Exception::class.java) { issue("$base/old-terms") }
        assertTrue(events.isEmpty())
    }

    private data class Reply(val body: String, val location: String? = null)

    private inner class MemoryProvider : GenericAcmeProvider() {
        private var sequence = 0
        override fun createHttpConnector() = object : HttpConnector() {
            override fun openConnection(url: URL, settings: NetworkSettings): HttpURLConnection {
                assertEquals("acme.example.test", url.host)
                val nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(
                    "offline-replay-nonce-${++sequence}".toByteArray())
                return object : HttpURLConnection(url) {
                    private val sent = ByteArrayOutputStream()
                    private val reply by lazy {
                        val raw = sent.toString("UTF-8")
                        val payload = if (raw.isEmpty()) "" else String(Base64.getUrlDecoder().decode(
                            JSON.parse(raw).get("payload").asString()), Charsets.UTF_8)
                        respond(url.path, payload)
                    }
                    override fun connect() = Unit
                    override fun disconnect() = Unit
                    override fun usingProxy() = false
                    override fun getOutputStream() = sent
                    override fun getInputStream() = reply.body.byteInputStream()
                    override fun getResponseCode() = if (reply.location == null) 200 else 201
                    override fun getHeaderField(name: String?) =
                        headerFields.entries.firstOrNull { it.key.equals(name, true) }?.value?.first()
                    override fun getHeaderFields(): Map<String, List<String>> = buildMap {
                        put("Replay-Nonce", listOf(nonce))
                        put("Content-Type", listOf(if (url.path == "/certificate")
                            "application/pem-certificate-chain" else "application/json"))
                        put("Cache-Control", listOf("max-age=600"))
                        reply.location?.let { put("Location", listOf(it)) }
                    }
                }
            }
        }
    }

    private fun respond(path: String, payload: String): Reply {
        val identifier = """{"type":"dns","value":"$host"}"""
        fun status() = when {
            "trigger" !in events -> "pending"
            reject -> "invalid"
            else -> "valid"
        }
        fun challenge() = """{"type":"dns-01","url":"$base/challenge","status":"${status()}","token":"ZXhhbXBsZS1jaGFsbGVuZ2UtdG9rZW4"}"""
        fun order(): String {
            val state = if (chain != null) "valid" else if (status() == "valid") "ready" else status()
            val certificate = if (chain != null) ",\"certificate\":\"$base/certificate\"" else ""
            return """{"status":"$state","identifiers":[$identifier],"authorizations":["$base/auth"],
                "finalize":"$base/finalize"$certificate}"""
        }
        return when (path) {
            "/directory" -> Reply("""{"newNonce":"$base/nonce","newAccount":"$base/register",
                "newOrder":"$base/create","meta":{"termsOfService":"$terms"}}""")
            "/nonce" -> Reply("")
            "/register" -> {
                events.add("register")
                Reply("""{"status":"valid","orders":"$base/orders"}""", "$base/account")
            }
            "/create" -> Reply(order(), "$base/order")
            "/order" -> Reply(order())
            "/auth" -> Reply("""{"identifier":$identifier,"status":"${status()}","challenges":[${challenge()}]}""")
            "/challenge" -> {
                if (payload.isNotEmpty()) {
                    assertEquals(listOf("register", "publish"), events)
                    events.add("trigger")
                }
                Reply(challenge())
            }
            "/finalize" -> {
                assertEquals("valid", status())
                val csr = PKCS10CertificationRequest(Base64.getUrlDecoder().decode(JSON.parse(payload).get("csr").asString()))
                val names = GeneralNames.getInstance(csr.requestedExtensions.getExtensionParsedValue(Extension.subjectAlternativeName))
                assertEquals(GeneralName.dNSName, names.names.single().tagNo)
                assertEquals(host, names.names.single().name.toString())
                chain = certificates(csr.subjectPublicKeyInfo, names)
                Reply(order())
            }
            "/certificate" -> Reply(checkNotNull(chain))
            else -> error("Unexpected local request $path")
        }
    }

    // A short-lived test issuer signs the public key from the actual CSR. No files or trust stores.
    private fun certificates(key: SubjectPublicKeyInfo, names: GeneralNames): String {
        val ca = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val issuer = X500Name("CN=Offline test CA")
        val now = System.currentTimeMillis()
        fun pem(subject: X500Name, info: SubjectPublicKeyInfo, root: Boolean): String {
            val builder = X509v3CertificateBuilder(issuer, BigInteger.valueOf(if (root) 1L else 2L),
                Date(now - 60000), Date(now + 3600000), subject, info)
            builder.addExtension(Extension.basicConstraints, true, BasicConstraints(root))
            if (!root) builder.addExtension(Extension.subjectAlternativeName, false, names)
            val cert = builder.build(JcaContentSignerBuilder("SHA256withECDSA").build(ca.private))
            val body = Base64.getMimeEncoder(64, byteArrayOf(10)).encodeToString(cert.encoded)
            return "-----BEGIN CERTIFICATE-----\n$body\n-----END CERTIFICATE-----\n"
        }
        return pem(X500Name("CN=$host"), key, false) +
            pem(issuer, SubjectPublicKeyInfo.getInstance(ca.public.encoded), true)
    }
}
