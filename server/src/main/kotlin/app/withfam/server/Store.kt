package app.withfam.server

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import org.springframework.http.HttpStatus
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

fun sha256(s: String): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
        .joinToString("") { "%02x".format(it) }

data class User(val id: UUID, val displayName: String, val email: String)
data class Grant(
    val id: UUID, val circleId: UUID, val ownerId: UUID, val viewerId: UUID,
    val scope: String, val validFrom: Instant, val validUntil: Instant?,
    val revokedAt: Instant?, val version: Int,
) {
    fun activeAt(t: Instant) =
        revokedAt == null && !validFrom.isAfter(t) && (validUntil == null || validUntil.isAfter(t))
}

data class StatusEvent(
    val id: UUID, val clientEventId: UUID, val deviceId: UUID, val subjectId: UUID,
    val kind: String, val placeLabel: String?, val observedAt: Instant, val receivedAt: Instant,
)

data class FeedItem(
    val subjectId: UUID, val subjectName: String, val kind: String,
    val placeLabel: String?, val observedAt: Instant, val receivedAt: Instant,
)

@org.springframework.context.annotation.Profile("!relay")
@Repository
class Store(private val db: JdbcTemplate) {

    fun userByEmail(email: String): User? = db.query(
        "SELECT id,display_name,email FROM users WHERE email=?", { r, _ ->
            User(r.getObject("id", UUID::class.java), r.getString("display_name"), r.getString("email"))
        }, email.lowercase(),
    ).firstOrNull()

    fun createUser(name: String, email: String): User {
        val id = UUID.randomUUID()
        db.update("INSERT INTO users(id,display_name,email) VALUES (?,?,?)", id, name, email.lowercase())
        return User(id, name, email.lowercase())
    }

    fun userById(id: UUID): User = db.queryForObject(
        "SELECT id,display_name,email FROM users WHERE id=?", { r, _ ->
            User(r.getObject("id", UUID::class.java), r.getString("display_name"), r.getString("email"))
        }, id,
    )

    fun createSession(userId: UUID): Pair<UUID, String> {
        val deviceId = UUID.randomUUID()
        val sessionId = UUID.randomUUID()
        val token = UUID.randomUUID().toString()
        db.update("INSERT INTO devices(id,user_id,label) VALUES (?,?,?)", deviceId, userId, "phase1-test-device")
        db.update(
            "INSERT INTO sessions(id,user_id,device_id,token_digest,created_at) VALUES (?,?,?,?,?)",
            sessionId, userId, deviceId, sha256(token), Timestamp.from(Instant.now()),
        )
        return deviceId to token
    }

    fun sessionUser(token: String): Pair<User, UUID>? = db.query(
        """SELECT u.id,u.display_name,u.email,s.device_id FROM sessions s JOIN users u ON u.id=s.user_id
           WHERE s.token_digest=? AND s.revoked_at IS NULL""",
        { r, _ ->
            User(r.getObject("id", UUID::class.java), r.getString("display_name"), r.getString("email")) to
                r.getObject("device_id", UUID::class.java)
        }, sha256(token),
    ).firstOrNull()

    data class Member(val id: UUID, val name: String, val sharesLocation: Boolean)
    data class Family(val circleId: UUID?, val name: String?, val members: List<Member>, val grants: List<Grant>)

    fun family(user: UUID): Family {
        val circle = db.query(
            """SELECT c.id,c.name FROM circles c JOIN memberships m ON m.circle_id=c.id
               WHERE m.user_id=?""",
            { r, _ -> r.getObject(1, UUID::class.java) to r.getString(2) }, user
        ).singleOrNull() ?: return Family(null, null, emptyList(), emptyList())
        val incoming = db.query(
            "SELECT * FROM grants WHERE viewer_id=? AND scope='EXACT' AND revoked_at IS NULL",
            { r, _ -> rowGrant(r) }, user
        ).filter { it.activeAt(Instant.now()) }.map { it.ownerId }.toSet()
        val members = db.query(
            """SELECT u.id,u.display_name FROM users u JOIN memberships m ON m.user_id=u.id
               WHERE m.circle_id=? AND u.id<>? ORDER BY u.display_name""",
            { r, _ -> Member(r.getObject(1, UUID::class.java), r.getString(2), r.getObject(1, UUID::class.java) in incoming) }, circle.first, user
        )
        return Family(circle.first, circle.second, members, activeGrants(user) + activeGrants(user, "EXACT"))
    }

