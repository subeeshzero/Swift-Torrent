package com.swifttorrent.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swifttorrent.app.data.AppSettings
import com.swifttorrent.app.data.TorrentFilter
import com.swifttorrent.app.data.TorrentItem
import com.swifttorrent.app.data.TorrentUiState
import com.swifttorrent.app.engine.FormatUtils
import com.swifttorrent.app.ui.components.RemoveTorrentDialog
import com.swifttorrent.app.ui.components.SmoothProgressBar
import com.swifttorrent.app.ui.theme.SwiftColors
import kotlin.math.roundToInt

@Composable
fun DashboardScreen(
    torrents: List<TorrentItem>,
    isLoading: Boolean,
    settings: AppSettings,
    onOpenAddDialog: () -> Unit,
    onSelectTorrent: (String) -> Unit,
    onTogglePause: (String) -> Unit,
    onRemoveTorrent: (String, Boolean) -> Unit
) {
    var selectedFilter by remember { mutableStateOf(TorrentFilter.ALL) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var torrentToRemove by remember { mutableStateOf<TorrentItem?>(null) }

    val filtered = remember(torrents, selectedFilter, searchQuery) {
        torrents.filter { item ->
            val matchesFilter = when (selectedFilter) {
                TorrentFilter.ALL -> true
                TorrentFilter.DOWNLOADING -> item.state == TorrentUiState.DOWNLOADING ||
                    item.state == TorrentUiState.WAITING_NETWORK ||
                    item.state == TorrentUiState.METADATA ||
                    item.state == TorrentUiState.CHECKING
                TorrentFilter.COMPLETED -> item.state == TorrentUiState.COMPLETED ||
                    item.state == TorrentUiState.SEEDING
                TorrentFilter.PAUSED -> item.state == TorrentUiState.PAUSED
            }
            val matchesSearch = searchQuery.isBlank() ||
                item.name.contains(searchQuery.trim(), ignoreCase = true)
            matchesFilter && matchesSearch
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SwiftColors.BgDeep)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(Modifier.height(12.dp))

        // Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "Swift",
                    color = SwiftColors.TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Torrent",
                    color = SwiftColors.MintPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showSearch = !showSearch }) {
                    Icon(
                        imageVector = if (showSearch) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = "Search",
                        tint = SwiftColors.TextSecondary
                    )
                }
                IconButton(onClick = onOpenAddDialog) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = "Paste Magnet",
                        tint = SwiftColors.CyanAccent
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = SwiftColors.MintPrimary,
                    modifier = Modifier
                        .size(36.dp)
                        .clickable { onOpenAddDialog() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Add Torrent",
                            tint = Color(0xFF042218),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        if (showSearch) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search torrents...", color = SwiftColors.TextMuted) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SwiftColors.MintPrimary,
                    unfocusedBorderColor = SwiftColors.CardBorder,
                    focusedTextColor = SwiftColors.TextPrimary,
                    unfocusedTextColor = SwiftColors.TextPrimary
                )
            )
        }

        Spacer(Modifier.height(10.dp))

        // Filter Chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val filters = listOf(
                TorrentFilter.ALL to "All",
                TorrentFilter.DOWNLOADING to "Downloading",
                TorrentFilter.COMPLETED to "Completed",
                TorrentFilter.PAUSED to "Paused"
            )
            filters.forEach { (filter, label) ->
                val selected = selectedFilter == filter
                FilterChip(
                    selected = selected,
                    onClick = { selectedFilter = filter },
                    label = {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    },
                    shape = RoundedCornerShape(20.dp),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = SwiftColors.CardBorder,
                        selectedBorderColor = SwiftColors.CyanAccent
                    ),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = SwiftColors.CyanAccent,
                        selectedLabelColor = Color(0xFF041D26),
                        containerColor = SwiftColors.ChipUnselected,
                        labelColor = SwiftColors.TextSecondary
                    )
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        if (isLoading && torrents.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 40.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .width(180.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = SwiftColors.MintPrimary,
                        trackColor = SwiftColors.ChipUnselected
                    )
                    Text(
                        text = "Loading torrents...",
                        color = SwiftColors.TextSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        } else if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 40.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (torrents.isEmpty()) "No active torrents yet" else "No torrents match this filter",
                        color = SwiftColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Tap + to paste a Magnet link or open a .torrent file",
                        color = SwiftColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(filtered, key = { it.infoHash }) { item ->
                    TorrentCard(
                        item = item,
                        uploadCapKbps = settings.uploadSpeedLimitKbps,
                        onClick = { onSelectTorrent(item.infoHash) },
                        onTogglePause = { onTogglePause(item.infoHash) },
                        onRequestRemove = { torrentToRemove = item }
                    )
                }
            }
        }
    }

    torrentToRemove?.let { target ->
        RemoveTorrentDialog(
            torrentName = target.name,
            onDismiss = { torrentToRemove = null },
            onConfirm = { deleteFiles -> onRemoveTorrent(target.infoHash, deleteFiles) }
        )
    }
}

