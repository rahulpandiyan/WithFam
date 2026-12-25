package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class CrashCandidateDetectorTest {
    @Test fun disabledByDefaultNeverEmitsCandidate() {
        val detector = CrashCandidateDetector() // enabled = false
        assertFalse(detector.enabled)
        assertNull(detector.onSample(ImuSample(0, 0f, 0f, 1f)))
        assertNull(detector.onSample(ImuSample(200, 35f, 0f, 0f, 6f, 0f, 0f)))
        assertNull(detector.onSample(ImuSample(1000, 0f, 0f, 9.81f)))
        assertNull(detector.onSample(ImuSample(2000, 0f, 0f, 9.81f)))
        assertNull(detector.onSample(ImuSample(3000, 0f, 0f, 9.81f)))
    }

    @Test fun researchModeDetectsFreefallImpactStillnessSequence() {
        val detector = CrashCandidateDetector(enabled = true)
        assertNull(detector.onSample(ImuSample(0, 0f, 0f, 1.0f))) // freefall
        assertNull(detector.onSample(ImuSample(250, 34f, 5f, 0f, 5.5f, 1f, 0f))) // impact + gyro spike
        assertNull(detector.onSample(ImuSample(900, 0f, 0f, 9.81f)))
        assertNull(detector.onSample(ImuSample(1600, 0f, 0f, 9.82f)))
        val candidate = detector.onSample(ImuSample(2400, 0f, 0f, 9.80f))
        assertNotNull(candidate)
        assertEquals("RULE_BASELINE_RESEARCH_ONLY", candidate!!.source)
        assertEquals(0.0f, candidate.confidence)
    }

    @Test fun ignoresNormalMovementAfterImpact() {
        val detector = CrashCandidateDetector(enabled = true)
        assertNull(detector.onSample(ImuSample(0, 0f, 0f, 1.0f)))
        assertNull(detector.onSample(ImuSample(250, 34f, 0f, 0f, 5.5f, 0f, 0f)))
        assertNull(detector.onSample(ImuSample(900, 0f, 0f, 15.0f)))
        assertNull(detector.onSample(ImuSample(1600, 0f, 0f, 6.0f)))
        assertNull(detector.onSample(ImuSample(2400, 0f, 0f, 14.5f)))
    }
}
