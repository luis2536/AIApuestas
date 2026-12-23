package com.example.domain

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.local.RoundEntity
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

object TelemetryMath {
    const val TELEPORT_DECLARED_RTP = 0.99

    fun computeImpliedOdds(
        boardSize: BoardSize,
        badPortals: Int,
        step: Int,
        rtp: Double = TELEPORT_DECLARED_RTP,
    ): ImpliedOdds {
        val safeBad = badPortals.coerceIn(1, 5)
        val safeStep = step.coerceAtLeast(1)
        val safeRtp = rtp.coerceIn(0.01, 1.0)
        val choices = boardSize.portalsPerRow.toDouble()
        val safeChoices = max(1.0, choices - safeBad)
        val perStep = safeChoices / choices
        val cumulative = perStep.pow(safeStep.toDouble())
        val fairMult = 1.0 / cumulative
        val rtpMult = max(1.01, floor(fairMult * safeRtp * 100.0) / 100.0)
        val ev = (cumulative * rtpMult) - 1.0
        return ImpliedOdds(
            boardSize = boardSize,
            badPortals = safeBad,
            step = safeStep,
            survivalProbPerStep = perStep,
            cumulativeSurvivalProb = cumulative,
            fairMultiplier = fairMult,
            rtpAdjustedMultiplier = rtpMult,
            houseEdge = 1.0 - safeRtp,
            expectedValuePerUnit = ev,
        )
    }

    fun evaluateBoundedKelly(
        bankrollVes: Double,
        winProb: Double,
        payoutMultiplier: Double,
        bounds: RiskBounds,
    ): KellyEvaluation {
        val safeBank = max(0.0, bankrollVes)
        val p = winProb.coerceIn(0.0, 1.0)
        val q = 1.0 - p
        val b = max(0.0001, payoutMultiplier - 1.0)
        val rawKelly = ((b * p) - q) / b
        val ev = (p * payoutMultiplier) - 1.0
        if (rawKelly <= 0.0) {
            return KellyEvaluation(
                rawKellyFraction = rawKelly,
                fractionalKelly = 0.0,
                boundedExposurePct = 0.0,
                recommendedStakeVes = 0.0,
                expectedValue = ev,
                warning = "EV <= 0 bajo RNG (RTP 99.00%). Exposición óptima matemática: 0.00%.",
            )
        }
        val frac = rawKelly * bounds.kellyFraction.coerceIn(0.0, 0.5)
        val bounded = frac.coerceIn(0.0, bounds.maxExposurePct.coerceIn(0.001, 0.25))
        return KellyEvaluation(
            rawKellyFraction = rawKelly,
            fractionalKelly = frac,
            boundedExposurePct = bounded,
            recommendedStakeVes = safeBank * bounded,
            expectedValue = ev,
            warning = null,
        )
    }

    fun computeSessionStats(
        initialBankroll: Double,
        rounds: List<RoundEntity>,
        ocrErrors: List<Double>,
        bounds: RiskBounds,
    ): SessionStats {
        var wins = 0
        var losses = 0
        var totalStaked = 0.0
        var totalReturned = 0.0
        var netPnl = 0.0
        var impliedSum = 0.0
        var curWin = 0
        var curLoss = 0
        var maxWin = 0
        var maxLoss = 0
        var peak = initialBankroll
        var maxDdVes = 0.0
        var maxDdPct = 0.0
        val returns = ArrayList<Double>(rounds.size)

        for (r in rounds.sortedBy { it.roundIndex }) {
            totalStaked += r.stakeVes
            totalReturned += max(0.0, r.stakeVes + r.netPnlVes)
            netPnl += r.netPnlVes
            impliedSum += r.impliedProbability
            returns.add(if (r.stakeVes > 0.0) r.netPnlVes / r.stakeVes else 0.0)

            if (r.outcome == "WIN" || r.outcome == "CASHOUT") {
                wins++
                curWin++
                curLoss = 0
                maxWin = max(maxWin, curWin)
            } else {
                losses++
                curLoss++
                curWin = 0
                maxLoss = max(maxLoss, curLoss)
            }

            if (r.bankrollAfterVes > peak) {
                peak = r.bankrollAfterVes
            }
            val dd = max(0.0, peak - r.bankrollAfterVes)
            if (dd > maxDdVes) maxDdVes = dd
            if (peak > 0.0) maxDdPct = max(maxDdPct, dd / peak)
        }

        val count = rounds.size
        val observedWinRate = if (count > 0) wins.toDouble() / count else 0.0
        val meanImplied = if (count > 0) impliedSum / count else 0.0
        val observedRtp = if (totalStaked > 0.0) totalReturned / totalStaked else bounds.rtpDeclared
        val meanRet = if (returns.isNotEmpty()) returns.average() else 0.0
        val variance = if (returns.size > 1) {
            returns.sumOf { (it - meanRet) * (it - meanRet) } / (returns.size - 1)
        } else {
            0.0
        }
        val meanOcr = if (ocrErrors.isNotEmpty()) ocrErrors.average() else null
        val riskState = when {
            bounds.stopLossVes > 0.0 && netPnl <= -bounds.stopLossVes -> TelemetryState.LOCKED_STOP_LOSS
            else -> TelemetryState.IDLE
        }

        return SessionStats(
            totalRounds = count,
            wins = wins,
            losses = losses,
            observedWinRate = observedWinRate,
            meanImpliedProb = meanImplied,
            calibrationDelta = observedWinRate - meanImplied,
            totalStakedVes = totalStaked,
            netPnlVes = netPnl,
            observedRtp = observedRtp,
            returnVariance = variance,
            returnStdDev = sqrt(variance),
            maxWinStreak = maxWin,
            maxLossStreak = maxLoss,
            peakBankrollVes = peak,
            maxDrawdownVes = maxDdVes,
            maxDrawdownPct = maxDdPct,
            meanOcrAbsError = meanOcr,
            riskState = riskState,
        )
    }
}

