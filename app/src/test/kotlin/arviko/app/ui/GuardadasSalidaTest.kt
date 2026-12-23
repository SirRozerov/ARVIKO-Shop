package arviko.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuardadasSalidaTest {
    @get:Rule val regla = createComposeRule()

    @Test fun salirDeGuardadasConservaLaBusquedaYLosFiltros() {
        val e = EstadoBusqueda()
        e.texto = "arroz"; e.filtros = e.filtros.copy(soloDomicilio = true); e.incluirCompras = true
        e.verGuardadas = true
        assertTrue(e.salirDeGuardadas())
        assertFalse(e.verGuardadas)
        assertEquals("arroz", e.texto)
        assertTrue(e.filtros.soloDomicilio)
        assertTrue(e.incluirCompras)
        assertFalse("fuera de Guardadas no hay nada que cerrar (el atrás sale de la app)", e.salirDeGuardadas())
    }

    @Test fun elChipEntraYSale() {
        val e = EstadoBusqueda()
        regla.setContent { TemaArviko(true) { ChipGuardadas(2, e.verGuardadas) { if (!e.salirDeGuardadas()) e.verGuardadas = true } } }
        regla.onNodeWithText("Guardadas (2)").assertIsNotSelected().performClick()
        assertTrue(e.verGuardadas)
        regla.onNodeWithText("Guardadas (2)").assertIsSelected().performClick()
        assertFalse(e.verGuardadas)
    }

    @Test fun laEstrellaEntraYSaleConSuDescripcion() {
        val e = EstadoBusqueda()
        regla.setContent { TemaArviko(true) { EstrellaGuardadas(e.verGuardadas) { if (!e.salirDeGuardadas()) e.verGuardadas = true } } }
        regla.onNodeWithContentDescription("Ver guardadas").performClick()
        assertTrue(e.verGuardadas)
        regla.onNodeWithContentDescription("Salir de guardadas").assertIsSelected().performClick()
        assertFalse(e.verGuardadas)
    }

    @Test fun laFilaDeListaMuestraLaMonedaDelPrecio() {
        regla.setContent { TemaArviko(true) {
            FilaDeLista(arviko.datos.entidades.ElementoListaEntidad(1, 1, 1, 0, "arroz", 150_000, "USD", "Grupo", 1, false, 0),
                alMarcar = {}, alCambiar = {}, alQuitar = {})
        } }
        regla.onNode(androidx.compose.ui.test.hasText("1.500 USD")).assertExists()
    }

    @Test fun laBarraEnBuscarSaleDeGuardadas() {
        val e = EstadoBusqueda()
        e.verGuardadas = true
        regla.setContent { TemaArviko(true) { BarraFlotante(Seccion.BUSCAR) { if (it == Seccion.BUSCAR) e.salirDeGuardadas() } } }
        regla.onNodeWithContentDescription("Buscar", useUnmergedTree = true).performClick()
        assertFalse(e.verGuardadas)
    }
}
