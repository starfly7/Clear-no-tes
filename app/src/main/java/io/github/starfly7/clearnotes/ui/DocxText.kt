package io.github.starfly7.clearnotes.ui

import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/** One run of text inside a Word paragraph, with its basic character formatting. */
data class DocxRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false
)

/** One Word paragraph: its runs, plus a heading level (0 = body text). */
data class DocxParagraph(
    val runs: List<DocxRun>,
    val headingLevel: Int = 0
) {
    val isBlank: Boolean
        get() = runs.all { it.text.isBlank() }
}

/**
 * Extracts the readable text of a .docx for the read-only Word
 * view, using only Android's built-in zip and XML pull parsing —
 * no third-party library, so the app stays small.
 *
 * What is kept: paragraphs, line breaks, and bold / italic on
 * runs, plus heading levels from the paragraph style (Heading 1,
 * Title, and friends). What is not kept: fonts, colors, images,
 * and list numbering (Word stores numbers separately from the
 * paragraph text). Tables are read cell by cell, in file order.
 *
 * The stored .docx is only ever read, never modified. A file
 * that is not a real .docx (damaged, encrypted, or a legacy
 * binary .doc with the wrong extension) fails cleanly.
 *
 * Extraction is capped, so a hostile or enormous document cannot
 * run the app out of memory: parsing stops at the caps and the
 * result is marked truncated.
 */
object DocxText {

    sealed interface Result {
        data class Ok(
            val paragraphs: List<DocxParagraph>,
            val truncated: Boolean
        ) : Result

        data object Failed : Result
    }

    private const val WORD_NS = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val MAX_PARAGRAPHS = 5_000
    private const val MAX_TOTAL_CHARS = 1_000_000
    private const val MAX_DOCUMENT_XML_BYTES = 32 * 1024 * 1024

    fun extract(file: File): Result {
        return try {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("word/document.xml") ?: return Result.Failed
                zip.getInputStream(entry).use { input ->
                    parse(input.readBytesCapped())
                }
            }
        } catch (_: Exception) {
            Result.Failed
        }
    }

    /** Reads at most ~32 MB of document XML; Word documents are far below that in practice. */
    private fun InputStream.readBytesCapped(): ByteArray {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = read(chunk)
            if (read < 0) break
            total += read
            if (total > MAX_DOCUMENT_XML_BYTES) {
                throw IllegalStateException("document.xml too large")
            }
            buffer.write(chunk, 0, read)
        }
        return buffer.toByteArray()
    }

    private fun parse(xml: ByteArray): Result {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = true
        }
        val parser = factory.newPullParser()
        parser.setInput(xml.inputStream(), "UTF-8")

        val paragraphs = mutableListOf<DocxParagraph>()
        var totalChars = 0
        var truncated = false

        var inParagraph = false
        var inParaProps = false
        var inRun = false
        var inRunProps = false
        var headingLevel = 0
        var runs = mutableListOf<DocxRun>()
        var runBold = false
        var runItalic = false

        fun addText(text: String) {
            if (!inRun || text.isEmpty()) return
            totalChars += text.length
            runs.add(DocxRun(text, runBold, runItalic))
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "p" -> {
                        inParagraph = true
                        headingLevel = 0
                        runs = mutableListOf()
                    }
                    "pPr" -> inParaProps = true
                    "pStyle" -> if (inParaProps) {
                        headingLevel = headingLevelOf(
                            parser.getAttributeValue(WORD_NS, "val")
                        )
                    }
                    "r" -> {
                        inRun = true
                        runBold = false
                        runItalic = false
                    }
                    "rPr" -> inRunProps = true
                    "b" -> if (inRunProps && inRun) runBold = onOff(parser)
                    "i" -> if (inRunProps && inRun) runItalic = onOff(parser)
                    "t" -> if (inRun) addText(parser.nextText())
                    "br", "cr" -> addText("\n")
                    "tab" -> addText(" ")
                    // Field instructions (e.g. a table-of-contents
                    // code) are not document text; consume and drop.
                    "instrText" -> parser.nextText()
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "p" -> {
                        if (inParagraph) {
                            val paragraph = DocxParagraph(runs.toList(), headingLevel)
                            if (!paragraph.isBlank) {
                                paragraphs.add(paragraph)
                            }
                        }
                        inParagraph = false
                        if (paragraphs.size >= MAX_PARAGRAPHS ||
                            totalChars >= MAX_TOTAL_CHARS
                        ) {
                            truncated = true
                            return Result.Ok(paragraphs, truncated)
                        }
                    }
                    "pPr" -> inParaProps = false
                    "r" -> inRun = false
                    "rPr" -> inRunProps = false
                }
            }
            event = parser.next()
        }
        return Result.Ok(paragraphs, truncated)
    }

    /** A Word on/off property: present with no value means on; "false"/"0"/"off" means off. */
    private fun onOff(parser: XmlPullParser): Boolean {
        val value = parser.getAttributeValue(WORD_NS, "val") ?: return true
        return value !in setOf("false", "0", "off", "none")
    }

    /** Maps a paragraph style id ("Heading1", "Title", …) to a heading level, 0 for body text. */
    private fun headingLevelOf(styleId: String?): Int {
        if (styleId.isNullOrBlank()) return 0
        val normalized = styleId.replace(" ", "").lowercase()
        if (normalized == "title") return 1
        if (normalized == "subtitle") return 2
        if (normalized.startsWith("heading")) {
            return normalized.removePrefix("heading").toIntOrNull()?.coerceIn(1, 6) ?: 0
        }
        return 0
    }
}
