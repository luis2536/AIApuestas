package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.TeleportRepository
import com.example.data.local.ConnectorDeliveryEntity
import com.example.data.local.FrameDetectionEntity
import com.example.data.local.RoiCalibrationEntity
import com.example.data.local.RoundEntity
import com.example.data.local.SecolaiContractEntity
import com.example.data.local.SessionEntity
import com.example.data.local.TeleportDatabase
import com.example.domain.BackendHealthStatus
import com.example.domain.BoardSize
import com.example.domain.ContractValidationResult
import com.example.domain.DropOldestFrameQueue
import com.example.domain.FrameQueueSnapshot
import com.example.data.local.AgentSignalEntity
import com.example.domain.GeminiProbeResult
import com.example.domain.GeminiVisionReport
import com.example.domain.ImpliedOdds
import com.example.domain.KellyEvaluation
import com.example.domain.LiveAgentPhase
import com.example.domain.MonteCarloResult
import com.example.domain.MonteCarloSimulator
import com.example.domain.NeuroAdaptiveEngine
import com.example.domain.NeuroAdaptiveSnapshot
import com.example.domain.PortalColorScanner
import com.example.domain.RealTimeAgentSignal
import com.example.domain.RiskBounds
import com.example.domain.RoundOutcome
import com.example.domain.SecolaiJohnsonEngine
import com.example.domain.SessionStats
import com.example.domain.SignalSeverity
import com.example.domain.TelemetryMath
import com.example.domain.TelemetryState
import com.example.domain.VaultSessionConfig
import com.example.domain.VisionRoiEngine
import com.example.domain.VisualPortalScan
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import java.util.UUID

