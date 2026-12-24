package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.BoardSize
import com.example.domain.DidacticAcademyCatalog
import com.example.domain.ImpliedOdds
import com.example.domain.KellyEvaluation
import com.example.domain.RiskBounds
import com.example.domain.TelemetryMath
import com.example.domain.TelemetryState
import com.example.ui.TelemetryUiState
import com.example.ui.components.MetricTile
import com.example.ui.components.PrimaryLimeButton
import com.example.ui.components.SecondaryVioletButton
import com.example.ui.components.TelemetryCard
import com.example.ui.components.TelemetryHeroHeader
import com.example.ui.theme.BgObsidian
import com.example.ui.theme.DangerMagenta
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.PrimaryLime
import com.example.ui.theme.SafeCyan
import com.example.ui.theme.SecondaryPurpleBorder
import com.example.ui.theme.SecondaryPurpleFill
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.WarningAmber

@Composable
fun RiskEngineScreen(
    uiState: TelemetryUiState,
    odds: ImpliedOdds,
    kelly: KellyEvaluation,
    onUpdateRisk: (BoardSize, Int, Int, RiskBounds) -> Unit,
    onUnlockStopLoss: () -> Unit,
    onRunMonteCarlo: () -> Unit,
) {
    val bounds = uiState.riskBounds
    val isLocked = uiState.fsmState == TelemetryState.LOCKED_STOP_LOSS
    var expandedLessonId by remember { mutableStateOf<String?>(DidacticAcademyCatalog.modules.first().id) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Spacer(modifier = Modifier.height(6.dp))
            TelemetryHeroHeader(
                title = "Guía y Límites",
                subtitle = "Premios reales de Teleport, simulador fácil y cuidado de saldo",
                state = uiState.fsmState,
            )
        }

        if (isLocked) {
            item {
                TelemetryCard(borderColor = DangerMagenta) {
                    Text(
                        text = "Llegaste a tu límite de pérdida",
                        style = MaterialTheme.typography.titleMedium,
                        color = DangerMagenta,
                    )
                    Text(
                        text = "Alcanzaste tu tope de pérdida (${String.format("%.0f", bounds.stopLossVes)} VES). Capturas y registros nuevos están en pausa para ayudarte a parar.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary,
                    )
                    SecondaryVioletButton(
                        text = "Desbloquear manualmente",
                        icon = Icons.Filled.LockOpen,
                        testTag = "btn_unlock_stop_loss",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = onUnlockStopLoss,
                    )
                }
            }
        }

        // Official limits verified from the real Teleport screenshots
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile("Apuesta mín.", "${String.format("%.2f", TelemetryMath.MIN_BET_VES)} VES", TextPrimary, Modifier.weight(1f))
                MetricTile("Apuesta máx.", "5000 VES", SafeCyan, Modifier.weight(1f))
                MetricTile("Premio máx.", "50000 VES", PrimaryLime, Modifier.weight(1f))
            }
        }

        item {
            TelemetryCard {
                Text("Elige el tablero que estás jugando", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BoardSize.entries.forEach { size ->
                        val active = size == uiState.boardSize
                        FilterChip(
                            selected = active,
                            onClick = { onUpdateRisk(size, uiState.badPortals, uiState.targetStep.coerceAtMost(size.maxRows), bounds) },
                            label = { Text(size.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SecondaryPurpleFill,
                                selectedLabelColor = TextPrimary,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = active,
                                borderColor = SurfaceBorder,
                                selectedBorderColor = SecondaryPurpleBorder,
                            ),
                            modifier = Modifier.testTag("board_${size.apiName}"),
                        )
                    }
                }
                Text("Número de portales malos (rojos): ${uiState.badPortals}", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..5).forEach { bad ->
                        val active = bad == uiState.badPortals
                        FilterChip(
                            selected = active,
                            onClick = { onUpdateRisk(uiState.boardSize, bad, uiState.targetStep, bounds) },
                            label = { Text("$bad") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = DangerMagenta.copy(alpha = 0.25f),
                                selectedLabelColor = TextPrimary,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = active,
                                borderColor = SurfaceBorder,
                                selectedBorderColor = DangerMagenta,
                            ),
                        )
                    }
                }
                Text("¿Hasta qué fila te gustaría subir?: Fila ${uiState.targetStep} (${odds.portalsOnRow} casillas)", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Slider(
                    value = uiState.targetStep.toFloat(),
                    onValueChange = { onUpdateRisk(uiState.boardSize, uiState.badPortals, it.toInt(), bounds) },
                    valueRange = 1f..uiState.boardSize.maxRows.toFloat(),
                    colors = SliderDefaults.colors(thumbColor = SafeCyan, activeTrackColor = SafeCyan),
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricTile("Prob. de llegar", String.format("%.2f%%", odds.cumulativeSurvivalProb * 100), SafeCyan, Modifier.weight(1f))
                    MetricTile("Premio fila", String.format("%.2fx", odds.rtpAdjustedMultiplier), PrimaryLime, Modifier.weight(1f))
                    MetricTile("Ventaja casa", "1.0%", WarningAmber, Modifier.weight(1f))
                }
                kelly.warning?.let { warning ->
                    Surface(
                        color = WarningAmber.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = warning, style = MaterialTheme.typography.bodySmall, color = WarningAmber, modifier = Modifier.padding(12.dp))
                    }
                }
            }
        }

        // Exact Pyramid Multiplier Table (rows 1..13 for LARGE 20->8 or 1..12 for SMALL)
        item {
            TelemetryCard {
                Text(
                    text = if (uiState.boardSize == BoardSize.LARGE) {
                        "Premios reales del tablero Grande (20 → 8)"
                    } else {
                        "Premios estimados del tablero Pequeño (6 casillas)"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                )
                Surface(
                    color = BgObsidian,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SurfaceBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Fila", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text("Casillas", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text("Prob. llegar", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text("Premio", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                        HorizontalDivider(color = SurfaceBorder)
                        (1..uiState.boardSize.maxRows).forEach { rowNum ->
                            val rowOdds = TelemetryMath.computeImpliedOdds(uiState.boardSize, uiState.badPortals, rowNum, bounds.rtpDeclared)
                            val isSelectedRow = rowNum == uiState.targetStep
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(if (isSelectedRow) SecondaryPurpleFill else Color.Transparent, RoundedCornerShape(6.dp))
                                    .padding(horizontal = 4.dp, vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Fila $rowNum",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (isSelectedRow) FontWeight.Bold else FontWeight.Normal,
                                    ),
                                    color = if (isSelectedRow) PrimaryLime else TextPrimary,
                                )
                                Text(
                                    text = "${rowOdds.portalsOnRow}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = TextMuted,
                                )
                                Text(
                                    text = String.format("%.2f%%", rowOdds.cumulativeSurvivalProb * 100),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = SafeCyan,
                                )
                                Text(
                                    text = String.format("%.2fx", rowOdds.rtpAdjustedMultiplier),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold),
                                    color = PrimaryLime,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Didactic Monte Carlo Simulator
        item {
            TelemetryCard(borderColor = SecondaryPurpleBorder.copy(alpha = 0.7f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Simulador: ¿qué pasaría en 80 rondas?", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Text("Prueba 120 sesiones al azar para ver cuánto sube y baja el saldo", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    }
                    Icon(Icons.Filled.ShowChart, contentDescription = null, tint = SafeCyan)
                }
                PrimaryLimeButton(
                    text = "Correr simulación",
                    icon = Icons.Filled.ShowChart,
                    testTag = "btn_run_monte_carlo",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onRunMonteCarlo,
                )

                uiState.lastMonteCarlo?.let { mc ->
                    val allVals = mc.sampleCurves.flatten() + listOf(mc.initialBankrollVes)
                    val minVal = (allVals.minOrNull() ?: 0.0) * 0.96
                    val maxVal = ((allVals.maxOrNull() ?: 1.0) * 1.04).coerceAtLeast(minVal + 1.0)
                    val curveColors = listOf(SafeCyan, PrimaryLime, SecondaryPurpleBorder, WarningAmber, DangerMagenta, Color(0xFF38BDF8))

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(144.dp),
                    ) {
                        val baseNorm = ((mc.initialBankrollVes - minVal) / (maxVal - minVal)).toFloat()
                        val baseY = size.height - baseNorm * (size.height - 16f) - 8f
                        drawLine(
                            color = TextMuted.copy(alpha = 0.55f),
                            start = Offset(0f, baseY),
                            end = Offset(size.width, baseY),
                            strokeWidth = 2f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                        )
                        mc.sampleCurves.forEachIndexed { idx, curve ->
                            if (curve.size < 2) return@forEachIndexed
                            val path = Path()
                            curve.forEachIndexed { stepIdx, v ->
                                val x = (stepIdx.toFloat() / mc.roundsPerTrial.coerceAtLeast(1)) * size.width
                                val nY = ((v - minVal) / (maxVal - minVal)).toFloat()
                                val y = size.height - nY * (size.height - 16f) - 8f
                                if (stepIdx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(
                                path = path,
                                color = curveColors[idx % curveColors.size].copy(alpha = 0.78f),
                                style = Stroke(width = 3f),
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricTile("Mal día", String.format("%.0f", mc.p10FinalBankroll), DangerMagenta, Modifier.weight(1f))
                        MetricTile("Promedio", String.format("%.0f", mc.meanFinalBankroll), WarningAmber, Modifier.weight(1f))
                        MetricTile("Buen día", String.format("%.0f", mc.p90FinalBankroll), PrimaryLime, Modifier.weight(1f))
                    }
                    Text(mc.didacticNote, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
            }
        }

        // Personal Stop-Loss / Take-Profit limits
        item {
            TelemetryCard {
                Text("Mis límites personales", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text("Parar si pierdo: ${String.format("%.0f", bounds.stopLossVes)} VES", style = MaterialTheme.typography.bodySmall, color = DangerMagenta)
                Slider(
                    value = bounds.stopLossVes.toFloat(),
                    onValueChange = { onUpdateRisk(uiState.boardSize, uiState.badPortals, uiState.targetStep, bounds.copy(stopLossVes = it.toDouble())) },
                    valueRange = 20f..1000f,
                    colors = SliderDefaults.colors(thumbColor = DangerMagenta, activeTrackColor = DangerMagenta),
                )
                Text("Retirarme si gano: ${String.format("%.0f", bounds.takeProfitVes)} VES", style = MaterialTheme.typography.bodySmall, color = PrimaryLime)
                Slider(
                    value = bounds.takeProfitVes.toFloat(),
                    onValueChange = { onUpdateRisk(uiState.boardSize, uiState.badPortals, uiState.targetStep, bounds.copy(takeProfitVes = it.toDouble())) },
                    valueRange = 50f..2000f,
                    colors = SliderDefaults.colors(thumbColor = PrimaryLime, activeTrackColor = PrimaryLime),
                )
                Text("Máximo por ronda: ${String.format("%.1f%%", bounds.maxExposurePct * 100)} de mi saldo", style = MaterialTheme.typography.bodySmall, color = SafeCyan)
                Slider(
                    value = bounds.maxExposurePct.toFloat(),
                    onValueChange = { onUpdateRisk(uiState.boardSize, uiState.badPortals, uiState.targetStep, bounds.copy(maxExposurePct = it.toDouble())) },
                    valueRange = 0.005f..0.15f,
                    colors = SliderDefaults.colors(thumbColor = SafeCyan, activeTrackColor = SafeCyan),
                )
            }
        }

        // Plain-Spanish Didactic Academy
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 4.dp),
            ) {
                Icon(Icons.Filled.School, contentDescription = null, tint = PrimaryLime)
                Text("Aprende paso a paso", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            }
        }

        items(DidacticAcademyCatalog.modules, key = { it.id }) { lesson ->
            val expanded = expandedLessonId == lesson.id
            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (expanded) SafeCyan else SurfaceBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expandedLessonId = if (expanded) null else lesson.id }
                    .testTag("lesson_${lesson.id}"),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(lesson.title, style = MaterialTheme.typography.titleSmall, color = TextPrimary, modifier = Modifier.weight(1f))
                        Text(lesson.category, style = MaterialTheme.typography.labelSmall, color = SafeCyan)
                    }
                    if (expanded) {
                        Text(lesson.summary, style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        Surface(
                            color = BgObsidian,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, SurfaceBorder),
                        ) {
                            Text(
                                text = lesson.formula,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = PrimaryLime,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}
