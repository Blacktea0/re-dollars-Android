package mk.ry.redollars.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.launch
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mk.ry.redollars.SessionInfo
import mk.ry.redollars.net.AppJson
import mk.ry.redollars.net.Config

private const val EXTRACT_JS = """
(function(){
  try {
    var fh = document.querySelector('input[name=formhash]');
    return JSON.stringify({
      uid: (typeof CHOBITS_UID !== 'undefined' && CHOBITS_UID) ? String(CHOBITS_UID) : null,
      formhash: fh ? fh.value : null,
      name: (typeof CHOBITS_USERNAME !== 'undefined') ? CHOBITS_USERNAME : null
    });
  } catch (e) { return null; }
})();
"""

/** Bangumi renders its ignore list into logged-in pages as the `data_ignore_users`
 *  global (mixed usernames and uids) — the same source user.ts reads on the web. */
private const val IGNORE_JS = """
(function(){
  try {
    if (typeof data_ignore_users === 'undefined' || !data_ignore_users) return null;
    return JSON.stringify(Array.prototype.map.call(data_ignore_users, String));
  } catch (e) { return null; }
})();
"""

/**
 * Installed on auth.ry.mk pages. rymk-auth's popup callback returns the JWT by calling
 * `window.opener.postMessage(...)`, and it guards that with `window.opener && ...`. A
 * top-level WebView load has no opener, so unless we plant one *before* the page's own
 * script runs, that guard short-circuits and the token is silently dropped. So this must
 * land at document-start; the getter (not a bare assignment) also survives the
 * `window.opener = null` a security-minded page may run first. window.name is set to the
 * popup name the web flow uses, and the shim carries no-op close/focus in case the page
 * calls them. It reports back via AndroidAuth.log so the debug log shows it ran.
 */
private const val OPENER_SHIM_JS = """
(function(){
  try { if (window.name !== 'rymk-auth') window.name = 'rymk-auth'; } catch (e) {}
  if (window.__rdAuthHook) return;
  window.__rdAuthHook = true;
  function jlog(m){ try { if (window.AndroidAuth && AndroidAuth.log) AndroidAuth.log(String(m)); } catch (e) {} }
  function forward(data){
    try {
      var s = (typeof data === 'string') ? data : JSON.stringify(data);
      if (window.AndroidAuth && AndroidAuth.deliver) AndroidAuth.deliver(s);
    } catch (e) { jlog('forward error: ' + e); }
  }
  var shim = {
    postMessage: function(data, targetOrigin){ forward(data); },
    close: function(){}, focus: function(){}, blur: function(){}
  };
  try {
    Object.defineProperty(window, 'opener', {
      configurable: true,
      get: function(){ return shim; },
      set: function(){}
    });
  } catch (e) {
    try { window.opener = shim; } catch (e2) { jlog('opener install failed: ' + e2); }
  }
  jlog('opener shim installed @ ' + location.origin + location.pathname);
})();
"""

private const val AUTH_ORIGIN = "https://auth.ry.mk"

/** Hosts this WebView may navigate to: the Bangumi mirrors (login, posting, the OAuth
 *  chain) and the rymk-auth server. Everything else leaves for the real browser, so a
 *  foreign page never runs with the AndroidAuth bridge or the logged-in
 *  Bangumi cookie jar attached. */
private val ALLOWED_NAV_HOSTS = setOf("bgm.tv", "bangumi.tv", "chii.in", "auth.ry.mk")

private fun isAllowedNavigation(uri: Uri): Boolean {
    if (uri.scheme != "https" || uri.port !in listOf(-1, 443)) return false
    val host = uri.host?.lowercase() ?: return false
    return host in ALLOWED_NAV_HOSTS || ALLOWED_NAV_HOSTS.any { host.endsWith(".$it") }
}

/** Exact origin checks used by JavaScript bridges. These are deliberately stricter
 * than the navigation allowlist: a malicious lookalike host must never receive a
 * bridge callback. */
private fun isAuthOrigin(uri: Uri): Boolean =
    uri.scheme.equals("https", ignoreCase = true) &&
        uri.host.equals("auth.ry.mk", ignoreCase = true) &&
        (uri.port == -1 || uri.port == 443)

private fun parseUrl(url: String?): Uri? =
    url?.let { runCatching { Uri.parse(it) }.getOrNull() }

private data class Parsed(val uid: Long?, val name: String?, val formhash: String?)

