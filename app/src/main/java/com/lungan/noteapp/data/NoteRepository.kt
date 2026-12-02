package com.lungan.noteapp.data

import android.content.Context
import com.lungan.noteapp.data.NoteDatabase.Companion.get
import kotlinx.coroutines.flow.Flow

class NoteRepository(context: Context) {
    private val db = get(context)
    private val notebookDao = db.notebookDao()
    private val noteDao = db.noteDao()
    private val pageDao = db.pageDao()

    fun notebooks(): Flow<List<NotebookEntity>> = notebookDao.observeAll()
    suspend fun notebook(id: Long) = notebookDao.getById(id)
    suspend fun upsertNotebook(n: NotebookEntity): Long = notebookDao.insert(n)
    suspend fun deleteNotebook(n: NotebookEntity) = notebookDao.delete(n)

    fun notes(notebookId: Long): Flow<List<NoteEntity>> = noteDao.observeForNotebook(notebookId)
    fun note(id: Long): Flow<NoteEntity?> = noteDao.observeById(id)
    suspend fun noteOnce(id: Long) = noteDao.getById(id)
    fun search(q: String) = noteDao.search(q)
    suspend fun upsertNote(n: NoteEntity): Long = noteDao.insert(n)
    suspend fun deleteNote(n: NoteEntity) = noteDao.delete(n)

    // Pages
    fun pages(noteId: Long): Flow<List<PageEntity>> = pageDao.observeForNote(noteId)
    suspend fun listPages(noteId: Long): List<PageEntity> = pageDao.listForNote(noteId)
    suspend fun upsertPage(p: PageEntity): Long = pageDao.insert(p)
    suspend fun deletePage(p: PageEntity) = pageDao.delete(p)

    /**
     * Ensure a note has at least one page. If none exists, create page 1 from
     * the legacy NoteEntity fields (rawText, strokesJson, etc.). Returns the
     * list of pages for the note.
     */
    suspend fun ensurePages(note: NoteEntity): List<PageEntity> {
        val existing = pageDao.listForNote(note.id)
        if (existing.isNotEmpty()) return existing
        val first = PageEntity(
            noteId = note.id,
            pageNumber = 0,
            strokesJson = note.strokesJson,
            rawText = note.rawText,
            mathText = note.mathText,
            lastResult = note.lastResult
        )
        val newId = pageDao.insert(first)
        return listOf(first.copy(id = newId))
    }
}
