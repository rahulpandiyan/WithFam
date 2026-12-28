package app.withfam.mobile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InviteCodesTest {
    @Test
    fun generatesSixUnambiguousCharacters() {
        repeat(50) {
            val code = InviteCodes.generateShortCode()
            assertEquals(6, code.length)
            assertTrue(code.all { it !in "0O1IL" })
            assertEquals(code, InviteCodes.normalizeInput(code))
        }
    }

    @Test
    fun formatsAndNormalizesLife360StyleCodes() {
        assertEquals("A7K-9M2", InviteCodes.formatDisplayCode("A7K9M2"))
        assertEquals("A7K-9M2", InviteCodes.formatDisplayCode("a7k-9m2"))
        assertEquals("A7K9M2", InviteCodes.normalizeInput("a7k-9m2"))
        assertEquals("A7K9M2", InviteCodes.normalizeInput("  a7k 9m2  "))
        assertEquals("A7K9M2", InviteCodes.normalizeInput("withfam://join/A7K9M2"))
        assertEquals("A7K9M2", InviteCodes.normalizeInput("withfam://join/A7K-9M2?ref=qr"))
    }

    @Test
    fun supportsLegacyUuidAndRejectsInvalidCodes() {
        val uuid = "550e8400-e29b-41d4-a716-446655440000"
        assertEquals(uuid, InviteCodes.normalizeInput(uuid))
        assertNotNull(InviteCodes.normalizeInput(" $uuid "))
        assertEquals(uuid, InviteCodes.formatDisplayCode(uuid))

        assertNull(InviteCodes.normalizeInput(""))
        assertNull(InviteCodes.normalizeInput("ABC12"))      // too short
        assertNull(InviteCodes.normalizeInput("ABC01I"))     // ambiguous chars 0, 1, I
        assertNull(InviteCodes.normalizeInput("not-a-code"))
    }
}
