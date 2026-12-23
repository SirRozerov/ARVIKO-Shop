package arviko.app.telegram

import android.content.Context
import android.os.Build
import arviko.app.BuildConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Error de Telegram con su código (p. ej. 429 = demasiadas peticiones). */
class ErrorTelegram(val codigo: Int, mensaje: String) : Exception(mensaje)

/**
 * Cliente mínimo de TDLib para el prototipo privado: solo inicia sesión y LEE grupos.
 * Nunca envía mensajes. Solo marca como visto el anuncio que el usuario abre en detalle. Sin base de mensajes de TDLib en el teléfono
 * (useMessageDatabase = false): lo único que se guarda es lo que ARVIKO extrae.
 */
class ClienteTelegram(private val contexto: Context) {
    private val _estado = MutableStateFlow<TdApi.AuthorizationState?>(null)
    val estado: StateFlow<TdApi.AuthorizationState?> = _estado

    /** Telegram pidió esperar (FLOOD_WAIT) en esta sesión: las lecturas van más despacio. */
    @Volatile var frenado = false

    /** true cuando faltan las claves de Telegram de la persona: la pantalla muestra el asistente. */
    private val _faltanClaves = MutableStateFlow(false)
    val faltanClaves: StateFlow<Boolean> = _faltanClaves

    /** Telegram rechazó la clave oficial de ARVIKO: la pantalla explica el plan B (poner la propia). */
    private val _oficialRechazada = MutableStateFlow(false)
    val oficialRechazada: StateFlow<Boolean> = _oficialRechazada
    @Volatile private var conOficial = false

    /** Plan B (capa 5): si el error dice que la clave no sirve y era la oficial, se marca y se avisa. */
    private fun revisarRechazo(mensaje: String?) {
        if (!conOficial || !arviko.app.telegram.oficial.ClaveOficial.esRechazo(mensaje)) return
        arviko.app.telegram.oficial.ClaveOficial.marcarRechazada(contexto)
        conOficial = false
        _oficialRechazada.value = true
    }

    private val cliente: Client = run {
        Client.execute(TdApi.SetLogVerbosityLevel(0))
        Client.create({ actualizacion -> alActualizar(actualizacion) }, null, null)
    }

    private fun alActualizar(o: TdApi.Object) {
        if (o is TdApi.UpdateAuthorizationState) {
            _estado.value = o.authorizationState
            if (o.authorizationState is TdApi.AuthorizationStateWaitTdlibParameters) enviarParametros()
        }
    }

    /** Tras pegar las claves en el asistente: se arranca la conexión con ellas. */
    fun clavesListas() {
        if (_estado.value is TdApi.AuthorizationStateWaitTdlibParameters) enviarParametros()
    }

    /** El teléfono no deja usar la clave de la sesión ahora mismo. La sesión sigue guardada. */
    private val _claveNoDisponible = MutableStateFlow(false)
    val claveNoDisponible: StateFlow<Boolean> = _claveNoDisponible

    /** En otro hilo: la espera entre intentos no puede parar la pantalla. */
    fun reintentarClave() {
        if (_claveNoDisponible.compareAndSet(true, false)) Thread({ clavesListas() }, "arviko-clave-sesion").start()
    }

    private fun enviarParametros() {
        val claveSesion = try {
            Claves.deLaSesion(contexto).also { Claves.comprobarPropias(contexto) }
        } catch (e: Exception) { _claveNoDisponible.value = true; return }
        val claves = Claves.leer(contexto)
        _faltanClaves.value = claves == null
        if (claves == null) return
        conOficial = Claves.usandoOficial(contexto)
        val dir = contexto.filesDir.resolve("tdlib").absolutePath
        val p = TdApi.SetTdlibParameters().apply {
            useTestDc = false
            databaseDirectory = dir
            filesDirectory = "$dir/archivos"
            databaseEncryptionKey = claveSesion
            useFileDatabase = false
            useChatInfoDatabase = true
            useMessageDatabase = false
            useSecretChats = false
            apiId = claves.apiId
            apiHash = claves.apiHash
            systemLanguageCode = "es"
            deviceModel = Build.MODEL ?: "Android"
            systemVersion = Build.VERSION.RELEASE ?: ""
            applicationVersion = "ARVIKO ${BuildConfig.VERSION_NAME}"
        }
        cliente.send(p) { r -> if (r is TdApi.Error) revisarRechazo(r.message) }
    }

