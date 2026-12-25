package io.github.starfly7.clearnotes.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.starfly7.clearnotes.R
import io.github.starfly7.clearnotes.data.Note

/**
 * Top bar: Back, title, Export, Save, Delete (fits narrow phones).
 * Bottom bar: large Share and Cloud buttons, hidden while the keyboard is open.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    note: Note,
    spellCheckEnabled: Boolean,
    cloudApps: List<CloudApp>,
    onTitleChange: (String) -> Unit,
    onContentChange: (String) -> Unit,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    onSendToCloudApp: (CloudApp) -> Unit,
    onChooseCloudOrFolder: () -> Unit,
    onDelete: () -> Unit
) {
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    var showCloudDialog by rememberSaveable { mutableStateOf(false) }
    val saveDescription = stringResource(R.string.save_description)
    val exportDescription = stringResource(R.string.export_description)
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.edit_note), fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back_to_list)
                        )
                    }
                },
                actions = {
                    // Export sits beside Save, visible while typing: it
                    // opens the format pop-up directly, so saving a note
                    // as a file never hides behind the Cloud dialog.
                    TextButton(
                        onClick = onExport,
                        modifier = Modifier.semantics { contentDescription = exportDescription }
                    ) {
                        Text(stringResource(R.string.export), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    TextButton(
                        onClick = onSave,
                        modifier = Modifier.semantics { contentDescription = saveDescription }
                    ) {
                        Text(stringResource(R.string.save), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    IconButton(onClick = { showDeleteDialog = true }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.delete),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (!keyboardOpen) {
                ShareBar(
                    onShare = onShare,
                    onCloud = { showCloudDialog = true }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            // Real labels (rather than contentDescription overrides) keep TalkBack reading the field's text.
            TextField(
                value = note.title,
                onValueChange = onTitleChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.title_hint)) },
                textStyle = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold),
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    autoCorrectEnabled = spellCheckEnabled
                ),
                colors = borderlessFieldColors()
            )

            TextField(
                value = note.content,
                onValueChange = onContentChange,
                modifier = Modifier.fillMaxSize(),
                label = { Text(stringResource(R.string.content_hint)) },
                textStyle = TextStyle(fontSize = 18.sp, lineHeight = 28.sp),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    autoCorrectEnabled = spellCheckEnabled
                ),
                colors = borderlessFieldColors()
            )
        }
    }

    if (showCloudDialog) {
        CloudDialog(
            cloudApps = cloudApps,
            onSendToCloudApp = {
                showCloudDialog = false
                onSendToCloudApp(it)
            },
            onChooseOther = {
                showCloudDialog = false
                onChooseCloudOrFolder()
            },
            onDismiss = { showCloudDialog = false }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.delete_confirm_title)) },
            text = { Text(stringResource(R.string.delete_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        onDelete()
                    }
                ) {
                    Text(
                        stringResource(R.string.delete_confirm_action),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun ShareBar(onShare: () -> Unit, onCloud: () -> Unit) {
    val shareDescription = stringResource(R.string.share_description)
    val cloudDescription = stringResource(R.string.cloud_description)

    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onShare,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .semantics { contentDescription = shareDescription }
            ) {
                Text(stringResource(R.string.share_button), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            Button(
                onClick = onCloud,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .semantics { contentDescription = cloudDescription }
            ) {
                Text(stringResource(R.string.cloud_button), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun CloudDialog(
    cloudApps: List<CloudApp>,
    onSendToCloudApp: (CloudApp) -> Unit,
    onChooseOther: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cloud_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                cloudApps.forEach { app ->
                    Button(
                        onClick = { onSendToCloudApp(app) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                    ) {
                        Text(stringResource(R.string.cloud_send_to, app.label), fontSize = 17.sp)
                    }
                }
                OutlinedButton(
                    onClick = onChooseOther,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                ) {
                    Text(stringResource(R.string.cloud_other), fontSize = 17.sp)
                }
                Text(
                    text = stringResource(R.string.cloud_other_hint),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun borderlessFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent
)
