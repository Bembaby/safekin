package dev.safekin.phone

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Keep size changes inside this composition. Never change the device's accessibility settings. */
@RunWith(AndroidJUnit4::class)
class LargeTextVisitTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun find(label: String, partial: Boolean = false): SemanticsNodeInteraction {
        val query = ui.onAllNodesWithText(label, substring = partial)
        ui.waitUntil(20_000) { query.fetchSemanticsNodes().size == 1 }
        return ui.onNodeWithText(label, substring = partial)
    }

    private fun checkLabel(label: String, partial: Boolean = false) {
        ui.onNodeWithText(label, substring = partial, useUnmergedTree = true)
            .assertCompleteText(label)
    }

    private fun press(label: String, partial: Boolean = false) {
        val target = find(label, partial)
        ui.waitUntil(10_000) { runCatching { target.assertIsEnabled() }.isSuccess }
        if (hasAnyAncestor(hasScrollAction()).matches(target.fetchSemanticsNode())) {
            target.performScrollTo()
            ui.waitForIdle()
        }
        checkLabel(label, partial)
        target
            .assertIsDisplayed()
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
            .assertWidthIsAtLeast(48.dp)
            .performTouchInput { click() }
        ui.waitForIdle()
    }

    private fun openWithLargeText() {
        val host = ui.activity
        ui.runOnUiThread { host.showLargeText() }
        find("Your overview")
    }

    @Test
    fun enlargedTextPreservesNavigationDateGapsAndReadOnlyVisit() {
        openWithLargeText()
        checkLabel("Your overview")
        checkLabel("3,800 steps")
        checkLabel("No total on Dec 4")
        press("Navigate · Home", true)
        press("History")
        find("History")
        press("Navigate · History", true)
        press("Home")
        press("Prepare visit report")
        press("Review selection")
        press("Enter Visit Mode")
        find("Visit Mode")
        checkLabel("Visit Mode")
        ui.onNodeWithText("Navigate", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Edit selection").assertDoesNotExist()
        press("Exit Visit Mode")
        press("Edit selection")
        find("Choose what to show")
    }

    @Test
    fun estimatedStagesAndGapsRemainReadableWithLargeText() {
        openWithLargeText()
        press("Measurement", true)
        press("Sleep sessions")
        find("Estimated sleep stages")
        checkLabel("Estimated sleep stages")
        checkLabel("REM")
        checkLabel("Light")
        checkLabel("Deep")
        checkLabel("Awake")
        checkLabel("Unclassified")
        checkLabel("0h 15m")
        checkLabel("Stage estimates on 5 of the last 7 closed dates.", true)
        press("Review sleep history")
        find("History")
        checkLabel("No stage estimates recorded.")
        press("Sleep view", true)
        press("REM")
        find("REM time on 5 of 7 dates.")
        checkLabel("REM time on 5 of 7 dates.")
        checkLabel("Stage not reported")
        checkLabel("Longest in this range", true)
        press("Navigate · History", true)
        press("Home")
        press("Measurement", true)
        press("Blood oxygen")
        find("Latest reading", true)
        checkLabel("97 %")
        checkLabel("Latest reading", true)
    }

    @Test
    fun reviewTheEntireErasureWarningAndCancelWithLargeText() {
        openWithLargeText()
        press("Navigate · Home", true)
        press("Settings")
        press("Reset lab examples")
        val question = "Erase the local profile?"
        val warning = "Exported files remain separate."
        find(question).assertIsDisplayed()
        checkLabel(question)
        checkLabel(warning, partial = true)
        val text = find(warning, partial = true)
        if (hasAnyAncestor(hasScrollAction()).matches(text.fetchSemanticsNode())) {
            text.performScrollTo()
        }
        text.assertIsDisplayed()
        find("Erase").assertHasClickAction().assertHeightIsAtLeast(48.dp)
        press("Cancel")
        ui.onNodeWithText(question).assertDoesNotExist()
        find("Reset lab examples").assertIsEnabled()
    }
}
