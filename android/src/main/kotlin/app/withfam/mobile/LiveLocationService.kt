package app.withfam.mobile

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.location.*
import android.os.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import java.io.IOException
import java.util.UUID

class LiveLocationService : Service(), LocationListener {
    companion object {
        internal var running: LiveLocationService? = null
            private set
        private const val CHANNEL = "live_location_v2"
        private const val STOP = "app.withfam.STOP"
        var active by mutableStateOf(setOf<UUID>())
            private set
        var drive by mutableStateOf<DriveReading?>(null)
            private set
        var lastFix by mutableStateOf<Pin?>(null)
            private set
        var status by mutableStateOf("Location updates stopped")
            private set

        fun start(context: Context, id: UUID, until: Long, name: String, from: Long) {
            context.startForegroundService(Intent(context, LiveLocationService::class.java)
                .putExtra("id", id.toString()).putExtra("until", until).putExtra("name", name).putExtra("from", from))
        }

        fun remove(context: Context, id: UUID?) {
            val storage = EncryptedCheckInQueueStore(context).preferences
            val keep = storage.getStringSet("ongoing", emptySet()).orEmpty().filter { id != null && it != id.toString() }
            storage.edit().putStringSet("ongoing", keep.toSet()).apply()
            active = if (id == null) emptySet() else active - id
            if (active.isEmpty()) context.stopService(Intent(context, LiveLocationService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs by lazy { EncryptedCheckInQueueStore(this).preferences }
    private val api by lazy { CheckInApi() }
    private val manager by lazy { getSystemService(LocationManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val recipients = mutableMapOf<UUID, Pair<Long,String>>()
    private val validFrom = mutableMapOf<UUID, Long>()
    private val monitor = DriveMonitor()
    private var previous: Location? = null
    private var sent: Location? = null
    private var still = 0
    private var interval = 0L
    private var uploading = false
    private var watchdog: Job? = null
    private var circleId: String? = null
    private var placeWatch: Job? = null
    private val arrivalEngines = mutableMapOf<String, ArrivalEngine>()

    private fun checkAccess(): Boolean {
        val now = System.currentTimeMillis()
        active = active.filterTo(mutableSetOf()) { (recipients[it]?.first ?: 0) > now }
        if (active.isNotEmpty() && allowed()) return true
        stopSelf()
        return false
    }

    // Balanced providers may go silent indoors. Bound each expensive retry and
    // back off after failure instead of keeping high accuracy on indefinitely.
    private fun scheduleCheck(period: Long) {
        watchdog?.cancel()
        watchdog = scope.launch {
            var wait = period
            while (isActive) {
                delay(if (wait <= 15000L) 25000L else wait + 10000L)
                if (!checkAccess()) return@launch
                wait = if (wait <= 15000L) 180000L else 15000L
                update(if (wait == 15000L) "Refreshing location" else "No reliable fix · retrying later")
                configure(wait)
            }
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        // Delete legacy noisier channel if present and use a quiet, collapsed MIN importance channel.
        notifications.deleteNotificationChannel("live_location")
        val channel = NotificationChannel(CHANNEL, "WithFam background service", NotificationManager.IMPORTANCE_MIN).apply {
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
            description = "Quiet status shown by Android while sharing location with family."
        }
        notifications.createNotificationChannel(channel)
    }

    private var lastNotificationBody: String? = null

    val ride by lazy {
        RideGuard(this,scope,api) {
            if (active.isNotEmpty() && allowed()) {
                if (rideBurst() && !lowPower() && interval>10000L) {
                    configure(10000L)
                    scheduleCheck(interval)
                }
                update(status)
            }
        }
    }
    private fun rideBurst(): Boolean = ride.burst

    private fun notificationBody(): String {
        val audience = active.mapNotNull { recipients[it]?.second }.filter { it.isNotBlank() }.distinct().joinToString()
        return when {
            active.isEmpty() -> status
            boost != null -> "SOS · Live location with $audience"
            RideGuard.ui.active && !RideGuard.ui.practice -> "Ride check · Sharing with $audience"
            audience.isNotEmpty() -> "Sharing with $audience"
            else -> "Location sharing active"
        }
    }

    private fun notification(body: String = notificationBody()): Notification {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val stop = PendingIntent.getService(this, 1, Intent(this, javaClass).setAction(STOP), flags)
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), flags)
        lastNotificationBody = body
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_withfam_notification)
            .setContentTitle("WithFam")
            .setContentText(body).setContentIntent(open).setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop sharing", stop).build()).build()
    }

    private fun update(text: String) {
        status = text
        if (active.isEmpty()) return
        // GPS uploads change internal status much more often than the visible audience.
        val body = notificationBody()
        if (body != lastNotificationBody) notifications.notify(41, notification(body))
    }

    private fun allowed() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED && notifications.areNotificationsEnabled() &&
        notifications.getNotificationChannel(CHANNEL).importance != NotificationManager.IMPORTANCE_NONE

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == RideGuard.DISMISS) {
            ride.dismiss(intent.getStringExtra("ride").orEmpty(),intent.getLongExtra("deadline",0))
            if (active.isEmpty()) stopSelf(startId)
            return if (active.isEmpty()) START_NOT_STICKY else START_STICKY
        }
        if (intent?.action == STOP) {
            active = emptySet()
            ride.stop("")
            watchdog?.cancel()
            cancelRequests()
            probe.close()
            hints.close()
            prefs.edit().remove("ongoing").putString("stop", "all").apply()
            status = "Stopped locally · confirming with server"
            notifications.notify(41, notification())
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { api.pause() }
                    prefs.edit().remove("stop").apply()
                    status = "Sharing stopped"
                } catch (_: IOException) {
                    status = "Stopped locally · open WithFam to retry removal"
                } finally { stopSelf(startId) }
            }
            return START_NOT_STICKY
        }
        if (intent?.hasExtra("id") != true) {
            restore()
            return START_NOT_STICKY
        }
        val id = UUID.fromString(intent.getStringExtra("id"))
        val until = intent.getLongExtra("until", 0)
        validFrom[id] = maxOf(intent.getLongExtra("from", 0), System.currentTimeMillis())
        recipients[id] = until to intent.getStringExtra("name").orEmpty()
        active = active + id
        status = "Waiting for a fresh location"
        try {
            startForeground(41, notification())
            if (!allowed() || prefs.contains("stop")) {
                stopSelf()
                return START_NOT_STICKY
            }
            sent = null
            if (previous == null) acquireUntil=SystemClock.elapsedRealtime()+35000L
            running=this
            refreshHints()
            watchPlaces()
            configure(15000)
            scheduleCheck(15000)
            if (until == Long.MAX_VALUE) {
                prefs.edit().putStringSet("ongoing", prefs.getStringSet("ongoing", emptySet()).orEmpty() + id.toString()).apply()
            } else scope.launch {
                delay(until - System.currentTimeMillis())
                active = active - id
                if (active.isEmpty()) stopSelf() else update(status)
            }
        } catch (_: SecurityException) {
            status = "Location permission unavailable"
            stopSelf()
        }
        return if (active.any { recipients[it]?.first == Long.MAX_VALUE }) START_STICKY else START_NOT_STICKY
    }

