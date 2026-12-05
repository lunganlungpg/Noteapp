package com.lungan.noteapp.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lungan.noteapp.NoteApp
import com.lungan.noteapp.recog.Pt
import com.lungan.noteapp.recog.Sample
import com.lungan.noteapp.recog.SymbolClassifier
import com.lungan.noteapp.ui.theme.Handwriting
import kotlinx.coroutines.delay

private val GROUPS = listOf(
    "Digits" to "0123456789".map { it.toString() },
    "Letters" to listOf("x", "y", "z", "a", "b", "c", "d", "e", "n", "t", "i", "k", "s"),
    "Operators" to listOf("+", "−", "×", "÷", "=", "<", ">", "≤", "≥", "±", "!", "/"),
    "Brackets and big symbols" to listOf("(", ")", "[", "]", "√", "∫", "Σ"),
    "Greek and constants" to listOf("π", "θ", "α", "λ", "∞", "Δ")
)

/**
 * Teach the recogniser your handwriting: write each symbol three times. Your samples
 * outweigh the built-in shapes, so symbols you write unusually are read correctly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalibrationScreen(onBack: () -> Unit) {
    val store = NoteApp.instance.calibration
    val samples by store.samples.collectAsStateWithLifecycle()
    var current by remember { mutableStateOf<String?>(null) }
    val total = GROUPS.sumOf { it.second.size }
    val done = GROUPS.flatMap { it.second }.count { l -> samples.count { it.label == l } >= 3 }
    Scaffold(topBar = {
        TopAppBar(title = { Text("Teach my handwriting", style = MaterialTheme.typography.headlineMedium) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            actions = { TextButton(onClick = { store.clear() }) { Text("Reset all") } })
    }) { pad ->
        Row(Modifier.fillMaxSize().padding(pad)) {
            LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                    Column {
                        Text("$done of $total symbols calibrated", style = MaterialTheme.typography.titleMedium)
                        LinearProgressIndicator(progress = { done / total.toFloat() }, Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        Text("Pick a symbol and write it three times, the way you normally do. Every correction you make in the maths sheet is learned too.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                for ((title, labels) in GROUPS) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) { Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary) }
                    items(labels) { l ->
                        val n = samples.count { it.label == l }
                        val sel = current == l
                        Surface(onClick = { current = l }, shape = RoundedCornerShape(16.dp),
                            color = if (sel) MaterialTheme.colorScheme.primaryContainer else if (n >= 3) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface,
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                            Column(Modifier.padding(8.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(l, fontFamily = Handwriting, fontSize = 34.sp)
                                Text(if (n >= 3) "✓ $n" else "$n / 3", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
            current?.let { label ->
                Column(Modifier.width(420.dp).fillMaxHeight().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Write  $label", style = MaterialTheme.typography.headlineMedium)
                    SamplePad(label) { strokes ->
                        store.add(Sample(label, strokes))
                        if (samples.count { it.label == label } + 1 >= 3) {
                            // move on to the next symbol that still needs samples
                            current = GROUPS.flatMap { it.second }.firstOrNull { l -> l != label && samples.count { it.label == l } < 3 }
                        }
                    }
                    TextButton(onClick = { store.remove(label) }) { Text("Forget my samples of $label") }
                }
            }
        }
    }
}

@Composable
private fun SamplePad(label: String, onSample: (List<List<Pt>>) -> Unit) {
    val strokes = remember(label) { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var lastUp by remember { mutableLongStateOf(0L) }
    var guess by remember { mutableStateOf("") }
    var pressure by remember { mutableFloatStateOf(0f) }
    val samples = NoteApp.instance.calibration.samples.collectAsStateWithLifecycle()
    // a pause after writing finishes the sample
    LaunchedEffect(lastUp) {
        if (lastUp == 0L || strokes.isEmpty()) return@LaunchedEffect
        delay(900)
        var t = 0L
        val pts = strokes.map { s -> s.map { Pt(it.x, it.y, 8 * (t++)) } }
        val cls = SymbolClassifier(samples.value).classify(pts, 120f)
        guess = cls.firstOrNull()?.label ?: ""
        onSample(pts)
        strokes.clear()
    }
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(24.dp)).background(Color(0xFFFFFDF8))
        .border(2.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(24.dp))
        .pointerInput(label) {
            awaitPointerEventScope {
                while (true) {
                    val down = awaitPointerEvent().changes.firstOrNull { it.pressed } ?: continue
                    val pts = arrayListOf(down.position); current = pts.toList()
                    while (true) {
                        val ch = awaitPointerEvent().changes.firstOrNull() ?: break
                        if (!ch.pressed) break
                        pressure = ch.pressure
                        pts.add(ch.position); current = pts.toList(); ch.consume()
                    }
                    strokes.add(pts.toList()); current = emptyList(); lastUp = System.currentTimeMillis()
                }
            }
        }) {
        // guide lines like a handwriting exercise book
        val g = Color(0xFFE6DECF)
        drawLine(g, Offset(0f, size.height * 0.3f), Offset(size.width, size.height * 0.3f), 2f)
        drawLine(g, Offset(0f, size.height * 0.7f), Offset(size.width, size.height * 0.7f), 2f)
        for (s in strokes + listOf(current)) {
            if (s.size < 2) continue
            val p = Path(); p.moveTo(s[0].x, s[0].y); for (q in s.drop(1)) p.lineTo(q.x, q.y)
            drawPath(p, Color(0xFF1D2B44), style = Stroke(width = 8f, cap = StrokeCap.Round))
        }
    }
    Text("Pen pressure: ${(pressure * 100).toInt()}%", color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (guess.isNotEmpty()) Text("Saved. Before this sample I would have read it as: $guess", color = MaterialTheme.colorScheme.onSurfaceVariant)
}
