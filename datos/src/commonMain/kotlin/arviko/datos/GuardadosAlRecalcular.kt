package arviko.datos

/** Lo que permite reconocer una oferta cuando el lector vuelve a partir su anuncio. */
data class OfertaReconocible(
    val mensajeId: Long,
    val grupoId: Long,
    val mensajeIdOrigen: Long,
    val indice: Int,
    val producto: String,
    val precioCentimos: Long?,
    val moneda: String?,
    val cantidadBase: Double?,
)

/**
 * Favoritos, lista y ocultas guardan la posición de la oferta dentro del anuncio. Al releer un anuncio
 * esa posición puede pasar a ser de otro producto: aquí se busca dónde quedó cada oferta guardada.
 */
class GuardadosAlRecalcular(private val dao: ArvikoDao) {

    /** Llamar antes de borrar las ofertas de [mensajes]; el resultado se pasa a [reubicar] tras insertar las nuevas. */
    suspend fun recordar(mensajes: List<Long>): List<OfertaReconocible> =
        dao.ofertasDeAnunciosGuardados(mensajes)

    suspend fun reubicar(viejas: List<OfertaReconocible>) {
        if (viejas.isEmpty()) return
        val nuevas = dao.ofertasDeAnunciosGuardados(viejas.map { it.mensajeId }.distinct()).groupBy { it.mensajeId }
        val cambios = HashMap<Triple<Long, Long, Int>, Int>()
        val yaPerdidas = (dao.favoritos().map { Triple(it.grupoId, it.mensajeIdOrigen, it.indice) } +
            dao.lista().map { Triple(it.grupoId, it.mensajeIdOrigen, it.indice) } +
            dao.ocultas().map { Triple(it.grupoId, it.mensajeIdOrigen, it.indice) }).filter { it.third < 0 }.toSet()
        for ((mensaje, antes) in viejas.groupBy { it.mensajeId }) {
            val destino = emparejar(antes, nuevas[mensaje].orEmpty())
            for (v in antes) {
                val nuevo = destino[v.indice] ?: generateSequence(perdido(v.indice)) { it - 1_000 }
                    .first { Triple(v.grupoId, v.mensajeIdOrigen, it) !in yaPerdidas }
                if (nuevo != v.indice) cambios[Triple(v.grupoId, v.mensajeIdOrigen, v.indice)] = nuevo
            }
        }
        if (cambios.isEmpty()) return
        // Primero se quitan todas y luego se ponen: dos ofertas pueden intercambiar su posición y el
        // índice único no lo permitiría de una en una.
        val favoritos = dao.favoritos().filter { Triple(it.grupoId, it.mensajeIdOrigen, it.indice) in cambios }
        val lista = dao.lista().filter { Triple(it.grupoId, it.mensajeIdOrigen, it.indice) in cambios }
        val ocultas = dao.ocultas().filter { Triple(it.grupoId, it.mensajeIdOrigen, it.indice) in cambios }
        favoritos.forEach { dao.borrarFavorito(it.grupoId, it.mensajeIdOrigen, it.indice) }
        lista.forEach { dao.quitarDeLista(it.id) }
        ocultas.forEach { dao.mostrar(it.grupoId, it.mensajeIdOrigen, it.indice) }
        favoritos.forEach { dao.insertarFavorito(it.copy(indice = cambios.getValue(Triple(it.grupoId, it.mensajeIdOrigen, it.indice)))) }
        lista.forEach { dao.insertarEnLista(it.copy(indice = cambios.getValue(Triple(it.grupoId, it.mensajeIdOrigen, it.indice)))) }
        ocultas.forEach { dao.ocultar(it.copy(indice = cambios.getValue(Triple(it.grupoId, it.mensajeIdOrigen, it.indice)))) }
    }

    companion object {
        /**
         * Posición que no es de ninguna oferta: lo guardado se conserva con su copia de nombre y precio
         * («ya no disponible») en vez de señalar a otro producto.
         */
        fun perdido(indice: Int): Int = -1 - indice

        /** Posición vieja → posición nueva. Las que no se reconocen no están en el resultado. */
        fun emparejar(viejas: List<OfertaReconocible>, nuevas: List<OfertaReconocible>): Map<Int, Int> {
            if (viejas.size == 1 && nuevas.size == 1) return mapOf(viejas[0].indice to nuevas[0].indice)
            val destino = HashMap<Int, Int>()
            val pendientes = viejas.sortedBy { it.indice }.toMutableList()
            val libres = nuevas.sortedBy { it.indice }.toMutableList()
            fun ronda(elegir: (OfertaReconocible) -> OfertaReconocible?) {
                for (v in pendientes.toList()) {
                    val n = elegir(v) ?: continue
                    destino[v.indice] = n.indice
                    pendientes.remove(v); libres.remove(n)
                }
            }
            // De lo más seguro a lo menos: así una oferta dudosa no ocupa el sitio de otra que está clara.
            ronda { v -> libres.firstOrNull { it.producto == v.producto && it.precioCentimos == v.precioCentimos && it.moneda == v.moneda && it.cantidadBase == v.cantidadBase } }
            ronda { v -> libres.firstOrNull { it.producto == v.producto && it.precioCentimos == v.precioCentimos } }
            ronda { v -> libres.filter { it.precioCentimos != null && it.precioCentimos == v.precioCentimos && comparteNombre(it, v) }.singleOrNull() }
            ronda { v ->
                libres.filter { it.producto == v.producto }.singleOrNull()?.takeIf { pendientes.count { p -> p.producto == v.producto } == 1 }
            }
            ronda { v ->
                libres.filter { it.precioCentimos != null && it.precioCentimos == v.precioCentimos }.singleOrNull()
                    ?.takeIf { pendientes.count { p -> p.precioCentimos == v.precioCentimos } == 1 }
            }
            // Sin precio solo queda el nombre, que pudo alargarse («puerta madera» → «puerta de madera») o precisarse.
            fun porNombre(iguales: (Set<String>, Set<String>) -> Boolean) = ronda { v ->
                val nombre = palabras(v)
                libres.filter { v.precioCentimos == null && it.precioCentimos == null && nombre.isNotEmpty() && iguales(nombre, palabras(it)) }.singleOrNull()
            }
            porNombre { a, b -> a == b }
            porNombre { a, b -> b.containsAll(a) }
            return destino
        }

        private fun comparteNombre(a: OfertaReconocible, b: OfertaReconocible): Boolean = palabras(a).any { it in palabras(b) }
        private fun palabras(o: OfertaReconocible) = o.producto.split(' ', '(', ')', ',').filter { it.length > 3 && it != "combo" }.toSet()
    }
}