object VisionRoiEngine {
    fun computeDHash64(lumaGrid9x8: IntArray): ULong {
        require(lumaGrid9x8.size >= 72) { "Expected 9x8 luma grid" }
        var hash = 0UL
        var bit = 0
        for (gy in 0 until 8) {
            for (gx in 0 until 8) {
                if (lumaGrid9x8[gy * 9 + gx] > lumaGrid9x8[gy * 9 + gx + 1]) {
                    hash = hash or (1UL shl bit)
                }
                bit++
            }
        }
        return hash
    }

    fun computeDHashFromBitmap(bitmap: Bitmap): Pair<String, Double> {
        val grid = IntArray(72)
        var sum = 0.0
        val w = max(1, bitmap.width)
        val h = max(1, bitmap.height)
        for (gy in 0 until 8) {
            val sy = min(h - 1, (gy * h) / 8)
            for (gx in 0 until 9) {
                val sx = min(w - 1, (gx * w) / 9)
                val px = bitmap.getPixel(sx, sy)
                val luma = ((299 * Color.red(px) + 587 * Color.green(px) + 114 * Color.blue(px)) / 1000)
                grid[gy * 9 + gx] = luma
                sum += luma
            }
        }
        val hash = computeDHash64(grid)
        return hash.toString(16).padStart(16, '0') to (sum / 72.0)
    }

    fun hammingDistance(hexA: String, hexB: String): Int {
        val a = hexA.toULongOrNull(16) ?: return 64
        val b = hexB.toULongOrNull(16) ?: return 64
        return (a xor b).countOneBits()
    }
}

class DropOldestFrameQueue<T>(val capacity: Int = 8) {
    private val items = ArrayDeque<T>(capacity)
    var droppedCount: Long = 0L
        private set

    @Synchronized
    fun push(item: T): Boolean {
        var dropped = false
        if (items.size >= capacity) {
            items.removeFirst()
            droppedCount++
            dropped = true
        }
        items.addLast(item)
        return dropped
    }

    @Synchronized
    fun pop(): T? = items.removeFirstOrNull()

    @Synchronized
    fun snapshot(): FrameQueueSnapshot = FrameQueueSnapshot(items.size, capacity, droppedCount)
}

object SecolaiJohnsonEngine {
    private val forbiddenClaims = listOf(
        "100%",
        "acierto garantizado",
        "predictor determinista",
        "guaranteed win",
        "deterministic predictor",
        "win rate guaranteed",
    )

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun canonicalPayload(
        contractId: String,
        version: String,
        rulesJson: String,
        riskBoundsJson: String,
        createdAtIso: String,
    ): String {
        val root = JSONObject()
        root.put("contract_id", contractId)
        root.put("version", version)
        root.put("rules", JSONArray(rulesJson))
        root.put("risk_bounds", JSONObject(riskBoundsJson))
        root.put("created_at", createdAtIso)
        return root.toString()
    }

    fun detectForbiddenClaim(text: String): String? {
        val lower = text.lowercase()
        return forbiddenClaims.firstOrNull { lower.contains(it) }
    }

