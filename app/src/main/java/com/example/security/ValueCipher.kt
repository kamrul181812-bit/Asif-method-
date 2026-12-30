package com.example.security

/**
 * Abstraction for encrypting and decrypting saved clipboard values at rest.
 * Implementations must never log plaintext values or key material.
 */
interface ValueCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(ciphertext: String): String
}
