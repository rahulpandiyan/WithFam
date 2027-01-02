package app.withfam.mobile

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.location.*
import android.os.*
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.firstOrNull
import java.io.IOException
import java.util.UUID

class LiveLocationService : Service(), LocationListener {
    companion object {
        internal var running: LiveLocationService? = null
            private set
        private var viewingUntil=0L
        fun viewing(visible: Boolean) {
            viewingUntil=if (visible) SystemClock.elapsedRealtime()+120000L else 0L
            if (visible) running?.promptSample()
        }
        private const val CHANNEL = "live_location_v2"
        private const val STOP = "app.withfam.STOP"
        var active by mutableStateOf(setOf<UUID>())
            private set
        var drive by mutableStateOf<DriveReading?>(null)
            private set
        var currentTrip by mutableStateOf<AutoTrip?>(null)
            private set
        internal fun refreshTripHistory(updated: List<AutoTrip>) { recentTrips = updated }
        var recentTrips by mutableStateOf<List<AutoTrip>>(emptyList())
            private set
        var recentHabits by mutableStateOf<List<HabitEvent>>(emptyList())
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
            if (keep.isEmpty()) cancelKeepAlive(context)
            active = if (id == null) emptySet() else active - id
            if (active.isEmpty()) context.stopService(Intent(context, LiveLocationService::class.java))
        }

        private const val KEEP_ALIVE_WORK = "wf_sharing_keep_alive"
        private const val KEEP_ALIVE_RETRY = "wf_sharing_restore_retry"

