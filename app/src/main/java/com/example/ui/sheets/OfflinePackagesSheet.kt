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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.NepalFlightSector
import com.example.data.OfflinePackageEntity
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

/**
 * Legal Offline Map Package Manager (PMTiles / MBTiles / Built-in Nepal DEM Packs).
 * - Zero bulk scraping of public OSM tile servers.
 * - Imports user's own licensed .pmtiles (MapLibre Native) and .mbtiles (SQLite) packages via SAF.
 * - Provides 1-tap Nepal Flight Sector Presets (Butwal, Dang, Kathmandu, Pokhara) for offline testing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflinePackagesSheet(
    packages: List<OfflinePackageEntity>,
    activePackage: OfflinePackageEntity?,
    nepalSectors: List<NepalFlightSector>,
    activeSectorId: String,
    totalStorageBytes: Long,
    forceOfflineMode: Boolean,
    onToggleForceOffline: () -> Unit,
    onImportPackageClick: () -> Unit,
    onActivatePackage: (OfflinePackageEntity) -> Unit,
    onDeletePackage: (OfflinePackageEntity) -> Unit,
    onSelectNepalSector: (NepalFlightSector) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
            Column {
                Text(
                    text = "Offline Map Packages & Nepal Sectors",
                    style = MaterialTheme.typography.headlineSmall,
                    color = TextPrimaryLight
                )
                Text(
                    text = "PMTiles · MBTiles · Copernicus DEM · Local Storage: ${formatSize(totalStorageBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = AviationCyan
                )
            }

            // Force Offline Zero-Network Toggle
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
                                text = "Force Offline Mode (Zero Network)",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimaryLight
                            )
                            Text(
                                text = "Test airplane-mode flight with PMTiles, MBTiles & local DEM",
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

            // 1-Tap Nepal Offline Test Sectors (Butwal, Dang, Kathmandu, Pokhara)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Nepal Flight Test Sectors (Calibrated DEM)",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextSecondaryMuted
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(nepalSectors, key = { it.id }) { sector ->
                        val selected = sector.id == activeSectorId
                        Surface(
                            color = if (selected) AviationCyan.copy(alpha = 0.18f) else HudSurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (selected) AviationCyan else HudBorderSubtle),
                            modifier = Modifier
                                .testTag("sector_${sector.id}")
                                .clickable { onSelectNepalSector(sector) }
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(
                                    text = sector.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (selected) AviationCyan else TextPrimaryLight
                                )
                                Text(
                                    text = sector.subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondaryMuted
                                )
                            }
                        }
                    }
                }
            }

            // Import Local Licensed PMTiles / MBTiles Package (Zero-Permission SAF)
            Button(
                onClick = onImportPackageClick,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AviationCyan,
                    contentColor = CockpitObsidian
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("import_pmtiles_mbtiles_button")
            ) {
                Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Import Local .pmtiles / .mbtiles Package", fontWeight = FontWeight.Bold)
            }

            // Installed Packages List (with SHA-256 Integrity & License Attribution)
            Text(
                text = "Verified Offline Packages (${packages.size})",
                style = MaterialTheme.typography.titleSmall,
                color = TextSecondaryMuted
            )

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
            ) {
                items(packages, key = { it.id }) { pkg ->
                    val isActive = activePackage?.id == pkg.id
                    Surface(
                        color = if (isActive) TelemetryEmerald.copy(alpha = 0.12f) else HudSurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (isActive) TelemetryEmerald else HudBorderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onActivatePackage(pkg) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = pkg.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (isActive) TelemetryEmerald else TextPrimaryLight
                                    )
                                    if (isActive) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = "Active offline package",
                                            tint = TelemetryEmerald,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "${pkg.format} · Z${pkg.minZoom}-${pkg.maxZoom} · ${formatSize(pkg.sizeBytes)} · ${pkg.status}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AviationCyan
                                )
                                Text(
                                    text = "${pkg.attribution} · Integrity ${pkg.integritySha256}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondaryMuted
                                )
                            }

                            Row {
                                IconButton(onClick = { onActivatePackage(pkg) }) {
                                    Icon(Icons.Default.MyLocation, contentDescription = "Open offline package", tint = AviationCyan)
                                }
                                if (!pkg.isBuiltIn) {
                                    IconButton(onClick = { onDeletePackage(pkg) }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete package", tint = AlertRed)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Open Data Licensing Notice
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.VerifiedUser,
                    contentDescription = null,
                    tint = TelemetryEmerald,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "OSM Tile Policy Compliant: No public tile scraping. Import Geofabrik/Protomaps PMTiles or MBTiles.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondaryMuted
                )
            }
        }
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
