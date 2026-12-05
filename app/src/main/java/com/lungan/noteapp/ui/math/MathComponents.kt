package com.lungan.noteapp.ui.math

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lungan.noteapp.NoteApp
import com.lungan.noteapp.math.Eval
import com.lungan.noteapp.math.Format
import com.lungan.noteapp.math.MNode
import com.lungan.noteapp.math.MathAction
import com.lungan.noteapp.math.MathResult
import com.lungan.noteapp.math.PlotSpec
import com.lungan.noteapp.ui.theme.Terracotta
import kotlin.math.*

/** Draws maths in the chosen handwriting font. */
@Composable
fun MathText(lines: List<MNode>, modifier: Modifier = Modifier, sizeSp: Float = 30f, font: String = "caveat", color: Color = MaterialTheme.colorScheme.onSurface) {
    val painter = NoteApp.instance.painter
    val px = with(LocalDensity.current) { sizeSp.sp.toPx() }
    val laid = remember(lines, px, font) { runCatching { painter.layoutLines(lines, px, font) }.getOrNull() } ?: return
    val d = LocalDensity.current
    val pad = with(d) { 4.dp.toPx() }
    Canvas(modifier.size(with(d) { (laid.width + 2 * pad).toDp() }, with(d) { (laid.height + 2 * pad).toDp() })) {
        drawIntoCanvas { painter.draw(it.nativeCanvas, laid, pad, pad + laid.ascent, color.toArgb(), font) }
    }
}

@Composable
fun MathText(node: MNode, modifier: Modifier = Modifier, sizeSp: Float = 30f, font: String = "caveat", color: Color = MaterialTheme.colorScheme.onSurface) =
    MathText(listOf(node), modifier, sizeSp, font, color)

/** Horizontally scrollable formula, for long results. */
@Composable
fun MathLine(node: MNode, sizeSp: Float = 30f, font: String = "caveat", color: Color = MaterialTheme.colorScheme.onSurface) {
    Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) { MathText(node, sizeSp = sizeSp, font = font, color = color) }
}

private val PLOT_COLORS = listOf(Color(0xFF2F6FDB), Color(0xFFC8553D), Color(0xFF2E8B57), Color(0xFF8E44AD))

/** Interactive graph: drag to pan, pinch to zoom, tap to read coordinates. */
@Composable
fun GraphView(spec: PlotSpec, modifier: Modifier = Modifier) {
    var cx by remember(spec) { mutableFloatStateOf(spec.points.map { it.first }.average().toFloat().takeIf { !it.isNaN() } ?: 0f) }
    var cy by remember(spec) { mutableFloatStateOf(spec.points.map { it.second }.average().toFloat().takeIf { !it.isNaN() } ?: 0f) }
    var span by remember(spec) { mutableFloatStateOf(if (spec.points.isNotEmpty()) ((spec.points.maxOf { it.first } - spec.points.minOf { it.first }) * 1.6f).toFloat().coerceAtLeast(2f) else 20f) }
    var probe by remember(spec) { mutableStateOf<Offset?>(null) }
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisColor = MaterialTheme.colorScheme.onSurfaceVariant
    val text = MaterialTheme.colorScheme.onSurfaceVariant.toArgb()
    val probeText = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(260.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFFFFFDF8))
            .pointerInput(spec) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val k = span / size.width
                    cx -= pan.x * k; cy += pan.y * k
                    span = (span / zoom).coerceIn(1e-3f, 1e6f)
                }
            }
            .pointerInput(spec) { detectTapGestures { probe = it } }
        ) {
            val w = size.width; val h = size.height
            val k = span / w
            val x0 = cx - w / 2 * k; val y0 = cy - h / 2 * k
            fun sx(x: Float) = (x - x0) / k
            fun sy(y: Float) = h - (y - y0) / k
            // grid at 1-2-5 steps
            val raw = span / 8
            val mag = 10f.pow(floor(log10(raw)))
            val step = listOf(1f, 2f, 5f, 10f).map { it * mag }.first { it >= raw }
            var gx = floor(x0 / step) * step
            probeText.color = text; probeText.textSize = 11.sp.toPx()
            while (gx < x0 + span) {
                drawLine(gridColor, Offset(sx(gx), 0f), Offset(sx(gx), h), 1f)
                drawIntoCanvas { it.nativeCanvas.drawText(Format.num(gx.toDouble()), sx(gx) + 3, (sy(0f).coerceIn(14f, h - 4f)), probeText) }
                gx += step
            }
            var gy = floor(y0 / step) * step
            while (gy < y0 + h * k) {
                drawLine(gridColor, Offset(0f, sy(gy)), Offset(w, sy(gy)), 1f)
                if (abs(gy) > step / 2) drawIntoCanvas { it.nativeCanvas.drawText(Format.num(gy.toDouble()), (sx(0f).coerceIn(2f, w - 40f)) + 3, sy(gy) - 3, probeText) }
                gy += step
            }
            drawLine(axisColor, Offset(sx(0f), 0f), Offset(sx(0f), h), 2f)
            drawLine(axisColor, Offset(0f, sy(0f)), Offset(w, sy(0f)), 2f)
            for ((i, f) in spec.functions.withIndex()) {
                val path = Path(); var pen = false
                val n = 600
                for (j in 0..n) {
                    val x = x0 + span * j / n
                    val y = runCatching { Eval.num(f, mapOf(spec.variable to x.toDouble())) }.getOrDefault(Double.NaN)
                    val py = if (y.isFinite()) sy(y.toFloat()) else Float.NaN
                    if (py.isNaN() || py < -h || py > 2 * h) { pen = false; continue }
                    if (pen) path.lineTo(sx(x), py) else path.moveTo(sx(x), py)
                    pen = true
                }
                drawPath(path, PLOT_COLORS[i % PLOT_COLORS.size], style = Stroke(width = 3.dp.toPx()))
            }
            for ((px, py) in spec.points) drawCircle(Terracotta, 5.dp.toPx(), Offset(sx(px.toFloat()), sy(py.toFloat())))
            probe?.let { p ->
                val x = x0 + p.x * k
                drawLine(axisColor, Offset(p.x, 0f), Offset(p.x, h), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
                val ys = spec.functions.mapNotNull { f -> runCatching { Eval.num(f, mapOf(spec.variable to x.toDouble())) }.getOrNull()?.takeIf { it.isFinite() } }
                ys.forEachIndexed { i, y -> drawCircle(PLOT_COLORS[i % PLOT_COLORS.size], 5.dp.toPx(), Offset(p.x, sy(y.toFloat()))) }
                val label = "x = ${Format.num(x.toDouble())}" + ys.joinToString("") { "   y = ${Format.num(it)}" }
                probeText.textSize = 13.sp.toPx()
                drawIntoCanvas { it.nativeCanvas.drawText(label, 12f, 22.sp.toPx(), probeText) }
            }
        }
        Text("Drag to move, pinch to zoom, tap to read values", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    }
}

