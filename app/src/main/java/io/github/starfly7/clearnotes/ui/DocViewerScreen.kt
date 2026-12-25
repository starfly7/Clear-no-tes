package io.github.starfly7.clearnotes.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.starfly7.clearnotes.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Read-only view of one imported legacy Word (.doc) document.
 * The .doc stays a Word file in private storage, byte-for-byte;
 * what is shown here is its text, extracted at open time (see
 * [DocText]) into ordinary text views a screen reader reads
 * natively. There is no editing and nothing is written back.
 *
 * The strings are shared with the .docx view: their wording
 * names Word documents generally, never an extension.
 *
 * A document that cannot be read (damaged, encrypted, or not a
 * real .doc) shows a plain message and returns to the list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocViewerScreen(
    title: String,
    file: File?,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val openFailedMessage = stringResource(R.string.docx_open_failed)
    var result by remember { mutableStateOf<DocText.Result?>(null) }

    LaunchedEffect(file) {
        val extracted = withContext(Dispatchers.IO) {
            if (file == null) {
                DocText.Result.Failed
            } else {
                DocText.extract(file)
            }
        }
        result = extracted
        if (extracted is DocText.Result.Failed) {
            Toast.makeText(context, openFailedMessage, Toast.LENGTH_LONG).show()
            onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = title.ifBlank { stringResource(R.string.word_viewer_title) },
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
                    text = stringResource(R.string.docx_opening),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp)
                )

                is DocText.Result.Failed -> Unit // Message shown; already on the way back.

                is DocText.Result.Ok -> {
                    if (state.paragraphs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.docx_no_text),
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp)
                        )
                    } else {
                        state.paragraphs.forEach { paragraph ->
                            Text(
                                text = paragraph,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontSize = 18.sp,
                                    lineHeight = 27.sp
                                )
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                        if (state.truncated) {
                            Text(
                                text = stringResource(R.string.docx_truncated),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 15.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
