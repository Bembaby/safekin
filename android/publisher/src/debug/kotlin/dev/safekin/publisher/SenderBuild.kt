package dev.safekin.publisher

import android.content.Context
import androidx.compose.runtime.Composable
import dev.safekin.client.DailySource

/** The plain test sender. Its manifest has no health permission and it holds no phone records. */
internal object SenderBuild {
    const val NOTICE =
        "Fictional summaries only. This app cannot read Health Connect or personal phone records."
    const val REFUSED = "The synthetic sender runs only on the dedicated Android emulator."

    @Suppress("UNUSED_PARAMETER")
    fun source(context: Context): DailySource = DailySource.bundled()

    fun correction(metric: String) = "Correct latest $metric day"

    /** Nothing to review. The packaged series is public and identical on every install. */
    @Suppress("UNUSED_PARAMETER")
    @Composable
    fun records(
        model: SenderModel,
        steps: Boolean,
        sleep: Boolean,
        days: Int,
        enabled: Boolean
    ): Boolean = true
}
