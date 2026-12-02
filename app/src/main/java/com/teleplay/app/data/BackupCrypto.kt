package com.teleplay.app.data

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password encryption for backup files, which hold Telegram credentials.
 * Layout: magic, 16-byte salt, 12-byte IV, AES-256-GCM ciphertext.
 */
object BackupCrypto {
    private val MAGIC = "TPBK1".toByteArray()
    private const val SALT = 16
    private const val IV = 12

    fun encrypt(plain: ByteArray, password: String): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(SALT).also(random::nextBytes)
        val iv = ByteArray(IV).also(random::nextBytes)
        return MAGIC + salt + iv + cipher(Cipher.ENCRYPT_MODE, password, salt, iv).doFinal(plain)
    }

    /** Throws IllegalArgumentException for a foreign file, a wrong password or a damaged file. */
    fun decrypt(data: ByteArray, password: String): ByteArray {
        val start = MAGIC.size + SALT + IV
        require(data.size > start && data.copyOf(MAGIC.size).contentEquals(MAGIC)) {
            "This is not a TelePlay backup file."
        }
        val salt = data.copyOfRange(MAGIC.size, MAGIC.size + SALT)
        val iv = data.copyOfRange(MAGIC.size + SALT, start)
        return try {
            cipher(Cipher.DECRYPT_MODE, password, salt, iv).doFinal(data, start, data.size - start)
        } catch (e: java.security.GeneralSecurityException) {
            throw IllegalArgumentException("Wrong password, or the file is damaged.", e)
        }
    }

    private fun cipher(mode: Int, password: String, salt: ByteArray, iv: ByteArray): Cipher {
        val spec = PBEKeySpec(password.toCharArray(), salt, 210_000, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(MAGIC)
        }
    }
}
