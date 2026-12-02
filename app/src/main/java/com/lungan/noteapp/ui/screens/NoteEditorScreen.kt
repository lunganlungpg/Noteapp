package com.lungan.noteapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.lungan.noteapp.core.Exporter
import com.lungan.noteapp.core.MathRenderer
import com.lungan.noteapp.core.PenSettings
import com.lungan.noteapp.core.PenSettingsRepository
import com.lungan.noteapp.core.PressureStylusCanvas
import com.lungan.noteapp.ui.state.NoteEditorViewModel
import com.lungan.noteapp.ui.theme.AccentBlue
import com.lungan.noteapp.ui.theme.AccentGreen
import com.lungan.noteapp.ui.theme.AccentOrange
import com.lungan.noteapp.ui.theme.AccentRed
import com.lungan.noteapp.ui.theme.HandwrittenBody
import com.lungan.noteapp.ui.theme.HandwrittenTitle
import com.lungan.noteapp.ui.theme.Ink
import com.lungan.noteapp.ui.theme.Paper

data class OpButton(
    val label: String,
    val latex: String,
    val color: androidx.compose.ui.graphics.Color
)

private val mathOps = listOf(
    OpButton("+", "+", AccentGreen),
    OpButton("−", "-", AccentRed),
    OpButton("×", "\\times", AccentBlue),
    OpButton("÷", "\\div", AccentOrange),
    OpButton("√", "\\sqrt{ }", AccentBlue),
    OpButton("x²", "^2", AccentGreen),
    OpButton("π", "\\pi", AccentOrange),
    OpButton("∫", "\\int_{}^{}", AccentBlue),
    OpButton("Σ", "\\sum_{}^{}", AccentBlue),
    OpButton("sin", "\\sin", AccentGreen),
    OpButton("cos", "\\cos", AccentGreen),
    OpButton("tan", "\\tan", AccentGreen),
    OpButton("log", "\\log", AccentRed),
    OpButton("ln", "\\ln", AccentRed),
    OpButton("frac", "\\frac{}{}", AccentOrange),
    OpButton("( )", "( )", AccentBlue)
)

@Composable
fun NoteEditorScreen(
    vm: NoteEditorViewModel,
    notebookId: Long,
    noteId: Long,
    onBack: () -> Unit,
    onGraph: (String) -> Unit,
    onPersist: () -> Unit
) {
    val context = LocalContext.current
    val title by vm.title.collectAsState()
    val mathTextValue by vm.mathTextValue.collectAsState()
    val rawText by vm.rawText.collectAsState()
    val result by vm.result.collectAsState()
    val strokes by vm.strokes.collectAsState()
    val paperStyle by vm.paperStyle.collectAsState()
    val loadedVersion by vm.loadedVersion.collectAsState()

    val penSettingsRepo = remember { PenSettingsRepository(context) }
    val penSettings by penSettingsRepo.settings.collectAsState(initial = PenSettings())

    LaunchedEffect(penSettings.handwritingModel) {
        vm.setHandwritingLanguage(penSettings.handwritingModel)
    }
    LaunchedEffect(noteId, notebookId) {
        vm.load(noteId, notebookId)
    }

    val exporter = remember { Exporter(context) }

    Scaffold(
        containerColor = Paper,
        topBar = {
            TopAppBar(
                title = {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { vm.setTitle(it) },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Untitled note", style = HandwrittenTitle) },
                        textStyle = HandwrittenTitle
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onPersist) {
                        Icon(Icons.Filled.Save, "Save")
                    }
                    // PNG export
                    IconButton(onClick = {
                        val fakeNote = com.lungan.noteapp.data.NoteEntity(
                            id = noteId, notebookId = notebookId,
                            title = title,
                            rawText = mathTextValue.text,
                            mathText = mathTextValue.text,
                            lastResult = result,
                            strokesJson = com.lungan.noteapp.core.StrokeCodec.encode(strokes)
                        )
                        val file = exporter.export(fakeNote, null, Exporter.Format.PNG)
                        context.startActivity(
                            exporter.shareIntent(file, Exporter.Format.PNG.mime)
                        )
                    }) {
                        Icon(Icons.Filled.Image, "Export PNG")
                    }
                    // PDF export
                    IconButton(onClick = {
                        val fakeNote = com.lungan.noteapp.data.NoteEntity(
                            id = noteId, notebookId = notebookId,
                            title = title,
                            rawText = mathTextValue.text,
                            mathText = mathTextValue.text,
                            lastResult = result,
                            strokesJson = com.lungan.noteapp.core.StrokeCodec.encode(strokes)
                        )
                        val file = exporter.export(fakeNote, null, Exporter.Format.PDF)
                        context.startActivity(
                            exporter.shareIntent(file, Exporter.Format.PDF.mime)
                        )
                    }) {
                        Icon(Icons.Filled.Share, "Export PDF")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper)
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Operation palette — chips now insert LaTeX into the math field
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(mathOps) { op ->
                    AssistChip(
                        onClick = { vm.insertAtCursor(op.latex) },
                        label = { Text(op.label, style = HandwrittenBody, color = op.color) },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = Paper,
                            labelColor = op.color
                        )
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                key(noteId, loadedVersion) {
                    PressureStylusCanvas(
                        initialStrokes = strokes,
                        reloadKey = Pair(noteId, loadedVersion),
                        settings = penSettings,
                        paperStyle = paperStyle,
                        onStrokesChanged = { vm.onStrokesChanged(it) }
                    )
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = { vm.clearCanvas() }) {
                        Icon(Icons.Filled.Clear, "Clear")
                    }
                    IconButton(onClick = { vm.recompute() }) {
                        Icon(Icons.Filled.Calculate, "Recompute")
                    }
                    IconButton(onClick = {
                        val expr = rawText.ifBlank { "x^2" }
                        onGraph(expr)
                    }) {
                        Icon(Icons.Filled.Functions, "Plot")
                    }
                }
            }

            // Editable math text field — cursor-aware, chips insert at cursor,
            // handwriting recognition appends here too.
            OutlinedTextField(
                value = mathTextValue,
                onValueChange = { vm.setMathText(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                label = { Text("Math text", style = HandwrittenBody) },
                placeholder = { Text("Write with the stylus or tap an op chip…", style = HandwrittenBody) },
                textStyle = HandwrittenBody.copy(fontWeight = FontWeight.Medium),
                minLines = 2,
                maxLines = 4
            )

            // Rendered preview + result
            Card(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                colors = CardDefaults.cardColors(containerColor = Paper.copy(alpha = 0.6f))
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Rendered", style = HandwrittenBody, color = Ink.copy(alpha = 0.6f))
                    if (rawText.isBlank()) {
                        Text(
                            "Nothing to render yet…",
                            style = HandwrittenBody,
                            color = Ink.copy(alpha = 0.4f)
                        )
                    } else {
                        MathRenderer(
                            text = rawText,
                            modifier = Modifier.fillMaxWidth().height(72.dp)
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    result?.let {
                        Text(
                            "= $it",
                            style = HandwrittenTitle.copy(fontWeight = FontWeight.Bold),
                            color = AccentOrange
                        )
                    }
                }
            }
        }
    }
}
