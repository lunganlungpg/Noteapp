package com.lungan.noteapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditOff
import androidx.compose.material.icons.filled.Functions
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lungan.noteapp.core.CloudExporter
import com.lungan.noteapp.core.Exporter
import com.lungan.noteapp.core.FontCatalog
import com.lungan.noteapp.core.HandwritingRecognizer
import com.lungan.noteapp.core.GithubTokenStore
import com.lungan.noteapp.core.MathRenderer
import com.lungan.noteapp.core.PenSettings
import com.lungan.noteapp.core.PenSettingsRepository
import com.lungan.noteapp.core.PressureCanvasView
import com.lungan.noteapp.core.PressureStylusCanvas
import com.lungan.noteapp.core.StrokeCodec
import com.lungan.noteapp.core.StylusShortcutAction
import com.lungan.noteapp.core.SystemStylusBridge
import com.lungan.noteapp.data.NoteEntity
import com.lungan.noteapp.ui.state.NoteEditorViewModel
import com.lungan.noteapp.ui.theme.AccentBlue
import com.lungan.noteapp.ui.theme.AccentGreen
import com.lungan.noteapp.ui.theme.AccentOrange
import com.lungan.noteapp.ui.theme.AccentRed
import com.lungan.noteapp.ui.theme.HandwrittenBody
import com.lungan.noteapp.ui.theme.HandwrittenTitle
import com.lungan.noteapp.ui.theme.Ink
import com.lungan.noteapp.ui.theme.Paper
import kotlinx.coroutines.launch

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

