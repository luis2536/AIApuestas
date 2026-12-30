package com.example.domain

import com.example.data.local.RoundEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Local-First Neuro-Adaptive Learning & Real-Time Behavioral Agents Engine.
 *
 * Uses the Guía (Teleport 20->8 exact implied probabilities) + Historial (Room SQLite rounds & frames)
 * as its living training database:
 * - Tunes visual detection confidence & portal ratio EMAs frame-by-frame
 * - Maintains a 5x5 Bayesian Beta(alpha, beta) historical zone tracker
 * - Audits observed zone uniformity via Chi-Square Z-score to verify fair server RNG
 * - Detects real-time player pace, impulse/loss-chasing intents, and stop-loss proximity
 *
 * Mathematical boundary: Teleport uses independent server-side RNG (99% RTP).
 * This engine NEVER claims to predict future safe portals; it learns visual calibration,
 * historical frequencies, and player behavioral risk patterns.
 */
object NeuroAdaptiveEngine {

    fun levelForXp(xp: Int): Pair<Int, String> = when {
        xp < 15 -> 1 to "Nivel 1 · Inicial"
        xp < 40 -> 2 to "Nivel 2 · Observador"
        xp < 80 -> 3 to "Nivel 3 · Calibrado"
        xp < 140 -> 4 to "Nivel 4 · Analítico"
        xp < 220 -> 5 to "Nivel 5 · Avanzado"
        else -> (6 + ((xp - 220) / 100)).coerceAtMost(10) to "Nivel ${(6 + ((xp - 220) / 100)).coerceAtMost(10)} · Experto Local"
    }

    fun nextLevelThreshold(level: Int): Int = when (level) {
        1 -> 15
        2 -> 40
        3 -> 80
        4 -> 140
        5 -> 220
        else -> 220 + (level - 5) * 100
    }

    fun computeZoneUniformityZ(alphaZones: List<Double>): Double {
        val observedCounts = alphaZones.map { max(0.0, it - 1.0) }
        val total = observedCounts.sum()
        if (total < 15.0) return 0.0
        val expected = total / 25.0
        if (expected <= 0.0) return 0.0
        val chiSq = observedCounts.sumOf { obs ->
            val diff = obs - expected
            (diff * diff) / expected
        }
        // Wilson-Hilferty approximation of Chi-Square(df=24) to standard normal Z
        val df = 24.0
        val w = Math.cbrt((chiSq / df).coerceAtLeast(0.0))
        return (w - (1.0 - 2.0 / (9.0 * df))) / sqrt(2.0 / (9.0 * df))
    }

    fun fairnessLabelForZ(totalZoneSamples: Double, z: Double): String = when {
        totalZoneSamples < 15.0 -> "Muestra pequeña (sigue capturando para calibrar)"
        z <= 1.96 -> "RNG normal y parejo (sin sesgo fuera de lo esperado)"
        z <= 2.8 -> "Leve variación temporal (esperable en rachas cortas)"
        else -> "Alta concentración visual en esta muestra (revisa el zoom/encuadre)"
    }

    fun inferPhase(scan: VisualPortalScan): LiveAgentPhase = when {
        scan.badPortalsDetected >= 4 -> LiveAgentPhase.ROUND_REVEALED
        scan.safePortalsDetected >= 1 && scan.badPortalsDetected in 0..3 -> LiveAgentPhase.ROUND_ACTIVE
        scan.hammingDeltaFromPrev >= 20 && scan.badPortalsDetected == 0 -> LiveAgentPhase.NAVIGATING
        scan.isSameScreen -> LiveAgentPhase.WATCHING
        else -> LiveAgentPhase.WATCHING
    }

    fun evaluateBehavioralSignals(
        scan: VisualPortalScan?,
        phase: LiveAgentPhase,
        rounds: List<RoundEntity>,
        stats: SessionStats,
        bounds: RiskBounds,
        recentCaptureTimestampsMs: List<Long>,
        targetStep: Int,
        boardSize: BoardSize,
        nowMs: Long = System.currentTimeMillis(),
    ): BehavioralEvaluation {
        val signals = mutableListOf<RealTimeAgentSignal>()
        val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(nowMs))

        // 1. Pace analysis from recent captures
        val recentWindow = recentCaptureTimestampsMs.filter { nowMs - it <= 30_000L }
        val avgGapSec = if (recentWindow.size >= 2) {
            val diffs = recentWindow.zipWithNext { a, b -> (b - a) / 1000.0 }
            diffs.average()
        } else {
            12.0
        }

        // 2. Round behavior & chasing detection
        val sortedRounds = rounds.sortedBy { it.roundIndex }
        val lastThree = sortedRounds.takeLast(3)
        val increasedStakeAfterLoss = lastThree.size >= 2 &&
            lastThree[lastThree.lastIndex - 1].outcome == "LOSS" &&
            lastThree.last().stakeVes > lastThree[lastThree.lastIndex - 1].stakeVes * 1.25

