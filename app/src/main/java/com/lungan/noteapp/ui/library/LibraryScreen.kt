package com.lungan.noteapp.ui.library

import android.app.Application
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lungan.noteapp.NoteApp
import com.lungan.noteapp.data.NoteEntity
import com.lungan.noteapp.data.NotebookEntity
import com.lungan.noteapp.ink.InkCodec
import com.lungan.noteapp.ink.PAGE_H
import com.lungan.noteapp.ink.PAGE_W
import com.lungan.noteapp.ink.Stroke as InkStroke
import com.lungan.noteapp.ui.theme.Calligraphy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

val COVERS = listOf("#1D2B44", "#C8553D", "#5B8C6E", "#8E6C4A", "#6C5B8C", "#2F6FDB", "#B8860B", "#37474F")

class LibraryViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as NoteApp).repo
    val notebooks = repo.notebooks().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recent = repo.recent(12).stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val query = MutableStateFlow("")
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val results = query.flatMapLatest { repo.search(it) }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun notes(id: Long) = repo.notes(id)
    fun count(id: Long) = repo.noteCount(id)

    fun createNotebook(name: String, color: String, paper: String) = viewModelScope.launch {
        repo.upsertNotebook(NotebookEntity(name = name, colorHex = color, paperStyle = paper))
    }

    fun deleteNotebook(n: NotebookEntity) = viewModelScope.launch { repo.deleteNotebook(n) }
    fun renameNotebook(n: NotebookEntity, name: String) = viewModelScope.launch { repo.upsertNotebook(n.copy(name = name)) }

    fun newNote(notebookId: Long?, open: (Long) -> Unit) = viewModelScope.launch {
        val nb = notebookId ?: notebooks.value.firstOrNull()?.id ?: repo.upsertNotebook(NotebookEntity(name = "Maths", colorHex = COVERS[0], paperStyle = "GRID"))
        val id = repo.upsertNote(NoteEntity(notebookId = nb, title = "Notes " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date())))
        open(id)
    }

    fun deleteNote(n: NoteEntity) = viewModelScope.launch { repo.deleteNote(n) }

    suspend fun firstPageStrokes(noteId: Long): List<InkStroke> = repo.listPages(noteId).minByOrNull { it.pageNumber }?.let { InkCodec.decodeStrokes(it.strokesJson) } ?: emptyList()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(onOpenNote: (Long) -> Unit, onOpenNotebook: (Long) -> Unit, onLab: () -> Unit, onCalibrate: () -> Unit, onSettings: () -> Unit) {
    val vm: LibraryViewModel = viewModel()
    val notebooks by vm.notebooks.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val q by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { vm.newNote(null, onOpenNote) }, icon = { Icon(Icons.Rounded.Edit, null) }, text = { Text("New note") },
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
        }
    ) { pad ->
        LazyVerticalGrid(GridCells.Adaptive(190.dp), Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(24.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Noteapp", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                        Text("Doodle maths. It reads, solves and rewrites it beautifully.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledTonalButton(onClick = onLab) { Icon(Icons.Rounded.Functions, null); Spacer(Modifier.width(6.dp)); Text("Math Lab") }
                    Spacer(Modifier.width(8.dp))
                    IconButton(onClick = onCalibrate) { Icon(Icons.Rounded.Draw, "Teach my handwriting") }
                    IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Settings") }
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(q, { vm.query.value = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search notes") },
                    leadingIcon = { Icon(Icons.Rounded.Search, null) }, singleLine = true, shape = RoundedCornerShape(28.dp))
            }
            if (q.isNotBlank()) {
                items(results, key = { "r${it.id}" }) { n -> NoteCard(n, vm, { onOpenNote(n.id) }, { vm.deleteNote(n) }) }
                return@LazyVerticalGrid
            }
            item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Notebooks") }
            items(notebooks, key = { "nb${it.id}" }) { nb -> NotebookCover(nb, vm, { onOpenNotebook(nb.id) }, { vm.deleteNotebook(nb) }) }
            item {
                Box(Modifier.aspectRatio(0.72f).clip(RoundedCornerShape(18.dp)).border(2.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp)).clickable { creating = true },
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) { Icon(Icons.Rounded.Add, null, Modifier.size(36.dp)); Text("New notebook") }
                }
            }
            if (recent.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Recent notes") }
                items(recent, key = { "n${it.id}" }) { n -> NoteCard(n, vm, { onOpenNote(n.id) }, { vm.deleteNote(n) }) }
            }
            item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(80.dp)) }
        }
    }
    if (creating) NewNotebookDialog({ creating = false }) { name, color, paper -> vm.createNotebook(name, color, paper); creating = false }
}

