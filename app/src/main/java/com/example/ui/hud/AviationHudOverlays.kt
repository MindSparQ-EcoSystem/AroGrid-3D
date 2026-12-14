package com.example.ui.hud

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.FlightLand
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.CameraFollowMode
import com.example.engine.DroneTelemetry
import com.example.engine.FlightState
import com.example.engine.GeodeticMath
import com.example.engine.WaypointDraft
import com.example.ui.theme.AlertRed
import com.example.ui.theme.AlertRedContainer
import com.example.ui.theme.AviationCyan
import com.example.ui.theme.AviationCyanContainer
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.CautionAmberContainer
import com.example.ui.theme.CockpitObsidian
import com.example.ui.theme.HudBorderSubtle
import com.example.ui.theme.HudSurfaceGlass
import com.example.ui.theme.TelemetryEmerald
import com.example.ui.theme.TelemetryEmeraldContainer
import com.example.ui.theme.TextPrimaryLight
import com.example.ui.theme.TextSecondaryMuted
import com.example.viewmodel.FlightUiState
import kotlin.math.roundToInt

@Composable
fun TopTelemetryHudBar(
    telemetry: DroneTelemetry,
    uiState: FlightUiState,
    isOnline: Boolean,
    onOfflineBadgeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isOfflineRender = uiState.isUsingOfflineTiles || !isOnline || !uiState.hasValidGoogleMapsKey
    val modeColor = when (telemetry.flightState) {
        FlightState.DISARMED -> TextSecondaryMuted
        FlightState.ARMED, FlightState.HOVER, FlightState.MANUAL -> TelemetryEmerald
        FlightState.TAKING_OFF, FlightState.AUTO_MISSION -> AviationCyan
        FlightState.RTH, FlightState.LANDING -> CautionAmber
    }
    val batteryColor = when {
        telemetry.batteryPercent <= 18f -> AlertRed
        telemetry.batteryPercent <= 35f -> CautionAmber
        else -> TelemetryEmerald
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            color = HudSurfaceGlass,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HudBorderSubtle),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Row 1: Flight Mode + Online/Offline Chip + GPS + Battery
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(modeColor)
                        )
                        Text(
                            text = telemetry.flightState.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = modeColor,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Online / Offline Engine Pill (tappable to toggle Offline Mode)
                    Surface(
                        color = if (isOfflineRender) CautionAmberContainer else AviationCyanContainer,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(
                            1.dp,
                            if (isOfflineRender) CautionAmber.copy(alpha = 0.6f) else AviationCyan.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .testTag("toggle_offline_mode_pill")
                            .clickable(onClick = onOfflineBadgeClick)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (isOfflineRender) Icons.Default.CloudOff else Icons.Default.Wifi,
                                contentDescription = "Toggle offline map mode",
                                tint = if (isOfflineRender) CautionAmber else AviationCyan,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = when {
                                    uiState.forceOfflineMode -> "OFFLINE CACHE"
                                    !isOnline -> "NO NET · OFFLINE"
                                    !uiState.hasValidGoogleMapsKey -> "3D TILES · ${uiState.offlineTileStyle.displayName.uppercase()}"
                                    else -> "GOOGLE 3D · ${uiState.mapLayer.label.uppercase()}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isOfflineRender) CautionAmber else AviationCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.SatelliteAlt,
                                contentDescription = "GPS Satellites",
                                tint = AviationCyan,
                                modifier = Modifier.size(13.dp)
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                text = "${telemetry.gpsSatellites}",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimaryLight
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.BatteryChargingFull,
                                contentDescription = "Battery level",
                                tint = batteryColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "${telemetry.batteryPercent.roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = batteryColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Row 2: Live Tabular Telemetry Strip (ALT, SPD, V/S, DIST, HDG)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TelemetryMetric("ALT", "%.1fm".format(telemetry.altitudeMeters), AviationCyan)
                    TelemetryMetric("SPD", "%.1fm/s".format(telemetry.groundSpeedMs), TextPrimaryLight)
                    TelemetryMetric("V/S", "%+.1f".format(telemetry.velocityUp), TextSecondaryMuted)
                    TelemetryMetric("HOME", "${telemetry.distanceFromHomeMeters.roundToInt()}m", TelemetryEmerald)
                    TelemetryMetric("HDG", "%03d°".format(telemetry.yawDeg.roundToInt() % 360), CautionAmber)
                }
            }
        }

        // Compass Heading Tape
        CompassHeadingTape(
            headingDeg = telemetry.yawDeg,
            homeBearingDeg = telemetry.bearingToHomeDeg,
            modifier = Modifier
                .fillMaxWidth(0.72f)
                .align(Alignment.CenterHorizontally)
        )
    }
}

