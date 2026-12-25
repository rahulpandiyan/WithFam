package app.withfam.mobile

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class MotionClassifierTest {
    @Test fun classifiesStillWalkingAndFastMotion() {
        assertEquals(
            MotionState.STILL,
            MotionClassifier.classify(MotionSample(distanceMeters = 3f, deltaMillis = 10_000, speedMps = 0.2f, accuracyMeters = 15f)),
        )
        assertEquals(
            MotionState.WALKING,
            MotionClassifier.classify(MotionSample(distanceMeters = 25f, deltaMillis = 18_000, speedMps = 1.4f, accuracyMeters = 10f)),
        )
        assertEquals(
            MotionState.MOVING_FAST,
            MotionClassifier.classify(MotionSample(distanceMeters = 120f, deltaMillis = 10_000, speedMps = 12f, accuracyMeters = 12f)),
        )
    }

    @Test fun rejectsInvalidSamplesAndDetectsAccelVariance() {
        assertEquals(
            MotionState.UNKNOWN,
            MotionClassifier.classify(MotionSample(distanceMeters = 10f, deltaMillis = 0, speedMps = 1f, accuracyMeters = 10f)),
        )
        val stillSamples = List(10) { Triple(0f, 0f, 9.81f) }
        val walkingSamples = (0 until 10).map { i -> Triple(0f, 0f, if (i % 2 == 0) 13.0f else 6.5f) }
        assertTrue(MotionClassifier.magnitudeVariance(stillSamples)!! < MotionClassifier.STILL_ACCEL_VAR_THRESHOLD)
        assertTrue(MotionClassifier.magnitudeVariance(walkingSamples)!! > MotionClassifier.WALKING_ACCEL_VAR_THRESHOLD)
    }
}