    private fun activeGrants(owner: UUID, scope: String = "STATUS_ONLY") = db.query(
        "SELECT * FROM grants WHERE owner_id=? AND scope=? AND revoked_at IS NULL",
        { r, _ -> rowGrant(r) }, owner, scope
    ).filter { it.activeAt(Instant.now()) }

    private fun lockOwner(owner: UUID) {
        db.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", UUID::class.java, owner)
    }

    private fun requireNoCircle(user: UUID) {
        lockOwner(user)
        if (isEnrolled(user)) throw ApiException(HttpStatus.CONFLICT, "already_in_circle")
    }

    private fun isEnrolled(user: UUID) = db.queryForObject(
        "SELECT COUNT(*) FROM memberships WHERE user_id=?", Int::class.java, user
    ) > 0

    @Transactional
    fun pause(owner: UUID) {
        lockOwner(owner)
        db.update("UPDATE grants SET revoked_at=?, version=version+1 WHERE owner_id=? AND revoked_at IS NULL",
            Timestamp.from(Instant.now()), owner)
    }

    @Transactional
    fun createCircle(ownerId: UUID, name: String): UUID {
        requireNoCircle(ownerId)
        val id = UUID.randomUUID()
        db.update("INSERT INTO circles(id,owner_id,name) VALUES (?,?,?)", id, ownerId, name)
        db.update("INSERT INTO memberships(circle_id,user_id) VALUES (?,?)", id, ownerId)
        return id
    }

    fun isMember(circleId: UUID, userId: UUID): Boolean = db.queryForObject(
        "SELECT COUNT(*) FROM memberships WHERE circle_id=? AND user_id=?", Int::class.java, circleId, userId,
    ) > 0

    fun createInvite(circleId: UUID, byUserId: UUID): String {
        val token = UUID.randomUUID().toString()
        db.update(
            "INSERT INTO invites(id,circle_id,token_digest,created_by,expires_at) VALUES (?,?,?,?,?)",
            UUID.randomUUID(), circleId, sha256(token), byUserId,
            Timestamp.from(Instant.now().plusSeconds(7 * 24 * 3600)),
        )
        return token
    }

    /** Returns circle id if invite was valid, unused and unexpired; marks it used atomically. */
    @Transactional
    fun acceptInvite(token: String, userId: UUID): UUID? {
        requireNoCircle(userId)
        val rows = db.query(
            """SELECT id,circle_id,expires_at,used_at FROM invites WHERE token_digest=?""",
            { r, _ -> Triple(r.getObject("id", UUID::class.java), r.getObject("circle_id", UUID::class.java), r.getTimestamp("expires_at") to r.getTimestamp("used_at")) },
            sha256(token),
        )
        val (inviteId, circleId, expUsed) = rows.firstOrNull() ?: return null
        val (expiresAt, usedAt) = expUsed
        if (usedAt != null || expiresAt.toInstant().isBefore(Instant.now())) return null
        val updated = db.update(
            "UPDATE invites SET used_at=? WHERE id=? AND used_at IS NULL",
            Timestamp.from(Instant.now()), inviteId,
        )
        if (updated == 0) return null
        if (!isMember(circleId, userId))
            db.update("INSERT INTO memberships(circle_id,user_id) VALUES (?,?)", circleId, userId)
        return circleId
    }

    @Transactional
    fun createGrant(circleId: UUID, ownerId: UUID, viewerId: UUID, scope: String, until: Instant?): Grant {
        lockOwner(ownerId)
        if (ownerId == viewerId || (until != null && !until.isAfter(Instant.now())))
            throw ApiException(HttpStatus.BAD_REQUEST, "invalid_grant")
        if (activeGrants(ownerId, scope).any { it.viewerId == viewerId })
            throw ApiException(HttpStatus.CONFLICT, "already_sharing")
        val g = Grant(UUID.randomUUID(), circleId, ownerId, viewerId, scope, Instant.now(), until, null, 1)
        db.update(
            """INSERT INTO grants(id,circle_id,owner_id,viewer_id,scope,valid_from,valid_until,version)
               VALUES (?,?,?,?,?,?,?,?)""",
            g.id, g.circleId, g.ownerId, g.viewerId, g.scope,
            Timestamp.from(g.validFrom), until?.let { Timestamp.from(it) }, g.version,
        )
        return g
    }

