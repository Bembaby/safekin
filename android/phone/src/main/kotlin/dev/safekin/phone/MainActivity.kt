package dev.safekin.phone

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint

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
        MaterialTheme(colorScheme = if (night) dark else light) {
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

private val light =
    lightColorScheme(
        primary = Color(0xff075f58),
        onPrimary = Color.White,
        background = Color(0xfff4f8f5),
        onBackground = Color(0xff142f36),
        surface = Color.White,
        onSurface = Color(0xff142f36),
        primaryContainer = Color(0xffd6f3e9),
        onPrimaryContainer = Color(0xff073f39),
        surfaceContainer = Color.White,
        surfaceContainerLow = Color.White,
        surfaceContainerHigh = Color(0xffebf5f1),
        onSurfaceVariant = Color(0xff435c62),
        secondaryContainer = Color(0xffccefe2),
        onSecondaryContainer = Color(0xff103b3b),
        outline = Color(0xff627c79)
    )
private val dark =
    darkColorScheme(
        primary = Color(0xffa1eed5),
        onPrimary = Color(0xff103b3b),
        primaryContainer = Color(0xff154d47),
        onPrimaryContainer = Color.White,
        background = Color(0xff0c2326),
        surface = Color(0xff162e33),
        surfaceContainer = Color(0xff162e33),
        secondaryContainer = Color(0xff164e46),
        onSecondaryContainer = Color.White
    )

enum class Destination(val icon: ImageVector) {
    Home(Icons.Default.Home),
    History(Icons.AutoMirrored.Filled.List),
    Journal(Icons.Default.Edit),
    Reports(Icons.Default.DateRange),
    Settings(Icons.Default.Settings)
}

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
            if (showNav && wide) {
                NavigationRail {
                    Destination.entries.forEach { item ->
                        NavigationRailItem(
                            selected = item == current,
                            onClick = { go(item) },
                            icon = { Icon(item.icon, null) },
                            label = { Text(item.name) }
                        )
                    }
                }
            }
            Scaffold(bottomBar = { if (showNav && !wide) Navigation(current, go) }) { insets ->
                Column(
                    Modifier.padding(insets).consumeWindowInsets(insets).fillMaxSize().imePadding(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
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
                                    Action("Exit Visit Mode") { model.exitVisit() }
                                    VisitContent(state.visit)
                                }
                            }

                            else ->
                                NavHost(controller, startDestination = Destination.Home.name) {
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
        Modifier.widthIn(max = 780.dp)
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            if (EXAMPLE) {
                "SafeKin Lab  /  Synthetic data"
            } else {
                "${stringResource(
                    R.string.app_name
                )}  /  On this phone"
            },
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            color = MaterialTheme.colorScheme.primary
        )
        content()
        Text("For adults 18+. No diagnosis, monitoring or emergency alerts.", fontSize = 15.sp)
    }
}

@Composable
private fun Navigation(current: Destination, go: (Destination) -> Unit) {
    Surface(shadowElevation = 4.dp) {
        BoxWithConstraints(Modifier.fillMaxWidth().navigationBarsPadding()) {
            if (maxWidth < 376.dp || LocalDensity.current.fontScale > 1.12f) {
                Box(Modifier.padding(8.dp)) {
                    Option("Navigate", Destination.entries, current, { it.name }, go)
                }
            } else {
                NavigationBar(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    Destination.entries.forEach { item ->
                        NavigationBarItem(
                            item == current,
                            onClick = { go(item) },
                            icon = { Icon(item.icon, null) },
                            label = { Text(item.name, fontSize = 13.sp) }
                        )
                    }
                }
            }
        }
    }
}
