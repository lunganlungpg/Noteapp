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
}
