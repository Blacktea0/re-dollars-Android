package mk.ry.redollars.net

import mk.ry.redollars.di.AppModule
import okhttp3.CertificatePinner
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * Live TLS handshake checks against the real hosts (needs network egress).
 * Run explicitly with LIVE_CERT_TESTS=true; each host reports independently.
 */
class CertificatePinsLiveTest {
    private fun liveEnabled(): Boolean = System.getenv("LIVE_CERT_TESTS") == "true"

    private fun client(hosts: List<String>, pins: List<String>): OkHttpClient {
        val builder = CertificatePinner.Builder()
        hosts.forEach { host -> pins.forEach { pin -> builder.add(host, pin) } }
        return OkHttpClient.Builder().certificatePinner(builder.build()).build()
    }

    private fun get(client: OkHttpClient, host: String): Int =
        client.newCall(Request.Builder().url("https://$host/").build()).execute().use { it.code }

    /** OkHttp may retry another route/TLS spec after a pin failure and surface that later
     *  error instead; the original pinning failure is then attached as a suppressed exception. */
    private fun pinningFailure(t: Throwable): SSLPeerUnverifiedException? {
        val seen = mutableSetOf<Throwable>()
        val queue = ArrayDeque(listOf(t))
        while (queue.isNotEmpty()) {
            val e = queue.removeFirst()
            if (!seen.add(e)) continue
            if (e is SSLPeerUnverifiedException && e.message.orEmpty().contains("Certificate pinning failure")) return e
            e.cause?.let(queue::add)
            queue.addAll(e.suppressed)
        }
        return null
    }

    private fun assertPinFailure(client: OkHttpClient, host: String, label: String) {
        val thrown = try {
            val code = get(client, host)
            fail("$label pins unexpectedly accepted $host with HTTP $code")
            return
        } catch (e: java.io.IOException) {
            e
        }
        val pinFailure = pinningFailure(thrown)
        if (pinFailure == null) {
            thrown.printStackTrace()
            fail("$label $host failed, but not with a pinning failure: $thrown")
        }
        println("$label $host FAIL ${pinFailure!!.message?.lineSequence()?.first()} (surfaced as ${thrown.javaClass.simpleName})")
    }

    // A host can alternate between authorized issuers. Test the deployed client,
    // without assuming that a particular historical issuer is active today.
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

    /** Obsolete leaf pins (pre-v1.4.1 *.ry.mk leaves) are rejected by every ry.mk host. */
    @Test
    fun obsoleteLeafPinsFail() {
        assumeTrue(liveEnabled())
        val obsolete = listOf(
            "sha256/Nna/qm7tawbg1k2+WPynsaxzTVl+fpU2LLouasFdqP8=",
            "sha256/nWN7PSep5XDQdge5zK24CnCRXHr3KvzhKEGxsdqCX9E=",
            "sha256/lOsdd9qcRNoS+JkYZYpo5QwEoW4smzwhvpAPYORVkDk=",
        )
        listOf("rd.ry.mk", "up.ry.mk", "auth.ry.mk").forEach { host ->
            assertPinFailure(client(listOf(host), obsolete), host, "OBSOLETE")
        }
    }

    @Test
    fun websocketOpensWithProductionPins() {
        assumeTrue(liveEnabled())
        val opened = CountDownLatch(1)
        val failure = AtomicReference<Throwable?>()
        val ws = AppModule.provideOkHttp().newWebSocket(
            Request.Builder().url("wss://rd.ry.mk/ws").build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    println("WEBSOCKET rd.ry.mk OPEN HTTP ${response.code}")
                    opened.countDown()
                    webSocket.close(1000, "pin smoke complete")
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
