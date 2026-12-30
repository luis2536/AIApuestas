package com.example.domain

enum class TelemetryState(val label: String, val simpleLabel: String) {
    IDLE("IDLE", "Listo"),
    CALIBRATING("CALIBRATING", "Ajustando zonas"),
    CAPTURING("CAPTURING", "Capturando pantalla"),
    ANALYZING("ANALYZING", "Analizando"),
    DEGRADED_OFFLINE("DEGRADED_OFFLINE", "Modo sin IA"),
    LOCKED_STOP_LOSS("LOCKED_STOP_LOSS", "Límite alcanzado"),
}

/**
 * Oficial Teleport board sizes verified from in-game rules and screenshots:
 * - SMALL: base 6 portals (1 malo: 1.18x–8.05x, 2 malos: 1.48x–127.31x)
 * - LARGE: 13-row stepped pyramid from 20 portals at row 1 down to 8 portals at row 13
 */
enum class BoardSize(
    val apiName: String,
    val label: String,
    val portalsPerRow: Int,
    val maxRows: Int,
) {
    SMALL("small", "Pequeño", 6, 12),
    LARGE("large", "Grande (20→8)", 20, 13);

    fun portalsAtRow(rowOneBased: Int): Int = when (this) {
        SMALL -> 6
        LARGE -> (20 - (rowOneBased.coerceIn(1, 13) - 1)).coerceAtLeast(8)
    }
}

enum class RoundOutcome(val apiName: String, val label: String) {
    WIN("WIN", "Gané"),
    CASHOUT("CASHOUT", "Cobré"),
    LOSS("LOSS", "Perdí"),
}

enum class AppTab(val route: String, val label: String) {
    LIVE("live", "Jugar"),
    TELEMETRY("telemetry", "Historial"),
    RISK("risk", "Guía"),
    CONTRACTS("contracts", "Reglas"),
    VAULT("vault", "IA"),
}

data class ImpliedOdds(
    val boardSize: BoardSize,
    val badPortals: Int,
    val step: Int,
    val portalsOnRow: Int,
    val survivalProbPerStep: Double,
    val cumulativeSurvivalProb: Double,
    val fairMultiplier: Double,
    val rtpAdjustedMultiplier: Double,
    val houseEdge: Double,
    val expectedValuePerUnit: Double,
)

data class RiskBounds(
    val rtpDeclared: Double = 0.99,
    val stopLossVes: Double = 200.0,
    val takeProfitVes: Double = 300.0,
    val maxExposurePct: Double = 0.02,
    val kellyFraction: Double = 0.25,
)

data class KellyEvaluation(
    val rawKellyFraction: Double,
    val fractionalKelly: Double,
    val boundedExposurePct: Double,
    val recommendedStakeVes: Double,
    val expectedValue: Double,
    val warning: String?,
)

data class SessionStats(
    val totalRounds: Int,
    val wins: Int,
    val losses: Int,
    val observedWinRate: Double,
    val meanImpliedProb: Double,
    val calibrationDelta: Double,
    val totalStakedVes: Double,
    val netPnlVes: Double,
    val observedRtp: Double,
    val returnVariance: Double,
    val returnStdDev: Double,
    val maxWinStreak: Int,
    val maxLossStreak: Int,
    val peakBankrollVes: Double,
    val maxDrawdownVes: Double,
    val maxDrawdownPct: Double,
    val meanOcrAbsError: Double?,
    val riskState: TelemetryState,
)

data class FrameQueueSnapshot(
    val queued: Int,
    val capacity: Int,
    val dropped: Long,
)

data class ContractRule(
    val ruleId: String,
    val description: String,
    val maxOcrErrorThreshold: Double,
    val skipDuplicateHamming: Int,
    val enabled: Boolean,
)

data class ContractValidationResult(
    val contractId: String,
    val isValid: Boolean,
    val checksumOk: Boolean,
    val computedChecksum: String,
    val errors: List<String>,
)

data class GeminiProbeResult(
    val connected: Boolean,
    val fallbackUsed: Boolean,
    val modelUsed: String,
    val confidence: Double,
    val detectedState: String,
    val warnings: List<String>,
    val latencyMs: Long,
)

data class VisualPortalPoint(
    val rowNorm: Float,
    val colNorm: Float,
    val isBadPortal: Boolean,
)

data class VisualPortalScan(
    val badPortalsDetected: Int,
    val safePortalsDetected: Int,
    val dominantBoardHint: String,
    val sampleHashHex: String,
    val hammingDeltaFromPrev: Int,
    val isSameScreen: Boolean,
    val detectedPoints: List<VisualPortalPoint>,
    /** 5x5 coarse zone counts of where red/bad portals appeared in this captured screen */
    val badZoneCounts5x5: List<Int>,
    val simpleSummary: String,
)

