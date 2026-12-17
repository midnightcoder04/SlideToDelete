package app.slidetodelete.flavor

import android.content.ActivityNotFoundException
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import app.slidetodelete.R
import app.slidetodelete.data.access.AccessRepository
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.data.access.AccessTier
import app.slidetodelete.data.access.AllFilesAccess
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.Serializable
import javax.inject.Inject

/** Tier 3 explanation screen; only exists in the `full` flavor. */
@Serializable
data object AllFilesRoute

/** Flavor-specific UI. The `play` source set has the same object with no all-files UI at all. */
object FlavorUi {
    /** Where to send the user to explain and request all-files access; null where the tier does not exist. */
    val allFilesRoute: Any? = AllFilesRoute

    fun NavGraphBuilder.flavorDestinations(navController: NavHostController) {
        composable<AllFilesRoute> { AllFilesScreen(onBack = { navController.popBackStack() }) }
    }

    @Composable
    fun AllFilesSettingsRow(status: AccessStatus, onClick: () -> Unit) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.all_files_title), style = MaterialTheme.typography.bodyLarge)
                Text(
                    stringResource(R.string.all_files_settings_row_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(16.dp))
            Text(
                stringResource(if (status == AccessStatus.GRANTED) R.string.all_files_on else R.string.all_files_off),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }

    /** Storage map coverage line when the whole shared storage is scanned. */
    @Composable
    fun MapAllFilesNote() {
        Text(
            stringResource(R.string.map_coverage_all),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    @Composable
    fun AllFilesPrompt(onClick: () -> Unit) {
        OutlinedButton(onClick = onClick) { Text(stringResource(R.string.all_files_prompt)) }
    }
}

@HiltViewModel
class AllFilesViewModel @Inject constructor(
    access: AccessRepository,
    private val allFiles: AllFilesAccess,
) : ViewModel() {
    // MainActivity refreshes access on every resume, so returning from system settings updates this.
    val granted: StateFlow<Boolean> = access.state.map { it[AccessTier.ALL_FILES] == AccessStatus.GRANTED }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun requestIntent() = allFiles.requestIntent()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllFilesScreen(onBack: () -> Unit, viewModel: AllFilesViewModel = hiltViewModel()) {
    val granted by viewModel.granted.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.all_files_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            listOf(R.string.all_files_explain_1, R.string.all_files_explain_2, R.string.all_files_explain_3, R.string.all_files_explain_4)
                .forEach { Text(stringResource(it), style = MaterialTheme.typography.bodyLarge) }
            if (granted) {
                Text(stringResource(R.string.all_files_granted), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            }
            Button(
                onClick = {
                    viewModel.requestIntent()?.let {
                        try {
                            context.startActivity(it)
                        } catch (_: ActivityNotFoundException) {
                            // No settings page on this build; the screen keeps showing the current state.
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.all_files_open_settings)) }
        }
    }
}
