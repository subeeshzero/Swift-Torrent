package com.swifttorrent.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Percent
import androidx.compose.material.icons.rounded.SignalCellularOff
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swifttorrent.app.data.AppSettings
import com.swifttorrent.app.data.SessionOverview
import com.swifttorrent.app.engine.FormatUtils
import com.swifttorrent.app.ui.components.DebugLogsDialog
import com.swifttorrent.app.ui.components.SpeedLimitDialog
import com.swifttorrent.app.ui.theme.SwiftColors

@Composable
fun SettingsScreen(
    settings: AppSettings,
    overview: SessionOverview,
    downloadPath: String,
    hasAllFilesAccess: Boolean,
    isBatteryUnrestricted: Boolean,
    hasNotificationPermission: Boolean,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onRequestBatteryOptimization: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
    onOpenAppSystemSettings: () -> Unit,
    onReadLogs: () -> String,
    onCopyLogs: (String) -> Unit,
    onClearLogs: () -> Unit
) {
    var showDownloadLimitDialog by remember { mutableStateOf(false) }
    var showUploadLimitDialog by remember { mutableStateOf(false) }
    var showRatioDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var currentLogsText by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SwiftColors.BgDeep),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text(
                text = "Settings & Rules",
                color = SwiftColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(6.dp))
            SectionHeader("Bandwidth & Seeding Rules")
        }

        item {
            SettingsToggleCard(
                icon = Icons.Rounded.TimerOff,
                title = "Auto-Stop Seeding at 100%",
                subtitle = "Pause torrent instantly when download reaches 100%",
                checked = settings.autoStopSeedingAt100,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoStopSeedingAt100 = v) } }
            )
        }

        item {
            SettingsToggleCard(
                icon = Icons.Rounded.SignalCellularOff,
                title = "Stop Seeding on Mobile Data",
                subtitle = "Allow seeding only when connected to Wi-Fi",
                checked = settings.stopSeedingOnMobileData,
                onCheckedChange = { v -> onUpdateSettings { it.copy(stopSeedingOnMobileData = v) } }
            )
        }

        item {
            SettingsActionCard(
                icon = Icons.Rounded.Percent,
                title = "Ratio Limit: ${FormatUtils.formatRatio(settings.ratioLimit)}",
                subtitle = if (settings.ratioLimit == 0.0f) "Do not seed after download" else "Stop seeding once ratio is reached",
                onClick = { showRatioDialog = true }
            )
        }

        item {
            SettingsActionCard(
                icon = Icons.Rounded.Download,
                title = "Download Speed: ${if (settings.downloadSpeedLimitKbps == 0) "Unlimited" else "${settings.downloadSpeedLimitKbps} KB/s"}",
                subtitle = "Tap to set max download bandwidth",
                onClick = { showDownloadLimitDialog = true }
            )
        }

        item {
            SettingsActionCard(
                icon = Icons.Rounded.Upload,
                title = "Upload Speed: ${if (settings.uploadSpeedLimitKbps == 0) "Unlimited" else "${settings.uploadSpeedLimitKbps} KB/s"}",
                subtitle = "Unlimited during download gives max speed (Auto-Stop at 100% stops seeding)",
                onClick = { showUploadLimitDialog = true }
            )
        }

        item {
            SettingsToggleCard(
                icon = Icons.Rounded.Bolt,
                title = "Persistent Foreground Service",
                subtitle = "Keep WakeLock & Wi-Fi active when screen is locked",
                checked = settings.persistentForegroundService,
                onCheckedChange = { v -> onUpdateSettings { it.copy(persistentForegroundService = v) } }
            )
        }

        item {
            SettingsToggleCard(
                icon = Icons.Rounded.BatteryChargingFull,
                title = "Battery Saver: Stop at 15%",
                subtitle = "Auto-pause downloads below 15% when unplugged (Now: ${overview.batteryPercent}%)",
                checked = settings.batterySaverStopAt15,
                onCheckedChange = { v -> onUpdateSettings { it.copy(batterySaverStopAt15 = v) } }
            )
        }

        item {
            Spacer(Modifier.height(8.dp))
            SectionHeader("Network & Connection")
        }

        item {
            SettingsToggleCard(
                icon = Icons.Rounded.Bolt,
                title = "Turbo Speed Engine",
                subtitle = "Max speed tuning for 5G, 4G, Wi-Fi & VPN (large buffers, peer rotation & zero ACK choke)",
                checked = settings.turboSpeedMode,
                onCheckedChange = { v -> onUpdateSettings { it.copy(turboSpeedMode = v) } }
            )
        }

        item {
            SettingsToggleCard(
                icon = Icons.Rounded.Lock,
                title = "Protocol Encryption (Forced)",
                subtitle = "Keep OFF for maximum seeds; turn ON only if ISP blocks unencrypted P2P",
                checked = settings.forceProtocolEncryption,
                onCheckedChange = { v -> onUpdateSettings { it.copy(forceProtocolEncryption = v) } }
            )
        }

        item {
            SettingsToggleCard(
                icon = Icons.Rounded.Hub,
                title = "DHT (Distributed Hash Table)",
                subtitle = "Active: ${overview.dhtNodes} nodes",
                checked = settings.enableDht,
                onCheckedChange = { v -> onUpdateSettings { it.copy(enableDht = v) } }
            )
        }

        item {
            SettingsToggleCard(
                icon = Icons.Rounded.WifiFind,
                title = "LSD (Local Peer Discovery)",
                subtitle = "Find high-speed peers on the same Wi-Fi network",
                checked = settings.enableLsd,
                onCheckedChange = { v -> onUpdateSettings { it.copy(enableLsd = v) } }
            )
        }

        item {
            SettingsToggleCard(
                icon = Icons.Rounded.CloudSync,
                title = "Auto-Update Trackers",
                subtitle = "Fetch fresh public trackers (up to 80) every 24h",
                checked = settings.autoUpdateTrackers,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoUpdateTrackers = v) } }
            )
        }

        item {
            Spacer(Modifier.height(8.dp))
            SectionHeader("Storage, Permissions & Diagnostics")
        }

        item {
            SettingsActionCard(
                icon = Icons.Rounded.FolderOpen,
                title = if (hasAllFilesAccess) "Storage Access: Allowed (Tap to manage)" else "Storage Access: Off — Tap to Allow",
                subtitle = "Save Path: $downloadPath",
                onClick = onRequestAllFilesAccess
            )
        }

        item {
            SettingsActionCard(
                icon = Icons.Rounded.NotificationsActive,
                title = "Notifications: ${if (hasNotificationPermission) "Allowed (Tap to ON/OFF)" else "Off — Tap to Allow"}",
                subtitle = "Turn live download notifications ON or OFF in App Settings",
                onClick = onRequestNotificationPermission
            )
        }

        item {
            SettingsActionCard(
                icon = Icons.Rounded.Bolt,
                title = "Background Battery: ${if (isBatteryUnrestricted) "Unrestricted (Tap to manage)" else "Restricted — Tap to Allow"}",
                subtitle = "Keep downloads fast when minimized or locked; tap to change anytime",
                onClick = onRequestBatteryOptimization
            )
        }

        item {
            SettingsActionCard(
                icon = Icons.Rounded.Tune,
                title = "App Settings & Permissions",
                subtitle = "Open Android App Info to toggle Notifications, Battery, Storage & Data ON/OFF",
                onClick = onOpenAppSystemSettings
            )
        }

        item {
            SettingsActionCard(
                icon = Icons.Rounded.BugReport,
                title = "Debug & Crash Logs",
                subtitle = "View & copy crash reports, Magnet launch logs, and network events",
                onClick = {
                    currentLogsText = onReadLogs()
                    showLogsDialog = true
                }
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showDownloadLimitDialog) {
        SpeedLimitDialog(
            title = "Download Speed Limit",
            currentKbps = settings.downloadSpeedLimitKbps,
            presets = listOf(0, 1024, 3072, 5120),
            onDismiss = { showDownloadLimitDialog = false },
            onSave = { kbps -> onUpdateSettings { it.copy(downloadSpeedLimitKbps = kbps) } }
        )
    }

    if (showUploadLimitDialog) {
        SpeedLimitDialog(
            title = "Upload Speed Limit",
            currentKbps = settings.uploadSpeedLimitKbps,
            presets = listOf(0, 50, 150, 300),
            onDismiss = { showUploadLimitDialog = false },
            onSave = { kbps -> onUpdateSettings { it.copy(uploadSpeedLimitKbps = kbps) } }
        )
    }

    if (showRatioDialog) {
        AlertDialog(
            onDismissRequest = { showRatioDialog = false },
            containerColor = SwiftColors.CardBg,
            title = { Text("Seeding Ratio Limit", color = SwiftColors.TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val options = listOf(0.0f to "0.0x", 0.5f to "0.5x", 1.0f to "1.0x", -1f to "Max")
                    options.forEach { (value, label) ->
                        FilterChip(
                            selected = settings.ratioLimit == value,
                            onClick = {
                                onUpdateSettings { it.copy(ratioLimit = value) }
                                showRatioDialog = false
                            },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SwiftColors.MintPrimary,
                                selectedLabelColor = Color(0xFF042218),
                                containerColor = SwiftColors.ChipUnselected,
                                labelColor = SwiftColors.TextSecondary
                            )
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showRatioDialog = false }) {
                    Text("Close", color = SwiftColors.MintPrimary)
                }
            }
        )
    }

    if (showLogsDialog) {
        DebugLogsDialog(
            logsText = currentLogsText,
            onDismiss = { showLogsDialog = false },
            onCopy = { onCopyLogs(currentLogsText) },
            onClear = {
                onClearLogs()
                currentLogsText = onReadLogs()
            }
        )
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        color = SwiftColors.CyanAccent,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(vertical = 4.dp)
    )
}

@Composable
private fun SettingsToggleCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onCardClick: (() -> Unit)? = null
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCardClick?.invoke() ?: onCheckedChange(!checked) },
        shape = RoundedCornerShape(14.dp),
        color = SwiftColors.CardBg,
        border = BorderStroke(1.dp, SwiftColors.CardBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = SwiftColors.TextSecondary, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = SwiftColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = SwiftColors.TextSecondary, fontSize = 11.5.sp)
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = SwiftColors.MintPrimary,
                    uncheckedThumbColor = SwiftColors.TextSecondary,
                    uncheckedTrackColor = SwiftColors.ChipUnselected
                )
            )
        }
    }
}

@Composable
private fun SettingsActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        color = SwiftColors.CardBg,
        border = BorderStroke(1.dp, SwiftColors.CardBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = SwiftColors.CyanAccent, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = SwiftColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = SwiftColors.TextSecondary, fontSize = 11.5.sp)
            }
        }
    }
}
