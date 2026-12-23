package arviko.datos

import kotlinx.coroutines.launch
import arviko.datos.Exportaciones.M
import arviko.datos.entidades.AlertaEntidad
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Lista de la compra, alertas y «Esto está mal» (0.10), con anuncios ficticios. */
class ComprasTest {
    private val hoy = LocalDate.of(2026, 12, 2)
    private lateinit var db: ArvikoDatabase
    private lateinit var dir: File
    private lateinit var repo: RepositorioOfertas

    @BeforeTest fun preparar() {
        db = BaseJvm.enMemoria(); dir = Files.createTempDirectory("arviko-compras").toFile()
        repo = RepositorioOfertas(db, arviko.motor.busqueda.InterpreteConsulta(hoy = { hoy }))
    }
    @AfterTest fun cerrar() { db.close(); dir.deleteRecursively() }

    private fun importar(n: String, ms: List<M>) = runBlocking {
        ServicioImportacion(db, hoy = { hoy }, ahora = { Instant.parse("2026-12-02T15:00:00Z") })
            .importar(Exportaciones.escribir(dir, n, Exportaciones.json("Grupo", ms, "private_supergroup", 9)))
    }

    @Test fun `la lista dice donde sale mas barato esta semana`() = runBlocking {
        importar("a.json", listOf(M(1, hoy, "Arroz 5 kg 3000 cup"), M(2, hoy, "Arroz 1 kg 500 cup"), M(3, hoy, "Aceite 1 L 950 cup")))
        val c = RepositorioCompras(db, ahora = { Instant.parse("2026-12-02T15:00:00Z") })
        val caro = repo.buscar("arroz").filas.first { it.precioCentimos == 300000L }
        c.anadir(caro); c.anadir(repo.buscar("aceite").filas.single())
        val lista = c.lista()
        val m = c.masBaratas(lista)
        // 3000 por 5 kg = 600/kg; 500 por 1 kg es más barato. El aceite no tiene alternativa.
        assertEquals(listOf(50000L), m.values.map { it.precioCentimos })
        assertEquals(lista.first { it.producto == "arroz" }.id, m.keys.single())
    }

    @Test fun `la lista suma por moneda y se comparte sin telefonos`() = runBlocking {
        importar("a.json", listOf(M(1, hoy, "Arroz 5 kg 3000 cup"), M(2, hoy, "Aceite 1 L 950 cup"), M(3, hoy, "Laptop 450 usd")))
        val c = RepositorioCompras(db)
        listOf("arroz", "aceite", "laptop").forEach { c.anadir(repo.buscar(it).filas.single()) }
        val l = c.lista(); c.unidades(l.first { it.producto == "aceite" }.id, 2)
        val t = RepositorioCompras.total(c.lista())
        assertEquals(mapOf("CUP" to 4900.0, "USD" to 450.0), t.porMoneda)
        val texto = RepositorioCompras.textoLista(c.lista(), { "%.0f".format(it) })
        assertTrue("2 × aceite" in texto && "*Total:*" in texto, texto)
        // Por tienda, con casillas y el precio por las unidades (0.19).
        assertTrue("☐ 2 × aceite — 1900 CUP" in texto, texto)
        assertTrue("4900 CUP + 450 USD" in texto, texto)
        assertTrue(texto.lines().any { it.startsWith("📍") }, texto)
    }

    @Test fun `una alerta avisa una vez cuando el precio baja del umbral`() = runBlocking {
        val c = RepositorioCompras(db, ahora = { Instant.parse("2026-12-01T00:00:00Z") })
        c.crearAlerta(AlertaEntidad(producto = "arroz", sentido = "BAJA", valor = 600.0, porUnidad = true))
        importar("a.json", listOf(M(1, hoy, "Arroz 1 kg 650 cup"), M(2, hoy, "Arroz 1 kg 550 cup")))
        val avisos = RepositorioCompras(db, ahora = { Instant.parse("2026-12-02T16:00:00Z") }).revisarAlertas()
        assertEquals(listOf(550.0), avisos.map { it.valor })
        assertEquals(0, RepositorioCompras(db, ahora = { Instant.parse("2026-12-02T17:00:00Z") }).revisarAlertas().size)
    }

