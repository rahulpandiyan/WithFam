package app.withfam.mobile

import kotlin.math.*

enum class Travel(val badge: String) {
    STILL("Stopped"), WALK("Walking"), RUN("Running"), CYCLE("Cycling"),
    RIDE("Driving"), CAR("Car"), MOTO("Motorbike"), BUS("Bus"), RAIL("Train"), AUTO("Auto"), MOVING("Moving");

    companion object {
        // A walking-speed reading with uncertainty spanning zero is weak
        // evidence for both the movement label and the costly sensor burst.
        fun reliableSpeed(speed: Double, uncertainty: Float?): Boolean =
            speed in 0.0..75.0 && (uncertainty == null ||
                (uncertainty in 0f..3f && (speed < .65 || uncertainty < speed)))

        fun modeTransition(before: Double?, after: Double): Boolean =
            before!=null && abs(after-before)>=4.0 && (min(before,after)<2.5 ||
                max(before,after)>=2*min(before,after))

        fun choice(label: String?) = when(label) {
            "Walk", "Walking" -> WALK
            "Bicycle", "Cycling" -> CYCLE
            "Scooter or motorcycle" -> MOTO
            "Car" -> CAR
            "Auto-rickshaw" -> AUTO
            "Bus" -> BUS
            "Train or metro" -> RAIL
            "Motorized travel", "Riding", "Driving" -> RIDE
            else -> null
        }

        fun estimate(speed: Double?, hint: Travel?=null, choice: Travel?=null): Travel? {
            if (speed==null || speed !in 0.0..75.0) return null
            return when {
                speed<.65 -> STILL
                choice!=null -> choice
                hint==CYCLE && speed<18 -> CYCLE
                hint==RUN && speed<10 -> RUN
                hint==WALK && speed<3 -> WALK
                hint==RIDE && speed>=2.5 -> RIDE
                speed in .8..1.95 -> WALK
                speed>=5.56 -> RIDE
                else -> MOVING
            }
        }
    }
}

fun Pin.inTransit(ageSeconds: Long): Boolean =
    travelLabel(ageSeconds)?.let { it!=Travel.STILL.badge }==true

fun Pin.travelLabel(ageSeconds: Long): String? {
    if (ageSeconds !in 0..90 || accuracy>30) return null
    val label=travel ?: Travel.estimate(speed) ?: return null
    return label.badge
}

/** One transition per trip. Idle exit requires observations, never a missing signal. */
class TripDetector {
    private var first=-1L
    private var last=-1L
    private var idle=-1L
    private var lastStop=-1L
    var travelling=false
        private set

    fun reset() {
        first=-1L
        last=-1L
        idle=-1L
        lastStop=-1L
        travelling=false
    }

    fun observe(time: Long, speed: Double?, accuracy: Float, hint: Travel?): Boolean {
        if (time<=last) return travelling
        if (last>=0 && time-last>45000) first=-1
        last=time
        if (speed==null || speed !in 0.0..75.0 || accuracy !in .1f..30f) {
            first=-1
            // Never start a trip on noisy/missing-speed fixes, but don't erase an
            // already-started stop timer just because the user walked indoors.
            if (!travelling) idle=-1
            return travelling
        }
        val moving=speed>=5.56 || (speed>=2.5 && hint in setOf(Travel.CYCLE,Travel.RIDE,Travel.CAR,Travel.MOTO,Travel.BUS,Travel.AUTO,Travel.RAIL))
        if (moving && !(hint==Travel.RUN && speed<10)) {
            if(first<0) first=time
            if(time-first>=5000) travelling=true
            idle=-1
        } else {
            first=-1
            if (speed<2.0) {
                if(idle<0 || time-lastStop>360000) idle=time
                lastStop=time
                if(time-idle>=180000) travelling=false
            } else idle=-1
        }
        return travelling
    }
}

/** Incremental per-phone class centroids. Only explicitly labeled feature windows
 * contribute. No GPS samples, coordinates, raw sensor traces or timestamps. */
