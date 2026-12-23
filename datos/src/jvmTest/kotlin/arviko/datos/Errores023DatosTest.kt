package arviko.datos

import androidx.room.execSQL
import androidx.room.useWriterConnection
import arviko.datos.entidades.AlertaEntidad
import arviko.motor.busqueda.InterpreteConsulta
import arviko.motor.importacion.MensajeExportado
import arviko.motor.modelo.DiaCuba
import kotlinx.coroutines.runBlocking
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Revisión de errores de la 0.23.0 (22 dic 2026): búsqueda, avisos de noche y «bajó de precio». */
class Errores023DatosTest {
    private val hoy = LocalDate.of(2026, 12, 21)
    private lateinit var db: ArvikoDatabase
    private lateinit var repo: RepositorioOfertas
    private var siguiente = 1L

    @BeforeTest fun preparar() { db = BaseJvm.enMemoria(); repo = RepositorioOfertas(db, InterpreteConsulta(hoy = { hoy })) }
    @AfterTest fun cerrar() { db.close() }

    private fun enCuba(dia: LocalDate, h: Int, m: Int = 0): Instant = LocalDateTime.of(dia.year, dia.month, dia.dayOfMonth, h, m).atZone(DiaCuba.ZONA).toInstant()
    private fun msj(t: String, cuando: Instant = enCuba(hoy, 10)) =
        MensajeExportado(siguiente++, cuando.epochSecond, cuando.atZone(DiaCuba.ZONA).toLocalDate(), t, false)
    private suspend fun publicar(vararg m: MensajeExportado) =
        ServicioImportacion(db, hoy = { hoy }).importarMensajes(1348000000, "Grupo", "public_supergroup", m.toList())
    private suspend fun nombres(t: String) = repo.buscar(t).filas.map { it.producto }
    private suspend fun precios(t: String) = repo.buscar(t).filas.map { (it.precioCentimos ?: error("«$t»: ${it.producto} sin precio, ${it.avisos}")) / 100 }.sorted()

    @Test fun `memoria usb no trae micro sd ni cajas de musica`() = runBlocking {
        publicar(msj("Electrónica disponible\nCable tipo C en 5 usd\nMouse inalámbrico en 8 usd\nmicro sd de 32gb en 6 usd\n" +
            "Power bank de 10000ma en 25 usd\nCajas de música con bluetooth y puerto usb para memoria en 40 usd\nAudífonos bluetooth en 15 usd"),
            msj("Pendrive 32gb en 9 usd"), msj("memoria flash 64gb en 11 usd"), msj("memoria 16gb en 4 usd"))
        assertEquals(listOf(4L, 9L, 11L), precios("memoria usb"))
        assertEquals(listOf("micro sd" to 600L), repo.buscar("micro sd").filas.map { it.producto to it.precioCentimos })
        listOf("mouse", "mause").forEach { assertEquals(listOf(8L), precios(it), it) }
    }

    @Test fun `todas las palabras de la busqueda cuentan`() = runBlocking {
        publicar(msj("Moto suzuki 2500 usd"), msj("Batería de moto 60 usd"), msj("Tanque de agua 90 usd"), msj("Agua mineral 200 cup"),
            msj("Cargador iphone 20 usd"), msj("Cargador tipo c 10 usd\nFunda iphone 5 usd"), msj("iPhone 13 pro 350 usd"), msj("iPhone 12 130 usd"),
            msj("Leche sin lactosa 1 l 900 cup"), msj("Leche entera 1 l 700 cup"), msj("Champú sin sal 1500 cup"), msj("Champú sedal 1100 cup"),
            msj("Laptop hp 300 usd"), msj("PC gamer 500 usd"), msj("Té verde 400 cup"), msj("Arroz 1 kg 600 cup te lo llevo"))
        assertEquals(listOf(60L), precios("batería de moto"))
        assertEquals(listOf(90L), precios("tanque de agua"))
        assertEquals(listOf(20L), precios("cargador iphone"))
        assertEquals(listOf(350L), precios("iphone 13"))
        assertEquals(listOf(900L), precios("leche sin lactosa"))
        assertEquals(listOf(1500L), precios("champú sin sal"))
        assertEquals(listOf(300L, 500L), precios("pc"))
        assertEquals(listOf(400L), precios("té"))
        assertEquals(listOf(700L, 900L), precios("leche"))
    }

    @Test fun `si nadie anuncia el detalle pedido se ofrece el producto y se dice`() = runBlocking {
        publicar(msj("Cargador tipo c 10 usd"), msj("Leche entera 1 l 700 cup"))
        repo.buscar("cargador iphone").let { r -> assertEquals(1, r.filas.size); assertTrue(r.mensajes.any { "iphone" in it }, r.mensajes.toString()) }
        assertEquals(0, repo.buscar("leche sin lactosa").filas.size)
    }

