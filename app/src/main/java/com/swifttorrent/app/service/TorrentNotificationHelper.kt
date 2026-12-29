package com.swifttorrent.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.swifttorrent.app.MainActivity
import com.swifttorrent.app.R
import com.swifttorrent.app.data.TorrentItem
import com.swifttorrent.app.data.TorrentUiState
import com.swifttorrent.app.engine.FormatUtils
import kotlin.math.roundToInt

object TorrentNotificationHelper {

    private const val LEGACY_CHANNEL_DOWNLOADS = "swift_torrent_downloads"
    const val CHANNEL_DOWNLOADS = "swift_torrent_downloads_v2"
    const val CHANNEL_COMPLETED = "swift_torrent_completed"
    const val GROUP_KEY_TORRENTS = "com.swifttorrent.GROUP_DOWNLOADS"

    const val SUMMARY_NOTIFICATION_ID = 1001

    const val ACTION_TOGGLE_PAUSE = "com.swifttorrent.ACTION_TOGGLE_PAUSE"
    const val ACTION_STOP_ALL = "com.swifttorrent.ACTION_STOP_ALL"
    const val ACTION_NOTIFICATION_DISMISSED = "com.swifttorrent.ACTION_NOTIFICATION_DISMISSED"
    const val EXTRA_INFO_HASH = "extra_info_hash"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        try {
            manager.deleteNotificationChannel(LEGACY_CHANNEL_DOWNLOADS)
        } catch (_: Exception) {
        }

