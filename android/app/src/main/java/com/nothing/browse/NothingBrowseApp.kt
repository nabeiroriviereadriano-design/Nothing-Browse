package com.nothing.browse

import android.app.Application
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

class NothingBrowseApp : Application() {
    lateinit var runtime: GeckoRuntime
    override fun onCreate() {
        super.onCreate()
        if (getProcessName() != packageName) return
        runtime = GeckoRuntime.create(this, GeckoRuntimeSettings.Builder().extensionsWebAPIEnabled(true).build())
        Thread { runCatching { YoutubeDL.getInstance().init(this); FFmpeg.getInstance().init(this) } }.start()
    }
}
