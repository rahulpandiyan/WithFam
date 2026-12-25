package app.withfam.mobile

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Pure-Kotlin stationary vs. moving classifier (PRD FR-12 adaptive sampling, FR-39 baseline).
 * Supports both GPS delta signals and optional accelerometer magnitude variance windows.
 * Never used as proof of safety or emergency; designed with a pluggable interface for
 * Play Services Activity Recognition or a future validated LiteRT HAR model.
 */
enum class MotionState {
    STILL,
    WALKING,
    MOVING_FAST,
    UNKNOWN,
}

data class MotionSample(
    val distanceMeters: Float,
    val deltaMillis: Long,
    val speedMps: Float?,
    val accuracyMeters: Float,
    val accelVariance: Double? = null,
)

interface ActivityClassifierAdapter {
    fun classify(sample: MotionSample): MotionState
}

object MotionClassifier : ActivityClassifierAdapter {
    const val STILL_MAX_SPEED_MPS = 0.6f
    const val WALKING_MAX_SPEED_MPS = 2.6f
    const val STILL_ACCEL_VAR_THRESHOLD = 0.08
    const val WALKING_ACCEL_VAR_THRESHOLD = 1.8

    override fun classify(sample: MotionSample): MotionState {
        if (sample.deltaMillis <= 0 || !sample.accuracyMeters.isFinite() || sample.accuracyMeters <= 0f) {
            return MotionState.UNKNOWN
        }
        val estimatedSpeed = when {
            sample.speedMps != null && sample.speedMps.isFinite() && sample.speedMps >= 0f -> sample.speedMps
            sample.distanceMeters.isFinite() && sample.distanceMeters >= 0f ->
                sample.distanceMeters / (sample.deltaMillis / 1000f)
            else -> return MotionState.UNKNOWN
        }

        // If displacement is smaller than reported horizontal uncertainty, avoid calling movement from GPS jitter alone.
        val reliableDisplacement = sample.distanceMeters > maxOf(10f, sample.accuracyMeters)
        val accelVar = sample.accelVariance?.takeIf { it.isFinite() && it >= 0.0 }

        return when {
            accelVar != null && accelVar < STILL_ACCEL_VAR_THRESHOLD && estimatedSpeed < STILL_MAX_SPEED_MPS ->
                MotionState.STILL
            !reliableDisplacement && estimatedSpeed < STILL_MAX_SPEED_MPS ->
                MotionState.STILL
            accelVar != null && accelVar >= WALKING_ACCEL_VAR_THRESHOLD && estimatedSpeed <= WALKING_MAX_SPEED_MPS ->
                MotionState.WALKING
            estimatedSpeed <= WALKING_MAX_SPEED_MPS && reliableDisplacement ->
                MotionState.WALKING
            estimatedSpeed > WALKING_MAX_SPEED_MPS && reliableDisplacement ->
                MotionState.MOVING_FAST
            !reliableDisplacement && accelVar != null && accelVar >= STILL_ACCEL_VAR_THRESHOLD ->
                MotionState.WALKING
            else -> MotionState.UNKNOWN
        }
    }

    /** Computes variance of gravity-normalized acceleration magnitude (m/s^2) over a window. */
    fun magnitudeVariance(samples: List<Triple<Float, Float, Float>>): Double? {
        if (samples.size < 2) return null
        val mags = samples.map { (x, y, z) ->
            sqrt((x * x + y * y + z * z).toDouble())
        }
        val mean = mags.average()
        return mags.sumOf { abs(it - mean) * abs(it - mean) } / mags.size
    }
}
