package io.github.starfly7.clearnotes.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.starfly7.clearnotes.R

@Composable
fun ClearNotesApp(viewModel: NotesViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val note = state.currentNote
    val cloudApps = remember { installedCloudApps(context) }

    // Export via Storage Access Framework (create document).
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri: Uri? ->
        val current = state.currentNote
        if (uri == null || current == null) return@rememberLauncherForActivityResult
        val result = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(current.toPlainText().toByteArray(Charsets.UTF_8))
            } ?: error("Could not open output stream")
        }
        val message = if (result.isSuccess) R.string.note_exported else R.string.export_failed
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    // Import via Storage Access Framework (open document).
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                input.bufferedReader(Charsets.UTF_8).readText()
            }
        }.getOrNull()
        if (text.isNullOrBlank()) {
            Toast.makeText(context, R.string.import_failed, Toast.LENGTH_SHORT).show()
        } else {
            viewModel.importText(text)
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let { messageRes ->
            Toast.makeText(context, messageRes, Toast.LENGTH_SHORT).show()
            viewModel.clearMessage()
        }
    }

    // System back: close settings first, then the editor, then leave selection mode.
    BackHandler(enabled = showSettings || note != null || state.selectionMode) {
        when {
            showSettings -> showSettings = false
            note != null -> viewModel.closeEditor()
            else -> viewModel.exitSelectionMode()
        }
    }

    when {
        showSettings -> SettingsScreen(
            spellCheckEnabled = state.spellCheckEnabled,
            accessibilityHintsEnabled = state.accessibilityHintsEnabled,
            onSpellCheckChange = viewModel::setSpellCheck,
            onAccessibilityHintsChange = viewModel::setAccessibilityHints,
            onBack = { showSettings = false }
        )

        note != null -> NoteEditorScreen(
            note = note,
            spellCheckEnabled = state.spellCheckEnabled,
            onTitleChange = viewModel::updateTitle,
            onContentChange = viewModel::updateContent,
            onBack = viewModel::closeEditor,
            onSave = viewModel::saveNow,
            onShare = { shareNote(context, note) },
            cloudApps = cloudApps,
            onSendToCloudApp = { app ->
                if (!sendToCloudApp(context, note, app)) {
                    Toast.makeText(context, R.string.cloud_app_failed, Toast.LENGTH_SHORT).show()
                }
            },
            onChooseCloudOrFolder = { exportLauncher.launch(suggestedExportFileName(context, note)) },
            onDelete = viewModel::deleteCurrentNote
        )

        else -> NotesListScreen(
            state = state,
            onSearchChange = viewModel::onSearchQueryChange,
            onNoteClick = viewModel::openNote,
            onNewNote = viewModel::openNewNote,
            onOpenSettings = { showSettings = true },
            onImport = { importLauncher.launch(arrayOf("text/*")) },
            onSortChange = viewModel::setSortOption,
            onModifiedSinceChange = viewModel::setModifiedSince,
            onEnterSelection = viewModel::enterSelectionMode,
            onExitSelection = viewModel::exitSelectionMode,
            onToggleSelection = viewModel::toggleSelection,
            onToggleSelectAll = viewModel::toggleSelectAll,
            onDeleteSelected = viewModel::deleteSelectedNotes,
            onDeleteNote = viewModel::deleteNoteById
        )
    }
}
