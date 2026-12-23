package arviko.datos

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import arviko.datos.entidades.GrupoEntidad
import arviko.datos.entidades.ImportacionEntidad
import arviko.datos.entidades.MensajeEntidad
import arviko.datos.entidades.PosibleDuplicadoEntidad
import arviko.datos.entidades.ProductoEntidad
import arviko.motor.extraccion.ExtractorOfertas
import arviko.motor.importacion.ErrorImportacion
import arviko.motor.importacion.ImportadorTelegramDesktop
import arviko.motor.importacion.MensajeExportado
import arviko.motor.importacion.MotivoIgnorado
import arviko.motor.modelo.Publicacion
import arviko.motor.normalizacion.Privacidad
import arviko.motor.normalizacion.Texto
import arviko.motor.reglas.Deduplicador
import arviko.motor.reglas.OfertaIndexada
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate

data class OpcionesImportacion(
    /** Días que se conserva el texto de los mensajes; después solo quedan las ofertas (historial de precios). */
    val diasRetencionTexto: Int = 30,
    /**
     * Solo se guardan las publicaciones de los últimos N días, contados desde hoy; lo más antiguo
     * está prácticamente obsoleto (decisión del proyecto, 2 dic 2026). Lo que ya estaba guardado y supera
     * ese límite se borra al terminar la importación.
     */
    val diasMaximos: Int = ServicioImportacion.DIAS_MAXIMOS_POR_DEFECTO,
    /** Grupo existente al que asignar la exportación (si no trae `id` o es ambiguo). */
    val grupoId: Long? = null,
    /**
     * Recalcular repetidos y precios dudosos al terminar. Con Telegram se lee por lotes: hacerlo en
     * cada lote recorre toda la base una y otra vez (y bloquea la escritura). Se pasa false y al
     * final se llama una vez a [ServicioImportacion.posprocesar].
     */
    val posproceso: Boolean = true,
    val nombreGrupo: String? = null,
    /** Borrar los mensajes que ya no aparecen dentro del rango cubierto (estudio v4: reflejar borrados). */
    val reflejarBorrados: Boolean = true,
    val tamanoMaximoBytes: Long = 300L * 1024 * 1024,
)

data class ResultadoImportacion(
    val yaImportado: Boolean,
    val grupoId: Long,
    val grupo: String,
    val leidos: Int,
    val nuevos: Int,
    val actualizados: Int,
    val sinCambios: Int,
    val ignorados: Map<MotivoIgnorado, Int>,
    val borrados: Int,
    val ofertas: Int,
    val textosPurgados: Int,
    val clustersDuplicados: Int,
    val avisos: List<String>,
    /** Mensajes de la exportación más antiguos que el límite: no se guardaron. */
    val antiguos: Int = 0,
    /** Mensajes ya guardados que superaban el límite y se borraron. */
    val borradosPorAntiguedad: Int = 0,
)

/**
 * Importa un `result.json` de Telegram Desktop en la base.
 *
 * Dos pasadas por el archivo: la primera solo calcula la huella de los bytes (rápida, sin
 * analizar el JSON); la segunda lee y guarda todo dentro de UNA transacción, así que si el
 * archivo está cortado o es inválido se deshace y no queda nada escrito. Importar dos veces el
 * mismo archivo no hace nada; importar otra
 * exportación del mismo grupo actualiza lo editado, añade lo nuevo y borra lo que
 * desapareció dentro del rango de fechas que cubre.
 */
