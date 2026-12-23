package arviko.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Base de datos cifrada con SQLCipher (etapa 3, 3 dic 2026). La clave es aleatoria (32 bytes),
 * se guarda cifrada con una llave del Keystore de Android y nunca sale del teléfono en claro.
 * La copia de seguridad lleva el archivo cifrado tal cual más esa clave protegida con la
 * contraseña que elige la persona: sin la contraseña, la copia no se puede abrir.
 */
object BaseCifrada {
    private const val ALIAS = "arviko-base"
    private const val PREF = "clave_base_c"
    private val MAGICO = "ARVIKOC1".toByteArray(Charsets.US_ASCII)

    @Volatile private var cargada = false
    internal var cargar: () -> Unit = { System.loadLibrary("sqlcipher") }
    fun cargarLibreria() { if (!cargada) { cargar(); cargada = true } }

    private fun prefs(c: Context) = c.getSharedPreferences("seguridad", Context.MODE_PRIVATE)

    /**
     * Los datos no se pudieron descifrar y se empezó de cero (se avisa una vez en pantalla).
     * Pasa si una herramienta de «cambiar de teléfono» copió los archivos: la llave del chip de
     * seguridad no viaja con ellos.
     */
    var reiniciada by androidx.compose.runtime.mutableStateOf(false)

    internal var llavero: Llavero = LlaveroAndroid
    internal var esperar: (Long) -> Unit = { Thread.sleep(it) }

    /**
     * Abre la base con [construir]. Un fallo pasajero (almacén de claves, disco) lanza [BaseNoDisponible]
     * sin tocar nada. Solo se aparta, siempre junto a su clave, si la llave se perdió o el archivo está dañado.
     */
    @Synchronized fun <T> abrir(c: Context, construir: (ByteArray) -> T, estaVacia: (T) -> Boolean, cerrar: (T) -> Unit): T {
        try {
            completarApartado(c)
            prepararSiHaceFalta(c)
            val clave = frase(c)
            val base = try { construir(clave) } catch (e: Exception) {
                if (!esIlegible(e)) throw e
                // Un segundo intento: apartar los datos no puede depender de una sola lectura.
                esperar(300)
                try { construir(clave) } catch (e2: Exception) {
                    if (!esIlegible(e2)) throw e2
                    apartar(c, DANADA)
                    construir(frase(c))
                }
            }
            if (!hayApartadaPorLlave(c) || !estaVacia(base)) return base
            // La llave volvió y la base de ahora no tiene nada: vuelven los datos que se apartaron.
            val (marca, suya) = apartadaQueYaSeAbre(c) ?: return base
            cerrar(base)
            reponer(c, marca)
            return construir(suya)
        } catch (e: BaseNoDisponible) { throw e } catch (e: Exception) { throw BaseNoDisponible(e) }
    }

    private fun esIlegible(e: Throwable): Boolean = generateSequence(e) { it.cause }.take(6).any {
        it is net.zetetic.database.sqlcipher.SQLiteNotADatabaseException || it is android.database.sqlite.SQLiteDatabaseCorruptException
    }

    /** Frase de paso de la base (la clave aleatoria en hexadecimal). La crea la primera vez. */
    @Synchronized internal fun frase(c: Context): ByteArray {
        val p = prefs(c)
        p.getString(PREF, null)?.let { guardada ->
            try { return descifrarConPaciencia(c, guardada) } catch (e: LlavePerdida) { apartar(c, SIN_LLAVE) }
        }
        // Base cifrada sin su clave guardada: tampoco se escribe encima.
        val f = c.getDatabasePath("arviko.db")
        if (f.length() > 0 && !esSqliteEnClaro(f)) apartar(c, SIN_LLAVE)
        val k = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val hex = k.joinToString("") { "%02x".format(it) }.toByteArray(Charsets.US_ASCII)
        // Sin la clave a salvo en el disco no se crea la base: después no habría forma de abrirla.
        if (!p.edit().putString(PREF, cifrar(c, hex)).commit()) throw BaseNoDisponible(null)
        return hex
    }

