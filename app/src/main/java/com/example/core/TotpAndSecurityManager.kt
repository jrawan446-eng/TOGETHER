package com.example.core

import android.os.Build
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Standard RFC 6238 TOTP (Google Authenticator compatible), RFC 4648 Base32 encoding,
 * one-time backup recovery codes, brute-force rate limiting, and session token helpers.
 *
 * Security notes:
 * - TOTP secrets are generated from CSPRNG (160-bit entropy).
 * - Always seal Base32 secrets with [KeystoreCryptoManager.sealWithKeystore] before persisting.
 * - Track [lastUsedTotpCounter] to prevent replay attacks within the same 30-second window.
 * - Recovery codes are hashed with salted SHA-256 (never persisted in plaintext).
 */
object TotpAndSecurityManager {
    private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    const val TOTP_PERIOD_SECONDS = 30L
    const val TOTP_DIGITS = 6
    const val TOTP_ALLOWED_DRIFT_STEPS = 1
    const val RECOVERY_CODE_COUNT = 8
    const val MAX_FAILED_ATTEMPTS = 5

    private val secureRandom = SecureRandom()

    fun generateTotpSecretBase32(numBytes: Int = 20): String {
        val bytes = ByteArray(numBytes)
        secureRandom.nextBytes(bytes)
        return encodeBase32(bytes)
    }

    fun buildOtpAuthUri(
        accountIdentifier: String,
        secretBase32: String,
        issuer: String = "TOGETHER"
    ): String {
        val cleanIssuer = java.net.URLEncoder.encode(issuer, "UTF-8").replace("+", "%20")
        val cleanLabel = java.net.URLEncoder.encode("$issuer:$accountIdentifier", "UTF-8").replace("+", "%20")
        return "otpauth://totp/$cleanLabel?secret=$secretBase32&issuer=$cleanIssuer&algorithm=SHA1&digits=$TOTP_DIGITS&period=$TOTP_PERIOD_SECONDS"
    }

    fun formatSecretForDisplay(secretBase32: String): String =
        secretBase32.uppercase(Locale.US).filter { it.isLetterOrDigit() }.chunked(4).joinToString(" ")

    fun currentTimeStep(epochMillis: Long = System.currentTimeMillis()): Long =
        (epochMillis / 1000L) / TOTP_PERIOD_SECONDS

