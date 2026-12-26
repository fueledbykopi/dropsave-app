package com.dropsave.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.dropsave.app.engine.BatchDownloadItem
import com.dropsave.app.engine.BatchItemStatus
import com.dropsave.app.engine.CookieHelper
import com.dropsave.app.engine.DownloadEngine
import com.dropsave.app.engine.DownloadQuality
import com.dropsave.app.engine.SavedMediaItem
import com.dropsave.app.engine.SocialPlatform
import com.dropsave.app.engine.StorageHelper
import com.dropsave.app.ui.NativePalette
import com.dropsave.app.ui.NativeUi
import com.dropsave.app.ui.ThumbLoader
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : ComponentActivity() {

    private lateinit var palette: NativePalette

    // State
    private var selectedTab = 0
    private var selectedQuality = DownloadQuality.BEST
    private var isDownloading = false
    private var cancelRequested = false
    private var currentProcessId: String? = null
    private val batchQueue = mutableListOf<BatchDownloadItem>()
    private val savedHistory = mutableListOf<SavedMediaItem>()

    // Views
    private lateinit var headerTitleTv: TextView
    private lateinit var headerSubTv: TextView
    private lateinit var downloadTabView: LinearLayout
    private lateinit var historyTabView: LinearLayout
    private lateinit var urlInput: EditText
    private lateinit var detectedBadgeTv: TextView
    private lateinit var clearUrlBtn: TextView
    private lateinit var downloadBtn: TextView
    private lateinit var snapSaveQuickBtn: TextView
    private lateinit var queueEmptyTv: TextView
    private lateinit var queueRecycler: RecyclerView
    private lateinit var historyEmptyTv: TextView
    private lateinit var historyRecycler: RecyclerView
    private lateinit var tabDownloadBtn: TextView
    private lateinit var tabHistoryBtn: TextView
    private val qualityChips = mutableListOf<Pair<DownloadQuality, TextView>>()

    private lateinit var queueAdapter: QueueAdapter
    private lateinit var historyAdapter: HistoryAdapter

    private val legacyPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            StorageHelper.setCustomTreeUri(this, treeUri)
            StorageHelper.markStoragePromptSeen(this)
            updateHeaderSubtitle()
            Toast.makeText(this, "Folder penyimpanan diperbarui", Toast.LENGTH_SHORT).show()
        }
    }

    private val igLoginLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            Toast.makeText(this, "Sesi Instagram tersimpan!", Toast.LENGTH_SHORT).show()
        }
    }

    private val webFallbackLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        val directUrl = data?.getStringExtra(WebFallbackActivity.EXTRA_DOWNLOAD_URL).orEmpty()
        val origUrl = data?.getStringExtra(WebFallbackActivity.EXTRA_TARGET_URL).orEmpty()
        val itemId = data?.getStringExtra(WebFallbackActivity.EXTRA_ITEM_ID).orEmpty()
        val ua = data?.getStringExtra(WebFallbackActivity.EXTRA_USER_AGENT)
        val cookies = data?.getStringExtra(WebFallbackActivity.EXTRA_COOKIES).orEmpty()

        if (result.resultCode == Activity.RESULT_OK && directUrl.isNotBlank()) {
            val targetId = itemId.ifBlank { UUID.randomUUID().toString() }
            val existingIdx = batchQueue.indexOfFirst { it.id == targetId }
            if (existingIdx < 0) {
                batchQueue.add(
                    0,
                    BatchDownloadItem(
                        id = targetId,
                        url = origUrl.ifBlank { directUrl },
                        platform = SocialPlatform.detect(origUrl.ifBlank { directUrl }),
                        status = BatchItemStatus.DOWNLOADING,
                        progress = 5f,
                        methodUsed = "SnapSave (Dalam APK)"
                    )
                )
            } else {
                batchQueue[existingIdx] = batchQueue[existingIdx].copy(
                    status = BatchItemStatus.DOWNLOADING,
                    progress = 5f,
                    error = null,
                    methodUsed = "SnapSave (Dalam APK)"
                )
            }
            refreshQueueUi()

            lifecycleScope.launch {
                isDownloading = true
                updateActionButtons()
                try {
                    val saved = DownloadEngine.downloadDirectUrl(
                        context = this@MainActivity,
                        directMediaUrl = directUrl,
                        originalUrl = origUrl.ifBlank { directUrl },
                        quality = selectedQuality,
                        cookieHeader = cookies,
                        userAgent = ua,
                        processId = targetId,
                        onMethodChange = { method ->
                            runOnUiThread {
                                updateQueueItem(targetId) { it.copy(methodUsed = method) }
                            }
                        },
                        onProgress = { prog, _, _ ->
                            runOnUiThread {
                                updateQueueItem(targetId) { it.copy(progress = prog) }
                            }
                        }
                    )
                    updateQueueItem(targetId) {
                        it.copy(status = BatchItemStatus.DONE, progress = 100f, savedItem = saved, error = null)
                    }
                    refreshHistory()
                    Toast.makeText(this@MainActivity, "Berhasil disimpan!", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    updateQueueItem(targetId) {
                        it.copy(status = BatchItemStatus.FAILED, error = friendlyError(e.message))
                    }
                } finally {
                    isDownloading = false
                    updateActionButtons()
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        palette = NativeUi.palette(this)

        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            legacyPermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }

        buildUi()
        handleIntent(intent)
        refreshHistory()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!sharedText.isNullOrBlank()) {
                val extracted = SocialPlatform.extractAllUrls(sharedText)
                val insert = if (extracted.isNotEmpty()) extracted.joinToString("\n") else sharedText.trim()
                val cur = urlInput.text.toString().trim()
                urlInput.setText(if (cur.isBlank()) insert else "$cur\n$insert")
                switchTab(0)
            }
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.bg)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        NativeUi.applyEdgeToEdge(this, root, palette)

        // === TOP HEADER ===
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(NativeUi.dp(context, 16), NativeUi.dp(context, 12), NativeUi.dp(context, 16), NativeUi.dp(context, 8))
        }
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        headerTitleTv = TextView(this).apply {
            text = "DropSave"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.textPrimary)
        }
        headerSubTv = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(palette.textSecondary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleCol.addView(headerTitleTv)
        titleCol.addView(headerSubTv)
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val settingsBtn = TextView(this).apply {
            text = "⚙"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            setTextColor(palette.textPrimary)
            gravity = Gravity.CENTER
            background = NativeUi.rippleBg(context, palette.surface, 20, strokeColor = palette.divider, strokeWidthDp = 1)
            setOnClickListener { showSettingsDialog() }
        }
        header.addView(settingsBtn, LinearLayout.LayoutParams(NativeUi.dp(this, 40), NativeUi.dp(this, 40)))
        root.addView(header)

        // === DOWNLOAD TAB ===
        downloadTabView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(NativeUi.dp(context, 14), NativeUi.dp(context, 4), NativeUi.dp(context, 14), 0)
        }

        // Input Card
        val inputCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = NativeUi.roundedBg(context, palette.surface, 16, palette.divider, 1)
            setPadding(NativeUi.dp(context, 12), NativeUi.dp(context, 10), NativeUi.dp(context, 12), NativeUi.dp(context, 10))
        }

        val inputTopRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        detectedBadgeTv = TextView(this).apply {
            text = "IG • TikTok • X • YT • FB"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.textSecondary)
        }
        inputTopRow.addView(detectedBadgeTv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val pasteBtn = TextView(this).apply {
            text = "Tempel"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.accent)
            background = NativeUi.rippleBg(context, palette.accentSoft, 12)
            setPadding(NativeUi.dp(context, 10), NativeUi.dp(context, 5), NativeUi.dp(context, 10), NativeUi.dp(context, 5))
            setOnClickListener { pasteFromClipboard() }
        }
        inputTopRow.addView(pasteBtn)

        clearUrlBtn = TextView(this).apply {
            text = "Hapus"
            visibility = View.GONE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.danger)
            background = NativeUi.rippleBg(context, palette.dangerSoft, 12)
            setPadding(NativeUi.dp(context, 10), NativeUi.dp(context, 5), NativeUi.dp(context, 10), NativeUi.dp(context, 5))
            setOnClickListener { urlInput.setText("") }
        }
        inputTopRow.addView(
            clearUrlBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = NativeUi.dp(this@MainActivity, 6)
            }
        )
        inputCard.addView(inputTopRow)

        urlInput = EditText(this).apply {
            hint = "Tempel link Instagram, TikTok, X, YouTube..."
            setHintTextColor(palette.textTertiary)
            setTextColor(palette.textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            maxLines = 4
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
            background = NativeUi.roundedBg(context, palette.pill, 12)
            setPadding(NativeUi.dp(context, 12), NativeUi.dp(context, 10), NativeUi.dp(context, 12), NativeUi.dp(context, 10))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    updateUrlDetectionUi()
                }
            })
        }
        inputCard.addView(
            urlInput,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = NativeUi.dp(this@MainActivity, 8)
            }
        )

        // Quality Chips Row
        val qualityRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        DownloadQuality.entries.forEachIndexed { idx, q ->
            val chip = TextView(this).apply {
                text = q.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTypeface(null, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding(0, NativeUi.dp(context, 7), 0, NativeUi.dp(context, 7))
                setOnClickListener {
                    selectedQuality = q
                    updateQualityChips()
                }
            }
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (idx > 0) marginStart = NativeUi.dp(this@MainActivity, 5)
            }
            qualityChips.add(q to chip)
            qualityRow.addView(chip, lp)
        }
        inputCard.addView(
            qualityRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = NativeUi.dp(this@MainActivity, 10)
            }
        )

        // Action Buttons Row: Primary Download + Direct SnapSave Inside APK
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        downloadBtn = TextView(this).apply {
            text = "Unduh Video"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, NativeUi.dp(context, 12), 0, NativeUi.dp(context, 12))
            setOnClickListener {
                if (isDownloading) {
                    cancelDownload()
                } else {
                    val urls = SocialPlatform.extractAllUrls(urlInput.text.toString())
                    if (urls.isEmpty()) {
                        Toast.makeText(this@MainActivity, "Tempel link video dulu", Toast.LENGTH_SHORT).show()
                    } else {
                        startBatchDownload(urls)
                    }
                }
            }
        }
        snapSaveQuickBtn = TextView(this).apply {
            text = "SnapSave IG"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.igPink)
            gravity = Gravity.CENTER
            background = NativeUi.rippleBg(context, palette.igPinkSoft, 12)
            setPadding(NativeUi.dp(context, 14), NativeUi.dp(context, 12), NativeUi.dp(context, 14), NativeUi.dp(context, 12))
            setOnClickListener {
                val firstUrl = SocialPlatform.extractFirstUrl(urlInput.text.toString()).orEmpty()
                openWebFallback(UUID.randomUUID().toString(), firstUrl)
            }
        }
        btnRow.addView(downloadBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        btnRow.addView(
            snapSaveQuickBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = NativeUi.dp(this@MainActivity, 8)
            }
        )
        inputCard.addView(
            btnRow,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = NativeUi.dp(this@MainActivity, 10)
            }
        )

        downloadTabView.addView(inputCard)

        // Queue Section
        queueEmptyTv = TextView(this).apply {
            text = "Siap mengunduh. Tempel link atau share langsung dari Instagram/TikTok.\nJika IG dibatasi, otomatis dialihkan ke SnapSave di dalam aplikasi."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(palette.textTertiary)
            gravity = Gravity.CENTER
            setPadding(NativeUi.dp(context, 16), NativeUi.dp(context, 28), NativeUi.dp(context, 16), NativeUi.dp(context, 16))
        }
        downloadTabView.addView(queueEmptyTv)

        queueAdapter = QueueAdapter()
        queueRecycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = queueAdapter
            itemAnimator = null // Zero animation overhead -> snappier & lower RAM
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(0, NativeUi.dp(context, 10), 0, NativeUi.dp(context, 8))
            clipToPadding = false
        }
        downloadTabView.addView(queueRecycler, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(downloadTabView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // === HISTORY TAB ===
        historyTabView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(NativeUi.dp(context, 14), NativeUi.dp(context, 4), NativeUi.dp(context, 14), 0)
        }
        historyEmptyTv = TextView(this).apply {
            text = "Belum ada video tersimpan di DropSave."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(palette.textTertiary)
            gravity = Gravity.CENTER
            setPadding(NativeUi.dp(context, 16), NativeUi.dp(context, 48), NativeUi.dp(context, 16), NativeUi.dp(context, 16))
        }
        historyTabView.addView(historyEmptyTv)

        historyAdapter = HistoryAdapter()
        historyRecycler = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = historyAdapter
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(0, NativeUi.dp(context, 6), 0, NativeUi.dp(context, 8))
            clipToPadding = false
        }
        historyTabView.addView(historyRecycler, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(historyTabView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // === BOTTOM NATIVE TAB BAR ===
        val divider = View(this).apply { setBackgroundColor(palette.divider) }
        root.addView(divider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(palette.surface)
            setPadding(NativeUi.dp(context, 14), NativeUi.dp(context, 8), NativeUi.dp(context, 14), NativeUi.dp(context, 8))
        }
        tabDownloadBtn = TextView(this).apply {
            text = "Unduh"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, NativeUi.dp(context, 10), 0, NativeUi.dp(context, 10))
            setOnClickListener { switchTab(0) }
        }
        tabHistoryBtn = TextView(this).apply {
            text = "Riwayat"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(0, NativeUi.dp(context, 10), 0, NativeUi.dp(context, 10))
            setOnClickListener { switchTab(1) }
        }
        bottomBar.addView(tabDownloadBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bottomBar.addView(
            tabHistoryBtn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = NativeUi.dp(this@MainActivity, 10)
            }
        )
        root.addView(bottomBar)

        setContentView(root)
        updateQualityChips()
        updateActionButtons()
        updateHeaderSubtitle()
        switchTab(0)
    }

    private fun switchTab(tab: Int) {
        selectedTab = tab
        downloadTabView.visibility = if (tab == 0) View.VISIBLE else View.GONE
        historyTabView.visibility = if (tab == 1) View.VISIBLE else View.GONE
        headerTitleTv.text = if (tab == 0) "DropSave" else "Riwayat"
        updateHeaderSubtitle()

        tabDownloadBtn.background = NativeUi.rippleBg(this, if (tab == 0) palette.accent else palette.pill, 12)
        tabDownloadBtn.setTextColor(if (tab == 0) Color.WHITE else palette.textSecondary)
        tabHistoryBtn.background = NativeUi.rippleBg(this, if (tab == 1) palette.accent else palette.pill, 12)
        tabHistoryBtn.setTextColor(if (tab == 1) Color.WHITE else palette.textSecondary)

        if (tab == 1) refreshHistory()
    }

    private fun updateHeaderSubtitle() {
        headerSubTv.text = if (selectedTab == 0) {
            "Native Ringan • ${StorageHelper.getDisplayDestination(this)}"
        } else {
            "Tersimpan di ${StorageHelper.getDisplayDestination(this)}"
        }
    }

    private fun updateUrlDetectionUi() {
        val raw = urlInput.text.toString()
        clearUrlBtn.visibility = if (raw.isNotBlank()) View.VISIBLE else View.GONE
        val urls = SocialPlatform.extractAllUrls(raw)
        if (urls.isEmpty()) {
            detectedBadgeTv.text = "IG • TikTok • X • YT • FB"
            detectedBadgeTv.setTextColor(palette.textSecondary)
        } else {
            val first = SocialPlatform.detect(urls.first())
            detectedBadgeTv.text = if (urls.size == 1) {
                "${first.displayName} terdeteksi"
            } else {
                "${urls.size} link terdeteksi (${first.shortTag}+)"
            }
            detectedBadgeTv.setTextColor(first.accentColorInt)
        }
    }

    private fun updateQualityChips() {
        qualityChips.forEach { (q, tv) ->
            val active = q == selectedQuality
            tv.background = NativeUi.rippleBg(this, if (active) palette.accent else palette.pill, 10)
            tv.setTextColor(if (active) Color.WHITE else palette.textSecondary)
        }
    }

    private fun updateActionButtons() {
        if (isDownloading) {
            downloadBtn.text = "Batalkan"
            downloadBtn.background = NativeUi.rippleBg(this, palette.danger, 12)
        } else {
            downloadBtn.text = "Unduh Video"
            downloadBtn.background = NativeUi.rippleBg(this, palette.accent, 12)
        }
    }

    private fun pasteFromClipboard() {
        val cb = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = cb?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
        if (!clip.isNullOrBlank()) {
            val urls = SocialPlatform.extractAllUrls(clip)
            val insert = if (urls.isNotEmpty()) urls.joinToString("\n") else clip.trim()
            val cur = urlInput.text.toString().trim()
            urlInput.setText(if (cur.isBlank()) insert else "$cur\n$insert")
            urlInput.setSelection(urlInput.text.length)
        }
    }

    private fun startBatchDownload(urlsToDownload: List<String>) {
        if (urlsToDownload.isEmpty() || isDownloading) return
        isDownloading = true
        cancelRequested = false
        updateActionButtons()

        val initialItems = urlsToDownload.map { u ->
            BatchDownloadItem(
                id = UUID.randomUUID().toString(),
                url = u,
                platform = SocialPlatform.detect(u)
            )
        }
        batchQueue.clear()
        batchQueue.addAll(initialItems)
        refreshQueueUi()

        lifecycleScope.launch {
            var autoOpenSnapSaveItem: BatchDownloadItem? = null
            try {
                for (item in initialItems) {
                    if (cancelRequested) break
                    val pid = item.id
                    currentProcessId = pid
                    updateQueueItem(pid) { it.copy(status = BatchItemStatus.DOWNLOADING, progress = 2f, error = null) }

                    try {
                        val saved = DownloadEngine.download(
                            context = this@MainActivity,
                            rawUrl = item.url,
                            quality = selectedQuality,
                            processId = pid,
                            onMethodChange = { method ->
                                runOnUiThread {
                                    updateQueueItem(pid) { it.copy(methodUsed = method) }
                                }
                            },
                            onProgress = { prog, _, _ ->
                                runOnUiThread {
                                    updateQueueItem(pid) { it.copy(progress = prog) }
                                }
                            }
                        )
                        updateQueueItem(pid) {
                            it.copy(status = BatchItemStatus.DONE, progress = 100f, savedItem = saved, error = null)
                        }
                        refreshHistory()
                    } catch (e: Exception) {
                        val msg = e.message.orEmpty()
                        if (cancelRequested || msg.contains("destroyed", ignoreCase = true)) {
                            updateQueueItem(pid) { it.copy(status = BatchItemStatus.FAILED, error = "Dibatalkan") }
                            break
                        } else {
                            updateQueueItem(pid) {
                                it.copy(status = BatchItemStatus.FAILED, error = friendlyError(msg))
                            }
                            if (initialItems.size == 1 && item.platform == SocialPlatform.INSTAGRAM) {
                                autoOpenSnapSaveItem = item
                            }
                        }
                    }
                }
            } finally {
                isDownloading = false
                currentProcessId = null
                updateActionButtons()
            }

            // Seamless auto-fallback to SnapSave inside APK when single Instagram download fails!
            autoOpenSnapSaveItem?.let { failedIg ->
                Toast.makeText(
                    this@MainActivity,
                    "Membuka SnapSave di dalam aplikasi...",
                    Toast.LENGTH_SHORT
                ).show()
                openWebFallback(failedIg.id, failedIg.url)
            }
        }
    }

    private fun cancelDownload() {
        cancelRequested = true
        currentProcessId?.let { DownloadEngine.cancel(it) }
        isDownloading = false
        currentProcessId = null
        updateActionButtons()
    }

    private fun openWebFallback(itemId: String, targetUrl: String) {
        val intent = Intent(this, WebFallbackActivity::class.java).apply {
            putExtra(WebFallbackActivity.EXTRA_ITEM_ID, itemId)
            putExtra(WebFallbackActivity.EXTRA_TARGET_URL, targetUrl)
        }
        webFallbackLauncher.launch(intent)
    }

    private fun updateQueueItem(id: String, transform: (BatchDownloadItem) -> BatchDownloadItem) {
        val idx = batchQueue.indexOfFirst { it.id == id }
        if (idx >= 0) {
            batchQueue[idx] = transform(batchQueue[idx])
            queueAdapter.notifyItemChanged(idx)
        }
    }

    private fun refreshQueueUi() {
        queueEmptyTv.visibility = if (batchQueue.isEmpty()) View.VISIBLE else View.GONE
        queueAdapter.notifyDataSetChanged()
    }

    private fun refreshHistory() {
        lifecycleScope.launch {
            val items = DownloadEngine.loadSavedHistory(this@MainActivity)
            savedHistory.clear()
            savedHistory.addAll(items)
            tabHistoryBtn.text = if (items.isEmpty()) "Riwayat" else "Riwayat (${items.size})"
            historyEmptyTv.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
            historyAdapter.notifyDataSetChanged()
        }
    }

    private fun showSettingsDialog() {
        val hasCookies = CookieHelper.hasInstagramCookies(this)
        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(NativeUi.dp(context, 18), NativeUi.dp(context, 14), NativeUi.dp(context, 18), NativeUi.dp(context, 10))
        }

        // Folder Name
        box.addView(TextView(this).apply {
            text = "Folder Penyimpanan"
            setTypeface(null, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(palette.textPrimary)
        })
        box.addView(TextView(this).apply {
            text = StorageHelper.getDisplayDestination(this@MainActivity)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(palette.textSecondary)
        })
        val folderInput = EditText(this).apply {
            setText(StorageHelper.getCustomFolderName(this@MainActivity))
            setSingleLine(true)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        box.addView(folderInput)

        val pickFolderBtn = TextView(this).apply {
            text = "Pilih Folder Storage (SAF)"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.accent)
            background = NativeUi.rippleBg(context, palette.accentSoft, 10)
            gravity = Gravity.CENTER
            setPadding(0, NativeUi.dp(context, 10), 0, NativeUi.dp(context, 10))
        }
        box.addView(
            pickFolderBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = NativeUi.dp(this@MainActivity, 8)
            }
        )

        // Instagram Cookies
        val igBtn = TextView(this).apply {
            text = if (hasCookies) "Hapus Sesi Instagram (Aktif)" else "Login Instagram (Cookies Opsional)"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (hasCookies) palette.danger else palette.igPink)
            background = NativeUi.rippleBg(context, if (hasCookies) palette.dangerSoft else palette.igPinkSoft, 10)
            gravity = Gravity.CENTER
            setPadding(0, NativeUi.dp(context, 10), 0, NativeUi.dp(context, 10))
        }
        box.addView(
            igBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = NativeUi.dp(this@MainActivity, 12)
            }
        )

        // Update Engine
        val updateBtn = TextView(this).apply {
            text = "Perbarui Engine yt-dlp"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.textPrimary)
            background = NativeUi.rippleBg(context, palette.pill, 10)
            gravity = Gravity.CENTER
            setPadding(0, NativeUi.dp(context, 10), 0, NativeUi.dp(context, 10))
        }
        box.addView(
            updateBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = NativeUi.dp(this@MainActivity, 10)
            }
        )

        scroll.addView(box)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Pengaturan DropSave v2.0")
            .setView(scroll)
            .setPositiveButton("Simpan") { _, _ ->
                StorageHelper.setCustomFolderName(this, folderInput.text.toString())
                updateHeaderSubtitle()
            }
            .setNegativeButton("Tutup", null)
            .create()

        pickFolderBtn.setOnClickListener {
            dialog.dismiss()
            folderPickerLauncher.launch(null)
        }
        igBtn.setOnClickListener {
            dialog.dismiss()
            if (hasCookies) {
                CookieHelper.clearInstagramCookies(this)
                Toast.makeText(this, "Sesi Instagram dihapus", Toast.LENGTH_SHORT).show()
            } else {
                igLoginLauncher.launch(Intent(this, InstagramLoginActivity::class.java))
            }
        }
        updateBtn.setOnClickListener {
            updateBtn.text = "Memeriksa pembaruan..."
            updateBtn.isEnabled = false
            lifecycleScope.launch {
                val res = DownloadEngine.updateEngine(this@MainActivity)
                Toast.makeText(this@MainActivity, res, Toast.LENGTH_LONG).show()
                dialog.dismiss()
            }
        }

        dialog.show()
    }

    private fun openMediaItem(item: SavedMediaItem) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(item.contentUri, item.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(intent, "Buka dengan")) }
            .onFailure { Toast.makeText(this, "Tidak ada pemutar media", Toast.LENGTH_SHORT).show() }
    }

    private fun shareMediaItem(item: SavedMediaItem) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType
            putExtra(Intent.EXTRA_STREAM, item.contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(intent, "Bagikan")) }
    }

    private fun friendlyError(raw: String?): String {
        val msg = raw.orEmpty()
        return when {
            msg.isBlank() -> "Gagal mengunduh. Coba SnapSave."
            msg.contains("SnapSave", ignoreCase = true) -> msg.substringBefore("(").trim()
            else -> msg.take(120)
        }
    }

    // === ULTRA-LIGHTWEIGHT QUEUE ADAPTER ===
    private inner class QueueAdapter : RecyclerView.Adapter<QueueAdapter.VH>() {

        inner class VH(val card: LinearLayout) : RecyclerView.ViewHolder(card) {
            val badge: TextView = card.findViewWithTag("badge")
            val title: TextView = card.findViewWithTag("title")
            val status: TextView = card.findViewWithTag("status")
            val progress: ProgressBar = card.findViewWithTag("progress")
            val actionsRow: LinearLayout = card.findViewWithTag("actions")
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = parent.context
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = NativeUi.roundedBg(ctx, palette.surface, 14, palette.divider, 1)
                setPadding(NativeUi.dp(ctx, 12), NativeUi.dp(ctx, 10), NativeUi.dp(ctx, 12), NativeUi.dp(ctx, 10))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = NativeUi.dp(ctx, 8)
                }
            }

            val top = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val badge = TextView(ctx).apply {
                tag = "badge"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding(NativeUi.dp(ctx, 7), NativeUi.dp(ctx, 3), NativeUi.dp(ctx, 7), NativeUi.dp(ctx, 3))
            }
            val title = TextView(ctx).apply {
                tag = "title"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(palette.textPrimary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            top.addView(badge)
            top.addView(
                title,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = NativeUi.dp(ctx, 8)
                }
            )
            card.addView(top)

            val status = TextView(ctx).apply {
                tag = "status"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(palette.textSecondary)
                maxLines = 2
            }
            card.addView(
                status,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = NativeUi.dp(ctx, 4)
                }
            )

            val progress = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
                tag = "progress"
                max = 100
            }
            card.addView(
                progress,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, NativeUi.dp(ctx, 5)).apply {
                    topMargin = NativeUi.dp(ctx, 6)
                }
            )

            val actions = LinearLayout(ctx).apply {
                tag = "actions"
                orientation = LinearLayout.HORIZONTAL
            }
            card.addView(
                actions,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = NativeUi.dp(ctx, 8)
                }
            )

            return VH(card)
        }

        override fun getItemCount(): Int = batchQueue.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val item = batchQueue[position]
            h.badge.text = item.platform.shortTag
            h.badge.background = NativeUi.roundedBg(this@MainActivity, item.platform.accentColorInt, 8)
            h.title.text = item.savedItem?.title ?: item.url

            h.actionsRow.removeAllViews()

            when (item.status) {
                BatchItemStatus.QUEUED -> {
                    h.status.text = "Menunggu antrean..."
                    h.status.setTextColor(palette.textSecondary)
                    h.progress.visibility = View.GONE
                    h.actionsRow.visibility = View.GONE
                }
                BatchItemStatus.DOWNLOADING -> {
                    val pct = item.progress.toInt()
                    h.status.text = "${item.methodUsed.ifBlank { "Mengunduh" }} • $pct%"
                    h.status.setTextColor(palette.accent)
                    h.progress.visibility = View.VISIBLE
                    h.progress.progress = pct.coerceIn(2, 100)
                    h.actionsRow.visibility = View.GONE
                }
                BatchItemStatus.DONE -> {
                    val size = item.savedItem?.let { Formatter.formatShortFileSize(this@MainActivity, it.sizeBytes) }.orEmpty()
                    h.status.text = "Tersimpan • $size"
                    h.status.setTextColor(palette.success)
                    h.progress.visibility = View.GONE
                    h.actionsRow.visibility = View.VISIBLE

                    item.savedItem?.let { saved ->
                        h.actionsRow.addView(makeActionChip("Putar", palette.accent, palette.accentSoft) {
                            openMediaItem(saved)
                        })
                        h.actionsRow.addView(makeActionChip("Bagikan", palette.textPrimary, palette.pill, marginStartDp = 8) {
                            shareMediaItem(saved)
                        })
                    }
                }
                BatchItemStatus.FAILED -> {
                    h.status.text = item.error ?: "Gagal mengunduh"
                    h.status.setTextColor(palette.danger)
                    h.progress.visibility = View.GONE
                    h.actionsRow.visibility = View.VISIBLE

                    h.actionsRow.addView(makeActionChip("Unduh via SnapSave", Color.WHITE, palette.igPink) {
                        openWebFallback(item.id, item.url)
                    })
                    h.actionsRow.addView(makeActionChip("Coba Lagi", palette.textPrimary, palette.pill, marginStartDp = 8) {
                        startBatchDownload(listOf(item.url))
                    })
                }
            }
        }
    }

    // === ULTRA-LIGHTWEIGHT HISTORY ADAPTER ===
    private inner class HistoryAdapter : RecyclerView.Adapter<HistoryAdapter.VH>() {

        inner class VH(val row: LinearLayout) : RecyclerView.ViewHolder(row) {
            val thumb: ImageView = row.findViewWithTag("thumb")
            val title: TextView = row.findViewWithTag("title")
            val meta: TextView = row.findViewWithTag("meta")
            val shareBtn: TextView = row.findViewWithTag("share")
            val delBtn: TextView = row.findViewWithTag("del")
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = parent.context
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = NativeUi.rippleBg(ctx, palette.surface, 14, strokeColor = palette.divider, strokeWidthDp = 1)
                setPadding(NativeUi.dp(ctx, 10), NativeUi.dp(ctx, 10), NativeUi.dp(ctx, 10), NativeUi.dp(ctx, 10))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = NativeUi.dp(ctx, 8)
                }
            }

            val thumb = ImageView(ctx).apply {
                tag = "thumb"
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = NativeUi.roundedBg(ctx, palette.pill, 10)
                clipToOutline = true
            }
            row.addView(thumb, LinearLayout.LayoutParams(NativeUi.dp(ctx, 54), NativeUi.dp(ctx, 54)))

            val info = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(NativeUi.dp(ctx, 10), 0, NativeUi.dp(ctx, 6), 0)
            }
            info.addView(TextView(ctx).apply {
                tag = "title"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(palette.textPrimary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            info.addView(TextView(ctx).apply {
                tag = "meta"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(palette.textSecondary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            val shareBtn = TextView(ctx).apply {
                tag = "share"
                text = "↗"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(palette.accent)
                gravity = Gravity.CENTER
                background = NativeUi.rippleBg(ctx, palette.accentSoft, 16)
            }
            row.addView(shareBtn, LinearLayout.LayoutParams(NativeUi.dp(ctx, 34), NativeUi.dp(ctx, 34)))

            val delBtn = TextView(ctx).apply {
                tag = "del"
                text = "✕"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(palette.danger)
                gravity = Gravity.CENTER
                background = NativeUi.rippleBg(ctx, palette.dangerSoft, 16)
            }
            row.addView(
                delBtn,
                LinearLayout.LayoutParams(NativeUi.dp(ctx, 34), NativeUi.dp(ctx, 34)).apply {
                    marginStart = NativeUi.dp(ctx, 6)
                }
            )

            return VH(row)
        }

        override fun getItemCount(): Int = savedHistory.size

        override fun onBindViewHolder(h: VH, position: Int) {
            val item = savedHistory[position]
            h.title.text = item.title
            val size = Formatter.formatShortFileSize(this@MainActivity, item.sizeBytes)
            val kind = if (item.isAudio) "MP3" else "MP4"
            h.meta.text = "$kind • $size • ${item.folderLabel}"

            if (item.isAudio) {
                h.thumb.tag = null
                h.thumb.setImageDrawable(null)
            } else {
                ThumbLoader.loadLocalVideo(this@MainActivity, item.contentUri, h.thumb)
            }

            h.row.setOnClickListener { openMediaItem(item) }
            h.shareBtn.setOnClickListener { shareMediaItem(item) }
            h.delBtn.setOnClickListener {
                lifecycleScope.launch {
                    if (DownloadEngine.deleteSavedItem(this@MainActivity, item)) {
                        refreshHistory()
                    }
                }
            }
        }
    }

    private fun makeActionChip(
        label: String,
        textColor: Int,
        bgColor: Int,
        marginStartDp: Int = 0,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            background = NativeUi.rippleBg(this@MainActivity, bgColor, 10)
            setPadding(
                NativeUi.dp(this@MainActivity, 12),
                NativeUi.dp(this@MainActivity, 6),
                NativeUi.dp(this@MainActivity, 12),
                NativeUi.dp(this@MainActivity, 6)
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                if (marginStartDp > 0) marginStart = NativeUi.dp(this@MainActivity, marginStartDp)
            }
            setOnClickListener { onClick() }
        }
    }
}
