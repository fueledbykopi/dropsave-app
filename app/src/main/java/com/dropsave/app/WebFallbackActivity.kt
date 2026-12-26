package com.dropsave.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.dropsave.app.engine.SocialPlatform
import com.dropsave.app.ui.NativePalette
import com.dropsave.app.ui.NativeUi
import org.json.JSONObject
import java.io.ByteArrayInputStream

private const val WEB_FALLBACK_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36"

private data class FallbackProvider(val name: String, val url: String)

private fun providersForPlatform(platform: SocialPlatform): List<FallbackProvider> {
    return when (platform) {
        SocialPlatform.TIKTOK -> listOf(
            FallbackProvider("SnapTik", "https://snaptik.app/ID"),
            FallbackProvider("SSSTik", "https://ssstik.io/id"),
            FallbackProvider("SnapSave", "https://snapsave.app/id")
        )
        SocialPlatform.YOUTUBE -> listOf(
            FallbackProvider("SSYouTube", "https://ssyoutube.com/id/"),
            FallbackProvider("Y2Mate", "https://www.y2mate.com/id"),
            FallbackProvider("SnapSave", "https://snapsave.app/id")
        )
        SocialPlatform.FACEBOOK -> listOf(
            FallbackProvider("SnapSave", "https://snapsave.app/id"),
            FallbackProvider("FDown", "https://fdown.net/"),
            FallbackProvider("FastDL", "https://fastdl.app/id")
        )
        else -> listOf(
            FallbackProvider("SnapSave", "https://snapsave.app/id"),
            FallbackProvider("FastDL", "https://fastdl.app/id"),
            FallbackProvider("SSSIG", "https://sssinstagram.com/id"),
            FallbackProvider("SaveIG", "https://saveig.app/id")
        )
    }
}

class WebFallbackActivity : ComponentActivity() {

    companion object {
        const val EXTRA_ITEM_ID = "extra_item_id"
        const val EXTRA_TARGET_URL = "extra_target_url"
        const val EXTRA_DOWNLOAD_URL = "extra_download_url"
        const val EXTRA_USER_AGENT = "extra_user_agent"
        const val EXTRA_COOKIES = "extra_cookies"
    }

    private var resultSent = false
    private var selectedProvider = 0
    private var autoSubmittedForHost = ""
    private var webView: WebView? = null
    private lateinit var progressBar: ProgressBar
    private val providerTabs = mutableListOf<TextView>()
    private lateinit var palette: NativePalette

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        palette = NativeUi.palette(this)

        val itemId = intent.getStringExtra(EXTRA_ITEM_ID).orEmpty()
        val targetUrl = intent.getStringExtra(EXTRA_TARGET_URL).orEmpty()
        val platform = SocialPlatform.detect(targetUrl)
        val providers = providersForPlatform(platform)

        if (targetUrl.isNotBlank()) {
            val cb = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cb?.setPrimaryClip(ClipData.newPlainText("DropSave URL", targetUrl))
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Header Bar
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(palette.surface)
            setPadding(NativeUi.dp(context, 10), NativeUi.dp(context, 10), NativeUi.dp(context, 10), NativeUi.dp(context, 8))
        }

