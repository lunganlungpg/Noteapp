package com.lungan.noteapp.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lungan.noteapp.data.NoteEntity
import com.lungan.noteapp.data.NoteRepository
import com.lungan.noteapp.ui.state.NotebookListViewModel
import com.lungan.noteapp.ui.theme.HandwrittenBody
import com.lungan.noteapp.ui.theme.HandwrittenTitle
import com.lungan.noteapp.ui.theme.Paper
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn

@Composable
fun NotesListScreen(
    notebookId: Long,
    onOpenNote: (NoteEntity) -> Unit,
    onNewNote: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val repo = remember { NoteRepository(context) }
    val notes by remember(notebookId) {
        repo.notes(notebookId)
            .stateIn(androidx.lifecycle.viewmodel.compose.viewModelScope(
                viewModelStoreOwner = androidx.compose.ui.platform.LocalViewModelStoreOwner.current!!
            ), SharingStarted.WhileSubscribed(5_000), emptyList())
    }.collectAsState()

    Scaffold(
        containerColor = Paper,
        topBar = {
            TopAppBar(
                title = { Text("Notes", style = HandwrittenTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper)
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewNote,
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text("New note") }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(notes, key = { it.id }) { note ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenNote(note) },
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = Paper)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(note.title, style = HandwrittenTitle, fontWeight = FontWeight.Medium)
                        if (note.rawText.isNotBlank()) {
                            Text(
                                note.rawText.take(80),
                                style = HandwrittenBody,
                                maxLines = 2
                            )
                        }
                        note.lastResult?.let {
                            Text("= $it", style = HandwrittenBody, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
