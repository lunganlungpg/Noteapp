package com.lungan.noteapp.ui.editor

import android.content.Intent
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Popup
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lungan.noteapp.NoteApp
import com.lungan.noteapp.ink.*
import com.lungan.noteapp.math.toLatex
import com.lungan.noteapp.math.toPlain
import com.lungan.noteapp.pen.HapticKind
import com.lungan.noteapp.pen.Haptics
import com.lungan.noteapp.pen.PenKeys
import com.lungan.noteapp.pen.SystemPen
import com.lungan.noteapp.pen.SystemPenInfo
import com.lungan.noteapp.ui.math.ActionPanel
import com.lungan.noteapp.ui.math.MathText
import com.lungan.noteapp.ui.math.ResultCard
import com.lungan.noteapp.ui.theme.PenColors
import com.lungan.noteapp.ui.theme.Terracotta
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(noteId: Long, onBack: () -> Unit, onOpenLab: (String) -> Unit) {
    val vm: EditorViewModel = viewModel()
    val ctx = LocalContext.current
    val app = NoteApp.instance
    val settings by vm.settings.collectAsStateWithLifecycle()
    val note by vm.note.collectAsStateWithLifecycle()
    val paper by vm.paper.collectAsStateWithLifecycle()
    val session by vm.session.collectAsStateWithLifecycle()
    val ghosts by vm.ghosts.collectAsStateWithLifecycle()
    val toast by vm.toast.collectAsStateWithLifecycle()
    val sys by remember { SystemPen.observe(ctx) }.collectAsStateWithLifecycle(SystemPenInfo())
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }

    var tool by remember { mutableStateOf(Tool.PEN) }
    var color by remember { mutableStateOf(PenColors[0]) }
    var penWidth by remember { mutableFloatStateOf(5f) }
    var canUndo by remember { mutableStateOf(false) }
    var canRedo by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf<Selection?>(null) }
    var pageInfo by remember { mutableStateOf(0 to 1) }
    var showPenPanel by remember { mutableStateOf(false) }
    var itemMenu by remember { mutableStateOf<Triple<Int, PageItem, Pair<Float, Float>>?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }

    val view = remember {
        InkCanvasView(ctx, app.painter).also { vm.view = it }
    }

    fun apply(a: PenAction) {
        when (a) {
            PenAction.NONE, PenAction.HOLD_ERASER -> return
            PenAction.TOGGLE_ERASER -> { tool = if (tool == Tool.ERASER) view.previousTool.takeIf { it != Tool.ERASER } ?: Tool.PEN else Tool.ERASER }
            PenAction.PREVIOUS_TOOL -> tool = view.previousTool
            PenAction.UNDO -> { view.undo(); return }
            PenAction.REDO -> { view.redo(); return }
            PenAction.LASSO -> tool = if (tool == Tool.LASSO) view.previousTool else Tool.LASSO
            PenAction.NEXT_COLOR -> color = PenColors[(PenColors.indexOf(color) + 1) % PenColors.size]
            PenAction.THICKER -> penWidth = (penWidth * 1.25f).coerceAtMost(30f)
            PenAction.THINNER -> penWidth = (penWidth / 1.25f).coerceAtLeast(1.5f)
            PenAction.RECOGNISE -> {
                val p = pageInfo.first
                val recent = view.pages[p].strokes.takeLast(40).filter { it.points.firstOrNull()?.t?.let { t -> android.os.SystemClock.uptimeMillis() - t < 20_000 } == true }
                if (recent.isNotEmpty()) vm.openMath(p, recent)
            }
        }
        Haptics.perform(view, HapticKind.TICK)
    }

    // keep the canvas in sync with Compose state
    LaunchedEffect(tool) { view.tool = tool }
    LaunchedEffect(color) { view.color = color.toArgb() }
    LaunchedEffect(penWidth) { view.penWidth = penWidth }
    LaunchedEffect(settings) { view.settings = settings; PenKeys.learned = settings.learnedKeys }
    LaunchedEffect(paper) { view.paper = paper }
    LaunchedEffect(ghosts) { view.ghosts = ghosts }
    LaunchedEffect(toast) { toast?.let { snack.showSnackbar(it); vm.toast.value = null } }

    LaunchedEffect(noteId) {
        view.listener = object : InkListener {
            override fun onPageChanged(page: Int) = vm.onPageChanged(page)
            override fun onInkIdle(page: Int, recent: List<Stroke>) { vm.onInkIdle(page, recent) }
            override fun onSelection(sel: Selection?) { selection = sel }
            override fun onItemTapped(page: Int, item: PageItem, x: Float, y: Float) { itemMenu = Triple(page, item, x to y) }
            override fun onGhostTapped(g: Ghost) { vm.acceptGhost(g); Haptics.perform(view, HapticKind.CONFIRM) }
            override fun onPenAction(a: PenAction) = apply(a)
            override fun onToolChanged(t: Tool) { tool = t }
            override fun onHistory(u: Boolean, r: Boolean) { canUndo = u; canRedo = r }
            override fun onVisiblePage(page: Int, count: Int) { pageInfo = page to count }
        }
        vm.load(noteId) { docs -> view.setDocument(docs) }
    }

    // pen buttons and gestures, wherever focus is
    DisposableEffect(Unit) {
        PenKeys.editorActive = true
        onDispose { PenKeys.editorActive = false }
    }
    LaunchedEffect(settings, sys) {
        PenKeys.events.collect { e ->
            if (e.action != KeyEvent.ACTION_DOWN || e.repeatCount > 0) return@collect
            val a = settings.learnedKeys[e.keyCode] ?: when (e.keyCode) {
                PenKeys.XIAOMI_DOUBLE_TAP -> (if (settings.followSystem) sys.doubleTapAction() else null) ?: settings.doubleTapAction
                PenKeys.XIAOMI_SQUEEZE -> (if (settings.followSystem) sys.squeezeAction() else null) ?: settings.squeezeAction
                PenKeys.XIAOMI_BRUSH_DOWN -> PenAction.THINNER
                PenKeys.XIAOMI_BRUSH_UP -> PenAction.THICKER
                PenKeys.STYLUS_PRIMARY -> settings.sideButtonAction
                PenKeys.STYLUS_SECONDARY -> PenAction.UNDO
                PenKeys.STYLUS_TERTIARY -> PenAction.REDO
                PenKeys.STYLUS_TAIL -> PenAction.TOGGLE_ERASER
                KeyEvent.KEYCODE_PAGE_DOWN -> PenAction.TOGGLE_ERASER
                KeyEvent.KEYCODE_PAGE_UP -> PenAction.NEXT_COLOR
                else -> null
            }
            a?.let { apply(it) }
        }
    }

    BackHandler { scope.launch { vm.saveNow(); onBack() } }
    DisposableEffect(Unit) { onDispose { vm.saveOnExit() } }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())

        // ---- top bar -----------------------------------------------------------------
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, tonalElevation = 3.dp, shadowElevation = 4.dp) {
                IconButton(onClick = { scope.launch { vm.saveNow(); onBack() } }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            }
            Spacer(Modifier.width(10.dp))
            Text(note?.title ?: "", style = MaterialTheme.typography.headlineSmall, maxLines = 1,
                modifier = Modifier.weight(1f).clickable { renaming = true })
            Toolbar(tool, { tool = it; Haptics.perform(view, HapticKind.TICK) }, color, { showPenPanel = !showPenPanel },
                canUndo, canRedo, { view.undo() }, { view.redo() })
            Spacer(Modifier.width(10.dp))
            Surface(shape = CircleShape, tonalElevation = 3.dp, shadowElevation = 4.dp) {
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                    DropdownMenu(menuOpen, { menuOpen = false }) {
                        DropdownMenuItem({ Text("Add page") }, { menuOpen = false; view.scrollToPage(view.addPage()) }, leadingIcon = { Icon(Icons.Rounded.NoteAdd, null) })
                        for (p in listOf("GRID" to "Grid paper", "RULED" to "Ruled paper", "DOTTED" to "Dotted paper", "BLANK" to "Blank paper")) {
                            DropdownMenuItem({ Text(p.second + if (paper == p.first) "  ✓" else "") }, { menuOpen = false; vm.setPaper(p.first) })
                        }
                        DropdownMenuItem({ Text("Export as PDF") }, { menuOpen = false; exportPdf(ctx, view, note?.title ?: "Note") }, leadingIcon = { Icon(Icons.Rounded.PictureAsPdf, null) })
                        DropdownMenuItem({ Text("Open Math Lab") }, { menuOpen = false; onOpenLab("") }, leadingIcon = { Icon(Icons.Rounded.Functions, null) })
                    }
                }
            }
        }

        // pen colour and width panel
        AnimatedVisibility(showPenPanel, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 70.dp)) {
            PenPanel(color, { color = it }, penWidth, { penWidth = it }, tool) { showPenPanel = false }
        }

        // page indicator
        Surface(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(16.dp), shape = RoundedCornerShape(50), tonalElevation = 3.dp, shadowElevation = 3.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 14.dp)) {
                Text("${pageInfo.first + 1} / ${pageInfo.second}", style = MaterialTheme.typography.labelLarge)
                IconButton(onClick = { view.scrollToPage(view.addPage()) }) { Icon(Icons.Rounded.Add, "Add page") }
            }
        }

        // live maths status
        if (settings.liveMath) {
            Surface(Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(16.dp), shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text("Live maths: write  6+1=   2x+3=7   A⁻¹=   d/dx x²=  · tap an answer to keep it, tap ? to fix", Modifier.padding(horizontal = 14.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }

        // selection menu
        selection?.let { sel ->
            val d = LocalDensity.current
            Popup(offset = IntOffset(sel.screen.left.toInt(), (sel.screen.top - with(d) { 64.dp.toPx() }).toInt().coerceAtLeast(0))) {
                SelectionMenu(
                    onMath = { vm.openMath(sel.page, view.strokesById(sel.page, sel.strokeIds)); view.clearSelection() },
                    onText = { vm.writeNeatText(sel.page, view.strokesById(sel.page, sel.strokeIds)); view.clearSelection() },
                    onDelete = { view.deleteSelection() },
                    onDuplicate = { view.duplicateSelection() },
                    onColor = { view.recolorSelection(it.toArgb()) },
                    hasInk = sel.strokeIds.isNotEmpty()
                )
            }
        }

        // menu for a typeset item
        itemMenu?.let { (page, item, pos) ->
            Popup(offset = IntOffset(pos.first.toInt(), pos.second.toInt()), onDismissRequest = { itemMenu = null }) {
                Surface(shape = RoundedCornerShape(16.dp), shadowElevation = 8.dp, tonalElevation = 2.dp) {
                    Column(Modifier.width(230.dp).padding(6.dp)) {
                        if (item.kind == "math") MenuRow(Icons.Rounded.Functions, "Maths actions") { itemMenu = null; vm.openItem(page, item) }
                        MenuRow(Icons.Rounded.TextFields, "Next font") {
                            val all = com.lungan.noteapp.typeset.FontCatalog.all
                            val next = all[(all.indexOfFirst { it.key == item.font } + 1) % all.size]
                            view.updateItem(page, item.copy(font = next.key)); itemMenu = null
                        }
                        MenuRow(Icons.Rounded.ZoomIn, "Larger") { view.updateItem(page, item.copy(size = item.size * 1.15f)); itemMenu = null }
                        MenuRow(Icons.Rounded.ZoomOut, "Smaller") { view.updateItem(page, item.copy(size = item.size / 1.15f)); itemMenu = null }
                        MenuRow(Icons.Rounded.Delete, "Delete") { view.removeItem(page, item.id); itemMenu = null }
                    }
                }
            }
        }

        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }

    if (renaming) {
        var t by remember { mutableStateOf(note?.title ?: "") }
        AlertDialog(onDismissRequest = { renaming = false }, title = { Text("Rename note") },
            text = { OutlinedTextField(t, { t = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.rename(t.ifBlank { "Untitled" }); renaming = false }) { Text("Save") } })
    }

    session?.let { s ->
        ModalBottomSheet(onDismissRequest = { vm.closeSession() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            MathSheet(s, settings.mathFont, vm, onOpenLab = { onOpenLab(it) })
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(12.dp)); Text(label)
    }
}

@Composable
private fun Toolbar(tool: Tool, onTool: (Tool) -> Unit, color: Color, onPen: () -> Unit, canUndo: Boolean, canRedo: Boolean, undo: () -> Unit, redo: () -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), tonalElevation = 3.dp, shadowElevation = 6.dp) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = undo, enabled = canUndo) { Icon(Icons.AutoMirrored.Rounded.Undo, "Undo") }
            IconButton(onClick = redo, enabled = canRedo) { Icon(Icons.AutoMirrored.Rounded.Redo, "Redo") }
            VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp))
            val tools = listOf(
                Tool.PEN to Icons.Rounded.Edit, Tool.PENCIL to Icons.Rounded.Create, Tool.HIGHLIGHTER to Icons.Rounded.BorderColor,
                Tool.ERASER to Icons.Rounded.CleaningServices, Tool.LASSO to Icons.Rounded.Gesture, Tool.SHAPE to Icons.Rounded.Category
            )
            for ((t, icon) in tools) {
                val on = t == tool
                IconButton(onClick = { if (on && t != Tool.ERASER && t != Tool.LASSO) onPen() else onTool(t) },
                    colors = IconButtonDefaults.iconButtonColors(containerColor = if (on) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)) {
                    Icon(icon, t.name.lowercase(), tint = if (on && t in setOf(Tool.PEN, Tool.PENCIL, Tool.HIGHLIGHTER)) color else LocalContentColor.current)
                }
            }
            Box(Modifier.padding(horizontal = 8.dp).size(26.dp).clip(CircleShape).background(color).border(2.dp, MaterialTheme.colorScheme.surface, CircleShape).clickable(onClick = onPen))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PenPanel(color: Color, onColor: (Color) -> Unit, width: Float, onWidth: (Float) -> Unit, tool: Tool, onClose: () -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), tonalElevation = 3.dp, shadowElevation = 8.dp) {
        Column(Modifier.width(360.dp).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Pen", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (c in PenColors) Box(Modifier.size(36.dp).clip(CircleShape).background(c)
                    .border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.primary, CircleShape).clickable { onColor(c) })
            }
            Text("Thickness", style = MaterialTheme.typography.labelLarge)
            Slider(width, onWidth, valueRange = 1.5f..30f)
            // live preview of the stroke weight
            Box(Modifier.fillMaxWidth().height(36.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxWidth(0.8f).height((width / 2).coerceIn(1f, 14f).dp).clip(RoundedCornerShape(50)).background(if (tool == Tool.HIGHLIGHTER) color.copy(alpha = 0.4f) else color))
            }
            TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text("Done") }
        }
    }
}

