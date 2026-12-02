package com.lungan.noteapp.ui.state

import android.content.Context
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lungan.noteapp.core.ExpressionEvaluator
import com.lungan.noteapp.core.HandwritingRecognizer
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

class NoteEditorViewModel(
    private val repo: NoteRepository,
    private val recognizer: HandwritingRecognizer
) : ViewModel() {

    private val _strokes = MutableStateFlow<List<Stroke>>(emptyList())
    val strokes: StateFlow<List<Stroke>> = _strokes.asStateFlow()

    /** Editable math text with cursor position. Source of truth for rendering + eval. */
    private val _mathTextValue = MutableStateFlow(TextFieldValue(""))
    val mathTextValue: StateFlow<TextFieldValue> = _mathTextValue.asStateFlow()

    /** Convenience: plain text version of the math field. */
    val rawText: StateFlow<String> =
        _mathTextValue.map { it.text }.stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), ""
        )

    private val _result = MutableStateFlow<String?>(null)
    val result: StateFlow<String?> = _result.asStateFlow()

    private val _title = MutableStateFlow("Untitled")
    val title: StateFlow<String> = _title.asStateFlow()

    private val _paperStyle = MutableStateFlow("RULED")
    val paperStyle: StateFlow<String> = _paperStyle.asStateFlow()

    private val _loadedVersion = MutableStateFlow(0)
    val loadedVersion: StateFlow<Int> = _loadedVersion.asStateFlow()

    private var currentId: Long = 0L
    private var notebookId: Long = 0L

    fun load(noteId: Long, nbId: Long) {
        this.currentId = noteId
        this.notebookId = nbId
        viewModelScope.launch {
            repo.notebook(nbId)?.let { _paperStyle.value = it.paperStyle }
            if (noteId > 0) {
                val n = repo.noteOnce(noteId) ?: return@launch
                _title.value = n.title
                _mathTextValue.value = TextFieldValue(n.rawText)
                _result.value = n.lastResult
                _strokes.value = StrokeCodec.decode(n.strokesJson)
            }
            _loadedVersion.value += 1
        }
    }

    fun setTitle(t: String) { _title.value = t }

    /** Forward a handwriting language change from settings to the recognizer. */
    fun setHandwritingLanguage(tag: String) {
        recognizer.setLanguage(tag)
    }

    /** Replace the math text from the editor / recognizer. */
    fun setMathText(v: TextFieldValue) {
        _mathTextValue.value = v
        maybeRecompute()
    }

    /** Insert LaTeX at the cursor position. Used by the operation chips. */
    fun insertAtCursor(latex: String) {
        val current = _mathTextValue.value
        val cursor = current.selection.min
        val newText = current.text.substring(0, cursor) + latex + current.text.substring(cursor)
        val newCursor = cursor + latex.length
        _mathTextValue.value = TextFieldValue(
            text = newText,
            selection = TextRange(newCursor)
        )
        maybeRecompute()
    }

    fun onStrokesChanged(newStrokes: List<Stroke>) {
        _strokes.value = newStrokes
        viewModelScope.launch {
            val recognized = runCatching { recognizer.recognize(newStrokes) }
                .getOrDefault("")
            if (recognized.isNotBlank()) {
                // Append the recognized chunk to whatever the user already has,
                // separated by a newline so multiple writes accumulate.
                val existing = _mathTextValue.value.text
                val combined = if (existing.isBlank()) recognized
                               else "$existing\n$recognized"
                _mathTextValue.value = TextFieldValue(
                    text = combined,
                    selection = TextRange(combined.length)
                )
            }
            maybeRecompute()
        }
    }

    fun clearCanvas() {
        _strokes.value = emptyList()
        _mathTextValue.value = TextFieldValue("")
        _result.value = null
        _loadedVersion.value += 1
    }

    fun recompute() {
        maybeRecompute()
    }

    private fun maybeRecompute() {
        val text = _mathTextValue.value.text
        val candidate = pickExpression(text) ?: text
        if (!ExpressionEvaluator.looksMathy(candidate)) {
            _result.value = null
            return
        }
        val v = ExpressionEvaluator.evaluate(candidate)
        _result.value = v?.let { ExpressionEvaluator.formatAuto(it) }
    }

    private fun pickExpression(text: String): String? =
        text.lines().lastOrNull { ExpressionEvaluator.looksMathy(it) }

    fun persist() {
        viewModelScope.launch {
            val n = NoteEntity(
                id = currentId.takeIf { it > 0 } ?: 0L,
                notebookId = notebookId,
                title = _title.value.ifBlank { "Untitled" },
                rawText = _mathTextValue.value.text,
                mathText = _mathTextValue.value.text,
                lastResult = _result.value,
                strokesJson = StrokeCodec.encode(_strokes.value),
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            val newId = repo.upsertNote(n)
            if (currentId == 0L) currentId = newId
        }
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val repo = NoteRepository(context)
            val recognizer = HandwritingRecognizer(context)
            return NoteEditorViewModel(repo, recognizer) as T
        }
    }
}

// Local import to avoid pulling kotlinx-flow-map helper at file top
private fun <T> kotlinx.coroutines.flow.Flow<T>.map(
    transform: suspend (T) -> T
): kotlinx.coroutines.flow.Flow<T> = kotlinx.coroutines.flow.transform { emit(transform(it)) }
