package io.github.starfly7.clearnotes.ui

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.starfly7.clearnotes.R

/**
 * Short, plain-language help: nine sections, nothing more. The
 * wording describes what the app actually does — where each
 * button sits, what saving means, and which files can be edited —
 * so nobody has to guess or ask.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HelpScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.help),
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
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
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            HelpSection(
                "Getting started",
                "Tap the round + button to write a new note. Tap any " +
                    "note in the list to open it and edit it — there " +
                    "is no Edit button; tapping a note is how you edit " +
                    "it. Spell check comes from your keyboard; you can " +
                    "turn it on or off in Settings."
            )
            HelpSection(
                "The buttons in an open note",
                "Back is at the top left. Share, Cloud, Export, " +
                    "Save, and Delete are all in the top bar at the " +
                    "right, and they stay on screen while the keyboard " +
                    "is open. Clear Notes saves as you go, so your " +
                    "words are kept even if you leave a note; Save is " +
                    "there when you want to save on the spot. If you " +
                    "don't want a note, Delete is how you throw it " +
                    "away, and the app asks before it deletes. A new " +
                    "note with nothing typed in it leaves nothing " +
                    "behind."
            )
            HelpSection(
                "Actions on your list of notes",
                "Each note in the list has three actions: Share " +
                    "note, Copy note, and Delete note. With a screen " +
                    "reader, they are in the note's actions menu. " +
                    "Share note sends the note to another app or a " +
                    "person without opening it. Copy note copies the " +
                    "whole note, so you can paste it somewhere else, " +
                    "without opening it. Delete note removes the " +
                    "note. Long-press a note when you want to select " +
                    "several notes at once, for example to delete " +
                    "them together."
            )
            HelpSection(
                "Bringing files in",
                "Tap Import and pick a file. Clear Notes opens text " +
                    "files, Word documents (DOC and DOCX), PDF files, " +
                    "and Markdown files. Word and PDF files open " +
                    "read-only: you can read them, but not change " +
                    "them. Text and Markdown files come in as notes " +
                    "you can edit. Inside a PDF, Edit as note makes a " +
                    "new note from the PDF's words, one you can " +
                    "change. If the PDF's pages are pictures, the app " +
                    "reads the words off the pages — every page, " +
                    "even in a long book."
            )
            HelpSection(
                "Picking up where you left off reading",
                "When you open a PDF, Clear Notes takes you back " +
                    "to the page where you stopped reading. You do " +
                    "not have to hunt for your page. This is on when " +
                    "you get the app. If you want every PDF to start " +
                    "on page 1, turn off \"Pick up where you left " +
                    "off reading\" in Settings, under Other."
            )
            HelpSection(
                "Picking up where you left off writing",
                "When you open a note, the blinking line that " +
                    "shows where you type is right where you left " +
                    "it. You can start typing at once, in the same " +
                    "spot. This works for notes you make from a PDF " +
                    "with Edit as note, too. This is on when you get " +
                    "the app. If you want every note to start at the " +
                    "top, turn off \"Pick up where you left off " +
                    "writing\" in Settings, under Other."
            )
            HelpSection(
                "Sending a note out",
                "Open a note to send it. Share sends the note " +
                    "straight to another app or a person. Cloud sends " +
                    "it to a cloud app installed on this phone, or to " +
                    "a folder you choose. Export, at the top right, " +
                    "saves the note as a file — Word, PDF, TXT, or " +
                    "Markdown — wherever you pick."
            )
            HelpSection(
                "Sorting your notes",
                "Tap Sort by to order your notes by name, by date, " +
                    "or by time — for example, \"Time: Newest " +
                    "first\" or \"Time: Oldest first.\" The order " +
                    "you pick stays set until you change it."
            )
            HelpSection(
                "Updates",
                "Clear Notes checks for updates when it opens. If a " +
                    "newer version is ready, you get an Update " +
                    "button. Nothing ever downloads or installs " +
                    "itself: an update is installed only when you tap " +
                    "Install, so the choice is always yours. You can " +
                    "also check for yourself any time in Settings, " +
                    "with Check for updates."
            )
        }
    }
}

@Composable
private fun HelpSection(title: String, body: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium.copy(
            fontWeight = FontWeight.SemiBold,
            fontSize = 20.sp
        ),
        modifier = Modifier.semantics { heading() }
    )
    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = body,
        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp)
    )
    Spacer(modifier = Modifier.height(20.dp))
}
