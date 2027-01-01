package app.withfam.mobile

/** Pilot thresholds. Distances in metres, elapsed times in milliseconds. */
object LocationPolicy {
    fun animationMillis(gap: Long, metres: Float, age: Long): Int {
        if (gap !in 500..45000 || age !in -5000..30000 || metres < 2 || metres > gap * .075) return 0
        // Follow regular updates nearly to the next sample, without extrapolating.
        return (gap - 150).coerceAtMost(15000).toInt()
    }

    fun valid(age: Long, accuracy: Float, delta: Long?, distance: Float, previousAccuracy: Float): Boolean {
        if (age !in 0..90000 || accuracy !in 0.1f..75f) return false
        return delta == null || (delta > 0 && distance <= 75f * delta / 1000 + accuracy + previousAccuracy)
    }

    fun interval(stillCount: Int, lowPower: Boolean, moving: Boolean = false): Long = when {
        stillCount >= 3 -> if (lowPower) 600000 else 300000
        lowPower -> 180000
        moving -> 5000
        else -> 60000
    }

    // Keep a short acquisition window after start or a motion trigger. A single
    // still reading must not immediately put a silent balanced provider to sleep.
    fun acquiring(now: Long, until: Long, low: Boolean) = !low && now < until

    fun watchdog(period: Long, viewing: Boolean, low: Boolean): Long = when {
        period<=15000 -> 25000L
        viewing && !low -> 10000L
        else -> period+10000L
    }

    fun sampling(motion: MotionState, still: Int, low: Boolean, pending: Boolean,
                 confirming: Boolean, approaching: Boolean, sos: Boolean): Long = when {
        sos -> 10000L
        low && pending -> 30000L
        low -> interval(still,true)
        confirming -> 10000L
        motion == MotionState.MOVING_FAST -> 5000L
        approaching && still < 3 -> 15000L
        pending -> 30000L
        motion == MotionState.WALKING -> 15000L
        else -> interval(still,false)
    }

    fun shouldSend(age: Long, distance: Float, accuracy: Float, previousAccuracy: Float, interval: Long) =
        age >= (if (interval == 10000L) 9000L else interval) || distance > maxOf(20f, accuracy + previousAccuracy) ||
            accuracy < previousAccuracy * 0.5f
}
