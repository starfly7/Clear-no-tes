package io.github.starfly7.clearnotes.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import io.github.starfly7.clearnotes.R
import io.github.starfly7.clearnotes.data.Note
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A cloud storage app that gets its own button instead of crowding the Android Sharesheet. */
data class CloudApp(val label: String, val packageName: String)

private val KNOWN_CLOUD_APPS = listOf(
    CloudApp("Google Drive", "com.google.android.apps.docs"),
    CloudApp("Dropbox", "com.dropbox.android"),
    CloudApp("OneDrive", "com.microsoft.skydrive"),
    CloudApp("Box", "com.box.android")
)

/** The known cloud storage apps that are installed on this phone. */
fun installedCloudApps(context: Context): List<CloudApp> =
    KNOWN_CLOUD_APPS.filter { app ->
        runCatching { context.packageManager.getPackageInfo(app.packageName, 0) }.isSuccess
    }

/**
 * Opens the Android Sharesheet with the note as plain text.
 * Cloud storage apps are hidden from it because they have their own button.
 */
@Suppress("DEPRECATION")
fun shareNote(context: Context, note: Note) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(
            Intent.EXTRA_SUBJECT,
            note.title.ifBlank { context.getString(R.string.share_default_subject) }
        )
        putExtra(Intent.EXTRA_TEXT, note.toPlainText())
    }
    val chooser = Intent.createChooser(intent, context.getString(R.string.share_chooser_title))

    val cloudPackages = KNOWN_CLOUD_APPS.map { it.packageName }.toSet()
    val excluded = context.packageManager
        .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        .map { it.activityInfo }
        .filter { it.packageName in cloudPackages }
        .map { ComponentName(it.packageName, it.name) }
    if (excluded.isNotEmpty()) {
        chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, excluded.toTypedArray())
    }
    context.startActivity(chooser)
}

/**
 * Sends the note as a .txt file straight to one cloud app.
 * Returns false if the app couldn't be opened.
 */
fun sendToCloudApp(context: Context, note: Note, app: CloudApp): Boolean = runCatching {
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    val file = File(dir, suggestedExportFileName(context, note))
    file.writeText(note.toPlainText(), Charsets.UTF_8)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        setPackage(app.packageName)
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(
            Intent.EXTRA_SUBJECT,
            note.title.ifBlank { context.getString(R.string.share_default_subject) }
        )
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(intent)
}.isSuccess

/** Builds a file-system-safe suggested name such as `Shopping_list_20260115_0930.txt`. */
fun suggestedExportFileName(context: Context, note: Note): String =
    suggestedExportFileName(context, note, ExportFormat.TXT)

/** The format-aware twin of [suggestedExportFileName]: same name, the format's extension. */
fun suggestedExportFileName(context: Context, note: Note, format: ExportFormat): String {
    val safeTitle = note.title
        .ifBlank { context.getString(R.string.default_export_name) }
        .replace(Regex("[^\\p{L}\\p{N}._-]"), "_")
        .take(40)
    val timestamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
    return "${safeTitle}_$timestamp.${format.extension}"
}

/** The four formats the editor's one "Save as" choice offers. */
enum class ExportFormat(val extension: String, val mimeType: String) {
    TXT("txt", "text/plain"),
    WORD(
        "docx",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    ),
    PDF("pdf", "application/pdf"),
    MARKDOWN("md", "text/markdown")
}

/**
 * Writes [note] to [out] in [format]. TXT is the note's plain
 * text, exactly as the original export wrote it. MARKDOWN is
 * the same plain text written as a .md file — Markdown is
 * plain text, so the markup characters the user typed are
 * kept exactly as they are, never rendered or stripped. PDF
 * is drawn with Android's built-in PdfDocument. WORD is a
 * minimal valid .docx (a zip of XML parts) that Microsoft
 * Word opens: the title as a bold heading paragraph, then
 * one paragraph per line of the note.
 */
fun writeNoteExport(note: Note, format: ExportFormat, out: OutputStream) {
    when (format) {
        ExportFormat.TXT -> out.write(note.toPlainText().toByteArray(Charsets.UTF_8))
        ExportFormat.MARKDOWN -> out.write(note.toPlainText().toByteArray(Charsets.UTF_8))
        ExportFormat.WORD -> out.write(noteToDocxBytes(note))
        ExportFormat.PDF -> writeNotePdf(note, out)
    }
}

// ---- "Save as PDF" ----

