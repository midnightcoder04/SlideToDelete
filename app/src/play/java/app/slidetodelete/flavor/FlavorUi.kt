package app.slidetodelete.flavor

import androidx.compose.runtime.Composable
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import app.slidetodelete.data.access.AccessStatus

/** The `play` flavor has no all-files access: no route, no settings row, no prompt. */
object FlavorUi {
    val allFilesRoute: Any? = null

    @Suppress("UnusedReceiverParameter", "UNUSED_PARAMETER")
    fun NavGraphBuilder.flavorDestinations(navController: NavHostController) = Unit

    @Suppress("UNUSED_PARAMETER")
    @Composable
    fun AllFilesSettingsRow(status: AccessStatus, onClick: () -> Unit) = Unit

    @Suppress("UNUSED_PARAMETER")
    @Composable
    fun AllFilesPrompt(onClick: () -> Unit) = Unit

    @Composable
    fun MapAllFilesNote() = Unit
}
