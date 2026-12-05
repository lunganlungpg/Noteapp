package com.lungan.noteapp.ui.lab

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lungan.noteapp.NoteApp
import com.lungan.noteapp.math.*
import com.lungan.noteapp.pen.AppSettings
import com.lungan.noteapp.ai.Expressions
import com.lungan.noteapp.ai.InkImage
import com.lungan.noteapp.ai.MathAi
import com.lungan.noteapp.ai.Part
import com.lungan.noteapp.ai.Pt
import com.lungan.noteapp.ui.math.ActionPanel
import com.lungan.noteapp.ui.math.GraphView
import com.lungan.noteapp.ui.math.MathText
import com.lungan.noteapp.ui.math.ResultCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MathLabScreen(initial: String, onBack: () -> Unit) {
    val settings by NoteApp.instance.settings.settings.collectAsStateWithLifecycle(AppSettings())
    var tab by remember { mutableIntStateOf(0) }
    Scaffold(topBar = {
        TopAppBar(title = { Text("Math Lab", style = MaterialTheme.typography.headlineMedium) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            val tabs = listOf("Calculate" to Icons.Rounded.Functions, "Matrices" to Icons.Rounded.GridOn, "Statistics" to Icons.Rounded.BarChart, "Graph" to Icons.Rounded.ShowChart)
            PrimaryTabRow(selectedTabIndex = tab) {
                tabs.forEachIndexed { i, (t, ic) -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }, icon = { Icon(ic, null) }) }
            }
            when (tab) {
                0 -> CalculateTab(initial, settings.mathFont)
                1 -> MatrixTab(settings.mathFont)
                2 -> StatsTab(settings.mathFont)
                else -> GraphTab()
            }
        }
    }
}

private val KEYS = listOf("^", "√", "π", "( )", "[[ ]]", "∫", "Σ", "d/dx", "lim", "=", "≤", "≥", "±", "sin", "cos", "ln", "e", "!", "|x|")

