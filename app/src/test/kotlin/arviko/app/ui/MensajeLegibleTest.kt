package arviko.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class MensajeLegibleTest {
    @Test fun lasClavesInternasNoSeVen() {
        listOf("moneda_supuesta_cup", "rango_invertido", "monedas_distintas_en_el_rango").forEach {
            assertFalse(it, mensajeLegible("pendiente de aclarar: $it").contains('_'))
        }
        assertEquals("sin resultados para los criterios indicados", mensajeLegible("sin resultados para los criterios indicados"))
    }
}
