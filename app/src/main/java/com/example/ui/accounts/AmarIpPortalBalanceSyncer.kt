package com.example.ui.accounts

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.example.core.security.KeystoreSecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume

val DEFAULT_AMARIP_PORTAL_URL: String
    get() {
        val raw = com.example.BuildConfig.DEFAULT_PORTAL_URL.trim()
        if (raw.isBlank() || raw.contains("your_", ignoreCase = true)) return ""
        return if (raw.startsWith("https://", ignoreCase = true) || raw.startsWith("http://", ignoreCase = true)) {
            raw
        } else {
            "https://$raw"
        }
    }

class PortalCredentialBridge(
    private val onCredentialsCaptured: (String, String) -> Unit
) {
    @JavascriptInterface
    fun onCredentialsSubmitted(username: String?, password: String?) {
        val u = username?.trim().orEmpty()
        val p = password.orEmpty()
        if (u.isNotEmpty() && p.isNotEmpty()) {
            onCredentialsCaptured(u, p)
        }
    }
}

fun normalizePortalUrl(raw: String?): String {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isBlank()) return DEFAULT_AMARIP_PORTAL_URL
    return when {
        trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true) -> trimmed
        else -> "https://$trimmed"
    }
}

fun buildPortalCredentialCaptureJs(): String = """
    (function() {
      try {
        if (window.__piCredHookInstalled) return;
        window.__piCredHookInstalled = true;

        function findUserInput(pwdEl) {
          var scope = (pwdEl && pwdEl.form) ? pwdEl.form : document;
          var candidates = scope.querySelectorAll('input:not([type="password"]):not([type="hidden"]):not([type="submit"]):not([type="button"]):not([type="checkbox"]):not([type="radio"])');
          for (var i = candidates.length - 1; i >= 0; i--) {
            var el = candidates[i];
            if (el.offsetParent !== null && (el.value || '').trim().length > 0) {
              return el;
            }
          }
          for (var j = candidates.length - 1; j >= 0; j--) {
            var el2 = candidates[j];
            if ((el2.value || '').trim().length > 0) {
              return el2;
            }
          }
          return candidates.length > 0 ? candidates[0] : null;
        }

        function captureNow() {
          try {
            if (!window.AndroidPortalBridge) return;
            var pwds = document.querySelectorAll('input[type="password"]');
            for (var i = 0; i < pwds.length; i++) {
              var pwdEl = pwds[i];
              var pVal = pwdEl.value || '';
              if (!pVal || pVal.length < 1) continue;
              var uEl = findUserInput(pwdEl);
              var uVal = uEl ? (uEl.value || '').trim() : '';
              if (!uVal) continue;
              var sig = uVal + '\u0000' + pVal;
              if (window.__piLastCapturedSig !== sig) {
                window.__piLastCapturedSig = sig;
                window.AndroidPortalBridge.onCredentialsSubmitted(uVal, pVal);
              }
              return;
            }
          } catch (ignored) {}
        }

        document.addEventListener('submit', captureNow, true);
        document.addEventListener('click', function(ev) {
          var t = ev && ev.target ? ev.target : null;
          if (t && (t.tagName === 'BUTTON' || t.type === 'submit' || (t.closest && t.closest('button,input[type="submit"],[role="button"]')))) {
            captureNow();
          }
        }, true);
        document.addEventListener('change', captureNow, true);
        document.addEventListener('keydown', function(ev) {
          if (ev && ev.key === 'Enter') captureNow();
        }, true);
      } catch (e) {}
    })();
""".trimIndent()

