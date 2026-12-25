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
                FFmpeg.getInstance().init(this@DropSaveApp)
                engineReady.complete(true)
                Log.i(TAG, "DropSave engine initialized")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to initialize engine", e)
                engineReady.complete(false)
            }
        }
    }

    companion object {
        private const val TAG = "DropSaveApp"
        val engineReady = CompletableDeferred<Boolean>()
    }
}
