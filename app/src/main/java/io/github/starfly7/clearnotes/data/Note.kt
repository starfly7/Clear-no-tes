package io.github.starfly7.clearnotes.data

import java.util.UUID

data class Note(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val content: String = "",
    val updatedAt: Long = System.currentTimeMillis()
) {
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