/** One laid-out line of the exported PDF, with the paint it draws in and any gap after it. */
private data class PdfLine(val text: String, val paint: Paint, val gapAfter: Float)

/** Draws the note onto A4 pages with the built-in PdfDocument: title bold, body plain, word-wrapped. */
private fun writeNotePdf(note: Note, out: OutputStream) {
    val pageWidth = 595 // A4 at 72 dpi
    val pageHeight = 842
    val margin = 56f
    val textWidth = pageWidth - 2 * margin
    val titlePaint = Paint().apply {
        textSize = 22f
        isFakeBoldText = true
    }
    val bodyPaint = Paint().apply { textSize = 14f }

    val lines = mutableListOf<PdfLine>()
    if (note.title.isNotBlank()) {
        wrapText(note.title, titlePaint, textWidth).forEach {
            lines.add(PdfLine(it, titlePaint, 0f))
        }
        lines.add(PdfLine("", bodyPaint, 10f))
    }
    note.content.lines().forEach { raw ->
        if (raw.isBlank()) {
            lines.add(PdfLine("", bodyPaint, 6f))
        } else {
            wrapText(raw, bodyPaint, textWidth).forEach {
                lines.add(PdfLine(it, bodyPaint, 0f))
            }
        }
    }
    if (lines.isEmpty()) lines.add(PdfLine("", bodyPaint, 0f))

    val document = PdfDocument()
    try {
        var pageNumber = 1
        var page = document.startPage(
            PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
        )
        var y = margin + 22f
        fun newPage() {
            document.finishPage(page)
            pageNumber++
            page = document.startPage(
                PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
            )
            y = margin + 22f
        }
        lines.forEach { line ->
            val lineHeight = line.paint.textSize * 1.35f
            if (y + lineHeight > pageHeight - margin) newPage()
            if (line.text.isNotEmpty()) {
                page.canvas.drawText(line.text, margin, y, line.paint)
            }
            y += lineHeight + line.gapAfter
        }
        document.finishPage(page)
        document.writeTo(out)
    } finally {
        document.close()
    }
}

/** Splits [text] into lines that fit [width] under [paint], breaking on spaces where possible. */
private fun wrapText(text: String, paint: Paint, width: Float): List<String> {
    val result = mutableListOf<String>()
    var rest = text
    while (rest.isNotEmpty()) {
        val count = paint.breakText(rest, true, width, null)
        if (count <= 0) break
        if (count >= rest.length) {
            result.add(rest)
            break
        }
        var cut = rest.lastIndexOf(' ', count - 1)
        if (cut <= 0) cut = count
        result.add(rest.substring(0, cut).trimEnd())
        rest = rest.substring(cut).trimStart()
    }
    return result.ifEmpty { listOf("") }
}

// ---- "Save as Word" ----

/** A minimal valid .docx for the note: three zip parts, direct formatting, no styles file. */
private fun noteToDocxBytes(note: Note): ByteArray {
    val body = buildString {
        if (note.title.isNotBlank()) {
            append(docxParagraph(note.title, bold = true, sizeHalfPoints = 32))
        }
        note.content.lines().forEach { line ->
            append(docxParagraph(line, bold = false, sizeHalfPoints = 24))
        }
    }
    val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134" w:header="720" w:footer="720" w:gutter="0"/></w:sectPr></w:body></w:document>"""
    val contentTypesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>"""
    val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>"""

    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        zip.putPart("[Content_Types].xml", contentTypesXml)
        zip.putPart("_rels/.rels", relsXml)
        zip.putPart("word/document.xml", documentXml)
    }
    return bytes.toByteArray()
}

private fun ZipOutputStream.putPart(name: String, content: String) {
    putNextEntry(ZipEntry(name))
    write(content.toByteArray(Charsets.UTF_8))
    closeEntry()
}

/** One .docx paragraph with a single directly-formatted run. An empty line becomes an empty paragraph. */
private fun docxParagraph(text: String, bold: Boolean, sizeHalfPoints: Int): String {
    if (text.isEmpty()) return "<w:p/>"
    val props = buildString {
        append("<w:rPr>")
        if (bold) append("<w:b/>")
        append("""<w:sz w:val="$sizeHalfPoints"/>""")
        append("</w:rPr>")
    }
    return """<w:p><w:r>$props<w:t xml:space="preserve">${xmlEscape(text)}</w:t></w:r></w:p>"""
}

private fun xmlEscape(text: String): String = buildString {
    text.forEach { ch ->
        when (ch) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> append(ch)
        }
    }
}
