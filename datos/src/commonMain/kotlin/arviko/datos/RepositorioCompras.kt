package arviko.datos

import arviko.datos.entidades.AlertaEntidad
import arviko.datos.entidades.ElementoListaEntidad
import arviko.datos.entidades.OfertaOcultaEntidad
import arviko.motor.busqueda.Orden
import arviko.motor.modelo.DiaCuba
import java.time.Instant

/** Una alerta que se cumple con una oferta concreta. */
data class AvisoAlerta(val alerta: AlertaEntidad, val oferta: FilaOferta, val valor: Double)

/** Total de la lista de la compra por moneda (CUP, USD…), sin mezclar. */
data class TotalLista(val porMoneda: Map<String, Double>, val sinPrecio: Int)

/** Lista de la compra, alertas de precio y ofertas ocultas (0.10). Todo local. */
class RepositorioCompras(
    private val db: ArvikoDatabase,
    private val ahora: () -> Instant = { Instant.now() },
) {
    private val dao get() = db.dao()

    // --- Lista de la compra -----------------------------------------------------------
    suspend fun anadir(f: FilaOferta) = dao.insertarEnLista(ElementoListaEntidad(
        grupoId = f.grupoId, mensajeIdOrigen = f.mensajeIdOrigen, indice = f.indice, producto = f.producto,
        precioCentimos = f.precioCentimos, moneda = f.moneda, grupo = f.grupo, creadoEn = ahora().epochSecond))

    suspend fun lista() = dao.lista()
    /** Enlace de Telegram de cada cosa de la lista (por id). No sale si el anuncio ya no existe o su grupo no da enlaces a mensajes. */
    suspend fun enlaces(): Map<Long, String> = dao.origenesDeLista().mapNotNull { o ->
        RepositorioOfertas.enlaceTelegram(o.chatIdOrigen, o.tipoOrigen, o.mensajeIdOrigen)?.let { o.listaId to it }
    }.toMap()
    /** Añade la oferta o, si ya estaba, la quita. Devuelve true si queda en la lista. */
    suspend fun alternar(f: FilaOferta): Boolean =
        if (dao.quitarDeListaPorOferta(f.grupoId, f.mensajeIdOrigen, f.indice) > 0) false else { anadir(f); true }
    suspend fun clavesEnLista() = dao.lista().map { Triple(it.grupoId, it.mensajeIdOrigen, it.indice) }.toSet()
    suspend fun marcar(id: Long, hecho: Boolean) = dao.marcarHecho(id, hecho)
    suspend fun unidades(id: Long, n: Int) = dao.fijarUnidades(id, n.coerceIn(1, 99))
    /** Suma o resta unidades en la propia base: dos toques seguidos no se pisan aunque la pantalla aún no se haya recargado. Nunca baja de 1 ni borra. */
    suspend fun cambiarUnidades(id: Long, delta: Int) = dao.sumarUnidades(id, delta)
    suspend fun quitar(id: Long) = dao.quitarDeLista(id)
    /** Deshacer de la ✕: vuelve con su id, cantidad, marca de comprado y fecha, así que sale en su mismo sitio. */
    suspend fun restaurar(e: ElementoListaEntidad) = dao.insertarEnLista(e)
    suspend fun quitarHechos() = dao.quitarHechos()

    /**
     * Lista inteligente: para cada producto de la lista, la oferta más barata de los últimos 7 días
     * (mismo producto, CUP, sin precios dudosos ni agotados). Se compara por precio por unidad de
     * peso/volumen cuando lo hay; si no dice cantidad, solo con las que tampoco la dicen. Solo sale si es más barata que la guardada.
     */
    suspend fun masBaratas(lista: List<ElementoListaEntidad>, hoyDia: Long = DiaCuba.de(ahora().epochSecond).toEpochDay()): Map<Long, FilaOferta> {
        val salida = mutableMapOf<Long, FilaOferta>()
        val actuales = mutableMapOf<String, List<FilaOferta>>()
        for (e in lista.filter { !it.hecho && it.precioCentimos != null }) {
            // Se busca aparte: el anuncio propio puede tener más de 7 días y no estar entre las recientes.
            val propia = dao.cantidadDe(e.grupoId, e.mensajeIdOrigen, e.indice) ?: continue
            val orden = (if (propia.precioUnitario != null) Orden.PRECIO_UNITARIO else Orden.PRECIO).name
            val filas = actuales.getOrPut(e.producto + "#" + orden) {
                dao.buscarOfertas(null, e.producto, null, "CUP", null, null, hoyDia - 6, null, false, null, 500, orden = orden)
                    .filter { !it.precioDudoso && it.precioCentimos != null }
            }
            val mejor = if (propia.precioUnitario != null) filas.filter { it.precioUnitario != null && it.unidadBase == propia.unidadBase }
                .minByOrNull { it.precioUnitario!! }?.takeIf { it.precioUnitario!! < propia.precioUnitario * 0.98 }
            else filas.filter { it.cantidadBase == null }.minByOrNull { it.precioCentimos!! }?.takeIf { it.precioCentimos!! < e.precioCentimos!! * 0.98 && (e.moneda ?: "CUP") == "CUP" }
            if (mejor != null && !(mejor.grupoId == e.grupoId && mejor.mensajeIdOrigen == e.mensajeIdOrigen)) salida[e.id] = mejor
        }
        return salida
    }

    companion object {
        /** [agotados]: ids de lo que ya no hay; no se cuenta en el total (igual que en la pantalla y en la foto de la lista). */
        fun total(lista: List<ElementoListaEntidad>, agotados: Set<Long> = emptySet()): TotalLista {
            val pendientes = lista.filter { !it.hecho && it.id !in agotados }
            val conPrecio = pendientes.filter { it.precioCentimos != null }
            val porMoneda = conPrecio.groupBy { it.moneda ?: "?" }
                .mapValues { (_, l) -> l.sumOf { it.precioCentimos!! * it.unidades } / 100.0 }
            return TotalLista(porMoneda, pendientes.size - conPrecio.size)
        }

        /**
         * Texto para compartir por WhatsApp o Telegram (0.19): agrupado por dónde se compra, con casillas
         * para ir marcando, el precio de cada cosa (por las unidades) y el total por moneda.
         * Sin teléfonos ni enlaces: solo lo que ya se ve en la lista. [nombre] da forma al producto.
         */
        fun textoLista(lista: List<ElementoListaEntidad>, formato: (Double) -> String, nombre: (String) -> String = { it }): String = buildString {
            val pendientes = lista.filter { !it.hecho }
            appendLine("🛒 *Lista de la compra*")
            appendLine("${pendientes.sumOf { it.unidades }} cosas")
            pendientes.groupBy { it.grupo.ifBlank { "Otros" } }.forEach { (grupo, cosas) ->
                appendLine()
                appendLine("📍 *${grupo.trim()}*")
                cosas.forEach { e ->
                    val precio = e.precioCentimos?.let { " — " + formato(it / 100.0 * e.unidades) + " " + (e.moneda ?: "") } ?: " — sin precio"
                    appendLine("☐ " + (if (e.unidades > 1) "${e.unidades} × " else "") + nombre(e.producto) + precio.trimEnd())
                }
            }
            val t = total(lista)
            if (t.porMoneda.isNotEmpty()) {
                appendLine()
                append("💰 *Total:* " + t.porMoneda.entries.joinToString(" + ") { formato(it.value) + " " + it.key })
                if (t.sinPrecio > 0) append(" (+${t.sinPrecio} sin precio)")
                appendLine()
            }
            appendLine()
            append("Hecha con ARVIKO Shop")
        }.trim()
    }

    // --- Alertas ----------------------------------------------------------------------
    suspend fun alertas() = dao.alertas()
    suspend fun crearAlerta(a: AlertaEntidad) = dao.insertarAlerta(a.copy(revisadaHasta = ahora().epochSecond - 3 * 86_400))
    suspend fun borrarAlerta(id: Long) = dao.borrarAlerta(id)

    /**
     * Comprueba las alertas con las ofertas publicadas desde la última revisión de cada una
     * (se llama al terminar una importación o un recálculo). Devuelve las que se cumplen.
     */
    suspend fun revisarAlertas(): List<AvisoAlerta> {
        val avisos = mutableListOf<AvisoAlerta>()
        for (a in dao.alertas()) {
            val desdeDia = DiaCuba.de(a.revisadaHasta).toEpochDay()
            val filas = dao.buscarOfertas(null, a.producto, null, null, null, null, desdeDia, null, false, null, 2_000,
                incluirCompras = true, orden = (if (a.sentido == "BAJA") Orden.PRECIO else Orden.PRECIO_DESC).name)
                .filter { it.tipo == a.tipo && (it.moneda == null || it.moneda == "CUP") && !it.precioDudoso }
                .filter { (it.fechaHoraUtc ?: it.fechaDia?.let(DiaCuba::inicio) ?: 0) > a.revisadaHasta }
            val candidatas = filas.mapNotNull { f ->
                val v = if (a.porUnidad) f.precioUnitario else f.precioCentimos?.div(100.0)
                v?.let { f to it }
            }.filter { (_, v) -> if (a.sentido == "BAJA") v < a.valor else v > a.valor }
            candidatas.minByOrNull { (_, v) -> if (a.sentido == "BAJA") v else -v }?.let { (f, v) -> avisos += AvisoAlerta(a, f, v) }
            dao.marcarAlertaRevisada(a.id, ahora().epochSecond)
        }
        return avisos
    }

    // --- Ocultas («Esto está mal») ------------------------------------------------------
    suspend fun ocultar(f: FilaOferta, motivo: String) = dao.ocultar(OfertaOcultaEntidad(f.grupoId, f.mensajeIdOrigen, f.indice,
        f.producto, f.precioCentimos, motivo, ahora().epochSecond))
    suspend fun ocultas() = dao.ocultas()
    suspend fun mostrar(o: OfertaOcultaEntidad) = dao.mostrar(o.grupoId, o.mensajeIdOrigen, o.indice)

    /**
     * «Mal leída» (0.19): los ejemplos marcados, en texto, para que la persona los comparta A MANO si
     * quiere ayudar a mejorar el lector. Lleva el texto del anuncio tal como lo guarda la app (ya sin
     * teléfonos, enlaces ni nombres) y nunca el nombre del grupo. Nada sale del teléfono solo.
     */
    suspend fun textoMalLeidas(formato: (Double) -> String): String = buildString {
        val lista = dao.ocultas()
        appendLine("Anuncios mal leídos por ARVIKO Shop (${lista.size})")
        lista.forEachIndexed { i, o ->
            appendLine()
            appendLine("${i + 1}. ${o.motivo}: ${o.producto}" + (o.precioCentimos?.let { " · " + formato(it / 100.0) } ?: " · sin precio"))
            dao.textoDe(o.grupoId, o.mensajeIdOrigen)?.takeIf { it.isNotBlank() }?.let { t ->
                appendLine(if (o.indice >= 0) "   Oferta nº ${o.indice + 1} del anuncio:" else "   Texto del anuncio:")
                t.take(1500).lines().forEach { appendLine("   | $it") }
            }
        }
    }.trim()
}
