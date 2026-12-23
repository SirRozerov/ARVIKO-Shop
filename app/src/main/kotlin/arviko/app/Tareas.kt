package arviko.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import arviko.datos.OpcionesImportacion
import arviko.motor.importacion.ErrorImportacion
import arviko.motor.importacion.MotivoIgnorado
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import androidx.sqlite.execSQL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.FilterInputStream
import java.io.InputStream
import java.util.concurrent.atomic.AtomicLong

/**
 * Importar y recalcular corren fuera de las pantallas: cambiar de pestaña no los corta.
 * Una sola tarea a la vez; las pantallas observan [trabajando], [etapa], [progreso] y [mensaje].
 */
class Tareas(private val app: ArvikoApp) {
    private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    var trabajando by mutableStateOf(false); private set
    var etapa by mutableStateOf(""); private set
    /** 0..1, o null si no se sabe. */
    var progreso by mutableStateOf<Float?>(null); private set
    var mensaje by mutableStateOf<String?>(null); private set
    var importadas by mutableStateOf<Pair<Int, Long>?>(null); private set
    /** Grupo recién importado sin ciudad: Importar pregunta cuál es (id, nombre, sugerencia). */
    var preguntarCiudad by mutableStateOf<Triple<Long, String, String?>?>(null)

    fun pedirCiudad(grupoId: Long, nombre: String) {
        preguntarCiudad = Triple(grupoId, nombre, arviko.motor.tendencias.Ciudades.sugerir(nombre))
    }

    fun cerrarPreguntaCiudad() { preguntarCiudad = null }

    /** Ciudades elegidas que aún se están guardando: la pantalla las da por hechas al momento. */
    val ciudadesElegidas = androidx.compose.runtime.mutableStateMapOf<Long, String?>()

    fun ciudadElegida(grupoId: Long, ciudad: String?) {
        preguntarCiudad = null
        ciudadesElegidas[grupoId] = ciudad
        alcance.launch {
            app.db.dao().fijarCiudad(grupoId, ciudad)
            // La primera ciudad que se indica pasa a ser la de Buscar y la tasa.
            if (ciudad != null && ciudad != arviko.motor.tendencias.Ciudades.VARIAS && app.ciudad == null) app.elegirCiudad(ciudad)
            terminadas++
        }
    }

    /** Sube cada vez que termina una tarea: las pantallas recargan sus datos. */
    var terminadas by mutableStateOf(0); private set

    fun importar(contexto: Context, uri: Uri) {
        if (trabajando) return
        trabajando = true; mensaje = null; importadas = null; progreso = null; etapa = "Comprobando el archivo…"
        alcance.launch {
            val leidos = AtomicLong(0)
            var pasada = 0
            val vigilante = launch {
                while (true) { delay(300); actualizarProgreso(leidos.get(), pasada) }
            }
            mensaje = try {
                val (nombre, tamano) = datosDe(contexto, uri)
                tamanoActual = tamano
                val r = app.servicio.importar(nombre, tamano, OpcionesImportacion(diasMaximos = app.ajustes.diasMaximos)) {
                    pasada++
                    leidos.set(0)
                    val base = contexto.contentResolver.openInputStream(uri) ?: throw ErrorImportacion("No se pudo abrir el archivo.")
                    Contador(base, leidos)
                }
                if (!r.yaImportado && app.db.dao().grupo(r.grupoId)?.ciudad == null)
                    preguntarCiudad = Triple(r.grupoId, r.grupo, arviko.motor.tendencias.Ciudades.sugerir(r.grupo))
                if (!r.yaImportado) importadas = r.ofertas to System.currentTimeMillis()
                if (r.yaImportado) r.avisos.joinToString("\n")
                else buildString {
                    appendLine("Grupo: ${r.grupo}")
                    appendLine("Mensajes leídos: ${r.leidos} · nuevos: ${r.nuevos} · editados: ${r.actualizados} · borrados: ${r.borrados}")
                    appendLine("Ignorados: " + if (r.ignorados.isEmpty()) "ninguno" else r.ignorados.entries.joinToString { "${it.value} ${nombreMotivo(it.key)}" })
                    append("Ofertas extraídas: ${r.ofertas}")
                    if (r.antiguos + r.borradosPorAntiguedad > 0)
                        append("\nMás antiguos que ${app.ajustes.diasMaximos} días (no se guardan): ${r.antiguos + r.borradosPorAntiguedad}")
                }
            } catch (e: ErrorImportacion) {
                "No se pudo importar: ${e.message}"
            } catch (e: Exception) {
                "No se pudo importar: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                vigilante.cancel()
                revisarAlertas()
                terminar()
            }
        }
    }

    private var recalcularDespues: Boolean? = null

