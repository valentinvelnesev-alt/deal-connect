package com.dealands.connect.model

import android.annotation.SuppressLint
import android.os.Build
import com.dealands.connect.DealApp
import com.dealands.connect.R
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Android 6 и 7 не знают корневой сертификат Let's Encrypt, которым подписан сервер подписок.
 * Для них добавляем корни ISRG к системным. На новых версиях используется только система.
 */
object Certificates {
    val factory: SSLSocketFactory? by lazy {
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.N_MR1) null else build()
    }

    private fun build(): SSLSocketFactory {
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null) }
        val reader = CertificateFactory.getInstance("X.509")
        listOf(R.raw.isrg_root_x1, R.raw.isrg_root_x2).forEachIndexed { index, id ->
            DealApp.context.resources.openRawResource(id).use { store.setCertificateEntry("isrg$index", reader.generateCertificate(it)) }
        }
        val both = Both(manager(null), manager(store))
        return SSLContext.getInstance("TLS").apply { init(null, arrayOf(both), null) }.socketFactory
    }

    private fun manager(store: KeyStore?): X509TrustManager =
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
            .trustManagers.filterIsInstance<X509TrustManager>().first()

    /** Цепочку проверяет система, а если корень ей незнаком — такая же проверка с корнями ISRG. */
    @SuppressLint("CustomX509TrustManager")
    private class Both(val system: X509TrustManager, val extra: X509TrustManager) : X509TrustManager {
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            try {
                system.checkServerTrusted(chain, authType)
            } catch (_: CertificateException) {
                extra.checkServerTrusted(chain, authType)
            }
        }

        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = system.checkClientTrusted(chain, authType)
        override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers + extra.acceptedIssuers
    }
}
