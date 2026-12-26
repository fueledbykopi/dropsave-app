package com.dropsave.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Ultra-low-RAM thumbnail loader (max 2 MB LruCache, RGB_565 bitmaps, zero third-party image lib).
 */
object ThumbLoader {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cache = object : LruCache<String, Bitmap>(2 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun clear() {
        cache.evictAll()
    }

    fun loadLocalVideo(context: Context, uri: Uri, imageView: ImageView) {
        val key = "local:$uri"
        imageView.tag = key
        cache.get(key)?.let {
            imageView.setImageBitmap(it)
            return
        }
        imageView.setImageDrawable(null)
        val appCtx = context.applicationContext
        scope.launch {
            val bmp = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    appCtx.contentResolver.loadThumbnail(uri, Size(144, 144), null)
                } else {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(appCtx, uri)
                        retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } finally {
                        runCatching { retriever.release() }
                    }
                }
            }.getOrNull()

            if (bmp != null) {
                cache.put(key, bmp)
                withContext(Dispatchers.Main) {
                    if (imageView.tag == key) {
                        imageView.setImageBitmap(bmp)
                    }
                }
            }
        }
    }

    fun loadRemote(url: String?, imageView: ImageView) {
        if (url.isNullOrBlank()) {
            imageView.tag = null
            imageView.setImageDrawable(null)
            return
        }
        val key = "net:$url"
        imageView.tag = key
        cache.get(key)?.let {
            imageView.setImageBitmap(it)
            return
        }
        imageView.setImageDrawable(null)
        scope.launch {
            val bmp = runCatching {
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 6000
                    readTimeout = 6000
                    instanceFollowRedirects = true
                }
                try {
                    if (conn.responseCode in 200..299) {
                        val opts = BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.RGB_565
                            inSampleSize = 2
                        }
                        conn.inputStream.use { BitmapFactory.decodeStream(it, null, opts) }
                    } else null
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()

            if (bmp != null) {
                cache.put(key, bmp)
                withContext(Dispatchers.Main) {
                    if (imageView.tag == key) {
                        imageView.setImageBitmap(bmp)
                    }
                }
            }
        }
    }
}
