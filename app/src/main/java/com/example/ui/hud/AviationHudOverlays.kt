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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.FlightLand
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.TripOrigin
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.TerrainProfileSample
import com.example.engine.CameraFollowMode
import com.example.engine.DroneTelemetry
import com.example.engine.FlightState
import com.example.engine.MapStyleMode
import com.example.location.MobileGpsState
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
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

@Composable
fun TopTelemetryHudBar(
    telemetry: DroneTelemetry,
    uiState: FlightUiState,
    isOnline: Boolean,
    onOfflineBadgeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isOfflineRender = uiState.isOfflineActive || !isOnline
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

                    // Open-Source MapLibre / Offline Package Mode Toggle Pill
                    Surface(
                        color = if (isOfflineRender) CautionAmberContainer else AviationCyanContainer,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(
                            1.dp,
                            if (isOfflineRender) CautionAmber.copy(alpha = 0.65f) else AviationCyan.copy(alpha = 0.55f)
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
                                contentDescription = "Toggle offline package mode",
                                tint = if (isOfflineRender) CautionAmber else AviationCyan,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = when {
                                    isOfflineRender && uiState.activeOfflineRegion != null ->
                                        "OFFLINE · ${uiState.activeOfflineRegion.name.take(14).uppercase()}"
                                    isOfflineRender && uiState.activeOfflinePackage != null ->
                                        "OFFLINE · ${uiState.activeOfflinePackage.format}"
                                    isOfflineRender -> "OFFLINE · 3D DEM"
                                    uiState.cameraMode == CameraFollowMode.LIVE_3D &&
                                        (uiState.mapStyle == MapStyleMode.MAPLIBRE_TERRAIN_DEM ||
                                            uiState.mapStyle == MapStyleMode.MAPLIBRE_LIBERTY) -> "OPENFREEMAP · LIVE 3D"
                                    else -> "MAPLIBRE · ${uiState.mapStyle.label.uppercase()}"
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

                // Live Telemetry Strip: AGL, MSL, DEM GND, SPD, HOME, HDG
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TelemetryMetric(
                        label = "AGL",
                        value = "%.1fm".format(telemetry.altitudeMeters),
                        valueColor = if (telemetry.terrainClearanceWarning) AlertRed else AviationCyan
                    )
                    TelemetryMetric(
                        label = "MSL",
                        value = "${telemetry.altitudeMsl.roundToInt()}m",
                        valueColor = TextPrimaryLight
                    )
                    TelemetryMetric(
                        label = "DEM",
                        value = "${telemetry.groundElevationMsl.roundToInt()}m",
                        valueColor = TelemetryEmerald
                    )
                    TelemetryMetric(
                        label = "SPD",
                        value = "%.1fm/s".format(telemetry.groundSpeedMs),
                        valueColor = TextPrimaryLight
                    )
                    TelemetryMetric(
                        label = "HOME",
                        value = "${telemetry.distanceFromHomeMeters.roundToInt()}m",
                        valueColor = CautionAmber
                    )
                }
            }
        }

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
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = TextSecondaryMuted)
        Text(text = value, style = MaterialTheme.typography.labelMedium, color = valueColor, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun CompassHeadingTape(
    headingDeg: Float,
    homeBearingDeg: Float,
    modifier: Modifier = Modifier
) {
    val densityPx = LocalDensity.current.density
    val textPaint = remember(densityPx) {
        android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#B6C8DF")
            textSize = 9.5f * densityPx
            textAlign = android.graphics.Paint.Align.CENTER
            isAntiAlias = true
            isFakeBoldText = true
        }
    }

    Surface(
        color = HudSurfaceGlass.copy(alpha = 0.78f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HudBorderSubtle.copy(alpha = 0.7f)),
        modifier = modifier.height(26.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(26.dp)) {
            val centerX = size.width / 2f
            val pxPerDeg = size.width / 120f

            val baseDeg = ((headingDeg / 15f).roundToInt() * 15)
            for (offsetDeg in -75..75 step 15) {
                val tickDeg = ((baseDeg + offsetDeg) % 360 + 360) % 360
                val delta = GeodeticMath.shortestAngleDeltaDeg(headingDeg, tickDeg.toFloat())
                val x = centerX + delta * pxPerDeg
                if (x in 12f..(size.width - 12f)) {
                    val cardinal = when (tickDeg) {
                        0 -> "N"; 45 -> "NE"; 90 -> "E"; 135 -> "SE"
                        180 -> "S"; 225 -> "SW"; 270 -> "W"; 315 -> "NW"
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

            val homeDelta = GeodeticMath.shortestAngleDeltaDeg(headingDeg, homeBearingDeg)
            val hx = (centerX + homeDelta * pxPerDeg).coerceIn(10f, size.width - 10f)
            drawCircle(color = TelemetryEmerald, radius = 3.2.dp.toPx(), center = Offset(hx, size.height - 4.dp.toPx()))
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
                drawLine(
                    color = AviationCyan,
                    start = Offset(c.x - r * 0.85f, c.y + pitchShiftY),
                    end = Offset(c.x + r * 0.85f, c.y + pitchShiftY),
                    strokeWidth = 1.6.dp.toPx()
                )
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
            drawCircle(color = HudBorderSubtle, radius = r, center = c, style = Stroke(width = 1.dp.toPx()))
        }
    }
}

@Composable
fun LeftCameraAndSpeedRail(
    uiState: FlightUiState,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onCyclePitch: () -> Unit,
    onCycleSpeedMode: () -> Unit,
    onToggleBoost: () -> Unit,
    horizontal: Boolean = false,
    modifier: Modifier = Modifier
) {
    val speedColor = when (uiState.settings.speedMode.label) {
        "HYPER" -> AlertRed
        "TURBO" -> CautionAmber
        "CINE" -> AviationCyan
        else -> TelemetryEmerald
    }
    val boostColor = if (uiState.isBoostActive) CautionAmber else TextSecondaryMuted

    val cameraSurface: @Composable () -> Unit = {
        Surface(
            color = HudSurfaceGlass,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, HudBorderSubtle)
        ) {
            if (horizontal) {
                Row(
                    modifier = Modifier.padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onZoomIn)
                    ) { Icon(Icons.Default.Add, contentDescription = "Camera closer", tint = AviationCyan, modifier = Modifier.size(17.dp)) }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onZoomOut)
                    ) { Icon(Icons.Default.Remove, contentDescription = "Camera farther", tint = AviationCyan, modifier = Modifier.size(17.dp)) }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .sizeIn(minWidth = 38.dp, minHeight = 32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CockpitObsidian.copy(alpha = 0.55f))
                            .clickable(onClick = onCyclePitch)
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Text("${uiState.cameraPitchDeg.roundToInt()}°", style = MaterialTheme.typography.labelSmall, color = TextPrimaryLight, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Column(
                    modifier = Modifier.padding(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onZoomIn)
                    ) { Icon(Icons.Default.Add, contentDescription = "Camera closer", tint = AviationCyan, modifier = Modifier.size(18.dp)) }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(38.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onZoomOut)
                    ) { Icon(Icons.Default.Remove, contentDescription = "Camera farther", tint = AviationCyan, modifier = Modifier.size(18.dp)) }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .sizeIn(minWidth = 42.dp, minHeight = 34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(CockpitObsidian.copy(alpha = 0.55f))
                            .clickable(onClick = onCyclePitch)
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Text("${uiState.cameraPitchDeg.roundToInt()}°", style = MaterialTheme.typography.labelSmall, color = TextPrimaryLight, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    val speedSurface: @Composable () -> Unit = {
        Surface(
            color = speedColor.copy(alpha = 0.16f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, speedColor.copy(alpha = 0.75f)),
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 42.dp)
                .testTag("speed_mode_pill")
                .clickable(onClick = onCycleSpeedMode)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.Speed, contentDescription = "Flight speed mode", tint = speedColor, modifier = Modifier.size(15.dp))
                Text(uiState.settings.speedMode.label, style = MaterialTheme.typography.labelSmall, color = speedColor, fontWeight = FontWeight.Bold)
            }
        }
    }

    val boostSurface: @Composable () -> Unit = {
        Surface(
            color = if (uiState.isBoostActive) CautionAmber.copy(alpha = 0.28f) else HudSurfaceGlass,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, if (uiState.isBoostActive) CautionAmber else HudBorderSubtle),
            modifier = Modifier
                .sizeIn(minWidth = 48.dp, minHeight = 42.dp)
                .testTag("boost_mode_pill")
                .clickable(onClick = onToggleBoost)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(Icons.Default.Bolt, contentDescription = "Toggle speed boost", tint = boostColor, modifier = Modifier.size(16.dp))
                Text(if (uiState.isBoostActive) "BOOST" else "1.8x", style = MaterialTheme.typography.labelSmall, color = boostColor, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (horizontal) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            cameraSurface()
            speedSurface()
            boostSurface()
        }
    } else {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = Alignment.Start
        ) {
            cameraSurface()
            speedSurface()
            boostSurface()
        }
    }
}

