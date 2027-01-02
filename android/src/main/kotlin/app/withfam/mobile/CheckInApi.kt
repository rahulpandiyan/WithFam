package app.withfam.mobile

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.*
import java.io.IOException
import java.time.Instant
import java.util.*
import java.util.concurrent.*

data class Person(
    val id: String,
    val name: String,
    val sharesLocation: Boolean = false,
    val photo: Blob? = null,
    val phone: String? = null,
    val bubbleAllowed: Boolean = true,
    val bubbleUntil: Instant? = null,
) {
    fun isBubbleActive(nowMs: Long = System.currentTimeMillis()): Boolean =
        bubbleAllowed && bubbleUntil != null && bubbleUntil.toEpochMilli() > nowMs
}
data class Permission(val id: UUID, val viewer: String, val until: Instant?, val from: Instant, val battery: Boolean = false)
data class Family(
    val id: String?,
    val name: String?,
    val people: List<Person>,
    val grants: List<Permission>,
    val photo: Blob? = null,
    val myPhone: String? = null,
    val ownerUid: String? = null,
    val bubbleEnabled: Boolean = true,
    val myBubbleAllowed: Boolean = true,
    val myBubbleUntil: Instant? = null,
    val invitesPaused: Boolean = false,
) {
    val audience get() = grants.map { it.id }.toSet()
    fun isAdmin(uid: String?): Boolean = uid != null && ownerUid == uid
    fun canSelfBubble(): Boolean = bubbleEnabled && myBubbleAllowed
    fun isMyBubbleActive(nowMs: Long = System.currentTimeMillis()): Boolean =
        canSelfBubble() && myBubbleUntil != null && myBubbleUntil.toEpochMilli() > nowMs
}
data class Pin(val subject: String, val lat: Double, val lon: Double, val accuracy: Double, val time: Instant,
    val speed: Double? = null, val heading: Double? = null, val battery: Int? = null, val travel: Travel? = null, val charging: Boolean? = null)
data class CirclePlace(
    val id: String,
    val label: String,
    val lat: Double,
    val lon: Double,
    val radiusMeters: Double = 100.0,
    val createdBy: String,
    val createdByName: String,
) {
    fun toSavedPlace() = SavedPlace(
        id = id,
        label = label,
        lat = lat,
        lon = lon,
        entryRadiusMeters = radiusMeters,
        exitRadiusMeters = radiusMeters + 30.0,
        fastArrival = true,
    )
}
data class CircleEvent(
    val eventId: String,
    val circle: String,
    val subject: String,
    val subjectName: String,
    val type: String,
    val placeId: String,
    val placeLabel: String,
    val observedAt: Instant,
    val pushAccepted: Boolean=false,
)
internal fun freshLocation(pin: Pin?, now: Long): Pin? =
    pin?.takeIf { now - it.time.toEpochMilli() in -10000L until 900000L }

class GrantEnded : IOException()
class ApiFailure(val code: Int) : IOException()

private fun <T> Task<T>.resultOrThrow(): T = try {
    Tasks.await(this, 15, TimeUnit.SECONDS)
} catch (e: ExecutionException) {
    when ((e.cause as? FirebaseFirestoreException)?.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED -> throw ApiFailure(403)
        FirebaseFirestoreException.Code.UNAUTHENTICATED -> throw ApiFailure(401)
        else -> throw IOException(e.cause)
    }
} catch (e: TimeoutException) { throw IOException(e) }

internal fun locationRetryDelay(attempt: Long, denied: Boolean): Long =
    if (denied) 60_000L * (1L shl attempt.coerceIn(0L, 3L).toInt())
    else 5_000L * (attempt.coerceIn(0L, 11L) + 1L)

class CheckInApi {
    companion object {
        private val db by lazy {
            FirebaseFirestore.getInstance().apply {
                firestoreSettings = FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build()
            }
        }
        val auth get() = FirebaseAuth.getInstance()
    }
    private val uid get() = auth.currentUser?.takeIf { it.isEmailVerified }?.uid ?: throw ApiFailure(401)
    private val profile get() = db.document("wfUsers/$uid")
    private fun circle(id: String) = db.document("wfCircles/$id")
    private fun shareRef(owner: String, viewer: String) = db.document("wfUsers/$owner/shares/$viewer")
    private fun DocumentReference.read() = get(Source.SERVER).resultOrThrow()
    private val outgoing = ConcurrentHashMap<UUID, String>()

    private fun DocumentSnapshot.permission(viewer: String): Permission? {
        val id = getString("id") ?: return null
        val until = getDate("until")?.toInstant()
        if (until != null && !until.isAfter(Instant.now())) return null
        return Permission(UUID.fromString(id), viewer, until, getDate("from")?.toInstant() ?: return null, getBoolean("shareBattery") == true)
    }

