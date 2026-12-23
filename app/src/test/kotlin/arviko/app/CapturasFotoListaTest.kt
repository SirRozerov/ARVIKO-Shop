package arviko.app

import androidx.test.core.app.ApplicationProvider
import arviko.datos.entidades.ElementoListaEntidad
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Dibuja de verdad la foto de la lista (con Canvas nativo) y guarda las capturas junto a los bocetos. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = android.app.Application::class)
class CapturasFotoListaTest {
    private val salida = File(System.getProperty("arviko.capturas") ?: "build/capturas-foto").also { it.mkdirs() }

    private fun e(i: Int, nombre: String, precio: Long?, moneda: String?, hecho: Boolean = false) =
        ElementoListaEntidad(i.toLong(), 1, i.toLong(), 0, nombre, precio, moneda, "Compraventa Centro Habana", 1 + i % 3, hecho, 0)

    private fun foto(nombre: String, lista: List<ElementoListaEntidad>, agotados: Set<Long> = emptySet(), tasa: Double? = null) {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val plan = FotoLista.planificar(lista, agotados, "22 de diciembre", { String.format(java.util.Locale.forLanguageTag("es-ES"), "%,.0f", it) }, { it }, tasa)
        plan.paginas.indices.forEach { p ->
            val b = FotoLista.dibujar(c, plan, p, 540)
            assertTrue(b.width == 540 && b.height > 200)
            File(salida, "foto-$nombre-${p + 1}de${plan.paginas.size}.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private val productos = listOf("arroz", "huevos", "aceite", "leche", "pollo", "cafe", "usb", "detergente", "ventilador", "paracetamol")

    private fun lista(n: Int) = (1..n).map { e(it, productos[it % productos.size] + if (it > 10) " $it" else "", 100_000L * (1 + it % 7), "CUP") }

    @Test fun uno() = foto("1-producto", lista(1))
    @Test fun seis() = foto("6-productos", lista(6), tasa = 400.0)
    @Test fun veinte() = foto("20-productos", lista(20))
    @Test fun veintiuno() = foto("21-productos", lista(21))
    @Test fun cuarentaYCinco() = foto("45-productos", lista(45))
    @Test fun casosRaros() = foto("casos-raros", listOf(
        e(1, "arroz", 300_000, "CUP"), e(2, "usb 32 gb", 1_200, "USD"), e(3, "pan", null, null),
        e(4, "aceite", 95_000, "CUP", hecho = true), e(5, "leche en polvo agotada", 190_000, "CUP"),
        e(6, "Muslo de pollo congelado llamar al +53 5123 4567 @vendedor t.me/algo con entrega a domicilio gratis hoy", 1_250_000, "CUP"),
    ), agotados = setOf(5L), tasa = 400.0)

    @Test fun guardarGeneraArchivosDe1080() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val plan = FotoLista.planificar(lista(21), emptySet(), "22 de diciembre", { it.toString() }, { it }, null)
        val archivos = FotoLista.guardar(c, plan)
        assertTrue(archivos.size == 2)
        archivos.forEach {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(it.path, o)
            assertTrue("ancho ${o.outWidth}", o.outWidth == 1080)
        }
        val plan2 = FotoLista.planificar(lista(1), emptySet(), "22 de diciembre", { it.toString() }, { it }, null)
        assertTrue(FotoLista.guardar(c, plan2).size == 1)
        assertTrue(java.io.File(c.cacheDir, "compartir").listFiles()!!.count { it.name.startsWith("lista-") } == 1)
    }
}
