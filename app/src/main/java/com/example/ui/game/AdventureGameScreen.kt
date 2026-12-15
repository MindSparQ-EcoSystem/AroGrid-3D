package com.example.ui.game

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.theme.AviationCyan
import com.example.ui.theme.CautionAmber
import com.example.ui.theme.CockpitObsidian
import com.example.ui.theme.HudBorderSubtle
import com.example.ui.theme.HudSurfaceGlass
import com.example.ui.theme.TelemetryEmerald
import com.example.ui.theme.TextPrimaryLight
import com.example.ui.theme.TextSecondaryMuted
import com.example.viewmodel.AdventureViewModel
import com.mindsparq.agame.core.GameState
import com.mindsparq.agame.model.GameCheckpointType
import com.mindsparq.agame.model.GameCollectibleType
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

@Composable
fun AdventureGameScreen(
    onExit: () -> Unit,
    viewModel: AdventureViewModel = viewModel()
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val world = viewModel.world()
    val session = ui.session
    val currentCheckpoint = world.checkpoints.getOrNull(session.checkpointIndex)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A1622))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val worldRadius = world.boundsMeters
            val scale = min(w, h) * 0.42f / worldRadius
            val cx = w / 2f
            val cy = h * 0.52f

            fun mapX(xMeters: Float): Float = cx + xMeters * scale
            fun mapY(yMeters: Float): Float = cy - yMeters * scale

            drawRect(color = Color(0xFF102235))
            drawCircle(color = Color(0xFF16324A), radius = worldRadius * scale, center = Offset(cx, cy))
            drawCircle(
                color = AviationCyan.copy(alpha = 0.25f),
                radius = worldRadius * scale,
                center = Offset(cx, cy),
                style = Stroke(width = 2f)
            )

            world.checkpoints.forEachIndexed { index, cp ->
                val center = Offset(mapX(cp.position.xMeters), mapY(cp.position.yMeters))
                val isCompleted = cp.id in session.completedCheckpointIds
                val isCurrent = index == session.checkpointIndex
                val color = when {
                    isCompleted -> TelemetryEmerald
                    isCurrent -> CautionAmber
                    else -> TextSecondaryMuted.copy(alpha = 0.5f)
                }
                drawCircle(color = color.copy(alpha = if (isCurrent) 0.18f else 0.10f), radius = cp.radiusMeters * scale, center = center)
                drawCircle(color = color, radius = cp.radiusMeters * scale, center = center, style = Stroke(width = if (isCurrent) 3f else 1.5f))
                drawCircle(color = color, radius = if (isCurrent) 8f else 5f, center = center)
            }

            // enemies
            session.enemies.forEach { enemy ->
                val e = Offset(mapX(enemy.position.xMeters), mapY(enemy.position.yMeters))
                val color = if (enemy.defeated) TextSecondaryMuted.copy(alpha = 0.35f) else Color(0xFFFF6E6E)
                drawCircle(color = color.copy(alpha = 0.18f), radius = 14f, center = e)
                drawCircle(color = color, radius = 7f, center = e)
            }

            world.collectibles.forEach { item ->
                if (item.id in session.collectedIds) return@forEach
                val c = Offset(mapX(item.position.xMeters), mapY(item.position.yMeters))
                val color = when (item.type) {
                    GameCollectibleType.FRUIT -> TelemetryEmerald
                    GameCollectibleType.GOLDEN_FRUIT -> CautionAmber
                    GameCollectibleType.ENERGY_CRYSTAL -> AviationCyan
                    GameCollectibleType.BLUE_ORB -> Color(0xFF5AA9FF)
                    GameCollectibleType.LIGHTNING -> Color(0xFFFFF176)
                    GameCollectibleType.REPAIR_KIT -> Color(0xFFFF8A80)
                    GameCollectibleType.MAGNET -> Color(0xFFCE93D8)
                    GameCollectibleType.STAR -> Color(0xFFFFD54F)
                }
                drawCircle(color = color.copy(alpha = 0.22f), radius = item.radiusMeters * scale, center = c)
                drawCircle(color = color, radius = 6f, center = c)
            }

            val p = Offset(mapX(session.player.position.xMeters), mapY(session.player.position.yMeters))
            drawCircle(color = AviationCyan.copy(alpha = 0.25f), radius = 18f, center = p)
            drawCircle(color = AviationCyan, radius = 9f, center = p)
            val headingRad = Math.toRadians(session.player.headingDeg.toDouble() - 90.0)
            drawLine(
                color = Color.White,
                start = p,
                end = Offset(p.x + cos(headingRad).toFloat() * 22f, p.y + sin(headingRad).toFloat() * 22f),
                strokeWidth = 3f,
                cap = StrokeCap.Round
            )

            if (currentCheckpoint != null && session.status == GameState.RUNNING) {
                val t = Offset(mapX(currentCheckpoint.position.xMeters), mapY(currentCheckpoint.position.yMeters))
                drawLine(color = CautionAmber.copy(alpha = 0.35f), start = p, end = t, strokeWidth = 2f)
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(color = HudSurfaceGlass, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, HudBorderSubtle)) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Text("ADVENTURE MODE", color = CautionAmber, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        Text(ui.worldName, color = TextPrimaryLight, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }
                OutlinedButton(onClick = onExit) { Text("Exit", color = TextPrimaryLight) }
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatChip("Score", session.score.toString(), TelemetryEmerald)
                StatChip("Lives", session.lives.toString(), if (session.lives <= 1) Color(0xFFFF8A80) else AviationCyan)
                StatChip("CP", "${session.completedCheckpointIds.size}/${world.checkpoints.size}", CautionAmber)
                StatChip("Items", "${session.collectedIds.size}/${world.collectibles.size}", Color(0xFFCE93D8))
            }

            Spacer(Modifier.height(8.dp))
            Surface(color = HudSurfaceGlass, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, HudBorderSubtle)) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Text(ui.currentObjective, color = TextPrimaryLight, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(ui.statusMessage, color = TextSecondaryMuted, style = MaterialTheme.typography.bodySmall)
                    val cp = currentCheckpoint
                    if (cp != null) {
                        Text("Target: ${cp.name} (${cp.type.name}) radius ${cp.radiusMeters.toInt()}m", color = AviationCyan, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                AdventureJoystick(onMove = { x, y -> viewModel.setControl(x, y) }, modifier = Modifier.size(150.dp))
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val isRunning = session.status == GameState.RUNNING
                    val isPaused = session.status == GameState.PAUSED
                    val isMenu = session.status == GameState.MENU
                    val isEnded = session.status == GameState.VICTORY || session.status == GameState.DEFEAT
                    if (isMenu || isEnded) {
                        Button(onClick = { viewModel.startOrRestart() }, colors = ButtonDefaults.buttonColors(containerColor = TelemetryEmerald, contentColor = CockpitObsidian)) {
                            Text(if (isEnded) "Restart" else "Start Mission", fontWeight = FontWeight.Bold)
                        }
                    }
                    if (isRunning) {
                        Button(onClick = { viewModel.pause() }, colors = ButtonDefaults.buttonColors(containerColor = CautionAmber, contentColor = CockpitObsidian)) { Text("Pause", fontWeight = FontWeight.Bold) }
                    }
                    if (isPaused) {
                        Button(onClick = { viewModel.resume() }, colors = ButtonDefaults.buttonColors(containerColor = TelemetryEmerald, contentColor = CockpitObsidian)) { Text("Resume", fontWeight = FontWeight.Bold) }
                    }
                    if (isRunning && currentCheckpoint?.taskId != null && currentCheckpoint.type == GameCheckpointType.TASK) {
                        OutlinedButton(onClick = { viewModel.completeCurrentTask() }) { Text("Complete Task", color = AviationCyan) }
                    }
                    if (!isMenu) {
                        OutlinedButton(onClick = { viewModel.reset() }) { Text("Reset", color = TextSecondaryMuted) }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                "Phase B prototype: pure Kotlin game core. No GPS/MapLibre/real drone APIs.",
                color = TextSecondaryMuted,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

@Composable
private fun StatChip(label: String, value: String, color: Color) {
    Surface(color = HudSurfaceGlass, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, color.copy(alpha = 0.5f))) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = TextSecondaryMuted, style = MaterialTheme.typography.labelSmall)
            Text(value, color = color, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun AdventureJoystick(onMove: (x: Float, y: Float) -> Unit, modifier: Modifier = Modifier) {
    var knob by remember { mutableStateOf(Offset.Zero) }
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                pressed = true
                val center = Offset(size.width / 2f, size.height / 2f)
                val maxR = size.width * 0.36f
                fun update(pos: Offset) {
                    val dx = pos.x - center.x
                    val dy = pos.y - center.y
                    val dist = hypot(dx, dy)
                    val clamped = if (dist > maxR && dist > 0f) maxR / dist else 1f
                    val nx = (dx * clamped) / maxR
                    val ny = -((dy * clamped) / maxR)
                    knob = Offset(nx, ny)
                    onMove(nx, ny)
                }
                update(down.position)
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    change.consume()
                    update(change.position)
                }
                pressed = false
                knob = Offset.Zero
                onMove(0f, 0f)
            }
        }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = size.minDimension / 2f - 4f
            drawCircle(HudSurfaceGlass, radius = r, center = c)
            drawCircle(color = if (pressed) AviationCyan else HudBorderSubtle, radius = r, center = c, style = Stroke(width = 2f))
            drawLine(AviationCyan.copy(alpha = 0.25f), Offset(c.x - r * 0.7f, c.y), Offset(c.x + r * 0.7f, c.y), strokeWidth = 1.5f)
            drawLine(AviationCyan.copy(alpha = 0.25f), Offset(c.x, c.y - r * 0.7f), Offset(c.x, c.y + r * 0.7f), strokeWidth = 1.5f)
            val knobCenter = Offset(c.x + knob.x * r * 0.55f, c.y - knob.y * r * 0.55f)
            drawLine(AviationCyan.copy(alpha = 0.6f), c, knobCenter, strokeWidth = 3f, cap = StrokeCap.Round)
            drawCircle(AviationCyan.copy(alpha = 0.25f), radius = 24f, center = knobCenter)
            drawCircle(AviationCyan, radius = 18f, center = knobCenter)
        }
    }
}