    // Only restore grants explicitly started on this installation, after a fresh server check.
    private fun restore() {
        val saved = prefs.getStringSet("ongoing", emptySet()).orEmpty()
        if (saved.isEmpty() || prefs.contains("stop") || !allowed() || !backgroundAllowed(this)) {
            stopSelf()
            return
        }
        status = "Checking your sharing settings"
        try { startForeground(41, notification()) } catch (_: SecurityException) { stopSelf(); return }
        scope.launch {
            try {
                val family = withContext(Dispatchers.IO) { api.family() }
                val current = prefs.getStringSet("ongoing", emptySet()).orEmpty()
                for (grant in family.grants) {
                    if (grant.until != null || grant.id.toString() !in saved || grant.id.toString() !in current || prefs.contains("stop")) continue
                    val viewer = family.people.firstOrNull { it.id == grant.viewer } ?: continue
                    start(this@LiveLocationService, grant.id, Long.MAX_VALUE, viewer.name, grant.from.toEpochMilli()+1)
                }
                if (family.grants.none { it.until == null && it.id.toString() in current }) stopSelf()
            } catch (_: IOException) { stopSelf() }
              catch (_: IllegalStateException) { stopSelf() }
              catch (_: SecurityException) { stopSelf() }
        }
    }

    private val hints by lazy { TrackingHints(this) }
    private val fused by lazy { com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(this) }
    private var callback: com.google.android.gms.location.LocationCallback? = null
    private var fallback = false
    private var motion = MotionState.UNKNOWN
    private var hintUntil = 0L
    private var boost: Job? = null
    private var acquireUntil = 0L
    private val probe by lazy {
        MotionProbe(this) { walking ->
            if (walking) motionHint(MotionState.WALKING) else promptSample()
        }
    }
    private var lastHint = -60000L

