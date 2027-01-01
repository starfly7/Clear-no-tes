package io.github.starfly7.clearnotes.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.starfly7.clearnotes.R
import io.github.starfly7.clearnotes.update.UpdateChecker

/**
 * State for one run of the update alert flow, shared by the
 * Settings "Check for updates" button and the once-per-launch
 * check in ClearNotesApp so both drive the exact same dialogs.
 * [message] and [busy] feed the Settings status line and button;
 * the launch instance never displays them — its outcomes are the
 * dialogs themselves.
 */
class UpdateFlowState {
    /** A newer release waiting on the user's Dismiss choice. */
    var availableRelease by mutableStateOf<UpdateChecker.ReleaseInfo?>(null)
    /**
     * True while the alert's Details step (the release notes) is
     * showing instead of the alert itself. The release stays set
     * underneath, so Back from Details returns to the same alert.
     */
    var showDetails by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
}

/**
 * The update alert and everything that follows from it. This is
 * the Play Store build: the alert only tells the user a newer
 * version exists and that updates for this copy arrive through
 * the Play Store. It offers two actions: Details (the release
 * notes, with a Back button that returns to this same alert) and
 * Dismiss. Nothing here downloads or installs anything.
 */
@Composable
fun UpdateFlowDialogs(state: UpdateFlowState) {
    // A newer release exists. The user chooses: Details shows what
    // changed first; Dismiss (or dismissing the alert) does nothing
    // further. The update itself comes through the Play Store.
    val release = state.availableRelease
    if (release != null && !state.showDetails) {
        AlertDialog(
            onDismissRequest = {
                state.showDetails = false
                state.availableRelease = null
            },
            title = { Text(stringResource(R.string.update_available)) },
            text = {
                Text(stringResource(R.string.update_available_message, release.version))
            },
            confirmButton = {
                TextButton(
                    modifier = Modifier.heightIn(min = 48.dp),
                    onClick = {
                        state.showDetails = false
                        state.availableRelease = null
                    }
                ) { Text(stringResource(R.string.update_dismiss)) }
            },
            dismissButton = {
                TextButton(
                    onClick = { state.showDetails = true },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.update_details))
                }
            }
        )
    }

    // Details step: what changed in this update — the release notes
    // from the same GitHub response the check already fetched, as
    // one plain-text block a screen reader can read straight
    // through. Back (the button, or the system Back/scrim) returns
    // to the update alert; the release stays set, so Dismiss is
    // still waiting there.
    if (release != null && state.showDetails) {
        Dialog(onDismissRequest = { state.showDetails = false }) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { state.showDetails = false },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.back))
                        }
                        Text(
                            text = stringResource(R.string.whats_new_title, release.version),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.semantics { heading() }
                        )
                    }
                    Text(
                        text = release.notes.ifBlank {
                            stringResource(R.string.no_update_details)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .padding(top = 12.dp)
                            .heightIn(max = 400.dp)
                            .verticalScroll(rememberScrollState())
                    )
                }
            }
        }
    }
}
