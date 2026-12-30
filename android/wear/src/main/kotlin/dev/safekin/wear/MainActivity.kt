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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.LocalContentColor
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.Text
import dagger.hilt.android.AndroidEntryPoint
import dev.safekin.designsystem.Code
import dev.safekin.designsystem.DarkPalette
import dev.safekin.designsystem.SafeKinMono
import dev.safekin.designsystem.SafeKinSans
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

// The watch is always dark. The highlighter marks the one thing to press.
private val ink = DarkPalette
private val slate = Color(0xff333945)

@Composable
private fun Words(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.White,
    size: Int = 15,
    weight: FontWeight = FontWeight.Medium,
    font: FontFamily = SafeKinSans
) {
    Text(
        text,
        modifier = modifier.fillMaxWidth(),
        color = color,
        textAlign = TextAlign.Center,
        fontFamily = font,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = (size + 5).sp,
        letterSpacing = 0.sp
    )
}

@Composable
private fun Heading(label: String) {
    Words(
        label,
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        size = 17
    )
}

@Composable
private fun Code(label: String, value: String) {
    Words(label, color = ink.soft)
    Words(value, size = 17, weight = FontWeight.SemiBold, font = SafeKinMono)
}

@Composable
private fun Control(
    label: String,
    primary: Boolean = false,
    enabled: Boolean = true,
    act: () -> Unit
) {
    val content = if (primary) ink.onMark else Color.White
    Button(
        onClick = act,
        enabled = enabled,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = if (primary) ink.mark else slate,
                contentColor = content
            ),
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
    ) {
        // The button dims its own content color when it is disabled.
        Words(
            label,
            color = if (enabled) content else LocalContentColor.current,
            size = 16,
            weight = FontWeight.Bold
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
        Words(stringResource(R.string.app_name), color = ink.soft)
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
                Code("Phone", saved.peer.phoneCode)
                Code("Watch", saved.peer.watchCode)
                Heading("Compare every group. Approve on phone first.")
                Control("Codes match", true, !state.busy) { onFinish() }
                Control("Cancel setup", enabled = !state.busy) { onUnlink() }
            }

            else -> {
                val count = saved.queue.pending.size
                if (count > 0) Words("$count pending", color = ink.pen, size = 16)
                Control("Mark this moment", true, !state.busy) { onMark() }
                if (count > 0) {
                    Control("Retry", enabled = !state.busy && !state.sending) { onRetry() }
                }
                Words(stringResource(R.string.mark_notice), color = ink.soft)
                Control("Unlink watch", enabled = !state.busy) { remove = true }
            }
        }
    }
}
