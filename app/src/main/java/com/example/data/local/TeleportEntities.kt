package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "sessions")
data class SessionEntity(
    @PrimaryKey val id: String,
    val label: String,
    val currency: String = "VES",
    @ColumnInfo(name = "initial_bankroll") val initialBankroll: Double,
    @ColumnInfo(name = "current_bankroll") val currentBankroll: Double,
    @ColumnInfo(name = "rtp_declared") val rtpDeclared: Double = 0.99,
    @ColumnInfo(name = "stop_loss_ves") val stopLossVes: Double,
    @ColumnInfo(name = "take_profit_ves") val takeProfitVes: Double,
    @ColumnInfo(name = "max_exposure_pct") val maxExposurePct: Double = 0.02,
    @ColumnInfo(name = "kelly_fraction") val kellyFraction: Double = 0.25,
    val status: String = "IDLE",
    @ColumnInfo(name = "created_at") val createdAt: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
)

@Entity(
    tableName = "roi_calibrations",
    indices = [Index(value = ["profile_name", "roi_key"], unique = true)],
)
data class RoiCalibrationEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "profile_name") val profileName: String = "default",
    @ColumnInfo(name = "roi_key") val roiKey: String,
    @ColumnInfo(name = "x_norm") val xNorm: Float,
    @ColumnInfo(name = "y_norm") val yNorm: Float,
    @ColumnInfo(name = "w_norm") val wNorm: Float,
    @ColumnInfo(name = "h_norm") val hNorm: Float,
    @ColumnInfo(name = "dhash_threshold") val dhashThreshold: Int = 6,
    @ColumnInfo(name = "target_fps") val targetFps: Float = 1.0f,
    @ColumnInfo(name = "avg_ocr_error") val avgOcrError: Double = 0.0,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
)

@Entity(tableName = "frame_detections")
data class FrameDetectionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "roi_profile") val roiProfile: String = "default",
    @ColumnInfo(name = "dhash_hex") val dhashHex: String,
    @ColumnInfo(name = "hamming_delta") val hammingDelta: Int,
    @ColumnInfo(name = "skipped_duplicate") val skippedDuplicate: Boolean,
    @ColumnInfo(name = "parser_source") val parserSource: String,
    @ColumnInfo(name = "detected_state") val detectedState: String,
    @ColumnInfo(name = "detected_balance") val detectedBalance: Double?,
    @ColumnInfo(name = "detected_multiplier") val detectedMultiplier: Double?,
    val confidence: Double,
    @ColumnInfo(name = "ocr_abs_error") val ocrAbsError: Double?,
    @ColumnInfo(name = "warnings_json") val warningsJson: String,
    @ColumnInfo(name = "captured_at") val capturedAt: String,
)

@Entity(
    tableName = "rounds",
    indices = [Index(value = ["session_id", "round_index"], unique = true)],
)
data class RoundEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String,
    @ColumnInfo(name = "round_index") val roundIndex: Int,
    @ColumnInfo(name = "board_size") val boardSize: String,
    @ColumnInfo(name = "bad_portals") val badPortals: Int,
    @ColumnInfo(name = "steps_cleared") val stepsCleared: Int,
    @ColumnInfo(name = "stake_ves") val stakeVes: Double,
    @ColumnInfo(name = "observed_multiplier") val observedMultiplier: Double,
    @ColumnInfo(name = "implied_probability") val impliedProbability: Double,
    val outcome: String,
    @ColumnInfo(name = "net_pnl_ves") val netPnlVes: Double,
    @ColumnInfo(name = "bankroll_after_ves") val bankrollAfterVes: Double,
    @ColumnInfo(name = "ocr_abs_error") val ocrAbsError: Double? = null,
    val notes: String = "",
    @ColumnInfo(name = "created_at") val createdAt: String,
)

@Entity(tableName = "secolai_johnson_contracts")
data class SecolaiContractEntity(
    @PrimaryKey @ColumnInfo(name = "contract_id") val contractId: String,
    val version: String,
    @ColumnInfo(name = "sha256_checksum") val sha256Checksum: String,
    @ColumnInfo(name = "rules_json") val rulesJson: String,
    @ColumnInfo(name = "risk_bounds_json") val riskBoundsJson: String,
    @ColumnInfo(name = "is_valid") val isValid: Boolean,
    @ColumnInfo(name = "validation_notes") val validationNotes: String,
    @ColumnInfo(name = "created_at") val createdAt: String,
)

@Entity(tableName = "connector_deliveries")
data class ConnectorDeliveryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String?,
    @ColumnInfo(name = "connector_type") val connectorType: String,
    @ColumnInfo(name = "target_masked") val targetMasked: String,
    @ColumnInfo(name = "event_type") val eventType: String,
    @ColumnInfo(name = "hmac_signature") val hmacSignature: String?,
    @ColumnInfo(name = "http_status") val httpStatus: Int?,
    val success: Boolean,
    @ColumnInfo(name = "fallback_used") val fallbackUsed: Boolean,
    @ColumnInfo(name = "latency_ms") val latencyMs: Long,
    @ColumnInfo(name = "error_message") val errorMessage: String?,
    @ColumnInfo(name = "created_at") val createdAt: String,
)

@Entity(tableName = "neuro_memory")
data class NeuroMemoryEntity(
    @PrimaryKey val id: String = "primary",
    val level: Int,
    @ColumnInfo(name = "level_title") val levelTitle: String,
    @ColumnInfo(name = "experience_points") val experiencePoints: Int,
    @ColumnInfo(name = "next_level_xp") val nextLevelXp: Int,
    @ColumnInfo(name = "samples_learned") val samplesLearned: Int,
    @ColumnInfo(name = "rounds_learned") val roundsLearned: Int,
    @ColumnInfo(name = "visual_accuracy_pct") val visualAccuracyPct: Double,
    @ColumnInfo(name = "ema_bad_ratio") val emaBadRatio: Double,
    @ColumnInfo(name = "ema_safe_ratio") val emaSafeRatio: Double,
    @ColumnInfo(name = "beta_alpha_json") val betaAlphaJson: String,
    @ColumnInfo(name = "beta_beta_json") val betaBetaJson: String,
    @ColumnInfo(name = "rng_uniformity_z") val rngUniformityZ: Double,
    @ColumnInfo(name = "rng_fairness_label") val rngFairnessLabel: String,
    @ColumnInfo(name = "tilt_risk_score") val tiltRiskScore: Int,
    @ColumnInfo(name = "dominant_intent") val dominantIntent: String,
    @ColumnInfo(name = "calmness_label") val calmnessLabel: String,
    @ColumnInfo(name = "updated_at") val updatedAt: String,
)

@Entity(tableName = "agent_signals")
data class AgentSignalEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "session_id") val sessionId: String?,
    val title: String,
    val detail: String,
    val severity: String,
    val intent: String,
    val phase: String,
    val confidence: Double,
    @ColumnInfo(name = "action_advice") val actionAdvice: String,
    @ColumnInfo(name = "created_at") val createdAt: String,
)

