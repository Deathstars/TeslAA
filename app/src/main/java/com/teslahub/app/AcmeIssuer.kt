// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.ExtensionsGenerator
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequestBuilder
import org.shredzone.acme4j.AccountBuilder
import org.shredzone.acme4j.Session
import org.shredzone.acme4j.Status
import org.shredzone.acme4j.challenge.Dns01Challenge
import org.shredzone.acme4j.connector.HttpConnector
import org.shredzone.acme4j.connector.NetworkSettings
import org.shredzone.acme4j.exception.AcmeRateLimitedException
import org.shredzone.acme4j.exception.AcmeRetryAfterException
import org.shredzone.acme4j.provider.letsencrypt.LetsEncryptAcmeProvider
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.time.Duration
import java.time.Instant

internal class SetupProblem(message: String) : Exception(message)
internal data class IssuedIdentity(val key: PrivateKey, val chain: List<X509Certificate>)

/** Single-name, interactive DNS-01 issuance. The DuckDNS credential never enters this layer. */
internal class AcmeIssuer(private val session: Session = productionSession()) {
    fun terms(): String = session.metadata.termsOfService?.toString()
        ?: throw SetupProblem("Let’s Encrypt did not provide its subscriber agreement.")

    fun issue(host: String, accountKey: KeyPair, acceptedTerms: String,
              publish: (String) -> Unit, clear: (String) -> Unit,
              progress: (String) -> Unit): IssuedIdentity {
        require(host == DuckDns.normalize(host))
        if (terms() != acceptedTerms) throw SetupProblem("The subscriber agreement changed. Open setup again.")
        try {
            progress("Requesting a certificate for $host…")
            val account = AccountBuilder().useKeyPair(accountKey).agreeToTermsOfService().create(session)
            val order = account.newOrder().domain(host).create()
            val auth = order.authorizations.single()
            if (auth.identifier.domain != host || auth.isWildcard)
                throw SetupProblem("Unexpected authorization from the certificate authority.")
            if (auth.status != Status.VALID) {
                val challenge = auth.findChallenge(Dns01Challenge::class.java)
                    ?: throw SetupProblem("Let’s Encrypt did not offer DNS verification.")
                val digest = challenge.digest
                try {
                    progress("Publishing the temporary TXT record and checking DNS…")
                    publish(digest)
                    progress("Waiting for Let’s Encrypt to verify the name…")
                    challenge.trigger()
                    poll(Status.VALID, { auth.update() }, { auth.status })
                } finally {
                    clear(digest)
                }
            }
            progress("Generating a new server key on this phone…")
            val server = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val request = JcaPKCS10CertificationRequestBuilder(X500Name("CN=$host"), server.public)
            val extensions = ExtensionsGenerator().apply {
                addExtension(Extension.subjectAlternativeName, false,
                    GeneralNames(GeneralName(GeneralName.dNSName, host)))
            }
            request.addAttribute(PKCSObjectIdentifiers.pkcs_9_at_extensionRequest, extensions.generate())
            val csr = request.build(JcaContentSignerBuilder("SHA256withRSA").build(server.private))
            poll(Status.READY, { order.update() }, { order.status })
            progress("Waiting for the certificate chain…")
            order.execute(csr.encoded)
            poll(Status.VALID, { order.update() }, { order.status })
            val cert = order.certificate ?: throw SetupProblem("No certificate was returned. Retry later.")
            cert.download()
            val chain = cert.certificateChain
            val leaf = chain.first()
            check(leaf.publicKey.encoded.contentEquals(server.public.encoded))
            check(leaf.subjectAlternativeNames?.any { it[0] == 2 && it[1] == host } == true)
            leaf.checkValidity()
            return IssuedIdentity(server.private, chain)
        } catch (_: AcmeRateLimitedException) {
            throw SetupProblem("Let’s Encrypt has limited new requests. Wait before trying again.")
        }
    }

    private fun poll(wanted: Status, refresh: () -> Unit, status: () -> Status) {
        val deadline = System.nanoTime() + 100_000_000_000L
        repeat(24) {
            var wait = 3000L
            try {
                refresh()
            } catch (later: AcmeRetryAfterException) {
                wait = maxOf(wait, Duration.between(Instant.now(), later.retryAfter).toMillis())
            }
            when (status()) {
                wanted -> return
                Status.PENDING, Status.PROCESSING, Status.READY -> Unit
                else -> throw SetupProblem("Let’s Encrypt did not validate the order. Check the DNS name and retry later.")
            }
            if (wait > (deadline - System.nanoTime()) / 1_000_000L) {
                throw SetupProblem("Certificate validation needs more time. Wait before retrying.")
            }
            Thread.sleep(wait)
        }
        throw SetupProblem("Certificate validation timed out. Check DNS and retry later.")
    }

    companion object {
        private fun productionSession(): Session {
            val provider = object : LetsEncryptAcmeProvider() {
                override fun createHttpConnector() = object : HttpConnector() {
                    override fun openConnection(url: URL, settings: NetworkSettings): HttpURLConnection {
                        check(url.protocol == "https" && url.host == "acme-v02.api.letsencrypt.org" &&
                            url.userInfo == null && url.port in listOf(-1,443))
                        return super.openConnection(url, settings).apply { instanceFollowRedirects = false }
                    }
                }
            }
            return Session(URI.create("acme://letsencrypt.org"), provider).apply {
                networkSettings().timeout = Duration.ofSeconds(15)
            }
        }
    }
}
