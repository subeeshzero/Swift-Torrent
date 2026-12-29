package com.swifttorrent.app

import android.app.Application
import com.swifttorrent.app.data.SettingsRepository
import com.swifttorrent.app.engine.CrashLogger
import com.swifttorrent.app.engine.TorrentEngineManager

class SwiftTorrentApp : Application() {

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var engineManager: TorrentEngineManager
        private set

    override fun onCreate() {
        super.onCreate()
        CrashLogger.install(this)
        settingsRepository = SettingsRepository(this)
        engineManager = TorrentEngineManager(this, settingsRepository)
    }
}
