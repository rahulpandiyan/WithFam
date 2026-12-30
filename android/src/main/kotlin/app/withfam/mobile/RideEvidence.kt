package app.withfam.mobile

import kotlin.math.*

/** 8s, 10Hz magnitude in m/s². Vehicle hints never enter alert decisions. */
object TravelMode {
    private val labels = listOf("Walking", "Cycling", "Motorized travel")

    // Motorized subclasses overlap substantially. Do not imply a particular vehicle.
    fun grouped(scores: List<Double>): String? {
        if (scores.size!=5 || scores.any { !it.isFinite() }) return null
        val peak=scores.max()
        val weights=scores.map { exp(it-peak) }
        val grouped=listOf(weights[0],weights[1],weights.drop(2).sum())
        val best=grouped.max()
        return if (best>=.8*weights.sum()) labels[grouped.indexOf(best)] else null
    }
    fun features(window: DoubleArray): DoubleArray? {
        if (window.size != 80 || window.any { !it.isFinite() }) return null
        val mean=window.average()
        val a=DoubleArray(80){window[it]-mean}
        val sd=sqrt(a.sumOf { it*it }/80)
        if (sd !in .031..14.99) return null
        val features=mutableListOf(ln(sd),ln((1..79).sumOf { abs(a[it]-a[it-1]) }/79+.001),
            a.maxOf { abs(it) }/sd,a.sumOf { abs(it) }/80/sd)
        for (k in listOf(1,2,3,4,5,6,8,10,15,20)) {
            features += (k..79).sumOf { a[it]*a[it-k] }/(80-k)/(sd*sd)
        }
        // Spectral features (train_v2.py): naive DFT at 10 Hz over 8 s,
        // bins k=0..40 at 0.125 Hz steps; DC bin excluded from power.
        val power=DoubleArray(41)
        for (k in 1..40) {
            var re=0.0; var im=0.0
            for (n in 0..79) {
                val ang=2*PI*k*n/80
                re+=a[n]*cos(ang); im+=a[n]*sin(ang)
            }
            power[k]=re*re+im*im
        }
        val total=power.sum()+1e-12
        for (band in listOf(1..3,4..7,8..15,16..23,24..39)) {
            features += ln((band.sumOf { power[it] })/total+1e-9)
        }
        val domBin=(1..40).maxByOrNull { power[it] } ?: 1
        features += domBin*0.025
        val entropy=-(0..40).sumOf { k ->
            val p=power[k]/total; p*ln(p+1e-12) } / ln(41.0)
        features += entropy
        fun signbit(v: Double)= v<0 || (v==0.0 && v.toRawBits()<0)
        features += (1..79).count { signbit(a[it])!=signbit(a[it-1]) }/79.0
        features += ln((0..77).sumOf { abs(a[it]-2*a[it+1]+a[it+2]) }/78+.001)
        return features.toDoubleArray()
    }

    fun estimate(window: DoubleArray): String? = features(window)?.let { classify(it) }

    fun classify(vector: DoubleArray): String? {
        val probs=probabilities(vector) ?: return null
        // The forest lacks auto-rickshaw and motorcycle labels. A high car
        // score alone cannot disambiguate them. Let fusion refine the group.
        return grouped(probs.map { ln(it+1e-12) })
    }

    internal fun probabilities(vector: DoubleArray): DoubleArray? {
        if (vector.size!=23 || vector.any { !it.isFinite() }) return null
        val probs=DoubleArray(5)
        for (root in rideForestRoots) {
            var node=root
            while (rideForestFeature[node]>=0) {
                node=if (vector[rideForestFeature[node]]<=rideForestThreshold[node])
                    rideForestLeft[node] else rideForestRight[node]
            }
            for (c in 0..4) probs[c]+=rideForestLeafProbs[node*5+c].toDouble()
        }
        return DoubleArray(5) { probs[it]/rideForestRoots.size }
    }
}

/** Two fresh moving GPS readings, then a sharp rotational impact and two stopped fixes.
 * Milliseconds use the monotonic sensor clock. Any evidence gap fails closed. */
class RideEvidence {
    private var movingAt=-100000L
    private var movingCount=0
    private var impactAt=-1L
    private var firstStop=-1L
    private var lastFix=-1L
    private var lastSample=-1L
    private var stillStart=-1L
    private var stable=false

    fun sample(at: Long, acceleration: Double, rotation: Double) {
        if (at<=lastSample) return
        if (lastSample>=0 && at-lastSample>150 && !stable) clearImpact()
        lastSample=at
        if (!acceleration.isFinite() || !rotation.isFinite()) { clearImpact(); return }
        if (movingCount>=2 && at-movingAt in 0..25000 && acceleration>=30 && rotation>=4) {
            impactAt=at
            stillStart=-1
            firstStop=-1
            stable=false
        }
        if (impactAt<0 || stable) return
        if (at-impactAt>8000) { clearImpact(); return }
        if (abs(acceleration-9.81)>1.6 || rotation>0.55) stillStart=-1
        else if (stillStart<0) stillStart=at
        else if (at-stillStart>=2000) stable=true
    }

    fun fix(at: Long, speed: Double?, accuracy: Float): Boolean {
        if (at<=lastFix) return false
        val gap=at-lastFix
        lastFix=at
        if (speed==null || speed !in 0.0..75.0 || accuracy !in .1f..25f) {
            movingCount=0
            clearImpact()
            return false
        }
        if (speed>=5.56) {
            movingCount=if (at-movingAt in 1000..25000) movingCount+1 else 1
            movingAt=at
        } else movingCount=0
        if (impactAt<0 || at<=impactAt) return false
        if (at-impactAt>50000 || speed>1.5 || gap>25000) { clearImpact(); return false }
        if (firstStop<0) firstStop=at
        if (!stable || at-firstStop<5000) return false
        clearImpact()
        return true
    }

    private fun clearImpact() {
        impactAt=-1
        firstStop=-1
        stillStart=-1
        stable=false
    }
}

enum class RideAction { WAIT, CANCEL, PROMPT_ONLY, ASK_CIRCLE }

fun rideAction(remaining: Long, eligible: Boolean, optedIn: Boolean, practice: Boolean): RideAction = when {
    !eligible || remaining < -5000 -> RideAction.CANCEL
    remaining>0 -> RideAction.WAIT
    practice || !optedIn -> RideAction.PROMPT_ONLY
    else -> RideAction.ASK_CIRCLE
}

/** Coverage is measured from the gaps between usable speed observations, including
 * the beginning and end. No coordinates, raw sensor samples or route are retained. */
class RideSummary(private val start: Long) {
    private var previous = start
    private var longest = 0L
    private var samples = 0
    private var peak = 0
    fun record(time: Long, speed: Double?, accuracy: Float) {
        if (time<=previous || accuracy !in .1f..25f || speed==null || speed !in 0.0..75.0) return
        samples++
        peak=maxOf(peak,(speed*3.6).roundToInt())
        longest=maxOf(longest,time-previous)
        previous=time
    }
    fun finish(now: Long): String {
        val elapsed=((now-start)/1000).coerceAtLeast(0)
        val gap=maxOf(longest,now-previous)/1000
        val duration="${elapsed/60} min ${elapsed%60} s"
        if (samples==0) return "$duration · No reliable speed readings"
        return "$duration · Peak $peak km/h · $samples reliable speed readings · Longest gap $gap s"
    }
}
