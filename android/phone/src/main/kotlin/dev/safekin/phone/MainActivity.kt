package dev.safekin.phone

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import dev.safekin.designsystem.Action
import dev.safekin.designsystem.Detail
import dev.safekin.designsystem.Info
import dev.safekin.designsystem.LocalPalette
import dev.safekin.designsystem.NameStrip
import dev.safekin.designsystem.Panel
import dev.safekin.designsystem.SafeKinSans
import dev.safekin.designsystem.SafeKinTheme
import dev.safekin.designsystem.Secondary
import dev.safekin.designsystem.Title
import dev.safekin.designsystem.stripColor

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val model: VisitModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!EXAMPLE) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        setContent { PhoneContent() }
    }

    @Composable
    internal fun PhoneContent() {
        val state by model.state.collectAsStateWithLifecycle()
        val night =
            when (state.theme) {
                Theme.System -> isSystemInDarkTheme()
                Theme.Dark -> true
                Theme.Light -> false
            }
        SideEffect {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !night
                isAppearanceLightNavigationBars = !night
            }
        }
        SafeKinTheme(night) {
            CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                SafeKinScreens(model, state)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (model.state.value.history != null) model.reload()
    }
}

enum class Destination { Home, History, Journal, Reports, Settings }

@Composable
private fun SafeKinScreens(model: VisitModel, state: PhoneState) {
    val controller = rememberNavController()
    val stack by controller.currentBackStackEntryAsState()
    val current =
        Destination.entries.find { it.name == stack?.destination?.route } ?: Destination.Home
    val setup = state.history?.profile?.onboarded == false
    val showNav = !setup && !state.showing && !state.exporting && state.history != null
    val go: (Destination) -> Unit = { page ->
        if (page != current) {
            model.clearPreview()
            controller.navigate(page.name) {
                popUpTo(Destination.Home.name)
                launchSingleTop = true
            }
        }
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        val message = state.message
        if (message != null && state.history != null) {
            snackbar.showSnackbar(message, "Dismiss", duration = SnackbarDuration.Long)
            model.notice(null)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val messageHeight = maxHeight / 3
        val wide = maxWidth >= 780.dp && LocalDensity.current.fontScale <= 1.2f
        Row {
            if (showNav && wide) SideTabs(current, go)
            Scaffold(bottomBar = { if (showNav && !wide) Navigation(current, go) }) { insets ->
                val edges = LocalLayoutDirection.current
                Column(
                    Modifier.padding(
                        start = insets.calculateStartPadding(edges),
                        end = insets.calculateEndPadding(edges),
                        bottom = insets.calculateBottomPadding()
                    )
                        .consumeWindowInsets(insets)
                        .fillMaxSize()
                        .imePadding(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // The name strip scrolls away. Its color stays behind the system status bar.
                    Spacer(
                        Modifier.fillMaxWidth()
                            .height(insets.calculateTopPadding())
                            .background(stripColor(EXAMPLE))
                    )
                    Box(
                        Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        when {
                            state.history == null ->
                                Column(
                                    Modifier.padding(24.dp),
                                    verticalArrangement = Arrangement.spacedBy(18.dp)
                                ) {
                                    Title("SafeKin", true)
                                    if (state.busy) Info("Opening the encrypted phone store…")
                                    state.message?.let {
                                        Info(it)
                                        Action("Try again") { model.retry() }
                                    }
                                }

                            state.showing && state.visit == null -> {
                                BackHandler { model.exitVisit() }
                                Screen {
                                    Title("Visit paused", true)
                                    Info(
                                        "This report needs a new review. Return the phone to its owner before leaving Visit Mode."
                                    )
                                    Action("Exit Visit Mode") { model.exitVisit() }
                                }
                            }

                            setup ->
                                Screen {
                                    Title("Prepare for your next visit", true)
                                    Info(
                                        if (BuildConfig.BUILD_TYPE == "pilot") {
                                            "Private phone test for US adults 18 and older. No family connection, diagnosis or emergency alerts."
                                        } else if (!EXAMPLE &&
                                            BuildConfig.BUILD_TYPE == "release"
                                        ) {
                                            "For adults 18 and older in the US. SafeKin is not a medical device and does not diagnose, treat, cure, or prevent any medical condition. It sends no alerts. Consult a healthcare professional for medical advice, diagnosis or treatment."
                                        } else {
                                            "For adults 18 and older in the US. This development build is for testing. No diagnosis, disease detection or emergency alerts."
                                        }
                                    )
                                    Panel(highlight = true) {
                                        Title("You choose what to record")
                                        Info(
                                            "Start with a journal or cuff reading. Health Connect is optional. No account or internet connection is needed."
                                        )
                                        Info(
                                            "An encrypted store stays on this phone. Uninstalling can permanently remove the history. Keep original records elsewhere."
                                        )
                                    }
                                    Action("Start without permissions") {
                                        model.permissions(emptySet(), false, false, false)
                                    }
                                    Info("To import later, choose a category under Settings.")
                                }

                            state.exporting && state.visit != null -> {
                                Screen { ReviewCopies(state.visit, model) }
                            }

                            state.showing && state.visit != null -> {
                                BackHandler { model.exitVisit() }
                                Screen {
                                    Title("Visit Mode", true)
                                    Secondary("Exit Visit Mode") { model.exitVisit() }
                                    VisitContent(state.visit)
                                }
                            }

                            else ->
                                // Tabs switch at once. Nothing moves, so there is nothing to wait for.
                                NavHost(
                                    controller,
                                    startDestination = Destination.Home.name,
                                    enterTransition = { EnterTransition.None },
                                    exitTransition = { ExitTransition.None }
                                ) {
                                    composable(Destination.Home.name) {
                                        Screen { Overview(state, model, go) }
                                    }
                                    composable(Destination.History.name) {
                                        Screen { HistoryScreen(state, model) }
                                    }
                                    composable(Destination.Journal.name) {
                                        Screen { JournalScreen(state, model, go) }
                                    }
                                    composable(Destination.Reports.name) {
                                        BackHandler {
                                            if (state.visit != null) {
                                                model.clearPreview()
                                            } else {
                                                go(Destination.Home)
                                            }
                                        }
                                        Screen { ReportsScreen(state, model) }
                                    }
                                    composable(Destination.Settings.name) {
                                        Screen { SettingsScreen(state, model, go) }
                                    }
                                }
                        }
                        if (state.busy) {
                            LinearProgressIndicator(
                                Modifier.fillMaxWidth().align(Alignment.TopCenter)
                            )
                        }
                    }
                    // Reserve layout space so even the last action remains reachable during
                    // feedback.
                    SnackbarHost(
                        snackbar,
                        Modifier.heightIn(max = messageHeight)
                            .verticalScroll(rememberScrollState())
                    )
                }
            }
        }
    }
}

@Composable
private fun Screen(content: @Composable ColumnScope.() -> Unit) {
    Column(
        // An opaque page. Two tabs can overlap for a frame while one replaces the other.
        Modifier.fillMaxSize()
            .background(LocalPalette.current.page)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        NameStrip(
            stringResource(R.string.app_name),
            if (EXAMPLE) "Synthetic data" else "On this phone",
            EXAMPLE
        )
        Column(
            Modifier.widthIn(max = 780.dp)
                .fillMaxWidth()
                .padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            content()
            HorizontalDivider(Modifier.padding(top = 8.dp))
            Detail("For adults 18+. No diagnosis, monitoring or emergency alerts.")
        }
    }
}

private val tabText =
    TextStyle(
        fontFamily = SafeKinSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    )

/** The current page is highlighted. Every label keeps the same weight so nothing shifts. */
@Composable
private fun Tab(
    item: Destination,
    current: Destination,
    go: (Destination) -> Unit,
    modifier: Modifier,
    style: TextStyle = tabText,
    alignment: Alignment = Alignment.Center
) {
    val palette = LocalPalette.current
    val selected = item == current
    Box(
        modifier
            .heightIn(min = 52.dp)
            .clip(MaterialTheme.shapes.small)
            .background(if (selected) palette.mark else Color.Transparent)
            .selectable(selected, role = Role.Tab) { go(item) },
        contentAlignment = alignment
    ) {
        Text(
            item.name,
            Modifier.padding(horizontal = if (alignment == Alignment.CenterStart) 14.dp else 0.dp),
            style = style,
            color = if (selected) palette.onMark else palette.ink,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun SideTabs(current: Destination, go: (Destination) -> Unit) {
    Surface(color = LocalPalette.current.tray) {
        Column(
            Modifier.fillMaxHeight()
                .width(176.dp)
                .safeDrawingPadding()
                .padding(12.dp)
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Destination.entries.forEach { item ->
                Tab(
                    item,
                    current,
                    go,
                    Modifier.fillMaxWidth(),
                    tabText.copy(fontSize = 17.sp, lineHeight = 24.sp),
                    Alignment.CenterStart
                )
            }
        }
    }
}

@Composable
private fun Navigation(current: Destination, go: (Destination) -> Unit) {
    val measurer = rememberTextMeasurer()
    val widest =
        with(LocalDensity.current) {
            Destination.entries.maxOf { measurer.measure(it.name, tabText).size.width }.toDp()
        }
    Surface(color = LocalPalette.current.page) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = LocalPalette.current.edge)
            BoxWithConstraints(Modifier.fillMaxWidth().padding(6.dp)) {
                // Five complete labels or one menu. Never a clipped label.
                if (widest + 6.dp > maxWidth / Destination.entries.size) {
                    Dropdown(
                        buildAnnotatedString {
                            append("Navigate · ")
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                                append(current.name)
                            }
                        },
                        Destination.entries,
                        current,
                        { it.name },
                        go
                    )
                } else {
                    Row(Modifier.selectableGroup()) {
                        Destination.entries.forEach { Tab(it, current, go, Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
