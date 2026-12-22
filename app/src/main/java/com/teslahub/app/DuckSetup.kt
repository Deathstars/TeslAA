// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.*
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Only the user can start a DNS change. The token is never saved, logged or sent to the car. */
internal object DuckSetup {
    private const val ACCOUNT_ALIAS = "ram-auto.acme.account.v1"
    private val main = Handler(Looper.getMainLooper())
    @Volatile var busy = false
        private set
    @Volatile private var detail: String? = null

    private var checkedHttp: LocalNetwork.Binding? = null
    fun httpMatches(binding: LocalNetwork.Binding) = checkedHttp === binding

    fun statusFor(binding: LocalNetwork.Binding?) = detail.takeIf { checkedHttp == null || checkedHttp === binding }

    fun dismissStatus() { if (!busy) detail = null }

    private fun stillHere(binding: LocalNetwork.Binding) = HubService.session() === binding &&
        !HubRuntime.localRouteRunning && !AndroidAutoController.teslaActive()

    /** No account registration, certificate or DNS mutation is needed for the read-only test. */
    fun showHttp(activity: Activity) {
        val binding = HubService.session() ?: return
        if (busy || !stillHere(binding) || HubRuntime.tlsHost != null) return
        // Only a hostname saved on this phone can be used by the legacy DNS tool.
        val saved = activity.getSharedPreferences("ram_ui", Context.MODE_PRIVATE)
            .getString("duck_name", null).orEmpty()
        val host = try { DuckDns.normalize(saved) } catch (_: SetupProblem) {
            detail = "Set up your own DuckDNS name first."
            return
        }
        AlertDialog.Builder(activity).setTitle("DuckDNS over HTTP")
            .setMessage("http://$host:8765/\n\nThe DNS record should point to " + binding.key +
                ". Check it with Google Public DNS, or update the record using the DuckDNS token. HTTP is unencrypted. Use only your private hotspot. No certificate will be requested.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Check DNS") { _, _ -> runHttp(binding, host, null) }
            .setNeutralButton("Update IP") { _, _ -> askToUpdate(activity, binding, host) }.show()
    }