        val drawdownRatio = if (bounds.stopLossVes > 0.0) {
            ((-stats.netPnlVes).coerceAtLeast(0.0) / bounds.stopLossVes).coerceIn(0.0, 1.5)
        } else {
            0.0
        }

        var tiltScore = 10
        if (recentWindow.size >= 6 || avgGapSec < 3.0) tiltScore += 28
        if (increasedStakeAfterLoss) tiltScore += 35
        if (stats.maxLossStreak >= 3 && sortedRounds.lastOrNull()?.outcome == "LOSS") tiltScore += 18
        if (drawdownRatio >= 0.7) tiltScore += 24
        if (targetStep >= (boardSize.maxRows * 0.65)) tiltScore += 12
        tiltScore = tiltScore.coerceIn(0, 100)

        val dominantIntent = when {
            drawdownRatio >= 0.75 -> PlayerIntent.STOP_LOSS_NEAR
            increasedStakeAfterLoss -> PlayerIntent.LOSS_CHASING
            recentWindow.size >= 6 || avgGapSec < 3.0 -> PlayerIntent.IMPULSE_PACE
            targetStep >= 6 -> PlayerIntent.HIGH_CLIMB_AMBITION
            sortedRounds.size >= 3 -> PlayerIntent.STEADY_CONTROL
            else -> PlayerIntent.CALM_EXPLORATION
        }

        // Signal A: Visual / Phase signal
        if (scan != null) {
            val visualDetail = when (phase) {
                LiveAgentPhase.ROUND_REVEALED ->
                    "El agente observó ${scan.badPortalsDetected} zonas rojas y ${scan.safePortalsDetected} azules al cierre de ronda. Memoria visual actualizada."
                LiveAgentPhase.ROUND_ACTIVE ->
                    "Detecto ${scan.safePortalsDetected} casilla(s) azul(es) abiertas en juego activo. Recuerda respetar tu fila objetivo (Fila $targetStep)."
                LiveAgentPhase.NAVIGATING ->
                    "Cambio grande de pantalla: estás navegando o ajustando opciones."
                else ->
                    scan.simpleSummary
            }
            signals.add(
                RealTimeAgentSignal(
                    id = UUID.randomUUID().toString(),
                    title = "Observador en vivo · ${phase.label}",
                    detail = visualDetail,
                    severity = if (phase == LiveAgentPhase.ROUND_REVEALED) SignalSeverity.CAUTION else SignalSeverity.CALM,
                    intent = dominantIntent,
                    phase = phase,
                    confidence = if (scan.badPortalsDetected + scan.safePortalsDetected > 0) 0.86 else 0.68,
                    actionAdvice = if (phase == LiveAgentPhase.ROUND_ACTIVE) {
                        "Si ya cumpliste tu meta de multiplicador, cobra a tiempo."
                    } else {
                        "Seguimos observando los cambios del tablero."
                    },
                    timestampLabel = timeFmt,
                ),
            )
        }

        // Signal B: Behavioral Intent signal
        val intentSeverity = when {
            tiltScore >= 65 -> SignalSeverity.ALERT
            tiltScore >= 38 -> SignalSeverity.CAUTION
            else -> SignalSeverity.CALM
        }
        signals.add(
            RealTimeAgentSignal(
                id = UUID.randomUUID().toString(),
                title = "Intención detectada · ${dominantIntent.label}",
                detail = if (increasedStakeAfterLoss) {
                    "Notamos que aumentaste la apuesta después de una pérdida. Eso suele elevar el riesgo emocional."
                } else if (recentWindow.size >= 6 || avgGapSec < 3.0) {
                    "Ritmo rápido (${String.format(Locale.US, "%.1f", avgGapSec)}s entre cambios). Jugar muy rápido reduce el control."
                } else {
                    dominantIntent.tip
                },
                severity = intentSeverity,
                intent = dominantIntent,
                phase = phase,
                confidence = 0.82,
                actionAdvice = when (intentSeverity) {
                    SignalSeverity.ALERT -> "Detente un momento, toma agua y revisa tu límite de pérdida."
                    SignalSeverity.CAUTION -> "Mantén apuesta fija y evita subir el monto por impulso."
                    SignalSeverity.CALM -> "Sigue con ritmo pausado y respeta tus topes."
                },
                timestampLabel = timeFmt,
            ),
        )

