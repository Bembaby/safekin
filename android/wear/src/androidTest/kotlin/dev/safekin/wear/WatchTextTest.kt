package dev.safekin.wear

import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.wear.compose.material3.MaterialTheme
import dev.safekin.checkin.Outbox
import dev.safekin.link.Pairing
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WatchTextTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun readable(label: String) {
        ui.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(
            SemanticsActions.GetTextLayoutResult
        ) { read ->
            val results = mutableListOf<TextLayoutResult>()
            assertTrue("Missing layout for $label", read(results))
            assertFalse("Text clipped for $label", results.single().hasVisualOverflow)
        }
    }

    private fun press(label: String) {
        val target = ui.onNodeWithText(label)
        target.performScrollTo()
        ui.waitForIdle()
        readable(label)
        target
            .assertIsDisplayed()
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .performTouchInput { click() }
        ui.waitForIdle()
    }

    @OptIn(ExperimentalTestApi::class)
    private fun show(snapshot: WatchState): List<String> {
        val host = ui.activity
        assertTrue(host.resources.configuration.isScreenRound)
        val actions = mutableListOf<String>()
        ui.runOnUiThread {
            host.setContent {
                DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(1.5f)) {
                    MaterialTheme {
                        WatchContent(
                            state = snapshot,
                            onRefresh = { error("Unexpected refresh") },
                            onSearch = { error("Unexpected search") },
                            onSelect = { error("Unexpected select") },
                            onFinish = { actions.add("confirm") },
                            onMark = { actions.add("mark") },
                            onRetry = { actions.add("retry") },
                            onUnlink = { actions.add("unlink") }
                        )
                    }
                }
            }
        }
        return actions
    }

    @Test
    fun enlargedTextKeepsBothCodesAndCancellationReachableBeforeApproval() {
        val peer = Pairing(UUID.randomUUID(), "synthetic-test", "a".repeat(64), "b".repeat(64))
        val saved = WatchRecord(peer, false, Outbox(peer.id))
        val actions = show(WatchState(saved, status = "Compare both codes"))
        for (label in listOf("Phone", peer.phoneCode, "Watch", peer.watchCode)) {
            ui.onNodeWithText(label).performScrollTo().assertIsDisplayed()
            readable(label)
        }
        ui.onNodeWithText("Mark this moment").assertDoesNotExist()
        press("Codes match")
        press("Cancel setup")
        assertEquals(listOf("confirm", "unlink"), actions)
    }

    @Test
    fun enlargedTextKeepsOfflineStatusMarkRetryAndUnlinkReachable() {
        val peer = Pairing(UUID.randomUUID(), "synthetic-test", "a".repeat(64), "b".repeat(64))
        val box = Outbox(peer.id).mark(Instant.parse("2026-12-07T15:04:22Z"), ZoneOffset.UTC)
        val snapshot = WatchState(WatchRecord(peer, true, box), status = "Waiting for phone")
        val actions = show(snapshot)
        readable("Waiting for phone")
        readable("1 pending")
        press("Mark this moment")
        press("Retry")
        press("Unlink watch")
        readable("Waiting marks will be lost. Phone copies stay.")
        press("Keep link")
        assertEquals(listOf("mark", "retry"), actions)
        press("Unlink watch")
        press("Clear and unlink")
        assertEquals(listOf("mark", "retry", "unlink"), actions)
    }
}