    /** Al terminar una lectura de Telegram: si se pidió recalcular mientras tanto, se hace ahora. */
    fun alTerminarLectura() { recalcularDespues?.let { t -> recalcularDespues = null; recalcular(t) } }

    private var recalculadoAlAbrir = false

    /**
     * Tras actualizar la app, lo guardado se relee solo con las reglas nuevas. Una vez por arranque: si
     * fallara, no se queda repitiéndolo, y en Buscar sigue el botón para hacerlo a mano.
     */
    fun recalcularTrasActualizar(pendientes: Int) {
        if (pendientes == 0 || recalculadoAlAbrir || trabajando) return
        recalculadoAlAbrir = true
        recalcular()
    }

    fun recalcular(todos: Boolean = false) {
        if (trabajando) return
        if (arviko.app.telegram.Telegram.ocupado) {
            recalcularDespues = todos
            mensaje = "Se recalculará en cuanto termine la lectura de Telegram."
            return
        }
        trabajando = true; mensaje = null; progreso = 0f; etapa = "Reanalizando los anuncios guardados…"
        alcance.launch {
            mensaje = try {
                val n = app.servicio.recalcular(todos) { hechos, total -> progreso = (hechos.toFloat() / total).coerceIn(0f, 1f) }
                if (n == 0) "No había nada que recalcular." else "Listo: $n anuncios reanalizados con las reglas actuales."
            } catch (e: Exception) {
                "No se pudo recalcular: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                revisarAlertas()
                terminar()
            }
        }
    }

    /**
     * Copia de seguridad cifrada (0.14): la base, que ya va cifrada, más su clave protegida con la
     * contraseña que elige la persona. Sin la contraseña la copia no sirve para nada.
     * No se hace mientras se leen grupos de Telegram (auditoría 9 dic 2026, A-2), y se copia con la
     * escritura de la base bloqueada para que nada cambie el archivo a mitad de la copia.
     */
    fun guardarCopia(contexto: Context, destino: Uri, contrasena: CharArray) {
        if (trabajando) { contrasena.fill(' '); return }
        if (arviko.app.telegram.Telegram.ocupado) { mensaje = ESPERA_TELEGRAM; contrasena.fill(' '); return }
        trabajando = true; mensaje = null; progreso = null; etapa = "Guardando la copia de seguridad cifrada…"
        alcance.launch {
            mensaje = try {
                val origen = contexto.getDatabasePath("arviko.db")
                contexto.contentResolver.openOutputStream(destino, "wt")?.use { out ->
                    app.db.useWriterConnection { c ->
                        // Vuelca el diario WAL al archivo principal para que la copia esté completa. Si
                        // alguna consulta lo impide un momento, se reintenta.
                        var volcado = false
                        for (intento in 1..20) {
                            volcado = c.usePrepared("PRAGMA wal_checkpoint(TRUNCATE)") { it.step(); it.getLong(0) == 0L }
                            if (volcado) break
                            kotlinx.coroutines.delay(250)
                        }
                        if (!volcado) throw IllegalStateException("la app está ocupada; vuelve a intentarlo en unos segundos.")
                        BaseCifrada.escribirCopia(app, origen, contrasena, out)
                    }
                } ?: throw IllegalStateException("No se pudo escribir el archivo.")
                "Copia cifrada guardada (${origen.length() / 1_048_576} MB). Para abrirla hará falta tu contraseña: si la olvidas, no se puede recuperar."
            } catch (e: Exception) {
                "No se pudo guardar la copia: ${e.message ?: e.javaClass.simpleName}"
            } finally { contrasena.fill(' '); terminar() }
        }
    }

    /** Mira qué clase de copia es (cifrada, antigua en claro o ninguna) sin tocar nada. */
    fun tipoDeCopia(contexto: Context, origen: Uri): BaseCifrada.Copia =
        runCatching { contexto.contentResolver.openInputStream(origen)?.use { s -> ByteArray(16).also { s.read(it) } } }.getOrNull()
            ?.let { BaseCifrada.tipoDeCopia(it) } ?: BaseCifrada.Copia.Desconocida

