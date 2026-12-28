package app.withfam.server

import com.google.auth.oauth2.GoogleCredentials
import com.google.cloud.firestore.FieldValue
import com.google.cloud.firestore.Firestore
import com.google.cloud.firestore.ListenerRegistration
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.cloud.FirestoreClient
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.AndroidNotification
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.MulticastMessage
import com.google.firebase.messaging.Notification
import jakarta.annotation.PostConstruct
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal fun matchesPower(type: String,pct: Long,charging: Boolean) = when(type) {
    "BATTERY_LOW" -> !charging && pct in 11..20
    "BATTERY_CRITICAL" -> !charging && pct in 0..10
    else -> false
}

internal fun pushLifetime(created: Long, now: Long): Long =
    (300000L - (now-created)).coerceIn(0L,300000L)

data class PushPayload(
    val eventId: String,
    val type: String,
    val subjectUid: String,
    val subjectName: String,
    val placeLabel: String,
    val title: String,
    val body: String,
    val channelId: String,
    val soundName: String,
) {
    companion object {
        fun from(
            eventId: String,
            type: String,
            subjectName: String,
            placeLabel: String,
            subjectUid: String = "",
            observedAtMs: Long? = null,
        ): PushPayload {
            val cleanName = subjectName.trim().ifBlank { "Family member" }.take(32)
            val cleanPlace = placeLabel.trim().take(96)
            val timeStr = observedAtMs?.let {
                java.time.Instant.ofEpochMilli(it)
                    .atZone(java.time.ZoneId.of("Asia/Kolkata"))
                    .format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.US))
            }
            val atTime = timeStr?.let { " at $it" }.orEmpty()
            val title = when (type) {
                "BATTERY_LOW" -> "$cleanName has a low battery"
                "BATTERY_CRITICAL" -> "$cleanName has very low battery"
                "ARRIVED" -> "$cleanName arrived at ${cleanPlace.ifBlank { "saved place" }}"
                "DEPARTED" -> "$cleanName left ${cleanPlace.ifBlank { "saved place" }}"
                "TRIP_START" -> "$cleanName started a trip"
                "TRIP_END" -> "$cleanName finished a trip"
                "RIDE_CHECK" -> "Check on $cleanName"
                "RIDE_REPLY" -> "$cleanName responded"
                "SOS" -> "SOS from $cleanName"
                else -> "Update from $cleanName"
            }
            val body = when (type) {
                "BATTERY_LOW", "BATTERY_CRITICAL" -> "$cleanPlace% battery remaining."
                "ARRIVED" -> "Reached ${cleanPlace.ifBlank { "saved place" }}$atTime."
                "DEPARTED" -> "Left ${cleanPlace.ifBlank { "saved place" }}$atTime."
                "TRIP_START" -> if (cleanPlace.isNotBlank()) "Heading to $cleanPlace." else "On the move."
                "TRIP_END" -> cleanPlace.ifBlank { "Trip completed." }
                "RIDE_CHECK" -> "No reply after a possible impact. Please call. A crash is unconfirmed."
                "RIDE_REPLY" -> "They responded to the ride check. Contact them for details."
                "SOS" -> if (cleanPlace.isNotBlank()) "Manual SOS near $cleanPlace. Call or check in now."
                else "Manual SOS triggered. Call or check in now."
                else -> "Open WithFam to view details."
            }
            val (channelId, soundName) = when (type) {
                "BATTERY_LOW", "BATTERY_CRITICAL" -> "battery_updates_v4" to "wf_low_battery"
                "ARRIVED" -> "place_arrived_v7" to "wf_arrived"
                "DEPARTED" -> "place_departed_v7" to "wf_departed"
                "TRIP_START" -> "drive_start_v7" to "wf_drive_start"
                "TRIP_END" -> "trip_summary_v4" to "wf_drive_complete"
                "RIDE_CHECK", "SOS" -> "sos_alerts_v7" to "wf_alert"
                else -> "routine_alerts_v4" to "wf_general_alert"
            }
            return PushPayload(
                eventId = eventId,
                type = type,
                subjectUid = subjectUid,
                subjectName = cleanName,
                placeLabel = cleanPlace,
                title = title,
                body = body,
                channelId = channelId,
                soundName = soundName,
            )
        }
    }
}

/**
 * Watches Firestore `collectionGroup("events")` where `dispatched == false` and dispatches
 * high-priority Android FCM wake-up pushes via Firebase Admin SDK (no Blaze Cloud Functions needed).
 *
 * Strictly sends semantic event metadata only (no raw GPS coordinates).
 */
