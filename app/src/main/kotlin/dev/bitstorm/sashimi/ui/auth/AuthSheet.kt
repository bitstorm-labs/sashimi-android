package dev.bitstorm.sashimi.ui.auth

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * The sign-in form over the signed-in app: Add Server, and signing in to a saved
 * server again. [viewModel] outlives the sheet, so closing it either way starts
 * the form over.
 */
@Composable
internal fun AuthSheet(
    viewModel: AuthViewModel,
    onCancel: () -> Unit,
    onComplete: () -> Unit,
) {
    val close = {
        viewModel.reset()
        onCancel()
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            AuthScreen(viewModel = viewModel, onCancel = close, onComplete = onComplete)
        }
    }
}
