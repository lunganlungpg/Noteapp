package com.lungan.noteapp.core

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.lungan.noteapp.data.NoteEntity
import com.lungan.noteapp.data.NotebookEntity
import com.lungan.noteapp.core.StylusPressureView.Companion.renderStrokesToBitmap
import java.io.File

/**
 * Exports notes to PDF, PNG, Markdown, or LaTeX.
 */
class Exporter(private val context: Context) {

    enum class Format(val mime: String, val ext: String) {
        PDF("application/pdf", "pdf"),
        PNG("image/png", "png"),
        MARKDOWN("text/markdown", "md"),
        LATEX("application/x-tex", "tex")
    }

    private val exportDir: File by lazy {
        File(context.filesDir, "exports").apply { mkdirs() }
    }

    fun export(note: NoteEntity, notebook: NotebookEntity?, format: Format): File {
        val safeName = note.title.replace("[^A-Za-z0-9._-]".toRegex(), "_")
        val out = File(exportDir, "${safeName}.${format.ext}")
        when (format) {
            Format.PDF -> writePdf(note, notebook, out)
            Format.PNG -> writePng(note, out)
            Format.MARKDOWN -> writeMarkdown(note, notebook, out)
            Format.LATEX -> writeLatex(note, notebook, out)
        }
        return out
    }

    fun shareIntent(file: File, mime: String): Intent =
        Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(
                Intent.EXTRA_STREAM,
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

    private fun writePdf(note: NoteEntity, notebook: NotebookEntity?, out: File) {
        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create()
        val page = doc.startPage(pageInfo)
        val canvas = page.canvas
        val titlePaint = Paint().apply {
            color = android.graphics.Color.parseColor("#1F2933")
            textSize = 28f
            isFakeBoldText = true
        }
        val bodyPaint = Paint().apply {
            color = android.graphics.Color.parseColor("#1F2933")
            textSize = 16f
        }
        val accentPaint = Paint().apply {
            color = android.graphics.Color.parseColor("#E07A3C")
            textSize = 14f
            isFakeBoldText = true
        }
        var y = 60f
        canvas.drawText(note.title, 36f, y, titlePaint); y += 32
        notebook?.let {
            canvas.drawText("Notebook: ${it.name}", 36f, y, accentPaint); y += 24
        }
        y += 12
        note.rawText.split("\n").forEach { line ->
            canvas.drawText(line, 36f, y, bodyPaint); y += 22
            if (y > 800) return@forEach
        }
        note.lastResult?.let {
            y += 16
            canvas.drawText("= $it", 36f, y, accentPaint)
        }
        doc.finishPage(page)
        out.outputStream().use { doc.writeTo(it) }
        doc.close()
    }

    private fun writePng(note: NoteEntity, out: File) {
        val density = context.resources.displayMetrics.density
        val strokes = StrokeCodec.decode(note.strokesJson)
        val paperStyle = "RULED"  // could be inherited from notebook in future
        val width = (800 * density).toInt()
        val height = (1100 * density).toInt()
        val bitmap = renderStrokesToBitmap(strokes, paperStyle, width, height, density)
        out.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }

    private fun writeMarkdown(note: NoteEntity, notebook: NotebookEntity?, out: File) {
        out.writeText(
            buildString {
                appendLine("# ${note.title}")
                notebook?.let { appendLine("_*Notebook: ${it.name}*_") } }
                appendLine()
                if (note.mathText.isNotBlank()) {
                    appendLine(note.mathText)
                    appendLine()
                } else {
                    appendLine(note.rawText)
                    appendLine()
                }
                note.lastResult?.let { appendLine("**Result:** `$it`") }
            }
        )
    }

    private fun writeLatex(note: NoteEntity, notebook: NotebookEntity?, out: File) {
        out.writeText(
            buildString {
                appendLine("\\documentclass{article}")
                appendLine("\\usepackage{amsmath}")
                appendLine("\\title{${escapeLatex(note.title)}}")
                appendLine("\\begin{document}")
                appendLine("\\maketitle")
                if (note.mathText.isNotBlank()) {
                    appendLine(note.mathText)
                } else {
                    appendLine(escapeLatex(note.rawText))
                }
                note.lastResult?.let { appendLine("\\[ = \\text{$it} \\]") }
                appendLine("\\end{document}")
            }
        )
    }

    private fun escapeLatex(s: String) =
        s.replace("\\", "\\textbackslash{}")
            .replace("%", "\\%")
            .replace("$", "\\$")
            .replace("#", "\\#")
            .replace("_", "\\_")
            .replace("{", "\\{")
            .replace("}", "\\}")
}