class ServicioImportacion(
    private val db: ArvikoDatabase,
    private val hoy: () -> LocalDate = { arviko.motor.modelo.DiaCuba.hoy() },
    private val ahora: () -> Instant = { Instant.now() },
) {
    private val extractor = ExtractorOfertas()
    private val dao get() = db.dao()

    suspend fun importar(archivo: File, opciones: OpcionesImportacion = OpcionesImportacion()): ResultadoImportacion {
        if (!archivo.isFile) throw ErrorImportacion("No existe el archivo «${archivo.name}».")
        return importar(archivo.name, archivo.length(), opciones) { archivo.inputStream() }
    }

    /**
     * Igual que [importar] con un archivo, pero leyendo de un flujo que se puede abrir dos
     * veces (en Android, el `Uri` que devuelve el selector de archivos).
     * @param tamano en bytes, o -1 si no se conoce.
     */
    suspend fun importar(
        nombreArchivo: String, tamano: Long, opciones: OpcionesImportacion = OpcionesImportacion(),
        abrir: () -> java.io.InputStream,
    ): ResultadoImportacion {
        if (tamano > opciones.tamanoMaximoBytes)
            throw ErrorImportacion("El archivo pesa ${tamano / 1_048_576} MB; el máximo es ${opciones.tamanoMaximoBytes / 1_048_576} MB.")

        // Pasada 1: solo la huella de los bytes, para no repetir un archivo ya importado.
        val huellaArchivo = abrir().use(::sha256DeFlujo)
        dao.importacionPorHuella(huellaArchivo)?.let { previa ->
            val g = dao.grupo(previa.grupoId)
            return ResultadoImportacion(true, previa.grupoId, g?.nombre ?: "?", previa.mensajesLeidos, 0, 0, 0,
                emptyMap(), 0, 0, 0, 0,
                listOf("Este archivo ya se importó el ${Instant.ofEpochSecond(previa.importadaEn)}: no se ha vuelto a procesar."))
        }

        val avisos = mutableListOf<String>()
        val limiteTexto = hoy().minusDays(opciones.diasRetencionTexto.toLong()).toEpochDay()
        val limiteAntiguedad = hoy().minusDays(opciones.diasMaximos.toLong()).toEpochDay()

        return db.useWriterConnection { conexion ->
            conexion.immediateTransaction {
                var grupoLeido: GrupoEntidad? = null
                val cuenta = Contadores()
                val lote = ArrayList<MensajeExportado>(LOTE)
                // Pasada 2: leer y guardar. Un error deshace la transacción entera.
                val resumen = abrir().use { entrada ->
                    ImportadorTelegramDesktop.leerSuspendiendo(entrada) { cabecera, m ->
                        // La cabecera (nombre, tipo, id) va antes de los mensajes: el grupo se resuelve con el primero.
                        val grupo = grupoLeido ?: run {
                            val nombre = opciones.nombreGrupo?.takeIf { it.isNotBlank() } ?: cabecera.nombre?.takeIf { it.isNotBlank() } ?: "Grupo sin nombre"
                            resolverGrupo(cabecera.chatId, cabecera.tipo!!, nombre, opciones.grupoId, avisos).also { g ->
                                // Un grupo oculto (seleccionado = false) se sigue pudiendo importar; uno excluido, no.
                                if (g.excluidoMotivo != null)
                                    throw ErrorImportacion("El grupo «${g.nombre}» está excluido (${g.excluidoMotivo}): no se importa.")
                                grupoLeido = g
                            }
                        }
                        if ((m.fecha?.toEpochDay() ?: Long.MAX_VALUE) < limiteAntiguedad) { cuenta.antiguos++; return@leerSuspendiendo }
                        lote += m
                        if (lote.size >= LOTE) { guardarLote(grupo, lote, limiteTexto, cuenta); lote.clear() }
                    }
                }
                val grupo = grupoLeido ?: throw ErrorImportacion("La exportación no tiene mensajes utilizables.")
                avisos.addAll(0, resumen.avisos)
                if (lote.isNotEmpty()) guardarLote(grupo, lote, limiteTexto, cuenta)

                var borrados = 0
                if (opciones.reflejarBorrados && resumen.desdeUtc != null && resumen.hastaUtc != null) {
                    val ausentes = dao.origenesEnRango(grupo.id, resumen.desdeUtc!!, resumen.hastaUtc!!).filter { it !in resumen.idsPresentes }
                    ausentes.chunked(LOTE).forEach { borrados += dao.borrarMensajes(grupo.id, it) }
                }
                val viejos = dao.borrarMensajesAnterioresA(limiteAntiguedad)
                val purgados = dao.purgarTextoAnteriorA(limiteTexto)
                val clusters = recalcularDuplicados(limiteTexto)
                recalcularPreciosDudosos()

                dao.insertarImportacion(ImportacionEntidad(
                    grupoId = grupo.id, huellaArchivo = resumen.huellaArchivo, nombreArchivo = nombreArchivo.substringAfterLast('/'),
                    importadaEn = ahora().epochSecond, rangoDesde = resumen.desdeUtc, rangoHasta = resumen.hastaUtc,
                    mensajesLeidos = resumen.leidos, nuevos = cuenta.nuevos, actualizados = cuenta.actualizados,
                    sinCambios = cuenta.sinCambios, ignorados = resumen.ignorados.values.sum(), borrados = borrados,
                    versionMotor = VERSION_EXTRACCION,
                ))
                ResultadoImportacion(false, grupo.id, grupo.nombre, resumen.leidos, cuenta.nuevos, cuenta.actualizados,
                    cuenta.sinCambios, resumen.ignorados, borrados, cuenta.ofertas, purgados, clusters, avisos,
                    antiguos = cuenta.antiguos, borradosPorAntiguedad = viejos)
            }
        }
    }

    /**
     * Importa mensajes leídos directamente de Telegram (prototipo «ARVIKO + Telegram»), con las
     * mismas reglas que una exportación: sin reenvíos (los filtra quien llama), sin remitentes, solo
     * los últimos [OpcionesImportacion.diasMaximos] días. No refleja borrados: solo se lee una parte.
     * [chatId] va en el formato de las exportaciones de Telegram Desktop (sin el «-100»).
     */
    suspend fun importarMensajes(chatId: Long, nombre: String, tipo: String, mensajes: List<MensajeExportado>,
                                 opciones: OpcionesImportacion = OpcionesImportacion()): ResultadoImportacion {
        if (tipo !in ImportadorTelegramDesktop.TIPOS_GRUPO) throw ErrorImportacion("Solo se leen grupos.")
        val avisos = mutableListOf<String>()
        val limiteTexto = hoy().minusDays(opciones.diasRetencionTexto.toLong()).toEpochDay()
        val limiteAntiguedad = hoy().minusDays(opciones.diasMaximos.toLong()).toEpochDay()
        var antiguos = 0
        val validos = mensajes.filter { m ->
            val viejo = (m.fecha?.toEpochDay() ?: Long.MAX_VALUE) < limiteAntiguedad
            if (viejo) antiguos++
            !viejo && m.texto.isNotBlank() && m.texto.length <= 20_000
        }.distinctBy { it.idOrigen }
        // Lo pesado (leer los anuncios) ANTES de la transacción: mientras un grupo se analiza, otro
        // puede estar guardando, y la base queda libre para la lista, los favoritos o la búsqueda.
        val analisis = analizar(validos, dao.grupoPorChatId(chatId)?.nombre ?: nombre)
        return db.useWriterConnection { conexion ->
            conexion.immediateTransaction {
                val grupo = resolverGrupo(chatId, tipo, nombre, null, avisos)
                if (grupo.excluidoMotivo != null) throw ErrorImportacion("El grupo «${grupo.nombre}» está excluido.")
                val cuenta = Contadores()
                cuenta.antiguos = antiguos
                validos.indices.chunked(LOTE).forEach { r -> guardarLote(grupo, r.map(validos::get), limiteTexto, cuenta, r.map(analisis::get)) }
                val viejos = if (opciones.posproceso) dao.borrarMensajesAnterioresA(limiteAntiguedad) else 0
                val purgados = if (opciones.posproceso) dao.purgarTextoAnteriorA(limiteTexto) else 0
                val clusters = if (opciones.posproceso) recalcularDuplicados(limiteTexto) else 0
                if (opciones.posproceso) recalcularPreciosDudosos()
                dao.insertarImportacion(ImportacionEntidad(
                    grupoId = grupo.id, huellaArchivo = "telegram:$chatId:${ahora().epochSecond}:${kotlin.random.Random.nextLong().toULong().toString(16)}", nombreArchivo = "Telegram",
                    importadaEn = ahora().epochSecond, rangoDesde = validos.minOfOrNull { it.fechaHoraUtc ?: Long.MAX_VALUE },
                    rangoHasta = validos.maxOfOrNull { it.fechaHoraUtc ?: 0 }, mensajesLeidos = mensajes.size, nuevos = cuenta.nuevos,
                    actualizados = cuenta.actualizados, sinCambios = cuenta.sinCambios, ignorados = mensajes.size - validos.size,
                    borrados = 0, versionMotor = VERSION_EXTRACCION))
                ResultadoImportacion(false, grupo.id, grupo.nombre, mensajes.size, cuenta.nuevos, cuenta.actualizados, cuenta.sinCambios,
                    emptyMap(), 0, cuenta.ofertas, purgados, clusters, avisos, antiguos = cuenta.antiguos, borradosPorAntiguedad = viejos)
            }
        }
    }

    /** Lo que [OpcionesImportacion.posproceso] deja para el final: antigüedad, retención, repetidos y precios dudosos. */
    suspend fun posprocesar(opciones: OpcionesImportacion = OpcionesImportacion(), alPaso: (Int, Int, String) -> Unit = { _, _, _ -> }) {
        val limiteTexto = hoy().minusDays(opciones.diasRetencionTexto.toLong()).toEpochDay()
        val limiteDias = hoy().minusDays(opciones.diasMaximos.toLong()).toEpochDay()
        // Cada paso en su transacción: entre uno y otro pueden entrar las escrituras del usuario.
        alPaso(1, 4, "Juntando anuncios repetidos")
        fusionarRepetidos()
        alPaso(2, 4, "Quitando lo antiguo")
        db.useWriterConnection { c -> c.immediateTransaction {
            dao.borrarMensajesAnterioresA(limiteDias)
            dao.borrarAparicionesAnterioresA(limiteDias)
            dao.purgarTextoAnteriorA(limiteTexto)
        } }
        alPaso(3, 4, "Agrupando ofertas parecidas")
        db.useWriterConnection { c -> c.immediateTransaction { recalcularDuplicados(limiteTexto) } }
        alPaso(4, 4, "Revisando precios dudosos")
        db.useWriterConnection { c -> c.immediateTransaction { recalcularPreciosDudosos() } }
        // El diario WAL crece durante una lectura larga: se vuelca y se recorta.
        db.useWriterConnection { c -> c.usePrepared("PRAGMA wal_checkpoint(TRUNCATE)") { it.step() } }
    }

    /**
     * Junta en uno los mensajes de un grupo con el mismo texto (bases de antes de la 0.17.3, que los
     * guardaban todos): queda el más reciente con «veces» = total y los días de los demás en
     * «aparicion». Favoritos, lista y ocultas pasan al que queda. Por tandas pequeñas.
     */
    suspend fun fusionarRepetidos(): Int {
        var borrados = 0
        dao.textosRepetidos().chunked(200).forEach { tanda ->
            db.useWriterConnection { c -> c.immediateTransaction {
                for ((grupoId, huella) in tanda.map { it.grupoId to it.huella }) {
                    val copias = dao.mensajesPorHuella(grupoId, listOf(huella)).sortedByDescending { it.fechaHoraUtc ?: 0 }
                    if (copias.size < 2) continue
                    val queda = copias.first()
                    val resto = copias.drop(1)
                    dao.insertarApariciones(resto.mapNotNull { it.fechaDia }.distinct().map { arviko.datos.entidades.AparicionEntidad(queda.id, it) })
                    for (r in resto) {
                        dao.moverFavoritos(grupoId, r.mensajeIdOrigen, queda.mensajeIdOrigen)
                        dao.moverLista(grupoId, r.mensajeIdOrigen, queda.mensajeIdOrigen)
                        dao.moverOcultas(grupoId, r.mensajeIdOrigen, queda.mensajeIdOrigen)
                    }
                    dao.sumarVeces(queda.id, resto.size)
                    borrados += dao.borrarMensajesPorId(resto.map { it.id })
                }
            } }
        }
        return borrados
    }

    /** Compacta la base (tras borrar mucho, el archivo no encoge solo). Puede tardar un poco. */
    suspend fun compactar() {
        db.useWriterConnection { c ->
            c.usePrepared("PRAGMA wal_checkpoint(TRUNCATE)") { it.step() }
            c.usePrepared("VACUUM") { it.step() }
        }
    }

    /** Anuncios que Telegram dice que ya no existen: se borran con sus ofertas («ya no disponible»). */
    suspend fun reflejarBorrados(chatId: Long, origenes: List<Long>): Int {
        if (origenes.isEmpty()) return 0
        val grupo = dao.grupoPorChatId(chatId) ?: return 0
        return origenes.chunked(LOTE).sumOf { dao.borrarMensajes(grupo.id, it) }
    }

    private class Contadores { var nuevos = 0; var actualizados = 0; var sinCambios = 0; var ofertas = 0; var antiguos = 0; var repetidos = 0 }

    private suspend fun resolverGrupo(chatId: Long?, tipo: String, nombre: String, forzado: Long?, avisos: MutableList<String>): GrupoEntidad {
        if (forzado != null) return dao.grupo(forzado) ?: throw ErrorImportacion("No existe el grupo $forzado.")
        if (chatId != null) {
            dao.grupoPorChatId(chatId)?.let { return it }
            val id = dao.insertarGrupo(GrupoEntidad(chatIdOrigen = chatId, nombre = nombre, tipoOrigen = tipo))
            return dao.grupo(id)!!
        }
        val mismos = dao.gruposSinIdPorNombre(nombre)
        return when (mismos.size) {
            0 -> dao.grupo(dao.insertarGrupo(GrupoEntidad(chatIdOrigen = null, nombre = nombre, tipoOrigen = tipo)))!!
            1 -> { avisos += "La exportación no trae «id»: se asigna al grupo existente «$nombre» por su nombre."; mismos.single() }
            else -> throw ErrorImportacion("Hay ${mismos.size} grupos llamados «$nombre» sin identificador: indica a cuál pertenece (--grupo <id>).")
        }
    }

    /** Un mensaje ya analizado: texto depurado, huella, detalles y ofertas. */
    private class Analisis(val texto: String, val huella: String, val detalles: String,
                           val ofertas: List<arviko.motor.modelo.Oferta>, val detallesOferta: List<String>)

    /**
     * Analiza un lote repartido en varios hilos (leer anuncios es lo que más tarda al leer muchos
     * grupos; guardar es mucho más rápido). Las cachés y el corrector del motor admiten varios hilos.
     */
    private suspend fun analizar(lote: List<MensajeExportado>, nombreGrupo: String): List<Analisis> {
        fun uno(m: MensajeExportado): Analisis {
            // Se analiza el texto ya depurado (sin teléfonos ni enlaces): el mismo que se guarda y
            // que usa «Recalcular», para que ambos den lo mismo.
            val (texto, huella) = normalizado(m.texto)
            val ofs = ofertasDe(huella, texto, m.fecha, nombreGrupo)
            return Analisis(texto, huella, detallesDe(texto), ofs, detallesPorOferta(huella, texto, ofs))
        }
        if (lote.size < 64 || HILOS_ANALISIS < 2) return lote.map(::uno)
        return coroutineScope {
            lote.chunked((lote.size + HILOS_ANALISIS - 1) / HILOS_ANALISIS)
                .map { parte -> async(analisisDispatcher) { parte.map(::uno) } }.awaitAll().flatten()
        }
    }

    private suspend fun guardarLote(grupo: GrupoEntidad, lote: List<MensajeExportado>, limiteTexto: Long, cuenta: Contadores,
                                    hecho: List<Analisis>? = null) {
        val analisis = hecho ?: analizar(lote, grupo.nombre)
        val deMensaje = java.util.IdentityHashMap<MensajeExportado, Analisis>(lote.size).apply { lote.forEachIndexed { i, m -> put(m, analisis[i]) } }
        val existentes = dao.mensajesExistentes(grupo.id, lote.map { it.idOrigen }).associateBy { it.mensajeIdOrigen }
        val candidatos = ArrayList<Pair<MensajeExportado, MensajeEntidad>>()
        val nuevos = ArrayList<Pair<MensajeExportado, MensajeEntidad>>()
        val editados = ArrayList<Pair<MensajeExportado, Long>>()
        for (m in lote) {
            val a = deMensaje.getValue(m)
            val texto = a.texto; val huella = a.huella
            val purgar = (m.fecha?.toEpochDay() ?: Long.MAX_VALUE) < limiteTexto
            val previo = existentes[m.idOrigen]
            when {
                previo == null -> candidatos += m to MensajeEntidad(
                    grupoId = grupo.id, mensajeIdOrigen = m.idOrigen, fechaHoraUtc = m.fechaHoraUtc,
                    fechaDia = m.fecha?.toEpochDay(), textoNormalizado = if (purgar) "" else texto, huellaTexto = huella,
                    editado = m.editado, textoPurgado = purgar, versionExtraccion = VERSION_EXTRACCION,
                    detalles = a.detalles)
                previo.huellaTexto == huella -> cuenta.sinCambios++
                else -> {
                    dao.actualizarMensaje(previo.id, if (purgar) "" else texto, huella, purgar, m.fechaHoraUtc, m.fecha?.toEpochDay(), VERSION_EXTRACCION)
                    dao.fijarDetalles(previo.id, a.detalles)
                    editados += m to previo.id
                }
            }
        }
        // Republicaciones (esquema 8): el mismo texto en el mismo grupo se guarda UNA vez. Las copias
        // solo suman «veces» y su día (para Tendencias); si llega una más nueva, el anuncio pasa a
        // apuntar a ella (fecha y enlace «Contactar»). Sin volver a guardar texto, índice ni ofertas.
        val apariciones = ArrayList<arviko.datos.entidades.AparicionEntidad>()
        val porHuella = candidatos.groupBy { it.second.huellaTexto }
        val yaGuardados = porHuella.keys.toList().chunked(LOTE).flatMap { dao.mensajesPorHuella(grupo.id, it) }
            .groupBy { it.huellaTexto }.mapValues { (_, l) -> l.maxBy { it.fechaHoraUtc ?: 0 } }
        val copiasDe = HashMap<String, List<Pair<MensajeExportado, MensajeEntidad>>>()
        for ((huella, copias) in porHuella) {
            val masNueva = copias.maxBy { it.first.fechaHoraUtc ?: 0 }
            val guardado = yaGuardados[huella]
            if (guardado == null) {
                nuevos += masNueva.first to masNueva.second.copy(veces = copias.size)
                copiasDe[huella] = copias
                continue
            }
            if ((masNueva.first.fechaHoraUtc ?: 0) > (guardado.fechaHoraUtc ?: 0)) {
                dao.moverAOrigen(guardado.id, masNueva.first.idOrigen, masNueva.first.fechaHoraUtc, masNueva.first.fecha?.toEpochDay())
                dao.moverFavoritos(grupo.id, guardado.mensajeIdOrigen, masNueva.first.idOrigen)
                dao.moverLista(grupo.id, guardado.mensajeIdOrigen, masNueva.first.idOrigen)
                dao.moverOcultas(grupo.id, guardado.mensajeIdOrigen, masNueva.first.idOrigen)
                guardado.fechaDia?.let { apariciones += arviko.datos.entidades.AparicionEntidad(guardado.id, it) }
            }
            copias.mapNotNull { it.first.fecha?.toEpochDay() }.distinct().forEach { apariciones += arviko.datos.entidades.AparicionEntidad(guardado.id, it) }
            dao.sumarVeces(guardado.id, copias.size)
            cuenta.repetidos += copias.size
        }
        val guardadas = if (editados.isEmpty()) emptyList() else guardados.recordar(editados.map { it.second })
        if (editados.isNotEmpty()) dao.borrarOfertasDe(editados.map { it.second })
        val ids = if (nuevos.isEmpty()) emptyList() else dao.insertarMensajes(nuevos.map { it.second })
        nuevos.forEachIndexed { i, (_, e) ->
            copiasDe[e.huellaTexto].orEmpty().mapNotNull { it.first.fecha?.toEpochDay() }.distinct()
                .forEach { apariciones += arviko.datos.entidades.AparicionEntidad(ids[i], it) }
        }
        if (apariciones.isNotEmpty()) dao.insertarApariciones(apariciones)
        cuenta.nuevos += nuevos.size
        cuenta.actualizados += editados.size
        val paraExtraer = nuevos.mapIndexed { i, (m, e) -> Triple(m, ids[i], e.huellaTexto) } +
            editados.map { (m, id) -> Triple(m, id, deMensaje.getValue(m).huella) }
        val filas = paraExtraer.flatMap { (m, mensajeId, _) ->
            val a = deMensaje.getValue(m)
            val ofs = a.ofertas
            val det = a.detallesOferta
            ofs.mapIndexed { i, o -> Conversiones.aEntidad(o, mensajeId, i, productoId(o.producto, o.productoBase, o.variante, o.categoria, o.esCombo), grupo.monedaPorDefecto, det.getOrElse(i) { "" }) }
        }
        if (filas.isNotEmpty()) dao.insertarOfertas(filas)
        guardados.reubicar(guardadas)
        cuenta.ofertas += filas.size
    }

    /**
     * Los grupos republican el mismo anuncio decenas de veces: se analiza una vez por texto.
     * Solo la vigencia («hasta mañana») depende de la fecha; esos textos se guardan por fecha.
     */
    private val cacheOfertas = Lru<String, List<arviko.motor.modelo.Oferta>>(4000)
    private val cacheNormalizado = Lru<String, Pair<String, String>>(4000)

    private fun ofertasDe(huella: String, texto: String, fecha: LocalDate?, grupo: String): List<arviko.motor.modelo.Oferta> {
        val ofertas = cacheOfertas.getOrPut(huella) { extractor.extraer(Publicacion("", grupo, null, texto)).ofertas }
        return if (texto.contains("hasta", ignoreCase = true)) ofertas.map { extractor.conVigencia(it, fecha) } else ofertas
    }

    private val cacheDetalles = Lru<String, String>(4000)
    private val cacheDetallesOferta = Lru<String, List<String>>(4000)

    /** Detalles de cada oferta (los de su línea + los generales del anuncio), codificados. */
    private fun detallesPorOferta(huella: String, textoNormalizado: String, ofertas: List<arviko.motor.modelo.Oferta>): List<String> =
        cacheDetallesOferta.getOrPut(huella) {
            arviko.motor.reglas.DetectorDetalles.porOferta(textoNormalizado, ofertas.map { it.textoSegmento })
                .map(arviko.motor.reglas.DetectorDetalles::codificar)
        }

    /** Detalles del anuncio (domicilio, pago…) del texto normalizado, codificados para la base. */
    private fun detallesDe(textoNormalizado: String): String = cacheDetalles.getOrPut(textoNormalizado) {
        arviko.motor.reglas.DetectorDetalles.codificar(arviko.motor.reglas.DetectorDetalles.analizar(textoNormalizado))
    }

    /** Texto depurado y normalizado, y su huella; las republicaciones idénticas se calculan una vez. */
    private fun normalizado(crudo: String): Pair<String, String> = cacheNormalizado.getOrPut(crudo) {
        val t = Texto.normalizar(Privacidad.depurar(crudo))
        t to sha256(t)
    }

    /**
     * Caché de los últimos [maximo] resultados. Admite varios hilos: se calcula fuera del cerrojo
     * (dos hilos pueden calcular lo mismo a la vez; da igual, el resultado es el mismo).
     */
    private class Lru<K : Any, V : Any>(private val maximo: Int) {
        private val mapa = object : LinkedHashMap<K, V>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?) = size > maximo
        }
        fun getOrPut(clave: K, calcular: () -> V): V =
            synchronized(mapa) { mapa[clave] } ?: calcular().also { v -> synchronized(mapa) { mapa[clave] = v } }
    }

    /** Mensajes con texto guardado que se analizaron con reglas anteriores (los purgados no se pueden reanalizar). */
    suspend fun pendientesDeRecalcular(): Int = dao.contarParaRecalcular(VERSION_EXTRACCION)

    /**
     * Vuelve a analizar lo que ya está guardado con las reglas actuales, sin reimportar.
     * Solo los mensajes que conservan su texto (los últimos días de retención); los más
     * antiguos guardan solo sus ofertas y no cambian. [alProgreso] recibe (hechos, total).
     */
    suspend fun recalcular(todos: Boolean = false, alProgreso: (Int, Int) -> Unit = { _, _ -> }): Int {
        val version = if (todos) Int.MAX_VALUE else VERSION_EXTRACCION
        val total = dao.contarParaRecalcular(version)
        if (total == 0) return 0
        val grupos = dao.grupos().associateBy { it.id }
        var hechos = 0
        var desde = 0L
        // Solo lo que había al empezar: lo que entre mientras tanto (lectura de Telegram) ya viene al día,
        // y así el porcentaje nunca pasa del 100 %.
        while (hechos < total) {
            val lote = dao.mensajesParaRecalcular(version, desde, minOf(LOTE, 200))
            if (lote.isEmpty()) break
            // Lo pesado (leer los anuncios) fuera de la transacción: la base queda libre para otras
            // escrituras (lectura de Telegram, lista, favoritos) y solo se bloquea para guardar.
            val calculadas = lote.map { m ->
                val g = grupos[m.grupoId]
                val ofs = ofertasDe(m.huellaTexto, m.texto, m.fechaDia?.let(LocalDate::ofEpochDay), g?.nombre.orEmpty())
                Triple(m, ofs, detallesPorOferta(m.huellaTexto, m.texto, ofs))
            }
            val detallesMensaje = lote.associate { it.id to detallesDe(it.texto) }
            val filas = calculadas.flatMap { (m, ofs, det) ->
                val g = grupos[m.grupoId]
                ofs.mapIndexed { i, o -> Conversiones.aEntidad(o, m.id, i, productoId(o.producto, o.productoBase, o.variante, o.categoria, o.esCombo), g?.monedaPorDefecto, det.getOrElse(i) { "" }) }
            }
            db.useWriterConnection { conexion ->
                conexion.immediateTransaction {
                    val guardadas = guardados.recordar(lote.map { it.id })
                    dao.borrarOfertasDe(lote.map { it.id })
                    if (filas.isNotEmpty()) dao.insertarOfertas(filas)
                    guardados.reubicar(guardadas)
                    dao.marcarVersion(lote.map { it.id }, VERSION_EXTRACCION)
                    lote.forEach { m -> dao.fijarDetalles(m.id, detallesMensaje.getValue(m.id)) }
                }
            }
            hechos += lote.size
            desde = lote.last().id
            alProgreso(minOf(hechos, total), total)
        }
        db.useWriterConnection { c -> c.immediateTransaction { recalcularDuplicados(hoy().minusDays(30).toEpochDay()) } }
        db.useWriterConnection { c -> c.immediateTransaction { recalcularPreciosDudosos() } }
        return minOf(hechos, total)
    }

    private val guardados get() = GuardadosAlRecalcular(dao)

    private val productos = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private suspend fun productoId(canonico: String, base: String, variante: String?, categoria: String, combo: Boolean): Long =
        productos[canonico] ?: (dao.productoPorCanonico(canonico)?.id
            ?: dao.insertarProducto(ProductoEntidad(canonico = canonico, base = base, variante = variante, categoria = categoria, esCombo = combo)))
            .also { productos[canonico] = it }

    /** Duplicados entre todas las ofertas con texto (las de los últimos días de retención). */
    private suspend fun recalcularDuplicados(desdeDia: Long): Int {
        val filas = dao.ofertasParaDuplicados(desdeDia)
        if (filas.isEmpty()) return 0
        val ids = filas.map { it.ofertaId }
        ids.chunked(LOTE).forEach { dao.limpiarClusters(it); dao.borrarPosibles(it) }
        // Las copias exactas (mismo texto, producto y precio) se comparan una sola vez: con miles
        // de republicaciones, comparar todas por parejas agotaría el tope y no agruparía nada.
        val copias = filas.groupBy { Triple(it.huellaTexto, it.producto, it.precioCentimos) }
        val representantes = copias.values.map { it.first() }
        val textos = HashMap<Long, String>()
        representantes.map { it.mensajeId }.distinct().chunked(LOTE).forEach { ids -> dao.textosDe(ids).forEach { textos[it.id] = it.texto } }
        val analisis = Deduplicador().analizar(representantes.map {
            OfertaIndexada(it.ofertaId, it.grupoId.toString(), it.fechaDia?.let(LocalDate::ofEpochDay),
                Conversiones.paraDuplicados(it, textos[it.mensajeId].orEmpty()))
        })
        val miembrosDe = copias.values.associate { g -> g.first().ofertaId to g.map { it.ofertaId } }
        analisis.clusters.forEach { c ->
            c.miembros.flatMap { miembrosDe[it].orEmpty() }.chunked(LOTE).forEach { dao.fijarCluster(c.id, it) }
        }
        if (analisis.posibles.isNotEmpty())
            dao.insertarPosibles(analisis.posibles.map { PosibleDuplicadoEntidad(minOf(it.a, it.b), maxOf(it.a, it.b), it.motivo) })
        return analisis.clusters.size
    }

    /** Marca de nuevo los precios dudosos con todos los datos de la base. Devuelve cuántos hay. */
    suspend fun recalcularPreciosDudosos(): Int {
        dao.limpiarPreciosDudosos()
        val ids = PreciosDudosos.calcular(dao.preciosParaMediana())
        ids.chunked(LOTE).forEach { dao.marcarPreciosDudosos(it) }
        return ids.size
    }

    /** Aplica la retención sin importar nada (orden `retencion` de la CLI). */
    /** Borra lo que supera el límite de antigüedad (al abrir la app o al cambiar el ajuste). */
    suspend fun aplicarAntiguedad(dias: Int = DIAS_MAXIMOS_POR_DEFECTO): Int =
        dao.borrarMensajesAnterioresA(hoy().minusDays(dias.toLong()).toEpochDay())

    suspend fun aplicarRetencion(dias: Int): Int = dao.purgarTextoAnteriorA(hoy().minusDays(dias.toLong()).toEpochDay())

    companion object {
        const val LOTE = 500
        /** Hilos para analizar anuncios: deja un núcleo libre para la pantalla; como mucho 4 (móviles modestos). */
        private val HILOS_ANALISIS = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 4)
        private val analisisDispatcher = Dispatchers.Default.limitedParallelism(HILOS_ANALISIS)
        const val DIAS_MAXIMOS_POR_DEFECTO = 60
        /** Súbelo cuando cambien las reglas del motor: permitirá re-extraer lo guardado. */
        const val VERSION_EXTRACCION = 16

        /** SHA-256 de los bytes, igual que la huella que calcula el importador al leer. */
        fun sha256DeFlujo(entrada: java.io.InputStream): String {
            val d = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(1 shl 16)
            while (true) { val n = entrada.read(buf); if (n < 0) break; d.update(buf, 0, n) }
            return d.digest().joinToString("") { "%02x".format(it) }
        }

        fun sha256(t: String): String {
            // Hexadecimal a mano: igual que «%02x» por byte, pero sin formatear 32 veces por mensaje.
            val d = MessageDigest.getInstance("SHA-256").digest(t.toByteArray())
            val sb = StringBuilder(d.size * 2)
            for (b in d) { val v = b.toInt() and 0xFF; sb.append(HEX[v ushr 4]).append(HEX[v and 0x0F]) }
            return sb.toString()
        }
        private const val HEX = "0123456789abcdef"
    }
}