@Composable
fun RightFlightActionRail(
    telemetry: DroneTelemetry,
    uiState: FlightUiState,
    mobileGps: MobileGpsState,
    onTakeoffLand: () -> Unit,
    onRth: () -> Unit,
    onCycleCamera: () -> Unit,
    onActivateLive3D: () -> Unit,
    onCycleMapStyle: () -> Unit,
    onToggleRings: () -> Unit,
    onToggleCheckpointGame: () -> Unit,
    onToggleLiveTracking: () -> Unit,
    onTogglePlanMode: () -> Unit,
    onOpenMissions: () -> Unit,
    onOpenOfflinePackages: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onRequestGpsHome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isAirborne = telemetry.flightState.isAirborne

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.End
    ) {
        HudActionButton(
            icon = if (isAirborne) Icons.Default.FlightLand else Icons.Default.FlightTakeoff,
            label = if (isAirborne) "LAND" else "TAKEOFF",
            accent = if (isAirborne) CautionAmber else TelemetryEmerald,
            highlighted = true,
            testTagName = "takeoff_land_button",
            contentDesc = "Arm and takeoff or land drone",
            onClick = onTakeoffLand
        )

        HudActionButton(
            icon = Icons.Default.Home,
            label = "RTH",
            accent = if (telemetry.flightState == FlightState.RTH) CautionAmber else TextPrimaryLight,
            highlighted = telemetry.flightState == FlightState.RTH,
            testTagName = "rth_button",
            contentDesc = "Return drone to home point",
            onClick = onRth
        )

        HudActionButton(
            icon = Icons.Default.Videocam,
            label = uiState.cameraMode.shortLabel,
            accent = AviationCyan,
            highlighted = false,
            testTagName = "camera_mode_button",
            contentDesc = "Switch 3D camera mode",
            onClick = onCycleCamera
        )

        HudActionButton(
            icon = Icons.Default.Explore,
            label = "LIVE 3D",
            accent = TelemetryEmerald,
            highlighted = uiState.cameraMode == CameraFollowMode.LIVE_3D &&
                (uiState.mapStyle == MapStyleMode.MAPLIBRE_TERRAIN_DEM ||
                    uiState.mapStyle == MapStyleMode.MAPLIBRE_LIBERTY),
            testTagName = "live_3d_mode_button",
            contentDesc = "Open free open-source online map and live 3D follow mode",
            onClick = onActivateLive3D
        )

        HudActionButton(
            icon = Icons.Default.Layers,
            label = "STYLE",
            accent = TextPrimaryLight,
            highlighted = false,
            testTagName = "map_style_button",
            contentDesc = "Switch MapLibre vector or DEM style",
            onClick = onCycleMapStyle
        )

        HudActionButton(
            icon = Icons.Default.TripOrigin,
            label = "RINGS",
            accent = if (uiState.isRingChallengeActive) TelemetryEmerald else AviationCyan,
            highlighted = uiState.isRingChallengeActive,
            testTagName = "rings_challenge_button",
            contentDesc = "Toggle 3D aerial slalom ring course",
            onClick = onToggleRings
        )

        HudActionButton(
            icon = Icons.Default.Flag,
            label = "CP",
            accent = if (uiState.checkpointGame.isActive) TelemetryEmerald else AviationCyan,
            highlighted = uiState.checkpointGame.isActive,
            testTagName = "checkpoint_game_button",
            contentDesc = "Toggle checkpoint, house-landing and pickup game",
            onClick = onToggleCheckpointGame
        )

        HudActionButton(
            icon = Icons.Default.SatelliteAlt,
            label = if (mobileGps.isTracking) "GPS ON" else "GPS",
            accent = if (mobileGps.isTracking) AviationCyan else TextPrimaryLight,
            highlighted = mobileGps.isTracking,
            testTagName = "live_gps_tracking_button",
            contentDesc = "Toggle continuous live device GPS tracking (phone marker, not drone)",
            onClick = onToggleLiveTracking
        )

        HudActionButton(
            icon = Icons.Default.Route,
            label = "PLAN",
            accent = if (uiState.isMissionPlanningMode) CautionAmber else TextPrimaryLight,
            highlighted = uiState.isMissionPlanningMode,
            testTagName = "waypoint_plan_button",
            contentDesc = "Toggle waypoint mission planning mode",
            onClick = onTogglePlanMode
        )

        HudActionButton(
            icon = Icons.Outlined.FolderCopy,
            label = "MISSIONS",
            accent = TextPrimaryLight,
            highlighted = false,
            testTagName = "missions_sheet_button",
            contentDesc = "Open saved missions and flight logs",
            onClick = onOpenMissions
        )

        HudActionButton(
            icon = Icons.Default.Map,
            label = "OFFLINE",
            accent = AviationCyan,
            highlighted = uiState.isOfflineActive,
            testTagName = "offline_packages_button",
            contentDesc = "Open offline PMTiles and MBTiles package manager",
            onClick = onOpenOfflinePackages
        )

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HudCompactIconButton(
                icon = Icons.Default.Info,
                tint = AviationCyan,
                testTagName = "about_mindsparq_button",
                contentDesc = "About MindSparQ Education & Technology",
                onClick = onOpenAbout
            )
            HudCompactIconButton(
                icon = Icons.Default.GpsFixed,
                tint = TelemetryEmerald,
                testTagName = "gps_home_button",
                contentDesc = "Set home point using Android native GPS",
                onClick = onRequestGpsHome
            )
            HudCompactIconButton(
                icon = Icons.Default.Tune,
                tint = TextPrimaryLight,
                testTagName = "settings_button",
                contentDesc = "Open terrain and flight physics settings",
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
            Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            Spacer(Modifier.height(2.dp))
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.Bold)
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
            Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * Waypoint Mission Planner Bar upgraded with a live Copernicus/Nepal DEM Terrain Elevation Profile
 * & Terrain-Following toggle to validate hill/ridge clearance before takeoff!
 */
@Composable
fun WaypointPlanningBar(
    waypoints: List<WaypointDraft>,
    terrainProfile: List<TerrainProfileSample>,
    terrainFollowingEnabled: Boolean,
    minClearanceMeters: Float,
    hasTerrainRisk: Boolean,
    totalDistanceMeters: Double,
    onToggleTerrainFollow: () -> Unit,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onSaveMission: () -> Unit,
    onExecuteMission: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = HudSurfaceGlass,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.2.dp, if (hasTerrainRisk) AlertRed else CautionAmber.copy(alpha = 0.78f)),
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (hasTerrainRisk) "TERRAIN CLEARANCE WARNING" else "3D TERRAIN MISSION PLANNER",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (hasTerrainRisk) AlertRed else CautionAmber,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (waypoints.isEmpty()) "Tap anywhere on map to place waypoints"
                        else "${waypoints.size} WPs · ${totalDistanceMeters.roundToInt()}m · Tap pin to edit",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryMuted
                    )
                }

                // Terrain-Following Toggle Pill
                Surface(
                    color = if (terrainFollowingEnabled) TelemetryEmeraldContainer else CockpitObsidian.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, if (terrainFollowingEnabled) TelemetryEmerald else HudBorderSubtle),
                    modifier = Modifier
                        .testTag("toggle_terrain_follow_chip")
                        .clickable(onClick = onToggleTerrainFollow)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Terrain,
                            contentDescription = "Toggle terrain-following altitude",
                            tint = if (terrainFollowingEnabled) TelemetryEmerald else TextSecondaryMuted,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (terrainFollowingEnabled) "TERRAIN FOLLOW" else "FIXED ALT",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (terrainFollowingEnabled) TelemetryEmerald else TextSecondaryMuted,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Live Copernicus DEM Elevation Profile Chart (Ground Terrain vs. Planned Flight Path)
            if (terrainProfile.size >= 2) {
                TerrainElevationProfileStrip(
                    samples = terrainProfile,
                    minClearanceMeters = minClearanceMeters,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(62.dp)
                )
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
private fun TerrainElevationProfileStrip(
    samples: List<TerrainProfileSample>,
    minClearanceMeters: Float,
    modifier: Modifier = Modifier
) {
    Surface(
        color = CockpitObsidian.copy(alpha = 0.82f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HudBorderSubtle),
        modifier = modifier
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 8.dp, vertical = 6.dp)) {
            if (samples.size < 2) return@Canvas
            val maxDist = samples.last().distanceMeters.coerceAtLeast(1.0)
            val minElev = samples.minOf { minOf(it.groundElevationMsl, it.plannedAltitudeMsl) } - 12f
            val maxElev = samples.maxOf { maxOf(it.groundElevationMsl, it.plannedAltitudeMsl) } + 18f
            val elevRange = (maxElev - minElev).coerceAtLeast(30f)

            fun toX(dist: Double): Float = ((dist / maxDist) * size.width).toFloat()
            fun toY(msl: Float): Float = size.height - ((msl - minElev) / elevRange) * size.height

            // Filled Terrain Ground Profile Polygon
            val terrainFill = Path().apply {
                moveTo(0f, size.height)
                samples.forEach { s -> lineTo(toX(s.distanceMeters), toY(s.groundElevationMsl)) }
                lineTo(size.width, size.height)
                close()
            }
            drawPath(
                path = terrainFill,
                brush = Brush.verticalGradient(
                    colors = listOf(TelemetryEmerald.copy(alpha = 0.36f), TelemetryEmerald.copy(alpha = 0.05f))
                )
            )

            // Terrain Ground Contour Line
            val terrainLine = Path()
            samples.forEachIndexed { idx, s ->
                val x = toX(s.distanceMeters)
                val y = toY(s.groundElevationMsl)
                if (idx == 0) terrainLine.moveTo(x, y) else terrainLine.lineTo(x, y)
            }
            drawPath(path = terrainLine, color = TelemetryEmerald, style = Stroke(width = 1.6.dp.toPx()))

            // Planned Drone Altitude Line (turns red on segments violating minimum clearance!)
            for (i in 0 until samples.lastIndex) {
                val a = samples[i]
                val b = samples[i + 1]
                val unsafe = a.clearanceAgl < minClearanceMeters || b.clearanceAgl < minClearanceMeters
                drawLine(
                    color = if (unsafe) AlertRed else AviationCyan,
                    start = Offset(toX(a.distanceMeters), toY(a.plannedAltitudeMsl)),
                    end = Offset(toX(b.distanceMeters), toY(b.plannedAltitudeMsl)),
                    strokeWidth = 2.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Waypoint Nodes on Flight Curve
            samples.filter { it.waypointIndex != null }.forEach { wpSample ->
                val x = toX(wpSample.distanceMeters)
                val y = toY(wpSample.plannedAltitudeMsl)
                drawCircle(
                    color = if (wpSample.clearanceAgl < minClearanceMeters) AlertRed else CautionAmber,
                    radius = 3.5.dp.toPx(),
                    center = Offset(x, y)
                )
            }

            // Min / Max MSL Labels
            val labelPaint = android.graphics.Paint().apply {
                color = android.graphics.Color.parseColor("#8FA3BF")
                textSize = 8.5f * density
                isAntiAlias = true
            }
            drawContext.canvas.nativeCanvas.drawText("${maxElev.roundToInt()}m MSL", 2f, 9.dp.toPx(), labelPaint)
            drawContext.canvas.nativeCanvas.drawText("${minElev.roundToInt()}m", 2f, size.height - 2f, labelPaint)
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
    uiState: FlightUiState,
    statusMessage: String?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        AnimatedVisibility(visible = uiState.isRingChallengeActive, enter = fadeIn(), exit = fadeOut()) {
            Surface(
                color = TelemetryEmeraldContainer,
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, TelemetryEmerald)
            ) {
                Text(
                    text = "RINGS ${uiState.activeRingIndex + 1}/${uiState.aerialRings.size} · PTS ${uiState.ringScore} · x${uiState.ringCombo.coerceAtLeast(1)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TelemetryEmerald,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
        AnimatedVisibility(visible = telemetry.terrainClearanceWarning, enter = fadeIn(), exit = fadeOut()) {
            AlertBannerPill(
                text = "LOW TERRAIN CLEARANCE (${telemetry.altitudeMeters.roundToInt()}m AGL)",
                bgColor = AlertRedContainer,
                accentColor = AlertRed
            )
        }
        AnimatedVisibility(visible = telemetry.geofenceWarning, enter = fadeIn(), exit = fadeOut()) {
            AlertBannerPill(
                text = "GEOFENCE LIMIT REACHED",
                bgColor = AlertRedContainer,
                accentColor = AlertRed
            )
        }
        AnimatedVisibility(visible = telemetry.outsideOfflineBoundsWarning, enter = fadeIn(), exit = fadeOut()) {
            AlertBannerPill(
                text = "OUTSIDE DOWNLOADED OFFLINE AREA",
                bgColor = CautionAmberContainer,
                accentColor = CautionAmber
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
        AnimatedVisibility(visible = statusMessage != null, enter = fadeIn(), exit = fadeOut()) {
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
            Icon(imageVector = Icons.Default.Warning, contentDescription = null, tint = accentColor, modifier = Modifier.size(14.dp))
            Text(text = text, style = MaterialTheme.typography.labelMedium, color = accentColor, fontWeight = FontWeight.Bold)
        }
    }
}