data class GeminiVisionReport(
    val usedGemini: Boolean,
    val modelUsed: String,
    val detectedBalanceVes: Double?,
    val detectedBetVes: Double?,
    val detectedBadPortals: Int?,
    val detectedBoard: String,
    val clearSummary: String,
    val observedPatterns: List<String>,
    val carefulAdvice: String,
    val rngReminder: String,
    val latencyMs: Long,
)

data class VaultSessionConfig(
    val backendBaseUrl: String = "http://10.0.2.2:8080",
    val geminiModel: String = "gemini-2.5-flash",
    val geminiKeyMaskedInput: String = "",
    val useDirectGeminiWhenKeyPresent: Boolean = true,
    val webhookUrl: String = "",
    val hmacSecretMaskedInput: String = "",
    val whatsappTokenMaskedInput: String = "",
    val whatsappPhoneId: String = "",
    val whatsappRecipient: String = "",
    val autoPerRoundWhatsAppBlocked: Boolean = true,
)

data class MonteCarloResult(
    val trialsRun: Int,
    val roundsPerTrial: Int,
    val initialBankrollVes: Double,
    val theoreticalEvPerRound: Double,
    val meanFinalBankroll: Double,
    val medianFinalBankroll: Double,
    val p10FinalBankroll: Double,
    val p90FinalBankroll: Double,
    val stopLossHitRate: Double,
    val takeProfitHitRate: Double,
    val meanMaxDrawdownPct: Double,
    val sampleCurves: List<List<Double>>,
    val didacticNote: String,
)

data class AcademyLesson(
    val id: String,
    val title: String,
    val category: String,
    val summary: String,
    val formula: String,
)

data class BackendHealthStatus(
    val reachable: Boolean,
    val version: String,
    val rtpDeclared: Double,
    val circuitOpen: Boolean,
    val requestsTotal: Long,
    val message: String,
)

enum class SignalSeverity(val label: String) {
    CALM("Tranquilo"),
    CAUTION("Cuidado"),
    ALERT("Alerta"),
}

enum class LiveAgentPhase(val label: String) {
    STANDBY("En espera"),
    WATCHING("Vigilando pantalla"),
    ROUND_ACTIVE("Ronda en curso"),
    ROUND_REVEALED("Ronda revelada"),
    NAVIGATING("Navegando web"),
}

enum class PlayerIntent(val label: String, val tip: String) {
    CALM_EXPLORATION("Exploración tranquila", "Buen ritmo para observar el tablero sin apuros."),
    STEADY_CONTROL("Ritmo controlado", "Apuestas constantes y dentro de tu límite."),
    IMPULSE_PACE("Prisa o impulso", "Capturas o jugadas muy seguidas. Respira 10 segundos antes de seguir."),
    LOSS_CHASING("Intentando recuperar", "Señal de aumento de riesgo tras una pérdida. Respeta tu tope."),
    HIGH_CLIMB_AMBITION("Buscando fila alta", "Apuntando a multiplicadores altos (menor probabilidad). Cobra a tiempo."),
    STOP_LOSS_NEAR("Cerca de tu límite", "Tu saldo bajó cerca de tu tope de pérdida configurado."),
}

data class RealTimeAgentSignal(
    val id: String,
    val title: String,
    val detail: String,
    val severity: SignalSeverity,
    val intent: PlayerIntent,
    val phase: LiveAgentPhase,
    val confidence: Double,
    val actionAdvice: String,
    val timestampLabel: String,
)

data class NeuroAdaptiveSnapshot(
    val level: Int = 1,
    val levelTitle: String = "Inicial",
    val experiencePoints: Int = 0,
    val nextLevelXp: Int = 15,
    val samplesLearned: Int = 0,
    val roundsLearned: Int = 0,
    val visualAccuracyPct: Double = 62.0,
    val emaBadPortalRatio: Double = 0.25,
    val emaSafePortalRatio: Double = 0.15,
    val betaAlphaZones: List<Double> = List(25) { 1.0 },
    val betaBetaZones: List<Double> = List(25) { 1.0 },
    val rngUniformityZScore: Double = 0.0,
    val rngFairnessLabel: String = "Muestra inicial (aún reuniendo datos)",
    val tiltRiskScore: Int = 12,
    val dominantIntent: PlayerIntent = PlayerIntent.CALM_EXPLORATION,
    val calmnessLabel: String = "Calma · Bajo riesgo",
    val updatedAt: String = "",
)

