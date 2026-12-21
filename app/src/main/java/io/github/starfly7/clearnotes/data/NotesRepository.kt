package io.github.starfly7.clearnotes.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Stores notes as a JSON array in SharedPreferences.
 * Suitable for a prototype; migrate to Room for production use.
 */
class NotesRepository(context: Context) {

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
        writeNotes(readNotes().filterNot { it.id == id })
    }

    /** Deletes every note whose id is in [ids] with a single write. */
    fun deleteNotes(ids: Set<String>) {
        if (ids.isEmpty()) return
        writeNotes(readNotes().filterNot { it.id in ids })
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
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeNotes(notes: List<Note>) {
        val array = JSONArray()
        notes.forEach { note ->
            array.put(
                JSONObject()
                    .put("id", note.id)
                    .put("title", note.title)
                    .put("content", note.content)
                    .put("updatedAt", note.updatedAt)
            )
        }
        prefs.edit().putString(KEY_NOTES, array.toString()).apply()
    }

    private companion object {
        const val PREFS_NAME = "clearnotes_prefs"
        const val KEY_NOTES = "notes"
        const val KEY_SPELL_CHECK = "spell_check"
        const val KEY_A11Y_HINTS = "a11y_hints"
        const val KEY_SORT = "sort_option"
    }
}
