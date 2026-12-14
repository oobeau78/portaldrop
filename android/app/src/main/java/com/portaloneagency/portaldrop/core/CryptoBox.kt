package com.portaloneagency.portaldrop.core

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedBlob(
    val nonceB64: String,
    val ciphertextB64: String
)

object CryptoBox {
    private const val GCM_TAG_BITS = 128
    private const val NONCE_LEN = 12
    private val secureRandom = SecureRandom()

    fun sha256Prefix12(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(12)
    }

    fun encrypt(plaintext: ByteArray, key: ByteArray, nonceOverride: ByteArray? = null): EncryptedBlob {
        require(key.size == 32) { "AES-256 key must be 32 bytes" }
        val nonce = nonceOverride ?: ByteArray(NONCE_LEN).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, nonce))
        val ciphertextWithTag = cipher.doFinal(plaintext)
        val enc = Base64.getEncoder()
        return EncryptedBlob(
            nonceB64 = enc.encodeToString(nonce),
            ciphertextB64 = enc.encodeToString(ciphertextWithTag)
        )
    }

    fun decrypt(nonceB64: String, ciphertextB64: String, key: ByteArray): ByteArray {
        require(key.size == 32) { "AES-256 key must be 32 bytes" }
        val dec = Base64.getDecoder()
        val nonce = dec.decode(nonceB64)
        val ciphertextWithTag = dec.decode(ciphertextB64)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, nonce))
        return cipher.doFinal(ciphertextWithTag)
    }
}
