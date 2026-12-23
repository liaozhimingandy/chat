package com.aim.core.common

import android.content.Context
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Unified TLS trust configuration for AIM HTTP, WebSocket and other HTTPS requests.
 *
 * Trust anchors = Android system CAs + bundled custom root CA (`res/raw/root.crt`, resource id `root`).
 * Hostname verification, certificate validity and chain verification remain fully enabled.
 * Never falls back to trusting all certificates.
 *
 * 生产环境如使用自签/私有 CA 证书：将 PEM 格式根证书（或中间 CA 链）替换到 `app/src/main/res/raw/root.crt`
 * 与 `ca/root.crt` 即可；Go Core 通过 `AimSdkManager.readBundledCaPem()` 读取同一文件并注入 `tlsCaPem`。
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
            val bundledTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                init(keyStore)
            }
            val bundledTm = bundledTmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
                ?: error("No X509TrustManager available for AIM root CA")
            val systemTmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
                init(null as KeyStore?)
            }
            val systemTm = systemTmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
            val tm = if (systemTm != null && systemTm !== bundledTm) {
                CompositeTrustManager(listOf(systemTm, bundledTm))
            } else {
                bundledTm
            }
            val sslContext = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf(tm), SecureRandom())
            }
            return Material(sslContext.socketFactory, tm).also { cached = it }
        }
    }

    /**
     * Opens an HttpURLConnection whose HTTPS handshake trusts both system CAs and the bundled
     * AIM root CA. Plain http URLs are returned unchanged.
     */
    fun openConnection(context: Context, url: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        if (conn is HttpsURLConnection) {
            conn.sslSocketFactory = material(context).socketFactory
        }
        return conn
    }

    /** 同时信任 Android 系统 CA 与内置私有根 CA：任一信任链校验通过即可。 */
    private class CompositeTrustManager(
        private val delegates: List<X509TrustManager>,
    ) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {
            delegate("client", authType) { it.checkClientTrusted(chain, authType) }
        }

        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            delegate("server", authType) { it.checkServerTrusted(chain, authType) }
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> =
            delegates.flatMap { it.acceptedIssuers.asList() }.distinct().toTypedArray()

        private inline fun delegate(kind: String, authType: String, check: (X509TrustManager) -> Unit) {
            var last: CertificateException? = null
            for (tm in delegates) {
                try {
                    check(tm)
                    return
                } catch (e: CertificateException) {
                    last = e
                }
            }
            throw last ?: CertificateException("No trust manager accepted the $kind certificate")
        }
    }
}