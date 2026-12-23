package arviko.motor

import arviko.motor.extraccion.ExtractorOfertas
import arviko.motor.modelo.Publicacion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Anuncios sin precio con un artículo por línea, vistos el 22 dic 2026: varias líneas salían como una sola oferta. */
class AnunciosSinPrecioTest {
    private fun ofertas(t: String) = ExtractorOfertas().extraer(Publicacion("p", "g", null, t)).ofertas
    private fun textos(t: String) = ofertas(t).map { it.textoSegmento }

    // Los saltos de línea a partir de las pilas son supuestos: en la captura no se veían.
    private val electricidad = """
        en d to 192 tenemos
        d to
        si asi como lo lees
        renueva y cuida el sistema electrico de tu hogar con nuestra gran variedad de productos
        todo lo que necesitas en un solo lugar
        ---
        lo que encontraras
        sistemas fotovoltaicos y solares
        cables para sistemas fotovoltaicos cable para paneles solares
        terminales para sistemas fotovoltaicos
        conector en y de cable fotovoltaico
        cable para inversor
        reflectores solares de distintos tipos
        pilas de 9v
        paquetes de ligas
        herramientas y accesorios
        brochas 1 pulg 2 pulg 3 pulg
        juego de brochas finas
        ligare
        terminales de cables
        pata de cabra plastica
        clips de carro
        clips de carro en forma de ligare
        yeso para pladur
        precinta de papel
        precinta transparente
        teipe de electricidad
        pinza amperimetrica digital
        pistola de soldar electrica
        juego de cuchillas
        ditroica
        espatula
        relain
        pie de rey
        pistolita de soldar
        espigas
        base con socket
        extensiones
        extensiones 3m 4m 6m 8m 30m
        extension con 7 entradas y puerto usb y c
        ---
        pagos en mn usd zelle
        horario 7:30 a m 7:30 p m
        contactanos ya y aparta el tuyo
        contacto
        contacto
        contacto
        ---
        porque hasta la electricidad necesita cariño y tu tambien
    """.trimIndent()

    @Test fun `en una lista larga sin precios cada linea es un articulo`() {
        val o = ofertas(electricidad)
        assertEquals("pilas de 9v", o.single { "pilas" in it.textoSegmento }.textoSegmento)
        val usb = o.single { "usb" in it.textoSegmento }
        assertEquals("extension con 7 entradas y puerto usb y c", usb.textoSegmento)
        assertTrue(usb.producto.startsWith("extension"), usb.producto)
        assertTrue(o.all { it.precio == null }, o.filter { it.precio != null }.map { it.textoSegmento }.toString())
        listOf("pagos", "horario", "contact", "cariño", "---", "lees", "encontraras", "192", "renueva").forEach { w ->
            assertTrue(o.none { w in it.textoSegmento }, "«$w» en ${o.filter { w in it.textoSegmento }.map { it.textoSegmento }}")
        }
        assertTrue(o.none { it.producto == "coche" || it.producto == "carro" }, o.map { it.producto }.toString())
        assertTrue(o.any { it.textoSegmento == "pie de rey" })
        assertTrue(o.size <= 36, "salieron ${o.size}")
    }

    private val ram = "se vende ram de ddr3 de 2 gb de laptop\ncombo de teclado usb y mouse sin detalles\ntodo funciona al\ninteresados escribir al pv para mas informacion"

    @Test fun `una pieza de laptop y un combo de teclado son dos ofertas`() {
        val o = ofertas(ram)
        assertEquals(2, o.size, o.map { it.textoSegmento }.toString())
        assertTrue(o[0].productoBase != "laptop" && o[0].producto.startsWith("ram"), o[0].producto)
        assertTrue("usb" !in o[0].textoSegmento)
        assertTrue(o[1].producto.startsWith("combo de teclado"), o[1].producto)
        assertTrue("interesados" !in o[1].textoSegmento, o[1].textoSegmento)
    }

    @Test fun `la ram dentro de la ficha de una laptop no cambia la laptop`() {
        listOf("Laptop hp 8 gb de ram", "Laptop hp\n8 gb de ram\n256 de disco", "Vendo laptop con ram de 8 gb 300 usd").forEach {
            assertEquals(listOf("laptop"), ofertas(it).map { o -> o.productoBase }, it)
        }
    }

    @Test fun `la descripcion de un producto en varias lineas no se parte`() {
        listOf(
            "Refrigerador LG\n14 pies\ncolor gris\npoco uso",
            "Refrigerador LG\n14 pies\ncolor gris\npoco uso\nmotor nuevo\npuerta de cristal\ncontacto al pv",
            "Laptop hp\nteclado en español\ncamara web\npantalla de 15 pulgadas\nbateria nueva",
            "Laptop hp\ncombo de teclado y mouse de regalo",
            "Lavadora samsung\n8 kg\nblanca\ncomo nueva\ncon garantia\n300 usd",
        ).forEach { assertEquals(1, ofertas(it).size, "$it -> ${textos(it)}") }
    }

    @Test fun `dos productos con su descripcion son dos ofertas`() {
        val o = ofertas("Refrigerador LG\n14 pies\ncolor gris\npoco uso\nLavadora samsung\n8 kg\nblanca\ncomo nueva")
        assertEquals(listOf("refrigerador", "lavadora"), o.map { it.productoBase }, o.map { it.textoSegmento }.toString())
        assertTrue("gris" in o[0].textoSegmento && "blanca" in o[1].textoSegmento)
    }

    @Test fun `el precio de la linea siguiente sigue unido a su producto`() {
        val o = ofertas("Refrigerador LG\n14 pies\n300 usd\nLavadora samsung\nblanca\n250 usd")
        assertEquals(listOf(300.0, 250.0), o.map { it.precio?.valor })
        assertEquals(listOf("laptop" to 300.0), ofertas("Laptop hp\ncombo de teclado y mouse\n300 usd").map { it.productoBase to it.precio?.valor })
    }

    @Test fun `un horario o un pago no deja la lista pegada`() {
        val o = ofertas("Pilas aa\nCable usb\nMouse inalambrico\nLaptop\nAudifonos\nHorario 9:00 a 17:00\nPago en cup o zelle")
        assertEquals(listOf("pilas aa", "cable usb", "mouse inalambrico", "laptop", "audifonos"), o.map { it.textoSegmento })
    }

    @Test fun `en una lista las cajas y los adornos para tu casa tambien son articulos`() {
        val o = ofertas("Productos:\nPilas aa\ncajas de herramientas\nadornos para tu casa\nLaptop\nnueva en su caja\nproductos de peluqueria")
        assertEquals(listOf("pilas aa", "cajas de herramientas", "adornos para tu casa", "laptop nueva en su caja", "productos de peluqueria"), o.map { it.textoSegmento })
    }
}
