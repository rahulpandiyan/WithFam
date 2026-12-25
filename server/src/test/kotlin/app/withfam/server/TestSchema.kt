package app.withfam.server

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Profile
import org.springframework.jdbc.core.JdbcTemplate
import javax.sql.DataSource

/** H2-compatible subset of V1__phase1.sql (no PostGIS) for fast HTTP integration tests. */
@TestConfiguration
class TestSchema {
    @Bean
    @Profile("test")
    fun createTestTables(dataSource: DataSource): String {
        val db = JdbcTemplate(dataSource)
        db.execute("CREATE TABLE users(id UUID PRIMARY KEY, display_name VARCHAR, email VARCHAR UNIQUE)")
        db.execute("CREATE TABLE devices(id UUID PRIMARY KEY, user_id UUID, label VARCHAR)")
        db.execute("CREATE TABLE sessions(id UUID PRIMARY KEY, user_id UUID, device_id UUID, token_digest VARCHAR UNIQUE, created_at TIMESTAMP, revoked_at TIMESTAMP)")
        db.execute("CREATE TABLE circles(id UUID PRIMARY KEY, owner_id UUID, name VARCHAR)")
        db.execute("CREATE TABLE memberships(circle_id UUID, user_id UUID, PRIMARY KEY(circle_id,user_id))")
        db.execute("CREATE TABLE invites(id UUID PRIMARY KEY, circle_id UUID, token_digest VARCHAR UNIQUE, created_by UUID, expires_at TIMESTAMP, used_at TIMESTAMP)")
        db.execute("CREATE TABLE grants(id UUID PRIMARY KEY, circle_id UUID, owner_id UUID, viewer_id UUID, scope VARCHAR, valid_from TIMESTAMP, valid_until TIMESTAMP, revoked_at TIMESTAMP, version INT)")
        db.execute("CREATE TABLE status_events(id UUID PRIMARY KEY, client_event_id UUID, device_id UUID, subject_id UUID, kind VARCHAR, place_label VARCHAR, observed_at TIMESTAMP, received_at TIMESTAMP, UNIQUE(device_id,client_event_id))")
        return "created"
    }
}