    /** Envía una petición y espera la respuesta. Respeta las esperas que pide Telegram (FLOOD_WAIT). */
    suspend fun <T : TdApi.Object> enviar(f: TdApi.Function<T>, intentos: Int = 3): T {
        repeat(intentos) {
            try { return enviarUnaVez(f) } catch (e: ErrorTelegram) {
                if (e.codigo != 429) throw e
                // Telegram pidió esperar: a partir de ahora, pausas más largas entre páginas (freno automático).
                frenado = true
                val segundos = Regex("retry after (\\d+)").find(e.message.orEmpty())?.groupValues?.get(1)?.toLongOrNull() ?: 5
                delay((segundos + 1) * 1000)
            }
        }
        return enviarUnaVez(f)
    }

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : TdApi.Object> enviarUnaVez(f: TdApi.Function<T>): T = suspendCancellableCoroutine { cont ->
        cliente.send(f) { r ->
            if (r is TdApi.Error) { revisarRechazo(r.message); cont.resumeWithException(ErrorTelegram(r.code, r.message)) }
            else cont.resume(r as T)
        }
    }

    suspend fun enviarTelefono(numero: String) = enviar(TdApi.SetAuthenticationPhoneNumber(numero, null))
    suspend fun enviarCodigo(codigo: String) = enviar(TdApi.CheckAuthenticationCode(codigo))
    suspend fun enviarContrasena(clave: String) = enviar(TdApi.CheckAuthenticationPassword(clave))
    suspend fun cerrarSesion() = enviar(TdApi.LogOut())

    /** Cierra este cliente (para empezar otro con claves nuevas). */
    fun cerrar() { cliente.send(TdApi.Close()) { } }

    /** Grupo legible: id de chat de TDLib, nombre y tipo en el formato de las exportaciones. */
    data class GrupoTg(val chatId: Long, val nombre: String, val tipo: String, val archivado: Boolean = false,
                       val datos: arviko.motor.cumplimiento.DatosChat = arviko.motor.cumplimiento.DatosChat(arviko.motor.cumplimiento.TipoChat.SUPERGRUPO))

    /**
     * Grupos y supergrupos del usuario que se pueden leer según [Cumplimiento]: fuera canales, chats
     * privados, grupos vinculados a un canal, grupos de difusión y grupos con contenido protegido.
     */
    suspend fun grupos(): List<GrupoTg> {
        // Chats principales y archivados (muchos guardan ahí los grupos de compraventa).
        val listas = listOf<TdApi.ChatList>(TdApi.ChatListMain(), TdApi.ChatListArchive())
        val archivados = HashSet<Long>()
        val ids = LinkedHashSet<Long>()
        for (l in listas) {
            runCatching { enviar(TdApi.LoadChats(l, 500)) }
            val r = runCatching { enviar(TdApi.GetChats(l, 500)).chatIds }.getOrDefault(LongArray(0))
            if (l is TdApi.ChatListArchive) archivados += r.toList()
            ids += r.toList()
        }
        return ids.toList().mapNotNull { id ->
            val chat = runCatching { enviar(TdApi.GetChat(id)) }.getOrNull() ?: return@mapNotNull null
            when (val t = chat.type) {
                is TdApi.ChatTypeBasicGroup -> if (!Cumplimiento.chatElegible(chat, null)) null
                    else GrupoTg(id, chat.title, "private_group", id in archivados, Cumplimiento.datosChat(chat, null))
                is TdApi.ChatTypeSupergroup -> if (t.isChannel) null else {
                    // Sin los datos del supergrupo no se puede saber si está vinculado a un canal: no se lista.
                    val sg = runCatching { enviar(TdApi.GetSupergroup(t.supergroupId)) }.getOrNull() ?: return@mapNotNull null
                    if (!Cumplimiento.chatElegible(chat, sg)) return@mapNotNull null
                    val publico = sg.usernames?.activeUsernames?.isNotEmpty() == true
                    GrupoTg(id, chat.title, if (publico) "public_supergroup" else "private_supergroup", id in archivados,
                        Cumplimiento.datosChat(chat, sg))
                }
                else -> null
            }
        }.sortedWith(compareByDescending<GrupoTg> { PALABRAS_COMPRAVENTA.containsMatchIn(it.nombre.lowercase()) }.thenBy { it.nombre.lowercase() })
    }

