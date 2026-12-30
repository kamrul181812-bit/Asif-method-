package com.example.security

import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts and decrypts portable local backup payloads with a user-supplied passphrase
 * using PBKDF2WithHmacSHA256 + AES-256-GCM.
 */
object BackupCryptoManager {

    private const val ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val FORMAT_HEADER = "ASIFS_METHOD_BACKUP_V1"

    fun encryptBackup(jsonPlaintext: String, passphrase: CharArray): String {
        require(passphrase.size >= 4) { "Passphrase must be at least 4 characters." }
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }

        val secretKey = deriveKey(passphrase, salt)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        val encrypted = cipher.doFinal(jsonPlaintext.toByteArray(StandardCharsets.UTF_8))

        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val dataB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        return "$FORMAT_HEADER\n$ITERATIONS\n$saltB64\n$ivB64\n$dataB64"
    }

    fun decryptBackup(envelope: String, passphrase: CharArray): String {
        val lines = envelope.trim().lines()
        require(lines.size == 5 && lines[0] == FORMAT_HEADER) {
            "Unrecognized backup file format."
        }
        val iterations = lines[1].toIntOrNull()
            ?: throw IllegalArgumentException("Invalid backup parameters.")
        require(iterations in 10_000..1_000_000) { "Unsupported backup iteration count." }

        val salt = Base64.decode(lines[2], Base64.NO_WRAP)
        val iv = Base64.decode(lines[3], Base64.NO_WRAP)
        val encrypted = Base64.decode(lines[4], Base64.NO_WRAP)

        val secretKey = deriveKey(passphrase, salt, iterations)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        val decrypted = cipher.doFinal(encrypted)
        return String(decrypted, StandardCharsets.UTF_8)
    }

    private fun deriveKey(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int = ITERATIONS
    ): SecretKeySpec {
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_LENGTH_BITS)
        val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, "AES")
    }
}
