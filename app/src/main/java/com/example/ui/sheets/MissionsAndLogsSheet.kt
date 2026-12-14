package com.example.ui.sheets

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import com.example.data.FlightLogEntity
import com.example.data.MissionWithWaypoints
import com.example.engine.WaypointDraft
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MissionsAndLogsSheet(
    missions: List<MissionWithWaypoints>,
    flightLogs: List<FlightLogEntity>,
    draftWaypointCount: Int,
    onSaveCurrentDraft: (String) -> Unit,
    onLoadMission: (MissionWithWaypoints, executeImmediately: Boolean) -> Unit,
    onDeleteMission: (Long) -> Unit,
    onDeleteFlightLog: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) }
    var newMissionName by remember { mutableStateOf("") }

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
            Text(
                text = "Flight Missions & Local Logs",
                style = MaterialTheme.typography.headlineSmall,
                color = TextPrimaryLight
            )

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = HudSurfaceElevated,
                contentColor = AviationCyan
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("Missions (${missions.size})") },
                    icon = { Icon(Icons.Default.Route, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("Flight Logs (${flightLogs.size})") },
                    icon = { Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
            }

            if (selectedTab == 0) {
                if (draftWaypointCount > 0) {
                    Surface(
                        color = HudSurfaceElevated,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AviationCyan.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Save Current Draft ($draftWaypointCount Waypoints)",
                                style = MaterialTheme.typography.titleSmall,
                                color = AviationCyan
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = newMissionName,
                                    onValueChange = { newMissionName = it },
                                    placeholder = { Text("e.g., Valley Ridge Recon") },
                                    singleLine = true,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("mission_name_input")
                                )
                                Button(
                                    onClick = {
                                        onSaveCurrentDraft(newMissionName)
                                        newMissionName = ""
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AviationCyan,
                                        contentColor = CockpitObsidian
                                    ),
                                    modifier = Modifier
                                        .height(52.dp)
                                        .testTag("confirm_save_mission_button")
                                ) {
                                    Text("Save", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                if (missions.isEmpty()) {
                    Text(
                        text = "No saved missions yet. Tap PLAN on the HUD, drop waypoints on the map, and save them offline.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondaryMuted,
                        modifier = Modifier.padding(vertical = 20.dp)
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(320.dp)
                    ) {
                        items(missions, key = { it.mission.id }) { item ->
                            MissionCard(
                                item = item,
                                onLoad = { onLoadMission(item, false) },
                                onFlyNow = { onLoadMission(item, true) },
                                onDelete = { onDeleteMission(item.mission.id) }
                            )
                        }
                    }
                }
            } else {
                if (flightLogs.isEmpty()) {
                    Text(
                        text = "No completed flights logged yet. Complete a flight and land to automatically record telemetry stats locally.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondaryMuted,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(340.dp)
                    ) {
                        items(flightLogs, key = { it.id }) { log ->
                            FlightLogCard(
                                log = log,
                                onDelete = { onDeleteFlightLog(log.id) }
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun MissionCard(
    item: MissionWithWaypoints,
    onLoad: () -> Unit,
    onFlyNow: () -> Unit,
    onDelete: () -> Unit
) {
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.mission.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimaryLight
                    )
                    Text(
                        text = "${item.waypoints.size} WPs · ${item.mission.totalDistanceMeters.roundToInt()}m · End: ${item.mission.finishAction}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryMuted
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete mission",
                        tint = AlertRed
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onLoad,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Inspect")
                }
                Button(
                    onClick = onFlyNow,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TelemetryEmerald,
                        contentColor = CockpitObsidian
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Fly Mission", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun FlightLogCard(log: FlightLogEntity, onDelete: () -> Unit) {
    val formattedDate = remember(log.startedAt) {
        SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()).format(Date(log.startedAt))
    }
    Surface(
        color = HudSurfaceElevated,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, HudBorderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "$formattedDate · ${log.flightModeSummary}",
                    style = MaterialTheme.typography.titleSmall,
                    color = AviationCyan
                )
                Text(
                    text = "Time ${log.durationSeconds}s · Dist ${log.distanceFlownMeters.roundToInt()}m · MaxAlt ${log.maxAltitudeMeters.roundToInt()}m · MaxSpd ${"%.1f".format(log.maxSpeedMs)}m/s",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondaryMuted
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete flight log", tint = AlertRed)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaypointEditorSheet(
    waypoint: WaypointDraft,
    orderNumber: Int,
    maxAltitudeMeters: Float,
    maxSpeedMs: Float,
    onSave: (alt: Float, speed: Float, hoverSec: Int) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var altitude by remember(waypoint.id) { mutableFloatStateOf(waypoint.altitudeMeters) }
    var speed by remember(waypoint.id) { mutableFloatStateOf(waypoint.speedMs) }
    var hover by remember(waypoint.id) { mutableFloatStateOf(waypoint.hoverSeconds.toFloat()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = HudSurfaceDark
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Edit Waypoint #$orderNumber",
                        style = MaterialTheme.typography.headlineSmall,
                        color = CautionAmber
                    )
                    Text(
                        text = "%.5f, %.5f".format(waypoint.latitude, waypoint.longitude),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryMuted
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete waypoint", tint = AlertRed)
                }
            }

            Column {
                Text("Target Altitude: ${altitude.roundToInt()} m AGL", style = MaterialTheme.typography.labelLarge)
                Slider(value = altitude, onValueChange = { altitude = it }, valueRange = 8f..maxAltitudeMeters)
            }

            Column {
                Text("Cruise Speed: ${"%.1f".format(speed)} m/s", style = MaterialTheme.typography.labelLarge)
                Slider(value = speed, onValueChange = { speed = it }, valueRange = 3f..maxSpeedMs)
            }

            Column {
                Text("Hover Duration: ${hover.roundToInt()} sec", style = MaterialTheme.typography.labelLarge)
                Slider(value = hover, onValueChange = { hover = it }, valueRange = 0f..15f, steps = 14)
            }

            Button(
                onClick = {
                    onSave(altitude, speed, hover.roundToInt())
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AviationCyan,
                    contentColor = CockpitObsidian
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("save_waypoint_changes_button")
            ) {
                Text("Apply Waypoint Parameters", fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
