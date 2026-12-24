package com.opensro.mobile

import android.app.Application
import com.opensro.mobile.platform.AndroidPlatformContext
import com.opensro.mobile.platform.BundledBot

class OpenSroApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this)
        AndroidPlatformContext.init(this)
        // Prepare the ~3 MB bot injection script off the main thread before the WebView needs it.
        BundledBot.preload(this)
    }
}
