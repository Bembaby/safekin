package dev.safekin.publisher

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.safekin.client.UploadJournal
import dev.safekin.client.WithdrawalJournal
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UploadStoreTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val alias = "safekin.test.delivery." + UUID.randomUUID()
    private val restrictionAlias = "$alias.stop"
    private val dir = File(app.noBackupFilesDir, alias).also { check(it.mkdir()) }
    private val file = File(dir, UploadStore.FILE)
    private val marker = "fictional-example-" + UUID.randomUUID()
    private val restriction = WithdrawalStore(dir, restrictionAlias)

    private fun store() = UploadStore(dir, restriction, alias)

    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun denied(block: () -> Unit) {
        assertTrue(runCatching(block).exceptionOrNull() is IOException)
    }

    @After
    fun remove() {
        for (id in listOf(alias, restrictionAlias)) keys().deleteEntry(id)
        file.delete()
        File(dir, WithdrawalStore.FILE).delete()
        dir.delete()
    }

    @Test
    fun sealedJournalUsesANewIvForEachAtomicReplacementAndDropsItsKey() {
        assertNull(store().read())
        store().replace(null, marker)
        val original = file.readBytes()
        assertFalse(String(original, Charsets.ISO_8859_1).contains(marker))
        assertNull(keys().getKey(alias, null).encoded)
        assertEquals(marker, store().read())
        store().replace(marker, marker)
        assertFalse(file.readBytes().take(12) == original.take(12))
        val next = "x".repeat(UploadJournal.LIMIT)
        store().replace(marker, next)
        assertTrue(store().read() == next)
        denied { store().replace(next, "x".repeat(UploadJournal.LIMIT + 1)) }
        assertTrue(store().read() == next)
        store().discard()
        assertFalse(file.exists())
        assertFalse(keys().containsAlias(alias))
        assertNull(store().read())
    }

    @Test
    fun aStaleConcurrentWriterCannotReplaceAnAcknowledgedStep() {
        store().replace(null, marker)
        val gate = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val writers =
                listOf("one", "two").map { next ->
                    executor.submit<Boolean> {
                        gate.await(5, TimeUnit.SECONDS)
                        runCatching { store().replace(marker, next) }.isSuccess
                    }
                }
            gate.countDown()
            assertEquals(1, writers.count { it.get(10, TimeUnit.SECONDS) })
            val actual = store().read()
            assertTrue(actual in setOf("one", "two"))
            denied { store().replace(marker, "unexpected") }
            denied { store().replace(null, marker) }
            assertEquals(actual, store().read())
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun failedAuthenticationOrHalfAFileBlocksReadAndEnrollment() {
        store().replace(null, marker)
        val bytes = file.readBytes()
        for (
        bad in
        listOf(
            bytes.copyOf(12),
            bytes.copyOf().apply { this[0] = (first().toInt() xor 1).toByte() },
            bytes.copyOf(bytes.size + 1)
        )
        ) {
            file.writeBytes(bad)
            denied { store().read() }
            denied { store().replace(null, marker) }
            assertArrayEquals(bad, file.readBytes())
        }
        assertTrue(file.delete())
        denied { store().read() }
        denied { store().replace(null, marker) }
        file.writeBytes(bytes)
        keys().deleteEntry(alias)
        denied { store().read() }
        denied { store().replace(null, marker) }
    }

    @Test
    fun aWithdrawalImmediatelyBlocksRestorationAndAllowsIndependentCleanup() {
        store().replace(null, marker)
        val stop =
            WithdrawalJournal.Pending(
                UUID.randomUUID(),
                UUID.randomUUID(),
                WithdrawalJournal.Scope.PUBLISHING,
                null
            )
        restriction.save(stop)
        denied { store().read() }
        denied { store().replace(marker, "later") }
        file.writeBytes(ByteArray(4))
        assertEquals(stop, restriction.read())
        store().discard()
        assertFalse(keys().containsAlias(alias))
        assertFalse(file.exists())
        assertEquals(stop, restriction.read())
        restriction.confirmed(stop)
        assertNull(store().read())
    }
}
