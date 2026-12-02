package com.lungan.noteapp.data

import android.content.Context
import com.lungan.noteapp.data.NoteDatabase.Companion.get
import kotlinx.coroutines.flow.Flow

class NoteRepository(context: Context) {
    private val db = get(context)
    private val notebookDao = db.notebookDao()
    private val noteDao = db.noteDao()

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
}
