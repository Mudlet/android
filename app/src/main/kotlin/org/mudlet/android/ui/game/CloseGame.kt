package org.mudlet.android.ui.game

import android.content.res.Resources
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.mudlet.android.R
import org.mudlet.android.ui.EngineClient

/**
 * Has the engine close the open game [game], as each of the app's ways to close one does: its refusal shows in
 * [snackbars], and [onAnswer] is told whether it closed.
 */
fun closeGame(game: String, scope: CoroutineScope, snackbars: SnackbarHostState, resources: Resources, onAnswer: (closed: Boolean) -> Unit = {}) = EngineClient.closeProfile(game) { error ->
    if (error != null) {
        scope.launch { snackbars.showSnackbar(resources.getString(R.string.game_close_refused, error), withDismissAction = true) }
    }
    onAnswer(error == null)
}

/** The question before the connected game [game] closes, which [onClose] closes and [onDismiss] keeps open. */
@Composable
fun CloseGameQuestion(game: String, onClose: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.game_close_confirm)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.game_close_cancel)) } },
        title = { Text(stringResource(R.string.game_close_title, game)) },
        text = { Text(stringResource(R.string.game_close_text)) },
    )
}
