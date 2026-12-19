package com.localmusic.player

import android.app.Application
import com.localmusic.player.diagnostics.DiagnosticsLog

/** Initializes process-wide facilities before any Activity or Service is created. */
class LocalMusicApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DiagnosticsLog.initialize(this)
    }
}
