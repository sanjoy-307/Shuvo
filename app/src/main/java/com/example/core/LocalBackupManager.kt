package com.example.core

import android.util.Base64
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Idea #6: Password-protected AES-256-GCM encrypted JSON backup & restore engine.
 * Lets users transfer local Shuvo AI settings, reminders, shortcuts, budget & memories between phones
 * safely with zero cloud account or login.
 */
object LocalBackupManager {
    private const val MAGIC = "SHUVO_BACKUP_V1:"
    private const val ITERATIONS = 100_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val MAX_BACKUP_CHARS = 250_000

    fun encryptBackup(plainJson: String, passphrase: String): Result<String> = runCatching {
        require(passphrase.trim().length >= 4) { "পাসওয়ার্ড অন্তত ৪ অক্ষরের হতে হবে।" }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { SecureRandom().nextBytes(it) }
        val key = deriveKey(passphrase, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val ciphertext = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))

        val envelope = JSONObject().apply {
            put("v", 1)
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("data", Base64.encodeToString(ciphertext, Base64.NO_WRAP))
        }
        val encoded = MAGIC + Base64.encodeToString(envelope.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        require(encoded.length <= MAX_BACKUP_CHARS) { "ব্যাকআপ ফাইলের আকার সীমার বাইরে।" }
        encoded
    }

    fun decryptBackup(bundle: String, passphrase: String): Result<String> = runCatching {
        val trimmed = bundle.trim()
        require(trimmed.length <= MAX_BACKUP_CHARS) { "ব্যাকআপ ফাইলের আকার সীমার বাইরে।" }
        require(trimmed.startsWith(MAGIC)) { "সঠিক Shuvo AI এনক্রিপ্টেড ব্যাকআপ কোড নয়।" }
        require(passphrase.trim().length >= 4) { "সঠিক পাসওয়ার্ড দিন (অন্তত ৪ অক্ষর)।" }

        val rawB64 = trimmed.removePrefix(MAGIC)
        val envelopeBytes = Base64.decode(rawB64, Base64.NO_WRAP)
        require(Base64.encodeToString(envelopeBytes, Base64.NO_WRAP) == rawB64) {
            "ব্যাকআপ কোড পরিবর্তিত বা ত্রুটিপূর্ণ হয়েছে।"
        }
        val envelope = JSONObject(String(envelopeBytes, Charsets.UTF_8))
        require(envelope.optInt("v", 0) == 1) { "অসমর্থিত ব্যাকআপ ভার্সন।" }

        val saltB64 = envelope.getString("salt")
        val ivB64 = envelope.getString("iv")
        val dataB64 = envelope.getString("data")
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val iv = Base64.decode(ivB64, Base64.NO_WRAP)
        val ciphertext = Base64.decode(dataB64, Base64.NO_WRAP)
        require(
            Base64.encodeToString(salt, Base64.NO_WRAP) == saltB64 &&
                Base64.encodeToString(iv, Base64.NO_WRAP) == ivB64 &&
                Base64.encodeToString(ciphertext, Base64.NO_WRAP) == dataB64
        ) {
            "ব্যাকআপ কোডের এনক্রিপশন তথ্য পরিবর্তিত হয়েছে।"
        }
        require(salt.size == SALT_BYTES && iv.size == IV_BYTES && ciphertext.isNotEmpty()) {
            "ব্যাকআপ কোডের এনক্রিপশন তথ্য ত্রুটিপূর্ণ।"
        }
        val key = deriveKey(passphrase, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        val plain = cipher.doFinal(ciphertext)
        String(plain, Charsets.UTF_8)
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, ITERATIONS, KEY_LENGTH_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val derived = factory.generateSecret(spec).encoded
            SecretKeySpec(derived, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
