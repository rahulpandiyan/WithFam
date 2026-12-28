package app.withfam.mobile

import android.app.*
import android.content.*
import android.hardware.*
import android.os.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.util.UUID
import kotlin.math.*

data class RideStatus(
    val active: Boolean=false, val detected: Boolean=false, val automatic: Boolean=false, val practice: Boolean=false,
    val deadline: Long=0, val mode: String?=null, val message: String="",
    val peak: Int=0, val started: Long=0, val ends: Long=0, val samples: Int=0,
    val submitting: Boolean=false, val repliedTo: String?=null, val chosenMode: String?=null
)

class RideGuard(private val service: LiveLocationService, private val scope: CoroutineScope,
                private val api: CheckInApi, private val refresh: ()->Unit) : SensorEventListener {
    companion object {
        const val DISMISS="app.withfam.mobile.CANCEL_RIDE_CHECK"
        var ui by mutableStateOf(RideStatus())
            private set
        private const val NOTICE=127
    }
    private val sensors=service.getSystemService(SensorManager::class.java)
    private val nm=service.getSystemService(NotificationManager::class.java)
    private var evidence=RideEvidence()
    private val prefs by lazy { EncryptedCheckInQueueStore(service).preferences }
    private var learner=PersonalModes()
    private var trainingCount=0
    private var personalized: Travel?=null
    val label: Travel? get() = Travel.choice(ui.chosenMode) ?: if(now()-modeAt<=20000) personalized ?: Travel.choice(ui.mode) else null
    fun forgetTraining() {
        freshSamples=0; lastSpeed=null; changedAt=-1L
        index=0; next=-1; magnitudes.fill(0.0)
        learner=PersonalModes()
        trainingCount=0
        personalized=null
        ui=ui.copy(mode=null)
    }

    private var report=RideSummary(0)
    private var saveReport=false
    private var session=""
    private var owner=""
    private var circle=""
    private var audience=emptySet<String>()
    private var timer: Job?=null
    private var expire: Job?=null
    private var gyroAt=-1L
    private var rotation=0.0
    private val magnitudes=DoubleArray(80)
    private var index=0
    private var next=-1L
    private var modeAt=-1L
    private var freshSamples=0
    private var lastSpeed: Double?=null
    private var changedAt=-1L
    private var cooldown=0L
    private var burstUntil=0L
    val burst get()=ui.active && now()<burstUntil
    private fun now()=SystemClock.elapsedRealtime()

    private fun canPrompt()=nm.areNotificationsEnabled() &&
        (nm.getNotificationChannel(WithFamNotifications.SOS_CHANNEL)?.importance ?: 0)>=NotificationManager.IMPORTANCE_DEFAULT
    private fun authorized()=LiveLocationService.active.isNotEmpty() &&
        owner==CheckInApi.auth.currentUser?.uid && canPrompt() && now()<ui.ends

    fun start(f: Family, automatic: Boolean, saveSummary: Boolean, detected: Boolean=false) {
        if (ui.active || f.id==null || LiveLocationService.active.isEmpty()) return
        owner=CheckInApi.auth.currentUser?.uid ?: return
        circle=f.id
        audience=f.people.map { it.id }.toSet()
        if (!canPrompt() || (automatic && audience.isEmpty())) {
            ui=RideStatus(message="Enable safety notifications and check circle membership first.")
            return
        }
        val acc=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val gyro=sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        if (acc==null || gyro==null || !sensors.registerListener(this,acc,20000) ||
            !sensors.registerListener(this,gyro,20000)) {
            sensors.unregisterListener(this)
            ui=RideStatus(message="Ride checks need both an accelerometer and a gyroscope.")
            return
        }
        session=UUID.randomUUID().toString()
        forgetTraining()
        if (prefs.getBoolean("learn.$owner",false)) learner=PersonalModes(prefs.getStringSet("centers.$owner",emptySet()).orEmpty())
        evidence=RideEvidence()
        cooldown=0; burstUntil=0; gyroAt=-1; index=0; next=-1; modeAt=-1
        ui=RideStatus(active=true,detected=detected,automatic=automatic,started=now(),ends=now()+7200000)
        report=RideSummary(ui.started)
        saveReport=saveSummary
        refresh()
        expire=scope.launch {
            while (isActive && ui.active) {
                delay(5000)
                if (!authorized()) { stop("Ride check ended or permissions changed."); break }
                if (ui.mode!=null && now()-modeAt>20000) ui=ui.copy(mode=null)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    override fun onSensorChanged(event: SensorEvent) {
        if (!ui.active || ui.practice || LiveLocationService.active.isEmpty()) return
        val t=event.timestamp/1000000
        if (t<ui.started || now()-t !in 0..1000) return
        val (x,y,z)=event.values
        val magnitude=sqrt((x*x+y*y+z*z).toDouble())
        if (event.sensor.type==Sensor.TYPE_GYROSCOPE) {
            gyroAt=t; rotation=magnitude
            return
        }
        if (abs(t-gyroAt)<=80) {
            evidence.sample(t,magnitude,rotation)
            if (magnitude>=30 && rotation>=4 && LiveLocationService.drive?.sustained==true &&
                now()>burstUntil) {
                burstUntil=now()+45000
                refresh()
            }
        }
        if (t<next) return
        if (next<0 || t-next>60) {index=0; freshSamples=0; next=t}
        next+=100
        magnitudes[index++]=magnitude
        freshSamples++
        if (index==80) {
            val features=TravelMode.features(magnitudes)
            val selected=Travel.choice(ui.chosenMode)
            val learn=prefs.getBoolean("learn.$owner",false)
            val moving=LiveLocationService.drive?.let { it.speed>=3 && System.currentTimeMillis()-it.at in 0..45000 }==true
            if (features!=null && learn && selected!=null && moving && freshSamples>=80 && trainingCount<24) {
                learner.train(selected,features)
                prefs.edit().putStringSet("centers.$owner",learner.encode()).apply()
                trainingCount++
                freshSamples=0
            }
            personalized=if (learn && features!=null && moving) learner.predict(features) else null
            val prediction=personalized?.badge ?: features?.let { TravelMode.classify(it) }
            modeAt=now()
            ui=ui.copy(mode=prediction)
            // Re-use samples already captured for the active ride. Never train twice on overlap.
            val stride=if (prediction==null || modeAt-changedAt in 0..15000) 20 else 40
            magnitudes.copyInto(magnitudes,0,stride,80)
            index=80-stride
        }
    }

    fun fix(time: Long, speed: Double?, accuracy: Float) {
        if (!ui.active || ui.practice || time<ui.started || now()-time !in 0..5000) return
        if (speed!=null && accuracy<=25) {
            if (Travel.modeTransition(lastSpeed,speed)) {
                changedAt=time
                personalized=null
                ui=ui.copy(mode=null)
                index=0
                freshSamples=0
            }
            lastSpeed=speed
        }
        report.record(time,speed,accuracy)
        val candidate=evidence.fix(time,speed,accuracy)
        if (speed!=null && accuracy<=25) ui=ui.copy(peak=max(ui.peak,(speed*3.6).roundToInt()),samples=ui.samples+1)
        if (candidate && ui.deadline==0L && now()>=cooldown && authorized()) prompt(false)
    }

    fun choose(mode: String?) {
        if (ui.active && !ui.practice) {
            index=0
            freshSamples=0
            ui=ui.copy(chosenMode=mode)
        }
    }

    fun practice() {
        if (ui.active) return
        if (!canPrompt()) { ui=RideStatus(message="Enable safety notifications before practicing."); return }
        session=UUID.randomUUID().toString()
        ui=RideStatus(active=true,practice=true,started=now(),ends=now()+60000)
        prompt(true)
    }

    private fun prompt(demo: Boolean) {
        val duration=if (demo) 15000L else 60000L
        val id=UUID.randomUUID().toString()
        val until=now()+duration
        val open=PendingIntent.getActivity(service,127,Intent(service,MainActivity::class.java)
            .putExtra("wf_tab","safety").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val cancel=PendingIntent.getService(service,128,Intent(service,LiveLocationService::class.java)
            .setAction(DISMISS).putExtra("ride",session).putExtra("deadline",until),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val text=when {
            demo -> "Practice only. No message will be sent."
            ui.automatic -> "Cancel within 60 seconds or your circle will receive a check-in request."
            else -> "Local check only. Open Safety for help."
        }
        val n=Notification.Builder(service,WithFamNotifications.SOS_CHANNEL)
            .setContentTitle(if(demo) "Practice ride check" else "Possible impact. Are you okay?")
            .setSmallIcon(R.drawable.ic_withfam_notification).setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open)
            .setOngoing(true).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setWhen(System.currentTimeMillis()+duration).setUsesChronometer(true).setChronometerCountDown(true)
            .addAction(Notification.Action.Builder(null,"Cancel check",cancel).build()).build()
        try { nm.notify(NOTICE,n) } catch (_: SecurityException) { stop("Notifications unavailable.");return }
        ui=ui.copy(deadline=until,message=text)
        timer=scope.launch {
            delay(duration)
            val visible=nm.activeNotifications.any { it.id==NOTICE }
            val action=rideAction(until-now(),demo || (visible && authorized()),ui.automatic,demo)
            nm.cancel(NOTICE)
            cooldown=now()+120000
            ui=ui.copy(deadline=0)
            when (action) {
                RideAction.ASK_CIRCLE -> post("RIDE_CHECK",id)
                else -> if (demo) stop("Practice finished. Nobody was contacted.")
                    else ui=ui.copy(message="Check ended. No message sent.")
            }
        }
    }

    fun dismiss(key: String=session, deadline: Long=ui.deadline) {
        if (session!=key || deadline!=ui.deadline || deadline==0L) return
        timer?.cancel()
        nm.cancel(NOTICE)
        cooldown=now()+120000
        if (ui.practice) stop("Practice cancelled. Nobody was contacted.")
        else ui=ui.copy(deadline=0,message="Check cancelled. No message sent.")
    }

    fun respond() {
        val id=ui.repliedTo ?: return
        ui=ui.copy(repliedTo=null)
        post("RIDE_REPLY","reply-"+id)
    }

    private fun post(type: String,id: String) {
        val sessionId=session
        val cid=circle
        val peers=audience
        val who=owner
        val started=now()
        ui=ui.copy(submitting=true,automatic=false,message="Checking circle access…")
        refresh()
        scope.launch {
            val result=runCatching {
                val family=withContext(Dispatchers.IO) { api.family() }
                check(session==sessionId && ui.active && authorized() && family.id==cid &&
                    family.people.map { it.id }.toSet()==peers && now()-started<15000 &&
                    family.grants.any { it.id in LiveLocationService.active })
                ui=ui.copy(message="Submitting to your circle…")
                api.rideEvent(cid,type,id,who)
            }
            if (sessionId!=session) return@launch
            ui=ui.copy(submitting=false,message=when {
                result.isFailure -> "Delivery unconfirmed. Contact someone directly."
                type=="RIDE_REPLY" -> "Response recorded. Delivery to each phone is unconfirmed."
                else -> "Circle check recorded. Delivery unconfirmed. Further checks are local."
            },repliedTo=if (result.isSuccess && type=="RIDE_CHECK") id else null)
        }
    }

    fun stop(reason: String="Ride check stopped.") {
        if (saveReport && ui.active && !ui.practice && owner==CheckInApi.auth.currentUser?.uid) {
            val summary=ui.chosenMode?.let { "$it · " }.orEmpty()+report.finish(now())
            EncryptedCheckInQueueStore(service).preferences.edit().putString("ride.summary.$owner",summary).apply()
        }
        saveReport=false
        forgetTraining()
        session=""
        timer?.cancel(); expire?.cancel()
        sensors.unregisterListener(this)
        nm.cancel(NOTICE)
        magnitudes.fill(0.0)
        ui=RideStatus(message=reason)
        refresh()
    }
}
