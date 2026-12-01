package com.example.ui.accounts

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

const val DEFAULT_AMARIP_PORTAL_URL = "https://amarip.net"

fun normalizePortalUrl(raw: String?): String {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isBlank()) return DEFAULT_AMARIP_PORTAL_URL
    val lower = trimmed.lowercase().trimEnd('/')
    return when {
        lower == "https://amarip.net" ||
            lower == "http://amarip.net" ||
            lower == "https://amarip.net/#profile" ||
            lower == "http://amarip.net/#profile" -> DEFAULT_AMARIP_PORTAL_URL
        trimmed.startsWith("https://") || trimmed.startsWith("http://") -> trimmed
        else -> "https://$trimmed"
    }
}

fun buildPortalBalanceExtractorJs(defaultCurrency: String): String {
    val safeCurrency = defaultCurrency.trim().ifBlank { "BDT" }.replace("'", "")
    return """
        (function() {
          try {
            var pwd = document.querySelector('input[type="password"]');
            var pwdVisible = !!(pwd && pwd.offsetParent !== null);
            var bodyTxt = (document.body && document.body.innerText) ? document.body.innerText : '';
            if (!bodyTxt || bodyTxt.trim().length < 2) return '';

            function cleanNumMatch(raw, cur) {
              if (!raw) return '';
              var m = raw.match(/([-+]?\d{1,6}(?:[.,]\d{1,4})?)/);
              if (!m) return '';
              var num = m[1].replace(/,/g, '');
              if (/^0\d{7,}$/.test(num)) return '';
              var hasCur = /(bdt|tk|taka|usd|৳|\$)/i.test(raw);
              if (hasCur) {
                if (/৳/.test(raw)) return num + ' BDT';
                if (/\$/.test(raw)) return '$' + num;
                var unit = raw.match(/(bdt|tk|taka|usd)/i);
                return num + ' ' + (unit ? unit[1].toUpperCase() : cur);
              }
              return num + ' ' + cur;
            }

            var selectors = [
              '[class*="balance"]', '[id*="balance"]',
              '[class*="credit"]', '[id*="credit"]',
              '[class*="wallet"]', '[id*="wallet"]',
              '[class*="amount"]', '[data-balance]'
            ];
            for (var s = 0; s < selectors.length; s++) {
              var els = document.querySelectorAll(selectors[s]);
              for (var i = 0; i < els.length; i++) {
                var txt = (els[i].innerText || els[i].textContent || '').trim();
                if (!txt || txt.length > 80) continue;
                var m1 = txt.match(/(?:balance|credit|wallet|remaining|available|main)?\s*[:\-|\s]?\s*(?:bdt|tk|৳|usd|\$)?\s*([-+]?\d{1,6}(?:\.\d{1,4})?)\s*(?:bdt|tk|taka|৳|usd|\$)?/i);
                if (m1 && /\d/.test(m1[0])) {
                  var formatted = cleanNumMatch(m1[0], '$safeCurrency');
                  if (formatted) return formatted;
                }
              }
            }

            var lines = bodyTxt.split(/\r?\n/);
            for (var j = 0; j < lines.length; j++) {
              var line = lines[j].trim();
              if (!line || line.length > 100) continue;
              if (/(?:balance|credit|wallet|remaining\s+amount|main\s+balance)/i.test(line)) {
                var nextLine = (j + 1 < lines.length) ? lines[j + 1].trim() : '';
                var combined = line + ' ' + nextLine;
                var m2 = combined.match(/(?:bdt|tk|৳|usd|\$)?\s*([-+]?\d{1,6}(?:\.\d{1,4})?)\s*(?:bdt|tk|taka|৳|usd|\$)?/i);
                if (m2) {
                  var formatted2 = cleanNumMatch(m2[0], '$safeCurrency');
                  if (formatted2) return formatted2;
                }
              }
            }

            if (pwdVisible) return '';

            var curMatch = bodyTxt.match(/(?:৳|\$|BDT|TK)\s*([-+]?\d{1,6}(?:\.\d{1,4})?)|([-+]?\d{1,6}(?:\.\d{1,4})?)\s*(?:BDT|TK|Taka|৳)/i);
            if (curMatch) {
              return cleanNumMatch(curMatch[0], '$safeCurrency');
            }
            return '';
          } catch (e) {
            return '';
          }
        })();
    """.trimIndent()
}

object AmarIpPortalBalanceSyncer {

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun syncBalanceInBackground(
        context: Context,
        portalUrl: String,
        defaultCurrency: String
    ): String? = withTimeoutOrNull(12_000L) {
        val targetUrl = normalizePortalUrl(portalUrl)
        val hasSessionCookies = runCatching {
            !CookieManager.getInstance().getCookie(targetUrl).isNullOrBlank()
        }.getOrDefault(false)
        if (!hasSessionCookies) {
            return@withTimeoutOrNull null
        }

        withContext(Dispatchers.Main.immediate) {
            var webView: WebView? = null
            val handler = Handler(Looper.getMainLooper())
            try {
                suspendCancellableCoroutine<String?> { cont ->
                    var settled = false
                    fun finish(result: String?) {
                        if (!settled) {
                            settled = true
                            handler.removeCallbacksAndMessages(null)
                            runCatching { CookieManager.getInstance().flush() }
                            if (cont.isActive) cont.resume(result)
                        }
                    }

                    val wv = WebView(context.applicationContext).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                runCatching { CookieManager.getInstance().flush() }
                                val js = buildPortalBalanceExtractorJs(defaultCurrency)
                                val probeDelays = listOf(450L, 1400L, 2800L)
                                probeDelays.forEachIndexed { idx, delayMs ->
                                    handler.postDelayed({
                                        if (settled) return@postDelayed
                                        view?.evaluateJavascript(js) { raw ->
                                            val cleaned = raw?.trim('"', ' ')
                                                ?.takeIf { it.isNotBlank() && it != "null" }
                                            if (!cleaned.isNullOrBlank()) {
                                                finish(cleaned)
                                            } else if (idx == probeDelays.lastIndex) {
                                                finish(null)
                                            }
                                        }
                                    }, delayMs)
                                }
                            }
                        }
                    }
                    webView = wv
                    cont.invokeOnCancellation {
                        handler.removeCallbacksAndMessages(null)
                        runCatching {
                            wv.stopLoading()
                            wv.destroy()
                        }
                    }
                    wv.loadUrl(targetUrl)
                }
            } finally {
                handler.removeCallbacksAndMessages(null)
                runCatching { CookieManager.getInstance().flush() }
                runCatching {
                    webView?.stopLoading()
                    webView?.destroy()
                }
            }
        }
    }
}