        val downloadChannel = NotificationChannel(
            CHANNEL_DOWNLOADS,
            "Active Downloads",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Live download progress and speed"
            setShowBadge(false)
            enableVibration(false)
            enableLights(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        val completedChannel = NotificationChannel(
            CHANNEL_COMPLETED,
            "Completed Downloads",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Alerts when a download finishes"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }

        manager.createNotificationChannel(downloadChannel)
        manager.createNotificationChannel(completedChannel)
    }

    fun childNotificationId(infoHash: String): Int {
        return 2000 + (infoHash.hashCode() and 0x7FFF)
    }

    private fun completedNotificationId(infoHash: String): Int {
        return 40000 + (infoHash.hashCode() and 0x3FFF)
    }

    /**
     * Clean Chrome-style single-line status: downloaded / total • remaining left • live speed
     */
    private fun formatChromeProgressLine(item: TorrentItem): String {
        val pct = (item.progress * 100f).roundToInt().coerceIn(0, 100)
        val speed = FormatUtils.formatSpeed(item.downloadSpeedBps)
        val doneStr = FormatUtils.formatBytes(item.downloadedBytes)
        val totalStr = FormatUtils.formatBytes(item.totalBytes)
        val leftBytes = (item.totalBytes - item.downloadedBytes).coerceAtLeast(0L)
        val leftStr = FormatUtils.formatBytes(leftBytes)

        return when (item.state) {
            TorrentUiState.WAITING_NETWORK -> {
                if (item.totalBytes > 0L) "Waiting for network... • $doneStr / $totalStr"
                else "Waiting for network..."
            }
            TorrentUiState.METADATA -> "Connecting to peers..."
            TorrentUiState.CHECKING -> "Verifying files ($pct%)..."
            TorrentUiState.PAUSED -> {
                if (item.totalBytes > 0L) "Paused • $doneStr / $totalStr"
                else "Paused"
            }
            else -> {
                if (item.totalBytes > 0L) {
                    "$doneStr / $totalStr • $leftStr left • $speed"
                } else {
                    "Downloading... • $speed"
                }
            }
        }
    }

    fun buildSummaryNotification(
        context: Context,
        activeTorrents: List<TorrentItem>,
        totalDownBps: Long,
        totalUpBps: Long
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = PendingIntent.getBroadcast(
            context,
            999,
            Intent(context, NotificationDismissReceiver::class.java).apply {
                action = ACTION_NOTIFICATION_DISMISSED
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val isMultiGroup = activeTorrents.size >= 2

        val title = when {
            activeTorrents.isEmpty() -> "Swift Torrent Ready"
            activeTorrents.size == 1 -> activeTorrents.first().name
            else -> "Downloading ${activeTorrents.size} files"
        }

        val subtitle = when {
            activeTorrents.isEmpty() -> "Ready for downloads"
            activeTorrents.size == 1 -> formatChromeProgressLine(activeTorrents.first())
            else -> {
                val allWaiting = activeTorrents.all { it.state == TorrentUiState.WAITING_NETWORK }
                val totalDone = activeTorrents.sumOf { it.downloadedBytes }
                val totalSize = activeTorrents.sumOf { it.totalBytes }
                val totalLeft = (totalSize - totalDone).coerceAtLeast(0L)
                if (allWaiting) {
                    "Waiting for network... • Auto-resume ready"
                } else if (totalSize > 0L) {
                    "${FormatUtils.formatBytes(totalDone)} / ${FormatUtils.formatBytes(totalSize)} • ${FormatUtils.formatBytes(totalLeft)} left • ${FormatUtils.formatSpeed(totalDownBps)}"
                } else {
                    "Downloading... • ${FormatUtils.formatSpeed(totalDownBps)}"
                }
            }
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_swift)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setDeleteIntent(dismissIntent)

        if (isMultiGroup) {
            builder.setGroup(GROUP_KEY_TORRENTS)
            builder.setGroupSummary(true)
        }

        if (activeTorrents.size == 1) {
            val single = activeTorrents.first()
            val pct = (single.progress * 100f).roundToInt().coerceIn(0, 100)
            val indeterminate = single.state == TorrentUiState.METADATA || single.state == TorrentUiState.CHECKING
            builder.setProgress(100, pct, indeterminate)
            builder.setSubText(if (indeterminate) "Connecting" else "$pct%")
            builder.addAction(buildPauseResumeAction(context, single))
        }

        return builder.build()
    }

    fun buildChildNotification(context: Context, item: TorrentItem): Notification {
        val openAppIntent = PendingIntent.getActivity(
            context,
            childNotificationId(item.infoHash),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_INFO_HASH, item.infoHash)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = PendingIntent.getBroadcast(
            context,
            childNotificationId(item.infoHash) + 50000,
            Intent(context, NotificationDismissReceiver::class.java).apply {
                action = ACTION_NOTIFICATION_DISMISSED
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pct = (item.progress * 100f).roundToInt().coerceIn(0, 100)
        val indeterminate = item.state == TorrentUiState.METADATA || item.state == TorrentUiState.CHECKING

        return NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_stat_swift)
            .setContentTitle(item.name)
            .setContentText(formatChromeProgressLine(item))
            .setSubText(if (indeterminate) "Connecting" else "$pct%")
            .setProgress(100, pct, indeterminate)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setGroup(GROUP_KEY_TORRENTS)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setDeleteIntent(dismissIntent)
            .addAction(buildPauseResumeAction(context, item))
            .build()
    }

    fun postCompletedNotification(context: Context, name: String, infoHash: String) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val openAppIntent = PendingIntent.getActivity(
            context,
            completedNotificationId(infoHash),
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_COMPLETED)
            .setSmallIcon(R.drawable.ic_stat_swift)
            .setContentTitle("Download complete")
            .setContentText(name)
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        nm.notify(completedNotificationId(infoHash), notification)
    }

    private fun buildPauseResumeAction(context: Context, item: TorrentItem): NotificationCompat.Action {
        val actionIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_TOGGLE_PAUSE
            putExtra(EXTRA_INFO_HASH, item.infoHash)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            childNotificationId(item.infoHash) + 10000,
            actionIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val label = if (item.isPaused) "Resume" else "Pause"
        return NotificationCompat.Action.Builder(0, label, pi).build()
    }
}