fun buildPortalAutoLoginJs(username: String, password: String): String {
    val quotedUser = JSONObject.quote(username)
    val quotedPwd = JSONObject.quote(password)
    return """
        (function() {
          try {
            var pwd = document.querySelector('input[type="password"]');
            if (!pwd || pwd.offsetParent === null) {
              return 'not_login_page';
            }
            if (window.__piAutoLoginSubmitted) {
              return 'already_submitted';
            }

            var scope = pwd.form || document;
            var candidates = scope.querySelectorAll('input[type="email"], input[type="tel"], input[type="text"], input:not([type])');
            var userInput = null;
            for (var i = 0; i < candidates.length; i++) {
              var c = candidates[i];
              if (c.offsetParent !== null && !c.disabled && !c.readOnly) {
                userInput = c;
                break;
              }
            }
            if (!userInput && candidates.length > 0) {
              userInput = candidates[0];
            }
            if (!userInput) {
              return 'missing_fields';
            }

            var nativeSetter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value');
            function applyValue(el, val) {
              if (nativeSetter && nativeSetter.set) {
                nativeSetter.set.call(el, val);
              } else {
                el.value = val;
              }
              el.dispatchEvent(new Event('input', { bubbles: true }));
              el.dispatchEvent(new Event('change', { bubbles: true }));
              el.dispatchEvent(new Event('blur', { bubbles: true }));
            }

            applyValue(userInput, $quotedUser);
            applyValue(pwd, $quotedPwd);

            var checkboxes = scope.querySelectorAll('input[type="checkbox"]');
            for (var k = 0; k < checkboxes.length; k++) {
              if (!checkboxes[k].checked) {
                checkboxes[k].click();
              }
            }

            window.__piAutoLoginSubmitted = true;

            var submitBtn = scope.querySelector('button[type="submit"], input[type="submit"]');
            if (!submitBtn) {
              var allBtns = scope.querySelectorAll('button');
              for (var b = 0; b < allBtns.length; b++) {
                var txt = (allBtns[b].innerText || '').toLowerCase();
                if (txt.indexOf('log') >= 0 || txt.indexOf('sign') >= 0 || txt.indexOf('submit') >= 0 || txt.indexOf('enter') >= 0) {
                  submitBtn = allBtns[b];
                  break;
                }
              }
            }

            if (submitBtn) {
              submitBtn.click();
              return 'submitted';
            }
            if (pwd.form) {
              if (typeof pwd.form.requestSubmit === 'function') {
                pwd.form.requestSubmit();
              } else {
                pwd.form.submit();
              }
              return 'submitted';
            }
            return 'missing_submit';
          } catch (e) {
            return 'error';
          }
        })();
    """.trimIndent()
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
        defaultCurrency: String,
        secretStore: KeystoreSecretStore? = null
    ): String? = withTimeoutOrNull(18_000L) {
        val targetUrl = normalizePortalUrl(portalUrl)
        val savedCreds = secretStore?.getPortalCredentials(targetUrl)
        val hasSessionCookies = runCatching {
            !CookieManager.getInstance().getCookie(targetUrl).isNullOrBlank()
        }.getOrDefault(false)
        if (!hasSessionCookies && savedCreds == null) {
            return@withTimeoutOrNull null
        }

        withContext(Dispatchers.Main.immediate) {
            var webView: WebView? = null
            val handler = Handler(Looper.getMainLooper())
            try {
                suspendCancellableCoroutine<String?> { cont ->
                    var settled = false
                    var autoLoginAttempts = 0

                    fun finish(result: String?) {
                        if (!settled) {
                            settled = true
                            handler.removeCallbacksAndMessages(null)
                            runCatching { CookieManager.getInstance().flush() }
                            if (cont.isActive) cont.resume(result)
                        }
                    }

                    fun scheduleBalanceProbe(view: WebView?, delaysMs: List<Long>, finishNullOnLast: Boolean) {
                        val js = buildPortalBalanceExtractorJs(defaultCurrency)
                        delaysMs.forEachIndexed { idx, delayMs ->
                            handler.postDelayed({
                                if (settled) return@postDelayed
                                view?.evaluateJavascript(js) { raw ->
                                    val cleaned = raw?.trim('"', ' ')
                                        ?.takeIf { it.isNotBlank() && it != "null" }
                                    if (!cleaned.isNullOrBlank()) {
                                        finish(cleaned)
                                    } else if (finishNullOnLast && idx == delaysMs.lastIndex) {
                                        finish(null)
                                    }
                                }
                            }, delayMs)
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
                                if (settled) return
                                val extractorJs = buildPortalBalanceExtractorJs(defaultCurrency)
                                handler.postDelayed({
                                    if (settled) return@postDelayed
                                    view?.evaluateJavascript(extractorJs) { raw ->
                                        val cleaned = raw?.trim('"', ' ')
                                            ?.takeIf { it.isNotBlank() && it != "null" }
                                        if (!cleaned.isNullOrBlank()) {
                                            finish(cleaned)
                                            return@evaluateJavascript
                                        }
                                        if (savedCreds != null && autoLoginAttempts < 2) {
                                            autoLoginAttempts++
                                            val autoJs = buildPortalAutoLoginJs(savedCreds.username, savedCreds.password)
                                            view.evaluateJavascript(autoJs) { status ->
                                                val cleanStatus = status?.trim('"', ' ').orEmpty()
                                                if (cleanStatus == "submitted") {
                                                    scheduleBalanceProbe(
                                                        view = view,
                                                        delaysMs = listOf(1800L, 3800L, 6200L),
                                                        finishNullOnLast = true
                                                    )
                                                } else {
                                                    scheduleBalanceProbe(
                                                        view = view,
                                                        delaysMs = listOf(1100L, 2500L),
                                                        finishNullOnLast = true
                                                    )
                                                }
                                            }
                                        } else {
                                            scheduleBalanceProbe(
                                                view = view,
                                                delaysMs = listOf(1100L, 2500L),
                                                finishNullOnLast = true
                                            )
                                        }
                                    }
                                }, 450L)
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

