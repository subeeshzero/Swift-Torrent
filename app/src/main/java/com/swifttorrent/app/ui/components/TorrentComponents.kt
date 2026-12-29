package com.swifttorrent.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swifttorrent.app.data.SpeedPoint
import com.swifttorrent.app.ui.theme.SwiftColors
import kotlin.math.ceil
import kotlin.math.max

/**
 * Buttery 60/120 FPS animated progress bar with subtle neon gradient.
 */
@Composable
fun SmoothProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    isPaused: Boolean = false
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "torrent_progress"
    )

    val gradient = if (isPaused) {
        listOf(SwiftColors.TextMuted, SwiftColors.TextSecondary)
    } else {
        listOf(SwiftColors.CyanAccent, SwiftColors.MintPrimary)
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(7.dp)
            .clip(RoundedCornerShape(4.dp))
    ) {
        drawRoundRect(
            color = SwiftColors.PieceEmpty,
            cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
        )
        val fillWidth = (size.width * animatedProgress).coerceAtLeast(0f)
        if (fillWidth > 0f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(gradient),
                size = Size(fillWidth, size.height),
                cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
            )
        }
    }
}

/**
 * Custom Canvas dual-line speed chart (Download Mint + Upload Cyan) with gradient fill.
 */
@Composable
fun LiveSpeedGraph(
    history: List<SpeedPoint>,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SwiftColors.CardBg,
        border = BorderStroke(1.dp, SwiftColors.CardBorder)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
                .padding(horizontal = 12.dp, vertical = 14.dp)
        ) {
            // Subtle horizontal grid lines
            val gridSteps = 3
            for (i in 0..gridSteps) {
                val y = size.height * (i.toFloat() / gridSteps.toFloat())
                drawLine(
                    color = SwiftColors.CardBorder.copy(alpha = 0.55f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx()
                )
            }

            if (history.size < 2) return@Canvas

            val maxSpeed = max(
                1024L * 100L, // Minimum scale 100 KB/s so tiny fluctuations stay clean
                history.maxOf { max(it.downloadBps, it.uploadBps) }
            ).toFloat()

            val stepX = size.width / (history.size - 1).coerceAtLeast(1)

            fun buildCurve(selector: (SpeedPoint) -> Long): Pair<Path, Path> {
                val strokePath = Path()
                val fillPath = Path()

                history.forEachIndexed { idx, pt ->
                    val x = idx * stepX
                    val norm = (selector(pt).toFloat() / maxSpeed).coerceIn(0f, 1f)
                    val y = size.height - (norm * size.height * 0.92f)
                    if (idx == 0) {
                        strokePath.moveTo(x, y)
                        fillPath.moveTo(x, size.height)
                        fillPath.lineTo(x, y)
                    } else {
                        val prevX = (idx - 1) * stepX
                        val prevNorm = (selector(history[idx - 1]).toFloat() / maxSpeed).coerceIn(0f, 1f)
                        val prevY = size.height - (prevNorm * size.height * 0.92f)
                        val cx = (prevX + x) / 2f
                        strokePath.cubicTo(cx, prevY, cx, y, x, y)
                        fillPath.cubicTo(cx, prevY, cx, y, x, y)
                    }
                    if (idx == history.lastIndex) {
                        fillPath.lineTo(x, size.height)
                        fillPath.close()
                    }
                }
                return strokePath to fillPath
            }

            val (downStroke, downFill) = buildCurve { it.downloadBps }
            val (upStroke, upFill) = buildCurve { it.uploadBps }

            drawPath(
                path = downFill,
                brush = Brush.verticalGradient(
                    listOf(SwiftColors.MintPrimary.copy(alpha = 0.28f), Color.Transparent)
                )
            )
            drawPath(
                path = upFill,
                brush = Brush.verticalGradient(
                    listOf(SwiftColors.CyanAccent.copy(alpha = 0.20f), Color.Transparent)
                )
            )
            drawPath(
                path = downStroke,
                color = SwiftColors.MintPrimary,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            drawPath(
                path = upStroke,
                color = SwiftColors.CyanAccent,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

/**
 * Zero-lag Canvas Piece Map grid representing downloaded vs pending torrent pieces.
 */
@Composable
fun PieceMapCanvas(
    pieceStates: List<Boolean>,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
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
                Text(
                    text = "Piece Map",
                    color = SwiftColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    LegendDot(SwiftColors.MintPrimary, "Done")
                    LegendDot(SwiftColors.PieceEmpty, "Pending")
                }
            }
            Spacer(Modifier.height(10.dp))

            if (pieceStates.isEmpty()) {
                Text(
                    text = "Waiting for piece map metadata...",
                    color = SwiftColors.TextMuted,
                    fontSize = 12.sp
                )
            } else {
                val cols = 20
                val rows = ceil(pieceStates.size / cols.toFloat()).toInt().coerceAtLeast(1)
                val heightDp = (rows * 12).coerceIn(48, 160).dp
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(heightDp)
                ) {
                    val gap = 3.dp.toPx()
                    val cellW = (size.width - gap * (cols - 1)) / cols
                    val cellH = (size.height - gap * (rows - 1)) / rows
                    val radius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())

                    pieceStates.forEachIndexed { idx, done ->
                        val r = idx / cols
                        val c = idx % cols
                        val left = c * (cellW + gap)
                        val top = r * (cellH + gap)
                        drawRoundRect(
                            color = if (done) SwiftColors.MintPrimary else SwiftColors.PieceEmpty,
                            topLeft = Offset(left, top),
                            size = Size(cellW.coerceAtLeast(2f), cellH.coerceAtLeast(2f)),
                            cornerRadius = radius
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Text(label, color = SwiftColors.TextSecondary, fontSize = 11.sp)
    }
}

@Composable
fun AddMagnetDialog(
    initialClipboard: String,
    onDismiss: () -> Unit,
    onAddMagnet: (String) -> Unit,
    onPickTorrentFile: () -> Unit
) {
    var magnetText by remember {
        mutableStateOf(if (initialClipboard.startsWith("magnet:?")) initialClipboard else "")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SwiftColors.CardBg,
        title = {
            Text(
                text = "Add Torrent or Magnet",
                color = SwiftColors.TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = magnetText,
                    onValueChange = { magnetText = it },
                    placeholder = { Text("Paste magnet:?xt=urn:btih:...", color = SwiftColors.TextMuted) },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SwiftColors.MintPrimary,
                        unfocusedBorderColor = SwiftColors.CardBorder,
                        focusedTextColor = SwiftColors.TextPrimary,
                        unfocusedTextColor = SwiftColors.TextPrimary
                    )
                )
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onPickTorrentFile()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, SwiftColors.CyanAccent),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = SwiftColors.CyanAccent)
                ) {
                    Text("Browse .torrent File from Device")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (magnetText.isNotBlank()) {
                        onAddMagnet(magnetText.trim())
                        onDismiss()
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = SwiftColors.MintPrimary,
                    contentColor = Color(0xFF042218)
                )
            ) {
                Text("Download", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = SwiftColors.TextSecondary)
            }
        }
    )
}

