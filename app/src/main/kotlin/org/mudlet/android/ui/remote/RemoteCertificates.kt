package org.mudlet.android.ui.remote

import android.content.Context
import android.util.Base64
import android.util.Log
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.cert.X509Certificate

/**
 * The certificate authorities the introducing server's TLS is checked against, as a PEM file for libdatachannel:
 * its OpenSSL reads no store of Android's own.
 */
internal object RemoteCertificates {
    private const val TAG = "RemoteCertificates"

    @Volatile private var written: String? = null

    /** The file's path, written once in the process; null if Android's store could not be read or the file written. */
    fun file(context: Context): String? {
        written?.let { return it }
        synchronized(this) {
            written?.let { return it }
            val pem = try {
                systemAuthorities()
            } catch (e: GeneralSecurityException) {
                Log.w(TAG, "Android's certificate authorities could not be read", e)
                return null
            } catch (e: IOException) {
                Log.w(TAG, "Android's certificate authorities could not be read", e)
                return null
            }
            val file = File(context.noBackupFilesDir, "remote/certificate-authorities.pem")
            return try {
                file.parentFile?.mkdirs()
                file.writeText(pem)
                file.path.also { written = it }
            } catch (e: IOException) {
                Log.w(TAG, "the certificate authorities could not be written", e)
                null
            }
        }
    }

    // The system's alone, those an app trusts by default from Android 7 on: a user's added authorities are not
    private fun systemAuthorities(): String {
        val store = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        val pem = StringBuilder()
        for (alias in store.aliases()) {
            if (!alias.startsWith("system:")) continue
            val certificate = store.getCertificate(alias) as? X509Certificate ?: continue
            pem.append(pem(certificate.encoded))
        }
        return pem.toString()
    }

    internal fun pem(der: ByteArray): String = "-----BEGIN CERTIFICATE-----\n" + Base64.encodeToString(der, Base64.DEFAULT) + "-----END CERTIFICATE-----\n"
}
