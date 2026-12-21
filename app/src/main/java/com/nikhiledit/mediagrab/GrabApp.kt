package com.nikhiledit.mediagrab

import android.app.Application
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL

class GrabApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Thread {
            try {
                YoutubeDL.getInstance().init(this)
                FFmpeg.getInstance().init(this)
            } catch (_: Throwable) {
                // Initialized lazily again if needed
            }
        }.start()
    }
}