    fun validateContract(
        contractId: String,
        version: String,
        expectedChecksum: String,
        rulesJson: String,
        riskBoundsJson: String,
        createdAtIso: String,
    ): ContractValidationResult {
        val errors = mutableListOf<String>()
        val computed = try {
            val payload = canonicalPayload(contractId, version, rulesJson, riskBoundsJson, createdAtIso)
            sha256Hex(payload)
        } catch (e: Exception) {
            errors.add("JSON inválido: ${e.message}")
            ""
        }
        val checksumOk = computed.isNotEmpty() && computed == expectedChecksum
        if (!checksumOk) {
            errors.add("Mismatch SHA-256: esperado ${expectedChecksum.take(12)}…, calculado ${computed.take(12)}…")
        }
        detectForbiddenClaim(rulesJson)?.let {
            errors.add("Reclamo no riguroso prohibido: '$it'")
        }
        try {
            val bounds = JSONObject(riskBoundsJson)
            val rtp = bounds.optDouble("rtp_declared", -1.0)
            val maxExp = bounds.optDouble("max_exposure_pct", -1.0)
            if (rtp <= 0.0 || rtp > 1.0) errors.add("rtp_declared fuera de (0, 1]")
            if (maxExp <= 0.0 || maxExp > 0.25) errors.add("max_exposure_pct fuera de (0, 0.25]")
        } catch (e: Exception) {
            errors.add("risk_bounds inválido")
        }
        return ContractValidationResult(
            contractId = contractId,
            isValid = errors.isEmpty(),
            checksumOk = checksumOk,
            computedChecksum = computed,
            errors = errors,
        )
    }

    fun buildSchemaPreview(): String = """
        {
          "${'$'}schema": "https://json-schema.org/draft/2020-12/schema",
          "title": "secolai_johnson_contracts.Contract",
          "required": ["contract_id","version","sha256_checksum","rules","risk_bounds","created_at"],
          "properties": {
            "sha256_checksum": { "pattern": "^[a-f0-9]{64}${'$'}" },
            "risk_bounds.max_exposure_pct": { "max": 0.25 },
            "risk_bounds.kelly_fraction": { "max": 0.50 }
          }
        }
    """.trimIndent()
}

