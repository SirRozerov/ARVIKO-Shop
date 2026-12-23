package arviko.datos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import arviko.datos.entidades.GrupoEntidad
import arviko.datos.entidades.ImportacionEntidad
import arviko.datos.entidades.MensajeEntidad
import arviko.datos.entidades.OfertaEntidad
import arviko.datos.entidades.PosibleDuplicadoEntidad
import arviko.datos.entidades.ProductoEntidad

/** Mensaje ya guardado, lo justo para decidir si una importación lo trae nuevo, igual o editado. */
data class MensajeExistente(val id: Long, val mensajeIdOrigen: Long, val huellaTexto: String, val textoPurgado: Boolean)

/** Fila de resultado de búsqueda: oferta + producto + procedencia (sin remitente). */
data class FilaOferta(
    val ofertaId: Long,
    val producto: String,
    val base: String,
    val variante: String?,
    val esCombo: Boolean,
    val categoria: String,
    val precioCentimos: Long?,
    val moneda: String?,
    val cantidadBase: Double?,
    val unidadBase: String?,
    val cantidadOriginal: Double?,
    val unidadOriginal: String?,
    val precioUnitario: Double?,
    val disponibilidad: String,
    val vigenteHasta: Long?,
    val avisos: String,
    val clusterId: Long?,
    val grupo: String,
    val grupoId: Long,
    val mensajeIdOrigen: Long,
    val fechaDia: Long?,
    val fechaHoraUtc: Long?,
    val textoPurgado: Boolean,
    val esMedicamento: Boolean,
    val medicamentoControlado: Boolean,
    val tipo: String,
    val indice: Int,
    /** Identifica republicaciones del mismo anuncio. */
    val huellaTexto: String,
    /** Para el botón «Contactar»: abrir el mensaje original en Telegram (no se guarda ningún teléfono). */
    val chatIdOrigen: Long?,
    val tipoOrigen: String,
    /** La moneda se supuso (no estaba escrita). Mostrar como «CUP (supuesto)». */
    val monedaSupuesta: Boolean,
    val precioDudoso: Boolean,
    /** Detalles del anuncio entero (domicilio, pago…), codificados; vacío si aún no se han calculado. */
    val detalles: String = "",
    /** «guyanes» en «arroz guyanes»: para el título de la oferta (0.20). */
    val descripcion: String? = null,
    /** Veces que se publicó este mismo texto (esquema 8). */
    val veces: Int = 1,
)

/** Lo mínimo para calcular la mediana de precios de cada producto. */
data class FilaPrecio(
    val ofertaId: Long,
    val productoId: Long,
    val moneda: String?,
    val unidadBase: String?,
    val precioCentimos: Long,
    val cantidadBase: Double?,
    val precioUnitario: Double?,
)

/** Datos que el deduplicador necesita de cada oferta. */
data class FilaParaDuplicados(
    val ofertaId: Long,
    val grupoId: Long,
    val fechaDia: Long?,
    val producto: String,
    val reconocido: Boolean,
    val precioCentimos: Long?,
    val moneda: String?,
    val cantidadBase: Double?,
    val unidadBase: String?,
    val mensajeId: Long,
    val huellaTexto: String,
)

data class TextoMensaje(val id: Long, val texto: String)
/** Un precio de un día para tendencias: precio por unidad si lo hay, y el anuncio (huella) para no contar repeticiones. */
data class FilaTendencia(val dia: Long, val precioCentimos: Long?, val precioUnitario: Double?, val unidadBase: String?,
                         val moneda: String?, val tipo: String, val huella: String, val producto: String)
/** Producto con cuántos anuncios distintos tiene en el periodo (para elegir qué mostrar en Tendencias). */
data class ProductoFrecuente(val producto: String, val anuncios: Int)
data class MensajeParaRecalcular(val id: Long, val grupoId: Long, val fechaDia: Long?, val texto: String, val huellaTexto: String)

/** La cantidad y el precio por unidad que tiene hoy una oferta guardada. */
data class CantidadGuardada(val mensajeId: Long, val grupoId: Long, val mensajeIdOrigen: Long, val indice: Int,
                            val precioUnitario: Double?, val unidadBase: String?, val cantidadBase: Double?)

data class Recuento(val grupos: Int, val mensajes: Int, val mensajesConTexto: Int, val ofertas: Int, val reconocidas: Int,
                    val conPrecio: Int, val conMoneda: Int, val conCantidad: Int, val productos: Int,
                    val medicamentos: Int, val controlados: Int, val compras: Int, val divisas: Int, val anunciosDistintos: Int,
                    val monedaSupuesta: Int, val preciosDudosos: Int)

