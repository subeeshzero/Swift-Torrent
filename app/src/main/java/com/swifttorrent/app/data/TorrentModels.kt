package com.swifttorrent.app.data

import androidx.compose.runtime.Immutable

enum class TorrentUiState {
    DOWNLOADING,
    WAITING_NETWORK,
    METADATA,
    CHECKING,
    SEEDING,
    COMPLETED,
    PAUSED,
    ERROR
}

enum class TorrentFilter {
    ALL,
    DOWNLOADING,
    COMPLETED,
    PAUSED
}

@Immutable
data class SpeedPoint(
    val downloadBps: Long,
    val uploadBps: Long
)

@Immutable
data class TorrentItem(
    val infoHash: String,
    val name: String,
    val state: TorrentUiState,
    val progress: Float,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val uploadedBytes: Long,
    val downloadSpeedBps: Long,
    val uploadSpeedBps: Long,
    val etaSeconds: Long,
    val seedsConnected: Int,
    val seedsTotal: Int,
    val peersConnected: Int,
    val peersTotal: Int,
    val availability: Float,
    val numPieces: Int,
    val completedPieces: Int,
    val isPaused: Boolean,
    val isAutoStopped: Boolean,
    val savePath: String,
    val errorMessage: String = ""
)

@Immutable
data class PeerUiItem(
    val ip: String,
    val client: String,
    val downloadBps: Long,
    val uploadBps: Long,
    val progress: Float
)

@Immutable
data class TrackerUiItem(
    val url: String,
    val tier: Int,
    val status: String
)

@Immutable
data class FileUiItem(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val downloadedBytes: Long
) {
    val progress: Float
        get() = if (sizeBytes > 0L) (downloadedBytes.toFloat() / sizeBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

@Immutable
data class TorrentDetailData(
    val infoHash: String,
    val pieceStates: List<Boolean> = emptyList(),
    val speedHistory: List<SpeedPoint> = emptyList(),
    val trackers: List<TrackerUiItem> = emptyList(),
    val peers: List<PeerUiItem> = emptyList(),
    val files: List<FileUiItem> = emptyList()
)

@Immutable
data class SessionOverview(
    val isEngineRunning: Boolean = false,
    val activeDownloads: Int = 0,
    val totalDownloadBps: Long = 0L,
    val totalUploadBps: Long = 0L,
    val dhtNodes: Long = 0L,
    val isNetworkConnected: Boolean = true,
    val isOnMobileData: Boolean = false,
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val statusBanner: String = "No Ads • Background Service Active • Pure P2P"
)