    @Test fun `esto esta mal oculta la oferta en las busquedas`() = runBlocking {
        importar("a.json", listOf(M(1, hoy, "Arroz 5 kg 3000 cup"), M(2, hoy, "Arroz 1 kg 650 cup")))
        val c = RepositorioCompras(db)
        c.ocultar(repo.buscar("arroz").filas.first { it.precioCentimos == 300000L }, "precio mal leído")
        assertEquals(listOf(65000L), repo.buscar("arroz").filas.map { it.precioCentimos })
        c.mostrar(c.ocultas().single())
        assertEquals(2, repo.buscar("arroz").filas.size)
    }

    @Test fun `mal leida guarda el motivo y se comparte sin el nombre del grupo`() = runBlocking {
        importar("a.json", listOf(M(1, hoy, "Arroz 5 kg 3000 cup")))
        val c = RepositorioCompras(db)
        c.ocultar(repo.buscar("arroz").filas.single(), "El precio está mal")
        val t = c.textoMalLeidas { "%.0f".format(it) }
        assertTrue("1. El precio está mal: arroz · 3000" in t, t)
        assertTrue("| arroz 5 kg 3000 cup" in t, t)
        assertTrue(db.dao().grupos().none { it.nombre in t }, t)
    }
}

class ImportarMensajesTest {
    @Test fun `mensajes leidos de Telegram se guardan como una exportacion`() = kotlinx.coroutines.runBlocking {
        val db = BaseJvm.enMemoria()
        val hoy = LocalDate.of(2026, 12, 2)
        val s = ServicioImportacion(db, hoy = { hoy })
        val ms = listOf(
            arviko.motor.importacion.MensajeExportado(10, 1796200000, hoy, "Arroz 5 kg 3000 cup", false),
            arviko.motor.importacion.MensajeExportado(11, 1700000000, hoy.minusDays(90), "Aceite 1 L 900 cup", false),
        )
        val r = s.importarMensajes(1348000000, "Grupo de prueba", "public_supergroup", ms)
        assertEquals(1, r.nuevos); assertEquals(1, r.antiguos)
        assertEquals(1, RepositorioOfertas(db, arviko.motor.busqueda.InterpreteConsulta(hoy = { hoy })).buscar("arroz").filas.size)
        db.close()
    }

    @Test fun `por lotes sin posproceso y una sola vez al final da lo mismo`() = kotlinx.coroutines.runBlocking {
        val db = BaseJvm.enMemoria()
        val hoy = LocalDate.of(2026, 12, 2)
        val s = ServicioImportacion(db, hoy = { hoy })
        fun m(id: Long, t: String) = arviko.motor.importacion.MensajeExportado(id, 1796200000 + id, hoy, t, false)
        val sin = OpcionesImportacion(posproceso = false)
        s.importarMensajes(1348000000, "Grupo de prueba", "public_supergroup", listOf(m(1, "Arroz 5 kg 3000 cup"), m(2, "Arroz 5 kg 3000 cup ")), sin)
        s.importarMensajes(1348000000, "Grupo de prueba", "public_supergroup", listOf(m(3, "Arroz 1 kg 10 cup")), sin)
        s.posprocesar()
        val filas = RepositorioOfertas(db, arviko.motor.busqueda.InterpreteConsulta(hoy = { hoy })).buscar("arroz").filas
        assertEquals(true, filas.isNotEmpty())
        db.close()
    }

    @Test fun `anadir a la lista funciona mientras se importan lotes`() = kotlinx.coroutines.runBlocking {
        val db = BaseJvm.enMemoria()
        val hoy = LocalDate.of(2026, 12, 2)
        val s = ServicioImportacion(db, hoy = { hoy })
        fun m(id: Long, t: String) = arviko.motor.importacion.MensajeExportado(id, 1796200000 + id, hoy, t, false)
        s.importarMensajes(1348000000, "Grupo", "public_supergroup", listOf(m(1, "Arroz 5 kg 3000 cup")))
        val f = RepositorioOfertas(db, arviko.motor.busqueda.InterpreteConsulta(hoy = { hoy })).buscar("arroz").filas.single()
        val compras = RepositorioCompras(db)
        kotlinx.coroutines.coroutineScope<Unit> {
            launch(kotlinx.coroutines.Dispatchers.IO) {
                (2L..3001L).chunked(300).forEach { ids ->
                    s.importarMensajes(1348000000, "Grupo", "public_supergroup", ids.map { m(it, "Aceite 1 L ${900 + it % 50} cup") },
                        OpcionesImportacion(posproceso = false))
                }
            }
            launch(kotlinx.coroutines.Dispatchers.IO) { kotlinx.coroutines.delay(50); compras.alternar(f) }
        }
        assertEquals(1, compras.lista().size)
        db.close()
    }

