package app.withfam.mobile

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class WithFamCryptoTest {

    @Test
    fun `AES-256-GCM round-trips with unique IVs and rejects tampering or wrong AAD`() {
        val key = WithFamCrypto.generateKey()
        val wrongKey = WithFamCrypto.generateKey()
        val secret = "12.9716,77.5946 · KA01AB1234 · O+ Penicillin"

        val enc1 = WithFamCrypto.encrypt(secret, key, aad = "circle-1")
        val enc2 = WithFamCrypto.encrypt(secret, key, aad = "circle-1")

        assertTrue(WithFamCrypto.isEncrypted(enc1))
        assertNotEquals(enc1, enc2, "Each encryption must use a fresh random IV")
        assertFalse(enc1.contains("KA01AB1234"), "Plaintext must never appear in ciphertext")

        // Valid decrypt
        assertEquals(secret, WithFamCrypto.decrypt(enc1, key, aad = "circle-1"))

        // Wrong key fails cleanly
        assertNull(WithFamCrypto.decrypt(enc1, wrongKey, aad = "circle-1"))

        // Wrong AAD (record swap attack) fails cleanly
        assertNull(WithFamCrypto.decrypt(enc1, key, aad = "circle-2"))

        // 1-character tamper inside the ciphertext/tag body must always fail GCM authentication tag
        // (avoid the final base64url char, which may hold unused padding bits).
        val chars = enc1.toCharArray()
        val midIdx = chars.size / 2
        chars[midIdx] = if (chars[midIdx] == 'A') 'B' else 'A'
        assertNull(WithFamCrypto.decrypt(String(chars), key, aad = "circle-1"))

        // Export / import circle key round-trip
        val exported = WithFamCrypto.exportKey(key)
        val imported = WithFamCrypto.importKey(exported)
        assertNotNull(imported)
        assertEquals(secret, WithFamCrypto.decrypt(enc1, imported!!, aad = "circle-1"))

        // Invite QR payload key fragment round-trip (code still parses cleanly!)
        val wrapped = WithFamCrypto.wrapKeyForInvitePayload("A7K9M2", key)
        assertEquals("A7K9M2", InviteCodes.normalizeInput(wrapped))
        val unwrapped = WithFamCrypto.unwrapKeyFromInvitePayload(wrapped)
        assertNotNull(unwrapped)
        assertEquals(secret, WithFamCrypto.decrypt(enc1, unwrapped!!, aad = "circle-1"))
    }
}
