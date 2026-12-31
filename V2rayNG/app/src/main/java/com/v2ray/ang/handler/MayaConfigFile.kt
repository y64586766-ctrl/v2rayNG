package com.v2ray.ang.handler

import com.google.gson.Gson
import com.v2ray.ang.dto.entities.ProfileItem
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class MayaConfig(
    val profile: ProfileItem,
    val locked: Boolean,
    val note: String,
    val expiresAt: Long // 0 means no expiry
) {
    fun isExpired(now: Long = System.currentTimeMillis()): Boolean =
        expiresAt > 0 && now >= expiresAt
}

object MayaConfigFile {
    const val EXTENSION = ".maya"
    private const val IV_SIZE = 12
    private val HEADER = "MAYA1".toByteArray(Charsets.US_ASCII)

    fun encrypt(config: MayaConfig, secret: String): ByteArray {
        val iv = ByteArray(IV_SIZE).also { SecureRandom().nextBytes(it) }
        val cipher = cipher(Cipher.ENCRYPT_MODE, secret, iv)
        val data = Gson().toJson(config).toByteArray(Charsets.UTF_8)
        return HEADER + iv + cipher.doFinal(data)
    }

    /** Returns null if the file is damaged, changed, or made with another key. */
    fun decrypt(file: ByteArray, secret: String): MayaConfig? = runCatching {
        val start = HEADER.size + IV_SIZE
        require(file.size > start)
        require(file.copyOfRange(0, HEADER.size).contentEquals(HEADER))
        val iv = file.copyOfRange(HEADER.size, start)
        val cipher = cipher(Cipher.DECRYPT_MODE, secret, iv)
        val data = cipher.doFinal(file.copyOfRange(start, file.size))
        Gson().fromJson(String(data, Charsets.UTF_8), MayaConfig::class.java)
    }.getOrNull()

    private fun cipher(mode: Int, secret: String, iv: ByteArray): Cipher {
        require(secret.isNotBlank()) { "Missing .maya key" }
        val key = MessageDigest.getInstance("SHA-256")
            .digest(secret.toByteArray(Charsets.UTF_8))
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(HEADER)
        }
    }
}