        val backBtn = TextView(this).apply {
            text = "←"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTextColor(palette.textPrimary)
            gravity = Gravity.CENTER
            background = NativeUi.rippleBg(context, palette.pill, 18)
            setOnClickListener {
                setResult(Activity.RESULT_CANCELED)
                finish()
            }
        }
        header.addView(backBtn, LinearLayout.LayoutParams(NativeUi.dp(this, 36), NativeUi.dp(this, 36)))

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(NativeUi.dp(context, 10), 0, NativeUi.dp(context, 8), 0)
        }
        titleCol.addView(TextView(this).apply {
            text = "${providers[0].name} • Dalam APK"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.textPrimary)
        })
        titleCol.addView(TextView(this).apply {
            text = "Tekan Download — video otomatis tersimpan"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(palette.textSecondary)
        })
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val reloadBtn = TextView(this).apply {
            text = "↻"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTextColor(palette.textPrimary)
            gravity = Gravity.CENTER
            background = NativeUi.rippleBg(context, palette.pill, 18)
            setOnClickListener {
                autoSubmittedForHost = ""
                webView?.reload()
            }
        }
        header.addView(reloadBtn, LinearLayout.LayoutParams(NativeUi.dp(this, 36), NativeUi.dp(this, 36)))
        root.addView(header)

        // Provider Switcher Row
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(palette.surface)
            setPadding(NativeUi.dp(context, 12), 0, NativeUi.dp(context, 12), NativeUi.dp(context, 10))
        }
        providers.forEachIndexed { idx, provider ->
            val tab = TextView(this).apply {
                text = provider.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, NativeUi.dp(context, 7), 0, NativeUi.dp(context, 7))
                setOnClickListener {
                    selectedProvider = idx
                    autoSubmittedForHost = ""
                    updateTabStyles()
                    webView?.loadUrl(provider.url)
                }
            }
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx > 0) marginStart = NativeUi.dp(this@WebFallbackActivity, 6)
            }
            providerTabs.add(tab)
            tabRow.addView(tab, lp)
        }
        updateTabStyles()
        root.addView(tabRow)

        // Progress Bar
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 10
            visibility = View.VISIBLE
        }
        root.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, NativeUi.dp(this, 3)))

        // Lightweight WebView with Ad/Tracker Blocker
        val wv = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = false
                cacheMode = WebSettings.LOAD_DEFAULT
                loadWithOverviewMode = true
                useWideViewPort = true
                setSupportMultipleWindows(false)
                mediaPlaybackRequiresUserGesture = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                userAgentString = WEB_FALLBACK_UA
            }

            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(this, true)

            setDownloadListener { url, userAgent, _, _, _ ->
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    val cookies = cm.getCookie(url).orEmpty()
                    deliverDownload(itemId, targetUrl, url, userAgent.ifBlank { WEB_FALLBACK_UA }, cookies)
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progressBar.progress = newProgress
                    progressBar.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val url = request?.url?.toString()?.lowercase().orEmpty()
                    if (isBlockedAdUrl(url)) {
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val url = request?.url?.toString().orEmpty()
                    val lower = url.lowercase()
                    if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                        return true
                    }
                    if (isBlockedAdUrl(lower)) {
                        return true
                    }
                    if (isDirectMediaDownloadUrl(lower)) {
                        val cookies = cm.getCookie(url).orEmpty()
                        deliverDownload(itemId, targetUrl, url, WEB_FALLBACK_UA, cookies)
                        return true
                    }
                    return false
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    progressBar.visibility = View.VISIBLE
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    progressBar.visibility = View.GONE
                    if (targetUrl.isNotBlank() && view != null) {
                        val host = runCatching { android.net.Uri.parse(url.orEmpty()).host.orEmpty() }.getOrDefault("")
                        val shouldAutoSubmit = host.isNotBlank() && autoSubmittedForHost != host
                        if (shouldAutoSubmit) autoSubmittedForHost = host
                        val quoted = JSONObject.quote(targetUrl)
                        val js = """
                            (function() {
                                var selectors = ['input[name="url"]', 'input[name="q"]', 'input#url', 'input#s_input', 'input#main_page_text', 'input[type="url"]', 'input[type="text"]'];
                                for (var i = 0; i < selectors.length; i++) {
                                    var el = document.querySelector(selectors[i]);
                                    if (el) {
                                        if (!el.value) {
                                            var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                                            setter.call(el, $quoted);
                                            el.dispatchEvent(new Event('input', { bubbles: true }));
                                            el.dispatchEvent(new Event('change', { bubbles: true }));
                                        }
                                        if (${if (shouldAutoSubmit) "true" else "false"}) {
                                            setTimeout(function() {
                                                var btn = document.querySelector('button[type="submit"], button#send, button#submit, button.btn-download, button.search-form__button');
                                                if (btn) btn.click();
                                            }, 350);
                                        }
                                        break;
                                    }
                                }
                            })();
                        """.trimIndent()
                        view.evaluateJavascript(js, null)
                    }
                }
            }
        }
        webView = wv
        root.addView(wv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        NativeUi.applyEdgeToEdge(this, root, palette)
        wv.loadUrl(providers[0].url)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (webView?.canGoBack() == true) {
                    webView?.goBack()
                } else {
                    setResult(Activity.RESULT_CANCELED)
                    finish()
                }
            }
        })
    }

    private fun updateTabStyles() {
        providerTabs.forEachIndexed { idx, tv ->
            val active = idx == selectedProvider
            tv.background = NativeUi.rippleBg(
                this,
                if (active) palette.igPink else palette.pill,
                10
            )
            tv.setTextColor(if (active) Color.WHITE else palette.textSecondary)
        }
    }

    private fun deliverDownload(
        itemId: String,
        targetUrl: String,
        downloadUrl: String,
        userAgent: String,
        cookies: String
    ) {
        if (resultSent) return
        resultSent = true
        val data = Intent().apply {
            putExtra(EXTRA_ITEM_ID, itemId)
            putExtra(EXTRA_TARGET_URL, targetUrl)
            putExtra(EXTRA_DOWNLOAD_URL, downloadUrl)
            putExtra(EXTRA_USER_AGENT, userAgent)
            putExtra(EXTRA_COOKIES, cookies)
        }
        setResult(Activity.RESULT_OK, data)
        finish()
    }

    override fun onDestroy() {
        webView?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.loadUrl("about:blank")
            wv.clearHistory()
            wv.clearCache(true)
            wv.removeAllViews()
            wv.destroy()
        }
        webView = null
        super.onDestroy()
    }
}

private fun isBlockedAdUrl(lowerUrl: String): Boolean {
    val adHosts = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "googletagmanager.com", "google-analytics.com", "adservice.google",
        "adsterra", "popads", "propellerads", "exoclick", "juicyads",
        "onclickperformance", "pushwelcome", "play.google.com/store",
        "taboola.com", "outbrain.com", "mgid.com", "yandex.ru/metrika",
        "facebook.net/en_us/fbevents"
    )
    return adHosts.any { it in lowerUrl }
}

private fun isDirectMediaDownloadUrl(lowerUrl: String): Boolean {
    return (".mp4" in lowerUrl && "snapsave.app/id" !in lowerUrl) ||
        ".mp3" in lowerUrl ||
        "dl.snapcdn.app" in lowerUrl ||
        "d.rapidcdn.app" in lowerUrl ||
        "rapidcdn.app" in lowerUrl ||
        ("snapinsta" in lowerUrl && "token=" in lowerUrl) ||
        ("cdninstagram.com" in lowerUrl && ("/o1/v/" in lowerUrl || "video" in lowerUrl)) ||
        "media.fastdl.app" in lowerUrl ||
        "googlevideo.com/videoplayback" in lowerUrl
}
