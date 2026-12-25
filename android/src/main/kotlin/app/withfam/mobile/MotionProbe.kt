package app.withfam.mobile

import android.content.Context
import android.hardware.*
import android.os.*
import kotlin.math.*

/** Pilot walking/stairs vs static postures. See research/train_motion.py.
 * UCI HAR (Anguita et al., doi:10.24432/C54S4K). No car or safety inference.
 */
object MotionProbeModel {
    fun likelyWalking(g: DoubleArray): Boolean {
        if (g.size != 32 || g.any { !it.isFinite() || it !in 0.05..4.0 }) return false
        val mean = g.average()
        val deviation = sqrt(g.sumOf { (it-mean)*(it-mean) }/32)
        val difference = (1..31).sumOf { abs(g[it]-g[it-1]) } / 31
        val logOdds = 16.969155 + 3.382970*ln(deviation+.001) + 3.086653*ln(difference+.001)
        return logOdds >= ln(19.0)
    }
}

/** Low-power one-shot trigger. A bounded window can request a second GPS check.
 * Discard all samples after classification, timeout, or stop. */
class MotionProbe(private val context: Context, private val requestFix: (Boolean)->Unit) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val window = DoubleArray(32)
    private var count = 0
    private var previous = 0L
    private var armed = false
    private var sampling = false
    private var closed = false
    private var lastProbe = -60000L
    private val trigger = object: TriggerEventListener() {
        override fun onTrigger(event: TriggerEvent) {
            armed=false
            if (closed || !permitted()) return
            requestFix(false)
            probe()
        }
    }
    private fun permitted() = Build.VERSION.SDK_INT < 29 ||
        context.checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION)==0

    fun arm() {
        if (closed || armed || !permitted()) return
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION) ?: return
        armed = runCatching { sensors.requestTriggerSensor(trigger,sensor) }.getOrDefault(false)
    }

    fun probe() {
        val now = SystemClock.elapsedRealtime()
        if (closed || sampling || !permitted() || now-lastProbe < 60000 ||
            context.getSystemService(PowerManager::class.java).isPowerSaveMode) return
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        lastProbe=now
        sampling=sensors.registerListener(this,sensor,80000,main)
        if (sampling) main.postDelayed({ clear() },4000)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!sampling) return
        if (previous != 0L && event.timestamp-previous < 70000000L) return
        if (previous != 0L && event.timestamp-previous > 140000000L) count=0
        previous=event.timestamp
        val (x,y,z) = event.values
        window[count++]=sqrt((x*x+y*y+z*z).toDouble())/SensorManager.GRAVITY_EARTH
        if (count==window.size) {
            val walking=MotionProbeModel.likelyWalking(window)
            clear()
            if (walking && permitted()) requestFix(true)
        }
    }
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    private fun clear() {
        sensors.unregisterListener(this)
        sampling=false
        previous=0
        count=0
        window.fill(0.0)
    }
    fun close() {
        closed=true
        main.removeCallbacksAndMessages(null)
        clear()
        if (armed) sensors.cancelTriggerSensor(trigger,null)
    }
}
