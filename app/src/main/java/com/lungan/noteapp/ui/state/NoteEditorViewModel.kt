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
import com.lungan.noteapp.data.PageEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class NoteEditorViewModel(
    private val repo: NoteRepository,
    private val recognizer: HandwritingRecognizer
) : ViewModel() {

    // Current page state (the page being edited)
    private val _strokes = MutableStateFlow<List<Stroke>>(emptyList())
    val strokes: StateFlow<List<Stroke>> = _strokes.asStateFlow()

    private val _mathTextValue = MutableStateFlow(TextFieldValue(""))
    val mathTextValue: StateFlow<TextFieldValue> = _mathTextValue.asStateFlow()

    val rawText: StateFlow<String> =
        _mathTextValue.map { it.text }.stateIn(
            viewModelScope, SharingStarted.WhileSubscribed(5_000), ""
        )

    private val _result = MutableStateFlow<String?>(null)
    val result: StateFlow<String?> = _result.asStateFlow()

    // Note-level state
    private val _title = MutableStateFlow("Untitled")
    val title: StateFlow<String> = _title.asStateFlow()

    private val _paperStyle = MutableStateFlow("RULED")
    val paperStyle: StateFlow<String> = _paperStyle.asStateFlow()

    /** Bumped whenever the current page's strokes need to be reloaded into the canvas. */
    private val _loadedVersion = MutableStateFlow(0)
    val loadedVersion: StateFlow<Int> = _loadedVersion.asStateFlow()

    // Pages
    private val _pages = MutableStateFlow<List<PageEntity>>(emptyList())
    val pages: StateFlow<List<PageEntity>> = _pages.asStateFlow()

    private val _currentPageIndex = MutableStateFlow(0)
    val currentPageIndex: StateFlow<Int> = _currentPageIndex.asStateFlow()

    private var currentNoteId: Long = 0L
    private var notebookId: Long = 0L

    fun load(noteId: Long, nbId: Long) {
        this.currentNoteId = noteId
        this.notebookId = nbId
        viewModelScope.launch {
            repo.notebook(nbId)?.let { _paperStyle.value = it.paperStyle }
            if (noteId > 0) {
                val n = repo.noteOnce(noteId) ?: return@launch
                _title.value = n.title
                val pagesList = repo.ensurePages(n)
                _pages.value = pagesList
                _currentPageIndex.value = 0
                loadPageIntoState(pagesList.first())
            } else {
                // New note — start with one empty page in memory
                val blank = PageEntity(noteId = 0L, pageNumber = 0)
                _pages.value = listOf(blank)
                _currentPageIndex.value = 0
                loadPageIntoState(blank)
            }
            _loadedVersion.value += 1
        }
    }

    private fun loadPageIntoState(page: PageEntity) {
        _strokes.value = StrokeCodec.decode(page.strokesJson)
        _mathTextValue.value = TextFieldValue(
            text = page.rawText,
            selection = TextRange(page.rawText.length)
        )
        _result.value = page.lastResult
    }

    fun setTitle(t: String) { _title.value = t }

    fun setHandwritingLanguage(tag: String) {
        recognizer.setLanguage(tag)
    }

    fun setMathText(v: TextFieldValue) {
        _mathTextValue.value = v
        maybeRecompute()
        saveCurrentPageToMemory()
    }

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
        saveCurrentPageToMemory()
    }

    fun onStrokesChanged(newStrokes: List<Stroke>) {
        _strokes.value = newStrokes
        viewModelScope.launch {
            val recognized = runCatching { recognizer.recognize(newStrokes) }
                .getOrDefault("")
            if (recognized.isNotBlank()) {
                val existing = _mathTextValue.value.text
                val combined = if (existing.isBlank()) recognized
                               else "$existing\n$recognized"
                _mathTextValue.value = TextFieldValue(
                    text = combined,
                    selection = TextRange(combined.length)
                )
            }
            maybeRecompute()
            saveCurrentPageToMemory()
        }
    }

    fun clearCanvas() {
        _strokes.value = emptyList()
        _mathTextValue.value = TextFieldValue("")
        _result.value = null
        _loadedVersion.value += 1
        saveCurrentPageToMemory()
    }

    fun recompute() {
        maybeRecompute()
        saveCurrentPageToMemory()
    }

    /** Switch to a different page. Saves current page state first. */
    fun switchToPage(index: Int) {
        if (index == _currentPageIndex.value) return
        if (index < 0 || index >= _pages.value.size) return
        saveCurrentPageToMemory()
        _currentPageIndex.value = index
        loadPageIntoState(_pages.value[index])
        _loadedVersion.value += 1
    }

    /** Add a new blank page after the current one and switch to it. */
    fun addPage() {
        saveCurrentPageToMemory()
        val newPage = PageEntity(
            noteId = currentNoteId,
            pageNumber = _pages.value.size
        )
        _pages.value = _pages.value + newPage
        _currentPageIndex.value = _pages.value.size - 1
        loadPageIntoState(newPage)
        _loadedVersion.value += 1
    }

    /** Delete the current page. Switches to the previous one (or 0). */
    fun deleteCurrentPage() {
        if (_pages.value.size <= 1) return
        val idx = _currentPageIndex.value
        val page = _pages.value[idx]
        viewModelScope.launch {
            if (page.id > 0) repo.deletePage(page)
        }
        val newList = _pages.value.toMutableList().apply { removeAt(idx) }
        _pages.value = newList
        val newIdx = (idx - 1).coerceAtLeast(0)
        // Re-number pages
        _pages.value = newList.mapIndexed { i, p -> p.copy(pageNumber = i) }
        _currentPageIndex.value = newIdx
        loadPageIntoState(_pages.value[newIdx])
        _loadedVersion.value += 1
    }

    /**
     * Sync the current page's strokes/text/result back into the in-memory list.
     */
    private fun saveCurrentPageToMemory() {
        val idx = _currentPageIndex.value
        val pages = _pages.value.toMutableList()
        if (idx !in pages.indices) return
        val updated = pages[idx].copy(
            strokesJson = StrokeCodec.encode(_strokes.value),
            rawText = _mathTextValue.value.text,
            mathText = _mathTextValue.value.text,
            lastResult = _result.value,
            updatedAt = System.currentTimeMillis()
        )
        pages[idx] = updated
        _pages.value = pages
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

    /** Persist the note and all its pages. */
    fun persist() {
        viewModelScope.launch {
            saveCurrentPageToMemory()
            val pagesList = _pages.value
            // Keep note.rawText in sync with page 0 for the notes-list preview
            val firstPage = pagesList.firstOrNull()
            val n = NoteEntity(
                id = currentNoteId.takeIf { it > 0 } ?: 0L,
                notebookId = notebookId,
                title = _title.value.ifBlank { "Untitled" },
                rawText = firstPage?.rawText ?: "",
                mathText = firstPage?.mathText ?: "",
                lastResult = firstPage?.lastResult,
                strokesJson = firstPage?.strokesJson ?: "[]",
                createdAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
            val newNoteId = repo.upsertNote(n)
            if (currentNoteId == 0L) currentNoteId = newNoteId
            // Persist all pages
            pagesList.forEachIndexed { i, p ->
                val toSave = p.copy(
                    noteId = currentNoteId,
                    pageNumber = i,
                    updatedAt = System.currentTimeMillis()
                )
                val savedId = repo.upsertPage(toSave)
                // Update in-memory id if newly inserted
                if (p.id == 0L) {
                    val list = _pages.value.toMutableList()
                    list[i] = toSave.copy(id = savedId)
                    _pages.value = list
                }
            }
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