@Composable
private fun TelemetryMetric(label: String, value: String, valueColor: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondaryMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = valueColor,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun CompassHeadingTape(
    headingDeg: Float,
    homeBearingDeg: Float,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudSurfaceGlass.copy(alpha = 0.78f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HudBorderSubtle.copy(alpha = 0.7f)),
        modifier = modifier.height(26.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(26.dp)) {
            val centerX = size.width / 2f
            val pxPerDeg = size.width / 120f // 120° FOV on tape

            val textPaint = android.graphics.Paint().apply {
                color = android.graphics.Color.parseColor("#B6C8DF")
                textSize = 9.5f * density
                textAlign = android.graphics.Paint.Align.CENTER
                isAntiAlias = true
                isFakeBoldText = true
            }

            val baseDeg = ((headingDeg / 15f).roundToInt() * 15)
            for (offsetDeg in -75..75 step 15) {
                val tickDeg = ((baseDeg + offsetDeg) % 360 + 360) % 360
                val delta = GeodeticMath.shortestAngleDeltaDeg(headingDeg, tickDeg.toFloat())
                val x = centerX + delta * pxPerDeg
                if (x in 12f..(size.width - 12f)) {
                    val cardinal = when (tickDeg) {
                        0 -> "N"
                        45 -> "NE"
                        90 -> "E"
                        135 -> "SE"
                        180 -> "S"
                        225 -> "SW"
                        270 -> "W"
                        315 -> "NW"
                        else -> null
                    }
                    drawLine(
                        color = if (cardinal != null) AviationCyan else HudBorderSubtle,
                        start = Offset(x, size.height - 6.dp.toPx()),
                        end = Offset(x, size.height),
                        strokeWidth = if (cardinal != null) 1.5.dp.toPx() else 1.dp.toPx()
                    )
                    if (cardinal != null) {
                        drawContext.canvas.nativeCanvas.drawText(cardinal, x, 13.dp.toPx(), textPaint)
                    }
                }
            }

            // Home Bearing Diamond Marker
            val homeDelta = GeodeticMath.shortestAngleDeltaDeg(headingDeg, homeBearingDeg)
            val hx = (centerX + homeDelta * pxPerDeg).coerceIn(10f, size.width - 10f)
            drawCircle(
                color = TelemetryEmerald,
                radius = 3.2.dp.toPx(),
                center = Offset(hx, size.height - 4.dp.toPx())
            )

            // Center lubber needle
            drawLine(
                color = CautionAmber,
                start = Offset(centerX, 0f),
                end = Offset(centerX, 7.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Compact Live Aviation Attitude Indicator (Artificial Horizon showing Pitch & Roll in real time).
 */
@Composable
fun AttitudeIndicatorBadge(
    pitchDeg: Float,
    rollDeg: Float,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudSurfaceGlass,
        shape = CircleShape,
        border = BorderStroke(1.2.dp, HudBorderSubtle),
        modifier = modifier.size(64.dp)
    ) {
        Canvas(modifier = Modifier.size(64.dp)) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension / 2f - 5.dp.toPx()

            rotate(degrees = -rollDeg, pivot = c) {
                val pitchShiftY = (pitchDeg / 25f) * (r * 0.65f)
                // Horizon line
                drawLine(
                    color = AviationCyan,
                    start = Offset(c.x - r * 0.85f, c.y + pitchShiftY),
                    end = Offset(c.x + r * 0.85f, c.y + pitchShiftY),
                    strokeWidth = 1.6.dp.toPx()
                )
                // +10° / -10° pitch ladder ticks
                drawLine(
                    color = TelemetryEmerald.copy(alpha = 0.65f),
                    start = Offset(c.x - r * 0.35f, c.y + pitchShiftY - r * 0.32f),
                    end = Offset(c.x + r * 0.35f, c.y + pitchShiftY - r * 0.32f),
                    strokeWidth = 1.dp.toPx()
                )
                drawLine(
                    color = CautionAmber.copy(alpha = 0.65f),
                    start = Offset(c.x - r * 0.35f, c.y + pitchShiftY + r * 0.32f),
                    end = Offset(c.x + r * 0.35f, c.y + pitchShiftY + r * 0.32f),
                    strokeWidth = 1.dp.toPx()
                )
            }

            // Fixed aircraft wings reticle in center
            drawLine(
                color = CautionAmber,
                start = Offset(c.x - 10.dp.toPx(), c.y),
                end = Offset(c.x - 3.dp.toPx(), c.y),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                color = CautionAmber,
                start = Offset(c.x + 3.dp.toPx(), c.y),
                end = Offset(c.x + 10.dp.toPx(), c.y),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(color = CautionAmber, radius = 2.dp.toPx(), center = c)
            drawCircle(
                color = HudBorderSubtle,
                radius = r,
                center = c,
                style = Stroke(width = 1.dp.toPx())
            )
        }
    }
}

@Composable
fun RightFlightActionRail(
    telemetry: DroneTelemetry,
    uiState: FlightUiState,
    onTakeoffLand: () -> Unit,
    onRth: () -> Unit,
    onCycleCamera: () -> Unit,
    onCycleMapLayer: () -> Unit,
    onTogglePlanMode: () -> Unit,
    onOpenMissions: () -> Unit,
    onOpenOfflineMaps: () -> Unit,
    onOpenSettings: () -> Unit,
    onRequestGpsHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isAirborne = telemetry.flightState.isAirborne

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.End
    ) {
        // Primary Takeoff / Land Action Button
        HudActionButton(
            icon = if (isAirborne) Icons.Default.FlightLand else Icons.Default.FlightTakeoff,
            label = if (isAirborne) "LAND" else "TAKEOFF",
            accent = if (isAirborne) CautionAmber else TelemetryEmerald,
            highlighted = true,
            testTagName = "takeoff_land_button",
            contentDesc = "Arm and takeoff or land drone",
            onClick = onTakeoffLand
        )

        // Return to Home (RTH)
        HudActionButton(
            icon = Icons.Default.Home,
            label = "RTH",
            accent = if (telemetry.flightState == FlightState.RTH) CautionAmber else TextPrimaryLight,
            highlighted = telemetry.flightState == FlightState.RTH,
            testTagName = "rth_button",
            contentDesc = "Return drone to home point",
            onClick = onRth
        )

        // 3D Camera Perspective Toggle
        HudActionButton(
            icon = Icons.Default.Videocam,
            label = when (uiState.cameraMode) {
                CameraFollowMode.CHASE_3D -> "CHASE"
                CameraFollowMode.ORBIT_3D -> "ORBIT"
                CameraFollowMode.TOP_DOWN -> "TOP"
            },
            accent = AviationCyan,
            highlighted = false,
            testTagName = "camera_mode_button",
            contentDesc = "Switch 3D camera mode",
            onClick = onCycleCamera
        )

        // Map Layer / Offline Tile Style Cycle
        HudActionButton(
            icon = Icons.Default.Layers,
            label = "LAYER",
            accent = TextPrimaryLight,
            highlighted = false,
            testTagName = "map_layer_button",
            contentDesc = "Switch map layer or tile style",
            onClick = onCycleMapLayer
        )

        // Waypoint Mission Planning Mode Toggle
        HudActionButton(
            icon = Icons.Default.Route,
            label = "PLAN",
            accent = if (uiState.isMissionPlanningMode) CautionAmber else TextPrimaryLight,
            highlighted = uiState.isMissionPlanningMode,
            testTagName = "waypoint_plan_button",
            contentDesc = "Toggle waypoint mission planning mode",
            onClick = onTogglePlanMode
        )

        // Saved Missions & Flight Logs
        HudActionButton(
            icon = Icons.Outlined.FolderCopy,
            label = "MISSIONS",
            accent = TextPrimaryLight,
            highlighted = false,
            testTagName = "missions_sheet_button",
            contentDesc = "Open saved missions and flight logs",
            onClick = onOpenMissions
        )

        // Offline Maps Cache Manager
        HudActionButton(
            icon = Icons.Default.DownloadForOffline,
            label = "OFFLINE",
            accent = AviationCyan,
            highlighted = false,
            testTagName = "offline_maps_button",
            contentDesc = "Open offline map region cache manager",
            onClick = onOpenOfflineMaps
        )

        // GPS Home + Flight Physics Settings compact row
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HudCompactIconButton(
                icon = Icons.Default.GpsFixed,
                tint = TelemetryEmerald,
                testTagName = "gps_home_button",
                contentDesc = "Set home point to current GPS location",
                onClick = onRequestGpsHome
            )
            HudCompactIconButton(
                icon = Icons.Default.Tune,
                tint = TextPrimaryLight,
                testTagName = "settings_button",
                contentDesc = "Open flight physics and safety settings",
                onClick = onOpenSettings
            )
        }
    }
}

@Composable
private fun HudActionButton(
    icon: ImageVector,
    label: String,
    accent: Color,
    highlighted: Boolean,
    testTagName: String,
    contentDesc: String,
    onClick: () -> Unit
) {
    Surface(
        color = if (highlighted) accent.copy(alpha = 0.22f) else HudSurfaceGlass,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (highlighted) accent else HudBorderSubtle),
        modifier = Modifier
            .sizeIn(minWidth = 56.dp, minHeight = 48.dp)
            .testTag(testTagName)
            .semantics { contentDescription = contentDesc }
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun HudCompactIconButton(
    icon: ImageVector,
    tint: Color,
    testTagName: String,
    contentDesc: String,
    onClick: () -> Unit
) {
    Surface(
        color = HudSurfaceGlass,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, HudBorderSubtle),
        modifier = Modifier
            .size(48.dp)
            .testTag(testTagName)
            .semantics { contentDescription = contentDesc }
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun WaypointPlanningBar(
    waypoints: List<WaypointDraft>,
    totalDistanceMeters: Double,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onSaveMission: () -> Unit,
    onExecuteMission: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudSurfaceGlass,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.2.dp, CautionAmber.copy(alpha = 0.75f)),
        modifier = modifier.fillMaxWidth()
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
                Column {
                    Text(
                        text = "WAYPOINT MISSION PLANNER",
                        style = MaterialTheme.typography.labelMedium,
                        color = CautionAmber,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (waypoints.isEmpty()) "Tap anywhere on map to place waypoints"
                        else "${waypoints.size} WPs · ${totalDistanceMeters.roundToInt()}m · Tap pin to edit",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryMuted
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PlanActionChip(
                    icon = Icons.AutoMirrored.Filled.Undo,
                    label = "Undo",
                    accent = TextPrimaryLight,
                    enabled = waypoints.isNotEmpty(),
                    testTagName = "wp_undo_button",
                    onClick = onUndo,
                    modifier = Modifier.weight(1f)
                )
                PlanActionChip(
                    icon = Icons.Default.DeleteSweep,
                    label = "Clear",
                    accent = AlertRed,
                    enabled = waypoints.isNotEmpty(),
                    testTagName = "wp_clear_button",
                    onClick = onClear,
                    modifier = Modifier.weight(1f)
                )
                PlanActionChip(
                    icon = Icons.Default.Save,
                    label = "Save",
                    accent = AviationCyan,
                    enabled = waypoints.isNotEmpty(),
                    testTagName = "wp_save_button",
                    onClick = onSaveMission,
                    modifier = Modifier.weight(1f)
                )
                PlanActionChip(
                    icon = Icons.Default.PlayArrow,
                    label = "Fly",
                    accent = TelemetryEmerald,
                    enabled = waypoints.isNotEmpty(),
                    testTagName = "wp_execute_button",
                    onClick = onExecuteMission,
                    modifier = Modifier.weight(1.1f)
                )
            }
        }
    }
}

@Composable
private fun PlanActionChip(
    icon: ImageVector,
    label: String,
    accent: Color,
    enabled: Boolean,
    testTagName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (enabled) accent.copy(alpha = 0.16f) else CockpitObsidian.copy(alpha = 0.45f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (enabled) accent.copy(alpha = 0.7f) else HudBorderSubtle),
        modifier = modifier
            .height(48.dp)
            .testTag(testTagName)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (enabled) accent else TextSecondaryMuted.copy(alpha = 0.5f),
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (enabled) accent else TextSecondaryMuted.copy(alpha = 0.5f),
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
fun SafetyAndStatusBanners(
    telemetry: DroneTelemetry,
    statusMessage: String?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        AnimatedVisibility(
            visible = telemetry.geofenceWarning,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            AlertBannerPill(
                text = "GEOFENCE LIMIT REACHED",
                bgColor = AlertRedContainer,
                accentColor = AlertRed
            )
        }
        AnimatedVisibility(
            visible = telemetry.lowBatteryRthTriggered && telemetry.flightState == FlightState.RTH,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            AlertBannerPill(
                text = "LOW BATTERY — AUTO RTH ACTIVE",
                bgColor = CautionAmberContainer,
                accentColor = CautionAmber
            )
        }
        AnimatedVisibility(
            visible = statusMessage != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            statusMessage?.let { msg ->
                Surface(
                    color = HudSurfaceGlass,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, AviationCyan.copy(alpha = 0.65f))
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimaryLight,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AlertBannerPill(text: String, bgColor: Color, accentColor: Color) {
    Surface(
        color = bgColor,
        shape = RoundedCornerShape(50),
        border = BorderStroke(1.dp, accentColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = accentColor,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
