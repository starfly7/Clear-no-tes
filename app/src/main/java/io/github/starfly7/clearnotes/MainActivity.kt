package io.github.starfly7.clearnotes

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import io.github.starfly7.clearnotes.ui.ClearNotesApp
import io.github.starfly7.clearnotes.ui.ClearNotesTheme
import io.github.starfly7.clearnotes.ui.NotesViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: NotesViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.uiState.collectAsState()
            ClearNotesTheme(themeMode = state.themeMode) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ClearNotesApp(viewModel = viewModel)
                }
            }
        }
    }

    override fun onStop() {
        // Don't lose an edit that is still waiting on the autosave timer.
        viewModel.flushPendingChanges()
        super.onStop()
    }
}