    fun grantById(id: UUID): Grant? = db.query(
        "SELECT * FROM grants WHERE id=?",
        { r, _ -> rowGrant(r) }, id,
    ).firstOrNull()

    fun revokeGrant(id: UUID, ownerId: UUID): Boolean = db.update(
        "UPDATE grants SET revoked_at=?, version=version+1 WHERE id=? AND owner_id=? AND revoked_at IS NULL",
        Timestamp.from(Instant.now()), id, ownerId,
    ) > 0

    private fun rowGrant(r: java.sql.ResultSet) = Grant(
        r.getObject("id", UUID::class.java), r.getObject("circle_id", UUID::class.java),
        r.getObject("owner_id", UUID::class.java), r.getObject("viewer_id", UUID::class.java),
        r.getString("scope"), r.getTimestamp("valid_from").toInstant(),
        r.getTimestamp("valid_until")?.toInstant(), r.getTimestamp("revoked_at")?.toInstant(),
        r.getInt("version"),
    )

    @Transactional
    fun insertEvent(e: StatusEvent, expected: Set<UUID>?): StatusEvent {
        lockOwner(e.subjectId)
        eventByClientId(e.deviceId, e.clientEventId)?.let { return it }
        if (expected != null) {
            val current = activeGrants(e.subjectId)
            if (expected.isEmpty() || current.map { it.id }.toSet() != expected ||
                current.any { !it.activeAt(e.observedAt) })
                throw ApiException(HttpStatus.CONFLICT, "audience_changed")
        }
        db.update(
            """INSERT INTO status_events(id,client_event_id,device_id,subject_id,kind,place_label,observed_at,received_at)
               VALUES (?,?,?,?,?,?,?,?)""",
            e.id, e.clientEventId, e.deviceId, e.subjectId, e.kind, e.placeLabel,
            Timestamp.from(e.observedAt), Timestamp.from(e.receivedAt),
        )
        return e
    }

    fun eventByClientId(deviceId: UUID, clientEventId: UUID): StatusEvent? = db.query(
        "SELECT * FROM status_events WHERE device_id=? AND client_event_id=?",
        { r, _ -> rowEvent(r) }, deviceId, clientEventId,
    ).firstOrNull()

    private fun rowEvent(r: java.sql.ResultSet) = StatusEvent(
        r.getObject("id", UUID::class.java), r.getObject("client_event_id", UUID::class.java),
        r.getObject("device_id", UUID::class.java), r.getObject("subject_id", UUID::class.java),
        r.getString("kind"), r.getString("place_label"),
        r.getTimestamp("observed_at").toInstant(), r.getTimestamp("received_at").toInstant(),
    )

    /**
     * Events visible to [viewerId] right now: a grant from the subject must have been
     * active at observation time AND still be active now. Revocation therefore hides
     * even already-uploaded and queued-then-uploaded events. Membership alone is not enough.
     */
    fun feedFor(viewerId: UUID): List<FeedItem> {
        val now = Timestamp.from(Instant.now())
        return db.query(
            """SELECT e.*, u.display_name AS subject_name FROM status_events e
               JOIN users u ON u.id=e.subject_id
               WHERE EXISTS (SELECT 1 FROM grants g WHERE g.viewer_id=? AND g.owner_id=e.subject_id
                 AND g.scope='STATUS_ONLY' AND g.revoked_at IS NULL
                 AND g.valid_from<=e.observed_at AND g.valid_from<=e.received_at AND g.valid_from<=?
                 AND (g.valid_until IS NULL OR (g.valid_until>? AND g.valid_until>e.observed_at)))
               ORDER BY e.observed_at DESC""",
            { r, _ ->
                val e = rowEvent(r)
                FeedItem(e.subjectId, r.getString("subject_name"), e.kind, e.placeLabel, e.observedAt, e.receivedAt)
            }, viewerId, now, now
        )
    }
}
