package app.withfam.mobile

import kotlin.math.*

enum class Travel(val badge: String) {
    STILL("Stopped"), WALK("Walking"), RUN("Running"), CYCLE("Cycling"),
    RIDE("Riding"), CAR("Car"), MOTO("Motorbike"), BUS("Bus"), RAIL("Train"), AUTO("Auto"), MOVING("Moving");

    companion object {
        fun choice(label: String?) = when(label) {
            "Walk", "Walking" -> WALK
            "Bicycle", "Cycling" -> CYCLE
            "Scooter or motorcycle" -> MOTO
            "Car" -> CAR
            "Auto-rickshaw" -> AUTO
            "Bus" -> BUS
            "Train or metro" -> RAIL
            "Motorized travel" -> RIDE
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
                hint==RIDE -> RIDE
                speed in .8..1.95 -> WALK
                speed>=5.56 -> RIDE
                else -> MOVING
            }
        }
    }
}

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
    fun observe(time: Long, speed: Double?, accuracy: Float, hint: Travel?): Boolean {
        if (time<=last) return travelling
        if (last>=0 && time-last>45000) first=-1
        last=time
        if (speed==null || speed !in 0.0..75.0 || accuracy !in .1f..30f) {
            first=-1;idle=-1
            return travelling
        }
        val moving=speed>=5.56 || (speed>=2.5 && hint in setOf(Travel.CYCLE,Travel.RIDE))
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
    fun train(label: Travel, x: DoubleArray) {
        if (x.size!=14 || x.any { !it.isFinite() }) return
        val (n,old)=centers[label] ?: (0 to DoubleArray(14))
        val count=min(n+1,10000)
        centers[label]=count to DoubleArray(14){old[it]+(x[it]-old[it])/count}
    }
    fun encode()=centers.map { (k,v)->"${k.name},${v.first},"+v.second.joinToString(",") }.toSet()
    fun predict(x: DoubleArray): Travel? {
        if (x.size!=14 || x.any { !it.isFinite() }) return null
        val matches=centers.filterValues { it.first>=6 }.map { (label,entry) ->
            label to sqrt(x.indices.sumOf { (x[it]-entry.second[it]).pow(2) }/x.size)
        }.sortedBy { it.second }
        if (matches.size<2 || matches[0].second>.38 || matches[0].second+.12>=matches[1].second) return null
        return matches.first().first
    }
}
