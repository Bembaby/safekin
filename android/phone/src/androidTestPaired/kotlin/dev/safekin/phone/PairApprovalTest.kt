package dev.safekin.phone

import android.app.KeyguardManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import dev.safekin.checkin.Mark
import dev.safekin.checkin.Outcome
import dev.safekin.data.HistoryRepository
import dev.safekin.domain.JournalQuery
import dev.safekin.domain.Note
import dev.safekin.link.Endpoint
import dev.safekin.link.LinkClient
import dev.safekin.link.Pairing
import dev.safekin.link.RPC_PATH
import dev.safekin.link.Route
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A fresh verification emulator creates its own disposable credential. No lab bypass. */
@RunWith(AndroidJUnit4::class)
class PairApprovalTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val automation get() = InstrumentationRegistry.getInstrumentation().uiAutomation

    private fun command(value: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(value))
            .bufferedReader().use { it.readText().trim() }

    private fun tap(label: String) {
        ui.waitUntil(25_000) {
            ui.onAllNodesWithText(label).fetchSemanticsNodes().size == 1
        }
        val node = ui.onNodeWithText(label)
        ui.waitUntil(10_000) { runCatching { node.assertIsEnabled() }.isSuccess }
        if (hasAnyAncestor(hasScrollAction()).matches(node.fetchSemanticsNode())) {
            node.performScrollTo()
        }
        node.performClick()
    }

    private fun checkJournal(history: HistoryRepository, client: LinkClient, peer: Pairing) {
        val time = Instant.ofEpochSecond(Instant.now().epochSecond - 600, 876_000_000)
        val event = Mark(peer.id, UUID.randomUUID(), 1, time, ZoneOffset.ofHoursMinutes(5, 45))
        val sample = "Fictional question for a visit"
        tap("Journal")
        ui.waitUntil(15_000) {
            ui.onAllNodesWithText(
                "No manual entries for these dates."
            ).fetchSemanticsNodes().size ==
                1
        }
        assertEquals(Outcome.STORED, runBlocking { client.deliver(peer, event).outcome })
        tap("Write a note for this moment")
        ui.onNode(hasSetTextAction() and hasText("Note or symptom"))
            .performScrollTo()
            .performTextInput(sample)
        tap("Save entry")
        ui.waitUntil(15_000) {
            ui.onAllNodesWithText(
                "Journal entry saved on this phone."
            ).fetchSemanticsNodes().size ==
                1
        }
        val page = runBlocking { history.journal(JournalQuery(null)) }
        val note = page.entries.single() as Note
        assertEquals(sample, note.text)
        assertEquals(time, note.at)
        assertEquals(event.offset, page.marks.single().offset)
        assertNotNull(page.marks.single().receivedAt)
        tap("Remove moment")
        ui.onNode(hasAnyAncestor(isDialog()) and hasText("Remove")).performClick()
        ui.waitUntil(15_000) {
            ui.onAllNodesWithText("Removed from this phone.").fetchSemanticsNodes().size == 1 &&
                ui.onAllNodesWithText("Watch moments").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(Outcome.REMOVED, runBlocking { client.deliver(peer, event).outcome })
        val after = runBlocking { history.journal(JournalQuery(null)) }
        assertTrue(after.marks.isEmpty())
        assertEquals(note, after.entries.single())
        tap("Settings")
    }

    private fun promptVisible(): Boolean {
        val root = automation.rootInActiveWindow ?: return false
        return root.packageName?.toString() in setOf(
            "com.android.systemui",
            "com.android.settings"
        ) &&
            root.findAccessibilityNodeInfosByText("PIN").isNotEmpty()
    }

    private fun key(code: Int) {
        check(promptVisible())
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            val now = SystemClock.uptimeMillis()
            check(automation.injectInputEvent(KeyEvent(now, now, action, code, 0), true))
        }
    }

    @Test
    fun cancelDoesNotApproveAndCredentialStillRequiresWatchConfirmation() {
        val app = ui.activity.application as SafeKin
        val lock = app.getSystemService(KeyguardManager::class.java)
        // This test cannot set or type a credential on a phone or an existing secured profile.
        check(app.packageName == "dev.safekin.local.paircheck" && Build.HARDWARE == "ranchu")
        check(command("getprop ro.kernel.qemu") == "1")
        check(command("getprop ro.boot.qemu.avd_name") == "SafeKinCheckPhone")
        check(!lock.isDeviceSecure)
        val history = app.history as HistoryRepository
        val phone = app.companion as PhoneLink
        val watch = Endpoint("safekin.test.approval")
        val testPin = (100000 + SecureRandom().nextInt(900000)).toString()
        try {
            command("locksettings set-pin $testPin")
            ui.waitUntil(10_000) { lock.isDeviceSecure }
            tap("Start without permissions")
            tap("Settings")
            tap("Pair a watch")
            tap("Start setup")
            ui.waitUntil(12_000) { phone.state.value.open }
            watch.replace()
            val client = LinkClient(
                watch,
                Route { _, bytes ->
                    Tasks.await(phone.message("test-watch", RPC_PATH, bytes), 12, TimeUnit.SECONDS)
                }
            )
            val peer = runBlocking { client.discover("test-phone") }
            ui.waitUntil(10_000) {
                ui.onAllNodesWithText(peer.phoneCode).fetchSemanticsNodes().size == 1 &&
                    ui.onAllNodesWithText(peer.watchCode).fetchSemanticsNodes().size == 1
            }
            tap("Verify and approve")
            ui.waitUntil(15_000) { promptVisible() }
            key(KeyEvent.KEYCODE_BACK)
            ui.waitUntil(15_000) {
                ui.onAllNodesWithText("Verification cancelled.", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            assertFalse(phone.state.value.accepted)
            assertNull(runBlocking { history.watch() })
            tap("Verify and approve")
            ui.waitUntil(15_000) { promptVisible() }
            for (digit in testPin) key(KeyEvent.KEYCODE_0 + digit.digitToInt())
            if (promptVisible()) key(KeyEvent.KEYCODE_ENTER)
            ui.waitUntil(15_000) { phone.state.value.accepted }
            assertNull(runBlocking { history.watch() })
            runBlocking { client.confirm(peer) }
            assertNotNull(runBlocking { history.watch() })
            checkJournal(history, client, peer)
            tap("Unlink watch")
            tap("Unlink")
            ui.waitUntil(10_000) { phone.state.value.active == null }
            assertNull(runBlocking { history.watch() })
            assertTrue(runBlocking { history.access().granted.isEmpty() })
        } finally {
            if (lock.isDeviceSecure) {
                command("locksettings clear --old $testPin")
                check(!lock.isDeviceSecure)
            }
            watch.forget()
            runBlocking {
                phone.remove()
                history.erase()
            }
        }
    }
}
