package arviko.app.telegram

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import arviko.app.LlaveroAndroid
import arviko.app.Llavero
import arviko.app.LlaveroNoDisponible
import java.io.File
import java.security.KeyStoreException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** La clave de la sesión de Telegram con un almacén de claves simulado: sin cuenta, sin red y sin TDLib. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ClaveSesionTest {
    private class LlaveroDePrueba : Llavero {
        val llaves = mutableMapOf<String, SecretKey>()
        var fallosPendientes = 0
        var callado = false
        var funciona = true
        override fun buscar(alias: String): SecretKey? {
            if (fallosPendientes > 0) { fallosPendientes--; throw KeyStoreException("ocupado") }
            return if (callado) null else llaves[alias]
        }
        override fun crear(alias: String): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().also { llaves[alias] = it }
        override fun responde() = funciona
    }

    private val c: Context = ApplicationProvider.getApplicationContext()
    private val llavero = LlaveroDePrueba()
    private val prefs get() = c.getSharedPreferences("telegram", Context.MODE_PRIVATE)
    private val sesion get() = File(c.filesDir, "tdlib/td.binlog")
    private val apartadas get() = c.filesDir.listFiles()!!.filter { it.name.startsWith("tdlib-no-legible-") }
    private val propias = Claves.Par(12345, "0123456789abcdef0123456789abcdef")

    @Before fun preparar() {
        c.filesDir.listFiles()!!.forEach { it.deleteRecursively() }
        prefs.edit().clear().commit()
        Claves.llavero = llavero; Claves.esperar = {}
    }
    @After fun restablecer() { Claves.llavero = LlaveroAndroid; Claves.esperar = { Thread.sleep(it) } }

    private fun conectado(): ByteArray {
        val k = Claves.deLaSesion(c)
        Claves.guardar(c, propias)
        prefs.edit().putStringSet("grupos", setOf("1", "2")).commit()
        sesion.parentFile!!.mkdirs(); sesion.writeText("sesion")
        return k
    }
    private fun noDisponible() { try { Claves.deLaSesion(c); fail("Debía avisar de que ahora no se puede") } catch (e: LlaveroNoDisponible) { } }

    @Test fun `quien actualiza sigue conectado con la misma clave`() {
        val k = conectado(); val antes = prefs.all.toMap()
        assertArrayEquals(k, Claves.deLaSesion(c))
        assertEquals(antes, prefs.all); assertEquals(setOf("arviko-telegram"), llavero.llaves.keys)
        assertEquals(propias, Claves.propias(c)); assertTrue(sesion.exists())
    }

    @Test fun `la clave sin cifrar de versiones muy viejas se conserva`() {
        val k = ByteArray(32) { it.toByte() }
        prefs.edit().putString("clave", android.util.Base64.encodeToString(k, android.util.Base64.NO_WRAP)).commit()
        assertArrayEquals(k, Claves.deLaSesion(c)); assertFalse(prefs.contains("clave"))
        assertArrayEquals(k, Claves.deLaSesion(c))
    }

    @Test fun `un fallo de un momento no se nota`() {
        val k = conectado(); llavero.fallosPendientes = 2
        assertArrayEquals(k, Claves.deLaSesion(c)); assertTrue(sesion.exists())
    }

    @Test fun `un fallo que dura no toca la sesion y al pasar sigue conectado`() {
        val k = conectado(); val antes = prefs.all.toMap()
        llavero.fallosPendientes = 1000
        noDisponible(); noDisponible()
        assertEquals(antes, prefs.all); assertEquals("sesion", sesion.readText()); assertTrue(apartadas.isEmpty())
        llavero.fallosPendientes = 0
        assertArrayEquals(k, Claves.deLaSesion(c)); assertEquals(propias, Claves.propias(c))
    }

    @Test fun `si el almacen calla pero no funciona, no se crea otra llave`() {
        val k = conectado(); val llaves = llavero.llaves.toMap()
        llavero.callado = true; llavero.funciona = false
        noDisponible()
        assertNull(Claves.propias(c))
        try { Claves.guardar(c, propias); fail("Guardar no puede sustituir la llave") } catch (e: LlaveroNoDisponible) { }
        assertEquals(llaves, llavero.llaves)
        llavero.callado = false
        assertArrayEquals(k, Claves.deLaSesion(c))
    }

    @Test fun `llave perdida de verdad, la sesion se aparta con su clave y se entra de nuevo`() {
        val k = conectado(); val guardada = prefs.getString("clave_c", null)!!
        llavero.llaves.clear()
        val nueva = Claves.deLaSesion(c)
        assertFalse(k.contentEquals(nueva)); assertFalse(sesion.exists())
        assertEquals("sesion", File(apartadas.single(), "td.binlog").readText())
        assertTrue(prefs.all.filterKeys { it.startsWith("sesion_apartada_") }.values.single().toString().endsWith(guardada))
        assertEquals(setOf("1", "2"), prefs.getStringSet("grupos", null))
        assertArrayEquals(nueva, Claves.deLaSesion(c))
        assertNull(Claves.propias(c)); Claves.guardar(c, propias); assertEquals(propias, Claves.propias(c))
        assertArrayEquals(nueva, Claves.deLaSesion(c))
    }

    @Test fun `datos copiados de otro telefono, se entra de nuevo`() {
        conectado(); llavero.crear("arviko-telegram")
        val nueva = Claves.deLaSesion(c)
        assertEquals(1, apartadas.size); assertArrayEquals(nueva, Claves.deLaSesion(c))
    }

    @Test fun `tras cerrar sesion a proposito se vuelve a entrar sin apartar nada`() {
        conectado()
        // Lo que hace TDLib al cerrar sesión: borra sus archivos.
        sesion.delete()
        Claves.deLaSesion(c)
        assertFalse(sesion.exists()); assertTrue(apartadas.isEmpty())
        Claves.borrar(c); assertNull(Claves.propias(c))
    }
}
