package com.dropsave.app.engine

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

object StorageHelper {
    private const val PREF_NAME = "dropsave_prefs"
    private const val KEY_CUSTOM_TREE_URI = "custom_tree_uri"
    private const val KEY_CUSTOM_FOLDER_NAME = "custom_folder_name"
    private const val KEY_STORAGE_PROMPT_SEEN = "storage_prompt_seen"
    const val DEFAULT_FOLDER_NAME = "DropSave"

    fun hasSeenStoragePrompt(context: Context): Boolean {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_STORAGE_PROMPT_SEEN, false)
    }

    fun markStoragePromptSeen(context: Context) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_STORAGE_PROMPT_SEEN, true)
            .apply()
    }

    fun getCustomFolderName(context: Context): String {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_FOLDER_NAME, DEFAULT_FOLDER_NAME)
            ?.trim()
            ?.replace(Regex("[^a-zA-Z0-9._ -]"), "_")
            ?.ifBlank { DEFAULT_FOLDER_NAME }
            ?: DEFAULT_FOLDER_NAME
    }

    fun setCustomFolderName(context: Context, name: String) {
        val clean = name.trim().replace(Regex("[^a-zA-Z0-9._ -]"), "_").ifBlank { DEFAULT_FOLDER_NAME }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CUSTOM_FOLDER_NAME, clean)
            .apply()
    }

    fun getCustomTreeUri(context: Context): Uri? {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_TREE_URI, null)
        return raw?.let { runCatching { Uri.parse(it) }.getOrNull() }
    }

    fun setCustomTreeUri(context: Context, treeUri: Uri?) {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        if (treeUri == null) {
            prefs.edit().remove(KEY_CUSTOM_TREE_URI).apply()
            return
        }
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        prefs.edit().putString(KEY_CUSTOM_TREE_URI, treeUri.toString()).apply()
    }

    fun getDisplayDestination(context: Context): String {
        val folderName = getCustomFolderName(context)
        val treeUri = getCustomTreeUri(context)
        return if (treeUri != null) {
            val rootName = runCatching { DocumentFile.fromTreeUri(context, treeUri)?.name }.getOrNull() ?: "Storage"
            "$rootName/$folderName/<Platform>"
        } else {
            "Movies/$folderName/<Platform>"
        }
    }

    fun saveMediaToUserStorage(
        context: Context,
        sourceFile: File,
        isAudio: Boolean,
        platform: SocialPlatform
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
        val baseFolder = getCustomFolderName(context)
        val subFolder = "$baseFolder/${platform.folderSlug}"

        val customTree = getCustomTreeUri(context)
        if (customTree != null) {
            val saved = saveToSafFolder(context, sourceFile, customTree, subFolder, displayName, mimeType, isAudio)
            if (saved != null) return saved
        }

        return saveToMediaStore(context, sourceFile, subFolder, displayName, mimeType, isAudio)
    }

    private fun saveToSafFolder(
        context: Context,
        sourceFile: File,
        treeUri: Uri,
        subFolder: String,
        displayName: String,
        mimeType: String,
        isAudio: Boolean
    ): SavedMediaItem? {
        return try {
            var dir = DocumentFile.fromTreeUri(context, treeUri) ?: return null
            for (part in subFolder.split("/").filter { it.isNotBlank() }) {
                val existing = dir.findFile(part)
                dir = if (existing != null && existing.isDirectory) {
                    existing
                } else {
                    dir.createDirectory(part) ?: return null
                }
            }
            dir.findFile(displayName)?.delete()
            val targetDoc = dir.createFile(mimeType, displayName) ?: return null
            context.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
                FileInputStream(sourceFile).use { input -> input.copyTo(out, 64 * 1024) }
            }
            val rootName = DocumentFile.fromTreeUri(context, treeUri)?.name ?: "Storage"
            SavedMediaItem(
                id = System.currentTimeMillis(),
                contentUri = targetDoc.uri,
                title = displayName,
                sizeBytes = sourceFile.length(),
                dateAddedSec = System.currentTimeMillis() / 1000L,
                isAudio = isAudio,
                mimeType = mimeType,
                folderLabel = "$rootName/$subFolder"
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun saveToMediaStore(
        context: Context,
        sourceFile: File,
        subFolder: String,
        displayName: String,
        mimeType: String,
        isAudio: Boolean
    ): SavedMediaItem {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isAudio) {
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val rootDir = if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
            val relativePath = "$rootDir/$subFolder"

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }

            val resolver = context.contentResolver
            val itemUri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Gagal menyimpan ke storage.")

            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(sourceFile).use { input -> input.copyTo(out, 64 * 1024) }
            }

            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(itemUri, values, null, null)

            return SavedMediaItem(
                id = ContentUris.parseId(itemUri),
                contentUri = itemUri,
                title = displayName,
                sizeBytes = sourceFile.length(),
                dateAddedSec = System.currentTimeMillis() / 1000L,
                isAudio = isAudio,
                mimeType = mimeType,
                folderLabel = relativePath
            )
        } else {
            @Suppress("DEPRECATION")
            val baseDir = Environment.getExternalStoragePublicDirectory(
                if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
            )
            val targetDir = File(baseDir, subFolder).apply { mkdirs() }
            val destFile = File(targetDir, displayName)
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(destFile).use { output -> input.copyTo(output, 64 * 1024) }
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
                mimeType = mimeType,
                folderLabel = subFolder
            )
        }
    }

    fun loadSavedHistory(context: Context): List<SavedMediaItem> {
        val items = mutableListOf<SavedMediaItem>()
        val folderName = getCustomFolderName(context)

        // 1. Load from MediaStore (Movies/Music)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryMediaStore(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, false, folderName, items)
            queryMediaStore(context, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, folderName, items)
        }

        // 2. Also scan custom SAF folder if user selected one
        runCatching {
            val treeUri = getCustomTreeUri(context)
            if (treeUri != null) {
                val root = DocumentFile.fromTreeUri(context, treeUri)
                val targetDir = root?.findFile(folderName)
                if (targetDir != null && targetDir.isDirectory) {
                    scanDocumentTree(targetDir, "${root.name ?: "Storage"}/$folderName", items)
                }
            }
        }

        return items.distinctBy { it.contentUri.toString() }.sortedByDescending { it.dateAddedSec }
    }

    private fun scanDocumentTree(dir: DocumentFile, pathLabel: String, out: MutableList<SavedMediaItem>) {
        dir.listFiles().forEach { file ->
            if (file.isDirectory) {
                scanDocumentTree(file, "$pathLabel/${file.name ?: ""}", out)
            } else if (file.isFile) {
                val mime = file.type.orEmpty()
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    val isAudio = mime.startsWith("audio/")
                    out.add(
                        SavedMediaItem(
                            id = file.uri.hashCode().toLong(),
                            contentUri = file.uri,
                            title = file.name ?: "Media",
                            sizeBytes = file.length(),
                            dateAddedSec = file.lastModified() / 1000L,
                            isAudio = isAudio,
                            mimeType = mime,
                            folderLabel = pathLabel
                        )
                    )
                }
            }
        }
    }

    private fun queryMediaStore(
        context: Context,
        collection: Uri,
        isAudio: Boolean,
        folderName: String,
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
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("%$folderName%", "%$DEFAULT_FOLDER_NAME%")
        val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

        try {
            context.contentResolver.query(collection, projection, selection, args, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                val relCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collection, id)
                    val rel = cursor.getString(relCol)?.trimEnd('/') ?: folderName
                    out.add(
                        SavedMediaItem(
                            id = id,
                            contentUri = uri,
                            title = cursor.getString(nameCol) ?: "Media",
                            sizeBytes = cursor.getLong(sizeCol),
                            dateAddedSec = cursor.getLong(dateCol),
                            isAudio = isAudio,
                            mimeType = cursor.getString(mimeCol) ?: if (isAudio) "audio/mpeg" else "video/mp4",
                            folderLabel = rel
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
    }
}
