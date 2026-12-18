package com.example.core

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic utility for TOGETHER:
 * - Client-side AES-256-GCM message & packet encryption/decryption
 * - Supports ECDH-derived shared session keys as well as deterministic room keys
 * - SHA-256 hashing for identity discovery, file verification, and safety fingerprints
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

    private fun deriveChatKey(chatId: String, fingerprint: String, sharedKeyHex: String = ""): SecretKeySpec {
        val keyBytes = if (sharedKeyHex.length >= 64) {
            sharedKeyHex.take(64).chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        } else {
            val seed = "TOGETHER_SESSION_KEY_V1:$chatId:$fingerprint"
            MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        }
        return SecretKeySpec(keyBytes, "AES")
    }

    fun deriveDirectTopicKey(targetUid: String): SecretKeySpec {
        val seed = "TOGETHER_ENVELOPE_KEY_V1:$targetUid"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return SecretKeySpec(digest, "AES")
    }

    fun encryptMessage(
        plaintext: String,
        chatId: String,
        fingerprint: String,
        sharedKeyHex: String = ""
    ): String {
        if (plaintext.isBlank()) return plaintext
        return try {
            val key = deriveChatKey(chatId, fingerprint, sharedKeyHex)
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

    fun decryptMessage(
        payload: String,
        chatId: String,
        fingerprint: String,
        sharedKeyHex: String = ""
    ): String {
        if (!payload.startsWith(E2EE_PREFIX)) return payload
        return try {
            val encoded = payload.removePrefix(E2EE_PREFIX)
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= IV_LENGTH_BYTES) return payload
            val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
            val cipherText = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
            val key = deriveChatKey(chatId, fingerprint, sharedKeyHex)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Exception) {
            if (sharedKeyHex.isNotBlank()) {
                // Retry with deterministic fallback key in case peer hasn't completed ECDH handshake yet
                decryptMessage(payload, chatId, fingerprint, "")
            } else {
                "Encrypted message (verify safety key)"
            }
        }
    }

    fun deriveSharedAesKey(sharedKeyHex: String): SecretKeySpec? {
        if (sharedKeyHex.length < 64) return null
        return try {
            val keyBytes = sharedKeyHex.take(64).chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            SecretKeySpec(keyBytes, "AES")
        } catch (_: Exception) {
            null
        }
    }

    fun encryptWithKey(plaintext: String, key: SecretKeySpec): String {
        val iv = ByteArray(IV_LENGTH_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS_CONST, iv))
        val encryptedBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return "TG1:" + Base64.encodeToString(iv + encryptedBytes, Base64.NO_WRAP)
    }

    fun encryptEcdhEnvelope(plaintext: String, sharedKeyHex: String, senderPublicKeyBase64: String): String? {
        val key = deriveSharedAesKey(sharedKeyHex) ?: return null
        if (senderPublicKeyBase64.isBlank()) return null
        return try {
            val iv = ByteArray(IV_LENGTH_BYTES).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS_CONST, iv))
            val encryptedBytes = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            "TG2:$senderPublicKeyBase64:" + Base64.encodeToString(iv + encryptedBytes, Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    fun decryptWithKey(payload: String, key: SecretKeySpec): String? {
        if (!payload.startsWith("TG1:")) return null
        return try {
            val combined = Base64.decode(payload.removePrefix("TG1:"), Base64.NO_WRAP)
            if (combined.size <= IV_LENGTH_BYTES) return null
            val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
            val cipherText = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS_CONST, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun extractTg2SenderPublicKey(payload: String): String? {
        if (!payload.startsWith("TG2:")) return null
        val parts = payload.split(":", limit = 3)
        return if (parts.size == 3 && parts[1].isNotBlank()) parts[1] else null
    }

    fun decryptTg2Envelope(payload: String, sharedKeyHex: String): String? {
        if (!payload.startsWith("TG2:")) return null
        val parts = payload.split(":", limit = 3)
        if (parts.size != 3) return null
        val key = deriveSharedAesKey(sharedKeyHex) ?: return null
        return try {
            val combined = Base64.decode(parts[2], Base64.NO_WRAP)
            if (combined.size <= IV_LENGTH_BYTES) return null
            val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
            val cipherText = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS_CONST, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    private const val GCM_TAG_BITS_CONST = GCM_TAG_LENGTH_BITS
}