    private fun descifrarConPaciencia(c: Context, guardada: String): ByteArray =
        try { Cifrado.descifrarConPaciencia(llavero, alias(c), guardada, esperar) } catch (e: LlaveroNoDisponible) { throw BaseNoDisponible(e) }

    private const val PREF_ALIAS = "alias_base"
    private const val APARTADA = "apartada_"
    private const val SIN_LLAVE = "llave"
    private const val DANADA = "danada"
    private const val APARTANDO = "apartando"
    private const val REPONIENDO = "reponiendo"
    private fun alias(c: Context): String = prefs(c).getString(PREF_ALIAS, null) ?: ALIAS

    /**
     * No se borra nada: la base (con sus diarios) cambia de nombre y su clave cifrada se guarda con la misma
     * marca, para poder abrirla si la llave vuelve. Una base en claro se queda: no depende de ninguna clave.
     */
    private fun apartar(c: Context, motivo: String, avisar: Boolean = true) {
        val f = c.getDatabasePath("arviko.db")
        val p = prefs(c)
        val marca = System.currentTimeMillis()
        val anotada = p.edit().putString("$APARTADA$marca", "$motivo|${alias(c)}|${p.getString(PREF, null).orEmpty()}")
            .putLong(APARTANDO, marca).commit()
        if (!anotada) throw BaseNoDisponible(null)
        // El principal, el último: mientras siga en su sitio, un corte a mitad se puede deshacer.
        if (!esSqliteEnClaro(f)) for (suf in SUFIJOS.reversed()) {
            val a = File(f.path + suf)
            if (a.exists() && !a.renameTo(apartado(c, marca, suf))) { completarApartado(c); throw BaseNoDisponible(null) }
        }
        olvidarClave(c, marca, motivo, avisar)
    }

    private fun olvidarClave(c: Context, marca: Long, motivo: String, avisar: Boolean) {
        prefs(c).edit().remove(PREF).remove(APARTANDO).apply {
            // Otro nombre: crear una llave con el mismo destruiría la que quizá vuelva.
            if (motivo == SIN_LLAVE) putString(PREF_ALIAS, "$ALIAS-$marca")
            if (avisar) putBoolean("reiniciada", true)
        }.commit()
        if (avisar) reiniciada = true
    }

    /** La app se cerró mientras apartaba o reponía una base: se termina o se deshace, sin separar la base de su diario ni de su clave. */
    private fun completarApartado(c: Context) {
        val p = prefs(c)
        if (p.contains(REPONIENDO)) terminarDeReponer(c, p.getLong(REPONIENDO, 0))
        if (!p.contains(APARTANDO)) return
        val marca = p.getLong(APARTANDO, 0)
        val f = c.getDatabasePath("arviko.db")
        if (apartado(c, marca, "").exists()) {
            olvidarClave(c, marca, p.getString("$APARTADA$marca", null).orEmpty().substringBefore('|'), avisar = true)
            return
        }
        SUFIJOS.forEach { suf -> apartado(c, marca, suf).let { if (it.exists()) it.renameTo(File(f.path + suf)) } }
        p.edit().remove("$APARTADA$marca").remove(APARTANDO).commit()
    }

    private fun apartado(c: Context, marca: Long, sufijo: String) =
        File(c.getDatabasePath("arviko.db").parentFile, "arviko-no-legible-$marca.db$sufijo")

    /** La persona decide no esperar más a que el teléfono deje abrir los datos. Quedan apartados con su clave. */
    @Synchronized fun empezarDeCero(c: Context) { completarApartado(c); apartar(c, SIN_LLAVE, avisar = false) }

    private fun apartadasPorLlave(c: Context): List<Pair<Long, List<String>>> = prefs(c).all
        .filterKeys { it.startsWith(APARTADA) }.map { (k, v) -> k.removePrefix(APARTADA).toLong() to v.toString().split('|', limit = 3) }
        .filter { (marca, d) -> d.size == 3 && d[0] == SIN_LLAVE && d[2].isNotEmpty() && apartado(c, marca, "").exists() }
        .sortedByDescending { it.first }

