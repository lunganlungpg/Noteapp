package com.lungan.noteapp.ui.editor

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lungan.noteapp.NoteApp
import com.lungan.noteapp.data.NoteEntity
import com.lungan.noteapp.data.PageEntity
import com.lungan.noteapp.ink.Ghost
import com.lungan.noteapp.ink.InkCanvasView
import com.lungan.noteapp.ink.InkCodec
import com.lungan.noteapp.ink.PageItem
import com.lungan.noteapp.ink.Stroke
import com.lungan.noteapp.math.Eval
import com.lungan.noteapp.math.Expr
import com.lungan.noteapp.math.MNode
import com.lungan.noteapp.math.MathAction
import com.lungan.noteapp.math.MathActions
import com.lungan.noteapp.math.MathError
import com.lungan.noteapp.math.MathResult
import com.lungan.noteapp.math.Semantics
import com.lungan.noteapp.math.Simplify
import com.lungan.noteapp.math.Statement
import com.lungan.noteapp.math.TextParser
import com.lungan.noteapp.math.Typeset
import com.lungan.noteapp.math.freeSymbols
import com.lungan.noteapp.math.toLatex
import com.lungan.noteapp.math.toPlain
import com.lungan.noteapp.pen.AppSettings
import com.lungan.noteapp.recog.Box
import com.lungan.noteapp.recog.Glyph
import com.lungan.noteapp.recog.MathRecognizer
import com.lungan.noteapp.recog.Pt
import com.lungan.noteapp.recog.RStroke
import com.lungan.noteapp.recog.Recognition
import com.lungan.noteapp.recog.Sample
import com.lungan.noteapp.recog.SymbolClassifier
import com.lungan.noteapp.typeset.Laid
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** The maths sheet: what was read from the ink, what can be done with it, and the last answer. */
data class MathSession(
    val page: Int,
    val strokeIds: Set<Long>,
    val recognition: Recognition? = null,
    val statement: Statement? = null,
    val error: String? = null,
    val actions: List<MathAction> = emptyList(),
    val result: MathResult? = null,
    val running: Boolean = false,
    val itemId: Long? = null
) {
    val lines: List<MNode> get() = recognition?.lines ?: emptyList()
}

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    private val g = app as NoteApp
    val settings: StateFlow<AppSettings> = g.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val note = MutableStateFlow<NoteEntity?>(null)
    val pages = MutableStateFlow<List<PageEntity>>(emptyList())
    val paper = MutableStateFlow("GRID")
    val session = MutableStateFlow<MathSession?>(null)
    val toast = MutableStateFlow<String?>(null)

    var view: InkCanvasView? = null
    private var saveJob: Job? = null

    /** Values written on the page as "a = 3", used when evaluating later lines (like Apple's Math Notes). */
    private val variables = HashMap<String, Double>()

    fun load(noteId: Long, onLoaded: (List<InkCanvasView.Page>) -> Unit) = viewModelScope.launch {
        val n = g.repo.noteOnce(noteId) ?: return@launch
        note.value = n
        paper.value = g.repo.notebook(n.notebookId)?.paperStyle ?: "GRID"
        val ps = g.repo.ensurePages(n).sortedBy { it.pageNumber }
        pages.value = ps
        val docs = withContext(Dispatchers.Default) {
            ps.map { p -> InkCanvasView.Page(InkCodec.decodeStrokes(p.strokesJson).map { s -> if (s.id == 0L) s.copy(id = nextLegacyId++) else s }, InkCodec.decodeItems(p.itemsJson)) }
        }
        onLoaded(docs)
        docs.forEachIndexed { i, d -> layoutItems(i, d.items) }
        if (settings.value.useMlKit) launch { runCatching { g.ink.prepare() } }
    }

    private var nextLegacyId = 1L

    fun rename(title: String) {
        val n = note.value ?: return
        note.value = n.copy(title = title)
        scheduleSave()
    }

    fun setPaper(p: String) = viewModelScope.launch {
        paper.value = p
        val n = note.value ?: return@launch
        g.repo.notebook(n.notebookId)?.let { g.repo.upsertNotebook(it.copy(paperStyle = p)) }
    }

    /** Lays out typeset items in their handwriting fonts and hands the boxes to the canvas. */
    fun layoutItems(page: Int, items: List<PageItem>) = viewModelScope.launch {
        val map = withContext(Dispatchers.Default) {
            items.associate { item ->
                item.id to runCatching {
                    if (item.kind == "text") g.painter.layoutText(item.source, item.size, item.font, 1400f)
                    else g.painter.layoutLines(TextParser.parse(item.source), item.size, item.font)
                }.getOrElse { g.painter.layoutText(item.source, item.size, item.font) }
            }
        }
        view?.setItemLayouts(page, map)
    }

    fun onPageChanged(page: Int) {
        val v = view ?: return
        layoutItems(page, v.pages[page].items)
        scheduleSave()
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch { delay(600); saveNow() }
    }

    suspend fun saveNow() {
        val n = note.value ?: return
        val v = view ?: return
        val existing = pages.value
        val docs = v.pages.toList()
        val entities = withContext(Dispatchers.Default) {
            docs.mapIndexed { i, d ->
                val base = existing.getOrNull(i) ?: PageEntity(noteId = n.id, pageNumber = i)
                base.copy(pageNumber = i, strokesJson = InkCodec.encodeStrokes(d.strokes), itemsJson = InkCodec.encodeItems(d.items))
            }
        }
        val preview = docs.flatMap { it.items }.joinToString("  ") { it.source }
        g.repo.savePages(n, entities, preview)
        pages.value = g.repo.listPages(n.id).sortedBy { it.pageNumber }
    }

    fun saveOnExit() = viewModelScope.launch { saveNow() }

    // ---- recognition -------------------------------------------------------------------

    private fun recognizer(): MathRecognizer {
        val ext = if (settings.value.useMlKit) g.ink.asSymbolOracle() else null
        return MathRecognizer(SymbolClassifier(g.calibration.samples.value, ext))
    }

    private fun toR(strokes: List<Stroke>): List<RStroke> = strokes.map { s -> s.points.map { Pt(it.x, it.y, it.t) } }

    /** Opens the maths sheet for a lasso selection (or any strokes). */
    fun openMath(page: Int, strokes: List<Stroke>) = viewModelScope.launch {
        session.value = MathSession(page, strokes.map { it.id }.toSet(), running = true)
        val rec = withContext(Dispatchers.Default) { recognizer().recognize(toR(strokes)) }
        setRecognition(page, strokes.map { it.id }.toSet(), rec)
    }

    /** Opens the sheet for an existing typeset item. */
    fun openItem(page: Int, item: PageItem) {
        val lines = runCatching { TextParser.parse(item.source) }.getOrDefault(emptyList())
        val rec = Recognition(lines, emptyList(), item.size, Box(item.x, item.y - item.size, item.x + 10, item.y))
        setRecognition(page, emptySet(), rec, item.id)
    }

    private fun setRecognition(page: Int, ids: Set<Long>, rec: Recognition, itemId: Long? = null) {
        val st = runCatching { Semantics.statement(rec.lines) }
        val stmt = st.getOrNull()?.let { substituteVariables(it) }
        session.value = MathSession(page, ids, rec, stmt, st.exceptionOrNull()?.message,
            stmt?.let { runCatching { MathActions.suggest(it) }.getOrDefault(emptyList()) } ?: emptyList(), null, false, itemId)
    }

    /** The user corrected a symbol: relabel it, learn from it, re-read the layout. */
    fun correctGlyph(index: Int, label: String) {
        val s = session.value ?: return
        val rec = s.recognition ?: return
        val glyph = rec.glyphs.getOrNull(index) ?: return
        g.calibration.add(Sample(label, glyph.strokes))
        val glyphs = rec.glyphs.toMutableList<Glyph>().also { it[index] = glyph.relabel(label) }
        val lines = recognizer().relayout(glyphs, rec.refHeight)
        setRecognition(s.page, s.strokeIds, rec.copy(lines = lines, glyphs = glyphs), s.itemId)
    }

    fun editSource(text: String) {
        val s = session.value ?: return
        val lines = runCatching { TextParser.parse(text) }.getOrElse { toast.value = it.message; return }
        val base = s.recognition ?: Recognition(lines, emptyList(), 40f, Box(0f, 0f, 0f, 0f))
        setRecognition(s.page, s.strokeIds, base.copy(lines = lines, glyphs = emptyList()), s.itemId)
    }

    fun run(action: MathAction, params: Map<String, String>) = viewModelScope.launch {
        val s = session.value ?: return@launch
        val stmt = s.statement ?: return@launch
        session.value = s.copy(running = true)
        val r = withContext(Dispatchers.Default) {
            runCatching { MathActions.run(stmt, action.id, params) }
        }
        session.value = session.value?.copy(running = false, result = r.getOrNull(), error = r.exceptionOrNull()?.let { (it as? MathError)?.message ?: "Could not compute: ${it.message}" })
    }

    fun closeSession() { session.value = null }

    /** Writes [node] onto the page in calligraphy, under the ink it came from. */
    fun insertOnPage(node: MNode, below: Boolean = true) {
        val s = session.value ?: return
        val v = view ?: return
        val rec = s.recognition
        val st = settings.value
        val size = ((rec?.refHeight ?: 40f) * 1.15f).coerceIn(32f, 90f)
        val box = rec?.box
        val x = box?.left ?: 120f
        val y = if (box != null) (if (below) box.bottom + size * 1.6f else box.bottom) else 200f
        v.addItem(s.page, PageItem(v.newId(), "math", node.toPlain(), node.toLatex(), x, y, size, font = st.mathFont))
    }

    /** Replaces the handwritten strokes with a neat typeset version: handwriting correction. */
    fun replaceInkWithNeat() {
        val s = session.value ?: return
        val v = view ?: return
        val rec = s.recognition ?: return
        if (rec.lines.isEmpty()) return
        val size = (rec.refHeight * 1.2f).coerceIn(28f, 110f)
        val source = rec.lines.joinToString("\n") { it.toPlain() }
        val latex = rec.lines.joinToString(" \\\\ ") { it.toLatex() }
        // baseline of the first line roughly where the writing sat
        val y = rec.box.top + size * 0.85f
        v.replaceStrokes(s.page, s.strokeIds, PageItem(v.newId(), "math", source, latex, rec.box.left, y, size, font = settings.value.mathFont))
        closeSession()
    }

    /** Handwritten words → typed text in the chosen calligraphy font. */
    fun writeNeatText(page: Int, strokes: List<Stroke>) = viewModelScope.launch {
        val v = view ?: return@launch
        if (g.ink.state.value != com.lungan.noteapp.recog.InkTextRecognizer.State.READY) {
            toast.value = "Preparing handwriting model (one-time download, about 20 MB)…"
            g.ink.prepare()
        }
        val text = g.ink.text(toR(strokes))
        if (text.isBlank()) { toast.value = "Couldn't read that text. Try writing a little larger."; return@launch }
        val b = Box.ofStrokes(toR(strokes))
        val ref = MathRecognizer.referenceHeight(toR(strokes))
        val size = (ref * 1.35f).coerceIn(28f, 120f)
        v.replaceStrokes(page, strokes.map { it.id }.toSet(), PageItem(v.newId(), "text", text, "", b.left, b.top + size * 0.85f, size, font = settings.value.textFont))
    }

    // ---- live maths ("=" answers) ---------------------------------------------------------

    val ghosts = MutableStateFlow<List<Ghost>>(emptyList())

    fun onInkIdle(page: Int, recent: List<Stroke>) = viewModelScope.launch {
        val v = view ?: return@launch
        val all = v.pages[page].strokes
        val cluster = withContext(Dispatchers.Default) { lineCluster(all, recent) }
        if (cluster.isEmpty()) return@launch
        val rec = withContext(Dispatchers.Default) { recognizer().recognize(toR(cluster)) }
        val line = rec.lines.lastOrNull() ?: return@launch
        val items = Semantics.prepare(line)
        // remember "a = 3" so later lines can use a
        runCatching {
            val st = Semantics.statement(listOf(line))
            if (st is Statement.Relation && st.isEquation && st.lhs is Expr.Sym && st.rhs.freeSymbols().isEmpty()) {
                variables[(st.lhs as Expr.Sym).name] = Eval.num(st.rhs)
            }
        }
        val last = items.lastOrNull()
        if (!(last is MNode.Tok && last.text == "=" && items.size > 1)) { ghosts.value = ghosts.value.filter { it.page != page || it.tag !is Long }; return@launch }
        val lhs = runCatching { Semantics.expr(MNode.Row(items.dropLast(1))) }.getOrNull() ?: return@launch
        val answer: MNode = runCatching {
            val vars = lhs.freeSymbols()
            if (vars.all { it in variables }) Typeset.number(Eval.num(lhs, variables))
            else Typeset.node(Simplify.simplify(lhs))
        }.getOrNull() ?: return@launch
        val size = (rec.refHeight * 1.15f).coerceIn(28f, 100f)
        val laid: Laid = g.painter.layout(answer, size, settings.value.mathFont, "ghost-${answer.toPlain()}")
        val eqGlyph = rec.glyphs.maxByOrNull { it.box.right }
        val x = (eqGlyph?.box?.right ?: rec.box.right) + size * 0.35f
        val y = (eqGlyph?.box?.cy ?: rec.box.cy) + size * 0.3f
        val ghost = Ghost(v.newId(), page, x, y, laid, 0xFFC8553D.toInt(), settings.value.mathFont, tag = cluster.first().id)
        ghosts.value = ghosts.value.filter { it.page != page || it.tag != ghost.tag } + ghost
        pendingAnswers[ghost.id] = answer to size
    }

    private val pendingAnswers = HashMap<Long, Pair<MNode, Float>>()

    fun acceptGhost(gh: Ghost) {
        val v = view ?: return
        val (node, size) = pendingAnswers.remove(gh.id) ?: return
        v.addItem(gh.page, PageItem(v.newId(), "math", node.toPlain(), node.toLatex(), gh.x, gh.y, size, colorArgb = 0xFF1D2B44, font = gh.font))
        ghosts.value = ghosts.value.filter { it.id != gh.id }
    }

    /** Strokes on the same line as the recent ones (the expression the user just wrote). */
    private fun lineCluster(all: List<Stroke>, recent: List<Stroke>): List<Stroke> {
        fun box(s: Stroke): Box { val b = com.lungan.noteapp.ink.InkGeometry.bounds(s); return Box(b[0], b[1], b[2], b[3]) }
        var region = recent.map { box(it) }.reduce { a, b -> a.union(b) }
        val ref = MathRecognizer.referenceHeight(toR(recent))
        val chosen = LinkedHashSet<Stroke>(recent)
        repeat(6) {
            val grown = region.inflate(0f).let { Box(it.left - 2.2f * ref, it.top - 0.6f * ref, it.right + 2.2f * ref, it.bottom + 0.6f * ref) }
            var added = false
            for (s in all) if (s !in chosen && s.tool != "highlighter") {
                val b = box(s)
                if (b.intersects(grown) && abs(b.cy - region.cy) < region.height) { chosen.add(s); region = region.union(b); added = true }
            }
            if (!added) return@repeat
        }
        return chosen.sortedBy { it.points.firstOrNull()?.t ?: 0L }
    }

    private fun substituteVariables(s: Statement): Statement = s
}
