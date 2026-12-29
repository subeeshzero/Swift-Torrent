package com.swifttorrent.app.data

import androidx.compose.runtime.Immutable

@Immutable
data class AppSettings(
    // Bandwidth & Seeding Rules
    val autoStopSeedingAt100: Boolean = true,
    val stopSeedingOnMobileData: Boolean = true,
    val ratioLimit: Float = 0.0f, // 0.0f = Do not seed after download; -1f = Unlimited
    val downloadSpeedLimitKbps: Int = 0, // 0 = Unlimited
    val uploadSpeedLimitKbps: Int = 0, // 0 = Unlimited during download (Auto-Stop at 100% stops seeding)
    val persistentForegroundService: Boolean = true,
    val batterySaverStopAt15: Boolean = true,

    // Network & Connection
    val turboSpeedMode: Boolean = true,
    val forceProtocolEncryption: Boolean = false,
    val enableDht: Boolean = true,
    val enablePex: Boolean = true,
    val enableLsd: Boolean = true,
    val autoUpdateTrackers: Boolean = true,
    val customTrackers: String = "",
    val lastTrackerUpdateMs: Long = 0L
)
