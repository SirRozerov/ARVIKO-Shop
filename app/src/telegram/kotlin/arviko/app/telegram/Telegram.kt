@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
package arviko.app.telegram

import arviko.app.ui.hundir
import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import arviko.app.ArvikoApp
import arviko.app.ui.Iconos
import arviko.datos.OpcionesImportacion
import arviko.motor.importacion.MensajeExportado
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import org.drinkless.tdlib.TdApi
import java.time.Instant

/** Conexión directa con Telegram: solo lectura de los grupos que elija el usuario. */
object Telegram {
    const val disponible = true
    /** Con Telegram conectado no hace falta importar exportaciones JSON. */
    const val ocultarJson = true
    private var cliente by mutableStateOf<ClienteTelegram?>(null)
    // Sincronizado: el cliente se puede crear desde el arranque (en segundo plano) y desde la pantalla a la vez.
    @Synchronized private fun cliente(c: Context) = cliente ?: ClienteTelegram(c.applicationContext).also { cliente = it }

    /** Deslizar para refrescar en Buscar: lee lo nuevo de los grupos (si hay sesión y no se está leyendo ya). */
    fun refrescar(app: ArvikoApp) {
        if (leyendo != null) return
        val tg = cliente(app).also { it.reintentarClave() }
        // Si Telegram aún se está conectando (p. ej. justo al abrir), se espera un poco en vez de no hacer nada.
        if (tg.estado.value is TdApi.AuthorizationStateReady) { lanzar(app, tg, null); return }
        alcanceApp.launch {
            val listo = kotlinx.coroutines.withTimeoutOrNull(15_000) { tg.estado.first { it is TdApi.AuthorizationStateReady } }
            if (listo != null) lanzar(app, tg, null)
        }
    }

    /**
     * El usuario abrió este anuncio en detalle: se marca como visto en Telegram (términos de la API, 1.4).
     * Solo lo que se abre; la lectura de fondo no marca nada. Sin sesión o sin red, no pasa nada.
     */
    fun alVerAnuncio(app: ArvikoApp, f: arviko.datos.FilaOferta) {
        val tg = cliente ?: return
        if (tg.estado.value !is TdApi.AuthorizationStateReady) return
        alcanceApp.launch {
            runCatching {
                val (idExport, tipo) = app.repositorio.origenDe(f) ?: return@runCatching
                tg.marcarVisto(idExport, tipo, f.mensajeIdOrigen)
            }
        }
    }

    /** Hay una lectura en curso: el recálculo espera a que termine (ambos escriben mucho en la base). */
    val ocupado: Boolean get() = leyendo != null

    /** Borra los archivos que TDLib haya guardado (fotos, miniaturas…); la sesión se conserva. */
    suspend fun liberar(app: ArvikoApp) {
        val tg = cliente ?: return
        if (tg.estado.value !is TdApi.AuthorizationStateReady) return
        tg.enviar(TdApi.OptimizeStorage(0, 0, 0, 0, null, null, null, false, 0))
    }

    /** Cliente cerrado (tras cerrar sesión): la pantalla crea uno nuevo, con las mismas claves. */
    fun reiniciar() { cliente = null }

