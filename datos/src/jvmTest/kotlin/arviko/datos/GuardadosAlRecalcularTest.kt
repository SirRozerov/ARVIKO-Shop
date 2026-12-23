package arviko.datos

import androidx.room.useWriterConnection
import androidx.room.execSQL
import arviko.datos.Exportaciones.M
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Lo guardado sigue al mismo producto aunque el lector parta el anuncio de otra forma. */
class GuardadosAlRecalcularTest {
    private val hoy = LocalDate.of(2026, 12, 2)
    private lateinit var db: ArvikoDatabase
    private lateinit var dir: File
    private lateinit var repo: RepositorioOfertas

    @BeforeTest fun preparar() {
        db = BaseJvm.enMemoria(); dir = Files.createTempDirectory("arviko-reubicar").toFile()
        repo = RepositorioOfertas(db, arviko.motor.busqueda.InterpreteConsulta(hoy = { hoy }))
    }
    @AfterTest fun cerrar() { db.close(); dir.deleteRecursively() }

    private fun servicio() = ServicioImportacion(db, hoy = { hoy }, ahora = { Instant.parse("2026-12-02T15:00:00Z") })
    private suspend fun importar(n: String, texto: String) =
        servicio().importar(Exportaciones.escribir(dir, n, Exportaciones.json("Grupo", listOf(M(1, hoy, texto)), "private_supergroup", 7)))
    private suspend fun sql(vararg s: String) = db.useWriterConnection { c -> s.forEach { c.execSQL(it) } }

    /** Deja la base como la habría dejado un lector que no separaba el arroz. */
    private suspend fun simularLectorViejo() = sql(
        "DELETE FROM oferta WHERE indice = 0", "UPDATE oferta SET indice = indice - 1", "UPDATE mensaje SET version_extraccion = 1")

    @Test fun `favorito, lista y oculta siguen al mismo producto tras recalcular`() = runBlocking {
        importar("a.json", "Arroz 5 kg 3000 cup\nAceite 1 L 950 cup\nAzucar 1 kg 700 cup\nCafe 250 g 1200 cup")
        simularLectorViejo()
        val g = RepositorioGuardados(db, repo); val c = RepositorioCompras(db)
        g.alternarFavorito(repo.buscar("aceite").filas.single())
        c.anadir(repo.buscar("azucar").filas.single())
        c.ocultar(repo.buscar("cafe").filas.single(), "precio mal leído")
        servicio().recalcular()
        assertEquals(listOf("aceite"), g.favoritas().map { it.producto })
        val azucar = repo.buscar("azucar").filas.single()
        assertEquals(azucar.indice, c.lista().single().indice)
        assertEquals(0, repo.buscar("cafe").filas.size)
        assertEquals(1, repo.buscar("arroz").filas.size)
        assertEquals(0, g.noDisponibles().size)
    }

    @Test fun `lo que ya no se reconoce se conserva sin señalar a otro producto`() = runBlocking {
        importar("a.json", "Arroz 5 kg 3000 cup\nAceite 1 L 950 cup\nAzucar 1 kg 700 cup")
        val g = RepositorioGuardados(db, repo)
        g.alternarFavorito(repo.buscar("aceite").filas.single())
        importar("b.json", "Arroz 5 kg 3000 cup\nCafe 250 g 1200 cup\nAzucar 1 kg 700 cup")
        assertEquals(0, g.favoritas().size)
        assertEquals(listOf("aceite"), g.favoritosPerdidos().map { it.producto })
    }

    @Test fun `si el vendedor edita el anuncio el favorito sigue al producto`() = runBlocking {
        importar("a.json", "Arroz 5 kg 3000 cup\nAceite 1 L 950 cup")
        val g = RepositorioGuardados(db, repo)
        g.alternarFavorito(repo.buscar("aceite").filas.single())
        importar("b.json", "Azucar 1 kg 700 cup\nArroz 5 kg 3000 cup\nAceite 1 L 900 cup")
        assertEquals(listOf("aceite" to 90000L), g.favoritas().map { it.producto to it.precioCentimos })
    }

    @Test fun `dos favoritos perdidos en la misma posicion se conservan los dos`() = runBlocking {
        importar("a.json", "Aceite 1 L 950 cup\nArroz 5 kg 3000 cup")
        val g = RepositorioGuardados(db, repo)
        g.alternarFavorito(repo.buscar("aceite").filas.single())
        importar("b.json", "Cafe 250 g 1200 cup\nArroz 5 kg 3000 cup")
        g.alternarFavorito(repo.buscar("cafe").filas.single())
        importar("c.json", "Azucar 1 kg 700 cup\nArroz 5 kg 3000 cup")
        assertEquals(setOf("aceite", "cafe"), g.favoritosPerdidos().map { it.producto }.toSet())
    }

    private fun o(i: Int, p: String, precio: Long?) = OfertaReconocible(1, 1, 1, i, p, precio, "CUP", null)

    @Test fun `empareja por nombre y precio, y corrige precios mal leidos`() {
        assertEquals(mapOf(0 to 0, 1 to 2), GuardadosAlRecalcular.emparejar(
            listOf(o(0, "cable", 500), o(1, "pan", 100)), listOf(o(0, "cable", 500), o(1, "mouse", 800), o(2, "pan", 100))))
        assertEquals(mapOf(0 to 0, 1 to 1), GuardadosAlRecalcular.emparejar(
            listOf(o(0, "refrigerador", 150), o(1, "pan", 100)), listOf(o(0, "refrigerador", 150_000), o(1, "pan", 100))))
        assertEquals(mapOf(0 to 1, 1 to 0), GuardadosAlRecalcular.emparejar(
            listOf(o(0, "combo (lavadora, telefono)", 300), o(1, "pan", 100)), listOf(o(0, "pan", 100), o(1, "lavadora", 300))))
    }

    @Test fun `lo guardado de un catalogo sin precios sigue aunque el nombre se alargue`() {
        assertEquals(mapOf(0 to 0, 1 to 2, 2 to 3, 3 to 4), GuardadosAlRecalcular.emparejar(
            listOf(o(0, "pilas", null), o(1, "puerta madera", null), o(2, "clips carro", null), o(3, "juego muebles acolchonado", null)),
            listOf(o(0, "pilas", null), o(1, "paquetes de ligas", null), o(2, "puerta de madera", null), o(3, "clips de carro", null),
                o(4, "juego de muebles acolchonado en rojo", null), o(5, "clips de carro en forma de ligare", null))))
        assertEquals(mapOf(0 to 0), GuardadosAlRecalcular.emparejar(listOf(o(0, "laptop", null)),
            listOf(o(0, "ram de laptop", null), o(1, "combo de teclado usb y mouse", null))))
    }
}
