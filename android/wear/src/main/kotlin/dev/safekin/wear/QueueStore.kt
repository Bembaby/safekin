package dev.safekin.wear

import android.content.Context
import android.os.UserManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.safekin.checkin.Contract
import dev.safekin.checkin.Outbox
import dev.safekin.link.Pairing
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

internal data class WatchRecord(val peer: Pairing, val active: Boolean, val queue: Outbox) {
    init {
        require(peer.id == queue.pairingId && (active || queue.pending.isEmpty()))
    }
}

@Singleton
internal class QueueStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "outbox-v1"))
    private val alias = "safekin.outbox.v1"
    private val store
        get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun checkUnlocked() =
        check(context.getSystemService(UserManager::class.java).isUserUnlocked)

    private fun key(create: Boolean): SecretKey {
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        check(create && !file.baseFile.exists())
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setKeySize(256)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    @Synchronized
    fun read(): WatchRecord? {
        checkUnlocked()
        val bytes =
            try {
                file.openRead().use {
                    check(it.channel.size() in 29L..8192L)
                    it.readBytes()
                }
            } catch (missing: FileNotFoundException) {
                if (file.baseFile.exists()) throw missing
                return null
            }
        val aead = Cipher.getInstance("AES/GCM/NoPadding")
        aead.init(Cipher.DECRYPT_MODE, key(false), GCMParameterSpec(128, bytes, 0, 12))
        aead.updateAAD(alias.toByteArray())
        val decoded = aead.doFinal(bytes, 12, bytes.size - 12)
        try {
            return DataInputStream(ByteArrayInputStream(decoded)).use { input ->
                require(input.readUnsignedByte() == 1)
                val peer =
                    Pairing(
                        UUID(input.readLong(), input.readLong()),
                        input.readUTF(),
                        input.readUTF(),
                        input.readUTF()
                    )
                val approved = input.readBoolean()
                val next = input.readLong()
                val size = input.readUnsignedByte()
                require(size <= Outbox.CAPACITY)
                val marks =
                    List(size) {
                        Contract.mark(ByteArray(Contract.MARK_BYTES).also { input.readFully(it) })
                    }
                check(input.read() == -1)
                WatchRecord(peer, approved, Outbox(peer.id, next, marks))
            }
        } finally {
            decoded.fill(0)
        }
    }

    @Synchronized
    fun save(record: WatchRecord) {
        checkUnlocked()
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { output ->
            output.writeByte(1)
            output.writeLong(record.peer.id.mostSignificantBits)
            output.writeLong(record.peer.id.leastSignificantBits)
            output.writeUTF(record.peer.route)
            output.writeUTF(record.peer.phone)
            output.writeUTF(record.peer.watch)
            output.writeBoolean(record.active)
            output.writeLong(record.queue.next)
            output.writeByte(record.queue.pending.size)
            for (mark in record.queue.pending) output.write(Contract.encode(mark))
        }
        val clear = buffer.toByteArray()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(true))
        cipher.updateAAD(alias.toByteArray())
        val output =
            try {
                cipher.iv + cipher.doFinal(clear)
            } finally {
                clear.fill(0)
            }
        check(cipher.iv.size == 12 && output.size <= 8192)
        val stream = file.startWrite()
        try {
            stream.write(output)
            stream.fd.sync()
            file.finishWrite(stream)
        } catch (failure: Throwable) {
            file.failWrite(stream)
            throw failure
        }
        check(read() == record)
    }

    @Synchronized
    fun forget() {
        checkUnlocked()
        file.delete()
        check(!file.baseFile.exists())
        store.deleteEntry(alias)
    }
}
