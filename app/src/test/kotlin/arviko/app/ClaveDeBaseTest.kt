package arviko.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.security.KeyStoreException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import net.zetetic.database.sqlcipher.SQLiteNotADatabaseException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** La «base» de estas pruebas es un archivo que empieza por la clave con la que se creó: SQLCipher no carga sin teléfono. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ClaveDeBaseTest {
    private class LlaveroDePrueba : Llavero {
        val llaves = mutableMapOf<String, SecretKey>()
        var fallosPendientes = 0
        var calladoSiempre = false
        var funciona = true
        override fun buscar(alias: String): SecretKey? {
            if (fallosPendientes > 0) { fallosPendientes--; throw KeyStoreException("ocupado") }
            return if (calladoSiempre) null else llaves[alias]
        }
        override fun crear(alias: String): SecretKey =
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { llaves[alias] = it }
        override fun responde() = funciona
    }

    private val c: Context = ApplicationProvider.getApplicationContext()
    private val llavero = LlaveroDePrueba()
    private val base: File get() = c.getDatabasePath("arviko.db")
    private val prefs get() = c.getSharedPreferences("seguridad", Context.MODE_PRIVATE)
    private var errorAlConstruir: Exception? = null

    @Before fun preparar() {
        base.parentFile!!.mkdirs()
        base.parentFile!!.listFiles()!!.forEach { it.delete() }
        prefs.edit().clear().commit()
        BaseCifrada.llavero = llavero; BaseCifrada.esperar = {}; BaseCifrada.cargar = {}; BaseCifrada.reiniciada = false
    }

    @After fun restablecer() { BaseCifrada.llavero = LlaveroAndroid; BaseCifrada.esperar = { Thread.sleep(it) } }

    private fun abrir(): String = BaseCifrada.abrir(c, { clave ->
        errorAlConstruir?.let { throw it }
        val k = String(clave)
        if (base.length() == 0L) base.writeText("$k|")
        if (!base.readText().startsWith("$k|")) throw SQLiteNotADatabaseException("file is not a database")
        base.readText().substringAfter('|')
    }, estaVacia = { it.isEmpty() }, cerrar = {})

    private fun conDatos() { abrir(); base.appendText("mis grupos"); File(base.path + "-wal").writeText("diario") }
    private fun apartados() = base.parentFile!!.listFiles()!!.filter { it.name.startsWith("arviko-no-legible-") }.map { it.name.substringAfter(".db") }.sorted()
    private fun noAbre() { try { abrir(); fail("Debía avisar de que ahora no se puede") } catch (e: BaseNoDisponible) { } }

    @Test fun `actualizacion normal, los datos se abren igual y la clave no cambia`() {
        conDatos()
        val clave = prefs.getString("clave_base_c", null)
        assertEquals("mis grupos", abrir())
        assertEquals(clave, prefs.getString("clave_base_c", null))
        assertEquals(setOf("arviko-base"), llavero.llaves.keys)
        assertFalse(BaseCifrada.reiniciada)
    }

    @Test fun `un fallo de un momento se reintenta y no se nota`() {
        conDatos()
        llavero.fallosPendientes = 2
        assertEquals("mis grupos", abrir())
        assertTrue(apartados().isEmpty())
    }

    @Test fun `un fallo que dura no toca nada y al pasar vuelven los datos`() {
        conDatos()
        val antes = base.readBytes(); val clave = prefs.all.toMap()
        llavero.fallosPendientes = 1000
        noAbre(); noAbre()
        assertArrayEquals(antes, base.readBytes()); assertEquals(clave, prefs.all); assertTrue(apartados().isEmpty())
        llavero.fallosPendientes = 0
        assertEquals("mis grupos", abrir())
        assertFalse(BaseCifrada.reiniciada)
    }

    @Test fun `el almacen dice que no hay llave pero no funciona, es pasajero`() {
        conDatos()
        val llave = llavero.llaves.toMap()
        llavero.calladoSiempre = true; llavero.funciona = false
        noAbre()
        assertEquals(llave, llavero.llaves); assertTrue(apartados().isEmpty())
        llavero.calladoSiempre = false
        assertEquals("mis grupos", abrir())
    }

    @Test fun `un error de disco al abrir no aparta nada`() {
        conDatos()
        errorAlConstruir = android.database.sqlite.SQLiteDiskIOException("disk I/O error")
        noAbre()
        errorAlConstruir = null
        assertTrue(apartados().isEmpty()); assertEquals("mis grupos", abrir())
    }

    @Test fun `llave perdida de verdad, se apartan juntas la base, su diario y su clave`() {
        conDatos()
        val clave = prefs.getString("clave_base_c", null)!!
        val llave = llavero.llaves.remove("arviko-base")!!
        assertEquals("", abrir())
        assertTrue(BaseCifrada.reiniciada)
        assertEquals(listOf("", "-wal"), apartados())
        assertTrue(prefs.all.filterKeys { it.startsWith("apartada_") }.values.single().toString().endsWith(clave))
        assertNotEquals(clave, prefs.getString("clave_base_c", null))
        llavero.llaves["arviko-base"] = llave
        assertEquals("mis grupos", abrir())
        assertEquals("diario", File(base.path + "-wal").readText())
        assertFalse(BaseCifrada.reiniciada); assertTrue(apartados().isEmpty())
        assertEquals("mis grupos", abrir())
    }

    @Test fun `archivos copiados de otro telefono, la llave de aqui no es la suya`() {
        conDatos()
        llavero.crear("arviko-base")
        assertEquals("", abrir())
        assertTrue(BaseCifrada.reiniciada); assertEquals(listOf("", "-wal"), apartados())
    }

    @Test fun `lo apartado no pisa los datos nuevos`() {
        conDatos()
        val llave = llavero.llaves.remove("arviko-base")!!
        abrir(); base.appendText("grupos nuevos")
        llavero.llaves["arviko-base"] = llave
        assertEquals("grupos nuevos", abrir()); assertEquals(listOf("", "-wal"), apartados())
    }

    @Test fun `base danada, se aparta con su clave y se empieza una nueva`() {
        conDatos()
        val clave = prefs.getString("clave_base_c", null)!!
        base.writeText("esto ya no es una base de datos")
        assertEquals("", abrir())
        assertEquals("esto ya no es una base de datos", base.parentFile!!.listFiles()!!.single { it.name.matches(Regex("arviko-no-legible-\\d+\\.db")) }.readText())
        assertTrue(prefs.all.filterKeys { it.startsWith("apartada_") }.values.single().toString().endsWith(clave))
        assertEquals("", abrir()); assertEquals(2, apartados().size)
    }

    @Test fun `base cifrada sin clave guardada no se sobrescribe`() {
        conDatos()
        prefs.edit().remove("clave_base_c").commit()
        assertEquals("", abrir()); assertEquals(listOf("", "-wal"), apartados())
    }

    @Test fun `empezar de cero guarda los datos y no destruye la llave de antes`() {
        conDatos()
        val llave = llavero.llaves["arviko-base"]
        llavero.fallosPendientes = 1000
        noAbre()
        BaseCifrada.empezarDeCero(c)
        llavero.fallosPendientes = 0
        assertEquals(llave, llavero.llaves["arviko-base"])
        assertEquals("mis grupos", abrir())
    }

    @Test fun `la app se cierra a mitad de apartar, no se separa la base de su diario`() {
        conDatos()
        val marca = 5L
        File(base.path + "-wal").renameTo(File(base.parentFile, "arviko-no-legible-$marca.db-wal"))
        prefs.edit().putLong("apartando", marca).putString("apartada_$marca", "llave|arviko-base|x").commit()
        assertEquals("mis grupos", abrir())
        assertEquals("diario", File(base.path + "-wal").readText()); assertTrue(apartados().isEmpty())
    }

    @Test fun `cifrar un texto nunca crea otra llave si ya hay una base`() {
        conDatos()
        llavero.calladoSiempre = true
        assertEquals(null, BaseCifrada.cifrarTexto(c, "arroz"))
        assertEquals(1, llavero.llaves.size)
    }
}
