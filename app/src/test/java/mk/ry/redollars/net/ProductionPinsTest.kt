package mk.ry.redollars.net

import java.security.KeyStore
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import org.junit.Assert.assertTrue
import javax.net.ssl.SSLPeerUnverifiedException
import mk.ry.redollars.di.AppModule
import org.junit.Assert.assertThrows
import org.junit.Test

class ProductionPinsTest {
    @Test fun eachProductionHostRequiresAMatchingPin() {
        val pinner = AppModule.provideOkHttp().certificatePinner
        // Use a real, unrelated JVM trust anchor so OkHttp can clean the chain.
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        val root = factory.trustManagers.filterIsInstance<X509TrustManager>().first()
            .acceptedIssuers.first { it.subjectX500Principal == it.issuerX500Principal &&
                it.subjectX500Principal.name.contains("DigiCert") }
        for (host in listOf("rd.ry.mk", "up.ry.mk", "auth.ry.mk", "lsky.ry.mk", "bgm.tv", "lain.bgm.tv")) {
            val failure = assertThrows(host, SSLPeerUnverifiedException::class.java) {
                pinner.check(host, listOf(root))
            }
            assertTrue(host, failure.message.orEmpty().contains("Certificate pinning failure"))
        }
    }
}
