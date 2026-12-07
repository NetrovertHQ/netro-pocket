package com.netrovert.pocket

import android.app.Application

class PocketApp : Application() {
    override fun onCreate() { super.onCreate(); MoveWorker.channel(this) }
}
