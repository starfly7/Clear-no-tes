package io.github.starfly7.clearnotes.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.starfly7.clearnotes.R
import io.github.starfly7.clearnotes.data.ThemeMode
import io.github.starfly7.clearnotes.update.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Starfly Clear Apps fundraiser the Support button opens. */
private const val SUPPORT_URL =
    "https://www.gofundme.com/f/help-starfly-clear-apps-keep-building-free-accessible-apps"

/** Open the support page in the user's browser; false when no app can take it. */
private fun openSupportPage(context: Context): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(SUPPORT_URL)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return try {
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        false
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    spellCheckEnabled: Boolean,
    accessibilityHintsEnabled: Boolean,
    themeMode: ThemeMode,
    resumeReadingEnabled: Boolean,
    resumeEditingEnabled: Boolean,
    onSpellCheckChange: (Boolean) -> Unit,
    onAccessibilityHintsChange: (Boolean) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onResumeReadingChange: (Boolean) -> Unit,
    onResumeEditingChange: (Boolean) -> Unit,
    onOpenHelp: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // --- Update check state ---
    // The alert/download flow state is shared with the
    // once-per-launch check in ClearNotesApp (see UpdateFlowState);
    // this screen keeps its own instance for the manual check.
    val currentVersion = remember { UpdateChecker.installedVersion(context) }
    val updateFlow = remember { UpdateFlowState() }
    // Set only when the Support button could not open a browser.
    var supportMessage by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings),
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            SettingRow(
                title = stringResource(R.string.spell_check),
                description = stringResource(R.string.spell_check_description),
                checked = spellCheckEnabled,
                onCheckedChange = onSpellCheckChange
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SettingRow(
                title = stringResource(R.string.a11y_hints),
                description = stringResource(R.string.a11y_hints_description),
                checked = accessibilityHintsEnabled,
                onCheckedChange = onAccessibilityHintsChange
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            // Theme: follow the phone (Use System Theme), or stay
            // Light or Dark. One radio row per choice, so a screen
            // reader announces the heading, the explanation, and
            // which choice is selected.
            Text(
                text = stringResource(R.string.theme),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp
                )
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = stringResource(R.string.theme_description),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            ThemeMode.entries.forEach { mode ->
                ThemeOptionRow(
                    label = stringResource(
                        when (mode) {
                            ThemeMode.SYSTEM -> R.string.theme_system
                            ThemeMode.LIGHT -> R.string.theme_light
                            ThemeMode.DARK -> R.string.theme_dark
                        }
                    ),
                    selected = themeMode == mode,
                    onSelect = { onThemeModeChange(mode) }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Other: the two "pick up where you left off"
            // switches — one for reading PDFs, one for writing
            // notes. They are separate on purpose (Dan's design):
            // each can be on or off without the other.
            Text(
                text = stringResource(R.string.settings_other),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp
                )
            )

            Spacer(modifier = Modifier.height(8.dp))

            SettingRow(
                title = stringResource(R.string.resume_reading),
                description = stringResource(R.string.resume_reading_description),
                checked = resumeReadingEnabled,
                onCheckedChange = onResumeReadingChange
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SettingRow(
                title = stringResource(R.string.resume_editing),
                description = stringResource(R.string.resume_editing_description),
                checked = resumeEditingEnabled,
                onCheckedChange = onResumeEditingChange
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Help: plain-words explanations of the buttons and
            // the basics, on their own screen — reached from here
            // in Settings, the same door Clear Recorder uses.
            Button(
                onClick = onOpenHelp,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(text = stringResource(R.string.help))
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.help_description),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = stringResource(R.string.storage_notice),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))

            // What Export is for, in the app's information home —
            // Dan asked for this explanation "in the About"; Clear
            // Notes has no About screen, so it lives here beside
            // the storage notice.
            Text(
                text = stringResource(R.string.export_explained),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))

            // About line, after the credits/information above —
            // Clear Notes has no separate About screen, so it
            // lives here in Settings, below the existing text.
            Text(
                text = stringResource(R.string.brought_to_you),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Support: part of About, directly after the about
            // text above — the home Dan chose for it. The
            // donating statement comes first, and the coffee cup
            // button belongs to that statement: it opens the
            // Starfly Clear Apps GoFundMe page in the browser,
            // where supporters can buy Winston a coffee. The
            // button carries a fuller spoken description, so
            // screen-reader users hear where it leads before
            // they tap it.
            Text(
                text = stringResource(R.string.donate_description),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))

            val supportDescription = stringResource(R.string.donate_button_description)
            val supportFailedMessage = stringResource(R.string.donate_open_failed)
            Button(
                onClick = {
                    supportMessage = if (openSupportPage(context)) {
                        null
                    } else {
                        supportFailedMessage
                    }
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = supportDescription }
            ) {
                Text(text = stringResource(R.string.donate_button))
            }

            val currentSupportMessage = supportMessage
            if (currentSupportMessage != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = currentSupportMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                    }
                )
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))

            // Updates: at the very bottom of Settings, never on the
            // main screen — the current version, then a button that
            // checks GitHub for a newer release. This manual check
            // reports its result under the button; the
            // once-per-launch check (ClearNotesApp) stays silent
            // unless an update actually exists. A download starts
            // only when the user taps "Install" on the update
            // alert, so the choice to update is always the user's.
            Text(
                text = stringResource(R.string.current_version, currentVersion),
                style = MaterialTheme.typography.bodyLarge
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.whats_new),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = {
                    updateFlow.busy = true
                    updateFlow.message = context.getString(R.string.checking_for_updates)
                    scope.launch {
                        try {
                            val latest = withContext(Dispatchers.IO) {
                                UpdateChecker.fetchLatestRelease()
                            }
                            if (UpdateChecker.isNewer(latest.version, currentVersion)) {
                                updateFlow.message = null
                                updateFlow.availableRelease = latest
                            } else {
                                updateFlow.message =
                                    context.getString(R.string.up_to_date)
                            }
                        } catch (e: Exception) {
                            updateFlow.message =
                                context.getString(R.string.update_check_failed)
                        } finally {
                            updateFlow.busy = false
                        }
                    }
                },
                enabled = !updateFlow.busy,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(text = stringResource(R.string.check_for_updates))
            }

            val updateMessage = updateFlow.message
            if (updateMessage != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = updateMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                    }
                )
            }
        }
    }

    // The update alert itself (Install / Details / Dismiss, the
    // release-notes view, and the install-permission follow-up) is
    // shared with the once-per-launch check — see UpdateFlowDialogs.
    UpdateFlowDialogs(updateFlow)
}

/** One theme choice: the whole row is one radio target, so TalkBack announces the label and selected state together. */
@Composable
private fun ThemeOptionRow(
    label: String,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The row handles the selection; the RadioButton itself is display-only.
        RadioButton(selected = selected, onClick = null)
        Spacer(modifier = Modifier.size(16.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp)
        )
    }
}

/** The whole row is one switch target, so TalkBack announces the title and state together. */
@Composable
private fun SettingRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 18.sp
                )
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.size(16.dp))
        // The row handles the toggle; the Switch itself is display-only.
        Switch(checked = checked, onCheckedChange = null)
    }
}
