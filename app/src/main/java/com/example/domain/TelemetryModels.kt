package com.example.domain

enum class TelemetryState(val label: String) {
    IDLE("IDLE"),
    CALIBRATING("CALIBRATING"),
    CAPTURING("CAPTURING"),
    ANALYZING("ANALYZING"),
    DEGRADED_OFFLINE("DEGRADED_OFFLINE"),
    LOCKED_STOP_LOSS("LOCKED_STOP_LOSS"),
}

enum class BoardSize(val apiName: String, val label: String, val portalsPerRow: Int, val maxRows: Int) {
    SMALL("small", "Pequeño (6)", 6, 6),
    LARGE("large", "Grande (10)", 10, 10),
}

enum class RoundOutcome(val apiName: String, val label: String) {
    WIN("WIN", "WIN"),
    CASHOUT("CASHOUT", "CASHOUT"),
    LOSS("LOSS", "LOSS"),
}

enum class AppTab(val route: String, val label: String) {
    LIVE("live", "Live"),
    TELEMETRY("telemetry", "Historial"),
    RISK("risk", "Riesgo"),
    CONTRACTS("contracts", "Secolai"),
    VAULT("vault", "Vault"),
}

data class ImpliedOdds(
    val boardSize: BoardSize,
    val badPortals: Int,
    val step: Int,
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

data class VaultSessionConfig(
    val backendBaseUrl: String = "http://10.0.2.2:8080",
    val geminiModel: String = "gemini-2.5-flash",
    val geminiKeyMaskedInput: String = "",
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
