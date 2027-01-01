package io.github.starfly7.clearnotes.ui

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.starfly7.clearnotes.R
import io.github.starfly7.clearnotes.data.Note
import io.github.starfly7.clearnotes.data.SortField
import io.github.starfly7.clearnotes.data.SortOption
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/** Wait for typing to pause before TalkBack announces results, so it doesn't talk over every keystroke. */
private const val RESULT_ANNOUNCE_DELAY_MS = 700L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotesListScreen(
    state: NotesUiState,
    onSearchChange: (String) -> Unit,
    onNoteClick: (Note) -> Unit,
    onNewNote: () -> Unit,
    onOpenSettings: () -> Unit,
    onImport: () -> Unit,
    onSortChange: (SortOption) -> Unit,
    onModifiedSinceChange: (Long?) -> Unit,
    onEnterSelection: (String?) -> Unit,
    onExitSelection: () -> Unit,
    onToggleSelection: (String) -> Unit,
    onToggleSelectAll: () -> Unit,
    onDeleteSelected: () -> Unit,
    onDeleteNote: (String) -> Unit,
    onCopyNote: (Note) -> Unit,
    onShareNote: (Note) -> Unit
) {
    val importDescription = stringResource(R.string.import_note_description)
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    var showFilterFlow by rememberSaveable { mutableStateOf(false) }
    var showDeleteDialog by rememberSaveable { mutableStateOf(false) }
    // Id of the note whose TalkBack "Delete note" action is waiting for confirmation.
    var noteIdToDelete by rememberSaveable { mutableStateOf<String?>(null) }
    val untitledLabel = stringResource(R.string.untitled)

    val selectedCount = state.selectedIds.size
    val allSelected = state.notes.isNotEmpty() && state.notes.all { it.id in state.selectedIds }
    val focusManager = LocalFocusManager.current

    // One short results line ("5 notes found for "ab""). It is announced by TalkBack only after the
    // user pauses, and never when the screen first opens.
    val query = state.searchQuery.trim()
    val hasCriteria = query.isNotEmpty() || state.modifiedSince != null
    val noNotesFound = stringResource(R.string.no_notes_found)
    val resultsSummary: String? = when {
        state.notes.isNotEmpty() -> when {
            query.isNotEmpty() -> quantityString(R.plurals.notes_found_for, state.notes.size, query)
            state.modifiedSince != null -> quantityString(R.plurals.notes_found, state.notes.size)
            else -> null
        }
        hasCriteria -> noNotesFound
        else -> null
    }
    var spokenSummary by remember { mutableStateOf(resultsSummary) }
    var announceChanges by remember { mutableStateOf(false) }
    LaunchedEffect(resultsSummary) {
        if (resultsSummary != spokenSummary) {
            delay(RESULT_ANNOUNCE_DELAY_MS)
            spokenSummary = resultsSummary
            announceChanges = true
        }
    }

    Scaffold(
        topBar = {
            if (state.selectionMode) {
                TopAppBar(
                    title = {
                        // Shows "3 selected"; the live region speaks "3 notes selected for delete"
                        // after every select / deselect, including Select all.
                        val selectedSpoken = quantityString(R.plurals.selected_count, selectedCount)
                        Text(
                            text = stringResource(R.string.selected_short, selectedCount),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 22.sp
                            ),
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                                contentDescription = selectedSpoken
                            }
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onExitSelection, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.cancel_selection)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            } else {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 24.sp
                            )
                        )
                    },
                    actions = {
                        TextButton(
                            onClick = onImport,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .semantics { contentDescription = importDescription }
                        ) {
                            Text(
                                text = stringResource(R.string.import_note),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        IconButton(onClick = onOpenSettings, modifier = Modifier.size(48.dp)) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = stringResource(R.string.open_settings)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            }
        },
        bottomBar = {
            if (state.selectionMode) {
                SelectionBar(
                    selectedCount = selectedCount,
                    allSelected = allSelected,
                    onToggleSelectAll = onToggleSelectAll,
                    onDelete = { showDeleteDialog = true }
                )
            }
        },
        floatingActionButton = {
            if (!state.selectionMode) {
                FloatingActionButton(
                    onClick = onNewNote,
                    modifier = Modifier.size(64.dp),
                    containerColor = MaterialTheme.colorScheme.primary
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(R.string.new_note),
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.search_notes)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
                shape = RoundedCornerShape(12.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            if (!state.selectionMode) {
                SortButtons(current = state.sortOption, onSortChange = onSortChange)
                Spacer(modifier = Modifier.height(8.dp))
                ListActionsRow(
                    filterActive = state.modifiedSince != null,
                    selectEnabled = state.notes.isNotEmpty(),
                    onFilter = { showFilterFlow = true },
                    onSelect = { onEnterSelection(null) }
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            state.modifiedSince?.let { since ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.filter_active_summary, dateFormat.format(Date(since))),
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { onModifiedSinceChange(null) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.filter_clear),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (!state.selectionMode) {
                spokenSummary?.let { summary ->
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(bottom = 8.dp)
                            .then(
                                if (announceChanges) {
                                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                                } else {
                                    Modifier
                                }
                            )
                    )
                }
            }

            if (state.notes.isEmpty()) {
                // With a search or filter active, the results line above already says "No notes found".
                if (!hasCriteria) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.empty_notes),
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    // Lets TalkBack say "item 3 of 12" and keeps each row unique for accessibility services.
                    modifier = Modifier.semantics {
                        collectionInfo = CollectionInfo(rowCount = state.notes.size, columnCount = 1)
                    },
                    contentPadding = PaddingValues(bottom = if (state.selectionMode) 16.dp else 88.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(state.notes, key = { _, note -> note.id }) { index, note ->
                        NoteCard(
                            note = note,
                            index = index,
                            showActionHint = state.accessibilityHintsEnabled,
                            selectionMode = state.selectionMode,
                            selected = note.id in state.selectedIds,
                            onOpen = { onNoteClick(note) },
                            onToggleSelect = { onToggleSelection(note.id) },
                            onStartSelect = { onEnterSelection(note.id) },
                            onDelete = { noteIdToDelete = note.id },
                            onCopy = { onCopyNote(note) },
                            onShare = { onShareNote(note) }
                        )
                    }
                }
            }
        }
    }

    if (showFilterFlow) {
        DateTimeFilterFlow(
            initialMillis = state.modifiedSince,
            onApply = {
                showFilterFlow = false
                onModifiedSinceChange(it)
            },
            onDismiss = { showFilterFlow = false }
        )
    }

    val noteToDelete = noteIdToDelete?.let { id -> state.notes.firstOrNull { it.id == id } }
    if (noteToDelete != null) {
        AlertDialog(
            onDismissRequest = { noteIdToDelete = null },
            title = {
                Text(
                    stringResource(
                        R.string.delete_named_title,
                        noteToDelete.title.ifBlank { untitledLabel }
                    )
                )
            },
            text = { Text(stringResource(R.string.delete_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        noteIdToDelete = null
                        onDeleteNote(noteToDelete.id)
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
                    onClick = { noteIdToDelete = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    if (showDeleteDialog && state.selectionMode) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(quantityString(R.plurals.delete_selected_title, selectedCount)) },
            text = { Text(stringResource(R.string.delete_confirm_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        onDeleteSelected()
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

/** Date and time filter and Select buttons. FlowRow wraps them onto more lines at large text sizes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListActionsRow(
    filterActive: Boolean,
    selectEnabled: Boolean,
    onFilter: () -> Unit,
    onSelect: () -> Unit
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(onClick = onFilter, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(
                text = stringResource(if (filterActive) R.string.filter_button_active else R.string.filter_button),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        OutlinedButton(
            onClick = onSelect,
            enabled = selectEnabled,
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(
                text = stringResource(R.string.action_select),
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

/** Large Select all / Delete buttons shown while selecting notes. */
@Composable
private fun SelectionBar(
    selectedCount: Int,
    allSelected: Boolean,
    onToggleSelectAll: () -> Unit,
    onDelete: () -> Unit
) {
    val deleteDescription = quantityString(R.plurals.delete_selected_description, selectedCount)

    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onToggleSelectAll,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
            ) {
                Text(
                    text = stringResource(if (allSelected) R.string.deselect_all else R.string.select_all),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Button(
                onClick = onDelete,
                enabled = selectedCount > 0,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .semantics { contentDescription = deleteDescription },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text(
                    text = stringResource(R.string.delete_selected, selectedCount),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * Name / Date / Time buttons. The selected one is announced as selected and shows its direction in its label
 * ("Name A to Z"); tapping it again reverses the order, which its action label says ("Reverse order").
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SortButtons(current: SortOption, onSortChange: (SortOption) -> Unit) {
    val reverseLabel = stringResource(R.string.sort_reverse)
    val fields = SortField.entries

    Column {
        Text(
            text = stringResource(R.string.sort_by),
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .padding(bottom = 4.dp)
                .semantics { heading() }
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            fields.forEachIndexed { index, field ->
                val selected = current.field == field
                SegmentedButton(
                    selected = selected,
                    onClick = { onSortChange(if (selected) current.reversed() else SortOption.defaultFor(field)) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = fields.size),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .then(
                            if (selected) {
                                Modifier.semantics { onClick(label = reverseLabel, action = null) }
                            } else {
                                Modifier
                            }
                        ),
                    icon = { SegmentedButtonDefaults.Icon(active = selected) },
                    label = {
                        Text(
                            text = stringResource(if (selected) current.labelRes() else field.labelRes()),
                            fontSize = 18.sp
                        )
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoteCard(
    note: Note,
    index: Int,
    showActionHint: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onOpen: () -> Unit,
    onToggleSelect: () -> Unit,
    onStartSelect: () -> Unit,
    onDelete: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit
) {
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val deleteActionLabel = stringResource(R.string.delete)
    val copyActionLabel = stringResource(R.string.copy_note)
    val shareActionLabel = stringResource(R.string.share_note)
    val openLabel = if (showActionHint) stringResource(R.string.open_note) else null
    val selectLabel = if (showActionHint) stringResource(R.string.select_note) else null

    // While selecting, tapping a card toggles it and TalkBack reads "selected" / "not selected".
    // Otherwise it opens the note on tap, and offers "Select note" as a long-press / TalkBack action.
    val interaction = if (selectionMode) {
        Modifier.selectable(selected = selected, onClick = onToggleSelect)
    } else {
        Modifier.combinedClickable(
            onClickLabel = openLabel,
            onLongClickLabel = selectLabel,
            onClick = onOpen,
            onLongClick = onStartSelect
        )
    }

    // Extra entries in TalkBack's actions menu (also shown by Voice Access and Switch Access).
    // Tap and long-press keep their own spoken labels above; these cover actions with no single gesture.
    val accessibilityActions = if (selectionMode) {
        Modifier
    } else {
        Modifier.semantics {
            customActions = listOf(
                CustomAccessibilityAction(label = shareActionLabel, action = { onShare(); true }),
                CustomAccessibilityAction(label = copyActionLabel, action = { onCopy(); true }),
                CustomAccessibilityAction(label = deleteActionLabel, action = { onDelete(); true })
            )
        }
    }

    // Clickable / selectable merges the title, preview and date into one TalkBack focus stop.
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { collectionItemInfo = CollectionItemInfo(index, 1, 0, 1) }
            .then(interaction)
            .then(accessibilityActions),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
            }
        ),
        // Selected notes get a border and a check mark, so selection never relies on color alone.
        border = if (selected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = note.title.ifBlank { stringResource(R.string.untitled) },
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                // Imported files carry a small format badge ("PDF"
                // or "Word") so the entry is visibly not a text
                // note. The card's merged semantics speak the badge
                // along with the title, so screen readers hear it too.
                val badge = when {
                    note.isPdf -> stringResource(R.string.pdf_badge)
                    note.isDocx -> stringResource(R.string.word_badge)
                    note.isDoc -> stringResource(R.string.word_badge)
                    else -> null
                }
                if (badge != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                if (note.preview.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = note.preview,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = dateFormat.format(Date(note.updatedAt)),
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Spacer(modifier = Modifier.width(12.dp))
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null, // the card's "selected" state is already announced
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@StringRes
private fun SortField.labelRes(): Int = when (this) {
    SortField.NAME -> R.string.sort_name
    SortField.DATE -> R.string.sort_date
    SortField.TIME -> R.string.sort_time
}

@StringRes
private fun SortOption.labelRes(): Int = when (this) {
    SortOption.NAME_AZ -> R.string.sort_name_az
    SortOption.NAME_ZA -> R.string.sort_name_za
    SortOption.DATE_NEWEST -> R.string.sort_date_newest
    SortOption.DATE_OLDEST -> R.string.sort_date_oldest
    SortOption.TIME_NEWEST -> R.string.sort_time_newest
    SortOption.TIME_OLDEST -> R.string.sort_time_oldest
}

@Composable
private fun quantityString(@PluralsRes id: Int, count: Int): String =
    LocalContext.current.resources.getQuantityString(id, count, count)

@Composable
private fun quantityString(@PluralsRes id: Int, count: Int, text: String): String =
    LocalContext.current.resources.getQuantityString(id, count, count, text)
