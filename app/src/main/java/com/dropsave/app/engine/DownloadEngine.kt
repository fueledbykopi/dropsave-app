package com.dropsave.app.engine

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

object DownloadEngine {

    private val cancelledIds = ConcurrentHashMap<String, AtomicBoolean>()

    suspend fun download(
        context: Context,
        rawUrl: String,
        quality: DownloadQuality,
        processId: String,
        onMethodChange: (String) -> Unit = {},
        onProgress: (progress: Float, etaSeconds: Long, statusLine: String) -> Unit
    ): SavedMediaItem = withContext(Dispatchers.IO) {
        val cancelFlag = AtomicBoolean(false)
        cancelledIds[processId] = cancelFlag

        val initialUrl = SocialPlatform.extractFirstUrl(rawUrl)
            ?: throw IllegalArgumentException("Link tidak valid")
        val platform = SocialPlatform.detect(initialUrl)

        val tempDir = File(context.cacheDir, "dl_$processId").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        try {
            onMethodChange("Mengekstrak ${platform.displayName}...")
            val extracted = NativeSocialExtractor.extract(context, initialUrl, platform, quality)
                ?: throw IllegalStateException("Gunakan Web Fallback (SnapSave) di dalam aplikasi.")

            if (cancelFlag.get()) throw IllegalStateException("Dibatalkan")

            onMethodChange("Unduh via ${extracted.methodLabel}")
            val safeName = extracted.title.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(70)
            val ext = if (extracted.isAudio) "mp3" else "mp4"
            val destFile = File(tempDir, "$safeName.$ext")
            val cookieHeader = if (platform == SocialPlatform.INSTAGRAM) CookieHelper.getCookieHeader(context) else ""

            InstagramFallbackExtractor.downloadDirectStream(
                videoUrl = extracted.mediaUrl,
                destFile = destFile,
                cookieHeader = cookieHeader,
                onProgress = { pct ->
                    if (cancelFlag.get()) throw IllegalStateException("Dibatalkan")
                    onProgress(pct, 0L, extracted.methodLabel)
                }
            )

            if (cancelFlag.get()) throw IllegalStateException("Dibatalkan")
            StorageHelper.saveMediaToUserStorage(context, destFile, extracted.isAudio, platform)
        } finally {
            cancelledIds.remove(processId)
            tempDir.deleteRecursively()
        }
    }

    /**
     * Unduh langsung dari URL video/audio hasil tangkapan Web Fallback (SnapSave / FastDL / SnapTik / SSYouTube).
     */
    suspend fun downloadDirectUrl(
        context: Context,
        directMediaUrl: String,
        originalUrl: String,
        quality: DownloadQuality,
        cookieHeader: String,
        userAgent: String?,
        processId: String,
        onMethodChange: (String) -> Unit = {},
        onProgress: (progress: Float, etaSeconds: Long, statusLine: String) -> Unit
    ): SavedMediaItem = withContext(Dispatchers.IO) {
        val cancelFlag = AtomicBoolean(false)
        cancelledIds[processId] = cancelFlag

        val platform = SocialPlatform.detect(originalUrl)
        val tempDir = File(context.cacheDir, "dl_web_$processId").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        try {
            onMethodChange("Mengunduh dari SnapSave...")
            val shortcode = SocialPlatform.extractInstagramShortcode(originalUrl)
                ?: System.currentTimeMillis().toString()
            val isAudio = quality.isAudioOnly || directMediaUrl.lowercase().contains(".mp3")
            val ext = if (isAudio) "mp3" else "mp4"
            val outFile = File(tempDir, "${platform.folderSlug}_${shortcode}.$ext")

            InstagramFallbackExtractor.downloadDirectStream(
                videoUrl = directMediaUrl,
                destFile = outFile,
                cookieHeader = cookieHeader,
                customUserAgent = userAgent,
                onProgress = { pct ->
                    if (cancelFlag.get()) throw IllegalStateException("Dibatalkan")
                    onProgress(pct, 0L, "SnapSave")
                }
            )

            if (cancelFlag.get()) throw IllegalStateException("Dibatalkan")
            StorageHelper.saveMediaToUserStorage(context, outFile, isAudio, platform)
        } finally {
            cancelledIds.remove(processId)
            tempDir.deleteRecursively()
        }
    }

    fun cancel(processId: String) {
        cancelledIds[processId]?.set(true)
    }

    suspend fun loadSavedHistory(context: Context): List<SavedMediaItem> = withContext(Dispatchers.IO) {
        StorageHelper.loadSavedHistory(context)
    }

    suspend fun deleteSavedItem(context: Context, item: SavedMediaItem): Boolean = withContext(Dispatchers.IO) {
        try {
            if (item.contentUri.toString().contains("document/")) {
                DocumentFile.fromSingleUri(context, item.contentUri)?.delete() == true
            } else {
                context.contentResolver.delete(item.contentUri, null, null) > 0
            }
        } catch (_: Exception) {
            false
        }
    }
}