@Dao
interface ArvikoDao {
    // --- Grupos -------------------------------------------------------------------
    @Insert suspend fun insertarGrupo(g: GrupoEntidad): Long
    @Update suspend fun actualizarGrupo(g: GrupoEntidad)
    @Query("SELECT * FROM grupo WHERE chat_id_origen = :chatId") suspend fun grupoPorChatId(chatId: Long): GrupoEntidad?
    @Query("SELECT * FROM grupo WHERE chat_id_origen IS NULL AND nombre = :nombre") suspend fun gruposSinIdPorNombre(nombre: String): List<GrupoEntidad>
    @Query("SELECT * FROM grupo WHERE id = :id") suspend fun grupo(id: Long): GrupoEntidad?
    @Query("""
        SELECT g.chat_id_origen AS chatId, COUNT(o.id) AS ofertas
        FROM grupo g JOIN mensaje m ON m.grupo_id = g.id JOIN oferta o ON o.mensaje_id = m.id
        WHERE g.chat_id_origen IS NOT NULL GROUP BY g.id
    """)
    suspend fun ofertasPorChat(): List<OfertasDeChat>
    @Query("SELECT * FROM grupo ORDER BY nombre") suspend fun grupos(): List<GrupoEntidad>
    @Query("DELETE FROM grupo WHERE id = :id") suspend fun borrarGrupo(id: Long): Int
    @Query("UPDATE grupo SET moneda_por_defecto = :moneda WHERE id = :id") suspend fun fijarMonedaPorDefecto(id: Long, moneda: String?): Int
    @Query("UPDATE grupo SET ciudad = :ciudad WHERE id = :id") suspend fun fijarCiudad(id: Long, ciudad: String?): Int

    /**
     * Precios de un producto exacto desde un día, de los grupos de [ciudad] (null = todos).
     * Con una ciudad elegida, los grupos de «varias ciudades» no cuentan. Sin precios dudosos.
     */
    @Query("""
        SELECT d.dia AS dia, o.precio_centimos AS precioCentimos, o.precio_unitario AS precioUnitario,
               o.unidad_base AS unidadBase, o.moneda AS moneda, o.tipo AS tipo, m.huella_texto AS huella, p.canonico AS producto
        FROM oferta o JOIN producto p ON p.id = o.producto_id JOIN mensaje m ON m.id = o.mensaje_id JOIN grupo g ON g.id = m.grupo_id
        -- Cada día en que se publicó (el último y las republicaciones guardadas en «aparicion»).
        JOIN (SELECT id AS mid, fecha_dia AS dia FROM mensaje UNION SELECT mensaje_id AS mid, fecha_dia AS dia FROM aparicion) d ON d.mid = m.id
        WHERE p.canonico = :canonico AND d.dia IS NOT NULL AND d.dia >= :desdeDia
          AND o.precio_centimos IS NOT NULL AND o.precio_dudoso = 0
          AND g.seleccionado = 1 AND g.excluido_motivo IS NULL
          AND (:ciudad IS NULL OR g.ciudad = :ciudad)
    """)
    suspend fun preciosParaTendencia(canonico: String, desdeDia: Long, ciudad: String?): List<FilaTendencia>

    /** Productos con más anuncios distintos (por huella) desde un día, sin divisas ni combos. */
    @Query("""
        SELECT p.canonico AS producto, COUNT(DISTINCT m.huella_texto) AS anuncios
        FROM oferta o JOIN producto p ON p.id = o.producto_id JOIN mensaje m ON m.id = o.mensaje_id JOIN grupo g ON g.id = m.grupo_id
        WHERE m.fecha_dia >= :desdeDia AND o.precio_centimos IS NOT NULL AND p.es_combo = 0 AND p.categoria IN (:categorias)
          AND o.tipo = 'VENTA' AND o.es_medicamento = 0 AND (:ciudad IS NULL OR g.ciudad = :ciudad)
        GROUP BY p.canonico ORDER BY anuncios DESC LIMIT :n
    """)
    suspend fun productosFrecuentes(desdeDia: Long, ciudad: String?, n: Int, categorias: List<String>): List<ProductoFrecuente>
    /** Cambia la moneda supuesta de las ofertas ya guardadas de un grupo (null = quitar el supuesto). */
    @Query("""UPDATE oferta SET moneda = :moneda, moneda_supuesta = CASE WHEN :moneda IS NULL THEN 0 ELSE 1 END
              WHERE moneda_supuesta = 1 AND producto_id NOT IN (SELECT id FROM producto WHERE categoria = 'divisas')
              AND mensaje_id IN (SELECT id FROM mensaje WHERE grupo_id = :grupoId)""")
    suspend fun cambiarMonedaSupuesta(grupoId: Long, moneda: String?): Int

    // --- Importaciones ------------------------------------------------------------
    @Insert suspend fun insertarImportacion(i: ImportacionEntidad): Long
    @Query("SELECT * FROM importacion WHERE huella_archivo = :huella") suspend fun importacionPorHuella(huella: String): ImportacionEntidad?
    @Query("SELECT * FROM importacion ORDER BY importada_en DESC LIMIT :n") suspend fun ultimasImportaciones(n: Int): List<ImportacionEntidad>

