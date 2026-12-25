package io.github.starfly7.clearnotes.ui

import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.extractor.WordExtractor
import java.io.File

/**
 * Extracts the readable text of a legacy Word (.doc) file for
 * the read-only Word view. Android has no built-in reader for
 * the binary .doc format, so this uses Apache POI's HWPF — the
 * one library added for this format, and used for nothing else.
 *
 * What is kept: paragraphs, in document order; tables are read
 * cell by cell, in file order, as in the .docx view. What is not
 * kept: fonts, colors, images, and run formatting such as bold
 * and italic — HWPF's paragraph text does not carry them, and
 * the .doc view is a reading view, not a rendering.
 *
 * The stored .doc is only ever read, never modified. A file
 * that is not a real .doc (damaged, encrypted, or another format
 * with the wrong extension) fails cleanly.
 *
 * Extraction is capped, so a hostile or enormous document cannot
 * run the app out of memory: reading stops at the caps and the
 * result is marked truncated.
 */
object DocText {

    sealed interface Result {
        data class Ok(
            val paragraphs: List<String>,
            val truncated: Boolean
        ) : Result

        data object Failed : Result
    }

    private const val MAX_PARAGRAPHS = 5_000
    private const val MAX_TOTAL_CHARS = 1_000_000

    fun extract(file: File): Result {
        return try {
            file.inputStream().use { input ->
                HWPFDocument(input).use { document ->
                    val extractor = WordExtractor(document)
                    val paragraphs = mutableListOf<String>()
                    var totalChars = 0
                    var truncated = false
                    for (raw in extractor.paragraphText) {
                        val text = clean(raw)
                        if (text.isEmpty()) continue
                        paragraphs.add(text)
                        totalChars += text.length
                        if (paragraphs.size >= MAX_PARAGRAPHS ||
                            totalChars >= MAX_TOTAL_CHARS
                        ) {
                            truncated = true
                            break
                        }
                    }
                    Result.Ok(paragraphs, truncated)
                }
            }
        } catch (_: Throwable) {
            // Deliberately Throwable, as in PdfText: if an
            // optional part of the library is missing for an
            // unusual file, the feature reports failure instead
            // of taking the app down.
            Result.Failed
        }
    }

    /**
     * Trims a raw HWPF paragraph and drops the control characters
     * the binary format uses as internal markers (cell marks,
     * field codes), which are not document text.
     */
    private fun clean(raw: String): String {
        val builder = StringBuilder(raw.length)
        for (ch in raw) {
            when {
                ch == '\t' -> builder.append(' ')
                ch >= ' ' -> builder.append(ch)
                else -> Unit // Control/marker character: not text.
            }
        }
        return builder.toString().trim()
    }
}
