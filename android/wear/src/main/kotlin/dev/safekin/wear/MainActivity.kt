package dev.safekin.wear

import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import dagger.hilt.android.AndroidEntryPoint
import dev.safekin.link.Destination
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val model by viewModels<WatchModel>()
    private var showScreen by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent { MaterialTheme { if (showScreen) WatchScreen(model) } }
    }

    override fun onResume() {
        super.onResume()
        showScreen = true
        model.refresh()
    }

    override fun onPause() {
        showScreen = false
        super.onPause()
    }
}

private val mint = Color(0xffa1eed5)
private val teal = Color(0xff19433f)

@Composable
private fun Heading(label: String) {
    Text(
        label,
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        textAlign = TextAlign.Center,
        fontSize = 17.sp,
        lineHeight = 21.sp
    )
}

@Composable
private fun Control(
    label: String,
    primary: Boolean = false,
    enabled: Boolean = true,
    act: () -> Unit
) {
    Button(
        onClick = act,
        enabled = enabled,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = if (primary) mint else teal,
                contentColor = if (primary) Color.Black else Color.White
            ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    ) {
        Text(
            label,
            textAlign = TextAlign.Center,
            fontSize = 15.sp,
            lineHeight = 18.sp,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun WatchScreen(model: WatchModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val view = LocalView.current
    val feedback = rememberCoroutineScope()
    WatchContent(
        state = state,
        onRefresh = model::refresh,
        onSearch = model::search,
        onSelect = model::select,
        onFinish = model::finish,
        onMark = {
            // Closing the screen cancels the feedback, never the ViewModel's local save.
            val saved = model.mark()
            feedback.launch {
                if (saved.await() && view.isShown && view.hasWindowFocus()) {
                    view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                }
            }
        },
        onRetry = model::retry,
        onUnlink = model::unlink
    )
}

@Composable
internal fun WatchContent(
    state: WatchState,
    onRefresh: () -> Unit,
    onSearch: () -> Unit,
    onSelect: (Destination) -> Unit,
    onFinish: () -> Unit,
    onMark: () -> Unit,
    onRetry: () -> Unit,
    onUnlink: () -> Unit
) {
    val saved = state.record
    var remove by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(saved?.active, saved?.peer, state.options, remove, state.status) {
        scroll.scrollTo(0)
    }
    Column(
        Modifier.fillMaxSize()
            .background(Color.Black)
            .verticalScroll(scroll)
            .padding(horizontal = 27.dp, vertical = 35.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(stringResource(R.string.app_name), color = mint, fontSize = 15.sp)
        if (remove) {
            Heading("Clear watch link?")
            Heading("Waiting marks will be lost. Phone copies stay.")
            Control("Keep link") { remove = false }
            Control("Clear and unlink", enabled = !state.busy) {
                remove = false
                onUnlink()
            }
            return@Column
        }
        Heading(if (state.busy) "Working…" else state.status)
        if (state.failed) {
            if (saved != null && saved.queue.pending.isNotEmpty()) {
                Heading("${saved.queue.pending.size} pending at last check")
            }
            Control("Try again", true, !state.busy) { onRefresh() }
            Control("Clear watch", enabled = !state.busy) { remove = true }
            return@Column
        }
        when {
            saved == null -> {
                if (state.options.isEmpty()) {
                    Control("Connect phone", true, !state.busy) { onSearch() }
                } else {
                    state.options.forEach { device ->
                        Control(device.label, true, !state.busy) { onSelect(device) }
                    }
                    Control("Search again", enabled = !state.busy) { onSearch() }
                }
                Heading(stringResource(R.string.setup_notice))
            }

            !saved.active -> {
                Heading("Phone")
                Heading(saved.peer.phoneCode)
                Heading("Watch")
                Heading(saved.peer.watchCode)
                Heading("Compare every group. Approve on phone first.")
                Control("Codes match", true, !state.busy) { onFinish() }
                Control("Cancel setup", enabled = !state.busy) { onUnlink() }
            }

            else -> {
                val count = saved.queue.pending.size
                if (count > 0) Text("$count pending", color = mint, fontSize = 16.sp)
                Control("Mark this moment", true, !state.busy) { onMark() }
                if (count > 0) {
                    Control("Retry", enabled = !state.busy && !state.sending) { onRetry() }
                }
                Text(
                    stringResource(R.string.mark_notice),
                    textAlign = TextAlign.Center,
                    color = Color.LightGray
                )
                Control("Unlink watch", enabled = !state.busy) { remove = true }
            }
        }
    }
}