private fun insertKey(v: TextFieldValue, k: String): TextFieldValue {
    val (ins, back) = when (k) {
        "^" -> "^()" to 1; "√" -> "sqrt()" to 1; "( )" -> "()" to 1; "[[ ]]" -> "[[1,2],[3,4]]" to 0
        "∫" -> "int_0^1  dx" to 3; "Σ" -> "sum_{n=1}^{10} " to 0; "d/dx" -> "d/dx " to 0; "lim" -> "lim_{x->0} " to 0
        "sin", "cos", "ln" -> "$k()" to 1; "|x|" -> "||" to 1; "π" -> "pi" to 0
        else -> k to 0
    }
    val t = v.text.substring(0, v.selection.start) + ins + v.text.substring(v.selection.end)
    val pos = v.selection.start + ins.length - back
    return TextFieldValue(t, TextRange(pos))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalculateTab(initial: String, font: String) {
    var input by remember { mutableStateOf(TextFieldValue(initial.ifBlank { "x^2 + 3x - 4 = 0" })) }
    val parsed = remember(input.text) { runCatching { TextParser.parse(input.text) }.getOrNull() }
    val stmt = remember(parsed) { parsed?.let { runCatching { Semantics.statement(it) } } }
    val actions = remember(stmt) { stmt?.getOrNull()?.let { runCatching { MathActions.suggest(it) }.getOrDefault(emptyList()) } ?: emptyList() }
    var results by remember { mutableStateOf<List<MathResult>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    var pad by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth(), textStyle = MaterialTheme.typography.titleLarge.copy(fontFamily = FontFamily.Monospace),
            label = { Text("Type maths (or LaTeX). Several lines = a system or data groups") },
            trailingIcon = { IconButton(onClick = { pad = !pad }) { Icon(Icons.Rounded.Draw, "Write by hand") } })
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (k in KEYS) OutlinedButton(onClick = { input = insertKey(input, k) }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(k) }
        }
        if (pad) HandwritingPad(onRecognised = { input = TextFieldValue(it, TextRange(it.length)); pad = false })
        parsed?.let {
            Surface(shape = RoundedCornerShape(18.dp), color = Color(0xFFFFFDF8), border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(16.dp)) { MathText(it, sizeSp = 38f, font = font, color = Color(0xFF1D2B44)) }
            }
        }
        stmt?.exceptionOrNull()?.let { Text(it.message ?: "Can't read that yet", color = MaterialTheme.colorScheme.error) }
        if (actions.isNotEmpty()) ActionPanel(actions) { a, p ->
            val s = stmt?.getOrNull() ?: return@ActionPanel
            scope.launch {
                val r = withContext(Dispatchers.Default) { runCatching { MathActions.run(s, a.id, p) } }
                r.onSuccess { results = listOf(it) + results.take(9); error = null }.onFailure { error = it.message }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        for (r in results) ResultCard(r, font, null)
        ExamplesCard { input = TextFieldValue(it, TextRange(it.length)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExamplesCard(onPick: (String) -> Unit) {
    val ex = listOf("x^2 - 2x - 1 = 0", "x^3 - 6x^2 + 11x - 6 = 0", "x^2 >= 9", "2x + y = 7\nx - y = -1", "sin(x)^2 + cos(x)^2", "d/dx x^3 sin(x)",
        "x e^(2x)", "int_0^pi sin(x) dx", "lim_{x->0} (1 - cos x)/x^2", "sum_{n=1}^{inf} 1/n^2", "[[2,1],[1,3]]", "12.1, 14.3, 11.8, 15.2, 13.9", "4,5,6,5\n7,8,9,8\n5,5,6,7")
    Card { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Try one", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (e in ex) SuggestionChip(onClick = { onPick(e) }, label = { Text(e.replace("\n", "  ;  "), fontFamily = FontFamily.Monospace) })
        }
    } }
}

/** A small writing pad: write an expression, get it as typed maths. */
@Composable
fun HandwritingPad(onRecognised: (String) -> Unit) {
    val strokes = remember { mutableStateListOf<List<Offset>>() }
    var current by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var preview by remember { mutableStateOf<List<MNode>>(emptyList()) }
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    var plain by remember { mutableStateOf("") }
    /** Gemini reads the pad (on request, to save the free quota). */
    fun recognise() = scope.launch {
        if (strokes.isEmpty()) return@launch
        status = "Gemini is reading…"
        val app = NoteApp.instance
        val r = withContext(Dispatchers.IO) {
            runCatching {
                var t = 0L
                val rs = strokes.map { s -> s.map { Pt(it.x, it.y, 8 * (t++)) } }
                val png = InkImage.crop(rs, Expressions.referenceHeight(rs))
                app.gemini.generate(listOf(Part.Png(png)), MathAi.TRANSCRIBE_SYSTEM)["text"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content } ?: ""
            }
        }
        r.onSuccess { text -> plain = text.trim(); preview = runCatching { TextParser.parse(plain) }.getOrDefault(emptyList()); status = null }
            .onFailure { status = it.message ?: "Gemini could not be reached" }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xFFFFFDF8))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp))
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent().changes.firstOrNull { it.pressed } ?: continue
                        val pts = arrayListOf(down.position)
                        current = pts.toList()
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull() ?: break
                            if (!ch.pressed) break
                            pts.add(ch.position); current = pts.toList(); ch.consume()
                        }
                        strokes.add(pts.toList()); current = emptyList()
                    }
                }
            }) {
            val ink = Color(0xFF1D2B44)
            for (s in strokes + listOf(current)) {
                if (s.size < 2) continue
                val p = Path(); p.moveTo(s[0].x, s[0].y); for (q in s.drop(1)) p.lineTo(q.x, q.y)
                drawPath(p, ink, style = Stroke(width = 5f, cap = StrokeCap.Round))
            }
        }
        if (preview.isNotEmpty()) MathText(preview, sizeSp = 30f)
        status?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { strokes.clear(); preview = emptyList(); plain = "" }) { Text("Clear") }
            OutlinedButton(onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.size - 1) }) { Text("Undo stroke") }
            FilledTonalButton(onClick = { recognise() }, enabled = strokes.isNotEmpty()) { Text("Read with Gemini") }
            Button(onClick = { onRecognised(plain) }, enabled = plain.isNotBlank()) { Text("Use this") }
        }
    }
}

