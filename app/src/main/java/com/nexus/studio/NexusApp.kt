package com.nexus.studio

import android.app.Application

class NexusApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // DB is created lazily by NexusDatabaseHolder on first access.
    }
}
