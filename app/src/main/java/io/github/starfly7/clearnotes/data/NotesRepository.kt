package io.github.starfly7.clearnotes.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.UUID

/**
 * Stores notes as a JSON array in SharedPreferences.
 *
 * The store guards its own data: reads tolerate a single damaged
 * entry (it is skipped, the rest still load), the last JSON that
 * read back cleanly is kept under a second key, and if the stored
 * JSON ever becomes unreadable as a whole, the raw text is first
 * preserved to a backup file and the last-known-good copy is
 * restored — a damaged store can never silently turn into an
 * empty library that the next save would make permanent. A read
 * that hit damage raises a flag (see [consumeReadProblem]) so
 * the app can tell the user what happened.
 *
 * Imported files (PDF and Word) are the exception to "everything
 * is text": the file itself is copied into private storage and the
 * JSON holds only a list entry (title = the file's own name)
 * pointing at the copy.
 *
 * The parsed notes are kept in memory after the first read and
 * every store operation is synchronized (see [cachedNotes]):
 * re-parsing the whole store for each autosave made editing a
 * library with a very long note stutter.
 *
 * The repository also keeps the "pick up where you left off"
 * places — the page a PDF was last read at and the spot the
 * writing cursor last rested in a note — as small per-note
 * values beside the settings, plus the two switches that turn
 * each kind of remembering on or off.
 */
