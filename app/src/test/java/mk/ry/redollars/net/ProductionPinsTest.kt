package mk.ry.redollars.net

import java.security.cert.Certificate
import mk.ry.redollars.di.AppModule
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test

class ProductionPinsTest {
    @Test fun standardTrustWithoutHostPins() {
        val client = AppModule.provideOkHttp()
        val defaults = OkHttpClient()
        assertSame(defaults.hostnameVerifier, client.hostnameVerifier)
        assertEquals(defaults.x509TrustManager!!::class, client.x509TrustManager!!::class)
        for (host in listOf("rd.ry.mk", "up.ry.mk", "auth.ry.mk", "lsky.ry.mk", "bgm.tv", "lain.bgm.tv")) {
            // A configured pin would require a nonempty matching chain here.
            // TLS trust validation itself is performed separately by the platform.
            client.certificatePinner.check(host, emptyList<Certificate>())
        }
    }
}