data class TelemetryUiState(
    val fsmState: TelemetryState = TelemetryState.IDLE,
    val selectedSessionId: String? = null,
    val browserUrl: String = "https://www.google.com",
    val boardSize: BoardSize = BoardSize.LARGE,
    val badPortals: Int = 5,
    val targetStep: Int = 1,
    val simBankrollVes: Double = 1000.0,
    val riskBounds: RiskBounds = RiskBounds(),
    val targetFps: Float = 1.0f,
    val dhashThreshold: Int = 6,
    val lastDhashHex: String? = null,
    val lastMeanLuma: Double? = null,
    val lastFrameMessage: String = "Abre Google o tu juego arriba, activa «Vigilar en vivo» o toca «Capturar y Analizar».",
    val selectedBitmap: Bitmap? = null,
    val selectedRoiKey: String = "saldo_ves",
    val queueSnapshot: FrameQueueSnapshot = FrameQueueSnapshot(0, 8, 0),
    val lastPortalScan: VisualPortalScan? = null,
    val lastGeminiVision: GeminiVisionReport? = null,
    val badPortalHeatmap5x5: List<Int> = List(25) { 0 },
    val capturesAnalyzedCount: Int = 0,
    val showOverlayOnPreview: Boolean = true,
    val isAnalyzingVision: Boolean = false,
    val isLiveAgentWatching: Boolean = false,
    val liveAgentPhase: LiveAgentPhase = LiveAgentPhase.STANDBY,
    val liveAgentSignals: List<RealTimeAgentSignal> = emptyList(),
    val liveFramesWatched: Int = 0,
    val lastValidation: ContractValidationResult? = null,
    val lastGeminiProbe: GeminiProbeResult? = null,
    val vaultConfig: VaultSessionConfig = VaultSessionConfig(),
    val vaultStatusMessage: String? = null,
    val contractStatusMessage: String? = null,
    val historyStatusMessage: String? = null,
    val isBusy: Boolean = false,
    val isAutoSampling: Boolean = false,
    val lastMonteCarlo: MonteCarloResult? = null,
    val backendHealth: BackendHealthStatus? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
class TelemetryViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TeleportRepository(TeleportDatabase.getInstance(application))
    private val frameQueue = DropOldestFrameQueue<String>(capacity = 8)
    private var samplingJob: Job? = null

    private val _uiState = MutableStateFlow(TelemetryUiState())
    val uiState: StateFlow<TelemetryUiState> = _uiState.asStateFlow()

    val sessions: StateFlow<List<SessionEntity>> = repository.observeSessions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val rois: StateFlow<List<RoiCalibrationEntity>> = repository.observeRois()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val contracts: StateFlow<List<SecolaiContractEntity>> = repository.observeContracts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val deliveries: StateFlow<List<ConnectorDeliveryEntity>> = repository.observeDeliveries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val neuroSnapshot: StateFlow<NeuroAdaptiveSnapshot> = repository.observeNeuroSnapshot()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NeuroAdaptiveSnapshot())

    val storedAgentSignals: StateFlow<List<AgentSignalEntity>> = repository.observeAgentSignals()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val captureTimestampsMs = ArrayDeque<Long>(20)
    private var lastAutoGeminiAtMs: Long = 0L

    private val activeSessionId = MutableStateFlow<String?>(null)

    val rounds: StateFlow<List<RoundEntity>> = activeSessionId
        .flatMapLatest { id -> if (id != null) repository.observeRounds(id) else flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val detections: StateFlow<List<FrameDetectionEntity>> = activeSessionId
        .flatMapLatest { id -> if (id != null) repository.observeDetections(id) else flowOf(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val sessionStats: StateFlow<SessionStats> = combine(
        sessions,
        rounds,
        detections,
        _uiState,
    ) { allSessions, currentRounds, currentDetections, ui ->
        val session = allSessions.firstOrNull { it.id == ui.selectedSessionId }
        val initial = session?.initialBankroll ?: ui.simBankrollVes
        val ocrErrors = currentDetections.mapNotNull { it.ocrAbsError } +
            currentRounds.mapNotNull { it.ocrAbsError }
        TelemetryMath.computeSessionStats(initial, currentRounds, ocrErrors, ui.riskBounds)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        TelemetryMath.computeSessionStats(1000.0, emptyList(), emptyList(), RiskBounds()),
    )

    private var defaultSessionRequested = false

    init {
        viewModelScope.launch {
            repository.ensureDefaults()
            repository.observeSessions().collect { list ->
                if (list.isEmpty() && !defaultSessionRequested) {
                    defaultSessionRequested = true
                    val created = repository.createSession("Mi Sesión", 1000.0, _uiState.value.riskBounds)
                    selectSession(created)
                } else if (_uiState.value.selectedSessionId == null && list.isNotEmpty()) {
                    selectSession(list.first())
                }
            }
        }
    }

    fun updateBrowserUrl(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        val normalized = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else if (trimmed.contains('.') && !trimmed.contains(' ')) {
            "https://$trimmed"
        } else {
            "https://www.google.com/search?q=${java.net.URLEncoder.encode(trimmed, "UTF-8")}"
        }
        _uiState.update { it.copy(browserUrl = normalized) }
    }

    fun toggleOverlayOnPreview() {
        _uiState.update { it.copy(showOverlayOnPreview = !it.showOverlayOnPreview) }
    }

    fun resetHeatmap() {
        _uiState.update {
            it.copy(
                badPortalHeatmap5x5 = List(25) { 0 },
                capturesAnalyzedCount = 0,
                lastFrameMessage = "Mapa de capturas reiniciado. Toma una nueva captura para empezar a comparar.",
            )
        }
    }

    fun toggleLiveAgentWatching() {
        val next = !_uiState.value.isLiveAgentWatching
        _uiState.update {
            it.copy(
                isLiveAgentWatching = next,
                liveAgentPhase = if (next) LiveAgentPhase.WATCHING else LiveAgentPhase.STANDBY,
                lastFrameMessage = if (next) {
                    "Agente en vivo activado: observando la pantalla cada 2 segundos para detectar portales e intenciones."
                } else {
                    "Agente en vivo pausado. Puedes seguir usando «Capturar y Analizar» cuando quieras."
                },
            )
        }
    }

    fun clearCurrentSessionHistory() {
        val sessionId = _uiState.value.selectedSessionId ?: return
        viewModelScope.launch {
            val restoredBank = repository.clearSessionHistory(sessionId)
            val currentNeuro = repository.getCurrentNeuroSnapshot()
            val refreshed = currentNeuro.copy(
                roundsLearned = 0,
                tiltRiskScore = 10,
                calmnessLabel = "Calma (10/100) · Historial limpio",
                updatedAt = repository.nowIso(),
            )
            repository.saveNeuroSnapshot(refreshed)
            _uiState.update {
                it.copy(
                    simBankrollVes = restoredBank,
                    fsmState = TelemetryState.IDLE,
                    badPortalHeatmap5x5 = List(25) { 0 },
                    capturesAnalyzedCount = 0,
                    liveFramesWatched = 0,
                    lastPortalScan = null,
                    lastGeminiVision = null,
                    liveAgentSignals = emptyList(),
                    lastDhashHex = null,
                    historyStatusMessage = "Historial borrado y saldo de sesión restaurado (${String.format("%.2f", restoredBank)} VES).",
                )
            }
        }
    }

    fun resetNeuroDatabase() {
        viewModelScope.launch {
            repository.resetNeuroLearning()
            captureTimestampsMs.clear()
            _uiState.update {
                it.copy(
                    badPortalHeatmap5x5 = List(25) { 0 },
                    capturesAnalyzedCount = 0,
                    liveAgentSignals = emptyList(),
                    historyStatusMessage = "Base Neuro-IA reiniciada a Nivel 1 (memoria limpia).",
                )
            }
        }
    }

    fun selectSession(session: SessionEntity) {
        activeSessionId.value = session.id
        _uiState.update {
            it.copy(
                selectedSessionId = session.id,
                simBankrollVes = session.currentBankroll,
                riskBounds = RiskBounds(
                    rtpDeclared = session.rtpDeclared,
                    stopLossVes = session.stopLossVes,
                    takeProfitVes = session.takeProfitVes,
                    maxExposurePct = session.maxExposurePct,
                    kellyFraction = session.kellyFraction,
                ),
            )
        }
    }

    fun createSession(label: String, initialBankroll: Double) {
        if (initialBankroll <= 0.0) return
        viewModelScope.launch {
            val bounds = _uiState.value.riskBounds
            val created = repository.createSession(label, initialBankroll, bounds)
            activeSessionId.value = created.id
            _uiState.update {
                it.copy(
                    selectedSessionId = created.id,
                    simBankrollVes = created.currentBankroll,
                    fsmState = TelemetryState.IDLE,
                    historyStatusMessage = "Sesión '${created.label}' creada (${String.format("%.2f", created.initialBankroll)} VES).",
                )
            }
        }
    }

    fun logObservedRound(
        stakeVes: Double,
        stepsCleared: Int,
        outcome: RoundOutcome,
        ocrAbsError: Double?,
        notes: String,
    ) {
        val state = _uiState.value
        val sessionId = state.selectedSessionId
        if (sessionId == null) {
            _uiState.update { it.copy(historyStatusMessage = "Crea o selecciona una sesión antes de registrar rondas.") }
            return
        }
        if (state.fsmState == TelemetryState.LOCKED_STOP_LOSS) {
            _uiState.update { it.copy(historyStatusMessage = "LOCKED_STOP_LOSS activo. Desbloquea manualmente en Motor de Riesgo.") }
            return
        }
        if (stakeVes <= 0.0) return
        viewModelScope.launch {
            val existing = rounds.value
            val currentBank = sessions.value.firstOrNull { it.id == sessionId }?.currentBankroll ?: state.simBankrollVes
            val odds = TelemetryMath.computeImpliedOdds(state.boardSize, state.badPortals, stepsCleared.coerceAtLeast(1), state.riskBounds.rtpDeclared)
            val obsMult = if (outcome == RoundOutcome.LOSS) 0.0 else odds.rtpAdjustedMultiplier
            val netPnl = if (outcome == RoundOutcome.LOSS) -stakeVes else stakeVes * (obsMult - 1.0)
            val after = (currentBank + netPnl).coerceAtLeast(0.0)
            val round = RoundEntity(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                roundIndex = (existing.maxOfOrNull { it.roundIndex } ?: 0) + 1,
                boardSize = state.boardSize.apiName,
                badPortals = state.badPortals,
                stepsCleared = stepsCleared,
                stakeVes = stakeVes,
                observedMultiplier = obsMult,
                impliedProbability = odds.cumulativeSurvivalProb,
                outcome = outcome.apiName,
                netPnlVes = netPnl,
                bankrollAfterVes = after,
                ocrAbsError = ocrAbsError,
                notes = notes,
                createdAt = repository.nowIso(),
            )
            val initialBank = sessions.value.firstOrNull { it.id == sessionId }?.initialBankroll ?: currentBank
            val totalPnl = after - initialBank
            val nextFsm = if (state.riskBounds.stopLossVes > 0 && totalPnl <= -state.riskBounds.stopLossVes) {
                TelemetryState.LOCKED_STOP_LOSS
            } else {
                TelemetryState.IDLE
            }
            repository.recordRound(round, after, nextFsm.label)
            val updatedRounds = existing + round
            val statsNow = sessionStats.value
            val behavioral = NeuroAdaptiveEngine.evaluateBehavioralSignals(
                scan = state.lastPortalScan,
                phase = state.liveAgentPhase,
                rounds = updatedRounds,
                stats = statsNow,
                bounds = state.riskBounds,
                recentCaptureTimestampsMs = captureTimestampsMs.toList(),
                targetStep = state.targetStep,
                boardSize = state.boardSize,
            )
            val updatedNeuro = NeuroAdaptiveEngine.learnFromObservation(
                current = repository.getCurrentNeuroSnapshot(),
                scan = null,
                rounds = updatedRounds,
                behavioral = behavioral,
                updatedAtIso = repository.nowIso(),
            )
            repository.saveNeuroSnapshot(updatedNeuro)
            behavioral.signals.firstOrNull { it.severity != SignalSeverity.CALM }?.let { sig ->
                repository.recordAgentSignal(sessionId, sig)
            }
            _uiState.update {
                it.copy(
                    simBankrollVes = after,
                    fsmState = nextFsm,
                    liveAgentSignals = behavioral.signals,
                    historyStatusMessage = if (nextFsm == TelemetryState.LOCKED_STOP_LOSS) {
                        "Llegaste a tu límite de pérdida. La app se bloqueó para ayudarte a parar."
                    } else {
                        "Ronda #${round.roundIndex} guardada (${String.format("%+.2f", netPnl)} VES) · Neuro ${updatedNeuro.levelTitle}."
                    },
                )
            }
        }
    }

    fun onBitmapLoaded(bitmap: Bitmap) {
        _uiState.update {
            it.copy(
                selectedBitmap = bitmap,
                lastFrameMessage = "Imagen lista (${bitmap.width}×${bitmap.height}). Toca «Capturar y Analizar» para revisarla.",
            )
        }
    }

    fun processLiveWatcherBitmap(bitmap: Bitmap) {
        val state = _uiState.value
        if (!state.isLiveAgentWatching || state.isAnalyzingVision || state.fsmState == TelemetryState.LOCKED_STOP_LOSS) {
            return
        }
        viewModelScope.launch {
            val nowMs = System.currentTimeMillis()
            val localScan = PortalColorScanner.scanBitmap(
                bitmap = bitmap,
                previousHashHex = state.lastDhashHex,
                duplicateThreshold = state.dhashThreshold,
            )
            val (_, luma) = VisionRoiEngine.computeDHashFromBitmap(bitmap)
            val phase = NeuroAdaptiveEngine.inferPhase(localScan)

            if (!localScan.isSameScreen) {
                captureTimestampsMs.addLast(nowMs)
                while (captureTimestampsMs.size > 20) captureTimestampsMs.removeFirst()
            }

            val updatedHeatmap = if (localScan.isSameScreen) {
                state.badPortalHeatmap5x5
            } else {
                state.badPortalHeatmap5x5.mapIndexed { idx, old ->
                    old + (localScan.badZoneCounts5x5.getOrNull(idx) ?: 0)
                }
            }
            val updatedCount = if (localScan.isSameScreen) state.capturesAnalyzedCount else state.capturesAnalyzedCount + 1

            val currentRounds = rounds.value
            val behavioral = NeuroAdaptiveEngine.evaluateBehavioralSignals(
                scan = localScan,
                phase = phase,
                rounds = currentRounds,
                stats = sessionStats.value,
                bounds = state.riskBounds,
                recentCaptureTimestampsMs = captureTimestampsMs.toList(),
                targetStep = state.targetStep,
                boardSize = state.boardSize,
                nowMs = nowMs,
            )
            val updatedNeuro = NeuroAdaptiveEngine.learnFromObservation(
                current = repository.getCurrentNeuroSnapshot(),
                scan = localScan,
                rounds = currentRounds,
                behavioral = behavioral,
                updatedAtIso = repository.nowIso(),
            )
            if (!localScan.isSameScreen) {
                repository.saveNeuroSnapshot(updatedNeuro)
                behavioral.signals.firstOrNull { it.severity != SignalSeverity.CALM }?.let { sig ->
                    repository.recordAgentSignal(state.selectedSessionId, sig)
                }
                state.selectedSessionId?.let { sid ->
                    repository.recordFrameDetection(
                        FrameDetectionEntity(
                            id = UUID.randomUUID().toString(),
                            sessionId = sid,
                            dhashHex = localScan.sampleHashHex,
                            hammingDelta = localScan.hammingDeltaFromPrev,
                            skippedDuplicate = false,
                            parserSource = "live_neuro_agent",
                            detectedState = phase.label,
                            detectedBalance = state.simBankrollVes,
                            detectedMultiplier = computeCurrentOdds().rtpAdjustedMultiplier,
                            confidence = updatedNeuro.visualAccuracyPct / 100.0,
                            ocrAbsError = null,
                            warningsJson = JSONArray().put(behavioral.calmnessLabel).toString(),
                            capturedAt = repository.nowIso(),
                        ),
                    )
                }
            }

            _uiState.update {
                it.copy(
                    selectedBitmap = bitmap,
                    lastPortalScan = localScan,
                    lastDhashHex = localScan.sampleHashHex,
                    lastMeanLuma = luma,
                    badPortalHeatmap5x5 = updatedHeatmap,
                    capturesAnalyzedCount = updatedCount,
                    liveFramesWatched = it.liveFramesWatched + 1,
                    liveAgentPhase = phase,
                    liveAgentSignals = behavioral.signals,
                    lastFrameMessage = if (localScan.isSameScreen) {
                        "Agente vigilando (${phase.label}) · Pantalla sin cambios · ${behavioral.calmnessLabel}"
                    } else {
                        "${phase.label}: ${localScan.simpleSummary}"
                    },
                )
            }

            // If a round just revealed and Gemini key is configured, run vision summary at most once every 12s
            val hasGeminiKey = state.vaultConfig.geminiKeyMaskedInput.isNotBlank() &&
                state.vaultConfig.useDirectGeminiWhenKeyPresent
            if (hasGeminiKey && !localScan.isSameScreen && phase == LiveAgentPhase.ROUND_REVEALED && (nowMs - lastAutoGeminiAtMs) > 12_000L) {
                lastAutoGeminiAtMs = nowMs
                analyzeCapturedBitmap(bitmap)
            }
        }
    }

    fun analyzeCapturedBitmap(bitmap: Bitmap) {
        val state = _uiState.value
        if (state.fsmState == TelemetryState.LOCKED_STOP_LOSS) {
            _uiState.update { it.copy(lastFrameMessage = "Límite de pérdida alcanzado. Libéralo en la pestaña Guía si deseas seguir.") }
            return
        }
        viewModelScope.launch {
            val nowMs = System.currentTimeMillis()
            _uiState.update {
                it.copy(
                    selectedBitmap = bitmap,
                    fsmState = TelemetryState.CAPTURING,
                    isAnalyzingVision = true,
                    lastFrameMessage = "Agentes revisando colores, comportamiento e historial...",
                )
            }
            val localScan = PortalColorScanner.scanBitmap(
                bitmap = bitmap,
                previousHashHex = state.lastDhashHex,
                duplicateThreshold = state.dhashThreshold,
            )
            val (_, luma) = VisionRoiEngine.computeDHashFromBitmap(bitmap)
            val phase = NeuroAdaptiveEngine.inferPhase(localScan)
            captureTimestampsMs.addLast(nowMs)
            while (captureTimestampsMs.size > 20) captureTimestampsMs.removeFirst()

            frameQueue.push(localScan.sampleHashHex)
            val snap = frameQueue.snapshot()
            frameQueue.pop()
            val postSnap = frameQueue.snapshot()

            val updatedHeatmap = if (localScan.isSameScreen) {
                state.badPortalHeatmap5x5
            } else {
                state.badPortalHeatmap5x5.mapIndexed { idx, old ->
                    old + (localScan.badZoneCounts5x5.getOrNull(idx) ?: 0)
                }
            }
            val updatedCount = if (localScan.isSameScreen) state.capturesAnalyzedCount else state.capturesAnalyzedCount + 1

            val currentRounds = rounds.value
            val stats = sessionStats.value
            val behavioral = NeuroAdaptiveEngine.evaluateBehavioralSignals(
                scan = localScan,
                phase = phase,
                rounds = currentRounds,
                stats = stats,
                bounds = state.riskBounds,
                recentCaptureTimestampsMs = captureTimestampsMs.toList(),
                targetStep = state.targetStep,
                boardSize = state.boardSize,
                nowMs = nowMs,
            )
            val updatedNeuro = NeuroAdaptiveEngine.learnFromObservation(
                current = repository.getCurrentNeuroSnapshot(),
                scan = localScan,
                rounds = currentRounds,
                behavioral = behavioral,
                updatedAtIso = repository.nowIso(),
            )
            repository.saveNeuroSnapshot(updatedNeuro)
            behavioral.signals.forEach { sig ->
                if (sig.severity != SignalSeverity.CALM) {
                    repository.recordAgentSignal(state.selectedSessionId, sig)
                }
            }

            _uiState.update {
                it.copy(
                    fsmState = TelemetryState.ANALYZING,
                    lastPortalScan = localScan,
                    lastDhashHex = localScan.sampleHashHex,
                    lastMeanLuma = luma,
                    badPortalHeatmap5x5 = updatedHeatmap,
                    capturesAnalyzedCount = updatedCount,
                    liveAgentPhase = phase,
                    liveAgentSignals = behavioral.signals,
                    queueSnapshot = snap,
                )
            }

            val historySummary = buildString {
                if (stats.totalRounds > 0) {
                    append("Llevas ${stats.totalRounds} rondas guardadas (${stats.wins} ganadas, ${stats.losses} perdidas, saldo ${String.format("%.2f", stats.netPnlVes)} VES). ")
                } else {
                    append("Aún no hay rondas manuales; capturas comparadas: $updatedCount. ")
                }
                append("Neuro-IA ${updatedNeuro.levelTitle} · Intención: ${behavioral.dominantIntent.label} · ${behavioral.calmnessLabel}.")
            }

            val visionReport = repository.analyzeBitmapWithGemini(
                bitmap = bitmap,
                config = state.vaultConfig,
                localScan = localScan,
                historicalStatsSummary = historySummary,
                sessionId = state.selectedSessionId,
            )

            val warnings = JSONArray()
                .put(visionReport.clearSummary)
                .put(visionReport.rngReminder)
                .toString()

            val sessionId = state.selectedSessionId
            if (sessionId != null) {
                repository.recordFrameDetection(
                    FrameDetectionEntity(
                        id = UUID.randomUUID().toString(),
                        sessionId = sessionId,
                        dhashHex = localScan.sampleHashHex,
                        hammingDelta = localScan.hammingDeltaFromPrev,
                        skippedDuplicate = localScan.isSameScreen,
                        parserSource = if (visionReport.usedGemini) "gemini_vision" else "local_rust",
                        detectedState = phase.label,
                        detectedBalance = visionReport.detectedBalanceVes ?: state.simBankrollVes,
                        detectedMultiplier = computeCurrentOdds().rtpAdjustedMultiplier,
                        confidence = if (visionReport.usedGemini) 0.90 else (updatedNeuro.visualAccuracyPct / 100.0),
                        ocrAbsError = null,
                        warningsJson = warnings,
                        capturedAt = repository.nowIso(),
                    ),
                )
            }

            _uiState.update {
                it.copy(
                    fsmState = if (visionReport.usedGemini) TelemetryState.IDLE else TelemetryState.DEGRADED_OFFLINE,
                    isAnalyzingVision = false,
                    lastGeminiVision = visionReport,
                    queueSnapshot = postSnap,
                    lastFrameMessage = visionReport.clearSummary,
                )
            }
        }
    }

    fun toggleCalibrationMode() {
        _uiState.update {
            if (it.fsmState == TelemetryState.LOCKED_STOP_LOSS) return@update it
            val next = if (it.fsmState == TelemetryState.CALIBRATING) TelemetryState.IDLE else TelemetryState.CALIBRATING
            it.copy(fsmState = next)
        }
    }

    fun selectRoi(roiKey: String) {
        _uiState.update { it.copy(selectedRoiKey = roiKey) }
    }

    fun nudgeSelectedRoi(dx: Float, dy: Float, dw: Float = 0f, dh: Float = 0f) {
        val current = rois.value.firstOrNull { it.roiKey == _uiState.value.selectedRoiKey } ?: return
        val newW = (current.wNorm + dw).coerceIn(0.08f, 0.90f)
        val newH = (current.hNorm + dh).coerceIn(0.08f, 0.90f)
        val newX = (current.xNorm + dx).coerceIn(0f, 1f - newW)
        val newY = (current.yNorm + dy).coerceIn(0f, 1f - newH)
        viewModelScope.launch {
            repository.saveRoi(
                current.copy(
                    xNorm = newX,
                    yNorm = newY,
                    wNorm = newW,
                    hNorm = newH,
                    dhashThreshold = _uiState.value.dhashThreshold,
                    targetFps = _uiState.value.targetFps,
                ),
            )
        }
    }

    fun updateSamplingConfig(fps: Float, dhashThreshold: Int) {
        _uiState.update { it.copy(targetFps = fps, dhashThreshold = dhashThreshold) }
    }

    fun captureAndAnalyzeFrame() {
        val state = _uiState.value
        val existing = state.selectedBitmap
        if (existing != null) {
            analyzeCapturedBitmap(existing)
            return
        }
        _uiState.update {
            it.copy(
                lastFrameMessage = "Primero abre el juego arriba o sube una captura con el botón «Subir captura».",
            )
        }
    }

    fun updateRiskParameters(
        boardSize: BoardSize = _uiState.value.boardSize,
        badPortals: Int = _uiState.value.badPortals,
        step: Int = _uiState.value.targetStep,
        bounds: RiskBounds = _uiState.value.riskBounds,
    ) {
        _uiState.update {
            it.copy(
                boardSize = boardSize,
                badPortals = badPortals.coerceIn(1, 5),
                targetStep = step.coerceIn(1, boardSize.maxRows),
                riskBounds = bounds,
            )
        }
    }

    fun unlockStopLossLatch() {
        _uiState.update {
            it.copy(
                fsmState = TelemetryState.IDLE,
                historyStatusMessage = "Bloqueo STOP_LOSS liberado manualmente por el operador.",
            )
        }
    }

    fun computeCurrentOdds(): ImpliedOdds {
        val s = _uiState.value
        return TelemetryMath.computeImpliedOdds(s.boardSize, s.badPortals, s.targetStep, s.riskBounds.rtpDeclared)
    }

    fun computeCurrentKelly(): KellyEvaluation {
        val s = _uiState.value
        val odds = computeCurrentOdds()
        return TelemetryMath.evaluateBoundedKelly(
            bankrollVes = s.simBankrollVes,
            winProb = odds.cumulativeSurvivalProb,
            payoutMultiplier = odds.rtpAdjustedMultiplier,
            bounds = s.riskBounds,
        )
    }

    fun createContract(version: String, ruleDescription: String, maxOcrError: Double, hammingSkip: Int) {
        viewModelScope.launch {
            val res = repository.createSignedContract(
                version = version.ifBlank { "1.0.0" },
                ruleDescription = ruleDescription.ifBlank { "Auditoría OCR con error <= 5%" },
                maxOcrError = maxOcrError.coerceIn(0.001, 0.5),
                hammingSkip = hammingSkip.coerceIn(0, 64),
                bounds = _uiState.value.riskBounds,
            )
            res.fold(
                onSuccess = { contract ->
                    val validation = SecolaiJohnsonEngine.validateContract(
                        contract.contractId,
                        contract.version,
                        contract.sha256Checksum,
                        contract.rulesJson,
                        contract.riskBoundsJson,
                        contract.createdAt,
                    )
                    _uiState.update {
                        it.copy(
                            lastValidation = validation,
                            contractStatusMessage = "Contrato ${contract.contractId} firmado (SHA-256 OK).",
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(contractStatusMessage = "Rechazado: ${err.message}")
                    }
                },
            )
        }
    }

    fun validateContract(entity: SecolaiContractEntity, simulateTamper: Boolean = false) {
        viewModelScope.launch {
            val rulesToCheck = if (simulateTamper) entity.rulesJson.replace("0.05", "0.99").let {
                if (it == entity.rulesJson) entity.rulesJson + " " else it
            } else entity.rulesJson
            val boundsToCheck = if (simulateTamper) {
                entity.riskBoundsJson.replace("0.99", "1.00").let {
                    if (it == entity.riskBoundsJson) entity.riskBoundsJson.replace("200", "9999") else it
                }
            } else entity.riskBoundsJson
            val report = SecolaiJohnsonEngine.validateContract(
                entity.contractId,
                entity.version,
                entity.sha256Checksum,
                rulesToCheck,
                boundsToCheck,
                entity.createdAt,
            )
            if (!simulateTamper) {
                repository.updateContractValidation(
                    entity,
                    report.isValid,
                    if (report.isValid) "SHA-256 íntegro" else report.errors.joinToString("; "),
                )
            }
            _uiState.update {
                it.copy(
                    lastValidation = report,
                    contractStatusMessage = if (simulateTamper) {
                        "Prueba de alteración: SHA-256 detectó modificación (${if (report.isValid) "NO" else "OK"})."
                    } else if (report.isValid) {
                        "Contrato válido: checksum SHA-256 coincide."
                    } else {
                        "Contrato inválido: ${report.errors.firstOrNull().orEmpty()}"
                    },
                )
            }
        }
    }

    fun updateVaultConfig(transform: (VaultSessionConfig) -> VaultSessionConfig) {
        _uiState.update { it.copy(vaultConfig = transform(it.vaultConfig)) }
    }

    fun testGeminiConnection() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, fsmState = TelemetryState.ANALYZING) }
            val cfg = _uiState.value.vaultConfig
            val result = if (cfg.useDirectGeminiWhenKeyPresent && cfg.geminiKeyMaskedInput.isNotBlank()) {
                repository.testGeminiDirect(cfg, _uiState.value.selectedSessionId)
            } else {
                repository.testGeminiViaRustProxy(cfg, _uiState.value.selectedSessionId)
            }
            _uiState.update {
                it.copy(
                    isBusy = false,
                    lastGeminiProbe = result,
                    fsmState = if (result.connected) TelemetryState.IDLE else TelemetryState.DEGRADED_OFFLINE,
                    vaultStatusMessage = if (result.connected) {
                        "¡Listo! Conectado a ${result.modelUsed} en ${result.latencyMs} ms."
                    } else {
                        "Modo sin IA activo: ${result.warnings.firstOrNull().orEmpty()}"
                    },
                )
            }
        }
    }

    fun sendWebhookTest() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val stats = sessionStats.value
            val payload = """{"event":"session_audit","rtp_declared":0.99,"rounds":${stats.totalRounds},"net_pnl_ves":${String.format(java.util.Locale.US, "%.2f", stats.netPnlVes)}}"""
            val res = repository.dispatchSignedWebhook(_uiState.value.vaultConfig, _uiState.value.selectedSessionId, payload)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    vaultStatusMessage = res.fold(
                        onSuccess = { msg -> "Webhook firmado enviado: $msg" },
                        onFailure = { e -> "Webhook falló: ${e.message}" },
                    ),
                )
            }
        }
    }

    fun sendManualWhatsAppSummary(eventType: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val stats = sessionStats.value
            val summary = "Teleport Telemetry Resumen · Rondas: ${stats.totalRounds} · PnL: ${String.format("%.2f", stats.netPnlVes)} VES · Drawdown Max: ${String.format("%.2f", stats.maxDrawdownVes)} VES (RNG RTP 99%)."
            val res = repository.logManualWhatsAppDispatch(
                _uiState.value.vaultConfig,
                _uiState.value.selectedSessionId,
                eventType,
                summary,
            )
            _uiState.update {
                it.copy(
                    isBusy = false,
                    vaultStatusMessage = res.fold(
                        onSuccess = { msg -> msg },
                        onFailure = { e -> e.message ?: "Envío bloqueado" },
                    ),
                )
            }
        }
    }

    fun toggleAutoSampling() {
        if (_uiState.value.isAutoSampling) {
            stopAutoSampling()
            return
        }
        if (_uiState.value.fsmState == TelemetryState.LOCKED_STOP_LOSS) return
        _uiState.update { it.copy(isAutoSampling = true) }
        samplingJob = viewModelScope.launch {
            while (isActive && _uiState.value.fsmState != TelemetryState.LOCKED_STOP_LOSS) {
                captureAndAnalyzeFrame()
                val periodMs = (1000f / _uiState.value.targetFps.coerceIn(0.5f, 5f)).toLong()
                delay(periodMs)
            }
            _uiState.update { it.copy(isAutoSampling = false) }
        }
    }

    private fun stopAutoSampling() {
        samplingJob?.cancel()
        samplingJob = null
        _uiState.update { it.copy(isAutoSampling = false) }
    }

    fun runMonteCarloSimulation(stakeVes: Double = 20.0, roundsPerTrial: Int = 80, trials: Int = 120) {
        val state = _uiState.value
        val result = MonteCarloSimulator.runVarianceSimulation(
            initialBankrollVes = state.simBankrollVes,
            stakeVes = stakeVes,
            boardSize = state.boardSize,
            badPortals = state.badPortals,
            step = state.targetStep,
            roundsPerTrial = roundsPerTrial,
            trials = trials,
            bounds = state.riskBounds,
            seed = System.currentTimeMillis(),
        )
        _uiState.update { it.copy(lastMonteCarlo = result) }
    }

    fun checkBackendHealth() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val status = repository.checkBackendHealth(_uiState.value.vaultConfig.backendBaseUrl)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    backendHealth = status,
                    fsmState = if (status.reachable) TelemetryState.IDLE else TelemetryState.DEGRADED_OFFLINE,
                    vaultStatusMessage = status.message,
                )
            }
        }
    }

    fun syncActiveSessionToBackend() {
        val session = sessions.value.firstOrNull { it.id == _uiState.value.selectedSessionId }
        if (session == null) {
            _uiState.update { it.copy(vaultStatusMessage = "Crea o selecciona una sesión primero para sincronizar.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val res = repository.syncSessionToBackend(_uiState.value.vaultConfig.backendBaseUrl, session)
            _uiState.update {
                it.copy(
                    isBusy = false,
                    vaultStatusMessage = res.fold(onSuccess = { m -> m }, onFailure = { e -> e.message ?: "Error de sync" }),
                )
            }
        }
    }

    fun buildExportCsv(): String = repository.buildCsvExport(rounds.value)

    fun buildExportJson(): String {
        val session = sessions.value.firstOrNull { it.id == _uiState.value.selectedSessionId }
        return repository.buildJsonExport(session, rounds.value)
    }

    override fun onCleared() {
        stopAutoSampling()
        super.onCleared()
    }
}
