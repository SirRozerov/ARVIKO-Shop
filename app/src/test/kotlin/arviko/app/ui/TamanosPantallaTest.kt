package arviko.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import arviko.datos.FilaOferta
import arviko.datos.GrupoComparacion
import arviko.datos.SerieProducto
import arviko.datos.entidades.ElementoListaEntidad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Las filas y tarjetas principales en los anchos y letras habituales: nada partido ni fuera de la pantalla. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TamanosPantallaTest {
    @get:Rule val regla = createComposeRule()

    private val oferta = FilaOferta(
        ofertaId = 1, producto = "muslo y contramuslo de pollo congelado", base = "pollo", variante = null, esCombo = false, categoria = "comida",
        precioCentimos = 1_250_000, moneda = "CUP", cantidadBase = 10.0, unidadBase = "kg", cantidadOriginal = 10.0, unidadOriginal = "kg",
        precioUnitario = 1250.0, disponibilidad = "DISPONIBLE", vigenteHasta = null, avisos = "", clusterId = null,
        grupo = "Compraventa Centro Habana Oficial", grupoId = 1, mensajeIdOrigen = 1, fechaDia = null, fechaHoraUtc = null,
        textoPurgado = false, esMedicamento = false, medicamentoControlado = false, tipo = "VENTA", indice = 0, huellaTexto = "h",
        chatIdOrigen = 123, tipoOrigen = "public_supergroup", monedaSupuesta = false, precioDudoso = false)

    private fun revisar(letra: Float) {
        var anchoVentana = 0
        regla.setContent {
            val d = LocalDensity.current
            anchoVentana = LocalWindowInfo.current.containerSize.width
            val ajuste = factorPantallaPequena(anchoVentana / d.density)
            CompositionLocalProvider(LocalDensity provides Density(d.density * ajuste, letra)) {
                TemaArviko {
                    Column(Modifier.anchoMaximo(ANCHO_LECTURA).verticalScroll(rememberScrollState())) {
                        FilaDeLista(ElementoListaEntidad(1, 1, 1, 0, oferta.producto, 1_250_000, "CUP", oferta.grupo, 3, false, 0),
                            masBarata = oferta, noDisponible = "AGOTADA", alMarcar = {}, alCambiar = {}, alQuitar = {})
                        TablaGrupo(GrupoComparacion("CUP", "kg", listOf(oferta, oferta.copy(ofertaId = 2, precioUnitario = 1500.0))))
                        ResumenSerie("Te compran a (quienes compran)", SerieProducto("dolar (usd)", "CUP", listOf(1L to 400.0), null, 400.0, 380.0))
                        if (!pocoAncho()) Row(Modifier.fillMaxWidth()) {
                            listOf("USD", "EUR", "MLC").forEach { CuadroDivisa(it, null, false, Modifier.weight(1f)) {} }
                        }
                        OfertaFila(oferta, alAbrir = {}, alAnadir = {}, enLista = false, bajo = true)
                        OfertaFila(oferta, alAbrir = {}, alAnadir = {}, enLista = false, esMejor = true, destacada = true)
                        BarraFlotante(Seccion.BUSCAR) {}
                    }
                }
            }
        }
        regla.waitForIdle()
        val fallos = regla.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
            .fetchSemanticsNodes().flatMap { n ->
                val medidas = mutableListOf<TextLayoutResult>()
                n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(medidas)
                val fuera = n.positionInRoot.x < -1 || n.positionInRoot.x + n.size.width > anchoVentana + 1
                medidas.mapNotNull { t ->
                    val s = t.layoutInput.text.text
                    val partida = (0 until t.lineCount - 1).any { i ->
                        val fin = t.getLineEnd(i)
                        fin in 1 until s.length && s[fin - 1].isLetterOrDigit() && s[fin].isLetterOrDigit()
                    }
                    if (partida || fuera) "«$s» partida=$partida fuera=$fuera líneas=" + (0 until t.lineCount).map { i -> s.substring(t.getLineStart(i), t.getLineEnd(i)) } + " ancho=${t.size.width}" else null
                }
            }
        assertTrue(fallos.joinToString("\n"), fallos.isEmpty())
    }

    @Test fun factorDeEncogido() {
        assertEquals(0.889f, factorPantallaPequena(320f), 0.001f)
        assertEquals(0.88f, factorPantallaPequena(280f), 0.001f)
        assertEquals(1f, factorPantallaPequena(360f), 0f)
        assertEquals(1f, factorPantallaPequena(1280f), 0f)
    }

    @Config(qualifiers = "w320dp-h568dp") @Test fun diminuto() = revisar(1f)
    @Config(qualifiers = "w320dp-h568dp") @Test fun diminutoLetraGrande() = revisar(1.3f)
    @Config(qualifiers = "w320dp-h568dp") @Test fun diminutoLetraMaxima() = revisar(2f)
    @Config(qualifiers = "w360dp-h720dp") @Test fun normal() = revisar(1f)
    @Config(qualifiers = "w360dp-h720dp") @Test fun normalLetraGrande() = revisar(1.3f)
    @Config(qualifiers = "w411dp-h891dp") @Test fun grande() = revisar(1f)
    @Config(qualifiers = "w800dp-h1280dp") @Test fun tablet() = revisar(1f)
    @Config(qualifiers = "w1280dp-h800dp") @Test fun tabletHorizontalLetraMaxima() = revisar(2f)
}