    fun family(): Family {
        val cid = profile.read().getString("circle") ?: return Family(null,null,emptyList(),emptyList())
        val root = circle(cid)
        val circleDoc = root.read()
        val members = root.collection("members").get(Source.SERVER).resultOrThrow().documents
        val peers = members.filter { it.id != uid }
        val grants = mutableListOf<Permission>()
        val people = peers.map { peer ->
            val grant = shareRef(uid,peer.id).read().permission(peer.id)
            if (grant != null) {
                grants.add(grant)
                outgoing[grant.id] = peer.id
            }
            Person(
                id = peer.id,
                name = peer.getString("name").orEmpty(),
                sharesLocation = shareRef(peer.id,uid).read().permission(uid) != null,
                photo = peer.getBlob("photo"),
                phone = peer.getString("phone")?.takeIf { it.isNotBlank() },
                bubbleAllowed = peer.getBoolean("bubbleAllowed") ?: true,
                bubbleUntil = peer.getDate("bubbleUntil")?.toInstant(),
            )
        }
        val selfDoc = members.find { it.id == uid }
        return Family(
            id = cid,
            name = circleDoc.getString("name"),
            people = people,
            grants = grants,
            photo = selfDoc?.getBlob("photo"),
            myPhone = selfDoc?.getString("phone"),
            ownerUid = circleDoc.getString("owner"),
            bubbleEnabled = circleDoc.getBoolean("bubbleEnabled") ?: true,
            myBubbleAllowed = selfDoc?.getBoolean("bubbleAllowed") ?: true,
            myBubbleUntil = selfDoc?.getDate("bubbleUntil")?.toInstant(),
            invitesPaused = circleDoc.getBoolean("invitesPaused") ?: false,
        )
    }

    fun circleMeta(cid: String) = callbackFlow<DocumentSnapshot> {
        val listener = circle(cid).addSnapshotListener(MetadataChanges.INCLUDE) { snap, failure ->
            if (failure != null) close(failure)
            else if (snap != null && snap.exists() && !snap.metadata.hasPendingWrites()) trySend(snap)
        }
        awaitClose { listener.remove() }
    }.retryWhen { _, _ -> delay(15000); true }

    fun renameCircle(cid: String, newName: String) {
        val clean = newName.trim().take(48)
        require(clean.isNotEmpty())
        circle(cid).update("name", clean).resultOrThrow()
    }

    fun setCircleBubbleEnabled(cid: String, enabled: Boolean) {
        circle(cid).update("bubbleEnabled", enabled).resultOrThrow()
    }

    fun setInvitesPaused(cid: String, paused: Boolean) {
        circle(cid).update("invitesPaused", paused).resultOrThrow()
    }

    fun setMemberBubbleAllowed(cid: String, memberUid: String, allowed: Boolean) {
        circle(cid).collection("members").document(memberUid)
            .update("bubbleAllowed", allowed).resultOrThrow()
    }

    fun setMyBubble(cid: String, until: Instant?) {
        val ref = circle(cid).collection("members").document(uid)
        if (until == null) {
            ref.update("bubbleUntil", FieldValue.delete()).resultOrThrow()
        } else {
            ref.update("bubbleUntil", Date.from(until)).resultOrThrow()
        }
    }

    fun transferAdmin(cid: String, newOwnerUid: String) {
        circle(cid).update("owner", newOwnerUid).resultOrThrow()
    }

    fun removeMember(cid: String, memberUid: String) {
        val batch = db.batch()
        batch.delete(circle(cid).collection("members").document(memberUid))
        batch.delete(db.document("wfUsers/$memberUid"))
        batch.commit().resultOrThrow()
    }

    fun leaveCircle(cid: String, dissolveIfSolo: Boolean) {
        // Best-effort revoke outgoing shares first while still authorized under `same(owner, viewer)`.
        runCatching { pause() }
        val batch = db.batch()
        batch.delete(circle(cid).collection("members").document(uid))
        if (dissolveIfSolo) {
            batch.delete(circle(cid))
        }
        batch.delete(profile)
        batch.commit().resultOrThrow()
    }

    fun photo(cid: String, bytes: ByteArray?) {
        circle(cid).collection("members").document(uid)
            .update("photo",bytes?.let(Blob::fromBytes) ?: FieldValue.delete()).resultOrThrow()
    }

    fun battery(grant: Permission, enabled: Boolean) {
        val ref = shareRef(uid,grant.viewer)
        val point = ref.collection("points").document("latest")
        db.runTransaction { tx ->
            if (tx.get(ref).getString("id") != grant.id.toString()) return@runTransaction false
            val remove = !enabled && tx.get(point).contains("battery")
            tx.update(ref,"shareBattery",enabled)
            if (!enabled) {
                tx.delete(ref.collection("power").document("latest"))
                tx.delete(ref.collection("events").document("battery"))
            }
            if (remove) tx.update(point,"battery",FieldValue.delete())
            true
        }.resultOrThrow().also { if (!it) throw ApiFailure(409) }
    }

