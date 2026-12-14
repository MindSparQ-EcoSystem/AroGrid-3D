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
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.engine.FlightSettings
import com.example.engine.MissionFinishAction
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
fun FlightSettingsSheet(
    settings: FlightSettings,
    hasValidGoogleMapsKey: Boolean,
    onUpdateSettings: ((FlightSettings) -> FlightSettings) -> Unit,
    onSwapBattery: () -> Unit,
    onEmergencyStop: () -> Unit,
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
                text = "Flight Physics & Safety Limits",
                style = MaterialTheme.typography.headlineSmall,
                color = TextPrimaryLight
            )

            // Google Maps API Key Status Info
            Surface(
                color = HudSurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (hasValidGoogleMapsKey) TelemetryEmerald else CautionAmber),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = if (hasValidGoogleMapsKey) "Google Maps 3D Engine Active" else "3D Offline Tile Engine Active",
                        style = MaterialTheme.typography.titleSmall,
                        color = if (hasValidGoogleMapsKey) TelemetryEmerald else CautionAmber
                    )
                    Text(
                        text = if (hasValidGoogleMapsKey) {
                            "Live Google Maps Satellite/Hybrid/3D Buildings enabled. Cached local tiles automatically activate in Offline Mode."
                        } else {
                            "Running built-in 3D Perspective Tile Engine + local cache. To enable Google Maps Satellite/Hybrid 3D Buildings, add MAPS_API_KEY in AI Studio Secrets."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryMuted
                    )
                }
            }

            // Max Altitude Ceiling
            SettingSliderRow(
                label = "Max Altitude Ceiling (AGL)",
                valueText = "${settings.maxAltitudeMeters.roundToInt()} m",
                value = settings.maxAltitudeMeters,
                range = 30f..120f,
                onChange = { v -> onUpdateSettings { it.copy(maxAltitudeMeters = v) } }
            )

            // Max Horizontal Cruise Speed
            SettingSliderRow(
                label = "Max Horizontal Speed",
                valueText = "${"%.1f".format(settings.maxHorizontalSpeedMs)} m/s",
                value = settings.maxHorizontalSpeedMs,
                range = 6f..22f,
                onChange = { v -> onUpdateSettings { it.copy(maxHorizontalSpeedMs = v) } }
            )

            // Geofence Radius
            SettingSliderRow(
                label = "Geofence Safety Radius",
                valueText = "${settings.geofenceRadiusMeters.roundToInt()} m",
                value = settings.geofenceRadiusMeters,
                range = 150f..2000f,
                onChange = { v -> onUpdateSettings { it.copy(geofenceRadiusMeters = v) } }
            )

            // RTH Altitude
            SettingSliderRow(
                label = "Return-to-Home Altitude",
                valueText = "${settings.rthAltitudeMeters.roundToInt()} m",
                value = settings.rthAltitudeMeters,
                range = 20f..100f,
                onChange = { v -> onUpdateSettings { it.copy(rthAltitudeMeters = v) } }
            )

            // Wind Simulation Speed
            SettingSliderRow(
                label = "Simulated Wind Speed",
                valueText = "${"%.1f".format(settings.windSpeedMs)} m/s",
                value = settings.windSpeedMs,
                range = 0f..12f,
                onChange = { v -> onUpdateSettings { it.copy(windSpeedMs = v) } }
            )

            // Mission Finish Action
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

            // Battery Swap + Emergency Motor Cut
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
