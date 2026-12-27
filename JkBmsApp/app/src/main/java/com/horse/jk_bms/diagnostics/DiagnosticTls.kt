package com.horse.jk_bms.diagnostics

import android.content.Context
import com.horse.jk_bms.R
import java.security.KeyStore
import java.security.cert.CertificateFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory

object DiagnosticTls {
    @Volatile private var factory: SSLSocketFactory? = null

    @Synchronized
    fun socketFactory(context: Context): SSLSocketFactory {
        factory?.let { return it }
        val root = context.resources.openRawResource(R.raw.isrg_root_x1).use {
            CertificateFactory.getInstance("X.509").generateCertificate(it)
        }
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("isrg-root-x1", root)
        }
        val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
        return SSLContext.getInstance("TLS").apply { init(null, trust.trustManagers, null) }.socketFactory.also {
            factory = it
        }
    }
}