    @Test fun `una busqueda enorme conserva las mas baratas y las mas nuevas`() = runBlocking {
        val lote = (1..5200).map { n -> msj("Arroz $n kg ${100_000 + n} cup", enCuba(hoy.minusDays(3), 10).plusSeconds(n.toLong())) } +
            msj("Arroz 1 kg 500 cup", enCuba(hoy, 11))
        publicar(*lote.toTypedArray())
        assertEquals(50_000L, repo.buscar("arroz", 5).filas.first().precioCentimos)
        val porFecha = InterpreteConsulta(hoy = { hoy }).interpretar("comida").copy(orden = arviko.motor.busqueda.Orden.FECHA)
        assertEquals(50_000L, repo.buscar(porFecha, 5).filas.first().precioCentimos)
    }

    @Test fun `una alerta revisada a las ocho y cinco avisa de lo publicado a las ocho y cuarto`() = runBlocking {
        fun compras(t: Instant) = RepositorioCompras(db, ahora = { t })
        compras(enCuba(hoy, 12)).crearAlerta(AlertaEntidad(producto = "arroz", sentido = "BAJA", valor = 600.0, porUnidad = true))
        assertEquals(0, compras(enCuba(hoy, 20, 5)).revisarAlertas().size)
        publicar(msj("Arroz 1 kg 500 cup", enCuba(hoy, 20, 15)))
        assertEquals(listOf(500.0), compras(enCuba(hoy, 21)).revisarAlertas().map { it.valor })
        assertEquals(0, compras(enCuba(hoy, 22)).revisarAlertas().size)
    }

    @Test fun `bajo de precio tambien avisa de noche`() = runBlocking {
        publicar(msj("Aceite 1 L 1000 cup"))
        val g = RepositorioGuardados(db, repo)
        g.alternarFavorito(repo.buscar("aceite").filas.single())
        publicar(msj("Aceite 1 L 800 cup", enCuba(hoy, 20, 15)))
        assertEquals(1, g.bajadasDeFavoritos(enCuba(hoy, 20, 5).epochSecond).size)
    }

    @Test fun `no se comparan cantidades distintas`() = runBlocking {
        publicar(msj("Pollo 10 lb 4500 cup", enCuba(hoy.minusDays(20), 10)), msj("Queso 1500 cup", enCuba(hoy.minusDays(20), 10)))
        val g = RepositorioGuardados(db, repo); val c = RepositorioCompras(db, ahora = { enCuba(hoy, 12) })
        listOf("pollo", "queso").forEach { val f = repo.buscar(it).filas.single(); g.alternarFavorito(f); c.anadir(f) }
        publicar(msj("Pollo 1 lb 600 cup"), msj("Queso 1 lb 900 cup"))
        assertEquals(0, c.masBaratas(c.lista()).size)
        assertEquals(0, g.bajadasDeFavoritos(enCuba(hoy.minusDays(1), 12).epochSecond).size)
        publicar(msj("Pollo 5 lb 2000 cup"))
        assertEquals(listOf(200_000L), c.masBaratas(c.lista()).values.map { it.precioCentimos })
        db.dao().borrarMensajesPorId(listOf(1))
        assertEquals(0, g.bajadasDeFavoritos(enCuba(hoy.minusDays(1), 12).epochSecond).size)
    }

    private val electricidad = "en d to 192 tenemos\nsistemas fotovoltaicos y solares\ncable para inversor\npilas de 9v\npaquetes de ligas\nbase con socket\n" +
        "extension con 7 entradas y puerto usb y c\n---\npagos en mn usd zelle\nhorario 7:30 a m 7:30 p m\ncontacto"
    private val ram = "se vende ram de ddr3 de 2 gb de laptop\ncombo de teclado usb y mouse sin detalles\ntodo funciona al\ninteresados escribir al pv para mas informacion"

    @Test fun `en una lista sin precios usb trae solo lo que lleva usb`() = runBlocking {
        publicar(msj(electricidad), msj(ram), msj("Laptop hp 300 usd"), msj("Pilas recargables por usb 10 usd"))
        assertEquals(setOf("extension con 7 entradas y puerto usb", "combo de teclado usb y mouse", "pilas"), nombres("usb").toSet())
        assertEquals(3, nombres("usb").size)
        assertEquals(listOf("laptop"), nombres("laptop"))
        assertEquals(listOf("pilas", "pilas"), nombres("pilas"))
    }

    @Test fun `mientras se recalcula no se mira la linea de otro producto`() = runBlocking {
        publicar(msj("Cable usb 5 usd\nPilas aa 300 cup\nLaptop 200 usd"))
        // Como lo dejó un lector que no separaba el cable: las pilas en la posición 0.
        db.useWriterConnection { c ->
            c.execSQL("DELETE FROM oferta WHERE indice = 0"); c.execSQL("UPDATE oferta SET indice = indice - 1"); c.execSQL("UPDATE mensaje SET version_extraccion = 1")
        }
        assertEquals(emptyList(), nombres("usb"))
    }
}
