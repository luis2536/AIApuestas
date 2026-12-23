package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.BoardSize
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
) {
    val bounds = uiState.riskBounds
    val isLocked = uiState.fsmState == TelemetryState.LOCKED_STOP_LOSS

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Spacer(modifier = Modifier.height(6.dp))
            TelemetryHeroHeader(
                title = "Motor de Riesgo",
                subtitle = "Odds implícitas (RTP 99.00%) y Kelly fraccional acotado",
                state = uiState.fsmState,
            )
        }

        if (isLocked) {
            item {
                TelemetryCard(borderColor = DangerMagenta) {
                    Text(
                        text = "LOCKED_STOP_LOSS ACTIVO",
                        style = MaterialTheme.typography.titleMedium,
                        color = DangerMagenta,
                    )
                    Text(
                        text = "El drawdown alcanzó el límite configurado (${String.format("%.2f", bounds.stopLossVes)} VES). Nuevas capturas y registros están bloqueados hasta confirmación manual.",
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

        item {
            TelemetryCard {
                Text("Configuración de tablero y portales", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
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
                Text("Portales malos (1–5): ${uiState.badPortals}", style = MaterialTheme.typography.bodySmall, color = TextMuted)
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
                Text("Paso objetivo: ${uiState.targetStep}", style = MaterialTheme.typography.bodySmall, color = TextMuted)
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
                    MetricTile(
                        label = "P(supervivencia)",
                        value = String.format("%.2f%%", odds.cumulativeSurvivalProb * 100),
                        accent = SafeCyan,
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = "Mult. RTP 99%",
                        value = String.format("%.2fx", odds.rtpAdjustedMultiplier),
                        accent = PrimaryLime,
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = "EV por unidad",
                        value = String.format("%+.2f%%", odds.expectedValuePerUnit * 100),
                        accent = if (odds.expectedValuePerUnit >= 0) PrimaryLime else DangerMagenta,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricTile(
                        label = "Kelly crudo",
                        value = String.format("%.2f%%", kelly.rawKellyFraction * 100),
                        accent = WarningAmber,
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = "Exposición acot.",
                        value = String.format("%.2f%%", kelly.boundedExposurePct * 100),
                        accent = SafeCyan,
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = "Stake óptimo",
                        value = String.format("%.2f", kelly.recommendedStakeVes),
                        accent = if (kelly.recommendedStakeVes == 0.0) WarningAmber else PrimaryLime,
                        modifier = Modifier.weight(1f),
                    )
                }
                kelly.warning?.let { warning ->
                    Surface(
                        color = WarningAmber.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = warning,
                            style = MaterialTheme.typography.bodySmall,
                            color = WarningAmber,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }

        item {
            TelemetryCard {
                Text("Límites de protección de capital", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text("Stop-Loss: ${String.format("%.0f", bounds.stopLossVes)} VES", style = MaterialTheme.typography.bodySmall, color = DangerMagenta)
                Slider(
                    value = bounds.stopLossVes.toFloat(),
                    onValueChange = { onUpdateRisk(uiState.boardSize, uiState.badPortals, uiState.targetStep, bounds.copy(stopLossVes = it.toDouble())) },
                    valueRange = 20f..1000f,
                    colors = SliderDefaults.colors(thumbColor = DangerMagenta, activeTrackColor = DangerMagenta),
                )
                Text("Take-Profit: ${String.format("%.0f", bounds.takeProfitVes)} VES", style = MaterialTheme.typography.bodySmall, color = PrimaryLime)
                Slider(
                    value = bounds.takeProfitVes.toFloat(),
                    onValueChange = { onUpdateRisk(uiState.boardSize, uiState.badPortals, uiState.targetStep, bounds.copy(takeProfitVes = it.toDouble())) },
                    valueRange = 50f..2000f,
                    colors = SliderDefaults.colors(thumbColor = PrimaryLime, activeTrackColor = PrimaryLime),
                )
                Text("Exposición máxima: ${String.format("%.1f%%", bounds.maxExposurePct * 100)}", style = MaterialTheme.typography.bodySmall, color = SafeCyan)
                Slider(
                    value = bounds.maxExposurePct.toFloat(),
                    onValueChange = { onUpdateRisk(uiState.boardSize, uiState.badPortals, uiState.targetStep, bounds.copy(maxExposurePct = it.toDouble())) },
                    valueRange = 0.005f..0.15f,
                    colors = SliderDefaults.colors(thumbColor = SafeCyan, activeTrackColor = SafeCyan),
                )
                Text("Fracción Kelly: ${String.format("%.2fx", bounds.kellyFraction)}", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Slider(
                    value = bounds.kellyFraction.toFloat(),
                    onValueChange = { onUpdateRisk(uiState.boardSize, uiState.badPortals, uiState.targetStep, bounds.copy(kellyFraction = it.toDouble())) },
                    valueRange = 0.05f..0.50f,
                    colors = SliderDefaults.colors(thumbColor = SecondaryPurpleBorder, activeTrackColor = SecondaryPurpleBorder),
                )
            }
        }

        item {
            TelemetryCard {
                Text("Tabla de calibración implícita (Pasos 1–5)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Surface(
                    color = BgObsidian,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SurfaceBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Paso", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text("P(acum)", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text("Fair", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text("RTP 99%", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text("EV", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                        HorizontalDivider(color = SurfaceBorder)
                        (1..5).forEach { s ->
                            val rowOdds = TelemetryMath.computeImpliedOdds(uiState.boardSize, uiState.badPortals, s, bounds.rtpDeclared)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("S$s", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = TextPrimary)
                                Text(String.format("%.1f%%", rowOdds.cumulativeSurvivalProb * 100), style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = SafeCyan)
                                Text(String.format("%.2fx", rowOdds.fairMultiplier), style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = TextMuted)
                                Text(String.format("%.2fx", rowOdds.rtpAdjustedMultiplier), style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold), color = PrimaryLime)
                                Text(String.format("%+.1f%%", rowOdds.expectedValuePerUnit * 100), style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily), color = DangerMagenta)
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}