object ConnectorSecurity {
    fun hmacSha256Hex(secret: String, body: ByteArray): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(body).joinToString("") { "%02x".format(it) }
    }

    fun maskSecret(value: String): String = when {
        value.isBlank() -> "local_fallback"
        value.length <= 6 -> "***"
        else -> "${value.take(3)}***${value.takeLast(2)}"
    }

    fun validateWebhookUrl(rawUrl: String): Boolean {
        return try {
            val uri = URI(rawUrl.trim())
            if (uri.scheme != "https" && uri.scheme != "http") return false
            val host = uri.host ?: return false
            if (host.equals("localhost", ignoreCase = true) || host == "169.254.169.254") return false
            val addr = InetAddress.getByName(host)
            !(addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress)
        } catch (_: Exception) {
            false
        }
    }

    fun validateBackendUrl(rawUrl: String): Boolean {
        return try {
            val uri = URI(rawUrl.trim())
            (uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }
}

object MonteCarloSimulator {
    private fun nextUnitDouble(state: LongArray): Double {
        var x = state[0]
        x = x xor (x ushr 12)
        x = x xor (x shl 25)
        x = x xor (x ushr 27)
        state[0] = x
        val mixed = x * 0x2545F4914F6CDD1DL
        val unsigned = mixed ushr 11
        return unsigned.toDouble() / (1L shl 53).toDouble()
    }

    /**
     * Simulación educativa de varianza RNG independiente (RTP 99.00%).
     * NO predice rondas futuras; demuestra dispersión estadística y deriva esperada negativa.
     */
    fun runVarianceSimulation(
        initialBankrollVes: Double,
        stakeVes: Double,
        boardSize: BoardSize,
        badPortals: Int,
        step: Int,
        roundsPerTrial: Int = 80,
        trials: Int = 120,
        bounds: RiskBounds = RiskBounds(),
        seed: Long = 0x517CC1B727220A95L,
    ): MonteCarloResult {
        val safeBank = max(10.0, initialBankrollVes)
        val safeStake = stakeVes.coerceIn(1.0, safeBank)
        val safeTrials = trials.coerceIn(20, 400)
        val safeRounds = roundsPerTrial.coerceIn(15, 250)
        val odds = TelemetryMath.computeImpliedOdds(boardSize, badPortals, step, bounds.rtpDeclared)
        val rngState = longArrayOf(if (seed == 0L) 1L else seed)

        val finals = DoubleArray(safeTrials)
        val sampleCurves = mutableListOf<List<Double>>()
        var slHits = 0
        var tpHits = 0
        var ddSum = 0.0

        for (t in 0 until safeTrials) {
            var bank = safeBank
            var peak = bank
            var maxDd = 0.0
            val curve = if (t < 6) ArrayList<Double>(safeRounds + 1).apply { add(bank) } else null

            for (r in 0 until safeRounds) {
                if (bank < safeStake) break
                val pnl = if (nextUnitDouble(rngState) < odds.cumulativeSurvivalProb) {
                    safeStake * (odds.rtpAdjustedMultiplier - 1.0)
                } else {
                    -safeStake
                }
                bank = max(0.0, bank + pnl)
                if (bank > peak) peak = bank
                if (peak > 0.0) maxDd = max(maxDd, (peak - bank) / peak)
                curve?.add(bank)
                if (bounds.stopLossVes > 0.0 && safeBank - bank >= bounds.stopLossVes) {
                    slHits++
                    break
                }
                if (bounds.takeProfitVes > 0.0 && bank - safeBank >= bounds.takeProfitVes) {
                    tpHits++
                    break
                }
            }
            if (curve != null) sampleCurves.add(curve)
            ddSum += maxDd
            finals[t] = bank
        }

        finals.sort()
        val mean = finals.average()
        val median = finals[safeTrials / 2]
        val p10 = finals[(safeTrials * 0.10).toInt().coerceIn(0, safeTrials - 1)]
        val p90 = finals[(safeTrials * 0.90).toInt().coerceIn(0, safeTrials - 1)]

        return MonteCarloResult(
            trialsRun = safeTrials,
            roundsPerTrial = safeRounds,
            initialBankrollVes = safeBank,
            theoreticalEvPerRound = odds.expectedValuePerUnit * safeStake,
            meanFinalBankroll = mean,
            medianFinalBankroll = median,
            p10FinalBankroll = p10,
            p90FinalBankroll = p90,
            stopLossHitRate = slHits.toDouble() / safeTrials,
            takeProfitHitRate = tpHits.toDouble() / safeTrials,
            meanMaxDrawdownPct = ddSum / safeTrials,
            sampleCurves = sampleCurves,
            didacticNote = "Simulación educativa RNG: incluso si el percentil 90 termina en positivo por varianza corta, la media teórica converge por debajo del saldo inicial por el margen de la casa (RTP ${String.format("%.2f%%", bounds.rtpDeclared * 100)}).",
        )
    }
}

object DidacticAcademyCatalog {
    val modules: List<AcademyLesson> = listOf(
        AcademyLesson(
            id = "rng-independence",
            title = "Independencia RNG y Falacia del Jugador",
            category = "Probabilidad",
            summary = "Cada ronda se genera en el servidor sin memoria de resultados anteriores. Una racha de pérdidas no aumenta la probabilidad de acierto siguiente.",
            formula = "P(Aₙ | Aₙ₋₁) = P(Aₙ)",
        ),
        AcademyLesson(
            id = "rtp-house-edge",
            title = "RTP 99.00% y Esperanza Negativa",
            category = "Matemática",
            summary = "El redondeo del multiplicador y el margen del 1% hacen que el valor esperado por apuesta sea negativo en cualquier profundidad de tablero.",
            formula = "EV = p · m − 1 ≤ −0.01",
        ),
        AcademyLesson(
            id = "bounded-kelly",
            title = "Kelly Fraccional Acotado",
            category = "Riesgo",
            summary = "Con EV ≤ 0 la exposición óptima matemática es 0.00%. Si se evalúa una ventaja hipotética, el criterio se acota con fracción k y tope máximo.",
            formula = "f* = max(0, min(fₘₐₓ, k · (bp − q) / b))",
        ),
        AcademyLesson(
            id = "dhash-vision",
            title = "dHash64 y Deduplicación Perceptual",
            category = "Visión",
            summary = "Convierte el frame en una cuadrícula de luminancia 9×8 para comparar gradientes y omitir capturas idénticas mediante distancia de Hamming.",
            formula = "Δ = popcount(hₜ ⊕ hₜ₋₁)",
        ),
        AcademyLesson(
            id = "secolai-sha256",
            title = "Integridad SHA-256 en Contratos",
            category = "Auditoría",
            summary = "Serializa reglas visuales y límites de riesgo en JSON canónico; cualquier alteración rompe el checksum SHA-256.",
            formula = "H = SHA256(canonical_json(contract))",
        ),
        AcademyLesson(
            id = "hmac-ssrf",
            title = "Webhooks HMAC-SHA256 y Anti-SSRF",
            category = "Seguridad",
            summary = "Firma cada entrega saliente con X-Signature-HMAC-SHA256 y bloquea destinos loopback, privados o metadatos cloud.",
            formula = "Sig = HMAC_SHA256(secret, body)",
        ),
    )
}
