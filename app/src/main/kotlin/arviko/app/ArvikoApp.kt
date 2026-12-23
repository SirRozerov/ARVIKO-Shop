package arviko.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import arviko.datos.ArvikoDatabase
import arviko.datos.RepositorioOfertas
import arviko.datos.ServicioImportacion
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** Punto de entrada: una sola base de datos, privada de la app y cifrada (SQLCipher, desde la 0.14). */
class ArvikoApp : Application() {
    private val alAbrirBase = Any()
    private val baseAbierta = lazy(alAbrirBase) {
        // Base cifrada con SQLCipher (0.14): si viene en claro de una versión anterior, se cifra antes de abrirla.
        BaseCifrada.abrir(this, ::construirBase, estaVacia = ::sinDatosDeLaPersona, cerrar = { it.close() })
    }
    /** Lanza [BaseNoDisponible] si ahora no se puede abrir; la próxima vez que se pida se vuelve a intentar. */
    val db: ArvikoDatabase by baseAbierta

    private fun sinDatosDeLaPersona(b: ArvikoDatabase): Boolean =
        listOf("grupo", "favorito", "busqueda_guardada", "lista_compra", "alerta").none { tabla ->
            b.openHelper.writableDatabase.query("SELECT 1 FROM $tabla LIMIT 1").use { it.moveToFirst() }
        }

    private fun construirBase(clave: ByteArray): ArvikoDatabase {
        val base = Room.databaseBuilder<ArvikoDatabase>(this, getDatabasePath("arviko.db").absolutePath)
            .openHelperFactory(net.zetetic.database.sqlcipher.SupportOpenHelperFactory(clave))
            .setQueryCoroutineContext(Dispatchers.IO)
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("PRAGMA foreign_keys = ON")
                    // Con WAL, NORMAL es seguro ante cierres de la app y escribe bastante más rápido.
                    db.query("PRAGMA synchronous = NORMAL").close()
                    // El diario WAL no pasa de 16 MB en disco tras cada volcado.
                    db.query("PRAGMA journal_size_limit = 16777216").close()
                }
            })
            .build()
        // Se abre ya, y no con la primera consulta: así se sabe si se puede antes de enseñar ninguna pantalla.
        try { base.openHelper.writableDatabase } catch (e: Exception) { runCatching { base.close() }; throw e }
        return base
    }

    enum class EstadoBase { ABRIENDO, LISTA, NO_DISPONIBLE }
    var estadoBase by androidx.compose.runtime.mutableStateOf(EstadoBase.ABRIENDO)
        private set

    val repositorio by lazy { RepositorioOfertas(db) }
    val tendencias by lazy { arviko.datos.RepositorioTendencias(db) }
    val guardados by lazy { arviko.datos.RepositorioGuardados(db, repositorio) }
    val compras by lazy { arviko.datos.RepositorioCompras(db) }
    /** Ciudad elegida en Buscar y Tendencias (null = todas). Compartida entre pantallas. */
    var ciudad by androidx.compose.runtime.mutableStateOf<String?>(null)
        private set
    fun elegirCiudad(c: String?) { ciudad = c; ajustes.ciudad = c }
    override fun onCreate() { super.onCreate(); Gama.detectar(this); ciudad = ajustes.ciudad; arviko.app.ui.Peso.modo = ajustes.modoPeso
        arviko.app.ui.Conversion.modo = ajustes.modoConversion; arviko.app.ui.Conversion.tasaMia = ajustes.tasaMia
        arviko.app.ui.ModoFacil.activo = ajustes.modoFacil
        // 0.20: un solo estilo para todos (decisión de Roz, 7 dic 2026). El clásico ya no se ofrece.
        ajustes.estilo = "nuevo"
        arviko.app.ui.Estilo.nuevo = true
        arviko.app.ui.Animaciones.reducir = ajustes.reducirAnimaciones
        AvisoVersion.programar(this, ajustes.avisoVersion) }
    /**
     * Arranque más rápido (decisión del proyecto, 4 dic 2026): la base cifrada se abre en segundo plano
     * mientras se ve la pantalla de inicio (cargar SQLCipher, pedir la llave al Keystore y derivarla),
     * en vez de hacerlo en el hilo de la pantalla con la primera consulta. Solo desde la pantalla
     * principal: las tareas de fondo (aviso de versión) no la abren si no la necesitan.
     */
    fun abrirBaseEnSegundoPlano(deCero: Boolean = false) {
        if (estadoBase == EstadoBase.LISTA) return
        estadoBase = EstadoBase.ABRIENDO
        Thread({
            estadoBase = runCatching {
                // Una tarea de fondo pudo abrirla mientras tanto: una base en uso no se aparta.
                if (deCero) synchronized(alAbrirBase) { if (!baseAbierta.isInitialized()) BaseCifrada.empezarDeCero(this) }
                db
            }.fold({ EstadoBase.LISTA }, { EstadoBase.NO_DISPONIBLE })
        }, "arviko-abrir-base").start()
    }
    val servicio by lazy { ServicioImportacion(db) }
    val bloqueo by lazy { Bloqueo(this) }
    /** Sección abierta en Ajustes (se recuerda al volver). */
    var seccionAjustes by androidx.compose.runtime.mutableStateOf<String?>(null)
    val ajustes by lazy { Ajustes(getSharedPreferences("ajustes", Context.MODE_PRIVATE), this) }
    val tareas by lazy { Tareas(this) }
}

