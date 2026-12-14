package mk.ry.redollars.net

import android.content.SharedPreferences
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import mk.ry.redollars.SessionInfo
import mk.ry.redollars.data.MessageRepository.AuthValidation
import mk.ry.redollars.data.checkIdentity
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class SiteSessionTest {
    private val original = SiteCredentials(9, "test", "", "chii_auth=a=b; aux=c", "agent")

    @Test fun versionLabelStaysOutOfHeaders() {
        assertTrue(Config.USER_AGENT.all { it.code in 32..126 })
    }

    @Test fun exactIdentityOnly() {
        val valid = AuthMeResult.Valid(AuthUserDto(9))
        assertEquals(AuthValidation.Valid, checkIdentity(9, valid))
        assertEquals(AuthValidation.Invalid, checkIdentity(8, valid))
        assertEquals(AuthValidation.Invalid, checkIdentity(0, valid))
        assertEquals(AuthValidation.Invalid, checkIdentity(9, AuthMeResult.Invalid))
        assertEquals(AuthValidation.NetworkError, checkIdentity(9, AuthMeResult.Error))
    }

    @Test fun onlyExplicitSuccessCounts() {
        assertEquals(PostOutcome.Sent, postOutcome(200, """{"status":"ok"}"""))
        assertEquals(PostOutcome.Rejected, postOutcome(200, """{"status":"error"}"""))
        assertEquals(PostOutcome.Unknown, postOutcome(200, """{"ok":true}"""))
        assertEquals(PostOutcome.Unknown, postOutcome(200, "<html>login</html>"))
        assertEquals(PostOutcome.Unknown, postOutcome(503, """{"status":"ok"}"""))
        assertEquals(PostOutcome.Unknown, postOutcome(403, "challenge"))
    }

    @Test fun requireExplicitLoginSignal() {
        assertEquals(PostOutcome.Expired, postOutcome(401, ""))
        assertEquals(PostOutcome.Expired, postOutcome(302, "", "/login?next=1"))
        assertEquals(PostOutcome.Unknown, postOutcome(302, "", "https://example.com/login"))
        assertEquals(PostOutcome.Expired, postOutcome(200, """{"status":"loginrequired"}"""))
    }

    @Test fun scopedCookieRotation() {
        val next = original.updated(listOf(
            "chii_auth=bad; Domain=example.com",
            "chii_auth=wrong; Path=/other",
            "aux=; Max-Age=0; Path=/",
        ))
        assertEquals("chii_auth=a=b", next?.cookies)
        assertEquals("chii_auth=next", next?.updated(listOf("chii_auth=next; Path=/; Secure"))?.cookies)
        assertNull(next?.updated(listOf("chii_auth=gone; Max-Age=0")))
        assertNull(next?.updated(emptyList(), Long.MAX_VALUE))
    }

    private fun preferences(): SharedPreferences {
        var stored: String? = null
        val editor = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences.Editor::class.java)) { self, m, args ->
            when (m.name) {
                "putString" -> { stored = args[1] as String?; self }
                "apply" -> null
                else -> error(m.name)
            }
        }
        return Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) { _, m, _ ->
            when (m.name) {
                "getString" -> stored
                "edit" -> editor
                else -> error(m.name)
            }
        } as SharedPreferences
    }

    @Test fun nativePostSerializesRotationAndDoesNotReplay() = runBlocking {
        val seen = mutableListOf<String?>()
        val http = OkHttpClient.Builder().addInterceptor {
            val req = it.request()
            assertEquals("https://bgm.tv/dollars?ajax=1", req.url.toString())
            assertTrue(req.body!!.isOneShot())
            seen.add(req.header("Cookie"))
            if (seen.size == 2) throw java.io.IOException("timeout")
            Response.Builder().request(req).code(200).message("OK").protocol(Protocol.HTTP_1_1)
                .header("Set-Cookie", "chii_auth=b; Path=/")
                .body("""{"status":"ok"}""".toResponseBody()).build()
        }.build()
        val prefs = preferences()
        val site = SiteSession(prefs, http)
        assertTrue(site.replace(original.info(), "chii_auth=a", "agent"))
        val epoch = site.generation
        val first = async { site.post(9, epoch, "one") }
        val second = async { site.post(9, epoch, "two") }
        assertEquals(PostOutcome.Sent, first.await())
        assertEquals(PostOutcome.Unknown, second.await())
        assertEquals(listOf("chii_auth=a", "chii_auth=b"), seen)
        assertEquals(original.info(), SiteSession(prefs, http).restore())
        site.clear()
        assertNull(SiteSession(prefs, http).restore())
        assertEquals(PostOutcome.Stale, site.post(9, epoch, "three"))
    }

    @Test fun staleResponseCannotRestorePreviousAccount() = runBlocking {
        val started = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val http = OkHttpClient.Builder().addInterceptor {
            started.countDown()
            resume.await(5, TimeUnit.SECONDS)
            Response.Builder().request(it.request()).code(200).message("OK").protocol(Protocol.HTTP_1_1)
                .header("Set-Cookie", "chii_auth=old; Path=/")
                .body("""{"status":"ok"}""".toResponseBody()).build()
        }.build()
        val prefs = preferences()
        val site = SiteSession(prefs, http)
        site.replace(original.info(), original.cookies, original.agent)
        val send = async { site.post(9, site.generation, "one") }
        yield()
        assertTrue(started.await(5, TimeUnit.SECONDS))
        site.clear()
        val other = SessionInfo(10, "other", "")
        site.replace(other, "chii_auth=new", "agent")
        resume.countDown()
        assertEquals(PostOutcome.Stale, send.await())
        assertEquals(other, SiteSession(prefs, http).restore())
    }
}