    /**
     * Restaura una copia (auditoría 9 dic 2026, A-1): primero la lee y la comprueba aparte (contraseña,
     * que esté completa y que no sea de una versión más nueva); si algo falla, no se toca nada. Solo
     * entonces cierra la base, aparta la actual como arviko-antes-de-restaurar.db y reinicia la app.
     * Las copias antiguas (en claro) se cifran al volver a abrir. No se hace mientras se lee Telegram.
     */
    fun restaurarCopia(contexto: Context, origen: Uri, contrasena: CharArray?, alTerminar: () -> Unit) {
        if (trabajando) { contrasena?.fill(' '); return }
        if (arviko.app.telegram.Telegram.ocupado) { mensaje = ESPERA_TELEGRAM; contrasena?.fill(' '); return }
        trabajando = true; mensaje = null; progreso = null; etapa = "Comprobando la copia…"
        alcance.launch {
            val tmp = BaseCifrada.archivoTemporalDeCopia(contexto)
            var cerrada = false
            try {
                tmp.delete()
                val versionActual = app.db.useReaderConnection { c -> c.usePrepared("PRAGMA user_version") { it.step(); it.getLong(0) } }
                val nuevaClave: ByteArray? = when (tipoDeCopia(contexto, origen)) {
                    BaseCifrada.Copia.Cifrada ->
                        (contexto.contentResolver.openInputStream(origen)?.use { BaseCifrada.leerCopia(it, contrasena ?: CharArray(0), tmp) }
                            ?: throw IllegalStateException("La contraseña no es correcta. No se cambió nada."))
                    BaseCifrada.Copia.EnClaro -> {
                        contexto.contentResolver.openInputStream(origen)?.use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
                            ?: throw IllegalStateException("No se pudo leer el archivo.")
                        null
                    }
                    BaseCifrada.Copia.Desconocida -> throw IllegalStateException("Ese archivo no es una copia de ARVIKO.")
                }
                BaseCifrada.validarCopia(tmp, nuevaClave ?: ByteArray(0), versionActual)
                etapa = "Restaurando la copia…"
                app.db.close(); cerrada = true
                BaseCifrada.instalarCopia(app, tmp, nuevaClave)
                alTerminar()
            } catch (e: Exception) {
                mensaje = "No se pudo restaurar: ${e.message ?: e.javaClass.simpleName}"
                if (cerrada) {
                    // Vuelve a poner la base de antes (o termina si la copia ya quedó en su sitio) y,
                    // como la base está cerrada, reinicia la app para volver a abrirla.
                    runCatching { BaseCifrada.completarRestauracionPendiente(app) }
                    alTerminar()
                } else { tmp.delete(); terminar() }
            } finally { contrasena?.fill(' ') }
        }
    }

    private val ESPERA_TELEGRAM = "Ahora se están leyendo tus grupos de Telegram. Espera a que termine y vuelve a intentarlo."

    /** Espacio que ocupa ARVIKO en el teléfono, en MB: (base de ofertas, sesión de Telegram). */
    fun espacio(contexto: Context): Pair<Long, Long> {
        val base = contexto.getDatabasePath("arviko.db")
        val mb = listOf("", "-wal", "-shm").sumOf { java.io.File(base.path + it).length() } / 1_048_576
        val tg = java.io.File(contexto.filesDir, "tdlib").walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1_048_576
        return mb to tg
    }

    /** Liberar espacio: compacta la base y borra los archivos que Telegram guardó (no la sesión). */
    fun liberarEspacio(contexto: Context) {
        if (trabajando) return
        trabajando = true; mensaje = null; progreso = null; etapa = "Liberando espacio… (puede tardar un par de minutos)"
        alcance.launch {
            val antes = espacio(contexto).let { it.first + it.second }
            mensaje = try {
                runCatching { arviko.app.telegram.Telegram.liberar(app) }
                app.servicio.posprocesar(arviko.datos.OpcionesImportacion(diasMaximos = app.ajustes.diasMaximos))
                app.servicio.compactar()
                val despues = espacio(contexto).let { it.first + it.second }
                "Listo: de $antes MB a $despues MB."
            } catch (e: Exception) { "No se pudo liberar espacio: ${e.message ?: e.javaClass.simpleName}" } finally { terminar() }
        }
    }

    /** Borra todos los grupos (con sus mensajes y ofertas), los guardados y los productos sin uso. */
    fun borrarTodo() {
        if (trabajando) return
        trabajando = true; mensaje = null; progreso = null; etapa = "Borrando todos los datos…"
        alcance.launch {
            mensaje = try {
                app.db.dao().borrarTodosLosGrupos(); app.db.dao().borrarFavoritos(); app.db.dao().borrarBusquedas()
                app.db.dao().vaciarLista(); app.db.dao().borrarAlertas(); app.db.dao().borrarOcultas()
                app.db.dao().borrarProductosSinOfertas()
                app.ajustes.recientes = emptyList()
                app.elegirCiudad(null)
                "Listo: no queda ningún dato importado."
            } catch (e: Exception) { "No se pudo borrar: ${e.message}" } finally { terminar() }
        }
    }

    private var tamanoActual = -1L

    private fun actualizarProgreso(bytes: Long, pasada: Int) {
        val t = tamanoActual
        if (t <= 0) return
        val f = (bytes.toFloat() / t).coerceIn(0f, 1f)
        // Pasada 1 (huella) es rápida: el 0–10 %; la 2 (leer y guardar), el 10–95 %; el resto, al final.
        when (pasada) {
            1 -> { etapa = "Comprobando el archivo…"; progreso = f * 0.1f }
            2 -> {
                etapa = if (f < 0.999f) "Leyendo y guardando los mensajes…" else "Buscando repetidos y precios dudosos…"
                progreso = 0.1f + f * 0.85f
            }
        }
    }

