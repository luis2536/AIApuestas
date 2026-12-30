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
import kotlin.math.sqrt

object TelemetryMath {
    const val TELEPORT_DECLARED_RTP = 0.99
    const val MIN_BET_VES = 0.80
    const val MAX_BET_VES = 5000.00
    const val MAX_WIN_VES = 50000.00

    /**
     * Exact Teleport multiplier & probability math verified against the real game screenshots:
     * - Large board (13 rows): stepped pyramid 20, 19, 18, ..., 8 portals.
     *   Example with 5 bad portals: Row 1 = 1.32x, Row 2 = 1.79x, ..., Row 13 = 730.90x.
     *   Example with 1 bad portal: Row 1 = 1.04x, Row 13 = 2.82x.
     * - Small board: 6 portals on base row (1 bad: 1.18x–8.05x; 2 bad: 1.48x–127.31x).
     */
    fun computeImpliedOdds(
        boardSize: BoardSize,
        badPortals: Int,
        step: Int,
        rtp: Double = TELEPORT_DECLARED_RTP,
    ): ImpliedOdds {
        val safeBad = badPortals.coerceIn(1, 5)
        val safeStep = step.coerceIn(1, boardSize.maxRows)
        val safeRtp = rtp.coerceIn(0.01, 1.0)

        var cumulative = 1.0
        var lastRowPortals = boardSize.portalsPerRow
        var lastStepProb = 1.0

        for (r in 1..safeStep) {
            val rowPortals = boardSize.portalsAtRow(r)
            val safeChoices = max(1, rowPortals - safeBad)
            val pRow = safeChoices.toDouble() / rowPortals.toDouble()
            cumulative *= pRow
            lastRowPortals = rowPortals
            lastStepProb = pRow
        }

        val fairMult = 1.0 / cumulative
        val rtpMult = max(1.01, floor(fairMult * safeRtp * 100.0) / 100.0)
        val ev = (cumulative * rtpMult) - 1.0

        return ImpliedOdds(
            boardSize = boardSize,
            badPortals = safeBad,
            step = safeStep,
            portalsOnRow = lastRowPortals,
            survivalProbPerStep = lastStepProb,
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
                warning = "Como la casa mantiene un 1% de ventaja (retorno 99%), la matemática recomienda no arriesgar más de lo que estés dispuesto a perder.",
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

    private fun ensureReadableBitmap(bitmap: Bitmap): Bitmap {
        return if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            bitmap.config == Bitmap.Config.HARDWARE
        ) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }
    }

