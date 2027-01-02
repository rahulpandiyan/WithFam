package app.withfam.mobile

import android.app.Application
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.util.UUID

class FamilyModel(app: Application) : AndroidViewModel(app) {
    private val store = EncryptedCheckInQueueStore(app)
    private val prefs = store.preferences
    private val controller = CheckInController(store)
    private val api = CheckInApi()
    var name by mutableStateOf(CheckInApi.auth.currentUser?.takeIf { it.isEmailVerified }?.let { it.displayName ?: "Family member" })
        private set
    var family by mutableStateOf<Family?>(if (name != null) loadCachedFamily() else null)
        private set

    private fun saveCachedFamily(f: Family) {
        val id = f.id ?: run { prefs.edit().remove("cached_family").apply(); return }
        runCatching {
            val peopleArr = org.json.JSONArray()
            f.people.forEach { p ->
            peopleArr.put(
                org.json.JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("phone", p.phone.orEmpty())
                    .put("bubbleAllowed", p.bubbleAllowed)
                    .put("bubbleUntil", p.bubbleUntil?.toEpochMilli() ?: 0L)
            )
            }
            val obj = org.json.JSONObject()
                .put("id", id)
                .put("name", f.name.orEmpty())
                .put("myPhone", f.myPhone.orEmpty())
                .put("ownerUid", f.ownerUid.orEmpty())
                .put("bubbleEnabled", f.bubbleEnabled)
                .put("myBubbleAllowed", f.myBubbleAllowed)
                .put("myBubbleUntil", f.myBubbleUntil?.toEpochMilli() ?: 0L)
                .put("people", peopleArr)
            prefs.edit().putString("cached_family", obj.toString()).apply()
        }
    }

    private fun loadCachedFamily(): Family? = runCatching {
        val raw = prefs.getString("cached_family", null) ?: return@runCatching null
        val obj = org.json.JSONObject(raw)
        val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return@runCatching null
        val peopleArr = obj.optJSONArray("people") ?: org.json.JSONArray()
        val people = (0 until peopleArr.length()).mapNotNull { i ->
            val p = peopleArr.optJSONObject(i) ?: return@mapNotNull null
            val pid = p.optString("id").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            Person(
                id = pid,
                name = p.optString("name"),
                sharesLocation = false,
                phone = p.optString("phone").takeIf { it.isNotBlank() },
                bubbleAllowed = p.optBoolean("bubbleAllowed", true),
                bubbleUntil = p.optLong("bubbleUntil", 0L).takeIf { it > 0L }?.let(Instant::ofEpochMilli),
            )
        }
        Family(
            id = id,
            name = obj.optString("name").takeIf { it.isNotBlank() },
            people = people,
            grants = emptyList(),
            myPhone = obj.optString("myPhone").takeIf { it.isNotBlank() },
            ownerUid = obj.optString("ownerUid").takeIf { it.isNotBlank() },
            bubbleEnabled = obj.optBoolean("bubbleEnabled", true),
            myBubbleAllowed = obj.optBoolean("myBubbleAllowed", true),
            myBubbleUntil = obj.optLong("myBubbleUntil", 0L).takeIf { it > 0L }?.let(Instant::ofEpochMilli),
        )
    }.getOrNull()
    var pins by mutableStateOf(emptyList<Pin>())
        private set
    var places by mutableStateOf(emptyList<CirclePlace>())
        private set
    var events by mutableStateOf(emptyList<CircleEvent>())
        private set
    var alertAcks by mutableStateOf<Map<String, List<AlertAck>>>(emptyMap())
        private set
    private val observedAckIds = mutableSetOf<String>()
    var arrivalPatterns by mutableStateOf(emptyList<ArrivalPattern>())
        private set
    var lateArrivalAlerts by mutableStateOf(emptyList<LateArrivalAlert>())
        private set
    var placesRuleBlocked by mutableStateOf(false)
        private set
    private var initialEventsLoaded = false
    val currentUid: String?
        get() = CheckInApi.auth.currentUser?.uid
    var invite by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var notice by mutableStateOf<String?>(null)
        private set
    var health by mutableStateOf("Waiting for your location")
    var stop by mutableStateOf(prefs.getString("stop", null))
        private set

    private suspend fun <T> io(block: () -> T) = withContext(Dispatchers.IO) { block() }

    val circleSharingPaused: Boolean
        get() = prefs.getBoolean("circle_sharing_paused", false)
    val circleBatteryEnabled: Boolean
        get() = prefs.getBoolean("circle_share_battery", true)

