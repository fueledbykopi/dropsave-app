package com.dropsave.app.engine

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.dropsave.app.DropSaveApp
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object DownloadEngine {

    private const val FOLDER_NAME = "DropSave"

    suspend fun ensureReady(): Boolean = DropSaveApp.engineReady.await()

    suspend fun fetchPreview(rawUrl: String): MediaPreview = withContext(Dispatchers.IO) {
        if (!ensureReady()) {
            throw IllegalStateException("Engine belum siap: ${DropSaveApp.initError ?: "coba buka ulang aplikasi."}")
        }
        val cleanUrl = SocialPlatform.extractFirstUrl(rawUrl)
            ?: throw IllegalArgumentException("Link tidak valid")

        val info = YoutubeDL.getInstance().getInfo(cleanUrl)
        MediaPreview(
            url = cleanUrl,
            title = info.title?.takeIf { it.isNotBlank() } ?: "Video Tanpa Judul",
            uploader = info.uploader?.takeIf { it.isNotBlank() } ?: SocialPlatform.detect(cleanUrl).displayName,
            thumbnailUrl = info.thumbnail,
            durationSeconds = info.duration,
            platform = SocialPlatform.detect(cleanUrl)
        )
    }

    suspend fun download(
        context: Context,
        rawUrl: String,
        quality: DownloadQuality,
        processId: String,
        onProgress: (progress: Float, etaSeconds: Long, statusLine: String) -> Unit
    ): SavedMediaItem = withContext(Dispatchers.IO) {
        if (!ensureReady()) {
            throw IllegalStateException("Engine belum siap: ${DropSaveApp.initError ?: "coba buka ulang aplikasi."}")
        }

        val cleanUrl = SocialPlatform.extractFirstUrl(rawUrl)
            ?: throw IllegalArgumentException("Link tidak valid")

        val tempDir = File(context.cacheDir, "dl_$processId").apply {
            if (exists()) deleteRecursively()
            mkdirs()
        }

        try {
            val request = YoutubeDLRequest(cleanUrl).apply {
                addOption("--no-playlist")
                addOption("--no-mtime")
                addOption("--restrict-filenames")
                addOption("-o", "${tempDir.absolutePath}/%(title).80s_%(id)s.%(ext)s")

                if (quality.isAudioOnly) {
                    addOption("-x")
                    addOption("--audio-format", "mp3")
                    addOption("--audio-quality", "0")
                } else {
                    val formatSelector = when (quality) {
                        DownloadQuality.BEST ->
                            "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best"
                        DownloadQuality.HD_1080 ->
                            "bestvideo[height<=1080][ext=mp4]+bestaudio[ext=m4a]/best[height<=1080][ext=mp4]/best[height<=1080]/best"
                        DownloadQuality.HD_720 ->
                            "bestvideo[height<=720][ext=mp4]+bestaudio[ext=m4a]/best[height<=720][ext=mp4]/best[height<=720]/best"
                        DownloadQuality.AUDIO_MP3 -> "bestaudio/best"
                    }
                    addOption("-f", formatSelector)
                    addOption("--merge-output-format", "mp4")
                }
            }

            YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
                val clamped = if (progress < 0f) 0f else progress.coerceIn(0f, 100f)
                onProgress(clamped, etaInSeconds, line)
            }

            val outputFile = tempDir.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                ?.maxByOrNull { it.length() }
                ?: throw IllegalStateException("File hasil download tidak ditemukan.")

            saveToGallery(context, outputFile, quality.isAudioOnly)
        } finally {
            tempDir.deleteRecursively()
        }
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

    private fun saveToGallery(
        context: Context,
        sourceFile: File,
        isAudio: Boolean
    ): SavedMediaItem {
        val ext = sourceFile.extension.lowercase().ifBlank { if (isAudio) "mp3" else "mp4" }
        val mimeType = when (ext) {
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "webm" -> if (isAudio) "audio/webm" else "video/webm"
            "mkv" -> "video/x-matroska"
            else -> if (isAudio) "audio/mpeg" else "video/mp4"
        }
        val displayName = sourceFile.name

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isAudio) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val relativePath = if (isAudio) {
                "${Environment.DIRECTORY_MUSIC}/$FOLDER_NAME"
            } else {
                "${Environment.DIRECTORY_MOVIES}/$FOLDER_NAME"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val itemUri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Gagal menyimpan ke Galeri.")

            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            }

            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(itemUri, values, null, null)

            val id = ContentUris.parseId(itemUri)
            return SavedMediaItem(
                id = id,
                contentUri = itemUri,
                title = displayName,
                sizeBytes = sourceFile.length(),
                dateAddedSec = System.currentTimeMillis() / 1000L,
                isAudio = isAudio,
                mimeType = mimeType
            )
        } else {
            val baseDir = Environment.getExternalStoragePublicDirectory(
                if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
            )
            val targetDir = File(baseDir, FOLDER_NAME).apply { mkdirs() }
            val destFile = File(targetDir, displayName)
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output)
                }
            }
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf(mimeType),
                null
            )
            return SavedMediaItem(
                id = destFile.lastModified(),
                contentUri = Uri.fromFile(destFile),
                title = displayName,
                sizeBytes = destFile.length(),
                dateAddedSec = destFile.lastModified() / 1000L,
                isAudio = isAudio,
                mimeType = mimeType
            )
        }
    }

    suspend fun loadSavedHistory(context: Context): List<SavedMediaItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<SavedMediaItem>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryMediaStore(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, false, items)
            queryMediaStore(context, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, items)
        }
        items.sortedByDescending { it.dateAddedSec }
    }

    private fun queryMediaStore(
        context: Context,
        collection: Uri,
        isAudio: Boolean,
        out: MutableList<SavedMediaItem>
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.RELATIVE_PATH
        )
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("%$FOLDER_NAME%")
        val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

        try {
            context.contentResolver.query(collection, projection, selection, args, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    out.add(
                        SavedMediaItem(
                            id = id,
                            contentUri = uri,
                            title = cursor.getString(nameCol) ?: "Media",
                            sizeBytes = cursor.getLong(sizeCol),
                            dateAddedSec = cursor.getLong(dateCol),
                            isAudio = isAudio,
                            mimeType = cursor.getString(mimeCol) ?: if (isAudio) "audio/mpeg" else "video/mp4"
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
    }

    suspend fun deleteSavedItem(context: Context, item: SavedMediaItem): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.delete(item.contentUri, null, null) > 0
        } catch (_: Exception) {
            false
        }
    }
}
