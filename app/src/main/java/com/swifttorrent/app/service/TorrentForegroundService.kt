package com.swifttorrent.app.service

import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import androidx.core.content.ContextCompat
import com.swifttorrent.app.SwiftTorrentApp
import com.swifttorrent.app.data.TorrentItem
import com.swifttorrent.app.data.TorrentUiState
import com.swifttorrent.app.engine.CrashLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class TorrentForegroundService : Service() {

    companion object {
        const val ACTION_START = "com.swifttorrent.service.START"
        const val ACTION_RESTORE_NOTIFICATION = "com.swifttorrent.service.RESTORE_NOTIFICATION"
        const val ACTION_SHUTDOWN = "com.swifttorrent.service.SHUTDOWN"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var isShuttingDown: Boolean = false
            private set

        fun resetShutdownState() {
            isShuttingDown = false
        }

        /**
         * Crash-proof foreground service starter safe across Android 8-16 & all OEMs
         * (prevents ForegroundServiceStartNotAllowedException on cold Magnet clicks).
         */
        fun startSafely(context: Context): Boolean {
            if (isShuttingDown) return false
            val intent = Intent(context, TorrentForegroundService::class.java).apply {
                action = ACTION_START
            }
            return try {
                ContextCompat.startForegroundService(context, intent)
                true
            } catch (e: Exception) {
                CrashLogger.logError("Service", "Deferred foreground start safely caught", e)
                try {
                    context.startService(intent)
                    true
                } catch (_: Exception) {
                    false
                }
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var observerJob: Job? = null
    private var networkCheckJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private var lastPostedChildIds = emptySet<Int>()
    private var lastNotificationUpdateMs = 0L
    private var lastNetworkSignature: String = ""

    private val app: SwiftTorrentApp
        get() = application as SwiftTorrentApp

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            if (level >= 0) {
                val pct = (level * 100) / scale
                app.engineManager.updateBatteryState(pct, charging)
            }
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = scheduleNetworkSync(150L)
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = scheduleNetworkSync(150L)
        override fun onLost(network: Network) = scheduleNetworkSync(500L)
    }

    override fun onCreate() {
        super.onCreate()
        isShuttingDown = false
        isRunning = true
        TorrentNotificationHelper.createChannels(this)
        promoteToForeground(emptyList(), 0L, 0L)

        app.engineManager.startEngine()
        registerSystemMonitors()
        startNotificationObserver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHUTDOWN -> {
                performCleanShutdown()
                return START_NOT_STICKY
            }
            ACTION_RESTORE_NOTIFICATION, ACTION_START -> {
                if (isShuttingDown) return START_NOT_STICKY
                lastNotificationUpdateMs = 0L
                val torrents = app.engineManager.torrents.value
                val overview = app.engineManager.overview.value
                val tracked = torrents.filter {
                    it.state == TorrentUiState.DOWNLOADING ||
                        it.state == TorrentUiState.WAITING_NETWORK ||
                        it.state == TorrentUiState.METADATA ||
                        it.state == TorrentUiState.CHECKING ||
                        it.state == TorrentUiState.SEEDING
                }
                promoteToForeground(tracked, overview.totalDownloadBps, overview.totalUploadBps)
                postGroupedNotifications(torrents, overview.totalDownloadBps, overview.totalUploadBps, force = true)
            }
        }
        return START_NOT_STICKY
    }

    /**
     * Fires ONLY when the user swipes Swift Torrent away from the Recents tray (or taps Clear All).
     * Pressing Home or locking the screen does NOT trigger this — downloads keep running normally.
     * When swiped away, stops libtorrent, removes all notifications, releases locks, and exits cleanly
     * so nothing remains running in the background.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        CrashLogger.log("Service", "App swiped from Recents — full shutdown")
        performCleanShutdown(terminateProcess = true)
    }

    private fun performCleanShutdown(terminateProcess: Boolean = false) {
        isShuttingDown = true
        isRunning = false
        observerJob?.cancel()
        networkCheckJob?.cancel()
        releaseLocks()
        unregisterSystemMonitors()

        val nm = getSystemService(NotificationManager::class.java)
        lastPostedChildIds.forEach { nm?.cancel(it) }
        nm?.cancel(TorrentNotificationHelper.SUMMARY_NOTIFICATION_ID)
        nm?.cancelAll()

        app.engineManager.stopEngineCompletely()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()

        if (terminateProcess) {
            try {
                Thread.sleep(60L)
            } catch (_: Exception) {
            }
            Process.killProcess(Process.myPid())
        }
    }

    override fun onDestroy() {
        isRunning = false
        releaseLocks()
        unregisterSystemMonitors()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startNotificationObserver() {
        observerJob?.cancel()
        observerJob = serviceScope.launch {
            combine(
                app.engineManager.torrents,
                app.engineManager.overview,
                app.settingsRepository.settingsFlow
            ) { torrents, overview, settings ->
                Triple(torrents, overview, settings.persistentForegroundService)
            }.collect { (torrents, overview, persistentEnabled) ->
                val activelyTransferring = torrents.any {
                    it.state == TorrentUiState.DOWNLOADING ||
                        it.state == TorrentUiState.METADATA ||
                        it.state == TorrentUiState.CHECKING
                }

                // Hold WakeLock/WiFiLock only while online & transferring (saves battery while Waiting for network)
                if (activelyTransferring && persistentEnabled && overview.isNetworkConnected) {
                    acquireLocks()
                } else {
                    releaseLocks()
                }

                postGroupedNotifications(
                    allTorrents = torrents,
                    totalDownBps = overview.totalDownloadBps,
                    totalUpBps = overview.totalUploadBps,
                    force = false
                )
            }
        }
    }

    private fun postGroupedNotifications(
        allTorrents: List<TorrentItem>,
        totalDownBps: Long,
        totalUpBps: Long,
        force: Boolean
    ) {
        if (isShuttingDown) return
        val now = System.currentTimeMillis()
        if (!force && (now - lastNotificationUpdateMs) < 950L) return
        lastNotificationUpdateMs = now

        val nm = getSystemService(NotificationManager::class.java) ?: return

        val trackedTorrents = allTorrents.filter {
            it.state == TorrentUiState.DOWNLOADING ||
                it.state == TorrentUiState.WAITING_NETWORK ||
                it.state == TorrentUiState.METADATA ||
                it.state == TorrentUiState.CHECKING ||
                it.state == TorrentUiState.SEEDING
        }

        val summary = TorrentNotificationHelper.buildSummaryNotification(
            context = this,
            activeTorrents = trackedTorrents,
            totalDownBps = totalDownBps,
            totalUpBps = totalUpBps
        )
        nm.notify(TorrentNotificationHelper.SUMMARY_NOTIFICATION_ID, summary)

        val newChildIds = mutableSetOf<Int>()
        if (trackedTorrents.size >= 2) {
            for (item in trackedTorrents) {
                val id = TorrentNotificationHelper.childNotificationId(item.infoHash)
                newChildIds.add(id)
                val child = TorrentNotificationHelper.buildChildNotification(this, item)
                nm.notify(id, child)
            }
        }

        val staleIds = lastPostedChildIds - newChildIds
        staleIds.forEach { nm.cancel(it) }
        lastPostedChildIds = newChildIds
    }

    private fun promoteToForeground(
        activeTorrents: List<TorrentItem>,
        totalDownBps: Long,
        totalUpBps: Long
    ) {
        try {
            val notification = TorrentNotificationHelper.buildSummaryNotification(
                this, activeTorrents, totalDownBps, totalUpBps
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    TorrentNotificationHelper.SUMMARY_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                )
            } else {
                startForeground(TorrentNotificationHelper.SUMMARY_NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            CrashLogger.logError("Service", "startForeground failed", e)
        }
    }

    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(PowerManager::class.java)
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SwiftTorrent::DownloadWakeLock")
                wakeLock?.setReferenceCounted(false)
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(6 * 60 * 60 * 1000L)
            }

            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(WifiManager::class.java)
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm?.createWifiLock(mode, "SwiftTorrent::WifiLock")
                wifiLock?.setReferenceCounted(false)
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {
        }
    }

    private fun registerSystemMonitors() {
        try {
            registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (_: Exception) {
        }
        try {
            val cm = getSystemService(ConnectivityManager::class.java)
            cm?.registerDefaultNetworkCallback(networkCallback)
            syncNetworkTypeNow()
        } catch (_: Exception) {
        }
    }

    private fun unregisterSystemMonitors() {
        try {
            unregisterReceiver(batteryReceiver)
        } catch (_: Exception) {
        }
        try {
            val cm = getSystemService(ConnectivityManager::class.java)
            cm?.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) {
        }
    }

    private fun scheduleNetworkSync(delayMs: Long) {
        networkCheckJob?.cancel()
        networkCheckJob = serviceScope.launch {
            delay(delayMs)
            syncNetworkTypeNow()
        }
    }

    private fun syncNetworkTypeNow() {
        try {
            val cm = getSystemService(ConnectivityManager::class.java) ?: return
            val activeNet = cm.activeNetwork
            val caps = if (activeNet != null) cm.getNetworkCapabilities(activeNet) else null
            val hasInternet = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val isVpn = caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
            val isWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            val isCellular = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true && !isWifi

            app.engineManager.updateNetworkState(isConnected = hasInternet, onMobileData = isCellular)

            val signature = "${activeNet?.toString()}:$hasInternet:$isVpn:$isWifi:$isCellular"
            if (hasInternet && lastNetworkSignature.isNotEmpty() && lastNetworkSignature != signature) {
                app.engineManager.onNetworkRouteChanged(isVpn)
            }
            lastNetworkSignature = signature
        } catch (_: Exception) {
        }
    }
}