    // --- Mensajes -----------------------------------------------------------------
    @Query("SELECT id, mensaje_id_origen AS mensajeIdOrigen, huella_texto AS huellaTexto, texto_purgado AS textoPurgado FROM mensaje WHERE grupo_id = :grupoId AND mensaje_id_origen IN (:origenes)")
    suspend fun mensajesExistentes(grupoId: Long, origenes: List<Long>): List<MensajeExistente>
    @Insert suspend fun insertarMensajes(ms: List<MensajeEntidad>): List<Long>

    // --- Republicaciones (esquema 8): un texto se guarda una vez por grupo ---------------------
    /** Mensajes guardados de un grupo con alguno de estos textos (por su huella). */
    @Query("SELECT id, mensaje_id_origen AS mensajeIdOrigen, huella_texto AS huellaTexto, fecha_hora_utc AS fechaHoraUtc, fecha_dia AS fechaDia FROM mensaje WHERE grupo_id = :grupoId AND huella_texto IN (:huellas)")
    suspend fun mensajesPorHuella(grupoId: Long, huellas: List<String>): List<MensajePorHuella>
    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE) suspend fun insertarApariciones(a: List<arviko.datos.entidades.AparicionEntidad>)
    @Query("UPDATE mensaje SET veces = veces + :n WHERE id = :id") suspend fun sumarVeces(id: Long, n: Int): Int
    /** Una republicación más nueva: el anuncio pasa a apuntar a ella (enlace «Contactar» y fecha). */
    @Query("UPDATE mensaje SET mensaje_id_origen = :origen, fecha_hora_utc = :fechaHora, fecha_dia = :dia WHERE id = :id")
    suspend fun moverAOrigen(id: Long, origen: Long, fechaHora: Long?, dia: Long?): Int
    @Query("UPDATE OR IGNORE favorito SET mensaje_id_origen = :nuevo WHERE grupo_id = :grupoId AND mensaje_id_origen = :viejo")
    suspend fun moverFavoritos(grupoId: Long, viejo: Long, nuevo: Long): Int
    @Query("UPDATE OR IGNORE lista_compra SET mensaje_id_origen = :nuevo WHERE grupo_id = :grupoId AND mensaje_id_origen = :viejo")
    suspend fun moverLista(grupoId: Long, viejo: Long, nuevo: Long): Int
    @Query("UPDATE OR IGNORE oferta_oculta SET mensaje_id_origen = :nuevo WHERE grupo_id = :grupoId AND mensaje_id_origen = :viejo")
    suspend fun moverOcultas(grupoId: Long, viejo: Long, nuevo: Long): Int
    /** Textos repetidos dentro de un grupo (para fusionarlos en uno). */
    @Query("SELECT grupo_id AS grupoId, huella_texto AS huella FROM mensaje GROUP BY grupo_id, huella_texto HAVING COUNT(*) > 1")
    suspend fun textosRepetidos(): List<TextoRepetido>
    @Query("DELETE FROM mensaje WHERE id IN (:ids)") suspend fun borrarMensajesPorId(ids: List<Long>): Int
    @Query("DELETE FROM aparicion WHERE fecha_dia < :limiteDia") suspend fun borrarAparicionesAnterioresA(limiteDia: Long): Int
    @Query("UPDATE mensaje SET texto_normalizado = :texto, huella_texto = :huella, editado = 1, texto_purgado = :purgado, fecha_hora_utc = :fechaHoraUtc, fecha_dia = :fechaDia, version_extraccion = :version WHERE id = :id")
    suspend fun actualizarMensaje(id: Long, texto: String, huella: String, purgado: Boolean, fechaHoraUtc: Long?, fechaDia: Long?, version: Int): Int
    @Query("SELECT mensaje_id_origen FROM mensaje WHERE grupo_id = :grupoId AND fecha_hora_utc BETWEEN :desde AND :hasta")
    suspend fun origenesEnRango(grupoId: Long, desde: Long, hasta: Long): List<Long>
    @Query("DELETE FROM mensaje WHERE grupo_id = :grupoId AND mensaje_id_origen IN (:origenes)")
    suspend fun borrarMensajes(grupoId: Long, origenes: List<Long>): Int
    @Query("DELETE FROM mensaje WHERE grupo_id = :grupoId") suspend fun borrarMensajesDeGrupo(grupoId: Long): Int
    /** Publicaciones más antiguas que el límite: se borran con sus ofertas (cascada). */
    @Query("DELETE FROM mensaje WHERE fecha_dia IS NOT NULL AND fecha_dia < :limiteDia")
    suspend fun borrarMensajesAnterioresA(limiteDia: Long): Int
    /** Retención: vacía el texto (y su entrada FTS, por disparador) pero conserva las ofertas. */
    @Query("UPDATE mensaje SET texto_normalizado = '', texto_purgado = 1 WHERE texto_purgado = 0 AND fecha_dia IS NOT NULL AND fecha_dia < :limiteDia")
    suspend fun purgarTextoAnteriorA(limiteDia: Long): Int
    /**
     * Un anuncio republicado 35 veces guardaba 35 veces el mismo texto (y su índice de búsqueda). Se
     * deja el texto solo en la copia más reciente; las demás conservan sus ofertas (historial de precios).
     */
    @Query("""UPDATE mensaje SET texto_normalizado = '', texto_purgado = 1 WHERE texto_purgado = 0 AND EXISTS (
        SELECT 1 FROM mensaje m2 WHERE m2.grupo_id = mensaje.grupo_id AND m2.huella_texto = mensaje.huella_texto AND m2.texto_purgado = 0
          AND (COALESCE(m2.fecha_hora_utc, 0) > COALESCE(mensaje.fecha_hora_utc, 0)
               OR (COALESCE(m2.fecha_hora_utc, 0) = COALESCE(mensaje.fecha_hora_utc, 0) AND m2.id > mensaje.id)))""")
    suspend fun purgarTextosRepetidos(): Int
    @Query("SELECT COUNT(*) FROM mensaje WHERE texto_purgado = 0 AND version_extraccion < :version")
    suspend fun contarParaRecalcular(version: Int): Int
    @Query("""SELECT id, grupo_id AS grupoId, fecha_dia AS fechaDia, texto_normalizado AS texto, huella_texto AS huellaTexto
              FROM mensaje WHERE texto_purgado = 0 AND version_extraccion < :version AND id > :desde ORDER BY id LIMIT :n""")
    suspend fun mensajesParaRecalcular(version: Int, desde: Long, n: Int): List<MensajeParaRecalcular>
    @Query("UPDATE mensaje SET version_extraccion = :version WHERE id IN (:ids)")
    suspend fun marcarVersion(ids: List<Long>, version: Int): Int
    @Query("UPDATE mensaje SET detalles = :detalles WHERE id = :id")
    suspend fun fijarDetalles(id: Long, detalles: String): Int
    @Query("SELECT texto_normalizado FROM mensaje WHERE grupo_id = :grupoId AND mensaje_id_origen = :origen")
    suspend fun textoDe(grupoId: Long, origen: Long): String?
    @Query("SELECT COUNT(*) FROM mensaje_fts WHERE mensaje_fts MATCH :consulta") suspend fun contarFts(consulta: String): Int

    // --- Productos y ofertas ------------------------------------------------------
    @Query("SELECT * FROM producto WHERE canonico = :canonico") suspend fun productoPorCanonico(canonico: String): ProductoEntidad?
    @Insert suspend fun insertarProducto(p: ProductoEntidad): Long
    @Query("SELECT * FROM producto") suspend fun productos(): List<ProductoEntidad>
    @Query("DELETE FROM oferta WHERE mensaje_id IN (:mensajes)") suspend fun borrarOfertasDe(mensajes: List<Long>): Int
    /** Todas las ofertas de los anuncios que tienen algo guardado (favorito, lista u oculta). */
    @Query("""
        SELECT o.mensaje_id AS mensajeId, m.grupo_id AS grupoId, m.mensaje_id_origen AS mensajeIdOrigen, o.indice AS indice,
               p.canonico AS producto, o.precio_centimos AS precioCentimos, o.moneda AS moneda, o.cantidad_base AS cantidadBase
        FROM mensaje m JOIN oferta o ON o.mensaje_id = m.id JOIN producto p ON p.id = o.producto_id
        WHERE m.id IN (:mensajes)
          AND (EXISTS (SELECT 1 FROM favorito g WHERE g.grupo_id = m.grupo_id AND g.mensaje_id_origen = m.mensaje_id_origen)
            OR EXISTS (SELECT 1 FROM lista_compra g WHERE g.grupo_id = m.grupo_id AND g.mensaje_id_origen = m.mensaje_id_origen)
            OR EXISTS (SELECT 1 FROM oferta_oculta g WHERE g.grupo_id = m.grupo_id AND g.mensaje_id_origen = m.mensaje_id_origen))
    """)
    suspend fun ofertasDeAnunciosGuardados(mensajes: List<Long>): List<OfertaReconocible>
    @Insert suspend fun insertarOfertas(os: List<OfertaEntidad>): List<Long>

    @Query("""
        SELECT o.id AS ofertaId, p.canonico AS producto, p.base AS base, p.variante AS variante, p.es_combo AS esCombo,
               p.categoria AS categoria, o.precio_centimos AS precioCentimos, o.moneda AS moneda,
               o.cantidad_base AS cantidadBase, o.unidad_base AS unidadBase, o.cantidad_original AS cantidadOriginal,
               o.unidad_original AS unidadOriginal, o.precio_unitario AS precioUnitario, o.disponibilidad AS disponibilidad,
               o.vigente_hasta AS vigenteHasta, o.avisos AS avisos, o.cluster_id AS clusterId, g.nombre AS grupo,
               g.id AS grupoId, m.mensaje_id_origen AS mensajeIdOrigen, m.fecha_dia AS fechaDia,
               m.fecha_hora_utc AS fechaHoraUtc, m.texto_purgado AS textoPurgado, m.veces AS veces,
               o.es_medicamento AS esMedicamento, o.medicamento_controlado AS medicamentoControlado,
               o.tipo AS tipo, o.indice AS indice, m.huella_texto AS huellaTexto,
               g.chat_id_origen AS chatIdOrigen, g.tipo_origen AS tipoOrigen, o.moneda_supuesta AS monedaSupuesta,
               o.precio_dudoso AS precioDudoso, CASE WHEN o.detalles <> '' THEN o.detalles ELSE m.detalles END AS detalles, o.descripcion AS descripcion
        FROM oferta o
        JOIN producto p ON p.id = o.producto_id
        JOIN mensaje m ON m.id = o.mensaje_id
        JOIN grupo g ON g.id = m.grupo_id
        WHERE g.seleccionado = 1 AND g.excluido_motivo IS NULL
          AND (:base IS NULL OR p.base = :base OR p.canonico = :base
               OR (:amplio = 1 AND p.es_combo = 0 AND (' ' || p.canonico || ' ') LIKE ('% ' || :base || ' %')
                   -- de la misma categoría: «pasta» no trae «pasta dental» (prueba de calidad, 4 dic 2026)
                   AND p.categoria = COALESCE((SELECT categoria FROM producto WHERE canonico = :base LIMIT 1), p.categoria))
               -- combos que llevan el producto («garbanzos y frijoles 300»): salen al final, con su etiqueta
               OR (:amplio = 1 AND p.es_combo = 1
                   AND (' ' || replace(replace(replace(p.canonico, '(', ' '), ')', ' '), ',', ' ') || ' ') LIKE ('% ' || :base || ' %')))
          AND (:canonico IS NULL OR p.canonico = :canonico)
          AND (:categoria IS NULL OR p.categoria = :categoria OR (:categoria = 'medicamentos' AND o.es_medicamento = 1))
          AND (:ocultarMedicamentos = 0 OR o.es_medicamento = 0)
          AND (:incluirCompras = 1 OR o.tipo = 'VENTA')
          AND (:moneda IS NULL OR o.moneda = :moneda)
          AND (:minCentimos IS NULL OR o.precio_centimos >= :minCentimos)
          AND (:maxCentimos IS NULL OR o.precio_centimos <= :maxCentimos)
          AND (:desdeDia IS NULL OR m.fecha_dia >= :desdeDia)
          AND (:hastaDia IS NULL OR m.fecha_dia <= :hastaDia)
          AND (:incluirAgotados = 1 OR o.disponibilidad <> 'NO_DISPONIBLE')
          AND (:fts IS NULL OR m.id IN (SELECT rowid FROM mensaje_fts WHERE mensaje_fts MATCH :fts))
          AND (:grupoId IS NULL OR m.grupo_id = :grupoId)
          AND (:ciudad IS NULL OR g.ciudad = :ciudad)
        ORDER BY
          CASE WHEN :orden = 'FECHA' THEN -COALESCE(m.fecha_hora_utc, m.fecha_dia * 86400, 0) ELSE o.precio_dudoso END,
          CASE WHEN :orden = 'FECHA' THEN 0 ELSE (p.es_combo = 1 OR o.avisos LIKE '%precio por caja o bulto%') END,
          CASE WHEN :orden = 'FECHA' THEN 0 ELSE COALESCE(o.moneda <> 'CUP', 2) END,
          CASE :orden WHEN 'PRECIO' THEN COALESCE(o.precio_centimos, 9e18)
                      WHEN 'PRECIO_DESC' THEN -COALESCE(o.precio_centimos, -9e18)
                      WHEN 'PRECIO_UNITARIO' THEN COALESCE(o.precio_unitario, 9e18) ELSE 0 END
        LIMIT :limite
    """)
    suspend fun buscarOfertas(
        base: String?, canonico: String?, categoria: String?, moneda: String?, minCentimos: Long?, maxCentimos: Long?,
        desdeDia: Long?, hastaDia: Long?, incluirAgotados: Boolean, fts: String?, limite: Int,
        ocultarMedicamentos: Boolean = false,
        incluirCompras: Boolean = false,
        /** También los productos que contienen la palabra («pollo» → «muslo de pollo», «pechuga de pollo»). */
        amplio: Boolean = false,
        /**
         * Qué se queda si hay más de [limite]: el nombre de un [arviko.motor.busqueda.Orden], con el mismo
         * criterio que RepositorioOfertas.ordenar. Sin orden, en búsquedas enormes faltaban las más nuevas o baratas.
         */
        orden: String = "FECHA",
        grupoId: Long? = null,
        ciudad: String? = null,
    ): List<FilaOferta>

    @Query("""
        SELECT o.mensaje_id AS mensajeId, m.grupo_id AS grupoId, m.mensaje_id_origen AS mensajeIdOrigen, o.indice AS indice,
               o.precio_unitario AS precioUnitario, o.unidad_base AS unidadBase, o.cantidad_base AS cantidadBase
        FROM mensaje m JOIN oferta o ON o.mensaje_id = m.id
        WHERE m.grupo_id = :grupoId AND m.mensaje_id_origen = :origen AND o.indice = :indice
    """)
    suspend fun cantidadDe(grupoId: Long, origen: Long, indice: Int): CantidadGuardada?


    // --- Favoritos y búsquedas guardadas (0.8) ---------------------------------------
    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE) suspend fun insertarFavorito(f: arviko.datos.entidades.FavoritoEntidad): Long
    @Query("DELETE FROM favorito WHERE grupo_id = :grupoId AND mensaje_id_origen = :origen AND indice = :indice")
    suspend fun borrarFavorito(grupoId: Long, origen: Long, indice: Int): Int
    @Query("SELECT * FROM favorito ORDER BY guardado_en DESC") suspend fun favoritos(): List<arviko.datos.entidades.FavoritoEntidad>
    @Query("""
        SELECT o.id AS ofertaId, p.canonico AS producto, p.base AS base, p.variante AS variante, p.es_combo AS esCombo,
               p.categoria AS categoria, o.precio_centimos AS precioCentimos, o.moneda AS moneda,
               o.cantidad_base AS cantidadBase, o.unidad_base AS unidadBase, o.cantidad_original AS cantidadOriginal,
               o.unidad_original AS unidadOriginal, o.precio_unitario AS precioUnitario, o.disponibilidad AS disponibilidad,
               o.vigente_hasta AS vigenteHasta, o.avisos AS avisos, o.cluster_id AS clusterId, g.nombre AS grupo,
               g.id AS grupoId, m.mensaje_id_origen AS mensajeIdOrigen, m.fecha_dia AS fechaDia,
               m.fecha_hora_utc AS fechaHoraUtc, m.texto_purgado AS textoPurgado, m.veces AS veces,
               o.es_medicamento AS esMedicamento, o.medicamento_controlado AS medicamentoControlado,
               o.tipo AS tipo, o.indice AS indice, m.huella_texto AS huellaTexto,
               g.chat_id_origen AS chatIdOrigen, g.tipo_origen AS tipoOrigen, o.moneda_supuesta AS monedaSupuesta,
               o.precio_dudoso AS precioDudoso, CASE WHEN o.detalles <> '' THEN o.detalles ELSE m.detalles END AS detalles, o.descripcion AS descripcion
        FROM favorito fv
        JOIN grupo g ON g.id = fv.grupo_id
        JOIN mensaje m ON m.grupo_id = fv.grupo_id AND m.mensaje_id_origen = fv.mensaje_id_origen
        JOIN oferta o ON o.mensaje_id = m.id AND o.indice = fv.indice
        JOIN producto p ON p.id = o.producto_id
        ORDER BY fv.guardado_en DESC
    """)
    suspend fun ofertasFavoritas(): List<FilaOferta>

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE) suspend fun insertarBusqueda(b: arviko.datos.entidades.BusquedaGuardadaEntidad): Long
    @Query("SELECT * FROM busqueda_guardada ORDER BY creada_en") suspend fun busquedas(): List<arviko.datos.entidades.BusquedaGuardadaEntidad>
    @Query("DELETE FROM busqueda_guardada WHERE id = :id") suspend fun borrarBusqueda(id: Long): Int
    @Query("UPDATE busqueda_guardada SET vista_en = :cuando WHERE id = :id") suspend fun marcarBusquedaVista(id: Long, cuando: Long): Int
    @Query("UPDATE busqueda_guardada SET avisar = :avisar, avisada_hasta = :hasta WHERE id = :id") suspend fun avisarBusqueda(id: Long, avisar: Boolean, hasta: Long): Int
    @Query("UPDATE busqueda_guardada SET avisada_hasta = :hasta WHERE id = :id") suspend fun marcarBusquedaAvisada(id: Long, hasta: Long): Int

    // --- Lista de la compra, alertas y ocultas (0.10) -----------------------------------
    @Query("""
        SELECT l.id AS listaId, gr.chat_id_origen AS chatIdOrigen, gr.tipo_origen AS tipoOrigen, l.mensaje_id_origen AS mensajeIdOrigen
        FROM lista_compra l
        JOIN grupo gr ON gr.id = l.grupo_id
        JOIN mensaje m ON m.grupo_id = l.grupo_id AND m.mensaje_id_origen = l.mensaje_id_origen
    """)
    suspend fun origenesDeLista(): List<OrigenDeLista>
    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE) suspend fun insertarEnLista(e: arviko.datos.entidades.ElementoListaEntidad): Long
    @Query("SELECT * FROM lista_compra ORDER BY hecho, creado_en") suspend fun lista(): List<arviko.datos.entidades.ElementoListaEntidad>

    /** Favoritos y elementos de la lista cuya oferta ya no existe (anuncio borrado) o está agotada. */
    @Query("""
        SELECT g.grupo_id AS grupoId, g.mensaje_id_origen AS mensajeIdOrigen, g.indice AS indice,
               CASE WHEN o.id IS NULL THEN 'BORRADA' ELSE 'AGOTADA' END AS motivo
        FROM (SELECT grupo_id, mensaje_id_origen, indice FROM favorito
              UNION SELECT grupo_id, mensaje_id_origen, indice FROM lista_compra) g
        LEFT JOIN mensaje m ON m.grupo_id = g.grupo_id AND m.mensaje_id_origen = g.mensaje_id_origen
        LEFT JOIN oferta o ON o.mensaje_id = m.id AND o.indice = g.indice
        WHERE o.id IS NULL OR o.disponibilidad = 'NO_DISPONIBLE'
    """)
    suspend fun guardadosNoDisponibles(): List<NoDisponible>

    /** Anuncios con algo guardado (favorito o lista), para comprobar en Telegram si siguen ahí. */
    @Query("""
        SELECT gr.chat_id_origen AS chatIdOrigen, g.mensaje_id_origen AS mensajeIdOrigen
        FROM (SELECT grupo_id, mensaje_id_origen FROM favorito UNION SELECT grupo_id, mensaje_id_origen FROM lista_compra) g
        JOIN grupo gr ON gr.id = g.grupo_id
        WHERE gr.chat_id_origen IS NOT NULL
    """)
    suspend fun mensajesGuardados(): List<MensajeGuardado>
    @Query("SELECT * FROM favorito WHERE NOT EXISTS (SELECT 1 FROM mensaje m JOIN oferta o ON o.mensaje_id = m.id WHERE m.grupo_id = favorito.grupo_id AND m.mensaje_id_origen = favorito.mensaje_id_origen AND o.indice = favorito.indice) ORDER BY guardado_en DESC")
    suspend fun favoritosSinOferta(): List<arviko.datos.entidades.FavoritoEntidad>
    @Query("UPDATE lista_compra SET hecho = :hecho WHERE id = :id") suspend fun marcarHecho(id: Long, hecho: Boolean): Int
    @Query("UPDATE lista_compra SET unidades = :n WHERE id = :id") suspend fun fijarUnidades(id: Long, n: Int): Int
    @Query("UPDATE lista_compra SET unidades = MAX(1, MIN(99, unidades + :d)) WHERE id = :id") suspend fun sumarUnidades(id: Long, d: Int): Int
    @Query("DELETE FROM lista_compra WHERE id = :id") suspend fun quitarDeLista(id: Long): Int
    @Query("DELETE FROM lista_compra WHERE grupo_id = :g AND mensaje_id_origen = :m AND indice = :i") suspend fun quitarDeListaPorOferta(g: Long, m: Long, i: Int): Int
    @Query("DELETE FROM lista_compra WHERE hecho = 1") suspend fun quitarHechos(): Int

    @Insert suspend fun insertarAlerta(a: arviko.datos.entidades.AlertaEntidad): Long
    @Query("SELECT * FROM alerta ORDER BY id") suspend fun alertas(): List<arviko.datos.entidades.AlertaEntidad>
    @Query("DELETE FROM alerta WHERE id = :id") suspend fun borrarAlerta(id: Long): Int
    @Query("UPDATE alerta SET revisada_hasta = :hasta WHERE id = :id") suspend fun marcarAlertaRevisada(id: Long, hasta: Long): Int

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE) suspend fun ocultar(o: arviko.datos.entidades.OfertaOcultaEntidad)
    @Query("SELECT * FROM oferta_oculta ORDER BY creada_en DESC") suspend fun ocultas(): List<arviko.datos.entidades.OfertaOcultaEntidad>
    @Query("DELETE FROM oferta_oculta WHERE grupo_id = :g AND mensaje_id_origen = :m AND indice = :i") suspend fun mostrar(g: Long, m: Long, i: Int): Int

    // --- Datos (0.8) ------------------------------------------------------------------
    @Query("UPDATE grupo SET seleccionado = :visible WHERE id = :id") suspend fun fijarVisible(id: Long, visible: Boolean): Int
    @Query("DELETE FROM grupo") suspend fun borrarTodosLosGrupos(): Int
    @Query("DELETE FROM favorito") suspend fun borrarFavoritos(): Int
    @Query("DELETE FROM busqueda_guardada") suspend fun borrarBusquedas(): Int
    @Query("DELETE FROM lista_compra") suspend fun vaciarLista(): Int
    @Query("DELETE FROM alerta") suspend fun borrarAlertas(): Int
    @Query("DELETE FROM oferta_oculta") suspend fun borrarOcultas(): Int
    @Query("DELETE FROM producto WHERE id NOT IN (SELECT DISTINCT producto_id FROM oferta)") suspend fun borrarProductosSinOfertas(): Int

    // --- Duplicados ---------------------------------------------------------------
    @Query("""
        SELECT o.id AS ofertaId, m.grupo_id AS grupoId, m.fecha_dia AS fechaDia, p.canonico AS producto,
               o.reconocido AS reconocido, o.precio_centimos AS precioCentimos, o.moneda AS moneda,
               o.cantidad_base AS cantidadBase, o.unidad_base AS unidadBase, m.id AS mensajeId,
               m.huella_texto AS huellaTexto
        FROM oferta o JOIN producto p ON p.id = o.producto_id JOIN mensaje m ON m.id = o.mensaje_id
        WHERE m.texto_purgado = 0 AND m.fecha_dia >= :desdeDia
    """)
    suspend fun ofertasParaDuplicados(desdeDia: Long): List<FilaParaDuplicados>
    /** Texto de pocos mensajes (los representantes de cada anuncio): evita cargar miles de copias. */
    @Query("SELECT id, texto_normalizado AS texto FROM mensaje WHERE id IN (:ids)")
    suspend fun textosDe(ids: List<Long>): List<TextoMensaje>
    @Query("""SELECT o.id AS ofertaId, o.producto_id AS productoId, o.moneda AS moneda, o.unidad_base AS unidadBase,
              o.precio_centimos AS precioCentimos, o.cantidad_base AS cantidadBase, o.precio_unitario AS precioUnitario
              FROM oferta o WHERE o.precio_centimos IS NOT NULL AND o.tipo = 'VENTA'""")
    suspend fun preciosParaMediana(): List<FilaPrecio>
    @Query("UPDATE oferta SET precio_dudoso = 0 WHERE precio_dudoso = 1") suspend fun limpiarPreciosDudosos(): Int
    @Query("UPDATE oferta SET precio_dudoso = 1 WHERE id IN (:ids)") suspend fun marcarPreciosDudosos(ids: List<Long>): Int
    @Query("UPDATE oferta SET cluster_id = NULL WHERE id IN (:ids)") suspend fun limpiarClusters(ids: List<Long>): Int
    @Query("UPDATE oferta SET cluster_id = :cluster WHERE id IN (:ids)") suspend fun fijarCluster(cluster: Long, ids: List<Long>): Int
    @Query("DELETE FROM posible_duplicado WHERE oferta_a IN (:ids) OR oferta_b IN (:ids)") suspend fun borrarPosibles(ids: List<Long>): Int
    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE) suspend fun insertarPosibles(ps: List<PosibleDuplicadoEntidad>)

    // --- Estadísticas ---------------------------------------------------------------
    @Query("""
        SELECT (SELECT COUNT(*) FROM grupo) AS grupos,
               (SELECT COUNT(*) FROM mensaje) AS mensajes,
               (SELECT COUNT(*) FROM mensaje WHERE texto_purgado = 0) AS mensajesConTexto,
               (SELECT COUNT(*) FROM oferta) AS ofertas,
               (SELECT COUNT(*) FROM oferta WHERE reconocido = 1) AS reconocidas,
               (SELECT COUNT(*) FROM oferta WHERE precio_centimos IS NOT NULL) AS conPrecio,
               (SELECT COUNT(*) FROM oferta WHERE moneda IS NOT NULL) AS conMoneda,
               (SELECT COUNT(*) FROM oferta WHERE cantidad_base IS NOT NULL) AS conCantidad,
               (SELECT COUNT(*) FROM producto) AS productos,
               (SELECT COUNT(*) FROM oferta WHERE es_medicamento = 1) AS medicamentos,
               (SELECT COUNT(*) FROM oferta WHERE medicamento_controlado = 1) AS controlados,
               (SELECT COUNT(*) FROM oferta WHERE tipo = 'COMPRA') AS compras,
               (SELECT COUNT(*) FROM oferta WHERE moneda_supuesta = 1) AS monedaSupuesta,
               (SELECT COUNT(*) FROM oferta WHERE precio_dudoso = 1) AS preciosDudosos,
               (SELECT COUNT(*) FROM oferta o JOIN producto p ON p.id = o.producto_id WHERE p.categoria = 'divisas') AS divisas,
               (SELECT COUNT(*) FROM (SELECT DISTINCT m.huella_texto, o.indice FROM oferta o JOIN mensaje m ON m.id = o.mensaje_id)) AS anunciosDistintos
    """)
    suspend fun recuento(): Recuento
}

/** Algo guardado que ya no se puede comprar: el anuncio se borró (BORRADA) o dice agotado (AGOTADA). */
data class NoDisponible(val grupoId: Long, val mensajeIdOrigen: Long, val indice: Int, val motivo: String)

/** Anuncio con algo guardado: id del grupo en Telegram (formato de exportación) y del mensaje. */
data class OfertasDeChat(val chatId: Long, val ofertas: Int)

data class OrigenDeLista(val listaId: Long, val chatIdOrigen: Long?, val tipoOrigen: String?, val mensajeIdOrigen: Long)

data class MensajeGuardado(val chatIdOrigen: Long, val mensajeIdOrigen: Long)

data class MensajePorHuella(val id: Long, val mensajeIdOrigen: Long, val huellaTexto: String, val fechaHoraUtc: Long?, val fechaDia: Long?)
data class TextoRepetido(val grupoId: Long, val huella: String)
