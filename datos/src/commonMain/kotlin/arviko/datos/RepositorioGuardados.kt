package arviko.datos

import arviko.datos.entidades.BusquedaGuardadaEntidad
import arviko.datos.entidades.FavoritoEntidad
import arviko.motor.busqueda.InterpreteConsulta
import arviko.motor.busqueda.Orden
import arviko.motor.modelo.DiaCuba
import java.time.Instant

/** Búsqueda guardada con cuántas ofertas se han publicado desde la última vez que se abrió. */
data class BusquedaConNuevas(val busqueda: BusquedaGuardadaEntidad, val nuevas: Int)

/** Favoritos y búsquedas guardadas (0.8). Todo local; los «nuevos» se cuentan tras cada importación. */
class RepositorioGuardados(
    private val db: ArvikoDatabase,
    private val ofertas: RepositorioOfertas,
    private val ahora: () -> Instant = { Instant.now() },
) {
    private val dao get() = db.dao()

    /** Lleva la posición dentro del anuncio: [GuardadosAlRecalcular] la pone al día si el anuncio se vuelve a leer. */
    private fun clave(f: FilaOferta) = Triple(f.grupoId, f.mensajeIdOrigen, f.indice)

    suspend fun clavesFavoritas(): Set<Triple<Long, Long, Int>> = dao.favoritos().map { Triple(it.grupoId, it.mensajeIdOrigen, it.indice) }.toSet()

    suspend fun alternarFavorito(f: FilaOferta): Boolean {
        val (g, m, i) = clave(f)
        if (dao.borrarFavorito(g, m, i) > 0) return false
        dao.insertarFavorito(FavoritoEntidad(grupoId = g, mensajeIdOrigen = m, indice = i, producto = f.producto,
            precioCentimos = f.precioCentimos, moneda = f.moneda, guardadoEn = ahora().epochSecond))
        return true
    }

    /** Las ofertas guardadas que siguen en la base (las borradas por antigüedad desaparecen). */
    suspend fun favoritas(): List<FilaOferta> = dao.ofertasFavoritas()

    suspend fun guardarBusqueda(texto: String) {
        val t = texto.trim()
        if (t.isEmpty()) return
        val s = ahora().epochSecond
        dao.insertarBusqueda(BusquedaGuardadaEntidad(texto = t, creadaEn = s, vistaEn = s))
    }

    suspend fun borrarBusqueda(id: Long) = dao.borrarBusqueda(id)

    suspend fun marcarVista(id: Long) = dao.marcarBusquedaVista(id, ahora().epochSecond)

    /** Cada búsqueda guardada con sus ofertas nuevas (publicadas después de la última vez que se abrió). */
    suspend fun busquedasConNuevas(ciudad: String?, interprete: InterpreteConsulta = InterpreteConsulta()): List<BusquedaConNuevas> =
        dao.busquedas().map { b ->
            val r = ofertas.buscar(interprete.interpretar(b.texto), limite = 1000, ciudad = ciudad)
            val nuevas = r.filas.count { f -> (f.fechaHoraUtc ?: f.fechaDia?.let(DiaCuba::inicio) ?: 0) > b.vistaEn }
            BusquedaConNuevas(b, nuevas)
        }

    /** Enciende o apaga la alerta de una búsqueda guardada; al encenderla, solo cuenta lo que se publique desde ahora. */
    suspend fun avisar(id: Long, avisar: Boolean) = dao.avisarBusqueda(id, avisar, ahora().epochSecond)

    /**
     * Búsquedas con alerta que tienen ofertas nuevas desde el último aviso (o desde que se abrieron).
     * Las deja marcadas como avisadas: la misma oferta no se notifica dos veces.
     */
    suspend fun revisarAvisos(ciudad: String?, interprete: InterpreteConsulta = InterpreteConsulta()): List<BusquedaConNuevas> {
        val ahora = ahora().epochSecond
        return dao.busquedas().filter { it.avisar }.mapNotNull { b ->
            val desde = maxOf(b.avisadaHasta, b.vistaEn)
            val r = ofertas.buscar(interprete.interpretar(b.texto), limite = 1000, ciudad = ciudad)
            val nuevas = r.filas.count { f -> (f.fechaHoraUtc ?: f.fechaDia?.let(DiaCuba::inicio) ?: 0) > desde }
            dao.marcarBusquedaAvisada(b.id, ahora)
            if (nuevas > 0) BusquedaConNuevas(b, nuevas) else null
        }
    }

    /** «Ya no disponible»: clave de la oferta → motivo (BORRADA o AGOTADA), para favoritos y lista. */
    suspend fun noDisponibles(): Map<Triple<Long, Long, Int>, String> =
        dao.guardadosNoDisponibles().associate { Triple(it.grupoId, it.mensajeIdOrigen, it.indice) to it.motivo }

    /** Favoritos cuyo anuncio se borró: se muestran con lo que se copió al guardarlos. */
    suspend fun favoritosPerdidos() = dao.favoritosSinOferta()

    suspend fun quitarFavorito(f: arviko.datos.entidades.FavoritoEntidad) = dao.borrarFavorito(f.grupoId, f.mensajeIdOrigen, f.indice)

    /** Anuncios con algo guardado, por grupo de Telegram, para comprobar si siguen publicados. */
    suspend fun mensajesGuardados(): Map<Long, List<Long>> =
        dao.mensajesGuardados().groupBy({ it.chatIdOrigen }, { it.mensajeIdOrigen })

    /** Un favorito y una oferta nueva del mismo producto que sale más barata. */
    data class Bajada(val favorito: arviko.datos.entidades.FavoritoEntidad, val oferta: FilaOferta)

    /**
     * Favoritos que ahora se consiguen más baratos: ofertas del mismo producto publicadas después de
     * [desde] (segundos UTC), en CUP, sin precio dudoso, al menos un 3 % por debajo. Se compara por
     * precio por unidad; si el favorito no dice cantidad, solo con ofertas que tampoco la dicen. Si su anuncio
     * ya no está, no se sabe cuánto traía y no se compara. Una por favorito.
     */
    suspend fun bajadasDeFavoritos(desde: Long): List<Bajada> {
        val favoritos = dao.favoritos().filter { it.precioCentimos != null && (it.moneda ?: "CUP") == "CUP" }
        if (favoritos.isEmpty()) return emptyList()
        val actuales = dao.ofertasFavoritas().associateBy { Triple(it.grupoId, it.mensajeIdOrigen, it.indice) }
        return favoritos.mapNotNull { fav ->
            val propia = actuales[Triple(fav.grupoId, fav.mensajeIdOrigen, fav.indice)] ?: return@mapNotNull null
            val unidad = propia.precioUnitario
            val nuevas = dao.buscarOfertas(null, fav.producto, null, "CUP", null, null, DiaCuba.de(desde).toEpochDay(), null, false, null, 300,
                orden = (if (unidad != null) Orden.PRECIO_UNITARIO else Orden.PRECIO).name)
                .filter { !it.precioDudoso && it.precioCentimos != null && (it.fechaHoraUtc ?: 0) > desde }
                .filter { !(it.grupoId == fav.grupoId && it.mensajeIdOrigen == fav.mensajeIdOrigen) }
            val mejor = if (unidad != null) nuevas.filter { it.precioUnitario != null && it.unidadBase == propia.unidadBase }
                .minByOrNull { it.precioUnitario!! }?.takeIf { it.precioUnitario!! < unidad * 0.97 }
            else nuevas.filter { it.cantidadBase == null }.minByOrNull { it.precioCentimos!! }?.takeIf { it.precioCentimos!! < fav.precioCentimos!! * 0.97 }
            mejor?.let { Bajada(fav, it) }
        }
    }
}
