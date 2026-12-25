package io.github.starfly7.clearnotes.ui

import android.app.Application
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
import io.github.starfly7.clearnotes.data.sortedFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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
    val spellCheckEnabled: Boolean = true,
    val accessibilityHintsEnabled: Boolean = true,
    /** One-shot message to show to the user (string resource id). */
    @StringRes val message: Int? = null
)

class NotesViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = NotesRepository(application)

    private val _uiState = MutableStateFlow(
        NotesUiState(
            sortOption = repository.sortOption,
            spellCheckEnabled = repository.spellCheckEnabled,
            accessibilityHintsEnabled = repository.accessibilityHintsEnabled
        )
    )
    val uiState: StateFlow<NotesUiState> = _uiState.asStateFlow()

    private var autosaveJob: Job? = null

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
        repository.deleteNote(id)
        _uiState.update { it.copy(message = R.string.note_deleted) }
        refreshNotes()
    }

    /** Deletes the selected notes (only ones that are listed) and leaves selection mode. */
    fun deleteSelectedNotes() {
        val ids = _uiState.value.selectedIds
        if (ids.isEmpty()) return
        repository.deleteNotes(ids)
        _uiState.update {
            it.copy(selectionMode = false, selectedIds = emptySet(), message = R.string.notes_deleted)
        }
        refreshNotes()
    }

    // ---- Editor ----

    fun openNewNote() = openNote(Note())

    fun openNote(note: Note) {
        _uiState.update { it.copy(currentNote = note) }
    }

    fun closeEditor() {
        autosaveJob?.cancel()
        _uiState.value.currentNote?.let(::persist)
        _uiState.update { it.copy(currentNote = null) }
        refreshNotes()
    }

    fun updateTitle(title: String) = editCurrent { it.copy(title = title) }

    fun updateContent(content: String) = editCurrent { it.copy(content = content) }

    fun saveNow() {
        val note = _uiState.value.currentNote ?: return
        autosaveJob?.cancel()
        val saved = persist(note)
        _uiState.update {
            it.copy(message = if (saved) R.string.note_saved else R.string.nothing_to_save)
        }
        refreshNotes()
    }

    /** Writes any edit still waiting on the autosave timer, e.g. when the app goes to the background. */
    fun flushPendingChanges() {
        if (autosaveJob?.isActive != true) return
        autosaveJob?.cancel()
        _uiState.value.currentNote?.let(::persist)
        refreshNotes()
    }

    fun deleteCurrentNote() {
        val note = _uiState.value.currentNote ?: return
        autosaveJob?.cancel()
        repository.deleteNote(note.id)
        _uiState.update { it.copy(currentNote = null, message = R.string.note_deleted) }
        refreshNotes()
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
        repository.saveNote(note)
        _uiState.update { it.copy(currentNote = note, message = R.string.note_imported) }
        refreshNotes()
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
            _uiState.value.currentNote?.let(::persist)
            refreshNotes()
        }
    }

    /**
     * Saves [note] unless it is a brand-new note that is still empty.
     * Returns true if something was written.
     */
    private fun persist(note: Note): Boolean {
        // Imported-file entries (PDF, Word) are never edited, so
        // closing a viewer has nothing to save — and must not
        // re-stamp the entry's date.
        if (note.isPdf || note.isDocx || note.isDoc) return false
        if (note.isBlank && repository.getNote(note.id) == null) return false
        repository.saveNote(note)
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
