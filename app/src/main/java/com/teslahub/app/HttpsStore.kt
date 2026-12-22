// SPDX-License-Identifier: AGPL-3.0-or-later
package com.teslahub.app

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.system.Os
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Private to the controller process. Only isConfigured() is intended for the UI thread. */
internal object HttpsStore {
    private const val PROVIDER = "AndroidKeyStore"
    private const val ALIAS = "ram-auto.https.v1"
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val IV_SIZE = 12
    private const val TAG_BITS = 128
    private const val MAX_P12 = 256 * 1024
    private const val MAX_RECORD = 512 * 1024

    private fun file(context: Context): File {
        val dir = checkNotNull(context.noBackupFilesDir)
        check(dir.isDirectory)
        return File(dir, "ram-https.gcm")
    }

    private fun pending(dest: File) = File(dest.parentFile, dest.name + ".pending")

    // A failed or interrupted write must never cause an automatic switch to HTTP.
    fun isConfigured(context: Context): Boolean {
        val dest = file(context)
        return dest.exists() || pending(dest).exists()
    }

    private fun store() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun generateKey(): SecretKey {
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val spec = KeyGenParameterSpec.Builder(ALIAS, purposes)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
            .apply { init(spec) }.generateKey()
    }

    private fun InputStream.bounded(limit: Int): ByteArray {
        val buffer = ByteArray(limit + 1)
        try {
            var used = 0
            while (used < buffer.size) {
                val count = read(buffer, used, buffer.size - used)
                if (count < 0) break
                require(count > 0)
                used += count
            }
            require(used in 1..limit) { "Empty or oversized certificate file." }
            return buffer.copyOf(used)
        } finally {
            buffer.fill(0)
        }
    }

    /** Consumes the password. The picker grant and the original filename are not retained. */
    @Synchronized
    fun install(context: Context, uri: Uri, password: CharArray, hostname: String): ServerTls {
        try {
            require(uri.scheme == ContentResolver.SCHEME_CONTENT)
            val p12 = requireNotNull(context.contentResolver.openInputStream(uri)).use { it.bounded(MAX_P12) }
            try {
                return protect(context, p12, password, hostname)
            } finally {
                p12.fill(0)
            }
        } finally {
            password.fill('\u0000')
        }
    }

    /** The issuer's key never leaves this phone. Reuse the validated, atomic PKCS#12 path. */
    @Synchronized
    fun installIssued(context: Context, identity: IssuedIdentity, hostname: String): ServerTls {
        val password = java.util.UUID.randomUUID().toString().toCharArray()
        try {
            val ks = KeyStore.getInstance("PKCS12")
            ks.load(null, null)
            ks.setKeyEntry("ram", identity.key, password, identity.chain.toTypedArray())
            val bytes = java.io.ByteArrayOutputStream().use {
                ks.store(it, password)
                it.toByteArray()
            }
            try { return protect(context, bytes, password, hostname) }
            finally { bytes.fill(0) }
        } finally { password.fill('\u0000') }
    }

    private fun protect(context: Context, p12: ByteArray, password: CharArray, hostname: String): ServerTls {
        require(p12.size in 1..MAX_P12)
        val tls = ServerTls.fromPkcs12(p12, password, hostname)
        val host = tls.host.toByteArray(Charsets.UTF_8)
        // Length-prefixed host and UTF-16 code units, followed by the original PKCS#12.
        val size = 8L + host.size + 2L * password.size + p12.size
        require(size + IV_SIZE + TAG_BITS / 8 <= MAX_RECORD)
        val plain = ByteBuffer.allocate(size.toInt())
        try {
            plain.putInt(host.size).put(host).putInt(password.size)
            for (ch in password) plain.putChar(ch)
            plain.put(p12)
            val key = store().getKey(ALIAS, null) as? SecretKey ?: generateKey()
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(ALIAS.toByteArray())
            val iv = cipher.iv
            check(iv.size == IV_SIZE)
            val ciphertext = cipher.doFinal(plain.array())
            val dest = file(context)
            val temp = pending(dest)
            try {
                temp.outputStream().use {
                    it.write(iv)
                    it.write(ciphertext)
                    it.fd.sync()
                }
                // Same-directory POSIX rename replaces an older certificate atomically.
                Os.rename(temp.absolutePath, dest.absolutePath)
            } finally {
                if (temp.exists()) temp.delete()
            }
            return tls
        } finally {
            plain.array().fill(0)
        }
    }

    /** Only an unconfigured phone returns null. All decryption and certificate errors propagate. */
    @Synchronized
    fun load(context: Context): ServerTls? {
        if (!isConfigured(context)) return null
        val record = file(context).inputStream().use { it.bounded(MAX_RECORD) }
        require(record.size > IV_SIZE + TAG_BITS / 8)
        val key = checkNotNull(store().getKey(ALIAS, null) as? SecretKey)
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, record, 0, IV_SIZE))
        cipher.updateAAD(ALIAS.toByteArray())
        val plain = cipher.doFinal(record, IV_SIZE, record.size - IV_SIZE)
        try {
            val input = ByteBuffer.wrap(plain)
            val hostSize = input.int
            require(hostSize in 1..input.remaining())
            val host = String(plain, input.position(), hostSize, Charsets.UTF_8)
            input.position(input.position() + hostSize)
            val chars = input.int
            require(chars in 0..input.remaining() / 2)
            val password = CharArray(chars) { input.char }
            try {
                require(input.remaining() in 1..MAX_P12)
                val p12 = plain.copyOfRange(input.position(), plain.size)
                try {
                    return ServerTls.fromPkcs12(p12, password, host)
                } finally {
                    p12.fill(0)
                }
            } finally {
                password.fill('\u0000')
            }
        } finally {
            plain.fill(0)
        }
    }

    @Synchronized
    fun remove(context: Context) {
        val dest = file(context)
        store().deleteEntry(ALIAS)
        for (target in listOf(pending(dest), dest)) {
            check(!target.exists() || target.delete()) { "Could not remove the certificate." }
        }
    }
}
