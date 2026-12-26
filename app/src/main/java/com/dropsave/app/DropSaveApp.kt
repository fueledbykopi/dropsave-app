package com.dropsave.app

import android.app.Application
import com.dropsave.app.ui.ThumbLoader

class DropSaveApp : Application() {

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
}
