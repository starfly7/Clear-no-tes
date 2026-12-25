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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import io.github.starfly7.clearnotes.R
import io.github.starfly7.clearnotes.update.UpdateChecker
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * State for one run of the update alert flow, shared by the
 * Settings "Check for updates" button and the once-per-launch
 * check in ClearNotesApp so both drive the exact same dialogs.
 * [message] and [busy] feed the Settings status line and button;
 * the launch instance never displays them — its outcomes are the
 * dialogs themselves and the system installer prompt.
 */
class UpdateFlowState {
    /** A newer release waiting on the user's Install / Dismiss choice. */
    var availableRelease by mutableStateOf<UpdateChecker.ReleaseInfo?>(null)
    /**
     * True while the alert's Details step (the release notes) is
     * showing instead of the alert itself. The release stays set
     * underneath, so Back from Details returns to the same alert.
     */
    var showDetails by mutableStateOf(false)
    /** A downloaded update blocked until installs are allowed. */
    var installBlockedFile by mutableStateOf<File?>(null)
    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
}

/**
 * The update alert and everything that follows from it. The alert
 * offers three actions: Install (download, then hand off to the
 * system installer), Details (the release notes, with a Back
 * button that returns to this same alert), and Dismiss. If the
 * download lands but installs are not allowed from this app, a
 * second dialog explains and offers the system settings page.
 * Nothing here downloads or installs on its own: the download
 * starts only when the user taps Install, and Android's installer
 * prompt is the final confirmation.
 */
@Composable
fun UpdateFlowDialogs(state: UpdateFlowState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // A newer release exists. The user chooses: Install starts the
    // download; Details shows what changed first; Dismiss (or
    // dismissing the alert) does nothing further.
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
                    onClick = {
                        state.availableRelease = null
                        state.busy = true
                        state.message = context.getString(R.string.downloading_update)
                        scope.launch {
                            try {
                                val file = withContext(Dispatchers.IO) {
                                    UpdateChecker.downloadApk(context, release) { percent ->
                                        if (percent in 0..99) {
                                            state.message = context.getString(
                                                R.string.downloading_update_percent, percent
                                            )
                                        }
                                    }
                                }
                                state.message =
                                    context.getString(R.string.download_complete)
                                if (UpdateChecker.canInstallPackages(context)) {
                                    try {
                                        UpdateChecker.openInstaller(context, file)
                                    } catch (e: Exception) {
                                        state.message = context.getString(
                                            R.string.installer_open_failed
                                        )
                                    }
                                } else {
                                    state.installBlockedFile = file
                                }
                            } catch (e: Exception) {
                                state.message =
                                    context.getString(R.string.download_failed)
                            } finally {
                                state.busy = false
                            }
                        }
                    }
                ) { Text(stringResource(R.string.update_install)) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { state.showDetails = true }) {
                        Text(stringResource(R.string.update_details))
                    }
                    TextButton(
                        onClick = {
                            state.showDetails = false
                            state.availableRelease = null
                        }
                    ) { Text(stringResource(R.string.update_dismiss)) }
                }
            }
        )
    }

    // Details step: what changed in this update — the release notes
    // from the same GitHub response the check already fetched, as
    // one plain-text block a screen reader can read straight
    // through. Back (the button, or the system Back/scrim) returns
    // to the update alert; the release stays set, so Install and
    // Dismiss are still waiting there.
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
                        Button(onClick = { state.showDetails = false }) {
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

    // The update downloaded, but Android has not given ClearNotes
    // permission to install apps. Explain in plain language and
    // offer the system settings page where the user can allow it.
    if (state.installBlockedFile != null) {
        AlertDialog(
            onDismissRequest = { state.installBlockedFile = null },
            title = { Text(stringResource(R.string.install_permission_title)) },
            text = { Text(stringResource(R.string.install_permission_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.installBlockedFile = null
                        try {
                            UpdateChecker.openInstallPermissionSettings(context)
                        } catch (e: Exception) {
                            state.message = context.getString(
                                R.string.install_permission_settings_failed
                            )
                        }
                    }
                ) { Text(stringResource(R.string.install_permission_open_settings)) }
            },
            dismissButton = {
                TextButton(onClick = { state.installBlockedFile = null }) {
                    Text(stringResource(R.string.not_now))
                }
            }
        )
    }
}