    private fun askToUpdate(activity: Activity, binding: LocalNetwork.Binding, host: String) {
        val input = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            setSingleLine()
            hint = "Paste DuckDNS token"
        }
        val dialog = AlertDialog.Builder(activity).setTitle("Update only the IPv4 address?")
            .setMessage("Publish " + binding.key + " for " + host +
                ". This replaces the current IP. DuckDNS receives your token over HTTPS. TeslAA does not save it. No TXT records or certificates will change.")
            .setView(input).setNegativeButton("Cancel", null)
            .setPositiveButton("Update IP") { _, _ ->
                val token = input.text.toString().trim()
                input.text.clear()
                runHttp(binding, host, token)
            }.create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.setOnDismissListener { input.text.clear() }
        dialog.show()
    }

    private fun runHttp(binding: LocalNetwork.Binding, host: String, token: String?) {
        if (busy || !stillHere(binding) || HubRuntime.tlsHost != null) return
        busy = true
        checkedHttp = null
        detail = if (token == null) "Checking the DNS record…" else "Updating the IP and waiting for DNS…"
        thread(name = "Ram-HTTP-name") {
            var verified = false
            val outcome = try {
                val dns = DuckDns(token, host)
                if (token != null) dns.pointTo(binding.key)
                else dns.checkAddress(binding.key)
                verified = true
                "DNS matches the hotspot. Tap Test touch in the car."
            } catch (e: SetupProblem) {
                e.message ?: "DNS check failed."
            } catch (_: Exception) {
                "Unable to verify DNS. Check mobile data."
            }
            main.post {
                if (stillHere(binding)) {
                    if (verified) checkedHttp = binding
                    detail = outcome
                } else detail = "Hotspot changed. Check DNS again."
                busy = false
            }
        }
    }


    fun start(activity: Activity) {
        if (busy || HttpsSetup.busy) return
        val binding = HubService.session()
        if (binding == null || !stillHere(binding)) {
            detail = "Start Test browser connection only with your regular hotspot address first."
            return
        }
        busy = true
        checkedHttp = null
        detail = "Checking the Let’s Encrypt directory…"
        thread(name = "Ram-ACME-terms") {
            val terms = try {
                val link = AcmeIssuer().terms()
                val uri = Uri.parse(link)
                require(uri.scheme == "https" && uri.host == "letsencrypt.org" && uri.userInfo == null)
                link
            } catch (_: Exception) { null } catch (_: LinkageError) { null }
            main.post {
                busy = false
                detail = when {
                    terms == null -> "Could not open the Let’s Encrypt directory. Check internet access and retry."
                    !stillHere(binding) -> "Hotspot changed. Start the browser test again."
                    activity.isFinishing || activity.isDestroyed -> "Reopen DuckDNS setup."
                    else -> null
                }
                if (detail == null && terms != null) showForm(activity, binding, terms)
            }
        }
    }

    private fun showForm(activity: Activity, binding: LocalNetwork.Binding, terms: String) {
        val prefs = activity.getSharedPreferences("ram_ui", Context.MODE_PRIVATE)
        val name = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
            hint = "Dedicated DuckDNS name"
            setText(HubRuntime.tlsHost?.takeIf { it.endsWith(".duckdns.org") }
                ?: prefs.getString("duck_name", null))
        }
        val token = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            setSingleLine()
            hint = "Paste your DuckDNS token"
        }
        val agreement = CheckBox(activity).apply {
            text = "I control this dedicated hostname and agree to the Let’s Encrypt subscriber agreement."
        }
        fun link(label: String, url: String) = Button(activity).apply {
            text = label
            isAllCaps = false
            setOnClickListener {
                try { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                catch (_: Exception) { Toast.makeText(activity, "Open $url in a browser.", Toast.LENGTH_LONG).show() }
            }
        }
        val fields = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val p = (20 * resources.displayMetrics.density).toInt()
            setPadding(p, p / 2, p, p)
            addView(name)
            addView(link("Open DuckDNS", "https://www.duckdns.org/"))
            addView(token)
            addView(TextView(activity).apply {
                text = "Setup publishes the private hotspot IP " + binding.key +
                    " on this name, checks records via Google Public DNS and uses a temporary TXT record. " +
                    "DuckDNS receives the token. TeslAA does not save it. " +
                    "A certificate makes the name public. If needed the app creates a Let’s Encrypt account and replaces the local web certificate. Keep the hotspot on."
            })
            addView(link("Read subscriber agreement", terms))
            addView(agreement)
        }
        val dialog = AlertDialog.Builder(activity).setTitle("DuckDNS + Let’s Encrypt")
            .setView(ScrollView(activity).apply { addView(fields) })
            .setNegativeButton("Cancel", null).setPositiveButton("Set up HTTPS", null).create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.setOnDismissListener { token.text.clear() }
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (busy || !stillHere(binding)) {
                detail = "The hotspot changed. Reopen setup."
                dialog.dismiss()
                return@setOnClickListener
            }
            if (!agreement.isChecked) {
                agreement.error = "Review the agreement and confirm if you accept."
                agreement.requestFocus()
                return@setOnClickListener
            }
            val host = try { DuckDns.normalize(name.text.toString()) }
                catch (e: SetupProblem) { name.error = e.message; return@setOnClickListener }
            val dns = try { DuckDns(token.text.toString().trim(), host) }
                catch (e: SetupProblem) { token.error = e.message; return@setOnClickListener }
            dialog.dismiss()
            launch(activity.applicationContext, binding, host, dns, terms)
        }
    }

    private fun launch(context: Context, binding: LocalNetwork.Binding, host: String, dns: DuckDns, terms: String) {
        busy = true
        detail = "Updating DuckDNS. Keep the app open and the hotspot on…"
        thread(name = "Ram-ACME-DNS") {
            var completed = false
            var stage = "DuckDNS update"
            val outcome = try {
                val current = runCatching { HttpsStore.load(context) }.getOrNull()
                fun checkTether() {
                    if (HubService.session() !== binding) throw SetupProblem("Hotspot changed. Restart the test and try again.")
                }
                checkTether()
                dns.pointTo(binding.key)
                checkTether()
                val identity = if (current != null && current.host == host &&
                    current.expiresAt > System.currentTimeMillis() + TimeUnit.DAYS.toMillis(30)) {
                    current
                } else {
                    stage = "Certificate account setup"
                    detail = "Preparing the account key on this phone…"
                    val account = accountKey()
                    stage = "Let’s Encrypt validation"
                    val issued = AcmeIssuer().issue(host, account, terms,
                        { value -> checkTether(); dns.publish(value); checkTether() },
                        dns::clear, { progress -> detail = progress })
                    stage = "Installing the certificate"
                    detail = "Checking and storing the trusted certificate…"
                    HttpsStore.installIssued(context, issued, host)
                }
                val expiry = Instant.ofEpochMilli(identity.expiresAt).atZone(ZoneId.systemDefault()).toLocalDate()
                context.getSharedPreferences("ram_ui", Context.MODE_PRIVATE).edit()
                    .putString("duck_name", host).remove("hotspotAccepted").apply()
                completed = true
                "HTTPS ready until $expiry. Tap Test browser connection only again and open " + identity.url
            } catch (e: SetupProblem) {
                e.message ?: "Check the name and try again."
            } catch (_: Exception) {
                "$stage failed. Check connectivity, DNS and the phone clock before retrying."
            } catch (_: LinkageError) {
                "This phone cannot use automatic issuance. Use certificate import instead."
            }
            main.post {
                if (completed && HubService.session() === binding) NetworkControl.stopLauncher(context)
                detail = outcome
                busy = false
            }
        }
    }

    /** Separate from the web server key and from any other account on the phone. */
    internal fun accountKey(): KeyPair {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(ACCOUNT_ALIAS, null) as? PrivateKey
        if (existing != null) return KeyPair(store.getCertificate(ACCOUNT_ALIAS).publicKey, existing)
        val spec = KeyGenParameterSpec.Builder(ACCOUNT_ALIAS, KeyProperties.PURPOSE_SIGN)
            .setKeySize(2048)
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
            .build()
        return KeyPairGenerator.getInstance("RSA", "AndroidKeyStore").apply { initialize(spec) }.generateKeyPair()
    }
}
