package com.lungan.noteapp.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "notebooks")
data class NotebookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val colorHex: String = "#E07A3C",
    /** One of RULED, GRID, DOTTED, BLANK. */
    val paperStyle: String = "RULED",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "notes",
    foreignKeys = [
        ForeignKey(
            entity = NotebookEntity::class,
            parentColumns = ["id"],
            childColumns = ["notebookId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("notebookId")]
)
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val notebookId: Long,
    val title: String = "Untitled",
    /** Plain recognized text (raw handwriting recognition output). */
    val rawText: String = "",
    /** LaTeX / math-aware text rendered with MathRenderer. */
    val mathText: String = "",
    /** Last computed result, if the note contained an expression. */
    val lastResult: String? = null,
    /** Serialized strokes JSON. */
    val strokesJson: String = "[]",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)
