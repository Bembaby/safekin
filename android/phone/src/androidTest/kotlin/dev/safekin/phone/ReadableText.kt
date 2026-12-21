package dev.safekin.phone

import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/** Simulate a small phone locally without changing the device's accessibility settings. */
@OptIn(ExperimentalTestApi::class)
internal fun MainActivity.showLargeText() {
    setContent {
        DeviceConfigurationOverride(
            DeviceConfigurationOverride.ForcedSize(DpSize(320.dp, 640.dp)) then
                DeviceConfigurationOverride.FontScale(2f)
        ) {
            PhoneContent()
        }
    }
}

internal fun SemanticsNodeInteraction.assertCompleteText(label: String) {
    performSemanticsAction(SemanticsActions.GetTextLayoutResult) { read ->
        val results = mutableListOf<TextLayoutResult>()
        assertTrue("Missing layout for $label", read(results))
        val result = results.single()
        // The paragraph may keep the parent's spare width. Inspect the actual lines.
        assertFalse("Vertical clipping in $label", result.didOverflowHeight)
        for (line in 0 until result.lineCount) {
            assertFalse("Ellipsis in $label", result.isLineEllipsized(line))
            assertTrue("Left edge in $label", result.getLineLeft(line) >= -1f)
            assertTrue(
                "Right edge in $label",
                result.getLineRight(line) <= result.size.width + 1f
            )
        }
        assertEquals(
            result.layoutInput.text.length,
            result.getLineEnd(result.lineCount - 1)
        )
    }
}