    private fun lowPower() = getSystemService(PowerManager::class.java).isPowerSaveMode ||
        getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 0..20

    fun refreshHints() {
        if (active.isNotEmpty()) probe.arm()
        if (active.isNotEmpty()) hints.refresh(arrivalEngines.values.map { it.place })
    }

    private var activityHint: Travel?=null
    private val trips=TripDetector()
    private var autoStart: Job?=null
    private var pauseUntilStop=false

    fun automaticChanged(enabled: Boolean) {
        autoStart?.cancel()
        if (!enabled && RideGuard.ui.detected) ride.stop("Automatic checks turned off.")
        if (enabled && trips.travelling) startDetectedTrip()
    }

    fun endRide() {
        pauseUntilStop=trips.travelling
        autoStart?.cancel()
        ride.stop()
    }

    private fun startDetectedTrip() {
        val uid=CheckInApi.auth.currentUser?.uid ?: return
        if (pauseUntilStop || RideGuard.ui.active || autoStart?.isActive==true ||
            !prefs.getBoolean("autoRide.$uid",false)) return
        autoStart=scope.launch {
            val family=try { withContext(Dispatchers.IO) { api.family() } } catch (_: IOException) { return@launch }
            if (uid!=CheckInApi.auth.currentUser?.uid || !trips.travelling || !checkAccess() ||
                !prefs.getBoolean("autoRide.$uid",false) || pauseUntilStop || RideGuard.ui.active) return@launch
            val approved=prefs.getStringSet("autoCircle.$uid",emptySet()).orEmpty()
            val notify=approved.isNotEmpty() && approved==family.people.map { it.id }.toSet() &&
                prefs.getString("autoGroup.$uid",null)==family.id
            ride.start(family,notify,false,detected=true)
        }
    }

    fun motionHint(state: MotionState, hint: Travel?=null) {
        if (active.isEmpty() || !allowed()) return
        activityHint = hint
        motion = state
        hintUntil = SystemClock.elapsedRealtime()+120000
        if (state != MotionState.STILL) {
            still=0
            promptSample()
        }
    }

    fun boundaryHint(ids: List<String>) {
        if (ids.any { it in arrivalEngines }) promptSample()
    }

    private fun promptSample() {
        val now = SystemClock.elapsedRealtime()
        if (active.isEmpty() || !allowed() || interval <= 15000 || now-lastHint < 10000) return
        lastHint=now
        acquireUntil=now+25000L
        configure(if (lowPower()) 30000 else 15000)
        scheduleCheck(interval)
    }

    fun sosMode(enabled: Boolean) {
        if (active.isEmpty() || !allowed()) return
        boost?.cancel()
        boost = null
        if (enabled) {
            boost = scope.launch {
                delay(120000)
                sosMode(false)
            }
        }
        configure(if (enabled) 10000 else LocationPolicy.interval(still,lowPower()))
        scheduleCheck(interval)
        update(status)
    }

    private fun cancelRequests() {
        callback?.let { fused.removeLocationUpdates(it) }
        callback=null
        manager.removeUpdates(this)
    }

    private fun configure(period: Long) {
        if (period == interval) return
        interval = period
        cancelRequests()
        if (fallback) return platformRequest(period)
        val listener = object : com.google.android.gms.location.LocationCallback() {
            override fun onLocationResult(result: com.google.android.gms.location.LocationResult) {
                if (callback === this) result.lastLocation?.let { onLocationChanged(it) }
            }
        }
        callback=listener
        val priority = if (period <= 15000) com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY
            else com.google.android.gms.location.Priority.PRIORITY_BALANCED_POWER_ACCURACY
        val request = com.google.android.gms.location.LocationRequest.Builder(priority,period)
            .setMinUpdateIntervalMillis(period*9/10).setMaxUpdateAgeMillis(0).build()
        try {
            fused.requestLocationUpdates(request,listener,Looper.getMainLooper()).addOnFailureListener {
                if (callback === listener && checkAccess()) {
                    callback=null
                    fallback=true
                    platformRequest(period)
                }
            }
        } catch (_: SecurityException) { stopSelf() }
    }

