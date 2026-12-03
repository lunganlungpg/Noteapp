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
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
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

    private val _title = MutableStateFlow("Untitled")
    val title: StateFlow<String> = _title.asStateFlow()

    private val _paperStyle = MutableStateFlow("RULED")
    val paperStyle: StateFlow<String> = _paperStyle.asStateFlow()

    private val _loadedVersion = MutableStateFlow(0)
    val loadedVersion: StateFlow<Int> = _loadedVersion.asStateFlow()

    private val _pages = MutableStateFlow<List<PageEntity>>(emptyList())
    val pages: StateFlow<List<PageEntity>> = _pages.asStateFlow()

    private val _currentPageIndex = MutableStateFlow(0)
    val currentPageIndex: StateFlow<Int> = _currentPageIndex.asStateFlow()

    /** Scribble-like text input mode. When true, strokes are transient and
     * recognized into text at the cursor. */
    private val _isTextMode = MutableStateFlow(false)
    val isTextMode: StateFlow<Boolean> = _isTextMode.asStateFlow()

    private var currentNoteId: Long = 0L
    private var notebookId: Long = 0L

    /** Handwriting model download state, for a status hint in the editor. */
    val modelState: StateFlow<HandwritingRecognizer.ModelState> = recognizer.modelState

    /**
     * Text produced from the page's ink by the last recognition pass. Ink mode
     * re-recognises the whole page after each change, so we REPLACE this
     * segment instead of appending — previously every stroke appended the full
     * page text again ("x", "x+", "x+y" → three copies).
     */
    private var inkSegment: String = ""
    private var inkJob: Job? = null

    init {
        // Fetch the model up front so the first stroke is recognised.
        viewModelScope.launch { recognizer.ensureModelDownloaded() }
    }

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
                val blank = PageEntity(noteId = 0L, pageNumber = 0)
                _pages.value = listOf(blank)
                _currentPageIndex.value = 0
                loadPageIntoState(blank)
            }
            _loadedVersion.value += 1
        }
    }

    private fun loadPageIntoState(page: PageEntity) {
        inkJob?.cancel()
        inkSegment = ""
        _strokes.value = StrokeCodec.decode(page.strokesJson)
        _mathTextValue.value = TextFieldValue(
            text = page.rawText,
            selection = TextRange(page.rawText.length)
        )
        _result.value = page.lastResult
        primeInkSegment(_strokes.value, page.rawText)
    }

    /**
     * After loading a page, learn which suffix of its text came from its ink,
     * so the next stroke replaces that suffix rather than duplicating it.
     */
    private fun primeInkSegment(pageStrokes: List<Stroke>, pageText: String) {
        if (pageStrokes.isEmpty() || pageText.isBlank()) return
        inkJob = viewModelScope.launch {
            val recognized = runCatching { recognizer.recognize(pageStrokes) }.getOrDefault("")
            ensureActive()
            if (recognized.isNotBlank() && _mathTextValue.value.text.endsWith(recognized)) {
                inkSegment = recognized
            }
        }
    }

    fun setMathMode(enabled: Boolean) {
        recognizer.mathMode = enabled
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
        saveCurrentPageToMemory()
        inkJob?.cancel()
        inkJob = viewModelScope.launch {
            // Debounce: wait for a short pause in writing before recognising.
            delay(INK_DEBOUNCE_MS)
            val recognized = runCatching { recognizer.recognize(newStrokes) }
                .getOrDefault("")
            ensureActive() // a newer stroke superseded this pass
            val existing = _mathTextValue.value.text
            val base = if (inkSegment.isNotEmpty() && existing.endsWith(inkSegment)) {
                existing.dropLast(inkSegment.length).trimEnd('\n')
            } else existing
            val combined = when {
                recognized.isBlank() -> base
                base.isBlank() -> recognized
                else -> "$base\n$recognized"
            }
            inkSegment = recognized
            if (combined != existing) {
                _mathTextValue.value = TextFieldValue(
                    text = combined,
                    selection = TextRange(combined.length)
                )
            }
            maybeRecompute()
            saveCurrentPageToMemory()
        }
    }

    /**
     * Scribble-like: transient strokes from text mode are recognized and the
     * result is inserted at the cursor. Ink strokes are not touched.
     */
    fun onTextStroke(textStrokes: List<Stroke>) {
        viewModelScope.launch {
            val current = _mathTextValue.value
            val before = current.text.substring(0, current.selection.min.coerceIn(0, current.text.length))
            val recognized = runCatching { recognizer.recognize(textStrokes, preContext = before) }
                .getOrDefault("")
            if (recognized.isNotBlank()) {
                // Insert at cursor with a trailing space for natural word separation
                insertAtCursor(recognized + " ")
            }
        }
    }

    fun setTextMode(enabled: Boolean) {
        _isTextMode.value = enabled
    }

    fun clearCanvas() {
        inkJob?.cancel()
        inkSegment = ""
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

    fun switchToPage(index: Int) {
        if (index == _currentPageIndex.value) return
        if (index < 0 || index >= _pages.value.size) return
        saveCurrentPageToMemory()
        _currentPageIndex.value = index
        loadPageIntoState(_pages.value[index])
        _loadedVersion.value += 1
    }

    fun addPage() {
        saveCurrentPageToMemory()
        val newPage = PageEntity(noteId = currentNoteId, pageNumber = _pages.value.size)
        _pages.value = _pages.value + newPage
        _currentPageIndex.value = _pages.value.size - 1
        loadPageIntoState(newPage)
        _loadedVersion.value += 1
    }

    fun deleteCurrentPage() {
        if (_pages.value.size <= 1) return
        val idx = _currentPageIndex.value
        val page = _pages.value[idx]
        viewModelScope.launch {
            if (page.id > 0) repo.deletePage(page)
        }
        val newList = _pages.value.toMutableList().apply { removeAt(idx) }
        _pages.value = newList.mapIndexed { i, p -> p.copy(pageNumber = i) }
        val newIdx = (idx - 1).coerceAtLeast(0)
        _currentPageIndex.value = newIdx
        loadPageIntoState(_pages.value[newIdx])
        _loadedVersion.value += 1
    }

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

    fun persist() {
        viewModelScope.launch {
            saveCurrentPageToMemory()
            val pagesList = _pages.value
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
            pagesList.forEachIndexed { i, p ->
                val toSave = p.copy(
                    noteId = currentNoteId,
                    pageNumber = i,
                    updatedAt = System.currentTimeMillis()
                )
                val savedId = repo.upsertPage(toSave)
                if (p.id == 0L) {
                    val list = _pages.value.toMutableList()
                    list[i] = toSave.copy(id = savedId)
                    _pages.value = list
                }
            }
        }
    }

    companion object {
        private const val INK_DEBOUNCE_MS = 450L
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
