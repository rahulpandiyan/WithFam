package app.withfam.server

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.*
import java.time.Instant
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@org.springframework.context.annotation.Import(TestSchema::class)
class Phase1ApiTest(
    @Autowired val mvc: MockMvc,
    @Autowired val mapper: ObjectMapper,
) {
    private fun session(email: String, name: String): Triple<UUID, String, String> {
        val res = mvc.perform(
            post("/v1/test-sessions").contentType(MediaType.APPLICATION_JSON)
                .content("""{"email":"$email","displayName":"$name"}""")
        ).andExpect(status().isOk).andReturn().response.contentAsString
        val n = mapper.readTree(res)
        return Triple(UUID.fromString(n["userId"].asText()), n["token"].asText(), n["deviceId"].asText())
    }

    private fun auth(token: String) =
        org.springframework.test.web.servlet.request.RequestPostProcessor { it.addHeader("Authorization", "Bearer $token"); it }

    private fun json(res: String): JsonNode = mapper.readTree(res)

    /** A creates circle, invites B; A grants B STATUS_ONLY. Returns (a, b, grantId). */
    private fun connectedPair(tag: String): Triple<Pair<UUID, String>, Pair<UUID, String>, UUID> {
        val a = session("a-$tag@test.local", "A $tag")
        val b = session("b-$tag@test.local", "B $tag")
        val circle = UUID.fromString(json(
            mvc.perform(post("/v1/circles").with(auth(a.second)).contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Fam $tag"}""")).andExpect(status().isOk)
                .andReturn().response.contentAsString)["circleId"].asText())
        val invite = json(
            mvc.perform(post("/v1/circles/$circle/invites").with(auth(a.second)))
                .andExpect(status().isOk).andReturn().response.contentAsString)["inviteToken"].asText()
        mvc.perform(post("/v1/invites/$invite/accept").with(auth(b.second)))
            .andExpect(status().isOk)
        val grant = UUID.fromString(json(
            mvc.perform(post("/v1/grants").with(auth(a.second)).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(mapOf("circleId" to circle, "viewerId" to b.first, "scope" to "STATUS_ONLY"))))
                .andExpect(status().isOk).andReturn().response.contentAsString)["id"].asText())
        return Triple(a.first to a.second, b.first to b.second, grant)
    }

    private fun checkIn(token: String, clientId: UUID, observedAt: Instant, extra: String = ""): String =
        mvc.perform(post("/v1/check-ins").with(auth(token)).contentType(MediaType.APPLICATION_JSON)
            .content("""{"clientEventId":"$clientId","kind":"OK","observedAt":"$observedAt"$extra}"""))
            .andExpect(status().isOk).andReturn().response.contentAsString

    @Test
    fun `authorized viewer sees status-only check-in without coordinates`() {
        val (a, b, _) = connectedPair("happy")
        checkIn(a.second, UUID.randomUUID(), Instant.now())
        val feed = mvc.perform(get("/v1/feed").with(auth(b.second)))
            .andExpect(status().isOk).andReturn().response.contentAsString
        val items = json(feed)
        assertEquals(1, items.size())
        assertEquals(a.first.toString(), items[0]["subjectId"].asText())
        assertFalse(items[0].toString().contains("lat"), "feed must never expose coordinates")
    }

    @Test
    fun `check-in replays idempotently by client event id`() {
        val (a, b, _) = connectedPair("idem")
        val id = UUID.randomUUID()
        val first = checkIn(a.second, id, Instant.now())
        val second = checkIn(a.second, id, Instant.now())
        assertEquals(json(first)["id"].asText(), json(second)["id"].asText())
        val feed = mvc.perform(get("/v1/feed").with(auth(b.second))).andReturn().response.contentAsString
        assertEquals(1, json(feed).size())
    }

    @Test
    fun `check-in with coordinates is rejected for status-only`() {
        val (a, _, _) = connectedPair("coords")
        mvc.perform(post("/v1/check-ins").with(auth(a.second)).contentType(MediaType.APPLICATION_JSON)
            .content("""{"clientEventId":"${UUID.randomUUID()}","kind":"OK","observedAt":"${Instant.now()}","lat":12.97,"lon":77.59}"""))
            .andExpect(status().isUnprocessableEntity)
    }

    @Test
    fun `queued check-in uploaded after revocation never reaches recipient`() {
        val (a, b, grantId) = connectedPair("revoke")
        val observed = Instant.now()
        mvc.perform(delete("/v1/grants/$grantId").with(auth(a.second))).andExpect(status().isOk)
        checkIn(a.second, UUID.randomUUID(), observed) // offline queue drains after revoke
        val feed = mvc.perform(get("/v1/feed").with(auth(b.second))).andReturn().response.contentAsString
        assertEquals(0, json(feed).size())
        mvc.perform(get("/v1/latest/${a.first}").with(auth(b.second))).andExpect(status().isNotFound)
    }

    @Test
    fun `third unauthorized account cannot read feed or latest`() {
        val (a, _, _) = connectedPair("denied")
        val c = session("c-denied@test.local", "C")
        checkIn(a.second, UUID.randomUUID(), Instant.now())
        val feed = mvc.perform(get("/v1/feed").with(auth(c.second))).andReturn().response.contentAsString
        assertEquals(0, json(feed).size())
        mvc.perform(get("/v1/latest/${a.first}").with(auth(c.second))).andExpect(status().isNotFound)
    }

    @Test
    fun `revoking someone elses grant is forbidden and unauthenticated is 401`() {
        val (_, b, grantId) = connectedPair("forbid")
        mvc.perform(delete("/v1/grants/$grantId").with(auth(b.second))).andExpect(status().isForbidden)
        mvc.perform(get("/v1/feed")).andExpect(status().isUnauthorized)
    }
}

class AccessPolicyTest {
    private fun grant(revokedAt: Instant?) = Grant(
        UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
        "STATUS_ONLY", Instant.parse("2026-01-01T00:00:00Z"), null, revokedAt, 1,
    )

    @Test
    fun `revoked grant hides event observed before revocation`() {
        val observed = Instant.parse("2026-01-01T10:00:00Z")
        assertFalse(AccessPolicy.canView(listOf(grant(Instant.parse("2026-01-01T09:00:00Z"))), observed, Instant.parse("2026-01-01T11:00:00Z")))
        assertTrue(AccessPolicy.canView(listOf(grant(null)), observed, Instant.parse("2026-01-01T11:00:00Z")))
    }
}
