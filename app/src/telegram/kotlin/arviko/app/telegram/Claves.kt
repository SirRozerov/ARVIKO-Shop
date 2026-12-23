package arviko.app.telegram

import android.content.Context
import android.util.Base64
import arviko.app.BuildConfig
import arviko.app.Cifrado
import arviko.app.LlavePerdida
import arviko.app.Llavero
import arviko.app.LlaveroAndroid
import arviko.app.LlaveroNoDisponible
import java.security.SecureRandom

/**
 * Las claves de Telegram (api_id y api_hash) son de cada persona: las crea en my.telegram.org y
 * las pega en la app. Se guardan cifradas con una llave del Keystore de Android, que no sale del
 * teléfono. Así el APK no lleva claves de nadie y se puede publicar. Decisión del proyecto (3 dic 2026).
 */
object Claves {
    data class Par(val apiId: Int, val apiHash: String)

    private const val ALIAS = "arviko-telegram"
    private val HASH = Regex("(?i)\\b([0-9a-f]{32})\\b")

    /** Saca api_id y api_hash de un texto pegado; null si falta alguno (ver [arviko.datos.CodigosTelegram]). */
    fun detectar(texto: String): Par? = arviko.datos.CodigosTelegram.detectar(texto).let { c ->
        val id = c.apiId; val h = c.apiHash
        if (id != null && h != null) Par(id, h) else null
    }

    fun validas(id: String, hash: String): Par? {
        val i = id.trim().toIntOrNull()?.takeIf { it in 10_000..Int.MAX_VALUE } ?: return null
        val h = hash.trim().lowercase().takeIf { HASH.matches(it) } ?: return null
        return Par(i, h)
    }

    /**
     * Clave con la que se conecta: la propia de la persona si la puso; si no, la oficial de ARVIKO
     * (si esta versión la lleva, el APK es el original y Telegram no la ha rechazado).
     */
    fun leer(c: Context): Par? = propias(c) ?: arviko.app.telegram.oficial.ClaveOficial.par(c)

    /** Se está usando la clave oficial (la persona no puso la suya). */
    fun usandoOficial(c: Context): Boolean = propias(c) == null && arviko.app.telegram.oficial.ClaveOficial.par(c) != null

    /** Solo las claves propias de la persona (o las locales de una compilación de pruebas). */
    fun propias(c: Context): Par? {
        val prefs = c.getSharedPreferences("telegram", Context.MODE_PRIVATE)
        val id = prefs.getInt("api_id", 0)
        val hash = prefs.getString("api_hash_c", null)?.let { runCatching { String(Cifrado.descifrar(llavero, alias(c), it)) }.getOrNull() }
        if (id != 0 && hash != null) return Par(id, hash)
        // Compilación local con -Parviko.clavesLocales=true: las claves de local.properties se pasan una
        // vez a las preferencias cifradas; así las versiones publicadas (sin claves) siguen funcionando.
        if (BuildConfig.TG_API_ID == 0 || BuildConfig.TG_API_HASH.isEmpty()) return null
        return Par(BuildConfig.TG_API_ID, BuildConfig.TG_API_HASH).also { runCatching { guardar(c, it) } }
    }

    fun guardar(c: Context, p: Par) {
        c.getSharedPreferences("telegram", Context.MODE_PRIVATE).edit()
            .putInt("api_id", p.apiId).putString("api_hash_c", cifrar(c, p.apiHash.toByteArray())).apply()
    }

    fun borrar(c: Context) {
        c.getSharedPreferences("telegram", Context.MODE_PRIVATE).edit().remove("api_id").remove("api_hash_c").apply()
    }

    internal var llavero: Llavero = LlaveroAndroid
    internal var esperar: (Long) -> Unit = { Thread.sleep(it) }

    private const val SESION = "clave_c"
    private const val PROPIA = "api_hash_c"
    private const val PREF_ALIAS = "alias_llave"
    private fun prefs(c: Context) = c.getSharedPreferences("telegram", Context.MODE_PRIVATE)
    private fun alias(c: Context) = prefs(c).getString(PREF_ALIAS, null) ?: ALIAS

    /** Solo se crea una llave si la sesión no depende de la anterior: sustituirla obligaría a conectarse otra vez. */
    private fun cifrar(c: Context, datos: ByteArray): String {
        val llave = try { llavero.buscar(alias(c)) } catch (e: Exception) { throw LlaveroNoDisponible(e) }
        if (llave == null && prefs(c).contains(SESION)) throw LlaveroNoDisponible()
        return Cifrado.cifrar(llave ?: llavero.crear(alias(c)), datos)
    }

    /**
     * Clave aleatoria que cifra la sesión de TDLib («clave_c»); la de versiones muy viejas, sin cifrar («clave»),
     * se pasa a cifrada. Con un fallo pasajero lanza [LlaveroNoDisponible] y no toca nada. Solo si la llave se
     * perdió de verdad se aparta la sesión, sin borrarla, y hay que entrar otra vez con el número.
     */
    @Synchronized fun deLaSesion(c: Context): ByteArray {
        val p = prefs(c)
        p.getString(SESION, null)?.let { guardada ->
            try { return Cifrado.descifrarConPaciencia(llavero, alias(c), guardada, esperar) } catch (e: LlavePerdida) { apartarSesion(c, guardada) }
        }
        // Sin sesión, pero con claves propias cifradas con la misma llave: tampoco se sustituye si solo falla un momento.
        comprobarPropias(c)
        val k = p.getString("clave", null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: ByteArray(32).also { SecureRandom().nextBytes(it) }
        if (!p.edit().putString(SESION, cifrar(c, k)).remove("clave").commit()) throw LlaveroNoDisponible()
        return k
    }

    /** Lanza [LlaveroNoDisponible] si hay claves propias y ahora no se pueden leer: no es lo mismo que no tenerlas. */
    fun comprobarPropias(c: Context) {
        val guardada = prefs(c).getString(PROPIA, null) ?: return
        try { Cifrado.descifrarConPaciencia(llavero, alias(c), guardada, esperar) } catch (e: LlavePerdida) { }
    }

    private fun apartarSesion(c: Context, guardada: String) {
        val marca = System.currentTimeMillis()
        val p = prefs(c)
        if (!p.edit().putString("sesion_apartada_$marca", "${alias(c)}|$guardada").commit()) throw LlaveroNoDisponible()
        val dir = c.filesDir.resolve("tdlib")
        if (dir.exists() && !dir.renameTo(c.filesDir.resolve("tdlib-no-legible-$marca"))) {
            p.edit().remove("sesion_apartada_$marca").commit()
            throw LlaveroNoDisponible()
        }
        val falta = runCatching { llavero.buscar(alias(c)) == null }.getOrDefault(true)
        // Otro nombre: crear una llave con el mismo destruiría la que quizá vuelva.
        p.edit().remove(SESION).apply { if (falta) putString(PREF_ALIAS, "$ALIAS-$marca") }.commit()
    }
}
