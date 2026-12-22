// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import kotlin.concurrent.thread

/** Provision only while stopped. No server credentials are sent over the browser link. */
internal class HttpsSetup(
    private val activity: Activity,
    private val stopped: () -> Boolean,
    private val feedback: (String) -> Unit
) {
    fun show() {
        if (busy || !stopped()) return
        val configured = HttpsStore.isConfigured(activity)
        val dialog = AlertDialog.Builder(activity)
            .setTitle(if (configured) "HTTPS enabled" else "Set up HTTPS")
            .setMessage("Use a dedicated DNS hostname that resolves on the car to this phone’s ordinary hotspot IP. You need a password-protected .p12 or .pfx with its private key and trusted certificate chain. The file is stored encrypted on this phone.\n\nHTTPS replaces HTTP and the alternate Tesla address. Stop and import a renewed certificate before it expires. No domain yet? Keep using Test browser connection only.")
            .setPositiveButton(if (configured) "Replace certificate" else "Choose certificate") { _, _ ->
                val picker = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*").putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                try { activity.startActivityForResult(picker, PICK) }
                catch (_: RuntimeException) { feedback("Open a local certificate with the Android Files app.") }
            }
            .setNegativeButton("Cancel", null)
        if (configured) dialog.setNeutralButton("Remove") { _, _ ->
            AlertDialog.Builder(activity).setTitle("Remove HTTPS from this phone?")
                .setMessage("TeslAA will delete its local copy and return to unencrypted HTTP for future sessions. The original certificate file is unchanged.")
                .setNegativeButton("Keep HTTPS", null)
                .setPositiveButton("Remove HTTPS") { _, _ ->
                    runChange("Could not remove HTTPS.") {
                        HttpsStore.remove(activity.applicationContext)
                        "HTTPS removed. Use only your private hotspot."
                    }
                }.show()
        }
        dialog.show()
    }

    fun picked(uri: Uri) {
        if (busy || !stopped()) return
        val name = EditText(activity).apply {
            hint = "Hostname only, e.g. car.example.com"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        val pass = EditText(activity).apply {
            hint = "Certificate file password"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            isSaveEnabled = false
            setSingleLine()
        }
        val fields = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, 0, pad, 0)
            addView(name, -1, -2)
            addView(pass, -1, -2)
        }
        val dialog = AlertDialog.Builder(activity).setTitle("Install HTTPS certificate")
            .setMessage("Enter the exact DNS name in this certificate. Use a separate certificate for each phone.")
            .setView(fields).setNegativeButton("Cancel", null)
            .setPositiveButton("Install") { _, _ ->
                val host = name.text.toString()
                val password = CharArray(pass.length()) { pass.text[it] }
                pass.text.clear()
                if (busy || !stopped()) { password.fill('\u0000'); return@setPositiveButton }
                runChange("Import failed. Check the hostname, password, expiry and trusted certificate chain. Use a .p12 or .pfx under 256 KB.") {
                    try {
                        val tls = HttpsStore.install(activity.applicationContext, uri, password, host)
                        "HTTPS enabled. Test " + tls.url
                    } finally { password.fill('\u0000') }
                }
            }.create()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.setOnDismissListener { pass.text.clear() }
        dialog.show()
    }

    private fun runChange(error: String, task: () -> String) {
        if (busy || !stopped()) return
        busy = true
        feedback("Updating HTTPS settings…")
        thread(name = "Ram-identity") {
            val status = try { task() } catch (_: Exception) { error }
            activity.runOnUiThread {
                busy = false
                if (!activity.isFinishing && !activity.isDestroyed) feedback(status)
            }
        }
    }

    companion object {
        const val PICK = 36
        @Volatile var busy = false
            private set
    }
}
