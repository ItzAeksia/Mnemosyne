package io.github.itzaeksia.mnemosyne.security

import java.io.File
import java.io.IOException
import java.security.SecureRandom

/**
 * Owns the random passphrase for the encrypted database.
 *
 * The passphrase is 32 random bytes, stored only in wrapped (encrypted) form in a no-backup directory.
 * If the master key disappears (e.g. data restored onto another device), [getOrCreate] throws
 * [KeyUnavailableException]; the app then offers a reset rather than silently creating a new database.
 */
class DatabaseKeyStore(
    private val directory: File,
    private val wrapper: KeyWrapper,
    private val random: SecureRandom = SecureRandom(),
) {
    private val file get() = File(directory, FILE_NAME)

    @Synchronized
    fun getOrCreate(): ByteArray {
        val existing = file
        if (existing.exists()) {
            val wrapped = try {
                existing.readBytes()
            } catch (e: IOException) {
                throw KeyUnavailableException("Could not read wrapped database key", e)
            }
            return wrapper.unwrap(wrapped)
        }
        val passphrase = ByteArray(PASSPHRASE_SIZE).also(random::nextBytes)
        writeAtomically(wrapper.wrap(passphrase))
        return passphrase
    }

    fun exists(): Boolean = file.exists()

    /** Deletes the wrapped passphrase and destroys the master key (crypto-shredding). */
    @Synchronized
    fun destroy() {
        file.delete()
        wrapper.destroy()
    }

    private fun writeAtomically(bytes: ByteArray) {
        directory.mkdirs()
        val tmp = File(directory, "$FILE_NAME.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(file)) {
            tmp.delete()
            throw IOException("Could not store database key")
        }
    }

    companion object {
        const val FILE_NAME = "db.key.wrapped"
        const val PASSPHRASE_SIZE = 32
    }
}