    /** Alertas de precio que se cumplieron en la última importación o recálculo. */
    var avisos by mutableStateOf<List<arviko.datos.AvisoAlerta>>(emptyList())

    /** Búsqueda que pidió abrir una notificación; Buscar la toma y la pone a null. */
    var consultaPendiente by mutableStateOf<String?>(null)
    /** Versión a descargar al tocar el aviso de versión nueva: abre directo «Descargar» (0.20, decisión de Roz). */
    var actualizarPendiente by mutableStateOf<String?>(null)

    /**
     * Revisa las alertas de precio y las de búsquedas guardadas tras importar, recalcular o leer
     * Telegram. Lo que se cumpla sale en Buscar y como notificación del teléfono.
     */
    suspend fun revisarAlertas() {
        runCatching { app.compras.revisarAlertas() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { lista ->
            avisos = lista
            lista.forEach { a ->
                val precio = arviko.app.ui.unitarioCorto(a.oferta)?.takeIf { a.alerta.porUnidad }
                    ?: "${arviko.app.ui.importeTexto(a.oferta)} ${arviko.app.ui.monedaTexto(a.oferta)}"
                Notificaciones.mostrar(app, a.alerta.id.toInt(), "Alerta de precio: ${a.oferta.producto}",
                    "$precio en ${arviko.app.ui.grupoCorto(a.oferta.grupo)}", a.alerta.producto)
            }
        }
        // Favoritos que ahora se consiguen más baratos (una vez por oferta nueva).
        val prefs = app.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
        val desde = prefs.getLong("favoritos_revisados", System.currentTimeMillis() / 1000 - 86_400)
        runCatching { app.guardados.bajadasDeFavoritos(desde) }.getOrNull()?.forEach { b ->
            val precio = arviko.app.ui.unitarioCorto(b.oferta) ?: "${arviko.app.ui.importeTexto(b.oferta)} CUP"
            Notificaciones.mostrar(app, 900 + b.favorito.id.toInt(), "Bajó: ${b.favorito.producto}",
                "Ahora $precio en ${arviko.app.ui.grupoCorto(b.oferta.grupo)}.", b.favorito.producto)
        }
        prefs.edit().putLong("favoritos_revisados", System.currentTimeMillis() / 1000).apply()
        runCatching { app.guardados.revisarAvisos(app.ciudad) }.getOrNull()?.forEach { b ->
            val n = b.nuevas
            Notificaciones.mostrar(app, 500 + b.busqueda.id.toInt(), if (n == 1) "1 oferta nueva" else "$n ofertas nuevas",
                "Para «${b.busqueda.texto}». Toca para verlas.", b.busqueda.texto)
        }
    }

    /**
     * Escrituras pequeñas del usuario (lista, favoritos…) que no deben perderse si se cambia de
     * pantalla mientras la base está ocupada: van en el alcance de la app, no en el de la pantalla.
     */
    fun enSegundoPlano(bloque: suspend () -> Unit) { alcance.launch { runCatching { bloque() } } }

    /** Otro proceso (lectura de Telegram) cambió los datos: las pantallas recargan. */
    fun avisarCambios() { terminadas++; WidgetTasa.refrescar(app) }

    private fun terminar() {
        trabajando = false; progreso = null; etapa = ""; terminadas++
    }

    private fun datosDe(contexto: Context, uri: Uri): Pair<String, Long> =
        contexto.contentResolver.query(uri, null, null, null, null)?.use { c ->
            c.moveToFirst()
            val n = c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) ?: "result.json"
            val t = c.getColumnIndex(OpenableColumns.SIZE).let { i -> if (i >= 0 && !c.isNull(i)) c.getLong(i) else -1L }
            n to t
        } ?: ("result.json" to -1L)

    private class Contador(base: InputStream, private val leidos: AtomicLong) : FilterInputStream(base) {
        override fun read(): Int = super.read().also { if (it >= 0) leidos.incrementAndGet() }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) leidos.addAndGet(it.toLong()) }
    }

    private fun nombreMotivo(m: MotivoIgnorado) = when (m) {
        MotivoIgnorado.SERVICIO -> "de servicio"
        MotivoIgnorado.SIN_TEXTO -> "sin texto"
        MotivoIgnorado.REENVIADO -> "reenviados"
        MotivoIgnorado.ID_REPETIDO -> "repetidos"
        MotivoIgnorado.DEMASIADO_LARGO -> "demasiado largos"
    }
}
