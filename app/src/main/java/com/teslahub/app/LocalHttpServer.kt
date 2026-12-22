package com.teslahub.app

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class LocalHttpServer(
    private val readAsset: (String) -> ByteArray,
    private val onExternalConnection: (String) -> Unit = { HubRuntime.recordExternalConnection(it) },
    private val onRequestError: (String) -> Unit = { HubRuntime.lastRequestError = it },
    private val onListenerError: (String) -> Unit = { HubRuntime.serverError = it },
    private val socketFactory: () -> ServerSocket = { ServerSocket() },
    private val port: Int = 8765,
    private val allowClient: (Inet4Address, LocalNetwork.Binding) -> Boolean = LocalNetwork::sameSubnet,
    private val onProjectionReport: (JSONObject) -> Unit = {},
    private val hotspotClient: (Inet4Address) -> Boolean = { false },
    private val browserTest: Boolean = false,
    private val onBrowserEvent: (BrowserContact.Event) -> Unit = {},
    private val tls: ServerTls? = null,
    private val httpAlias: String? = null,
    private val onClientReady: ((Long) -> Unit)? = null
) {
    private data class Listener(val binding: LocalNetwork.Binding, val socket: ServerSocket)
    // A new service gets a new ID. This is a reconnect hint, never an access credential.
    private val driveId = java.util.UUID.randomUUID().toString()
    private val listeners = mutableMapOf<String, Listener>()
    private val handlers = ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS, ArrayBlockingQueue(16))
    private val clients = ConcurrentHashMap<Socket, Listener>()
    @Volatile private var closed = false
    @Volatile var lastBindError: String? = null
        private set

    @Synchronized fun reconcile(found: List<LocalNetwork.Binding>) {
        if (closed) return
        lastBindError = null
        val bindings = found.associateBy { it.key }
        for (key in listeners.keys.toList()) {
            val existing = listeners.getValue(key)
            if (bindings[key] != existing.binding || existing.socket.isClosed) {
                listeners.remove(key)?.socket?.close()
                clients.forEach { (client, owner) -> if (owner === existing) client.close() }
            }
        }
        for (binding in found) {
            if (binding.key in listeners) continue
            var socket: ServerSocket? = null
            try {
                socket = tls?.listener() ?: socketFactory()
                socket.reuseAddress = true
                socket.bind(java.net.InetSocketAddress(binding.address, port), 8)
                val listener = Listener(binding, socket)
                listeners[binding.key] = listener
                thread(name = "TeslaHub-accept-${binding.key}", isDaemon = true) { acceptLoop(listener) }
            } catch (e: Exception) {
                try { socket?.close() } catch (_: Exception) { }
                listeners.remove(binding.key)
                lastBindError = "Could not bind ${binding.key}: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    @Synchronized fun boundAddresses(): List<LocalNetwork.Binding> =
        LocalNetwork.preferredOrder(listeners.values.filter { !it.socket.isClosed }.map { it.binding })

    @Synchronized internal fun boundPort(binding: LocalNetwork.Binding): Int =
        listeners.getValue(binding.key).socket.localPort

    private fun acceptLoop(listener: Listener) {
        val binding = listener.binding
        val serverSocket = listener.socket
        try {
            while (!closed && !serverSocket.isClosed) {
                val client = serverSocket.accept()
                val generation = ProjectionVideo.access.generation
                clients[client] = listener
                try {
                    handlers.execute {
                        try { handle(client, binding, generation) }
                        finally { clients.remove(client) }
                    }
                } catch (_: RejectedExecutionException) {
                    clients.remove(client)
                    client.close()
                }
            }
        } catch (e: Exception) {
            if (!closed && !serverSocket.isClosed) {
                onListenerError("Accept failed on ${binding.key}: ${e.javaClass.simpleName}: ${e.message.orEmpty()}")
            }
        } finally {
            try { serverSocket.close() } catch (_: Exception) { }
            synchronized(this) {
                // An old accept thread must never remove a replacement listener.
                if (listeners[binding.key] === listener) listeners.remove(binding.key)
            }
        }
    }

    private fun handle(client: Socket, binding: LocalNetwork.Binding, generation: Long) {
        client.use { socket ->
            try {
                socket.soTimeout = 5000
                val remote = socket.inetAddress as? Inet4Address
                val fromPhone = remote == binding.address
                if (remote != null && !fromPhone) onExternalConnection(remote.hostAddress ?: "Unknown")
                if (remote == null || !allowClient(remote, binding)) {
                    if (!fromPhone) onBrowserEvent(BrowserContact.Event.REJECTED)
                    onRequestError("Client outside allowed subnet")
                    respond(socket, 403, "text/plain", "Local subnet only".toByteArray())
                    return
                }
                if (tls != null) {
                    try { (socket as javax.net.ssl.SSLSocket).startHandshake() }
                    catch (_: java.io.IOException) {
                        if (!fromPhone) onBrowserEvent(BrowserContact.Event.TLS_ERROR)
                        return
                    }
                }
                val input = BufferedInputStream(socket.getInputStream())
                input.mark(3)
                if (tls == null && input.read() == 0x16 && input.read() == 0x03) {
                    if (!fromPhone) onBrowserEvent(BrowserContact.Event.HTTPS)
                    return
                }
                input.reset()
                val line = readLine(input) ?: return
                val parts = line.split(' ')
                if (parts.size != 3 || parts[2] != "HTTP/1.1" && parts[2] != "HTTP/1.0") {
                    respond(socket, 400, "text/plain", "Bad request".toByteArray())
                    return
                }
                val method = parts[0]
                val path = parts[1].substringBefore('?')
                val headers = mutableMapOf<String, String>()
                var count = 0
                while (true) {
                    val header = readLine(input) ?: return
                    if (header.isEmpty()) break
                    count++
                    if (count > 32) return
                    val colon = header.indexOf(':')
                    val name = header.substringBefore(':').lowercase()
                    if (colon < 1 || name != name.trim() || name in headers) {
                        respond(socket, 400, "text/plain", ByteArray(0))
                        return
                    }
                    headers[name] = header.substring(colon + 1).trim()
                }
                val host = headers["host"]?.lowercase()?.substringBefore(':')
                val scheme = if (tls != null) "https" else "http"
                val validHost = if (tls != null) host == tls.host else host != null &&
                    (host == binding.key || (binding.key != LocalRoutePolicy.ADDRESS && host == httpAlias))
                if (!validHost ||
                    !headers["host"].equals("$host:${socket.localPort}", ignoreCase = true)) {
                    if (!fromPhone) onBrowserEvent(BrowserContact.Event.BAD_HOST)
                    onRequestError("Rejected Host header")
                    respond(socket, 403, "text/plain", "Invalid host".toByteArray())
                    return
                }
                // A parked browser can verify the round trip before pairing, without opening a receiver.
                if (method == "POST" && path == "/api/test-touch") {
                    if (headers["origin"] == "$scheme://$host:${socket.localPort}" && hotspotClient(remote)) {
                        if (!fromPhone) onBrowserEvent(BrowserContact.Event.TOUCH)
                        respond(socket, 200, "text/plain", "Touch reached the phone.".toByteArray())
                    } else respond(socket, 403, "text/plain", ByteArray(0))
                    return
                }
                if (path.startsWith("/api/projection/")) {
                    val browserOrigin = "$scheme://$host:${socket.localPort}"
                    if (!hotspotClient(remote)) {
                        respond(socket, 403, "text/plain", "Connect to the phone’s hotspot first.".toByteArray())
                        return
                    }
                    if (browserTest) {
                        if (method == "POST" && path == "/api/projection/open" && headers["origin"] == browserOrigin)
                            respond(socket, 412, "text/plain", "Browser test only.".toByteArray())
                        else respond(socket, 403, "text/plain", ByteArray(0))
                        return
                    }
                    val cookie = headers["cookie"]
                    val address = remote.hostAddress.orEmpty()
                    fun authorized() = ProjectionVideo.access.permits(cookie, address)
                    when {
                        method == "POST" && path == "/api/projection/open" && headers["origin"] == browserOrigin -> {
                            val access = ProjectionVideo.access
                            when (val result = access.open(cookie, address, headers["x-pairing-code"], generation)) {
                                ProjectionAccess.Result.Waiting -> respond(socket, 503, "text/plain",
                                    "Waiting for Android Auto. Check the phone.".toByteArray())
                                ProjectionAccess.Result.Revoked -> respond(socket, 403, "text/plain",
                                    "The phone ended this connection.".toByteArray())
                                ProjectionAccess.Result.NeedsPin -> respond(socket, 401, "text/plain",
                                    "Enter the six digits shown on your phone to remember this browser.".toByteArray())
                                ProjectionAccess.Result.Invalid -> respond(socket, 401, "text/plain",
                                    "Incorrect PIN. Check the six digits on your phone.".toByteArray())
                                ProjectionAccess.Result.Throttled -> respond(socket, 429, "text/plain",
                                    "Too many attempts. Wait one minute before trying again.".toByteArray())
                                ProjectionAccess.Result.InUse -> respond(socket, 409, "text/plain",
                                    "Another browser is connected. On the phone, choose Permissions → Disconnect browser.".toByteArray())
                                ProjectionAccess.Result.StorageError -> respond(socket, 500, "text/plain",
                                    "The phone could not save this browser. Check storage and retry.".toByteArray())
                                is ProjectionAccess.Result.Opened -> {
                                    val flags = "; HttpOnly; SameSite=Strict"
                                    val secure = if (tls != null) "; Secure" else ""
                                    val cookies = listOfNotNull(
                                        "teslink_viewer=${result.token}$flags; Path=/api/projection; Max-Age=7200$secure",
                                        result.trusted?.let {
                                            "${access.cookieName}=$it$flags; Path=/api/projection/open; Max-Age=31536000$secure"
                                        })
                                    respond(socket, 200, "text/plain", ByteArray(0), cookies = cookies, includeDrive = true)
                                }
                            }
                        }
                        method == "GET" && path == "/api/projection/ram-source.zip" && authorized() &&
                            ("origin" !in headers || headers["origin"] == browserOrigin) ->
                            respond(socket, 200, "application/zip", readAsset("ram-source.zip"))
                        method == "GET" && path == "/api/projection/session" && ("origin" !in headers || headers["origin"] == browserOrigin) -> {
                            // Require the browser to return its session cookie. A page load, health
                            // check or PIN challenge alone must never launch Android Auto.
                            val allowed = authorized() && generation == ProjectionVideo.access.generation
                            val waiting = allowed && onClientReady != null && !ProjectionVideo.receiverReady
                            val status = when { !allowed -> 403; waiting -> 503; else -> 200 }
                            respond(socket, status, "text/plain", ByteArray(0), includeDrive = true)
                            if (waiting) onClientReady?.invoke(generation)
                        }
                        method == "POST" && path == "/api/projection/report" && authorized() &&
                            headers["origin"] == browserOrigin -> projectionReport(socket, input, headers)
                        method == "GET" && path == "/api/projection/video" && authorized() &&
                            headers["origin"] == browserOrigin -> {
                            val key = ProjectionWebSocket.acceptKey(headers)
                            if (key == null) respond(socket, 400, "text/plain", ByteArray(0))
                            else {
                                val mode = ProjectionWebSocket.Mode.offered(headers["sec-websocket-protocol"])
                                val margin = ProjectionWebSocket.sideMargin(headers["sec-websocket-protocol"])
                                val mediaCard = headers["sec-websocket-protocol"]?.split(',')?.any { it.trim() == "teslink.media" } == true
                                val viewer = ProjectionVideo.attach(mode, margin, mediaCard) { socket.close() }
                                if (viewer == null) respond(socket, 503, "text/plain", ByteArray(0))
                                else ProjectionWebSocket.serve(socket, input, key, ::authorized, viewer)
                            }
                        }
                        else -> respond(socket, 403, "text/plain", ByteArray(0))
                    }
                    return
                }
                if (method == "GET" && path == "/api/health") {
                    respond(socket, 200, "text/plain; charset=utf-8", ServerHealthCheck.BODY.toByteArray(StandardCharsets.UTF_8))
                    return
                }
                val files = mapOf(
                    "/" to Pair("web/index.html", "text/html; charset=utf-8"),
                    "/index.html" to Pair("web/index.html", "text/html; charset=utf-8"),
                    "/styles.css" to Pair("web/styles.css", "text/css; charset=utf-8"),
                    "/app.js" to Pair("web/app.js", "application/javascript; charset=utf-8"),
                    "/canvas-player.js" to Pair("web/canvas-player.js", "application/javascript; charset=utf-8"),
                    "/avc-worker.mjs" to Pair("web/avc-worker.mjs", "application/javascript; charset=utf-8"),
                    "/h264bsd/h264bsd.mjs" to Pair("web/h264bsd/h264bsd.mjs", "application/javascript; charset=utf-8"),
                    "/h264bsd/h264bsd.wasm" to Pair("web/h264bsd/h264bsd.wasm", "application/wasm"),
                    "/h264bsd/NOTICE" to Pair("web/h264bsd/NOTICE", "text/plain; charset=utf-8"),
                    "/projection-audio.js" to Pair("web/projection-audio.js", "application/javascript; charset=utf-8"),
                    "/projection.js" to Pair("web/projection.js", "application/javascript; charset=utf-8")
                )
                val file = files[path]
                if (method == "GET" && file != null) {
                    if (!fromPhone && (path == "/" || path == "/index.html")) onBrowserEvent(BrowserContact.Event.PAGE)
                    respond(socket, 200, file.second, readAsset(file.first), browserHost = host, decoderWorker = path == "/avc-worker.mjs")
                } else respond(socket, 404, "text/plain", "Not found".toByteArray())
            } catch (e: Exception) {
                if (socket.isClosed) return
                try { respond(socket, 500, "text/plain", "Server error".toByteArray()) } catch (_: Exception) { }
                onRequestError("Request error: ${e.javaClass.simpleName}")
            }
        }
    }

    private fun projectionReport(socket: Socket, input: InputStream, headers: Map<String, String>) {
        val size = headers["content-length"]?.toIntOrNull()
        if (size == null || size !in 1..512 || headers["content-type"]?.substringBefore(';') != "application/json") {
            respond(socket, 400, "text/plain", ByteArray(0))
            return
        }
        val body = ByteArray(size)
        DataInputStream(input).readFully(body)
        val report = try { JSONObject(String(body, StandardCharsets.UTF_8)) }
            catch (_: org.json.JSONException) {
                respond(socket, 400, "text/plain", ByteArray(0))
                return
            }
        HubRuntime.pingBrowser(false)
        onProjectionReport(report)
        respond(socket, 200, "text/plain", ByteArray(0))
    }

    private fun readLine(input: BufferedInputStream): String? {
        val bytes = java.io.ByteArrayOutputStream()
        while (bytes.size() < 8192) {
            val b = input.read()
            if (b < 0) return null
            if (b == 10) return bytes.toString("ISO-8859-1").trimEnd('\r')
            bytes.write(b)
        }
        return null
    }

    private fun respond(socket: Socket, code: Int, contentType: String, body: ByteArray,
        cookies: List<String> = emptyList(), includeDrive: Boolean = false, browserHost: String? = null, decoderWorker: Boolean = false) {
        val reason = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            412 -> "Precondition Failed"
            403 -> "Forbidden"
            404 -> "Not Found"
            409 -> "Conflict"
            429 -> "Too Many Requests"
            503 -> "Service Unavailable"
            else -> "Internal Server Error"
        }
        val driveHeader = if (includeDrive) "X-Ram-Drive: $driveId\r\n" else ""
        val setCookie = cookies.joinToString("") { "Set-Cookie: $it\r\n" }
        val wsScheme = if (tls != null) "wss" else "ws"
        val wsSource = browserHost?.let { " $wsScheme://$it:${socket.localPort}" }.orEmpty()
        val wasm = if (decoderWorker) " 'wasm-unsafe-eval'" else ""
        val headers = "HTTP/1.1 $code $reason\r\nContent-Type: $contentType\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\nContent-Security-Policy: default-src 'self'; script-src 'self'$wasm; style-src 'self'; connect-src 'self'$wsSource; media-src 'self' blob:; form-action 'none'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'\r\n${driveHeader}${setCookie}Connection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(headers.toByteArray(StandardCharsets.US_ASCII))
            write(body)
            flush()
        }
    }

    @Synchronized fun close() {
        closed = true
        listeners.values.forEach { try { it.socket.close() } catch (_: Exception) { } }
        listeners.clear()
        clients.keys.forEach { try { it.close() } catch (_: Exception) { } }
        clients.clear()
        handlers.shutdownNow()
        try { handlers.awaitTermination(1, TimeUnit.SECONDS) } catch (_: InterruptedException) { }
    }
}
