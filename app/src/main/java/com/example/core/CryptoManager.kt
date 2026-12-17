package com.example.core

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic utility for TOGETHER:
 * - Client-side AES-256-GCM message encryption/decryption for E2EE rooms
 * - Deterministic safety key fingerprint generation
 * - SHA-256 phone number hashing for privacy-preserving global directory lookup
 */
object CryptoManager {
    private const val E2EE_PREFIX = "E2EE:"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val IV_LENGTH_BYTES = 12

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun generateSafetyFingerprint(chatId: String, memberUids: List<String>): String {
        val sortedMembers = memberUids.sorted().joinToString("|")
        val hash = sha256Hex("TOGETHER_E2EE_V1:$chatId:$sortedMembers").uppercase()
        return "E2EE-${hash.substring(0, 4)}-${hash.substring(4, 8)}-${hash.substring(8, 12)}"
    }

    private fun deriveChatKey(chatId: String, fingerprint: String): SecretKeySpec {
        val seed = "TOGETHER_SESSION_KEY_V1:$chatId:$fingerprint"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(seed.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(digest, "AES")
    }

    fun encryptMessage(plaintext: String, chatId: String, fingerprint: String): String {
        if (plaintext.isBlank()) return plaintext
        return try {
            val key = deriveChatKey(chatId, fingerprint)
            val iv = ByteArray(IV_LENGTH_BYTES).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            val encryptedBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val combined = iv + encryptedBytes
            E2EE_PREFIX + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Exception) {
            plaintext
        }
    }

    fun decryptMessage(payload: String, chatId: String, fingerprint: String): String {
        if (!payload.startsWith(E2EE_PREFIX)) return payload
        return try {
            val encoded = payload.removePrefix(E2EE_PREFIX)
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= IV_LENGTH_BYTES) return payload
            val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
            val cipherText = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
            val key = deriveChatKey(chatId, fingerprint)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Exception) {
            "Encrypted message (verify safety key)"
        }
    }
}
