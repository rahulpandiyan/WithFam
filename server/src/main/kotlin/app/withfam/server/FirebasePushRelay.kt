package app.withfam.server

import com.google.auth.oauth2.GoogleCredentials
import com.google.cloud.firestore.FieldValue
import com.google.cloud.firestore.Firestore
import com.google.cloud.firestore.ListenerRegistration
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.cloud.FirestoreClient
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.MulticastMessage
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

internal fun timerDelay(due: Long, now: Long): Long? =
    (due - now).takeIf { it in -899999L..43200000L }?.coerceAtLeast(0L)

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
            val title = cleanName
            val body = when (type) {
                "BATTERY_LOW" -> "⚠️ Low battery · $cleanPlace% left"
                "BATTERY_CRITICAL" -> "⚠️ Very low battery · $cleanPlace% left"
                "ARRIVED" -> "📍 Now at ${cleanPlace.ifBlank { "saved place" }}"
                "DEPARTED" -> "💨 Just left ${cleanPlace.ifBlank { "saved place" }}"
                "TRIP_START" -> if (cleanPlace.isNotBlank()) "🛵 On the way to $cleanPlace" else "🛵 On the move"
                "TRIP_END" -> "🏁 ${cleanPlace.ifBlank { "Trip complete" }}"
                "RIDE_CHECK" -> "⚠️ Possible impact (unconfirmed) — please call"
                "RIDE_REPLY" -> "✅ Responded to ride check"
                "DAILY_OK" -> "☀️ Checked in: I’m OK"
                "RING_PHONE" -> "🔔 Ringing your phone"
                "ON_MY_WAY" -> "🏠 On the way to ${cleanPlace.ifBlank { "Home" }}"
                "CIRCLE_MSG" -> cleanPlace.ifBlank { "Open WithFam for details" }
                "OVERDUE" -> "⏰ Not at ${cleanPlace.ifBlank { "destination" }} yet — please call"
                "SOS" -> if (cleanPlace.isNotBlank()) "🚨 Needs help near $cleanPlace"
                else "🚨 Needs help right now"
                else -> "Open WithFam for details"
            }
            val (channelId, soundName) = when (type) {
                "BATTERY_LOW", "BATTERY_CRITICAL" -> "battery_updates_v5" to "wf_low_battery"
                "ARRIVED" -> "place_arrived_v8" to "wf_arrived"
                "DEPARTED" -> "place_departed_v8" to "wf_departed"
                "RING_PHONE" -> "sos_alerts_v6" to "wf_sos"
                "DAILY_OK" -> "place_arrived_v8" to "wf_arrived"
                "ON_MY_WAY" -> "place_arrived_v8" to "wf_arrived"
                "CIRCLE_MSG" -> "place_arrived_v8" to "wf_arrived"
                "TRIP_START" -> "drive_start_v8" to "wf_drive_start"
                "TRIP_END" -> "trip_summary_v5" to "wf_drive_complete"
                "RIDE_CHECK", "SOS" -> "sos_alerts_v8" to "wf_alert"
                else -> "routine_alerts_v5" to "wf_general_alert"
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
                        if (change.type == com.google.cloud.firestore.DocumentChange.Type.REMOVED) return@forEach
                        val doc = change.document
                        val now = System.currentTimeMillis()
                        val delay = if (doc.getString("type") == "OVERDUE") {
                            timerDelay(doc.getTimestamp("due")?.toDate()?.time ?: 0L, now) ?: return@forEach
                        } else {
                            if (pushLifetime(doc.getTimestamp("created")?.toDate()?.time ?: 0L, now) == 0L) return@forEach
                            0L
                        }
                        val ref = doc.reference
                        val key=ref.path+"#"+doc.getString("eventId")
                        if (queued.add(key)) worker.schedule({ deliver(firestore,ref,0,key) }, delay, TimeUnit.MILLISECONDS)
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
            if (doc.exists() && key==ref.path+"#"+doc.getString("eventId")) dispatchIfNeeded(firestore,doc)
        } catch (err: Exception) {
            val cause = generateSequence<Throwable>(err) { it.cause }.last()
            log.warn("Push attempt {} failed ({}, {})", attempt + 1, cause.javaClass.simpleName,
                (cause as? com.google.api.gax.rpc.ApiException)?.statusCode?.code ?: "no status")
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
        val now = System.currentTimeMillis()
        val timer = doc.getString("type") == "OVERDUE"
        val lifetime = if (timer) {
            val due = doc.getTimestamp("due")?.toDate()?.time ?: return
            if (timerDelay(due,now) != 0L) return
            minOf(300000L, due + 900000L - now)
        } else pushLifetime(created,now)
        if (lifetime == 0L) return // Never replay stale alerts when the relay restarts.
        if (doc.getBoolean("dispatched") == true) return
        val type=doc.getString("type") ?: return
        val eventId=doc.getString("eventId") ?: doc.id
        val recipients: List<String>
        val payload: PushPayload
        val path=doc.reference.path.split("/")
        if (timer) {
            val owner = doc.getString("subject") ?: return
            if (doc.reference.path != "wfTimers/$owner/events/current") return
            val cid = doc.getString("circle") ?: return
            val circle = firestore.document("wfCircles/$cid")
            val members = circle.collection("members").get().get(10,TimeUnit.SECONDS).documents
            val name = members.find { it.id == owner }?.getString("name") ?: return
            val placeId = doc.getString("placeId") ?: return
            val place = circle.collection("places").document(placeId).get().get(10,TimeUnit.SECONDS)
            payload = PushPayload.from(eventId,type,name,place.getString("label") ?: "your destination",owner)
            recipients = members.map { it.id }.filter { it != owner }
        } else if (path.size==6 && path[0]=="wfUsers" && path[2]=="shares" && path[5]=="battery") {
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
            val battery = PushPayload.from(eventId,type,name,pct.toString(),owner)
            payload = if (pct < 15) battery.copy(
                body = "$pct% left. Background location may pause until charging. Check the last update time."
            ) else battery
            recipients=listOf(viewer)
        } else {
            val circleId=doc.getString("circle") ?: return
            val subjectUid=doc.getString("subject") ?: return
            if (type !in setOf("ARRIVED","DEPARTED","TRIP_START","TRIP_END","SOS","RIDE_CHECK","RIDE_REPLY","BATTERY_LOW","BATTERY_CRITICAL","DAILY_OK","RING_PHONE","ON_MY_WAY","CIRCLE_MSG")) return
            val observedMs = doc.getTimestamp("observedAt")?.toDate()?.time
            payload=PushPayload.from(eventId,type,doc.getString("subjectName").orEmpty(),doc.getString("placeLabel").orEmpty(),subjectUid,observedMs)
            val allPeers = firestore.document("wfCircles/$circleId").collection("members").get().get().documents.map { it.id }.filter { it!=subjectUid }
            val targetOnly = doc.getString("placeId")?.takeIf { it.isNotBlank() }
            recipients = if ((type == "RING_PHONE" || type == "CIRCLE_MSG") && targetOnly != null) allPeers.filter { it == targetOnly } else allPeers
        }
        try {
            val tokenRefs = mutableListOf<Pair<String, com.google.cloud.firestore.DocumentSnapshot>>()
            for (uid in recipients) {
                val devices = firestore.document("wfUsers/$uid").collection("devices").get().get().documents
                devices.forEach { d ->
                    val token = d.getString("token")?.trim()
                    if (d.getBoolean("unregistered") != true && !token.isNullOrBlank() && token.length >= 20) {
                        tokenRefs.add(token to d)
                    }
                }
            }

            var sentCount = 0
            if (tokenRefs.isNotEmpty()) {
                val tokens = tokenRefs.map { it.first }.distinct()
                // Recheck after token lookup in case arrival/cancellation won the race.
                if (timer && doc.reference.get().get(10,TimeUnit.SECONDS).updateTime != doc.updateTime) return
                val message = MulticastMessage.builder()
                    .addAllTokens(tokens)
                    .setAndroidConfig(
                        AndroidConfig.builder()
                            .setPriority(AndroidConfig.Priority.HIGH)
                            .setTtl(lifetime)
                            .build()
                    )
                    .putData("eventId", payload.eventId)
                    .putData("type", payload.type)
                    .putData("subject", payload.subjectUid)
                    .putData("subjectName", payload.subjectName)
                    .putData("placeLabel", payload.placeLabel)
                    .putData("title", payload.title)
                    .putData("body", payload.body)
                    .build()

                val response = FirebaseMessaging.getInstance().sendEachForMulticast(message)
                sentCount = response.successCount
                if (response.failureCount > 0) {
                    val codes = response.responses.filterNot { it.isSuccessful }
                        .groupingBy { it.exception?.messagingErrorCode?.name ?: it.exception?.errorCode?.name ?: "unknown" }
                        .eachCount()
                    log.warn("Push failures by FCM code: {}", codes)
                }

                // Only invalidate the exact version rejected by FCM, never a concurrent refresh.
                response.responses.forEachIndexed { index, result ->
                    if (result.exception?.messagingErrorCode == com.google.firebase.messaging.MessagingErrorCode.UNREGISTERED) {
                        tokenRefs.filter { it.first == tokens[index] }.forEach { (_, device) ->
                            runCatching {
                                device.reference.update(mapOf("unregistered" to true),
                                    com.google.cloud.firestore.Precondition.updatedAt(device.updateTime!!))
                                    .get(5,TimeUnit.SECONDS)
                            }.onFailure { log.warn("Device refresh marker skipped ({})", it.javaClass.simpleName) }
                        }
                    }
                }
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