@Composable
fun SpeedLimitDialog(
    title: String,
    currentKbps: Int,
    presets: List<Int>,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit
) {
    var valueText by remember { mutableStateOf(if (currentKbps == 0) "" else currentKbps.toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SwiftColors.CardBg,
        title = { Text(title, color = SwiftColors.TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Enter speed in KB/s (leave empty or 0 for Unlimited).",
                    color = SwiftColors.TextSecondary,
                    fontSize = 13.sp
                )
                OutlinedTextField(
                    value = valueText,
                    onValueChange = { if (it.all { ch -> ch.isDigit() }) valueText = it },
                    placeholder = { Text("0 (Unlimited)", color = SwiftColors.TextMuted) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SwiftColors.MintPrimary,
                        unfocusedBorderColor = SwiftColors.CardBorder,
                        focusedTextColor = SwiftColors.TextPrimary,
                        unfocusedTextColor = SwiftColors.TextPrimary
                    )
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { preset ->
                        val label = if (preset == 0) "Max" else "${preset}K"
                        val selected = (valueText.toIntOrNull() ?: 0) == preset
                        FilterChip(
                            selected = selected,
                            onClick = { valueText = if (preset == 0) "" else preset.toString() },
                            label = { Text(label, fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SwiftColors.MintPrimary,
                                selectedLabelColor = Color(0xFF042218),
                                containerColor = SwiftColors.ChipUnselected,
                                labelColor = SwiftColors.TextSecondary
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(valueText.toIntOrNull()?.coerceAtLeast(0) ?: 0)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = SwiftColors.MintPrimary,
                    contentColor = Color(0xFF042218)
                )
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = SwiftColors.TextSecondary) }
        }
    )
}

@Composable
fun DebugLogsDialog(
    logsText: String,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onClear: () -> Unit
) {
    val scrollState = rememberScrollState()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SwiftColors.CardBg,
        title = {
            Text(
                text = "Debug & Crash Logs",
                color = SwiftColors.TextPrimary,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Captures Magnet launches, service events, network handoffs, and any uncaught crashes.",
                    color = SwiftColors.TextSecondary,
                    fontSize = 12.sp
                )
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 340.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = SwiftColors.BgDeep,
                    border = BorderStroke(1.dp, SwiftColors.CardBorder)
                ) {
                    Text(
                        text = logsText,
                        color = SwiftColors.TextPrimary,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .padding(10.dp)
                            .verticalScroll(scrollState)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onCopy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = SwiftColors.MintPrimary,
                    contentColor = Color(0xFF042218)
                )
            ) {
                Text("Copy Logs", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onClear) {
                    Text("Clear", color = SwiftColors.ErrorRed)
                }
                TextButton(onClick = onDismiss) {
                    Text("Close", color = SwiftColors.TextSecondary)
                }
            }
        }
    )
}

@Composable
fun RemoveTorrentDialog(
    torrentName: String,
    onDismiss: () -> Unit,
    onConfirm: (deleteFiles: Boolean) -> Unit
) {
    var deleteFiles by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SwiftColors.CardBg,
        title = { Text("Remove Torrent", color = SwiftColors.TextPrimary, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(torrentName, color = SwiftColors.TextSecondary, fontSize = 13.sp)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { deleteFiles = !deleteFiles }
                ) {
                    Checkbox(
                        checked = deleteFiles,
                        onCheckedChange = { deleteFiles = it },
                        colors = CheckboxDefaults.colors(checkedColor = SwiftColors.ErrorRed)
                    )
                    Text("Also delete downloaded files from storage", color = SwiftColors.TextPrimary, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(deleteFiles)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = SwiftColors.ErrorRed)
            ) { Text("Remove", fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = SwiftColors.TextSecondary) }
        }
    )
}
