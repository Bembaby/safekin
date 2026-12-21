package dev.safekin.publisher

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.safekin.client.DailySource
import dev.safekin.client.Login
import dev.safekin.client.TrialException
import dev.safekin.client.TrialSender
import java.io.IOException
import java.net.URI
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class Panel(
    val view: TrialSender.View? = null,
    val notice: String = "Preparing the test phone…",
    val busy: Boolean = false,
    val awaitingComputer: Boolean = false,
    val error: Boolean = false
)

/** A message the wearer can act on when phone records cannot be read. */
internal class RecordsUnavailable(message: String) : IOException(message)

/** The values one source offered for one exact choice. A different choice needs a new read. */
internal data class Review(
    val steps: Boolean,
    val sleep: Boolean,
    val days: Int,
    val planned: List<DailySource.Planned>
)

internal class SenderModel(create: () -> TrialSender) : ViewModel() {
    private val mutable = MutableStateFlow(Panel())
    val state = mutable.asStateFlow()
    private val reviewed = MutableStateFlow<Review?>(null)
    val review = reviewed.asStateFlow()
    private var session: TrialSender? = null
    private var pending: Login? = null

    @Volatile private var relay: ComputerSignIn? = null

    init {
        viewModelScope.launch {
            try {
                val sender = withContext(Dispatchers.IO) { create() }
                session = sender
                mutable.value = Panel(sender.view(), "")
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                mutable.value =
                    Panel(
                        notice =
                            "The test phone could not verify its keys or saved sharing request. Your caregiver may still have access. Use Reset-Android-Family.cmd to discard the local trial.",
                        error = true
                    )
            }
        }
    }

    fun browser(open: (URI) -> Unit) {
        if (mutable.value.busy) return
        val login = session?.begin(Login.Callback.EMULATOR) ?: return
        pending = login
        try {
            open(login.authorization())
        } catch (_: Exception) {
            pending = null
            mutable.update {
                it.copy(error = true, notice = "Chrome is unavailable. Use computer sign-in.")
            }
        }
    }

    fun redirect(uri: URI) {
        val login = pending ?: return
        if (!login.matches(uri)) return
        pending = null
        operation {
            complete(login, uri)
            "Signed in. Check the test account before continuing."
        }
    }

    fun computer() {
        if (mutable.value.busy) return
        pending = null
        operation {
            val login = begin(Login.Callback.DESKTOP)
            ComputerSignIn().use { local ->
                relay = local
                val result =
                    local.await(login) {
                        mutable.update {
                            it.copy(
                                awaitingComputer = true,
                                notice =
                                    "On your computer, open Sign-In-On-Computer.cmd and sign in as wearer."
                            )
                        }
                    }
                complete(login, result)
            }
            "Signed in on this test phone."
        }
    }

    fun cancel() {
        relay?.close()
    }

    /**
     * Shows what this build would send for one choice. The optional import runs first. Nothing is
     * encrypted or sent, and no invitation is created.
     */
    fun read(steps: Boolean, sleep: Boolean, days: Int, import: (suspend () -> Unit)? = null) {
        val sender = session ?: return
        if (mutable.value.busy) return
        reviewed.value = null
        mutable.update { it.copy(busy = true, notice = "Reading phone records…", error = false) }
        viewModelScope.launch {
            try {
                val planned =
                    withContext(Dispatchers.IO) {
                        import?.invoke()
                        sender.preview(steps, sleep, days)
                    }
                reviewed.value = Review(steps, sleep, days, planned)
                val notice =
                    if (planned.isEmpty()) {
                        "No usable day in this range. Nothing can be sent."
                    } else {
                        "Review the days below. Nothing has been sent."
                    }
                mutable.update { it.copy(busy = false, notice = notice, error = planned.isEmpty()) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                val notice =
                    when (failure) {
                        is RecordsUnavailable,
                        is TrialException -> failure.message

                        else -> null
                    } ?: "Phone records could not be read. Check Health Connect and try again."
                mutable.update { it.copy(busy = false, notice = notice, error = true) }
            }
        }
    }

    fun invite(steps: Boolean, sleep: Boolean, days: Int) = operation {
        invite(steps, sleep, days)
        "Invitation created. Send the code only to the intended test viewer."
    }

    fun review() = operation {
        if (review()) {
            "Check the full code on both screens."
        } else {
            "No matching request yet. Use the invitation in the browser first."
        }
    }

    fun approve(digest: String) = operation {
        approve(digest)
        "The server confirmed encrypted delivery."
    }

    fun resumeSharing() = operation {
        resume()
        "Sharing checked. No data was sent. Review the next step."
    }

    fun retry() = operation {
        publish()
        "Delivery confirmed."
    }

    fun change(withdraw: Boolean) = operation {
        prepareChange(withdraw)
        "Review the change before sending it."
    }

    fun stop(all: Boolean) = operation {
        if (all) stopAll() else revoke()
        "The server confirmed that sharing ended."
    }

    private fun operation(block: TrialSender.() -> String) {
        val sender = session ?: return
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, notice = "Working…", error = false) }
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { sender.block() }
                mutable.value =
                    if (sender.cleanupFailed()) {
                        Panel(sender.view(), cleanupWarning, error = true)
                    } else {
                        Panel(sender.view(), result)
                    }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                val view = sender.view()
                val message =
                    when {
                        view.pendingStop() && sender.recoveryUnavailable() ->
                            "Pending. Your caregiver may still have access. Could not save the retry. Keep this app open and retry withdrawal."

                        view.pendingStop() && view.stage() == TrialSender.Stage.SIGN_IN ->
                            "Pending. Sign in with the original wearer account to retry this withdrawal."

                        view.pendingStop() -> {
                            val action =
                                when ((failure as? TrialException)?.status()) {
                                    401,
                                    403 ->
                                        "Sign in again with the same account, then retry withdrawal."

                                    429 -> "Wait a minute, then retry withdrawal."

                                    400,
                                    415 ->
                                        "Check that the sender and service are up to date, then retry withdrawal."

                                    else -> "Check the connection and retry withdrawal."
                                }
                            "Pending. Your caregiver may still have access. $action"
                        }

                        view.edit() != null && failure !is TrialException ->
                            "Delivery pending. Reconnect and retry or stop sharing."

                        sender.cleanupFailed() -> cleanupWarning

                        failure is TrialException ->
                            failure.message ?: "The server rejected the request."

                        failure is RecordsUnavailable ->
                            failure.message ?: "Phone records could not be read."

                        else -> "This step did not complete. Check the family trial and try again."
                    }
                mutable.value = Panel(view, message, error = true)
            } finally {
                relay = null
            }
        }
    }

    private val cleanupWarning =
        "Delivery disabled. Local cleanup could not be verified. You can still revoke access or stop publishing."

    override fun onCleared() {
        pending = null
        relay?.close()
        val current = session ?: return
        val worker = Executors.newSingleThreadExecutor()
        worker.execute { current.close() }
        worker.shutdown()
    }
}
