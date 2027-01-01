package io.github.starfly7.clearnotes.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.starfly7.clearnotes.R
import io.github.starfly7.clearnotes.data.Note
import io.github.starfly7.clearnotes.data.NotesRepository
import io.github.starfly7.clearnotes.data.SortOption
import io.github.starfly7.clearnotes.data.ThemeMode
import io.github.starfly7.clearnotes.data.sortedFor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

data class NotesUiState(
    val notes: List<Note> = emptyList(),
    val searchQuery: String = "",
    val sortOption: SortOption = SortOption.DEFAULT,
    /** When set, only notes changed at or after this moment (epoch millis) are listed. */
    val modifiedSince: Long? = null,
    /** True while the list is in "select notes" mode. */
    val selectionMode: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    /** The note open in the editor, or null when the list is showing. */
    val currentNote: Note? = null,
    /** True while "Edit as note" is reading a scanned PDF's pages (OCR); the app shows a progress dialog meanwhile. */
    val pdfEditWorking: Boolean = false,
    /** Pages read so far in the running OCR read, and how many it will read in all; both 0 when no read is running. */
    val pdfEditPage: Int = 0,
    val pdfEditPages: Int = 0,
    val spellCheckEnabled: Boolean = true,
    val accessibilityHintsEnabled: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** "Pick up where you left off reading" (Settings, Other): a PDF reopens on its last-read page. */
    val resumeReadingEnabled: Boolean = true,
    /** "Pick up where you left off writing" (Settings, Other): a note reopens with the cursor where it last rested. */
    val resumeEditingEnabled: Boolean = true,
    /**
     * Where the editor should rest the writing cursor when the
     * current note opens: the saved place for that note, or 0
     * when the writing toggle is off or no place was saved.
     * The editor reports the cursor's movements back through
     * [NotesViewModel.onEditorCursorChange]; the value here is
     * only the starting point for a freshly opened note.
     */
    val editorCursorStart: Int = 0,
    /** True only while the editor holds a note the user just created with "Create a new note". */
    val currentNoteIsNew: Boolean = false,
    /** One-shot message to show to the user (string resource id). */
    @StringRes val message: Int? = null
)

class NotesViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = NotesRepository(application)

    private val _uiState = MutableStateFlow(
        NotesUiState(
            sortOption = repository.sortOption,
            spellCheckEnabled = repository.spellCheckEnabled,
            accessibilityHintsEnabled = repository.accessibilityHintsEnabled,
            themeMode = repository.themeMode,
            resumeReadingEnabled = repository.resumeReadingEnabled,
            resumeEditingEnabled = repository.resumeEditingEnabled
        )
    )
    val uiState: StateFlow<NotesUiState> = _uiState.asStateFlow()

    /**
     * One background thread that runs every note-store read and
     * write, in the order they were asked for. The store is one
     * JSON document, and writing it out used to happen on the
     * main thread inside every autosave: with a very long note
     * in the library, each pause in typing froze the screen
     * while the whole store was handled (the 1.0.22 lag fix).
     * The repository now keeps the parsed notes in memory and
     * all of its work runs here, off the screen's thread.
     */
    private val storeDispatcher: CoroutineDispatcher =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "clearnotes-store").apply { isDaemon = true }
        }.asCoroutineDispatcher()

    private var autosaveJob: Job? = null

    /** Runs note-store work on [storeDispatcher]; see its note above. */
    private fun storeLaunch(block: () -> Unit) {
        viewModelScope.launch(storeDispatcher) { block() }
    }

    /** The writing cursor's live place in the note being edited, reported by the editor on every change. */
    private var editorCursor: Int = 0

    /**
     * Set when the user taps Stop in the OCR progress dialog;
     * the page loop checks it between pages and gives up
     * without creating a note. Cleared when a read starts.
     */
    @Volatile
    private var pdfEditCancelled = false

    init {
        refreshNotes()
    }

    // ---- List ----

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        refreshNotes()
    }

    fun setSortOption(option: SortOption) {
        repository.sortOption = option
        _uiState.update { it.copy(sortOption = option) }
        refreshNotes()
    }

    /** Pass null to clear the date and time filter. */
    fun setModifiedSince(millis: Long?) {
        _uiState.update { it.copy(modifiedSince = millis) }
        refreshNotes()
    }

    // ---- Selection ----

    fun enterSelectionMode(initialId: String? = null) {
        _uiState.update { it.copy(selectionMode = true, selectedIds = setOfNotNull(initialId)) }
    }

    fun exitSelectionMode() {
        _uiState.update { it.copy(selectionMode = false, selectedIds = emptySet()) }
    }

    fun toggleSelection(id: String) {
        _uiState.update { state ->
            val ids = if (id in state.selectedIds) state.selectedIds - id else state.selectedIds + id
            state.copy(selectedIds = ids)
        }
    }

    /** Selects every note currently listed, or clears the selection if they are all selected already. */
    fun toggleSelectAll() {
        _uiState.update { state ->
            val listed = state.notes.map { it.id }.toSet()
            val allSelected = listed.isNotEmpty() && state.selectedIds.containsAll(listed)
            state.copy(selectedIds = if (allSelected) emptySet() else listed)
        }
    }

    /** Deletes one note straight from the list (used by the TalkBack "Delete note" action). */
    fun deleteNoteById(id: String) {
        _uiState.update { it.copy(message = R.string.note_deleted) }
        storeLaunch {
            repository.deleteNote(id)
            refreshNotes()
        }
    }

    /**
     * Copies a note's full text to the clipboard straight from
     * the list (the TalkBack "Copy note" action), without opening
     * the note. A text note copies its plain-text form — the same
     * text Share and Export use. An imported file (PDF, Word)
     * holds no text in its list entry, so its text is extracted
     * from the stored copy with the same extractors the read-only
     * viewers use, off the main thread; a file with no text to
     * give, or one that cannot be read, says so instead of
     * putting nothing on the clipboard.
     */
    fun copyNoteText(note: Note) {
        val app = getApplication<Application>()
        if (!note.isPdf && !note.isDocx && !note.isDoc) {
            val text = note.toPlainText()
            _uiState.update {
                it.copy(
                    message = when {
                        text.isBlank() -> R.string.note_copy_no_text
                        setClipboardText(app, note.title, text) -> R.string.note_copied
                        else -> R.string.note_copy_failed
                    }
                )
            }
            return
        }
        viewModelScope.launch {
            val extracted = withContext(Dispatchers.IO) { extractStoredText(note) }
            _uiState.update {
                it.copy(
                    message = when (extracted) {
                        is StoredText.Ok ->
                            if (setClipboardText(app, note.title, extracted.text)) {
                                R.string.note_copied
                            } else {
                                R.string.note_copy_failed
                            }
                        StoredText.NoText -> R.string.note_copy_no_text
                        StoredText.Failed -> R.string.note_copy_failed
                    }
                )
            }
        }
    }

    /** The outcome of pulling plain text out of an imported file's stored copy. */
    private sealed interface StoredText {
        /** [truncated] is true when the extractor stopped at its cap, so [text] is only the first part of the file. */
        data class Ok(val text: String, val truncated: Boolean = false) : StoredText
        data object NoText : StoredText
        data object Failed : StoredText
    }

    /**
     * Extracts a stored file's text with the viewer's own
     * extractors, flattened to plain text: Word paragraphs are
     * joined by a blank line, and the runs within a paragraph
     * run together, exactly as the Word views lay them out.
     */
    private fun extractStoredText(note: Note): StoredText {
        val app = getApplication<Application>()
        return when {
            note.isPdf -> {
                val file = pdfFile(note) ?: return StoredText.Failed
                when (val result = PdfText.extract(app, file)) {
                    is PdfText.Result.Ok -> StoredText.Ok(result.text, result.truncated)
                    PdfText.Result.NoText -> StoredText.NoText
                    PdfText.Result.Failed -> StoredText.Failed
                }
            }
            note.isDocx -> {
                val file = docxFile(note) ?: return StoredText.Failed
                when (val result = DocxText.extract(file)) {
                    is DocxText.Result.Ok -> {
                        val text = result.paragraphs.joinToString("\n\n") { paragraph ->
                            paragraph.runs.joinToString("") { run -> run.text }
                        }.trim()
                        if (text.isEmpty()) {
                            StoredText.NoText
                        } else {
                            StoredText.Ok(text, result.truncated)
                        }
                    }
                    DocxText.Result.Failed -> StoredText.Failed
                }
            }
            note.isDoc -> {
                val file = docFile(note) ?: return StoredText.Failed
                when (val result = DocText.extract(file)) {
                    is DocText.Result.Ok -> {
                        val text = result.paragraphs.joinToString("\n\n").trim()
                        if (text.isEmpty()) {
                            StoredText.NoText
                        } else {
                            StoredText.Ok(text, result.truncated)
                        }
                    }
                    DocText.Result.Failed -> StoredText.Failed
                }
            }
            else -> StoredText.Failed
        }
    }

    /** Puts [text] on the system clipboard, labelled with the note's title. False if there is no clipboard. */
    private fun setClipboardText(context: Context, label: String, text: String): Boolean {
        val clipboard =
            context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return false
        clipboard.setPrimaryClip(
            ClipData.newPlainText(
                label.ifBlank { context.getString(R.string.app_name) },
                text
            )
        )
        return true
    }

    /** Deletes the selected notes (only ones that are listed) and leaves selection mode. */
    fun deleteSelectedNotes() {
        val ids = _uiState.value.selectedIds
        if (ids.isEmpty()) return
        _uiState.update {
            it.copy(selectionMode = false, selectedIds = emptySet(), message = R.string.notes_deleted)
        }
        storeLaunch {
            repository.deleteNotes(ids)
            refreshNotes()
        }
    }

    // ---- Editor ----

    fun openNewNote() {
        editorCursor = 0
        _uiState.update {
            it.copy(currentNote = Note(), currentNoteIsNew = true, editorCursorStart = 0)
        }
    }

    fun openNote(note: Note) {
        // The note opens where the writing last stopped, when
        // the user keeps that setting on; a note made from a PDF
        // is an ordinary note here, so it is covered too.
        editorCursor =
            if (repository.resumeEditingEnabled) repository.editorCursor(note.id) else 0
        _uiState.update {
            it.copy(
                currentNote = note,
                currentNoteIsNew = false,
                editorCursorStart = editorCursor
            )
        }
    }

    /**
     * The editor calls this on every change of the writing
     * field — typing, deleting, or simply moving the cursor —
     * so the note's place is always current, not just whatever
     * it was when the note was closed. A plain field write: it
     * runs on every keystroke and must cost nothing.
     */
    fun onEditorCursorChange(offset: Int) {
        editorCursor = offset
    }

    fun closeEditor() {
        autosaveJob?.cancel()
        val note = _uiState.value.currentNote
        _uiState.update { it.copy(currentNote = null, currentNoteIsNew = false) }
        if (note != null) {
            storeLaunch {
                persist(note)
                refreshNotes()
            }
        } else {
            refreshNotes()
        }
    }

    fun updateTitle(title: String) = editCurrent { it.copy(title = title) }

    fun updateContent(content: String) = editCurrent { it.copy(content = content) }

    fun saveNow() {
        val note = _uiState.value.currentNote ?: return
        autosaveJob?.cancel()
        storeLaunch {
            val saved = persist(note)
            _uiState.update {
                it.copy(message = if (saved) R.string.note_saved else R.string.nothing_to_save)
            }
            refreshNotes()
        }
    }

    /** Writes any edit still waiting on the autosave timer, e.g. when the app goes to the background. */
    fun flushPendingChanges() {
        if (autosaveJob?.isActive != true) return
        autosaveJob?.cancel()
        val note = _uiState.value.currentNote ?: return
        storeLaunch {
            persist(note)
            refreshNotes()
        }
    }

    fun deleteCurrentNote() {
        val note = _uiState.value.currentNote ?: return
        autosaveJob?.cancel()
        _uiState.update {
            it.copy(currentNote = null, currentNoteIsNew = false, message = R.string.note_deleted)
        }
        storeLaunch {
            repository.deleteNote(note.id)
            refreshNotes()
        }
    }

    /**
     * Creates a note from imported plain text and opens it.
     * A short first line followed by more text becomes the title; otherwise the whole text is the body.
     */
    fun importText(text: String) {
        val lines = text.trim().lines()
        val firstLine = lines.first().trim()
        val note = if (lines.size > 1 && firstLine.length <= MAX_IMPORTED_TITLE_LENGTH) {
            Note(title = firstLine, content = lines.drop(1).joinToString("\n").trimStart())
        } else {
            Note(
                title = getApplication<Application>().getString(R.string.imported_note_title),
                content = text.trim()
            )
        }
        editorCursor = 0
        _uiState.update {
            it.copy(currentNote = note, editorCursorStart = 0, message = R.string.note_imported)
        }
        storeLaunch {
            repository.saveNote(note)
            refreshNotes()
        }
    }

    /**
     * Imports a PDF picked in the system file picker. The PDF keeps
     * its format: the repository stores a copy in private storage
     * and the PDF appears in the notes list under its file name,
     * where tapping it opens the read-only PDF viewer. It is never
     * converted into a text note.
     */
    fun importPdf(uri: Uri) {
        viewModelScope.launch {
            val stored = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val name = displayName(app, uri)
                        ?: app.getString(R.string.pdf_default_name)
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        repository.storePdf(input, name)
                    }
                }.getOrNull()
            }
            _uiState.update {
                it.copy(
                    message = if (stored != null) {
                        R.string.pdf_imported
                    } else {
                        R.string.pdf_import_failed
                    }
                )
            }
            refreshNotes()
        }
    }

    /** The private-storage copy behind a PDF list entry, for the viewer. */
    fun pdfFile(note: Note): File? = note.pdfFileName?.let { repository.pdfFile(it) }

    /**
     * The page the PDF viewer should open [note] on: the page
     * where reading last stopped, when the reading setting is
     * on, and the first page when it is off.
     */
    fun pdfStartPage(note: Note): Int =
        if (repository.resumeReadingEnabled) repository.pdfPage(note.id) else 0

    /**
     * The viewer reports each page it shows; the place is kept
     * only while the reading setting is on, so turning the
     * setting off also stops the remembering.
     */
    fun onPdfPageRead(note: Note, page: Int) {
        if (repository.resumeReadingEnabled) repository.setPdfPage(note.id, page)
    }

    /**
     * "Edit as note" for an imported PDF (the PDF viewer's
     * action): takes the PDF's extracted text — pulled by the
     * same [extractStoredText] path "Copy note" uses, which runs
     * the viewer's own [PdfText] extractor — and makes a NEW,
     * ordinary editable note from it, then opens that note in
     * the editor. The PDF entry itself is untouched and stays
     * read-only: an imported file is never converted or
     * modified. A PDF with no text layer (a scan, a photo)
     * falls back to reading its pages with OCR — see
     * [readScannedPdf] — and only a PDF that yields no words
     * either way creates nothing and says so plainly.
     *
     * The extracted-text path keeps its own long-standing
     * safety ceiling inside the extractor (a note holds at
     * most about half a million characters of PDF text); the
     * OCR path reads every page, however many there are.
     */
    fun createEditableNoteFromPdf(note: Note) {
        if (!note.isPdf) return
        viewModelScope.launch {
            val extracted = withContext(Dispatchers.IO) { extractStoredText(note) }
            when (extracted) {
                is StoredText.Ok -> openCreatedNote(
                    note,
                    extracted.text,
                    if (extracted.truncated) {
                        R.string.pdf_edit_created_partial
                    } else {
                        R.string.pdf_edit_created
                    }
                )
                StoredText.NoText -> readScannedPdf(note)
                StoredText.Failed -> _uiState.update {
                    it.copy(message = R.string.pdf_text_failed)
                }
            }
        }
    }

    /** Stops a running "Edit as note" page read; the read gives up between pages and creates nothing. */
    fun cancelPdfEdit() {
        pdfEditCancelled = true
    }

    /**
     * The OCR half of "Edit as note": a PDF whose pages are
     * pictures has no text to extract, so its pages are read by
     * [PdfOcr] instead. There is no page cap (Dan's ruling,
     * 2026-12-30): a cap would stop a user partway through
     * their own document, so every page is read however long
     * it takes. Reading a long book takes minutes, so the
     * working flag goes up first — the app shows its progress
     * dialog, counting the pages as they are read — and the
     * user can stop the read at any point; a stopped read
     * creates nothing and says so. Only when every page was
     * read and OCR still found no words does the "no text to
     * edit" message appear.
     */
    private suspend fun readScannedPdf(note: Note) {
        val file = pdfFile(note)
        if (file == null) {
            _uiState.update { it.copy(message = R.string.pdf_text_failed) }
            return
        }
        pdfEditCancelled = false
        _uiState.update { it.copy(pdfEditWorking = true, pdfEditPage = 0, pdfEditPages = 0) }
        val result = withContext(Dispatchers.IO) {
            PdfOcr.recognize(
                file,
                onProgress = { page, total ->
                    _uiState.update { it.copy(pdfEditPage = page, pdfEditPages = total) }
                },
                isCancelled = { pdfEditCancelled }
            )
        }
        when (result) {
            is PdfOcr.Result.Ok -> openCreatedNote(note, result.text, R.string.pdf_edit_created)
            PdfOcr.Result.NoText -> _uiState.update {
                it.copy(
                    pdfEditWorking = false,
                    pdfEditPage = 0,
                    pdfEditPages = 0,
                    message = R.string.pdf_edit_no_text
                )
            }
            PdfOcr.Result.Cancelled -> _uiState.update {
                it.copy(
                    pdfEditWorking = false,
                    pdfEditPage = 0,
                    pdfEditPages = 0,
                    message = R.string.pdf_ocr_cancelled
                )
            }
            PdfOcr.Result.Failed -> _uiState.update {
                it.copy(
                    pdfEditWorking = false,
                    pdfEditPage = 0,
                    pdfEditPages = 0,
                    message = R.string.pdf_text_failed
                )
            }
        }
    }

    /** Saves the new editable note made from a PDF and opens it in the editor, announcing it with [messageRes]. */
    private suspend fun openCreatedNote(pdfNote: Note, text: String, messageRes: Int) {
        val created = withContext(storeDispatcher) {
            repository.saveNote(
                Note(
                    title = editableTitleFor(pdfNote),
                    content = text
                )
            )
        }
        editorCursor = 0
        _uiState.update {
            it.copy(
                pdfEditWorking = false,
                pdfEditPage = 0,
                pdfEditPages = 0,
                currentNote = created,
                editorCursorStart = 0,
                message = messageRes
            )
        }
        refreshNotes()
    }

    /**
     * The title for a note created from a PDF: the PDF entry's
     * own title — its file name — without the ".pdf" ending, so
     * "Meeting notes.pdf" becomes the note "Meeting notes". A
     * name that is nothing but the ending falls back to the
     * plain imported-note title.
     */
    private fun editableTitleFor(note: Note): String {
        val name = note.title.trim()
        val stripped = if (name.lowercase().endsWith(".pdf")) {
            name.dropLast(4).trim()
        } else {
            name
        }
        return stripped.ifBlank {
            getApplication<Application>().getString(R.string.imported_note_title)
        }
    }

    /**
     * Imports a Word document picked in the system file picker. The
     * .docx is stored byte-for-byte — a Word file stays a Word
     * file — and appears in the notes list under its file name,
     * where tapping it opens the read-only Word view.
     */
    fun importDocx(uri: Uri) {
        viewModelScope.launch {
            val stored = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val name = displayName(app, uri)
                        ?: app.getString(R.string.docx_default_name)
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        repository.storeDocx(input, name)
                    }
                }.getOrNull()
            }
            _uiState.update {
                it.copy(
                    message = if (stored != null) {
                        R.string.docx_imported
                    } else {
                        R.string.docx_import_failed
                    }
                )
            }
            refreshNotes()
        }
    }

    /** The private-storage copy behind a Word list entry, for the viewer. */
    fun docxFile(note: Note): File? = note.docxFileName?.let { repository.docxFile(it) }

    /**
     * Imports a legacy Word document picked in the system file
     * picker. The .doc is stored byte-for-byte — a Word file
     * stays a Word file — and appears in the notes list under
     * its file name, where tapping it opens the read-only Word
     * view. The Word strings are shared with .docx: their
     * wording names Word documents generally.
     */
    fun importDoc(uri: Uri) {
        viewModelScope.launch {
            val stored = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val name = displayName(app, uri)
                        ?: app.getString(R.string.docx_default_name)
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        repository.storeDoc(input, name)
                    }
                }.getOrNull()
            }
            _uiState.update {
                it.copy(
                    message = if (stored != null) {
                        R.string.docx_imported
                    } else {
                        R.string.docx_import_failed
                    }
                )
            }
            refreshNotes()
        }
    }

    /** The private-storage copy behind a legacy Word list entry, for the viewer. */
    fun docFile(note: Note): File? = note.docFileName?.let { repository.docFile(it) }

    /**
     * Imports a plain-text file as a note, reading it off the main
     * thread in chunks. The read is capped: a text file too large
     * to hold as a note fails with a friendly message instead of
     * running the app out of memory. A successful import behaves
     * exactly like the original text import (see [importText]).
     */
    fun importTextFromUri(uri: Uri) {
        viewModelScope.launch {
            var tooLarge = false
            val text = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    app.contentResolver.openInputStream(uri)?.use { input ->
                        val builder = StringBuilder()
                        input.bufferedReader(Charsets.UTF_8).use { reader ->
                            val chunk = CharArray(READ_CHUNK_CHARS)
                            while (true) {
                                val read = reader.read(chunk)
                                if (read < 0) break
                                builder.append(chunk, 0, read)
                                if (builder.length > MAX_IMPORTED_TEXT_CHARS) {
                                    tooLarge = true
                                    break
                                }
                            }
                        }
                        builder.toString()
                    }
                }.getOrNull()
            }
            when {
                tooLarge -> _uiState.update {
                    it.copy(message = R.string.import_too_large)
                }
                text.isNullOrBlank() -> _uiState.update {
                    it.copy(message = R.string.import_failed)
                }
                else -> importText(text)
            }
        }
    }

    /** The picked document's own file name, when the provider reports one. */
    private fun displayName(context: Context, uri: Uri): String? =
        runCatching {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()?.takeIf { it.isNotBlank() }

    // ---- Settings ----

    fun setSpellCheck(enabled: Boolean) {
        repository.spellCheckEnabled = enabled
        _uiState.update { it.copy(spellCheckEnabled = enabled) }
    }

    fun setAccessibilityHints(enabled: Boolean) {
        repository.accessibilityHintsEnabled = enabled
        _uiState.update { it.copy(accessibilityHintsEnabled = enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        repository.themeMode = mode
        _uiState.update { it.copy(themeMode = mode) }
    }

    fun setResumeReadingEnabled(enabled: Boolean) {
        repository.resumeReadingEnabled = enabled
        _uiState.update { it.copy(resumeReadingEnabled = enabled) }
    }

    fun setResumeEditingEnabled(enabled: Boolean) {
        repository.resumeEditingEnabled = enabled
        _uiState.update { it.copy(resumeEditingEnabled = enabled) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    // ---- Internals ----

    /** Applies search, the date/time filter and the sort order, and drops selections that are no longer listed. */
    private fun refreshNotes() {
        val state = _uiState.value
        val since = state.modifiedSince
        val visible = repository.search(state.searchQuery)
            .filter { since == null || it.updatedAt >= since }
            .sortedFor(state.sortOption)
        val visibleIds = visible.map { it.id }.toSet()
        _uiState.update { it.copy(notes = visible, selectedIds = it.selectedIds.intersect(visibleIds)) }
        // If that read found damaged stored notes, say so once:
        // the repository preserved the original data and showed
        // everything it could read, but never silently.
        if (repository.consumeReadProblem()) {
            _uiState.update { it.copy(message = R.string.notes_read_problem) }
        }
    }

    private fun editCurrent(transform: (Note) -> Note) {
        if (_uiState.value.currentNote == null) return
        _uiState.update { state -> state.copy(currentNote = state.currentNote?.let(transform)) }
        scheduleAutosave()
    }

    private fun scheduleAutosave() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(AUTOSAVE_DELAY_MS)
            val note = _uiState.value.currentNote ?: return@launch
            // The save itself runs on the store thread, never on
            // the screen's thread — see storeDispatcher.
            withContext(storeDispatcher) { persist(note) }
            refreshNotes()
        }
    }

    /**
     * Saves [note] and, with it, the writing cursor's place, so
     * the two always agree. Store-thread only: every caller
     * reaches this through [storeDispatcher].
     */
    private fun persist(note: Note): Boolean {
        // Imported-file entries (PDF, Word) are never edited, so
        // closing a viewer has nothing to save — and must not
        // re-stamp the entry's date.
        if (note.isPdf || note.isDocx || note.isDoc) return false
        if (note.isBlank && repository.getNote(note.id) == null) return false
        repository.saveNote(note)
        if (repository.resumeEditingEnabled) {
            repository.setEditorCursor(
                note.id,
                editorCursor.coerceIn(0, note.content.length)
            )
        }
        return true
    }

    private companion object {
        const val AUTOSAVE_DELAY_MS = 1200L
        const val MAX_IMPORTED_TITLE_LENGTH = 60
        const val READ_CHUNK_CHARS = 8192
        /** ~5 million characters: far beyond any real note, small enough to always fit in memory. */
        const val MAX_IMPORTED_TEXT_CHARS = 5_000_000
    }
}
