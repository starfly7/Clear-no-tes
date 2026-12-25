package io.github.starfly7.clearnotes.data

import java.util.UUID

data class Note(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    /**
     * For an imported PDF: the name of its copy in the app's private
     * storage (see NotesRepository). Null for a normal text note.
     * A PDF item keeps its format — it is never converted to text
     * and never edited; tapping it opens the read-only PDF viewer.
     */
    val pdfFileName: String? = null,
    /**
     * For an imported Word document: the name of its byte-for-byte
     * copy in private storage. Null for everything else. A Word
     * item stays a Word file — it is opened read-only (its text is
     * extracted for reading, the file itself is never modified)
     * and is never edited.
     */
    val docxFileName: String? = null,
    /**
     * For an imported legacy Word (.doc) document: the name of its
     * byte-for-byte copy in private storage. Null for everything
     * else. Like a .docx item, a .doc stays exactly as it was —
     * opened read-only, its text extracted for reading, the file
     * itself never modified — and is never edited.
     */
    val docFileName: String? = null
) {
    /** True when this list item is an imported PDF, not a text note. */
    val isPdf: Boolean
        get() = pdfFileName != null

    /** True when this list item is an imported Word document. */
    val isDocx: Boolean
        get() = docxFileName != null

    /** True when this list item is an imported legacy Word (.doc) document. */
    val isDoc: Boolean
        get() = docFileName != null

    val isBlank: Boolean
        get() = title.isBlank() && content.isBlank()

    /** First non-blank line of the content, used as a short list preview. */
    val preview: String
        get() = content.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(PREVIEW_LENGTH).orEmpty()

    /** Plain-text form used for sharing and exporting. */
    fun toPlainText(): String = buildString {
        if (title.isNotBlank()) {
            append(title)
            append("\n\n")
        }
        append(content)
    }

    private companion object {
        const val PREVIEW_LENGTH = 120
    }
}
