package com.lungan.noteapp.ai

import com.lungan.noteapp.math.MNode
import com.lungan.noteapp.math.toLatex
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MathAiTest {
    @Test fun latexAnswersTypesetInHandwriting() {
        assertEquals("\\frac{3}{4}", MathAi.node("\\dfrac{3}{4}").toLatex().replace(" ", ""))
        assertTrue(MathAi.node("\\begin{bmatrix}1 & 2 \\\\ 3 & 4\\end{bmatrix}").let { it is MNode.Matrix || it.toLatex().contains("bmatrix") })
        assertEquals("undefined", (MathAi.node("\\text{undefined}") as MNode.Tok).text)
        assertTrue(MathAi.node("\\frac{x^2}{2} + C").toLatex().contains("frac"))
    }

    @Test fun fullSolutionBecomesAResultCard() {
        val o = Json.parseToJsonElement("""{"reading":"x^2-5x+6=0","kind":"solution","title":"Quadratic","answer":"x = 2, x = 3",
            "steps":[{"caption":"Factorise","latex":"(x-2)(x-3)=0"},{"caption":"Each factor is zero"}],
            "actions":["Plot","Vertex","Plot"],"plot":["x^2-5*x+6"],"plot_variable":"x",
            "table":[["Source","SS","df"],["Between","12.3","2"]]}""").jsonObject
        val r = MathAi.parse(o)
        assertEquals(listOf("Plot", "Vertex"), r.actions)
        val card = MathAi.toResult(r)
        assertEquals("Quadratic", card.title)
        assertEquals(2, card.steps.size)
        assertNotNull(card.plot)
        assertEquals(2, card.table!!.size)
    }

    @Test fun calligraphyTranscript() {
        val w = MathAi.transcript(Json.parseToJsonElement("""{"kind":"text","text":"Notes 5 Dec 2026\nteh plan","corrected":"Notes 5 Dec 2026\nthe plan"}""").jsonObject)
        assertTrue(!w.maths); assertEquals("Notes 5 Dec 2026\nthe plan", w.corrected)
        val m = MathAi.transcript(Json.parseToJsonElement("""{"kind":"maths","text":"x^2+1","latex":"$$\\dfrac{1}{2}x^2$$"}""").jsonObject)
        assertTrue(m.maths); assertEquals("\\frac{1}{2}x^2", m.latex)
        val missing = MathAi.transcript(Json.parseToJsonElement("""{"kind":"text","text":"hello"}""").jsonObject)
        assertEquals("hello", missing.corrected)
    }

    @Test fun liveContract() {
        val a = MathAi.live(Json.parseToJsonElement("""{"solved": true, "answer_text": "5x", "is_matrix": false, "matrix_rows": [], "error": null}""").jsonObject)
        assertTrue(a.ok); assertEquals("5x", a.answerText)
        val m = MathAi.live(Json.parseToJsonElement("""{"solved": true, "answer_text": "", "is_matrix": true, "matrix_rows": [["-2","1"],["1.5","-0.5"]], "error": null}""").jsonObject)
        assertTrue(m.ok); assertTrue(MathAi.liveNode(m) is MNode.Matrix)
        val f = MathAi.live(Json.parseToJsonElement("""{"solved": false, "answer_text": "", "is_matrix": false, "matrix_rows": [], "error": "blurry"}""").jsonObject)
        assertTrue(!f.ok); assertEquals("blurry", f.error)
    }
}
