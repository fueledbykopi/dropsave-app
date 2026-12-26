package com.dropsave.app

import android.annotation.SuppressLint
import android.app.Activity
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
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.dropsave.app.engine.CookieHelper
import com.dropsave.app.ui.NativePalette
import com.dropsave.app.ui.NativeUi

private const val IG_CHROME_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.6778.135 Mobile Safari/537.36"

class InstagramLoginActivity : ComponentActivity() {

    private lateinit var palette: NativePalette
    private var webView: WebView? = null
    private lateinit var progressBar: ProgressBar
    private lateinit var subtitleTv: TextView
    private lateinit var saveSessionBtn: TextView
    private lateinit var statusBanner: TextView
    private lateinit var webTabBtn: TextView
    private lateinit var manualTabBtn: TextView
    private lateinit var webContainer: LinearLayout
    private lateinit var manualContainer: LinearLayout
    private lateinit var manualInput: EditText
    private var activeTab = 0
    private var sessionDetected = false

    private val cookieFilePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { content ->
                manualInput.setText(content)
                if (CookieHelper.saveManualCookies(this, content)) {
                    setResult(Activity.RESULT_OK)
                    finish()
                } else {
                    showStatus("File terbaca, tapi belum ditemukan sessionid Instagram.")
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        palette = NativeUi.palette(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Header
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
            text = "Sesi Instagram"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.textPrimary)
        })
        subtitleTv = TextView(this).apply {
            text = "Login IG agar konten terbatas tembus"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(palette.textSecondary)
        }
        titleCol.addView(subtitleTv)
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        saveSessionBtn = TextView(this).apply {
            text = "Simpan Sesi"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = NativeUi.rippleBg(context, palette.accent, 16)
            setPadding(NativeUi.dp(context, 12), NativeUi.dp(context, 7), NativeUi.dp(context, 12), NativeUi.dp(context, 7))
            setOnClickListener {
                if (CookieHelper.syncFromWebView(this@InstagramLoginActivity)) {
                    setResult(Activity.RESULT_OK)
                    finish()
                } else {
                    showStatus("Belum terdeteksi login. Masuk ke beranda IG dulu lalu tekan Simpan Sesi.")
                }
            }
        }
        header.addView(saveSessionBtn)
        root.addView(header)

