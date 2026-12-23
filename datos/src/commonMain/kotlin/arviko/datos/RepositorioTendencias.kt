package arviko.datos

import arviko.motor.tendencias.PuntoPrecio
import arviko.motor.tendencias.Referencia
import arviko.motor.tendencias.Tasas
import java.time.LocalDate

/** Divisa de la tarjeta «Tasa de hoy»: lo que piden quienes venden y lo que pagan quienes compran. */
data class TasaDivisa(
    val divisa: String,
    val canonico: String,
    val venden: Referencia?,
    val vendenAntes: Referencia?,
    val compran: Referencia?,
    val compranAntes: Referencia?,
)

/** Serie diaria de un producto en una sola moneda y unidad («CUP por kg»). */
data class SerieProducto(
    val producto: String,
    /** «CUP por kg», «CUP por u», o «CUP» si se compara el precio total. */
    val unidad: String,
    val puntos: List<Pair<Long, Double?>>,
    val referencia: Referencia?,
    val semanaActual: Double?,
    val semanaAnterior: Double?,
)

data class CambioProducto(val producto: String, val unidad: String, val ahora: Double, val antes: Double, val cambio: Double, val anuncios: Int)

/**
 * Tasa de hoy y tendencias, solo con los anuncios de los grupos importados (de una ciudad, o
 * de todos). Decisiones del proyecto (3 dic 2026): local, por ciudad, sin fuentes externas.
 */
class RepositorioTendencias(private val db: ArvikoDatabase) {
    private val dao get() = db.dao()

    companion object {
        /** Divisas de la tarjeta, con el nombre canónico del léxico. */
        val DIVISAS = listOf("USD" to "dolar (usd)", "EUR" to "euro", "MLC" to "mlc")
    }