@Composable
fun SectionTitle(t: String) = Text(t, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.padding(top = 8.dp))

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NotebookCover(nb: NotebookEntity, vm: LibraryViewModel, onClick: () -> Unit, onDelete: () -> Unit) {
    val count by remember(nb.id) { vm.count(nb.id) }.collectAsStateWithLifecycle(0)
    var menu by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val c = runCatching { Color(android.graphics.Color.parseColor(nb.colorHex)) }.getOrDefault(MaterialTheme.colorScheme.primary)
    Box {
        Box(Modifier.aspectRatio(0.72f).clip(RoundedCornerShape(topStart = 6.dp, bottomStart = 6.dp, topEnd = 18.dp, bottomEnd = 18.dp))
            .background(Brush.linearGradient(listOf(c, c.copy(alpha = 0.82f))))
            .combinedClickable(onClick = onClick, onLongClick = { menu = true })) {
            Box(Modifier.fillMaxHeight().width(14.dp).background(Color.Black.copy(alpha = 0.18f)))
            Column(Modifier.align(Alignment.BottomStart).padding(start = 26.dp, end = 14.dp, bottom = 18.dp)) {
                Text(nb.name, fontFamily = Calligraphy, style = MaterialTheme.typography.headlineMedium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("$count notes · ${nb.paperStyle.lowercase()}", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text("Rename") }, { menu = false; renaming = true })
            DropdownMenuItem({ Text("Delete notebook") }, { menu = false; onDelete() })
        }
    }
    if (renaming) {
        var t by remember { mutableStateOf(nb.name) }
        AlertDialog(onDismissRequest = { renaming = false }, title = { Text("Rename notebook") }, text = { OutlinedTextField(t, { t = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.renameNotebook(nb, t); renaming = false }) { Text("Save") } })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NoteCard(n: NoteEntity, vm: LibraryViewModel, onClick: () -> Unit, onDelete: () -> Unit) {
    var strokes by remember(n.id, n.updatedAt) { mutableStateOf<List<InkStroke>>(emptyList()) }
    LaunchedEffect(n.id, n.updatedAt) { strokes = vm.firstPageStrokes(n.id) }
    var menu by remember { mutableStateOf(false) }
    Column {
        Box(Modifier.aspectRatio(PAGE_W / PAGE_H).clip(RoundedCornerShape(14.dp)).background(Color(0xFFFFFDF8))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
            .combinedClickable(onClick = onClick, onLongClick = { menu = true })) {
            Canvas(Modifier.fillMaxSize()) {
                val k = size.width / PAGE_W
                for (s in strokes) {
                    if (s.points.size < 2) continue
                    val p = Path(); p.moveTo(s.points[0].x * k, s.points[0].y * k)
                    for (q in s.points.drop(1)) p.lineTo(q.x * k, q.y * k)
                    drawPath(p, Color(s.colorArgb.toInt()), style = Stroke(width = (s.widthPx * k).coerceAtLeast(1f), cap = StrokeCap.Round))
                }
            }
            DropdownMenu(menu, { menu = false }) { DropdownMenuItem({ Text("Delete note") }, { menu = false; onDelete() }) }
        }
        Text(n.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(n.updatedAt)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewNotebookDialog(onDismiss: () -> Unit, onCreate: (String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(COVERS[0]) }
    var paper by remember { mutableStateOf("GRID") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("New notebook") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                Text("Cover", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (c in COVERS) Box(Modifier.size(34.dp).clip(CircleShape).background(Color(android.graphics.Color.parseColor(c)))
                        .border(if (c == color) 3.dp else 0.dp, MaterialTheme.colorScheme.secondary, CircleShape).clickable { color = c })
                }
                Text("Paper", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (p in listOf("GRID", "RULED", "DOTTED", "BLANK")) FilterChip(paper == p, { paper = p }, { Text(p.lowercase().replaceFirstChar { it.uppercase() }) })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(name.ifBlank { "Notebook" }, color, paper) }) { Text("Create") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotebookScreen(id: Long, onBack: () -> Unit, onOpenNote: (Long) -> Unit) {
    val vm: LibraryViewModel = viewModel()
    val notebooks by vm.notebooks.collectAsStateWithLifecycle()
    val nb = notebooks.firstOrNull { it.id == id }
    val notes by remember(id) { vm.notes(id) }.collectAsStateWithLifecycle(emptyList())
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(nb?.name ?: "", style = MaterialTheme.typography.headlineMedium) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } })
        },
        floatingActionButton = { ExtendedFloatingActionButton(onClick = { vm.newNote(id, onOpenNote) }, icon = { Icon(Icons.Rounded.Add, null) }, text = { Text("New note") }) }
    ) { pad ->
        if (notes.isEmpty()) Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
            Text("No notes yet. Tap New note and start doodling.", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else LazyVerticalGrid(GridCells.Adaptive(170.dp), Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(24.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            items(notes, key = { it.id }) { n -> NoteCard(n, vm, { onOpenNote(n.id) }, { vm.deleteNote(n) }) }
        }
    }
}