    // A cache snapshot cannot establish current permission. Fail closed on disconnect.
    private val refreshRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun retryUnavailableLocations() { refreshRequests.tryEmit(Unit) }

    private fun DocumentReference.live(wake: kotlinx.coroutines.flow.Flow<Unit> = emptyFlow()) = callbackFlow<DocumentSnapshot?> {
        val listener = addSnapshotListener(MetadataChanges.INCLUDE) { snap, failure ->
            if (failure != null) close(failure)
            else if (snap?.metadata?.hasPendingWrites() != true)
                trySend(snap?.takeUnless { it.metadata.isFromCache })
        }
        awaitClose { listener.remove() }
    }.retryWhen { cause, attempt ->
        emit(null)
        // Firestore terminates a listener when the latest fix is outside its read window.
        // Keep the parent grant listener alive and never substitute cached coordinates.
        val denied = (cause as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
        if (denied) {
            withTimeoutOrNull(locationRetryDelay(attempt, true)) { merge(refreshRequests, wake).first() }
        } else delay(locationRetryDelay(attempt, false))
        true
    }

    fun roster(cid: String) = callbackFlow<QuerySnapshot> {
        val listener = circle(cid).collection("members").addSnapshotListener(MetadataChanges.INCLUDE) { snap, failure ->
            if (failure != null) close(failure)
            else if (snap != null && !snap.metadata.hasPendingWrites()) trySend(snap)
        }
        awaitClose { listener.remove() }
    }.retryWhen { _, _ -> delay(15000); true }

    fun places(cid: String) = callbackFlow<List<CirclePlace>?> {
        val listener = circle(cid).collection("places").addSnapshotListener(MetadataChanges.INCLUDE) { snap, failure ->
            if (failure != null) {
                if (failure.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                    trySend(null)
                    close()
                } else {
                    close(failure)
                }
            } else if (snap != null && !snap.metadata.hasPendingWrites() && !snap.metadata.isFromCache) {
                val list = snap.documents.mapNotNull { doc ->
                    val label = doc.getString("label")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    val lat = doc.getDouble("lat") ?: return@mapNotNull null
                    val lon = doc.getDouble("lon") ?: return@mapNotNull null
                    val radius = doc.getDouble("radius") ?: 100.0
                    val createdBy = doc.getString("createdBy").orEmpty()
                    val createdByName = doc.getString("createdByName").orEmpty().ifBlank { "Family member" }
                    CirclePlace(doc.id, label, lat, lon, radius, createdBy, createdByName)
                }.sortedBy { it.label.lowercase(Locale.getDefault()) }
                trySend(list)
            }
        }
        awaitClose { listener.remove() }
    }.retryWhen { cause, _ ->
        if ((cause as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) false
        else { delay(15000); true }
    }

    fun addPlace(cid: String, label: String, lat: Double, lon: Double, radiusMeters: Double = 100.0): CirclePlace {
        val me = uid
        val myName = auth.currentUser?.displayName.orEmpty().trim().take(32).ifBlank { "Family member" }
        val cleanLabel = label.trim()
        val clampedRadius = radiusMeters.coerceIn(50.0, 500.0)
        val ref = circle(cid).collection("places").document()
        ref.set(
            mapOf(
                "label" to cleanLabel,
                "lat" to lat,
                "lon" to lon,
                "radius" to clampedRadius,
                "createdBy" to me,
                "createdByName" to myName,
                "created" to FieldValue.serverTimestamp(),
            )
        ).resultOrThrow()
        return CirclePlace(ref.id, cleanLabel, lat, lon, clampedRadius, me, myName)
    }

    fun deletePlace(cid: String, placeId: String) {
        circle(cid).collection("places").document(placeId).delete().resultOrThrow()
    }

    fun currentCircleId(): String? = profile.read().getString("circle")

    fun currentPlaces(cid: String): List<CirclePlace> =
        circle(cid).collection("places").get(Source.SERVER).resultOrThrow().documents.mapNotNull { doc ->
            val label = doc.getString("label")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val lat = doc.getDouble("lat") ?: return@mapNotNull null
            val lon = doc.getDouble("lon") ?: return@mapNotNull null
            val radius = doc.getDouble("radius") ?: 100.0
            val createdBy = doc.getString("createdBy").orEmpty()
            val createdByName = doc.getString("createdByName").orEmpty().ifBlank { "Family member" }
            CirclePlace(doc.id, label, lat, lon, radius, createdBy, createdByName)
        }

    fun syncDeviceToken(owner: String, deviceId: String) {
        if (uid != owner) return
        val ref = db.document("wfUsers/$owner/devices/$deviceId")
        val messaging = com.google.firebase.messaging.FirebaseMessaging.getInstance()
        val saved = ref.read()
        var token = messaging.token.resultOrThrow()
        if (saved.getString("token") == token && saved.getBoolean("unregistered") == true) {
            messaging.deleteToken().resultOrThrow()
            token = messaging.token.resultOrThrow()
            if (token == saved.getString("token")) throw IOException()
        }
        if (uid != owner || token.length !in 20..4096) return
        val updated = saved.getDate("updated")?.time ?: 0L
        if (saved.getString("token") == token && System.currentTimeMillis()-updated in 0..86400000L) return
        ref.set(mapOf("token" to token, "platform" to "android",
            "updated" to FieldValue.serverTimestamp())).resultOrThrow()
    }

    private fun timerRef() = db.document("wfTimers/$uid/events/current")

    internal fun timerUpdates() = callbackFlow<ArrivalTimer?> {
        val reg = timerRef().addSnapshotListener { doc, error ->
            if (error != null) close(error)
            else if (doc != null && !doc.metadata.hasPendingWrites()) {
                val due = doc.getTimestamp("due")?.toDate()?.time
                trySend(if (due == null) null else ArrivalTimer(doc.getString("eventId").orEmpty(),
                    doc.getString("placeId").orEmpty(), due))
            }
        }
        awaitClose { reg.remove() }
    }

    // A reminder belongs to the viewer. Never create a timer or change a grant on the member's phone.
    internal fun unconfirmedArrival(admin: String, cid: String, subject: String, placeId: String,
                                    since: Long): Pair<Person, CirclePlace>? {
        if (uid != admin || currentCircleId() != cid) return null
        val root = circle(cid)
        if (root.read().getString("owner") != admin) return null
        val member = root.collection("members").document(subject).read()
        val name = member.getString("name") ?: return null
        if (member.getDate("bubbleUntil")?.after(Date()) == true) return null
        val share = shareRef(subject, admin)
        val grant = share.read().permission(admin) ?: return null
        if (grant.from.toEpochMilli() > since) return null
        val place = currentPlaces(cid).find { it.id == placeId } ?: return null
        val events = root.collection("events").whereGreaterThanOrEqualTo("observedAt", Date(since))
            .get(Source.SERVER).resultOrThrow().documents
        if (events.any { it.getString("subject") == subject && it.getString("placeId") == placeId &&
                it.getString("type") == "ARRIVED" }) return null
        val point = try { share.collection("points").document("latest").read() }
            catch (e: ApiFailure) { if (e.code == 403) null else throw e }
        if (point != null && point.getString("id") == grant.id.toString()) {
            val lat = point.getDouble("lat")
            val lon = point.getDouble("lon")
            val time = point.getDate("time")?.time ?: 0L
            if (lat != null && lon != null && time >= since &&
                ArrivalEngine.haversineMeters(lat, lon, place.lat, place.lon) <= place.radiusMeters) return null
        }
        if (uid != admin || share.read().permission(admin)?.id != grant.id) return null
        return Person(subject, name) to place
    }

    fun startTimer(cid: String, place: String, due: Long, owner: String): Boolean {
        val me = uid
        val ref = timerRef()
        if (owner != me) throw ApiFailure(401)
        val id = UUID.randomUUID().toString()
        return db.runTransaction { tx ->
            if (tx.get(ref).exists()) return@runTransaction false
            tx.set(ref,mapOf("eventId" to id, "subject" to me, "circle" to cid, "type" to "OVERDUE",
                "placeId" to place,"due" to Date(due),"created" to FieldValue.serverTimestamp(),"dispatched" to false))
            true
        }.resultOrThrow()
    }

    fun closeTimer(id: String? = null, arrival: PlaceEvent? = null) {
        val ref = timerRef()
        db.runTransaction { tx ->
            val doc = tx.get(ref)
            if (doc.exists() && (id == null || doc.getString("eventId") == id) &&
                (arrival == null || (doc.getString("placeId") == arrival.placeId &&
                    (doc.getTimestamp("created")?.toDate()?.time ?: Long.MAX_VALUE) <= arrival.observedEpochMillis))) {
                tx.delete(ref)
            }
            true
        }.resultOrThrow()
    }

    fun publishEvent(cid: String, event: PlaceEvent) {
        val me = uid
        val myName = auth.currentUser?.displayName.orEmpty().trim().take(32).ifBlank { "Family member" }
        // Include subject uid + second-level timestamp so restarts never collide on c1/c2 cycle numbers.
        val docId = "${me.take(10)}_${event.observedEpochMillis / 1000}_${event.type.name}_${event.placeId.take(16)}"
            .replace(Regex("[^A-Za-z0-9_:-]"), "_")
            .take(140)
        circle(cid).collection("events").document(docId).set(
            mapOf(
                "eventId" to docId,
                "circle" to cid,
                "subject" to me,
                "subjectName" to myName,
                "type" to event.type.name,
                "placeId" to event.placeId.take(80),
                "placeLabel" to event.placeLabel.take(96),
                "observedAt" to Date(event.observedEpochMillis),
                "created" to FieldValue.serverTimestamp(),
                "dispatched" to false,
            )
        ).resultOrThrow()
    }

    suspend fun rideEvent(cid: String,type: String,id: String,owner: String) {
        require(type in setOf("RIDE_CHECK","RIDE_REPLY") && owner==uid)
        val payload=mapOf("eventId" to id,"circle" to cid,"subject" to owner,
            "subjectName" to auth.currentUser?.displayName.orEmpty().trim().take(32).ifBlank { "Family member" },
            "type" to type,"placeId" to "","placeLabel" to "","observedAt" to Date(),
            "created" to FieldValue.serverTimestamp(),"dispatched" to false)
        val result=circle(cid).collection("events").document(id).set(payload)
        withContext(Dispatchers.IO) { result.resultOrThrow() }
    }

    fun publishManualEvent(cid: String, type: String, placeLabel: String) {
        val me = uid
        val myName = auth.currentUser?.displayName.orEmpty().trim().take(32).ifBlank { "Family member" }
        val docId = "${type.lowercase()}_${UUID.randomUUID().toString().take(12)}"
        circle(cid).collection("events").document(docId).set(
            mapOf(
                "eventId" to docId,
                "circle" to cid,
                "subject" to me,
                "subjectName" to myName,
                "type" to type,
                "placeId" to "",
                "placeLabel" to placeLabel.take(96),
                "observedAt" to Date(),
                "created" to FieldValue.serverTimestamp(),
                "dispatched" to false,
            )
        ).resultOrThrow()
    }

    fun ackAlert(cid: String, eventId: String, status: String = "CHECKING") {
        val me = uid
        val myName = auth.currentUser?.displayName.orEmpty().trim().take(32).ifBlank { "Family member" }
        val cleanStatus = if (status == "CALLED") "CALLED" else "CHECKING"
        circle(cid).collection("events").document(eventId)
            .collection("acks").document(me)
            .set(
                mapOf(
                    "uid" to me,
                    "name" to myName,
                    "status" to cleanStatus,
                    "at" to FieldValue.serverTimestamp(),
                )
            ).resultOrThrow()
    }

    fun observeAlertAcks(cid: String, eventId: String) = callbackFlow<List<AlertAck>> {
        val listener = circle(cid).collection("events").document(eventId)
            .collection("acks")
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap, failure ->
                if (failure != null) {
                    if (failure.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) close()
                    else close(failure)
                } else if (snap != null && !snap.metadata.hasPendingWrites()) {
                    val acks = snap.documents.mapNotNull { d ->
                        val ackUid = d.getString("uid") ?: return@mapNotNull null
                        AlertAck(
                            eventId = eventId,
                            uid = ackUid,
                            name = d.getString("name").orEmpty().ifBlank { "Family member" },
                            status = d.getString("status").orEmpty().ifBlank { "CHECKING" },
                            at = d.getDate("at")?.toInstant() ?: Instant.now(),
                        )
                    }.sortedBy { it.at }
                    trySend(acks)
                }
            }
        awaitClose { listener.remove() }
    }.retryWhen { cause, _ ->
        if ((cause as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) false
        else { delay(15000); true }
    }

    fun events(cid: String) = callbackFlow<List<CircleEvent>> {
        val listener = circle(cid).collection("events")
            .orderBy("observedAt", Query.Direction.DESCENDING)
            .limit(100)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap, failure ->
                if (failure != null) {
                    if (failure.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) close()
                    else close(failure)
                } else if (snap != null && !snap.metadata.hasPendingWrites() && !snap.metadata.isFromCache) {
                    val items = snap.documents.mapNotNull { d ->
                        val id = d.getString("eventId") ?: return@mapNotNull null
                        val subject = d.getString("subject") ?: return@mapNotNull null
                        val type = d.getString("type") ?: return@mapNotNull null
                        val observed = d.getDate("observedAt")?.toInstant() ?: return@mapNotNull null
                        CircleEvent(
                            eventId = id,
                            circle = d.getString("circle") ?: cid,
                            subject = subject,
                            subjectName = d.getString("subjectName").orEmpty().ifBlank { "Family member" },
                            type = type,
                            placeId = d.getString("placeId").orEmpty(),
                            placeLabel = d.getString("placeLabel").orEmpty(),
                            observedAt = observed,
                            pushAccepted = d.getBoolean("dispatched")==true && (d.getLong("deliveredTokens") ?: 0)>0,
                        )
                    }
                    trySend(items)
                }
            }
        awaitClose { listener.remove() }
    }.retryWhen { cause, _ ->
        if ((cause as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) false
        else { delay(15000); true }
    }

    suspend fun observe(peer: String, inbound: Boolean, onGrant: (Permission?) -> Unit, onPin: (Pin?) -> Unit) {
        val me = uid
        val ref = if (inbound) shareRef(peer,me) else shareRef(me,peer)
        ref.live().collectLatest { snapshot ->
            val grant = snapshot?.permission(if (inbound) me else peer)
            if (snapshot == null && !inbound) return@collectLatest
            onGrant(grant)
            if (grant == null) return@collectLatest
            val remaining = grant.until?.let { it.toEpochMilli() - System.currentTimeMillis() } ?: Long.MAX_VALUE
            withTimeoutOrNull(remaining) {
                if (!inbound) awaitCancellation()
                val wake = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
                var powerSeen = false
                val power = if (grant.battery) ref.collection("power").document("latest").live()
                    .onEach { update ->
                        if (update != null) {
                            if (powerSeen && update.getString("id") == grant.id.toString()) wake.tryEmit(Unit)
                            powerSeen = true
                        }
                    }.onStart { emit(null) }
                    else flowOf(null)
                val points = ref.collection("points").document("latest").live(wake)
                points.combine(power) { p, status ->
                    val time = p?.getDate("time")?.toInstant()
                    val pin = if (p == null || time == null || p.getString("id") != grant.id.toString()) null
                        else Pin(peer,p.getDouble("lat")!!,p.getDouble("lon")!!,p.getDouble("accuracy")!!,
                            time,p.getDouble("speed"),p.getDouble("heading"),
                            travel = Travel.entries.firstOrNull { it.name==p.getString("travel") })
                    val reading = status?.powerFor(grant.id)
                    freshLocation(pin, System.currentTimeMillis())?.copy(
                        battery = if (grant.battery) reading?.percent ?: p?.getLong("battery")?.toInt() else null,
                        charging = reading?.charging)
                }.collect { onPin(it) }
            }
            onGrant(null)
        }
    }

    private fun DocumentSnapshot.powerFor(id: UUID): SharedPower? {
        if (getString("id")!=id.toString()) return null
        return SharedPower(getLong("percent")?.toInt() ?: return null,getBoolean("charging") ?: return null)
    }

    internal fun sendPower(id: UUID, value: SharedPower) {
        val viewer=outgoing[id] ?: family().grants.find { it.id==id }?.viewer ?: return
        val ref=shareRef(uid,viewer)
        val state=ref.collection("power").document("latest")
        val alert=ref.collection("events").document("battery")
        val eventId=UUID.randomUUID().toString()
        db.runTransaction { tx ->
            val grant=tx.get(ref).permission(viewer)
            if (grant?.id!=id || !grant.battery) return@runTransaction false
            val previous=tx.get(state).powerFor(id)
            if (previous==value) return@runTransaction false
            tx.set(state,mapOf("id" to id.toString(),"percent" to value.percent,
                "charging" to value.charging,"updated" to FieldValue.serverTimestamp()))
            value.alertAfter(previous)?.let { type ->
                tx.set(alert,mapOf("eventId" to eventId,"id" to id.toString(),"type" to type,
                    "created" to FieldValue.serverTimestamp(),"dispatched" to false))
            }
            true
        }.resultOrThrow()
    }

    fun upload(id: UUID, point: android.location.Location, battery: Int, travel: Travel? = null, travelSpeed: Double? = point.measuredSpeed()) {
        val viewer = outgoing[id] ?: family().grants.find { it.id == id }?.viewer ?: throw ApiFailure(403)
        val owner = uid
        val ref = shareRef(owner, viewer)
        val fix = mutableMapOf<String,Any>("id" to id.toString(), "lat" to point.latitude, "lon" to point.longitude,
            "accuracy" to point.accuracy.toDouble(), "time" to Date(point.time), "received" to FieldValue.serverTimestamp())
        val speed = travelSpeed
        if (speed != null) fix["speed"] = speed
        if (speed!=null && travel!=null) fix["travel"]=travel.name
        point.measuredHeading()?.let { fix["heading"] = it }
        db.runTransaction { tx ->
            val grant = tx.get(ref).permission(viewer)
            if (grant?.id != id) false
            else {
                if (point.time < grant.from.toEpochMilli()) return@runTransaction true
                val latest = tx.get(ref.collection("points").document("latest"))
                if (latest.getString("id") == id.toString() &&
                    (latest.getDate("time")?.time ?: 0) >= point.time) return@runTransaction true
                val payload = if (grant.battery && battery in 0..100) fix + ("battery" to battery) else fix
                tx.set(ref.collection("points").document("latest"),payload)
                true
            }
        }.resultOrThrow().also { if (!it) throw GrantEnded() }
    }

    fun updatePhone(cid: String, phone: String) {
        val clean = phone.trim().take(20)
        circle(cid).collection("members").document(uid)
            .update("phone", if (clean.isNotEmpty()) clean else FieldValue.delete()).resultOrThrow()
    }

    private fun enroll(batch: WriteBatch, cid: String, code: String, phone: String? = null) {
        batch.set(profile,mapOf("circle" to cid,"code" to code))
        val doc = mutableMapOf<String, Any>(
            "name" to auth.currentUser?.displayName.orEmpty().take(32).ifBlank { "Family member" }
        )
        phone?.trim()?.take(20)?.takeIf { it.isNotEmpty() }?.let { doc["phone"] = it }
        batch.set(circle(cid).collection("members").document(uid), doc)
        batch.commit().resultOrThrow()
    }

    fun create(name: String, phone: String? = null) {
        val root = db.collection("wfCircles").document()
        enroll(db.batch().set(root,mapOf("name" to name,"owner" to uid)), root.id,"", phone)
    }
    fun invite(id: String, circleName: String? = null, creatorName: String? = null): String {
        repeat(3) {
            val code = InviteCodes.generateShortCode()
            val payload = mutableMapOf<String, Any>(
                "circle" to id,
                "created" to FieldValue.serverTimestamp(),
                "used" to "",
                "createdBy" to uid,
            )
            circleName?.trim()?.take(48)?.takeIf { it.isNotEmpty() }?.let { payload["circleName"] = it }
            creatorName?.trim()?.take(32)?.takeIf { it.isNotEmpty() }?.let { payload["createdByName"] = it }
            try {
                db.document("wfInvites/$code")
                    .set(payload)
                    .resultOrThrow()
                return code
            } catch (e: ApiFailure) {
                if (e.code != 403) throw e
            }
        }
        throw ApiFailure(409)
    }

    fun previewInvite(code: String): InvitePreview? {
        val normalized = InviteCodes.normalizeInput(code) ?: throw ApiFailure(400)
        val snap = db.document("wfInvites/$normalized").read()
        if (!snap.exists()) return null
        val createdMs = snap.getDate("created")?.time ?: 0L
        val expiresMs = if (createdMs > 0L) createdMs + 7L * 24L * 3_600_000L else 0L
        return InvitePreview(
            code = normalized,
            circleName = snap.getString("circleName")?.takeIf { it.isNotBlank() } ?: "WithFam circle",
            createdByName = snap.getString("createdByName")?.takeIf { it.isNotBlank() },
            createdAtMs = createdMs,
            expiresAtMs = expiresMs,
        )
    }

    fun revokeInvite(code: String) {
        val normalized = InviteCodes.normalizeInput(code) ?: return
        db.document("wfInvites/$normalized").delete().resultOrThrow()
    }

    fun createGuestTripLink(label: String, lat: Double?, lon: Double?, durationMinutes: Int): GuestTripLink {
        val me = uid
        val myName = auth.currentUser?.displayName.orEmpty().trim().take(32).ifBlank { "Family member" }
        val token = GuestTripLinkStore.generateToken()
        val nowMs = System.currentTimeMillis()
        val safeMins = durationMinutes.coerceIn(15, 720)
        val expiresMs = nowMs + safeMins * 60_000L
        val cleanLabel = label.trim().take(64).ifBlank { "Live trip" }
        val payload = mutableMapOf<String, Any>(
            "owner" to me,
            "ownerName" to myName,
            "label" to cleanLabel,
            "expiresAt" to Date(expiresMs),
            "created" to FieldValue.serverTimestamp(),
            "revoked" to false,
        )
        if (lat != null && lon != null) {
            payload["lat"] = lat
            payload["lon"] = lon
        }
        db.document("wfGuestLinks/$token").set(payload).resultOrThrow()
        return GuestTripLink(token, cleanLabel, expiresMs, nowMs)
    }

    fun updateGuestTripLinkLocation(token: String, lat: Double, lon: Double) {
        if (token.isBlank()) return
        db.document("wfGuestLinks/$token").update(mapOf("lat" to lat, "lon" to lon)).resultOrThrow()
    }

    fun revokeGuestTripLink(token: String) {
        if (token.isBlank()) return
        db.document("wfGuestLinks/$token").update("revoked", true).resultOrThrow()
    }

    fun sendRingPhone(cid: String, targetUid: String) {
        val me = uid
        val myName = auth.currentUser?.displayName.orEmpty().trim().take(32).ifBlank { "Family member" }
        val docId = "ring_${me.take(8)}_${System.currentTimeMillis() / 1000}"
        circle(cid).collection("events").document(docId).set(
            mapOf(
                "eventId" to docId,
                "circle" to cid,
                "subject" to me,
                "subjectName" to myName,
                "type" to "RING_PHONE",
                "placeId" to targetUid.take(80),
                "placeLabel" to targetUid.take(96),
                "observedAt" to FieldValue.serverTimestamp(),
                "created" to FieldValue.serverTimestamp(),
                "dispatched" to false,
            )
        ).resultOrThrow()
    }

    fun sendOnMyWayHome(cid: String, label: String = "Home") {
        val me = uid
        val myName = auth.currentUser?.displayName.orEmpty().trim().take(32).ifBlank { "Family member" }
        val docId = "omw_${me.take(8)}_${System.currentTimeMillis() / 1000}"
        circle(cid).collection("events").document(docId).set(
            mapOf(
                "eventId" to docId,
                "circle" to cid,
                "subject" to me,
                "subjectName" to myName,
                "type" to "ON_MY_WAY",
                "placeId" to "",
                "placeLabel" to label.trim().take(96),
                "observedAt" to FieldValue.serverTimestamp(),
                "created" to FieldValue.serverTimestamp(),
                "dispatched" to false,
            )
        ).resultOrThrow()
    }

    fun sendCircleMessage(cid: String, targetUid: String, text: String) {
        val clean = text.trim().take(96)
        if (clean.isEmpty()) return
        val me = uid
        val myName = auth.currentUser?.displayName.orEmpty().trim().take(32).ifBlank { "Family member" }
        val docId = "msg_${me.take(8)}_${System.currentTimeMillis()}"
        circle(cid).collection("events").document(docId).set(
            mapOf(
                "eventId" to docId,
                "circle" to cid,
                "subject" to me,
                "subjectName" to myName,
                "type" to "CIRCLE_MSG",
                "placeId" to targetUid.take(80),
                "placeLabel" to clean,
                "observedAt" to FieldValue.serverTimestamp(),
                "created" to FieldValue.serverTimestamp(),
                "dispatched" to false,
            )
        ).resultOrThrow()
    }

    fun publishDailyOk(cid: String, note: String = "") {
        val me = uid
        val myName = auth.currentUser?.displayName.orEmpty().trim().take(32).ifBlank { "Family member" }
        val dayKey = java.time.LocalDate.now().toString()
        val docId = "daily_${me.take(12)}_$dayKey"
        circle(cid).collection("events").document(docId).set(
            mapOf(
                "eventId" to docId,
                "circle" to cid,
                "subject" to me,
                "subjectName" to myName,
                "type" to "DAILY_OK",
                "placeId" to "",
                "placeLabel" to note.trim().take(96),
                "observedAt" to FieldValue.serverTimestamp(),
                "created" to FieldValue.serverTimestamp(),
                "dispatched" to false,
            )
        ).resultOrThrow()
    }
    fun join(code: String, phone: String? = null) {
        val normalized = InviteCodes.normalizeInput(code) ?: throw ApiFailure(400)
        val ref = db.document("wfInvites/$normalized")
        try {
            val cid = ref.read().getString("circle") ?: throw ApiFailure(400)
            enroll(db.batch().update(ref, "used", uid), cid, normalized, phone)
        } catch (e: ApiFailure) { throw ApiFailure(400) }
    }
    fun share(person: Person, continuous: Boolean, shareBattery: Boolean = true): Permission {
        val ref = shareRef(uid,person.id)
        val expiry = if (continuous) null else Date(System.currentTimeMillis()+3540000)
        // Battery sharing defaults ON for trusted family grants (controlled at the circle level).
        ref.set(mapOf("id" to UUID.randomUUID().toString(),"from" to FieldValue.serverTimestamp(),
            "ongoing" to continuous,"until" to expiry,"shareBattery" to shareBattery)).resultOrThrow()
        return ref.read().permission(person.id) ?: throw ApiFailure(409)
    }
    private fun remove(grants: List<Permission>) {
        val batch = db.batch()
        for (g in grants) {
            val ref = shareRef(uid,g.viewer)
            batch.delete(ref.collection("power").document("latest"))
            batch.delete(ref.collection("events").document("battery"))
            batch.delete(ref.collection("points").document("latest"))
            batch.delete(ref)
        }
        if (grants.isNotEmpty()) batch.commit().resultOrThrow()
    }
    fun revokeGrants(grants: List<Permission>) = remove(grants)
    fun revoke(id: UUID) = remove(family().grants.filter { it.id == id })
    fun pause() = remove(family().grants)
}
