package io.github.starfly7.clearnotes.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Reads the words of a PDF that has no text layer — a scan, a
 * photo of pages — so the PDF viewer's "Edit as note" can still
 * make an editable note from it. Each page is rendered with
 * Android's own [PdfRenderer] (the renderer the PDF viewer
 * already uses) and the picture is read by Google's ML Kit
 * text recognizer.
 *
 * The recognizer is the Play services kind: the recognition
 * model lives in Google Play services, not in this app, so no
 * model is bundled, the app stays small, and reading a page
 * costs nothing. Recognition runs only when "Edit as note"
 * asks for it — never at startup, never in the background —
 * and one page at a time, so a modest phone holds a single
 * page picture in memory, never the whole document.
 *
 * Every page is read — there is no page limit. The app
 * accommodates the PDF; the PDF does not have to fit the
 * app. The reading is page by page — one page picture in
 * memory at a time, freed before the next — so the page
 * count costs time, never memory, and "no text" is only
 * ever claimed for a document whose pages were all
 * checked. A long document takes a long time: that cost
 * is carried honestly, with progress reported page by
 * page and a cancel the caller can use between pages,
 * rather than by stopping early and calling the partial
 * read the document. A page whose picture cannot be
 * rendered or read is skipped — the words from the other
 * pages still count. Only when every page fails is the
 * result [Result.Failed]; a document that reads cleanly
 * but has no words on it is [Result.NoText]; a reading
 * the user stops is [Result.Cancelled], and no words
 * from it are used.
 *
 * Each page's recognition waits at most
 * [RECOGNIZE_TIMEOUT_SECONDS]: if Play services ever wedges,
 * the wait gives up and the result is [Result.Failed], so the
 * progress dialog always comes down with a plain message
 * instead of hanging until the app is killed.
 */
object PdfOcr {

    sealed interface Result {
        /** Every page of the PDF was read; [text] holds all the words found. */
        data class Ok(val text: String) : Result

        /** Every page of the PDF was checked and no words were found anywhere in it. */
        data object NoText : Result
        data object Failed : Result

        /** The user stopped the reading before it finished; nothing was made from the pages read so far. */
        data object Cancelled : Result
    }

    /** Width, in pixels, each page is rendered at: sharp enough for printed text, small enough for modest phones. */
    private const val RENDER_WIDTH_PX = 1650

    /**
     * Tallest page picture, in pixels — the same 2400 ceiling
     * the PDF viewer puts on its page pictures. A tall page
     * (a long-form scan, a receipt) is rendered narrower to
     * fit under it instead of allocating an outsized bitmap.
     */
    private const val MAX_RENDER_HEIGHT_PX = 2400

    /** Longest wait for one page's recognition before giving up on the whole read. */
    private const val RECOGNIZE_TIMEOUT_SECONDS = 30L

    /** Thrown out of [readPage] when recognition times out, so the whole read fails at once instead of retrying a wedged recognizer page after page. */
    private class RecognizerTimeout : Exception()

    /**
     * Reads [file]'s pages, first page first. [onProgress] is
     * called after each page with the number of pages read so
     * far and the number that will be read in all, so the app
     * can say "page 3 of 25" while it works; [isCancelled] is
     * asked before each page, and a yes ends the reading with
     * [Result.Cancelled] — between pages, never mid-page, so
     * the page being read always finishes cleanly.
     */
    fun recognize(
        file: File,
        onProgress: (pagesRead: Int, pagesTotal: Int) -> Unit = { _, _ -> },
        isCancelled: () -> Boolean = { false }
    ): Result {
        return try {
            val recognizer =
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                ParcelFileDescriptor.open(
                    file,
                    ParcelFileDescriptor.MODE_READ_ONLY
                ).use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        val pages = renderer.pageCount
                        val builder = StringBuilder()
                        var pagesRead = 0
                        for (index in 0 until pages) {
                            if (isCancelled()) return Result.Cancelled
                            val pageText = readPage(renderer, index, recognizer)
                            onProgress(index + 1, pages)
                            if (pageText == null) continue
                            pagesRead++
                            if (pageText.isNotBlank()) {
                                if (builder.isNotEmpty()) builder.append("\n\n")
                                builder.append(pageText.trim())
                            }
                        }
                        val text = builder.toString().trim()
                        when {
                            pagesRead == 0 -> Result.Failed
                            text.isEmpty() -> Result.NoText
                            else -> Result.Ok(text)
                        }
                    }
                }
            } finally {
                try {
                    recognizer.close()
                } catch (_: Throwable) {
                    // Closing is best-effort; a failure here
                    // changes nothing about the result.
                }
            }
        } catch (_: Throwable) {
            // Deliberately Throwable, like PdfText: if Play
            // services or the recognizer is unavailable on this
            // phone, the feature reports failure instead of
            // taking the app down. A RecognizerTimeout lands
            // here too — the read failed, plainly.
            Result.Failed
        }
    }

    /**
     * Renders one page and reads its words. Null when the page
     * could not be rendered or the recognizer could not read
     * it — the caller counts a run of those as failure. A
     * recognition timeout is not a per-page failure: it throws
     * [RecognizerTimeout], because a recognizer that stopped
     * answering will not answer for the next page either.
     */
    private fun readPage(
        renderer: PdfRenderer,
        index: Int,
        recognizer: TextRecognizer
    ): String? {
        var bitmap: Bitmap? = null
        return try {
            renderer.openPage(index).use { page ->
                var width = RENDER_WIDTH_PX
                var height = (page.height * (width.toFloat() / page.width))
                    .toInt().coerceAtLeast(1)
                if (height > MAX_RENDER_HEIGHT_PX) {
                    width = (width * (MAX_RENDER_HEIGHT_PX.toFloat() / height))
                        .toInt().coerceAtLeast(1)
                    height = MAX_RENDER_HEIGHT_PX
                }
                val bmp = Bitmap.createBitmap(
                    width,
                    height,
                    Bitmap.Config.ARGB_8888
                )
                bitmap = bmp
                // Pages may have transparent backgrounds; like
                // the page view, OCR reads them on white.
                bmp.eraseColor(AndroidColor.WHITE)
                page.render(
                    bmp,
                    null,
                    null,
                    PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                )
                Tasks.await(
                    recognizer.process(InputImage.fromBitmap(bmp, 0)),
                    RECOGNIZE_TIMEOUT_SECONDS,
                    TimeUnit.SECONDS
                ).text
            }
        } catch (_: TimeoutException) {
            throw RecognizerTimeout()
        } catch (_: Throwable) {
            // Deliberately Throwable, not just Exception: a
            // page picture that cannot even be allocated
            // (OutOfMemoryError) skips this page like any
            // other unreadable page, instead of discarding
            // every page already read.
            null
        } finally {
            bitmap?.recycle()
        }
    }
}
