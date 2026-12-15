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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import com.example.engine.FlightSettings
import com.example.engine.FlightSpeedMode
import com.example.engine.MissionFinishAction
import com.example.ui.theme.AlertRed
import com.example.ui.theme.AviationCyan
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
fun FlightSettingsSheet(
    settings: FlightSettings,
    onUpdateSettings: ((FlightSettings) -> FlightSettings) -> Unit,
    onSelectSpeedMode: (FlightSpeedMode) -> Unit,
    onSwapBattery: () -> Unit,
    onEmergencyStop: () -> Unit,
    onOpenAbout: () -> Unit,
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "3D Terrain & Flight Safety",
                style = MaterialTheme.typography.headlineSmall,
                color = TextPrimaryLight
            )

            // 100% Open-Source / NPR 0 Stack Status Card
            Surface(
                color = HudSurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, TelemetryEmerald),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "100% Open-Source FOSS Stack (NPR 0)",
                        style = MaterialTheme.typography.titleSmall,
                        color = TelemetryEmerald
                    )
                    Text(
                        text = "MapLibre Native OpenGL · OpenFreeMap (OSM) · Copernicus DEM · Local PMTiles/MBTiles · Native Android GPS. Zero Google Billing or paid API keys.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryMuted
                    )
                }
            }

            // Terrain-Following Autopilot Toggle
            Surface(
                color = HudSurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, HudBorderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "DEM Terrain-Following Altitude",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimaryLight
                        )
                        Text(
                            text = "Maintains constant AGL clearance over hills & valleys",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondaryMuted
                        )
                    }
                    Switch(
                        checked = settings.terrainFollowingEnabled,
                        onCheckedChange = { enabled ->
                            onUpdateSettings { it.copy(terrainFollowingEnabled = enabled) }
                        },
                        modifier = Modifier.testTag("settings_terrain_follow_switch")
                    )
                }
            }

            SettingSliderRow(
                label = "3D Terrain Relief Exaggeration",
                valueText = "${"%.1f".format(settings.terrainExaggeration)}x",
                value = settings.terrainExaggeration,
                range = 1.0f..3.0f,
                onChange = { v -> onUpdateSettings { it.copy(terrainExaggeration = v) } }
            )

            SettingSliderRow(
                label = "Min Terrain Clearance Warning",
                valueText = "${settings.minTerrainClearanceMeters.roundToInt()} m AGL",
                value = settings.minTerrainClearanceMeters,
                range = 8f..40f,
                onChange = { v -> onUpdateSettings { it.copy(minTerrainClearanceMeters = v) } }
            )

            SettingSliderRow(
                label = "Max Altitude Ceiling (AGL)",
                valueText = "${settings.maxAltitudeMeters.roundToInt()} m",
                value = settings.maxAltitudeMeters,
                range = 50f..2500f,
                onChange = { v -> onUpdateSettings { it.copy(maxAltitudeMeters = v) } }
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Flight Speed & Control Mode",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimaryLight
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FlightSpeedMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.speedMode == mode,
                            onClick = { onSelectSpeedMode(mode) },
                            label = {
                                Text(
                                    "${mode.label} (${mode.horizontalSpeedMs.toInt()}m/s)",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            SettingSliderRow(
                label = "Max Horizontal Speed",
                valueText = "${"%.1f".format(settings.maxHorizontalSpeedMs)} m/s",
                value = settings.maxHorizontalSpeedMs,
                range = 10f..240f,
                onChange = { v -> onUpdateSettings { it.copy(maxHorizontalSpeedMs = v) } }
            )

            SettingSliderRow(
                label = "Geofence Safety Radius",
                valueText = "${settings.geofenceRadiusMeters.roundToInt()} m",
                value = settings.geofenceRadiusMeters,
                range = 500f..25000f,
                onChange = { v -> onUpdateSettings { it.copy(geofenceRadiusMeters = v) } }
            )

            SettingSliderRow(
                label = "Return-to-Home Altitude",
                valueText = "${settings.rthAltitudeMeters.roundToInt()} m AGL",
                value = settings.rthAltitudeMeters,
                range = 20f..100f,
                onChange = { v -> onUpdateSettings { it.copy(rthAltitudeMeters = v) } }
            )

            SettingSliderRow(
                label = "Simulated Wind Speed",
                valueText = "${"%.1f".format(settings.windSpeedMs)} m/s",
                value = settings.windSpeedMs,
                range = 0f..12f,
                onChange = { v -> onUpdateSettings { it.copy(windSpeedMs = v) } }
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Mission Completion Action",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimaryLight
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MissionFinishAction.entries.forEach { action ->
                        FilterChip(
                            selected = settings.missionFinishAction == action,
                            onClick = { onUpdateSettings { it.copy(missionFinishAction = action) } },
                            label = { Text(action.id, style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        onSwapBattery()
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = TelemetryEmerald,
                        contentColor = CockpitObsidian
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("swap_battery_button")
                ) {
                    Icon(Icons.Default.BatteryChargingFull, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Swap Battery", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = {
                        onEmergencyStop()
                        onDismiss()
                    },
                    border = BorderStroke(1.dp, AlertRed),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = AlertRed),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("emergency_stop_button")
                ) {
                    Icon(Icons.Default.PowerSettingsNew, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Motor Cut", fontWeight = FontWeight.Bold)
                }
            }

            OutlinedButton(
                onClick = {
                    onDismiss()
                    onOpenAbout()
                },
                border = BorderStroke(1.dp, AviationCyan.copy(alpha = 0.65f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = AviationCyan),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp)
            ) {
                Text("About MindSparQ Education & Technology", fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SettingSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium, color = TextPrimaryLight)
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = AviationCyan,
                fontWeight = FontWeight.Bold
            )
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}