private fun parseSession(raw: String): Parsed? {
    val el = runCatching { AppJson.parseToJsonElement(raw) }.getOrNull() ?: return null
    val inner = (el as? JsonPrimitive)?.contentOrNull ?: return null
    if (inner == "null" || inner.isBlank()) return null
    val obj = runCatching { AppJson.parseToJsonElement(inner).jsonObject }.getOrNull() ?: return null
    val uid = obj["uid"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
    val formhash = obj["formhash"]?.jsonPrimitive?.contentOrNull
        ?.takeIf { it.isNotBlank() && it != "null" }
    val name = obj["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it != "null" }
    return Parsed(uid, name, formhash)
}

/** Unwraps the double-encoded IGNORE_JS result into the raw ignore-list entries.
 *  null (not empty) when the global is absent, so a logged-out page is a no-op. */
private fun parseIgnoreList(raw: String): List<String>? {
    val el = runCatching { AppJson.parseToJsonElement(raw) }.getOrNull() ?: return null
    val inner = (el as? JsonPrimitive)?.contentOrNull ?: return null
    if (inner == "null" || inner.isBlank()) return null
    return runCatching {
        AppJson.parseToJsonElement(inner).jsonArray.map { it.jsonPrimitive.content }
    }.getOrNull()
}

private data class AuthMessage(val ok: Boolean, val token: String?, val state: String?)

/** Parses a rymk-auth postMessage payload: `{type:'rymk_auth', ok, token, state}`. */
private fun parseAuthMessage(raw: String): AuthMessage? {
    val obj = runCatching { AppJson.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
    if (obj["type"]?.jsonPrimitive?.contentOrNull != "rymk_auth") return null
    return AuthMessage(
        ok = obj["ok"]?.jsonPrimitive?.booleanOrNull ?: false,
        token = obj["token"]?.jsonPrimitive?.contentOrNull,
        state = obj["state"]?.jsonPrimitive?.contentOrNull,
    )
}

/** Bridge for the rymk-auth flow. [onMessage] receives the postMessage payload from the
 * opener shim; [onDiag] surfaces the shim's own trace into the debug log. Both callbacks,
 * plus the WebView URL check, are marshalled to the UI thread here. */
private class AuthBridge(
    private val view: WebView,
    private val onMessage: (String) -> Unit,
    private val onDiag: (String) -> Unit,
) {
    @JavascriptInterface
    fun deliver(json: String) {
        view.post {
            val uri = parseUrl(view.url) ?: return@post
            if (!isAuthOrigin(uri)) {
                onDiag("rymk-auth bridge ignored message from ${uri.scheme}://${uri.host}${uri.path.orEmpty()}")
                return@post
            }
            onMessage(json)
        }
    }

    @JavascriptInterface
    fun log(msg: String) {
        // Never forward arbitrary page text to the application log.
    }
}

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun BangumiWebView(
    oauthUrl: String?,
    onFailure: () -> Unit,
    onResult: (SessionInfo, String, String) -> Unit,
    onLog: (String) -> Unit,
    onAuthToken: (String, String?) -> Unit,
    onIgnoreList: (List<String>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    AndroidView(
        modifier = modifier.fillMaxSize(),
        update = { container ->
            val view = container.getChildAt(0) as? WebView
            if (view != null && oauthUrl != null && container.tag != oauthUrl) {
                container.tag = oauthUrl
                view.loadUrl(oauthUrl)
            }
        },
        onRelease = { container: android.widget.FrameLayout ->
            val view = container.getChildAt(0) as? WebView
            container.removeAllViews()
            view?.destroy()
        },
        factory = { ctx ->
            val container = android.widget.FrameLayout(ctx)
            runCatching {
                WebView(ctx).apply {
                    container.addView(this)
                    var timeout: kotlinx.coroutines.Job? = null
                    fun startTimeout() {
                        timeout?.cancel()
                        timeout = scope.launch {
                            kotlinx.coroutines.delay(30_000)
                            if (parent === container) onFailure()
                        }
                    }
                    startTimeout()
                    val startLogin = oauthUrl == null
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(this, true)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.allowFileAccessFromFileURLs = false
                    settings.allowUniversalAccessFromFileURLs = false
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    addJavascriptInterface(
                        AuthBridge(
                            view = this,
                            onMessage = { raw ->
                                when (val msg = parseAuthMessage(raw)) {
                                    null -> onLog("rymk-auth: ignored unrecognized message")
                                    else -> {
                                        if (msg.ok && !msg.token.isNullOrBlank()) {
                                            onLog("rymk-auth: JWT received")
                                            if (parent === container) onAuthToken(msg.token, msg.state)
                                        } else {
                                            onLog("rymk-auth: login reported failure (ok=${msg.ok})")
                                        }
                                    }
                                }
                            },
                            onDiag = {},
                        ),
                        "AndroidAuth",
                    )

                    // Preferred: inject the opener shim at document-start, scoped to
                    // auth.ry.mk, so it is in place before the callback page's own script
                    // reads window.opener. Without this the postMessage silently no-ops.
                    // onPageStarted/onPageFinished re-inject as a backstop (guarded).
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                        runCatching {
                            WebViewCompat.addDocumentStartJavaScript(this, OPENER_SHIM_JS, setOf(AUTH_ORIGIN))
                        }
                            .onSuccess { onLog("rymk-auth: document-start shim registered") }
                            .onFailure { onLog("rymk-auth: document-start registration failed (${it.message}); using onPage fallback") }
                    } else {
                        onLog("rymk-auth: DOCUMENT_START_SCRIPT unsupported; using onPage fallback")
                    }

                    webViewClient = object : WebViewClient() {
                        private var done = false

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean {
                            val uri = request.url
                            if (isAllowedNavigation(uri)) return false
                            // Foreign http(s) links open in the browser; other schemes
                            // (intent:, tel:, custom app links) are dropped outright.
                            if (uri.scheme == "http" || uri.scheme == "https") {
                                runCatching {
                                    view.context.startActivity(
                                        Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }
                            return true
                        }

                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                            val uri = parseUrl(url)
                            if (view.parent !== container) return
                            startTimeout()
                            // Trace the OAuth redirect chain so a stall (bgm.tv second login,
                            // Cloudflare interstitial, unexpected page) is visible in the log.
                            if (uri != null && (isAuthOrigin(uri) || uri.path?.startsWith("/oauth/") == true)) {
                                onLog("rymk-auth nav: ${uri.scheme}://${uri.host}${uri.path.orEmpty()}")
                            }
                            // Backstop for WebView builds without DOCUMENT_START_SCRIPT: plant
                            // the opener shim as early as we can on auth.ry.mk pages. The
                            // __rdAuthHook guard makes a double install a no-op.
                            if (uri != null && isAuthOrigin(uri)) {
                                view.evaluateJavascript(OPENER_SHIM_JS, null)
                            }
                        }

                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
                            if (request.isForMainFrame && view.parent === container) onFailure()
                        }

                        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: android.webkit.WebResourceResponse) {
                            if (request.isForMainFrame && view.parent === container) onFailure()
                        }

                        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                            if (view.parent === container) onFailure()
                            return true
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            if (view.parent !== container || view.url != url) return
                            timeout?.cancel()
                            val uri = parseUrl(url)
                            // Last-chance shim install for auth.ry.mk pages that postMessage
                            // late (on load rather than during parse). Runs before the done
                            // gate so it isn't skipped once the session is already captured.
                            if (uri != null && isAuthOrigin(uri)) {
                                view.evaluateJavascript(OPENER_SHIM_JS, null)
                            }
                            if (done || container.tag != null || !startLogin || uri == null || uri.scheme != "https" ||
                                uri.host != "bgm.tv" || uri.port !in listOf(-1, 443) ||
                                uri.path?.startsWith("/oauth/") == true) return
                            view.evaluateJavascript(IGNORE_JS) { raw ->
                                if (view.parent === container && view.url == url) parseIgnoreList(raw)?.let(onIgnoreList)
                            }
                            view.evaluateJavascript(EXTRACT_JS) { raw ->
                                if (done || container.tag != null || view.parent !== container || view.url != url) return@evaluateJavascript
                                val parsed = parseSession(raw) ?: return@evaluateJavascript
                                // uid present => logged in. formhash is optional (posting
                                // doesn't need it), so we complete as soon as we know the uid.
                                val uid = parsed.uid?.takeIf { it > 0 } ?: return@evaluateJavascript
                                done = true
                                CookieManager.getInstance().flush()
                                onResult(
                                    SessionInfo(uid, parsed.name ?: uid.toString(), parsed.formhash.orEmpty()),
                                    cm.getCookie(Config.DOLLARS_URL).orEmpty(),
                                    settings.userAgentString,
                                )
                            }
                        }
                    }
                    if (startLogin) loadUrl(Config.BGM_HOST + "/login")
                }
            }.onFailure { container.post { if (container.isAttachedToWindow) onFailure() } }
            container
        },
    )
}
