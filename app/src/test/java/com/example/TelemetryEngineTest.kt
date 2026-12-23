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
}
