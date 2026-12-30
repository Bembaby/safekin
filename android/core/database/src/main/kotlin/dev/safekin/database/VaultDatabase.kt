package dev.safekin.database

import android.content.Context
import android.os.UserManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities =
        [
            ProfileRow::class,
            StoreRow::class,
            WriterRow::class,
            CheckpointRow::class,
            RecordRow::class,
            PulseRow::class,
            SampleRow::class,
            SessionRow::class,
            StageRow::class,
            DayRow::class,
            SummaryRow::class,
            SummaryLink::class,
            NoteRow::class,
            CuffRow::class,
            MomentRow::class,
            WatchRow::class
        ],
    exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
    version = 3
)
internal abstract class VaultDatabase : RoomDatabase() {
    abstract fun history(): HistoryDao
}

/** The profile is local to one installation. No account identity participates in key lookup. */
internal object VaultKeys {
    private const val STORE = "AndroidKeyStore"
    private const val MODE = "AES/GCM/NoPadding"

    @Synchronized
    fun open(context: Context, profile: String): Pair<VaultDatabase, ByteArray> {
        check(context.getSystemService(UserManager::class.java).isUserUnlocked)
        require(profile.matches(Regex("[a-z0-9-]{1,40}")))
        System.loadLibrary("sqlcipher")
        val name = "safekin-$profile.db"
        val alias = "safekin.vault.v1.$profile"
        val wrapped = AtomicFile(File(context.noBackupFilesDir, "$profile.vault"))
        val store = KeyStore.getInstance(STORE).apply { load(null) }
        val existing = context.getDatabasePath(name).exists()
        val persisted = wrapped.baseFile.exists() || File(wrapped.baseFile.path + ".bak").exists()
        val key =
            if (persisted) {
                val wrapping = checkNotNull(store.getKey(alias, null) as? SecretKey)
                val bytes = wrapped.readFully()
                require(bytes.size == 60)
                val cipher = Cipher.getInstance(MODE)
                cipher.init(Cipher.DECRYPT_MODE, wrapping, GCMParameterSpec(128, bytes, 0, 12))
                cipher.updateAAD(alias.toByteArray())
                cipher.doFinal(bytes, 12, 48)
            } else {
                // A missing key beside an existing database is a recovery problem.
                check(!existing && !store.containsAlias(alias))
                val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE)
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
                val wrapping = generator.generateKey()
                val cipher = Cipher.getInstance(MODE)
                cipher.init(Cipher.ENCRYPT_MODE, wrapping)
                cipher.updateAAD(alias.toByteArray())
                val secret = ByteArray(32).also(SecureRandom()::nextBytes)
                val file = wrapped.startWrite()
                try {
                    check(cipher.iv.size == 12)
                    file.write(cipher.iv + cipher.doFinal(secret))
                    wrapped.finishWrite(file)
                    secret
                } catch (failure: Throwable) {
                    secret.fill(0)
                    wrapped.failWrite(file)
                    throw failure
                }
            }
        try {
            val db =
                Room.databaseBuilder(context.applicationContext, VaultDatabase::class.java, name)
                    .openHelperFactory(SupportOpenHelperFactory(key))
                    .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                    .build()
            return db to key
        } catch (failure: Throwable) {
            key.fill(0)
            throw failure
        }
    }
}
