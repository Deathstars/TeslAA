// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Locale
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** A single DNS identity. Only a public server chain trusted by Android is accepted on device. */
class ServerTls private constructor(
    val host: String, val expiresAt: Long, private val server: SSLContext, private val verifier: SSLContext
) {
    val url get() = "https://$host:8765/"

    internal fun listener(): SSLServerSocket =
        (server.serverSocketFactory.createServerSocket() as SSLServerSocket).apply {
            enabledProtocols = protocols(supportedProtocols)
            useClientMode = false
        }

    // Dial the exact local binding. Keep the DNS identity for SNI and standard hostname checks.
    internal fun probe(tcp: Socket, port: Int): SSLSocket {
        val socket = verifier.socketFactory.createSocket(tcp, host, port, true) as SSLSocket
        try {
            socket.soTimeout = 3000
            socket.enabledProtocols = protocols(socket.supportedProtocols)
            socket.sslParameters = socket.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            socket.startHandshake()
            return socket
        } catch (e: Exception) {
            socket.close()
            throw e
        }
    }

    companion object {
        private fun protocols(supported: Array<String>) =
            supported.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray().also { require(it.isNotEmpty()) }

        internal fun normalize(value: String): String {
            val name = value.trim().lowercase(Locale.ROOT)
            val parts = name.split('.')
            require(name.length in 4..253 && parts.size >= 2 &&
                parts.all { it.matches(Regex("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")) } &&
                parts.last().matches(Regex("[a-z]{2,63}"))) { "Enter the DNS hostname only." }
            return name
        }

        fun fromPkcs12(bytes: ByteArray, password: CharArray, hostname: String): ServerTls =
            parse(bytes, password, hostname, null)

        internal fun parse(bytes: ByteArray, password: CharArray, hostname: String, trust: KeyStore?): ServerTls {
            val host = normalize(hostname)
            require(password.isNotEmpty())
            val store = KeyStore.getInstance("PKCS12")
            bytes.inputStream().use { store.load(it, password) }
            val alias = store.aliases().toList().single { store.isKeyEntry(it) }
            val chain = store.getCertificateChain(alias).map { it as X509Certificate }.toTypedArray()
            val leaf = chain.first()
            leaf.checkValidity()
            require(leaf.basicConstraints < 0)
            require(leaf.extendedKeyUsage?.contains("1.3.6.1.5.5.7.3.1") != false)
            require(leaf.subjectAlternativeNames?.any { item ->
                item[0] == 2 && (item[1] as? String)?.equals(host, ignoreCase = true) == true
            } == true) { "The certificate needs this exact DNS name." }
            val trustManagers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            trustManagers.init(trust)
            val validator = trustManagers.trustManagers.filterIsInstance<X509TrustManager>().first()
            val auth = when (leaf.publicKey.algorithm) {
                "EC" -> "ECDHE_ECDSA"
                "RSA" -> "RSA"
                else -> error("Use a standard RSA or EC web certificate.")
            }
            validator.checkServerTrusted(chain, auth)
            val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            keys.init(store, password)
            val server = SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
            val verifier = SSLContext.getInstance("TLS").apply { init(null, trustManagers.trustManagers, null) }
            return ServerTls(host, leaf.notAfter.time, server, verifier)
        }
    }
}