class PersonalModes(encoded: Set<String> = emptySet()) {
    private val centers=mutableMapOf<Travel,Pair<Int,DoubleArray>>()
    init {
        encoded.forEach { row ->
            val cells=row.split(",")
            val label=Travel.entries.find { it.name==cells.first() } ?: return@forEach
            if (cells.size!=16) return@forEach
            val count=cells[1].toIntOrNull()?.takeIf { it in 1..10000 } ?: return@forEach
            val f=cells.drop(2).mapNotNull { it.toDoubleOrNull()?.takeIf(Double::isFinite) }
            if (f.size==14) centers[label]=count to f.toDoubleArray()
        }
    }
    // V2 appends nine forest features. Keep saved personal centers compatible.
    private fun vector(input: DoubleArray): DoubleArray? {
        if ((input.size!=14 && input.size!=23) || input.any { !it.isFinite() }) return null
        return if (input.size==14) input else input.copyOf(14)
    }
    fun train(label: Travel, input: DoubleArray) {
        val x=vector(input) ?: return
        val (n,old)=centers[label] ?: (0 to DoubleArray(14))
        val count=min(n+1,10000)
        centers[label]=count to DoubleArray(14){old[it]+(x[it]-old[it])/count}
    }
    fun encode()=centers.map { (k,v)->"${k.name},${v.first},"+v.second.joinToString(",") }.toSet()
    fun predict(input: DoubleArray): Travel? {
        val x=vector(input) ?: return null
        val matches=centers.filterValues { it.first>=6 }.map { (label,entry) ->
            label to sqrt(x.indices.sumOf { (x[it]-entry.second[it]).pow(2) }/x.size)
        }.sortedBy { it.second }
        if (matches.size<2 || matches[0].second>.38 || matches[0].second+.12>=matches[1].second) return null
        return matches.first().first
    }
}

/**
 * Converts raw GPS speed (m/s) to a clean km/h display value.
 * Suppresses stationary GPS Doppler drift (< 5 km/h) and noisy fixes (> 25 m accuracy)
 * so a phone sitting still always shows 0 km/h instead of 2–3 km/h.
 */
fun cleanSpeedKmh(speedMps: Double?, accuracyMeters: Float = 10f): Int {
    if (speedMps == null || !speedMps.isFinite() || speedMps !in 0.0..75.0) return 0
    if (!accuracyMeters.isFinite() || accuracyMeters !in 0.1f..25f) return 0
    val floorMps = if (accuracyMeters > 12f) 1.6 else 1.4
    return if (speedMps < floorMps) 0 else (speedMps * 3.6).roundToInt()
}

// Only the member sheets suppress movement while inside a saved place.
internal fun Pin.sheetMovement(age: Long, place: CirclePlace?, includeHeading: Boolean=false): String? {
    if (place!=null) return null
    val cleaned = if (age in 0..120) cleanSpeedKmh(speed, accuracy.toFloat()) else 0
    val kmh = cleaned.takeIf { it > 0 }?.let { "$it km/h" }
    val direction=heading?.takeIf { includeHeading && age in 0..120 && it in 0.0..360.0 && cleaned > 0 }?.let {
        listOf("N","NE","E","SE","S","SW","W","NW")[(it/45).roundToInt()%8]
    }
    val mode = travelLabel(age)?.takeUnless { cleaned == 0 && it == Travel.MOVING.badge }
    return listOfNotNull(mode, kmh, direction).joinToString(" · ").ifEmpty { null }
}

internal fun fallbackTravelSpeed(distance: Float, elapsedMs: Long, before: Float, after: Float): Double? {
    if (elapsedMs !in 3000..30000 || before !in 0.1f..20f || after !in 0.1f..20f) return null
    if (distance < 2 * (before + after)) return null
    return (distance * 1000.0 / elapsedMs).takeIf { it in 5.56..55.0 }
}