    /**
     * Mensajes de un grupo desde [desdeUnix] (segundos UTC), del más nuevo al más viejo, en páginas de
     * 100 (el máximo de Telegram) con una pausa corta entre páginas. Cada [tamLote] mensajes se entregan
     * a [alLote] para guardarlos ya: así las ofertas más recientes aparecen mientras sigue leyendo.
     */
    suspend fun mensajes(chatId: Long, desdeUnix: Long, pausaMs: Long = 150, tamLote: Int = 2000, desdeId: Long = 0L,
                         alPagina: (fechaMasVieja: Int) -> Unit = {},
                         alLote: suspend (List<TdApi.Message>) -> Unit) {
        val pendiente = mutableListOf<TdApi.Message>()
        var lotes = 0
        var desde = desdeId
        while (true) {
            val pagina = enviar(TdApi.GetChatHistory(chatId, desde, 0, 100, false)).messages
            if (pagina.isEmpty()) break
            pendiente += pagina.filter { it.date >= desdeUnix }
            alPagina(pagina.last().date)
            // El primer lote es pequeño para ver ofertas enseguida; los siguientes, grandes (guardar cuesta).
            if (pendiente.size >= (if (lotes == 0) 300 else tamLote)) { alLote(pendiente.toList()); pendiente.clear(); lotes++ }
            if (pagina.last().date < desdeUnix) break
            desde = pagina.last().id
            delay(if (frenado) pausaMs + 1000 else pausaMs)
        }
        if (pendiente.isNotEmpty()) alLote(pendiente)
    }

    /**
     * Marca como visto en Telegram el anuncio que el usuario abrió en detalle (términos de la API, 1.4:
     * no alterar los avisos de lectura). [idExport] y [tipo] son los del grupo guardado en ARVIKO.
     */
    suspend fun marcarVisto(idExport: Long, tipo: String, idMensajeServidor: Long) {
        val chatId = if (tipo == "private_group") -idExport else -1_000_000_000_000L - idExport
        enviar(TdApi.ViewMessages(chatId, longArrayOf(idMensajeServidor shl 20), TdApi.MessageSourceOther(), true), intentos = 1)
    }

    companion object {
        /** Grupos que parecen de compraventa: se muestran primero. */
        fun esCompraventa(nombre: String) = PALABRAS_COMPRAVENTA.containsMatchIn(nombre.lowercase())
        private val PALABRAS_COMPRAVENTA = Regex("venta|vende|compra|revolico|oferta|shopping|tienda|mercado|negocio|servy|buty|domicilio")

        /** Texto del mensaje (o pie de foto/vídeo); vacío si no tiene. */
        fun texto(m: TdApi.Message): String = when (val c = m.content) {
            is TdApi.MessageText -> c.text.text
            is TdApi.MessagePhoto -> c.caption.text
            is TdApi.MessageVideo -> c.caption.text
            is TdApi.MessageDocument -> c.caption.text
            else -> ""
        }

        /** Id de chat en el formato de las exportaciones: «-1001348461519» → 1348461519. */
        fun idExportacion(chatId: Long): Long = if (chatId < -1_000_000_000_000L) -chatId - 1_000_000_000_000L else -chatId

        /** Id del mensaje en el servidor (el de las exportaciones y los enlaces t.me). */
        fun idServidor(m: TdApi.Message): Long = m.id shr 20
    }
}
