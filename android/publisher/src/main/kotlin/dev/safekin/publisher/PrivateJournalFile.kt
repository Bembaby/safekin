package dev.safekin.publisher

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * One process owns both stores. Hold this lock across the whole read, check, write and
 * verification.
 */
internal object JournalLock {
    fun <T> run(block: () -> T): T = synchronized(this) {
        try {
            block()
        } catch (_: Exception) {
            throw IOException("The saved test action could not be verified.")
        }
    }
}

/**
 * Caller supplies the app's private no-backup directory and a distinct versioned key per format.
 */
internal class PrivateJournalFile(
    noBackup: File,
    name: String,
    private val alias: String,
    purpose: String,
    private val limit: Int
) {
    private val file = AtomicFile(File(noBackup, name))
    private val context = purpose.toByteArray(Charsets.US_ASCII)

    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun createKey(): SecretKey =
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(
                    alias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }

    fun <T> read(decode: (ByteArray) -> T): T? {
        check(Thread.holdsLock(JournalLock))
        val key = keys().getKey(alias, null) as? SecretKey
        val bytes =
            try {
                file.openRead().use { input ->
                    val size = input.channel.size()
                    check(size in (OVERHEAD + 1L)..(limit + OVERHEAD.toLong()))
                    input.readNBytes(size.toInt()).also {
                        check(it.size.toLong() == size && input.read() == -1)
                    }
                }
            } catch (_: FileNotFoundException) {
                // A remaining key without its file is a failure, never a fresh enrollment.
                check(key == null && !file.baseFile.exists())
                return null
            }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, checkNotNull(key), GCMParameterSpec(128, bytes, 0, IV))
        cipher.updateAAD(context)
        val plain = cipher.doFinal(bytes, IV, bytes.size - IV)
        return try {
            decode(plain)
        } finally {
            plain.fill(0)
        }
    }

    fun write(plain: ByteArray) {
        check(Thread.holdsLock(JournalLock))
        val bytes =
            try {
                check(plain.size in 1..limit)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                val key = keys().getKey(alias, null) as? SecretKey ?: createKey()
                cipher.init(Cipher.ENCRYPT_MODE, key)
                check(cipher.iv.size == IV)
                cipher.updateAAD(context)
                cipher.iv + cipher.doFinal(plain)
            } finally {
                plain.fill(0)
            }
        val out = file.startWrite()
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (error: Exception) {
            file.failWrite(out)
            throw error
        }
    }

    fun discard() {
        check(Thread.holdsLock(JournalLock))
        val store = keys()
        if (store.containsAlias(alias)) store.deleteEntry(alias)
        file.delete()
        check(!file.baseFile.exists() && !store.containsAlias(alias))
    }

    private companion object {
        const val IV = 12
        const val OVERHEAD = IV + 16
    }
}
