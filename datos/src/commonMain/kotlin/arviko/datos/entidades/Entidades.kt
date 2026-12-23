package arviko.datos.entidades

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.PrimaryKey

/** Grupo de Telegram del que vienen los mensajes. Nunca un canal ni un chat personal. */
@Entity(tableName = "grupo", indices = [Index(value = ["chat_id_origen"], unique = true)])
data class GrupoEntidad(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** `id` de la exportación (o, en el futuro, de TDLib). Nulo si no se conoce. */
    @ColumnInfo(name = "chat_id_origen") val chatIdOrigen: Long?,
    val nombre: String,
    @ColumnInfo(name = "tipo_origen") val tipoOrigen: String,
    val seleccionado: Boolean = true,
    /** Motivo por el que el usuario lo excluyó (protegido, vinculado a canal…) o null. */
    @ColumnInfo(name = "excluido_motivo") val excluidoMotivo: String? = null,
    /**
     * Moneda que se supone cuando un precio no la escribe. CUP por defecto (decisión del proyecto,
     * 2 dic 2026); null = no suponer. Las ofertas afectadas llevan `moneda_supuesta = 1`.
     */
    @ColumnInfo(name = "moneda_por_defecto") val monedaPorDefecto: String? = "CUP",
    /**
     * Ciudad del grupo (la elige el usuario; se sugiere por el nombre). Null = sin indicar;
     * «Varias ciudades» cuenta en Buscar pero no en la tasa de ninguna ciudad. Esquema 3.
     */
    @ColumnInfo(name = "ciudad") val ciudad: String? = null,
)

