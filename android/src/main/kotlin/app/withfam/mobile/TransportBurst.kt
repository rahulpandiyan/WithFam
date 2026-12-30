package app.withfam.mobile

import android.content.Context
import android.hardware.*
import android.os.*
import android.util.Log
import kotlinx.coroutines.*
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

internal object TransportFusion {
    // A high softmax score is not evidence when a sensor is frozen or absent.
    fun usable(channels: Array<DoubleArray>): Boolean =
        channels.size==3 && channels.all { c ->
            c.size==500 && c.all { it.isFinite() && it>=0 } && c.max()-c.min()>1e-5
        }

    fun classify(scores: FloatArray): Travel? {
        if (scores.size!=9 || scores.any { !it.isFinite() || it !in 0f..1f } ||
            abs(scores.sum()-1f)>.02f) return null
        val best=scores.indices.maxBy { scores[it] }
        if (scores[best]<.85f) return null
        return when (best) {
            2 -> Travel.WALK
            3 -> Travel.RUN
            4 -> Travel.CYCLE
            5 -> Travel.CAR
            else -> null
        }
    }
    fun combine(speed: Double, forest: Travel?, neural: Travel?): Travel? {
        if (speed<.8) return null
        val compatible=when (neural) {
            Travel.WALK -> speed<3
            Travel.RUN -> speed<8
            Travel.CYCLE -> speed in 2.5..15.0
            Travel.CAR,Travel.BUS,Travel.RAIL -> speed>=5.56
            else -> false
        }
        if (!compatible) return forest
        if (forest==null || forest==Travel.MOVING) return neural
        if (forest==Travel.RIDE && neural in setOf(Travel.CAR,Travel.BUS,Travel.RAIL)) return neural
        return forest
    }
}

// Use a common monotonic clock. Each channel interpolates between its own
// bracketing readings, so a slow magnetometer cannot duplicate gyro samples.
internal class TransportWindow {
    private val times = LongArray(3)
    private val magnitude = DoubleArray(3)
    private val positions = IntArray(3)
    private var start = 0L
    val samples = Array(3) { DoubleArray(500) }
    val complete get() = positions.all { it == 500 }

    fun add(channel: Int, time: Long, value: Double): Boolean {
        val previous = times[channel]
        if (time <= previous || positions[channel] == 500) return true
        if (!value.isFinite() || (previous != 0L && time - previous > 100_000_000L)) return false
        times[channel] = time
        if (start == 0L) {
            if (times.min() > 0L) start = times.max()
        } else {
            while (positions[channel] < 500) {
                val target = start + positions[channel] * 10_000_000L
                if (target > time) break
                val fraction = (target - previous).toDouble() / (time - previous)
                samples[channel][positions[channel]++] =
                    magnitude[channel] + fraction * (value - magnitude[channel])
            }
        }
        magnitude[channel] = value
        return true
    }
}

// A single five-second sample, with a hard timeout even when GPS goes silent.
internal class TransportBurst(private val context: Context,private val scope: CoroutineScope) : SensorEventListener {
    private val manager=context.getSystemService(SensorManager::class.java)
    private val kinds=intArrayOf(Sensor.TYPE_ACCELEROMETER,Sensor.TYPE_MAGNETIC_FIELD,Sensor.TYPE_GYROSCOPE)
    private var buffer=TransportWindow()
    private var timeout: Job?=null
    private var inference: Job?=null
    private var earliest=0L
    private var retryAt=0L
    private var prev: Double?=null
    private var validUntil=0L
    private var prediction: Travel?=null
    private val model by lazy { TransportModel(context) }

    fun observe(speed: Double?, allowed: Boolean): Travel? {
        val now=SystemClock.elapsedRealtime()
        if (!allowed || speed==null || speed !in .8..75.0) {
            stop()
            return null
        }
        if (Travel.modeTransition(prev,speed)) {
            stop()
            retryAt=minOf(retryAt, now+5000L)
        }
        prev=speed
        if (timeout==null && inference?.isActive!=true && now>=retryAt && now>=earliest) {
            earliest=now+20000
            retryAt=now+60000
            val sensors=kinds.map { manager.getDefaultSensor(it) ?: return null }
            if (sensors.all { manager.registerListener(this,it,10000,0) }) {
                timeout=scope.launch { delay(7000); release() }
            } else release()
        }
        return prediction?.takeIf { now<validUntil }
    }

    override fun onAccuracyChanged(sensor: Sensor?,accuracy: Int) {}
    override fun onSensorChanged(event: SensorEvent) {
        if (timeout==null) return
        val k=kinds.indexOf(event.sensor.type)
        if (k<0) return
        val (x,y,z)=event.values
        val m=sqrt((x*x+y*y+z*z).toDouble())
        if (!buffer.add(k,event.timestamp,m)) { release(); return }
        if (!buffer.complete) return
        val window=buffer.samples
        release()
        if (!TransportFusion.usable(window)) {
            Log.d("WithFamTMD","Sensor channel flat, using fallback")
            return
        }
        inference=scope.launch {
            try {
                val result=withContext(Dispatchers.Default) { model.predict(window) }
                prediction=result
                validUntil=SystemClock.elapsedRealtime()+20000
                Log.d("WithFamTMD","Burst complete, accepted="+(result!=null))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Log.w("WithFamTMD","Forest fallback",e) }
            catch (e: LinkageError) { Log.w("WithFamTMD","Runtime unavailable",e) }
        }
    }
    private fun release() {
        manager.unregisterListener(this)
        timeout?.cancel(); timeout=null
        buffer=TransportWindow()
    }
    fun stop() {
        if (timeout!=null) release()
        inference?.cancel(); inference=null
        prediction=null; prev=null
    }
}

private class TransportModel(context: Context) {
    private val bytes=context.assets.open("tmd/model.tflite").use { it.readBytes() }.let {
        ByteBuffer.allocateDirect(it.size).order(ByteOrder.nativeOrder()).apply { put(it); rewind() }
    }
    private val scales=listOf("acc","mag","gyr").map { name ->
        val json=JSONObject(context.assets.open("tmd/"+name+"_mag.scaler.json").bufferedReader().use { it.readText() })
        listOf("lambdas","means","scales").map { key ->
            val a=json.getJSONArray(key)
            DoubleArray(500){a.getDouble(it)}
        }
    }
    @Synchronized fun predict(v: Array<DoubleArray>): Travel? {
        val input=Array(1){Array(500){i -> FloatArray(3){k ->
            val (lambda,mean,scale)=scales[k]
            val x=ln1p(v[k][i])
            val y=if (lambda[i]==0.0) x else expm1(lambda[i]*x)/lambda[i]
            ((y-mean[i])/scale[i]).toFloat()
        }}}
        val output=Array(1){FloatArray(9)}
        bytes.rewind()
        Interpreter(bytes,Interpreter.Options().setNumThreads(1)).use { it.run(input,output) }
        return TransportFusion.classify(output[0])
    }
}
