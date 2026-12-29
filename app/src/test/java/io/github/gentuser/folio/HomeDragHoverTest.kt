package io.github.gentuser.folio

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import io.github.gentuser.folio.ui.screens.hoveredWorkspaceFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeDragHoverTest {

    // Slop di produzione: 16dp verticale / 8dp orizzontale (dati in px qui).
    private val horizontalSlop = 8f
    private val verticalSlop = 16f
    private val bounds = mapOf(
        "Generale" to Rect(left = 100f, top = 200f, right = 260f, bottom = 248f),
        "Ricevute" to Rect(left = 268f, top = 200f, right = 420f, bottom = 248f)
    )

    private fun hover(x: Float, y: Float): String? = hoveredWorkspaceFor(
        position = Offset(x, y),
        bounds = bounds,
        horizontalSlopPx = horizontalSlop,
        verticalSlopPx = verticalSlop
    )

    @Test
    fun `finger inside chip rect hits it`() {
        assertEquals("Generale", hover(180f, 224f))
    }

    @Test
    fun `finger just below chip hits via vertical slop`() {
        // Rect.contains esclude il bordo inferiore: 15px sotto = dentro,
        // 16px sotto (il bordo espanso stesso) = fuori.
        assertEquals("Generale", hover(180f, 248f + 15f))
        assertNull(hover(180f, 248f + 16f))
    }

    @Test
    fun `finger just above chip hits via vertical slop`() {
        assertEquals("Ricevute", hover(340f, 200f - 16f))
    }

    @Test
    fun `finger in horizontal gap between chips hits nearest expanded rect`() {
        // Gap 260..268: con slop 8 entrambi si espandono, il primo (esatto) non
        // matcha, quindi vince la prima voce espansa che contiene il dito.
        assertEquals("Generale", hover(263f, 224f))
    }

    @Test
    fun `exact rect wins over neighbour expanded rect`() {
        // x=268 e' il bordo sinistro di Ricevute: deve vincere Ricevute,
        // non Generale la cui zona espansa arriva a 268.
        assertEquals("Ricevute", hover(268f, 224f))
    }

    @Test
    fun `finger far from every chip hits nothing`() {
        assertNull(hover(50f, 224f))
        assertNull(hover(180f, 400f))
    }
}
