package com.netrovert.pocket

import android.app.Application
import android.content.Context

class PocketApp : Application() {
    override fun attachBaseContext(base: Context) {
        // Apply the saved theme before any window or splash is inflated, so the first frame matches and does not flicker.
        applySavedTheme(base)
        super.attachBaseContext(base)
    }
    override fun onCreate() { super.onCreate(); Net.appContext = applicationContext; MoveWorker.channel(this) }
}