class NotesRepository(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var spellCheckEnabled: Boolean
        get() = prefs.getBoolean(KEY_SPELL_CHECK, true)
        set(value) = prefs.edit().putBoolean(KEY_SPELL_CHECK, value).apply()

    var accessibilityHintsEnabled: Boolean
        get() = prefs.getBoolean(KEY_A11Y_HINTS, true)
        set(value) = prefs.edit().putBoolean(KEY_A11Y_HINTS, value).apply()

    var sortOption: SortOption
        get() = SortOption.fromName(prefs.getString(KEY_SORT, null))
        set(value) = prefs.edit().putString(KEY_SORT, value.name).apply()

    var themeMode: ThemeMode
        get() = ThemeMode.fromName(prefs.getString(KEY_THEME_MODE, null))
        set(value) = prefs.edit().putString(KEY_THEME_MODE, value.name).apply()

    /** "Pick up where you left off reading": a PDF reopens on the page where reading stopped. On unless the user turns it off. */
    var resumeReadingEnabled: Boolean
        get() = prefs.getBoolean(KEY_RESUME_READING, true)
        set(value) = prefs.edit().putBoolean(KEY_RESUME_READING, value).apply()

    /** "Pick up where you left off writing": a note reopens with the cursor where it last rested. On unless the user turns it off. */
    var resumeEditingEnabled: Boolean
        get() = prefs.getBoolean(KEY_RESUME_EDITING, true)
        set(value) = prefs.edit().putBoolean(KEY_RESUME_EDITING, value).apply()

    /** The page (0-based) a PDF was last read at, or 0 when it has never been opened. */
    fun pdfPage(noteId: String): Int =
        prefs.getInt(KEY_PDF_PAGE_PREFIX + noteId, 0).coerceAtLeast(0)

    fun setPdfPage(noteId: String, page: Int) {
        prefs.edit().putInt(KEY_PDF_PAGE_PREFIX + noteId, page.coerceAtLeast(0)).apply()
    }

    /** Where the writing cursor last rested in a note, counted in characters from the start; 0 when never edited. */
    fun editorCursor(noteId: String): Int =
        prefs.getInt(KEY_EDITOR_CURSOR_PREFIX + noteId, 0).coerceAtLeast(0)

    fun setEditorCursor(noteId: String, offset: Int) {
        prefs.edit().putInt(KEY_EDITOR_CURSOR_PREFIX + noteId, offset.coerceAtLeast(0)).apply()
    }

    /** Forgets the saved reading page and writing place of a note that is going away. */
    private fun forgetPlaces(noteId: String) {
        prefs.edit()
            .remove(KEY_PDF_PAGE_PREFIX + noteId)
            .remove(KEY_EDITOR_CURSOR_PREFIX + noteId)
            .apply()
    }

    fun getAllNotes(): List<Note> =
        readNotes().sortedByDescending { it.updatedAt }

    fun getNote(id: String): Note? = readNotes().firstOrNull { it.id == id }

    fun search(query: String): List<Note> {
        val q = query.trim()
        if (q.isEmpty()) return getAllNotes()
        return getAllNotes().filter {
            it.title.contains(q, ignoreCase = true) || it.content.contains(q, ignoreCase = true)
        }
    }

    /** Inserts or updates [note], stamping it with the current time. Returns the stored note. */
    @Synchronized
    fun saveNote(note: Note): Note {
        val stored = note.copy(updatedAt = System.currentTimeMillis())
        val notes = readNotes().toMutableList()
        val index = notes.indexOfFirst { it.id == note.id }
        if (index >= 0) notes[index] = stored else notes.add(stored)
        writeNotes(notes)
        return stored
    }

    @Synchronized
    fun deleteNote(id: String) {
        val notes = readNotes()
        notes.firstOrNull { it.id == id }?.let(::deleteStoredCopies)
        writeNotes(notes.filterNot { it.id == id })
        forgetPlaces(id)
    }

    /** Deletes every note whose id is in [ids] with a single write. */
    @Synchronized
    fun deleteNotes(ids: Set<String>) {
        if (ids.isEmpty()) return
        val notes = readNotes()
        notes.filter { it.id in ids }.forEach(::deleteStoredCopies)
        writeNotes(notes.filterNot { it.id in ids })
        ids.forEach(::forgetPlaces)
    }

    // ---- Imported files (PDF and Word) ----
    //
    // An imported file keeps its format: the bytes are copied into
    // private storage untouched, and the JSON holds only a list
    // entry (title = the file's own name) pointing at the copy.
    // Deleting the entry deletes the copy.

    /** The stored copy behind a PDF list entry. */
    fun pdfFile(fileName: String): File = File(filesDir(), fileName)

    /** The stored copy behind a Word list entry. */
    fun docxFile(fileName: String): File = File(filesDir(), fileName)

    /** The stored copy behind a legacy Word (.doc) list entry. */
    fun docFile(fileName: String): File = File(filesDir(), fileName)

    /**
     * Stores a copy of an imported PDF and records a list entry
     * titled [displayName] (the PDF's own file name). Returns the
     * stored entry, or null when the copy failed — a failed copy
     * records nothing and leaves no partial file behind.
     */
    fun storePdf(input: InputStream, displayName: String): Note? {
        val stored = storeCopy(input, "pdf") ?: return null
        return saveNote(
            Note(
                id = stored.first,
                title = displayName.ifBlank { stored.second },
                pdfFileName = stored.second
            )
        )
    }

    /** The Word twin of [storePdf]: the .docx is stored byte-for-byte. */
    fun storeDocx(input: InputStream, displayName: String): Note? {
        val stored = storeCopy(input, "docx") ?: return null
        return saveNote(
            Note(
                id = stored.first,
                title = displayName.ifBlank { stored.second },
                docxFileName = stored.second
            )
        )
    }

    /** The legacy Word twin of [storePdf]: the .doc is stored byte-for-byte. */
    fun storeDoc(input: InputStream, displayName: String): Note? {
        val stored = storeCopy(input, "doc") ?: return null
        return saveNote(
            Note(
                id = stored.first,
                title = displayName.ifBlank { stored.second },
                docFileName = stored.second
            )
        )
    }

    /**
     * Copies [input] into private storage as "<id>.<extension>".
     * Returns the new entry's id and the stored file name, or null
     * when the copy failed, was empty, or grew past
     * [MAX_STORED_COPY_BYTES] (nothing is left behind). The ceiling
     * matches the one on text imports, so a single huge pick cannot
     * fill the phone's storage.
     */
    private fun storeCopy(input: InputStream, extension: String): Pair<String, String>? {
        val id = UUID.randomUUID().toString()
        val fileName = "$id.$extension"
        val target = File(filesDir(), fileName)
        return try {
            var copied = 0L
            input.use { source ->
                target.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        copied += read
                        if (copied > MAX_STORED_COPY_BYTES) {
                            throw IllegalStateException("Imported file is larger than 100 MB")
                        }
                        out.write(buffer, 0, read)
                    }
                }
            }
            if (target.length() == 0L) {
                target.delete()
                null
            } else {
                id to fileName
            }
        } catch (_: Exception) {
            target.delete()
            null
        }
    }

    private fun filesDir(): File = File(context.filesDir, FILES_DIR).apply { mkdirs() }

    private fun deleteStoredCopies(note: Note) {
        listOfNotNull(note.pdfFileName, note.docxFileName, note.docFileName).forEach { fileName ->
            try {
                File(filesDir(), fileName).delete()
            } catch (_: Throwable) {
                // A copy that cannot be deleted is left behind;
                // it never blocks deleting the note itself.
            }
        }
    }

    /** Set when a read finds damaged stored data; see [consumeReadProblem]. */
    @Volatile
    private var readProblem = false

    /**
     * Returns true once if any read since the last call found
     * damaged stored notes (entries skipped, or the whole store
     * unreadable and recovered from the last-known-good copy).
     * The caller surfaces it to the user; reading it clears it.
     */
    fun consumeReadProblem(): Boolean {
        val problem = readProblem
        readProblem = false
        return problem
    }

    /**
     * The notes as last read or written in this process, or
     * null before the first read. Every write funnels through
     * [writeNotes], which keeps this copy current, and the
     * store operations are synchronized, so no caller can catch
     * the copy half-updated. Before this copy existed, each
     * autosave re-read and re-parsed the entire store several
     * times over — with a very long note in the library that
     * was the editing lag Dan felt (1.0.22).
     */
    private var cachedNotes: List<Note>? = null

    @Synchronized
    private fun readNotes(): List<Note> {
        cachedNotes?.let { return it }
        val loaded = loadNotes()
        cachedNotes = loaded
        return loaded
    }

    /** Reads and parses the stored notes from preferences; [readNotes] caches the result. */
    private fun loadNotes(): List<Note> {
        val json = prefs.getString(KEY_NOTES, null) ?: return emptyList()
        parseNotes(json)?.let { return it }
        // The stored JSON cannot be read as an array at all —
        // a truncated write, a format change, a damaged store.
        // Never let the empty result stand in for the library:
        // the next save would write it back over the original
        // and make the loss permanent. Keep the raw text aside
        // first, then fall back to the last-known-good copy.
        readProblem = true
        preserveUnreadableNotes(json)
        val lastGood = prefs.getString(KEY_NOTES_LAST_GOOD, null)
        val recovered = lastGood?.let { parseNotes(it) }
        if (recovered != null) {
            prefs.edit().putString(KEY_NOTES, lastGood).apply()
            return recovered
        }
        return emptyList()
    }

    /**
     * Parses [json] into notes, or null when the text is not a
     * readable JSON array at all. A single damaged entry is
     * skipped — the rest of the library still loads — and the
     * damage is flagged and preserved, never silent.
     */
    private fun parseNotes(json: String): List<Note>? {
        val array = try {
            JSONArray(json)
        } catch (_: Exception) {
            return null
        }
        val notes = ArrayList<Note>(array.length())
        var dropped = false
        for (i in 0 until array.length()) {
            val note = try {
                val obj = array.getJSONObject(i)
                Note(
                    id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                    title = obj.optString("title"),
                    content = obj.optString("content"),
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                    pdfFileName = obj.optString("pdfFileName").ifBlank { null },
                    docxFileName = obj.optString("docxFileName").ifBlank { null },
                    docFileName = obj.optString("docFileName").ifBlank { null }
                )
            } catch (_: Exception) {
                null
            }
            if (note != null) notes.add(note) else dropped = true
        }
        if (dropped) {
            readProblem = true
            preserveUnreadableNotes(json)
        }
        return notes
    }

    /**
     * Keeps the raw text of an unreadable notes store: a copy
     * in a clearly named backup file in the app's private
     * storage, so the original words survive whatever the app
     * does next. The same damaged text is preserved only once.
     */
    private fun preserveUnreadableNotes(json: String) {
        if (json.isBlank()) return
        if (prefs.getString(KEY_NOTES_PRESERVED, null) == json) return
        prefs.edit().putString(KEY_NOTES_PRESERVED, json).apply()
        try {
            File(
                context.filesDir,
                "$PRESERVED_FILE_PREFIX${System.currentTimeMillis()}.json"
            ).writeText(json)
        } catch (_: Exception) {
            // The prefs copy above still holds the raw text;
            // a failed backup file must not break the read.
        }
    }

    /** True when [json] parses as a JSON array (its entries are not checked). */
    private fun isReadableArray(json: String): Boolean = try {
        JSONArray(json)
        true
    } catch (_: Exception) {
        false
    }

    @Synchronized
    private fun writeNotes(notes: List<Note>) {
        // Keep the last store that read back cleanly under its
        // own key before overwriting: if a future write is ever
        // damaged, readNotes() restores from this copy.
        val current = prefs.getString(KEY_NOTES, null)
        if (current != null && isReadableArray(current)) {
            prefs.edit().putString(KEY_NOTES_LAST_GOOD, current).apply()
        }
        val array = JSONArray()
        notes.forEach { note ->
            val obj = JSONObject()
                .put("id", note.id)
                .put("title", note.title)
                .put("content", note.content)
                .put("updatedAt", note.updatedAt)
            if (note.pdfFileName != null) {
                obj.put("pdfFileName", note.pdfFileName)
            }
            if (note.docxFileName != null) {
                obj.put("docxFileName", note.docxFileName)
            }
            if (note.docFileName != null) {
                obj.put("docFileName", note.docFileName)
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_NOTES, array.toString()).apply()
        cachedNotes = notes
    }

    private companion object {
        const val PREFS_NAME = "clearnotes_prefs"
        const val KEY_NOTES = "notes"
        /** The last notes JSON that read back cleanly; the recovery copy for [KEY_NOTES]. */
        const val KEY_NOTES_LAST_GOOD = "notes_last_good"
        /** The last unreadable notes JSON that was preserved, so it is only filed once. */
        const val KEY_NOTES_PRESERVED = "notes_preserved_unreadable"
        /** Backup files holding preserved unreadable notes start with this name. */
        const val PRESERVED_FILE_PREFIX = "notes-unreadable-backup-"
        const val KEY_SPELL_CHECK = "spell_check"
        const val KEY_A11Y_HINTS = "a11y_hints"
        const val KEY_SORT = "sort_option"
        const val KEY_THEME_MODE = "theme_mode"
        const val KEY_RESUME_READING = "resume_reading"
        const val KEY_RESUME_EDITING = "resume_editing"
        /** Per-note saved places: the full key is this prefix plus the note's id. */
        const val KEY_PDF_PAGE_PREFIX = "pdf_page_"
        const val KEY_EDITOR_CURSOR_PREFIX = "editor_cursor_"
        /** Private folder holding imported-file copies (named "pdfs" since the first PDF build). */
        const val FILES_DIR = "pdfs"
        /** Largest binary file an import may store (about 100 MB). */
        const val MAX_STORED_COPY_BYTES = 100L * 1024 * 1024
    }
}
