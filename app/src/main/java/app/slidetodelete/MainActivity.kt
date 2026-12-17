package app.slidetodelete

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.navigation.AppNavHost
import app.slidetodelete.navigation.AppRoute
import app.slidetodelete.ui.theme.SlideToDeleteTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleOpenRequest(intent)
        setContent {
            SlideToDeleteTheme {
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
                                pendingRoute = pendingRoute,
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

    /** A notification asked to open a screen (e.g. compression results). Handled once. */
    private fun handleOpenRequest(intent: Intent?) {
        if (intent?.getStringExtra(EXTRA_OPEN) == OPEN_COMPRESS) {
            intent.removeExtra(EXTRA_OPEN)
            viewModel.openRoute(AppRoute.Compress())
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onResume(this)
    }

    companion object {
        const val EXTRA_OPEN = "app.slidetodelete.OPEN"
        const val OPEN_COMPRESS = "compress"
    }
}
