package app.withfam.mobile

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Real application-layer AES-256-GCM authenticated encryption & decryption.
 *
 * Envelope format: `wfenc1:<base64url(12-byte IV || ciphertext || 16-byte GCM tag)>`
 *  - Every encrypt() call uses a fresh 12-byte CSPRNG IV (never reused).
 *  - Optional associated data (AAD) cryptographically binds ciphertext to a context
 *    (e.g. `uid`, `circleId`, or field name) so blobs cannot be swapped across records.
 *  - Any 1-bit modification fails GCM tag verification cleanly (returns null).
 */
object WithFamCrypto {
    private const val PREFIX = "wfenc1:"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BYTES = 32
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val DEVICE_KEY_ALIAS = "withfam_aes256_gcm_device_v1"
    private const val CIRCLE_KEY_PREF_PREFIX = "wf_circle_key_v1."
    private val rng = SecureRandom()

    /** Generates a fresh 256-bit symmetric key (for circle E2EE or local sealing). */
    fun generateKey(): ByteArray = ByteArray(KEY_BYTES).also(rng::nextBytes)

    /** Returns true when [value] is already wrapped in our AES-256-GCM envelope. */
    fun isEncrypted(value: String?): Boolean = value != null && value.startsWith(PREFIX)

    /** Encrypts UTF-8 [plaintext] using an explicit 32-byte [keyBytes] and optional [aad]. */
    fun encrypt(plaintext: String, keyBytes: ByteArray, aad: String = ""): String {
        require(keyBytes.size == KEY_BYTES) { "AES-256 requires a 32-byte key" }
        val key = SecretKeySpec(keyBytes, "AES")
        return encryptWithSecretKey(plaintext, key, aad, randomIv = true)
    }

    /** Decrypts a `wfenc1:` envelope using [keyBytes] and [aad]; returns null on tamper/mismatch. */
    fun decrypt(envelope: String, keyBytes: ByteArray, aad: String = ""): String? {
        if (keyBytes.size != KEY_BYTES || !envelope.startsWith(PREFIX)) return null
        val key = SecretKeySpec(keyBytes, "AES")
        return decryptWithSecretKey(envelope, key, aad)
    }

    /** Encrypts using the hardware-backed Android Keystore AES-256-GCM key (never leaves device). */
    fun encryptLocal(plaintext: String, aad: String = ""): String =
        encryptWithSecretKey(plaintext, getOrCreateDeviceKey(), aad, randomIv = false)

    /** Decrypts a local Keystore-sealed `wfenc1:` envelope; returns null on tamper/failure. */
    fun decryptLocal(envelope: String, aad: String = ""): String? {
        if (!envelope.startsWith(PREFIX)) return null
        return runCatching { decryptWithSecretKey(envelope, getOrCreateDeviceKey(), aad) }.getOrNull()
    }

    /** Gets or creates a per-circle 256-bit key stored in Keystore-wrapped EncryptedSharedPreferences. */
    fun getOrCreateCircleKey(context: Context, circleId: String): ByteArray {
        val prefs = EncryptedCheckInQueueStore(context.applicationContext).preferences
        val prefKey = "$CIRCLE_KEY_PREF_PREFIX$circleId"
        val existing = prefs.getString(prefKey, null)
        if (!existing.isNullOrBlank()) {
            val decoded = runCatching { Base64.getUrlDecoder().decode(existing) }.getOrNull()
            if (decoded != null && decoded.size == KEY_BYTES) return decoded
        }
        val created = generateKey()
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(created)
        prefs.edit().putString(prefKey, encoded).apply()
        return created
    }

    /** Exports a circle key as base64url (for encrypted QR/invite exchange between circle devices). */
    fun exportKey(keyBytes: ByteArray): String {
        require(keyBytes.size == KEY_BYTES) { "AES-256 requires a 32-byte key" }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(keyBytes)
    }

    /** Imports a base64url circle key if valid (exactly 32 bytes). */
    fun importKey(encoded: String): ByteArray? =
        runCatching { Base64.getUrlDecoder().decode(encoded.trim()) }
            .getOrNull()
            ?.takeIf { it.size == KEY_BYTES }

    /**
     * Builds an invite QR payload optionally carrying a circle E2EE key in the `#k=` fragment.
     * Fragments stay backwards-compatible with `InviteCodes.normalizeInput(...)` and are never
     * sent in HTTP referers or server path logs.
     */
    fun wrapKeyForInvitePayload(code: String, circleKey: ByteArray): String {
        val base = InviteCodes.qrPayload(code)
        return "$base#k=${exportKey(circleKey)}"
    }

    /** Extracts a 32-byte circle E2EE key from an invite payload's `#k=` fragment, if present. */
    fun unwrapKeyFromInvitePayload(payload: String): ByteArray? {
        if (!payload.contains("#k=")) return null
        val fragment = payload.substringAfter("#k=").substringBefore('&')
        return importKey(fragment)
    }

    private fun getOrCreateDeviceKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(DEVICE_KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            DEVICE_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private fun encryptWithSecretKey(
        plaintext: String,
        key: SecretKey,
        aad: String,
        randomIv: Boolean,
    ): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        if (randomIv) {
            val iv = ByteArray(IV_BYTES).also(rng::nextBytes)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        } else {
            // Android Keystore requires provider-generated IV when randomizedEncryptionRequired=true.
            cipher.init(Cipher.ENCRYPT_MODE, key)
        }
        if (aad.isNotEmpty()) cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val combined = ByteArray(iv.size + ct.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ct, 0, combined, iv.size, ct.size)
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(combined)
    }

    private fun decryptWithSecretKey(
        envelope: String,
        key: SecretKey,
        aad: String,
    ): String? = runCatching {
        val raw = Base64.getUrlDecoder().decode(envelope.removePrefix(PREFIX))
        if (raw.size <= IV_BYTES + 16) return null
        val iv = raw.copyOfRange(0, IV_BYTES)
        val ct = raw.copyOfRange(IV_BYTES, raw.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        if (aad.isNotEmpty()) cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        String(cipher.doFinal(ct), Charsets.UTF_8)
    }.getOrNull()
}
