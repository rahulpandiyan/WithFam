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
        ): PushPayload {
            val cleanName = subjectName.trim().ifBlank { "Family member" }.take(32)
            val cleanPlace = placeLabel.trim().take(32)
            val title = when (type) {
                "ARRIVED" -> "$cleanName arrived at ${cleanPlace.ifBlank { "saved place" }}"
                "DEPARTED" -> "$cleanName left ${cleanPlace.ifBlank { "saved place" }}"
                "TRIP_START" -> "$cleanName started a trip"
                "RIDE_CHECK" -> "Check on $cleanName"
                "RIDE_REPLY" -> "$cleanName responded"
                "SOS" -> "SOS from $cleanName"
                else -> "Update from $cleanName"
            }
            val body = when (type) {
                "ARRIVED" -> "Checked in at ${cleanPlace.ifBlank { "a saved place" }}."
                "DEPARTED" -> "Checked out of ${cleanPlace.ifBlank { "a saved place" }}."
                "TRIP_START" -> if (cleanPlace.isNotBlank()) "Heading to $cleanPlace." else "On the move."
                "RIDE_CHECK" -> "No reply after a possible impact. Please call. A crash is unconfirmed."
                "RIDE_REPLY" -> "They responded to the ride check. Contact them for details."
                "SOS" -> if (cleanPlace.isNotBlank()) "Manual SOS near $cleanPlace. Call or check in now."
                else "Manual SOS triggered. Call or check in now."
                else -> "Open WithFam to view details."
            }
            val (channelId, soundName) = when (type) {
                "ARRIVED" -> "place_arrived_v4" to "wf_arrived"
                "DEPARTED" -> "place_departed_v4" to "wf_departed"
                "TRIP_START" -> "drive_start_v4" to "wf_drive_start"
                "RIDE_CHECK", "SOS" -> "sos_alerts_v4" to "wf_alert"
                else -> "place_arrived_v4" to "wf_arrived"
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
    private var db: Firestore? = null

    fun isActive(): Boolean = active.get()
    fun isEnabled(): Boolean = enabled

    @PostConstruct
    fun start() {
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
        try {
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
                    if (err != null) {
                        active.set(false)
                        log.warn("FCM events listener interrupted ({})",err.status?.code)
                        if (!stopping.get()) worker.schedule({ if (!stopping.get()) start() },15,TimeUnit.SECONDS)
                        return@addSnapshotListener
                    }
                    active.set(true)
                    snap?.documentChanges?.forEach { change ->
                        if (change.type == com.google.cloud.firestore.DocumentChange.Type.ADDED &&
                            pushLifetime(change.document.getTimestamp("created")?.toDate()?.time ?: 0L,System.currentTimeMillis()) > 0) {
                            val ref = change.document.reference
                            if (queued.add(ref.path)) worker.execute { deliver(firestore,ref,0) }
                        }
                    }
                }
            log.info("FCM push relay active — watching Firestore circle events for wake-up pushes.")
        } catch (e: Exception) {
            log.error("Failed to start FCM push relay: {}", e.message)
        }
    }

    private fun deliver(firestore: Firestore, ref: com.google.cloud.firestore.DocumentReference, attempt: Int) {
        if (stopping.get()) return
        try {
            dispatchIfNeeded(firestore,ref.get().get())
        } catch (_: Exception) {
            if (attempt < 5 && !stopping.get()) {
                worker.schedule({ deliver(firestore,ref,attempt+1) }, 3L shl attempt,TimeUnit.SECONDS)
                return
            }
            log.warn("Push dispatch exhausted retries")
        }
        queued.remove(ref.path)
    }

    private fun dispatchIfNeeded(firestore: Firestore, doc: com.google.cloud.firestore.DocumentSnapshot) {
        val created = doc.getTimestamp("created")?.toDate()?.time ?: return
        val lifetime = pushLifetime(created,System.currentTimeMillis())
        if (lifetime == 0L) return // Never replay stale alerts when the relay restarts.
        if (doc.getBoolean("dispatched") == true) return
        val circleId = doc.getString("circle")?.takeIf { it.isNotBlank() } ?: return
        val subjectUid = doc.getString("subject")?.takeIf { it.isNotBlank() } ?: return
        val type = doc.getString("type")?.takeIf { it in setOf("ARRIVED", "DEPARTED", "TRIP_START", "SOS", "RIDE_CHECK", "RIDE_REPLY") } ?: return
        val eventId = doc.getString("eventId") ?: doc.id
        val subjectName = doc.getString("subjectName").orEmpty()
        val placeLabel = doc.getString("placeLabel").orEmpty()
        val payload = PushPayload.from(eventId, type, subjectName, placeLabel, subjectUid)

        try {
            val members = firestore.document("wfCircles/$circleId").collection("members").get().get().documents
            val recipientUids = members.map { it.id }.filter { it != subjectUid }
            val tokenRefs = mutableListOf<Pair<String, com.google.cloud.firestore.DocumentReference>>()
            for (uid in recipientUids) {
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
                )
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