        // Tabs
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(palette.surface)
            setPadding(NativeUi.dp(context, 12), 0, NativeUi.dp(context, 12), NativeUi.dp(context, 10))
        }
        webTabBtn = TextView(this).apply {
            text = "Login WebView"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, NativeUi.dp(context, 8), 0, NativeUi.dp(context, 8))
            setOnClickListener { switchTab(0) }
        }
        manualTabBtn = TextView(this).apply {
            text = "Import / Cookies"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, NativeUi.dp(context, 8), 0, NativeUi.dp(context, 8))
            setOnClickListener { switchTab(1) }
        }
        tabRow.addView(webTabBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        tabRow.addView(
            manualTabBtn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = NativeUi.dp(this@InstagramLoginActivity, 8)
            }
        )
        root.addView(tabRow)

        statusBanner = TextView(this).apply {
            visibility = View.GONE
            setBackgroundColor(palette.dangerSoft)
            setTextColor(palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(NativeUi.dp(context, 14), NativeUi.dp(context, 8), NativeUi.dp(context, 14), NativeUi.dp(context, 8))
        }
        root.addView(statusBanner)

        // WebView Tab Container
        webContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
        }
        webContainer.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, NativeUi.dp(this, 3)))

        val wv = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = false
                loadWithOverviewMode = true
                useWideViewPort = true
                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                userAgentString = IG_CHROME_UA
            }
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setAcceptThirdPartyCookies(this, true)

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progressBar.progress = newProgress
                    progressBar.visibility = if (newProgress >= 100) View.GONE else View.VISIBLE
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString().orEmpty()
                    return !url.startsWith("http://") && !url.startsWith("https://")
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    progressBar.visibility = View.VISIBLE
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    progressBar.visibility = View.GONE
                    cm.flush()
                    val c1 = cm.getCookie("https://www.instagram.com").orEmpty()
                    val c2 = cm.getCookie("https://instagram.com").orEmpty()
                    if (c1.contains("sessionid=") || c2.contains("sessionid=")) {
                        sessionDetected = true
                        subtitleTv.text = "Login terdeteksi! Tekan Simpan Sesi"
                        subtitleTv.setTextColor(palette.success)
                        saveSessionBtn.background = NativeUi.rippleBg(this@InstagramLoginActivity, palette.success, 16)
                    }
                }
            }
        }
        webView = wv
        webContainer.addView(wv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(webContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Manual Cookies Tab Container
        manualContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(NativeUi.dp(context, 18), NativeUi.dp(context, 18), NativeUi.dp(context, 18), NativeUi.dp(context, 18))
        }
        manualContainer.addView(TextView(this).apply {
            text = "Import file cookies.txt atau tempel sessionid Instagram langsung:"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(palette.textSecondary)
        })

        val pickFileBtn = TextView(this).apply {
            text = "Pilih File cookies.txt dari Storage"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.accent)
            gravity = Gravity.CENTER
            background = NativeUi.rippleBg(context, palette.accentSoft, 12)
            setPadding(0, NativeUi.dp(context, 12), 0, NativeUi.dp(context, 12))
            setOnClickListener { cookieFilePicker.launch(arrayOf("text/*", "*/*")) }
        }
        manualContainer.addView(
            pickFileBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = NativeUi.dp(this@InstagramLoginActivity, 12)
            }
        )

        manualInput = EditText(this).apply {
            hint = "Tempel sessionid atau isi cookies.txt di sini..."
            setHintTextColor(palette.textTertiary)
            setTextColor(palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            gravity = Gravity.TOP or Gravity.START
            background = NativeUi.roundedBg(context, palette.pill, 12)
            setPadding(NativeUi.dp(context, 12), NativeUi.dp(context, 12), NativeUi.dp(context, 12), NativeUi.dp(context, 12))
        }
        manualContainer.addView(
            manualInput,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, NativeUi.dp(this, 160)).apply {
                topMargin = NativeUi.dp(this@InstagramLoginActivity, 12)
            }
        )

        val saveManualBtn = TextView(this).apply {
            text = "Simpan Cookies"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = NativeUi.rippleBg(context, palette.accent, 14)
            setPadding(0, NativeUi.dp(context, 13), 0, NativeUi.dp(context, 13))
            setOnClickListener {
                if (CookieHelper.saveManualCookies(this@InstagramLoginActivity, manualInput.text.toString())) {
                    setResult(Activity.RESULT_OK)
                    finish()
                } else {
                    showStatus("Format cookies/sessionid belum valid.")
                }
            }
        }
        manualContainer.addView(
            saveManualBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = NativeUi.dp(this@InstagramLoginActivity, 14)
            }
        )
        root.addView(manualContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        setContentView(root)
        NativeUi.applyEdgeToEdge(this, root, palette)
        switchTab(0)
        wv.loadUrl("https://www.instagram.com/accounts/login/")
    }

    private fun switchTab(tab: Int) {
        activeTab = tab
        statusBanner.visibility = View.GONE
        webContainer.visibility = if (tab == 0) View.VISIBLE else View.GONE
        manualContainer.visibility = if (tab == 1) View.VISIBLE else View.GONE
        saveSessionBtn.visibility = if (tab == 0) View.VISIBLE else View.GONE

        webTabBtn.background = NativeUi.rippleBg(this, if (tab == 0) palette.accent else palette.pill, 10)
        webTabBtn.setTextColor(if (tab == 0) Color.WHITE else palette.textSecondary)
        manualTabBtn.background = NativeUi.rippleBg(this, if (tab == 1) palette.accent else palette.pill, 10)
        manualTabBtn.setTextColor(if (tab == 1) Color.WHITE else palette.textSecondary)
    }

    private fun showStatus(msg: String) {
        statusBanner.text = msg
        statusBanner.visibility = View.VISIBLE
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
