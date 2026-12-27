package com.example.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Salted PBKDF2-HMAC-SHA256 PIN hashing and constant-time verification (Features #13, #51, #52).
 * Maintains backwards-compatible verification for legacy plain SHA-256 hex hashes.
 * Never stores plaintext PINs anywhere on device or cloud.
 */
object PinHasher {
    private const val PBKDF2_PREFIX = "pbkdf2$"
    private const val PBKDF2_ITERATIONS = 100_000
    private const val PBKDF2_KEY_BITS = 256
    private val secureRandom = SecureRandom()

    fun generateSaltHex(numBytes: Int = 16): String {
        val bytes = ByteArray(numBytes)
        secureRandom.nextBytes(bytes)
        return bytes.toHex()
    }

    fun hashPin(pin: String, saltHex: String): String {
        val spec = PBEKeySpec(
            pin.toCharArray(),
            saltHex.toByteArray(Charsets.UTF_8),
            PBKDF2_ITERATIONS,
            PBKDF2_KEY_BITS,
        )
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            "$PBKDF2_PREFIX${factory.generateSecret(spec).encoded.toHex()}"
        } finally {
            spec.clearPassword()
        }
    }

    private fun hashLegacySha256(pin: String, saltHex: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = "$saltHex:$pin".toByteArray(Charsets.UTF_8)
        return digest.digest(input).toHex()
    }

    fun verifyPin(pin: String, saltHex: String, expectedHashHex: String): Boolean {
        if (!isValidPinFormat(pin) || saltHex.isBlank() || expectedHashHex.isBlank()) return false
        val actual = if (expectedHashHex.startsWith(PBKDF2_PREFIX)) {
            hashPin(pin, saltHex).toByteArray(Charsets.UTF_8)
        } else {
            hashLegacySha256(pin, saltHex).toByteArray(Charsets.UTF_8)
        }
        val expected = expectedHashHex.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(actual, expected)
    }

    fun isValidPinFormat(pin: String): Boolean =
        pin.length in 4..8 && pin.all { it in '0'..'9' }

    private fun ByteArray.toHex(): String =
        joinToString("") { "%02x".format(it) }
}
