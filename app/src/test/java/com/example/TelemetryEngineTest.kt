package com.example

import com.example.domain.BoardSize
import com.example.domain.ConnectorSecurity
import com.example.domain.DropOldestFrameQueue
import com.example.domain.RiskBounds
import com.example.domain.SecolaiJohnsonEngine
import com.example.domain.TelemetryMath
import com.example.domain.VisionRoiEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TelemetryEngineTest {

    @Test
    fun impliedOddsReflectsDeclared99RtpNegativeEv() {
        val odds = TelemetryMath.computeImpliedOdds(BoardSize.SMALL, badPortals = 1, step = 1, rtp = 0.99)
        assertEquals(5.0 / 6.0, odds.survivalProbPerStep, 1e-6)
        assertTrue("RTP 99% must yield EV <= 0", odds.expectedValuePerUnit < 0.0)
    }

    @Test
    fun boundedKellyReturnsZeroWhenEvNegative() {
        val bounds = RiskBounds(rtpDeclared = 0.99, stopLossVes = 200.0, takeProfitVes = 300.0, maxExposurePct = 0.02, kellyFraction = 0.25)
        val kelly = TelemetryMath.evaluateBoundedKelly(1000.0, winProb = 5.0 / 6.0, payoutMultiplier = 1.18, bounds = bounds)
        assertEquals(0.0, kelly.recommendedStakeVes, 1e-9)
        assertNotNull(kelly.warning)
    }

    @Test
    fun boundedKellyClampsPositiveEdgeToMaxExposure() {
        val bounds = RiskBounds(rtpDeclared = 0.99, stopLossVes = 200.0, takeProfitVes = 300.0, maxExposurePct = 0.02, kellyFraction = 0.25)
        val kelly = TelemetryMath.evaluateBoundedKelly(1000.0, winProb = 0.75, payoutMultiplier = 2.5, bounds = bounds)
        assertEquals(20.0, kelly.recommendedStakeVes, 1e-6)
    }

    @Test
    fun dropOldestQueueMaintainsCapacityAndCountsDrops() {
        val queue = DropOldestFrameQueue<Int>(capacity = 2)
        assertFalse(queue.push(1))
        assertFalse(queue.push(2))
        assertTrue(queue.push(3))
        assertEquals(1L, queue.droppedCount)
        assertEquals(2, queue.pop())
        assertEquals(3, queue.pop())
    }

    @Test
    fun dHashIdenticalFramesHaveZeroDistance() {
        val grid = IntArray(72) { it * 3 }
        val h1 = VisionRoiEngine.computeDHash64(grid).toString(16).padStart(16, '0')
        val h2 = VisionRoiEngine.computeDHash64(grid).toString(16).padStart(16, '0')
        assertEquals(0, VisionRoiEngine.hammingDistance(h1, h2))
    }

    @Test
    fun secolaiContractDetectsTamperAndForbiddenClaims() {
        val rules = """[{"rule_id":"r1","description":"OCR audit","max_ocr_error_threshold":0.05,"skip_duplicate_hamming":6,"enabled":true}]"""
        val bounds = """{"rtp_declared":0.99,"stop_loss_ves":200,"take_profit_ves":300,"max_exposure_pct":0.02,"kelly_fraction":0.25}"""
        val createdAt = "2026-12-23T00:00:00Z"
        val canonical = SecolaiJohnsonEngine.canonicalPayload("sj-test", "1.0.0", rules, bounds, createdAt)
        val checksum = SecolaiJohnsonEngine.sha256Hex(canonical)

        val valid = SecolaiJohnsonEngine.validateContract("sj-test", "1.0.0", checksum, rules, bounds, createdAt)
        assertTrue(valid.isValid)

        val tampered = SecolaiJohnsonEngine.validateContract("sj-test", "1.0.0", checksum, rules, bounds.replace("200", "9999"), createdAt)
        assertFalse(tampered.isValid)
        assertFalse(tampered.checksumOk)

        assertNotNull(SecolaiJohnsonEngine.detectForbiddenClaim("Predictor determinista 100% garantizado"))
    }

    @Test
    fun hmacSignatureHasExpectedLength() {
        val sig = ConnectorSecurity.hmacSha256Hex("secret", "{\"ok\":true}".toByteArray())
        assertEquals(64, sig.length)
    }

    @Test
    fun monteCarloVarianceSimulationIsReproducibleAndEducational() {
        val r1 = com.example.domain.MonteCarloSimulator.runVarianceSimulation(
            initialBankrollVes = 1000.0,
            stakeVes = 20.0,
            boardSize = BoardSize.SMALL,
            badPortals = 1,
            step = 1,
            roundsPerTrial = 60,
            trials = 60,
            bounds = RiskBounds(stopLossVes = 200.0, takeProfitVes = 200.0),
            seed = 12345L,
        )
        val r2 = com.example.domain.MonteCarloSimulator.runVarianceSimulation(
            initialBankrollVes = 1000.0,
            stakeVes = 20.0,
            boardSize = BoardSize.SMALL,
            badPortals = 1,
            step = 1,
            roundsPerTrial = 60,
            trials = 60,
            bounds = RiskBounds(stopLossVes = 200.0, takeProfitVes = 200.0),
            seed = 12345L,
        )
        assertEquals(r1.meanFinalBankroll, r2.meanFinalBankroll, 1e-6)
        assertTrue(r1.theoreticalEvPerRound < 0.0)
        assertTrue(r1.sampleCurves.isNotEmpty())
        assertTrue(com.example.domain.DidacticAcademyCatalog.modules.size >= 6)
    }

    @Test
    fun largeBoardMatchesExactSteppedPyramidMultipliersFromScreenshots() {
        // Row counts from row 1 (bottom) to row 13 (top): 20, 19, ..., 8
        assertEquals(20, BoardSize.LARGE.portalsAtRow(1))
        assertEquals(8, BoardSize.LARGE.portalsAtRow(13))

        val b5r1 = TelemetryMath.computeImpliedOdds(BoardSize.LARGE, badPortals = 5, step = 1, rtp = 0.99)
        val b5r2 = TelemetryMath.computeImpliedOdds(BoardSize.LARGE, badPortals = 5, step = 2, rtp = 0.99)
        val b5r13 = TelemetryMath.computeImpliedOdds(BoardSize.LARGE, badPortals = 5, step = 13, rtp = 0.99)
        assertEquals(1.32, b5r1.rtpAdjustedMultiplier, 0.02)
        assertEquals(1.79, b5r2.rtpAdjustedMultiplier, 0.02)
        assertEquals(730.90, b5r13.rtpAdjustedMultiplier, 0.05)

        val b1r1 = TelemetryMath.computeImpliedOdds(BoardSize.LARGE, badPortals = 1, step = 1, rtp = 0.99)
        val b1r13 = TelemetryMath.computeImpliedOdds(BoardSize.LARGE, badPortals = 1, step = 13, rtp = 0.99)
        assertEquals(1.04, b1r1.rtpAdjustedMultiplier, 0.02)
        assertEquals(2.82, b1r13.rtpAdjustedMultiplier, 0.02)

        val b2r13 = TelemetryMath.computeImpliedOdds(BoardSize.LARGE, badPortals = 2, step = 13, rtp = 0.99)
        val b3r13 = TelemetryMath.computeImpliedOdds(BoardSize.LARGE, badPortals = 3, step = 13, rtp = 0.99)
        val b4r13 = TelemetryMath.computeImpliedOdds(BoardSize.LARGE, badPortals = 4, step = 13, rtp = 0.99)
        assertEquals(8.95, b2r13.rtpAdjustedMultiplier, 0.03)
        assertEquals(32.24, b3r13.rtpAdjustedMultiplier, 0.05)
        assertEquals(137.04, b4r13.rtpAdjustedMultiplier, 0.10)
    }

    @Test
    fun portalColorScannerDetectsMagentaAndCyanZones() {
        val bmp = android.graphics.Bitmap.createBitmap(100, 100, android.graphics.Bitmap.Config.ARGB_8888)
        // Paint dark background
        bmp.eraseColor(android.graphics.Color.rgb(15, 17, 26))
        // Paint magenta bad portal spot inside board area (y: 16..62, x: 4..90)
        for (y in 28..42) {
            for (x in 25..40) {
                bmp.setPixel(x, y, android.graphics.Color.rgb(220, 40, 110))
            }
        }
        // Paint cyan safe portal spot inside board area
        for (y in 45..55) {
            for (x in 55..70) {
                bmp.setPixel(x, y, android.graphics.Color.rgb(30, 210, 240))
            }
        }
        val scan = com.example.domain.PortalColorScanner.scanBitmap(bmp, previousHashHex = null)
        assertTrue("Expected magenta bad portal zones", scan.badPortalsDetected > 0)
        assertTrue("Expected cyan safe portal zones", scan.safePortalsDetected > 0)
        assertEquals(25, scan.badZoneCounts5x5.size)
        assertFalse(scan.isSameScreen)
    }

    @Test
    fun neuroAdaptiveEngineLearnsBayesianZonesAndDetectsIntents() {
        val bounds = RiskBounds(rtpDeclared = 0.99, stopLossVes = 200.0, takeProfitVes = 300.0, maxExposurePct = 0.02, kellyFraction = 0.25)
        val rounds = listOf(
            com.example.data.local.RoundEntity(
                id = "r1",
                sessionId = "s1",
                roundIndex = 1,
                boardSize = "large",
                badPortals = 5,
                stepsCleared = 0,
                stakeVes = 10.0,
                observedMultiplier = 0.0,
                impliedProbability = 0.75,
                outcome = "LOSS",
                netPnlVes = -10.0,
                bankrollAfterVes = 990.0,
                createdAt = "2026-12-29T00:00:00Z",
            ),
            com.example.data.local.RoundEntity(
                id = "r2",
                sessionId = "s1",
                roundIndex = 2,
                boardSize = "large",
                badPortals = 5,
                stepsCleared = 1,
                stakeVes = 30.0,
                observedMultiplier = 1.32,
                impliedProbability = 0.75,
                outcome = "WIN",
                netPnlVes = 9.6,
                bankrollAfterVes = 999.6,
                createdAt = "2026-12-29T00:00:10Z",
            ),
        )
        val stats = TelemetryMath.computeSessionStats(1000.0, rounds, emptyList(), bounds)
        val scan = com.example.domain.VisualPortalScan(
            badPortalsDetected = 5,
            safePortalsDetected = 1,
            dominantBoardHint = "large",
            sampleHashHex = "0123456789abcdef",
            hammingDeltaFromPrev = 12,
            isSameScreen = false,
            detectedPoints = emptyList(),
            badZoneCounts5x5 = List(25) { 1 },
            simpleSummary = "5 portales malos y 1 seguro detectados.",
        )
        val phase = com.example.domain.NeuroAdaptiveEngine.inferPhase(scan)
        assertEquals(com.example.domain.LiveAgentPhase.ROUND_REVEALED, phase)

        val nowMs = 1_700_000_000_000L
        val recentTimestamps = listOf(nowMs - 4000L, nowMs - 2000L, nowMs)
        val behavioral = com.example.domain.NeuroAdaptiveEngine.evaluateBehavioralSignals(
            scan = scan,
            phase = phase,
            rounds = rounds,
            stats = stats,
            bounds = bounds,
            recentCaptureTimestampsMs = recentTimestamps,
            targetStep = 1,
            boardSize = BoardSize.LARGE,
            nowMs = nowMs,
        )
        assertEquals(com.example.domain.PlayerIntent.LOSS_CHASING, behavioral.dominantIntent)
        assertTrue(behavioral.tiltRiskScore >= 65)

        val updated = com.example.domain.NeuroAdaptiveEngine.learnFromObservation(
            current = com.example.domain.NeuroAdaptiveSnapshot(),
            scan = scan,
            rounds = rounds,
            behavioral = behavioral,
            updatedAtIso = "2026-12-29T00:00:15Z",
        )
        assertEquals(1, updated.samplesLearned)
        assertEquals(2, updated.roundsLearned)
        assertTrue(updated.experiencePoints >= 13)
        assertTrue(updated.rngUniformityZScore <= 1.96)
        assertTrue(updated.rngFairnessLabel.contains("normal y parejo"))
        val clusteredAlphas = MutableList(25) { 1.0 }.apply { this[0] = 35.0 }
        assertTrue(com.example.domain.NeuroAdaptiveEngine.computeZoneUniformityZ(clusteredAlphas) > 2.8)
        assertEquals(2 to "Nivel 2 · Observador", com.example.domain.NeuroAdaptiveEngine.levelForXp(20))
    }
}
