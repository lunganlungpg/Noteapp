package com.lungan.noteapp.ui.state

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lungan.noteapp.core.HandwritingRecognizer
import com.lungan.noteapp.core.ExpressionEvaluator
import com.lungan.noteapp.core.Stroke
import com.lungan.noteapp.core.StrokeCodec
import com.lungan.noteapp.data.NoteEntity
import com.lungan.noteapp.data.NoteRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class NotebookListViewModel(private val repo: NoteRepository) : ViewModel() {
    val notebooks: StateFlow<List<com.lungan.noteapp.data.NotebookEntity>> =
        repo.notebooks().stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            emptyList()
        )

    fun createNotebook(name: String, color: String = "#E07A3C") {
        viewModelScope.launch {
            repo.upsertNotebook(
                com.lungan.noteapp.data.NotebookEntity(name = name, colorHex = color)
            )
        }
    }

    fun deleteNotebook(nb: com.lungan.noteapp.data.NotebookEntity) {
        viewModelScope.launch { repo.deleteNotebook(nb) }
    }

class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val repo = NoteRepository(context)
            return NotebookListViewModel(repo) as T
        }
    }
}
