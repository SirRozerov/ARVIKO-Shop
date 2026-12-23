package arviko.app

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.KeyStoreException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** El almacén de claves del teléfono. Separado para poder probar sus fallos sin un teléfono. */
internal interface Llavero {
    /** Null si no hay llave con ese nombre; el almacén también puede devolver null cuando falla un momento. */
    fun buscar(alias: String): SecretKey?
    /** Sustituye a la que hubiera con ese nombre: lo cifrado con ella ya no se podría abrir. */
    fun crear(alias: String): SecretKey
    /** El almacén funciona ahora mismo, comprobado con una llave que no protege nada. */
    fun responde(): Boolean
}

internal object LlaveroAndroid : Llavero {
    private const val DE_PRUEBA = "arviko-comprobacion"

    override fun buscar(alias: String): SecretKey? =
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(alias, null) as? SecretKey

    override fun crear(alias: String): SecretKey {
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        return g.generateKey()
    }

    override fun responde(): Boolean = runCatching { crear(DE_PRUEBA); buscar(DE_PRUEBA)?.let(::sirve) == true }.getOrDefault(false)
}

/** La llave cifra y descifra: si aun así no abre un dato, ese dato se cifró con otra. */
internal fun sirve(llave: SecretKey): Boolean = runCatching {
    val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, llave) }
    val cifrado = c.doFinal(byteArrayOf(7))
    Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, llave, GCMParameterSpec(128, c.iv)) }.doFinal(cifrado).single() == 7.toByte()
}.getOrDefault(false)

/** El almacén de claves no responde ahora mismo. No se ha perdido nada: basta con volver a intentarlo. */
class LlaveroNoDisponible(causa: Throwable? = null) : Exception("El teléfono no dejó usar la clave guardada.", causa)

/** La llave que cifró un dato ya no existe: ese dato no se podrá abrir. */
internal class LlavePerdida : Exception()

/** AES-GCM con una llave del almacén: «iv:datos» en Base64. */
internal object Cifrado {
    fun cifrar(llave: SecretKey, datos: ByteArray): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, llave) }
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(c.doFinal(datos), Base64.NO_WRAP)
    }

    fun descifrar(llavero: Llavero, alias: String, guardado: String): ByteArray {
        val (iv, datos) = guardado.split(':', limit = 2)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, llavero.buscar(alias) ?: throw KeyStoreException("sin llave"), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        return c.doFinal(Base64.decode(datos, Base64.NO_WRAP))
    }

    /** Descifra reintentando. Lanza [LlavePerdida] solo si no hay remedio y [LlaveroNoDisponible] si es un fallo pasajero. */
    fun descifrarConPaciencia(llavero: Llavero, alias: String, guardado: String, esperar: (Long) -> Unit): ByteArray {
        var fallo: Exception? = null
        for (pausa in longArrayOf(0, 150, 400, 900)) {
            if (pausa > 0) esperar(pausa)
            try { return descifrar(llavero, alias, guardado) } catch (e: Exception) { fallo = e }
        }
        if (!bienFormado(guardado) || llavePerdida(llavero, alias, fallo)) throw LlavePerdida()
        throw LlaveroNoDisponible(fallo)
    }

    private fun bienFormado(s: String): Boolean = s.count { it == ':' } == 1 &&
        s.split(':').all { runCatching { Base64.decode(it, Base64.NO_WRAP).size >= 12 }.getOrDefault(false) }

    /** Perdida de verdad, no un fallo pasajero: el almacén funciona y la llave no está o no es la que cifró el dato. */
    private fun llavePerdida(llavero: Llavero, alias: String, fallo: Exception?): Boolean {
        if (fallo is KeyPermanentlyInvalidatedException) return true
        val llave = try { llavero.buscar(alias) } catch (e: Exception) { return false }
        if (llave == null) return llavero.responde() && runCatching { llavero.buscar(alias) == null }.getOrDefault(false)
        return fallo is AEADBadTagException && sirve(llave)
    }
}

/** Los datos están, pero ahora no se pueden abrir. No se ha apartado ni borrado nada: basta con volver a intentarlo. */
class BaseNoDisponible(causa: Throwable?) : Exception("El teléfono no dejó abrir los datos guardados. Siguen ahí.", causa)