    suspend fun tasasHoy(ciudad: String?, hoy: LocalDate): List<TasaDivisa> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val desde = hoy.minusDays(14).toEpochDay()
        DIVISAS.map { (divisa, canonico) ->
            val filas = dao.preciosParaTendencia(canonico, desde, ciudad).filter { it.moneda == null || it.moneda == "CUP" }
            fun puntos(tipo: String) = filas.filter { it.tipo == tipo }.map { PuntoPrecio(it.dia, it.precioCentimos!! / 100.0, it.huella) }
            val (v, vAntes) = Tasas.hoyYAntes(puntos("VENTA"), hoy.toEpochDay())
            val (c, cAntes) = Tasas.hoyYAntes(puntos("COMPRA"), hoy.toEpochDay())
            TasaDivisa(divisa, canonico, v, vAntes, c, cAntes)
        }
    }

    /** Serie de los últimos [dias] días. Las divisas, en CUP por unidad de lo que se vende. */
    suspend fun serie(canonico: String, ciudad: String?, hoy: LocalDate, dias: Int = 7, tipo: String = "VENTA"): SerieProducto = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val fin = hoy.toEpochDay()
        val desde = fin - dias + 1
        val filas = dao.preciosParaTendencia(canonico, fin - maxOf(dias, 14) + 1, ciudad)
            .filter { it.tipo == tipo && (it.moneda == null || it.moneda == "CUP") }
        // Una sola unidad: la más frecuente entre los anuncios con precio por unidad; si no hay, el precio total.
        val unidad = filas.filter { it.precioUnitario != null && it.unidadBase != null }.groupingBy { it.unidadBase!! }.eachCount()
            .maxByOrNull { it.value }?.takeIf { it.value >= 3 }?.key
        val puntos = filas.mapNotNull { f ->
            val v = if (unidad != null) f.precioUnitario.takeIf { f.unidadBase == unidad } else f.precioCentimos!! / 100.0
            v?.let { PuntoPrecio(f.dia, it, f.huella) }
        }
        fun semana(hasta: Long) = Tasas.limpiar(puntos.filter { it.dia in (hasta - 6)..hasta })
            .takeIf { it.size >= arviko.motor.tendencias.Comparables.MINIMO_ANUNCIOS_SEMANA }?.let(Tasas::mediana)
        SerieProducto(
            producto = canonico,
            unidad = if (unidad != null) "CUP por ${unidad}" else "CUP",
            puntos = Tasas.serie(puntos, desde, fin),
            referencia = Tasas.referencia(puntos, fin),
            semanaActual = semana(fin),
            semanaAnterior = semana(fin - 7),
        )
    }

    /** Productos con más anuncios en los últimos 14 días, con su cambio de esta semana frente a la anterior. */
    suspend fun cambiosSemana(ciudad: String?, hoy: LocalDate, cuantos: Int = 25): List<CambioProducto> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        // Solo productos comparables (sin marcas ni calidades que mezclen precios): Comparables.
        val frecuentes = dao.productosFrecuentes(hoy.minusDays(13).toEpochDay(), ciudad, cuantos, arviko.motor.tendencias.Comparables.CATEGORIAS)
            .filter { it.producto !in arviko.motor.tendencias.Comparables.EXCLUIDOS }
        frecuentes.mapNotNull { p ->
            val s = serie(p.producto, ciudad, hoy)
            val c = Tasas.cambio(s.semanaAnterior, s.semanaActual) ?: return@mapNotNull null
            CambioProducto(p.producto, s.unidad, s.semanaActual!!, s.semanaAnterior!!, c, p.anuncios)
        }.sortedByDescending { kotlin.math.abs(it.cambio) }
    }

    /**
     * ¿Es buen precio? Compara la oferta con los anuncios distintos de los últimos 30 días del mismo
     * producto (en la ciudad elegida o en todas), en la misma unidad. Null si hay pocos datos o no es CUP.
     */
    suspend fun valorar(f: FilaOferta, ciudad: String?, hoy: LocalDate): arviko.motor.tendencias.Valoracion? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            if (f.moneda != null && f.moneda != "CUP") return@withContext null
            val porUnidad = f.precioUnitario != null && f.unidadBase != null
            val valor = if (porUnidad) f.precioUnitario!! else f.precioCentimos?.div(100.0) ?: return@withContext null
            val puntos = dao.preciosParaTendencia(f.producto, hoy.minusDays(29).toEpochDay(), ciudad)
                .filter { it.tipo == f.tipo && (it.moneda == null || it.moneda == "CUP") && it.huella != f.huellaTexto }
                .mapNotNull { t ->
                    val v = if (porUnidad) t.precioUnitario.takeIf { t.unidadBase == f.unidadBase } else t.precioCentimos?.div(100.0)
                    v?.let { PuntoPrecio(t.dia, it, t.huella) }
                }
            arviko.motor.tendencias.BuenPrecio.valorar(valor, puntos)
        }

    /** Lo más anunciado hoy (productos con más anuncios distintos), para botones bajo la búsqueda. */
    suspend fun masAnunciadosHoy(ciudad: String?, hoy: LocalDate, n: Int = 6): List<String> =
        dao.productosFrecuentes(hoy.toEpochDay(), ciudad, n + 4, arviko.motor.tendencias.Comparables.CATEGORIAS)
            .filter { it.producto !in arviko.motor.tendencias.Comparables.EXCLUIDOS && it.anuncios >= 2 }.take(n).map { it.producto }

    /** Lo mismo con el número de anuncios de cada producto (para «38 ofertas» en la portada de Buscar). */
    suspend fun masAnunciadosConConteo(ciudad: String?, hoy: LocalDate, n: Int = 6): List<ProductoFrecuente> =
        dao.productosFrecuentes(hoy.toEpochDay(), ciudad, n + 4, arviko.motor.tendencias.Comparables.CATEGORIAS)
            .filter { it.producto !in arviko.motor.tendencias.Comparables.EXCLUIDOS && it.anuncios >= 2 }.take(n)

    /** Ciudades que tienen al menos un grupo, en orden alfabético. */
    suspend fun ciudades(): List<String> =
        dao.grupos().mapNotNull { it.ciudad }.distinct().sortedWith(java.text.Collator.getInstance(java.util.Locale.forLanguageTag("es")))
}