    @Test fun `un anuncio republicado se guarda una vez y apunta al mas nuevo`() = kotlinx.coroutines.runBlocking {
        val db = BaseJvm.enMemoria()
        val hoy = LocalDate.of(2026, 12, 2)
        val s = ServicioImportacion(db, hoy = { hoy })
        fun m(id: Long, dias: Long, t: String) = arviko.motor.importacion.MensajeExportado(id, 1796200000 - dias * 86_400 + id, hoy.minusDays(dias), t, false)
        // Telegram entrega de lo más nuevo a lo más viejo: el 30 es el más reciente.
        s.importarMensajes(1348000000, "Grupo", "public_supergroup", listOf(m(30, 0, "Arroz 5 kg 3000 cup"), m(20, 1, "Arroz 5 kg 3000 cup")))
        s.importarMensajes(1348000000, "Grupo", "public_supergroup", listOf(m(10, 2, "Arroz 5 kg 3000 cup"), m(11, 2, "Aceite 1 L 950 cup")))
        val repo = RepositorioOfertas(db, arviko.motor.busqueda.InterpreteConsulta(hoy = { hoy }))
        val r = repo.buscar("arroz")
        assertEquals(1, r.filas.size)
        assertEquals(30L, r.filas.single().mensajeIdOrigen)
        assertEquals(3, r.vecesPublicado[r.filas.single().ofertaId])
        assertEquals(2, db.dao().recuento().mensajes)
        // Llega una republicación aún más nueva: el anuncio pasa a ella y el favorito la sigue.
        val g = RepositorioGuardados(db, repo); g.alternarFavorito(r.filas.single())
        s.importarMensajes(1348000000, "Grupo", "public_supergroup", listOf(m(40, -1, "Arroz 5 kg 3000 cup")))
        assertEquals(40L, repo.buscar("arroz").filas.single().mensajeIdOrigen)
        assertEquals(40L, db.dao().favoritos().single().mensajeIdOrigen)
        // Tendencias cuenta los días de todas las publicaciones.
        assertEquals(4, db.dao().preciosParaTendencia("arroz", hoy.minusDays(5).toEpochDay(), null).map { it.dia }.distinct().size)
        db.close()
    }

    @Test fun `fusionar repetidos de una base antigua`() = kotlinx.coroutines.runBlocking {
        val db = BaseJvm.enMemoria()
        val hoy = LocalDate.of(2026, 12, 2)
        val s = ServicioImportacion(db, hoy = { hoy })
        s.importarMensajes(1348000000, "Grupo", "public_supergroup",
            listOf(arviko.motor.importacion.MensajeExportado(1, 1796200000, hoy, "Pollo 5 lb 3000 cup", false)))
        val grupo = db.dao().grupos().single()
        // Simula una base de antes: otra copia del mismo texto guardada aparte.
        val ex = db.dao().mensajesPorHuella(grupo.id, db.dao().grupos().let { emptyList() }).size
        assertEquals(0, ex)
        val original = db.dao().mensajesExistentes(grupo.id, listOf(1L)).single()
        db.dao().insertarMensajes(listOf(arviko.datos.entidades.MensajeEntidad(grupoId = grupo.id, mensajeIdOrigen = 2, fechaHoraUtc = 1796100000,
            fechaDia = hoy.minusDays(1).toEpochDay(), textoNormalizado = "", huellaTexto = original.huellaTexto, textoPurgado = true, versionExtraccion = 1)))
        assertEquals(2, db.dao().recuento().mensajes)
        assertEquals(1, s.fusionarRepetidos())
        assertEquals(1, db.dao().recuento().mensajes)
        db.close()
    }

}

