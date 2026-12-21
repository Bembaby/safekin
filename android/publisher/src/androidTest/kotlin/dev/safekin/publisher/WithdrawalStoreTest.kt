package dev.safekin.publisher

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.safekin.client.WithdrawalJournal.Pending
import dev.safekin.client.WithdrawalJournal.Scope
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.KeyStore
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WithdrawalStoreTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val alias = "safekin.test.pending." + UUID.randomUUID()
    private val dir = File(app.noBackupFilesDir, alias).also { check(it.mkdir()) }
    private val file = File(dir, WithdrawalStore.FILE)

    private fun store() = WithdrawalStore(dir, alias)

    private val one = Pending(UUID.randomUUID(), UUID.randomUUID(), Scope.GRANT, UUID.randomUUID())
    private val all = Pending(one.owner(), one.device(), Scope.PUBLISHING, null)

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @After
    fun removeTestData() {
        keyStore().deleteEntry(alias)
        file.delete()
        dir.delete()
    }

    @Test
    fun bothScopesSurviveRestartAndOnlyAnExactConfirmationClearsThem() {
        assertNull(store().read())
        for (request in listOf(one, all)) {
            store().save(request)
            val stored = file.readBytes()
            assertEquals(if (request == one) 77 else 61, stored.size)
            for (id in listOfNotNull(request.owner(), request.device(), request.grant())) {
                val plain =
                    ByteBuffer.allocate(16)
                        .putLong(id.mostSignificantBits)
                        .putLong(id.leastSignificantBits)
                        .array()
                assertFalse(stored.asList().windowed(16).contains(plain.asList()))
            }
            assertNull(keyStore().getKey(alias, null).encoded)
            assertEquals(request, store().read())
            store().save(request)
            assertArrayEquals(stored, file.readBytes())
            val other = if (request == one) all else one
            assertTrue(runCatching { store().save(other) }.exceptionOrNull() is IOException)
            assertTrue(runCatching { store().confirmed(other) }.exceptionOrNull() is IOException)
            assertEquals(request, store().read())
            store().confirmed(request)
            assertNull(store().read())
            assertFalse(file.exists())
            assertFalse(keyStore().containsAlias(alias))
        }
    }

    @Test
    fun corruptionLengthAndMissingKeyNeverCreateAnEmptyJournal() {
        store().save(one)
        val original = file.readBytes()
        for (
        changed in
        listOf(
            original.copyOf(78),
            original.copyOf(5),
            original.copyOf().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
        )
        ) {
            file.writeBytes(changed)
            assertTrue(runCatching { store().read() }.exceptionOrNull() is IOException)
            assertTrue(runCatching { store().save(all) }.exceptionOrNull() is IOException)
            assertArrayEquals(changed, file.readBytes())
        }
        file.writeBytes(original)
        keyStore().deleteEntry(alias)
        assertTrue(runCatching { store().read() }.exceptionOrNull() is IOException)
        assertArrayEquals(original, file.readBytes())
    }

    @Test
    fun deletionOfTheFileAloneDoesNotPermitFreshEnrollment() {
        store().save(all)
        assertTrue(file.delete())
        assertTrue(runCatching { store().read() }.exceptionOrNull() is IOException)
        assertTrue(runCatching { store().save(one) }.exceptionOrNull() is IOException)
        assertTrue(keyStore().containsAlias(alias))
    }
}
