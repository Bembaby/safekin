package dev.safekin.phone

import androidx.compose.runtime.Composable
import dev.safekin.link.Pairing

internal fun watchInstructions(app: SafeKin) = WatchInstructions()

@Composable
internal fun ApproveWatch(model: VisitModel, manager: PhoneLink, proposal: Pairing) =
    VerifyWatch(model, manager, proposal)
