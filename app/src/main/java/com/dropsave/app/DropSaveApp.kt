package com.dropsave.app

import android.app.Application
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DropSaveApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            try {
                YoutubeDL.getInstance().init(this@DropSaveApp)
                try {
                    FFmpeg.getInstance().init(this@DropSaveApp)
                } catch (ffmpegErr: Throwable) {
                    Log.w(TAG, "FFmpeg init warning (continuing without ffmpeg merge)", ffmpegErr)
                }
                initError = null
                engineReady.complete(true)
                Log.i(TAG, "DropSave engine initialized")
            } catch (t: Throwable) {
                Log.e(TAG, "Failed to initialize engine", t)
                initError = "${t.javaClass.simpleName}: ${t.message}"
                engineReady.complete(false)
            }
        }
    }

    companion object {
        private const val TAG = "DropSaveApp"
        val engineReady = CompletableDeferred<Boolean>()
        @Volatile
        var initError: String? = null
    }
}
