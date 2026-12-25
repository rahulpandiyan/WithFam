package app.withfam.server

import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.time.Instant
import java.util.UUID

class ApiException(val status: HttpStatus, message: String) : RuntimeException(message)

@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(ApiException::class)
    fun handle(e: ApiException) = ResponseEntity.status(e.status).body(mapOf("error" to e.message))
}

/** Pure visibility rule, unit-tested without a database. */
object AccessPolicy {
    fun canView(grantsForSubject: List<Grant>, eventObservedAt: Instant, now: Instant): Boolean =
        grantsForSubject.any { it.activeAt(eventObservedAt) && it.activeAt(now) }
}

@RestController
@org.springframework.context.annotation.Profile("!relay")
@RequestMapping("/v1")
class Api(
    private val store: Store,
    @Value("\${withfam.test-identity.enabled:false}") private val testIdentityEnabled: Boolean,
) {
    private fun auth(req: HttpServletRequest): Pair<User, UUID> {
        val token = req.getHeader("Authorization")?.removePrefix("Bearer ")?.trim()
            ?: throw ApiException(HttpStatus.UNAUTHORIZED, "unauthorized")
        return store.sessionUser(token) ?: throw ApiException(HttpStatus.UNAUTHORIZED, "unauthorized")
    }

    // --- Test identity (local builds only; Firebase Auth replaces this before staging) ---
    data class TestSessionReq(val email: String, val displayName: String)

    @PostMapping("/test-sessions")
    fun testSession(@RequestBody body: TestSessionReq): Map<String, Any> {
        if (!testIdentityEnabled) throw ApiException(HttpStatus.NOT_FOUND, "not_found")
        require(body.email.contains("@")) { "invalid email" }
        val user = store.userByEmail(body.email) ?: store.createUser(body.displayName, body.email)
        val (deviceId, token) = store.createSession(user.id)
        return mapOf("userId" to user.id, "deviceId" to deviceId, "token" to token)
    }

    // --- Circles / invites ---
    data class CircleReq(val name: String)

    @PostMapping("/circles")
    fun createCircle(req: HttpServletRequest, @RequestBody body: CircleReq): Map<String, Any> {
        val (user, _) = auth(req)
        if (body.name.isBlank() || body.name.length > 48) throw ApiException(HttpStatus.BAD_REQUEST, "invalid_name")
        return mapOf("circleId" to store.createCircle(user.id, body.name.trim()))
    }

    @PostMapping("/circles/{id}/invites")
    fun createInvite(req: HttpServletRequest, @PathVariable id: UUID): Map<String, Any> {
        val (user, _) = auth(req)
        if (!store.isMember(id, user.id)) throw ApiException(HttpStatus.FORBIDDEN, "forbidden")
        return mapOf("inviteToken" to store.createInvite(id, user.id))
    }

    @PostMapping("/invites/{token}/accept")
    fun acceptInvite(req: HttpServletRequest, @PathVariable token: String): Map<String, Any> {
        val (user, _) = auth(req)
        val circleId = store.acceptInvite(token, user.id)
            ?: throw ApiException(HttpStatus.BAD_REQUEST, "invite_invalid_or_expired")
        return mapOf("circleId" to circleId)
    }

    @GetMapping("/family")
    fun family(req: HttpServletRequest) = store.family(auth(req).first.id)

    @PostMapping("/pause")
    fun pause(req: HttpServletRequest): Map<String, Boolean> {
        store.pause(auth(req).first.id)
        return mapOf("paused" to true)
    }

    // --- Grants ---
    data class GrantReq(val circleId: UUID, val viewerId: UUID, val scope: String, val validUntil: Instant? = null, val continuous: Boolean = false)

    @PostMapping("/grants")
    fun createGrant(req: HttpServletRequest, @RequestBody body: GrantReq): Grant {
        val (user, _) = auth(req) // owner is always derived from the session, never the body
        if (body.scope == "EXACT" && testIdentityEnabled) {
            if (body.continuous != (body.validUntil == null) || body.validUntil?.isAfter(Instant.now().plusSeconds(3600)) == true)
                throw ApiException(HttpStatus.BAD_REQUEST, "expiry_required")
        } else if (body.scope != "STATUS_ONLY")
            throw ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "scope_not_available_in_phase1")
        if (!store.isMember(body.circleId, user.id) || !store.isMember(body.circleId, body.viewerId))
            throw ApiException(HttpStatus.FORBIDDEN, "both_parties_must_be_circle_members")
        return store.createGrant(body.circleId, user.id, body.viewerId, body.scope, body.validUntil)
    }

    @DeleteMapping("/grants/{id}")
    fun revokeGrant(req: HttpServletRequest, @PathVariable id: UUID): Map<String, Any> {
        val (user, _) = auth(req)
        val grant = store.grantById(id) ?: throw ApiException(HttpStatus.NOT_FOUND, "not_found")
        if (grant.ownerId != user.id) throw ApiException(HttpStatus.FORBIDDEN, "forbidden")
        if (!store.revokeGrant(id, user.id)) throw ApiException(HttpStatus.CONFLICT, "already_revoked")
        return mapOf("revoked" to true)
    }

    // --- Status-only check-ins (no coordinates accepted in Phase 1) ---
    data class CheckInReq(
        val clientEventId: UUID, val kind: String, val observedAt: Instant,
        val placeLabel: String? = null, val lat: Double? = null, val lon: Double? = null,
        val grantIds: Set<UUID>? = null,
    )

    @PostMapping("/check-ins")
    fun checkIn(req: HttpServletRequest, @RequestBody body: CheckInReq): StatusEvent {
        val (user, deviceId) = auth(req)
        if (body.kind != "OK") throw ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "kind_not_supported")
        if (body.lat != null || body.lon != null)
            throw ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "coordinates_not_accepted_for_status_only")
        if (body.placeLabel != null && body.placeLabel.length > 80)
            throw ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "place_label_too_long")
        store.eventByClientId(deviceId, body.clientEventId)?.let { return it } // idempotent retry
        return store.insertEvent(
            StatusEvent(
                UUID.randomUUID(), body.clientEventId, deviceId, user.id,
                body.kind, body.placeLabel, body.observedAt, Instant.now(),
            ), body.grantIds
        )
    }

    // --- Authorized views ---
    @GetMapping("/feed")
    fun feed(req: HttpServletRequest): List<FeedItem> {
        val (user, _) = auth(req)
        return store.feedFor(user.id)
    }

    @GetMapping("/latest/{subjectId}")
    fun latest(req: HttpServletRequest, @PathVariable subjectId: UUID): FeedItem {
        val (user, _) = auth(req)
        // 404 (not 403) when unauthorized: existence must not leak.
        return store.feedFor(user.id).firstOrNull { it.subjectId == subjectId }
            ?: throw ApiException(HttpStatus.NOT_FOUND, "not_found")
    }

    // Local pilot only. Store one recent fix per individual authorization, never a trail.
    data class Fix(val lat: Double, val lon: Double, val accuracy: Double, val time: Instant)
    data class Pin(val subject: UUID, val fix: Fix)
    private val fixes = mutableMapOf<UUID, Fix>()

    private fun purge(now: Instant) {
        fixes.entries.removeIf { (id, fix) ->
            fix.time.plusSeconds(900) <= now || store.grantById(id)?.activeAt(now) != true
        }
    }

    @Synchronized
    @PostMapping("/map/{id}")
    fun publish(req: HttpServletRequest, @PathVariable id: UUID, @RequestBody fix: Fix): Map<String, Boolean> {
        val user = auth(req).first
        val grant = store.grantById(id)
        val now = Instant.now()
        purge(now)
        if (!testIdentityEnabled || grant == null || grant.ownerId != user.id || grant.scope != "EXACT" ||
            !grant.activeAt(now) || !grant.activeAt(fix.time))
            throw ApiException(HttpStatus.FORBIDDEN, "sharing_inactive")
        if (fix.lat !in -90.0..90.0 || fix.lon !in -180.0..180.0 || fix.accuracy !in 0.1..5000.0 ||
            fix.time < now.minusSeconds(120) || fix.time > now.plusSeconds(5))
            throw ApiException(HttpStatus.BAD_REQUEST, "invalid_fix")
        if ((fixes[id]?.time ?: Instant.EPOCH) < fix.time) fixes[id] = fix
        return mapOf("accepted" to true)
    }

    @Synchronized
    @GetMapping("/map")
    fun pins(req: HttpServletRequest): List<Pin> {
        val viewer = auth(req).first
        val now = Instant.now()
        purge(now)
        return fixes.mapNotNull { (id, fix) ->
            val g = store.grantById(id) ?: return@mapNotNull null
            if (g.viewerId == viewer.id && g.activeAt(now) && g.activeAt(fix.time)) Pin(g.ownerId, fix) else null
        }
    }
}
