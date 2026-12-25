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
    var family by mutableStateOf<Family?>(null)
        private set
    var pins by mutableStateOf(emptyList<Pin>())
        private set
    var places by mutableStateOf(emptyList<CirclePlace>())
        private set
    var events by mutableStateOf(emptyList<CircleEvent>())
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
    var health by mutableStateOf("Waiting for a GPS update")
    var stop by mutableStateOf(prefs.getString("stop", null))
        private set

    private suspend fun <T> io(block: () -> T) = withContext(Dispatchers.IO) { block() }

    private fun sync(action: suspend () -> Unit = {}) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                action()
                if (name == null) return@launch
                stop = prefs.getString("stop", null)
                applyStop()
                val current = io { api.family() }
                (LiveLocationService.active - current.audience).forEach { LiveLocationService.remove(getApplication(), it) }
                family = current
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

                        "Session ended. Sign in again."
                    }
                    403 -> "Cloud access denied. Check verification and Firebase rules."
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

    fun toggleAuth() {
        creating = !creating
        error = null
        notice = null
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
                creating = false
                prefs.edit().putBoolean("hasAccount",true).apply()
                val user = auth.currentUser
                if (user == null) notice = "Open the verification link in your email, then sign in."
                else {
                    if (prefs.getString("cloudUid",null) != user.uid) prefs.edit().clear().apply()
                    prefs.edit().putString("cloudUid",user.uid).putString("adultNotice","en-v2")
                        .putString("acceptedAt",Instant.now().toString()).apply()
                    name = user.displayName ?: "Family member"
                }
            } catch (e: java.util.concurrent.ExecutionException) {
                auth.signOut()
                if (created || verifying) creating = false
                val cause = e.cause
                val code = (cause as? com.google.firebase.auth.FirebaseAuthException)?.errorCode
                error = when {
                    verifying -> "Your account needs verification. Check your inbox and spam. If there’s no link, try signing in again later to resend it."
                    created -> "Your account was created. Sign in to finish setting it up."
                    cause is com.google.firebase.FirebaseNetworkException -> "Couldn’t reach Firebase. Check mobile data or Wi-Fi and try again."
                    cause is com.google.firebase.FirebaseTooManyRequestsException -> "Too many attempts. Please wait before trying again."
                    else -> when (code) {
                    "ERROR_OPERATION_NOT_ALLOWED","ERROR_CONFIGURATION_NOT_FOUND" -> "Email sign-in is not enabled for this Firebase project."
                    "ERROR_INVALID_EMAIL" -> "Enter a valid email address."
                    "ERROR_EMAIL_ALREADY_IN_USE" -> "This address already has an account. Choose Sign in above."
                    "ERROR_WEAK_PASSWORD" -> "Choose a stronger password with at least six characters."
                    "ERROR_USER_DISABLED" -> "This account is disabled. Contact the project owner."
                    "ERROR_USER_NOT_FOUND", "ERROR_INVALID_CREDENTIAL", "ERROR_INVALID_LOGIN_CREDENTIALS", "ERROR_WRONG_PASSWORD" ->
                        "Email or password not recognized. First time here? Choose Create a new account above."
                    else -> "Firebase couldn’t complete this request (${code ?: cause?.javaClass?.simpleName ?: "unknown"})."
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
                    "Shared places need the updated Firestore rules deployed."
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

    fun sendSosEvent(placeLabel: String) {
        val cid = family?.id ?: return
        viewModelScope.launch {
            runCatching { io { api.publishManualEvent(cid, "SOS", placeLabel) } }
                .onSuccess { notice = "SOS event sent to your circle." }
                .onFailure { error = "Couldn’t send SOS event. Dial 112 directly if in danger." }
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

    fun signOut() {
        if (busy || stop != null || family?.grants?.isNotEmpty() == true || LiveLocationService.active.isNotEmpty()) return
        CheckInApi.auth.signOut()
        prefs.edit().clear().putBoolean("hasAccount",true).apply()
        family = null
        name = null
        pins = emptyList()
        places = emptyList()
        placesRuleBlocked = false
        invite = null
        notice = null
        error = null
    }

    var connected by mutableStateOf(false)
        private set

    fun changePhoto(uri: android.net.Uri?) = sync {
        val cid = family?.id ?: return@sync
        io { api.photo(cid,uri?.let { thumbnail(getApplication(), it) }) }
    }

    fun shareBattery(grant: Permission, enabled: Boolean) = sync {
        io { api.battery(grant,enabled) }
    }

    suspend fun watch(cid: String) {
        val me = CheckInApi.auth.currentUser?.uid ?: return
        WithFamNotifications.syncCurrentToken(getApplication())
        initialEventsLoaded = false
        try {
            coroutineScope {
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
                        events = list
                        if (initialEventsLoaded) {
                            list.filter { it.subject != me && it.eventId !in previousIds }.forEach { ev ->
                                WithFamNotifications.showEventNotification(
                                    context = getApplication(),
                                    eventId = ev.eventId,
                                    type = ev.type,
                                    title = WithFamNotifications.formatTitle(ev.type, ev.subjectName, ev.placeLabel),
                                    body = WithFamNotifications.formatBody(ev.type, ev.placeLabel),
                                    subjectUid = ev.subject,
                                )
                            }
                        } else {
                            initialEventsLoaded = true
                        }
                    }
                }
                api.roster(cid).collectLatest { roster ->
                    connected = !roster.metadata.isFromCache
                    if (!connected) {
                        pins = emptyList()
                        return@collectLatest
                    }
                    val peers = roster.documents.filter { it.id != me }
                    val current = family?.takeIf { it.id == cid } ?: return@collectLatest
                    val people = peers.map { doc ->
                        Person(doc.id,doc.getString("name").orEmpty(),false,doc.getBlob("photo"))
                    }
                    family = current.copy(people = people,photo = roster.documents.find { it.id == me }?.getBlob("photo"))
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

    fun refresh() = sync()
    fun create(title: String) = sync { io { api.create(title) } }
    fun join(code: UUID) = sync { io { api.join(code) } }
    fun generate() = sync { invite = io { api.invite(family!!.id!!) } }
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
        val f = family ?: return@sync
        if (f.people.isEmpty()) return@sync
        var started = 0
        for (person in f.people) {
            val existing = f.grants.find { it.viewer == person.id }
            val grant = existing ?: io { api.share(person, continuous) }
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
        if (started > 0) notice = "Sharing with your whole circle."
    }

    fun stopSharing(id: UUID? = null) {
        LiveLocationService.remove(getApplication(), id)
        stop = id?.toString() ?: "all"
        prefs.edit().putString("stop", stop).apply()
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
            family = null
            stop = null
            prefs.edit().remove("stop").apply()
            controller.resume()
            health = "Waiting for a GPS update"
            notice = if (target == "all") "Sharing stopped for everyone." else "Access removed."
        }
    }
}