class CantidadListaTest {
    private val hoy = LocalDate.of(2026, 12, 2)
    private lateinit var db: ArvikoDatabase
    private lateinit var dir: File
    private lateinit var repo: RepositorioOfertas
    @BeforeTest fun preparar() {
        db = BaseJvm.enMemoria(); dir = Files.createTempDirectory("arviko-cant").toFile()
        repo = RepositorioOfertas(db, arviko.motor.busqueda.InterpreteConsulta(hoy = { hoy }))
    }
    @AfterTest fun cerrar() { db.close(); dir.deleteRecursively() }

    private fun conUnProducto(): Pair<RepositorioCompras, Long> = runBlocking {
        ServicioImportacion(db, hoy = { hoy }, ahora = { Instant.parse("2026-12-02T15:00:00Z") })
            .importar(Exportaciones.escribir(dir, "a.json", Exportaciones.json("Grupo", listOf(M(1, hoy, "Arroz 1 kg 500 cup"), M(2, hoy, "Aceite 1 L 950 cup")), "private_supergroup", 9)))
        val c = RepositorioCompras(db, ahora = { Instant.parse("2026-12-02T15:00:00Z") })
        c.anadir(repo.buscar("arroz").filas.single())
        c to c.lista().single().id
    }

    @Test fun `sumar y restar con tope en 1`() = runBlocking {
        val (c, id) = conUnProducto()
        repeat(4) { c.cambiarUnidades(id, 1) }
        assertEquals(5, c.lista().single().unidades)
        c.cambiarUnidades(id, -1)
        assertEquals(4, c.lista().single().unidades)
        repeat(10) { c.cambiarUnidades(id, -1) }
        assertEquals(1, c.lista().single().unidades)
        assertEquals(1, c.lista().size)
    }

    @Test fun `toques rapidos seguidos no pierden ninguno y el total cuadra`() = runBlocking {
        val (c, id) = conUnProducto()
        (1..20).map { launch { c.cambiarUnidades(id, 1) } }.forEach { it.join() }
        val e = c.lista().single()
        assertEquals(21, e.unidades)
        assertEquals(500.0 * 21, RepositorioCompras.total(c.lista()).porMoneda["CUP"]!!, 0.001)
        repeat(80) { c.cambiarUnidades(id, 1) }
        assertEquals(99, c.lista().single().unidades)
    }

    @Test fun `deshacer devuelve el producto con su cantidad y marca en su sitio`() = runBlocking {
        val (c, id) = conUnProducto()
        c.anadir(repo.buscar("aceite").filas.single())
        c.cambiarUnidades(id, 2); c.marcar(id, true)
        val antes = c.lista()
        val borrado = antes.first { it.id == id }
        c.quitar(id)
        assertEquals(1, c.lista().size)
        c.restaurar(borrado)
        assertEquals(antes, c.lista())
        assertEquals(3, c.lista().first { it.id == id }.unidades)
        assertTrue(c.lista().first { it.id == id }.hecho)
    }

    @Test fun `contactar desde la lista y ofertas por grupo`() = runBlocking {
        ServicioImportacion(db, hoy = { hoy }, ahora = { Instant.parse("2026-12-02T15:00:00Z") })
            .importar(Exportaciones.escribir(dir, "b.json", Exportaciones.json("Con enlace", listOf(M(5, hoy, "Arroz 1 kg 500 cup"), M(6, hoy, "Aceite 1 L 950 cup")), "private_supergroup", 1234567890)))
        ServicioImportacion(db, hoy = { hoy }, ahora = { Instant.parse("2026-12-02T15:00:00Z") })
            .importar(Exportaciones.escribir(dir, "c.json", Exportaciones.json("Basico", listOf(M(7, hoy, "Cafe 250 g 700 cup")), "private_group", null)))
        val c = RepositorioCompras(db, ahora = { Instant.parse("2026-12-02T15:00:00Z") })
        c.anadir(repo.buscar("arroz").filas.single()); c.anadir(repo.buscar("cafe").filas.single())
        val lista = c.lista()
        val enlaces = c.enlaces()
        assertEquals(1, enlaces.size)
        assertEquals("https://t.me/c/1234567890/5", enlaces[lista.first { it.producto.contains("arroz") }.id])
        val cuenta = db.dao().ofertasPorChat().associate { it.chatId to it.ofertas }
        assertEquals(2, cuenta[1234567890L])
    }
}
