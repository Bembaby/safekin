package dev.safekin.phone

import android.content.Context
import androidx.compose.runtime.Composable
import dev.safekin.domain.LocalHistory

const val WATCH_ENABLED = false

fun platformCompanion(context: Context, history: LocalHistory): PhoneCompanion =
    object : PhoneCompanion {}

@Composable
fun WatchPanel(model: VisitModel) = Unit
