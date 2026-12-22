package dev.safekin.phone

import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.safekin.designsystem.Action
import dev.safekin.designsystem.Code
import dev.safekin.designsystem.Info
import dev.safekin.designsystem.Panel
import dev.safekin.designsystem.Secondary
import dev.safekin.designsystem.Section
import dev.safekin.designsystem.Title
import dev.safekin.link.Pairing

internal data class WatchInstructions(
    val introduction: String =
        "Optional. Mark a time on your watch and add a note here later. No sensor access or alerts.",
    val disclosure: String =
        "Google Play services can relay encrypted messages through Google servers outside Bluetooth range. Your watch keeps up to 64 waiting marks. It sends marked times to this phone only. No family notifications or alerts.",
    val needsLock: Boolean = true
)

@Composable
fun WatchPanel(model: VisitModel) {
    val app = LocalContext.current.applicationContext as SafeKin
    val manager = app.companion as PhoneLink
    val state by manager.state.collectAsStateWithLifecycle()
    val name = app.getString(R.string.app_name)
    val instructions = watchInstructions(app)
    var disclose by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var needsLock by remember { mutableStateOf(false) }
    Section("Companion watch") {
        state.message?.let { Info(it) }
        val proposal = state.candidate
        when {
            state.active != null -> {
                Info(
                    "One approved watch. Received marks appear in Journal, never in family sharing or exports."
                )
                Info("To change watches, unlink this one first. Old marks stay in Journal.")
                Secondary("Unlink watch") { remove = true }
            }

            state.open -> {
                if (proposal == null) {
                    Info(
                        "Open $name on your watch. Choose Connect phone and select this phone. Setup lasts three minutes."
                    )
                } else {
                    Info("Compare every group on both screens. Cancel if either code differs.")
                    Panel(highlight = true) {
                        Title("Phone")
                        Code(proposal.phoneCode)
                        Title("Watch")
                        Code(proposal.watchCode)
                    }
                    if (state.accepted) {
                        Info("Choose Codes match on the watch to finish. Both devices must agree.")
                    } else {
                        ApproveWatch(model, manager, proposal)
                    }
                }
                Secondary("Cancel setup") { manager.stop() }
            }

            else -> {
                Info(instructions.introduction)
                if (needsLock || (instructions.needsLock && Build.VERSION.SDK_INT < 30)) {
                    Info(
                        "Set a secure phone screen lock and use Android 11 or later, then try again."
                    )
                }
                Secondary("Pair a watch", !instructions.needsLock || Build.VERSION.SDK_INT >= 30) {
                    disclose = true
                }
            }
        }
    }

    if (disclose) {
        Confirm("Set up one watch?", instructions.disclosure, "Start setup", { disclose = false }) {
            disclose = false
            needsLock = instructions.needsLock && !app.canVerify()
            if (!needsLock) manager.begin()
        }
    }
    if (remove) {
        Confirm(
            "Unlink this watch?",
            "Stop new deliveries to this phone. Old phone marks remain. Remove the link on the watch separately to clear waiting marks.",
            "Unlink",
            { remove = false },
            danger = true
        ) {
            remove = false
            manager.stop()
        }
    }
}

private fun SafeKin.canVerify() = Build.VERSION.SDK_INT >= 30 &&
    getSystemService(KeyguardManager::class.java).isDeviceSecure

@Composable
internal fun VerifyWatch(model: VisitModel, manager: PhoneLink, proposal: Pairing) {
    val activity = LocalActivity.current
    val app = LocalContext.current.applicationContext as SafeKin
    // A dismissed, superseded or expired proposal must not inherit an authentication result.
    var pending by remember(proposal) { mutableStateOf<CancellationSignal?>(null) }
    DisposableEffect(proposal, activity) { onDispose { pending?.cancel() } }
    Action("Verify and approve", pending == null) {
        if (activity == null || Build.VERSION.SDK_INT < 30 || !app.canVerify()) {
            model.notice("A secure screen lock and Android 11 or later are required to pair.")
            return@Action
        }
        val signal = CancellationSignal()
        pending = signal
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                if (pending !== signal || signal.isCanceled) return
                pending = null
                if (app.canVerify()) manager.acceptLocally(proposal)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (pending !== signal || signal.isCanceled) return
                pending = null
                model.notice("Verification cancelled. No watch approved.")
            }
        }
        try {
            BiometricPrompt.Builder(activity)
                .setTitle("Approve this watch")
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
                .build()
                .authenticate(signal, activity.mainExecutor, callback)
        } catch (_: RuntimeException) {
            pending = null
            signal.cancel()
            model.notice("Phone verification is unavailable. No watch approved.")
        }
    }
}