    private fun hayApartadaPorLlave(c: Context) = apartadasPorLlave(c).isNotEmpty()

    private fun apartadaQueYaSeAbre(c: Context): Pair<Long, ByteArray>? = apartadasPorLlave(c).firstNotNullOfOrNull { (marca, d) ->
        runCatching { descifrar(d[1], d[2]) }.getOrNull()?.let { marca to it }
    }

    private fun reponer(c: Context, marca: Long) {
        val f = c.getDatabasePath("arviko.db")
        val p = prefs(c)
        val (_, alias, clave) = p.getString("$APARTADA$marca", null)!!.split('|', limit = 3)
        SUFIJOS.forEach { suf ->
            val vacia = File(f.parentFile, "arviko-vacia.db$suf")
            vacia.delete()
            File(f.path + suf).let { if (it.exists() && !it.renameTo(vacia)) throw BaseNoDisponible(null) }
        }
        if (!p.edit().putString(PREF, clave).putString(PREF_ALIAS, alias).putLong(REPONIENDO, marca).commit()) throw BaseNoDisponible(null)
        terminarDeReponer(c, marca)
    }

    private fun terminarDeReponer(c: Context, marca: Long) {
        val f = c.getDatabasePath("arviko.db")
        SUFIJOS.forEach { suf ->
            apartado(c, marca, suf).let { if (it.exists() && !it.renameTo(File(f.path + suf))) throw BaseNoDisponible(null) }
        }
        prefs(c).edit().remove("$APARTADA$marca").remove(REPONIENDO).remove("reiniciada").commit()
        reiniciada = false
    }

    /** Ya se mostró el aviso de datos reiniciados. */
    fun avisoVisto(c: Context) { prefs(c).edit().remove("reiniciada").apply(); reiniciada = false }
    fun hayAviso(c: Context) = prefs(c).getBoolean("reiniciada", false)

    fun esSqliteEnClaro(f: File): Boolean = f.isFile && f.length() >= 16 &&
        f.inputStream().use { s -> ByteArray(16).also { s.read(it) } }.let { String(it, Charsets.US_ASCII).startsWith("SQLite format 3") }

    /**
     * Si la base aún está en claro (versiones anteriores o copia antigua restaurada), la cifra con
     * sqlcipher_export y sustituye el archivo. Hay que llamarla antes de abrir Room.
     */
    @Synchronized internal fun prepararSiHaceFalta(c: Context) {
        cargarLibreria()
        completarRestauracionPendiente(c)
        val f = c.getDatabasePath("arviko.db")
        if (!esSqliteEnClaro(f)) return
        val tmp = File(f.parentFile, "arviko-cifrada.tmp")
        tmp.delete()
        val clave = String(frase(c), Charsets.US_ASCII)
        val db = net.zetetic.database.sqlcipher.SQLiteDatabase.openDatabase(f.path, ByteArray(0), null,
            net.zetetic.database.sqlcipher.SQLiteDatabase.OPEN_READWRITE, null, null)
        try {
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
            val version = db.version
            db.execSQL("ATTACH DATABASE '${tmp.path}' AS cifrada KEY '$clave'")
            db.rawQuery("SELECT sqlcipher_export('cifrada')", null).use { it.moveToFirst() }
            db.execSQL("PRAGMA cifrada.user_version = $version")
            db.execSQL("DETACH DATABASE cifrada")
        } finally { db.close() }
        listOf("-wal", "-shm", "-journal").forEach { File(f.path + it).delete() }
        if (!tmp.renameTo(f)) { tmp.copyTo(f, overwrite = true); tmp.delete() }
    }

    // --- Copia de seguridad con contraseña ---------------------------------------------

    /** La clave de la base abierta. Nunca aparta ni crea nada: aquí la base se está usando. */
    private fun claveGuardada(c: Context): ByteArray =
        try { descifrarConPaciencia(c, prefs(c).getString(PREF, null) ?: throw BaseNoDisponible(null)) }
        catch (e: LlavePerdida) { throw BaseNoDisponible(e) }

