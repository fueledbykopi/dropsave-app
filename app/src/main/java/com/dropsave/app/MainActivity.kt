package com.dropsave.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import coil.compose.AsyncImage
import com.dropsave.app.engine.DownloadEngine
import com.dropsave.app.engine.DownloadQuality
import com.dropsave.app.engine.MediaPreview
import com.dropsave.app.engine.SavedMediaItem
import com.dropsave.app.engine.SocialPlatform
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
                val extracted = SocialPlatform.extractFirstUrl(sharedText) ?: sharedText.trim()
                incomingSharedUrl.value = extracted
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

    var selectedTab by remember { mutableIntStateOf(0) }
    var urlText by remember { mutableStateOf("") }
    var selectedQuality by remember { mutableStateOf(DownloadQuality.BEST) }

    var preview by remember { mutableStateOf<MediaPreview?>(null) }
    var isFetchingPreview by remember { mutableStateOf(false) }

    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var downloadEta by remember { mutableLongStateOf(0L) }
    var currentProcessId by remember { mutableStateOf<String?>(null) }

    var statusError by remember { mutableStateOf<String?>(null) }
    var lastSavedItem by remember { mutableStateOf<SavedMediaItem?>(null) }
    var savedHistory by remember { mutableStateOf<List<SavedMediaItem>>(emptyList()) }

    var showSettingsSheet by remember { mutableStateOf(false) }
    var isUpdatingEngine by remember { mutableStateOf(false) }
    var engineUpdateMessage by remember { mutableStateOf<String?>(null) }

    val extractedUrl = remember(urlText) { SocialPlatform.extractFirstUrl(urlText) }
    val detectedPlatform = remember(extractedUrl) {
        extractedUrl?.let { SocialPlatform.detect(it) }
    }

    val auraAccent by animateColorAsState(
        targetValue = detectedPlatform?.accentColor ?: colors.accent,
        label = "auraAccent"
    )

    fun refreshHistory() {
        scope.launch {
            savedHistory = DownloadEngine.loadSavedHistory(context)
        }
    }

    LaunchedEffect(Unit) {
        refreshHistory()
    }

    LaunchedEffect(sharedUrl) {
        if (!sharedUrl.isNullOrBlank()) {
            urlText = sharedUrl
            selectedTab = 0
            preview = null
            statusError = null
            lastSavedItem = null
            onSharedUrlConsumed()
        }
    }

    fun pasteFromClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
        if (!clip.isNullOrBlank()) {
            urlText = SocialPlatform.extractFirstUrl(clip) ?: clip.trim()
            preview = null
            statusError = null
            lastSavedItem = null
        }
    }

    fun fetchPreview() {
        val target = extractedUrl ?: return
        isFetchingPreview = true
        statusError = null
        scope.launch {
            try {
                preview = DownloadEngine.fetchPreview(target)
            } catch (e: Exception) {
                statusError = friendlyError(e.message)
            } finally {
                isFetchingPreview = false
            }
        }
    }

    fun startDownload() {
        val target = extractedUrl ?: return
        val pid = UUID.randomUUID().toString()
        currentProcessId = pid
        isDownloading = true
        downloadProgress = 0f
        downloadEta = 0L
        statusError = null
        lastSavedItem = null

        scope.launch {
            try {
                val saved = DownloadEngine.download(
                    context = context,
                    rawUrl = target,
                    quality = selectedQuality,
                    processId = pid
                ) { progress, eta, _ ->
                    downloadProgress = progress
                    downloadEta = eta
                }
                lastSavedItem = saved
                refreshHistory()
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                if (!msg.contains("destroyed", ignoreCase = true) &&
                    !msg.contains("cancel", ignoreCase = true)
                ) {
                    statusError = friendlyError(msg)
                }
            } finally {
                isDownloading = false
                currentProcessId = null
            }
        }
    }

    fun cancelDownload() {
        currentProcessId?.let { DownloadEngine.cancel(it) }
        isDownloading = false
        currentProcessId = null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        // Subtle iOS Liquid Glass ambient top glow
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
            // iOS Top Navigation Bar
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
                            "Unduh video sosmed instan & ringan"
                        } else {
                            "Tersimpan di Galeri / DropSave"
                        },
                        color = colors.labelSecondary,
                        fontSize = 13.sp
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
                        preview = null
                        statusError = null
                    },
                    detectedPlatform = detectedPlatform,
                    extractedUrl = extractedUrl,
                    selectedQuality = selectedQuality,
                    onQualitySelect = { selectedQuality = it },
                    preview = preview,
                    isFetchingPreview = isFetchingPreview,
                    isDownloading = isDownloading,
                    downloadProgress = downloadProgress,
                    downloadEta = downloadEta,
                    statusError = statusError,
                    lastSavedItem = lastSavedItem,
                    onPaste = ::pasteFromClipboard,
                    onPreview = ::fetchPreview,
                    onDownload = ::startDownload,
                    onCancel = ::cancelDownload,
                    onOpenItem = { openMediaItem(context, it) },
                    onShareItem = { shareMediaItem(context, it) }
                )
            } else {
                HistoryTabContent(
                    items = savedHistory,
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

        // iOS 26 Floating Liquid Glass Capsule Tab Bar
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
                    .navigationBarsPadding()
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Pengaturan",
                    color = colors.labelPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )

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
                                text = "• Tekan Bagikan (Share) di TikTok, Instagram, X, atau YouTube lalu pilih DropSave.\n• Video otomatis masuk ke Galeri (Movies/DropSave) dan audio MP3 ke Music/DropSave.\n• Hanya mendukung konten publik.",
                                color = colors.labelSecondary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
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
    detectedPlatform: SocialPlatform?,
    extractedUrl: String?,
    selectedQuality: DownloadQuality,
    onQualitySelect: (DownloadQuality) -> Unit,
    preview: MediaPreview?,
    isFetchingPreview: Boolean,
    isDownloading: Boolean,
    downloadProgress: Float,
    downloadEta: Long,
    statusError: String?,
    lastSavedItem: SavedMediaItem?,
    onPaste: () -> Unit,
    onPreview: () -> Unit,
    onDownload: () -> Unit,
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
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Supported platforms pill strip
        PlatformChipsRow(detectedPlatform = detectedPlatform)

        // Main Liquid Glass Input Card
        IosGlassCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "TAUTAN VIDEO",
                    color = colors.labelSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
                if (detectedPlatform != null) {
                    Surface(
                        shape = CircleShape,
                        color = detectedPlatform.accentColor.copy(alpha = 0.15f)
                    ) {
                        Text(
                            text = detectedPlatform.displayName,
                            color = detectedPlatform.accentColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // iOS Search/URL Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.pillBackground)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Link,
                    contentDescription = null,
                    tint = detectedPlatform?.accentColor ?: colors.labelSecondary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (urlText.isEmpty()) {
                        Text(
                            text = "Tempel link TikTok, IG, X, YouTube...",
                            color = colors.labelTertiary,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = urlText,
                        onValueChange = onUrlChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = colors.labelPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Normal
                        ),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (urlText.isNotEmpty()) {
                    IconButton(
                        onClick = { onUrlChange("") },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Hapus",
                            tint = colors.labelSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                } else {
                    Surface(
                        shape = CircleShape,
                        color = colors.accent.copy(alpha = 0.14f),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onPaste)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentPaste,
                                contentDescription = "Tempel",
                                tint = colors.accent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Tempel",
                                color = colors.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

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

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Optional quick preview icon button
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.pillBackground,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable(
                            enabled = extractedUrl != null && !isFetchingPreview && !isDownloading,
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
                                contentDescription = "Pratinjau",
                                tint = if (extractedUrl != null) colors.labelPrimary else colors.labelTertiary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                IosPrimaryButton(
                    text = if (isDownloading) "Mengunduh..." else "Unduh Sekarang",
                    icon = Icons.Rounded.ArrowDownward,
                    enabled = extractedUrl != null && !isDownloading,
                    loading = isDownloading,
                    containerColor = detectedPlatform?.accentColor ?: colors.accent,
                    onClick = onDownload,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Media Preview Card
        AnimatedVisibility(
            visible = preview != null,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            preview?.let { item ->
                IosGlassCard(contentPadding = PaddingValues(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!item.thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = item.thumbnailUrl,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(96.dp)
                                    .aspectRatio(16f / 10f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.pillBackground)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = item.title,
                                color = colors.labelPrimary,
                                fontSize = 14.sp,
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
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Active Download Progress Card
        AnimatedVisibility(
            visible = isDownloading,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            IosGlassCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "Menyimpan media...",
                            color = colors.labelPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (downloadEta > 0) {
                                "${downloadProgress.toInt()}% • Sisa ${downloadEta}d"
                            } else {
                                "${downloadProgress.toInt()}% • Memproses"
                            },
                            color = colors.labelSecondary,
                            fontSize = 12.sp
                        )
                    }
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
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
                LinearProgressIndicator(
                    progress = { (downloadProgress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(7.dp)
                        .clip(CircleShape),
                    color = detectedPlatform?.accentColor ?: colors.accent,
                    trackColor = colors.pillBackground,
                    strokeCap = StrokeCap.Round
                )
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

        // Download Success Card
        AnimatedVisibility(
            visible = lastSavedItem != null && !isDownloading,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            lastSavedItem?.let { item ->
                val context = LocalContext.current
                IosGlassCard(contentPadding = PaddingValues(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = colors.success,
                            modifier = Modifier.size(26.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Tersimpan ke Galeri",
                                color = colors.labelPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "${item.title} • ${Formatter.formatShortFileSize(context, item.sizeBytes)}",
                                color = colors.labelSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = colors.accent,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onOpenItem(item) }
                        ) {
                            Text(
                                text = "Buka",
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                        IconButton(
                            onClick = { onShareItem(item) },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Bagikan",
                                tint = colors.accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTabContent(
    items: List<SavedMediaItem>,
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
                    text = "Video atau audio yang kamu unduh akan tampil otomatis di sini.",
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
        items(items, key = { it.id }) { item ->
            IosGlassCard(
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                modifier = Modifier.clickable { onOpen(item) }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = colors.accent.copy(alpha = 0.14f),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (item.isAudio) Icons.Rounded.AudioFile else Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = colors.accent,
                                modifier = Modifier.size(22.dp)
                            )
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
                    }

                    IconButton(
                        onClick = { onShare(item) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Bagikan",
                            tint = colors.accent,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = { onDelete(item) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Hapus",
                            tint = colors.destructive,
                            modifier = Modifier.size(20.dp)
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
        msg.contains("Unsupported URL", ignoreCase = true) ->
            "Link ini belum didukung atau bukan halaman video publik."
        msg.contains("Private", ignoreCase = true) || msg.contains("login", ignoreCase = true) ->
            "Konten privat atau memerlukan login tidak dapat diunduh."
        msg.contains("Unable to resolve host", ignoreCase = true) ->
            "Tidak ada koneksi internet. Periksa jaringan kamu."
        msg.isBlank() -> "Gagal memproses link. Coba perbarui engine di Pengaturan."
        else -> msg.lines().lastOrNull { it.isNotBlank() }?.take(140) ?: msg.take(140)
    }
}
