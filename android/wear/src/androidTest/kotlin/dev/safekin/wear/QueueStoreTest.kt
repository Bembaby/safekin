package dev.safekin.wear

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.safekin.checkin.Outbox
import dev.safekin.link.Pairing
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class QueueStoreTest {
    @Test
    fun restartAndTamper() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val store = QueueStore(app)
        assertNull(store.read())
        val peer = Pairing(UUID.randomUUID(), "synthetic-test", "a".repeat(64), "b".repeat(64))
        val at = Instant.parse("2026-12-07T15:04:22.795Z")
        val box = Outbox(peer.id).mark(at, ZoneOffset.UTC).mark(at, ZoneOffset.ofHours(1))
        val saved = WatchRecord(peer, true, box)
        store.save(saved)
        assertEquals(saved, QueueStore(app).read())
        val file = File(app.noBackupFilesDir, "outbox-v1")
        val bytes = file.readBytes()
        assertFalse(bytes.toString(Charsets.ISO_8859_1).contains(peer.route))
        file.writeBytes(bytes.apply { this[14] = (this[14].toInt() xor 1).toByte() })
        assertTrue(runCatching { QueueStore(app).read() }.isFailure)
        assertTrue(file.exists())
        store.forget()
        assertNull(store.read())
    }
}
