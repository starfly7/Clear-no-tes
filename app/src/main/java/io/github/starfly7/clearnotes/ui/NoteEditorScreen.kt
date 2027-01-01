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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.starfly7.clearnotes.R
import io.github.starfly7.clearnotes.data.Note

/**
 * Top bar: Back, title, and — once the note has text — Share,
 * Cloud, Export, Save, Delete. On an empty note the only top
 * control is Back, so the user can back out and discard the empty
 * note; Share, Cloud, Export, Save and Delete appear as soon as
 * the note has text. Share and Cloud live in the top bar beside
 * Save, so they stay on screen while the keyboard is open.
 * There is no bottom bar. A note the user just created opens
 * with focus in the Title field, ready to type.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditorScreen(
    note: Note,
    isNewNote: Boolean,
    spellCheckEnabled: Boolean,
    cloudApps: List<CloudApp>,
    /** Where the writing cursor starts: the place saved for this note, or 0 (the start) when there is none. */
    initialCursor: Int,
    onTitleChange: (String) -> Unit,
    onContentChange: (String) -> Unit,
    /** Called with the cursor's place on every change of the writing field, typing and cursor moves alike. */
    onCursorChange: (Int) -> Unit,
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
    // A brand-new note opens with focus in the Title field, so the
    // user can type the title straight away (and a screen reader
    // lands on the Title first). Existing notes keep the focus
    // behavior they have always had.
    val titleFocusRequester = remember { FocusRequester() }
    LaunchedEffect(note.id) {
        if (isNewNote) {
            titleFocusRequester.requestFocus()
        }
    }
    // The writing field keeps its own value — text and cursor
    // together. A note can be a whole book, and the field has to
    // show each letter the moment it is typed, not after the
    // text has traveled through the app and back. The field
    // opens with the cursor on the place the writing last
    // stopped, and every change of text or cursor is reported
    // upward, so that place is saved as the user writes.
    var contentField by remember(note.id) {
        mutableStateOf(
            TextFieldValue(
                text = note.content,
                selection = TextRange(initialCursor.coerceIn(0, note.content.length))
            )
        )
    }
    // Should the note's text ever change outside this field,
    // follow it without throwing the cursor out of range.
    if (contentField.text != note.content) {
        contentField = contentField.copy(
            text = note.content,
            selection = TextRange(contentField.selection.start.coerceIn(0, note.content.length))
        )
    }
    val saveDescription = stringResource(R.string.save_description)
    val exportDescription = stringResource(R.string.export_description)
    val shareDescription = stringResource(R.string.share_description)
    val cloudDescription = stringResource(R.string.cloud_description)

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
                    // On an empty note there is nothing to share,
                    // export, save or delete yet: the only top
                    // control is Back (the navigation icon), so the
                    // user can back out and discard the empty note.
                    // Every action below appears the moment the
                    // note has text.
                    if (!note.isBlank) {
                    // Share and Cloud sit in the top bar beside Save,
                    // where Dan asked for them back: always on screen,
                    // including while the keyboard is open. They carry
                    // the same spoken descriptions the old bottom bar
                    // used, so a screen reader announces the same words.
                    TextButton(
                        onClick = onShare,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = shareDescription }
                    ) {
                        Text(stringResource(R.string.share_button), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    TextButton(
                        onClick = { showCloudDialog = true },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = cloudDescription }
                    ) {
                        Text(stringResource(R.string.cloud_button), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    // Export sits beside Save, visible while typing: it
                    // opens the format pop-up directly, so saving a note
                    // as a file never hides behind the Cloud dialog.
                    TextButton(
                        onClick = onExport,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = exportDescription }
                    ) {
                        Text(stringResource(R.string.export), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    TextButton(
                        onClick = onSave,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = saveDescription }
                    ) {
                        Text(stringResource(R.string.save), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    IconButton(onClick = { showDeleteDialog = true }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.delete),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    }
                }
            )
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
                modifier = Modifier.fillMaxWidth().focusRequester(titleFocusRequester),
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
                value = contentField,
                onValueChange = { newValue ->
                    contentField = newValue
                    if (newValue.text != note.content) {
                        onContentChange(newValue.text)
                    }
                    onCursorChange(newValue.selection.start)
                },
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
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        stringResource(R.string.delete_confirm_action),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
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
                        Text(stringResource(R.string.cloud_send_to, app.label), fontSize = 18.sp)
                    }
                }
                OutlinedButton(
                    onClick = onChooseOther,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                ) {
                    Text(stringResource(R.string.cloud_other), fontSize = 18.sp)
                }
                Text(
                    text = stringResource(R.string.cloud_other_hint),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 16.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text(stringResource(R.string.cancel)) }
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