@Composable
private fun TorrentCard(
    item: TorrentItem,
    uploadCapKbps: Int,
    onClick: () -> Unit,
    onTogglePause: () -> Unit,
    onRequestRemove: () -> Unit
) {
    val isCompleted = item.state == TorrentUiState.COMPLETED
    val pct = (item.progress * 100f).roundToInt().coerceIn(0, 100)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        color = SwiftColors.CardBg,
        border = BorderStroke(
            1.dp,
            if (isCompleted) SwiftColors.MintPrimary.copy(alpha = 0.35f) else SwiftColors.CardBorder
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.name,
                        color = SwiftColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isCompleted) {
                        Spacer(Modifier.height(4.dp))
                        val tag = if (item.isAutoStopped) {
                            "Completed • Auto-Stopped (0 KB/s)"
                        } else {
                            "Completed • ${FormatUtils.formatBytes(item.totalBytes)}"
                        }
                        Text(
                            text = tag,
                            color = SwiftColors.MintPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Spacer(Modifier.width(10.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRequestRemove,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove",
                            tint = SwiftColors.TextMuted,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    if (isCompleted && item.isPaused) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Completed",
                            tint = SwiftColors.MintPrimary,
                            modifier = Modifier.size(34.dp)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(
                                    if (item.isPaused) SwiftColors.CyanGlow else SwiftColors.MintGlow
                                )
                                .clickable { onTogglePause() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (item.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                                contentDescription = if (item.isPaused) "Resume" else "Pause",
                                tint = if (item.isPaused) SwiftColors.CyanAccent else SwiftColors.MintPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            if (!isCompleted) {
                Spacer(Modifier.height(10.dp))
                SmoothProgressBar(progress = item.progress, isPaused = item.isPaused)
                Spacer(Modifier.height(8.dp))

                val statusLine = when (item.state) {
                    TorrentUiState.WAITING_NETWORK -> "Waiting for network... • ${FormatUtils.formatBytes(item.downloadedBytes)} / ${FormatUtils.formatBytes(item.totalBytes)} • $pct%"
                    TorrentUiState.METADATA -> "Connecting to peers..."
                    TorrentUiState.CHECKING -> "Checking pieces ($pct%)..."
                    TorrentUiState.PAUSED -> "Paused • ${FormatUtils.formatBytes(item.downloadedBytes)} / ${FormatUtils.formatBytes(item.totalBytes)} • $pct%"
                    TorrentUiState.ERROR -> "Error: ${item.errorMessage}"
                    else -> "${FormatUtils.formatBytes(item.downloadedBytes)} / ${FormatUtils.formatBytes(item.totalBytes)} • $pct% • ${FormatUtils.formatSpeed(item.downloadSpeedBps)} • ETA: ${FormatUtils.formatEta(item.etaSeconds)}"
                }
                val statusColor = when (item.state) {
                    TorrentUiState.ERROR -> SwiftColors.ErrorRed
                    TorrentUiState.WAITING_NETWORK -> SwiftColors.WarningAmber
                    else -> SwiftColors.TextPrimary
                }
                Text(
                    text = statusLine,
                    color = statusColor,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(3.dp))

                val capLabel = if (uploadCapKbps > 0) " (Capped)" else ""
                Text(
                    text = "Seeds: ${item.seedsConnected} (${item.seedsTotal}) • Peers: ${item.peersConnected} • Upload: ${FormatUtils.formatSpeed(item.uploadSpeedBps)}$capLabel",
                    color = SwiftColors.TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