    private fun platformRequest(period: Long) {
        if (Build.VERSION.SDK_INT >= 31 && manager.hasProvider(LocationManager.FUSED_PROVIDER)) {
            val quality = if (period <= 15000) LocationRequest.QUALITY_HIGH_ACCURACY
                else LocationRequest.QUALITY_BALANCED_POWER_ACCURACY
            val request = LocationRequest.Builder(period).setQuality(quality)
                .setMinUpdateIntervalMillis(if (period == 10000L) 9000L else period / 2).build()
            manager.requestLocationUpdates(LocationManager.FUSED_PROVIDER, request, mainExecutor, this)
        } else manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, period, 0f, this)
    }

    override fun onLocationChanged(point: Location) {
        if (!checkAccess()) return
        if (active.none { point.time >= validFrom.getValue(it) }) {
            update("Waiting for a fix after sharing began")
            return
        }
        val old = previous
        val distance = old?.distanceTo(point) ?: 0f
        val elapsed = point.elapsedRealtimeNanos / 1000000
        if (point.latitude !in -90.0..90.0 || point.longitude !in -180.0..180.0 ||
            System.currentTimeMillis() - point.time !in -5000L..90000L ||
            !LocationPolicy.valid(SystemClock.elapsedRealtime() - elapsed, point.accuracy,
                old?.let { elapsed - it.elapsedRealtimeNanos / 1000000 }, distance, old?.accuracy ?: 0f)) {
            update("Waiting for a more reliable fix")
            return
        }
        previous = point
        ride.fix(elapsed,point.measuredSpeed(),point.accuracy)
        drive = monitor.observe(point.measuredSpeed(),point.time,point.accuracy)
        val speed = point.measuredSpeed()?.toFloat()
        val hint=activityHint?.takeIf { elapsed<hintUntil }
        val currentRide=RideGuard.ui
        if (SystemClock.elapsedRealtime()-elapsed<=5000) {
            val travelling=trips.observe(elapsed,point.measuredSpeed(),point.accuracy,hint)
            if (travelling) startDetectedTrip()
            else {
                pauseUntilStop=false
                if (currentRide.detected && currentRide.deadline==0L && currentRide.repliedTo==null &&
                    currentRide.message.isEmpty()) ride.stop("Trip ended after three minutes at rest.")
            }
        }
        val selected=Travel.choice(RideGuard.ui.chosenMode)
        val guess=ride.label
        val inferred=hint?.takeUnless { it==Travel.STILL } ?: guess
        val fine=selected ?: guess?.takeIf { it in setOf(Travel.CAR,Travel.MOTO,Travel.BUS,Travel.RAIL,Travel.AUTO) }
        val activity=Travel.estimate(point.measuredSpeed(),inferred,fine)
        lastFix=point.localPin().copy(travel=activity)
        val shareMode=prefs.getBoolean("shareMode.${CheckInApi.auth.currentUser?.uid}",false)
        val observed = MotionClassifier.classify(MotionSample(distance,
            elapsed - (old?.elapsedRealtimeNanos?.div(1000000) ?: elapsed),speed,
            point.accuracy + (old?.accuracy ?: 0f)))
        val state = when {
            speed != null && speed > 2.6f -> MotionState.MOVING_FAST
            speed != null && speed >= .8f -> MotionState.WALKING
            observed == MotionState.MOVING_FAST -> observed
            elapsed < hintUntil && motion != MotionState.STILL -> motion
            else -> observed
        }
        still = if (state == MotionState.STILL) still+1 else 0
        val low = lowPower()
        if (still >= 1) probe.arm()
        if (!low && still == 1) probe.probe()
        val last = sent
        evaluateArrivals(point, elapsed)
        val engines = arrivalEngines.values
        val approaching = state != MotionState.STILL && engines.any {
            it.presence != PlacePresence.INSIDE && ArrivalEngine.haversineMeters(
                point.latitude,point.longitude,it.place.lat,it.place.lon) <= it.place.entryRadiusMeters+150
        }
        val targetInterval = if ((ride.burst && !low) || LocationPolicy.acquiring(elapsed,acquireUntil,low)) 10000L else
            LocationPolicy.sampling(state,still,low,engines.any { it.hasPendingTransition },
                engines.any { it.confirmingStop },approaching,boost != null)
        val policyInterval = if (boost != null) 10000L else LocationPolicy.interval(still,low,
            state == MotionState.MOVING_FAST)
        configure(targetInterval)
        scheduleCheck(interval)
        if (uploading || last != null && !LocationPolicy.shouldSend(elapsed - last.elapsedRealtimeNanos / 1000000,
                last.distanceTo(point), point.accuracy, last.accuracy, policyInterval)) return
        uploading = true
        scope.launch {
            try {
                for (id in active.toList()) {
                    if (id !in active || point.time < validFrom.getValue(id) || System.currentTimeMillis() >= recipients.getValue(id).first) continue
                    try {
                        withContext(Dispatchers.IO) { api.upload(id, point, getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),if(shareMode) activity else null) }
                    } catch (e: ApiFailure) {
                        if (e.code == 403 || e.code == 401) active = active - id else throw e
                    }
                }
                if (active.isEmpty()) stopSelf() else {
                    sent = point
                    update("Sharing active")
                }
            } catch (_: IOException) { update("Update unconfirmed · retrying") }
            finally { uploading = false }
        }
    }

    private fun watchPlaces() {
        if (placeWatch?.isActive == true) return
        placeWatch = scope.launch {
            while (isActive) {
                try {
                    val cid = withContext(Dispatchers.IO) { api.currentCircleId() }
                    if (cid != null) {
                        if (circleId != cid) arrivalEngines.clear()
                        circleId = cid
                        api.places(cid).collect { places ->
                            val rules = places.orEmpty().associate { it.id to it.toSavedPlace() }
                            arrivalEngines.keys.retainAll(rules.keys)
                            var changed = false
                            for ((id, rule) in rules) {
                                if (arrivalEngines[id]?.place != rule) {
                                    arrivalEngines[id] = ArrivalEngine(rule)
                                    changed = true
                                }
                            }
                            refreshHints()
                            // Never count a sample taken before the new rule arrived.
                            if (changed && interval > 15000 && checkAccess()) {
                                configure(15000)
                                scheduleCheck(15000)
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    android.util.Log.w("WithFamArrival","Place subscription interrupted")
                }
                arrivalEngines.clear()
                refreshHints()
                delay(15000)
            }
        }
    }

    private fun evaluateArrivals(point: Location, elapsedMillis: Long) {
        val cid = circleId ?: return
        if (arrivalEngines.isEmpty()) return
        val fix = GeoFix(point.latitude, point.longitude, point.accuracy, elapsedMillis, point.time,
            point.measuredSpeed(), SystemClock.elapsedRealtime() - elapsedMillis)
        val emitted = arrivalEngines.values.mapNotNull { it.evaluate(fix) }
        if (emitted.isNotEmpty()) {
            scope.launch {
                emitted.forEach { event ->
                    val start = SystemClock.elapsedRealtime()
                    runCatching { withContext(Dispatchers.IO) { api.publishEvent(cid, event) } }
                        .onSuccess { android.util.Log.i("WithFamArrival", "Published ${event.type} in ${SystemClock.elapsedRealtime()-start} ms") }
                        .onFailure { err -> android.util.Log.w("WithFamArrival", "Failed to publish ${event.type}: ${err.message}") }
                }
            }
        }
    }

    override fun onProviderDisabled(provider: String) = update("Location is turned off")
    override fun onProviderEnabled(provider: String) = update("Waiting for location")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onDestroy() {
        active = emptySet()
        drive = null
        lastFix = null
        ride.stop("")
        running=null
        probe.close()
        scope.cancel()
        hints.close()
        cancelRequests()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}

fun backgroundAllowed(context: Context) = Build.VERSION.SDK_INT < 29 ||
    context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

class RestoreSharing : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED || !backgroundAllowed(context)) return
        val prefs = EncryptedCheckInQueueStore(context).preferences
        if (prefs.contains("stop") || prefs.getStringSet("ongoing", emptySet()).isNullOrEmpty()) return
        try { context.startForegroundService(Intent(context, LiveLocationService::class.java)) }
        catch (_: IllegalStateException) { /* System restricted startup. Resume from Family. */ }
        catch (_: SecurityException) { /* The location permission changed. */ }
    }
}
