package arviko.app.ui

import arviko.motor.busqueda.Orden
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FiltrosAntesDeBuscarTest {
    @Test fun loElegidoSinTextoSeConservaYSeCuenta() {
        val estado = EstadoBusqueda()
        assertEquals(0, estado.filtros.activos)
        estado.filtros = estado.filtros.copy(soloDomicilio = true, dias = 7, orden = Orden.PRECIO_UNITARIO)
        estado.incluirCompras = true
        assertEquals("", estado.texto)
        assertNull(estado.resultado)
        assertEquals(true, estado.filtros.soloDomicilio)
        assertEquals(7, estado.filtros.dias)
        assertEquals(true, estado.incluirCompras)
        assertEquals(3, estado.filtros.activos)
    }

    @Test fun quitarFiltrosLosLimpia() {
        val estado = EstadoBusqueda()
        estado.filtros = estado.filtros.copy(ocultarDudosos = true, dias = 1)
        estado.filtros = Filtros()
        assertEquals(0, estado.filtros.activos)
    }
}
