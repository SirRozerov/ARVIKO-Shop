package arviko.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import arviko.datos.FilaOferta
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pantallas estrechas con letra grande (zoom de pantalla alto, 320 dp y letra 2×, el tope de la app):
 * ningún texto se puede partir a mitad de palabra. Si un botón o un texto se queda sin ancho, sus
 * letras salen una debajo de otra («letras en vertical»), que es lo que este test detecta.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w320dp-h720dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LetraVerticalTest {
    @get:Rule val regla = createComposeRule()

    private fun oferta(id: Long, producto: String, precio: Long, unitario: Double? = null, unidad: String? = null) = FilaOferta(
        ofertaId = id, producto = producto, base = producto, variante = null, esCombo = false, categoria = "comida",
        precioCentimos = precio * 100, moneda = "CUP", cantidadBase = 10.0, unidadBase = unidad, cantidadOriginal = 10.0, unidadOriginal = unidad,
        precioUnitario = unitario, disponibilidad = "DISPONIBLE", vigenteHasta = null, avisos = "", clusterId = null,
        grupo = "Compraventa Centro Habana Oficial", grupoId = 1, mensajeIdOrigen = id, fechaDia = null, fechaHoraUtc = null,
        textoPurgado = false, esMedicamento = false, medicamentoControlado = false, tipo = "VENTA", indice = 0, huellaTexto = "h$id",
        chatIdOrigen = 123, tipoOrigen = "public_supergroup", monedaSupuesta = false, precioDudoso = false)

    private val larga = oferta(1, "muslo y contramuslo de pollo congelado", 9000, 900.0, "lb")

    /** Textos con una palabra partida entre dos líneas (letra a letra cuando no hay ancho). */
    private fun palabrasPartidas(): List<String> {
        val nodos = regla.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true).fetchSemanticsNodes()
        return nodos.flatMap { n ->
            val resultados = mutableListOf<TextLayoutResult>()
            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(resultados)
            resultados.mapNotNull { t ->
                val s = t.layoutInput.text.text
                val rota = (0 until t.lineCount - 1).any { i ->
                    val fin = t.getLineEnd(i)
                    fin in 1 until s.length && s[fin - 1].isLetterOrDigit() && s[fin].isLetterOrDigit()
                }
                if (rota) "«$s» (${t.lineCount} líneas, ${t.size.width}px)" else null
            }
        }
    }

    private fun revisar(contenido: @Composable () -> Unit) {
        regla.setContent {
            val d = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(d.density, 2f)) {
                TemaArviko { Column(Modifier.width(320.dp)) { contenido() } }
            }
        }
        val rotas = palabrasPartidas()
        assertTrue("Textos partidos a mitad de palabra:\n" + rotas.joinToString("\n"), rotas.isEmpty())
    }

    @Test fun filaDeOferta() = revisar {
        OfertaFila(larga, alAbrir = {}, alAnadir = {}, enLista = false, zona = "Centro Habana", bajo = true)
    }

    @Test fun filaDeOfertaDestacada() = revisar {
        OfertaFila(larga, alAbrir = {}, alAnadir = {}, enLista = false, esMejor = true, destacada = true, veces = 3)
        CabeceraVendedor("Compraventa Centro Habana Oficial", 12)
        AvanceCompra(3, 7)
    }

    @Test fun encabezadoConAyuda() = revisar {
        Encabezado("Tendencias", subtitulo = "Cómo cambian los precios", escena = Escena.PENSAR, ayuda = Ayuda.TENDENCIAS)
    }

    @Test fun avisoDeLaApi() = revisar { AvisoApiTelegram() }

    @Test fun tarjetaDeVersion() = revisar { TarjetaVersion("0.21.0") }

    @Test fun novedadesDeLa021() = revisar {
        OfertaFila(larga.copy(detalles = "DOMICILIO=Domicilio con costo (500)"), alAbrir = {}, alAnadir = {}, enLista = false, bajo = true,
            nivel = arviko.motor.tendencias.NivelPrecio.BARATO)
        OfertaFila(larga.copy(detalles = "DOMICILIO=Domicilio con costo (500)"), alAbrir = {}, alAnadir = null, enLista = true,
            nivel = arviko.motor.tendencias.NivelPrecio.CARO)
        BarraBuenPrecio(arviko.motor.tendencias.Valoracion(arviko.motor.tendencias.NivelPrecio.NORMAL, 900.0, 700.0, 1200.0, 14), larga)
    }
}
