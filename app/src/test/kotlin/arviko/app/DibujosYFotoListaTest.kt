package arviko.app

import arviko.app.ui.Dibujos
import arviko.datos.RepositorioCompras
import arviko.datos.entidades.ElementoListaEntidad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DibujosYFotoListaTest {
    @Test fun todasLasRejillasSon12x12() {
        Dibujos.rejillas.forEach { (n, filas) ->
            assertEquals("$n filas", 12, filas.size)
            filas.forEach { assertEquals("$n ancho", 12, it.length) }
        }
    }

    @Test fun cadaCategoriaTieneSuDibujo() {
        val categorias = listOf("medicamentos", "alimentos", "aseo_personal", "ropa_calzado", "electrodomesticos", "telefonia", "ferreteria", "limpieza",
            "insumos_medicos", "bebidas", "energia", "hogar", "auto_moto", "vehiculos", "tabaco", "otros", "oficina")
        categorias.forEach { c ->
            assertTrue("falta $c", c in Dibujos.categoriasConDibujo)
            assertTrue(Dibujos.rejillas.containsKey(Dibujos.nombreDe("cosa rara", c)))
        }
    }

    @Test fun productosComunesTienenDibujoPropio() {
        assertEquals("arroz", Dibujos.nombreDe("arroz", "alimentos"))
        assertEquals("huevo", Dibujos.nombreDe("huevos", "alimentos"))
        assertEquals("leche", Dibujos.nombreDe("leche", "bebidas"))
        assertNotEquals(Dibujos.nombreDe("arroz", "alimentos"), Dibujos.nombreDe("cosa rara", "alimentos"))
    }

    @Test fun lasRejillasSePintanConColoresDeLaPaleta() {
        Dibujos.rejillas.keys.forEach { assertEquals(144, Dibujos.argb(it).size) }
        assertTrue(Dibujos.argb("arroz").any { it != 0 })
    }

    private fun e(id: Long, producto: String, precio: Long?, moneda: String?, unidades: Int = 1, hecho: Boolean = false, grupo: String = "Compraventa Centro Habana") =
        ElementoListaEntidad(id, 1, id, 0, producto, precio, moneda, grupo, unidades, hecho, 0)

    private fun plan(lista: List<ElementoListaEntidad>, agotados: Set<Long> = emptySet(), tasa: Double? = null) =
        FotoLista.planificar(lista, agotados, "22 de diciembre", { String.format(java.util.Locale.US, "%.0f", it) }, { it }, tasa)

    private fun lista(n: Int) = (1..n).map { e(it.toLong(), "arroz $it", 100_000L + it, "CUP") }

    @Test fun fotosPorCantidad() {
        listOf(1 to 1, 6 to 1, 20 to 1, 21 to 2, 45 to 3).forEach { (n, fotos) ->
            val p = plan(lista(n))
            assertEquals("$n productos", fotos, p.paginas.size)
            assertEquals(n, p.paginas.sumOf { it.size })
            assertTrue(p.paginas.all { it.size <= FotoLista.POR_FOTO })
        }
    }

    @Test fun monedasMezcladasYSinPrecio() {
        val p = plan(listOf(e(1, "arroz", 100_000, "CUP"), e(2, "usb", 2_500, "USD"), e(3, "pan", null, null)), tasa = 400.0)
        assertEquals(setOf("1000 CUP", "25 USD"), p.totales.toSet())
        assertEquals(1, p.sinPrecio)
        assertEquals("≈ 28 USD", p.usd)
        assertEquals(null, plan(listOf(e(1, "arroz", 100_000, "CUP"))).usd)
    }

    @Test fun compradoYAgotadoNoSuman() {
        val p = plan(listOf(e(1, "arroz", 100_000, "CUP"), e(2, "aceite", 50_000, "CUP", hecho = true), e(3, "leche", 70_000, "CUP")), agotados = setOf(3L))
        assertEquals(listOf("1000 CUP"), p.totales)
        val l = p.paginas.single()
        assertTrue(l[1].comprado); assertTrue(l[2].agotado)
        assertEquals(1000.0, RepositorioCompras.total(listOf(e(1, "arroz", 100_000, "CUP"), e(3, "leche", 70_000, "CUP")), setOf(3L)).porMoneda["CUP"]!!, 0.001)
    }

    @Test fun elNombreNoLlevaTelefonoNiGrupoNiEnlace() {
        val limpio = FotoLista.limpiarNombre("Arroz Centro Habana +53 5123 4567 @vendedor t.me/algo", "Compraventa Centro Habana")
        assertFalse(limpio.contains(Regex("\\d{6,}")))
        assertFalse(limpio.contains("@")); assertFalse(limpio.contains("t.me"))
        assertFalse(limpio.contains("Habana", ignoreCase = true))
        assertTrue(limpio.startsWith("Arroz"))
        assertEquals("Producto", FotoLista.limpiarNombre("+53 5123 4567", "x"))
    }

    @Test fun loDesconocidoDeComidaUsaLaBolsaYNuncaUnProductoEquivocado() {
        assertEquals("bolsa", Dibujos.nombreDe("cosa rara", "alimentos"))
        assertEquals("bolsa", Dibujos.nombreDe("pure de tomate", "alimentos"))
        assertEquals("bolsa", Dibujos.nombreDe("croquetas de pollo", "alimentos"))
        assertEquals("manzana", Dibujos.nombreDe("manzana", "alimentos"))
        assertEquals("manzana", Dibujos.nombreDe("fruta", "alimentos"))
    }

    @Test fun losCuatroCasosDeRozTienenDibujoPropio() {
        assertEquals("salchicha", Dibujos.nombreDe("salchichas", "alimentos"))
        assertEquals("azucar", Dibujos.nombreDe("azucar blanca", "alimentos"))
        assertEquals("picadillo", Dibujos.nombreDe("picadillo", "alimentos"))
        assertEquals("picadillo", Dibujos.nombreDe("picadillo de pavo", "alimentos"))
        assertEquals("picadillo", Dibujos.nombreDe("picadillo de pollo", "alimentos"))
        assertEquals("higado", Dibujos.nombreDe("higado", "alimentos"))
    }

    @Test fun comidaYAseoComunesTienenSuDibujo() {
        mapOf("pan" to "pan", "queso" to "queso", "bolitas de queso" to "queso", "pasta" to "pasta", "fideos" to "pasta",
            "frijoles negros" to "frijol", "cafe" to "cafe", "refresco" to "refresco", "malta" to "refresco", "cerveza" to "cerveza",
            "jabon" to "limpieza", "detergente" to "limpieza", "papel higienico" to "papel", "leche condensada" to "leche",
        ).forEach { (producto, dibujo) -> assertEquals(producto, dibujo, Dibujos.nombreDe(producto, arviko.app.ui.categoriaDe(producto))) }
    }

    @Test fun palabrasCompletasYNombresCompuestos() {
        assertNotEquals("pasta", Dibujos.nombreDe("pasta dental", "aseo_personal"))
        assertEquals("jabon", Dibujos.nombreDe("pasta dental", "aseo_personal"))
        assertEquals("bolsa", Dibujos.nombreDe("pasta de tomate", "alimentos"))
        assertEquals("muslo", Dibujos.nombreDe("muslo de pollo", "alimentos"))
        assertEquals("caja", Dibujos.nombreDe("panel de yeso", "otros"))
        assertNotEquals("pan", Dibujos.nombreDe("panel solar", "energia"))
    }
}
