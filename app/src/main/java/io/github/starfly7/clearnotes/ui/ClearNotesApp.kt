package io.github.starfly7.clearnotes.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.starfly7.clearnotes.R
import io.github.starfly7.clearnotes.update.UpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Once-per-process guard for the launch update check, with the
 * process, not with any screen: it makes the silent check fire
 * exactly once per cold launch, so a dismissed update alert never
 * comes back while the app is being used.
 */
private var launchUpdateCheckDone = false

@Composable
fun ClearNotesApp(viewModel: NotesViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val note = state.currentNote
    val cloudApps = remember { installedCloudApps(context) }

    // ---- Export (the one place a format choice ever appears) ----
    // The editor's Export button — and the Cloud dialog's "Other
    // cloud or folder…" — opens one pop-up that asks which format,
    // then the matching CreateDocument launcher below does the
    // save. The pop-up is the only format choice in the app.
    var showSaveAsDialog by rememberSaveable { mutableStateOf(false) }

    fun finishExport(uri: Uri?, format: ExportFormat) {
        val current = state.currentNote
        if (uri == null || current == null) return
        val result = runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                writeNoteExport(current, format, out)
            } ?: error("Could not open output stream")
        }
        val message = if (result.isSuccess) R.string.note_exported else R.string.export_failed
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    // Export via Storage Access Framework (create document), one
    // launcher per "Save as" format.
    val exportTxtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.TXT.mimeType)
    ) { uri: Uri? -> finishExport(uri, ExportFormat.TXT) }
    val exportWordLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.WORD.mimeType)
    ) { uri: Uri? -> finishExport(uri, ExportFormat.WORD) }
    val exportPdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.PDF.mimeType)
    ) { uri: Uri? -> finishExport(uri, ExportFormat.PDF) }
    val exportMarkdownLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.MARKDOWN.mimeType)
    ) { uri: Uri? -> finishExport(uri, ExportFormat.MARKDOWN) }

    fun launchSaveAs(format: ExportFormat) {
        showSaveAsDialog = false
        val current = state.currentNote ?: return
        val name = suggestedExportFileName(context, current, format)
        when (format) {
            ExportFormat.TXT -> exportTxtLauncher.launch(name)
            ExportFormat.WORD -> exportWordLauncher.launch(name)
            ExportFormat.PDF -> exportPdfLauncher.launch(name)
            ExportFormat.MARKDOWN -> exportMarkdownLauncher.launch(name)
        }
    }

    // Import via Storage Access Framework (open document). The
    // user just taps a file — the app detects its kind itself, so
    // importing takes zero choices. A PDF or Word file keeps its
    // format: a copy is stored as-is and the entry opens in that
    // format's read-only viewer. Anything else is read as text,
    // including a Markdown (.md) file: Markdown is plain text,
    // so it comes in as an editable note with its markup
    // characters kept exactly as they are, never rendered.
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        when (importKind(context, uri)) {
            ImportKind.PDF -> viewModel.importPdf(uri)
            ImportKind.DOCX -> viewModel.importDocx(uri)
            ImportKind.LEGACY_DOC -> viewModel.importDoc(uri)
            ImportKind.TEXT -> viewModel.importTextFromUri(uri)
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let { messageRes ->
            Toast.makeText(context, messageRes, Toast.LENGTH_SHORT).show()
            viewModel.clearMessage()
        }
    }

    // ---- Update check on launch (1.0.1) ----
    // Once per cold launch, quietly ask GitHub whether a newer
    // Clear Notes release exists. The process-level guard makes it
    // fire exactly once: not on rotation or recreation, and never
    // a second time while the app is being used — so if the user
    // dismisses the alert, it is gone for that launch and does not
    // nag. Only a newer version speaks up, through the same update
    // alert the Settings check uses (UpdateFlowDialogs, below);
    // an up-to-date result and any failure (no network, GitHub
    // unreachable) stay completely silent here — messages belong
    // to the manual check in Settings. Nothing downloads on its
    // own: the download still starts only when the user taps
    // Install on the alert.
    val launchUpdateFlow = remember { UpdateFlowState() }
    LaunchedEffect(Unit) {
        if (!launchUpdateCheckDone) {
            launchUpdateCheckDone = true
            try {
                val latest = withContext(Dispatchers.IO) {
                    UpdateChecker.fetchLatestRelease()
                }
                if (UpdateChecker.isNewer(
                        latest.version,
                        UpdateChecker.installedVersion(context)
                    )
                ) {
                    launchUpdateFlow.availableRelease = latest
                }
            } catch (e: Exception) {
                // Silent on launch by design; the manual check in
                // Settings is the one that reports failures.
            }
        }
    }

    // System back: close help first, then settings, then the editor, then leave selection mode.
    BackHandler(enabled = showHelp || showSettings || note != null || state.selectionMode) {
        when {
            showHelp -> showHelp = false
            showSettings -> showSettings = false
            note != null -> viewModel.closeEditor()
            else -> viewModel.exitSelectionMode()
        }
    }

    when {
        showHelp -> HelpScreen(
            onBack = { showHelp = false }
        )

        showSettings -> SettingsScreen(
            spellCheckEnabled = state.spellCheckEnabled,
            accessibilityHintsEnabled = state.accessibilityHintsEnabled,
            themeMode = state.themeMode,
            resumeReadingEnabled = state.resumeReadingEnabled,
            resumeEditingEnabled = state.resumeEditingEnabled,
            onSpellCheckChange = viewModel::setSpellCheck,
            onAccessibilityHintsChange = viewModel::setAccessibilityHints,
            onThemeModeChange = viewModel::setThemeMode,
            onResumeReadingChange = viewModel::setResumeReadingEnabled,
            onResumeEditingChange = viewModel::setResumeEditingEnabled,
            onOpenHelp = { showHelp = true },
            onBack = { showSettings = false }
        )

        note != null && note.isPdf -> androidx.compose.runtime.key(note.id) {
            // The viewer exists only while a PDF is open; nothing
            // about PDFs appears anywhere else in the app.
            PdfViewerScreen(
                title = note.title,
                file = viewModel.pdfFile(note),
                startPage = viewModel.pdfStartPage(note),
                onPageChange = { page -> viewModel.onPdfPageRead(note, page) },
                onBack = viewModel::closeEditor,
                onEditAsNote = { viewModel.createEditableNoteFromPdf(note) }
            )
        }

        note != null && note.isDocx -> androidx.compose.runtime.key(note.id) {
            // The Word view exists only while a document is open,
            // under the same rule as the PDF viewer.
            DocxViewerScreen(
                title = note.title,
                file = viewModel.docxFile(note),
                onBack = viewModel::closeEditor
            )
        }

        note != null && note.isDoc -> androidx.compose.runtime.key(note.id) {
            // The legacy Word view, under the same rule as the
            // other viewers: it exists only while a .doc is open.
            DocViewerScreen(
                title = note.title,
                file = viewModel.docFile(note),
                onBack = viewModel::closeEditor
            )
        }

        note != null -> NoteEditorScreen(
            note = note,
            isNewNote = state.currentNoteIsNew,
            spellCheckEnabled = state.spellCheckEnabled,
            initialCursor = state.editorCursorStart,
            onTitleChange = viewModel::updateTitle,
            onContentChange = viewModel::updateContent,
            onCursorChange = viewModel::onEditorCursorChange,
            onBack = viewModel::closeEditor,
            onSave = viewModel::saveNow,
            onExport = { showSaveAsDialog = true },
            onShare = { shareNote(context, note) },
            cloudApps = cloudApps,
            onSendToCloudApp = { app ->
                if (!sendToCloudApp(context, note, app)) {
                    Toast.makeText(context, R.string.cloud_app_failed, Toast.LENGTH_SHORT).show()
                }
            },
            onChooseCloudOrFolder = { showSaveAsDialog = true },
            onDelete = viewModel::deleteCurrentNote
        )

        else -> NotesListScreen(
            state = state,
            onSearchChange = viewModel::onSearchQueryChange,
            onNoteClick = viewModel::openNote,
            onNewNote = viewModel::openNewNote,
            onOpenSettings = { showSettings = true },
            onImport = {
                importLauncher.launch(
                    arrayOf(
                        "text/*",
                        "text/markdown",
                        "application/pdf",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                        "application/msword"
                    )
                )
            },
            onSortChange = viewModel::setSortOption,
            onModifiedSinceChange = viewModel::setModifiedSince,
            onEnterSelection = viewModel::enterSelectionMode,
            onExitSelection = viewModel::exitSelectionMode,
            onToggleSelection = viewModel::toggleSelection,
            onToggleSelectAll = viewModel::toggleSelectAll,
            onDeleteSelected = viewModel::deleteSelectedNotes,
            onDeleteNote = viewModel::deleteNoteById,
            onCopyNote = viewModel::copyNoteText,
            onShareNote = { note -> shareNote(context, note) }
        )
    }

    // The export pop-up: Dan's plain question and four choices,
    // opened by the editor's Export button or by the Cloud
    // dialog's "Other cloud or folder…".
    if (showSaveAsDialog && note != null) {
        AlertDialog(
            onDismissRequest = { showSaveAsDialog = false },
            title = { Text(stringResource(R.string.save_as_title)) },
            text = {
                Column {
                    Button(
                        onClick = { launchSaveAs(ExportFormat.WORD) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(stringResource(R.string.save_as_word)) }
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { launchSaveAs(ExportFormat.PDF) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(stringResource(R.string.save_as_pdf)) }
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { launchSaveAs(ExportFormat.TXT) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(stringResource(R.string.save_as_txt)) }
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { launchSaveAs(ExportFormat.MARKDOWN) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text(stringResource(R.string.save_as_markdown)) }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = { showSaveAsDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // The once-per-launch update alert (Install / Details /
    // Dismiss), driven by the silent launch check above and
    // shared with the manual check in Settings.
    UpdateFlowDialogs(launchUpdateFlow)

    // While "Edit as note" reads a scanned PDF's pages (OCR),
    // this dialog says what the app is doing and how far it
    // has got: once the first page is read it counts pages —
    // "Reading page 3 of 25" — in a live region, so a screen
    // reader announces the count as it changes instead of the
    // reading being silent until it ends. The Cancel button
    // is the way out: it stops the reading between pages.
    // Tapping outside does nothing; the dialog is gone the
    // moment the reading ends, one way or the other.
    if (state.pdfEditWorking) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.pdf_edit_as_note)) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = if (state.pdfEditPages > 0) {
                            stringResource(
                                R.string.pdf_ocr_progress,
                                state.pdfEditPage,
                                state.pdfEditPages
                            )
                        } else {
                            stringResource(R.string.pdf_ocr_working)
                        },
                        modifier = Modifier.semantics {
                            liveRegion = LiveRegionMode.Polite
                        }
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = { viewModel.cancelPdfEdit() },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

/** The kind of file the import picker handed back, detected from its name or type. */
private enum class ImportKind { TEXT, PDF, DOCX, LEGACY_DOC }

/**
 * Works out what a picked file is, so importing takes zero
 * choices: the user taps a file and the app detects the rest.
 * The file name's extension wins when there is one (some apps
 * report a .docx under the generic Word MIME type); otherwise
 * the content type decides. Anything unrecognized is treated as
 * the plain text the import has always accepted.
 */
private fun importKind(context: Context, uri: Uri): ImportKind {
    when (displayNameOf(context, uri)?.substringAfterLast('.', "")?.lowercase()) {
        "pdf" -> return ImportKind.PDF
        "docx" -> return ImportKind.DOCX
        "doc" -> return ImportKind.LEGACY_DOC
        // A Markdown file is plain text: it follows the TXT
        // path and comes in as an editable note, markup kept.
        "md", "markdown" -> return ImportKind.TEXT
    }
    return when (context.contentResolver.getType(uri)) {
        "application/pdf" -> ImportKind.PDF
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document" ->
            ImportKind.DOCX
        "application/msword" -> ImportKind.LEGACY_DOC
        // "text/markdown" and every other text type fall through
        // to TEXT, exactly like a .txt file.
        else -> ImportKind.TEXT
    }
}

/** The picked file's display name, when its provider reports one. */
private fun displayNameOf(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver
            .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
    }.getOrNull()
}
