package com.example.data

import android.graphics.Bitmap
import android.util.Base64
import com.example.data.local.AgentSignalEntity
import com.example.data.local.ConnectorDeliveryEntity
import com.example.data.local.FrameDetectionEntity
import com.example.data.local.NeuroMemoryEntity
import com.example.data.local.RoiCalibrationEntity
import com.example.data.local.RoundEntity
import com.example.data.local.SecolaiContractEntity
import com.example.data.local.SessionEntity
import com.example.data.local.TeleportDatabase
import com.example.domain.BackendHealthStatus
import com.example.domain.ConnectorSecurity
import com.example.domain.GeminiProbeResult
import com.example.domain.GeminiVisionReport
import com.example.domain.NeuroAdaptiveSnapshot
import com.example.domain.PlayerIntent
import com.example.domain.RealTimeAgentSignal
import com.example.domain.RiskBounds
import com.example.domain.SecolaiJohnsonEngine
import com.example.domain.VaultSessionConfig
import com.example.domain.VisualPortalScan
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit

class TeleportRepository(private val db: TeleportDatabase) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private var consecutiveAiFailures = 0
    private var circuitOpenedAtMs = 0L

    fun observeSessions(): Flow<List<SessionEntity>> = db.sessionDao().observeAll()
    fun observeRois(): Flow<List<RoiCalibrationEntity>> = db.roiDao().observeByProfile("default")
    fun observeRounds(sessionId: String): Flow<List<RoundEntity>> = db.roundDao().observeBySession(sessionId)
    fun observeDetections(sessionId: String): Flow<List<FrameDetectionEntity>> =
        db.frameDetectionDao().observeBySession(sessionId)
    fun observeContracts(): Flow<List<SecolaiContractEntity>> = db.contractDao().observeAll()
    fun observeDeliveries(): Flow<List<ConnectorDeliveryEntity>> = db.deliveryDao().observeRecent()
    fun observeAgentSignals(): Flow<List<AgentSignalEntity>> = db.agentSignalDao().observeRecent()

    fun observeNeuroSnapshot(): Flow<NeuroAdaptiveSnapshot> =
        db.neuroDao().observePrimary().map { entity ->
            entity?.toDomain() ?: NeuroAdaptiveSnapshot(updatedAt = nowIso())
        }

    suspend fun getCurrentNeuroSnapshot(): NeuroAdaptiveSnapshot =
        db.neuroDao().getPrimary()?.toDomain() ?: NeuroAdaptiveSnapshot(updatedAt = nowIso())

    suspend fun saveNeuroSnapshot(snapshot: NeuroAdaptiveSnapshot) {
        val alphas = JSONArray().apply { snapshot.betaAlphaZones.forEach { put(it) } }.toString()
        val betas = JSONArray().apply { snapshot.betaBetaZones.forEach { put(it) } }.toString()
        db.neuroDao().upsert(
            NeuroMemoryEntity(
                id = "primary",
                level = snapshot.level,
                levelTitle = snapshot.levelTitle,
                experiencePoints = snapshot.experiencePoints,
                nextLevelXp = snapshot.nextLevelXp,
                samplesLearned = snapshot.samplesLearned,
                roundsLearned = snapshot.roundsLearned,
                visualAccuracyPct = snapshot.visualAccuracyPct,
                emaBadRatio = snapshot.emaBadPortalRatio,
                emaSafeRatio = snapshot.emaSafePortalRatio,
                betaAlphaJson = alphas,
                betaBetaJson = betas,
                rngUniformityZ = snapshot.rngUniformityZScore,
                rngFairnessLabel = snapshot.rngFairnessLabel,
                tiltRiskScore = snapshot.tiltRiskScore,
                dominantIntent = snapshot.dominantIntent.name,
                calmnessLabel = snapshot.calmnessLabel,
                updatedAt = snapshot.updatedAt.ifBlank { nowIso() },
            ),
        )
    }

    suspend fun recordAgentSignal(sessionId: String?, signal: RealTimeAgentSignal) {
        db.agentSignalDao().insert(
            AgentSignalEntity(
                id = signal.id,
                sessionId = sessionId,
                title = signal.title,
                detail = signal.detail,
                severity = signal.severity.name,
                intent = signal.intent.name,
                phase = signal.phase.name,
                confidence = signal.confidence,
                actionAdvice = signal.actionAdvice,
                createdAt = nowIso(),
            ),
        )
    }

    suspend fun clearSessionHistory(sessionId: String): Double {
        db.roundDao().clearBySession(sessionId)
        db.frameDetectionDao().clearBySession(sessionId)
        db.agentSignalDao().clearBySession(sessionId)
        val existing = db.sessionDao().findById(sessionId)
        val restoredBankroll = existing?.initialBankroll ?: 1000.0
        db.sessionDao().updateBankrollAndStatus(sessionId, restoredBankroll, "IDLE", nowIso())
        return restoredBankroll
    }

    suspend fun resetNeuroLearning() {
        db.neuroDao().clearAll()
        db.agentSignalDao().clearAll()
        saveNeuroSnapshot(NeuroAdaptiveSnapshot(updatedAt = nowIso()))
    }

    private fun NeuroMemoryEntity.toDomain(): NeuroAdaptiveSnapshot {
        val alphaList = parseDoubleArray(betaAlphaJson, 25, 1.0)
        val betaList = parseDoubleArray(betaBetaJson, 25, 1.0)
        val intentEnum = runCatching { PlayerIntent.valueOf(dominantIntent) }
            .getOrDefault(PlayerIntent.CALM_EXPLORATION)
        return NeuroAdaptiveSnapshot(
            level = level,
            levelTitle = levelTitle,
            experiencePoints = experiencePoints,
            nextLevelXp = nextLevelXp,
            samplesLearned = samplesLearned,
            roundsLearned = roundsLearned,
            visualAccuracyPct = visualAccuracyPct,
            emaBadPortalRatio = emaBadRatio,
            emaSafePortalRatio = emaSafeRatio,
            betaAlphaZones = alphaList,
            betaBetaZones = betaList,
            rngUniformityZScore = rngUniformityZ,
            rngFairnessLabel = rngFairnessLabel,
            tiltRiskScore = tiltRiskScore,
            dominantIntent = intentEnum,
            calmnessLabel = calmnessLabel,
            updatedAt = updatedAt,
        )
    }

    private fun parseDoubleArray(raw: String, size: Int, fallback: Double): List<Double> {
        return runCatching {
            val arr = JSONArray(raw)
            List(size) { idx -> if (idx < arr.length()) arr.optDouble(idx, fallback) else fallback }
        }.getOrElse { List(size) { fallback } }
    }

    fun nowIso(): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(Date())
    }

    suspend fun ensureDefaults() {
        val now = nowIso()
        val defaultRois = listOf(
            RoiCalibrationEntity("roi-saldo", "default", "saldo_ves", 0.04f, 0.05f, 0.28f, 0.14f, 6, 1.0f, 0.012, now),
            RoiCalibrationEntity("roi-mult", "default", "multiplicador_lateral", 0.74f, 0.16f, 0.22f, 0.62f, 6, 1.0f, 0.018, now),
            RoiCalibrationEntity("roi-grid", "default", "matriz_portales", 0.19f, 0.24f, 0.51f, 0.58f, 6, 1.0f, 0.025, now),
            RoiCalibrationEntity("roi-bad", "default", "selector_portales_malos", 0.04f, 0.24f, 0.12f, 0.34f, 6, 1.0f, 0.009, now),
            RoiCalibrationEntity("roi-size", "default", "tamano_tablero", 0.04f, 0.64f, 0.12f, 0.18f, 6, 1.0f, 0.007, now),
            RoiCalibrationEntity("roi-state", "default", "estado_ronda", 0.36f, 0.05f, 0.32f, 0.12f, 6, 1.0f, 0.015, now),
        )
        db.roiDao().upsertAll(defaultRois)
    }

    suspend fun createSession(
        label: String,
        initialBankroll: Double,
        bounds: RiskBounds,
    ): SessionEntity {
        val now = nowIso()
        val entity = SessionEntity(
            id = UUID.randomUUID().toString(),
            label = label.ifBlank { "Sesión-VES" },
            initialBankroll = initialBankroll,
            currentBankroll = initialBankroll,
            rtpDeclared = bounds.rtpDeclared,
            stopLossVes = bounds.stopLossVes,
            takeProfitVes = bounds.takeProfitVes,
            maxExposurePct = bounds.maxExposurePct,
            kellyFraction = bounds.kellyFraction,
            status = "IDLE",
            createdAt = now,
            updatedAt = now,
        )
        db.sessionDao().upsert(entity)
        return entity
    }

    suspend fun recordRound(round: RoundEntity, newBankroll: Double, newStatus: String) {
        db.roundDao().insert(round)
        db.sessionDao().updateBankrollAndStatus(round.sessionId, newBankroll, newStatus, nowIso())
    }

    suspend fun recordFrameDetection(detection: FrameDetectionEntity) {
        db.frameDetectionDao().insert(detection)
    }

    suspend fun saveRoi(roi: RoiCalibrationEntity) {
        db.roiDao().upsert(roi.copy(updatedAt = nowIso()))
    }

    suspend fun createSignedContract(
        version: String,
        ruleDescription: String,
        maxOcrError: Double,
        hammingSkip: Int,
        bounds: RiskBounds,
    ): Result<SecolaiContractEntity> {
        SecolaiJohnsonEngine.detectForbiddenClaim(ruleDescription)?.let {
            return Result.failure(IllegalArgumentException("Reclamo no permitido: '$it'"))
        }
        val contractId = "sj-${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val createdAt = nowIso()
        val rulesJson = JSONArray().put(
            JSONObject()
                .put("rule_id", "roi-ocr-audit")
                .put("description", ruleDescription)
                .put("max_ocr_error_threshold", maxOcrError)
                .put("skip_duplicate_hamming", hammingSkip)
                .put("enabled", true),
        ).toString()
        val boundsJson = JSONObject()
            .put("rtp_declared", bounds.rtpDeclared)
            .put("stop_loss_ves", bounds.stopLossVes)
            .put("take_profit_ves", bounds.takeProfitVes)
            .put("max_exposure_pct", bounds.maxExposurePct)
            .put("kelly_fraction", bounds.kellyFraction)
            .toString()
        val canonical = SecolaiJohnsonEngine.canonicalPayload(contractId, version, rulesJson, boundsJson, createdAt)
        val checksum = SecolaiJohnsonEngine.sha256Hex(canonical)
        val entity = SecolaiContractEntity(
            contractId = contractId,
            version = version,
            sha256Checksum = checksum,
            rulesJson = rulesJson,
            riskBoundsJson = boundsJson,
            isValid = true,
            validationNotes = "Firmado y verificado SHA-256",
            createdAt = createdAt,
        )
        db.contractDao().upsert(entity)
        return Result.success(entity)
    }

    suspend fun updateContractValidation(entity: SecolaiContractEntity, isValid: Boolean, notes: String) {
        db.contractDao().upsert(entity.copy(isValid = isValid, validationNotes = notes))
    }

    suspend fun checkBackendHealth(baseUrl: String): BackendHealthStatus =
        withContext(Dispatchers.IO) {
            if (!ConnectorSecurity.validateBackendUrl(baseUrl)) {
                return@withContext BackendHealthStatus(
                    reachable = false,
                    version = "—",
                    rtpDeclared = 0.99,
                    circuitOpen = false,
                    requestsTotal = 0L,
                    message = "URL inválida. Usa http://10.0.2.2:8080 (emulador) o https:// público.",
                )
            }
            val endpoint = baseUrl.trimEnd('/') + "/health"
            try {
                val req = Request.Builder().url(endpoint).get().build()
                httpClient.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext BackendHealthStatus(
                            reachable = false,
                            version = "—",
                            rtpDeclared = 0.99,
                            circuitOpen = false,
                            requestsTotal = 0L,
                            message = "Backend respondió HTTP ${resp.code}",
                        )
                    }
                    val json = JSONObject(body.ifBlank { "{}" })
                    BackendHealthStatus(
                        reachable = true,
                        version = json.optString("version", "0.1.0"),
                        rtpDeclared = json.optDouble("rtp_declared", 0.99),
                        circuitOpen = json.optBoolean("gemini_circuit_open", false),
                        requestsTotal = json.optLong("requests_total", 0L),
                        message = "Conectado · api_server v${json.optString("version", "0.1.0")}",
                    )
                }
            } catch (e: Exception) {
                BackendHealthStatus(
                    reachable = false,
                    version = "—",
                    rtpDeclared = 0.99,
                    circuitOpen = false,
                    requestsTotal = 0L,
                    message = "Offline local (${e.javaClass.simpleName}). Motor en dispositivo activo.",
                )
            }
        }

    suspend fun syncSessionToBackend(baseUrl: String, session: SessionEntity): Result<String> =
        withContext(Dispatchers.IO) {
            if (!ConnectorSecurity.validateBackendUrl(baseUrl)) {
                return@withContext Result.failure(IllegalArgumentException("URL de backend inválida."))
            }
            val endpoint = baseUrl.trimEnd('/') + "/api/v1/sessions"
            val body = JSONObject()
                .put("label", session.label)
                .put("initial_bankroll", session.initialBankroll)
                .put("stop_loss_ves", session.stopLossVes)
                .put("take_profit_ves", session.takeProfitVes)
                .put("max_exposure_pct", session.maxExposurePct)
                .put("kelly_fraction", session.kellyFraction)
                .toString()
            try {
                val req = Request.Builder()
                    .url(endpoint)
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) Result.success("Sesión '${session.label}' sincronizada con Rust SQLite (HTTP ${resp.code}).")
                    else Result.failure(RuntimeException("Error sync HTTP ${resp.code}"))
                }
            } catch (e: Exception) {
                Result.failure(RuntimeException("Backend Rust inaccesible (${e.javaClass.simpleName})."))
            }
        }

    private fun encodeBitmapToJpegBase64(bitmap: Bitmap): String {
        val maxWidth = 720
        val scaled = if (bitmap.width > maxWidth && bitmap.height > 0) {
            val newH = ((bitmap.height.toLong() * maxWidth) / bitmap.width).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bitmap, maxWidth, newH, true)
        } else {
            bitmap
        }
        val stream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 65, stream)
        if (scaled !== bitmap) scaled.recycle()
        return Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
    }

    private fun buildLocalVisionFallback(
        localScan: VisualPortalScan,
        historicalStatsSummary: String,
        reason: String,
        latencyMs: Long,
    ): GeminiVisionReport {
        val patterns = buildList {
            add("Portales rojos visibles ahora: ${localScan.badPortalsDetected} | azules seguros: ${localScan.safePortalsDetected}.")
            add("Tablero estimado: ${localScan.dominantBoardHint}.")
            if (historicalStatsSummary.isNotBlank()) add(historicalStatsSummary)
        }
        return GeminiVisionReport(
            usedGemini = false,
            modelUsed = "Escáner local sin IA",
            detectedBalanceVes = null,
            detectedBetVes = null,
            detectedBadPortals = null,
            detectedBoard = localScan.dominantBoardHint,
            clearSummary = "${localScan.simpleSummary} ($reason)",
            observedPatterns = patterns,
            carefulAdvice = "Usa esta captura para llevar control de lo que ya pasó en tu sesión y respetar tu límite de pérdida.",
            rngReminder = "Cada ronda nueva se sortea al azar en el servidor (retorno 99%). Nadie puede predecir el próximo portal seguro.",
            latencyMs = latencyMs,
        )
    }

    suspend fun testGeminiDirect(config: VaultSessionConfig, sessionId: String?): GeminiProbeResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val apiKey = config.geminiKeyMaskedInput.trim()
            if (apiKey.isEmpty()) {
                return@withContext GeminiProbeResult(
                    connected = false,
                    fallbackUsed = true,
                    modelUsed = "Escáner local",
                    confidence = 0.6,
                    detectedState = "Sin clave",
                    warnings = listOf("Pega tu clave de Gemini en esta pantalla para activar el análisis con IA."),
                    latencyMs = 0L,
                )
            }
            val model = config.geminiModel.ifBlank { "gemini-2.5-flash" }.trim()
            val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            val payload = JSONObject().put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", "Responde únicamente: OK")),
                    ),
                ),
            ).put(
                "generationConfig",
                JSONObject().put("maxOutputTokens", 12),
            ).toString()

            return@withContext try {
                val req = Request.Builder()
                    .url(endpoint)
                    .addHeader("x-goog-api-key", apiKey)
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    val latency = System.currentTimeMillis() - start
                    if (resp.isSuccessful) {
                        logDelivery(
                            sessionId,
                            "gemini_direct",
                            ConnectorSecurity.maskSecret(apiKey),
                            "connection_test",
                            null,
                            resp.code,
                            true,
                            false,
                            latency,
                            null,
                        )
                        GeminiProbeResult(
                            connected = true,
                            fallbackUsed = false,
                            modelUsed = model,
                            confidence = 0.92,
                            detectedState = "Conectado con Gemini",
                            warnings = emptyList(),
                            latencyMs = latency,
                        )
                    } else {
                        logDelivery(
                            sessionId,
                            "gemini_direct",
                            ConnectorSecurity.maskSecret(apiKey),
                            "connection_test",
                            null,
                            resp.code,
                            false,
                            true,
                            latency,
                            "HTTP ${resp.code}",
                        )
                        GeminiProbeResult(
                            connected = false,
                            fallbackUsed = true,
                            modelUsed = "Escáner local",
                            confidence = 0.55,
                            detectedState = "Error HTTP ${resp.code}",
                            warnings = listOf("Gemini rechazó la conexión (HTTP ${resp.code}). Revisa tu clave o el modelo elegido."),
                            latencyMs = latency,
                        )
                    }
                }
            } catch (e: Exception) {
                val latency = System.currentTimeMillis() - start
                logDelivery(
                    sessionId,
                    "gemini_direct",
                    ConnectorSecurity.maskSecret(apiKey),
                    "connection_test",
                    null,
                    null,
                    false,
                    true,
                    latency,
                    e.javaClass.simpleName,
                )
                GeminiProbeResult(
                    connected = false,
                    fallbackUsed = true,
                    modelUsed = "Escáner local",
                    confidence = 0.55,
                    detectedState = "Sin internet",
                    warnings = listOf("No se pudo conectar a Gemini (${e.javaClass.simpleName}). Sigue funcionando el escáner local."),
                    latencyMs = latency,
                )
            }
        }

    suspend fun analyzeBitmapWithGemini(
        bitmap: Bitmap,
        config: VaultSessionConfig,
        localScan: VisualPortalScan,
        historicalStatsSummary: String,
        sessionId: String?,
    ): GeminiVisionReport = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val apiKey = config.geminiKeyMaskedInput.trim()

        if (apiKey.isEmpty() || !config.useDirectGeminiWhenKeyPresent) {
            return@withContext buildLocalVisionFallback(
                localScan = localScan,
                historicalStatsSummary = historicalStatsSummary,
                reason = if (apiKey.isEmpty()) "agrega tu clave en la pestaña IA para un resumen detallado" else "modo directo apagado",
                latencyMs = System.currentTimeMillis() - start,
            )
        }

        val model = config.geminiModel.ifBlank { "gemini-2.5-flash" }.trim()
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
        val base64Jpeg = try {
            encodeBitmapToJpegBase64(bitmap)
        } catch (e: Exception) {
            return@withContext buildLocalVisionFallback(
                localScan,
                historicalStatsSummary,
                "no se pudo comprimir la imagen",
                System.currentTimeMillis() - start,
            )
        }

        val prompt = """
            Eres un asistente didáctico y claro en español que analiza una captura de pantalla del juego Teleport.
            Contexto local detectado:
            - Portales rojos (malos) visibles: ${localScan.badPortalsDetected}
            - Portales azules (seguros) visibles: ${localScan.safePortalsDetected}
            - Historial de la sesión actual: $historicalStatsSummary

            Regla obligatoria de honestidad matemática:
            Teleport funciona con sorteo aleatorio (RNG) del lado del servidor y retorno 99%.
            PROHIBIDO predecir qué portal exacto va a salir seguro en la próxima ronda o prometer ganancias.
            En su lugar, extrae los datos visibles en la captura y explica de forma sencilla el estado de la ronda y el comportamiento observado en el historial.

            Responde ÚNICAMENTE con un objeto JSON válido con estas claves exactas:
            {
              "saldo_ves": null o numero,
              "apuesta_ves": null o numero,
              "portales_malos": null o entero (1 a 5),
              "tablero": "Pequeño" o "Grande (20→8)" o "No visible",
              "resumen_claro": "2 oraciones simples describiendo lo que se ve en la captura",
              "patrones_observados": ["frase corta 1", "frase corta 2"],
              "consejo_cuidado": "1 consejo práctico para cuidar el saldo y límites",
              "advertencia_rng": "recordatorio breve de que la próxima ronda es al azar"
            }
        """.trimIndent()

        val bodyJson = JSONObject().put(
            "contents",
            JSONArray().put(
                JSONObject().put(
                    "parts",
                    JSONArray()
                        .put(JSONObject().put("text", prompt))
                        .put(
                            JSONObject().put(
                                "inline_data",
                                JSONObject()
                                    .put("mime_type", "image/jpeg")
                                    .put("data", base64Jpeg),
                            ),
                        ),
                ),
            ),
        ).put(
            "generationConfig",
            JSONObject()
                .put("temperature", 0.2)
                .put("response_mime_type", "application/json"),
        ).toString()

        return@withContext try {
            val req = Request.Builder()
                .url(endpoint)
                .addHeader("x-goog-api-key", apiKey)
                .post(bodyJson.toRequestBody("application/json".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val latency = System.currentTimeMillis() - start
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    logDelivery(
                        sessionId,
                        "gemini_vision",
                        ConnectorSecurity.maskSecret(apiKey),
                        "screenshot_analysis",
                        null,
                        resp.code,
                        false,
                        true,
                        latency,
                        "HTTP ${resp.code}",
                    )
                    return@withContext buildLocalVisionFallback(
                        localScan,
                        historicalStatsSummary,
                        "Gemini respondió HTTP ${resp.code}",
                        latency,
                    )
                }

                val outer = JSONObject(raw)
                val text = outer.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text", "{}")
                    .orEmpty()
                    .trim()
                    .removePrefix("```json")
                    .removePrefix("```")
                    .removeSuffix("```")
                    .trim()

                val parsed = JSONObject(text.ifBlank { "{}" })
                val patterns = buildList {
                    val arr = parsed.optJSONArray("patrones_observados")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val item = arr.optString(i).trim()
                            if (item.isNotEmpty()) add(item)
                        }
                    }
                    if (isEmpty() && historicalStatsSummary.isNotBlank()) add(historicalStatsSummary)
                }

                logDelivery(
                    sessionId,
                    "gemini_vision",
                    ConnectorSecurity.maskSecret(apiKey),
                    "screenshot_analysis",
                    null,
                    resp.code,
                    true,
                    false,
                    latency,
                    null,
                )

                GeminiVisionReport(
                    usedGemini = true,
                    modelUsed = model,
                    detectedBalanceVes = if (parsed.has("saldo_ves") && !parsed.isNull("saldo_ves")) parsed.optDouble("saldo_ves") else null,
                    detectedBetVes = if (parsed.has("apuesta_ves") && !parsed.isNull("apuesta_ves")) parsed.optDouble("apuesta_ves") else null,
                    detectedBadPortals = if (parsed.has("portales_malos") && !parsed.isNull("portales_malos")) parsed.optInt("portales_malos") else null,
                    detectedBoard = parsed.optString("tablero", localScan.dominantBoardHint),
                    clearSummary = parsed.optString("resumen_claro", localScan.simpleSummary),
                    observedPatterns = patterns,
                    carefulAdvice = parsed.optString("consejo_cuidado", "Respeta tu límite de pérdida y evita apostar para recuperar."),
                    rngReminder = parsed.optString("advertencia_rng", "Cada ronda nueva es al azar en el servidor (retorno 99%)."),
                    latencyMs = latency,
                )
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - start
            logDelivery(
                sessionId,
                "gemini_vision",
                ConnectorSecurity.maskSecret(apiKey),
                "screenshot_analysis",
                null,
                null,
                false,
                true,
                latency,
                e.javaClass.simpleName,
            )
            buildLocalVisionFallback(
                localScan,
                historicalStatsSummary,
                "sin conexión con Gemini (${e.javaClass.simpleName})",
                latency,
            )
        }
    }

    suspend fun testGeminiViaRustProxy(config: VaultSessionConfig, sessionId: String?): GeminiProbeResult =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val cbOpen = circuitOpenedAtMs > 0 && (start - circuitOpenedAtMs) < 30_000L
            if (cbOpen) {
                val res = GeminiProbeResult(
                    connected = false,
                    fallbackUsed = true,
                    modelUsed = "local_fallback(circuit_open)",
                    confidence = 0.58,
                    detectedState = "DEGRADED_LOCAL_PARSER",
                    warnings = listOf("Circuit breaker abierto (30s). Parser perceptual local activo."),
                    latencyMs = 0L,
                )
                logDelivery(sessionId, "gemini_test", "local_fallback", "connection_test", null, 503, false, true, 0L, "circuit_open")
                return@withContext res
            }

            if (!ConnectorSecurity.validateBackendUrl(config.backendBaseUrl)) {
                val res = GeminiProbeResult(
                    connected = false,
                    fallbackUsed = true,
                    modelUsed = "local_fallback",
                    confidence = 0.55,
                    detectedState = "DEGRADED_OFFLINE",
                    warnings = listOf("URL de backend Rust inválida; operando en modo offline local."),
                    latencyMs = 0L,
                )
                logDelivery(sessionId, "gemini_test", "invalid_url", "connection_test", null, null, false, true, 0L, "invalid_url")
                return@withContext res
            }

            val endpoint = config.backendBaseUrl.trimEnd('/') + "/api/v1/connectors/gemini/test"
            val payload = JSONObject().apply {
                put("model", config.geminiModel.ifBlank { "gemini-2.5-flash" })
                if (config.geminiKeyMaskedInput.isNotBlank()) {
                    put("api_key", config.geminiKeyMaskedInput.trim())
                }
            }.toString()

            return@withContext try {
                val req = Request.Builder()
                    .url(endpoint)
                    .post(payload.toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    val latency = System.currentTimeMillis() - start
                    val bodyStr = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        consecutiveAiFailures++
                        if (consecutiveAiFailures >= 3) circuitOpenedAtMs = System.currentTimeMillis()
                        logDelivery(
                            sessionId,
                            "gemini_test",
                            ConnectorSecurity.maskSecret(config.geminiKeyMaskedInput),
                            "connection_test",
                            null,
                            resp.code,
                            false,
                            true,
                            latency,
                            "HTTP ${resp.code}",
                        )
                        GeminiProbeResult(
                            connected = false,
                            fallbackUsed = true,
                            modelUsed = "local_fallback",
                            confidence = 0.55,
                            detectedState = "DEGRADED_LOCAL_PARSER",
                            warnings = listOf("Backend retornó HTTP ${resp.code}. Fallback local activo."),
                            latencyMs = latency,
                        )
                    } else {
                        consecutiveAiFailures = 0
                        circuitOpenedAtMs = 0L
                        val json = JSONObject(bodyStr.ifBlank { "{}" })
                        val fallback = json.optBoolean("fallback_used", false)
                        val warnings = buildList {
                            val arr = json.optJSONArray("warnings")
                            if (arr != null) {
                                for (i in 0 until arr.length()) add(arr.optString(i))
                            }
                        }
                        logDelivery(
                            sessionId,
                            "gemini_test",
                            ConnectorSecurity.maskSecret(config.geminiKeyMaskedInput),
                            "connection_test",
                            null,
                            resp.code,
                            !fallback,
                            fallback,
                            latency,
                            if (fallback) warnings.firstOrNull() else null,
                        )
                        GeminiProbeResult(
                            connected = !fallback,
                            fallbackUsed = fallback,
                            modelUsed = json.optString("model_used", config.geminiModel),
                            confidence = json.optDouble("confidence", 0.6),
                            detectedState = json.optString("detected_state", "CONNECTED_OK"),
                            warnings = warnings,
                            latencyMs = latency,
                        )
                    }
                }
            } catch (e: Exception) {
                val latency = System.currentTimeMillis() - start
                consecutiveAiFailures++
                if (consecutiveAiFailures >= 3) circuitOpenedAtMs = System.currentTimeMillis()
                logDelivery(
                    sessionId,
                    "gemini_test",
                    ConnectorSecurity.maskSecret(config.geminiKeyMaskedInput),
                    "connection_test",
                    null,
                    null,
                    false,
                    true,
                    latency,
                    e.javaClass.simpleName,
                )
                GeminiProbeResult(
                    connected = false,
                    fallbackUsed = true,
                    modelUsed = "local_fallback(offline)",
                    confidence = 0.58,
                    detectedState = "DEGRADED_OFFLINE",
                    warnings = listOf(
                        "Backend Rust no alcanzable (${e.javaClass.simpleName}). Fallback perceptual local activo.",
                        "RNG 99.00% verificado localmente sin predictores.",
                    ),
                    latencyMs = latency,
                )
            }
        }

    suspend fun dispatchSignedWebhook(
        config: VaultSessionConfig,
        sessionId: String?,
        summaryPayloadJson: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        if (!ConnectorSecurity.validateWebhookUrl(config.webhookUrl)) {
            logDelivery(sessionId, "webhook_hmac", "blocked_url", "session_audit", null, null, false, false, 0L, "URL privada/inválida bloqueada")
            return@withContext Result.failure(IllegalArgumentException("URL inválida o bloqueada por política SSRF (usa HTTPS público)."))
        }
        val secret = config.hmacSecretMaskedInput.ifBlank {
            return@withContext Result.failure(IllegalArgumentException("Ingresa un secreto HMAC de sesión."))
        }
        val sig = ConnectorSecurity.hmacSha256Hex(secret, summaryPayloadJson.toByteArray(Charsets.UTF_8))
        try {
            val req = Request.Builder()
                .url(config.webhookUrl.trim())
                .addHeader("X-Event-Type", "session_audit")
                .addHeader("X-Signature-HMAC-SHA256", "sha256=$sig")
                .post(summaryPayloadJson.toRequestBody("application/json".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val latency = System.currentTimeMillis() - start
                logDelivery(
                    sessionId,
                    "webhook_hmac",
                    ConnectorSecurity.maskSecret(config.webhookUrl),
                    "session_audit",
                    sig.take(16) + "…",
                    resp.code,
                    resp.isSuccessful,
                    false,
                    latency,
                    if (resp.isSuccessful) null else "HTTP ${resp.code}",
                )
                if (resp.isSuccessful) Result.success("HTTP ${resp.code} · HMAC=${sig.take(16)}…")
                else Result.failure(RuntimeException("Webhook retornó HTTP ${resp.code}"))
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - start
            logDelivery(
                sessionId,
                "webhook_hmac",
                ConnectorSecurity.maskSecret(config.webhookUrl),
                "session_audit",
                sig.take(16) + "…",
                null,
                false,
                false,
                latency,
                e.javaClass.simpleName,
            )
            Result.failure(e)
        }
    }

    suspend fun logManualWhatsAppDispatch(
        config: VaultSessionConfig,
        sessionId: String?,
        eventType: String,
        summaryText: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        if (eventType == "round_update") {
            logDelivery(sessionId, "whatsapp_manual", "policy_guard", eventType, null, 403, false, false, 0L, "Bloqueado por defecto por ronda")
            return@withContext Result.failure(IllegalStateException("Envío automático por ronda bloqueado por política."))
        }
        if (config.whatsappTokenMaskedInput.isBlank() || config.whatsappPhoneId.isBlank() || config.whatsappRecipient.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Completa Phone ID, Destinatario y Token de sesión (o usa el proxy Rust)."))
        }
        val start = System.currentTimeMillis()
        val endpoint = config.backendBaseUrl.trimEnd('/') + "/api/v1/connectors/whatsapp/send"
        val body = JSONObject()
            .put("token", config.whatsappTokenMaskedInput.trim())
            .put("phone_number_id", config.whatsappPhoneId.trim())
            .put("recipient", config.whatsappRecipient.trim())
            .put("event_type", eventType)
            .put("message", summaryText)
            .put("is_manual_request", true)
            .toString()
        try {
            val req = Request.Builder()
                .url(endpoint)
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val latency = System.currentTimeMillis() - start
                logDelivery(
                    sessionId,
                    "whatsapp_manual",
                    ConnectorSecurity.maskSecret(config.whatsappRecipient),
                    eventType,
                    null,
                    resp.code,
                    resp.isSuccessful,
                    false,
                    latency,
                    if (resp.isSuccessful) null else "HTTP ${resp.code}",
                )
                if (resp.isSuccessful) Result.success("Enviado vía proxy Rust (HTTP ${resp.code})")
                else Result.failure(RuntimeException("Proxy retornó HTTP ${resp.code}"))
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - start
            logDelivery(
                sessionId,
                "whatsapp_manual",
                ConnectorSecurity.maskSecret(config.whatsappRecipient),
                eventType,
                null,
                null,
                false,
                false,
                latency,
                "proxy_offline",
            )
            Result.failure(RuntimeException("Proxy Rust no alcanzable para WhatsApp Cloud API."))
        }
    }

    private suspend fun logDelivery(
        sessionId: String?,
        type: String,
        targetMasked: String,
        eventType: String,
        hmacSig: String?,
        status: Int?,
        success: Boolean,
        fallbackUsed: Boolean,
        latencyMs: Long,
        error: String?,
    ) {
        db.deliveryDao().insert(
            ConnectorDeliveryEntity(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                connectorType = type,
                targetMasked = targetMasked,
                eventType = eventType,
                hmacSignature = hmacSig,
                httpStatus = status,
                success = success,
                fallbackUsed = fallbackUsed,
                latencyMs = latencyMs,
                errorMessage = error,
                createdAt = nowIso(),
            ),
        )
    }

    fun buildCsvExport(rounds: List<RoundEntity>): String {
        val sb = StringBuilder()
        sb.append("round_index,board_size,bad_portals,steps_cleared,stake_ves,observed_multiplier,implied_probability,outcome,net_pnl_ves,bankroll_after_ves,ocr_abs_error,created_at\n")
        for (r in rounds.sortedBy { it.roundIndex }) {
            sb.append(
                "${r.roundIndex},${r.boardSize},${r.badPortals},${r.stepsCleared}," +
                    String.format(Locale.US, "%.2f,%.4f,%.6f,", r.stakeVes, r.observedMultiplier, r.impliedProbability) +
                    "${r.outcome}," +
                    String.format(Locale.US, "%.2f,%.2f,%s,", r.netPnlVes, r.bankrollAfterVes, r.ocrAbsError?.let { String.format(Locale.US, "%.4f", it) } ?: "") +
                    "${r.createdAt}\n",
            )
        }
        return sb.toString()
    }

    fun buildJsonExport(session: SessionEntity?, rounds: List<RoundEntity>): String {
        val root = JSONObject()
        root.put("rng_notice", "Server-side RNG (RTP 99.00%). No deterministic predictors.")
        session?.let {
            root.put(
                "session",
                JSONObject()
                    .put("id", it.id)
                    .put("label", it.label)
                    .put("currency", it.currency)
                    .put("initial_bankroll", it.initialBankroll)
                    .put("current_bankroll", it.currentBankroll)
                    .put("rtp_declared", it.rtpDeclared)
                    .put("stop_loss_ves", it.stopLossVes)
                    .put("take_profit_ves", it.takeProfitVes),
            )
        }
        val arr = JSONArray()
        for (r in rounds.sortedBy { it.roundIndex }) {
            arr.put(
                JSONObject()
                    .put("round_index", r.roundIndex)
                    .put("board_size", r.boardSize)
                    .put("bad_portals", r.badPortals)
                    .put("steps_cleared", r.stepsCleared)
                    .put("stake_ves", r.stakeVes)
                    .put("observed_multiplier", r.observedMultiplier)
                    .put("implied_probability", r.impliedProbability)
                    .put("outcome", r.outcome)
                    .put("net_pnl_ves", r.netPnlVes)
                    .put("bankroll_after_ves", r.bankrollAfterVes)
                    .put("ocr_abs_error", r.ocrAbsError ?: JSONObject.NULL)
                    .put("created_at", r.createdAt),
            )
        }
        root.put("rounds", arr)
        return root.toString(2)
    }
}