// ---- matrices ---------------------------------------------------------------------------

@Composable
private fun MatrixEditor(name: String, cells: SnapshotStateList<SnapshotStateList<String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.width(36.dp))
            Text("${cells.size} × ${cells.firstOrNull()?.size ?: 0}", modifier = Modifier.weight(1f))
            TextButton(onClick = { if (cells.size > 1) cells.removeAt(cells.size - 1) }) { Text("− row") }
            TextButton(onClick = { if (cells.size < 6) cells.add(mutableStateListOf<String>().apply { repeat(cells[0].size) { add("0") } }) }) { Text("+ row") }
            TextButton(onClick = { if (cells[0].size > 1) cells.forEach { it.removeAt(it.size - 1) } }) { Text("− col") }
            TextButton(onClick = { if (cells[0].size < 6) cells.forEach { it.add("0") } }) { Text("+ col") }
        }
        for (r in cells.indices) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in cells[r].indices) OutlinedTextField(cells[r][c], { cells[r][c] = it }, Modifier.width(78.dp), singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace))
        }
    }
}

private fun grid(rows: List<List<Int>>) = mutableStateListOf<SnapshotStateList<String>>().apply { rows.forEach { r -> add(mutableStateListOf<String>().apply { r.forEach { add(it.toString()) } }) } }

