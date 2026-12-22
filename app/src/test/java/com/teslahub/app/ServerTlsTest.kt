// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.cert.CertificateException
import java.util.UUID
import java.util.concurrent.TimeUnit

class ServerTlsTest {
    @get:Rule val temp: TemporaryFolder = TemporaryFolder.builder().assureDeletion().build()
    private val host = "car.example.test"

    /** Short-lived identity trusted only by the test's own TLS context. */
    private fun withCertificate(run: (ByteArray, CharArray, KeyStore) -> Unit) {
        val bin = File(System.getProperty("java.home"), "bin")
        val tool = File(bin, if (File.separatorChar == '\\') "keytool.exe" else "keytool")
        val archive = File(temp.root, "test.p12")
        val password = UUID.randomUUID().toString().toCharArray()
        try {
            val command = ProcessBuilder(
                tool.absolutePath, "-genkeypair", "-noprompt", "-alias", "car",
                "-keyalg", "RSA", "-keysize", "2048", "-validity", "1",
                "-dname", "CN=$host", "-ext", "SAN=dns:$host", "-ext", "EKU=serverAuth",
                "-ext", "BC=ca:false", "-storetype", "PKCS12", "-keystore", archive.absolutePath,
                "-storepass:env", "RAM_TEST_P12_PASSWORD"
            ).redirectErrorStream(true).redirectOutput(File(temp.root, "keytool-output.txt"))
            command.environment()["RAM_TEST_P12_PASSWORD"] = String(password)
            val process = command.start()
            process.outputStream.close()
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly().waitFor()
                error("Timed out creating the temporary TLS fixture")
            }
            assertEquals("Unable to create the temporary TLS fixture", 0, process.exitValue())
            val p12 = archive.readBytes()
            try {
                val keys = KeyStore.getInstance("PKCS12")
                p12.inputStream().use { keys.load(it, password) }
                val trust = KeyStore.getInstance("PKCS12").apply {
                    load(null, null)
                    setCertificateEntry("fixture", keys.getCertificate("car"))
                }
                run(p12, password, trust)
            } finally {
                p12.fill(0)
            }
        } finally {
            password.fill('\u0000')
        }
    }

    @Test fun identityRequiresPasswordExactHostnameAndTrustedChain() = withCertificate { p12, password, trust ->
        assertEquals(host, ServerTls.parse(p12, password, host, trust).host)
        assertThrows(IllegalArgumentException::class.java) {
            ServerTls.parse(p12, password, "other.example.test", trust)
        }
        assertThrows(IOException::class.java) {
            ServerTls.parse(p12, password + 'x', host, trust)
        }
        assertThrows(CertificateException::class.java) {
            ServerTls.fromPkcs12(p12, password, host)
        }
    }

    @Test fun loopbackHttpsEnforcesAuthorityOriginAndSecurePairing() = withCertificate { p12, password, trust ->
        val tls = ServerTls.parse(p12, password, host, trust)
        val binding = LocalNetwork.Binding(InetAddress.getByName("127.0.0.1") as Inet4Address, 24, "test")
        val server = LocalHttpServer(
            readAsset = { "local test page".toByteArray() }, tls = tls, port = 0,
            onExternalConnection = {}, onRequestError = {}, onListenerError = {},
            allowClient = { _, _ -> true }, hotspotClient = { true }
        )
        val access = ProjectionVideo.access
        access.forgetAll()
        access.setReady(true)
        try {
            server.reconcile(listOf(binding))
            val port = server.boundPort(binding)
            assertTrue(port > 0)
            val health = ServerHealthCheck.check(binding, port, tls)
            assertTrue(health.detail, health.passed)
            val authority = "$host:$port"
            fun request(action: String, origin: String = "https://$authority", extra: String = "",
                        target: String = authority): String = Socket().use { tcp ->
                tcp.connect(InetSocketAddress(binding.address, port), 3000)
                tls.probe(tcp, port).use { socket ->
                    val lines = "$action HTTP/1.1\r\nHost: $target\r\nOrigin: $origin\r\n" +
                        "Connection: close\r\nContent-Length: 0\r\n$extra\r\n"
                    socket.getOutputStream().write(lines.toByteArray(Charsets.US_ASCII))
                    socket.getInputStream().bufferedReader().readText()
                }
            }
            val page = request("GET /")
            assertTrue(page.startsWith("HTTP/1.1 200"))
            assertTrue(page.endsWith("local test page"))
            assertTrue(page.contains("wss://$authority"))
            assertFalse(page.contains(" ws://"))
            assertTrue(request("GET /", target = "127.0.0.1:$port").startsWith("HTTP/1.1 403"))
            val touch = "POST /api/test-touch"
            assertTrue(request(touch, "http://$authority").startsWith("HTTP/1.1 403"))
            assertTrue(request(touch, "https://other.example.test:$port").startsWith("HTTP/1.1 403"))
            assertTrue(request(touch).endsWith("Touch reached the phone."))

            val open = "POST /api/projection/open"
            assertTrue(request(open).startsWith("HTTP/1.1 401"))
            val code = checkNotNull(access.pairingCode())
            val pin = "X-Pairing-Code: $code\r\n"
            assertTrue(request(open, "http://$authority", pin).startsWith("HTTP/1.1 403"))
            val paired = request(open, extra = pin)
            assertTrue(paired.startsWith("HTTP/1.1 200"))
            val cookies = paired.lineSequence().filter { it.startsWith("Set-Cookie: ") }.toList()
            assertEquals(2, cookies.size)
            assertTrue(cookies.all { it.endsWith("; Secure") && it.contains("HttpOnly; SameSite=Strict") })
            val cookie = cookies.single { it.startsWith("Set-Cookie: teslink_viewer=") }
                .removePrefix("Set-Cookie: ").split(';').map { it.trim() }
            assertTrue(cookie.containsAll(listOf("Secure", "HttpOnly", "SameSite=Strict", "Path=/api/projection")))
            val session = request("GET /api/projection/session", extra = "Cookie: " + cookie.first() + "\r\n")
            assertTrue(session.startsWith("HTTP/1.1 200"))
        } finally {
            server.close()
            access.setReady(false)
            access.forgetAll()
        }
    }
}
