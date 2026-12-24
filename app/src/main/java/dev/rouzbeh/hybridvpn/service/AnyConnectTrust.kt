package dev.rouzbeh.hybridvpn.service

import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Bridges Android's default trusted issuers into OpenConnect's native verifier.
 * The file contains public CA certificates and is published as a complete PEM bundle.
 */
internal object AnyConnectTrust {
    @Synchronized
    fun writeCaBundle(cacheDir: File): File {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        val issuers = factory.trustManagers.filterIsInstance<X509TrustManager>()
            .flatMap { it.acceptedIssuers.asList() }
        if (issuers.isEmpty()) throw IOException("Android trust store has no accepted issuers")

        val target = File(cacheDir, "anyconnect-ca-bundle.pem")
        val temporary = File.createTempFile("anyconnect-ca-", ".tmp", cacheDir)
        try {
            temporary.bufferedWriter(Charsets.US_ASCII).use { writer ->
                for (issuer in issuers) {
                    writer.appendLine("-----BEGIN CERTIFICATE-----")
                    writer.appendLine(android.util.Base64.encodeToString(issuer.encoded, android.util.Base64.NO_WRAP))
                    writer.appendLine("-----END CERTIFICATE-----")
                }
            }
            if (!temporary.renameTo(target)) throw IOException("Cannot publish Android trust bundle")
            return target
        } finally {
            temporary.delete()
        }
    }
}