@OptIn(ExperimentalMaterial3Api::class)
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
    val pages by vm.pages.collectAsState()
    val currentPageIndex by vm.currentPageIndex.collectAsState()
    val isTextMode by vm.isTextMode.collectAsState()

    val penSettingsRepo = remember { PenSettingsRepository(context) }
    val penSettings by penSettingsRepo.settings.collectAsState(initial = PenSettings())
    val systemPenState by penSettingsRepo.systemPenState.collectAsState(
        initial = SystemStylusBridge.readSnapshot(context)
    )
    val lifecycleOwner = LocalLifecycleOwner.current

    // Resolve the chosen handwritten font for the math text field
    val mathFontFamily = remember(penSettings.handwrittenFont) {
        FontCatalog.resolve(context, penSettings.handwrittenFont)
    }

    val exporter = remember { Exporter(context) }
    val cloudExporter = remember { CloudExporter(context) }
    val githubTokenStore = remember { GithubTokenStore(context) }
    val githubToken by githubTokenStore.token.collectAsState(initial = "")
    val scope = rememberCoroutineScope()

    var showGistDialog by remember { mutableStateOf(false) }
    var gistStatus by remember { mutableStateOf<String?>(null) }
    var gistUploading by remember { mutableStateOf(false) }

    var eraserMode by remember { mutableStateOf(false) }
    val inkPalette = remember { listOf(Ink, AccentBlue, AccentRed, AccentGreen, AccentOrange) }
    var colorIndex by remember { mutableStateOf(0) }
    val activePenColor = inkPalette[colorIndex]
    var canvasViewRef by remember { mutableStateOf<PressureCanvasView?>(null) }
    var lastHandledKeySig by remember { mutableStateOf<Triple<Int, Int, Long>?>(null) }

    fun dispatchStylusAction(action: StylusShortcutAction) {
        when (action) {
            StylusShortcutAction.TOGGLE_ERASER -> {
                eraserMode = !eraserMode
                if (eraserMode) vm.setTextMode(false)
            }
            StylusShortcutAction.CYCLE_COLOR -> {
                colorIndex = (colorIndex + 1) % inkPalette.size
                eraserMode = false
            }
            StylusShortcutAction.TOGGLE_TEXT_MODE -> {
                val next = !isTextMode
                vm.setTextMode(next)
                if (next) eraserMode = false
            }
            StylusShortcutAction.INCREASE_STROKE_WIDTH -> {
                val nextMax = (penSettings.maxPenWidthPx + 3f)
                    .coerceIn(maxOf(5f, penSettings.minPenWidthPx + 2f), 40f)
                scope.launch { penSettingsRepo.setMaxPenWidth(nextMax) }
            }
            StylusShortcutAction.DECREASE_STROKE_WIDTH -> {
                val nextMax = (penSettings.maxPenWidthPx - 3f)
                    .coerceIn(maxOf(5f, penSettings.minPenWidthPx + 2f), 40f)
                scope.launch { penSettingsRepo.setMaxPenWidth(nextMax) }
            }
            StylusShortcutAction.UNDO_STROKE -> {
                canvasViewRef?.undoLastStroke()
            }
        }
    }

    fun handleStylusKeyEvent(native: android.view.KeyEvent): Boolean {
        val sig = Triple(native.keyCode, native.action, native.eventTime)
        if (sig == lastHandledKeySig) return true
        val resolution = SystemStylusBridge.resolveKeyAction(
            keyCode = native.keyCode,
            event = native,
            systemState = systemPenState,
            settings = penSettings
        )
        if (resolution.consumed) {
            lastHandledKeySig = sig
            resolution.action?.let { dispatchStylusAction(it) }
            return true
        }
        return false
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> scope.launch { SystemStylusBridge.setStylusBoostMode(true) }
                Lifecycle.Event.ON_STOP -> scope.launch { SystemStylusBridge.setStylusBoostMode(false) }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            scope.launch { SystemStylusBridge.setStylusBoostMode(false) }
        }
    }

    LaunchedEffect(penSettings.handwritingModel) {
        vm.setHandwritingLanguage(penSettings.handwritingModel)
    }
    LaunchedEffect(penSettings.mathRecognition) {
        vm.setMathMode(penSettings.mathRecognition)
    }
    val modelState by vm.modelState.collectAsState()
    LaunchedEffect(noteId, notebookId) {
        vm.load(noteId, notebookId)
    }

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
                    IconButton(onClick = {
                        val fakeNote = NoteEntity(
                            id = noteId, notebookId = notebookId,
                            title = title,
                            rawText = mathTextValue.text,
                            mathText = mathTextValue.text,
                            lastResult = result,
                            strokesJson = StrokeCodec.encode(strokes)
                        )
                        val file = exporter.export(fakeNote, null, Exporter.Format.PNG)
                        context.startActivity(exporter.shareIntent(file, Exporter.Format.PNG.mime))
                    }) {
                        Icon(Icons.Filled.Image, "Export PNG")
                    }
                    IconButton(onClick = {
                        val fakeNote = NoteEntity(
                            id = noteId, notebookId = notebookId,
                            title = title,
                            rawText = mathTextValue.text,
                            mathText = mathTextValue.text,
                            lastResult = result,
                            strokesJson = StrokeCodec.encode(strokes)
                        )
                        val file = exporter.export(fakeNote, null, Exporter.Format.PDF)
                        context.startActivity(exporter.shareIntent(file, Exporter.Format.PDF.mime))
                    }) {
                        Icon(Icons.Filled.Share, "Export PDF")
                    }
                    IconButton(onClick = {
                        gistStatus = null
                        showGistDialog = true
                    }) {
                        Icon(Icons.Filled.CloudUpload, "Upload to GitHub Gist")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper)
            )
        },
        bottomBar = {
            PageNavigationBar(
                currentPageIndex = currentPageIndex,
                pageCount = pages.size,
                onPrev = { vm.switchToPage(currentPageIndex - 1) },
                onNext = { vm.switchToPage(currentPageIndex + 1) },
                onAddPage = { vm.addPage() },
                onDeletePage = { vm.deleteCurrentPage() }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .onPreviewKeyEvent { keyEvent ->
                    handleStylusKeyEvent(keyEvent.nativeKeyEvent)
                }
        ) {
            // Tool mode selector: Ink vs Text (Scribble) vs Eraser + Ink color
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = !isTextMode && !eraserMode,
                    onClick = {
                        eraserMode = false
                        vm.setTextMode(false)
                    },
                    label = { Text("Ink", style = HandwrittenBody) },
                    leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) }
                )
                FilterChip(
                    selected = isTextMode && !eraserMode,
                    onClick = {
                        eraserMode = false
                        vm.setTextMode(true)
                    },
                    label = { Text("Text", style = HandwrittenBody) },
                    leadingIcon = { Icon(Icons.Filled.TextFields, contentDescription = null) }
                )
                FilterChip(
                    selected = eraserMode,
                    onClick = {
                        eraserMode = !eraserMode
                        if (eraserMode) vm.setTextMode(false)
                    },
                    label = { Text("Eraser", style = HandwrittenBody) },
                    leadingIcon = { Icon(Icons.Filled.EditOff, contentDescription = null) }
                )
                AssistChip(
                    onClick = {
                        colorIndex = (colorIndex + 1) % inkPalette.size
                        eraserMode = false
                    },
                    label = { Text("Color", style = HandwrittenBody) },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(activePenColor)
                                .border(1.dp, Ink.copy(alpha = 0.4f), CircleShape)
                        )
                    }
                )
                if (isTextMode && !eraserMode) {
                    Text(
                        "Write to insert",
                        style = HandwrittenBody.copy(fontSize = 13.sp, color = Ink.copy(alpha = 0.5f))
                    )
                }
                when (modelState) {
                    HandwritingRecognizer.ModelState.DOWNLOADING -> Text(
                        "Downloading handwriting model\u2026",
                        style = HandwrittenBody.copy(fontSize = 13.sp, color = Ink.copy(alpha = 0.6f))
                    )
                    HandwritingRecognizer.ModelState.FAILED -> Text(
                        "Handwriting model not downloaded \u2014 connect to the internet",
                        style = HandwrittenBody.copy(fontSize = 13.sp, color = AccentRed)
                    )
                    else -> Unit
                }
            }

            // Operation palette — chips insert LaTeX into the math field
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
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
                key(noteId, currentPageIndex, loadedVersion) {
                    PressureStylusCanvas(
                        initialStrokes = strokes,
                        reloadKey = Triple(noteId, currentPageIndex, loadedVersion),
                        settings = penSettings,
                        paperStyle = paperStyle,
                        penColor = activePenColor,
                        textMode = isTextMode,
                        onStrokesChanged = { vm.onStrokesChanged(it) },
                        onTextStroke = { vm.onTextStroke(it) },
                        systemPenState = systemPenState,
                        eraserMode = eraserMode,
                        onStylusKeyEvent = { handleStylusKeyEvent(it) },
                        onCanvasViewReady = { canvasViewRef = it }
                    )
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(onClick = { canvasViewRef?.undoLastStroke() }) {
                        Icon(Icons.AutoMirrored.Filled.Undo, "Undo")
                    }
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

            // Editable math text field — uses the chosen handwritten font
            OutlinedTextField(
                value = mathTextValue,
                onValueChange = { vm.setMathText(it) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                label = { Text("Math text (page ${currentPageIndex + 1})", style = HandwrittenBody) },
                placeholder = { Text("Write with the stylus or tap an op chip…", style = HandwrittenBody) },
                textStyle = HandwrittenBody.copy(
                    fontWeight = FontWeight.Medium,
                    fontFamily = mathFontFamily
                ),
                minLines = 2,
                maxLines = 4
            )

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

    if (showGistDialog) {
        GistUploadDialog(
            token = githubToken,
            status = gistStatus,
            uploading = gistUploading,
            onTokenChange = { t -> scope.launch { githubTokenStore.setToken(t) } },
            onUpload = {
                gistUploading = true
                gistStatus = "Uploading…"
                scope.launch {
                    val fakeNote = NoteEntity(
                        id = noteId, notebookId = notebookId,
                        title = title.ifBlank { "Untitled" },
                        rawText = mathTextValue.text,
                        mathText = mathTextValue.text,
                        lastResult = result
                    )
                    val res = cloudExporter.exportToGist(fakeNote, pages, githubToken)
                    gistUploading = false
                    gistStatus = when (res) {
                        is CloudExporter.Result.Success ->
                            "Uploaded! ${res.gistUrl}"
                        is CloudExporter.Result.Failure ->
                            "Failed: ${res.message}"
                    }
                }
            },
            onDismiss = { showGistDialog = false }
        )
    }
}

@Composable
private fun GistUploadDialog(
    token: String,
    status: String?,
    uploading: Boolean,
    onTokenChange: (String) -> Unit,
    onUpload: () -> Unit,
    onDismiss: () -> Unit
) {
    var tokenInput by remember(token) { mutableStateOf(token) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Upload to GitHub Gist") },
        text = {
            Column {
                Text(
                    "Create a token with the gist scope at " +
                    "github.com/settings/tokens/new?scopes=gist",
                    style = HandwrittenBody.copy(fontSize = 13.sp)
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = {
                        tokenInput = it
                        onTokenChange(it)
                    },
                    label = { Text("GitHub PAT") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                if (uploading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.padding(end = 8.dp))
                        Text("Uploading…")
                    }
                } else {
                    Button(
                        onClick = onUpload,
                        enabled = tokenInput.isNotBlank()
                    ) { Text("Upload as secret Gist") }
                }
                status?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = HandwrittenBody)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun PageNavigationBar(
    currentPageIndex: Int,
    pageCount: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onAddPage: () -> Unit,
    onDeletePage: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onPrev, enabled = currentPageIndex > 0) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous page")
        }
        Text(
            "Page ${currentPageIndex + 1} of $pageCount",
            style = HandwrittenBody.copy(fontWeight = FontWeight.Medium),
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center
        )
        IconButton(onClick = onNext, enabled = currentPageIndex < pageCount - 1) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next page")
        }
        IconButton(onClick = onAddPage) {
            Icon(Icons.Filled.Add, "Add page")
        }
        IconButton(onClick = onDeletePage, enabled = pageCount > 1) {
            Icon(Icons.Filled.Delete, "Delete page")
        }
    }
}
