package app.slidetodelete

import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.lifecycleScope
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.data.prefs.ThemeMode
import app.slidetodelete.data.reminders.ReminderKind
import app.slidetodelete.data.swipe.DeckId
import app.slidetodelete.navigation.AppNavHost
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.theme.SlideToDeleteTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Held only until access and preferences are read (no network, typically a few milliseconds).
        splash.setKeepOnScreenCondition { viewModel.uiState.value is RootUiState.Loading }
        if (savedInstanceState == null) {
            handleOpenRequest(intent)
            lifecycleScope.launch(Dispatchers.Default) { AppShortcuts.publish(applicationContext) }
        }
        setContent {
            val appearance by viewModel.appearance.collectAsStateWithLifecycle()
            val dark = when (appearance.theme) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            // System bar icons follow the in-app choice, not only the device setting.
            DisposableEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose { }
            }
            SlideToDeleteTheme(darkTheme = dark, dynamicColor = appearance.dynamicColor) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    val state by viewModel.uiState.collectAsStateWithLifecycle()
                    when (val s = state) {
                        RootUiState.Loading -> Unit
                        is RootUiState.Ready -> {
                            // Decided once; afterwards onboarding navigates to home itself.
                            val startAtHome = rememberSaveable { s.hasMediaAccess }
                            val pendingRoute by viewModel.pendingRoute.collectAsStateWithLifecycle()
                            AppNavHost(
                                startDestination = if (startAtHome) AppRoute.Home else AppRoute.Onboarding,
                                // A widget or notification tap waits until media access exists (onboarding first).
                                pendingRoute = pendingRoute.takeIf { s.hasMediaAccess },
                                onPendingRouteHandled = viewModel::onPendingRouteHandled,
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOpenRequest(intent)
    }

    /** A notification or the widget asked to open a screen. Handled once; unknown values are ignored. */
    private fun handleOpenRequest(intent: Intent?) {
        val open = intent?.getStringExtra(EXTRA_OPEN) ?: return
        intent.getStringExtra(EXTRA_REMINDER)
            ?.let { name -> ReminderKind.entries.firstOrNull { it.name == name } }
            ?.let(viewModel::onReminderOpened)
        val route = routeFor(open, intent.getStringExtra(EXTRA_DECK))
        intent.removeExtra(EXTRA_OPEN)
        intent.removeExtra(EXTRA_REMINDER)
        intent.removeExtra(EXTRA_DECK)
        if (open == OPEN_CONTINUE) viewModel.openLastDeck() else if (route != null) viewModel.openRoute(route)
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResume(this)
    }

    companion object {
        const val EXTRA_OPEN = "app.slidetodelete.OPEN"
        const val EXTRA_REMINDER = "app.slidetodelete.REMINDER"
        const val EXTRA_DECK = "app.slidetodelete.DECK"
        const val OPEN_COMPRESS = "compress"

        /** The auto-shrink summary: the Compress screen, which may finish moving the automatic originals to the trash. */
        const val OPEN_COMPRESS_AUTO = "compress_auto"
        const val OPEN_SWIPE = "swipe"
        const val OPEN_MOVES = "moves"
        const val OPEN_DUPLICATE_FILES = "duplicate_files"
        const val OPEN_SMART = "smart"
        const val OPEN_DECK = "deck"
        const val OPEN_REVIEW = "review"
        const val OPEN_TRASH = "trash"

        /** The deck swiped last; which one that is gets looked up when it is opened. */
        const val OPEN_CONTINUE = "continue"

        /** Maps an [EXTRA_OPEN] value to a screen. Deck keys are validated so a stale key cannot open a broken deck. */
        fun routeFor(open: String, deckKey: String?): AppRoute? = when (open) {
            OPEN_COMPRESS -> AppRoute.Compress()
            OPEN_COMPRESS_AUTO -> AppRoute.Compress(autoTrash = true)
            OPEN_SWIPE -> AppRoute.Swipe
            OPEN_MOVES -> AppRoute.Moves()
            OPEN_DUPLICATE_FILES -> AppRoute.DuplicateFiles
            OPEN_REVIEW -> AppRoute.Review
            OPEN_TRASH -> AppRoute.Trash()
            OPEN_SMART -> AppRoute.SmartCleanup
            OPEN_DECK -> deckKey?.takeIf { DeckId.parse(it) != null }?.let { AppRoute.SwipeDeck(it) } ?: AppRoute.Swipe
            else -> null
        }

        /** Explicit intent that opens [open] in the existing task (single top). */
        fun openIntent(context: Context, open: String, reminder: ReminderKind? = null, deckKey: String? = null): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN, open)
                .apply {
                    if (reminder != null) putExtra(EXTRA_REMINDER, reminder.name)
                    if (deckKey != null) putExtra(EXTRA_DECK, deckKey)
                }
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
