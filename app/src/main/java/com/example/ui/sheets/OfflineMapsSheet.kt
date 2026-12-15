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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.NepalFlightSector
import com.example.data.OfflinePackageEntity
import com.example.data.OfflineRegionEntity
import com.example.data.offline.GeoBoundingBox
import com.example.data.offline.OfflineDetailPreset
import com.example.data.offline.PlacePreset
import com.example.data.offline.PlaceSearchResult
import com.example.data.offline.TileMath
import com.example.engine.GeoPoint
import com.example.engine.MapStyleMode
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
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineMapsSheet(
    offlineRegions: List<OfflineRegionEntity>,
    activeOfflineRegion: OfflineRegionEntity?,
    placePresets: List<PlacePreset>,
    placeSearchQuery: String,
    placeSearchResults: List<PlaceSearchResult>,
    isSearchingPlaces: Boolean,
    placeSearchError: String?,
    packages: List<OfflinePackageEntity>,
    activePackage: OfflinePackageEntity?,
    nepalSectors: List<NepalFlightSector>,
    activeSectorId: String,
    totalPackageStorageBytes: Long,
    forceOfflineMode: Boolean,
    onToggleForceOffline: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearchPlaces: () -> Unit,
    onPickAreaOnMap: (name: String, center: GeoPoint, radiusKm: Float) -> Unit,
    onEnqueueDownload: (name: String, box: GeoBoundingBox, detail: OfflineDetailPreset, style: MapStyleMode) -> Unit,
    onPauseRegion: (Long) -> Unit,
    onResumeRegion: (Long) -> Unit,
    onRedownloadRegion: (Long) -> Unit,
    onDeleteRegion: (Long) -> Unit,
    onFlyInRegion: (OfflineRegionEntity) -> Unit,
    onImportPackageClick: () -> Unit,
    onActivatePackage: (OfflinePackageEntity) -> Unit,
    onDeletePackage: (OfflinePackageEntity) -> Unit,
    onSelectNepalSector: (NepalFlightSector) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) }

    val regionsBytes = remember(offlineRegions) { offlineRegions.sumOf { it.sizeBytes } }
    val totalBytes = regionsBytes + totalPackageStorageBytes

    var selectedPlaceName by remember { mutableStateOf(placePresets.first().name) }
    var selectedCenter by remember { mutableStateOf(GeoPoint(placePresets.first().latitude, placePresets.first().longitude)) }
    var selectedRadiusKm by remember { mutableFloatStateOf(placePresets.first().defaultRadiusKm.toFloat()) }
    var selectedDetail by remember { mutableStateOf(OfflineDetailPreset.STANDARD) }
    var selectedStyle by remember { mutableStateOf(MapStyleMode.SATELLITE_HYBRID_3D) }

    val selectedBox = remember(selectedCenter, selectedRadiusKm) {
        GeoBoundingBox.fromCenterRadiusKm(selectedCenter.latitude, selectedCenter.longitude, selectedRadiusKm.toDouble())
    }
    val estimate = remember(selectedBox, selectedDetail, selectedStyle) {
        TileMath.estimateOfflineRegion(
            selectedBox,
            selectedDetail,
            isSatelliteHybrid = selectedStyle == MapStyleMode.SATELLITE_HYBRID_3D
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = HudSurfaceDark
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Offline Maps & Regions",
                        style = MaterialTheme.typography.headlineSmall,
                        color = TextPrimaryLight
                    )
                    Text(
                        text = "OpenFreeMap Vector + Terrarium DEM · Used: ${formatSizeLocal(totalBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = AviationCyan
                    )
                }
                Surface(
                    color = if (forceOfflineMode) CautionAmber.copy(alpha = 0.2f) else HudSurfaceElevated,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, if (forceOfflineMode) CautionAmber else HudBorderSubtle),
                    modifier = Modifier.clickable { onToggleForceOffline() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudOff,
                            contentDescription = "Force Offline Mode",
                            tint = if (forceOfflineMode) CautionAmber else TextSecondaryMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (forceOfflineMode) "OFFLINE ON" else "ONLINE",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (forceOfflineMode) CautionAmber else TextSecondaryMuted,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = HudSurfaceElevated,
                contentColor = AviationCyan
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Download Area", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("My Maps (${offlineRegions.size})", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("Import File", maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }

            when (selectedTab) {
                0 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(440.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Place Search Bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = placeSearchQuery,
                                onValueChange = onQueryChange,
                                placeholder = { Text("Search city, valley, or place...") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { onSearchPlaces() }),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("offline_place_search_input")
                            )
                            Button(
                                onClick = onSearchPlaces,
                                enabled = !isSearchingPlaces,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = AviationCyan,
                                    contentColor = CockpitObsidian
                                ),
                                modifier = Modifier.height(52.dp)
                            ) {
                                if (isSearchingPlaces) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = CockpitObsidian
                                    )
                                } else {
                                    Icon(Icons.Default.Search, contentDescription = "Search place")
                                }
                            }
                        }

                        if (placeSearchError != null) {
                            Text(
                                text = placeSearchError,
                                style = MaterialTheme.typography.bodySmall,
                                color = CautionAmber
                            )
                        }

                        if (placeSearchResults.isNotEmpty()) {
                            Text(
                                text = "Search Results",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextSecondaryMuted
                            )
                            placeSearchResults.take(4).forEach { result ->
                                Surface(
                                    color = HudSurfaceElevated,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, HudBorderSubtle),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedPlaceName = result.name
                                            selectedCenter = GeoPoint(result.latitude, result.longitude)
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(result.name, style = MaterialTheme.typography.titleSmall, color = TextPrimaryLight)
                                            Text(
                                                result.subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondaryMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                onPickAreaOnMap(result.name, GeoPoint(result.latitude, result.longitude), selectedRadiusKm)
                                            }
                                        ) {
                                            Text("On Map")
                                        }
                                    }
                                }
                            }
                        }

                        // Nepal Presets
                        Text(
                            text = "Nepal Regional Presets",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondaryMuted
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(placePresets, key = { it.id }) { preset ->
                                val isSel = selectedPlaceName == preset.name
                                Surface(
                                    color = if (isSel) AviationCyan.copy(alpha = 0.18f) else HudSurfaceElevated,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, if (isSel) AviationCyan else HudBorderSubtle),
                                    modifier = Modifier.clickable {
                                        selectedPlaceName = preset.name
                                        selectedCenter = GeoPoint(preset.latitude, preset.longitude)
                                        selectedRadiusKm = preset.defaultRadiusKm.toFloat()
                                    }
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                        Text(
                                            preset.name,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (isSel) AviationCyan else TextPrimaryLight
                                        )
                                        Text(
                                            preset.subtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondaryMuted
                                        )
                                    }
                                }
                            }
                        }

                        // Radius Slider
                        Column {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Area Radius (${selectedPlaceName})", style = MaterialTheme.typography.bodySmall, color = TextPrimaryLight)
                                Text(
                                    "%.1f km".format(selectedRadiusKm),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = AviationCyan,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Slider(
                                value = selectedRadiusKm,
                                onValueChange = { selectedRadiusKm = it },
                                valueRange = 1.5f..12.0f
                            )
                        }

                        // Detail Level
                        Text("Detail Level", style = MaterialTheme.typography.labelMedium, color = TextSecondaryMuted)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OfflineDetailPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = selectedDetail == preset,
                                    onClick = { selectedDetail = preset },
                                    label = { Text(preset.label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        // Map Style
                        Text("Offline Map Style", style = MaterialTheme.typography.labelMedium, color = TextSecondaryMuted)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                MapStyleMode.SATELLITE_HYBRID_3D,
                                MapStyleMode.MAPLIBRE_LIBERTY,
                                MapStyleMode.MAPLIBRE_TERRAIN_DEM,
                                MapStyleMode.MAPLIBRE_BRIGHT
                            ).forEach { st ->
                                FilterChip(
                                    selected = selectedStyle == st,
                                    onClick = { selectedStyle = st },
                                    label = { Text(st.label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        // Live Tile & Storage Estimate Card
                        val estColor = when {
                            estimate.exceedsHardCap -> AlertRed
                            estimate.isSoftWarning -> CautionAmber
                            else -> TelemetryEmerald
                        }
                        Surface(
                            color = estColor.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, estColor.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "~${estimate.vectorTileCount} map tiles + ${estimate.demTileCount} DEM tiles · ~${"%.1f".format(estimate.estimatedMb)} MB",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = estColor,
                                    fontWeight = FontWeight.Bold
                                )
                                if (estimate.exceedsHardCap) {
                                    Text(
                                        text = "Exceeds 150 MB / 12,000 tile region limit. Reduce radius or detail.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AlertRed
                                    )
                                } else if (estimate.isSoftWarning) {
                                    Text(
                                        text = "Large region (> 80 MB). Wi-Fi recommended.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = CautionAmber
                                    )
                                }
                            }
                        }

                        // Action Buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onPickAreaOnMap(selectedPlaceName, selectedCenter, selectedRadiusKm) },
                                border = BorderStroke(1.dp, AviationCyan),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = AviationCyan),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                            ) {
                                Icon(Icons.Default.CropFree, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Pick on Map")
                            }

                            Button(
                                onClick = {
                                    onEnqueueDownload(selectedPlaceName, selectedBox, selectedDetail, selectedStyle)
                                    selectedTab = 1
                                },
                                enabled = !estimate.exceedsHardCap,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = TelemetryEmerald,
                                    contentColor = CockpitObsidian
                                ),
                                modifier = Modifier
                                    .weight(1.15f)
                                    .height(48.dp)
                                    .testTag("download_offline_region_button")
                            ) {
                                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Download", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                1 -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(440.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (offlineRegions.isEmpty()) {
                            Surface(
                                color = HudSurfaceElevated,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, HudBorderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text("No downloaded offline areas yet", style = MaterialTheme.typography.titleSmall, color = TextPrimaryLight)
                                    Text(
                                        "Use the Download Area tab to save any Nepal sector, searched city, or custom map rectangle for 100% offline 3D flying.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondaryMuted
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth().weight(1f)
                            ) {
                                items(offlineRegions, key = { it.id }) { region ->
                                    val isActive = activeOfflineRegion?.id == region.id
                                    val isDone = region.status == "COMPLETED"
                                    val isDownloading = region.status == "DOWNLOADING" || region.status == "QUEUED"
                                    val pct = (region.progressFraction * 100f).roundToInt().coerceIn(0, 100)

                                    Surface(
                                        color = if (isActive) TelemetryEmerald.copy(alpha = 0.14f) else HudSurfaceElevated,
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, if (isActive) TelemetryEmerald else HudBorderSubtle),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        region.name,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        color = if (isActive) TelemetryEmerald else TextPrimaryLight
                                                    )
                                                    Text(
                                                        "${region.styleLabel} · Z${region.minZoom}-${region.maxZoom} · ${formatSizeLocal(region.sizeBytes)}\nMap ${region.completedResources}/${region.requiredResources} resources · DEM ${region.demTilesDownloaded}/${region.demTilesTotal}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = AviationCyan
                                                    )
                                                }
                                                Text(
                                                    text = if (isDone) "READY" else "${region.status} $pct%",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = when (region.status) {
                                                        "COMPLETED" -> TelemetryEmerald
                                                        "FAILED" -> AlertRed
                                                        "PAUSED" -> CautionAmber
                                                        else -> AviationCyan
                                                    },
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }

                                            if (!isDone) {
                                                LinearProgressIndicator(
                                                    progress = { region.progressFraction },
                                                    modifier = Modifier.fillMaxWidth().height(6.dp),
                                                    color = if (region.status == "FAILED") AlertRed else AviationCyan
                                                )
                                                if (region.errorMessage != null) {
                                                    Text(
                                                        text = region.errorMessage,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = AlertRed
                                                    )
                                                }
                                            }

                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                if (isDone) {
                                                    Button(
                                                        onClick = { onFlyInRegion(region) },
                                                        colors = ButtonDefaults.buttonColors(
                                                            containerColor = TelemetryEmerald,
                                                            contentColor = CockpitObsidian
                                                        ),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Icon(Icons.Default.FlightTakeoff, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text("Fly Here", fontWeight = FontWeight.Bold)
                                                    }
                                                    IconButton(onClick = { onRedownloadRegion(region.id) }) {
                                                        Icon(Icons.Default.Refresh, contentDescription = "Update offline map", tint = AviationCyan)
                                                    }
                                                } else if (isDownloading) {
                                                    OutlinedButton(
                                                        onClick = { onPauseRegion(region.id) },
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Icon(Icons.Default.Pause, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Pause")
                                                    }
                                                } else {
                                                    OutlinedButton(
                                                        onClick = { onResumeRegion(region.id) },
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Resume")
                                                    }
                                                }

                                                IconButton(onClick = { onDeleteRegion(region.id) }) {
                                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete offline map", tint = AlertRed)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(440.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Nepal Calibrated DEM Sectors (Always Available Offline)",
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
                                    modifier = Modifier.clickable { onSelectNepalSector(sector) }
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

                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().weight(1f)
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
                                        Column(modifier = Modifier.weight(1f)) {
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
                                                        contentDescription = null,
                                                        tint = TelemetryEmerald,
                                                        modifier = Modifier.size(15.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "${pkg.format} · Z${pkg.minZoom}-${pkg.maxZoom} · ${formatSizeLocal(pkg.sizeBytes)} · ${pkg.status}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = AviationCyan
                                            )
                                        }
                                        Row {
                                            IconButton(onClick = { onActivatePackage(pkg) }) {
                                                Icon(Icons.Default.MyLocation, contentDescription = "Open package", tint = AviationCyan)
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
                    }
                }
            }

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
                    text = "© OpenStreetMap (ODbL) · OpenFreeMap · Copernicus/Terrarium DEM · MapLibre Native",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondaryMuted
                )
            }
        }
    }
}

private fun formatSizeLocal(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}
