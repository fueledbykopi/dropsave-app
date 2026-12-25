package com.dropsave.app.engine

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.dropsave.app.DropSaveApp
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object DownloadEngine {

    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    suspend fun ensureReady(): Boolean = DropSaveApp.engineReady.await()

    suspend fun fetchPreview(context: Context, rawUrl: String): MediaPreview = withContext(Dispatchers.IO) {
        val cleanUrl = SocialPlatform.extractFirstUrl(rawUrl)
            ?: throw IllegalArgumentException("Link tidak valid")
        val platform = SocialPlatform.detect(cleanUrl)

        // Untuk Instagram, coba fast preview (Embed/GraphQL/Mirror) dulu agar thumbnail cepat & tahan blokir
        if (platform == SocialPlatform.INSTAGRAM) {
            val fast = InstagramFallbackExtractor.fetchFastPreview(context, cleanUrl)
            if (fast != null) return@withContext fast
        }

        // Coba yt-dlp getInfo
        if (ensureReady()) {
            try {
                val request = YoutubeDLRequest(cleanUrl).apply {
                    addOption("--no-playlist")
                    addOption("--no-check-certificates")
                    addOption("--user-agent", DESKTOP_UA)
                    if (platform == SocialPlatform.INSTAGRAM && CookieHelper.hasInstagramCookies(context)) {
                        addOption("--cookies", CookieHelper.getCookieFile(context).absolutePath)
                    }
                }
                val info = YoutubeDL.getInstance().getInfo(request)
                return@withContext MediaPreview(
                    url = cleanUrl,
                    title = info.title?.takeIf { it.isNotBlank() } ?: "Video ${platform.displayName}",
                    uploader = info.uploader?.takeIf { it.isNotBlank() } ?: platform.displayName,
                    thumbnailUrl = info.thumbnail,
                    durationSeconds = info.duration,
                    platform = platform
                )
            } catch (_: Exception) {
                // Fall through to OpenGraph fallback
            }
        }

        // Fallback terakhir: OpenGraph meta tags
        InstagramFallbackExtractor.fetchFastPreview(context, cleanUrl)
            ?: MediaPreview(
                url = cleanUrl,
                title = "Video ${platform.displayName}",
                uploader = platform.displayName,
                thumbnailUrl = null,
                durationSeconds = 0,
                platform = platform
            )
    }

    suspend fun download(
        context: Context,
        rawUrl: String,
        quality: DownloadQuality,
        processId: String,
        onMethodChange: (String) -> Unit = {},
        onProgress: (progress: Float, etaSeconds: Long, statusLine: String) -> Unit
    ): SavedMediaItem = withContext(Dispatchers.IO) {
        if (!ensureReady()) {
            throw IllegalStateException("Engine belum siap: ${DropSaveApp.initError ?: "coba buka ulang aplikasi."}")
        }

        val initialUrl = SocialPlatform.extractFirstUrl(rawUrl)
            ?: throw IllegalArgumentException("Link tidak valid")
        val platform = SocialPlatform.detect(initialUrl)
        val cleanUrl = if (platform == SocialPlatform.INSTAGRAM) {
            InstagramFallbackExtractor.resolveRedirects(initialUrl)
        } else {
            initialUrl
        }

        val tempDir = File(context.cacheDir, "dl_$processId").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        try {
            val errors = mutableListOf<String>()

            // === STRATEGI 1: yt-dlp (dengan cookies jika IG sudah login + header lengkap) ===
            val hasIgCookies = platform == SocialPlatform.INSTAGRAM && CookieHelper.hasInstagramCookies(context)
            onMethodChange(if (hasIgCookies) "yt-dlp + Cookies IG" else "yt-dlp Utama")
            try {
                runYtDlp(
                    context = context,
                    url = cleanUrl,
                    platform = platform,
                    quality = quality,
                    tempDir = tempDir,
                    processId = processId,
                    useCookies = hasIgCookies,
                    relaxed = false,
                    onProgress = onProgress
                )
                findDownloadedFile(tempDir)?.let { file ->
                    val finalFile = compressIfNeeded(file, quality, tempDir, processId, onMethodChange)
                    return@withContext StorageHelper.saveMediaToUserStorage(context, finalFile, quality.isAudioOnly, platform)
                }
            } catch (e: Exception) {
                if (isCancelledError(e)) throw e
                errors.add("yt-dlp: ${shortError(e)}")
                cleanTempDir(tempDir)
            }

            // === STRATEGI 2 (KHUSUS INSTAGRAM): Multi-Extractor (Embed -> GraphQL -> Direct -> Mirror) ===
            if (platform == SocialPlatform.INSTAGRAM) {
                onMethodChange("IG Multi-Fallback (Embed/GraphQL/Mirror)")
                try {
                    val extracted = InstagramFallbackExtractor.extractAllStrategies(context, cleanUrl)
                    if (extracted != null) {
                        onMethodChange("Unduh via ${extracted.methodLabel}")
                        val safeName = extracted.title.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(70)
                        val rawMp4 = File(tempDir, "${safeName}.mp4")
                        InstagramFallbackExtractor.downloadDirectStream(
                            videoUrl = extracted.videoUrl,
                            destFile = rawMp4,
                            cookieHeader = CookieHelper.getCookieHeader(context),
                            onProgress = { pct -> onProgress(pct, 0L, extracted.methodLabel) }
                        )

                        val finalFile = when {
                            quality.isAudioOnly -> convertToMp3ViaYtDlp(rawMp4, tempDir, processId) ?: rawMp4
                            quality.targetShortSide != null -> compressIfNeeded(rawMp4, quality, tempDir, processId, onMethodChange)
                            else -> rawMp4
                        }
                        val isAudioOutput = finalFile.extension.equals("mp3", ignoreCase = true)
                        return@withContext StorageHelper.saveMediaToUserStorage(context, finalFile, isAudioOutput, platform)
                    } else {
                        errors.add("IG Fallback: tidak menemukan stream video")
                    }
                } catch (e: Exception) {
                    if (isCancelledError(e)) throw e
                    errors.add("IG Fallback: ${shortError(e)}")
                    cleanTempDir(tempDir)
                }
            }

            // === STRATEGI 3: yt-dlp Mode Kompatibilitas (IPv4 + Format Fleksibel) ===
            onMethodChange("yt-dlp Mode Kompatibilitas")
            try {
                runYtDlp(
                    context = context,
                    url = cleanUrl,
                    platform = platform,
                    quality = quality,
                    tempDir = tempDir,
                    processId = processId,
                    useCookies = hasIgCookies,
                    relaxed = true,
                    onProgress = onProgress
                )
                findDownloadedFile(tempDir)?.let { file ->
                    val finalFile = compressIfNeeded(file, quality, tempDir, processId, onMethodChange)
                    return@withContext StorageHelper.saveMediaToUserStorage(context, finalFile, quality.isAudioOnly, platform)
                }
            } catch (e: Exception) {
                if (isCancelledError(e)) throw e
                errors.add("Kompatibilitas: ${shortError(e)}")
                cleanTempDir(tempDir)
            }

            val combined = errors.joinToString(" | ")
            if (platform == SocialPlatform.INSTAGRAM && !hasIgCookies) {
                throw IllegalStateException(
                    "Instagram membatasi akses langsung. Tap 'Unduh via SnapSave' di bawah atau Login IG. ($combined)"
                )
            }
            throw IllegalStateException("Gagal otomatis. Coba tap 'Unduh via SnapSave'. ($combined)")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    /**
     * Unduh langsung dari URL video hasil tangkapan Web Fallback (SnapSave / FastDL / SSSInstagram),
     * lalu otomatis kompres (480p / 360p / MP3) jika dipilih dan simpan ke folder khusus pengguna.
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
        val platform = SocialPlatform.detect(originalUrl)
        val tempDir = File(context.cacheDir, "dl_web_$processId").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }
        try {
            onMethodChange("Mengunduh dari Web Fallback...")
            val shortcode = SocialPlatform.extractInstagramShortcode(originalUrl)
                ?: System.currentTimeMillis().toString()
            val rawMp4 = File(tempDir, "${platform.folderSlug}_${shortcode}.mp4")
            InstagramFallbackExtractor.downloadDirectStream(
                videoUrl = directMediaUrl,
                destFile = rawMp4,
                cookieHeader = cookieHeader,
                customUserAgent = userAgent,
                onProgress = { pct -> onProgress(pct, 0L, "Web Fallback") }
            )

            val finalFile = when {
                quality.isAudioOnly -> {
                    onMethodChange("Mengonversi ke MP3...")
                    convertToMp3ViaYtDlp(rawMp4, tempDir, processId) ?: rawMp4
                }
                quality.targetShortSide != null -> {
                    compressIfNeeded(rawMp4, quality, tempDir, processId, onMethodChange)
                }
                else -> rawMp4
            }

            val isAudioOutput = finalFile.extension.equals("mp3", ignoreCase = true)
            StorageHelper.saveMediaToUserStorage(context, finalFile, isAudioOutput, platform)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun runYtDlp(
        context: Context,
        url: String,
        platform: SocialPlatform,
        quality: DownloadQuality,
        tempDir: File,
        processId: String,
        useCookies: Boolean,
        relaxed: Boolean,
        onProgress: (Float, Long, String) -> Unit
    ) {
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("--restrict-filenames")
            addOption("--no-check-certificates")
            addOption("--geo-bypass")
            addOption("--retries", "3")
            addOption("--fragment-retries", "3")
            addOption("--user-agent", DESKTOP_UA)
            addOption("-o", "${tempDir.absolutePath}/%(title).75s_%(id)s.%(ext)s")

            if (platform == SocialPlatform.INSTAGRAM) {
                addOption("--add-header", "Referer:https://www.instagram.com/")
                if (useCookies && CookieHelper.hasInstagramCookies(context)) {
                    addOption("--cookies", CookieHelper.getCookieFile(context).absolutePath)
                    addOption("--sleep-requests", "1")
                }
            }

            if (relaxed) {
                addOption("--force-ipv4")
            }

            if (quality.isAudioOnly) {
                addOption("-x")
                addOption("--audio-format", "mp3")
                addOption("--audio-quality", "0")
            } else {
                val formatSelector = if (relaxed) {
                    "best/bestvideo+bestaudio"
                } else {
                    when (quality) {
                        DownloadQuality.BEST ->
                            "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best"
                        DownloadQuality.HD_720 ->
                            "bestvideo[height<=720][ext=mp4]+bestaudio[ext=m4a]/best[height<=720][ext=mp4]/best[height<=720]/best"
                        DownloadQuality.SD_480 ->
                            "bestvideo[height<=480][ext=mp4]+bestaudio[ext=m4a]/best[height<=480][ext=mp4]/best[height<=480]/best"
                        DownloadQuality.LOW_360 ->
                            "bestvideo[height<=360][ext=mp4]+bestaudio[ext=m4a]/best[height<=360][ext=mp4]/best[height<=360]/best"
                        DownloadQuality.AUDIO_MP3 -> "bestaudio/best"
                    }
                }
                addOption("-f", formatSelector)
                addOption("--merge-output-format", "mp4")
            }
        }

        YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
            val clamped = if (progress < 0f) 0f else progress.coerceIn(0f, 100f)
            onProgress(clamped, etaInSeconds, line)
        }
    }

    private fun compressIfNeeded(
        sourceFile: File,
        quality: DownloadQuality,
        tempDir: File,
        processId: String,
        onMethodChange: (String) -> Unit
    ): File {
        val res = quality.targetShortSide ?: return sourceFile
        val fps = quality.targetFps ?: 15
        onMethodChange("Menurunkan kualitas ke ${res}p (${fps}fps)...")

        val baseName = sourceFile.nameWithoutExtension
        val stagedMov = File(tempDir, "${baseName}_src.mov")
        val outTemplate = File(tempDir, "${baseName}_${res}p.%(ext)s").absolutePath
        val expectedOut = File(tempDir, "${baseName}_${res}p.mp4")

        return try {
            if (!sourceFile.renameTo(stagedMov)) {
                sourceFile.copyTo(stagedMov, overwrite = true)
            }
            val scaleExpr = "scale='if(gte(iw,ih),-2,trunc(min(iw,$res)/2)*2)':'if(gte(iw,ih),trunc(min(ih,$res)/2)*2,-2)',fps=$fps"
            val ffArgs = "-vf $scaleExpr -c:v libx264 -preset veryfast -crf ${quality.crf} -pix_fmt yuv420p -c:a aac -ac 1 -ar 16000 -b:a ${quality.audioBitrate} -movflags +faststart"

            val req = YoutubeDLRequest(stagedMov.toURI().toString()).apply {
                addOption("--enable-file-urls")
                addOption("--recode-video", "mp4")
                addOption("--postprocessor-args", "VideoConvertor+ffmpeg_o:$ffArgs")
                addOption("-o", outTemplate)
            }
            YoutubeDL.getInstance().execute(req, "${processId}_cmp")
            if (expectedOut.exists() && expectedOut.length() > 10_000L) {
                stagedMov.delete()
                expectedOut
            } else {
                // Fallback safely to original file if ffmpeg compression failed
                if (stagedMov.exists() && !sourceFile.exists()) stagedMov.renameTo(sourceFile)
                sourceFile
            }
        } catch (_: Exception) {
            if (stagedMov.exists() && !sourceFile.exists()) stagedMov.renameTo(sourceFile)
            sourceFile
        }
    }

    private fun convertToMp3ViaYtDlp(inputMp4: File, tempDir: File, processId: String): File? {
        return try {
            val outMp3 = File(tempDir, "${inputMp4.nameWithoutExtension}.mp3")
            val req = YoutubeDLRequest(inputMp4.toURI().toString()).apply {
                addOption("--enable-file-urls")
                addOption("-x")
                addOption("--audio-format", "mp3")
                addOption("-o", outMp3.absolutePath)
            }
            YoutubeDL.getInstance().execute(req, "${processId}_mp3")
            if (outMp3.exists() && outMp3.length() > 1000L) outMp3 else null
        } catch (_: Exception) {
            null
        }
    }

    private fun findDownloadedFile(tempDir: File): File? {
        return tempDir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") && it.length() > 1024L }
            ?.maxByOrNull { it.length() }
    }

    private fun cleanTempDir(tempDir: File) {
        tempDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun isCancelledError(e: Exception): Boolean {
        val msg = e.message.orEmpty()
        return msg.contains("destroyed", ignoreCase = true) || msg.contains("cancel", ignoreCase = true)
    }

    private fun shortError(e: Exception): String {
        val msg = e.message.orEmpty()
        return msg.lines().lastOrNull { it.isNotBlank() }?.take(90) ?: "error"
    }

    fun cancel(processId: String) {
        try {
            YoutubeDL.getInstance().destroyProcessById(processId)
        } catch (_: Exception) {
        }
    }

    suspend fun updateEngine(context: Context): String = withContext(Dispatchers.IO) {
        if (!ensureReady()) {
            return@withContext "Engine belum siap"
        }
        val status = YoutubeDL.getInstance().updateYoutubeDL(context)
        when (status) {
            YoutubeDL.UpdateStatus.DONE -> "Engine yt-dlp berhasil diperbarui!"
            YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Engine sudah versi terbaru."
            null -> "Gagal memeriksa pembaruan."
        }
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
