package dev.safekin.phone

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import dev.safekin.designsystem.Action
import dev.safekin.link.Pairing
import dev.safekin.link.virtualLab

internal fun watchInstructions(app: SafeKin) = if (virtualLab(app)) {
    WatchInstructions(
        introduction = "Practice with the dedicated watch emulator. Fictional times only.",
        disclosure =
            "This synthetic exercise uses a cable through this computer. " +
                "It skips phone authentication for the emulator only. " +
                "Your watch sends marked times to this phone. No emergency or family notifications.",
        needsLock = false
    )
} else {
    WatchInstructions()
}

@Composable
internal fun ApproveWatch(model: VisitModel, manager: PhoneLink, proposal: Pairing) {
    if (virtualLab(LocalContext.current)) {
        Action("Codes match on emulator") { manager.acceptLocally(proposal) }
    } else {
        VerifyWatch(model, manager, proposal)
    }
}
