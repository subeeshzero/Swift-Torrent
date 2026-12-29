package com.swifttorrent.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.swifttorrent.app.SwiftTorrentApp

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? SwiftTorrentApp ?: return
        when (intent.action) {
            TorrentNotificationHelper.ACTION_TOGGLE_PAUSE -> {
                val hash = intent.getStringExtra(TorrentNotificationHelper.EXTRA_INFO_HASH) ?: return
                app.engineManager.togglePauseResume(hash)
            }
            TorrentNotificationHelper.ACTION_STOP_ALL -> {
                app.engineManager.pauseAll()
            }
        }
    }
}
