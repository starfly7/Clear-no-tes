package io.github.starfly7.clearnotes.ui

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File

/**
 * Extracts the words of a text-bearing PDF so a screen reader can
 * read them in the PDF viewer's "Read text" view. The picture
 * view (Android's PdfRenderer) stays the visual layer; this is
 * the speakable layer next to it.
 *
 * Extraction uses PDFBox (the one third-party library in the app,
 * used for nothing else). Text comes out page by page, in the
 * order the PDF's own content gives it — for a tagged PDF that is
 * the tagged reading order; for an untagged PDF it is the order
 * the creating program wrote the text, which can differ from the
 * visual order.
 *
 * A scanned or photographed PDF has no text layer at all: the
 * result is [Result.NoText], which the viewer states plainly
 * instead of failing. Any other problem — including a library
 * error on an unusual file — is [Result.Failed], never a crash.
 *
 * The total is capped, and extraction runs one page at a time, so
 * a very long book cannot run the app out of memory.
 */
object PdfText {

    sealed interface Result {
        data class Ok(val text: String, val truncated: Boolean) : Result
        data object NoText : Result
        data object Failed : Result
    }

    private const val MAX_TEXT_CHARS = 500_000

    @Volatile
    private var loaderReady = false

    fun extract(context: Context, file: File): Result {
        return try {
            ensureLoader(context)
            PDDocument.load(file).use { document ->
                val stripper = PDFTextStripper()
                val builder = StringBuilder()
                var truncated = false
                for (page in 1..document.numberOfPages) {
                    stripper.startPage = page
                    stripper.endPage = page
                    val pageText = stripper.getText(document)
                    if (builder.length + pageText.length > MAX_TEXT_CHARS) {
                        val room = MAX_TEXT_CHARS - builder.length
                        if (room > 0) builder.append(pageText, 0, room)
                        truncated = true
                        break
                    }
                    builder.append(pageText)
                    if (page < document.numberOfPages) builder.append('\n')
                }
                val text = builder.toString().trim()
                if (text.isEmpty()) Result.NoText else Result.Ok(text, truncated)
            }
        } catch (_: Throwable) {
            // Deliberately Throwable: if an optional part of the
            // library is missing for an unusual file, the feature
            // reports failure instead of taking the app down.
            Result.Failed
        }
    }

    /** PDFBox needs its bundled resources registered once per process. */
    private fun ensureLoader(context: Context) {
        if (loaderReady) return
        synchronized(PdfText) {
            if (!loaderReady) {
                PDFBoxResourceLoader.init(context.applicationContext)
                loaderReady = true
            }
        }
    }
}
