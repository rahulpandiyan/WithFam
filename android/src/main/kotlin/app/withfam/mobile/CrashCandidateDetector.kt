package app.withfam.mobile

import kotlin.math.sqrt

/**
 * Research-only crash/fall candidate baseline (PRD FR-38, Section 10.6 — P2).
 *
 * IMPORTANT:
 * - DISABLED BY DEFAULT (`enabled = false`). Must NOT trigger real SOS alerts or emergency calls.
 * - Uses orientation-invariant accelerometer + gyroscope magnitudes (Research Plan L104 baseline).
 * - Exposes [IncidentModelAdapter] so a future independently validated LiteRT (.tflite) model
 *   can replace/augment the rule baseline without changing callers.
 */
data class ImuSample(
    val timestampMillis: Long,
    val ax: Float,
    val ay: Float,
    val az: Float,
    val gx: Float = 0f,
    val gy: Float = 0f,
    val gz: Float = 0f,
) {
    val accelMagnitude: Double get() = sqrt((ax * ax + ay * ay + az * az).toDouble())
    val gyroMagnitude: Double get() = sqrt((gx * gx + gy * gy + gz * gz).toDouble())
}

data class CrashCandidate(
    val detectedAtMillis: Long,
    val peakAccelMps2: Double,
    val peakGyroRadPerSec: Double,
    val source: String,
    val confidence: Float,
)

interface IncidentModelAdapter {
    /** Returns a candidate only when evidence exceeds the adapter's research threshold. */
    fun evaluate(window: List<ImuSample>): CrashCandidate?
}

class CrashCandidateDetector(
    val enabled: Boolean = false,
    private val modelAdapter: IncidentModelAdapter? = null,
    private val freefallThresholdMps2: Double = 3.5,
    private val impactThresholdMps2: Double = 28.0,
    private val gyroSpikeRadPerSec: Double = 4.0,
    private val postImpactStillVariance: Double = 0.6,
    private val impactAfterFreefallWindowMs: Long = 1_200L,
    private val stillnessWindowMs: Long = 2_000L,
) {
    private enum class Stage { IDLE, FREEFALL, IMPACTED }

    private var stage = Stage.IDLE
    private var freefallAtMs = 0L
    private var impactAtMs = 0L
    private var peakAccel = 0.0
    private var peakGyro = 0.0
    private val postImpactMags = mutableListOf<Double>()

    fun reset() {
        stage = Stage.IDLE
        freefallAtMs = 0L
        impactAtMs = 0L
        peakAccel = 0.0
        peakGyro = 0.0
        postImpactMags.clear()
    }

    /** Processes one IMU sample. Always returns null when disabled (default). */
    fun onSample(sample: ImuSample, window: List<ImuSample> = emptyList()): CrashCandidate? {
        if (!enabled) return null

        modelAdapter?.let { adapter ->
            if (window.isNotEmpty()) {
                adapter.evaluate(window)?.let { return it }
            }
        }

        val a = sample.accelMagnitude
        val g = sample.gyroMagnitude
        if (!a.isFinite() || !g.isFinite()) return null

        return when (stage) {
            Stage.IDLE -> {
                if (a <= freefallThresholdMps2) {
                    stage = Stage.FREEFALL
                    freefallAtMs = sample.timestampMillis
                }
                null
            }
            Stage.FREEFALL -> {
                if (sample.timestampMillis - freefallAtMs > impactAfterFreefallWindowMs) {
                    reset()
                    return null
                }
                if (a >= impactThresholdMps2 && g >= gyroSpikeRadPerSec) {
                    stage = Stage.IMPACTED
                    impactAtMs = sample.timestampMillis
                    peakAccel = a
                    peakGyro = g
                    postImpactMags.clear()
                }
                null
            }
            Stage.IMPACTED -> {
                if (a > peakAccel) peakAccel = a
                if (g > peakGyro) peakGyro = g
                postImpactMags.add(a)
                val elapsed = sample.timestampMillis - impactAtMs
                if (elapsed < stillnessWindowMs) return null

                val mean = postImpactMags.average()
                val variance = postImpactMags.sumOf { (it - mean) * (it - mean) } / postImpactMags.size
                val result = if (postImpactMags.size >= 3 && variance <= postImpactStillVariance) {
                    CrashCandidate(
                        detectedAtMillis = sample.timestampMillis,
                        peakAccelMps2 = peakAccel,
                        peakGyroRadPerSec = peakGyro,
                        source = "RULE_BASELINE_RESEARCH_ONLY",
                        confidence = 0.0f, // Uncalibrated rule baseline — never claim probability.
                    )
                } else null
                reset()
                result
            }
        }
    }
}
