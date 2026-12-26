package com.dropsave.app

import android.app.Application
import android.content.Context
import android.util.Log
import com.dropsave.app.ui.ThumbLoader
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class DropSaveApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // Zero eager heavy init -> instant cold start & lowest baseline RAM
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) {
            ThumbLoader.clear()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        ThumbLoader.clear()
    }

    companion object {
        private const val TAG = "DropSaveApp"
        private val initMutex = Mutex()

        @Volatile
        private var isInitialized = false

        @Volatile
        var initError: String? = null

        suspend fun ensureEngineReady(context: Context): Boolean {
            if (isInitialized) return true
            return initMutex.withLock {
                if (isInitialized) return@withLock true
                withContext(Dispatchers.IO) {
                    try {
                        val appCtx = context.applicationContext
                        YoutubeDL.getInstance().init(appCtx)
                        try {
                            FFmpeg.getInstance().init(appCtx)
                        } catch (ffmpegErr: Throwable) {
                            Log.w(TAG, "FFmpeg init warning (continuing without ffmpeg merge)", ffmpegErr)
                        }
                        initError = null
                        isInitialized = true
                        true
                    } catch (t: Throwable) {
                        Log.e(TAG, "Failed to initialize engine", t)
                        initError = "${t.javaClass.simpleName}: ${t.message}"
                        false
                    }
                }
            }
        }
    }
}
