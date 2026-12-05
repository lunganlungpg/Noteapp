package com.lungan.noteapp.ai

import com.lungan.noteapp.math.MNode
import com.lungan.noteapp.math.MathResult
import com.lungan.noteapp.math.PlotSpec
import com.lungan.noteapp.math.Semantics
import com.lungan.noteapp.math.StatRow
import com.lungan.noteapp.math.Step
import com.lungan.noteapp.math.TextParser
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** What Gemini made of some handwritten maths. LaTeX strings have no $ signs. */
data class AiResult(
    val reading: String,
    val kind: String,
    val answer: String?,
    val steps: List<Pair<String, String?>> = emptyList(),
    val note: String? = null,
    val actions: List<String> = emptyList(),
    val title: String? = null,
    val plot: List<String> = emptyList(),
    val plotVariable: String? = null,
    val table: List<List<String>> = emptyList()
) {
    val answered get() = kind != "unreadable" && !answer.isNullOrBlank()
}

/** Prompts, response schema and conversions between Gemini's replies and the app's maths types. */
object MathAi {

    private const val READING_RULES = """
Handwriting notes: the writer's x may look like ")(" , "2c" or a curly "x"; a looped d is d; "÷" and "/" mean division;
a horizontal bar with things above and below is a fraction; |A| around a matrix name is its determinant; A′, A' or Aᵀ is the
transpose; A⁻¹ is the inverse; adj A is the adjugate; ∫ with numbers at its ends is a definite integral; "d/dx" or a
stacked d over dx is a derivative. A small number or "#" followed by a full stop at the very start of a line ("1.", "2)")
is a list label, not part of the maths. Ignore drawings, shapes and frames."""

    const val LIVE_SYSTEM = """You are a real-time handwritten math solver. Look at the handwritten notes.
Solve ONLY the mathematical expression ending with the RED '=' sign. Use any variable, function, or matrix definitions
written above it if referenced (e.g., A', A^-1), including answers already written after earlier '=' signs.
Support arithmetic, algebra, trigonometry, calculus (integrals/derivatives), and linear algebra (matrices).
Return ONLY valid JSON in this exact format:
{"solved": true, "answer_text": "5x", "is_matrix": false, "matrix_rows": [], "error": null}
Rules:
- Keep answer_text concise (final simplified answer only, no steps). Fractions like 21/2 or 10.5.
- If the result is a matrix, set is_matrix: true, put rows as a 2D array of strings in matrix_rows, leave answer_text empty.
- If the handwriting is unreadable or incomplete, set solved: false and explain briefly in error.
$READING_RULES"""

    const val LIVE_USER = "Solve the handwritten math expression ending with the bright RED '=' sign in this image. Return only the JSON object."

