package com.swifttorrent.app.engine

import android.content.Context
import android.media.MediaScannerConnection
import com.swifttorrent.app.data.AppSettings
import com.swifttorrent.app.data.FileUiItem
import com.swifttorrent.app.data.PeerUiItem
import com.swifttorrent.app.data.SessionOverview
import com.swifttorrent.app.data.SettingsRepository
import com.swifttorrent.app.data.SpeedPoint
import com.swifttorrent.app.data.TorrentDetailData
import com.swifttorrent.app.data.TorrentItem
import com.swifttorrent.app.data.TorrentUiState
import com.swifttorrent.app.data.TrackerUiItem
import com.swifttorrent.app.service.TorrentNotificationHelper
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import org.libtorrent4j.AddTorrentParams
import org.libtorrent4j.AlertListener
import org.libtorrent4j.AnnounceEntry
import org.libtorrent4j.SessionHandle
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import org.libtorrent4j.alerts.AddTorrentAlert
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.MetadataReceivedAlert
import org.libtorrent4j.alerts.SaveResumeDataAlert
import org.libtorrent4j.alerts.TorrentErrorAlert
import org.libtorrent4j.alerts.TorrentFinishedAlert
import org.libtorrent4j.swig.settings_pack
import org.libtorrent4j.swig.torrent_flags_t
import java.io.File
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class TorrentEngineManager(
    private val context: Context,
    private val settingsRepository: SettingsRepository
) {
    private val coroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        CrashLogger.logError("EngineCoroutine", "Caught async engine error safely", throwable)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + coroutineExceptionHandler)
    private val sessionManager = SessionManager()
    private val etaCalculator = EtaCalculator(alpha = 0.25)
    val trackerUpdater = TrackerUpdater(context)

    private val isStarted = AtomicBoolean(false)
    private val hasCompletedRestore = AtomicBoolean(false)
    private val registryWriteLock = Any()

    @Volatile
    private var shutdownResumeLatch: CountDownLatch? = null

    private var pollJob: Job? = null
    private var settingsJob: Job? = null

    @Volatile
    private var currentSettings = AppSettings()

    @Volatile
    private var isNetworkConnected = true

    @Volatile
    private var isOnMobileData = false

    @Volatile
    private var batteryPercent = 100

    @Volatile
    private var isCharging = false

    @Volatile
    private var selectedDetailHash: String? = null

    private val autoStoppedHashes = ConcurrentHashMap.newKeySet<String>()
    private val notifiedCompletedHashes = ConcurrentHashMap.newKeySet<String>()
    private val batteryPausedHashes = ConcurrentHashMap.newKeySet<String>()
    private val restoredPausedHashes = ConcurrentHashMap.newKeySet<String>()
    private val speedHistoryMap = ConcurrentHashMap<String, CopyOnWriteArrayList<SpeedPoint>>()
    private val magnetRegistry = ConcurrentHashMap<String, String>()
    private val magnetNameMap = ConcurrentHashMap<String, String>()

    private val _isInitializing = MutableStateFlow(true)
    val isInitializing: StateFlow<Boolean> = _isInitializing.asStateFlow()

    private val _torrents = MutableStateFlow<List<TorrentItem>>(emptyList())
    val torrents: StateFlow<List<TorrentItem>> = _torrents.asStateFlow()

    private val _overview = MutableStateFlow(SessionOverview())
    val overview: StateFlow<SessionOverview> = _overview.asStateFlow()

    private val _detailData = MutableStateFlow<TorrentDetailData?>(null)
    val detailData: StateFlow<TorrentDetailData?> = _detailData.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private val alertListener = object : AlertListener {
        override fun types(): IntArray = intArrayOf(
            AlertType.ADD_TORRENT.swig(),
            AlertType.METADATA_RECEIVED.swig(),
            AlertType.TORRENT_FINISHED.swig(),
            AlertType.SAVE_RESUME_DATA.swig(),
            AlertType.SAVE_RESUME_DATA_FAILED.swig(),
            AlertType.TORRENT_ERROR.swig()
        )

        override fun alert(alert: Alert<*>) {
            when (alert.type()) {
                AlertType.ADD_TORRENT -> {
                    val a = alert as? AddTorrentAlert ?: return
                    val hash = try {
                        val h = a.handle()
                        if (h.isValid) h.infoHash().toHex().lowercase() else null
                    } catch (_: Exception) {
                        null
                    } ?: return

                    // IMPORTANT: Never capture alert's C++ handle across threads; resolve a fresh handle by hash!
                    scope.launch {
                        try {
                            val freshHandle = findHandleWithRetry(hash) ?: return@launch
                            captureMagnetUriIfMissing(freshHandle, hash)
                            injectPublicTrackers(freshHandle)
                            if (hash in restoredPausedHashes) {
                                pauseHandleImmediate(freshHandle)
                            } else {
                                safeForceReannounce(freshHandle)
                            }
                            saveRegistryMetadata()
                            refreshSnapshotOnce()
                        } catch (e: Exception) {
                            CrashLogger.logError("Alert/Add", "Error handling ADD_TORRENT for $hash", e)
                        }
                    }
                }

                AlertType.METADATA_RECEIVED -> {
                    val a = alert as? MetadataReceivedAlert ?: return
                    val hash = try {
                        val h = a.handle()
                        if (h.isValid) h.infoHash().toHex().lowercase() else null
                    } catch (_: Exception) {
                        null
                    } ?: return

                    scope.launch {
                        try {
                            val freshHandle = findHandleWithRetry(hash) ?: return@launch
                            captureMagnetUriIfMissing(freshHandle, hash)
                            requestResumeSave(freshHandle)
                            saveRegistryMetadata()
                            refreshSnapshotOnce()
                        } catch (e: Exception) {
                            CrashLogger.logError("Alert/Meta", "Error handling METADATA_RECEIVED for $hash", e)
                        }
                    }
                }

                AlertType.TORRENT_FINISHED -> {
                    val a = alert as? TorrentFinishedAlert ?: return
                    val hash = try {
                        val h = a.handle()
                        if (h.isValid) h.infoHash().toHex().lowercase() else null
                    } catch (_: Exception) {
                        null
                    } ?: return

                    scope.launch {
                        try {
                            val freshHandle = findHandleWithRetry(hash) ?: return@launch
                            val rawTiName = try { freshHandle.torrentFile()?.name() } catch (_: Exception) { null }
                            val rawStatusName = try { freshHandle.status().swig().getName() } catch (_: Exception) { null }
                            val name = when {
                                !rawTiName.isNullOrBlank() -> rawTiName
                                !rawStatusName.isNullOrBlank() -> rawStatusName
                                else -> magnetNameMap[hash] ?: "Download"
                            }
                            val alreadyNotified = !notifiedCompletedHashes.add(hash)
                            val shouldAutoStop = currentSettings.autoStopSeedingAt100 ||
                                (currentSettings.ratioLimit == 0.0f) ||
                                (currentSettings.stopSeedingOnMobileData && isOnMobileData)

                            if (shouldAutoStop) {
                                pauseHandleImmediate(freshHandle)
                                autoStoppedHashes.add(hash)
                            }

                            if (!alreadyNotified) {
                                if (shouldAutoStop) {
                                    _events.tryEmit("Completed & Saved to Downloads: $name")
                                } else {
                                    _events.tryEmit("Completed: $name")
                                }
                                CrashLogger.log("Engine", "Torrent finished: $name")
                                scanCompletedTorrentFiles(freshHandle)
                                TorrentNotificationHelper.postCompletedNotification(context, name, hash)
                                requestResumeSave(freshHandle)
                                saveRegistryMetadata()
                            } else {
                                CrashLogger.log("Engine", "Restored already-completed torrent silently: $name")
                            }
                            refreshSnapshotOnce()
                        } catch (e: Exception) {
                            CrashLogger.logError("Alert/Finish", "Error handling TORRENT_FINISHED for $hash", e)
                        }
                    }
                }

                AlertType.SAVE_RESUME_DATA -> {
                    val a = alert as? SaveResumeDataAlert ?: return
                    val handle = a.handle()
                    try {
                        if (handle.isValid) {
                            val hash = handle.infoHash().toHex().lowercase()
                            val metaDir = StorageHelper.getMetadataDirectory(context)
                            val bytes = AddTorrentParams.writeResumeData(a.params()).bencode()
                            writeFileAtomically(File(metaDir, "$hash.resume"), bytes)

                            // Extract & cache .torrent from SAVE_INFO_DICT so Magnet downloads restore with full progress
                            val torrentFile = File(metaDir, "$hash.torrent")
                            if (!torrentFile.exists() || torrentFile.length() == 0L) {
                                extractTorrentBytesFromResume(bytes)?.let { torrentBytes ->
                                    try {
                                        TorrentInfo(torrentBytes) // verify valid torrent metadata
                                        writeFileAtomically(torrentFile, torrentBytes)
                                    } catch (_: Exception) {
                                    }
                                }
                            }
                        }
                    } catch (e: Exception) {
                        CrashLogger.logError("Resume", "Failed writing .resume file", e)
                    } finally {
                        shutdownResumeLatch?.countDown()
                    }
                }

                AlertType.SAVE_RESUME_DATA_FAILED -> {
                    shutdownResumeLatch?.countDown()
                }

                AlertType.TORRENT_ERROR -> {
                    val a = alert as? TorrentErrorAlert ?: return
                    val msg = a.message()
                    if (!msg.isNullOrBlank()) {
                        CrashLogger.logError("Torrent", msg)
                        _events.tryEmit("Torrent error: $msg")
                    }
                }

                else -> Unit
            }
        }
    }

    fun startEngine() {
        if (!isStarted.compareAndSet(false, true)) return

        scope.launch {
            try {
                currentSettings = settingsRepository.settingsFlow.first()
                val pack = buildSettingsPack(currentSettings)
                sessionManager.addListener(alertListener)
                if (!sessionManager.isRunning) {
                    sessionManager.start(SessionParams(pack))
                }
                CrashLogger.log("Engine", "libtorrent session started (turbo=${currentSettings.turboSpeedMode})")

                // Step 1: Restore saved torrents IMMEDIATELY while Dashboard shows clean loading bar
                val expectedRestored = restoreSavedTorrents()
                hasCompletedRestore.set(true)
                if (expectedRestored > 0) {
                    var waitedMs = 0L
                    while (waitedMs < 2500L && getAllHandles().size < expectedRestored) {
                        delay(50L)
                        waitedMs += 50L
                    }
                    delay(80L)
                }
                refreshSnapshotOnce()
                _isInitializing.value = false

                // Step 2: Refresh public trackers asynchronously in the background
                scope.launch {
                    maybeRefreshTrackers(force = false)
                }

                settingsJob?.cancel()
                settingsJob = scope.launch {
                    settingsRepository.settingsFlow.collect { updated ->
                        val old = currentSettings
                        currentSettings = updated
                        if (sessionManager.isRunning) {
                            applySettingsToSession(updated)
                            enforceSeedingAndBatteryPolicies()
                        }
                        if (!old.autoUpdateTrackers && updated.autoUpdateTrackers) {
                            maybeRefreshTrackers(force = false)
                        }
                    }
                }

                startPollingLoop()
            } catch (e: Exception) {
                isStarted.set(false)
                _isInitializing.value = false
                CrashLogger.logError("Engine", "Failed to start libtorrent session", e)
            }
        }
    }

    fun stopEngineCompletely() {
        if (!isStarted.compareAndSet(true, false)) return
        pollJob?.cancel()
        settingsJob?.cancel()
        etaCalculator.clearAll()

        try {
            if (sessionManager.isRunning) {
                val handles = getAllHandles().filter { it.isValid }
                if (handles.isNotEmpty()) {
                    // Pause first so .resume records paused state, then wait cleanly for all SAVE_RESUME_DATA alerts
                    val latch = CountDownLatch(handles.size)
                    shutdownResumeLatch = latch
                    for (h in handles) {
                        try {
                            val hash = h.infoHash().toHex().lowercase()
                            captureMagnetUriIfMissing(h, hash)
                            pauseHandleImmediate(h)
                            requestResumeSave(h)
                        } catch (_: Exception) {
                            latch.countDown()
                        }
                    }
                    try {
                        latch.await(1200L, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                    } finally {
                        shutdownResumeLatch = null
                    }
                    saveRegistryMetadata(forcePausedAll = true)
                }
                sessionManager.removeListener(alertListener)
                sessionManager.stop()
                CrashLogger.log("Engine", "libtorrent session stopped cleanly (saved ${handles.size} torrents)")
            }
        } catch (e: Exception) {
            CrashLogger.logError("Engine", "Error during clean shutdown", e)
        }

        _isInitializing.value = false
        _torrents.value = emptyList()
        _detailData.value = null
        _overview.value = SessionOverview(isEngineRunning = false, statusBanner = "Engine Stopped")
    }

    fun updateNetworkState(isConnected: Boolean, onMobileData: Boolean) {
        val wasConnected = isNetworkConnected
        isNetworkConnected = isConnected
        isOnMobileData = onMobileData

        scope.launch {
            if (wasConnected && !isConnected) {
                CrashLogger.log("Network", "Internet lost — switching active downloads to Waiting for network")
                refreshSnapshotOnce()
            } else if (!wasConnected && isConnected) {
                CrashLogger.log("Network", "Internet restored — reopening sockets & auto-resuming downloads")
                reopenSocketsAndReannounce()
                refreshSnapshotOnce()
            }
            enforceSeedingAndBatteryPolicies()
        }
    }

    fun onNetworkRouteChanged(isVpnActive: Boolean) {
        scope.launch {
            if (!sessionManager.isRunning || !isNetworkConnected) return@launch
            CrashLogger.log("Network", "Route changed (vpn=$isVpnActive, cellular=$isOnMobileData) — rebinding sockets")
            reopenSocketsAndReannounce()
        }
    }

    private suspend fun reopenSocketsAndReannounce() {
        if (!sessionManager.isRunning) return
        try {
            sessionManager.reopenNetworkSockets()
            delay(350L)
            getAllHandles().forEach { h ->
                if (h.isValid) {
                    val st = h.status()
                    if (!isStatusPaused(st)) {
                        safeForceReannounce(h)
                    }
                }
            }
        } catch (e: Exception) {
            CrashLogger.logError("Network", "Socket reopen failed", e)
        }
    }

    fun updateBatteryState(percent: Int, charging: Boolean) {
        batteryPercent = percent
        isCharging = charging
        scope.launch { enforceSeedingAndBatteryPolicies() }
    }

    fun setSelectedDetailHash(infoHash: String?) {
        selectedDetailHash = infoHash
        if (infoHash == null) {
            _detailData.value = null
        } else {
            scope.launch { refreshSelectedDetail(infoHash) }
        }
    }

    fun addMagnetLink(rawMagnet: String) {
        val uri = rawMagnet.trim()
        if (!uri.startsWith("magnet:?", ignoreCase = true)) {
            _events.tryEmit("Invalid magnet link")
            CrashLogger.log("Magnet", "Rejected invalid magnet URI")
            return
        }
        scope.launch {
            if (!isStarted.get()) startEngine()
            waitUntilRunning()

            try {
                val saveDir = StorageHelper.getDownloadDirectory(context)
                val params = AddTorrentParams.parseMagnetUri(uri)
                params.swig().setSave_path(saveDir.absolutePath)

                val parsedHash = extractInfoHashFromMagnet(uri)?.lowercase()
                val displayName = extractDisplayNameFromMagnet(uri)
                CrashLogger.log("Magnet", "Processing magnet hash=${parsedHash ?: "unknown"} name=${displayName ?: "unnamed"}")

                if (parsedHash != null && !displayName.isNullOrBlank()) {
                    magnetNameMap[parsedHash] = displayName
                }

                // If already in list (e.g., restored as Paused), simply resume it cleanly
                if (parsedHash != null) {
                    val existing = findHandle(parsedHash)
                    if (existing != null && existing.isValid) {
                        val actualHash = existing.infoHash().toHex().lowercase()
                        autoStoppedHashes.remove(actualHash)
                        restoredPausedHashes.remove(actualHash)
                        batteryPausedHashes.remove(actualHash)
                        magnetRegistry[actualHash] = uri
                        resumeHandleImmediate(existing)
                        injectPublicTrackers(existing)
                        safeForceReannounce(existing)
                        saveRegistryMetadata()
                        refreshSnapshotOnce()
                        _events.tryEmit("Resumed: ${displayName ?: "Torrent"}")
                        return@launch
                    }
                }

                if (parsedHash != null) {
                    magnetRegistry[parsedHash] = uri
                    autoStoppedHashes.remove(parsedHash)
                    restoredPausedHashes.remove(parsedHash)
                }

                sessionManager.swig().async_add_torrent(params.swig())
                _events.tryEmit("Added: ${displayName ?: "Connecting to peers..."}")

                if (parsedHash != null) {
                    var attached: TorrentHandle? = null
                    for (attempt in 0 until 20) {
                        delay(200L)
                        attached = findHandle(parsedHash)
                        if (attached != null && attached.isValid) break
                    }
                    attached?.let { h ->
                        val actualHash = h.infoHash().toHex().lowercase()
                        magnetRegistry[actualHash] = uri
                        if (!displayName.isNullOrBlank()) {
                            magnetNameMap[actualHash] = displayName
                        }
                        restoredPausedHashes.remove(actualHash)
                        resumeHandleImmediate(h)
                        injectPublicTrackers(h)
                        safeForceReannounce(h)
                        saveRegistryMetadata()
                        refreshSnapshotOnce()
                    }
                }
            } catch (e: Exception) {
                CrashLogger.logError("Magnet", "Failed to add magnet", e)
                _events.tryEmit("Failed to add magnet: ${e.message ?: "Unknown error"}")
            }
        }
    }

    fun addTorrentBytes(torrentBytes: ByteArray) {
        scope.launch {
            if (!isStarted.get()) startEngine()
            waitUntilRunning()

            try {
                val ti = TorrentInfo(torrentBytes)
                val saveDir = StorageHelper.getDownloadDirectory(context)
                val availBytes = StorageHelper.getAvailableBytes(saveDir)
                if (ti.totalSize() > availBytes) {
                    val msg = "Not enough storage! Needs ${FormatUtils.formatBytes(ti.totalSize())}, " +
                        "available ${FormatUtils.formatBytes(availBytes)}"
                    CrashLogger.log("Storage", msg)
                    _events.tryEmit(msg)
                    return@launch
                }

                val hash = ti.infoHash().toHex().lowercase()
                val metaDir = StorageHelper.getMetadataDirectory(context)
                writeFileAtomically(File(metaDir, "$hash.torrent"), torrentBytes)
                val resumeFile = File(metaDir, "$hash.resume").takeIf { it.exists() }
                autoStoppedHashes.remove(hash)
                restoredPausedHashes.remove(hash)

                sessionManager.download(
                    ti,
                    saveDir,
                    resumeFile,
                    null,
                    null,
                    torrent_flags_t()
                )
                CrashLogger.log("TorrentFile", "Added .torrent: ${ti.name()}")
                _events.tryEmit("Added: ${ti.name()}")
            } catch (e: Exception) {
                CrashLogger.logError("TorrentFile", "Invalid .torrent file", e)
                _events.tryEmit("Invalid .torrent file: ${e.message ?: "Parse error"}")
            }
        }
    }

    fun pauseTorrent(infoHash: String) {
        scope.launch {
            val hash = infoHash.lowercase()
            val handle = findHandle(hash) ?: return@launch
            pauseHandleImmediate(handle)
            etaCalculator.reset(hash)
            requestResumeSave(handle)
            saveRegistryMetadata()
            refreshSnapshotOnce()
        }
    }

    fun resumeTorrent(infoHash: String) {
        scope.launch {
            val hash = infoHash.lowercase()
            val handle = findHandle(hash) ?: return@launch
            autoStoppedHashes.remove(hash)
            notifiedCompletedHashes.remove(hash)
            batteryPausedHashes.remove(hash)
            restoredPausedHashes.remove(hash)
            recoverFromErrorIfNeeded(handle, hash)
            resumeHandleImmediate(handle)
            injectPublicTrackers(handle)
            safeForceReannounce(handle)
            saveRegistryMetadata()
            refreshSnapshotOnce()
        }
    }

    fun togglePauseResume(infoHash: String) {
        scope.launch {
            val hash = infoHash.lowercase()
            val handle = findHandle(hash) ?: return@launch
            val status = handle.status()
            val paused = isStatusPaused(status)
            val hasError = status.errorCode().isError
            if (paused || hasError) {
                autoStoppedHashes.remove(hash)
                batteryPausedHashes.remove(hash)
                restoredPausedHashes.remove(hash)
                recoverFromErrorIfNeeded(handle, hash)
                resumeHandleImmediate(handle)
                injectPublicTrackers(handle)
                safeForceReannounce(handle)
            } else {
                pauseHandleImmediate(handle)
                etaCalculator.reset(hash)
                requestResumeSave(handle)
            }
            saveRegistryMetadata()
            refreshSnapshotOnce()
        }
    }

    fun pauseAll() {
        scope.launch {
            getAllHandles().forEach { h ->
                if (h.isValid) {
                    val hash = h.infoHash().toHex().lowercase()
                    pauseHandleImmediate(h)
                    etaCalculator.reset(hash)
                    requestResumeSave(h)
                }
            }
            saveRegistryMetadata()
            refreshSnapshotOnce()
        }
    }

    fun resumeAll() {
        scope.launch {
            getAllHandles().forEach { h ->
                if (h.isValid) {
                    val status = h.status()
                    if (!status.isFinished || !currentSettings.autoStopSeedingAt100) {
                        val hash = h.infoHash().toHex().lowercase()
                        autoStoppedHashes.remove(hash)
                        batteryPausedHashes.remove(hash)
                        restoredPausedHashes.remove(hash)
                        resumeHandleImmediate(h)
                    }
                }
            }
            saveRegistryMetadata()
            refreshSnapshotOnce()
        }
    }

    fun removeTorrent(infoHash: String, deleteFiles: Boolean) {
        scope.launch {
            val hash = infoHash.lowercase()
            val handle = findHandle(hash)
            if (handle != null && handle.isValid) {
                if (deleteFiles) {
                    sessionManager.remove(handle, SessionHandle.DELETE_FILES)
                } else {
                    sessionManager.remove(handle)
                }
            }
            etaCalculator.reset(hash)
            speedHistoryMap.remove(hash)
            autoStoppedHashes.remove(hash)
            batteryPausedHashes.remove(hash)
            restoredPausedHashes.remove(hash)
            magnetRegistry.remove(hash)
            magnetNameMap.remove(hash)

            val metaDir = StorageHelper.getMetadataDirectory(context)
            File(metaDir, "$hash.torrent").delete()
            File(metaDir, "$hash.resume").delete()
            File(metaDir, "$hash.resume.tmp").delete()
            saveRegistryMetadata(allowEmpty = true)

            if (selectedDetailHash.equals(hash, ignoreCase = true)) {
                selectedDetailHash = null
                _detailData.value = null
            }
            refreshSnapshotOnce()
        }
    }

    fun forceReannounce(infoHash: String) {
        scope.launch {
            val handle = findHandle(infoHash) ?: return@launch
            injectPublicTrackers(handle)
            safeForceReannounce(handle)
            _events.tryEmit("Re-announcing to all trackers...")
        }
    }

    fun refreshTrackersNow() {
        scope.launch {
            maybeRefreshTrackers(force = true)
            val handles = getAllHandles()
            handles.forEach { if (it.isValid) injectPublicTrackers(it) }
            _events.tryEmit("Public trackers updated & injected")
        }
    }

    private suspend fun maybeRefreshTrackers(force: Boolean) {
        val now = System.currentTimeMillis()
        val elapsed = now - currentSettings.lastTrackerUpdateMs
        val twentyFourHours = 24L * 60L * 60L * 1000L
        if (force || (currentSettings.autoUpdateTrackers && elapsed >= twentyFourHours)) {
            val result = trackerUpdater.fetchFreshTrackers()
            if (result.isSuccess) {
                settingsRepository.update { it.copy(lastTrackerUpdateMs = now) }
            }
        }
    }

    private fun injectPublicTrackers(handle: TorrentHandle) {
        try {
            val trackers = trackerUpdater.getCachedTrackers(currentSettings.customTrackers)
            val existing = handle.trackers().map { it.url() }.toSet()
            for (url in trackers) {
                if (url !in existing) {
                    handle.addTracker(AnnounceEntry(url))
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun buildSettingsPack(s: AppSettings): SettingsPack {
        val pack = SettingsPack()
        pack.downloadRateLimit(if (s.downloadSpeedLimitKbps > 0) s.downloadSpeedLimitKbps * 1024 else 0)
        pack.uploadRateLimit(if (s.uploadSpeedLimitKbps > 0) s.uploadSpeedLimitKbps * 1024 else 0)
        pack.setBoolean(settings_pack.bool_types.enable_dht.swigValue(), s.enableDht)
        pack.setBoolean(settings_pack.bool_types.enable_lsd.swigValue(), s.enableLsd)

        // Universal Max Speed Tuning for 5G, 4G, Wi-Fi & VPN
        val turbo = s.turboSpeedMode
        pack.connectionsLimit(if (turbo) 450 else 200)
        pack.activeDownloads(5)
        pack.activeSeeds(if (s.autoStopSeedingAt100) 0 else 3)
        pack.activeLimit(10)

        // Never throttle TCP/uTP ACKs or piece requests
        pack.setBoolean(settings_pack.bool_types.rate_limit_ip_overhead.swigValue(), false)

        // Full TCP + uTP support across all networks & VPNs
        pack.setBoolean(settings_pack.bool_types.enable_incoming_tcp.swigValue(), true)
        pack.setBoolean(settings_pack.bool_types.enable_outgoing_tcp.swigValue(), true)
        pack.setBoolean(settings_pack.bool_types.enable_incoming_utp.swigValue(), true)
        pack.setBoolean(settings_pack.bool_types.enable_outgoing_utp.swigValue(), true)
        pack.setBoolean(settings_pack.bool_types.enable_upnp.swigValue(), true)
        pack.setBoolean(settings_pack.bool_types.enable_natpmp.swigValue(), true)

        if (turbo) {
            pack.setInteger(settings_pack.int_types.mixed_mode_algorithm.swigValue(), 1)
            pack.setInteger(settings_pack.int_types.utp_target_delay.swigValue(), 250)
            pack.setInteger(settings_pack.int_types.utp_gain_factor.swigValue(), 6000)
            pack.setInteger(settings_pack.int_types.recv_socket_buffer_size.swigValue(), 2 * 1024 * 1024)
            pack.setInteger(settings_pack.int_types.send_socket_buffer_size.swigValue(), 1024 * 1024)
            pack.setBoolean(settings_pack.bool_types.allow_multiple_connections_per_ip.swigValue(), true)
            pack.setBoolean(settings_pack.bool_types.smooth_connects.swigValue(), false)
            pack.setInteger(settings_pack.int_types.connection_speed.swigValue(), 100)
            pack.setInteger(settings_pack.int_types.peer_connect_timeout.swigValue(), 7)
            pack.setInteger(settings_pack.int_types.request_timeout.swigValue(), 20)
            pack.setInteger(settings_pack.int_types.peer_turnover.swigValue(), 10)
            pack.setInteger(settings_pack.int_types.peer_turnover_cutoff.swigValue(), 80)
            pack.setInteger(settings_pack.int_types.peer_turnover_interval.swigValue(), 90)
            pack.setInteger(settings_pack.int_types.max_out_request_queue.swigValue(), 2000)
            pack.setInteger(settings_pack.int_types.max_allowed_in_request_queue.swigValue(), 1500)
            pack.setInteger(settings_pack.int_types.request_queue_time.swigValue(), 3)
            pack.setInteger(settings_pack.int_types.send_buffer_watermark.swigValue(), 3 * 1024 * 1024)
            pack.setInteger(settings_pack.int_types.send_buffer_low_watermark.swigValue(), 512 * 1024)
            pack.setInteger(settings_pack.int_types.send_buffer_watermark_factor.swigValue(), 150)
            pack.setInteger(settings_pack.int_types.unchoke_slots_limit.swigValue(), 14)
            pack.setInteger(settings_pack.int_types.aio_threads.swigValue(), 4)
            pack.setInteger(settings_pack.int_types.max_queued_disk_bytes.swigValue(), 32 * 1024 * 1024)
            pack.setInteger(settings_pack.int_types.checking_mem_usage.swigValue(), 1024)
            pack.setBoolean(settings_pack.bool_types.strict_end_game_mode.swigValue(), true)
        } else {
            pack.setInteger(settings_pack.int_types.max_queued_disk_bytes.swigValue(), 16 * 1024 * 1024)
        }

        pack.setBoolean(settings_pack.bool_types.announce_to_all_trackers.swigValue(), true)
        pack.setBoolean(settings_pack.bool_types.announce_to_all_tiers.swigValue(), true)
        pack.setBoolean(settings_pack.bool_types.validate_https_trackers.swigValue(), false)

        pack.setString(
            settings_pack.string_types.dht_bootstrap_nodes.swigValue(),
            "router.bittorrent.com:6881,router.utorrent.com:6881,dht.transmissionbt.com:6881,dht.libtorrent.org:25401"
        )

        val encPolicy = if (s.forceProtocolEncryption) {
            settings_pack.enc_policy.pe_forced.swigValue()
        } else {
            settings_pack.enc_policy.pe_enabled.swigValue()
        }
        pack.setInteger(settings_pack.int_types.out_enc_policy.swigValue(), encPolicy)
        pack.setInteger(settings_pack.int_types.in_enc_policy.swigValue(), encPolicy)
        pack.setInteger(
            settings_pack.int_types.allowed_enc_level.swigValue(),
            settings_pack.enc_level.pe_both.swigValue()
        )

        pack.setString(
            settings_pack.string_types.listen_interfaces.swigValue(),
            "0.0.0.0:0,[::]:0"
        )

        pack.setInteger(
            settings_pack.int_types.proxy_type.swigValue(),
            settings_pack.proxy_type_t.none.swigValue()
        )

        return pack
    }

    private fun applySettingsToSession(s: AppSettings) {
        try {
            sessionManager.applySettings(buildSettingsPack(s))
        } catch (_: Exception) {
        }
    }

    private fun startPollingLoop() {
        pollJob?.cancel()
        pollJob = scope.launch {
            var tickCount = 0
            while (isActive && isStarted.get()) {
                refreshSnapshotOnce()
                enforceSeedingAndBatteryPolicies()
                tickCount++
                // Periodic checkpoint every 15s so progress & list survive even sudden OS kills or reboots
                if (tickCount % 15 == 0) {
                    checkpointAllTorrents()
                }
                delay(1000L)
            }
        }
    }

    private fun checkpointAllTorrents() {
        if (!sessionManager.isRunning || !hasCompletedRestore.get()) return
        try {
            val handles = getAllHandles()
            if (handles.isEmpty()) return
            for (h in handles) {
                if (h.isValid) {
                    val hash = h.infoHash().toHex().lowercase()
                    captureMagnetUriIfMissing(h, hash)
                    requestResumeSave(h)
                }
            }
            saveRegistryMetadata()
        } catch (_: Exception) {
        }
    }

    private fun refreshSnapshotOnce() {
        if (!sessionManager.isRunning) return

        val handles = getAllHandles()
        val items = ArrayList<TorrentItem>(handles.size)
        var totalDown = 0L
        var totalUp = 0L
        var activeCount = 0
        val online = isNetworkConnected

        for (handle in handles) {
            if (!handle.isValid) continue
            try {
                val status = handle.status(TorrentHandle.QUERY_DISTRIBUTED_COPIES)
                val hash = handle.infoHash().toHex().lowercase()
                val paused = isStatusPaused(status)
                val finished = status.isFinished || status.progress() >= 0.9999f

                val rawDownBps = if (paused || !online) 0L else status.downloadPayloadRate().toLong().coerceAtLeast(0L)
                val upBps = if (paused || !online) 0L else status.uploadPayloadRate().toLong().coerceAtLeast(0L)

                val history = speedHistoryMap.getOrPut(hash) { CopyOnWriteArrayList() }
                val prevDown = history.lastOrNull()?.downloadBps ?: rawDownBps
                val displayDownBps = if (paused || !online) {
                    0L
                } else if (rawDownBps == 0L && prevDown == 0L) {
                    0L
                } else {
                    ((rawDownBps * 2L + prevDown) / 3L)
                }

                history.add(SpeedPoint(rawDownBps, upBps))
                while (history.size > 60) {
                    history.removeAt(0)
                }

                val totalWanted = status.totalWanted().coerceAtLeast(0L)
                val totalDone = status.totalWantedDone().coerceAtLeast(0L)
                val remaining = (totalWanted - totalDone).coerceAtLeast(0L)

                val etaSec = if (finished) 0L else if (!online) -1L else etaCalculator.computeEtaSeconds(
                    infoHash = hash,
                    remainingBytes = remaining,
                    currentDownloadBps = rawDownBps,
                    isPaused = paused
                )

                val ti = handle.torrentFile()
                val numPieces = ti?.numPieces() ?: 0
                val completedPieces = status.numPieces()

                val uiState = when {
                    status.errorCode().isError -> TorrentUiState.ERROR
                    paused && finished -> TorrentUiState.COMPLETED
                    paused -> TorrentUiState.PAUSED
                    finished && status.isSeeding -> TorrentUiState.SEEDING
                    finished -> TorrentUiState.COMPLETED
                    !online -> TorrentUiState.WAITING_NETWORK
                    status.state() == TorrentStatus.State.DOWNLOADING_METADATA -> TorrentUiState.METADATA
                    status.state() == TorrentStatus.State.CHECKING_FILES ||
                        status.state() == TorrentStatus.State.CHECKING_RESUME_DATA -> TorrentUiState.CHECKING
                    else -> TorrentUiState.DOWNLOADING
                }

                if (uiState == TorrentUiState.DOWNLOADING ||
                    uiState == TorrentUiState.WAITING_NETWORK ||
                    uiState == TorrentUiState.METADATA ||
                    uiState == TorrentUiState.CHECKING
                ) {
                    activeCount++
                }
                totalDown += displayDownBps
                totalUp += upBps

                val rawTiName = ti?.name()
                val rawStatusName = status.swig().getName()
                val magnetDisplayName = magnetNameMap[hash]
                val name = when {
                    !rawTiName.isNullOrBlank() -> rawTiName
                    !rawStatusName.isNullOrBlank() -> rawStatusName
                    !magnetDisplayName.isNullOrBlank() -> magnetDisplayName
                    else -> "Connecting to peers..."
                }
                if (name != "Connecting to peers...") {
                    magnetNameMap[hash] = name
                }

                items.add(
                    TorrentItem(
                        infoHash = hash,
                        name = name,
                        state = uiState,
                        progress = status.progress().coerceIn(0f, 1f),
                        downloadedBytes = totalDone,
                        totalBytes = totalWanted,
                        uploadedBytes = status.totalPayloadUpload().coerceAtLeast(0L),
                        downloadSpeedBps = displayDownBps,
                        uploadSpeedBps = upBps,
                        etaSeconds = etaSec,
                        seedsConnected = if (online) status.numSeeds() else 0,
                        seedsTotal = status.listSeeds().coerceAtLeast(status.numSeeds()),
                        peersConnected = if (online) status.numPeers() else 0,
                        peersTotal = status.listPeers().coerceAtLeast(status.numPeers()),
                        availability = status.distributedCopies().coerceAtLeast(0f),
                        numPieces = numPieces,
                        completedPieces = completedPieces,
                        isPaused = paused,
                        isAutoStopped = hash in autoStoppedHashes,
                        savePath = status.swig().getSave_path() ?: "",
                        errorMessage = if (status.errorCode().isError) status.swig().getErrc().message() ?: "" else ""
                    )
                )
            } catch (_: Exception) {
            }
        }

        _torrents.value = items

        val dhtNodes = try {
            if (online) sessionManager.dhtNodes() else 0L
        } catch (_: Exception) {
            0L
        }

        val banner = when {
            !online && activeCount > 0 ->
                "Waiting for network • Auto-resume ready"
            !online ->
                "Offline • Downloads will auto-resume when connected"
            currentSettings.batterySaverStopAt15 && !isCharging && batteryPercent <= 15 ->
                "Battery Saver Active (${batteryPercent}%) • Downloads Paused"
            activeCount > 0 ->
                "$activeCount Active • ↓ ${FormatUtils.formatSpeed(totalDown)}"
            else ->
                "Ready"
        }

        _overview.value = SessionOverview(
            isEngineRunning = sessionManager.isRunning,
            activeDownloads = activeCount,
            totalDownloadBps = totalDown,
            totalUploadBps = totalUp,
            dhtNodes = dhtNodes,
            isNetworkConnected = online,
            isOnMobileData = isOnMobileData,
            batteryPercent = batteryPercent,
            isCharging = isCharging,
            statusBanner = banner
        )

        selectedDetailHash?.let { hash ->
            refreshSelectedDetail(hash)
        }
    }

    private fun refreshSelectedDetail(infoHash: String) {
        val handle = findHandle(infoHash) ?: return
        if (!handle.isValid) return

        try {
            val status = handle.status(TorrentHandle.QUERY_PIECES)
            val bitfield = status.pieces()
            val totalPieces = bitfield.size()
            val pieceCells = if (totalPieces <= 0) {
                emptyList()
            } else if (totalPieces <= 240) {
                List(totalPieces) { idx -> bitfield.getBit(idx) }
            } else {
                val buckets = 240
                List(buckets) { b ->
                    val start = (b * totalPieces) / buckets
                    val end = (((b + 1) * totalPieces) / buckets).coerceAtLeast(start + 1)
                    var doneCount = 0
                    for (i in start until end) {
                        if (bitfield.getBit(i)) doneCount++
                    }
                    doneCount * 2 >= (end - start)
                }
            }

            val trackers = handle.trackers().map { entry ->
                val trackerUrl = entry.url() ?: ""
                TrackerUiItem(
                    url = trackerUrl,
                    tier = entry.tier(),
                    status = if (trackerUrl.startsWith("udp://")) "UDP Active" else "HTTP Active"
                )
            }

            val peers = handle.peerInfo().map { p ->
                val rawClient = p.client()
                PeerUiItem(
                    ip = p.ip() ?: "",
                    client = if (rawClient.isNullOrBlank()) "BitTorrent Peer" else rawClient,
                    downloadBps = p.downSpeed().toLong().coerceAtLeast(0L),
                    uploadBps = p.upSpeed().toLong().coerceAtLeast(0L),
                    progress = p.progress().coerceIn(0f, 1f)
                )
            }.sortedByDescending { it.downloadBps }

            val files = mutableListOf<FileUiItem>()
            val ti = handle.torrentFile()
            if (ti != null) {
                val fs = ti.files()
                val fileProg = handle.fileProgress()
                for (i in 0 until fs.numFiles()) {
                    val done = if (i < fileProg.size) fileProg[i] else 0L
                    files.add(
                        FileUiItem(
                            name = fs.fileName(i) ?: "File $i",
                            path = fs.filePath(i) ?: "",
                            sizeBytes = fs.fileSize(i),
                            downloadedBytes = done
                        )
                    )
                }
            }

            val history = speedHistoryMap[infoHash.lowercase()]?.toList() ?: emptyList()

            _detailData.value = TorrentDetailData(
                infoHash = infoHash.lowercase(),
                pieceStates = pieceCells,
                speedHistory = history,
                trackers = trackers,
                peers = peers,
                files = files
            )
        } catch (_: Exception) {
        }
    }

    private fun enforceSeedingAndBatteryPolicies() {
        if (!sessionManager.isRunning) return
        val s = currentSettings
        val lowBattery = s.batterySaverStopAt15 && !isCharging && batteryPercent <= 15

        for (handle in getAllHandles()) {
            if (!handle.isValid) continue
            try {
                val status = handle.status()
                val hash = handle.infoHash().toHex().lowercase()
                val paused = isStatusPaused(status)
                val finished = status.isFinished || status.progress() >= 0.9999f

                if (lowBattery && !paused && !finished) {
                    pauseHandleImmediate(handle)
                    batteryPausedHashes.add(hash)
                    continue
                } else if (!lowBattery && hash in batteryPausedHashes) {
                    batteryPausedHashes.remove(hash)
                    resumeHandleImmediate(handle)
                    continue
                }

                if (finished && !paused) {
                    val downloaded = status.totalWantedDone().coerceAtLeast(1L)
                    val uploaded = status.totalPayloadUpload().coerceAtLeast(0L)
                    val ratio = uploaded.toFloat() / downloaded.toFloat()

                    val shouldStopSeeding = s.autoStopSeedingAt100 ||
                        (s.stopSeedingOnMobileData && isOnMobileData) ||
                        (s.ratioLimit >= 0f && ratio >= s.ratioLimit)

                    if (shouldStopSeeding) {
                        pauseHandleImmediate(handle)
                        autoStoppedHashes.add(hash)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun requestResumeSave(handle: TorrentHandle) {
        try {
            if (handle.isValid) {
                handle.saveResumeData(TorrentHandle.SAVE_INFO_DICT)
            }
        } catch (_: Exception) {
            try {
                if (handle.isValid) handle.saveResumeData()
            } catch (_: Exception) {
            }
        }
    }

    private fun captureMagnetUriIfMissing(handle: TorrentHandle, hashLower: String) {
        try {
            if (magnetRegistry[hashLower].isNullOrBlank() && handle.isValid) {
                val generated = handle.makeMagnetUri()
                if (!generated.isNullOrBlank() && generated.startsWith("magnet:?")) {
                    magnetRegistry[hashLower] = generated
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun pauseHandleImmediate(handle: TorrentHandle) {
        try {
            if (!handle.isValid) return
            handle.unsetFlags(TorrentFlags.AUTO_MANAGED)
            handle.pause()
        } catch (e: Exception) {
            CrashLogger.logError("Handle", "Ignored stale handle in pauseHandleImmediate", e)
        }
    }

    private fun resumeHandleImmediate(handle: TorrentHandle) {
        try {
            if (!handle.isValid) return
            handle.setFlags(TorrentFlags.AUTO_MANAGED)
            handle.resume()
        } catch (e: Exception) {
            CrashLogger.logError("Handle", "Ignored stale handle in resumeHandleImmediate", e)
        }
    }

    private fun recoverFromErrorIfNeeded(handle: TorrentHandle, hash: String): Boolean {
        return try {
            if (!handle.isValid) return false
            val st = handle.status()
            if (st.errorCode().isError) {
                CrashLogger.log("Engine", "Clearing torrent error & rechecking pieces for $hash")
                handle.swig().clear_error()
                handle.swig().force_recheck()
                _events.tryEmit("Error cleared — checking pieces...")
                true
            } else {
                false
            }
        } catch (e: Exception) {
            CrashLogger.logError("Handle", "Error recovery failed for $hash", e)
            false
        }
    }

    private fun safeForceReannounce(handle: TorrentHandle) {
        try {
            if (!handle.isValid) return
            handle.forceReannounce()
        } catch (_: Exception) {
        }
    }

    private suspend fun findHandleWithRetry(infoHashHex: String): TorrentHandle? {
        for (attempt in 0 until 8) {
            val h = findHandle(infoHashHex)
            if (h != null && h.isValid) return h
            delay(50L)
        }
        return null
    }

    private fun isStatusPaused(status: TorrentStatus): Boolean {
        return status.flags().and_(TorrentFlags.PAUSED).non_zero()
    }

    private fun getAllHandles(): List<TorrentHandle> {
        return try {
            val vec = sessionManager.swig().get_torrents()
            val count = vec.size
            val list = ArrayList<TorrentHandle>(count)
            for (i in 0 until count) {
                list.add(TorrentHandle(vec.get(i)))
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun findHandle(infoHashHex: String): TorrentHandle? {
        return getAllHandles().firstOrNull {
            it.isValid && it.infoHash().toHex().equals(infoHashHex, ignoreCase = true)
        }
    }

    private fun writeFileAtomically(target: File, bytes: ByteArray) {
        val parent = target.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
    }

    private fun saveRegistryMetadata(allowEmpty: Boolean = false, forcePausedAll: Boolean = false) {
        if (!hasCompletedRestore.get() && !allowEmpty && !forcePausedAll) return
        synchronized(registryWriteLock) {
            try {
                val handles = getAllHandles().filter { it.isValid }
                if (handles.isEmpty() && !allowEmpty) return

                val metaFile = File(StorageHelper.getMetadataDirectory(context), "registry.json")
                val arr = JSONArray()
                for (h in handles) {
                    val hash = h.infoHash().toHex().lowercase()
                    val st = h.status()
                    captureMagnetUriIfMissing(h, hash)

                    val resolvedName = h.torrentFile()?.name()?.takeIf { it.isNotBlank() }
                        ?: st.swig().getName()?.takeIf { it.isNotBlank() }
                        ?: magnetNameMap[hash]
                        ?: ""

                    val obj = JSONObject().apply {
                        put("hash", hash)
                        put("name", resolvedName)
                        put("magnet", magnetRegistry[hash] ?: "")
                        put("savePath", st.swig().getSave_path() ?: StorageHelper.getDownloadDirectory(context).absolutePath)
                        val isDone = st.isFinished || st.progress() >= 0.9999f
                        put("paused", forcePausedAll || isStatusPaused(st))
                        put("autoStopped", hash in autoStoppedHashes)
                        put("notifiedCompleted", (hash in notifiedCompletedHashes) || (hash in autoStoppedHashes) || isDone)
                    }
                    arr.put(obj)
                }
                writeFileAtomically(metaFile, arr.toString().toByteArray(Charsets.UTF_8))
            } catch (e: Exception) {
                CrashLogger.logError("Engine", "Failed saving registry.json", e)
            }
        }
    }

    private fun restoreSavedTorrents(): Int {
        val restoredHashes = HashSet<String>()
        val metaDir = StorageHelper.getMetadataDirectory(context)

        try {
            val metaFile = File(metaDir, "registry.json")
            if (metaFile.exists()) {
                val raw = metaFile.readText(Charsets.UTF_8).trim()
                if (raw.startsWith("[")) {
                    val arr = JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val hash = obj.optString("hash").lowercase()
                        if (hash.isBlank()) continue

                        val savedName = obj.optString("name")
                        val magnet = obj.optString("magnet")
                        val savePathStr = obj.optString("savePath")
                        val wasPaused = obj.optBoolean("paused", true)
                        val wasAutoStopped = obj.optBoolean("autoStopped", false)
                        val wasNotifiedCompleted = obj.optBoolean("notifiedCompleted", false)

                        if (savedName.isNotBlank()) magnetNameMap[hash] = savedName
                        if (magnet.startsWith("magnet:?")) {
                            magnetRegistry[hash] = magnet
                            if (savedName.isBlank()) {
                                extractDisplayNameFromMagnet(magnet)?.let { magnetNameMap[hash] = it }
                            }
                        }
                        if (wasAutoStopped) autoStoppedHashes.add(hash)
                        if (wasNotifiedCompleted || wasAutoStopped) notifiedCompletedHashes.add(hash)
                        if (wasPaused) restoredPausedHashes.add(hash)

                        val saveDir = if (savePathStr.isNotBlank()) File(savePathStr) else StorageHelper.getDownloadDirectory(context)
                        if (!saveDir.exists()) saveDir.mkdirs()

                        val resumeFile = File(metaDir, "$hash.resume").takeIf { it.exists() && it.length() > 0L }
                        var torrentFile = File(metaDir, "$hash.torrent").takeIf { it.exists() && it.length() > 0L }

                        // If .torrent was not cached yet, extract it directly from .resume SAVE_INFO_DICT
                        if (torrentFile == null && resumeFile != null) {
                            try {
                                val extracted = extractTorrentBytesFromResume(resumeFile.readBytes())
                                if (extracted != null) {
                                    TorrentInfo(extracted) // verify
                                    val target = File(metaDir, "$hash.torrent")
                                    writeFileAtomically(target, extracted)
                                    torrentFile = target
                                }
                            } catch (_: Exception) {
                            }
                        }

                        var added = false

                        // Priority 1: Restore via TorrentInfo + .resume file (exact progress, zero re-check, works for Magnets & .torrent!)
                        if (torrentFile != null) {
                            try {
                                val ti = TorrentInfo(torrentFile)
                                val flags = if (wasPaused) TorrentFlags.PAUSED else torrent_flags_t()
                                sessionManager.download(ti, saveDir, resumeFile, null, null, flags)
                                added = true
                                CrashLogger.log("Restore", "Restored via .torrent+.resume: ${ti.name()} (paused=$wasPaused)")
                            } catch (e: Exception) {
                                CrashLogger.logError("Restore", ".torrent restore failed for $hash", e)
                            }
                        }

                        // Priority 2: Fallback to saved Magnet URI (if closed before metadata finished)
                        if (!added && magnet.startsWith("magnet:?")) {
                            try {
                                val params = AddTorrentParams.parseMagnetUri(magnet)
                                params.swig().setSave_path(saveDir.absolutePath)
                                if (wasPaused) {
                                    params.swig().setFlags(TorrentFlags.PAUSED)
                                }
                                sessionManager.swig().async_add_torrent(params.swig())
                                added = true
                                CrashLogger.log("Restore", "Restored via magnet: ${savedName.ifBlank { hash }} (paused=$wasPaused)")
                            } catch (e: Exception) {
                                CrashLogger.logError("Restore", "Magnet restore failed for $hash", e)
                            }
                        }

                        if (added) {
                            restoredHashes.add(hash)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            CrashLogger.logError("Restore", "Error reading registry.json", e)
        }

        // Priority 3 (Safety Net): Recover any orphaned .torrent or .resume files on disk not listed in registry.json
        try {
            val defaultSaveDir = StorageHelper.getDownloadDirectory(context)
            metaDir.listFiles { f ->
                f.isFile && (f.name.endsWith(".torrent") || f.name.endsWith(".resume")) && f.length() > 0L
            }?.forEach { f ->
                val hash = f.name.removeSuffix(".torrent").removeSuffix(".resume").lowercase()
                if (hash.isNotBlank() && hash !in restoredHashes) {
                    try {
                        val rf = File(metaDir, "$hash.resume").takeIf { it.exists() && it.length() > 0L }
                        var tf = File(metaDir, "$hash.torrent").takeIf { it.exists() && it.length() > 0L }
                        if (tf == null && rf != null) {
                            val extracted = extractTorrentBytesFromResume(rf.readBytes())
                            if (extracted != null) {
                                TorrentInfo(extracted)
                                val target = File(metaDir, "$hash.torrent")
                                writeFileAtomically(target, extracted)
                                tf = target
                            }
                        }
                        if (tf != null) {
                            restoredPausedHashes.add(hash)
                            val ti = TorrentInfo(tf)
                            sessionManager.download(ti, defaultSaveDir, rf, null, null, TorrentFlags.PAUSED)
                            restoredHashes.add(hash)
                            CrashLogger.log("Restore", "Recovered orphan torrent: ${ti.name()} (paused=true)")
                        }
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (_: Exception) {
        }

        CrashLogger.log("Restore", "Total torrents restored on launch: ${restoredHashes.size}")
        return restoredHashes.size
    }

    /**
     * Extracts the embedded 'info' dictionary saved via TorrentHandle.SAVE_INFO_DICT inside a
     * bencoded .resume file and wraps it as a standard .torrent byte array (`d4:info<dict>e`).
     */
    private fun extractTorrentBytesFromResume(resumeBytes: ByteArray): ByteArray? {
        if (resumeBytes.isEmpty() || resumeBytes[0] != 'd'.code.toByte()) return null
        var pos = 1
        val n = resumeBytes.size
        while (pos < n && resumeBytes[pos] != 'e'.code.toByte()) {
            var colon = pos
            while (colon < n && resumeBytes[colon] != ':'.code.toByte()) {
                val b = resumeBytes[colon].toInt() and 0xFF
                if (b < '0'.code || b > '9'.code) return null
                colon++
            }
            if (colon >= n) return null
            val keyLen = String(resumeBytes, pos, colon - pos, Charsets.US_ASCII).toIntOrNull() ?: return null
            val keyStart = colon + 1
            val keyEnd = keyStart + keyLen
            if (keyEnd > n) return null

            val key = String(resumeBytes, keyStart, keyLen, Charsets.UTF_8)
            val valStart = keyEnd
            val valEnd = skipBencodeValue(resumeBytes, valStart)
            if (valEnd < 0) return null

            if (key == "info") {
                val first = resumeBytes[valStart].toInt() and 0xFF
                val infoDict = when {
                    first == 'd'.code -> resumeBytes.copyOfRange(valStart, valEnd)
                    first in '0'.code..'9'.code -> {
                        var c2 = valStart
                        while (c2 < valEnd && resumeBytes[c2] != ':'.code.toByte()) c2++
                        if (c2 in (valStart + 1) until valEnd) {
                            val inner = resumeBytes.copyOfRange(c2 + 1, valEnd)
                            if (inner.isNotEmpty() && inner[0] == 'd'.code.toByte() && inner[inner.size - 1] == 'e'.code.toByte()) {
                                inner
                            } else {
                                null
                            }
                        } else {
                            null
                        }
                    }
                    else -> null
                } ?: return null

                val prefix = "d4:info".toByteArray(Charsets.US_ASCII)
                val suffix = "e".toByteArray(Charsets.US_ASCII)
                val result = ByteArray(prefix.size + infoDict.size + suffix.size)
                System.arraycopy(prefix, 0, result, 0, prefix.size)
                System.arraycopy(infoDict, 0, result, prefix.size, infoDict.size)
                System.arraycopy(suffix, 0, result, prefix.size + infoDict.size, suffix.size)
                return result
            }
            pos = valEnd
        }
        return null
    }

    private fun skipBencodeValue(data: ByteArray, start: Int): Int {
        val n = data.size
        if (start < 0 || start >= n) return -1
        val b = data[start].toInt() and 0xFF
        return when {
            b == 'i'.code -> {
                var idx = start + 1
                while (idx < n && data[idx] != 'e'.code.toByte()) idx++
                if (idx < n) idx + 1 else -1
            }
            b == 'l'.code -> {
                var idx = start + 1
                while (idx < n && data[idx] != 'e'.code.toByte()) {
                    idx = skipBencodeValue(data, idx)
                    if (idx < 0) return -1
                }
                if (idx < n) idx + 1 else -1
            }
            b == 'd'.code -> {
                var idx = start + 1
                while (idx < n && data[idx] != 'e'.code.toByte()) {
                    idx = skipBencodeValue(data, idx)
                    if (idx < 0) return -1
                    idx = skipBencodeValue(data, idx)
                    if (idx < 0) return -1
                }
                if (idx < n) idx + 1 else -1
            }
            b in '0'.code..'9'.code -> {
                var colon = start
                while (colon < n && data[colon] != ':'.code.toByte()) {
                    val c = data[colon].toInt() and 0xFF
                    if (c < '0'.code || c > '9'.code) return -1
                    colon++
                }
                if (colon >= n) return -1
                val len = String(data, start, colon - start, Charsets.US_ASCII).toIntOrNull() ?: return -1
                val end = colon + 1 + len
                if (end <= n) end else -1
            }
            else -> -1
        }
    }

    private fun extractInfoHashFromMagnet(magnetUri: String): String? {
        val regex = Regex("xt=urn:btih:([a-zA-Z0-9]+)", RegexOption.IGNORE_CASE)
        return regex.find(magnetUri)?.groupValues?.getOrNull(1)?.lowercase()
    }

    private fun extractDisplayNameFromMagnet(magnetUri: String): String? {
        return try {
            val regex = Regex("(?:[?&])dn=([^&]+)", RegexOption.IGNORE_CASE)
            val encoded = regex.find(magnetUri)?.groupValues?.getOrNull(1) ?: return null
            URLDecoder.decode(encoded, "UTF-8").trim().takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun scanCompletedTorrentFiles(handle: TorrentHandle) {
        try {
            val savePath = handle.status().swig().getSave_path() ?: return
            val saveDir = File(savePath)
            val paths = mutableListOf<String>()
            val ti = handle.torrentFile()
            if (ti != null) {
                val fs = ti.files()
                for (i in 0 until fs.numFiles()) {
                    val rel = fs.filePath(i) ?: continue
                    val f = File(saveDir, rel)
                    if (f.exists() && f.isFile) {
                        paths.add(f.absolutePath)
                    }
                }
            }
            if (paths.isNotEmpty()) {
                MediaScannerConnection.scanFile(
                    context.applicationContext,
                    paths.toTypedArray(),
                    null,
                    null
                )
            }
        } catch (_: Exception) {
        }
    }

    private suspend fun waitUntilRunning() {
        var tries = 0
        while (!sessionManager.isRunning && tries < 80) {
            delay(100L)
            tries++
        }
    }
}
