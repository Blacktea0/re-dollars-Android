package mk.ry.redollars.net

import mk.ry.redollars.di.AppModule
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Live TLS handshake checks against the real hosts (needs network egress).
 * Run explicitly with LIVE_CERT_TESTS=true; each host reports independently.
 */
class CertificatePinsLiveTest {
    private fun liveEnabled(): Boolean = System.getenv("LIVE_CERT_TESTS") == "true"

    private fun get(client: OkHttpClient, host: String): Int =
        client.newCall(Request.Builder().url("https://$host/").build()).execute().use { it.code }

    private fun production(host: String) {
        assumeTrue(liveEnabled())
        val prod = AppModule.provideOkHttp().newBuilder().followRedirects(false).build()
        val code = get(prod, host)
        println("PROD $host HTTPS $code")
        assertTrue(code in 100..599)
    }

    @Test fun backend() = production("rd.ry.mk")
    @Test fun uploads() = production("up.ry.mk")
    @Test fun authentication() = production("auth.ry.mk")
    @Test fun media() = production("lsky.ry.mk")
    @Test fun bangumi() = production("bgm.tv")
    @Test fun avatars() = production("lain.bgm.tv")

    @Test
    fun websocketOpensWithPlatformTrust() {
        assumeTrue(liveEnabled())
        val opened = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val ws = AppModule.provideOkHttp().newWebSocket(
            Request.Builder().url("wss://rd.ry.mk/ws").build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    println("WEBSOCKET rd.ry.mk OPEN HTTP ${response.code}")
                    opened.countDown()
                    webSocket.close(1000, "TLS smoke complete")
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    failure.set(t)
                    opened.countDown()
                }
            },
        )
        assertTrue("WebSocket did not open in 20 seconds", opened.await(20, TimeUnit.SECONDS))
        ws.cancel()
        assertNull("WebSocket failed: ${failure.get()}", failure.get())
    }
}
