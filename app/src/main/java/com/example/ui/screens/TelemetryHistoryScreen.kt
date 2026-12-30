package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.AgentSignalEntity
import com.example.data.local.RoundEntity
import com.example.data.local.SessionEntity
import com.example.domain.NeuroAdaptiveSnapshot
import com.example.domain.RoundOutcome
import com.example.domain.SessionStats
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
import com.example.ui.theme.SurfaceSlate
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.WarningAmber
import java.util.Locale

@Composable
fun TelemetryHistoryScreen(
    uiState: TelemetryUiState,
    sessions: List<SessionEntity>,
    rounds: List<RoundEntity>,
    stats: SessionStats,
    neuroSnapshot: NeuroAdaptiveSnapshot,
    agentSignals: List<AgentSignalEntity>,
    onCreateSession: (String, Double) -> Unit,
    onSelectSession: (SessionEntity) -> Unit,
    onLogRound: (Double, Int, RoundOutcome, Double?, String) -> Unit,
    onClearHistory: () -> Unit,
    onResetNeuro: () -> Unit,
    buildCsv: () -> String,
    buildJson: () -> String,
) {
    val context = LocalContext.current
    var newLabel by remember { mutableStateOf("Mi Sesión 2") }
    var newBankroll by remember { mutableStateOf("1000") }
    var roundStake by remember { mutableStateOf("5") }
    var roundSteps by remember { mutableStateOf("1") }
    var selectedOutcome by remember { mutableStateOf(RoundOutcome.WIN) }
    var confirmClearDialog by remember { mutableStateOf(false) }
    var confirmResetNeuroDialog by remember { mutableStateOf(false) }

    fun shareText(title: String, body: String, mime: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, body)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    if (confirmClearDialog) {
        AlertDialog(
            onDismissRequest = { confirmClearDialog = false },
            containerColor = SurfaceSlate,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text("¿Borrar historial de esta sesión?") },
            text = {
                Text("Se eliminarán las rondas, capturas y señales guardadas de la sesión actual y se restaurará tu saldo inicial.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearDialog = false
                        onClearHistory()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = DangerMagenta),
                    modifier = Modifier.testTag("btn_confirm_clear_history"),
                ) {
                    Text("Sí, borrar historial")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearDialog = false }) {
                    Text("Cancelar", color = TextPrimary)
                }
            },
        )
    }

    if (confirmResetNeuroDialog) {
        AlertDialog(
            onDismissRequest = { confirmResetNeuroDialog = false },
            containerColor = SurfaceSlate,
            titleContentColor = TextPrimary,
            textContentColor = TextMuted,
            title = { Text("¿Reiniciar aprendizaje Neuro-IA?") },
            text = {
                Text("La memoria adaptativa volverá a Nivel 1 y empezará a calibrarse desde cero con tus nuevas rondas y capturas.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmResetNeuroDialog = false
                        onResetNeuro()
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = WarningAmber),
                    modifier = Modifier.testTag("btn_confirm_reset_neuro"),
                ) {
                    Text("Sí, reiniciar")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetNeuroDialog = false }) {
                    Text("Cancelar", color = TextPrimary)
                }
            },
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Spacer(modifier = Modifier.height(6.dp))
            TelemetryHeroHeader(
                title = "Mi Historial y Neuro-IA",
                subtitle = "Base de aprendizaje local: Guía + Historial para afinar análisis e intenciones",
                state = uiState.fsmState,
            )
        }

        // Neuro-Adaptive Database Card + Clear History / Reset Learning
        item {
            val xpProgress = if (neuroSnapshot.nextLevelXp > 0) {
                (neuroSnapshot.experiencePoints.toFloat() / neuroSnapshot.nextLevelXp.toFloat()).coerceIn(0.05f, 1f)
            } else {
                0.1f
            }
            TelemetryCard(borderColor = SafeCyan.copy(alpha = 0.65f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        androidx.compose.material3.Icon(
                            imageVector = Icons.Filled.Psychology,
                            contentDescription = null,
                            tint = PrimaryLime,
                            modifier = Modifier.size(20.dp),
                        )
                        Column {
                            Text(
                                text = "Base de Datos Neuro-IA",
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Text(
                                text = "${neuroSnapshot.levelTitle} · ${neuroSnapshot.experiencePoints}/${neuroSnapshot.nextLevelXp} XP",
                                style = MaterialTheme.typography.labelSmall,
                                color = PrimaryLime,
                            )
                        }
                    }
                }

                LinearProgressIndicator(
                    progress = { xpProgress },
                    color = PrimaryLime,
                    trackColor = SurfaceBorder,
                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(999.dp)),
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricTile(
                        label = "Precisión visual",
                        value = String.format(Locale.US, "%.0f%%", neuroSnapshot.visualAccuracyPct),
                        accent = PrimaryLime,
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = "Pantallas",
                        value = neuroSnapshot.samplesLearned.toString(),
                        accent = SafeCyan,
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = "Rondas IA",
                        value = neuroSnapshot.roundsLearned.toString(),
                        accent = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                }

                Surface(
                    color = BgObsidian,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, SurfaceBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Auditoría RNG (Z = ${String.format(Locale.US, "%+.2f", neuroSnapshot.rngUniformityZScore)})",
                            style = MaterialTheme.typography.labelMedium,
                            color = SafeCyan,
                        )
                        Text(
                            text = neuroSnapshot.rngFairnessLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = "Estado emocional detectado: ${neuroSnapshot.dominantIntent.label} · ${neuroSnapshot.calmnessLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryVioletButton(
                        text = "Borrar historial",
                        icon = Icons.Filled.DeleteForever,
                        testTag = "btn_clear_history",
                        modifier = Modifier.weight(1f),
                        onClick = { confirmClearDialog = true },
                    )
                    SecondaryVioletButton(
                        text = "Reiniciar IA",
                        icon = Icons.Filled.RestartAlt,
                        testTag = "btn_reset_neuro",
                        modifier = Modifier.weight(1f),
                        onClick = { confirmResetNeuroDialog = true },
                    )
                }
            }
        }

        // Plain-Spanish Stats Grid
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricTile(
                        label = "Rondas",
                        value = stats.totalRounds.toString(),
                        accent = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = "Resultado",
                        value = String.format("%+.2f", stats.netPnlVes),
                        accent = if (stats.netPnlVes >= 0) PrimaryLime else DangerMagenta,
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = "Retorno",
                        value = String.format("%.1f%%", stats.observedRtp * 100),
                        accent = SafeCyan,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetricTile(
                        label = "Caída máx.",
                        value = String.format("%.1f%%", stats.maxDrawdownPct * 100),
                        accent = DangerMagenta,
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = "Ganadas",
                        value = stats.wins.toString(),
                        accent = PrimaryLime,
                        modifier = Modifier.weight(1f),
                    )
                    MetricTile(
                        label = "Perdidas",
                        value = stats.losses.toString(),
                        accent = WarningAmber,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Quick Round Logger right near the top for easy everyday use
        item {
            TelemetryCard {
                Text("Anotar una ronda", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(
                    text = "Anota cuánto apostaste y si ganaste o perdiste para entrenar la Neuro-IA y cuidar tu saldo.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = roundStake,
                        onValueChange = { roundStake = it },
                        label = { Text("Apuesta (VES)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = roundSteps,
                        onValueChange = { roundSteps = it },
                        label = { Text("Filas subidas") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.9f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoundOutcome.entries.forEach { out ->
                        FilterChip(
                            selected = selectedOutcome == out,
                            onClick = { selectedOutcome = out },
                            label = { Text(out.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SecondaryPurpleFill,
                                selectedLabelColor = TextPrimary,
                            ),
                        )
                    }
                }
                PrimaryLimeButton(
                    text = "Guardar ronda",
                    testTag = "btn_log_round",
                    enabled = uiState.fsmState != TelemetryState.LOCKED_STOP_LOSS,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        onLogRound(
                            roundStake.toDoubleOrNull() ?: 5.0,
                            (roundSteps.toIntOrNull() ?: 1).coerceAtLeast(1),
                            selectedOutcome,
                            null,
                            "registro_manual",
                        )
                    },
                )
                uiState.historyStatusMessage?.let { msg ->
                    Text(text = msg, style = MaterialTheme.typography.bodySmall, color = SafeCyan)
                }
            }
        }

        // Balance curve
        item {
            TelemetryCard {
                Text("Cómo cambió tu saldo (VES)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                if (rounds.isEmpty()) {
                    Text(
                        text = "Cuando anotes tus primeras rondas, aquí verás tu gráfica de subidas y bajadas y tus rachas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                } else {
                    val initial = sessions.firstOrNull { it.id == uiState.selectedSessionId }?.initialBankroll ?: uiState.simBankrollVes
                    val points = listOf(initial) + rounds.sortedBy { it.roundIndex }.map { it.bankrollAfterVes }
                    val minVal = (points.minOrNull() ?: 0.0) * 0.98
                    val maxVal = ((points.maxOrNull() ?: 1.0) * 1.02).coerceAtLeast(minVal + 1.0)
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                    ) {
                        val path = Path()
                        points.forEachIndexed { idx, v ->
                            val x = if (points.size == 1) 0f else (idx.toFloat() / (points.size - 1)) * size.width
                            val normY = ((v - minVal) / (maxVal - minVal)).toFloat()
                            val y = size.height - (normY * (size.height - 16f)) - 8f
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, color = SafeCyan, style = Stroke(width = 4f))
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Aciertos reales: ${String.format("%.1f%%", stats.observedWinRate * 100)} · Esperado teórico: ${String.format("%.1f%%", stats.meanImpliedProb * 100)} · Mejor racha: ${stats.maxWinStreak} · Peor racha: ${stats.maxLossStreak}",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                    )
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(30.dp),
                    ) {
                        val barW = size.width * 0.45f
                        drawRect(
                            color = PrimaryLime.copy(alpha = 0.85f),
                            topLeft = Offset(0f, 4f),
                            size = Size(barW * stats.observedWinRate.toFloat().coerceIn(0f, 1f), 9f),
                        )
                        drawRect(
                            color = SecondaryPurpleBorder,
                            topLeft = Offset(0f, 18f),
                            size = Size(barW * stats.meanImpliedProb.toFloat().coerceIn(0f, 1f), 9f),
                        )
                    }
                }
            }
        }

        // Sessions & Export
        item {
            TelemetryCard {
                Text("Mis sesiones y respaldo", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = newLabel,
                        onValueChange = { newLabel = it },
                        label = { Text("Nombre") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("session_label_input"),
                    )
                    OutlinedTextField(
                        value = newBankroll,
                        onValueChange = { newBankroll = it },
                        label = { Text("Saldo inicial") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(0.8f)
                            .testTag("session_bankroll_input"),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    PrimaryLimeButton(
                        text = "Nueva sesión",
                        icon = Icons.Filled.Add,
                        testTag = "btn_create_session",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onCreateSession(newLabel, newBankroll.toDoubleOrNull() ?: 1000.0)
                        },
                    )
                    SecondaryVioletButton(
                        text = "CSV",
                        icon = Icons.Filled.Download,
                        testTag = "btn_export_csv",
                        onClick = { shareText("Historial Teleport CSV", buildCsv(), "text/csv") },
                    )
                    SecondaryVioletButton(
                        text = "JSON",
                        testTag = "btn_export_json",
                        onClick = { shareText("Respaldo Teleport JSON", buildJson(), "application/json") },
                    )
                }
                if (sessions.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        sessions.forEach { session ->
                            val active = session.id == uiState.selectedSessionId
                            FilterChip(
                                selected = active,
                                onClick = { onSelectSession(session) },
                                label = { Text("${session.label} · ${String.format("%.0f", session.currentBankroll)} VES") },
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
                            )
                        }
                    }
                }
            }
        }

        if (agentSignals.isNotEmpty()) {
            item {
                Text(
                    text = "Últimos señalamientos del agente en vivo",
                    style = MaterialTheme.typography.titleSmall,
                    color = WarningAmber,
                )
            }
            items(agentSignals.take(6), key = { it.id }) { sig ->
                val badgeColor = when (sig.severity) {
                    "ALERT" -> DangerMagenta
                    "CAUTION" -> WarningAmber
                    else -> PrimaryLime
                }
                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "${sig.title} · ${sig.phase}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = badgeColor,
                        )
                        Text(text = sig.detail, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                        Text(text = "Sugerencia: ${sig.actionAdvice}", style = MaterialTheme.typography.labelSmall, color = SafeCyan)
                    }
                }
            }
        }

        items(rounds.reversed().take(15), key = { it.id }) { r ->
            val outcomeLabel = when (r.outcome) {
                "WIN" -> "Gané"
                "CASHOUT" -> "Cobré"
                else -> "Perdí"
            }
            val boardLabel = if (r.boardSize == "large") "Grande" else "Pequeño"
            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SurfaceBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "Ronda #${r.roundIndex} · $boardLabel · ${r.badPortals} malos · $outcomeLabel",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (r.netPnlVes >= 0) PrimaryLime else DangerMagenta,
                        )
                        Text(
                            text = "Probabilidad: ${String.format("%.1f%%", r.impliedProbability * 100)} · Premio: ${String.format("%.2fx", r.observedMultiplier)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                        )
                    }
                    Text(
                        text = String.format("%+.2f VES", r.netPnlVes),
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                        color = if (r.netPnlVes >= 0) PrimaryLime else DangerMagenta,
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}
