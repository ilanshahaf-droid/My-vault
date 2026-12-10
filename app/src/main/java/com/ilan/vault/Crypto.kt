package com.ilan.vault

import android.util.Base64
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * All cryptography of the vault.
 *
 * Design (same idea as Bitwarden / 1Password):
 *  - A random 256-bit "vault key" (DEK) encrypts the data with AES-256-GCM.
 *  - The master password is stretched with PBKDF2-HMAC-SHA256 (600,000 rounds, OWASP)
 *    into a key (KEK) that only wraps the DEK. The password itself is never stored.
 *  - Optionally, the DEK is also wrapped by a hardware-backed Android Keystore key that
 *    can only be used after a strong biometric check.
 */
object Crypto {
    const val KDF_ITERATIONS = 600_000
    private val rnd = SecureRandom()

    fun random(n: Int): ByteArray = ByteArray(n).also { rnd.nextBytes(it) }

    fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    class Sealed(val iv: ByteArray, val ct: ByteArray)

    fun seal(key: ByteArray, plain: ByteArray, aad: String): Sealed {
        val iv = random(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(aad.toByteArray())
        return Sealed(iv, c.doFinal(plain))
    }

    /** Throws if the key is wrong or the data was tampered with (GCM tag check). */
    fun open(key: ByteArray, iv: ByteArray, ct: ByteArray, aad: String): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(aad.toByteArray())
        return c.doFinal(ct)
    }

    fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
    fun unb64(s: String): ByteArray = Base64.decode(s, Base64.DEFAULT)
}