private fun toMatrix(c: List<List<String>>): Matrix = Matrix.of(c.map { r -> r.map { s -> runCatching { Eval.num(Semantics.expr(TextParser.parseOne(s.ifBlank { "0" }))) }.getOrElse { throw MathError("“$s” is not a number") } } })

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatrixTab(font: String) {
    val a = remember { grid(listOf(listOf(4, 1, 2), listOf(1, 3, 0), listOf(2, 0, 5))) }
    val b = remember { grid(listOf(listOf(1), listOf(2), listOf(3))) }
    var result by remember { mutableStateOf<MathResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun run(f: () -> MathResult) { runCatching(f).onSuccess { result = it; error = null }.onFailure { error = it.message } }
    fun single(id: String) = run { MathActions.run(Statement.Single(toMatrix(a).toExpr()), id, mapOf("n" to "2")) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        MatrixEditor("A", a)
        MatrixEditor("B", b)
        Text("On A", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((id, l) in listOf("det" to "det A", "inv" to "A⁻¹", "transpose" to "Aᵀ", "rank" to "rank", "rref" to "RREF", "trace" to "trace", "eigen" to "eigenvalues", "charpoly" to "char. polynomial", "power" to "A²"))
                AssistChip(onClick = { single(id) }, label = { Text(l) })
        }
        Text("With B", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(onClick = { run { MathResult("A + B", Typeset.matrix(toMatrix(a) + toMatrix(b))) } }, label = { Text("A + B") })
            AssistChip(onClick = { run { MathResult("A − B", Typeset.matrix(toMatrix(a) - toMatrix(b))) } }, label = { Text("A − B") })
            AssistChip(onClick = { run { MathResult("A · B", Typeset.matrix(toMatrix(a) * toMatrix(b))) } }, label = { Text("A · B") })
            AssistChip(onClick = { run { MathResult("B · A", Typeset.matrix(toMatrix(b) * toMatrix(a))) } }, label = { Text("B · A") })
            AssistChip(onClick = {
                run {
                    val m = toMatrix(a); val v = toMatrix(b)
                    if (v.cols != 1 || v.rows != m.rows) throw MathError("For A·x = b, B must be a column with ${m.rows} rows")
                    val x = m.solveLeastSquaresOrExact(DoubleArray(v.rows) { v[it, 0] })
                    MathResult("Solve A·x = B", Typeset.row(MNode.id("x"), MNode.op("="), MNode.Matrix(x.map { listOf(Typeset.number(Format.snap(it))) }, '(')),
                        note = if (m.isSquare && m.det() != 0.0) "Unique solution" else "Least-squares solution (A is not invertible)")
                }
            }, label = { Text("Solve A·x = B") })
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let { ResultCard(it, font, null) }
    }
}

// ---- statistics ---------------------------------------------------------------------------

private data class Test(val id: String, val label: String, val needs: String)

private val TESTS = listOf(
    Test("describe", "Describe", "one or more groups"),
    Test("t1", "One-sample t", "group 1; μ₀"),
    Test("z1", "One-sample z", "group 1; μ₀ and σ"),
    Test("welch", "Welch t (two groups)", "groups 1 and 2"),
    Test("pooled", "Pooled t (two groups)", "groups 1 and 2"),
    Test("paired", "Paired t", "groups 1 and 2, same length"),
    Test("anova1", "One-way ANOVA", "two or more groups"),
    Test("anova2", "Two-way ANOVA", "rows = factor A levels, values = factor B levels"),
    Test("chiind", "χ² independence", "rows of a contingency table"),
    Test("gof", "χ² goodness of fit", "group 1 = counts"),
    Test("regress", "Linear regression", "group 1 = x, group 2 = y")
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatsTab(font: String) {
    val groups = remember { mutableStateListOf("12.1, 14.3, 11.8, 15.2, 13.9, 12.7, 14.8, 13.1", "10.9, 12.2, 11.5, 10.1, 12.8, 11.0, 11.9", "14.0, 15.5, 13.8, 16.1, 15.0, 14.6") }
    var test by remember { mutableStateOf(TESTS[6]) }
    var mu by remember { mutableStateOf("13") }
    var sigma by remember { mutableStateOf("1.2") }
    var alpha by remember { mutableStateOf("0.05") }
    var result by remember { mutableStateOf<MathResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun parse(s: String) = s.split(Regex("[,;\\s]+")).filter { it.isNotBlank() }.map { it.toDoubleOrNull() ?: throw MathError("“$it” is not a number") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Data (one group per line; separate values with commas or spaces)", style = MaterialTheme.typography.titleMedium)
        groups.forEachIndexed { i, g ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(g, { groups[i] = it }, Modifier.weight(1f), label = { Text("Group ${i + 1}") }, textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace))
                IconButton(onClick = { if (groups.size > 1) groups.removeAt(i) }) { Icon(Icons.Rounded.Close, "Remove group") }
            }
        }
        TextButton(onClick = { if (groups.size < 8) groups.add("") }) { Icon(Icons.Rounded.Add, null); Text("Add group") }
        Text("Test", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (t in TESTS) FilterChip(test == t, { test = t }, { Text(t.label) })
        }
        Text("Uses: ${test.needs}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (test.id in setOf("t1", "z1")) OutlinedTextField(mu, { mu = it }, Modifier.width(120.dp), label = { Text("μ₀") }, singleLine = true)
            if (test.id == "z1") OutlinedTextField(sigma, { sigma = it }, Modifier.width(120.dp), label = { Text("σ") }, singleLine = true)
            OutlinedTextField(alpha, { alpha = it }, Modifier.width(120.dp), label = { Text("α") }, singleLine = true)
        }
        Button(onClick = {
            runCatching {
                val data = groups.filter { it.isNotBlank() }.map { parse(it) }
                val stmt = if (data.size == 1) Statement.DataList(data[0]) else Statement.DataSets(data)
                MathActions.run(stmt, test.id, mapOf("mu" to mu, "sigma" to sigma, "alpha" to alpha))
            }.onSuccess { result = it; error = null }.onFailure { error = it.message }
        }) { Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Run ${test.label}") }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        result?.let { ResultCard(it, font, null) }
    }
}

// ---- graph ----------------------------------------------------------------------------------

@Composable
private fun GraphTab() {
    val fns = remember { mutableStateListOf("sin(x)", "x^2/4 - 1") }
    val exprs = fns.mapNotNull { f -> runCatching { Semantics.expr(TextParser.parseOne(f)) }.getOrNull() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        fns.forEachIndexed { i, f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(f, { fns[i] = it }, Modifier.weight(1f), label = { Text("y${i + 1} =") }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace))
                IconButton(onClick = { fns.removeAt(i) }) { Icon(Icons.Rounded.Close, "Remove") }
            }
        }
        TextButton(onClick = { if (fns.size < 4) fns.add("") }) { Icon(Icons.Rounded.Add, null); Text("Add function") }
        GraphView(PlotSpec(exprs, "x"))
    }
}
