package com.swifttorrent.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swifttorrent.app.data.AppSettings
import com.swifttorrent.app.ui.theme.SwiftColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TrackersScreen(
    settings: AppSettings,
    cachedTrackers: List<String>,
    onToggleAutoUpdate: (Boolean) -> Unit,
    onRefreshNow: () -> Unit,
    onSaveCustomTrackers: (String) -> Unit
) {
    var customInput by remember(settings.customTrackers) { mutableStateOf(settings.customTrackers) }
    val updatedLabel = remember(settings.lastTrackerUpdateMs) {
        if (settings.lastTrackerUpdateMs <= 0L) "Built-in curated list"
        else "Updated: " + SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(Date(settings.lastTrackerUpdateMs))
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SwiftColors.BgDeep),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Auto-Trackers",
                color = SwiftColors.TextPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${cachedTrackers.size} active public trackers • $updatedLabel",
                color = SwiftColors.TextSecondary,
                fontSize = 12.5.sp
            )
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = SwiftColors.CardBg,
                border = BorderStroke(1.dp, SwiftColors.CardBorder)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Update Trackers (24h)", color = SwiftColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Automatically inject live UDP/HTTP trackers into every download", color = SwiftColors.TextSecondary, fontSize = 12.sp)
                    }
                    Switch(
                        checked = settings.autoUpdateTrackers,
                        onCheckedChange = onToggleAutoUpdate,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = SwiftColors.MintPrimary
                        )
                    )
                }
            }
        }

        item {
            Button(
                onClick = onRefreshNow,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SwiftColors.MintPrimary,
                    contentColor = Color(0xFF042218)
                )
            ) {
                Text("Fetch Fresh Public Trackers Now", fontWeight = FontWeight.Bold)
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = SwiftColors.CardBg,
                border = BorderStroke(1.dp, SwiftColors.CardBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Custom Trackers (1 URL per line)", color = SwiftColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    OutlinedTextField(
                        value = customInput,
                        onValueChange = { customInput = it },
                        placeholder = { Text("udp://tracker.example.com:6969/announce", color = SwiftColors.TextMuted) },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SwiftColors.MintPrimary,
                            unfocusedBorderColor = SwiftColors.CardBorder,
                            focusedTextColor = SwiftColors.TextPrimary,
                            unfocusedTextColor = SwiftColors.TextPrimary
                        )
                    )
                    Button(
                        onClick = { onSaveCustomTrackers(customInput) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SwiftColors.CyanAccent,
                            contentColor = Color(0xFF041D26)
                        )
                    ) {
                        Text("Save Custom Trackers", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item {
            Text(
                text = "Active Public Tracker Pool",
                color = SwiftColors.CyanAccent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        items(cachedTrackers) { url ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = SwiftColors.CardBg,
                border = BorderStroke(1.dp, SwiftColors.CardBorder)
            ) {
                Text(
                    text = url,
                    color = SwiftColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }
    }
}
