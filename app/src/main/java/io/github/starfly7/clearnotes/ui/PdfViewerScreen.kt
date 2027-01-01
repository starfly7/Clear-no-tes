package io.github.starfly7.clearnotes.ui

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.starfly7.clearnotes.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/** Longest edge, in pixels, of a rendered page bitmap. Caps memory on very large pages. */
private const val MAX_PAGE_PIXELS = 2400

/**
 * Read-only viewer for one imported PDF, built on Android's own
 * [PdfRenderer] — no third-party library and no extra permission.
 * This screen exists only while a PDF is open; the app has no
 * standing PDF reader UI anywhere else.
 *
 * One page at a time: each page renders to a bitmap sized for the
 * screen, and the previous page's bitmap is recycled before the
 * next render, so even a large PDF holds a single page in memory.
 *
 * Pages render as pictures, so a screen reader cannot read the
 * page content itself from this view. What is fully labeled is
 * everything around the page: the Back control, the Previous
 * page / Next page buttons, and the "Page X of Y" indicator,
 * which is a polite live region so page turns are announced. For
 * the words themselves, the "Read text" action opens the PDF's
 * extracted text (see [PdfText]) in plain, speakable text views.
 * The "Edit as note" action beside it makes a new editable note
 * from that same extracted text; the PDF itself is never
 * changed — this viewer stays read-only.
 *
 * A PDF that cannot be opened — password-protected, damaged, or
 * its stored copy missing — shows a plain message and returns to
 * the notes list. It never crashes the app.
 *
 * The viewer opens on [startPage] — the page where reading last
 * stopped, when the app passes one — and reports every page it
 * shows through [onPageChange], which is how that place is
 * remembered for the next visit. The start page is applied only
 * on the first open of a visit: a rotation restores the page the
 * reader is actually on, not the older saved one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfViewerScreen(
    title: String,
    file: File?,
    startPage: Int = 0,
    onPageChange: (Int) -> Unit = {},
    onBack: () -> Unit,
    onEditAsNote: () -> Unit
) {
    val context = LocalContext.current
    val openFailedMessage = stringResource(R.string.pdf_open_failed)

    // PdfRenderer is not thread-safe: every call into it happens on
    // this single thread, in order.
    val pdfExecutor = remember { Executors.newSingleThreadExecutor() }
    val pdfDispatcher = remember { pdfExecutor.asCoroutineDispatcher() }

    var renderer by remember { mutableStateOf<PdfRenderer?>(null) }
    var descriptor by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var pageCount by remember { mutableStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var pageIndex by rememberSaveable { mutableStateOf(0) }
    // True once the saved start page has been applied for this
    // visit; after that the reader's own page is the one kept.
    var startApplied by rememberSaveable { mutableStateOf(false) }
    var pageBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var contentWidthPx by remember { mutableStateOf(0) }
    // True while the extracted-text view replaces the page view.
    var showText by rememberSaveable { mutableStateOf(false) }

    // From the text view, Back means "back to the pages", not out
    // to the list; the app-level Back handler takes over again as
    // soon as this one is disabled.
    BackHandler(enabled = showText) { showText = false }

    // Open the document once. Every failure — missing copy, damaged
    // file, password protection — lands in the same friendly path.
    LaunchedEffect(file) {
        if (file == null) {
            failed = true
            return@LaunchedEffect
        }
        val opened = withContext(pdfDispatcher) {
            runCatching {
                val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                try {
                    val r = PdfRenderer(fd)
                    if (r.pageCount <= 0) {
                        r.close()
                        fd.close()
                        null
                    } else {
                        fd to r
                    }
                } catch (e: Exception) {
                    try {
                        fd.close()
                    } catch (_: Throwable) {
                        // Already failing to open; a failed
                        // close adds nothing to the report.
                    }
                    throw e
                }
            }.getOrNull()
        }
        if (opened == null) {
            failed = true
        } else {
            descriptor = opened.first
            renderer = opened.second
            pageCount = opened.second.pageCount
            if (!startApplied) {
                // First open of this visit: start where reading
                // last stopped, as passed in.
                pageIndex = startPage
                startApplied = true
            }
            // A page number from a different, shorter PDF must
            // never be used to open a page that does not exist.
            pageIndex = pageIndex.coerceIn(0, opened.second.pageCount - 1)
        }
    }

    // Report the page being read, so the next visit can start
    // there. Only once the document is open: before that,
    // pageIndex still holds whatever it was restored with, and
    // reporting it would save a place nobody chose.
    LaunchedEffect(renderer, pageIndex) {
        if (renderer != null) onPageChange(pageIndex)
    }

    // Failure: one plain message, then back to the list.
    LaunchedEffect(failed) {
        if (failed) {
            Toast.makeText(context, openFailedMessage, Toast.LENGTH_LONG).show()
            onBack()
        }
    }

    // Render the current page whenever it (or the available width)
    // changes. The old bitmap is recycled before the new render
    // starts, and only one page bitmap is ever held.
    LaunchedEffect(renderer, pageIndex, contentWidthPx) {
        val r = renderer ?: return@LaunchedEffect
        val width = contentWidthPx
        if (width <= 0) return@LaunchedEffect
        val target = pageIndex
        if (target !in 0 until r.pageCount) return@LaunchedEffect
        val old = pageBitmap
        pageBitmap = null
        old?.recycle()
        val rendered = withContext(pdfDispatcher) {
            runCatching {
                r.openPage(target).use { page ->
                    var w = width
                    var h = (width.toDouble() * page.height / page.width)
                        .toInt().coerceAtLeast(1)
                    val longest = maxOf(w, h)
                    if (longest > MAX_PAGE_PIXELS) {
                        val scale = MAX_PAGE_PIXELS.toDouble() / longest
                        w = (w * scale).toInt().coerceAtLeast(1)
                        h = (h * scale).toInt().coerceAtLeast(1)
                    }
                    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    // Pages may have transparent backgrounds; like
                    // most readers, the viewer shows them on white.
                    bitmap.eraseColor(AndroidColor.WHITE)
                    page.render(
                        bitmap,
                        null,
                        null,
                        PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY
                    )
                    bitmap
                }
            }.getOrNull()
        }
        when {
            rendered == null -> Unit // One bad page shows blank; the controls still work.
            pageIndex == target -> pageBitmap = rendered
            else -> rendered.recycle() // A newer page was asked for meanwhile.
        }
    }

    // Release everything on the way out. The close is queued behind
    // any render still running on the PDF thread, so the renderer
    // is never closed in the middle of a page.
    DisposableEffect(Unit) {
        onDispose {
            pageBitmap?.recycle()
            pageBitmap = null
            val r = renderer
            val fd = descriptor
            pdfExecutor.execute {
                try {
                    r?.close()
                } catch (_: Throwable) {
                    // Best-effort close at teardown.
                }
                try {
                    fd?.close()
                } catch (_: Throwable) {
                    // Best-effort close at teardown.
                }
            }
            pdfExecutor.shutdown()
        }
    }

    // The extracted-text view replaces the page view wholesale; it
    // sits after every effect above, so the renderer and the
    // current page bitmap stay alive underneath it.
    if (showText) {
        PdfTextPanel(
            title = title,
            file = file,
            onBack = { showText = false }
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title.ifBlank { stringResource(R.string.pdf_viewer_title) },
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back_to_list)
                        )
                    }
                },
                actions = {
                    // The speakable layer: the PDF's own words, for
                    // screen readers. Offered only once the PDF has
                    // opened successfully.
                    if (pageCount > 0) {
                        TextButton(
                            onClick = { showText = true },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.pdf_read_text),
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                        }
                        // Makes a NEW editable note from this
                        // PDF's extracted text and opens it in
                        // the editor. The PDF itself is never
                        // changed — it stays read-only.
                        TextButton(
                            onClick = onEditAsNote,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.pdf_edit_as_note),
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (pageCount > 0) {
                Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedButton(
                            onClick = { if (pageIndex > 0) pageIndex-- },
                            enabled = pageIndex > 0,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 56.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.pdf_previous_page),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            text = stringResource(
                                R.string.pdf_page_indicator,
                                pageIndex + 1,
                                pageCount
                            ),
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp),
                            modifier = Modifier.semantics {
                                liveRegion = LiveRegionMode.Polite
                            }
                        )
                        Button(
                            onClick = { if (pageIndex < pageCount - 1) pageIndex++ },
                            enabled = pageIndex < pageCount - 1,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 56.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.pdf_next_page),
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .onSizeChanged { contentWidthPx = it.width },
            contentAlignment = Alignment.Center
        ) {
            val bitmap = pageBitmap
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    // The page is a picture of the original document;
                    // there is no truthful text description for it,
                    // so it is marked decorative and the labeled
                    // controls carry the spoken experience.
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth()
                )
            } else if (!failed) {
                Text(
                    text = stringResource(R.string.pdf_opening),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp)
                )
            }
        }
    }
}

/**
 * The speakable layer of the PDF viewer: the document's extracted
 * text (see [PdfText]) as plain text views, one per line, that a
 * screen reader reads straight through. A PDF with no text layer
 * (a scan, a photo) says so plainly here instead of failing, and
 * an extraction problem shows a plain message too — Back returns
 * to the page view either way.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PdfTextPanel(
    title: String,
    file: File?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var result by remember { mutableStateOf<PdfText.Result?>(null) }

    LaunchedEffect(file) {
        result = withContext(Dispatchers.IO) {
            if (file == null) PdfText.Result.Failed else PdfText.extract(context, file)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title.ifBlank { stringResource(R.string.pdf_text_title) },
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.pdf_back_to_pages)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            when (val state = result) {
                null -> Text(
                    text = stringResource(R.string.pdf_extracting),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp)
                )

                is PdfText.Result.NoText -> Text(
                    text = stringResource(R.string.pdf_no_text),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp)
                )

                is PdfText.Result.Failed -> Text(
                    text = stringResource(R.string.pdf_text_failed),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp)
                )

                is PdfText.Result.Ok -> {
                    state.text.lines()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = 18.sp,
                                    lineHeight = 27.sp
                                )
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                    if (state.truncated) {
                        Text(
                            text = stringResource(R.string.pdf_text_truncated),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 16.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
