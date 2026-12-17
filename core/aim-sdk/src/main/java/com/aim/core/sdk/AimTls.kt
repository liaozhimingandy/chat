package com.aim.core.sdk

import android.content.Context
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Unified TLS trust configuration for AIM HTTP, WebSocket and other HTTPS requests.
 *
 * Trust anchor is the bundled public root CA (res/raw/root.crt, resource id `root`).
 * Hostname verification, certificate validity and chain verification remain fully enabled.
 * Never falls back to trusting all certificates.
 */
object AimTls {
    data class Material(val socketFactory: SSLSocketFactory, val trustManager: X509TrustManager)

    @Volatile private var cached: Material? = null

    fun material(context: Context): Material {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val app = context.applicationContext
            val resId = app.resources.getIdentifier("root", "raw", app.packageName)
            require(resId != 0) { "AIM root CA resource res/raw/root.crt is missing" }
            val ca = app.resources.openRawResource(resId).use { input ->
                CertificateFactory.getInstance("X.509").generateCertificate(input) as X509Certificate
            }
            val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
                setCertificateEntry("aim-root-ca", ca)
            }
            val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                init(keyStore)
            }
            val tm = tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
                ?: error("No X509TrustManager available for AIM root CA")
            val sslContext = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf(tm), SecureRandom())
            }
            return Material(sslContext.socketFactory, tm).also { cached = it }
        }
    }
}