    fun computeDHashFromBitmap(bitmap: Bitmap): Pair<String, Double> {
        val safeBmp = ensureReadableBitmap(bitmap)
        val grid = IntArray(72)
        var sum = 0.0
        val w = max(1, safeBmp.width)
        val h = max(1, safeBmp.height)
        for (gy in 0 until 8) {
            val sy = min(h - 1, (gy * h) / 8)
            for (gx in 0 until 9) {
                val sx = min(w - 1, (gx * w) / 9)
                val px = safeBmp.getPixel(sx, sy)
                val luma = (299 * Color.red(px) + 587 * Color.green(px) + 114 * Color.blue(px)) / 1000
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

/**
 * Local color scanner tuned to the real Teleport game screenshots:
 * - Bad portals glow vivid magenta/red (high R, low G, moderate-high B)
 * - Safe revealed portals glow bright cyan/blue (low R, high G, high B)
 */
object PortalColorScanner {
    fun scanBitmap(
        bitmap: Bitmap,
        previousHashHex: String?,
        duplicateThreshold: Int = 6,
    ): VisualPortalScan {
        val safeBmp = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
            bitmap.config == Bitmap.Config.HARDWARE
        ) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }
        val (hashHex, _) = VisionRoiEngine.computeDHashFromBitmap(safeBmp)
        val delta = if (previousHashHex != null) VisionRoiEngine.hammingDistance(previousHashHex, hashHex) else 64
        val isSame = previousHashHex != null && delta <= duplicateThreshold

        val w = safeBmp.width
        val h = safeBmp.height
        val boardTop = (h * 0.16f).toInt().coerceIn(0, h - 1)
        val boardBottom = (h * 0.62f).toInt().coerceIn(boardTop + 1, h)
        val boardLeft = (w * 0.04f).toInt().coerceIn(0, w - 1)
        val boardRight = (w * 0.90f).toInt().coerceIn(boardLeft + 1, w)

        val zoneBad = IntArray(25)
        val points = mutableListOf<VisualPortalPoint>()
        var badHits = 0
        var safeHits = 0

        val sampleCols = 32
        val sampleRows = 24
        for (ry in 0 until sampleRows) {
            val y = boardTop + (ry * (boardBottom - boardTop)) / sampleRows
            for (cx in 0 until sampleCols) {
                val x = boardLeft + (cx * (boardRight - boardLeft)) / sampleCols
                val px = safeBmp.getPixel(x.coerceIn(0, w - 1), y.coerceIn(0, h - 1))
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)

                val isMagentaPortal = r >= 155 && g <= 85 && b >= 65
                val isCyanPortal = r <= 95 && g >= 165 && b >= 195

                if (isMagentaPortal) {
                    badHits++
                    val zr = (ry * 5) / sampleRows
                    val zc = (cx * 5) / sampleCols
                    zoneBad[zr * 5 + zc]++
                    if (points.size < 45) {
                        points.add(
                            VisualPortalPoint(
                                rowNorm = (y.toFloat() / h).coerceIn(0f, 1f),
                                colNorm = (x.toFloat() / w).coerceIn(0f, 1f),
                                isBadPortal = true,
                            ),
                        )
                    }
                } else if (isCyanPortal) {
                    safeHits++
                    if (points.size < 55) {
                        points.add(
                            VisualPortalPoint(
                                rowNorm = (y.toFloat() / h).coerceIn(0f, 1f),
                                colNorm = (x.toFloat() / w).coerceIn(0f, 1f),
                                isBadPortal = false,
                            ),
                        )
                    }
                }
            }
        }

        val summary = when {
            isSame -> "La pantalla no cambió respecto a la captura anterior."
            badHits == 0 && safeHits == 0 -> "Captura guardada. No se distinguieron portales encendidos todavía (prueba al terminar o revelar una ronda)."
            else -> "Detecté aprox. $badHits zonas de portales rojos (malos) y $safeHits brillos azules (seguros) en esta captura."
        }

        return VisualPortalScan(
            badPortalsDetected = badHits,
            safePortalsDetected = safeHits,
            dominantBoardHint = if (badHits > 14) "Posible tablero grande (13 filas)" else "Tablero estándar o ronda en curso",
            sampleHashHex = hashHex,
            hammingDeltaFromPrev = delta,
            isSameScreen = isSame,
            detectedPoints = points,
            badZoneCounts5x5 = zoneBad.toList(),
            simpleSummary = summary,
        )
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
            errors.add("Formato inválido: ${e.message}")
            ""
        }
        val checksumOk = computed.isNotEmpty() && computed == expectedChecksum
        if (!checksumOk) {
            errors.add("La regla fue modificada después de firmarse.")
        }
        detectForbiddenClaim(rulesJson)?.let {
            errors.add("No se permiten frases de acierto garantizado: '$it'")
        }
        try {
            val bounds = JSONObject(riskBoundsJson)
            val rtp = bounds.optDouble("rtp_declared", -1.0)
            val maxExp = bounds.optDouble("max_exposure_pct", -1.0)
            if (rtp <= 0.0 || rtp > 1.0) errors.add("Retorno fuera de rango.")
            if (maxExp <= 0.0 || maxExp > 0.25) errors.add("Límite por ronda muy alto (máx 25%).")
        } catch (_: Exception) {
            errors.add("Límites de riesgo inválidos.")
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
          "title": "Reglas Teleport (verificadas con SHA-256)",
          "required": ["contract_id","version","sha256_checksum","rules","risk_bounds","created_at"],
          "limits": { "min_ves": 0.80, "max_ves": 5000.00, "max_win_ves": 50000.00 }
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
        val safeStake = stakeVes.coerceIn(0.80, safeBank)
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
            didacticNote = "Esta simulación te muestra qué suele pasar tras muchas rondas: algunos intentos suben por suerte (arriba), pero en promedio la banca baja despacio porque el retorno del juego es 99%.",
        )
    }
}

object DidacticAcademyCatalog {
    val modules: List<AcademyLesson> = listOf(
        AcademyLesson(
            id = "piramide-real",
            title = "Cómo funciona el tablero grande (20 → 8)",
            category = "El juego",
            summary = "La fila de abajo tiene 20 casillas y cada vez que subes se reduce una casilla hasta llegar a 8 en la cima. Por eso el multiplicador sube cada vez más rápido.",
            formula = "Fila 1 = 20 casillas → Fila 13 = 8 casillas",
        ),
        AcademyLesson(
            id = "rng-simple",
            title = "¿Por qué no hay rachas que 'toquen'?",
            category = "Suerte",
            summary = "Cada ronda es independiente, como lanzar un dado nuevo. Que un portal haya sido malo 3 veces seguidas no hace más seguro el siguiente intento.",
            formula = "Cada ronda empieza desde cero",
        ),
        AcademyLesson(
            id = "retorno-99",
            title = "Qué significa retorno 99%",
            category = "Números",
            summary = "De cada 100 VES apostados a muy largo plazo, el juego devuelve en promedio 99 VES y conserva 1 VES. Por eso conviene poner límites claros.",
            formula = "Retorno 99% = ventaja de 1% para la casa",
        ),
        AcademyLesson(
            id = "captura-ia",
            title = "Para qué sirve Capturar y Gemini IA",
            category = "App",
            summary = "Cuando capturas la pantalla del juego, la app detecta los portales rojos y azules visibles, los guarda en tu historial y la IA te resume el estado de tu sesión en español simple.",
            formula = "Pantalla → Escáner visual → Historial → Resumen IA",
        ),
        AcademyLesson(
            id = "limites-sanidad",
            title = "Cómo usar tu límite de pérdida y ganancia",
            category = "Control",
            summary = "Decide antes de empezar cuánto es lo máximo que puedes perder y con qué ganancia te retiras. Cuando llegas a tu tope, la app se bloquea para ayudarte a parar.",
            formula = "Apuesta mín. 0.80 VES · máx. 5000 VES",
        ),
        AcademyLesson(
            id = "privacidad-clave",
            title = "Seguridad de tu clave de Gemini",
            category = "Privacidad",
            summary = "Si escribes tu clave de Gemini en la pestaña IA, solo vive en la memoria mientras la app está abierta. No se guarda dentro del archivo APK ni en sitios externos.",
            formula = "Clave solo en sesión · cero claves en APK",
        ),
    )
}
