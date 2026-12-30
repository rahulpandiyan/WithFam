package app.withfam.mobile

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import java.time.Instant

/**
 * Coarse owner-side battery classification (PRD FR-23, FR-12).
 * Never inferred from silence; never shared without explicit opt-in.
 */
enum class BatteryBand {
    CHARGING,
    NORMAL,
    LOW,
    CRITICAL,
    POWER_SAVER,
    UNKNOWN,
}

data class BatterySnapshot(
    val percent: Int?,
    val charging: Boolean,
    val powerSaveMode: Boolean,
    val band: BatteryBand,
    val observedAt: Instant,
) {
    val isConstrained: Boolean
        get() = band == BatteryBand.LOW || band == BatteryBand.CRITICAL || band == BatteryBand.POWER_SAVER
}

object BatteryHealth {
    const val LOW_THRESHOLD_PERCENT = 20
    const val CRITICAL_THRESHOLD_PERCENT = 10

    fun classify(percent: Int?, charging: Boolean, powerSaveMode: Boolean): BatteryBand = when {
        charging -> BatteryBand.CHARGING
        powerSaveMode -> BatteryBand.POWER_SAVER
        percent == null || percent !in 0..100 -> BatteryBand.UNKNOWN
        percent <= CRITICAL_THRESHOLD_PERCENT -> BatteryBand.CRITICAL
        percent <= LOW_THRESHOLD_PERCENT -> BatteryBand.LOW
        else -> BatteryBand.NORMAL
    }

    fun snapshot(
        percent: Int?,
        charging: Boolean,
        powerSaveMode: Boolean,
        observedAt: Instant = Instant.now(),
    ) = BatterySnapshot(
        percent = percent?.takeIf { it in 0..100 },
        charging = charging,
        powerSaveMode = powerSaveMode,
        band = classify(percent, charging, powerSaveMode),
        observedAt = observedAt,
    )

    /** Reads live owner device battery state accurately using both BatteryManager and sticky intent. */
    fun fromAndroid(context: Context, observedAt: Instant = Instant.now()): BatterySnapshot {
        val batteryManager = context.getSystemService(BatteryManager::class.java)
        val batteryStatus = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val intentPercent = if (level >= 0 && scale > 0) (level * 100) / scale else null
        val propPercent = batteryManager
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }
        // Prefer BatteryManager property when valid (avoids stale sticky cache on some OEMs).
        val percent = propPercent ?: intentPercent

        val status = batteryStatus?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = batteryStatus?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            (status == BatteryManager.BATTERY_STATUS_FULL && plugged != 0)
        val powerSave = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true
        return snapshot(percent, charging, powerSave, observedAt)
    }

    /** Coarse bucket for opt-in sharing (never exposes exact battery settings or percent if not wanted). */
    fun coarseLabel(band: BatteryBand): String = when (band) {
        BatteryBand.CHARGING -> "Charging"
        BatteryBand.NORMAL -> "OK"
        BatteryBand.LOW -> "Low battery"
        BatteryBand.CRITICAL -> "Very low battery"
        BatteryBand.POWER_SAVER -> "Battery saver on"
        BatteryBand.UNKNOWN -> "Unavailable"
    }
}

internal data class SharedPower(val percent:Int,val charging:Boolean) {
    val level get()=BatteryHealth.classify(percent,charging,false)
    val reserve get() = !charging && percent in 0..14
    fun pauseRoutine(sos: Boolean, safetyCheck: Boolean) = reserve && !sos && !safetyCheck

    fun alertAfter(previous: SharedPower?): String? {
        if (reserve && previous?.reserve != true && level==BatteryBand.LOW) return "BATTERY_LOW"
        if (previous?.reserve==true && !reserve) return null
        if (previous?.level==level) return null
        return when(level) {
            BatteryBand.LOW -> if (previous?.level==BatteryBand.CRITICAL) null else "BATTERY_LOW"
            BatteryBand.CRITICAL -> "BATTERY_CRITICAL"
            else -> null
        }
    }
}

internal fun Pin.powerText(): String? = battery?.let {
    when {
        charging==true -> "Charging · $it%"
        it<=10 -> "Very low · $it%"
        it<=20 -> "Low battery · $it%"
        else -> "$it%"
    }
}