    private fun sync(action: suspend () -> Unit = {}) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                action()
                if (name == null) return@launch
                stop = prefs.getString("stop", null)
                applyStop()
                var current = io { api.family() }
                if (current.id != null && current.people.isNotEmpty() && !circleSharingPaused && stop == null &&
                    getApplication<Application>().sharingReady()
                ) {
                    val missing = current.people.filter { p -> current.grants.none { it.viewer == p.id } }
                    val batteryOn = circleBatteryEnabled
                    if (missing.isNotEmpty()) {
                        for (person in missing) {
                            runCatching { io { api.share(person, true, batteryOn) } }
                        }
                        current = io { api.family() }
                    }
                    for (grant in current.grants) {
                        if (grant.id !in LiveLocationService.active) {
                            val peerName = current.people.firstOrNull { it.id == grant.viewer }?.name.orEmpty()
                            runCatching {
                                LiveLocationService.start(
                                    getApplication(),
                                    grant.id,
                                    grant.until?.toEpochMilli() ?: Long.MAX_VALUE,
                                    peerName,
                                    grant.from.toEpochMilli() + 1,
                                )
                            }
                        }
                    }
                }
                (LiveLocationService.active - current.audience).forEach { LiveLocationService.remove(getApplication(), it) }
                family = current
                saveCachedFamily(current)
                pins = pins.filter { pin -> current.people.any { it.id == pin.subject && it.sharesLocation } }
                error = null
            } catch (e: ApiFailure) {
                pins = emptyList()
                error = when (e.code) {
                    401 -> {
                        LiveLocationService.remove(getApplication(), null)
                        prefs.edit().clear().apply()
                        controller.pause()
                        controller.resume()
                        CheckInApi.auth.signOut()
                        name = null
                        family = null
                        invite = null
                        stop = null
                        stayAnchors.clear()

                        "Session ended. Sign in again."
                    }
                    403 -> "We couldn’t open your circle. Check your account and try again."
                    400 -> "Check the invitation code. It may be used or expired."
                    409 -> "Your family settings changed. Refresh and try again."
                    else -> "Couldn’t confirm this change. Refresh and try again."
                }
            } catch (_: IOException) {
                pins = emptyList()
                error = "Can’t reach WithFam. Showing previous sharing settings."

            } finally {
                busy = false
            }
        }
    }

    var creating by mutableStateOf(!prefs.getBoolean("hasAccount",false) && name == null)
        private set

    var joinFirst by mutableStateOf(false)

    fun resetPassword(email: String) {
        if (busy) return
        busy = true
        notice = null
        error = null
        viewModelScope.launch {
            try {
                io { com.google.android.gms.tasks.Tasks.await(CheckInApi.auth.sendPasswordResetEmail(email)) }
                notice = "If this email has an account, check your inbox for a reset link."
            } catch (_: Exception) {
                error = "Couldn’t request a reset link. Check your connection and try again later."
            } finally {
                busy = false
            }
        }
    }

    fun toggleAuth() {
        creating = !creating
        error = null
        notice = null
    }

    private fun finishAuthentication() {
        val auth = CheckInApi.auth
        creating = false
        val user = auth.currentUser
        if (user == null) {
            notice = "Open the verification link in your email, then sign in."
        } else {
            val pending = prefs.getString("pendingPhone."+user.uid,null)
            if (prefs.getString("cloudUid",null) != user.uid) prefs.edit().clear().apply()
            if (pending != null) prefs.edit().putString("profilePhone",pending).remove("pendingPhone."+user.uid).apply()
            prefs.edit().putString("cloudUid",user.uid).putString("adultNotice","en-v2")
                .putString("acceptedAt",Instant.now().toString()).apply()
            name = user.displayName?.takeIf { it.isNotBlank() } ?: "Family member"
        }
        prefs.edit().putBoolean("hasAccount",true).apply()
    }

    fun googleError(message: String) { error = message }

    fun googleLogin(idToken: String) {
        if (busy) return
        busy = true
        notice = null
        error = null
        viewModelScope.launch {
            val auth = CheckInApi.auth
            try {
                val verified = io {
                    val credential = com.google.firebase.auth.GoogleAuthProvider.getCredential(idToken,null)
                    com.google.android.gms.tasks.Tasks.await(auth.signInWithCredential(credential)).user?.isEmailVerified == true
                }
                if (verified) finishAuthentication() else {
                    auth.signOut()
                    error = "Verify your Google email address and try again."
                }
            } catch (e: Exception) {
                auth.signOut()
                if (e is CancellationException) throw e
                error = when(e.cause ?: e) {
                    is com.google.firebase.auth.FirebaseAuthUserCollisionException -> "Sign in with your existing email and password."
                    is com.google.firebase.FirebaseNetworkException -> "Check your internet connection and try again."
                    else -> "Google sign-in didn’t finish. Try again or use email."
                }
            } finally { busy=false }
            if (name != null) refresh()
        }
    }

    fun authenticate(email: String, password: String, alias: String?) {
        if (busy) return
        busy = true
        notice = null
        error = null

        viewModelScope.launch {
            val auth = CheckInApi.auth
            var created = false
            var verifying = false
            try {
                io {
                    val task = if (alias != null) auth.createUserWithEmailAndPassword(email,password)
                        else auth.signInWithEmailAndPassword(email,password)
                    val user = com.google.android.gms.tasks.Tasks.await(task).user!!
                    created = alias != null
                    if (alias != null) com.google.android.gms.tasks.Tasks.await(user.updateProfile(
                        com.google.firebase.auth.UserProfileChangeRequest.Builder().setDisplayName(alias).build()))
                    if (!user.isEmailVerified) {
                        verifying = true
                        com.google.android.gms.tasks.Tasks.await(user.sendEmailVerification())
                        auth.signOut()
                    } else com.google.android.gms.tasks.Tasks.await(user.getIdToken(true))
                }
                finishAuthentication()
            } catch (e: java.util.concurrent.ExecutionException) {
                auth.signOut()
                if (created || verifying) creating = false
                val cause = e.cause
                val code = (cause as? com.google.firebase.auth.FirebaseAuthException)?.errorCode
                error = when {
                    verifying -> "Your account needs verification. Check your inbox and spam. If there’s no link, try signing in again later to resend it."
                    created -> "Your account was created. Sign in to finish setting it up."
                    cause is com.google.firebase.FirebaseNetworkException -> "Check your internet connection and try again."
                    cause is com.google.firebase.FirebaseTooManyRequestsException -> "Too many attempts. Please wait before trying again."
                    else -> when (code) {
                    "ERROR_OPERATION_NOT_ALLOWED","ERROR_CONFIGURATION_NOT_FOUND" -> "Email sign-in is unavailable right now."
                    "ERROR_INVALID_EMAIL" -> "Enter a valid email address."
                    "ERROR_EMAIL_ALREADY_IN_USE" -> "This address already has an account. Choose I already have an account."
                    "ERROR_WEAK_PASSWORD" -> "Choose a stronger password with at least six characters."
                    "ERROR_USER_DISABLED" -> "This account is disabled. Contact the project owner."
                    "ERROR_USER_NOT_FOUND", "ERROR_INVALID_CREDENTIAL", "ERROR_INVALID_LOGIN_CREDENTIALS", "ERROR_WRONG_PASSWORD" ->
                        "Email or password not recognized. First time here? Choose Create an account."
                    else -> "We couldn’t sign you in. Please try again."
                    }
                }
            } finally { busy = false }
            if (name != null) refresh()
        }
    }

    fun clearError() { error = null }
    fun clearNotice() { notice = null }
    fun showBanner(text: String, isAlert: Boolean) {
        if (isAlert) error = text else notice = text
    }

    fun addPlace(label: String, lat: Double, lon: Double, radiusMeters: Double = 100.0, onDone: ((Boolean, String?) -> Unit)? = null) {
        val cid = family?.id
        if (cid == null) {
            onDone?.invoke(false, "Join or create a circle first to share saved places.")
            return
        }
        viewModelScope.launch {
            try {
                val created = io { api.addPlace(cid, label, lat, lon, radiusMeters) }
                placesRuleBlocked = false
                if (places.none { it.id == created.id }) {
                    places = (places + created).sortedBy { it.label.lowercase() }
                }
                notice = "Saved \"${created.label}\" for your circle."
                error = null
                onDone?.invoke(true, null)
            } catch (e: ApiFailure) {
                val msg = if (e.code == 403) {
                    placesRuleBlocked = true
                    "You can’t save this place right now. Check your circle access."
                } else {
                    "Couldn’t save place right now. Try again."
                }
                error = msg
                onDone?.invoke(false, msg)
            } catch (_: IOException) {
                val msg = "No connection. Couldn’t save place to your circle."
                error = msg
                onDone?.invoke(false, msg)
            }
        }
    }

    fun deletePlace(placeId: String) {
        val cid = family?.id ?: return
        viewModelScope.launch {
            try {
                io { api.deletePlace(cid, placeId) }
                places = places.filterNot { it.id == placeId }
                notice = "Removed shared place."
                error = null
            } catch (e: ApiFailure) {
                error = if (e.code == 403) "Only the person who added this place can remove it."
                else "Couldn’t remove place right now."
            } catch (_: IOException) {
                error = "No connection. Couldn’t remove place."
            }
        }
    }

    fun sendSosEvent(placeLabel: String, onResult: (Boolean) -> Unit) {
        val cid = family?.id ?: return onResult(false)
        viewModelScope.launch {
            runCatching { io { api.publishManualEvent(cid, "SOS", placeLabel) } }
                .onSuccess { notice = "SOS submitted. Delivery isn’t confirmed."
                    onResult(true) }
                .onFailure { error = "SOS submission unconfirmed. Call 112 if in danger."
                    onResult(false) }
        }
    }

    fun sendTripStartEvent(destinationLabel: String) {
        val cid = family?.id ?: return
        viewModelScope.launch {
            runCatching { io { api.publishManualEvent(cid, "TRIP_START", destinationLabel) } }
        }
    }

    fun matchPlace(lat: Double, lon: Double): CirclePlace? =
        places.filter { p ->
            ArrivalEngine.haversineMeters(lat, lon, p.lat, p.lon) <= p.radiusMeters
        }.minByOrNull { p ->
            ArrivalEngine.haversineMeters(lat, lon, p.lat, p.lon)
        }

    /** Returns the arrival time for [personId] at [placeId] if their latest event there is ARRIVED. */
    fun arrivedSince(personId: String, placeId: String): Instant? {
        val uid = if (personId == "self") currentUid else personId
        if (uid.isNullOrBlank()) return null
        val latest = events.firstOrNull {
            it.subject == uid && it.placeId == placeId && (it.type == "ARRIVED" || it.type == "DEPARTED")
        } ?: return null
        return if (latest.type == "ARRIVED") latest.observedAt else null
    }

    private data class StayAnchor(val lat: Double, val lon: Double, val sinceMs: Long)
    private val lastMoving=mutableMapOf<String,Instant>()
    private val stayAnchors = mutableMapOf<String, StayAnchor>()

    /**
     * Returns when [personId] has been at their current spot since:
     * 1. Prefers the authoritative Firestore `ARRIVED` event when inside a saved place.
     * 2. Falls back to a persisted 100 m dwell anchor so "You" and unsaved spots
     *    also show `Since <h:mm a>` cleanly across refreshes and app restarts.
     */
    fun staySince(personId: String, pin: Pin, matchedPlace: CirclePlace?): Instant? {
        if (matchedPlace==null && pin.inTransit(0)) {
            lastMoving[personId]=pin.time
            if (stayAnchors.remove(personId)!=null || prefs.contains("wf_stay_"+personId.take(36)))
                prefs.edit().remove("wf_stay_"+personId.take(36)).apply()
            return null
        }
        if (matchedPlace != null) {
            arrivedSince(personId, matchedPlace.id)?.takeIf { it >= (lastMoving[personId] ?: Instant.EPOCH) }?.let { return it }
        }
        val moving = pin.speed != null && pin.speed >= 1.5
        val key = if (personId == "self") "self" else personId
        val prefKey = "wf_stay_${key.take(36)}"
        val existing = stayAnchors[key] ?: prefs.getString(prefKey, null)?.let { raw ->
            val parts = raw.split(",")
            if (parts.size == 3) {
                val lat = parts[0].toDoubleOrNull()
                val lon = parts[1].toDoubleOrNull()
                val ms = parts[2].toLongOrNull()
                if (lat != null && lon != null && ms != null && ms > 0L) StayAnchor(lat, lon, ms) else null
            } else null
        }?.also { stayAnchors[key] = it }

        val movedAway = existing != null &&
            ArrivalEngine.haversineMeters(existing.lat, existing.lon, pin.lat, pin.lon) > (matchedPlace?.radiusMeters ?: 100.0)
        val current = if (existing == null || movedAway) {
            val fresh = StayAnchor(matchedPlace?.lat ?: pin.lat, matchedPlace?.lon ?: pin.lon, pin.time.toEpochMilli())
            stayAnchors[key] = fresh
            prefs.edit().putString(prefKey, "${fresh.lat},${fresh.lon},${fresh.sinceMs}").apply()
            fresh
        } else existing

        if (moving && matchedPlace == null) return null
        return Instant.ofEpochMilli(current.sinceMs)
    }

    fun signOut() {
        if (busy) return
        busy = true
        val app = getApplication<Application>()
        val cachedGrants = family?.grants.orEmpty()
        val shouldRevoke = family?.id != null &&
            (cachedGrants.isNotEmpty() || stop != null || LiveLocationService.active.isNotEmpty())
        LiveLocationService.remove(app, null)
        controller.pause()
        controller.resume()
        viewModelScope.launch {
            if (shouldRevoke && CheckInApi.auth.currentUser != null) {
                val done = CompletableDeferred<Unit>()
                CoroutineScope(Dispatchers.IO).launch {
                    runCatching {
                        if (cachedGrants.isNotEmpty()) api.revokeGrants(cachedGrants) else api.pause()
                    }
                    done.complete(Unit)
                }
                withTimeoutOrNull(4_000L) { done.await() }
            }
            runCatching { withContext(Dispatchers.IO) { api.closeTimer() } }
            CheckInApi.auth.signOut()
            runCatching {
                androidx.credentials.CredentialManager.create(app)
                    .clearCredentialState(androidx.credentials.ClearCredentialStateRequest())
            }
            prefs.edit().clear().putBoolean("hasAccount", true).apply()
            stop = null
            events = emptyList()
            initialEventsLoaded = false
            joinFirst = false
            creating = false
            family = null
            name = null
            pins = emptyList()
            places = emptyList()
            arrivalPatterns = emptyList()
            lateArrivalAlerts = emptyList()
            placesRuleBlocked = false
            stayAnchors.clear()
            invite = null
            notice = null
            error = null
            busy = false
        }
    }

    var connected by mutableStateOf(false)
        private set

    fun changePhoto(uri: android.net.Uri?) = sync {
        val cid = family?.id ?: return@sync
        io { api.photo(cid,uri?.let { thumbnail(getApplication(), it) }) }
    }

    fun shareBattery(grant: Permission, enabled: Boolean) = sync {
        io { api.battery(grant,enabled) }
        if (enabled) LiveLocationService.running?.refreshPower()
    }

    /** Updates battery & charging sharing for every member of the circle together. */
    fun shareBatteryCircle(enabled: Boolean) = sync {
        prefs.edit().putBoolean("circle_share_battery", enabled).apply()
        val grants = family?.grants.orEmpty()
        for (grant in grants) {
            io { api.battery(grant, enabled) }
        }
        if (enabled) LiveLocationService.running?.refreshPower()
    }

    private fun evaluateLateArrivals(meUid: String) {
        val alerts = ArrivalPatternModel.checkLateArrivals(
            patterns = arrivalPatterns.filter { pattern ->
                val explicitDue = prefs.getLong(expectedArrivalKey(meUid, family?.id.orEmpty(), pattern.subject), 0L)
                explicitDue + 3600000L < System.currentTimeMillis() &&
                    connected && family?.people?.any { it.id == pattern.subject && it.sharesLocation } == true &&
                    places.any { it.id == pattern.placeId }
            },
            events = events,
            presentAtPlace = { subject, placeId ->
                val pin = pins.firstOrNull { it.subject == subject } ?: return@checkLateArrivals false
                val place = places.firstOrNull { it.id == placeId } ?: return@checkLateArrivals false
                ArrivalEngine.haversineMeters(pin.lat, pin.lon, place.lat, place.lon) <= place.radiusMeters
            },
            excludeSubject = meUid,
        )
        lateArrivalAlerts = alerts
        alerts.forEach { alert ->
            if (ArrivalHistoryStore.shouldAlert(getApplication(), alert)) {
                ArrivalHistoryStore.markAlerted(getApplication(), alert)
                val matchedPerson = family?.people?.find { it.id == alert.pattern.subject }
                WithFamNotifications.showLateArrivalNotification(getApplication(), alert, matchedPerson)
            }
        }
    }

    suspend fun watch(cid: String) {
        val me = CheckInApi.auth.currentUser?.uid ?: return
        WithFamNotifications.syncCurrentToken(getApplication())
        initialEventsLoaded = false
        try {
            coroutineScope {
                launch {
                    api.circleMeta(cid).collect { snap ->
                        val current = family?.takeIf { it.id == cid } ?: return@collect
                        val updated = current.copy(
                            name = snap.getString("name")?.takeIf { it.isNotBlank() } ?: current.name,
                            ownerUid = snap.getString("owner") ?: current.ownerUid,
                            bubbleEnabled = snap.getBoolean("bubbleEnabled") ?: true,
                        )
                        family = updated
                        saveCachedFamily(updated)
                    }
                }
                launch {
                    api.places(cid).collect { list ->
                        if (list == null) {
                            placesRuleBlocked = true
                        } else {
                            placesRuleBlocked = false
                            places = list
                        }
                    }
                }
                launch {
                    api.events(cid).collect { list ->
                        val previousIds = events.map { it.eventId }.toSet()
                        if (initialEventsLoaded) list.filter { event ->
                            event.subject==me && event.pushAccepted && event.type in setOf("ARRIVED","DEPARTED") &&
                                events.none { it.eventId==event.eventId && it.pushAccepted }
                        }.forEach { android.util.Log.i("WithFamArrival","FCM accepted "+it.type) }
                        events = list
                        val mergedSamples = ArrivalHistoryStore.mergeFromEvents(getApplication(), list)
                        arrivalPatterns = ArrivalPatternModel.learnPatterns(mergedSamples)
                        evaluateLateArrivals(me)
                        val cid = family?.id
                    if (cid != null) {
                        val ackCutoff = System.currentTimeMillis() - 6 * 3_600_000L
                        list.filter { ev ->
                            ev.type in setOf("SOS", "RIDE_CHECK") && ev.observedAt.toEpochMilli() >= ackCutoff
                        }.take(5).forEach { ev ->
                            if (observedAckIds.add(ev.eventId)) {
                                launch {
                                    api.observeAlertAcks(cid, ev.eventId).collect { acks ->
                                        alertAcks = alertAcks + (ev.eventId to acks)
                                    }
                                }
                            }
                        }
                    }
                    if (initialEventsLoaded) {
                            val nowMs = System.currentTimeMillis()
                            list.filter { ev ->
                                val freshEnough = ev.type !in setOf("ARRIVED", "DEPARTED") ||
                                    (nowMs - ev.observedAt.toEpochMilli()) <= 600_000L
                                ev.subject != me && ev.eventId !in previousIds && freshEnough
                            }.forEach { ev ->
                                WithFamNotifications.showEventNotification(
                                    context = getApplication(),
                                    eventId = ev.eventId,
                                    type = ev.type,
                                    title = WithFamNotifications.formatTitle(ev.type, ev.subjectName, ev.placeLabel),
                                    body = WithFamNotifications.formatBody(ev.type, ev.placeLabel, ev.observedAt),
                                    subjectUid = ev.subject,
                                    person = family?.people?.find { it.id == ev.subject },
                                )
                            }
                        } else {
                            initialEventsLoaded = true
                        }
                    }
                }
                launch {
                    while (true) {
                        evaluateLateArrivals(me)
                        delay(60_000L)
                    }
                }
                api.roster(cid).collectLatest { roster ->
                    connected = !roster.metadata.isFromCache
                    if (!connected) {
                        pins = emptyList()
                        return@collectLatest
                    }
                    val peers = roster.documents.filter { it.id != me }
                    val selfDoc = roster.documents.find { it.id == me }
                    if (selfDoc == null) {
                        LiveLocationService.remove(getApplication(), null)
                        prefs.edit().remove("cached_family").remove("stop").apply()
                        stayAnchors.clear()
                        pins = emptyList()
                        family = Family(null, null, emptyList(), emptyList())
                        notice = "You are no longer in this circle."
                        return@collectLatest
                    }
                    val current = family?.takeIf { it.id == cid } ?: return@collectLatest
                    val people = peers.map { doc ->
                        val existingShare = current.people.find { it.id == doc.id }?.sharesLocation == true
                        Person(
                            id = doc.id,
                            name = doc.getString("name").orEmpty(),
                            sharesLocation = existingShare,
                            photo = doc.getBlob("photo"),
                            phone = doc.getString("phone")?.takeIf { it.isNotBlank() },
                            bubbleAllowed = doc.getBoolean("bubbleAllowed") ?: true,
                            bubbleUntil = doc.getDate("bubbleUntil")?.toInstant(),
                        )
                    }
                    val previousIds = current.people.map { it.id }.toSet()
                    val updated = current.copy(
                        people = people,
                        photo = selfDoc?.getBlob("photo"),
                        myPhone = selfDoc?.getString("phone"),
                        myBubbleAllowed = selfDoc?.getBoolean("bubbleAllowed") ?: true,
                        myBubbleUntil = selfDoc?.getDate("bubbleUntil")?.toInstant(),
                    )
                    family = updated
                    saveCachedFamily(updated)
                    if (people.any { it.id !in previousIds } && !circleSharingPaused && stop == null &&
                        getApplication<Application>().sharingReady()
                    ) {
                        sync()
                    }
                    pins = emptyList()
                    coroutineScope {
                        for (peer in people) {
                            launch {
                                api.observe(peer.id,true,{ grant ->
                                    family = family?.copy(people = family!!.people.map {
                                        if (it.id == peer.id) it.copy(sharesLocation = grant != null) else it
                                    })
                                    if (grant == null) pins = pins.filterNot { it.subject == peer.id }
                                },{ pin ->
                                    pins = pins.filterNot { it.subject == peer.id } + listOfNotNull(pin)
                                })
                            }
                            launch {
                                api.observe(peer.id,false,{ grant ->
                                    val f = family ?: return@observe
                                    f.grants.filter { it.viewer == peer.id && it.id != grant?.id }.forEach {
                                        if (it.id in LiveLocationService.active) LiveLocationService.remove(getApplication(),it.id)
                                    }
                                    family = f.copy(grants = f.grants.filterNot { it.viewer == peer.id } + listOfNotNull(grant))
                                    // Silently resume ongoing sharing if Android killed/updated the service since last use.
                                    val ongoingSaved = prefs.getStringSet("ongoing", emptySet()).orEmpty()
                                    if (grant != null && grant.until == null && prefs.getString("stop", null) == null &&
                                        grant.id.toString() in ongoingSaved && grant.id !in LiveLocationService.active) {
                                        runCatching {
                                            LiveLocationService.start(
                                                getApplication(),
                                                grant.id,
                                                Long.MAX_VALUE,
                                                peer.name,
                                                grant.from.toEpochMilli() + 1,
                                            )
                                        }
                                    }
                                },{})
                            }
                        }
                    }
                }
            }
        } finally {
            pins = emptyList()
            connected = false
        }
    }

    fun refresh() {
        api.retryUnavailableLocations()
        sync()
    }
    fun changeNumber(value: String) = sync {
        val cid = family?.id ?: return@sync
        val clean = if (value.isBlank()) "" else profilePhone(value) ?: return@sync
        io { api.updatePhone(cid,clean) }
        prefs.edit().putString("profilePhone",clean).apply()
        notice = if(clean.isBlank()) "Number removed from your circle." else "Number updated for your circle."
    }
    fun savedPhone(): String? = prefs.getString("profilePhone", null)?.takeIf { it.isNotBlank() }
    fun create(title: String, phone: String? = null) = sync {
        val usePhone = phone?.takeIf { it.isNotBlank() } ?: savedPhone()
        if (usePhone != null) prefs.edit().putString("profilePhone", usePhone).apply()
        io { api.create(title, usePhone) }
    }
    fun join(code: String, phone: String? = null) = sync {
        val usePhone = phone?.takeIf { it.isNotBlank() } ?: savedPhone()
        if (usePhone != null) prefs.edit().putString("profilePhone", usePhone).apply()
        prefs.edit().putBoolean("circle_sharing_paused", false).apply()
        io { api.join(code, usePhone) }
    }
    var statusOnlyMode by mutableStateOf(StatusOnlyStore.isEnabled(app))
        private set
    var invitePreview by mutableStateOf<InvitePreview?>(null)
        private set
    var guestTripLink by mutableStateOf(GuestTripLinkStore.load(app))
        private set
    var autoBubbleZoneIds by mutableStateOf(AutoBubbleStore.loadIds(app))
        private set

    fun toggleAutoBubbleZone(placeId: String) {
        autoBubbleZoneIds = AutoBubbleStore.toggle(getApplication(), placeId)
    }

    fun createGuestTripLink(label: String, durationMinutes: Int) {
        if (busy) return
        val fix = LiveLocationService.lastFix ?: bestUserCoords(getApplication())?.let { (lat, lon) ->
            Pin("self", lat, lon, 50.0, Instant.now())
        }
        viewModelScope.launch {
            runCatching { io { api.createGuestTripLink(label, fix?.lat, fix?.lon, durationMinutes) } }
                .onSuccess { link ->
                    GuestTripLinkStore.save(getApplication(), link)
                    guestTripLink = link
                    notice = "Guest trip link created. Revoke it anytime."
                }
                .onFailure { error = "Couldn’t create guest link. Check connection." }
        }
    }

    fun revokeGuestTripLink() {
        val current = guestTripLink ?: return
        GuestTripLinkStore.clear(getApplication())
        guestTripLink = null
        viewModelScope.launch {
            runCatching { io { api.revokeGuestTripLink(current.token) } }
            notice = "Guest trip link revoked."
        }
    }

    fun ringMemberPhone(targetUid: String, targetName: String) {
        val app = getApplication<Application>()
        val cid = family?.id ?: return
        val now = System.currentTimeMillis()
        if (!RemoteRingerStore.canSendRing(RemoteRingerStore.lastSentMs(app), now)) {
            notice = "Please wait a moment before ringing again."
            return
        }
        RemoteRingerStore.markSent(app, now)
        viewModelScope.launch {
            runCatching { io { api.sendRingPhone(cid, targetUid) } }
                .onSuccess { notice = "Sent ring request to $targetName (plays only if enabled in their Settings)." }
                .onFailure { error = "Couldn’t send ring request. Check connection." }
        }
    }

    fun sendOnMyWayHome(destinationLabel: String = "Home") {
        val cid = family?.id ?: return
        viewModelScope.launch {
            runCatching { io { api.sendOnMyWayHome(cid, destinationLabel) } }
                .onSuccess { notice = "Your circle knows you’re on the way to $destinationLabel." }
                .onFailure { error = "Couldn’t send status. Check connection." }
        }
    }

    fun sendCircleMessage(targetUid: String, targetName: String, text: String, onDone: () -> Unit = {}) {
        val clean = text.trim().take(96)
        if (clean.isEmpty()) return
        val cid = family?.id ?: return
        viewModelScope.launch {
            runCatching { io { api.sendCircleMessage(cid, targetUid, clean) } }
                .onSuccess {
                    notice = "Sent to $targetName."
                    onDone()
                }
                .onFailure { error = "Couldn’t send message. Check connection." }
        }
    }

    fun updateStatusOnlyMode(enabled: Boolean) {
        StatusOnlyStore.setEnabled(getApplication(), enabled)
        statusOnlyMode = enabled
        notice = if (enabled) {
            "Places only mode on — live pin uploads are paused."
        } else {
            "Places only mode off — live pin sharing resumes when active."
        }
    }

    fun clearInvitePreview() {
        invitePreview = null
    }

    fun previewInvite(code: String) {
        if (busy) return
        busy = true
        error = null
        notice = null
        viewModelScope.launch {
            try {
                val preview = io { api.previewInvite(code) }
                if (preview == null) {
                    invitePreview = null
                    error = "Invite code not found, already used, or expired."
                } else if (preview.isExpired()) {
                    invitePreview = null
                    error = "This invite code has expired. Ask your circle for a new one."
                } else {
                    invitePreview = preview
                }
            } catch (e: ApiFailure) {
                invitePreview = null
                error = if (e.code == 400) "Enter a valid 6-character code (like A7K-9M2)."
                else "Couldn’t preview this code. It may be used, expired, or paused."
            } catch (_: IOException) {
                invitePreview = null
                error = "Couldn’t reach WithFam. Check your connection and try again."
            } finally {
                busy = false
            }
        }
    }

    fun generate() = sync {
        val f = family ?: return@sync
        val cid = f.id ?: return@sync
        invite = io { api.invite(cid, f.name, name) }
    }

    fun revokeInvite(code: String) = sync {
        io { api.revokeInvite(code) }
        invite = null
        notice = "Invite code cancelled. It can no longer be used."
    }

    fun setInvitesPaused(paused: Boolean) = sync {
        val cid = family?.id ?: return@sync
        io { api.setInvitesPaused(cid, paused) }
        notice = if (paused) "New invites paused for this circle." else "New invites re-opened."
    }

    fun sendDailyOk(onDone: () -> Unit = {}) {
        val app = getApplication<Application>()
        DailyCheckInStore.markCheckedIn(app)
        onDone()
        val cid = family?.id ?: return
        viewModelScope.launch {
            runCatching { io { api.publishDailyOk(cid) } }
                .onSuccess { notice = "Checked in — your circle knows you’re OK today." }
                .onFailure { notice = "Saved on this phone. We’ll sync when online." }
        }
    }

    /**
     * FR-54: One-tap Safety Reset (without biometric lock).
     * Immediately stops live location sharing, revokes outgoing grants, enables Places-only mode,
     * clears local timer & cab card, and optionally signs out of this device.
     */
    fun safetyReset(alsoSignOut: Boolean) {
        val app = getApplication<Application>()
        SafetyCheckTimerStore.clear(app)
        VehicleSafetyStore.clear(app)
        StatusOnlyStore.setEnabled(app, true)
        statusOnlyMode = true
        stopSharing(null)
        if (alsoSignOut) {
            signOut()
        } else {
            notice = "Safety reset complete: sharing stopped, outgoing access revoked, Places-only on."
        }
    }

    /**
     * Google Play Account Deletion requirement (FR-27):
     * Revokes outgoing grants, leaves circle if non-admin, deletes profile & device docs,
     * wipes all local encrypted stores, and permanently deletes the Firebase Auth account.
     */
    fun deleteAccount() {
        if (busy) return
        val user = CheckInApi.auth.currentUser ?: return
        val app = getApplication<Application>()
        val cid = family?.id
        val isAdmin = family?.isAdmin(user.uid) == true
        val peerCount = family?.people?.size ?: 0
        val cachedGrants = family?.grants.orEmpty()
        busy = true
        error = null
        notice = null
        LiveLocationService.remove(app, null)
        viewModelScope.launch {
            try {
                // Step 1: revoke all outgoing sharing grants and remove cloud profile records cleanly.
                runCatching {
                    io {
                        if (cachedGrants.isNotEmpty()) api.revokeGrants(cachedGrants)
                        if (cid != null) {
                            if (isAdmin && peerCount == 0) api.leaveCircle(cid, dissolveIfSolo = true)
                            else if (!isAdmin) api.leaveCircle(cid, dissolveIfSolo = false)
                        }
                    }
                }
                // Step 2: delete the Firebase Auth account itself (requires recent login).
                io { com.google.android.gms.tasks.Tasks.await(user.delete()) }
                // Step 3: wipe ALL local encrypted data on this phone.
                EncryptedCheckInQueueStore(app).preferences.edit().clear().apply()
                prefs.edit().clear().apply()
                controller.pause()
                controller.resume()
                name = null
                family = null
                invite = null
                stop = null
                pins = emptyList()
                guestTripLink = null
                autoBubbleZoneIds = emptySet()
                stayAnchors.clear()
                notice = "Your account and local data have been deleted."
            } catch (e: Exception) {
                val needReauth = e is com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException ||
                    e.cause is com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
                error = if (needReauth) {
                    "For your security, please sign out, sign back in, and tap Delete account again."
                } else {
                    "Couldn’t delete account right now. Check your connection and try again."
                }
            } finally {
                busy = false
            }
        }
    }

    fun ackAlert(eventId: String, status: String = "CHECKING") {
        val cid = family?.id ?: return
        viewModelScope.launch {
            runCatching { io { api.ackAlert(cid, eventId, status) } }
                .onSuccess { notice = "Your circle knows you’re checking on them." }
                .onFailure { error = "Couldn’t send acknowledgement. Check connection." }
        }
    }

    fun renameCircle(newName: String) = sync {
        val cid = family?.id ?: return@sync
        val clean = newName.trim().take(48)
        if (clean.isEmpty()) {
            error = "Enter a circle name."
            return@sync
        }
        io { api.renameCircle(cid, clean) }
        notice = "Circle renamed to $clean."
    }

    fun setCircleBubbleEnabled(enabled: Boolean) = sync {
        val cid = family?.id ?: return@sync
        io { api.setCircleBubbleEnabled(cid, enabled) }
        notice = if (enabled) "Bubble mode enabled for the circle." else "Bubble mode turned off for the circle."
    }

    fun setMemberBubbleAllowed(memberUid: String, allowed: Boolean) = sync {
        val cid = family?.id ?: return@sync
        io { api.setMemberBubbleAllowed(cid, memberUid, allowed) }
        val memberName = family?.people?.find { it.id == memberUid }?.name ?: "Member"
        notice = if (allowed) "Bubble allowed for $memberName." else "Bubble turned off for $memberName."
    }

    fun setMyBubble(durationMinutes: Int?) = sync {
        val cid = family?.id ?: return@sync
        val until = durationMinutes?.takeIf { it > 0 }?.let { Instant.now().plusSeconds(it * 60L) }
        io { api.setMyBubble(cid, until) }
        notice = if (until == null) {
            "Bubble ended. Sharing normal location."
        } else {
            val hours = durationMinutes / 60
            if (hours >= 1 && durationMinutes % 60 == 0) {
                "Bubble on for $hours h. Others see a ~1 km area."
            } else {
                "Bubble on for $durationMinutes min. Others see a ~1 km area."
            }
        }
    }

    fun transferAdmin(newOwnerUid: String) = sync {
        val cid = family?.id ?: return@sync
        io { api.transferAdmin(cid, newOwnerUid) }
        val memberName = family?.people?.find { it.id == newOwnerUid }?.name ?: "Member"
        notice = "$memberName is now the circle admin."
    }

    fun removeMember(memberUid: String) = sync {
        val cid = family?.id ?: return@sync
        val memberName = family?.people?.find { it.id == memberUid }?.name ?: "Member"
        io { api.removeMember(cid, memberUid) }
        pins = pins.filterNot { it.subject == memberUid }
        notice = "$memberName was removed from the circle."
    }

    fun leaveCircle(onLeft: () -> Unit = {}) {
        val f = family ?: return
        val cid = f.id ?: return
        val isAdmin = f.isAdmin(currentUid)
        if (isAdmin && f.people.isNotEmpty()) {
            error = "Transfer admin to another member before leaving."
            return
        }
        val dissolveIfSolo = isAdmin && f.people.isEmpty()
        sync {
            io { api.leaveCircle(cid, dissolveIfSolo) }
            LiveLocationService.remove(getApplication(), null)
            prefs.edit().remove("cached_family").remove("stop").putBoolean("circle_sharing_paused", false).apply()
            stayAnchors.clear()
            pins = emptyList()
            places = emptyList()
            events = emptyList()
            lateArrivalAlerts = emptyList()
            notice = if (dissolveIfSolo) "Circle closed." else "You left the circle."
            onLeft()
        }
    }
    fun share(person: Person, continuous: Boolean) = sync {
        val existing = family!!.grants.find { it.viewer == person.id }
        val grant = existing ?: io { api.share(person, continuous) }
        try {
            LiveLocationService.start(getApplication(), grant.id, grant.until?.toEpochMilli() ?: Long.MAX_VALUE, person.name, grant.from.toEpochMilli() + 1)
            notice = null
        } catch (_: IllegalStateException) {
            notice = "Open Family to resume location sharing."
        } catch (_: SecurityException) {
            notice = "Location permission required."
        }
    }

    /** Creates/resumes sharing grants (battery ON by default) for every member of the circle in one tap. */
    fun shareWithCircle(continuous: Boolean = true) = sync {
        prefs.edit().putBoolean("circle_sharing_paused", false).apply()
        val f = family ?: return@sync
        if (f.people.isEmpty()) return@sync
        val batteryOn = circleBatteryEnabled
        var started = 0
        for (person in f.people) {
            val existing = f.grants.find { it.viewer == person.id }
            val grant = existing ?: io { api.share(person, continuous, batteryOn) }
            try {
                LiveLocationService.start(
                    getApplication(),
                    grant.id,
                    grant.until?.toEpochMilli() ?: Long.MAX_VALUE,
                    person.name,
                    grant.from.toEpochMilli() + 1,
                )
                started++
            } catch (_: IllegalStateException) {
                notice = "Open Family to resume location sharing."
            } catch (_: SecurityException) {
                notice = "Location permission required."
            }
        }
        if (started > 0) notice = "Location sharing is on for your circle."
    }

    fun stopSharing(id: UUID? = null) {
        LiveLocationService.remove(getApplication(), id)
        stop = id?.toString() ?: "all"
        val edit = prefs.edit().putString("stop", stop)
        if (id == null) edit.putBoolean("circle_sharing_paused", true)
        edit.apply()
        controller.pause()

        notice = null
        sync()
    }

    private suspend fun applyStop() {
        val target = stop ?: return
        try {
            io { if (target == "all") api.pause() else api.revoke(UUID.fromString(target)) }
        } catch (e: ApiFailure) {
            if (target == "all" || e.code != 409) throw e
        }
        if (target == stop) {
            family = family?.copy(
                grants = if (target == "all") emptyList() else family?.grants.orEmpty().filterNot { it.id.toString() == target }
            )
            stop = null
            prefs.edit().remove("stop").apply()
            controller.resume()
            health = "Waiting for your location"
            notice = if (target == "all") "Sharing stopped for everyone." else "Access removed."
        }
    }
}
