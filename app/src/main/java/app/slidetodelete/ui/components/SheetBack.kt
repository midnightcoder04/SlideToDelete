package app.slidetodelete.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

/**
 * Inside a bottom sheet whose height changes while it is open: Back always closes it. By itself the sheet stays open on
 * the first Back after such a change.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetBackHandler(state: SheetState, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    BackHandler {
        scope.launch {
            try {
                state.hide()
            } finally {
                onDismiss()
            }
        }
    }
}
