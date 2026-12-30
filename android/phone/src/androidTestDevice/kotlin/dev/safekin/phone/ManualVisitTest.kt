package dev.safekin.phone

import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.safekin.domain.Access
import dev.safekin.domain.Metric
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Clean, isolated phone only. Never accept a system permission or open an external destination. */
@RunWith(AndroidJUnit4::class)
class ManualVisitTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun find(text: String, partial: Boolean = false): SemanticsNodeInteraction {
        ui.waitUntil(25_000) {
            ui.onAllNodesWithText(text, substring = partial).fetchSemanticsNodes().size == 1
        }
        return ui.onNodeWithText(text, substring = partial)
    }

    private fun tap(text: String, partial: Boolean = false) {
        val button = find(text, partial)
        ui.waitUntil(10_000) { runCatching { button.assertIsEnabled() }.isSuccess }
        if (hasAnyAncestor(hasScrollAction()).matches(button.fetchSemanticsNode())) {
            button.performScrollTo()
            ui.waitForIdle()
        }
        button.assertIsDisplayed().performClick()
    }

    @Test
    fun declineHealthAccessThenUseJournalAndReviewWithoutExportOrAccount() {
        val repo = (ui.activity.application as SafeKin).history
        fun assertLocalOnly() {
            runBlocking {
                val profile = repo.profile()
                assertTrue(profile.imports.isEmpty())
                assertFalse(profile.history || profile.background)
                assertTrue(repo.access().granted.isEmpty())
            }
        }
        tap("Start without permissions")
        find("Your overview")
        ui.runOnIdle {
            val flags = ui.activity.window.attributes.flags
            assertTrue(flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        }
        assertLocalOnly()
        val host = ui.activity
        ui.runOnUiThread { host.showLargeText() }
        find("Navigate · Home", true)
        tap("Choose Health Connect access")
        find("Steps").assertIsOff()
        tap("Steps")
        find("Allow this read?")
        val disclosure = "You can decline and continue with manual entries."
        ui.onNodeWithText(disclosure, substring = true, useUnmergedTree = true)
            .assertCompleteText("Steps disclosure")
        val warning = find(disclosure, true)
        warning.performScrollTo().assertIsDisplayed()
        find("Continue").assertHasClickAction().assertHeightIsAtLeast(48.dp)
        find("Cancel").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performTouchInput {
            click()
        }
        find("Steps").assertIsOff()
        assertLocalOnly()
        tap("Show vital signs", true)
        find("Blood oxygen").assertIsOff()
        find("Respiratory rate").assertIsOff()
        tap("Blood oxygen")
        find("Allow this read?")
        find("Individual oxygen readings.", true)
        tap("Cancel")
        find("Blood oxygen").assertIsOff()
        assertLocalOnly()
        // Model a retained Android grant after local erasure. The OS itself stays ungranted.
        ui.runOnUiThread {
            val model = ViewModelProvider(host)[VisitModel::class.java]
            val retained = Access(available = true, granted = setOf(Metric.STEPS))
            val state = model.state.value.copy(access = retained)
            host.setContent { MaterialTheme { PermissionChoices(state, model) } }
        }
        tap("Steps")
        find("Android already allows this read.", true)
        find("Enable").assertHasClickAction()
        tap("Cancel")
        find("Steps").assertIsOff()
        assertLocalOnly()
        ui.runOnUiThread { host.setContent { host.PhoneContent() } }
        find("Your overview")
        tap("Add journal entry")
        val sample = "Synthetic visit question"
        find("Save entry")
        ui.onNode(hasSetTextAction() and hasText("Note or symptom"))
            .performScrollTo()
            .performTextInput(sample)
        tap("Save entry")
        find("Journal entry saved on this phone.")
        find(sample)
        find("1 entry · Page 1")
        // Leave confirmation visible. The final action must still accept a real pointer click.
        tap("Review for visit")
        find("Visit report")
        tap("Choose sections and context")
        find("1 note · Page 1")
        find("0 journal entries · No identifiers")
        find(sample, true).assertIsOff()
        tap(sample, true)
        find("1 journal entry · No identifiers")
        tap("Review selection")
        find("Selected journal entries")
        find(sample, true)
        tap("Enter Visit Mode")
        find("Visit Mode")
        ui.onNodeWithText("Save entry").assertDoesNotExist()
        ui.onNodeWithText("Preview PDF or CSV").assertDoesNotExist()
        tap("Exit Visit Mode")
        tap("Preview PDF or CSV")
        val appendix = find("Include detailed appendix")
        if (isOff().matches(appendix.fetchSemanticsNode())) tap("Include detailed appendix")
        tap("Build exact preview")
        find("Read page as text")
        find("This version allows preview only.", true)
        ui.onNodeWithText("Save a copy").assertDoesNotExist()
        ui.onNodeWithText("Share a copy").assertDoesNotExist()
        assertLocalOnly()
    }
}