/** A computed answer with its working, ready to insert on the page. */
@Composable
fun ResultCard(r: MathResult, font: String, onInsert: ((MNode) -> Unit)?) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh), shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (onInsert != null && r.answer != null) FilledTonalButton(onClick = { onInsert(r.answer) }) { Text("Write on page") }
            }
            r.answer?.let { MathLine(it, 34f, font) }
            for (e in r.extra) MathLine(e, 28f, font)
            r.note?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (r.steps.isNotEmpty()) {
                HorizontalDivider()
                Text("Working", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                r.steps.forEachIndexed { i, s ->
                    Text("${i + 1}. ${s.caption}", style = MaterialTheme.typography.bodyMedium)
                    s.math?.let { MathLine(it, 26f, font) }
                }
            }
            if (r.rows.isNotEmpty()) {
                HorizontalDivider()
                Column(Modifier.fillMaxWidth()) {
                    for (row in r.rows) Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(row.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Text(row.value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Monospace)
                    }
                }
            }
            r.table?.let { t ->
                Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)).padding(8.dp)) {
                    t.forEachIndexed { i, row ->
                        Row {
                            row.forEachIndexed { j, cell ->
                                Text(cell, modifier = Modifier.width(if (j == 0) 150.dp else 88.dp).padding(4.dp), fontFamily = FontFamily.Monospace,
                                    fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
            r.plot?.let { GraphView(it) }
        }
    }
}

/** Action buttons grouped by subject; actions with parameters ask for them first. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActionPanel(actions: List<MathAction>, onRun: (MathAction, Map<String, String>) -> Unit) {
    var asking by remember { mutableStateOf<MathAction?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((group, list) in actions.groupBy { it.group }) {
            Text(group, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (a in list) AssistChip(onClick = { if (a.params.isEmpty()) onRun(a, emptyMap()) else asking = a }, label = { Text(a.label) })
            }
        }
    }
    asking?.let { a ->
        val values = remember(a) { mutableStateMapOf<String, String>().apply { a.params.forEach { put(it.key, it.default) } } }
        AlertDialog(onDismissRequest = { asking = null }, title = { Text(a.label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (p in a.params) OutlinedTextField(values[p.key] ?: "", { values[p.key] = it }, label = { Text(p.label) }, singleLine = true)
                }
            },
            confirmButton = { TextButton(onClick = { onRun(a, values.toMap()); asking = null }) { Text("Calculate") } },
            dismissButton = { TextButton(onClick = { asking = null }) { Text("Cancel") } })
    }
}