/** Preferencias del usuario. Los medicamentos se ocultan por defecto (decisión del proyecto, 2 dic 2026). */
class Ajustes(private val prefs: android.content.SharedPreferences, private val contexto: Context) {
    /** La guía corta de la primera vez ya se vio. */
    var guiaVista: Boolean
        get() = prefs.getBoolean("guia_vista", false)
        set(v) { prefs.edit().putBoolean("guia_vista", v).apply() }

    var ocultarMedicamentos: Boolean
        get() = prefs.getBoolean("ocultar_medicamentos", true)
        set(v) { prefs.edit().putBoolean("ocultar_medicamentos", v).apply() }

    /** Último recuento de ofertas: la cabecera lo enseña al abrir, mientras el recuento nuevo (lento con muchas ofertas) termina. */
    var ultimoTotalOfertas: Int
        get() = prefs.getInt("ultimo_total_ofertas", 0)
        set(v) { prefs.edit().putInt("ultimo_total_ofertas", v).apply() }

    /** Solo se guardan las publicaciones de los últimos N días (60 por defecto). */
    var diasMaximos: Int
        get() = prefs.getInt("dias_maximos", ServicioImportacion.DIAS_MAXIMOS_POR_DEFECTO)
        set(v) { prefs.edit().putInt("dias_maximos", v).apply() }

    /** Oscuro por defecto, como el logo. */
    var tema: arviko.app.ui.ModoTema
        get() = runCatching { arviko.app.ui.ModoTema.valueOf(prefs.getString("tema", null) ?: "OSCURO") }.getOrDefault(arviko.app.ui.ModoTema.OSCURO)
        set(v) { prefs.edit().putString("tema", v.name).apply() }

    var modoConversion: arviko.app.ui.ModoConversion
        get() = runCatching { arviko.app.ui.ModoConversion.valueOf(prefs.getString("modo_conversion", null) ?: "HOY") }.getOrDefault(arviko.app.ui.ModoConversion.HOY)
        set(v) { prefs.edit().putString("modo_conversion", v.name).apply() }
    var tasaMia: Double?
        get() = prefs.getFloat("tasa_mia", -1f).takeIf { it > 0 }?.toDouble()
        set(v) { prefs.edit().putFloat("tasa_mia", (v ?: -1.0).toFloat()).apply() }
    /** Estilo de Buscar, Lista y Tendencias: «nuevo» o «clasico» (null: aún sin decidir, ver onCreate). */
    var estilo: String?
        get() = prefs.getString("estilo", null)
        set(v) { prefs.edit().putString("estilo", v).apply() }

    /** Ya se ofreció probar el estilo nuevo a quien usa el clásico (una sola vez, nunca se cambia solo). */
    var estiloOfrecido: Boolean
        get() = prefs.getBoolean("estilo_ofrecido", false)
        set(v) { prefs.edit().putBoolean("estilo_ofrecido", v).apply() }

