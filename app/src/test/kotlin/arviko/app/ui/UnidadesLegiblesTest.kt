package arviko.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class UnidadesLegiblesTest {
    @Test fun unidadesSinAbreviaturasOscuras() {
        assertEquals("CUP por unidad", unidadLegible("CUP por u"))
        assertEquals("CUP por litro", unidadLegible("CUP por l"))
        assertEquals("CUP por libra", unidadLegible("CUP por lb"))
        assertEquals("CUP por kg", unidadLegible("CUP por kg"))
        assertEquals("CUP", unidadLegible("CUP"))
        assertEquals("unidad", unidadNombre("u"))
        assertEquals("litro", unidadNombre("l"))
        assertEquals("libra", unidadNombre("lb"))
        assertEquals("kg", unidadNombre("kg"))
    }
}
