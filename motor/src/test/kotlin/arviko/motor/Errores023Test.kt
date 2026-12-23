package arviko.motor

import arviko.motor.busqueda.InterpreteConsulta
import arviko.motor.extraccion.ExtractorOfertas
import arviko.motor.modelo.Moneda
import arviko.motor.modelo.Oferta
import arviko.motor.modelo.Publicacion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Casos de la revisión de errores de la 0.23.0 (22 dic 2026), con anuncios ficticios. */
class Errores023Test {
    private val e = ExtractorOfertas()
    private val i = InterpreteConsulta()
    private fun todas(t: String): List<Oferta> = e.extraer(Publicacion("p", "g", null, t)).ofertas
    private fun una(t: String): Oferta = todas(t).also { assertEquals(1, it.size, "$t → ${it.map { o -> o.producto }}") }.single()
    private fun precio(t: String) = una(t).precio?.valor

    @Test fun `micro sd no es memoria usb`() {
        val o = una("micro sd de 32gb en 6 usd")
        assertEquals("micro sd", o.producto); assertEquals(6.0, o.precio?.valor); assertEquals(Moneda.USD, o.precio?.moneda)
        listOf("pendrive 32gb 8 usd", "memoria flash 64gb 10 usd", "memoria 32gb 6 usd", "memoria usb 16gb 5 usd")
            .forEach { assertEquals("memoria usb", una(it).producto, it) }
        assertEquals(listOf("telefono samsung a15"), todas("Samsung a15 150 usd\nmemoria 128gb\n8gb ram").map { it.producto })
    }

    @Test fun `precios con espacio en los miles`() {
        assertEquals(150_000.0, precio("Nevera 150 000 cup"))
        assertEquals(9_200.0, precio("Pollo 10 lb 9 200 cup"))
        assertEquals(25_000.0, precio("Lavadora 25 000 cup"))
        assertEquals(150_000.0, precio("Nevera 150 000"))
        assertEquals(1_200.0, precio("Laptop hp 1 200 usd"))
        assertEquals(listOf(150_000.0, 25_000.0), todas("Nevera 150 000 cup, lavadora 25 000 cup").map { it.precio?.valor })
    }

    @Test fun `un numero del modelo o del envase no se junta con el precio`() {
        assertEquals(500.0, precio("iphone 13 500 usd"))
        assertEquals(20.0, precio("Cargador iphone 20 usd"))
        assertEquals(250_000.0, precio("iphone 11 250 000 cup"))
        assertEquals(900.0, precio("carton de 30 900 cup huevos"))
        assertEquals(300.0, precio("samsung a15 128 300 usd"))
        assertEquals(280.0, precio("Arroz 1 lb 280 cup"))
        assertEquals(900.0, precio("huevos 30 900 cup"))
    }

    @Test fun `la marca no convierte en telefono a otro aparato`() {
        assertEquals("lavadora", una("Lavadora samsung 300 usd").producto)
        assertEquals("televisor", una("Samsung smart tv 43 pulgadas 350 usd").producto)
        assertEquals("audifonos", una("Audifonos xiaomi 15 usd").producto)
        assertEquals("cargador", una("Cargador samsung 10 usd").producto)
        assertTrue(!una("Aspiradora samsung 90 usd").producto.startsWith("telefono"))
        assertEquals("telefono samsung a15", una("Samsung a15 150 usd").producto)
        assertEquals("telefono samsung a15", una("Samsung a15 con cargador 150 usd").producto)
        assertEquals("telefono", una("Celular samsung 150 usd").producto)
        assertEquals(listOf("lavadora", "telefono samsung a15"), todas("Lavadora samsung 300 usd, samsung a15 150 usd").map { it.producto })
    }

    @Test fun `el accesorio para un telefono no es un combo`() {
        listOf("Cargador iphone 20 usd", "Cargador iphone 13 20 usd", "Cargador para iphone 20 usd", "Cargador de iphone 20 usd", "Cargador original iphone 20 usd").forEach {
            val o = una(it); assertEquals("cargador", o.productoBase, it); assertTrue(!o.esCombo, it); assertEquals(20.0, o.precio?.valor, it)
        }
        assertEquals("audifonos", una("Audifonos iphone 15 usd").producto)
        assertTrue(una("iphone 13 con cargador 350 usd").producto.startsWith("telefono"))
        assertTrue(todas("Cargador, iphone 13, audifonos 400 usd").any { "telefono" in it.producto })
        assertTrue(todas("Cargador y iphone 13 400 usd").any { "telefono" in it.producto })
    }

    @Test fun `un articulo desconocido y barato en divisa sale con su nombre`() {
        val l = todas("Cable tipo c 5 usd\nMouse inalámbrico en 8 usd\nCargador 12 usd")
        assertEquals(listOf(5.0, 8.0, 12.0), l.map { it.precio?.valor })
        assertEquals("mouse inalambrico", l[1].producto)
        assertEquals(1, todas("Cable tipo c 5 usd\n3 usd cada uno por mayor").size)
    }

    @Test fun `con dos precios sin moneda manda el de la primera presentacion`() {
        val d = todas("Detergente 1kg 900 / 500g 480")
        assertEquals(900.0 to 1.0, d.first().precio?.valor to d.first().cantidad?.valorBase)
        assertTrue(d.drop(1).all { it.precio?.valor == 480.0 && it.cantidad?.valorBase == 0.5 })
        val m = una("Malta 250, caja de 24 5500")
        assertEquals(250.0, m.precio?.valor); assertEquals(null, m.cantidad)
        assertTrue(ExtractorOfertas.AVISO_POR_CAJA !in m.avisos)
        assertEquals(2300.0, precio("Aceite 2300, dos por 4400"))
        assertEquals(5500.0, precio("Malta caja de 24 5500"))
    }