    /** Ya se ofreció el Modo fácil por tener la letra grande (se ofrece una sola vez, nunca se activa solo). */
    var modoFacilOfrecido: Boolean
        get() = prefs.getBoolean("modo_facil_ofrecido", false)
        set(v) { prefs.edit().putBoolean("modo_facil_ofrecido", v).apply() }
    /** Modo fácil: todo más grande (letra y botones). Apagado de fábrica. */
    var modoFacil: Boolean
        get() = prefs.getBoolean("modo_facil", false)
        set(v) { prefs.edit().putBoolean("modo_facil", v).apply() }
    /** Aviso diario de versión nueva (consulta pública a GitHub). Encendido de fábrica; se apaga en Ajustes. */
    var avisoVersion: Boolean
        get() = prefs.getBoolean("aviso_version", true)
        set(v) { prefs.edit().putBoolean("aviso_version", v).apply() }
    /** Última versión de la que ya se avisó (para no repetir el aviso cada día). */
    var versionAvisada: String?
        get() = prefs.getString("version_avisada", null)
        set(v) { prefs.edit().putString("version_avisada", v).apply() }
    /** Día (epoch) de la última consulta de versión hecha al abrir: como mucho una al día. */
    var ultimaComprobacionVersion: Long
        get() = prefs.getLong("ultima_comprobacion_version", -1)
        set(v) { prefs.edit().putLong("ultima_comprobacion_version", v).apply() }
    /** Versión nueva conocida y su enlace (ya validado: solo github.com/…/releases). */
    var versionPendiente: String?
        get() = prefs.getString("version_pendiente", null)
        set(v) { prefs.edit().putString("version_pendiente", v).apply() }
    var enlacePendiente: String?
        get() = prefs.getString("enlace_pendiente", null)
        set(v) { prefs.edit().putString("enlace_pendiente", v).apply() }
    /** Última versión cuyo aviso en pantalla ya se vio (sale una sola vez por versión). */
    var versionVistaEnApp: String?
        get() = prefs.getString("version_vista_app", null)
        set(v) { prefs.edit().putString("version_vista_app", v).apply() }
    /** Reducir animaciones: apagada de fábrica, solo la cambia el usuario. */
    var reducirAnimaciones: Boolean
        // Sin elección propia, reducidas en teléfonos modestos (0.22).
        get() = prefs.getBoolean("reducir_animaciones", Gama.modesta)
        set(v) { prefs.edit().putBoolean("reducir_animaciones", v).apply() }
    var tamanoLetra: Float
        get() = prefs.getFloat("tamano_letra", 1f)
        set(v) { prefs.edit().putFloat("tamano_letra", v).apply() }

    var modoPeso: arviko.app.ui.ModoPeso
        get() = runCatching { arviko.app.ui.ModoPeso.valueOf(prefs.getString("modo_peso", null) ?: "AUTO") }.getOrDefault(arviko.app.ui.ModoPeso.AUTO)
        set(v) { prefs.edit().putString("modo_peso", v.name).apply() }

    /** Ciudad elegida para buscar y para la tasa; null = todas. */
    var ciudad: String?
        get() = prefs.getString("ciudad", null)
        set(v) { prefs.edit().putString("ciudad", v).apply() }

    /** Resumen semanal (0.21): aviso los domingos con lo que subió y bajó. Apagado de fábrica. */
    var resumenSemanal: Boolean
        get() = prefs.getBoolean("resumen_semanal", false)
        set(v) { prefs.edit().putBoolean("resumen_semanal", v).apply() }

    /** Guardar las búsquedas recientes (0.21). Encendido; se pueden borrar y apagar. */
    var guardarRecientes: Boolean
        get() = prefs.getBoolean("guardar_recientes", true)
        set(v) { prefs.edit().putBoolean("guardar_recientes", v).apply() }

    /** Búsquedas recientes, cifradas con la llave del teléfono (las búsquedas dicen qué compras). */
    var recientes: List<String>
        get() = prefs.getString("recientes_c", null)?.let { BaseCifrada.descifrarTexto(contexto, it) }
            ?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()
        set(v) {
            if (v.isEmpty()) prefs.edit().remove("recientes_c").apply()
            else BaseCifrada.cifrarTexto(contexto, v.joinToString("\n"))?.let { prefs.edit().putString("recientes_c", it).apply() }
        }
}

/** Búsquedas recientes: la última primero, sin repetir (sin distinguir mayúsculas), como mucho [max]. */
object Recientes {
    fun anadir(lista: List<String>, texto: String, max: Int = 8): List<String> {
        val t = texto.trim().replace(Regex("\\s+"), " ")
        if (t.isEmpty()) return lista
        return (listOf(t) + lista.filterNot { it.equals(t, ignoreCase = true) }).take(max)
    }
}