        // Signal C: Risk Guard signal if close to stop-loss or take-profit
        if (drawdownRatio >= 0.70) {
            signals.add(
                RealTimeAgentSignal(
                    id = UUID.randomUUID().toString(),
                    title = "Alerta de saldo · ${(drawdownRatio * 100).toInt()}% del límite",
                    detail = "Estás cerca de tu límite de pérdida configurado (${String.format(Locale.US, "%.0f", bounds.stopLossVes)} VES).",
                    severity = SignalSeverity.ALERT,
                    intent = PlayerIntent.STOP_LOSS_NEAR,
                    phase = phase,
                    confidence = 0.94,
                    actionAdvice = "Cierra la sesión si llegas al límite; habrá otro día para jugar.",
                    timestampLabel = timeFmt,
                ),
            )
        } else if (bounds.takeProfitVes > 0.0 && stats.netPnlVes >= bounds.takeProfitVes * 0.85) {
            signals.add(
                RealTimeAgentSignal(
                    id = UUID.randomUUID().toString(),
                    title = "Meta cercana · ¡Buen resultado!",
                    detail = "Llevas ${String.format(Locale.US, "%+.2f", stats.netPnlVes)} VES frente a tu meta de ${String.format(Locale.US, "%.0f", bounds.takeProfitVes)} VES.",
                    severity = SignalSeverity.CALM,
                    intent = dominantIntent,
                    phase = phase,
                    confidence = 0.92,
                    actionAdvice = "Considera retirar ganancias y proteger lo ganado.",
                    timestampLabel = timeFmt,
                ),
            )
        }

        val calmness = when {
            tiltScore >= 65 -> "Tensión alta ($tiltScore/100) · Conviene pausar"
            tiltScore >= 38 -> "Atención ($tiltScore/100) · Vigila tu ritmo"
            else -> "Calma ($tiltScore/100) · Ritmo saludable"
        }

        return BehavioralEvaluation(
            tiltRiskScore = tiltScore,
            dominantIntent = dominantIntent,
            calmnessLabel = calmness,
            signals = signals,
        )
    }

    fun learnFromObservation(
        current: NeuroAdaptiveSnapshot,
        scan: VisualPortalScan?,
        rounds: List<RoundEntity>,
        behavioral: BehavioralEvaluation,
        updatedAtIso: String,
    ): NeuroAdaptiveSnapshot {
        val lr = 0.18
        val newAlphas = current.betaAlphaZones.toMutableList()
        val newBetas = current.betaBetaZones.toMutableList()

        var samples = current.samplesLearned
        var xp = current.experiencePoints
        var emaBad = current.emaBadPortalRatio
        var emaSafe = current.emaSafePortalRatio
        var visualAcc = current.visualAccuracyPct

        if (scan != null && !scan.isSameScreen) {
            samples += 1
            val hasDetections = (scan.badPortalsDetected + scan.safePortalsDetected) > 0
            xp += if (hasDetections) 4 else 2

            // Bayesian Beta(alpha, beta) update across the 5x5 grid
            for (i in 0 until 25) {
                val badCount = scan.badZoneCounts5x5.getOrElse(i) { 0 }.coerceAtLeast(0)
                if (badCount > 0) {
                    newAlphas[i] = (newAlphas[i] + badCount.toDouble()).coerceAtMost(5000.0)
                } else {
                    newBetas[i] = (newBetas[i] + 0.15).coerceAtMost(5000.0)
                }
            }

            // EMA calibration refinement
            val obsBadRatio = (scan.badPortalsDetected / 40.0).coerceIn(0.0, 1.0)
            val obsSafeRatio = (scan.safePortalsDetected / 25.0).coerceIn(0.0, 1.0)
            emaBad = (1.0 - lr) * emaBad + lr * obsBadRatio
            emaSafe = (1.0 - lr) * emaSafe + lr * obsSafeRatio
            val targetAcc = if (hasDetections) 91.0 else 72.0
            visualAcc = ((1.0 - lr) * visualAcc + lr * targetAcc).coerceIn(55.0, 97.0)
        }

        val roundsLearned = rounds.size
        val roundXp = roundsLearned * 5
        val totalXp = max(xp, samples * 3 + roundXp)
        val (level, title) = levelForXp(totalXp)
        val nextXp = nextLevelThreshold(level)

        val totalZoneHits = newAlphas.sumOf { max(0.0, it - 1.0) }
        val zScore = computeZoneUniformityZ(newAlphas)
        val fairness = fairnessLabelForZ(totalZoneHits, zScore)

        return current.copy(
            level = level,
            levelTitle = title,
            experiencePoints = totalXp,
            nextLevelXp = nextXp,
            samplesLearned = samples,
            roundsLearned = roundsLearned,
            visualAccuracyPct = visualAcc,
            emaBadPortalRatio = emaBad,
            emaSafePortalRatio = emaSafe,
            betaAlphaZones = newAlphas,
            betaBetaZones = newBetas,
            rngUniformityZScore = zScore,
            rngFairnessLabel = fairness,
            tiltRiskScore = behavioral.tiltRiskScore,
            dominantIntent = behavioral.dominantIntent,
            calmnessLabel = behavioral.calmnessLabel,
            updatedAt = updatedAtIso,
        )
    }
}

data class BehavioralEvaluation(
    val tiltRiskScore: Int,
    val dominantIntent: PlayerIntent,
    val calmnessLabel: String,
    val signals: List<RealTimeAgentSignal>,
)
