package mk.ry.redollars.net

import android.content.SharedPreferences
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import mk.ry.redollars.SessionInfo
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.util.concurrent.TimeUnit

@Serializable
internal class SiteCredentials(
    val uid: Long, val name: String, val hash: String, val cookies: String, val agent: String,
    val expiry: Map<String, Long> = emptyMap(),
) {
    fun info() = SessionInfo(uid, name, hash)

    fun updated(headers: List<String>, now: Long = System.currentTimeMillis()): SiteCredentials? {
        val url = Config.DOLLARS_POST_URL.toHttpUrl()
        val jar = cookies.split(';').map { it.trim() }.filter { '=' in it }
            .associate { it.substringBefore('=') to it.substringAfter('=') }.toMutableMap()
        val times = expiry.toMutableMap()
        for (header in headers) {
            val cookie = Cookie.parse(url, header) ?: continue
            if (!cookie.matches(url)) continue
            jar[cookie.name] = cookie.value
            times[cookie.name] = cookie.expiresAt
        }
        jar.keys.removeAll { (times[it] ?: Long.MAX_VALUE) <= now || jar[it].isNullOrEmpty() }
        if (uid <= 0 || agent.isBlank() || "chii_auth" !in jar) return null
        return SiteCredentials(uid, name, hash, jar.entries.joinToString("; ") { it.key + "=" + it.value }, agent, times)
    }
}

enum class PostOutcome { Sent, Rejected, Expired, Unknown, Stale }

internal fun postOutcome(code: Int, body: String, location: String? = null): PostOutcome {
    if (code == 401) return PostOutcome.Expired
    if (code in 300..399 && location != null) {
        val target = Config.DOLLARS_POST_URL.toHttpUrl().resolve(location)
        if (target?.host == "bgm.tv" && target.isHttps && target.port == 443 &&
            target.encodedPath == "/login") return PostOutcome.Expired
    }
    if (code !in 200..299) return PostOutcome.Unknown
    val data = runCatching { AppJson.parseToJsonElement(body).jsonObject }.getOrNull()
        ?: return PostOutcome.Unknown
    val status = (data["status"] as? JsonPrimitive)?.content
    return when {
        status == "ok" -> PostOutcome.Sent
        status == "loginrequired" || (data["error"] as? JsonPrimitive)?.content == "loginrequired" ->
            PostOutcome.Expired
        status in listOf("error", "failed", "false") -> PostOutcome.Rejected
        else -> PostOutcome.Unknown
    }
}

@Singleton
class SiteSession @Inject constructor(private val prefs: SharedPreferences, http: OkHttpClient) {
    private val client = http.newBuilder().cookieJar(CookieJar.NO_COOKIES)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(20, TimeUnit.SECONDS).build()
    private val posts = Mutex()
    private val key = "bangumi_session_v1"
    private var current = prefs.getString(key, null)?.let {
        runCatching { AppJson.decodeFromString(SiteCredentials.serializer(), it).updated(emptyList()) }.getOrNull()
    }
    var generation = 0L
        private set

    fun restore() = current?.info()

    fun replace(info: SessionInfo, cookies: String, agent: String): Boolean {
        val next = SiteCredentials(info.uid, info.name, info.formhash, cookies, agent)
            .updated(emptyList()) ?: return false
        generation++
        save(next)
        return true
    }

    fun clear() {
        generation++
        save(null)
    }

    private fun save(value: SiteCredentials?) {
        current = value
        prefs.edit().putString(key, value?.let { AppJson.encodeToString(SiteCredentials.serializer(), it) }).apply()
    }

    // All session mutations run on Main. Serialize posts so each sees its predecessor's Set-Cookie.
    suspend fun post(uid: Long, epoch: Long, text: String): PostOutcome = posts.withLock {
        if (generation != epoch) return@withLock PostOutcome.Stale
        val snapshot = current?.updated(emptyList()) ?: return@withLock PostOutcome.Expired
        if (snapshot.uid != uid) return@withLock PostOutcome.Stale
        val (result, headers) = withContext(Dispatchers.IO) {
            runCatching {
                val form = FormBody.Builder().add("message", text).apply {
                    if (snapshot.hash.isNotBlank()) add("formhash", snapshot.hash)
                }.build()
                val body = object : RequestBody() {
                    override fun contentType() = form.contentType()
                    override fun contentLength() = form.contentLength()
                    override fun writeTo(sink: BufferedSink) = form.writeTo(sink)
                    override fun isOneShot() = true
                }
                val request = Request.Builder().url(Config.DOLLARS_POST_URL)
                    .header("Origin", Config.BGM_HOST).header("Referer", Config.DOLLARS_URL)
                    .header("User-Agent", snapshot.agent).header("Cookie", snapshot.cookies)
                    .header("X-Requested-With", "XMLHttpRequest").post(body).build()
                client.newCall(request).execute().use {
                    postOutcome(it.code, it.peekBody(65536).string(), it.header("Location")) to it.headers("Set-Cookie")
                }
            }.getOrElse { PostOutcome.Unknown to emptyList() }
        }
        if (generation != epoch) return@withLock PostOutcome.Stale
        if (result == PostOutcome.Expired) save(null)
        else if (headers.isNotEmpty()) save(snapshot.updated(headers))
        result
    }
}
