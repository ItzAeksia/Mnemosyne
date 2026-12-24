package io.github.itzaeksia.mnemosyne.security

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts small secrets (the database passphrase) with a master key.
 * In production the master key lives in the Android Keystore and never leaves secure hardware
 * ([AndroidKeystoreKeyWrapper]). Tests use [SoftwareKeyWrapper].
 */
interface KeyWrapper {
    fun wrap(secret: ByteArray): ByteArray

    /** @throws KeyUnavailableException if the master key is gone or the blob doesn't match it. */
    fun unwrap(wrapped: ByteArray): ByteArray

    /** Irreversibly destroys the master key. Anything wrapped by it becomes unreadable. */
    fun destroy()
}

/** The stored data can no longer be decrypted (e.g. the Keystore key was cleared). Recovery = reset. */
class KeyUnavailableException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** AES-GCM wrapping with an in-memory key. Shares the blob format with the Keystore wrapper: iv(12) | ciphertext+tag. */
class AesGcmKeyWrapper(private val keyProvider: () -> SecretKey?) : KeyWrapper {

    private fun encryptCipher(key: SecretKey): Cipher =
        // No caller-supplied IV: Keystore keys with randomized encryption reject one, and both the Keystore
        // and the JDK provider generate a fresh random 12-byte IV for GCM, read back via cipher.iv.
        Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, key) }

    override fun wrap(secret: ByteArray): ByteArray {
        val key = keyProvider() ?: throw KeyUnavailableException("Master key missing")
        val cipher = encryptCipher(key)
        val iv = cipher.iv
        check(iv.size == IV_SIZE) { "Unexpected IV size" }
        return iv + cipher.doFinal(secret)
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        if (wrapped.size <= IV_SIZE + 16) throw KeyUnavailableException("Wrapped key is corrupt")
        val key = keyProvider() ?: throw KeyUnavailableException("Master key missing")
        return try {
            Cipher.getInstance(TRANSFORMATION).run {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, wrapped, 0, IV_SIZE))
                doFinal(wrapped, IV_SIZE, wrapped.size - IV_SIZE)
            }
        } catch (e: GeneralSecurityException) {
            throw KeyUnavailableException("Wrapped key could not be decrypted", e)
        }
    }

    override fun destroy() = Unit

    companion object {
        const val IV_SIZE = 12
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

/** For tests and JVM-only use. Not used in the app. */
class SoftwareKeyWrapper(keyBytes: ByteArray = ByteArray(32).also(SecureRandom()::nextBytes)) : KeyWrapper {
    @Volatile
    private var key: SecretKey? = SecretKeySpec(keyBytes, "AES")
    private val delegate = AesGcmKeyWrapper { key }

    override fun wrap(secret: ByteArray): ByteArray = delegate.wrap(secret)
    override fun unwrap(wrapped: ByteArray): ByteArray = delegate.unwrap(wrapped)
    override fun destroy() {
        key = null
    }
}
