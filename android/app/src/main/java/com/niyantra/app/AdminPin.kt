package com.niyantra.app

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Only a salted hash of the PIN is stored, as "<salt>:<hash>" in hex. */
object AdminPin {
    fun isValid(pin: String) = pin.length in 4..8 && pin.all { it in '0'..'9' }

    fun create(pin: String): String {
        val salt = ByteArray(16).also(SecureRandom()::nextBytes)
        return hex(salt) + ":" + hex(hash(pin, salt))
    }

    fun matches(pin: String, stored: String): Boolean {
        val (salt, expected) = stored.split(":").map { part ->
            part.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        }
        return MessageDigest.isEqual(hash(pin, salt), expected)
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pin.toCharArray(), salt, 120_000, 256)).encoded

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
}
