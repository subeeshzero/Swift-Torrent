package com.swifttorrent.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.swifttorrent.app.SwiftTorrentApp
import com.swifttorrent.app.engine.CrashLogger

/**
 * On Android 14/15/16 users can accidentally swipe away ongoing foreground notifications.
 * If downloads are still active, this restores the live notification automatically after 1.2s.
 */
class NotificationDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TorrentNotificationHelper.ACTION_NOTIFICATION_DISMISSED) return
        val app = context.applicationContext as? SwiftTorrentApp ?: return
        val hasActive = app.engineManager.overview.value.activeDownloads > 0
        if (!hasActive || !TorrentForegroundService.isRunning || TorrentForegroundService.isShuttingDown) return

        val pendingResult = goAsync()
        val appCtx = context.applicationContext
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                if (app.engineManager.overview.value.activeDownloads > 0 && TorrentForegroundService.isRunning && !TorrentForegroundService.isShuttingDown) {
                    val restoreIntent = Intent(appCtx, TorrentForegroundService::class.java).apply {
                        action = TorrentForegroundService.ACTION_RESTORE_NOTIFICATION
                    }
                    ContextCompat.startForegroundService(appCtx, restoreIntent)
                }
            } catch (e: Exception) {
                CrashLogger.logError("NotifRestore", "Could not restore notification", e)
            } finally {
                pendingResult.finish()
            }
        }, 1200L)
    }
}