    fun generateTotpCode(secretBase32: String, timeStep: Long = currentTimeStep()): String {
        val key = decodeBase32(secretBase32)
        if (key.isEmpty()) return ""
        val counterBytes = ByteBuffer.allocate(8).putLong(timeStep).array()
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(key, "HmacSHA1"))
        val hash = mac.doFinal(counterBytes)
        val offset = hash[hash.size - 1].toInt() and 0x0F
        val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        val otp = binary % 1_000_000
        return otp.toString().padStart(TOTP_DIGITS, '0')
    }

    /**
     * Verifies a 6-digit TOTP code against [secretBase32] with a ±[TOTP_ALLOWED_DRIFT_STEPS] step window
     * and prevents replay by rejecting any matched counter <= [lastUsedCounter].
     *
     * @return The matched time-step counter (> 0) if valid and unused, or `null` if invalid/replayed.
     */
    fun verifyTotpCode(
        secretBase32: String,
        inputCode: String,
        lastUsedCounter: Long = -1L,
        epochMillis: Long = System.currentTimeMillis()
    ): Long? {
        val clean = inputCode.filter { it.isDigit() }
        if (clean.length != TOTP_DIGITS || secretBase32.isBlank()) return null
        val step = currentTimeStep(epochMillis)
        val inputBytes = clean.toByteArray(Charsets.US_ASCII)

        var matchedStep: Long? = null
        for (delta in -TOTP_ALLOWED_DRIFT_STEPS..TOTP_ALLOWED_DRIFT_STEPS) {
            val candidateStep = step + delta
            if (candidateStep < 0L) continue
            val expected = generateTotpCode(secretBase32, candidateStep)
            if (expected.length == TOTP_DIGITS &&
                MessageDigest.isEqual(inputBytes, expected.toByteArray(Charsets.US_ASCII))
            ) {
                if (candidateStep > lastUsedCounter) {
                    matchedStep = candidateStep
                }
            }
        }
        return matchedStep
    }

    fun generateBackupRecoveryCodes(count: Int = RECOVERY_CODE_COUNT): List<String> {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" // Excludes ambiguous 0/O/1/I
        return List(count) {
            val p1 = buildString { repeat(4) { append(chars[secureRandom.nextInt(chars.length)]) } }
            val p2 = buildString { repeat(4) { append(chars[secureRandom.nextInt(chars.length)]) } }
            "$p1-$p2"
        }
    }

    fun normalizeRecoveryCode(raw: String): String =
        raw.trim().uppercase(Locale.US).filter { it.isLetterOrDigit() }

    fun hashRecoveryCode(rawCode: String, saltBase64: String): String {
        val normalized = normalizeRecoveryCode(rawCode)
        return CryptoManager.sha256Hex("TOGETHER_REC_V1:$saltBase64:$normalized")
    }

    fun verifyRecoveryCode(rawCode: String, saltBase64: String, expectedHashHex: String): Boolean {
        if (rawCode.isBlank() || saltBase64.isBlank() || expectedHashHex.isBlank()) return false
        val actual = hashRecoveryCode(rawCode, saltBase64).toByteArray(Charsets.US_ASCII)
        val expected = expectedHashHex.toByteArray(Charsets.US_ASCII)
        return MessageDigest.isEqual(actual, expected)
    }

    fun generateSessionToken(): String {
        val bytes = ByteArray(32)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun hashSessionToken(rawToken: String): String =
        CryptoManager.sha256Hex("TOGETHER_SESSION_V1:$rawToken")

    fun currentDeviceLabel(): String {
        val brand = runCatching { Build.MANUFACTURER }.getOrNull().orEmpty().trim()
            .replaceFirstChar { it.uppercase(Locale.US) }
        val model = runCatching { Build.MODEL }.getOrNull().orEmpty().trim()
        return listOf(brand, model).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Android Device" }
    }

    /**
     * Progressive lockout policy after repeated failed login or 2FA attempts:
     * - 1..4 failures: no lockout
     * - 5 failures: 30 seconds
     * - 6 failures: 2 minutes
     * - 7 failures: 5 minutes
     * - 8+ failures: 15 minutes
     */
    fun computeLockoutUntilMs(failedAttempts: Int, nowMs: Long = System.currentTimeMillis()): Long {
        val durationMs = when {
            failedAttempts < MAX_FAILED_ATTEMPTS -> 0L
            failedAttempts == MAX_FAILED_ATTEMPTS -> 30_000L
            failedAttempts == MAX_FAILED_ATTEMPTS + 1 -> 120_000L
            failedAttempts == MAX_FAILED_ATTEMPTS + 2 -> 300_000L
            else -> 900_000L
        }
        return if (durationMs > 0L) nowMs + durationMs else 0L
    }

    fun formatLockoutRemaining(lockedUntilMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        val remainingSec = ((lockedUntilMs - nowMs) / 1000L).coerceAtLeast(1L)
        return if (remainingSec >= 60L) {
            val mins = remainingSec / 60L
            val secs = remainingSec % 60L
            "${mins}m ${secs}s"
        } else {
            "${remainingSec}s"
        }
    }

    fun encodeBase32(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val result = StringBuilder((data.size * 8 + 4) / 5)
        var buffer = 0
        var bitsLeft = 0
        for (b in data) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                val index = (buffer shr (bitsLeft - 5)) and 0x1F
                result.append(BASE32_ALPHABET[index])
                bitsLeft -= 5
            }
        }
        if (bitsLeft > 0) {
            val index = (buffer shl (5 - bitsLeft)) and 0x1F
            result.append(BASE32_ALPHABET[index])
        }
        return result.toString()
    }

    fun decodeBase32(input: String): ByteArray {
        val clean = input.uppercase(Locale.US).filter { it in BASE32_ALPHABET }
        if (clean.isEmpty()) return ByteArray(0)
        val out = ByteArray((clean.length * 5) / 8)
        var buffer = 0
        var bitsLeft = 0
        var pos = 0
        for (ch in clean) {
            val value = BASE32_ALPHABET.indexOf(ch)
            if (value < 0) continue
            buffer = (buffer shl 5) or value
            bitsLeft += 5
            if (bitsLeft >= 8 && pos < out.size) {
                out[pos++] = ((buffer shr (bitsLeft - 8)) and 0xFF).toByte()
                bitsLeft -= 8
            }
        }
        return out
    }
}
