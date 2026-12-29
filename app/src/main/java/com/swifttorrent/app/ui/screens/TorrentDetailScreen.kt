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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swifttorrent.app.data.AppSettings
import com.swifttorrent.app.data.TorrentDetailData
import com.swifttorrent.app.data.TorrentItem
import com.swifttorrent.app.engine.FormatUtils
import com.swifttorrent.app.ui.components.LiveSpeedGraph
import com.swifttorrent.app.ui.components.PieceMapCanvas
import com.swifttorrent.app.ui.components.SmoothProgressBar
import com.swifttorrent.app.ui.theme.SwiftColors
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun TorrentDetailScreen(
    torrent: TorrentItem,
    detail: TorrentDetailData?,
    settings: AppSettings,
    onBack: () -> Unit,
    onTogglePause: () -> Unit,
    onForceReannounce: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val trackerCount = detail?.trackers?.size ?: 0
    val peerCount = detail?.peers?.size ?: 0
    val fileCount = detail?.files?.size ?: 0

    val tabs = listOf(
        "Overview",
        "Trackers ($trackerCount)",
        "Peers ($peerCount)",
        "Files ($fileCount)",
        "Pieces"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SwiftColors.BgDeep)
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = SwiftColors.TextPrimary
                )
            }
            Text(
                text = torrent.name,
                color = SwiftColors.TextPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onTogglePause) {
                Icon(
                    imageVector = if (torrent.isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                    contentDescription = "Toggle Pause",
                    tint = SwiftColors.MintPrimary
                )
            }
        }

        // Sub-Tabs
        ScrollableTabRow(
            selectedTabIndex = selectedTab,
            containerColor = SwiftColors.BgDeep,
            contentColor = SwiftColors.MintPrimary,
            edgePadding = 12.dp,
            indicator = { tabPositions ->
                if (selectedTab < tabPositions.size) {
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTab]),
                        color = SwiftColors.CyanAccent
                    )
                }
            },
            divider = {}
        ) {
            tabs.forEachIndexed { idx, title ->
                Tab(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    text = {
                        Text(
                            text = title,
                            color = if (selectedTab == idx) SwiftColors.CyanAccent else SwiftColors.TextSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (selectedTab == idx) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        when (selectedTab) {
            0 -> OverviewTab(torrent, detail, settings, onForceReannounce)
            1 -> TrackersTab(detail, onForceReannounce)
            2 -> PeersTab(detail)
            3 -> FilesTab(detail)
            4 -> PiecesTab(torrent, detail)
        }
    }
}

@Composable
private fun OverviewTab(
    torrent: TorrentItem,
    detail: TorrentDetailData?,
    settings: AppSettings,
    onForceReannounce: () -> Unit
) {
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LegendSpeed(SwiftColors.MintPrimary, "Download: ${FormatUtils.formatSpeed(torrent.downloadSpeedBps)}")
                LegendSpeed(SwiftColors.CyanAccent, "Upload: ${FormatUtils.formatSpeed(torrent.uploadSpeedBps)}")
            }
            Spacer(Modifier.height(8.dp))
            LiveSpeedGraph(history = detail?.speedHistory ?: emptyList())
        }

        item {
            val uploadLimitTag = if (settings.uploadSpeedLimitKbps > 0) " (Limit ${settings.uploadSpeedLimitKbps}K)" else ""
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricCard(
                    icon = Icons.Rounded.ArrowDownward,
                    iconTint = SwiftColors.MintPrimary,
                    label = "Download Speed",
                    value = FormatUtils.formatSpeed(torrent.downloadSpeedBps),
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    icon = Icons.Rounded.ArrowUpward,
                    iconTint = SwiftColors.CyanAccent,
                    label = "Upload Speed",
                    value = "${FormatUtils.formatSpeed(torrent.uploadSpeedBps)}$uploadLimitTag",
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricCard(
                    icon = Icons.Rounded.Folder,
                    iconTint = SwiftColors.TextSecondary,
                    label = "Total Size",
                    value = "${FormatUtils.formatBytes(torrent.downloadedBytes)} / ${FormatUtils.formatBytes(torrent.totalBytes)}",
                    modifier = Modifier.weight(1f)
                )
                MetricCard(
                    icon = Icons.Rounded.BarChart,
                    iconTint = SwiftColors.MintPrimary,
                    label = "Availability",
                    value = String.format(Locale.US, "%.2fx", torrent.availability),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            PieceMapCanvas(pieceStates = detail?.pieceStates ?: emptyList())
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = SwiftColors.CardBg,
                border = BorderStroke(1.dp, SwiftColors.CardBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Active Trackers", color = SwiftColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { onForceReannounce() }
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = SwiftColors.CyanAccent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Re-announce", color = SwiftColors.CyanAccent, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val firstTracker = detail?.trackers?.firstOrNull()?.url ?: "DHT / PeX Active"
                    Text(
                        text = firstTracker,
                        color = SwiftColors.TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Pieces: ${torrent.completedPieces} / ${torrent.numPieces} • ETA: ${FormatUtils.formatEta(torrent.etaSeconds)}",
                        color = SwiftColors.MintPrimary,
                        fontSize = 12.sp
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun TrackersTab(detail: TorrentDetailData?, onForceReannounce: () -> Unit) {
    val trackers = detail?.trackers ?: emptyList()
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Button(
                onClick = onForceReannounce,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SwiftColors.MintPrimary,
                    contentColor = Color(0xFF042218)
                )
            ) {
                Text("Force Re-Announce & Inject Fresh Trackers", fontWeight = FontWeight.Bold)
            }
        }
        items(trackers) { t ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = SwiftColors.CardBg,
                border = BorderStroke(1.dp, SwiftColors.CardBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(t.url, color = SwiftColors.TextPrimary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(3.dp))
                    Text("${t.status} • Tier ${t.tier}", color = SwiftColors.MintPrimary, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun PeersTab(detail: TorrentDetailData?) {
    val peers = detail?.peers ?: emptyList()
    if (peers.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Searching for active peers...", color = SwiftColors.TextSecondary)
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(peers) { p ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = SwiftColors.CardBg,
                border = BorderStroke(1.dp, SwiftColors.CardBorder)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(p.ip, color = SwiftColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${p.client} • ${(p.progress * 100f).roundToInt()}%",
                            color = SwiftColors.TextSecondary,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("↓ ${FormatUtils.formatSpeed(p.downloadBps)}", color = SwiftColors.MintPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Text("↑ ${FormatUtils.formatSpeed(p.uploadBps)}", color = SwiftColors.CyanAccent, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun FilesTab(detail: TorrentDetailData?) {
    val files = detail?.files ?: emptyList()
    if (files.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Waiting for file list metadata...", color = SwiftColors.TextSecondary)
        }
        return
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(files) { f ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = SwiftColors.CardBg,
                border = BorderStroke(1.dp, SwiftColors.CardBorder)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(f.name, color = SwiftColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    SmoothProgressBar(progress = f.progress)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${FormatUtils.formatBytes(f.downloadedBytes)} / ${FormatUtils.formatBytes(f.sizeBytes)} (${(f.progress * 100f).roundToInt()}%)",
                        color = SwiftColors.TextSecondary,
                        fontSize = 11.5.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun PiecesTab(torrent: TorrentItem, detail: TorrentDetailData?) {
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PieceMapCanvas(pieceStates = detail?.pieceStates ?: emptyList())
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = SwiftColors.CardBg,
            border = BorderStroke(1.dp, SwiftColors.CardBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Piece Statistics", color = SwiftColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text("Completed: ${torrent.completedPieces} / ${torrent.numPieces} pieces", color = SwiftColors.MintPrimary, fontSize = 13.sp)
                Text("Swarm Availability: ${String.format(Locale.US, "%.2fx", torrent.availability)}", color = SwiftColors.TextSecondary, fontSize = 13.sp)
                Text("Save Folder: ${torrent.savePath}", color = SwiftColors.TextMuted, fontSize = 11.5.sp)
            }
        }
    }
}

@Composable
private fun LegendSpeed(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(text, color = SwiftColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun MetricCard(
    icon: ImageVector,
    iconTint: Color,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = SwiftColors.CardBg,
        border = BorderStroke(1.dp, SwiftColors.CardBorder)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column {
                Text(label, color = SwiftColors.TextSecondary, fontSize = 11.sp)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = value,
                    color = SwiftColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
