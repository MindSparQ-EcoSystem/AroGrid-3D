package com.example.ui.sheets

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.DownloadProgress
import com.example.data.OfflineRegionEntity
import com.example.data.OfflineTileStyle
import com.example.data.SlippyMapMath
import com.example.ui.theme.AlertRed
import com.example.ui.theme.AviationCyan
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.CockpitObsidian
import com.example.ui.theme.HudBorderSubtle
import com.example.ui.theme.HudSurfaceDark
import com.example.ui.theme.HudSurfaceElevated
import com.example.ui.theme.TelemetryEmerald
import com.example.ui.theme.TextPrimaryLight
import com.example.ui.theme.TextSecondaryMuted
import com.example.viewmodel.MapViewportBounds
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapsSheet(
    viewportBounds: MapViewportBounds,
    regions: List<OfflineRegionEntity>,
    activeDownload: DownloadProgress?,
    totalCacheBytes: Long,
    isOnline: Boolean,
    forceOfflineMode: Boolean,
    selectedStyle: OfflineTileStyle,
    onToggleForceOffline: () -> Unit,
    onSelectStyle: (OfflineTileStyle) -> Unit,
    onStartDownload: (name: String, minZoom: Int, maxZoom: Int, style: OfflineTileStyle) -> Unit,
    onCancelDownload: () -> Unit,
    onJumpToRegion: (OfflineRegionEntity) -> Unit,
    onDeleteRegion: (OfflineRegionEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var regionName by remember { mutableStateOf("Flight Sector ${(System.currentTimeMillis() / 1000) % 100}") }
    var maxZoomSlider by remember { mutableFloatStateOf(16f) }
    val minZoom = 13
    val maxZoom = maxZoomSlider.roundToInt().coerceIn(minZoom, 17)

    val estimatedTiles = remember(viewportBounds, maxZoom) {
        SlippyMapMath.estimateTileCount(
            viewportBounds.minLat, viewportBounds.maxLat,
            viewportBounds.minLng, viewportBounds.maxLng,
            minZoom, maxZoom
        ).coerceAtMost(450)
    }
    val estimatedMb = (estimatedTiles * 22.0 / 1024.0) // ~22 KB average tile

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HudSurfaceDark
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Offline Map Cache",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimaryLight
                    )
                    Text(
                        text = "Local Disk Used: ${formatSize(totalCacheBytes)} · ${regions.size} Saved Regions",
                        style = MaterialTheme.typography.bodySmall,
                        color = AviationCyan
                    )
                }
            }

            // Force Offline Mode Toggle
            Surface(
                color = HudSurfaceElevated,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, if (forceOfflineMode) CautionAmber else HudBorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudOff,
                            contentDescription = null,
                            tint = if (forceOfflineMode) CautionAmber else TextSecondaryMuted
                        )
                        Column {
                            Text(
                                text = "Force Offline Tile Mode",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimaryLight
                            )
                            Text(
                                text = "Zero network calls · uses local disk tile cache",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondaryMuted
                            )
                        }
                    }
                    Switch(
                        checked = forceOfflineMode,
                        onCheckedChange = { onToggleForceOffline() },
                        modifier = Modifier.testTag("force_offline_switch")
                    )
                }
            }

            // Tile Layer Style Selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OfflineTileStyle.entries.forEach { style ->
                    FilterChip(
                        selected = selectedStyle == style,
                        onClick = { onSelectStyle(style) },
                        label = { Text(style.displayName, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Active Download Progress Banner OR New Region Downloader
            if (activeDownload != null) {
                Surface(
                    color = HudSurfaceElevated,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, AviationCyan),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Caching '${activeDownload.regionName}'",
                                style = MaterialTheme.typography.titleSmall,
                                color = AviationCyan
                            )
                            IconButton(onClick = onCancelDownload) {
                                Icon(Icons.Default.Cancel, contentDescription = "Cancel download", tint = AlertRed)
                            }
                        }
                        LinearProgressIndicator(
                            progress = { activeDownload.fraction },
                            color = AviationCyan,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "${activeDownload.completedTiles} / ${activeDownload.totalTiles} tiles · ${formatSize(activeDownload.bytesDownloaded)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondaryMuted
                        )
                    }
                }
            } else {
                Surface(
                    color = HudSurfaceElevated,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, HudBorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Cache Current Map Viewport",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimaryLight
                        )
                        OutlinedTextField(
                            value = regionName,
                            onValueChange = { regionName = it },
                            label = { Text("Region Name") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("offline_region_name_input")
                        )
                        Column {
                            Text(
                                text = "Detail Level: Zoom Z$minZoom–Z$maxZoom · ~$estimatedTiles tiles (~${"%.1f".format(estimatedMb)} MB)",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondaryMuted
                            )
                            Slider(
                                value = maxZoomSlider,
                                onValueChange = { maxZoomSlider = it },
                                valueRange = 14f..17f,
                                steps = 2
                            )
                        }
                        Button(
                            onClick = { onStartDownload(regionName, minZoom, maxZoom, selectedStyle) },
                            enabled = isOnline,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AviationCyan,
                                contentColor = CockpitObsidian
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("download_offline_region_button")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isOnline) "Download Region for Offline Flight" else "Connect Online to Cache Tiles",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Saved Offline Regions List
            if (regions.isNotEmpty()) {
                Text(
                    text = "Saved Offline Regions",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextSecondaryMuted
                )
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                ) {
                    items(regions, key = { it.id }) { region ->
                        Surface(
                            color = HudSurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, HudBorderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onJumpToRegion(region) }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = region.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = TextPrimaryLight
                                    )
                                    Text(
                                        text = "${region.status} · ${region.downloadedTiles}/${region.tileCount} tiles · ${formatSize(region.sizeBytes)} · Z${region.minZoom}-${region.maxZoom}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (region.status == "READY") TelemetryEmerald else CautionAmber
                                    )
                                }
                                Row {
                                    IconButton(onClick = { onJumpToRegion(region) }) {
                                        Icon(Icons.Default.MyLocation, contentDescription = "Fly to cached region", tint = AviationCyan)
                                    }
                                    IconButton(onClick = { onDeleteRegion(region) }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete offline region", tint = AlertRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