/** Registro de cada archivo importado. Su huella evita importar dos veces el mismo. */
@Entity(
    tableName = "importacion",
    foreignKeys = [ForeignKey(GrupoEntidad::class, ["id"], ["grupo_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["huella_archivo"], unique = true), Index("grupo_id")],
)
data class ImportacionEntidad(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "grupo_id") val grupoId: Long,
    @ColumnInfo(name = "huella_archivo") val huellaArchivo: String,
    /** Solo el nombre del archivo, nunca la ruta (podría contener el nombre de usuario). */
    @ColumnInfo(name = "nombre_archivo") val nombreArchivo: String,
    @ColumnInfo(name = "importada_en") val importadaEn: Long,
    @ColumnInfo(name = "rango_desde") val rangoDesde: Long?,
    @ColumnInfo(name = "rango_hasta") val rangoHasta: Long?,
    @ColumnInfo(name = "mensajes_leidos") val mensajesLeidos: Int,
    val nuevos: Int,
    val actualizados: Int,
    @ColumnInfo(name = "sin_cambios") val sinCambios: Int,
    val ignorados: Int,
    val borrados: Int,
    @ColumnInfo(name = "version_motor") val versionMotor: Int,
)

/**
 * Mensaje de un grupo. Solo se guarda el texto normalizado y depurado (sin remitente
 * ni contactos). Pasados los días de retención el texto se vacía (`texto_purgado`)
 * pero las ofertas se conservan como historial de precios.
 */
@Entity(
    tableName = "mensaje",
    foreignKeys = [ForeignKey(GrupoEntidad::class, ["id"], ["grupo_id"], onDelete = ForeignKey.CASCADE)],
    indices = [
        Index(value = ["grupo_id", "mensaje_id_origen"], unique = true),
        Index(value = ["grupo_id", "fecha_hora_utc"]),
        // Esquema 7: para encontrar rápido las republicaciones del mismo texto y guardarlo una sola vez.
        Index(value = ["grupo_id", "huella_texto"]),
        Index("fecha_dia"),
    ],
)
data class MensajeEntidad(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "grupo_id") val grupoId: Long,
    @ColumnInfo(name = "mensaje_id_origen") val mensajeIdOrigen: Long,
    @ColumnInfo(name = "fecha_hora_utc") val fechaHoraUtc: Long?,
    /** Día (LocalDate.toEpochDay) tal como lo mostraba Telegram. */
    @ColumnInfo(name = "fecha_dia") val fechaDia: Long?,
    @ColumnInfo(name = "texto_normalizado") val textoNormalizado: String,
    /** SHA-256 del texto normalizado completo: detecta ediciones aunque el texto ya se haya purgado. */
    @ColumnInfo(name = "huella_texto") val huellaTexto: String,
    val editado: Boolean = false,
    @ColumnInfo(name = "texto_purgado") val textoPurgado: Boolean = false,
    @ColumnInfo(name = "version_extraccion") val versionExtraccion: Int,
    /** Domicilio, pago, estado… ([arviko.motor.reglas.DetectorDetalles.codificar]). Esquema 2. */
    @ColumnInfo(name = "detalles", defaultValue = "") val detalles: String = "",
    /** Esquema 8: cuántas veces se publicó este mismo texto en el grupo (se guarda una sola vez). */
    @ColumnInfo(defaultValue = "1") val veces: Int = 1,
)

/**
 * Esquema 8: días en que se republicó un anuncio guardado una sola vez. Sirve para Tendencias
 * (un anuncio que sigue publicándose cuenta en cada día que aparece) sin repetir texto ni ofertas.
 */
@Entity(tableName = "aparicion", primaryKeys = ["mensaje_id", "fecha_dia"],
    foreignKeys = [androidx.room.ForeignKey(MensajeEntidad::class, ["id"], ["mensaje_id"], onDelete = androidx.room.ForeignKey.CASCADE)])
data class AparicionEntidad(
    @ColumnInfo(name = "mensaje_id") val mensajeId: Long,
    @ColumnInfo(name = "fecha_dia") val fechaDia: Long,
)

/** Índice de texto completo con contenido externo: Room crea los disparadores. */
@Fts4(contentEntity = MensajeEntidad::class)
@Entity(tableName = "mensaje_fts")
data class MensajeFts(
    @ColumnInfo(name = "texto_normalizado") val textoNormalizado: String,
)

/** Catálogo de productos canónicos: «arroz importado» = base «arroz» + variante «importado». */
@Entity(tableName = "producto", indices = [Index(value = ["canonico"], unique = true), Index("base")])
data class ProductoEntidad(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val canonico: String,
    val base: String,
    val variante: String?,
    val categoria: String,
    @ColumnInfo(name = "es_combo") val esCombo: Boolean,
)

/** Oferta extraída. Precio en céntimos (entero) para no arrastrar errores binarios. */
@Entity(
    tableName = "oferta",
    foreignKeys = [
        ForeignKey(MensajeEntidad::class, ["id"], ["mensaje_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(ProductoEntidad::class, ["id"], ["producto_id"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [
        Index(value = ["mensaje_id", "indice"], unique = true),
        Index(value = ["producto_id", "moneda", "unidad_base", "precio_unitario"]),
        Index("cluster_id"),
        Index("disponibilidad"),
        Index("es_medicamento"),
    ],
)
data class OfertaEntidad(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "mensaje_id") val mensajeId: Long,
    val indice: Int,
    @ColumnInfo(name = "producto_id") val productoId: Long,
    val reconocido: Boolean,
    @ColumnInfo(name = "precio_centimos") val precioCentimos: Long?,
    val moneda: String?,
    @ColumnInfo(name = "confianza_precio") val confianzaPrecio: String?,
    @ColumnInfo(name = "cantidad_base") val cantidadBase: Double?,
    @ColumnInfo(name = "unidad_base") val unidadBase: String?,
    @ColumnInfo(name = "cantidad_original") val cantidadOriginal: Double?,
    @ColumnInfo(name = "unidad_original") val unidadOriginal: String?,
    @ColumnInfo(name = "precio_unitario") val precioUnitario: Double?,
    val disponibilidad: String,
    @ColumnInfo(name = "vigente_hasta") val vigenteHasta: Long?,
    @ColumnInfo(name = "fecha_ambigua") val fechaAmbigua: Boolean,
    /** Avisos del extractor, separados por « | ». */
    val avisos: String,
    /** Medicamento detectado por reglas: se puede ocultar con un filtro y la app muestra un aviso. */
    @ColumnInfo(name = "es_medicamento") val esMedicamento: Boolean = false,
    @ColumnInfo(name = "medicamento_controlado") val medicamentoControlado: Boolean = false,
    /** VENTA u oferta de compra (COMPRA: «compro USD a 930»). */
    val tipo: String = "VENTA",
    /** La moneda no estaba escrita: se tomó la del grupo (o, en divisas, CUP). */
    @ColumnInfo(name = "moneda_supuesta") val monedaSupuesta: Boolean = false,
    /**
     * Precio muy por debajo de lo habitual para ese producto (menos de 1/10 de la mediana).
     * No se borra ni se oculta: se muestra con un aviso. Se recalcula en cada importación.
     */
    @ColumnInfo(name = "precio_dudoso") val precioDudoso: Boolean = false,
    /** Tipo, marca u origen tras el nombre («guyanes» en «arroz guyanes»), solo para el título (esquema 9, 0.20). */
    @ColumnInfo(defaultValue = "NULL") val descripcion: String? = null,
    @ColumnInfo(name = "cluster_id") val clusterId: Long? = null,
    /** Detalles de ESTA oferta: los de su línea y, si no dice nada de un tipo, los generales del anuncio. Esquema 4. */
    @ColumnInfo(name = "detalles", defaultValue = "") val detalles: String = "",
)

@Entity(
    tableName = "posible_duplicado",
    primaryKeys = ["oferta_a", "oferta_b"],
    foreignKeys = [
        ForeignKey(OfertaEntidad::class, ["id"], ["oferta_a"], onDelete = ForeignKey.CASCADE),
        ForeignKey(OfertaEntidad::class, ["id"], ["oferta_b"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("oferta_b")],
)
data class PosibleDuplicadoEntidad(
    @ColumnInfo(name = "oferta_a") val ofertaA: Long,
    @ColumnInfo(name = "oferta_b") val ofertaB: Long,
    val motivo: String,
)

/**
 * Oferta guardada por el usuario. Se identifica por el mensaje de origen y su posición (los id de
 * oferta cambian al «Recalcular»); si la posición cambia, la corrige GuardadosAlRecalcular. Guarda una copia de producto y precio por si el
 * mensaje se borra. Esquema 4 (0.8).
 */
@Entity(tableName = "favorito", indices = [Index(value = ["grupo_id", "mensaje_id_origen", "indice"], unique = true)])
data class FavoritoEntidad(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "grupo_id") val grupoId: Long,
    @ColumnInfo(name = "mensaje_id_origen") val mensajeIdOrigen: Long,
    val indice: Int,
    val producto: String,
    @ColumnInfo(name = "precio_centimos") val precioCentimos: Long?,
    val moneda: String?,
    @ColumnInfo(name = "guardado_en") val guardadoEn: Long,
)

/** Búsqueda guardada: al volver, la app dice cuántas ofertas nuevas hay desde la última vez. Esquema 4 (0.8). */
@Entity(tableName = "busqueda_guardada", indices = [Index(value = ["texto"], unique = true)])
data class BusquedaGuardadaEntidad(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val texto: String,
    @ColumnInfo(name = "creada_en") val creadaEn: Long,
    /** Momento (segundos UTC) de la última vez que se abrió: lo publicado después cuenta como nuevo. */
    @ColumnInfo(name = "vista_en") val vistaEn: Long,
    /** Alerta de búsqueda (esquema 6, 0.13): notificar cuando aparezcan ofertas nuevas que coincidan. */
    @ColumnInfo(defaultValue = "0") val avisar: Boolean = false,
    /** Ya notificada para lo publicado hasta este momento (segundos UTC). */
    @ColumnInfo(name = "avisada_hasta", defaultValue = "0") val avisadaHasta: Long = 0,
)

/** Producto en la lista de la compra (0.10). Copia producto y precio por si el anuncio desaparece. */
@Entity(tableName = "lista_compra", indices = [Index(value = ["grupo_id", "mensaje_id_origen", "indice"], unique = true)])
data class ElementoListaEntidad(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "grupo_id") val grupoId: Long,
    @ColumnInfo(name = "mensaje_id_origen") val mensajeIdOrigen: Long,
    val indice: Int,
    val producto: String,
    @ColumnInfo(name = "precio_centimos") val precioCentimos: Long?,
    val moneda: String?,
    val grupo: String,
    val unidades: Int = 1,
    val hecho: Boolean = false,
    @ColumnInfo(name = "creado_en") val creadoEn: Long,
)

/**
 * Alerta de precio (0.10): «avísame si el pollo baja de 900 por libra». Se comprueba al importar.
 * [valor] se guarda en CUP por la unidad base del producto (kg, l, u) o por el precio total si [porUnidad] es false.
 */
@Entity(tableName = "alerta")
data class AlertaEntidad(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val producto: String,
    /** BAJA (avisar si baja de) o SUBE (si sube de). */
    val sentido: String,
    val valor: Double,
    @ColumnInfo(name = "por_unidad") val porUnidad: Boolean,
    /** Para divisas: COMPRA (lo que pagan quienes compran) o VENTA. */
    val tipo: String = "VENTA",
    /** Ya avisada para anuncios publicados hasta este momento (segundos UTC). */
    @ColumnInfo(name = "revisada_hasta") val revisadaHasta: Long = 0,
)

/** Oferta ocultada con «Esto está mal» (0.10). Sirve también de ejemplo para mejorar el lector. */
@Entity(tableName = "oferta_oculta", primaryKeys = ["grupo_id", "mensaje_id_origen", "indice"])
data class OfertaOcultaEntidad(
    @ColumnInfo(name = "grupo_id") val grupoId: Long,
    @ColumnInfo(name = "mensaje_id_origen") val mensajeIdOrigen: Long,
    val indice: Int,
    val producto: String,
    @ColumnInfo(name = "precio_centimos") val precioCentimos: Long?,
    val motivo: String,
    @ColumnInfo(name = "creada_en") val creadaEn: Long,
)
