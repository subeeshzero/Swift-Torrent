package com.swifttorrent.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.swifttorrent.app.data.AppSettings
import com.swifttorrent.app.engine.CrashLogger
import com.swifttorrent.app.engine.StorageHelper
import com.swifttorrent.app.service.TorrentForegroundService
import com.swifttorrent.app.service.TorrentNotificationHelper
import com.swifttorrent.app.ui.components.AddMagnetDialog
import com.swifttorrent.app.ui.screens.DashboardScreen
import com.swifttorrent.app.ui.screens.SettingsScreen
import com.swifttorrent.app.ui.screens.TorrentDetailScreen
import com.swifttorrent.app.ui.screens.TrackersScreen
import com.swifttorrent.app.ui.theme.SwiftColors
import com.swifttorrent.app.ui.theme.SwiftTorrentTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val app: SwiftTorrentApp
        get() = application as SwiftTorrentApp

    private val activeTabState = mutableIntStateOf(0)
    private val selectedTorrentHashState = mutableStateOf<String?>(null)
    private val hasNotificationPermState = mutableStateOf(true)
    private val isBatteryUnrestrictedState = mutableStateOf(true)
    private val hasAllFilesState = mutableStateOf(false)

    // Sequential launch permission tracker: 0=NotStarted, 1=WaitingNotif, 2=WaitingBattery, 3=WaitingStorage, 4=Done
    private var launchPermissionStep = 0
    private var suppressPermissionRedirectsForCurrentLaunch = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermState.value = granted
        CrashLogger.log("Permissions", "Notification permission result: $granted")
        TorrentForegroundService.startSafely(this)
        if (!suppressPermissionRedirectsForCurrentLaunch && launchPermissionStep == 1) {
            advanceLaunchPermissionFlow(fromStep = 1)
        }
    }

    private val legacyStoragePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        CrashLogger.log("Permissions", "Legacy storage permission result: $granted")
        refreshPermissionStates()
        if (launchPermissionStep == 3) {
            launchPermissionStep = 4
        }
    }

    private val torrentFilePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            importTorrentFromUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        TorrentForegroundService.resetShutdownState()
        refreshPermissionStates()

        val launchedWithTorrent = isTorrentLaunchIntent(intent)
        suppressPermissionRedirectsForCurrentLaunch = launchedWithTorrent
        CrashLogger.log("MainActivity", "onCreate launchedWithTorrent=$launchedWithTorrent")

        // Start native engine immediately so cold-start Magnet links never drop
        app.engineManager.startEngine()
        if (hasNotificationPermState.value || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            TorrentForegroundService.startSafely(this)
        }

        if (launchedWithTorrent) {
            handleIncomingIntent(intent)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermState.value) {
                try {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } catch (e: Exception) {
                    CrashLogger.logError("Permissions", "Failed to launch notification prompt", e)
                }
            }
        } else {
            advanceLaunchPermissionFlow(fromStep = 0)
            handleIncomingIntent(intent)
        }

        setContent {
            SwiftTorrentTheme {
                val scope = rememberCoroutineScope()
                val snackbarHostState = remember { SnackbarHostState() }

                val torrents by app.engineManager.torrents.collectAsStateWithLifecycle()
                val isInitializing by app.engineManager.isInitializing.collectAsStateWithLifecycle()
                val overview by app.engineManager.overview.collectAsStateWithLifecycle()
                val detailData by app.engineManager.detailData.collectAsStateWithLifecycle()
                val settings by app.settingsRepository.settingsFlow.collectAsStateWithLifecycle(initialValue = AppSettings())

                var activeTab by activeTabState
                var showAddDialog by remember { mutableStateOf(false) }
                val selectedHash by selectedTorrentHashState

                LaunchedEffect(Unit) {
                    app.engineManager.events.collect { message ->
                        snackbarHostState.showSnackbar(message)
                    }
                }

                LaunchedEffect(selectedHash) {
                    app.engineManager.setSelectedDetailHash(selectedHash)
                }

                val selectedTorrent = remember(torrents, selectedHash) {
                    if (selectedHash == null) null else torrents.firstOrNull { it.infoHash == selectedHash }
                }

                Scaffold(
                    containerColor = SwiftColors.BgDeep,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (selectedTorrent == null) {
                            NavigationBar(
                                containerColor = SwiftColors.SurfaceDark,
                                contentColor = SwiftColors.MintPrimary
                            ) {
                                val navItems = listOf(
                                    Triple(0, "Torrents", Icons.Rounded.Download),
                                    Triple(1, "Trackers", Icons.Rounded.Hub),
                                    Triple(2, "Settings", Icons.Rounded.Settings)
                                )
                                navItems.forEach { (idx, label, icon) ->
                                    NavigationBarItem(
                                        selected = activeTab == idx,
                                        onClick = { activeTab = idx },
                                        icon = { Icon(icon, contentDescription = label) },
                                        label = { Text(label, fontSize = 11.sp) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = SwiftColors.MintPrimary,
                                            selectedTextColor = SwiftColors.MintPrimary,
                                            unselectedIconColor = SwiftColors.TextMuted,
                                            unselectedTextColor = SwiftColors.TextMuted,
                                            indicatorColor = SwiftColors.MintGlow
                                        )
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (selectedTorrent != null) {
                            TorrentDetailScreen(
                                torrent = selectedTorrent,
                                detail = detailData,
                                settings = settings,
                                onBack = { selectedTorrentHashState.value = null },
                                onTogglePause = { app.engineManager.togglePauseResume(selectedTorrent.infoHash) },
                                onForceReannounce = { app.engineManager.forceReannounce(selectedTorrent.infoHash) }
                            )
                        } else {
                            when (activeTab) {
                                0 -> DashboardScreen(
                                    torrents = torrents,
                                    isLoading = isInitializing,
                                    settings = settings,
                                    onOpenAddDialog = { showAddDialog = true },
                                    onSelectTorrent = { hash -> selectedTorrentHashState.value = hash },
                                    onTogglePause = { hash -> app.engineManager.togglePauseResume(hash) },
                                    onRemoveTorrent = { hash, deleteFiles ->
                                        app.engineManager.removeTorrent(hash, deleteFiles)
                                    }
                                )

                                1 -> {
                                    val cachedTrackers = remember(settings.lastTrackerUpdateMs, settings.customTrackers) {
                                        app.engineManager.trackerUpdater.getCachedTrackers(settings.customTrackers)
                                    }
                                    TrackersScreen(
                                        settings = settings,
                                        cachedTrackers = cachedTrackers,
                                        onToggleAutoUpdate = { enabled ->
                                            scope.launch {
                                                app.settingsRepository.update { it.copy(autoUpdateTrackers = enabled) }
                                            }
                                        },
                                        onRefreshNow = { app.engineManager.refreshTrackersNow() },
                                        onSaveCustomTrackers = { raw ->
                                            scope.launch {
                                                app.settingsRepository.update { it.copy(customTrackers = raw) }
                                            }
                                        }
                                    )
                                }

                                2 -> SettingsScreen(
                                    settings = settings,
                                    overview = overview,
                                    downloadPath = StorageHelper.getDownloadDirectory(this@MainActivity).absolutePath,
                                    hasAllFilesAccess = hasAllFilesState.value,
                                    isBatteryUnrestricted = isBatteryUnrestrictedState.value,
                                    hasNotificationPermission = hasNotificationPermState.value,
                                    onUpdateSettings = { transform ->
                                        scope.launch { app.settingsRepository.update(transform) }
                                    },
                                    onRequestBatteryOptimization = { manageBatteryPermissionFromSettings() },
                                    onRequestNotificationPermission = { manageNotificationsFromSettings() },
                                    onRequestAllFilesAccess = { manageStoragePermissionFromSettings() },
                                    onOpenAppSystemSettings = { openAppSystemSettings() },
                                    onReadLogs = { CrashLogger.readLogs(this@MainActivity) },
                                    onCopyLogs = { text -> copyTextToClipboard("SwiftTorrentLogs", text) },
                                    onClearLogs = { CrashLogger.clearLogs(this@MainActivity) }
                                )
                            }
                        }
                    }
                }

                if (showAddDialog) {
                    val clipboardText = readClipboardText()
                    AddMagnetDialog(
                        initialClipboard = clipboardText,
                        onDismiss = { showAddDialog = false },
                        onAddMagnet = { magnet -> app.engineManager.addMagnetLink(magnet) },
                        onPickTorrentFile = {
                            torrentFilePickerLauncher.launch(arrayOf("application/x-bittorrent", "*/*"))
                        }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStates()
        if (hasNotificationPermState.value || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            TorrentForegroundService.startSafely(this)
        }
        // Automatically continue to Storage Access right after returning from Battery prompt
        if (!suppressPermissionRedirectsForCurrentLaunch && launchPermissionStep == 2) {
            advanceLaunchPermissionFlow(fromStep = 2)
        } else if (launchPermissionStep == 3) {
            launchPermissionStep = 4
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        CrashLogger.log("MainActivity", "onNewIntent received")
        handleIncomingIntent(intent)
    }

    private fun isTorrentLaunchIntent(intent: Intent?): Boolean {
        if (intent == null) return false
        val uri = intent.data ?: return false
        return uri.scheme.equals("magnet", ignoreCase = true) ||
            intent.type.equals("application/x-bittorrent", ignoreCase = true) ||
            uri.toString().endsWith(".torrent", ignoreCase = true)
    }

    /**
     * Automatically walks through all 3 required permissions right on app entry:
     * Step 1: Notifications -> Step 2: Battery Unrestricted -> Step 3: Storage Access
     */
    private fun advanceLaunchPermissionFlow(fromStep: Int) {
        refreshPermissionStates()

        if (fromStep < 1) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermState.value) {
                launchPermissionStep = 1
                try {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    return
                } catch (e: Exception) {
                    CrashLogger.logError("Permissions", "Notification launch prompt error", e)
                }
            }
        }

        TorrentForegroundService.startSafely(this)

        if (fromStep < 2) {
            if (!isBatteryUnrestrictedState.value) {
                launchPermissionStep = 2
                if (openBatteryOptimizationRequest()) {
                    return
                }
            }
        }

        if (fromStep < 3) {
            if (!hasAllFilesState.value) {
                launchPermissionStep = 3
                Toast.makeText(
                    this,
                    "Allow Storage Access to save files to Downloads/SwiftTorrent",
                    Toast.LENGTH_LONG
                ).show()
                openStorageAccessRequest()
                return
            }
        }

        launchPermissionStep = 4
    }

    // --- Settings Screen Permission Controls (Allow turning ON or OFF anytime) ---

    private fun manageNotificationsFromSettings() {
        refreshPermissionStates()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermState.value) {
            if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                try {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    return
                } catch (_: Exception) {
                }
            }
        }
        // Always open Android App Notification Settings so user can toggle ON or OFF freely
        openAppNotificationSettings()
    }

    private fun manageBatteryPermissionFromSettings() {
        refreshPermissionStates()
        if (!isBatteryUnrestrictedState.value) {
            if (openBatteryOptimizationRequest()) return
        }
        // If already Unrestricted, open App Info so user can toggle Battery usage ON/OFF anytime
        openAppSystemSettings()
    }

    private fun manageStoragePermissionFromSettings() {
        refreshPermissionStates()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            openStorageAccessRequest()
        } else if (!hasAllFilesState.value) {
            openStorageAccessRequest()
        } else {
            openAppSystemSettings()
        }
    }

    private fun openAppNotificationSettings() {
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
            startActivity(intent)
        } catch (_: Exception) {
            openAppSystemSettings()
        }
    }

    @SuppressLint("BatteryLife")
    private fun openBatteryOptimizationRequest(): Boolean {
        return try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
            true
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                true
            } catch (e: Exception) {
                CrashLogger.logError("Permissions", "Battery settings unavailable on OEM", e)
                false
            }
        }
    }

    private fun openStorageAccessRequest() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (_: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (e: Exception) {
                    CrashLogger.logError("Permissions", "All Files Access unavailable on OEM", e)
                }
            }
        } else {
            try {
                legacyStoragePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            } catch (e: Exception) {
                CrashLogger.logError("Permissions", "Legacy storage permission failed", e)
            }
        }
    }

    private fun openAppSystemSettings() {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (e: Exception) {
            CrashLogger.logError("Permissions", "Could not open App Info", e)
        }
    }

    private fun refreshPermissionStates() {
        hasNotificationPermState.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val pm = getSystemService(PowerManager::class.java)
        isBatteryUnrestrictedState.value = pm?.isIgnoringBatteryOptimizations(packageName) ?: true
        hasAllFilesState.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            StorageHelper.hasAllFilesAccess()
        } else {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        try {
            val hashFromNotif = intent.getStringExtra(TorrentNotificationHelper.EXTRA_INFO_HASH)
            if (!hashFromNotif.isNullOrBlank()) {
                selectedTorrentHashState.value = hashFromNotif
                return
            }

            val dataUri = intent.data ?: return
            activeTabState.intValue = 0
            selectedTorrentHashState.value = null

            if (dataUri.scheme.equals("magnet", ignoreCase = true)) {
                CrashLogger.log("Intent", "Incoming magnet URI received")
                app.engineManager.addMagnetLink(dataUri.toString())
            } else {
                CrashLogger.log("Intent", "Incoming torrent file URI: ${dataUri.scheme}")
                importTorrentFromUri(dataUri)
            }
        } catch (e: Exception) {
            CrashLogger.logError("Intent", "Error handling incoming intent", e)
        }
    }

    private fun importTorrentFromUri(uri: Uri) {
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return
            app.engineManager.addTorrentBytes(bytes)
        } catch (e: Exception) {
            CrashLogger.logError("Intent", "Failed reading .torrent URI", e)
        }
    }

    private fun readClipboardText(): String {
        return try {
            val cm = getSystemService(ClipboardManager::class.java)
            cm?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun copyTextToClipboard(label: String, text: String) {
        try {
            val cm = getSystemService(ClipboardManager::class.java) ?: return
            cm.setPrimaryClip(ClipData.newPlainText(label, text))
            Toast.makeText(this, "Logs copied to clipboard", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
        }
    }
}