@Service
class FirebasePushRelay(
    @param:Value("\${withfam.fcm.enabled:true}") private val enabled: Boolean,
    @param:Value("\${withfam.fcm.credentials-path:}") private val configuredPath: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val stopping = AtomicBoolean(false)
    private val queued = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val active = AtomicBoolean(false)
    private var listener: ListenerRegistration? = null
    private val watchdogStarted = AtomicBoolean()
    @Volatile private var generation = 0L
    @Volatile private var subscribedAt = 0L
    private var lastTick = System.currentTimeMillis()

    private fun checkListener() {
        if (stopping.get()) return
        val now=System.currentTimeMillis()
        val gap=now-lastTick
        lastTick=now
        // A suspended VM can resume with an apparently healthy but dead stream.
        if (gap !in 0..25000 || now-subscribedAt>=300000L || !active.get() && now-subscribedAt>=30000L) {
            log.info("Refreshing Firestore push subscription")
            start()
        }
    }
    private var db: Firestore? = null

    fun isActive(): Boolean = active.get()
    fun isEnabled(): Boolean = enabled

    @PostConstruct
    @Synchronized fun start() {
        if (stopping.get()) return
        if (!enabled) {
            log.info("FCM push relay disabled (withfam.fcm.enabled=false).")
            return
        }
        val path = configuredPath.ifBlank { System.getenv("GOOGLE_APPLICATION_CREDENTIALS").orEmpty() }
        if (path.isBlank()) {
            log.info("FCM push relay inactive (set FIREBASE_SERVICE_ACCOUNT_PATH to enable true wake-up push).")
            return
        }
        val file = File(path)
        if (!file.exists() || !file.isFile) {
            log.warn("FCM push relay inactive (credentials file not found at {}).", path)
            return
        }
        if (watchdogStarted.compareAndSet(false,true))
            worker.scheduleWithFixedDelay({ checkListener() },10,10,TimeUnit.SECONDS)
        subscribedAt=System.currentTimeMillis()
        val current=++generation
        active.set(false)
        try {
            listener?.remove()
            listener=null
            val app = if (FirebaseApp.getApps().isEmpty()) {
                val credentials = FileInputStream(file).use { GoogleCredentials.fromStream(it) }
                FirebaseApp.initializeApp(FirebaseOptions.builder().setCredentials(credentials).build())
            } else {
                FirebaseApp.getInstance()
            }
            val firestore = FirestoreClient.getFirestore(app)
            db = firestore
            listener = firestore.collectionGroup("events")
                .whereEqualTo("dispatched", false)
                .addSnapshotListener { snap, err ->
                    if (stopping.get() || current!=generation) return@addSnapshotListener
                    if (err != null) {
                        active.set(false)
                        log.warn("FCM events listener interrupted ({})",err.status?.code)
                        if (!stopping.get()) worker.schedule({ if (!stopping.get() && current==generation) start() },15,TimeUnit.SECONDS)
                        return@addSnapshotListener
                    }
                    active.set(true)
                    snap?.documentChanges?.forEach { change ->
                        if (change.type != com.google.cloud.firestore.DocumentChange.Type.REMOVED &&
                            pushLifetime(change.document.getTimestamp("created")?.toDate()?.time ?: 0L,System.currentTimeMillis()) > 0) {
                            val ref = change.document.reference
                            val key=ref.path+"#"+change.document.getString("eventId")
                            if (queued.add(key)) worker.execute { deliver(firestore,ref,0,key) }
                        }
                    }
                }
            log.info("FCM push relay active — watching Firestore circle events for wake-up pushes.")
        } catch (e: Exception) {
            log.error("Failed to start FCM push relay: {}", e.message)
        }
    }

    private fun deliver(firestore: Firestore, ref: com.google.cloud.firestore.DocumentReference, attempt: Int, key: String) {
        if (stopping.get()) return
        try {
            val doc=ref.get().get(12,TimeUnit.SECONDS)
            if (key==ref.path+"#"+doc.getString("eventId")) dispatchIfNeeded(firestore,doc)
        } catch (_: Exception) {
            if (attempt < 5 && !stopping.get()) {
                worker.schedule({ deliver(firestore,ref,attempt+1,key) }, 3L shl attempt,TimeUnit.SECONDS)
                return
            }
            log.warn("Push dispatch exhausted retries")
        }
        queued.remove(key)
    }

    private fun dispatchIfNeeded(firestore: Firestore, doc: com.google.cloud.firestore.DocumentSnapshot) {
        val created = doc.getTimestamp("created")?.toDate()?.time ?: return
        val lifetime = pushLifetime(created,System.currentTimeMillis())
        if (lifetime == 0L) return // Never replay stale alerts when the relay restarts.
        if (doc.getBoolean("dispatched") == true) return
        val type=doc.getString("type") ?: return
        val eventId=doc.getString("eventId") ?: doc.id
        val recipients: List<String>
        val payload: PushPayload
        val path=doc.reference.path.split("/")
        if (path.size==6 && path[0]=="wfUsers" && path[2]=="shares" && path[5]=="battery") {
            val owner=path[1]
            val viewer=path[3]
            val ref=firestore.document("wfUsers/$owner/shares/$viewer")
            val grant=ref.get().get(10,TimeUnit.SECONDS)
            val state=ref.collection("power").document("latest").get().get(10,TimeUnit.SECONDS)
            val id=doc.getString("id") ?: return
            if (grant.getBoolean("shareBattery")!=true || id!=grant.getString("id") || id!=state.getString("id") ||
                (grant.getTimestamp("until")?.toDate()?.time ?: Long.MAX_VALUE)<=System.currentTimeMillis()) return
            val pct=state.getLong("percent") ?: return
            val charging=state.getBoolean("charging") ?: return
            if (!matchesPower(type,pct,charging)) return
            val cid=firestore.document("wfUsers/$owner").get().get(10,TimeUnit.SECONDS).getString("circle") ?: return
            if (firestore.document("wfUsers/$viewer").get().get(10,TimeUnit.SECONDS).getString("circle")!=cid) return
            val name=firestore.document("wfCircles/$cid/members/$owner").get().get(10,TimeUnit.SECONDS).getString("name") ?: return
            payload=PushPayload.from(eventId,type,name,pct.toString(),owner)
            recipients=listOf(viewer)
        } else {
            val circleId=doc.getString("circle") ?: return
            val subjectUid=doc.getString("subject") ?: return
            if (type !in setOf("ARRIVED","DEPARTED","TRIP_START","TRIP_END","SOS","RIDE_CHECK","RIDE_REPLY","BATTERY_LOW","BATTERY_CRITICAL")) return
            val observedMs = doc.getTimestamp("observedAt")?.toDate()?.time
            payload=PushPayload.from(eventId,type,doc.getString("subjectName").orEmpty(),doc.getString("placeLabel").orEmpty(),subjectUid,observedMs)
            recipients=firestore.document("wfCircles/$circleId").collection("members").get().get().documents.map { it.id }.filter { it!=subjectUid }
        }
        try {
            val tokenRefs = mutableListOf<Pair<String, com.google.cloud.firestore.DocumentReference>>()
            for (uid in recipients) {
                val devices = firestore.document("wfUsers/$uid").collection("devices").get().get().documents
                devices.forEach { d ->
                    val token = d.getString("token")?.trim()
                    if (!token.isNullOrBlank() && token.length >= 20) {
                        tokenRefs.add(token to d.reference)
                    }
                }
            }

            var sentCount = 0
            if (tokenRefs.isNotEmpty()) {
                val tokens = tokenRefs.map { it.first }
                val message = MulticastMessage.builder()
                    .addAllTokens(tokens)
                    .setNotification(
                        Notification.builder()
                            .setTitle(payload.title)
                            .setBody(payload.body)
                            .build()
                    )
                    .setAndroidConfig(
                        AndroidConfig.builder()
                            .setPriority(AndroidConfig.Priority.HIGH)
                            .setTtl(lifetime)
                            .setNotification(
                                AndroidNotification.builder()
                                    .setChannelId(payload.channelId)
                                    .setTag(eventId)
                                    .setSound(payload.soundName)
                                    .build()
                            )
                            .build()
                    )
                    .putData("eventId", payload.eventId)
                    .putData("type", payload.type)
                    .putData("subject", payload.subjectUid)
                    .putData("subjectName", payload.subjectName)
                    .putData("placeLabel", payload.placeLabel)
                    .build()

                val response = FirebaseMessaging.getInstance().sendEachForMulticast(message)
                sentCount = response.successCount

                // Relay credentials cannot delete device records. Clients refresh tokens.
            }

            check(sentCount > 0) { "No accepted FCM sends" }
            doc.reference.update(
                mapOf(
                    "dispatched" to true,
                    "dispatchedAt" to FieldValue.serverTimestamp(),
                    "deliveredTokens" to sentCount,
                ), com.google.cloud.firestore.Precondition.updatedAt(doc.updateTime!!)
            ).get()
            log.info("FCM accepted {} device sends.", sentCount)
        } catch (e: Exception) {
            throw e
        }
    }

    @PreDestroy
    fun stop() {
        stopping.set(true)
        worker.shutdownNow()
        listener?.remove()
        listener = null
        active.set(false)
    }
}

@RestController
@RequestMapping("/v1/push")
class PushHealthController(private val relay: FirebasePushRelay) {
    @GetMapping("/health")
    fun health(): Map<String, Any> = mapOf(
        "enabled" to relay.isEnabled(),
        "active" to relay.isActive(),
    )
}
