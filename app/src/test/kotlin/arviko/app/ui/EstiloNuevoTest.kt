package arviko.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import arviko.datos.FilaOferta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Estilo nuevo de Buscar y Lista (maquetas B), sin teléfono. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // ARVIKO se dibuja con mapas de bits reales.
class EstiloNuevoTest {
    @get:Rule val regla = createComposeRule()

    private fun oferta(id: Long, producto: String, precio: Long, unitario: Double? = null, unidad: String? = null, moneda: String = "CUP",
                       tipo: String = "VENTA") = FilaOferta(
        ofertaId = id, producto = producto, base = producto, variante = null, esCombo = false, categoria = "comida",
        precioCentimos = precio * 100, moneda = moneda, cantidadBase = null, unidadBase = unidad, cantidadOriginal = null, unidadOriginal = null,
        precioUnitario = unitario, disponibilidad = "DISPONIBLE", vigenteHasta = null, avisos = "", clusterId = null, grupo = "Ventas Plaza",
        grupoId = 1, mensajeIdOrigen = id, fechaDia = null, fechaHoraUtc = null, textoPurgado = false, esMedicamento = false,
        medicamentoControlado = false, tipo = tipo, indice = 0, huellaTexto = "h$id", chatIdOrigen = null, tipoOrigen = "public_supergroup",
        monedaSupuesta = false, precioDudoso = false)

    @Test fun mejorPrecioEsLaMasBarataComparable() {
        val filas = listOf(oferta(1, "pollo", 2100, 420.0, "lb"), oferta(2, "pollo", 3900, 390.0, "lb"),
            oferta(3, "aceite", 900, 900.0, "l"), oferta(4, "pollo", 50, null, null, "USD"))
        val (mejor, maximo) = mejorPrecio(filas)!!
        assertEquals(2L, mejor.ofertaId)
        assertEquals(420.0, maximo, 0.001)
    }

    @Test fun sinNadaConQueCompararNoHayMejorPrecio() {
        assertNull(mejorPrecio(listOf(oferta(1, "pollo", 2100, 420.0, "lb"), oferta(2, "aceite", 900, 900.0, "l"))))
        // Quien COMPRA no es una oferta para comparar.
        assertNull(mejorPrecio(listOf(oferta(1, "pollo", 2100, 420.0, "lb"), oferta(2, "pollo", 2000, 400.0, "lb", tipo = "COMPRA"))))
    }

    @Test fun filaDeOfertaMuestraPrecioYAnade() {
        var anadida = false
        regla.setContent {
            TemaArviko { OfertaFila(oferta(1, "pollo entero", 2100, 420.0, "lb"), alAbrir = {}, alAnadir = { anadida = true }, enLista = false) }
        }
        regla.onNodeWithText("Pollo entero").assertIsDisplayed()
        regla.onNodeWithText("2.100").assertIsDisplayed()
        regla.onNodeWithContentDescription("Añadir pollo entero a la lista de la compra").performClick()
        assertTrue(anadida)
    }

    @Test fun avanceDeLaCompra() {
        regla.setContent { AvanceCompra(hechos = 3, total = 7) }
        regla.onNodeWithText("3 de 7 comprados").assertIsDisplayed()
    }
}
