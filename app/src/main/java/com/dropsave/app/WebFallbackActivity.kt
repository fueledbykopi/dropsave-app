package com.dropsave.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.dropsave.app.ui.theme.DropSaveTheme
import com.dropsave.app.ui.theme.LocalIosColors
import org.json.JSONObject

private const val WEB_FALLBACK_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36"

private data class FallbackProvider(val name: String, val url: String)

private val PROVIDERS = listOf(
    FallbackProvider("SnapSave", "https://snapsave.app/id"),
    FallbackProvider("FastDL", "https://fastdl.app/id"),
    FallbackProvider("SSSInstagram", "https://sssinstagram.com/id")
)

class WebFallbackActivity : ComponentActivity() {

    companion object {
        const val EXTRA_ITEM_ID = "extra_item_id"
        const val EXTRA_TARGET_URL = "extra_target_url"
        const val EXTRA_DOWNLOAD_URL = "extra_download_url"
        const val EXTRA_USER_AGENT = "extra_user_agent"
        const val EXTRA_COOKIES = "extra_cookies"
    }

    private var resultSent = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val itemId = intent.getStringExtra(EXTRA_ITEM_ID).orEmpty()
        val targetUrl = intent.getStringExtra(EXTRA_TARGET_URL).orEmpty()

        setContent {
            DropSaveTheme {
                WebFallbackScreen(
                    targetUrl = targetUrl,
                    onClose = {
                        setResult(Activity.RESULT_CANCELED)
                        finish()
                    },
                    onInterceptedDownload = { downloadUrl, userAgent, cookies ->
                        if (!resultSent) {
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
                    }
                )
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun WebFallbackScreen(
    targetUrl: String,
    onClose: () -> Unit,
    onInterceptedDownload: (downloadUrl: String, userAgent: String, cookies: String) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalIosColors.current

    var selectedProvider by remember { mutableIntStateOf(0) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    // Salin link ke clipboard otomatis agar mudah ditempel jika input tidak terisi otomatis
    LaunchedEffect(targetUrl) {
        if (targetUrl.isNotBlank()) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("DropSave URL", targetUrl))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.glassSurface)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                IconButton(onClick = onClose, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowBack,
                        contentDescription = "Kembali",
                        tint = colors.labelPrimary
                    )
                }
                Column {
                    Text(
                        text = "Web Fallback Downloader",
                        color = colors.labelPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Tekan Download — DropSave otomatis menangkap & menyimpan videonya",
                        color = colors.labelSecondary,
                        fontSize = 11.sp
                    )
                }
            }
            IconButton(
                onClick = { webViewRef?.reload() },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Muat ulang",
                    tint = colors.labelSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Provider Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.glassSurface)
                .padding(horizontal = 14.dp)
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PROVIDERS.forEachIndexed { idx, provider ->
                val active = selectedProvider == idx
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (active) colors.accent else colors.pillBackground,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            selectedProvider = idx
                            webViewRef?.loadUrl(provider.url)
                        }
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = provider.name,
                            color = if (active) Color.White else colors.labelSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        if (isLoading && loadProgress < 100) {
            LinearProgressIndicator(
                progress = { (loadProgress / 100f).coerceIn(0.05f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp),
                color = colors.accent,
                trackColor = colors.pillBackground
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color.White)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    WebView(ctx).apply {
                        webViewRef = this
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            databaseEnabled = true
                            loadWithOverviewMode = true
                            useWideViewPort = true
                            setSupportMultipleWindows(false)
                            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            userAgentString = WEB_FALLBACK_UA
                        }

                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)

                        // Tangkap langsung URL download saat tombol Download di SnapSave/FastDL/SSS diklik!
                        setDownloadListener { url, userAgent, _, _, _ ->
                            if (url.startsWith("http://") || url.startsWith("https://")) {
                                val cookies = cm.getCookie(url).orEmpty()
                                onInterceptedDownload(url, userAgent.ifBlank { WEB_FALLBACK_UA }, cookies)
                            }
                        }

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                loadProgress = newProgress
                                if (newProgress >= 100) isLoading = false
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val url = request?.url?.toString().orEmpty()
                                val lower = url.lowercase()

                                // Blokir deep link / popup iklan
                                if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                                    return true
                                }
                                if (isBlockedAdUrl(lower)) {
                                    return true
                                }

                                // Jika link langsung ke file MP4 / CDN download, langsung tangkap!
                                if (isDirectMediaDownloadUrl(lower)) {
                                    val cookies = cm.getCookie(url).orEmpty()
                                    onInterceptedDownload(url, WEB_FALLBACK_UA, cookies)
                                    return true
                                }
                                return false
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                isLoading = true
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                isLoading = false
                                if (targetUrl.isNotBlank() && view != null) {
                                    val quoted = JSONObject.quote(targetUrl)
                                    val js = """
                                        (function() {
                                            var selectors = ['input[name="url"]', 'input#url', 'input#s_input', 'input[type="url"]', 'input[type="text"]'];
                                            for (var i = 0; i < selectors.length; i++) {
                                                var el = document.querySelector(selectors[i]);
                                                if (el && !el.value) {
                                                    var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
                                                    setter.call(el, $quoted);
                                                    el.dispatchEvent(new Event('input', { bubbles: true }));
                                                    el.dispatchEvent(new Event('change', { bubbles: true }));
                                                    break;
                                                }
                                            }
                                        })();
                                    """.trimIndent()
                                    view.evaluateJavascript(js, null)
                                }
                            }
                        }

                        loadUrl(PROVIDERS[0].url)
                    }
                }
            )
        }
    }
}

private fun isBlockedAdUrl(lowerUrl: String): Boolean {
    val adHosts = listOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com",
        "adsterra", "popads", "propellerads", "exoclick", "juicyads",
        "onclickperformance", "pushwelcome", "play.google.com/store"
    )
    return adHosts.any { it in lowerUrl }
}

private fun isDirectMediaDownloadUrl(lowerUrl: String): Boolean {
    return (".mp4" in lowerUrl && "snapsave.app/id" !in lowerUrl) ||
        "dl.snapcdn.app" in lowerUrl ||
        "rapidcdn.app" in lowerUrl ||
        "d.rapidcdn.app" in lowerUrl ||
        ("cdninstagram.com" in lowerUrl && ("/o1/v/" in lowerUrl || "video" in lowerUrl)) ||
        "media.fastdl.app" in lowerUrl
}
