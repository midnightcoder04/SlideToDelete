package app.slidetodelete.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.slidetodelete.R
import app.slidetodelete.data.access.AccessStatus
import app.slidetodelete.ui.access.rememberAccessRequester
import app.slidetodelete.ui.components.IconBadge
import app.slidetodelete.ui.theme.SlideToDeleteTheme
import app.slidetodelete.ui.theme.Spacing

@Composable
fun OnboardingRoute(
    onAccessGranted: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val status by viewModel.mediaStatus.collectAsStateWithLifecycle()
    val introSeen by viewModel.introSeen.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val request = rememberAccessRequester(viewModel.permissions, viewModel::onPermissionResult)

    LaunchedEffect(status) {
        // Partial (selected photos only) also proceeds; home then offers "Allow all".
        if (status.hasAccess) onAccessGranted()
    }

    when (introSeen) {
        null -> return // Preferences not read yet (a few milliseconds); avoids flashing the wrong step.
        false -> {
            IntroPager(onDone = viewModel::onIntroDone)
            return
        }
        true -> Unit
    }

    OnboardingScreen(
        status = status,
        onGrant = request,
        onOpenSettings = { context.startActivity(viewModel.appSettingsIntent()) },
    )
}

@Composable
fun OnboardingScreen(
    status: AccessStatus,
    onGrant: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(Spacing.xl),
        verticalArrangement = Arrangement.Center,
    ) {
        IconBadge(
            painterResource(R.drawable.ic_browse),
            size = 72.dp,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Spacer(Modifier.height(Spacing.xl))
        Text(
            text = stringResource(R.string.onboarding_title),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(Spacing.l))
        Text(
            text = stringResource(R.string.onboarding_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.xxl))

        when (status) {
            AccessStatus.PERMANENTLY_DENIED -> {
                Text(
                    text = stringResource(R.string.onboarding_permanently_denied),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.onboarding_open_settings))
                }
                // A dismissed dialog can look like a permanent denial, so still let the user try the dialog.
                TextButton(onClick = onGrant, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.onboarding_try_again))
                }
            }
            AccessStatus.DENIED -> {
                Text(
                    text = stringResource(R.string.onboarding_denied),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(16.dp))
                Button(onClick = onGrant, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.onboarding_try_again))
                }
            }
            else -> Button(onClick = onGrant, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.onboarding_grant), textAlign = TextAlign.Center)
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun OnboardingPreview() {
    SlideToDeleteTheme { OnboardingScreen(AccessStatus.PERMANENTLY_DENIED, {}, {}) }
}