    /** Escribe la copia: cabecera + clave de la base protegida con la contraseña + base cifrada. */
    fun escribirCopia(c: Context, base: File, contrasena: CharArray, salida: OutputStream) {
        val sal = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val cifrador = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, desdeContrasena(contrasena, sal)) }
        val envuelta = cifrador.doFinal(claveGuardada(c))
        DataOutputStream(salida).apply {
            write(MAGICO); write(sal); write(cifrador.iv); writeInt(envuelta.size); write(envuelta)
            base.inputStream().use { it.copyTo(this) }
            flush()
        }
    }

    sealed interface Copia {
        /** Copia de antes de la 0.14: una base en claro (se cifra al abrir). */
        data object EnClaro : Copia
        data object Cifrada : Copia
        data object Desconocida : Copia
    }

    fun tipoDeCopia(cabecera: ByteArray): Copia = when {
        cabecera.size >= 8 && cabecera.copyOf(8).contentEquals(MAGICO) -> Copia.Cifrada
        String(cabecera, Charsets.US_ASCII).startsWith("SQLite format 3") -> Copia.EnClaro
        else -> Copia.Desconocida
    }

    /**
     * Lee una copia cifrada: comprueba la contraseña y deja la base de la copia en [tmp], sin tocar
     * la base actual. Devuelve la clave de la copia, o null si la contraseña no es correcta.
     */
    fun leerCopia(entrada: InputStream, contrasena: CharArray, tmp: File): ByteArray? {
        val d = DataInputStream(entrada)
        val magico = ByteArray(8).also { d.readFully(it) }
        require(magico.contentEquals(MAGICO)) { "Ese archivo no es una copia de ARVIKO." }
        val sal = ByteArray(16).also { d.readFully(it) }
        val iv = ByteArray(12).also { d.readFully(it) }
        val envuelta = ByteArray(d.readInt().also { require(it in 1..1024) }).also { d.readFully(it) }
        val hex = runCatching {
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, desdeContrasena(contrasena, sal), GCMParameterSpec(128, iv)) }
                .doFinal(envuelta)
        }.getOrNull() ?: return null
        tmp.outputStream().use { d.copyTo(it) }
        return hex
    }

    /**
     * Comprueba la base de una copia antes de usarla (auditoría 9 dic 2026, A-1): que se abra con su
     * clave, que esté completa (integrity_check) y que no sea de una versión más nueva de la app.
     * Lanza una excepción con un mensaje para la persona si algo falla. No toca la base actual.
     */
    fun validarCopia(tmp: File, clave: ByteArray, versionActual: Long) {
        cargarLibreria()
        val db = runCatching {
            net.zetetic.database.sqlcipher.SQLiteDatabase.openDatabase(tmp.path, clave, null,
                net.zetetic.database.sqlcipher.SQLiteDatabase.OPEN_READONLY, null, null)
        }.getOrElse { throw IllegalStateException("La copia está dañada o incompleta. No se cambió nada.") }
        try {
            val integra = runCatching { db.rawQuery("PRAGMA integrity_check", null).use { it.moveToFirst() && it.getString(0) == "ok" } }.getOrDefault(false)
            if (!integra) throw IllegalStateException("La copia está dañada o incompleta. No se cambió nada.")
            val version = db.version.toLong()
            if (version < 1) throw IllegalStateException("Ese archivo no es una copia de ARVIKO. No se cambió nada.")
            if (version > versionActual) throw IllegalStateException(
                "La copia es de una versión más nueva de ARVIKO. Actualiza la app y vuelve a intentarlo. No se cambió nada.")
        } finally { db.close() }
    }

    private val SUFIJOS = listOf("", "-wal", "-shm", "-journal")
    private const val RESTAURANDO = "restaurando"
    private const val PREF_NUEVA = "clave_base_nueva"
    /** Clave de la base apartada al restaurar (arviko-antes-de-restaurar.db), por si hay que volver a ella. */
    private const val PREF_ANTES = "clave_base_antes"

    fun archivoTemporalDeCopia(c: Context) = File(c.getDatabasePath("arviko.db").parentFile, "restaurar.tmp")

    /**
     * Pone la copia ya validada en lugar de la base actual, que NO se borra: se aparta como
     * arviko-antes-de-restaurar.db (con su clave guardada). Hay que cerrar la base antes. Si el
     * teléfono se apaga a mitad, [completarRestauracionPendiente] lo termina o lo deshace al abrir.
     * @param nuevaClave la clave de la copia, o null si se mantiene la actual (copias antiguas en claro).
     */
    @Synchronized fun instalarCopia(c: Context, tmp: File, nuevaClave: ByteArray?) {
        val f = c.getDatabasePath("arviko.db")
        val antes = File(f.parentFile, "arviko-antes-de-restaurar.db")
        val nuevaCifrada = nuevaClave?.let { cifrar(c, it) }
        // La copia apartada de una restauración anterior se sustituye por la de ahora.
        SUFIJOS.forEach { File(antes.path + it).delete() }
        val p = prefs(c)
        p.edit().putBoolean(RESTAURANDO, true).putString(PREF_ANTES, p.getString(PREF, null))
            .apply { if (nuevaCifrada != null) putString(PREF_NUEVA, nuevaCifrada) else remove(PREF_NUEVA) }.commit()
        SUFIJOS.forEach { suf ->
            val a = File(f.path + suf)
            if (a.exists() && !a.renameTo(File(antes.path + suf))) throw java.io.IOException("No se pudo apartar la base actual.")
        }
        if (!tmp.renameTo(f)) throw java.io.IOException("No se pudo colocar la copia.")
        terminarRestauracion(c)
    }

    /**
     * Si una restauración quedó a medias (la app se cerró o falló), la termina si la copia ya está
     * en su sitio o, si no, vuelve a poner la base anterior. Se llama antes de abrir la base.
     */
    @Synchronized fun completarRestauracionPendiente(c: Context) {
        val p = prefs(c)
        if (!p.getBoolean(RESTAURANDO, false)) return
        val f = c.getDatabasePath("arviko.db")
        val antes = File(f.parentFile, "arviko-antes-de-restaurar.db")
        val tmp = archivoTemporalDeCopia(c)
        if (tmp.exists()) {
            // La copia no llegó a ponerse: vuelve la base de antes, con su clave de siempre.
            SUFIJOS.forEach { suf ->
                val a = File(antes.path + suf); val destino = File(f.path + suf)
                if (a.exists() && !destino.exists()) a.renameTo(destino)
            }
            tmp.delete()
            p.edit().remove(RESTAURANDO).remove(PREF_NUEVA).commit()
        } else terminarRestauracion(c)
    }

    private fun terminarRestauracion(c: Context) {
        val p = prefs(c)
        val nueva = p.getString(PREF_NUEVA, null)
        p.edit().apply { if (nueva != null) putString(PREF, nueva) }.remove(PREF_NUEVA).remove(RESTAURANDO).commit()
    }

    private fun desdeContrasena(p: CharArray, sal: ByteArray): SecretKey =
        SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(p, sal, 210_000, 256)).encoded, "AES")

    /** Texto cifrado con la llave del Keystore (para guardar en preferencias); null si falla. */
    fun cifrarTexto(c: Context, t: String): String? = runCatching { cifrar(c, t.toByteArray(Charsets.UTF_8)) }.getOrNull()
    fun descifrarTexto(c: Context, s: String): String? = runCatching { String(descifrar(alias(c), s), Charsets.UTF_8) }.getOrNull()

    // --- Keystore ------------------------------------------------------------------------
    /** Solo se crea una llave si no hay ninguna clave guardada que dependa de la anterior. */
    private fun llaveParaCifrar(c: Context): SecretKey = llavero.buscar(alias(c))
        ?: if (prefs(c).contains(PREF)) throw BaseNoDisponible(null) else llavero.crear(alias(c))

    private fun cifrar(c: Context, datos: ByteArray): String = Cifrado.cifrar(llaveParaCifrar(c), datos)
    private fun descifrar(alias: String, s: String): ByteArray = Cifrado.descifrar(llavero, alias, s)
}
