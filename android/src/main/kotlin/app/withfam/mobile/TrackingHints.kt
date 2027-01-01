package app.withfam.mobile

import android.app.PendingIntent
import android.content.*
import android.os.Build
import android.os.SystemClock
import com.google.android.gms.location.*

/** Hints may restore an existing grant but cannot create one or confirm presence. */
class TrackingHintReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val service = LiveLocationService.running
        when (intent.action) {
            MOTION -> {
                val event = ActivityTransitionResult.extractResult(intent)?.transitionEvents?.lastOrNull() ?: return
                if ((SystemClock.elapsedRealtimeNanos()-event.elapsedRealTimeNanos) !in 0L..120_000_000_000L) return
                if (service == null) {
                    if (event.activityType != DetectedActivity.STILL) resumeOngoingSharing(context)
                    return
                }
                service.motionHint(when (event.activityType) {
                    DetectedActivity.STILL -> MotionState.STILL
                    DetectedActivity.WALKING -> MotionState.WALKING
                    else -> MotionState.MOVING_FAST
                }, when(event.activityType) {
                    DetectedActivity.ON_BICYCLE -> Travel.CYCLE
                    DetectedActivity.IN_VEHICLE -> Travel.RIDE
                    DetectedActivity.RUNNING -> Travel.RUN
                    DetectedActivity.WALKING -> Travel.WALK
                    else -> Travel.STILL
                })
            }
            BOUNDARY -> {
                val event = GeofencingEvent.fromIntent(intent) ?: return
                if (event.hasError() || event.triggeringGeofences.isNullOrEmpty()) return
                if (service == null) resumeOngoingSharing(context)
                else service.boundaryHint(event.triggeringGeofences.orEmpty().map { it.requestId })
            }
        }
    }
}

private const val MOTION = "app.withfam.mobile.MOTION"
private const val BOUNDARY = "app.withfam.mobile.BOUNDARY"

class TrackingHints(private val context: Context) {
    private val activity = ActivityRecognition.getClient(context)
    private val fences = LocationServices.getGeofencingClient(context)
    private fun token(action: String) = PendingIntent.getBroadcast(context, 0,
        Intent(context,TrackingHintReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
    private val motionToken = token(MOTION)
    private val boundaryToken = token(BOUNDARY)
    private var registered = false
    private var generation = 0
    private var current: List<SavedPlace>? = null
    private var closed = false

    fun refresh(places: List<SavedPlace>) {
        if (closed) return
        val granted = Build.VERSION.SDK_INT < 29 ||
            context.checkSelfPermission(android.Manifest.permission.ACTIVITY_RECOGNITION) == 0
        if (granted && !registered) {
            val transitions = listOf(DetectedActivity.STILL,DetectedActivity.WALKING,
                DetectedActivity.RUNNING,DetectedActivity.IN_VEHICLE,DetectedActivity.ON_BICYCLE).map {
                ActivityTransition.Builder().setActivityType(it)
                    .setActivityTransition(ActivityTransition.ACTIVITY_TRANSITION_ENTER).build()
            }
            try {
                registered = true
                activity.requestActivityTransitionUpdates(ActivityTransitionRequest(transitions),motionToken)
                    .addOnFailureListener { registered=false }
            } catch (_: SecurityException) { registered=false }
        }
        val next = if (backgroundAllowed(context)) places.take(100) else emptyList()
        if (next == current) return
        current = next
        val revision = ++generation
        // Replace deleted and edited places. Don't fire initial "already inside" events.
        fences.removeGeofences(boundaryToken).addOnCompleteListener {
            if (revision != generation || closed || next.isEmpty()) return@addOnCompleteListener
            val regions = next.map { place ->
                Geofence.Builder().setRequestId(place.id)
                    .setCircularRegion(place.lat,place.lon,place.entryRadiusMeters.toFloat())
                    .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
                    .setExpirationDuration(Geofence.NEVER_EXPIRE).build()
            }
            try {
                fences.addGeofences(GeofencingRequest.Builder().setInitialTrigger(0)
                    .addGeofences(regions).build(),boundaryToken)
                    .addOnFailureListener { if (revision == generation) current=null }
            } catch (_: SecurityException) { current=null }
        }
    }

    fun close() {
        if (closed) return
        closed=true
        runCatching { activity.removeActivityTransitionUpdates(motionToken) }
        runCatching { fences.removeGeofences(boundaryToken) }
    }
}
