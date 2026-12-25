package com.dropsave.app

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.dropsave.app.engine.BatchDownloadItem
import com.dropsave.app.engine.BatchItemStatus
import com.dropsave.app.engine.CookieHelper
import com.dropsave.app.engine.DownloadEngine
import com.dropsave.app.engine.DownloadQuality
import com.dropsave.app.engine.MediaPreview
import com.dropsave.app.engine.SavedMediaItem
import com.dropsave.app.engine.SocialPlatform
import com.dropsave.app.engine.StorageHelper
import com.dropsave.app.ui.components.IosFloatingTabBar
import com.dropsave.app.ui.components.IosGlassCard
import com.dropsave.app.ui.components.IosPrimaryButton
import com.dropsave.app.ui.components.IosQualitySegmentedControl
import com.dropsave.app.ui.components.PlatformChipsRow
import com.dropsave.app.ui.theme.DropSaveTheme
import com.dropsave.app.ui.theme.LocalIosColors
import kotlinx.coroutines.launch
import java.util.UUID

class MainActivity : ComponentActivity() {

    private var incomingSharedUrl = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)

        setContent {
            DropSaveTheme {
                DropSaveScreen(
                    sharedUrl = incomingSharedUrl.value,
                    onSharedUrlConsumed = { incomingSharedUrl.value = null }
                )
            }
        }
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
                incomingSharedUrl.value = if (extracted.isNotEmpty()) {
                    extracted.joinToString("\n")
                } else {
                    sharedText.trim()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DropSaveScreen(
    sharedUrl: String?,
    onSharedUrlConsumed: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalIosColors.current
    val scope = rememberCoroutineScope()

    val videoImageLoader = remember(context) {
        ImageLoader.Builder(context)
            .components { add(VideoFrameDecoder.Factory()) }
            .crossfade(true)
            .build()
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var urlText by remember { mutableStateOf("") }
    var selectedQuality by remember { mutableStateOf(DownloadQuality.BEST) }

    var previews by remember { mutableStateOf<List<MediaPreview>>(emptyList()) }
    var isFetchingPreview by remember { mutableStateOf(false) }

    var isDownloading by remember { mutableStateOf(false) }
    var batchQueue by remember { mutableStateOf<List<BatchDownloadItem>>(emptyList()) }
    var currentProcessId by remember { mutableStateOf<String?>(null) }
    var cancelRequested by remember { mutableStateOf(false) }

    var statusError by remember { mutableStateOf<String?>(null) }
    var savedHistory by remember { mutableStateOf<List<SavedMediaItem>>(emptyList()) }

    var showSettingsSheet by remember { mutableStateOf(false) }
    var isUpdatingEngine by remember { mutableStateOf(false) }
    var engineUpdateMessage by remember { mutableStateOf<String?>(null) }

    var hasIgCookies by remember { mutableStateOf(CookieHelper.hasInstagramCookies(context)) }
    var customFolderName by remember { mutableStateOf(StorageHelper.getCustomFolderName(context)) }
    var destinationLabel by remember { mutableStateOf(StorageHelper.getDisplayDestination(context)) }
    var hasCustomTree by remember { mutableStateOf(StorageHelper.getCustomTreeUri(context) != null) }
    var showFirstTimeFolderCard by remember { mutableStateOf(!StorageHelper.hasSeenStoragePrompt(context)) }

    val igLoginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        hasIgCookies = CookieHelper.hasInstagramCookies(context)
    }

    val webFallbackLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        val directUrl = data?.getStringExtra(WebFallbackActivity.EXTRA_DOWNLOAD_URL).orEmpty()
        val origUrl = data?.getStringExtra(WebFallbackActivity.EXTRA_TARGET_URL).orEmpty()
        val itemId = data?.getStringExtra(WebFallbackActivity.EXTRA_ITEM_ID).orEmpty()
        val ua = data?.getStringExtra(WebFallbackActivity.EXTRA_USER_AGENT)
        val cookies = data?.getStringExtra(WebFallbackActivity.EXTRA_COOKIES).orEmpty()

        if (result.resultCode == android.app.Activity.RESULT_OK && directUrl.isNotBlank()) {
            val targetId = itemId.ifBlank { UUID.randomUUID().toString() }
            if (batchQueue.none { it.id == targetId }) {
                batchQueue = listOf(
                    BatchDownloadItem(
                        id = targetId,
                        url = origUrl.ifBlank { directUrl },
                        platform = SocialPlatform.detect(origUrl.ifBlank { directUrl }),
                        status = BatchItemStatus.DOWNLOADING,
                        progress = 5f,
                        methodUsed = "SnapSave / Web Fallback"
                    )
                ) + batchQueue
            } else {
                batchQueue = batchQueue.map {
                    if (it.id == targetId) {
                        it.copy(
                            status = BatchItemStatus.DOWNLOADING,
                            progress = 5f,
                            error = null,
                            methodUsed = "SnapSave / Web Fallback"
                        )
                    } else it
                }
            }

            scope.launch {
                isDownloading = true
                try {
                    val saved = DownloadEngine.downloadDirectUrl(
                        context = context,
                        directMediaUrl = directUrl,
                        originalUrl = origUrl.ifBlank { directUrl },
                        quality = selectedQuality,
                        cookieHeader = cookies,
                        userAgent = ua,
                        processId = targetId,
                        onMethodChange = { method ->
                            batchQueue = batchQueue.map {
                                if (it.id == targetId) it.copy(methodUsed = method) else it
                            }
                        },
                        onProgress = { prog, _, _ ->
                            batchQueue = batchQueue.map {
                                if (it.id == targetId) it.copy(progress = prog) else it
                            }
                        }
                    )
                    batchQueue = batchQueue.map {
                        if (it.id == targetId) {
                            it.copy(status = BatchItemStatus.DONE, progress = 100f, savedItem = saved, error = null)
                        } else it
                    }
                    refreshHistory()
                } catch (e: Exception) {
                    batchQueue = batchQueue.map {
                        if (it.id == targetId) {
                            it.copy(status = BatchItemStatus.FAILED, error = friendlyError(e.message))
                        } else it
                    }
                } finally {
                    isDownloading = false
                }
            }
        }
    }

    fun openWebFallback(itemId: String, targetUrl: String) {
        val intent = Intent(context, WebFallbackActivity::class.java).apply {
            putExtra(WebFallbackActivity.EXTRA_ITEM_ID, itemId)
            putExtra(WebFallbackActivity.EXTRA_TARGET_URL, targetUrl)
        }
        webFallbackLauncher.launch(intent)
    }

    fun openIgLoginActivity() {
        showSettingsSheet = false
        igLoginLauncher.launch(Intent(context, InstagramLoginActivity::class.java))
    }

    val extractedUrls = remember(urlText) { SocialPlatform.extractAllUrls(urlText) }
    val primaryPlatform = remember(extractedUrls) {
        extractedUrls.firstOrNull()?.let { SocialPlatform.detect(it) }
    }

    val auraAccent by animateColorAsState(
        targetValue = primaryPlatform?.accentColor ?: colors.accent,
        label = "auraAccent"
    )

    val legacyPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            StorageHelper.setCustomTreeUri(context, treeUri)
            StorageHelper.markStoragePromptSeen(context)
            hasCustomTree = true
            showFirstTimeFolderCard = false
            destinationLabel = StorageHelper.getDisplayDestination(context)
        }
    }

    fun refreshHistory() {
        scope.launch {
            savedHistory = DownloadEngine.loadSavedHistory(context)
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
            legacyPermLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        refreshHistory()
    }

    LaunchedEffect(sharedUrl) {
        if (!sharedUrl.isNullOrBlank()) {
            urlText = if (urlText.isBlank()) sharedUrl else "$urlText\n$sharedUrl"
            selectedTab = 0
            statusError = null
            onSharedUrlConsumed()
        }
    }

    fun pasteFromClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
        if (!clip.isNullOrBlank()) {
            val urls = SocialPlatform.extractAllUrls(clip)
            val toInsert = if (urls.isNotEmpty()) urls.joinToString("\n") else clip.trim()
            urlText = if (urlText.isBlank()) toInsert else "$urlText\n$toInsert"
            statusError = null
        }
    }

    fun fetchPreviews() {
        if (extractedUrls.isEmpty()) return
        isFetchingPreview = true
        statusError = null
        scope.launch {
            try {
                val list = mutableListOf<MediaPreview>()
                extractedUrls.take(10).forEach { target ->
                    runCatching {
                        list.add(DownloadEngine.fetchPreview(context, target))
                    }
                }
                previews = list
                if (list.isEmpty()) {
                    statusError = "Preview tidak tersedia, tapi kamu tetap bisa langsung klik Unduh."
                }
            } catch (e: Exception) {
                statusError = friendlyError(e.message)
            } finally {
                isFetchingPreview = false
            }
        }
    }

    fun startBatchDownload(urlsToDownload: List<String> = extractedUrls) {
        if (urlsToDownload.isEmpty() || isDownloading) return
        isDownloading = true
        cancelRequested = false
        statusError = null

        val initialItems = urlsToDownload.map { u ->
            BatchDownloadItem(
                id = UUID.randomUUID().toString(),
                url = u,
                platform = SocialPlatform.detect(u),
                preview = previews.firstOrNull { it.url == u }
            )
        }
        batchQueue = initialItems

        scope.launch {
            try {
                for (item in initialItems) {
                    if (cancelRequested) break
                    val pid = item.id
                    currentProcessId = pid

                    batchQueue = batchQueue.map {
                        if (it.id == pid) it.copy(status = BatchItemStatus.DOWNLOADING, progress = 2f, error = null)
                        else it
                    }

                    // Ambil thumbnail cepat jika belum ada
                    if (item.preview == null) {
                        val quickPrev = runCatching { DownloadEngine.fetchPreview(context, item.url) }.getOrNull()
                        if (quickPrev != null) {
                            batchQueue = batchQueue.map {
                                if (it.id == pid) it.copy(preview = quickPrev) else it
                            }
                        }
                    }

                    try {
                        val saved = DownloadEngine.download(
                            context = context,
                            rawUrl = item.url,
                            quality = selectedQuality,
                            processId = pid,
                            onMethodChange = { method ->
                                batchQueue = batchQueue.map {
                                    if (it.id == pid) it.copy(methodUsed = method) else it
                                }
                            },
                            onProgress = { prog, _, _ ->
                                batchQueue = batchQueue.map {
                                    if (it.id == pid) it.copy(progress = prog) else it
                                }
                            }
                        )
                        batchQueue = batchQueue.map {
                            if (it.id == pid) {
                                it.copy(
                                    status = BatchItemStatus.DONE,
                                    progress = 100f,
                                    savedItem = saved
                                )
                            } else it
                        }
                        refreshHistory()
                    } catch (e: Exception) {
                        val msg = e.message.orEmpty()
                        if (cancelRequested || msg.contains("destroyed", ignoreCase = true)) {
                            batchQueue = batchQueue.map {
                                if (it.id == pid) it.copy(status = BatchItemStatus.FAILED, error = "Dibatalkan")
                                else it
                            }
                            break
                        } else {
                            batchQueue = batchQueue.map {
                                if (it.id == pid) {
                                    it.copy(status = BatchItemStatus.FAILED, error = friendlyError(msg))
                                } else it
                            }
                        }
                    }
                }
            } finally {
                isDownloading = false
                currentProcessId = null
            }
        }
    }

    fun cancelDownload() {
        cancelRequested = true
        currentProcessId?.let { DownloadEngine.cancel(it) }
        isDownloading = false
        currentProcessId = null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            auraAccent.copy(alpha = if (colors.isDark) 0.22f else 0.12f),
                            Color.Transparent
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // Top Navigation Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = if (selectedTab == 0) "DropSave" else "Riwayat",
                        color = colors.labelPrimary,
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp
                    )
                    Text(
                        text = if (selectedTab == 0) {
                            "Multi-link & Multi-fallback IG, TikTok, X, YT"
                        } else {
                            "Tersimpan di $destinationLabel"
                        },
                        color = colors.labelSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = colors.glassSurface,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .clickable { showSettingsSheet = true }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Pengaturan",
                            tint = colors.labelPrimary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }

            if (selectedTab == 0) {
                DownloadTabContent(
                    urlText = urlText,
                    onUrlChange = {
                        urlText = it
                        statusError = null
                    },
                    extractedUrls = extractedUrls,
                    primaryPlatform = primaryPlatform,
                    selectedQuality = selectedQuality,
                    onQualitySelect = { selectedQuality = it },
                    destinationLabel = destinationLabel,
                    showFirstTimeFolderCard = showFirstTimeFolderCard,
                    hasIgCookies = hasIgCookies,
                    previews = previews,
                    isFetchingPreview = isFetchingPreview,
                    isDownloading = isDownloading,
                    batchQueue = batchQueue,
                    statusError = statusError,
                    videoImageLoader = videoImageLoader,
                    onPaste = ::pasteFromClipboard,
                    onPickFolder = { folderPickerLauncher.launch(null) },
                    onDismissFolderCard = {
                        StorageHelper.markStoragePromptSeen(context)
                        showFirstTimeFolderCard = false
                    },
                    onOpenIgLogin = ::openIgLoginActivity,
                    onOpenWebFallback = ::openWebFallback,
                    onPreview = ::fetchPreviews,
                    onDownload = { startBatchDownload(extractedUrls) },
                    onRetryFailed = {
                        val failedUrls = batchQueue.filter { it.status == BatchItemStatus.FAILED }.map { it.url }
                        if (failedUrls.isNotEmpty()) startBatchDownload(failedUrls)
                    },
                    onCancel = ::cancelDownload,
                    onOpenItem = { openMediaItem(context, it) },
                    onShareItem = { shareMediaItem(context, it) }
                )
            } else {
                HistoryTabContent(
                    items = savedHistory,
                    videoImageLoader = videoImageLoader,
                    onOpen = { openMediaItem(context, it) },
                    onShare = { shareMediaItem(context, it) },
                    onDelete = { item ->
                        scope.launch {
                            if (DownloadEngine.deleteSavedItem(context, item)) {
                                refreshHistory()
                            }
                        }
                    }
                )
            }
        }

        IosFloatingTabBar(
            selectedTab = selectedTab,
            historyCount = savedHistory.size,
            onSelectTab = { tab ->
                selectedTab = tab
                if (tab == 1) refreshHistory()
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        )
    }

    if (showSettingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSettingsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = colors.glassElevated,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Pengaturan",
                    color = colors.labelPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )

                // Folder Khusus Storage Pengguna
                IosGlassCard(contentPadding = PaddingValues(16.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Folder Penyimpanan Khusus",
                            color = colors.labelPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Lokasi aktif: $destinationLabel",
                            color = colors.labelSecondary,
                            fontSize = 12.sp
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.pillBackground)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BasicTextField(
                                value = customFolderName,
                                onValueChange = {
                                    customFolderName = it
                                    StorageHelper.setCustomFolderName(context, it)
                                    destinationLabel = StorageHelper.getDisplayDestination(context)
                                },
                                singleLine = true,
                                textStyle = TextStyle(color = colors.labelPrimary, fontSize = 14.sp),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                shape = CircleShape,
                                color = colors.accent.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { folderPickerLauncher.launch(null) }
                            ) {
                                Text(
                                    text = "Pilih Folder Storage",
                                    color = colors.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                            if (hasCustomTree) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.pillBackground,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            StorageHelper.setCustomTreeUri(context, null)
                                            hasCustomTree = false
                                            destinationLabel = StorageHelper.getDisplayDestination(context)
                                        }
                                ) {
                                    Text(
                                        text = "Reset Default",
                                        color = colors.labelSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Login Instagram (Cookies) untuk konten terbatas
                IosGlassCard(contentPadding = PaddingValues(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sesi Instagram (Cookies)",
                                color = colors.labelPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (hasIgCookies) {
                                    "Aktif — tembus error 'content isn't available to everyone'."
                                } else {
                                    "Opsional: login agar video IG yang dibatasi tetap bisa diunduh."
                                },
                                color = if (hasIgCookies) colors.success else colors.labelSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        if (hasIgCookies) {
                            Surface(
                                shape = CircleShape,
                                color = colors.destructive.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        CookieHelper.clearInstagramCookies(context)
                                        hasIgCookies = false
                                    }
                            ) {
                                Text(
                                    text = "Hapus",
                                    color = colors.destructive,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFFE1306C).copy(alpha = 0.16f),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { openIgLoginActivity() }
                            ) {
                                Text(
                                    text = "Login IG",
                                    color = Color(0xFFE1306C),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }

                // Update Engine yt-dlp
                IosGlassCard(contentPadding = PaddingValues(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Perbarui Engine (yt-dlp)",
                                color = colors.labelPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = engineUpdateMessage
                                    ?: "Update cepat jika TikTok, IG, atau X mengubah sistemnya.",
                                color = colors.labelSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Surface(
                            shape = CircleShape,
                            color = colors.accent.copy(alpha = 0.14f),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(enabled = !isUpdatingEngine) {
                                    isUpdatingEngine = true
                                    engineUpdateMessage = "Memeriksa pembaruan..."
                                    scope.launch {
                                        engineUpdateMessage = try {
                                            DownloadEngine.updateEngine(context)
                                        } catch (e: Exception) {
                                            "Gagal update: ${e.message}"
                                        } finally {
                                            isUpdatingEngine = false
                                        }
                                    }
                                }
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isUpdatingEngine) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = colors.accent
                                    )
                                } else {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = null,
                                            tint = colors.accent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Update",
                                            color = colors.accent,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                IosGlassCard(contentPadding = PaddingValues(16.dp)) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Tips Cepat",
                                color = colors.labelPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "• Tempel banyak link sekaligus (pisahkan baris baru) untuk unduh massal otomatis.\n• Instagram memakai 5 metode fallback otomatis (yt-dlp, Embed, GraphQL, Direct, Mirror).\n• Hasil otomatis disimpan ke folder khusus per platform.",
                                color = colors.labelSecondary,
                                fontSize = 12.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadTabContent(
    urlText: String,
    onUrlChange: (String) -> Unit,
    extractedUrls: List<String>,
    primaryPlatform: SocialPlatform?,
    selectedQuality: DownloadQuality,
    onQualitySelect: (DownloadQuality) -> Unit,
    destinationLabel: String,
    showFirstTimeFolderCard: Boolean,
    hasIgCookies: Boolean,
    previews: List<MediaPreview>,
    isFetchingPreview: Boolean,
    isDownloading: Boolean,
    batchQueue: List<BatchDownloadItem>,
    statusError: String?,
    videoImageLoader: ImageLoader,
    onPaste: () -> Unit,
    onPickFolder: () -> Unit,
    onDismissFolderCard: () -> Unit,
    onOpenIgLogin: () -> Unit,
    onOpenWebFallback: (itemId: String, targetUrl: String) -> Unit,
    onPreview: () -> Unit,
    onDownload: () -> Unit,
    onRetryFailed: () -> Unit,
    onCancel: () -> Unit,
    onOpenItem: (SavedMediaItem) -> Unit,
    onShareItem: (SavedMediaItem) -> Unit
) {
    val colors = LocalIosColors.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        PlatformChipsRow(detectedPlatform = primaryPlatform)

        // Multi-Link Input Card
        IosGlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "TAUTAN VIDEO (BISA BANYAK LINK)",
                    color = colors.labelSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.7.sp
                )
                if (extractedUrls.isNotEmpty()) {
                    val badgeColor = primaryPlatform?.accentColor ?: colors.accent
                    Surface(
                        shape = CircleShape,
                        color = badgeColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = if (extractedUrls.size == 1) {
                                primaryPlatform?.displayName ?: "1 Link"
                            } else {
                                "${extractedUrls.size} Link Terdeteksi"
                            },
                            color = badgeColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Multi-line URL input box
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.pillBackground)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Rounded.Link,
                    contentDescription = null,
                    tint = primaryPlatform?.accentColor ?: colors.labelSecondary,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (urlText.isEmpty()) {
                        Text(
                            text = "Tempel 1 atau banyak link IG, TikTok, X, YT (baris baru per link)...",
                            color = colors.labelTertiary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        )
                    }
                    BasicTextField(
                        value = urlText,
                        onValueChange = onUrlChange,
                        singleLine = false,
                        maxLines = 6,
                        textStyle = TextStyle(
                            color = colors.labelPrimary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        ),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (urlText.isNotEmpty()) {
                    IconButton(
                        onClick = { onUrlChange("") },
                        modifier = Modifier.size(26.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Hapus",
                            tint = colors.labelSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.accent.copy(alpha = 0.14f),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onPaste)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentPaste,
                            contentDescription = "Tempel",
                            tint = colors.accent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (urlText.isBlank()) "Tempel Link" else "+ Tambah Link",
                            color = colors.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (extractedUrls.any { SocialPlatform.detect(it) == SocialPlatform.INSTAGRAM }) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF0A84FF).copy(alpha = 0.14f),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                val firstIg = extractedUrls.first { SocialPlatform.detect(it) == SocialPlatform.INSTAGRAM }
                                onOpenWebFallback("", firstIg)
                            }
                    ) {
                        Text(
                            text = "SnapSave",
                            color = Color(0xFF0A84FF),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                        )
                    }
                }

                if (!hasIgCookies && extractedUrls.any { SocialPlatform.detect(it) == SocialPlatform.INSTAGRAM }) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFFE1306C).copy(alpha = 0.14f),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onOpenIgLogin)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = Color(0xFFE1306C),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Login IG",
                                color = Color(0xFFE1306C),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = "KUALITAS",
                color = colors.labelSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp
            )
            Spacer(Modifier.height(8.dp))

            IosQualitySegmentedControl(
                selected = selectedQuality,
                onSelect = onQualitySelect
            )

            if (selectedQuality.targetShortSide != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Mode Hemat: otomatis turunkan video ke ${selectedQuality.targetShortSide}p (${selectedQuality.targetFps}fps, audio ${selectedQuality.audioBitrate} mono)",
                    color = colors.accent,
                    fontSize = 11.sp
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.pillBackground,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(
                            enabled = extractedUrls.isNotEmpty() && !isFetchingPreview && !isDownloading,
                            onClick = onPreview
                        )
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (isFetchingPreview) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.2.dp,
                                color = colors.accent
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Visibility,
                                contentDescription = "Pratinjau Thumbnail",
                                tint = if (extractedUrls.isNotEmpty()) colors.labelPrimary else colors.labelTertiary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                val btnLabel = when {
                    isDownloading -> "Mengunduh..."
                    extractedUrls.size > 1 -> "Unduh Semua (${extractedUrls.size})"
                    else -> "Unduh Sekarang"
                }

                IosPrimaryButton(
                    text = btnLabel,
                    icon = Icons.Rounded.ArrowDownward,
                    enabled = extractedUrls.isNotEmpty() && !isDownloading,
                    loading = isDownloading,
                    containerColor = primaryPlatform?.accentColor ?: colors.accent,
                    onClick = onDownload,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Storage Destination Quick Row (hanya tampil sekali saat pertama kali buka)
        AnimatedVisibility(
            visible = showFirstTimeFolderCard,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            IosGlassCard(
                cornerRadius = 18.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                modifier = Modifier.clickable(enabled = !isDownloading, onClick = onPickFolder)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.accent.copy(alpha = 0.14f),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Folder Khusus Penyimpanan",
                            color = colors.labelPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = destinationLabel,
                            color = colors.labelSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismissFolderCard,
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Tutup",
                            tint = colors.labelTertiary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // Thumbnail Previews (before download)
        AnimatedVisibility(
            visible = previews.isNotEmpty() && batchQueue.isEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "PRATINJAU THUMBNAIL (${previews.size})",
                    color = colors.labelSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.7.sp
                )
                previews.forEach { item ->
                    IosGlassCard(contentPadding = PaddingValues(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(88.dp)
                                    .aspectRatio(16f / 10f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.pillBackground),
                                contentAlignment = Alignment.Center
                            ) {
                                if (!item.thumbnailUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = item.thumbnailUrl,
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.Movie,
                                        contentDescription = null,
                                        tint = colors.labelTertiary
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = item.title,
                                    color = colors.labelPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        append(item.uploader)
                                        if (item.durationSeconds > 0) {
                                            append(" • ")
                                            append(formatDuration(item.durationSeconds))
                                        }
                                    },
                                    color = colors.labelSecondary,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // Batch Queue Progress & Results
        AnimatedVisibility(
            visible = batchQueue.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            val doneCount = batchQueue.count { it.status == BatchItemStatus.DONE }
            val failedCount = batchQueue.count { it.status == BatchItemStatus.FAILED }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "ANTREAN UNDUHAN ($doneCount/${batchQueue.size})",
                        color = colors.labelSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.7.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isDownloading) {
                            Surface(
                                shape = CircleShape,
                                color = colors.destructive.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(onClick = onCancel)
                            ) {
                                Text(
                                    text = "Batal",
                                    color = colors.destructive,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        } else if (failedCount > 0) {
                            Surface(
                                shape = CircleShape,
                                color = colors.accent.copy(alpha = 0.14f),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(onClick = onRetryFailed)
                            ) {
                                Text(
                                    text = "Coba Lagi ($failedCount)",
                                    color = colors.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                batchQueue.forEach { item ->
                    BatchQueueCard(
                        item = item,
                        videoImageLoader = videoImageLoader,
                        onOpenItem = onOpenItem,
                        onShareItem = onShareItem,
                        onWebFallback = { onOpenWebFallback(item.id, item.url) }
                    )
                }
            }
        }

        // Error Banner
        AnimatedVisibility(
            visible = statusError != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            statusError?.let { err ->
                IosGlassCard(contentPadding = PaddingValues(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = colors.destructive,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = err,
                            color = colors.labelPrimary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BatchQueueCard(
    item: BatchDownloadItem,
    videoImageLoader: ImageLoader,
    onOpenItem: (SavedMediaItem) -> Unit,
    onShareItem: (SavedMediaItem) -> Unit,
    onWebFallback: () -> Unit
) {
    val colors = LocalIosColors.current
    val context = LocalContext.current

    IosGlassCard(contentPadding = PaddingValues(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Thumbnail Preview (Remote thumbnail OR local video frame)
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.pillBackground),
                contentAlignment = Alignment.Center
            ) {
                val thumbUrl = item.preview?.thumbnailUrl
                val savedUri = item.savedItem?.contentUri
                when {
                    savedUri != null && item.savedItem.isAudio.not() -> {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(savedUri)
                                .build(),
                            imageLoader = videoImageLoader,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    !thumbUrl.isNullOrBlank() -> {
                        AsyncImage(
                            model = thumbUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = item.platform.accentColor,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = item.savedItem?.title ?: item.preview?.title ?: item.url,
                    color = colors.labelPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                when (item.status) {
                    BatchItemStatus.QUEUED -> {
                        Text(
                            text = "${item.platform.displayName} • Menunggu antrean",
                            color = colors.labelSecondary,
                            fontSize = 11.sp
                        )
                    }
                    BatchItemStatus.DOWNLOADING -> {
                        Text(
                            text = "${item.progress.toInt()}% • ${item.methodUsed.ifBlank { "Memproses..." }}",
                            color = colors.accent,
                            fontSize = 11.sp
                        )
                        LinearProgressIndicator(
                            progress = { (item.progress / 100f).coerceIn(0.05f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape),
                            color = item.platform.accentColor,
                            trackColor = colors.pillBackground,
                            strokeCap = StrokeCap.Round
                        )
                    }
                    BatchItemStatus.DONE -> {
                        val saved = item.savedItem
                        Text(
                            text = if (saved != null) {
                                "Tersimpan (${Formatter.formatShortFileSize(context, saved.sizeBytes)}) • ${saved.folderLabel}"
                            } else "Selesai",
                            color = colors.success,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BatchItemStatus.FAILED -> {
                        Text(
                            text = item.error ?: "Gagal mengunduh",
                            color = colors.destructive,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = CircleShape,
                            color = colors.accent,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onWebFallback)
                        ) {
                            Text(
                                text = "Unduh via SnapSave / Web",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }

            if (item.status == BatchItemStatus.DONE && item.savedItem != null) {
                IconButton(
                    onClick = { onOpenItem(item.savedItem) },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Buka",
                        tint = colors.accent
                    )
                }
                IconButton(
                    onClick = { onShareItem(item.savedItem) },
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Bagikan",
                        tint = colors.labelSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else if (item.status == BatchItemStatus.DONE) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = colors.success,
                    modifier = Modifier.size(20.dp)
                )
            } else if (item.status == BatchItemStatus.FAILED) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = colors.destructive,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun HistoryTabContent(
    items: List<SavedMediaItem>,
    videoImageLoader: ImageLoader,
    onOpen: (SavedMediaItem) -> Unit,
    onShare: (SavedMediaItem) -> Unit,
    onDelete: (SavedMediaItem) -> Unit
) {
    val colors = LocalIosColors.current
    val context = LocalContext.current

    if (items.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp, vertical = 60.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.glassSurface,
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Movie,
                            contentDescription = null,
                            tint = colors.labelTertiary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Belum Ada Unduhan",
                    color = colors.labelPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Video atau audio yang kamu unduh akan tampil otomatis dengan preview thumbnail di sini.",
                    color = colors.labelSecondary,
                    fontSize = 13.sp
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(items, key = { "${it.id}_${it.contentUri}" }) { item ->
            IosGlassCard(
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.clickable { onOpen(item) }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Video Frame Thumbnail Preview
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.accent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (item.isAudio) {
                            Icon(
                                imageVector = Icons.Rounded.AudioFile,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(24.dp)
                            )
                        } else {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(item.contentUri)
                                    .build(),
                                imageLoader = videoImageLoader,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.55f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            color = colors.labelPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "${if (item.isAudio) "Audio" else "Video"} • ${
                                Formatter.formatShortFileSize(context, item.sizeBytes)
                            }",
                            color = colors.labelSecondary,
                            fontSize = 12.sp
                        )
                        Text(
                            text = item.folderLabel,
                            color = colors.labelTertiary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    IconButton(
                        onClick = { onShare(item) },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Bagikan",
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = { onDelete(item) },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Hapus",
                            tint = colors.destructive,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun openMediaItem(context: Context, item: SavedMediaItem) {
    try {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(item.contentUri, item.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Buka dengan"))
    } catch (_: Exception) {
    }
}

private fun shareMediaItem(context: Context, item: SavedMediaItem) {
    try {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType
            putExtra(Intent.EXTRA_STREAM, item.contentUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Bagikan media"))
    } catch (_: Exception) {
    }
}

private fun formatDuration(totalSeconds: Int): String {
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    return "%d:%02d".format(mins, secs)
}

private fun friendlyError(raw: String?): String {
    val msg = raw.orEmpty()
    return when {
        msg.contains("Login IG", ignoreCase = true) -> msg
        msg.contains("not available to everyone", ignoreCase = true) ||
            msg.contains("Private", ignoreCase = true) ||
            msg.contains("login", ignoreCase = true) ->
            "Konten dibatasi Instagram. Buka Pengaturan -> Login IG (Cookies) lalu coba unduh lagi."
        msg.contains("Unsupported URL", ignoreCase = true) ->
            "Link ini belum didukung atau bukan halaman video publik."
        msg.contains("Unable to resolve host", ignoreCase = true) ->
            "Tidak ada koneksi internet. Periksa jaringan kamu."
        msg.isBlank() -> "Gagal memproses link. Coba perbarui engine di Pengaturan."
        else -> msg.lines().lastOrNull { it.isNotBlank() }?.take(160) ?: msg.take(160)
    }
}