    @Test fun `las piezas no se titulan como el producto`() {
        mapOf("goma de moto 50 usd" to "moto", "motor de lavadora 40 usd" to "lavadora", "casa en la colonia 5000 usd" to "colonia",
            "tinta de impresora 10 usd" to "tinte", "panel de yeso 1500 cup" to "panel solar", "pila de fregadero 5000 cup" to "pilas",
            "tv box 30 usd" to "televisor", "bateria de moto 60 usd" to "moto").forEach { (t, no) ->
            val o = una(t)
            assertTrue(o.producto != no && o.productoBase != no, "$t → ${o.producto}"); assertTrue(o.precio != null, t)
        }
        assertEquals("moto", una("Moto con motor nuevo 900 usd").producto)
        assertEquals("panel solar", una("Panel 550w 90 usd").producto)
        assertEquals("pilas", una("Pilas aa 300 cup").producto)
        assertEquals("colonia", una("Colonia de hombre 900 cup").producto)
    }

    @Test fun `productos distintos no se juntan`() {
        listOf("mantequilla" to "margarina", "colcha" to "sabana", "short" to "licra", "camisa" to "blusa", "camisa" to "pullover",
            "blusa" to "pullover", "chancletas" to "sandalias", "aceite 1 l" to "aceite de motor 1 l").forEach { (a, b) ->
            assertTrue(una("$a 900 cup").producto != una("$b 900 cup").producto, "$a / $b")
        }
        assertEquals("aceite de motor", una("aceite 1 litro de motor 2500 cup").producto)
    }

    @Test fun `10000ma es una capacidad, no un precio`() {
        assertEquals(null, precio("Power bank 10000ma"))
        assertEquals(20.0, precio("Power bank 10000ma 20 usd"))
    }

    @Test fun `el te es un producto y el pronombre no`() {
        assertEquals("te", una("Té verde 20 bolsitas 500 cup").productoBase)
        assertEquals("arroz", una("Arroz 5 kg 3000 cup te lo llevo").producto)
        assertEquals("te", i.interpretar("té").producto)
    }

    @Test fun `la busqueda respeta todas las palabras`() {
        i.interpretar("batería de moto").let { assertEquals(null, it.producto); assertEquals(listOf("bateria", "moto"), it.terminos) }
        i.interpretar("tanque de agua").let { assertEquals(null, it.producto); assertEquals(listOf("tanque", "agua"), it.terminos) }
        i.interpretar("cargador iphone").let { assertEquals("cargador", it.producto); assertEquals(listOf("iphone"), it.terminos) }
        assertEquals(listOf("iphone", "13"), i.interpretar("iphone 13").terminos)
        assertEquals(listOf("iphone", "13"), i.interpretar("iphone 13 hasta 300 usd").terminos)
        assertEquals("pollo" to emptyList(), i.interpretar("paquete de pollo").let { it.producto to it.terminos })
        assertEquals("arroz" to emptyList(), i.interpretar("arroz y frijoles baratos").let { it.producto to it.terminos })
        assertEquals("aceite" to emptyList(), i.interpretar("aceite de esta semana sin soya").let { it.producto to it.terminos })
        assertEquals(listOf("pc"), i.interpretar("pc").terminos)
        assertEquals(150_000.0, i.interpretar("nevera hasta 150 000 cup").precioMax)
        assertEquals("micro sd", i.interpretar("micro sd").producto)
        listOf("memoria usb", "pendrive", "memoria flash", "memoria 32gb").forEach { assertEquals("memoria usb", i.interpretar(it).producto, it) }
        assertEquals(listOf("mouse"), i.interpretar("mause").terminos)
    }

    @Test fun `sin lactosa y sin sal piden esa caracteristica`() {
        i.interpretar("leche sin lactosa").let { assertEquals("leche", it.producto); assertEquals(emptyList(), it.excluir); assertEquals(listOf("sin lactosa"), it.terminos) }
        i.interpretar("champú sin sal").let { assertEquals("champu", it.producto); assertEquals(emptyList(), it.excluir) }
        i.interpretar("arroz sin frijoles").let { assertEquals("arroz", it.producto); assertEquals(listOf("frijoles"), it.excluir) }
    }

    @Test fun `anuncio largo con micro sd, mouse y cajas de musica`() {
        val l = todas(ANUNCIO_LARGO)
        fun con(t: String) = l.single { t in it.textoSegmento }
        assertEquals("micro sd", con("micro sd").producto); assertEquals(6.0, con("micro sd").precio?.valor)
        assertEquals("mouse inalambrico", con("mouse").producto); assertEquals(8.0, con("mouse").precio?.valor)
        assertTrue(l.none { it.producto == "memoria usb" }, l.map { it.producto }.toString())
        assertEquals(25.0, con("10000ma").precio?.valor)
        assertEquals(40.0, con("musica").precio?.valor)
    }

    companion object {
        const val ANUNCIO_LARGO = "Electrónica disponible\nCable tipo C en 5 usd\nMouse inalámbrico en 8 usd\nmicro sd de 32gb en 6 usd\n" +
            "Power bank de 10000ma en 25 usd\nCajas de música con bluetooth y puerto usb para memoria en 40 usd\nAudífonos bluetooth en 15 usd"
    }
}
