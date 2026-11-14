package com.fishingapp.backend.storage

import java.nio.charset.StandardCharsets.UTF_8
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class ProtectedPushToken(val ciphertext: String, val nonce: String)

interface PushTokenProtector {
    fun protect(token: String, installationId: String): ProtectedPushToken
    fun reveal(protected: ProtectedPushToken, installationId: String): String
}

class AesGcmPushTokenProtector(keyBytes: ByteArray) : PushTokenProtector {
    private val key = SecretKeySpec(keyBytes.copyOf(), "AES")
    private val random = SecureRandom()

    init {
        require(keyBytes.size == AES_KEY_BYTES) { "Push token encryption key must be 32 bytes" }
    }

    override fun protect(token: String, installationId: String): ProtectedPushToken {
        val nonce = ByteArray(GCM_NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
        cipher.updateAAD(installationId.toByteArray(UTF_8))
        val ciphertext = cipher.doFinal(token.toByteArray(UTF_8))
        return ProtectedPushToken(
            ciphertext = Base64.getEncoder().encodeToString(ciphertext),
            nonce = Base64.getEncoder().encodeToString(nonce),
        )
    }

    override fun reveal(protected: ProtectedPushToken, installationId: String): String {
        val nonce = Base64.getDecoder().decode(protected.nonce)
        val ciphertext = Base64.getDecoder().decode(protected.ciphertext)
        require(nonce.size == GCM_NONCE_BYTES) { "Encrypted push token nonce is invalid" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
        cipher.updateAAD(installationId.toByteArray(UTF_8))
        return cipher.doFinal(ciphertext).toString(UTF_8)
    }

    companion object {
        private const val AES_KEY_BYTES = 32
        private const val GCM_NONCE_BYTES = 12
        private const val GCM_TAG_BITS = 128

        fun fromEnvironment(environment: Map<String, String> = System.getenv()): AesGcmPushTokenProtector? {
            val encodedKey = environment["FISHINGAPP_PUSH_TOKEN_KEY"]?.takeIf(String::isNotBlank) ?: return null
            val key = Base64.getDecoder().decode(encodedKey)
            return AesGcmPushTokenProtector(key)
        }
    }
}
