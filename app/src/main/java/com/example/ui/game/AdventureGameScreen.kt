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
            val cx = w / 2f
            val horizonY = h * 0.30f
            val groundY = h * 0.86f
            val camHeight = 220f
            val camDist = 260f
            val yawRad = Math.toRadians((session.player.headingDeg).toDouble())

            fun project(wx: Float, wy: Float, wz: Float = 0f): Offset? {
                val dx = (wx - session.player.position.xMeters).toDouble()
                val dy = (wy - session.player.position.yMeters).toDouble()
                val cosY = cos(-yawRad)
                val sinY = sin(-yawRad)
                val rx = (dx * cosY - dy * sinY).toFloat()
                val ry = (dx * sinY + dy * cosY).toFloat() // forward
                val depth = ry + camDist
                if (depth < 30f) return null
                val scale = (camHeight * 1.8f) / depth
                val sx = cx + rx * scale
                val sy = groundY - (wz + 20f) * scale - (ry * scale * 0.18f)
                return Offset(sx, sy.coerceIn(horizonY - 40f, h + 40f))
            }

            drawRect(color = Color(0xFF0A1622))
            drawRect(color = Color(0xFF102235), topLeft = Offset(0f, horizonY), size = androidx.compose.ui.geometry.Size(w, groundY - horizonY))
            drawLine(Color(0xFF2D5B7A), Offset(0f, horizonY), Offset(w, horizonY), strokeWidth = 2f)

            for (i in -6..6) {
                val x = i * 40f
                val p1 = project(session.player.position.xMeters + x, session.player.position.yMeters - 80f, 0f)
                val p2 = project(session.player.position.xMeters + x, session.player.position.yMeters + 520f, 0f)
                if (p1 != null && p2 != null) drawLine(Color(0xFF1A3A52), p1, p2, strokeWidth = 1f)
            }
            for (i in 0..12) {
                val y = session.player.position.yMeters - 80f + i * 50f
                val p1 = project(session.player.position.xMeters - 260f, y, 0f)
                val p2 = project(session.player.position.xMeters + 260f, y, 0f)
                if (p1 != null && p2 != null) drawLine(Color(0xFF1A3A52), p1, p2, strokeWidth = 1f)
            }

            world.checkpoints.forEachIndexed { index, cp ->
                val base = project(cp.position.xMeters, cp.position.yMeters, 0f) ?: return@forEachIndexed
                val top = project(cp.position.xMeters, cp.position.yMeters, 36f) ?: base
                val isCompleted = cp.id in session.completedCheckpointIds
                val isCurrent = index == session.checkpointIndex
                val color = when {
                    isCompleted -> TelemetryEmerald
                    isCurrent -> CautionAmber
                    else -> TextSecondaryMuted.copy(alpha = 0.55f)
                }
                val radius = ((cp.radiusMeters * (camHeight * 1.2f)) / ((cp.position.yMeters - session.player.position.yMeters) + camDist).coerceAtLeast(40f)).coerceIn(10f, 90f)
                drawOval(color = color.copy(alpha = if (isCurrent) 0.18f else 0.08f), topLeft = Offset(base.x - radius, base.y - radius * 0.35f), size = androidx.compose.ui.geometry.Size(radius * 2, radius * 0.7f))
                drawOval(color = color, topLeft = Offset(base.x - radius, base.y - radius * 0.35f), size = androidx.compose.ui.geometry.Size(radius * 2, radius * 0.7f), style = Stroke(width = if (isCurrent) 3f else 1.5f))
                drawLine(color, base, top, strokeWidth = if (isCurrent) 4f else 2f)
                drawCircle(color = color.copy(alpha = 0.9f), radius = if (isCurrent) 7f else 4f, center = top)
                if (isCurrent) {
                    val left = project(cp.position.xMeters - 8f, cp.position.yMeters, 24f)
                    val right = project(cp.position.xMeters + 8f, cp.position.yMeters, 24f)
                    val lBase = project(cp.position.xMeters - 8f, cp.position.yMeters, 0f)
                    val rBase = project(cp.position.xMeters + 8f, cp.position.yMeters, 0f)
                    if (left != null && right != null && lBase != null && rBase != null) {
                        drawLine(color, lBase, left, strokeWidth = 3f)
                        drawLine(color, rBase, right, strokeWidth = 3f)
                        drawLine(color, left, right, strokeWidth = 3f)
                    }
                }
            }

            world.collectibles.forEach { item ->
                if (item.id in session.collectedIds) return@forEach
                val bob = (kotlin.math.sin((session.elapsedMs / 220.0) + item.position.xMeters) * 4f).toFloat()
                val base = project(item.position.xMeters, item.position.yMeters, 10f + bob) ?: return@forEach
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
                drawCircle(color = color.copy(alpha = 0.22f), radius = 12f, center = base)
                drawCircle(color = color, radius = 6f, center = base)
            }

            session.enemies.forEach { enemy ->
                val base = project(enemy.position.xMeters, enemy.position.yMeters, 0f) ?: return@forEach
                val top = project(enemy.position.xMeters, enemy.position.yMeters, 18f) ?: base
                val color = if (enemy.defeated) TextSecondaryMuted.copy(alpha = 0.35f) else Color(0xFFFF6E6E)
                drawLine(color, base, top, strokeWidth = 3f)
                drawCircle(color = color.copy(alpha = 0.25f), radius = 14f, center = top)
                drawCircle(color = color, radius = 7f, center = top)
            }

            session.projectiles.forEach { pr ->
                val pz = project(pr.position.xMeters, pr.position.yMeters, 14f) ?: return@forEach
                drawCircle(color = Color(0xFFFFF176), radius = 5f, center = pz)
            }

            val pBase = project(session.player.position.xMeters, session.player.position.yMeters, 0f)
            val pTop = project(
                session.player.position.xMeters,
                session.player.position.yMeters,
                session.player.altitudeMeters + 18f
            )
            if (pBase != null && pTop != null) {
                drawCircle(color = AviationCyan.copy(alpha = 0.18f), radius = 20f, center = pBase)
                drawLine(AviationCyan, pBase, pTop, strokeWidth = 3f)
                drawCircle(color = AviationCyan, radius = 10f, center = pTop)
                drawLine(Color.White.copy(alpha = 0.9f), Offset(pTop.x - 10f, pTop.y), Offset(pTop.x + 10f, pTop.y), strokeWidth = 2.5f)
                drawLine(Color.White.copy(alpha = 0.9f), Offset(pTop.x, pTop.y - 5f), Offset(pTop.x, pTop.y + 5f), strokeWidth = 2.5f)
            }

            if (currentCheckpoint != null && session.status == GameState.RUNNING) {
                val t = project(currentCheckpoint.position.xMeters, currentCheckpoint.position.yMeters, 10f)
                val p = project(session.player.position.xMeters, session.player.position.yMeters, 18f)
                if (t != null && p != null) drawLine(CautionAmber.copy(alpha = 0.35f), p, t, strokeWidth = 2f)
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
                StatChip("Alt", "${"%.1f".format(session.player.altitudeMeters)}m", AviationCyan)
            }

            Spacer(Modifier.height(8.dp))
            Surface(color = HudSurfaceGlass, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, HudBorderSubtle)) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Text(ui.currentObjective, color = TextPrimaryLight, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(ui.statusMessage, color = TextSecondaryMuted, style = MaterialTheme.typography.bodySmall)
                    ui.landingGuidance?.let { guidance ->
                        Text("LANDING: $guidance", color = CautionAmber, style = MaterialTheme.typography.labelSmall)
                        Text(
                            "Alt ${"%.1f".format(session.player.altitudeMeters)}m • V/S ${"%.1f".format(session.player.verticalSpeedMps)}m/s",
                            color = AviationCyan,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    val cp = currentCheckpoint
                    if (cp != null) {
                        val guidance = when (cp.type) {
                            GameCheckpointType.LANDING -> "Slow down and enter landing pad safely."
                            GameCheckpointType.TASK -> "Reach station, then complete task."
                            GameCheckpointType.COLLECTION -> "Collect required items, then reach checkpoint."
                            GameCheckpointType.COMBAT -> "Avoid threats and clear objective."
                            else -> "Fly to marker."
                        }
                        Text(
                            "Next: ${cp.name} • $guidance" +
                                if (cp.maxSpeedMps < 100f) " (max ${"%.1f".format(cp.maxSpeedMps)} m/s)" else "",
                            color = AviationCyan,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                AdventureJoystick(onMove = { x, y -> viewModel.setControl(x, y) }, modifier = Modifier.size(150.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ALT", color = TextSecondaryMuted, style = MaterialTheme.typography.labelSmall)
                    AdventureJoystick(onMove = { _, y -> viewModel.setThrottle(y) }, modifier = Modifier.size(110.dp))
                }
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
                    if (isRunning && (currentCheckpoint?.type == GameCheckpointType.COMBAT || session.enemies.any { !it.defeated })) {
                        OutlinedButton(onClick = { viewModel.fire() }, border = BorderStroke(1.dp, CautionAmber.copy(alpha = 0.8f))) {
                            Text("Fire", color = CautionAmber)
                        }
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
