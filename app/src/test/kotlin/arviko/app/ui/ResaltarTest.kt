package arviko.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResaltarTest {
    @Test fun elTextoNoCambiaYLoBuscadoVaEnNegrita() {
        val r = resaltar("arroz y pan", listOf(0..4), Color.Yellow, Color.Black)
        assertEquals("arroz y pan", r.text)
        assertEquals(listOf(Triple(0, 5, FontWeight.Bold)), r.spanStyles.map { Triple(it.start, it.end, it.item.fontWeight) })
        assertTrue(resaltar("arroz", emptyList(), Color.Yellow, Color.Black).spanStyles.isEmpty())
    }

    @Test fun seLeeEnClaroYEnOscuro() = listOf(AvisosClaro, AvisosOscuro).forEach {
        val (a, b) = listOf(it.dudosoFondo.luminance(), it.dudosoTexto.luminance()).sortedDescending()
        assertTrue("contraste ${(a + .05f) / (b + .05f)}", (a + .05f) / (b + .05f) >= 4.5f)
    }
}