    /** Claves equivocadas: se borran y se empieza otra conexión (TDLib solo las acepta al arrancar). */
    fun cambiarClaves(c: Context) {
        Claves.borrar(c)
        cliente?.cerrar()
        cliente = null
    }
    private val alcanceApp = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Default)

    /** Lectura en curso (también la automática al abrir): texto de progreso o null. */
    var leyendo by mutableStateOf<String?>(null); internal set
    /** Cuánto lleva la lectura, de 0 a 1 (estimado por la fecha a la que ya se llegó en cada grupo). */
    var porcentaje by mutableStateOf(0f); internal set
    var resultado by mutableStateOf<String?>(null); internal set
    var errorLectura by mutableStateOf<String?>(null); internal set
    var nuevosLeidos by mutableStateOf<Int?>(null); internal set

    /** Al abrir la app: si hay sesión y grupos elegidos y pasaron más de 15 minutos, lee lo nuevo sola. */
    fun alAbrir(app: ArvikoApp) {
        val prefs = app.getSharedPreferences("telegram", Context.MODE_PRIVATE)
        if (prefs.getStringSet("grupos", emptySet()).isNullOrEmpty()) return
        val pendiente = prefs.all.keys.any { it.startsWith("pend_") }
        if (!pendiente && Instant.now().epochSecond - prefs.getLong("ultima", 0L) < 15 * 60) return
        // Crear el cliente carga TDLib (una librería grande): fuera del hilo de la pantalla, para no frenar el arranque.
        alcanceApp.launch {
            // En teléfonos modestos, primero se deja que la pantalla aparezca y luego se carga Telegram.
            if (arviko.app.Gama.modesta) kotlinx.coroutines.delay(4_000)
            if (runCatching { app.db }.isFailure) return@launch
            val tg = cliente(app).also { it.reintentarClave() }
            val listo = kotlinx.coroutines.withTimeoutOrNull(20_000) {
                tg.estado.first { it is TdApi.AuthorizationStateReady || it is TdApi.AuthorizationStateWaitPhoneNumber }
            }
            if (listo is TdApi.AuthorizationStateReady) lanzar(app, tg, null)
        }
    }

    /**
     * Empieza la lectura fuera de la pantalla: sigue aunque se cambie de sección o se salga de la
     * app (servicio con notificación de progreso). Si se corta, la próxima vez sigue donde quedó.
     */
    fun lanzar(app: ArvikoApp, tg: ClienteTelegram, gruposConocidos: List<ClienteTelegram.GrupoTg>?) {
        if (leyendo != null) return
        leyendo = "Preparando…"; porcentaje = 0f; errorLectura = null; nuevosLeidos = null
        ServicioLectura.iniciar(app)
        alcanceApp.launch {
            // Si se está recalculando, se espera a que termine (no pelean por la base).
            while (app.tareas.trabajando) { leyendo = "Esperando a que termine el recálculo…"; kotlinx.coroutines.delay(1000) }
            // Aviso si Telegram deja de responder: el porcentaje no se mueve en 2 minutos.
            val vigia = launch {
                var ultimo = -1f; var desde = System.currentTimeMillis()
                while (true) {
                    kotlinx.coroutines.delay(15_000)
                    if (porcentaje != ultimo) { ultimo = porcentaje; desde = System.currentTimeMillis() }
                    else if (System.currentTimeMillis() - desde > 120_000 && leyendo?.startsWith("Leyendo") == true)
                        leyendo = "Telegram tarda en responder; sigo intentándolo (${(porcentaje * 100).toInt()} %)…"
                }
            }
            try { leer(app, tg, gruposConocidos) }
            catch (e: ErrorTelegram) { errorLectura = traducir(e) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                errorLectura = (if (esRed(e.message)) "Se perdió la conexión. " else "La lectura se cortó. ") +
                    "Lo ya leído está guardado; vuelve a pulsar «Leer» para seguir donde quedó."
            }
            finally { vigia.cancel(); leyendo = null; ServicioLectura.parar(app); app.tareas.alTerminarLectura() }
        }
    }

    /**
     * Lectura desde la revisión periódica (app cerrada): sin servicio ni notificación de avance.
     * Devuelve false si no se pudo (sin sesión o error), para que Android lo reintente más tarde.
     */
    suspend fun leerSinPantalla(app: ArvikoApp): Boolean {
        // No se lee mientras la app guarda o restaura una copia (u otra tarea): se hará la próxima vez.
        if (leyendo != null || app.tareas.trabajando) return true
        val prefs = app.getSharedPreferences("telegram", Context.MODE_PRIVATE)
        if (prefs.getStringSet("grupos", emptySet()).isNullOrEmpty()) return true
        if (runCatching { app.db }.isFailure) return false
        val tg = cliente(app).also { it.reintentarClave() }
        val listo = kotlinx.coroutines.withTimeoutOrNull(30_000) {
            tg.estado.first { it is TdApi.AuthorizationStateReady || it is TdApi.AuthorizationStateWaitPhoneNumber }
        }
        if (listo !is TdApi.AuthorizationStateReady) return listo is TdApi.AuthorizationStateWaitPhoneNumber
        leyendo = "Poniéndose al día…"
        return try { leer(app, tg, null); true } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { false }
        finally { leyendo = null }
    }

    /**
     * Lee los grupos elegidos: la primera vez, los últimos N días; después, solo lo publicado desde
     * la última lectura de cada grupo (con 10 minutos de margen). Dos grupos a la vez, con pausas.
     * Tras cada lote guardado apunta hasta dónde llegó («pend_<grupo>»), para seguir si se corta.
     */
    private suspend fun leer(app: ArvikoApp, tg: ClienteTelegram, gruposConocidos: List<ClienteTelegram.GrupoTg>?) {
        val prefs = app.getSharedPreferences("telegram", Context.MODE_PRIVATE)
        val elegidos = prefs.getStringSet("grupos", emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()
        val grupos = (gruposConocidos ?: tg.grupos()).filter { it.chatId in elegidos }
        val limite = Instant.now().minusSeconds(app.ajustes.diasMaximos * 86_400L).epochSecond
        val zona = arviko.motor.modelo.DiaCuba.ZONA
        val resumen = mutableListOf<String>()
        // «Leer más antiguo»: esta vez se leen todos los días elegidos en Ajustes (lo repetido no se guarda dos veces).
        val antiguo = prefs.getBoolean("leer_antiguo", false)
        // Como mucho 2 lecturas a la vez en total (tramos de un grupo o grupos distintos): no cargar a Telegram.
        // En teléfonos modestos, 1 (0.22): menos memoria y la pantalla sigue fluida mientras se lee.
        val semaforo = kotlinx.coroutines.sync.Semaphore(arviko.app.Gama.lecturasALaVez)
        val flujos = kotlinx.coroutines.sync.Semaphore(arviko.app.Gama.lecturasALaVez)
        val empezo = System.currentTimeMillis()
        val leidos = java.util.concurrent.ConcurrentHashMap<String, Int>()
        val avance = java.util.concurrent.ConcurrentHashMap<Long, Float>()
        fun mostrar() {
            porcentaje = if (grupos.isEmpty()) 1f else grupos.sumOf { (avance[it.chatId] ?: 0f).toDouble() }.toFloat() / grupos.size
            // Tiempo estimado con la velocidad real de esta lectura (solo cuando ya hay base para calcularlo).
            val seg = (System.currentTimeMillis() - empezo) / 1000.0
            val eta = if (porcentaje in 0.04f..0.99f && seg > 20) seg * (1 - porcentaje) / porcentaje else null
            val falta = eta?.let { if (it < 90) " · falta menos de 2 min" else " · faltan unos ${Math.round(it / 60)} min" } ?: ""
            val texto = "Leyendo ${(porcentaje * 100).toInt()} %$falta: " + leidos.entries.joinToString(" · ") { "${it.key} ${it.value}" }
            leyendo = texto
            ServicioLectura.actualizar(app, texto, porcentaje)
        }
        // Primera lectura en dos vueltas (decisión del proyecto, 4 dic 2026): primero los 2 últimos días
        // de TODOS los grupos, para que Buscar sirva enseguida con todos; después, el resto de cada uno.
        val segundaVuelta = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
        val nuevosDe = java.util.concurrent.ConcurrentHashMap<Long, Int>()
        suspend fun vuelta(lista: List<ClienteTelegram.GrupoTg>) = kotlinx.coroutines.coroutineScope {
            lista.map { g ->
                async {
                    semaforo.acquire()
                    try {
                        val nombre = arviko.app.ui.grupoCorto(g.nombre)
                        val inicio = Instant.now().epochSecond
                        val ultimaGrupo = prefs.getLong("ultima_${g.chatId}", 0L)
                        // Lectura cortada: «v2;inicio;arriba:abajo:id;…» (o el formato antiguo «inicio,id,abajo»).
                        val pend = arviko.datos.Pendiente.leer(prefs.getString("pend_${g.chatId}", null))
                        var nuevos = 0; var total = 0
                        suspend fun guardar(lote: List<TdApi.Message>) {
                            total += lote.size; leidos.merge(nombre, lote.size, Int::plus); mostrar()
                            val exportados = lote.filter { Cumplimiento.guardable(g.datos, it) }.mapNotNull { m ->
                                val t = ClienteTelegram.texto(m).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                                MensajeExportado(ClienteTelegram.idServidor(m), m.date.toLong(),
                                    Instant.ofEpochSecond(m.date.toLong()).atZone(zona).toLocalDate(), t, m.editDate != 0)
                            }
                            // Transacciones cortas (300 mensajes): así la lista, los favoritos o la ciudad
                            // que toque el usuario no esperan a que termine un lote grande.
                            exportados.chunked(arviko.app.Gama.loteGuardado).forEach { parte ->
                                val r = withContext(Dispatchers.IO) {
                                    app.servicio.importarMensajes(ClienteTelegram.idExportacion(g.chatId), g.nombre, g.tipo, parte,
                                        OpcionesImportacion(diasMaximos = app.ajustes.diasMaximos, posproceso = false))
                                }
                                nuevos += r.nuevos
                            }
                            app.tareas.avisarCambios()
                        }
                        val pausa = if (ultimaGrupo > 0 && pend == null) 100L else 150L
                        // Descargar y guardar a la vez: mientras se guarda un lote, ya se pide el siguiente.
                        suspend fun leerYGuardar(desde: Long, desdeId: Long, alPagina: (Int) -> Unit, despues: (List<TdApi.Message>) -> Unit) =
                            kotlinx.coroutines.coroutineScope {
                                val canal = kotlinx.coroutines.channels.Channel<List<TdApi.Message>>(if (arviko.app.Gama.modesta) 1 else 2)
                                val guardando = launch { for (lote in canal) { guardar(lote); despues(lote) } }
                                try { tg.mensajes(g.chatId, desde, pausaMs = pausa, desdeId = desdeId, alPagina = alPagina) { canal.send(it) } }
                                finally { canal.close() }
                                guardando.join()
                            }
                        // Tramos de fechas: [arriba, abajo], empezando en el mensaje desdeId (0 = el más nuevo).
                        // Se leen hasta 2 a la vez (en total, sumando grupos); lo que queda se apunta para seguir si se corta.
                        class Tramo(val arriba: Long, val abajo: Long, @Volatile var id: Long, @Volatile var llegado: Long)
                        val ref = pend?.inicio ?: inicio
                        fun apuntar(ts: List<Tramo>) = prefs.edit().putString("pend_${g.chatId}",
                            "v2;$ref;" + ts.joinToString(";") { "${it.arriba}:${it.abajo}:${it.id}" }).apply()
                        suspend fun leerTramos(ts: List<Tramo>, todos: List<Tramo> = ts, base: Float = 0f, peso: Float = 1f) {
                            val total = ts.sumOf { (it.arriba - it.abajo).coerceAtLeast(1) }.toFloat()
                            fun avanzar() {
                                val f = ts.sumOf { (it.arriba - it.llegado).coerceIn(0, it.arriba - it.abajo) } / total
                                avance[g.chatId] = (base + peso * f).coerceIn(0f, 0.99f); mostrar()
                            }
                            apuntar(todos)
                            kotlinx.coroutines.coroutineScope {
                                ts.forEach { t ->
                                    launch {
                                        flujos.withPermit {
                                            leerYGuardar(t.abajo, t.id, { f -> t.llegado = f.toLong(); avanzar() }) { lote ->
                                                t.id = lote.minOf { it.id }; synchronized(todos) { apuntar(todos) }
                                            }
                                        }
                                        t.llegado = t.abajo; avanzar()
                                    }
                                }
                            }
                        }
                        /** Id del primer mensaje en o antes de esa fecha, para empezar un tramo ahí (0 si no se puede). */
                        suspend fun idEn(fecha: Long): Long =
                            runCatching { tg.enviar(TdApi.GetChatMessageByDate(g.chatId, fecha.toInt())).id }.getOrDefault(0L)
                        when {
                            pend != null -> {
                                // Lectura cortada: primero lo publicado mientras tanto, después lo que faltaba.
                                leerYGuardar(pend.inicio - 600, 0L, {}) { }
                                val ts = pend.tramos.map { (ar, ab, id) -> Tramo(ar, ab, id, ar) }
                                if (ts.isNotEmpty()) {
                                    // El avance sigue donde se quedó (no vuelve a 0 %).
                                    val total = (pend.inicio - ts.minOf { it.abajo }).coerceAtLeast(1).toFloat()
                                    val hecho = ((pend.inicio - ts.maxOf { it.arriba }) / total).coerceIn(0f, 0.99f)
                                    leerTramos(ts, base = hecho, peso = 1f - hecho)
                                }
                            }
                            ultimaGrupo > 0 && !antiguo -> leerTramos(listOf(Tramo(inicio, maxOf(limite, ultimaGrupo - 600), 0L, inicio)))
                            else -> {
                                // Primera lectura: solo las últimas 2 semanas (unos minutos); «Leer más antiguo» trae los N días.
                                @Suppress("NAME_SHADOWING") val limite = if (antiguo) limite else maxOf(limite, inicio - 14 * 86_400L)
                                // Primera vuelta: los 2 últimos días. El resto (en 2 tramos, para leerlos a la vez si
                                // hace falta) queda apuntado y se lee en la segunda vuelta, como una lectura cortada.
                                val reciente = maxOf(limite, inicio - 2 * 86_400L)
                                val medio = (reciente + limite) / 2
                                val idReciente = if (reciente > limite) idEn(reciente) else 0L
                                val idMedio = if (idReciente != 0L && medio > limite) idEn(medio) else 0L
                                val resto = when {
                                    reciente <= limite || idReciente == 0L -> emptyList()
                                    idMedio != 0L -> listOf(Tramo(reciente, medio, idReciente, reciente), Tramo(medio, limite, idMedio, medio))
                                    else -> listOf(Tramo(reciente, limite, idReciente, reciente))
                                }
                                // Sin punto de partida para el resto: se lee todo seguido en esta vuelta.
                                val primero = Tramo(inicio, if (resto.isEmpty()) limite else reciente, 0L, inicio)
                                val ts = listOf(primero) + resto
                                val total = (inicio - limite).coerceAtLeast(1).toFloat()
                                apuntar(ts)
                                leerYGuardar(primero.abajo, 0L, { f -> avance[g.chatId] = ((inicio - f) / total).coerceIn(0f, 0.99f); mostrar() }) { lote ->
                                    primero.id = lote.minOf { it.id }; apuntar(ts)
                                }
                                if (resto.isNotEmpty()) {
                                    apuntar(resto)
                                    avance[g.chatId] = ((inicio - reciente) / total).coerceIn(0f, 0.99f); mostrar()
                                    segundaVuelta += g.chatId
                                    nuevosDe.merge(g.chatId, nuevos, Int::plus)
                                    return@async
                                }
                            }
                        }
                        prefs.edit().putLong("ultima_${g.chatId}", inicio).remove("pend_${g.chatId}").apply()
                        avance[g.chatId] = 1f; mostrar()
                        val n = nuevosDe.merge(g.chatId, nuevos, Int::plus)
                        synchronized(resumen) { resumen += "$nombre: $n nuevos" }
                    } finally { semaforo.release() }
                }
            }.forEach { it.await() }
        }
        vuelta(grupos)
        if (segundaVuelta.isNotEmpty()) vuelta(grupos.filter { it.chatId in segundaVuelta })
        runCatching { revisarGuardados(app, tg, grupos) }
        // Una sola vez al final (no en cada lote): repetidos, precios dudosos y antigüedad.
        withContext(Dispatchers.IO) {
            app.servicio.posprocesar(OpcionesImportacion(diasMaximos = app.ajustes.diasMaximos)) { paso, total, que ->
                // Progreso real del ordenado: paso y qué hace.
                leyendo = "Ordenando ($paso de $total): $que…"; porcentaje = paso.toFloat() / (total + 1)
                ServicioLectura.actualizar(app, leyendo!!, porcentaje)
            }
        }
        prefs.edit().putLong("ultima", Instant.now().epochSecond).putBoolean("leer_antiguo", false).apply()
        nuevosLeidos = nuevosDe.values.sum()
        resultado = "Al día. " + resumen.joinToString(" · ")
        app.tareas.avisarCambios()
        app.tareas.revisarAlertas()
    }

    /**
     * Favoritos y lista de la compra: comprueba en Telegram si sus anuncios siguen publicados. Los
     * borrados se quitan de la base (pasan a «Ya no disponible»); los editados se vuelven a leer
     * (por si ahora dicen «agotado»). Pocas peticiones: solo lo guardado, de 100 en 100.
     */
    private suspend fun revisarGuardados(app: ArvikoApp, tg: ClienteTelegram, grupos: List<ClienteTelegram.GrupoTg>) {
        val zona = arviko.motor.modelo.DiaCuba.ZONA
        for ((chatOrigen, ids) in app.guardados.mensajesGuardados()) {
            val g = grupos.firstOrNull { ClienteTelegram.idExportacion(it.chatId) == chatOrigen } ?: continue
            for (lote in ids.chunked(100)) {
                val r = tg.enviar(TdApi.GetMessages(g.chatId, lote.map { it shl 20 }.toLongArray()))
                val borrados = lote.filterIndexed { i, id ->
                    r.messages.getOrNull(i) == null &&
                        // Solo si Telegram confirma que no existe (no por un fallo de red).
                        runCatching { tg.enviar(TdApi.GetMessage(g.chatId, id shl 20)); false }
                            .getOrElse { e -> e is ErrorTelegram && e.codigo == 404 }
                }
                val presentes = r.messages.filterNotNull().filter { Cumplimiento.guardable(g.datos, it) }.mapNotNull { m ->
                    val t = ClienteTelegram.texto(m).takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    MensajeExportado(ClienteTelegram.idServidor(m), m.date.toLong(),
                        Instant.ofEpochSecond(m.date.toLong()).atZone(zona).toLocalDate(), t, m.editDate != 0)
                }
                withContext(Dispatchers.IO) {
                    if (presentes.isNotEmpty()) app.servicio.importarMensajes(chatOrigen, g.nombre, g.tipo, presentes,
                        OpcionesImportacion(diasMaximos = app.ajustes.diasMaximos, posproceso = false))
                    app.servicio.reflejarBorrados(chatOrigen, borrados)
                }
                kotlinx.coroutines.delay(150)
            }
        }
        app.tareas.avisarCambios()
    }

    /** Ajustes → Telegram: revisión con la app cerrada, claves y sesión. */
    @Composable
    fun Ajustes(app: ArvikoApp) {
        val c = MaterialTheme.colorScheme
        val tg = cliente(app)
        val estado by tg.estado.collectAsState()
        val alcance = rememberCoroutineScope()
        val prefs = remember { app.getSharedPreferences("telegram", Context.MODE_PRIVATE) }
        var segundoPlano by remember { mutableStateOf(prefs.getBoolean("segundo_plano", false)) }
        var confirmar by remember { mutableStateOf(false) }
        val permiso = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
        val conectado = estado is TdApi.AuthorizationStateReady
        arviko.app.ui.Bloque("Cuenta de Telegram", Iconos.Mensaje) {
            Text(if (conectado) "Conectada. Solo se leen los grupos que elijas en Importar." else "Sin conectar. Conéctala desde Importar.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Revisar con la app cerrada", style = MaterialTheme.typography.bodyLarge)
                    Text("Cada 3 horas, con internet y batería suficiente, lee lo nuevo y te avisa de tus alertas. Gasta algo de batería y datos.",
                        style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
                androidx.compose.material3.Switch(segundoPlano, { v ->
                    segundoPlano = v
                    prefs.edit().putBoolean("segundo_plano", v).apply()
                    if (v && !arviko.app.Notificaciones.permitidas(app)) permiso.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    RevisionPeriodica.programar(app, v)
                }, modifier = Modifier.padding(start = 12.dp))
            }
            // Con la clave de ARVIKO casi nadie necesita sus propias claves: va en «Opciones avanzadas»
            // para que nadie se desconecte sin querer.
            val oficial = arviko.app.telegram.oficial.ClaveOficial.incluida
            var avanzadas by remember { mutableStateOf(false) }
            var confirmarPropias by remember { mutableStateOf(false) }
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 8.dp)) {
                if (conectado) TextButton(onClick = { confirmar = true }) { Text("Cerrar sesión", color = c.error) }
                when {
                    !oficial -> if (Claves.leer(app) != null) TextButton(onClick = { cambiarClaves(app) }) { Text("Cambiar claves") }
                    !avanzadas -> TextButton(onClick = { avanzadas = true }) { Text("Opciones avanzadas") }
                    Claves.propias(app) != null -> TextButton(onClick = { cambiarClaves(app) }) { Text("Cambiar mis claves") }
                    else -> TextButton(onClick = { confirmarPropias = true }) { Text("Usar mis propias claves") }
                }
            }
            if (confirmarPropias) androidx.compose.material3.AlertDialog(onDismissRequest = { confirmarPropias = false },
                title = { Text("¿Usar tus propias claves?") },
                text = { Text("Solo hace falta si la clave de ARVIKO deja de funcionar. Tendrás que crear tus claves en la página de Telegram y quizás volver a entrar con tu número.") },
                confirmButton = { TextButton(onClick = {
                    confirmarPropias = false
                    arviko.app.telegram.oficial.ClaveOficial.desactivar(app)
                    cambiarClaves(app)
                }) { Text("Sí, usar las mías") } },
                dismissButton = { TextButton(onClick = { confirmarPropias = false }) { Text("Cancelar") } })
        }
        if (confirmar) androidx.compose.material3.AlertDialog(onDismissRequest = { confirmar = false },
            title = { Text("¿Cerrar la sesión de Telegram?") },
            text = { Text("Las ofertas ya guardadas se quedan. Para leer otra vez tendrás que entrar con tu número.") },
            confirmButton = { TextButton(onClick = {
                confirmar = false
                alcance.launch { runCatching { tg.cerrarSesion() }; prefs.edit().remove("ultima").apply() }
            }) { Text("Cerrar sesión", color = c.error) } },
            dismissButton = { TextButton(onClick = { confirmar = false }) { Text("Cancelar") } })
    }

    @Composable
    fun Bloque(app: ArvikoApp) {
        val tg = cliente(app)
        val estado by tg.estado.collectAsState()
        val faltanClaves by tg.faltanClaves.collectAsState()
        val claveNoDisponible by tg.claveNoDisponible.collectAsState()
        val oficialRechazada by tg.oficialRechazada.collectAsState()
        // Plan B: Telegram rechazó la clave de ARVIKO. Se cierra esta conexión y el asistente pide la propia.
        LaunchedEffect(oficialRechazada) { if (oficialRechazada) cambiarClaves(app) }
        val alcance = rememberCoroutineScope()
        val c = MaterialTheme.colorScheme
        var entrada by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        var trabajando by remember { mutableStateOf(false) }
        var grupos by remember { mutableStateOf<List<ClienteTelegram.GrupoTg>>(emptyList()) }
        var ofertasPorGrupo by remember { mutableStateOf<Map<Long, Int>>(emptyMap()) }
        LaunchedEffect(app.tareas.terminadas, grupos.size) {
            ofertasPorGrupo = withContext(Dispatchers.IO) { runCatching { app.db.dao().ofertasPorChat().associate { it.chatId to it.ofertas } }.getOrDefault(emptyMap()) }
        }
        val prefs = remember { app.getSharedPreferences("telegram", Context.MODE_PRIVATE) }
        var elegidos by remember { mutableStateOf(prefs.getStringSet("grupos", emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()) }
        var progreso by remember { mutableStateOf<String?>(null) }
        val ultima = remember(leyendo) { prefs.getLong("ultima", 0L) }
        // Android 13+: permiso para la notificación de progreso (si lo niega, la lectura sigue igual).
        val permiso = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
        fun pedirAvisos() {
            if (android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(app,
                    android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                permiso.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }

        fun intentar(accion: suspend () -> Unit) = alcance.launch {
            trabajando = true; error = null
            try { accion(); entrada = "" } catch (e: ErrorTelegram) { error = traducir(e) } catch (e: Exception) { error = if (esRed(e.message)) "No hay conexión con Telegram. Revisa tu internet y vuelve a intentarlo." else "Algo falló. Vuelve a intentarlo." }
            trabajando = false
        }

        Column(Modifier.fillMaxWidth().then(if (arviko.app.ui.Animaciones.reducir) Modifier else Modifier.animateContentSize())) {
            Column {
                val enEntrada = estado is TdApi.AuthorizationStateWaitPhoneNumber || estado is TdApi.AuthorizationStateWaitCode ||
                    estado is TdApi.AuthorizationStateWaitPassword
                // «¡Listo!» solo justo después de entrar (no cada vez que se abre la pantalla).
                var vioEntrada by remember { mutableStateOf(false) }
                if (enEntrada) vioEntrada = true
                // Al cambiar de paso, la pantalla baja sola hasta el campo activo.
                val traer = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
                LaunchedEffect(estado?.constructor, error) {
                    if (enEntrada || vioEntrada) { kotlinx.coroutines.delay(200); traer.bringIntoView() }
                }
                Column(Modifier.fillMaxWidth().bringIntoViewRequester(traer)) {
                when (val e = estado) {
                    null, is TdApi.AuthorizationStateWaitTdlibParameters ->
                        if (claveNoDisponible) {
                            GuiaEntrada("El teléfono no me dejó abrir tu sesión de Telegram. Sigue guardada: no hace falta conectarse otra vez. Vuelve a intentarlo o reinicia el teléfono.",
                                arviko.app.ui.Escena.PENSAR, "")
                            TextButton(onClick = { tg.reintentarClave() }) { Text("Volver a intentar") }
                        } else if (faltanClaves) {
                            if (arviko.app.telegram.oficial.ClaveOficial.incluida) AvisoPlanB(app)
                            AsistenteClaves.Mostrar(app) { tg.clavesListas() }
                        } else Cargando("Preparando la conexión…")
                    is TdApi.AuthorizationStateWaitPhoneNumber -> {
                        Pasos(1)
                        GuiaEntrada(error, arviko.app.ui.Escena.SALUDO, "Escribe tu número. Te enviaré un código a tu app de Telegram.")
                        arviko.app.ui.AvisoApiTelegram(Modifier.padding(bottom = 10.dp))
                        var pais by remember { mutableStateOf(Paises.porDefecto) }
                        Paso("Tu número de teléfono", "Sin el prefijo: ya va delante (toca la bandera para cambiar de país).", entrada, { entrada = it },
                            KeyboardType.Phone, trabajando, "Recibir código", delante = { SelectorPais(pais) { pais = it } }) {
                            intentar { tg.enviarTelefono(Paises.numeroCompleto(pais, entrada)) }
                        }
                        if (Claves.propias(app) != null && error != null) TextButton(onClick = { cambiarClaves(app); error = null }) { Text("Cambiar claves de Telegram") }
                    }
                    is TdApi.AuthorizationStateWaitCode -> {
                        Pasos(2)
                        GuiaEntrada(error, arviko.app.ui.Escena.BUSCAR, "¡Ya te envié el código a Telegram! Míralo en tu app de Telegram y escríbelo aquí.")
                        Paso("Código de Telegram", "Te llegó en la app de Telegram o por SMS.", entrada, { entrada = it },
                            KeyboardType.Number, trabajando, "Entrar") { intentar { tg.enviarCodigo(entrada.trim()) } }
                    }
                    is TdApi.AuthorizationStateWaitPassword -> {
                        Pasos(3)
                        GuiaEntrada(error, arviko.app.ui.Escena.CANDADO, "Tu cuenta tiene contraseña en dos pasos. Escribe la que pusiste en Telegram (no es el código).")
                        Paso("Contraseña en dos pasos", "La que pusiste en Telegram para proteger tu cuenta.", entrada, { entrada = it },
                            KeyboardType.Password, trabajando, "Entrar", oculto = true) { intentar { tg.enviarContrasena(entrada) } }
                    }
                    is TdApi.AuthorizationStateReady -> {
                        LaunchedEffect(Unit) { if (grupos.isEmpty()) intentar { grupos = tg.grupos() } }
                        ListoGrupos(app.ajustes.diasMaximos, grupos, elegidos, ofertasPorGrupo, ultima, vioEntrada, trabajando, progreso,
                            alElegir = { n -> elegidos = n; prefs.edit().putStringSet("grupos", n.map { it.toString() }.toSet()).apply() },
                            alLeer = { pedirAvisos(); lanzar(app, tg, grupos.ifEmpty { null }) },
                            alLeerAntiguo = { prefs.edit().putBoolean("leer_antiguo", true).apply(); lanzar(app, tg, grupos.ifEmpty { null }) },
                            alCerrarSesion = { intentar { tg.cerrarSesion(); grupos = emptyList()
                                app.getSharedPreferences("telegram", Context.MODE_PRIVATE).edit().remove("ultima").apply() } })
                    }
                    is TdApi.AuthorizationStateLoggingOut, is TdApi.AuthorizationStateClosing -> Cargando("Cerrando sesión…")
                    // Tras cerrar sesión TDLib queda cerrado: se empieza un cliente nuevo (vuelve a pedir el número).
                    is TdApi.AuthorizationStateClosed -> {
                        LaunchedEffect(tg) { reiniciar(); grupos = emptyList(); error = null }
                        Cargando("Cerrando sesión…")
                    }
                    // Pasos que ARVIKO no usa (p. ej. entrar con correo o código QR): se explica sin nombres técnicos.
                    else -> Text("Telegram pide un paso de inicio de sesión que ARVIKO aún no admite. Cierra la sesión e inténtalo con tu número.",
                        style = MaterialTheme.typography.bodySmall)
                }
                }
                // En los pasos de entrada el error lo dice ARVIKO junto al campo (GuiaEntrada).
                if (!enEntrada) error?.let {
                    Surface(color = c.errorContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            arviko.app.ui.Mascota(arviko.app.ui.Escena.SORPRESA, 48.dp, Modifier.padding(start = 6.dp))
                            Text(it, color = c.onErrorContainer, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
                        }
                    }
                }
            }
        }
    }

    private fun traducir(e: ErrorTelegram): String = when {
        e.message.orEmpty().contains("PHONE_NUMBER_INVALID") -> "El número no es válido. Escríbelo con el prefijo, por ejemplo +53…"
        e.message.orEmpty().contains("PHONE_CODE_INVALID") -> "El código no es correcto."
        e.message.orEmpty().contains("PHONE_CODE_EXPIRED") -> "El código caducó. Pide uno nuevo."
        e.message.orEmpty().contains("PASSWORD_HASH_INVALID") -> "La contraseña no es correcta."
        e.message.orEmpty().contains("API_ID_INVALID") || e.message.orEmpty().contains("API_ID_PUBLISHED_FLOOD") ->
            "Telegram no acepta esas claves. Toca «Cambiar claves de Telegram» y vuelve a pegarlas."
        e.codigo == 429 -> "Telegram pide esperar un poco antes de seguir."
        e.message.orEmpty().contains("PHONE_NUMBER_BANNED") -> "Telegram no deja usar ese número."
        e.message.orEmpty().contains("PHONE_NUMBER_FLOOD") || e.message.orEmpty().contains("FLOOD") -> "Demasiados intentos. Espera un rato y vuelve a probar."
        e.message.orEmpty().contains("PHONE_CODE_EMPTY") -> "Escribe el código que te llegó."
        e.message.orEmpty().contains("SESSION_PASSWORD_NEEDED") -> "Tu cuenta tiene contraseña en dos pasos: escríbela en el siguiente paso."
        esRed(e.message) -> "No hay conexión con Telegram. Revisa tu internet y vuelve a intentarlo."
        else -> "Telegram no aceptó el paso (${e.message?.take(60)}). Vuelve a intentarlo."
    }

    /** Fallos de conexión (sin internet, tiempo agotado): se explican sin términos técnicos. */
    private fun esRed(m: String?): Boolean {
        val t = m.orEmpty().lowercase()
        return listOf("connection", "network", "timeout", "timed out", "unreachable", "failed to connect", "socket").any { it in t }
    }

    /**
     * ARVIKO junto al paso activo de la entrada a Telegram: dice qué hacer o, si algo falló, el error.
     * Va encima del campo, sin taparlo. El código y la contraseña nunca se guardan: solo viven en el campo.
     */
    @Composable
    internal fun GuiaEntrada(error: String?, escena: arviko.app.ui.Escena, texto: String) {
        val c = MaterialTheme.colorScheme
        val fallo = error != null
        Surface(color = if (fallo) c.errorContainer else c.secondaryContainer, shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                arviko.app.ui.Mascota(if (fallo) arviko.app.ui.Escena.SORPRESA else escena, 52.dp)
                Text(error ?: texto, style = MaterialTheme.typography.bodyMedium,
                    color = if (fallo) c.onErrorContainer else c.onSecondaryContainer, modifier = Modifier.weight(1f).padding(start = 10.dp))
            }
        }
    }

    @Composable
    private fun Cargando(texto: String) {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Text(texto, style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        }
    }

    /** Número → Código → Contraseña, con el paso actual resaltado. */
    @Composable
    internal fun Pasos(actual: Int) {
        val c = MaterialTheme.colorScheme
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("Número", "Código", "Contraseña").forEachIndexed { i, nombre ->
                val n = i + 1
                val activo = n == actual
                val hecho = n < actual
                Box(Modifier.size(26.dp).clip(CircleShape).background(when { activo -> c.primary; hecho -> c.secondaryContainer; else -> c.surfaceContainerHighest }),
                    contentAlignment = Alignment.Center) {
                    if (hecho) Icon(Iconos.Hecho, null, Modifier.size(14.dp), tint = c.onSecondaryContainer)
                    else Text("$n", style = MaterialTheme.typography.labelMedium, color = if (activo) c.onPrimary else c.onSurfaceVariant)
                }
                Text(nombre, style = MaterialTheme.typography.labelMedium, color = if (activo) c.onSurface else c.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp))
                if (n < 3) HorizontalDivider(Modifier.weight(1f).padding(horizontal = 8.dp), color = c.outlineVariant)
            }
        }
    }

    @Composable
    internal fun Paso(etiqueta: String, ayuda: String, valor: String, alCambiar: (String) -> Unit, teclado: KeyboardType, trabajando: Boolean,
                     boton: String, oculto: Boolean = false, delante: (@Composable () -> Unit)? = null, alEnviar: () -> Unit) {
        Column {
            var ver by remember { mutableStateOf(false) }
            OutlinedTextField(valor, alCambiar, Modifier.fillMaxWidth(), label = { Text(etiqueta) }, singleLine = true, leadingIcon = delante,
                supportingText = { Text(ayuda) }, shape = RoundedCornerShape(14.dp),
                // Sin autocorrección: algunos teclados meten un espacio tras el punto.
                keyboardOptions = KeyboardOptions(keyboardType = teclado, autoCorrectEnabled = false),
                visualTransformation = if (oculto && !ver) PasswordVisualTransformation() else VisualTransformation.None,
                trailingIcon = if (oculto) ({
                    androidx.compose.material3.IconButton(onClick = { ver = !ver }) {
                        Icon(if (ver) Iconos.Ocultar else Iconos.Ver, if (ver) "Ocultar contraseña" else "Ver contraseña")
                    }
                }) else null)
            Button(onClick = alEnviar, enabled = !trabajando && valor.isNotBlank(), shape = RoundedCornerShape(16.dp),
                modifier = Modifier.hundir().fillMaxWidth().padding(top = 8.dp).height(52.dp)) { Text(if (trabajando) "Un momento…" else boton) }
        }
    }

    /** Bandera y prefijo delante del número; al tocarlo, la lista de países. */
    @Composable
    internal fun SelectorPais(pais: Pais, alElegir: (Pais) -> Unit) {
        var abierto by remember { mutableStateOf(false) }
        Box {
            Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Cambiar país") { abierto = true }
                .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(pais.bandera, style = MaterialTheme.typography.titleMedium)
                Text(" ${pais.prefijo}", style = MaterialTheme.typography.bodyLarge)
                Icon(Iconos.Abajo, null, Modifier.size(16.dp).padding(start = 2.dp))
            }
            androidx.compose.material3.DropdownMenu(abierto, { abierto = false }, Modifier.height(360.dp)) {
                Paises.todos.forEach { p ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("${p.bandera}  ${p.nombre}  ${p.prefijo}") },
                        onClick = { alElegir(p); abierto = false })
                }
            }
        }
    }

    /**
     * Plan B (capa 5): la clave de ARVIKO no se puede usar (Telegram la rechazó o el APK no es el
     * original). Se explica con calma y el asistente guía para poner la clave propia.
     */
    @Composable
    private fun AvisoPlanB(app: ArvikoApp) {
        val c = MaterialTheme.colorScheme
        val motivo = if (!arviko.app.telegram.oficial.ClaveOficial.firmaOriginal(app))
            "Esta copia de ARVIKO no es la original (no viene de la página oficial), así que no puede usar la clave de ARVIKO."
        else "Telegram no está aceptando ahora la clave de ARVIKO. Saldrá una versión nueva con otra; mientras tanto, puedes usar la tuya."
        Surface(color = c.secondaryContainer, contentColor = c.onSecondaryContainer, shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                arviko.app.ui.Mascota(arviko.app.ui.Escena.PENSAR, 48.dp)
                Text("$motivo Con tus propias claves todo sigue igual; ARVIKO te guía paso a paso.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 10.dp))
            }
        }
    }

    /** Lo que se ve con la sesión abierta: leer, grupos y cerrar sesión. Aparte de [Bloque] para poder probarlo con datos falsos. */
    @Composable
    internal fun ListoGrupos(diasMaximos: Int, grupos: List<ClienteTelegram.GrupoTg>, elegidos: Set<Long>, ofertasPorGrupo: Map<Long, Int>, ultima: Long,
                             vioEntrada: Boolean, trabajando: Boolean, progreso: String?, alElegir: (Set<Long>) -> Unit, alLeer: () -> Unit,
                             alLeerAntiguo: () -> Unit, alCerrarSesion: () -> Unit) {
        val c = MaterialTheme.colorScheme
            var filtro by remember { mutableStateOf("") }
            val nElegidos = elegidos.count { id -> grupos.any { it.chatId == id } }
            val formatoUltima = java.time.format.DateTimeFormatter.ofPattern("d MMM, h:mm a", java.util.Locale.forLanguageTag("es-ES"))
            val textoLectura = leyendo
            // Lámina azul: leer lo nuevo (o el avance mientras lee).
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF0B3FA6)).padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(textoLectura ?: if (elegidos.isEmpty()) "Elige al menos un grupo" else "Leer lo nuevo de $nElegidos ${if (nElegidos == 1) "grupo" else "grupos"}",
                            fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, letterSpacing = (-0.2).sp)
                        if (textoLectura == null && ultima > 0) Text("Última lectura: " + formatoUltima.format(Instant.ofEpochSecond(ultima).atZone(arviko.motor.modelo.DiaCuba.ZONA)),
                            fontSize = 13.sp, color = Color(0xFFCFE0FF), modifier = Modifier.padding(top = 2.dp))
                        if (textoLectura == null) Box(Modifier.padding(top = 10.dp).heightIn(min = 48.dp).then(
                            if (!trabajando && elegidos.isNotEmpty()) Modifier.clickable(onClickLabel = "Leer ahora") { alLeer() } else Modifier),
                            contentAlignment = Alignment.CenterStart) {
                            Row(Modifier.clip(RoundedCornerShape(10.dp)).background(if (!trabajando && elegidos.isNotEmpty()) Color.White else Color(0x66FFFFFF)).padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Iconos.Importar, null, Modifier.size(16.dp), tint = Color(0xFF0A56CC))
                                Text("Leer ahora", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0A56CC))
                            }
                        }
                    }
                    // ARVIKO baila mientras lee tus grupos.
                    arviko.app.ui.Mascota(if (textoLectura != null) arviko.app.ui.Escena.BAILE else arviko.app.ui.Escena.REPOSO, 72.dp)
                }
                if (textoLectura != null) {
                    arviko.app.ui.OfertasCayendo((porcentaje * 20).toInt(), Modifier.align(Alignment.CenterHorizontally))
                    LinearProgressIndicator(progress = { porcentaje }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), color = Color.White, trackColor = Color(0x44FFFFFF))
                    Text("Puedes cambiar de pantalla o salir de la app: la lectura sigue y lo nuevo aparece en Buscar.",
                        fontSize = 12.sp, color = Color(0xFFCFE0FF), modifier = Modifier.padding(top = 6.dp))
                }
            }
            if (textoLectura == null) (errorLectura ?: resultado ?: progreso)?.let {
                if (errorLectura == null && resultado != null) nuevosLeidos?.let { n ->
                    Column(Modifier.padding(top = 12.dp, start = 8.dp)) { arviko.app.ui.ResumenLeidas(n, "leidas$ultima", "mensajes nuevos") }
                }
                Text(it, style = MaterialTheme.typography.bodySmall, color = c.secondary, modifier = Modifier.padding(top = 8.dp, start = 8.dp))
            }
            if (ultima > 0 && leyendo == null) Row(Modifier.fillMaxWidth().padding(top = 3.dp).heightIn(min = 58.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceContainer)
                .clickable(onClickLabel = "Leer más antiguo") { alLeerAntiguo() }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Leer más antiguo, hasta ${diasMaximos} días", fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Icon(Iconos.Abajo, null, Modifier.size(16.dp).graphicsLayer { rotationZ = -90f }, tint = c.onSurfaceVariant)
            }
            if (vioEntrada) Box(Modifier.padding(top = 8.dp)) { GuiaEntrada(null, arviko.app.ui.Escena.BAILE, "¡Listo! Ya estás dentro. Ahora elige tus grupos.") }
            // FlowRow: con letra muy grande «Todos» y «Ninguno» bajan de línea en vez de partir el texto.
            val clave = filtro.trim().lowercase()
            val visibles = if (clave.isEmpty()) grupos else grupos.filter { it.nombre.lowercase().contains(clave) }
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(start = 8.dp, top = 14.dp), horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically) {
                Text("Tus grupos", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
                if (grupos.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("$nElegidos de ${grupos.size}", fontSize = 13.sp, color = c.onSurfaceVariant, modifier = Modifier.padding(end = 4.dp))
                    TextButton(onClick = { alElegir(elegidos + visibles.map { it.chatId }) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Todos") }
                    TextButton(onClick = { alElegir(elegidos - visibles.map { it.chatId }.toSet()) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ninguno") }
                }
            }
            if (grupos.isEmpty() && trabajando) Cargando("Buscando tus grupos…")
            if (grupos.size > 5) Row(Modifier.fillMaxWidth().padding(top = 2.dp).heightIn(min = 46.dp).clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerHigh).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Iconos.Buscar, null, Modifier.size(18.dp), tint = c.onSurfaceVariant)
                Box(Modifier.weight(1f)) {
                    if (filtro.isEmpty()) Text("Buscar grupo", fontSize = 15.sp, color = c.onSurfaceVariant)
                    androidx.compose.foundation.text.BasicTextField(filtro, { filtro = it }, Modifier.fillMaxWidth().semantics { contentDescription = "Buscar grupo" }, singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 15.sp, color = c.onSurface), cursorBrush = androidx.compose.ui.graphics.SolidColor(c.secondary))
                }
            }
            // Caja de altura fija (unos 5 grupos) con su propio desplazamiento: con 30 grupos no se alarga la pantalla.
            Column(Modifier.fillMaxWidth().padding(top = 3.dp).heightIn(max = if (arviko.app.ui.pocoAncho()) 480.dp else 360.dp)
                .verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                val (compraventa, otros) = visibles.partition { ClienteTelegram.esCompraventa(it.nombre) }
                listOf("Compraventa" to compraventa, "Otros grupos" to otros).filter { it.second.isNotEmpty() }.forEach { (titulo, lista) ->
                    if (compraventa.isNotEmpty() && otros.isNotEmpty()) Text(titulo, fontSize = 13.sp, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 6.dp))
                    lista.forEach { g -> FilaGrupo(g, g.chatId in elegidos, ofertasPorGrupo[g.chatId]) { v -> alElegir(if (v) elegidos + g.chatId else elegidos - g.chatId) } }
                }
                if (visibles.isEmpty() && grupos.isNotEmpty()) Text("Ningún grupo con ese nombre.", style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant, modifier = Modifier.padding(8.dp))
            }
            Text("Solo se leen los grupos que elijas. No se guardan nombres ni teléfonos.", fontSize = 13.sp, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 10.dp))
            Text("La primera vez se leen las últimas 2 semanas (con «Leer más antiguo», hasta ${diasMaximos} días); después, solo lo nuevo. Al abrir la app se ponen al día solos si pasaron más de 15 minutos. ARVIKO nunca envía mensajes. Cuando abres un anuncio en detalle, Telegram lo cuenta como visto, igual que si lo abrieras allí. Los grupos que protegen su contenido no aparecen.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 6.dp))
            TextButton(onClick = alCerrarSesion, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cerrar sesión de Telegram", color = c.error) }
    }

    /** Un grupo como fila del boceto: círculo con su inicial, nombre y el interruptor. */
    @Composable
    private fun FilaGrupo(g: ClienteTelegram.GrupoTg, elegido: Boolean, ofertas: Int?, alCambiar: (Boolean) -> Unit) {
        val c = MaterialTheme.colorScheme
        val nombre = arviko.app.ui.grupoCorto(g.nombre)
        Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceContainer)
            .toggleable(elegido, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = alCambiar).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(if (elegido) c.primary else c.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                Text(nombre.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (elegido) Color.White else c.onSurfaceVariant)
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(nombre, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(listOfNotNull(ofertas?.let { if (it == 1) "1 oferta" else "$it ofertas" }, if (g.archivado) "En chats archivados" else if (elegido) "Se lee" else "No se lee").joinToString(" · "), fontSize = 12.5.sp, color = c.onSurfaceVariant)
            }
            androidx.compose.material3.Switch(elegido, null)
        }
    }

    /** «● Telegram conectado» junto al título de Importar. */
    @Composable
    fun EstadoConexion(app: ArvikoApp) {
        val estado by cliente(app).estado.collectAsState()
        val c = MaterialTheme.colorScheme
        val listo = estado is TdApi.AuthorizationStateReady
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(if (listo) arviko.app.ui.verdeAhorroColor() else c.onSurfaceVariant))
            Text(if (listo) "Telegram conectado" else "Sin conectar", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = if (listo) arviko.app.ui.verdeAhorroColor() else c.onSurfaceVariant)
        }
    }
}
