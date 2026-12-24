package io.github.itzaeksia.mnemosyne.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Master key in the Android Keystore (hardware-backed where the device supports it).
 * The key is non-exportable; the app can only ask the Keystore to encrypt/decrypt with it.
 */
class AndroidKeystoreKeyWrapper(private val alias: String) : KeyWrapper {

    private val keyStore: KeyStore by lazy { KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) } }

    private val delegate = AesGcmKeyWrapper { existingKey() }

    @Synchronized
    override fun wrap(secret: ByteArray): ByteArray {
        if (existingKey() == null) generateKey()
        return delegate.wrap(secret)
    }

    @Synchronized
    override fun unwrap(wrapped: ByteArray): ByteArray = delegate.unwrap(wrapped)

    @Synchronized
    override fun destroy() {
        if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias)
    }

    private fun existingKey(): SecretKey? = (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey

    private fun generateKey() {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).apply {
            init(spec)
            generateKey()
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
