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
 * Suitable for a prototype; migrate to Room for production use.
 *
 * Imported files (PDF and Word) are the exception to "everything
 * is text": the file itself is copied into private storage and the
 * JSON holds only a list entry (title = the file's own name)
 * pointing at the copy.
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
    fun saveNote(note: Note): Note {
        val stored = note.copy(updatedAt = System.currentTimeMillis())
        val notes = readNotes().toMutableList()
        val index = notes.indexOfFirst { it.id == note.id }
        if (index >= 0) notes[index] = stored else notes.add(stored)
        writeNotes(notes)
        return stored
    }

    fun deleteNote(id: String) {
        val notes = readNotes()
        notes.firstOrNull { it.id == id }?.let(::deleteStoredCopies)
        writeNotes(notes.filterNot { it.id == id })
    }

    /** Deletes every note whose id is in [ids] with a single write. */
    fun deleteNotes(ids: Set<String>) {
        if (ids.isEmpty()) return
        val notes = readNotes()
        notes.filter { it.id in ids }.forEach(::deleteStoredCopies)
        writeNotes(notes.filterNot { it.id in ids })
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
     * when the copy failed or was empty (nothing is left behind).
     */
    private fun storeCopy(input: InputStream, extension: String): Pair<String, String>? {
        val id = UUID.randomUUID().toString()
        val fileName = "$id.$extension"
        val target = File(filesDir(), fileName)
        return try {
            input.use { source ->
                target.outputStream().use { out -> source.copyTo(out) }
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
            runCatching { File(filesDir(), fileName).delete() }
        }
    }

    private fun readNotes(): List<Note> {
        val json = prefs.getString(KEY_NOTES, null) ?: return emptyList()
        return try {
            val array = JSONArray(json)
            List(array.length()) { i ->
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
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeNotes(notes: List<Note>) {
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
    }

    private companion object {
        const val PREFS_NAME = "clearnotes_prefs"
        const val KEY_NOTES = "notes"
        const val KEY_SPELL_CHECK = "spell_check"
        const val KEY_A11Y_HINTS = "a11y_hints"
        const val KEY_SORT = "sort_option"
        /** Private folder holding imported-file copies (named "pdfs" since the first PDF build). */
        const val FILES_DIR = "pdfs"
    }
}
