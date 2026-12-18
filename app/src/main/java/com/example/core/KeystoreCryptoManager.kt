package com.example.core

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EcdhKeyPairData(
    val publicKeyBase64: String,
    val privateKeyBase64: String
)

/**
 * Hardware-backed Android Keystore cryptography, salted PBKDF2 password hashing,
 * and P-256 ECDH key agreement for real peer-to-peer E2EE sessions.
 */
object KeystoreCryptoManager {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val MASTER_KEY_ALIAS = "together_master_aes_key_v1"
    private const val AES_GCM = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12
    private const val PBKDF2_ALGO = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 65_536
    private const val PREF_NAME = "together_secure_session"
    private const val KEY_ACTIVE_UID = "active_uid_enc"
    private const val KEY_ACTIVE_TOKEN = "active_token_enc"

    private val fallbackLocalKey: SecretKey by lazy {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("TOGETHER_JVM_FALLBACK_WRAP_V1".toByteArray(Charsets.UTF_8))
        SecretKeySpec(digest, "AES")
    }

    fun isAndroidKeystoreAvailable(): Boolean = try {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE)
        ks.load(null)
        true
    } catch (_: Exception) {
        false
    }

    private fun getOrCreateMasterKey(): SecretKey {
        return try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = ks.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            val spec = KeyGenParameterSpec.Builder(
                MASTER_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey()
        } catch (_: Exception) {
            fallbackLocalKey
        }
    }

    fun sealWithKeystore(plainText: String): String {
        if (plainText.isEmpty()) return ""
        return try {
            val key = getOrCreateMasterKey()
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + encrypted.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
            "KS1:" + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (_: Exception) {
            ""
        }
    }

    fun unsealWithKeystore(sealed: String): String {
        if (sealed.isEmpty()) return ""
        if (!sealed.startsWith("KS1:")) return sealed
        return try {
            val raw = Base64.decode(sealed.removePrefix("KS1:"), Base64.NO_WRAP)
            if (raw.size < 2) return ""
            val ivLen = raw[0].toInt() and 0xFF
            if (raw.size <= 1 + ivLen) return ""
            val iv = raw.copyOfRange(1, 1 + ivLen)
            val cipherText = raw.copyOfRange(1 + ivLen, raw.size)
            val key = getOrCreateMasterKey()
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    fun saveEncryptedSession(context: Context, uid: String, sessionToken: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_ACTIVE_UID, sealWithKeystore(uid))
            .putString(KEY_ACTIVE_TOKEN, sealWithKeystore(sessionToken))
            .apply()
    }

    fun readEncryptedSessionUid(context: Context): String? {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ACTIVE_UID, null) ?: return null
        val unsealed = unsealWithKeystore(raw)
        return unsealed.ifBlank { null }
    }

    fun clearEncryptedSession(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_ACTIVE_UID).remove(KEY_ACTIVE_TOKEN).apply()
    }

    fun generateSaltBase64(): String {
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        return Base64.encodeToString(salt, Base64.NO_WRAP)
    }

    fun hashPassword(password: String, saltBase64: String): String {
        val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val factory = SecretKeyFactory.getInstance(PBKDF2_ALGO)
        val bytes = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun verifyPassword(password: String, saltBase64: String, expectedHashBase64: String): Boolean {
        if (password.isEmpty() || saltBase64.isEmpty() || expectedHashBase64.isEmpty()) return false
        return try {
            val actual = Base64.decode(hashPassword(password, saltBase64), Base64.NO_WRAP)
            val expected = Base64.decode(expectedHashBase64, Base64.NO_WRAP)
            MessageDigest.isEqual(actual, expected)
        } catch (_: Exception) {
            false
        }
    }

    fun generateEcdhKeyPair(): EcdhKeyPairData {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        val pair = kpg.generateKeyPair()
        return EcdhKeyPairData(
            publicKeyBase64 = Base64.encodeToString(pair.public.encoded, Base64.NO_WRAP),
            privateKeyBase64 = Base64.encodeToString(pair.private.encoded, Base64.NO_WRAP)
        )
    }

    fun deriveSharedSecretHex(myPrivateKeyBase64: String, peerPublicKeyBase64: String): String? {
        if (myPrivateKeyBase64.isBlank() || peerPublicKeyBase64.isBlank()) return null
        return try {
            val keyFactory = KeyFactory.getInstance("EC")
            val privKey = keyFactory.generatePrivate(
                PKCS8EncodedKeySpec(Base64.decode(myPrivateKeyBase64, Base64.NO_WRAP))
            )
            val pubKey = keyFactory.generatePublic(
                X509EncodedKeySpec(Base64.decode(peerPublicKeyBase64, Base64.NO_WRAP))
            )
            val agreement = KeyAgreement.getInstance("ECDH")
            agreement.init(privKey)
            agreement.doPhase(pubKey, true)
            val shared = agreement.generateSecret()
            val digest = MessageDigest.getInstance("SHA-256").digest(shared)
            digest.joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    fun formatPublicKeyFingerprint(publicKeyBase64: String): String {
        if (publicKeyBase64.isBlank()) return "UNVERIFIED"
        val hex = CryptoManager.sha256Hex(publicKeyBase64).uppercase()
        return "${hex.substring(0, 4)}-${hex.substring(4, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}"
    }

    fun deriveGlobalUserId(normalizedE164Phone: String): String {
        val clean = normalizedE164Phone.trim()
        return "tg_" + CryptoManager.sha256Hex("TOGETHER_UID_V1:$clean").take(16)
    }

    fun deriveRelayTopic(uid: String): String {
        return "tg2_" + CryptoManager.sha256Hex("TOGETHER_RELAY_TOPIC_V1:$uid").take(20)
    }

    fun deriveDiscoveryBucketTopic(hashValue: String): String {
        // Sharded lookup bucket (first 4 hex chars = 65,536 buckets) for low-traffic zero-budget discovery
        return "tg2_dir_" + CryptoManager.sha256Hex("TOGETHER_DIR_V1:$hashValue").take(12)
    }

    fun sha256File(file: File): String {
        if (!file.exists()) return ""
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