    val liveSchema: JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("solved", buildJsonObject { put("type", "boolean") })
            put("answer_text", buildJsonObject { put("type", "string") })
            put("is_matrix", buildJsonObject { put("type", "boolean") })
            put("matrix_rows", buildJsonObject { put("type", "array"); put("items", buildJsonObject { put("type", "array"); put("items", buildJsonObject { put("type", "string") }) }) })
            put("error", buildJsonObject { put("type", "string") })
        })
        put("required", buildJsonArray { listOf("solved", "answer_text").forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
    }

    /** A live answer in the app's exact JSON contract. */
    data class LiveAnswer(val solved: Boolean, val answerText: String, val isMatrix: Boolean, val rows: List<List<String>>, val error: String?) {
        val ok get() = solved && (answerText.isNotBlank() || (isMatrix && rows.isNotEmpty()))
    }

    fun live(o: JsonObject): LiveAnswer {
        val solved = (o["solved"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.equals("true", true) ?: !o["answer_text"].str().isNullOrBlank()
        val rows = (o["matrix_rows"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { r ->
            (r as? kotlinx.serialization.json.JsonArray)?.map { (it as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "" }
        }?.filter { it.isNotEmpty() } ?: emptyList()
        val isMatrix = ((o["is_matrix"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true") && rows.isNotEmpty()
        return LiveAnswer(solved, o["answer_text"].str() ?: "", isMatrix, rows, o["error"].str())
    }

    /** The answer as a typeset tree: a bracketed matrix, or the answer text (LaTeX or plain). */
    fun liveNode(a: LiveAnswer): MNode =
        if (a.isMatrix) MNode.Matrix(a.rows.map { r -> r.map { node(it) } }, '[') else node(a.answerText)

    const val SOLVE_SYSTEM = """You are the maths engine of a handwriting note-taking app, covering arithmetic, algebra
(linear, quadratic, polynomial, systems, inequalities), trigonometry, calculus (limits, derivatives, integrals, series,
ODEs), matrices (determinant, inverse, transpose, adjugate, rank, eigenvalues, RREF), and statistics (descriptive
statistics, regression, z/t/chi-square tests, one- and two-way ANOVA, confidence intervals).
You get a crop of the user's handwriting and usually the whole page (the crop is outlined in orange) for context.
Read the handwriting exactly, then do the requested task — or, if there is none, the most useful thing
(solve an equation or system, evaluate, simplify, or summarise data).
$READING_RULES
Rules:
- Show clear working in "steps": each step a short caption and, when useful, the LaTeX at that point (max 10 steps).
- "answer" is the final result in LaTeX (no $ signs). For a test, put the decision in "note" and the key numbers
  (statistic, df, p-value, critical value) in "table" as rows of [label, value]; for ANOVA put the full table there
  with a header row.
- "actions": 4 to 8 short follow-ups the user may want next (e.g. "Solve for x", "Plot", "Factorise", "Eigenvalues",
  "One-way ANOVA", "Explain step by step").
- If a graph helps, "plot" lists functions in plain text using one variable (e.g. "x^2 - 3*x + 2", "sin(x)").
- Exact where natural, otherwise 6 significant figures."""

    const val TRANSCRIBE_SYSTEM = """Transcribe the handwritten text in the image exactly, keeping line breaks.
Reply with the text only, no quotes or comments. If it is maths, write it in plain readable form (e.g. x^2 + 3x = 7)."""

    const val CALLIGRAPHY_SYSTEM = """You turn handwriting into text that will be re-set in a calligraphy font.
Decide whether the handwriting is mainly maths (equations, expressions, matrices) or words.
- kind "maths": put the maths in "latex" (no $ signs; separate lines with \\), and also a plain version in "text".
- kind "text": put the words exactly as written in "text", keeping line breaks; write any small maths inline in plain
  form (x^2, sqrt(2)). In "corrected" give the same text with spelling, grammar and punctuation fixed (same meaning,
  same line breaks); if nothing needs fixing, repeat "text".
Ignore drawings, frames and shapes. Never add words that are not there."""

    val calligraphySchema: JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("kind", buildJsonObject {
                put("type", "string")
                put("enum", buildJsonArray { listOf("text", "maths").forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
            })
            put("text", buildJsonObject { put("type", "string") })
            put("corrected", buildJsonObject { put("type", "string") })
            put("latex", buildJsonObject { put("type", "string") })
        })
        put("required", buildJsonArray { listOf("kind", "text").forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
    }

    /** Handwriting read for calligraphy: words (as written and corrected) or maths. */
    data class Transcript(val maths: Boolean, val text: String, val corrected: String, val latex: String)

    fun transcript(o: JsonObject): Transcript {
        val maths = o["kind"].str() == "maths"
        val text = o["text"].str() ?: ""
        return Transcript(maths, text, o["corrected"].str() ?: text, cleanLatex(o["latex"].str() ?: text))
    }

    private fun str() = buildJsonObject { put("type", "string") }
    private fun strArray() = buildJsonObject { put("type", "array"); put("items", str()) }

    val schema: JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("reading", str())
            put("kind", buildJsonObject {
                put("type", "string")
                put("enum", buildJsonArray { listOf("answer", "solution", "definition", "statement", "unreadable").forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
            })
            put("title", str())
            put("answer", str())
            put("note", str())
            put("steps", buildJsonObject {
                put("type", "array")
                put("items", buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject { put("caption", str()); put("latex", str()) })
                    put("required", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("caption")) })
                })
            })
            put("actions", strArray())
            put("plot", strArray())
            put("plot_variable", str())
            put("table", buildJsonObject { put("type", "array"); put("items", strArray()) })
        })
        put("required", buildJsonArray { listOf("reading", "kind").forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
    }

    fun parse(o: JsonObject): AiResult = AiResult(
        reading = o["reading"].str() ?: "",
        kind = o["kind"].str() ?: "answer",
        answer = o["answer"].str(),
        steps = (o["steps"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { s ->
            val so = s as? JsonObject ?: return@mapNotNull null
            val c = so["caption"].str() ?: return@mapNotNull null
            c to so["latex"].str()
        } ?: emptyList(),
        note = o["note"].str(),
        actions = (o["actions"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it.str() }?.distinct()?.take(8) ?: emptyList(),
        title = o["title"].str(),
        plot = (o["plot"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it.str() } ?: emptyList(),
        plotVariable = o["plot_variable"].str(),
        table = (o["table"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { r -> (r as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it.str() ?: "" } } ?: emptyList()
    )

    /** The text that asks Gemini for a task on the sheet (null task = the most useful thing). */
    fun taskPrompt(task: String?, typed: String?): String = buildString {
        if (typed != null) append("The maths (typed by the user, use this instead of reading the image): ").append(typed).append('\n')
        append(if (task.isNullOrBlank()) "Task: do the most useful thing with it." else "Task: $task")
    }

    // ---- LaTeX → typeset trees, drawn in the handwriting fonts --------------------------------

    private val TEXT = Regex("""^\\(?:text|mathrm|textbf)\{([^{}]*)}$""")

    fun cleanLatex(s: String): String = s.trim().removePrefix("$$").removeSuffix("$$").removePrefix("$").removeSuffix("$")
        .replace("\\left", "").replace("\\right", "").replace("\\dfrac", "\\frac").replace("\\tfrac", "\\frac")
        .replace("\\displaystyle", "").replace("\\,", " ").replace("\\;", " ").replace("\\!", "").replace("\\quad", "  ")
        .replace(Regex("""\\(?:mathrm|text|operatorname)\{([A-Za-z]+)}""")) { m -> if (m.groupValues[1].length > 1) m.groupValues[1] else m.groupValues[1] }
        .trim()

    /** Typesets LaTeX from Gemini; falls back to plain text in the handwriting font. */
    fun node(latex: String): MNode {
        val t = latex.trim()
        TEXT.matchEntire(t)?.let { return MNode.Tok(it.groupValues[1], MNode.Kind.TEXT) }
        val c = cleanLatex(t)
        return runCatching {
            val lines = TextParser.parse(c.replace("\\\\", "\n"))
            when {
                lines.isEmpty() -> MNode.Tok(c, MNode.Kind.TEXT)
                lines.size == 1 -> lines[0]
                else -> MNode.Row(lines.flatMapIndexed { i, l -> if (i > 0) listOf(MNode.Tok(",", MNode.Kind.OP), l) else listOf(l) })
            }
        }.getOrElse { MNode.Tok(c, MNode.Kind.TEXT) }
    }

    fun lines(latex: String): List<MNode> {
        val c = cleanLatex(latex)
        if (c.isEmpty()) return emptyList()
        return runCatching { TextParser.parse(c.replace("\\\\", "\n")) }.getOrElse { listOf(MNode.Tok(c, MNode.Kind.TEXT)) }
    }

    fun toResult(r: AiResult): MathResult {
        val plot = if (r.plot.isEmpty()) null else runCatching {
            val fs = r.plot.map { Semantics.expr(TextParser.parseOne(it)) }
            PlotSpec(fs, r.plotVariable ?: "x")
        }.getOrNull()
        val table = r.table.takeIf { it.isNotEmpty() && it.any { row -> row.size > 2 } }
        val rows = if (table == null) r.table.filter { it.size == 2 }.map { StatRow(it[0], it[1]) } else emptyList()
        return MathResult(
            title = r.title ?: if (r.kind == "unreadable") "Couldn't work this out" else "Gemini",
            answer = r.answer?.let { node(it) },
            steps = r.steps.map { (c, l) -> Step(c, l?.let { node(it) }) },
            rows = rows,
            note = r.note,
            table = table,
            plot = plot
        )
    }
}
