package com.teslahub.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class LocalHttpServerTest {
    private val binding = LocalNetwork.Binding(InetAddress.getByName("127.0.0.1") as Inet4Address, 24, "test")

    @Test fun failedAcceptClosesTheListenerAndAllowsRebinding() {
        val attempts = AtomicInteger()
        val errors = CopyOnWriteArrayList<String>()
        val sockets = CopyOnWriteArrayList<ServerSocket>()
        val server = LocalHttpServer(
            readAsset = { byteArrayOf() }, onExternalConnection = {}, onRequestError = {},
            onListenerError = { errors.add(it) }, port = 0,
            socketFactory = {
                val socket = if (attempts.getAndIncrement() == 0) object : ServerSocket() {
                    override fun accept(): Socket = throw SocketException("Injected accept failure")
                } else ServerSocket()
                sockets.add(socket)
                socket
            }
        )
        try {
            server.reconcile(listOf(binding))
            await { errors.isNotEmpty() && server.boundAddresses().isEmpty() }
            assertTrue(errors.single().contains("Injected accept failure"))
            assertTrue(sockets.first().isClosed)

            server.reconcile(listOf(binding))
            assertEquals(listOf(binding), server.boundAddresses())
            assertEquals(2, attempts.get())
        } finally { server.close() }
    }

    @Test fun subnetChangeReplacesTheListenerEvenWhenTheIpIsUnchanged() {
        val sockets = CopyOnWriteArrayList<ServerSocket>()
        val server = LocalHttpServer(
            readAsset = { byteArrayOf() }, onExternalConnection = {}, onRequestError = {}, onListenerError = {},
            port = 0, socketFactory = { ServerSocket().also { sockets.add(it) } }
        )
        try {
            server.reconcile(listOf(binding))
            val changed = binding.copy(prefixLength = 16)
            server.reconcile(listOf(changed))
            assertTrue(sockets.first().isClosed)
            assertEquals(listOf(changed), server.boundAddresses())
            assertEquals(2, sockets.size)
            server.reconcile(emptyList())
            assertTrue(server.boundAddresses().isEmpty())
            assertTrue(sockets.last().isClosed)
        } finally { server.close() }
    }

    @Test fun healthEndpointRespondsThroughTheConfiguredClientPolicy() {
        val sockets = CopyOnWriteArrayList<ServerSocket>()
        val errors = CopyOnWriteArrayList<String>()
        val server = LocalHttpServer(
            readAsset = { byteArrayOf() }, onExternalConnection = {}, onRequestError = { errors.add(it) },
            onListenerError = { errors.add(it) }, port = 0,
            socketFactory = { ServerSocket().also { sockets.add(it) } },
            allowClient = { remote, _ -> remote == binding.address }
        )
        try {
            server.reconcile(listOf(binding))
            val result = ServerHealthCheck.check(binding, sockets.single().localPort)
            assertTrue(result.detail, result.passed)
            assertTrue(errors.toString(), errors.isEmpty())
        } finally { server.close() }
    }

    @Test fun directAndNamedHttpShareTheListenerAndRequireTheCorrectOrigin() {
        val domain = "phone-test.duckdns.org"
        val server = LocalHttpServer(readAsset = { "test page".toByteArray() }, httpAlias = domain,
            onExternalConnection = {}, onRequestError = {}, onListenerError = {},
            port = 0, allowClient = { _, _ -> true }, hotspotClient = { true })
        try {
            server.reconcile(listOf(binding))
            val port = server.boundPort(binding)
            val host = "$domain:$port"
            fun request(target: String, origin: String, path: String = "POST /api/test-touch") =
                Socket(binding.address, port).use { socket ->
                    socket.soTimeout = 2000
                    val request = "$path HTTP/1.1\r\nHost: $target\r\nOrigin: $origin\r\n\r\n"
                    socket.getOutputStream().write(request.toByteArray())
                    socket.getInputStream().bufferedReader().readText()
                }
            assertTrue(request(host, "http://$host", "GET /").endsWith("test page"))
            assertTrue(request(host, "http://$host").endsWith("Touch reached the phone."))
            assertTrue(request(host, "https://$host").startsWith("HTTP/1.1 403"))
            assertTrue(request(host, "http://127.0.0.1:$port").startsWith("HTTP/1.1 403"))
            assertTrue(request("other.duckdns.org:$port", "http://other.duckdns.org:$port").startsWith("HTTP/1.1 403"))
            assertTrue(request("$domain.evil.test:$port", "http://$domain.evil.test:$port").startsWith("HTTP/1.1 403"))
            assertTrue(ServerHealthCheck.check(binding,port).passed)
        } finally { server.close() }
    }

    @Test fun newBrowserPairsOnceAndOnlyAnActiveHotspotSessionCanResume() {
        val access = ProjectionVideo.access
        access.setReady(false)
        access.forgetAll()
        val onHotspot = java.util.concurrent.atomic.AtomicBoolean(false)
        fun createServer(listenPort: Int = 0) = LocalHttpServer(
            readAsset = { byteArrayOf() }, onExternalConnection = {}, onRequestError = {}, onListenerError = {},
            port = listenPort, allowClient = { remote, _ -> remote == binding.address },
            hotspotClient = { onHotspot.get() }
        )
        var server = createServer()
        try {
            server.reconcile(listOf(binding))
            val port = server.boundPort(binding)
            val host = "127.0.0.1:$port"
            fun request(action: String, headers: String = "", origin: String = "http://$host", authority: String = host) =
                Socket(binding.address, port).use { socket ->
                    socket.soTimeout = 2000
                    val lines = "$action HTTP/1.1\r\nHost: $authority\r\nOrigin: $origin\r\n$headers\r\n"
                    socket.getOutputStream().write(lines.toByteArray())
                    socket.getInputStream().bufferedReader().readText()
                }
            val open = "POST /api/projection/open"
            assertTrue(request(open).startsWith("HTTP/1.1 403"))
            val touch = "POST /api/test-touch"
            assertTrue(request(touch).startsWith("HTTP/1.1 403"))
            onHotspot.set(true)
            assertTrue(request(touch, origin = "http://elsewhere.test").startsWith("HTTP/1.1 403"))
            assertTrue(request(touch).endsWith("Touch reached the phone."))
            val waiting = request(open)
            assertTrue(waiting.startsWith("HTTP/1.1 503") && !waiting.contains("Set-Cookie:"))
            access.setReady(true)
            assertTrue(request(open, origin = "http://elsewhere.test").startsWith("HTTP/1.1 403"))
            assertTrue(request(open, authority = "elsewhere.test").startsWith("HTTP/1.1 403"))
            assertTrue(access.pairingCode() == null)
            val prompt = request(open)
            assertTrue(prompt.startsWith("HTTP/1.1 401") && !prompt.contains("Set-Cookie:"))
            val pin = "X-Pairing-Code: " + checkNotNull(access.pairingCode()) + "\r\n"
            assertTrue(request("GET /api/projection/video").startsWith("HTTP/1.1 403"))
            assertTrue(request("GET /api/state").startsWith("HTTP/1.1 404"))
            val response = request(open, pin)
            assertTrue(response.startsWith("HTTP/1.1 200"))
            assertTrue(response.contains("HttpOnly; SameSite=Strict; Path=/api/projection"))
            val drive = response.lineSequence().single { it.startsWith("X-Ram-Drive: ") }
            assertTrue(request("GET /api/projection/session").contains(drive))
            val cookie = "Cookie: " + response.substringAfter("Set-Cookie: ").substringBefore(';') + "\r\n"
            val saved = response.lineSequence().single { it.startsWith("Set-Cookie: " + access.cookieName + "=") }
            assertTrue(saved.endsWith("HttpOnly; SameSite=Strict; Path=/api/projection/open; Max-Age=31536000"))
            val trust = "Cookie: " + saved.substringAfter("Set-Cookie: ").substringBefore(';') + "\r\n"
            assertTrue(request("GET /api/projection/session", trust).startsWith("HTTP/1.1 403"))
            assertTrue(request(open, pin).startsWith("HTTP/1.1 409"))
            assertTrue(request("GET /api/projection/session", cookie).startsWith("HTTP/1.1 200"))
            val source = "GET /api/projection/ram-source.zip"
            assertTrue(request(source).startsWith("HTTP/1.1 403"))
            assertTrue(request(source, cookie).startsWith("HTTP/1.1 200"))
            assertTrue(request(source, cookie, "http://elsewhere.test").startsWith("HTTP/1.1 403"))
            assertTrue(request("GET /api/projection/session", cookie, "http://elsewhere.test").startsWith("HTTP/1.1 403"))
            onHotspot.set(false)
            assertTrue(request("GET /api/projection/session", cookie).startsWith("HTTP/1.1 403"))
            onHotspot.set(true)
            access.forget()
            assertTrue(request("GET /api/projection/session", cookie).startsWith("HTTP/1.1 403"))
            access.setReady(false)
            assertTrue(request(open, trust).startsWith("HTTP/1.1 503"))
            access.setReady(true)
            val resumed = request(open, trust)
            assertTrue(resumed.startsWith("HTTP/1.1 200") && !resumed.contains(cookie.substringAfter("Cookie: ").trim()))
            assertTrue(access.pairingCode() == null)
            assertTrue(resumed.contains(drive))

            // A DPI change replaces the listener at the same bookmark. The new drive ID
            // lets the browser request a fresh session with its saved phone credential.
            val lastSession = "Cookie: " + resumed.substringAfter("Set-Cookie: ").substringBefore(';') + "\r\n"
            server.reconcile(emptyList())
            access.setReady(false)
            server.close()
            server = createServer(port)
            server.reconcile(listOf(binding))
            val ended = request("GET /api/projection/session", lastSession)
            assertTrue(ended.startsWith("HTTP/1.1 403"))
            val nextDrive = ended.lineSequence().single { it.startsWith("X-Ram-Drive: ") }
            assertTrue(nextDrive != drive)
            assertTrue(request(open, trust).startsWith("HTTP/1.1 503"))
            access.setReady(true)
            val restarted = request(open, trust)
            assertTrue(restarted.startsWith("HTTP/1.1 200") && restarted.contains(nextDrive))
            assertTrue(access.pairingCode() == null)
            access.forgetAll()
            assertTrue(request(open, trust).startsWith("HTTP/1.1 401"))
        } finally {
            access.setReady(false)
            access.forgetAll()
            server.close()
        }
    }

    @Test fun onlyAnAuthenticatedProjectionSessionCanSignalThePhoneStart() {
        val access = ProjectionVideo.access
        ProjectionVideo.setActive(false)
        access.forgetAll()
        val clients = CopyOnWriteArrayList<Long>()
        val server = LocalHttpServer(readAsset = { byteArrayOf() }, port = 0,
            allowClient = { _, _ -> true }, hotspotClient = { true },
            onClientReady = { clients.add(it) })
        try {
            server.reconcile(listOf(binding))
            val port = server.boundPort(binding)
            val host = "127.0.0.1:$port"
            fun request(action: String, extra: String = "", origin: String = "http://$host") =
                Socket(binding.address, port).use { socket ->
                    socket.soTimeout = 2000
                    val lines = "$action HTTP/1.1\r\nHost: $host\r\nOrigin: $origin\r\n$extra\r\n"
                    socket.getOutputStream().write(lines.toByteArray())
                    socket.getInputStream().bufferedReader().readText()
                }
            val open = "POST /api/projection/open"
            val session = "GET /api/projection/session"
            assertTrue(request(open).startsWith("HTTP/1.1 503"))
            access.setReady(true)
            assertTrue(request("GET /api/health").startsWith("HTTP/1.1 200"))
            assertTrue(request("GET /").startsWith("HTTP/1.1 200"))
            assertTrue(request(open).startsWith("HTTP/1.1 401"))
            assertTrue(request(open, "X-Pairing-Code: wrong\r\n").startsWith("HTTP/1.1 401"))
            val paired = request(open, "X-Pairing-Code: ${access.pairingCode()}\r\n")
            assertTrue(paired.startsWith("HTTP/1.1 200"))
            val cookie = "Cookie: " + paired.substringAfter("Set-Cookie: ").substringBefore(';') + "\r\n"
            assertTrue(request(session).startsWith("HTTP/1.1 403"))
            assertTrue(request(session, cookie, "http://elsewhere.test").startsWith("HTTP/1.1 403"))
            assertTrue(clients.isEmpty())
            assertTrue(request(session, cookie).startsWith("HTTP/1.1 503"))
            await { clients.size == 1 }
            assertTrue(access.ownsGeneration(clients.single()))
            ProjectionVideo.setActive(true)
            assertTrue(request(session, cookie).startsWith("HTTP/1.1 200"))
            assertEquals(1, clients.size)
            ProjectionVideo.setActive(false)
            assertTrue(!access.ownsGeneration(clients.single()))
            assertTrue(request(session, cookie).startsWith("HTTP/1.1 403"))
            assertEquals(1, clients.size)
        } finally {
            ProjectionVideo.setActive(false)
            access.forgetAll()
            server.close()
        }
    }

    @Test fun connectionTestCanNeverClaimTheViewer() {
        val server = LocalHttpServer(readAsset = { byteArrayOf() }, port = 0,
            allowClient = { _, _ -> true }, hotspotClient = { true }, browserTest = true)
        try {
            server.reconcile(listOf(binding))
            val port = server.boundPort(binding)
            val result = Socket(binding.address, port).use {
                it.soTimeout = 2000
                val host = "127.0.0.1:$port"
                val lines = "POST /api/projection/open HTTP/1.1\r\nHost: $host\r\nOrigin: http://$host\r\n\r\n"
                it.getOutputStream().write(lines.toByteArray())
                it.getInputStream().bufferedReader().readText()
            }
            assertTrue(result.startsWith("HTTP/1.1 412") && !result.contains("Set-Cookie:"))
        } finally { server.close() }
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + 2_000_000_000
        while (!condition() && System.nanoTime() < deadline) Thread.sleep(10)
        assertTrue("Listener did not recover within two seconds", condition())
    }
}