@Composable
private fun SelectionMenu(onMath: () -> Unit, onText: () -> Unit, onDelete: () -> Unit, onDuplicate: () -> Unit, onColor: (Color) -> Unit, hasInk: Boolean) {
    var colors by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(18.dp), shadowElevation = 10.dp, tonalElevation = 2.dp) {
        Row(Modifier.padding(4.dp).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            if (hasInk) {
                TextButton(onClick = onMath) { Icon(Icons.Rounded.Functions, null); Spacer(Modifier.width(6.dp)); Text("Read maths") }
                TextButton(onClick = onText) { Icon(Icons.Rounded.AutoFixHigh, null); Spacer(Modifier.width(6.dp)); Text("Write neatly") }
            }
            IconButton(onClick = { colors = !colors }) { Icon(Icons.Rounded.Palette, "Colour") }
            if (colors) for (c in PenColors.take(5)) Box(Modifier.padding(2.dp).size(24.dp).clip(CircleShape).background(c).clickable { onColor(c) })
            IconButton(onClick = onDuplicate) { Icon(Icons.Rounded.ContentCopy, "Duplicate") }
            IconButton(onClick = onDelete) { Icon(Icons.Rounded.Delete, "Delete", tint = Terracotta) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MathSheet(s: MathSession, font: String, vm: EditorViewModel, onOpenLab: (String) -> Unit) {
    val clip = LocalClipboardManager.current
    var editing by remember(s.recognition) { mutableStateOf(false) }
    var correcting by remember { mutableStateOf<Int?>(null) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Your maths", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            if (s.running) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        }
        if (s.lines.isNotEmpty()) {
            Surface(shape = RoundedCornerShape(18.dp), color = Color(0xFFFFFDF8), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(16.dp)) { MathText(s.lines, sizeSp = 36f, font = font, color = Color(0xFF1D2B44)) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.recognition?.glyphs?.isNotEmpty() == true) FilledTonalButton(onClick = { vm.replaceInkWithNeat() }) { Icon(Icons.Rounded.AutoFixHigh, null); Spacer(Modifier.width(6.dp)); Text("Replace ink with neat version") }
            OutlinedButton(onClick = { editing = !editing }) { Text(if (editing) "Done editing" else "Edit as text") }
            OutlinedButton(onClick = { clip.setText(AnnotatedString(s.lines.joinToString(" \\\\ ") { it.toLatex() })) }) { Text("Copy LaTeX") }
            OutlinedButton(onClick = { onOpenLab(s.lines.joinToString("\n") { it.toPlain() }) }) { Text("Open in Math Lab") }
        }
        if (editing) {
            var t by remember(s.recognition) { mutableStateOf(s.lines.joinToString("\n") { it.toPlain() }) }
            OutlinedTextField(t, { t = it; vm.editSource(it) }, modifier = Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                label = { Text("Typed form: x^2, sqrt(2), int_0^1 x dx, [[1,2],[3,4]]") })
        }
        // symbol-by-symbol correction: tap one to fix it; the app learns your handwriting from it
        s.recognition?.glyphs?.takeIf { it.isNotEmpty() }?.let { glyphs ->
            Text("Tap a symbol that was misread", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                glyphs.withIndex().sortedBy { it.value.box.left }.forEach { (i, gl) ->
                    val low = gl.confidence < 0.45f
                    AssistChip(onClick = { correcting = i }, label = { Text(gl.label, style = MaterialTheme.typography.titleMedium) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = if (low) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent))
                }
            }
        }
        s.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (s.actions.isNotEmpty()) ActionPanel(s.actions) { a, p -> vm.run(a, p) }
        s.result?.let { ResultCard(it, font) { node -> vm.insertOnPage(node) } }
    }
    correcting?.let { i ->
        val gl = s.recognition?.glyphs?.getOrNull(i)
        if (gl != null) {
            var custom by remember { mutableStateOf("") }
            AlertDialog(onDismissRequest = { correcting = null }, title = { Text("What is this symbol?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val opts = (gl.candidates.map { it.label } + listOf("x", "y", "1", "7", "2", "z", "+", "×", "−", "=", "(", ")", "√", "∫", "π")).distinct().take(18)
                            for (o in opts) SuggestionChip(onClick = { vm.correctGlyph(i, o); correcting = null }, label = { Text(o, style = MaterialTheme.typography.titleMedium) })
                        }
                        OutlinedTextField(custom, { custom = it.take(3) }, label = { Text("Or type it") }, singleLine = true)
                    }
                },
                confirmButton = { TextButton(onClick = { if (custom.isNotBlank()) vm.correctGlyph(i, custom.trim()); correcting = null }) { Text("Use") } },
                dismissButton = { TextButton(onClick = { correcting = null }) { Text("Cancel") } })
        }
    }
}

/** Every page to an A4 PDF, shared through the system share sheet. */
private fun exportPdf(ctx: android.content.Context, view: InkCanvasView, title: String) {
    val doc = PdfDocument()
    val w = 595; val h = (w * PAGE_H / PAGE_W).toInt()
    for (i in view.pages.indices) {
        val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, i + 1).create())
        val bmp = view.renderPage(i, w * 2)
        page.canvas.drawBitmap(bmp, null, android.graphics.Rect(0, 0, w, h), null)
        doc.finishPage(page); bmp.recycle()
    }
    val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
    val f = File(dir, title.replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "Note" } + ".pdf")
    f.outputStream().use { doc.writeTo(it) }
    doc.close()
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"; putExtra(Intent.EXTRA_STREAM, uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }, "Share PDF"))
}