        internal fun scheduleKeepAlive(context: Context) {
            val work = androidx.work.PeriodicWorkRequestBuilder<SharingKeepAliveWorker>(
                15, java.util.concurrent.TimeUnit.MINUTES
            ).build()
            androidx.work.WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                KEEP_ALIVE_WORK,
                androidx.work.ExistingPeriodicWorkPolicy.KEEP,
                work,
            )
        }

        internal fun scheduleImmediateRestore(context: Context) {
            val work = androidx.work.OneTimeWorkRequestBuilder<SharingKeepAliveWorker>()
                .setInitialDelay(15, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            androidx.work.WorkManager.getInstance(context).enqueueUniqueWork(
                KEEP_ALIVE_RETRY,
                androidx.work.ExistingWorkPolicy.REPLACE,
                work,
            )
        }

        internal fun cancelKeepAlive(context: Context) {
            val wm = androidx.work.WorkManager.getInstance(context)
            wm.cancelUniqueWork(KEEP_ALIVE_WORK)
            wm.cancelUniqueWork(KEEP_ALIVE_RETRY)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val transport by lazy { TransportBurst(this,scope) }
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
    private val connectivity by lazy { getSystemService(android.net.ConnectivityManager::class.java) }
    private val network = object : android.net.ConnectivityManager.NetworkCallback() {
        private var lost = false
        override fun onLost(network: android.net.Network) { lost = true }
        override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
            if (lost && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                lost = false
                scope.launch {
                    if (active.isNotEmpty() && !paused && allowed()) {
                        sent = null
                        promptSample()
                        refreshPower()
                    }
                }
            }
        }
    }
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
        if (paused) return
        watchdog?.cancel()
        watchdog = scope.launch {
            var wait = period
            while (isActive) {
                delay(LocationPolicy.watchdog(wait, SystemClock.elapsedRealtime()<viewingUntil,lowPower()))
                if (paused || !checkAccess()) return@launch
                checkIdleTrip(SystemClock.elapsedRealtime())
                wait = if (lowPower() && boost == null) {
                    maxOf(30000L, LocationPolicy.interval(still,true))
                } else if (wait <= 15000L) {
                    if (!lowPower() && SystemClock.elapsedRealtime()<viewingUntil) 20000L else 180000L
                } else 15000L
                if (paused) return@launch
                update(if (wait == 15000L) "Refreshing location" else "No reliable fix · retrying later")
                configure(wait)
            }
        }
    }

    override fun onBind(intent: Intent?) = null

    private val powerUpdates=kotlinx.coroutines.channels.Channel<SharedPower>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private var lastPower: SharedPower?=null
    private var paused = false
    private var observedPower: SharedPower? = null

    private fun applyReserve() {
        val power = observedPower ?: return
        if (active.isEmpty() || prefs.contains("stop") || !allowed()) return
        val safety = RideGuard.ui.let { it.active && !it.practice }
        val pause = power.pauseRoutine(boost != null, safety)
        if (pause == paused) return
        paused = pause
        if (pause) {
            watchdog?.cancel()
            autoStart?.cancel()
            cancelRequests()
            interval = 0
            transport.stop()
            probe.close()
            hints.close()
            previous = null
            sent = null
            activityHint = null
            motion = MotionState.UNKNOWN
            still = 0
            trips.reset()
            hintUntil = 0L
            pauseUntilStop = false
            tripTracker.finishNow(System.currentTimeMillis())?.let {
                recentTrips = AutoTripStore.prepend(this, it.trip)
            }
            currentTrip = null
            drive = null
            update("Background location paused. Plug in to resume.")
        } else if (checkAccess()) {
            probe = newProbe()
            hints = TrackingHints(this)
            refreshHints()
            configure(if (boost != null) 10000 else 15000)
            scheduleCheck(interval)
            update("Waiting for a fresh location")
        }
    }

    fun refreshPower(force: Boolean=true) {
        if (active.isEmpty()) return
        val current=BatteryHealth.fromAndroid(this)
        val pct=current.percent ?: return
        lastFix = lastFix?.copy(battery = pct, charging = current.charging)
        val value=SharedPower(pct,current.charging)
        observedPower = value
        applyReserve()
        val key = "reserveNotice." + CheckInApi.auth.currentUser?.uid
        if (value.reserve && !prefs.getBoolean(key,false)) {
            WithFamNotifications.showEventNotification(this, UUID.randomUUID().toString(),
                "BATTERY_LOW", "Charge your phone ($pct% left)",
                if (paused) "Background location paused. Plug in to resume sharing."
                else "Location updates will pause after your safety check. Plug in to keep sharing.")
            prefs.edit().putBoolean(key,true).apply()
        } else if (!value.reserve && prefs.contains(key)) prefs.edit().remove(key).apply()
        if (force || value!=lastPower) {
            lastPower=value
            powerUpdates.trySend(value)
        }
    }
    private val powerReceiver=object: BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { refreshPower(false) }
    }

    override fun onCreate() {
        super.onCreate()
        hints = TrackingHints(this)
        probe = newProbe()
        recentTrips = AutoTripStore.load(this)
        recentHabits = DrivingHabitStore.load(this)
        runCatching { connectivity.registerDefaultNetworkCallback(network) }
        registerReceiver(powerReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        scope.launch {
            for (power in powerUpdates) {
                delay(1200)
                if (power!=lastPower || !allowed()) continue
                var pending=active.toList()
                for (wait in listOf(0L,5000L,20000L,60000L)) {
                    if (pending.isEmpty() || power!=lastPower) break
                    delay(wait)
                    val failures=mutableListOf<UUID>()
                    for (id in pending) {
                        if (id !in active || power!=lastPower || !allowed()) continue
                        try { withContext(Dispatchers.IO) { api.sendPower(id,power) } }
                        catch (_: IOException) { failures.add(id) }
                    }
                    // sendPower writes one alert per authorized viewer in the same transaction.
                    pending=failures
                }
                if (pending.isNotEmpty() && power==lastPower) lastPower=null
            }
        }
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
            applyReserve()
            if (!paused && active.isNotEmpty() && allowed()) {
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
        val trip = currentTrip
        return when {
            active.isEmpty() -> status
            paused -> "Background location paused. Plug in to resume."
            boost != null -> "SOS · Live location with $audience"
            RideGuard.ui.active && !RideGuard.ui.practice -> "Ride check · Sharing with $audience"
            trip != null && audience.isNotEmpty() -> "On a trip (${trip.mode}) · Sharing with $audience"
            trip != null -> "On a trip (${trip.mode})"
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
            .setColor(android.graphics.Color.parseColor("#FF596A"))
            .setContentTitle("WithFam")
            .setContentText(body).setContentIntent(open).setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop sharing", stop).build()).build()
    }

    private fun update(text: String) {
        status = if (paused) "Background location paused. Plug in to resume." else text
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
            transport.stop()
            probe.close()
            hints.close()
            prefs.edit().remove("ongoing").putString("stop", "all").putBoolean("circle_sharing_paused", true).apply()
            cancelKeepAlive(this)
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
            if (active.isNotEmpty() && running === this) return START_STICKY
            if (restoring?.isActive == true) return START_STICKY
            val hasOngoing = !prefs.contains("stop") &&
                !prefs.getStringSet("ongoing", emptySet()).isNullOrEmpty()
            runCatching { startForeground(41, notification()) }
            if (!hasOngoing || !allowed() || !backgroundAllowed(this)) {
                stopSelf(startId)
                return START_NOT_STICKY
            }
            restore()
            return START_STICKY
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
            refreshPower()
            if (paused) update(status)
            refreshHints()
            watchPlaces()
            configure(if (lowPower()) 15000 else 5000)
            scheduleCheck(interval)
            if (until == Long.MAX_VALUE) {
                prefs.edit().putStringSet("ongoing", prefs.getStringSet("ongoing", emptySet()).orEmpty() + id.toString()).apply()
                scheduleKeepAlive(this)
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
    // Retries transient network errors so a reboot/update on flaky signal never kills sharing permanently.
    private var restoring: Job? = null
    private fun restore() {
        val saved = prefs.getStringSet("ongoing", emptySet()).orEmpty()
        if (saved.isEmpty() || prefs.contains("stop") || !allowed() || !backgroundAllowed(this)) {
            stopSelf()
            return
        }
        scheduleKeepAlive(this)
        status = "Checking your sharing settings"
        try { startForeground(41, notification()) } catch (_: SecurityException) { stopSelf(); return }
        restoring = scope.launch {
            var lastError: Exception? = null
            for (waitMs in listOf(0L, 3000L, 10000L, 25000L)) {
                if (waitMs > 0L) delay(waitMs)
                if (prefs.contains("stop") || !allowed()) { stopSelf(); return@launch }
                val current = prefs.getStringSet("ongoing", emptySet()).orEmpty()
                if (current.isEmpty()) { stopSelf(); return@launch }
                try {
                    val family = withContext(Dispatchers.IO) { api.family() }
                    val stillSaved = prefs.getStringSet("ongoing", emptySet()).orEmpty()
                    if (prefs.contains("stop") || prefs.getBoolean("circle_sharing_paused", false) ||
                        !allowed() || !backgroundAllowed(this@LiveLocationService)) {
                        if (active.isEmpty()) stopSelf()
                        return@launch
                    }
                    var restored = 0
                    for (grant in family.grants) {
                        if (grant.until != null || grant.id.toString() !in current || grant.id.toString() !in stillSaved) continue
                        val viewer = family.people.firstOrNull { it.id == grant.viewer } ?: continue
                        start(this@LiveLocationService, grant.id, Long.MAX_VALUE, viewer.name, grant.from.toEpochMilli() + 1)
                        restored++
                    }
                    if (restored == 0 && active.isEmpty() && stillSaved == current) {
                        // Server confirmed no active ongoing grants — clean up local state.
                        prefs.edit().remove("ongoing").apply()
                        cancelKeepAlive(this@LiveLocationService)
                        stopSelf()
                    }
                    return@launch
                } catch (e: ApiFailure) {
                    if (e.code == 401 || e.code == 403) {
                        stopSelf()
                        return@launch
                    }
                    lastError = e
                } catch (e: IOException) {
                    lastError = e
                } catch (_: IllegalStateException) {
                    stopSelf()
                    return@launch
                } catch (_: SecurityException) {
                    stopSelf()
                    return@launch
                }
            }
            if (lastError != null) {
                android.util.Log.w("WithFamShare", "Restore retry exhausted (${lastError.javaClass.simpleName}); keep-alive worker will retry.")
                scheduleImmediateRestore(this@LiveLocationService)
            }
            stopSelf()
        }
    }

    private lateinit var hints: TrackingHints
    private val fused by lazy { com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(this) }
    private var callback: com.google.android.gms.location.LocationCallback? = null
    private var fallback = false
    private var motion = MotionState.UNKNOWN
    private var hintUntil = 0L
    private var boost: Job? = null
    private var nextBoost=0L
    private var acquireUntil = 0L
    private lateinit var probe: MotionProbe
    private fun newProbe() = MotionProbe(this) { walking ->
            if (walking) motionHint(MotionState.WALKING) else promptSample()
    }
    private var lastHint = -60000L

    private fun lowPower() = getSystemService(PowerManager::class.java).isPowerSaveMode ||
        getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 0..20

    fun refreshHints() {
        if (paused) return
        if (active.isNotEmpty()) probe.arm()
        if (active.isNotEmpty()) hints.refresh(arrivalEngines.values.map { it.place })
    }

    private var activityHint: Travel?=null
    private val trips=TripDetector()
    private val tripTracker = AutoTripTracker()
    private val habitDetector = DrivingHabitDetector()
    private var lastTripMoveElapsed = -1L
    private var autoStart: Job?=null
    private var pauseUntilStop=false
    private var retryTripAt=0L
    private var sentTravel: Travel?=null
    private var lastGuestPushMs: Long = 0L

    private fun currentSavedPlaceLabel(): String? = lastFix?.let { fix ->
        arrivalEngines.values.firstOrNull { it.presence == PlacePresence.INSIDE }?.place?.label
            ?: arrivalEngines.values.firstOrNull {
                ArrivalEngine.haversineMeters(fix.lat, fix.lon, it.place.lat, it.place.lon) <= it.place.entryRadiusMeters
            }?.place?.label
    }

    private var routineJob: Job? = null
    private var nextRoutineAttempt = 0L
    private fun checkRoutine(trip: AutoTrip) {
        val uid = CheckInApi.auth.currentUser?.uid ?: return
        val cid = circleId ?: return
        val key = "automaticArrival.$uid"
        val last = "lastArrivalCheck.$uid"
        val elapsed = SystemClock.elapsedRealtime()
        if (!prefs.getBoolean(key,false) || prefs.getString(last,null) == trip.id ||
            elapsed < nextRoutineAttempt || routineJob?.isActive == true || arrivalEngines.isEmpty()) return
        nextRoutineAttempt = elapsed + 30000L
        val places = arrivalEngines.values.map { it.place }
        val history = recentTrips
        routineJob = scope.launch {
            val prediction = withContext(Dispatchers.Default) {
                predictRoutine(uid,trip,places,history,ArrivalHistoryStore.load(this@LiveLocationService),
                    System.currentTimeMillis())
            } ?: return@launch
            if (paused || !prefs.getBoolean(key,false) || currentTrip?.id != trip.id ||
                uid != CheckInApi.auth.currentUser?.uid || !checkAccess()) return@launch
            try {
                val started = withContext(Dispatchers.IO) {
                    api.startTimer(cid,prediction.place.id,prediction.due,uid)
                }
                prefs.edit().putString(last,trip.id).apply()
                if (started) {
                    val time = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
                        .format(java.util.Date(prediction.due))
                    WithFamNotifications.showEventNotification(this@LiveLocationService,
                        "routine-"+trip.id,"JOURNEY","Arrival check for "+prediction.place.label,
                        "Your circle will be notified at $time if arrival is unconfirmed. Tap to review or cancel.")
                }
            } catch (_: IOException) { nextRoutineAttempt = SystemClock.elapsedRealtime()+60000L }
        }
    }

    private fun checkIdleTrip(nowElapsed: Long) {
        if (currentTrip == null || lastTripMoveElapsed < 0L) return
        val idleMs = nowElapsed - lastTripMoveElapsed
        val placeLabel = currentSavedPlaceLabel()
        if ((placeLabel != null && idleMs >= 180_000L) || idleMs >= 480_000L) {
            finishCurrentTrip(placeLabel)
        }
    }

    private fun publishCompletedTrip(trip: AutoTrip) {
        WithFamNotifications.showTripSummaryNotification(this, trip)
        val cid = circleId ?: return
        val dist = if (trip.distanceMeters < 1000.0) "${trip.distanceMeters.toInt()} m"
        else String.format(java.util.Locale.US, "%.1f km", trip.distanceMeters / 1000.0)
        val route = when {
            trip.startPlace != null && trip.endPlace != null -> "${trip.startPlace} → ${trip.endPlace}: "
            trip.startPlace != null -> "From ${trip.startPlace}: "
            trip.endPlace != null -> "To ${trip.endPlace}: "
            else -> ""
        }
        val summary = buildString {
            append("$route$dist in ${trip.durationMinutes} min")
            if (trip.avgSpeedKmh > 0) append(" · Avg ${trip.avgSpeedKmh} km/h")
            if (trip.peakSpeedKmh > 0) append(" · Top ${trip.peakSpeedKmh} km/h")
        }.take(96)
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) { api.publishManualEvent(cid, "TRIP_END", summary) }
            }
        }
    }

    fun finishCurrentTrip(placeLabelOverride: String? = null) {
        val placeLabel = placeLabelOverride ?: currentSavedPlaceLabel()
        val event = tripTracker.finishNow(System.currentTimeMillis(), placeLabel)
        currentTrip = null
        lastTripMoveElapsed = -1L
        trips.reset()
        pauseUntilStop = false
        retryTripAt = 0L
        val currentRide = RideGuard.ui
        if (currentRide.detected && currentRide.deadline == 0L && currentRide.repliedTo == null && !currentRide.submitting) {
            ride.stop(if (placeLabel != null) "Arrived at $placeLabel." else "Trip ended automatically.")
        }
        if (event != null) {
            recentTrips = AutoTripStore.prepend(this, event.trip)
            publishCompletedTrip(event.trip)
        }
        update(status)
    }

    fun automaticChanged(enabled: Boolean) {
        autoStart?.cancel()
        if (!enabled && RideGuard.ui.detected) ride.stop("Automatic checks turned off.")
        if (enabled && trips.travelling) {
            pauseUntilStop=false
            retryTripAt=0
            startDetectedTrip()
        }
    }

    fun endRide() {
        val stillMoving = lastFix?.speed?.let { it >= 2.0 } == true
        pauseUntilStop = trips.travelling && stillMoving
        autoStart?.cancel()
        ride.stop()
    }

    private fun startDetectedTrip() {
        val uid=CheckInApi.auth.currentUser?.uid ?: return
        if (pauseUntilStop || RideGuard.ui.active || autoStart?.isActive==true ||
            !prefs.getBoolean("autoRide.$uid",true)) return
        if (SystemClock.elapsedRealtime()<retryTripAt) return
        retryTripAt=SystemClock.elapsedRealtime()+30000
        autoStart=scope.launch {
            val family=try { withContext(Dispatchers.IO) { api.family() } } catch (_: IOException) { return@launch }
            if (uid!=CheckInApi.auth.currentUser?.uid || !trips.travelling || !checkAccess() ||
                !prefs.getBoolean("autoRide.$uid",true) || pauseUntilStop || RideGuard.ui.active) return@launch
            val notify=family.people.isNotEmpty() && prefs.getBoolean("autoNotify.$uid",true)
            ride.start(family,notify,false,detected=true)
            pauseUntilStop=RideGuard.ui.detected
        }
    }

    fun motionHint(state: MotionState, hint: Travel?=null) {
        if (paused) return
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
        if (paused) return
        val now = SystemClock.elapsedRealtime()
        if (active.isEmpty() || !allowed() || interval <= 15000 || now-lastHint < 10000) return
        lastHint=now
        acquireUntil=now+25000L
        configure(if (lowPower()) 30000 else 5000)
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
        applyReserve()
        if (paused) return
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
        if (paused) return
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
        if (paused) return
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
        // Position-derived speed is only for the map and trip history, never crash detection.
        val travelSpeed = point.measuredSpeed() ?: old?.let {
            fallbackTravelSpeed(distance, elapsed - it.elapsedRealtimeNanos / 1000000, it.accuracy, point.accuracy)
        }
        val speed = travelSpeed?.toFloat()
        val hint=activityHint?.takeIf { elapsed<hintUntil }
        val currentRide=RideGuard.ui
        if (SystemClock.elapsedRealtime()-elapsed<=5000) {
            val travelling=trips.observe(elapsed,point.measuredSpeed(),point.accuracy,hint)
            if (travelling) startDetectedTrip()
            else {
                retryTripAt=0
                pauseUntilStop=false
                if (currentRide.detected && currentRide.deadline==0L && currentRide.repliedTo==null &&
                    !currentRide.submitting) ride.stop(currentRide.message.ifEmpty { "Trip ended after three minutes at rest." })
            }
        }
        if (paused) return
        val selected=Travel.choice(RideGuard.ui.chosenMode)
        val neural=transport.observe(point.measuredSpeed(), !lowPower() && point.accuracy<=30 &&
            SystemClock.elapsedRealtime()-elapsed in 0..5000 && selected==null &&
            (Build.VERSION.SDK_INT<29 || checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION)==PackageManager.PERMISSION_GRANTED))
        val guess=TransportFusion.combine(point.measuredSpeed() ?: 0.0,ride.label,neural)
        val inferred=if (guess==Travel.CYCLE && hint==Travel.RIDE) guess else hint?.takeUnless { it==Travel.STILL } ?: guess
        val fine=selected ?: guess?.takeIf { (speed ?: 0f)>2.5f && hint!=Travel.CYCLE && it in setOf(Travel.CAR,Travel.MOTO,Travel.BUS,Travel.RAIL,Travel.AUTO) }
        val rawActivity=Travel.estimate(travelSpeed,inferred,fine)
        val activity = if (selected == null && rawActivity in listOf(Travel.RIDE,Travel.CAR)) {
            val uid = CheckInApi.auth.currentUser?.uid
            val activeTrip = currentTrip
            if (uid != null && activeTrip != null && prefs.getBoolean("learn.$uid",true)) {
                val corrected = prefs.getStringSet("corrected.$uid",emptySet()).orEmpty()
                commutePrediction(activeTrip,recentTrips.filter { it.id in corrected }) ?: rawActivity
            } else rawActivity
        } else rawActivity
        val matchedPlaceLabel = arrivalEngines.values.firstOrNull { it.presence == PlacePresence.INSIDE }?.place?.label
            ?: arrivalEngines.values.firstOrNull {
                ArrivalEngine.haversineMeters(point.latitude, point.longitude, it.place.lat, it.place.lon) <= it.place.entryRadiusMeters
            }?.place?.label
        val screenAwake = runCatching { getSystemService(PowerManager::class.java).isInteractive }.getOrDefault(false)
        val habitEvents = habitDetector.observe(
            elapsedMillis = elapsed,
            wallTimeMillis = point.time,
            speedMps = point.measuredSpeed(),
            accuracyMeters = point.accuracy,
            screenInteractive = screenAwake,
        )
        if (habitEvents.isNotEmpty()) {
            recentHabits = DrivingHabitStore.append(this, habitEvents, point.time)
        }
        when (val evt = tripTracker.observe(
            elapsedMillis = elapsed,
            wallTimeMillis = point.time,
            lat = point.latitude,
            lon = point.longitude,
            speedMps = travelSpeed,
            accuracyMeters = point.accuracy,
            travel = activity,
            placeLabel = matchedPlaceLabel,
        )) {
            is AutoTripEvent.Started -> {
                currentTrip = evt.trip
                if (point.accuracy <= 30 && SystemClock.elapsedRealtime()-elapsed in 0..5000 && boost == null)
                    checkRoutine(evt.trip)
                lastTripMoveElapsed = elapsed
                update(status)
            }
            is AutoTripEvent.Updated -> {
                currentTrip = evt.trip
                if (point.accuracy <= 30 && SystemClock.elapsedRealtime()-elapsed in 0..5000 && boost == null)
                    checkRoutine(evt.trip)
                if ((point.measuredSpeed() ?: 0.0) >= 2.0 || (distance >= 25f && point.accuracy <= 40f)) {
                    lastTripMoveElapsed = elapsed
                }
            }
            is AutoTripEvent.Finished -> {
                currentTrip = null
                lastTripMoveElapsed = -1L
                trips.reset()
                pauseUntilStop = false
                retryTripAt = 0L
                val cr = RideGuard.ui
                if (cr.detected && cr.deadline == 0L && cr.repliedTo == null && !cr.submitting) {
                    ride.stop(evt.trip.endPlace?.let { "Arrived at $it." } ?: "Trip ended automatically.")
                }
                recentTrips = AutoTripStore.prepend(this, evt.trip)
                publishCompletedTrip(evt.trip)
                update(status)
            }
            null -> {
                if (currentTrip != null && (point.measuredSpeed() ?: 0.0) >= 2.0 && point.accuracy <= 40f) {
                    lastTripMoveElapsed = elapsed
                }
            }
        }
        if (paused) return
        val powerNow=BatteryHealth.fromAndroid(this)
        lastFix=point.localPin().copy(speed=travelSpeed,travel=activity,battery=powerNow.percent,charging=powerNow.charging)
        val shareMode=true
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
        probe.idleFallback(!low && still>=1)
        if (!low && still == 1) probe.probe()
        val last = sent
        evaluateArrivals(point, elapsed)
        val engines = arrivalEngines.values
        val approaching = state != MotionState.STILL && engines.any {
            it.presence != PlacePresence.INSIDE && ArrivalEngine.haversineMeters(
                point.latitude,point.longitude,it.place.lat,it.place.lon) <= it.place.entryRadiusMeters+150
        }
        // Bound the fast cadence to initial trip evidence and major changes in speed.
        val newMotion=old?.measuredSpeed()?.let { before ->
            speed!=null && speed>=2.5f && (before<2.5 || Travel.modeTransition(before,speed.toDouble()))
        }==true
        if (!low && newMotion && elapsed>=nextBoost) {
            acquireUntil=elapsed+40000L
            nextBoost=elapsed+45000L
        }
        val dataSaver = prefs.getBoolean("travelDataSaver", false)
        val targetInterval = when {
            LocationPolicy.acquiring(elapsed,acquireUntil,low) && elapsed+20000L<acquireUntil -> 5000L
            !low && engines.any { it.confirmingExit } -> 5000L
            !low && state == MotionState.MOVING_FAST && !dataSaver && still == 0 &&
                (speed ?: 0f) >= 5.56f && point.accuracy <= 30f -> LocationPolicy.interval(0, false, true)
            !low && state == MotionState.MOVING_FAST && boost == null && !ride.burst -> 15000L
            !low && (ride.burst || elapsed<acquireUntil || elapsed<viewingUntil) -> 10000L
            else ->
            LocationPolicy.sampling(state,still,low,engines.any { it.hasPendingTransition },
                engines.any { it.confirmingStop },approaching,boost != null)
        }
        val policyInterval = if (boost != null) 10000L else LocationPolicy.interval(still,low,
            state == MotionState.MOVING_FAST)
        configure(targetInterval)
        scheduleCheck(interval)
        val sharedTravel=if(shareMode) activity else null
        val stopped=last!=null && (last.measuredSpeed() ?: 0.0)>=.65 && (point.measuredSpeed() ?: 1.0)<.65
        val clearLabel=sentTravel!=null && !shareMode
        val changed=sharedTravel!=sentTravel && sharedTravel!=null && last!=null &&
            elapsed-last.elapsedRealtimeNanos/1000000>=4500L
        // FR-07: Status-only ("Places only") mode skips live coordinate uploads while keeping local place alerts.
        if (StatusOnlyStore.isEnabled(this)) {
            update("Places only · no live pin")
            return
        }
        // Preserve stops, mode changes, place events, and emergency updates.
        if (dataSaver && boost == null && RideGuard.ui.deadline == 0L && !rideBurst() &&
            last != null && !changed && !stopped && !clearLabel &&
            elapsed - last.elapsedRealtimeNanos / 1000000 < 30000L) return
        if (uploading || last != null && !changed && !stopped && !clearLabel && !LocationPolicy.shouldSend(elapsed - last.elapsedRealtimeNanos / 1000000,
                last.distanceTo(point), point.accuracy, last.accuracy, policyInterval)) return
        uploading = true
        scope.launch {
            try {
                val battery = getSystemService(BatteryManager::class.java)
                    .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                val results = active.toList().map { id ->
                    async {
                        if (paused || id !in active || point.time < validFrom.getValue(id) ||
                            System.currentTimeMillis() >= recipients.getValue(id).first) return@async false
                        try {
                            withContext(Dispatchers.IO) { api.upload(id, point, battery, sharedTravel, travelSpeed) }
                            true
                        } catch (_: GrantEnded) {
                            active = active - id
                            true
                        } catch (_: IOException) {
                            false
                        }
                    }
                }.awaitAll()
                if (active.isEmpty()) stopSelf()
                else if (!paused && false in results) update("Update unconfirmed - retrying")
                else if (!paused) {
                    sentTravel=sharedTravel
                    sent = point
                    update("Sharing active")
                    // FR-34: Stream live coordinates to any active, non-expired Guest Trip Link (max once per 15 s).
                    val activeGuest = GuestTripLinkStore.load(this@LiveLocationService)
                        ?.takeUnless { it.isExpired() }
                    val nowMs = System.currentTimeMillis()
                    if (activeGuest != null && nowMs - lastGuestPushMs >= 15_000L) {
                        lastGuestPushMs = nowMs
                        runCatching {
                            withContext(Dispatchers.IO) {
                                api.updateGuestTripLinkLocation(activeGuest.token, point.latitude, point.longitude)
                            }
                        }
                    }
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
                        val subject=CheckInApi.auth.currentUser?.uid
                        // Recover recent confirmed visits on service restart, never a pending dwell.
                        val recent=withTimeoutOrNull(3000) { api.events(cid).firstOrNull() }.orEmpty()
                            .filter { it.subject==subject && it.type in setOf("ARRIVED","DEPARTED") }
                            .distinctBy { it.placeId }.associateBy { it.placeId }.toMutableMap()
                        api.places(cid).collect { places ->
                            val rules = places.orEmpty().associate { it.id to it.toSavedPlace() }
                            arrivalEngines.keys.retainAll(rules.keys)
                            var changed = false
                            for ((id, rule) in rules) {
                                if (arrivalEngines[id]?.place != rule) {
                                    val visit=recent.remove(id)
                                    val inside=visit!=null && visit.type=="ARRIVED" && visit.placeLabel==rule.label &&
                                        System.currentTimeMillis()-visit.observedAt.toEpochMilli() in 0..900000L
                                    arrivalEngines[id] = ArrivalEngine(rule,inside)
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
            val arrivals = emitted.filter { it.type == PlaceTransitionType.ARRIVED }
            val owner = CheckInApi.auth.currentUser?.uid
            for (arrival in arrivals) scope.launch(Dispatchers.IO) {
                for (wait in listOf(0L,5000L,20000L,60000L)) {
                    delay(wait)
                    if (owner == null || owner != CheckInApi.auth.currentUser?.uid) break
                    if (runCatching { api.closeTimer(arrival = arrival) }.isSuccess) break
                }
            }
            arrivals.firstOrNull()?.let { arrived ->
                if (currentTrip != null || trips.travelling) {
                    finishCurrentTrip(arrived.placeLabel)
                }
            }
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

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!prefs.contains("stop") && !prefs.getStringSet("ongoing", emptySet()).isNullOrEmpty()) {
            scheduleKeepAlive(this)
            scheduleImmediateRestore(this)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onProviderDisabled(provider: String) = update("Location is turned off")
    override fun onProviderEnabled(provider: String) = update("Waiting for location")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onDestroy() {
        runCatching { connectivity.unregisterNetworkCallback(network) }
        unregisterReceiver(powerReceiver)
        powerUpdates.close()
        active = emptySet()
        drive = null
        tripTracker.finishNow(System.currentTimeMillis())?.let {
            recentTrips = AutoTripStore.prepend(this, it.trip)
        }
        currentTrip = null
        lastFix = null
        ride.stop("")
        running=null
        transport.stop()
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

class SharingKeepAliveWorker(
    context: Context,
    params: androidx.work.WorkerParameters,
) : androidx.work.CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val prefs = EncryptedCheckInQueueStore(context).preferences
        if (prefs.contains("stop") || prefs.getStringSet("ongoing", emptySet()).isNullOrEmpty()) {
            LiveLocationService.cancelKeepAlive(context)
            return Result.success()
        }
        if (LiveLocationService.active.isNotEmpty() || !context.sharingReady() || !backgroundAllowed(context)) return Result.success()
        return try {
            context.startForegroundService(Intent(context, LiveLocationService::class.java))
            Result.success()
        } catch (_: IllegalStateException) {
            Result.retry()
        } catch (_: SecurityException) {
            Result.success()
        }
    }
}

class RestoreSharing : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val allowedAction = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == "com.htc.intent.action.QUICKBOOT_POWERON"
        if (!allowedAction) return
        resumeOngoingSharing(context)
    }
}

// A fresh transition may wake the process after Android reclaimed the service.
// restore() still checks the account and every grant with Firestore before publishing.
internal fun resumeOngoingSharing(context: Context) {
    if (LiveLocationService.running != null) return
    val prefs = EncryptedCheckInQueueStore(context).preferences
    if (prefs.contains("stop") || prefs.getBoolean("circle_sharing_paused", false) ||
        prefs.getStringSet("ongoing", emptySet()).isNullOrEmpty()) return
    LiveLocationService.scheduleKeepAlive(context)
    if (!context.sharingReady() || !backgroundAllowed(context)) return
    try {
        context.startForegroundService(Intent(context, LiveLocationService::class.java))
    } catch (_: IllegalStateException) {
        LiveLocationService.scheduleImmediateRestore(context)
    } catch (_: SecurityException) {
        // Recheck access on the next foreground launch.
    }
}
