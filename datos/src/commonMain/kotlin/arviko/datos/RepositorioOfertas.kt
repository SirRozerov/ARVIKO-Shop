package arviko.datos

import arviko.motor.busqueda.Consulta
import arviko.motor.busqueda.InterpreteConsulta
import arviko.motor.busqueda.Orden
import arviko.motor.modelo.DiaCuba
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import java.time.LocalDate

/**
 * @param filas una fila por anuncio (la publicación más reciente de cada anuncio repetido).
 * @param vecesPublicado ofertaId -> cuántas veces se publicó ese mismo anuncio.
 */
data class ResultadoBusquedaDatos(
    val consulta: Consulta,
    val filas: List<FilaOferta>,
    val total: Int,
    val mensajes: List<String>,
    val vecesPublicado: Map<Long, Int> = emptyMap(),
)

/** Un grupo comparable: misma moneda y misma magnitud, ordenado por precio unitario. */
data class GrupoComparacion(val moneda: String, val unidadBase: String, val filas: List<FilaOferta>)
data class ComparacionDatos(val grupos: List<GrupoComparacion>, val noComparables: List<FilaOferta>)

/**
 * Consultas de lectura sobre la base. Las reglas son las del motor: nunca se mezclan
 * monedas ni magnitudes, lo ambiguo de la consulta no se convierte en filtro y lo
 * agotado se excluye salvo que se pida.
 */
class RepositorioOfertas(
    private val db: ArvikoDatabase,
    private val interprete: InterpreteConsulta = InterpreteConsulta(),
) {
    private val dao get() = db.dao()

    suspend fun buscar(texto: String, limite: Int = 50): ResultadoBusquedaDatos = buscar(interprete.interpretar(texto), limite)

    /**
     * @param grupoId solo ofertas de ese grupo.
     * @param soloDomicilio solo anuncios que dicen que hacen domicilio (gratis o no).
     */
    suspend fun buscar(c: Consulta, limite: Int = 50, grupoId: Long? = null, soloDomicilio: Boolean = false, ciudad: String? = null,
                       excluirGrupoId: Long? = null, ocultarDudosos: Boolean = false): ResultadoBusquedaDatos =
        // Filtrar y ordenar miles de filas fuera del hilo de la pantalla: la app no se traba en móviles sencillos.
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        // «Esto está mal»: las ofertas ocultadas por el usuario no salen.
        val ocultas = dao.ocultas().map { Triple(it.grupoId, it.mensajeIdOrigen, it.indice) }.toSet()
        val mensajes = c.dudas.map { "pendiente de aclarar: $it" }.toMutableList()
        if (!c.tieneCriterio) {
            mensajes += "no se reconoció producto, categoría ni fecha en la consulta"
            return@withContext ResultadoBusquedaDatos(c, emptyList(), 0, mensajes)
        }
        // Palabras sueltas: cada una con sus sinónimos («play» → «playstation», «ps4»). FTS4 no tiene OR
        // fiable en todos los Android: se hace una consulta por combinación y se juntan.
        val variantes = c.terminos.takeIf { it.isNotEmpty() }?.let { combinaciones(it.map(::sinonimos)) }
        // Un número va entero: «13» no es «130».
        fun paraFts(v: List<String>) = v.joinToString(" ") { p -> p.replace("\"", "").let { if (it.all(Char::isDigit)) it else "$it*" } }
        val fts = variantes?.first()?.let(::paraFts)
        val ftsExtra = variantes?.drop(1)?.map(::paraFts).orEmpty()
        suspend fun consultar(f: String?) = dao.buscarOfertas(
            base = c.producto,
            canonico = null,
            categoria = c.categoria,
            moneda = c.moneda?.name,
            minCentimos = c.precioMin?.let(Conversiones::aCentimos),
            maxCentimos = c.precioMax?.let(Conversiones::aCentimos),
            desdeDia = c.desde?.toEpochDay(),
            hastaDia = c.hasta?.toEpochDay(),
            incluirAgotados = c.incluirNoDisponibles,
            fts = f,
            limite = 5_000,
            ocultarMedicamentos = c.ocultarMedicamentos,
            // En divisas lo que más se busca es quién COMPRA dólares (para cambiarlos por CUP):
            // se muestran las dos caras, cada una con su etiqueta.
            incluirCompras = c.incluirCompras || c.categoria == "divisas" || c.producto in DIVISAS_CANONICAS,
            // «pollo» encuentra también «muslo de pollo» y «pechuga de pollo» (3 dic 2026).
            amplio = true,
            orden = c.orden.name,
            grupoId = grupoId,
            ciudad = ciudad,
        )
        val todas = if (ftsExtra.isEmpty()) consultar(fts)
            else (listOf(fts) + ftsExtra).flatMap { consultar(it) }.distinctBy { it.ofertaId }
        val filas = todas.filter { f -> c.excluir.none { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(f.producto) } }
            .filter { f -> excluirGrupoId == null || f.grupoId != excluirGrupoId }
            .filter { f -> !ocultarDudosos || !f.precioDudoso }
            .filter { f -> ocultas.isEmpty() || Triple(f.grupoId, f.mensajeIdOrigen, f.indice) !in ocultas }
            .filter { f -> !soloDomicilio || haceDomicilio(f) }
            // «motorola», «iphone»: un teléfono con OTRO modelo reconocido («telefono poco m4») no es de esa marca,
            // aunque el anuncio la nombre en otra línea (datos reales, 5 dic 2026).
            .filter { f -> !f.producto.startsWith("telefono ") || c.terminos.none { it in MARCAS_TELEFONO } ||
                c.terminos.any { t -> (MISMA_MARCA[t] ?: listOf(t)).any { m -> " $m " in f.producto + " " } } }
        val relevancia = if (fts != null && c.producto == null) porRelevancia(filas, c.terminos) else null
        // «cargador iphone»: el índice mira el anuncio entero; la palabra tiene que estar en la oferta.
        val delProducto = if (fts != null && c.producto != null) porRelevancia(filas, c.terminos).keys else null
        val (unicas, veces) = unaPorAnuncio(relevancia?.keys?.toList() ?: delProducto?.toList() ?: filas)
        // Dentro del orden elegido, la coincidencia exacta («pollo») va antes que las parecidas («muslo de pollo»).
        val exacto = c.producto
        val ordenadas = ordenar(unicas, c.orden).let { l ->
            // Palabras sueltas: dentro de cada día, primero donde la palabra está en el nombre del producto.
            if (relevancia != null && c.orden == arviko.motor.busqueda.Orden.FECHA)
                l.sortedWith(compareByDescending<FilaOferta> { it.fechaDia ?: Long.MIN_VALUE }
                    .thenByDescending { relevancia[it] ?: 0 }.thenByDescending { it.fechaHoraUtc ?: 0 })
            else if (exacto == null || c.orden != arviko.motor.busqueda.Orden.FECHA) l
            else l.sortedWith(compareByDescending<FilaOferta> { it.fechaDia ?: Long.MIN_VALUE }
                .thenBy { if (it.esCombo) 2 else if (it.base == exacto || it.producto == exacto) 0 else 1 }
                .thenByDescending { it.fechaHoraUtc ?: 0 })
        }
        // «cargador iphone» sin ninguno para iPhone: se enseñan los cargadores y se dice. «Sin lactosa» no se
        // relaja: a quien lo pide no le sirve la otra.
        if (ordenadas.isEmpty() && c.producto != null && c.terminos.isNotEmpty() && c.producto != "telefono" && c.terminos.none { it.startsWith("sin ") }) {
            val amplia = buscar(c.copy(terminos = emptyList()), limite, grupoId, soloDomicilio, ciudad, excluirGrupoId, ocultarDudosos)
            return@withContext if (amplia.filas.isEmpty()) amplia
                else amplia.copy(consulta = c, mensajes = amplia.mensajes + "Nadie anuncia «${c.terminos.joinToString(" ")}»: esto es todo lo que hay de ${c.producto}.")
        }
        if (ordenadas.isEmpty()) mensajes += "sin resultados para los criterios indicados"
        val lim = c.limite ?: limite
        return@withContext ResultadoBusquedaDatos(c, ordenadas.take(lim), ordenadas.size, mensajes, veces)
    }

    /**
     * Búsqueda por palabras sueltas («miel», «play»): cada oferta recibe una nota y las que no
     * hablan de la palabra se quitan. Prueba real de la 0.16 (3 dic 2026) y de la 0.18 (5 dic 2026):
     * «play» traía «culeros» (la palabra estaba en otra línea del anuncio) y «playa».
     * - 4: la palabra completa (o su plural, o un sinónimo) está en el nombre del producto.
     * - 3: está completa en la línea de la oferta.
     * - 2: está completa en el título del anuncio, que vale para todas sus ofertas.
     * - 1: solo empieza así («playa» para «play»), o solo aparece después del precio. Solo si no hay nada mejor.
     * Devuelve las filas que quedan con su nota.
     */
    private suspend fun porRelevancia(filas: List<FilaOferta>, terminos: List<String>): Map<FilaOferta, Int> {
        if (terminos.isEmpty()) return filas.associateWith { 2 }
        val norm = arviko.motor.normalizacion.Texto::normalizar
        val alternativas = terminos.map { t -> sinonimos(norm(t).trim()) }
        val completas = alternativas.map { alts -> Regex(alts.joinToString("|", "(?<![\\p{L}\\d])(?:", ")(?:s|es)?(?![\\p{L}\\d])") { Regex.escape(it) }) }
        val prefijos = alternativas.mapIndexed { n, alts -> if (alts.first().all(Char::isDigit)) completas[n]
            else Regex(alts.joinToString("|", "(?<![\\p{L}\\d])(?:", ")") { Regex.escape(it) }) }
        fun todas(rs: List<Regex>, t: String) = rs.all { it.containsMatchIn(t) }
        val anuncios = filas.groupBy { it.grupoId to it.mensajeIdOrigen }.values.toList()
        // Primero lo barato: con el texto del anuncio se sabe si la palabra está completa. Solo esos
        // anuncios se analizan línea a línea (lo caro), en paralelo; los de «solo empieza así» se miran
        // únicamente si no hay nada mejor (prueba con 56.000 ofertas reales: «olla» tardaba 5 s).
        val textos = anuncios.associateWith { textoDe(it.first())?.let { t -> t to norm(t) } }
        val (fuertes, debiles) = anuncios.partition { a -> textos[a]?.second?.let { todas(completas, it) } ?: todas(completas, a.first().producto) }
        suspend fun puntuar(lista: List<List<FilaOferta>>, minimo: Int): Map<FilaOferta, Int> = kotlinx.coroutines.coroutineScope {
            lista.chunked(16).map { trozo ->
                async {
                    val nota = HashMap<FilaOferta, Int>()
                    for (delAnuncio in trozo) {
                        val par = textos[delAnuncio]
                        if (par == null) { delAnuncio.forEach { nota[it] = if (todas(completas, it.producto)) 4 else 2 }; continue }
                        val (texto, t) = par
                        val ofertas = ofertasDe(delAnuncio.first().huellaTexto, texto)
                        val varias = delAnuncio.map { it.indice }.distinct().size > 1 || ofertas.size > 1
                        // Título: lo que va antes de la primera oferta.
                        val primera = ofertas.firstOrNull()?.textoSegmento?.take(20)
                        // Solo en listas con precios y si es corto: en un catálogo sin precios el «título» suele
                        // ser una lista de artículos («ropa, motos, bicimotos…»), no un tema común.
                        val titulo = primera?.takeIf { ofertas.any { it.precio != null } }
                            ?.let { p -> t.indexOf(p).takeIf { it in 1..80 }?.let { t.substring(0, it) } }.orEmpty()
                        for (f in delAnuncio) {
                            // Mientras se recalcula, la posición guardada es la del lector anterior y puede ser ya de otro producto.
                            val o = ofertas.getOrNull(f.indice)?.takeIf { it.producto == f.producto } ?: ofertas.firstOrNull { it.producto == f.producto }
                            val seg = o?.textoSegmento ?: t
                            // Lo que va DESPUÉS del precio suele ser el producto siguiente que no se separó
                            // bien («… 7 litros 27mil olla eléctrica»): no cuenta como de esta oferta.
                            val hastaPrecio = o?.precio?.tramo?.fin?.takeIf { it in 1..seg.length }?.let { seg.substring(0, it) } ?: seg
                            val n = when {
                                todas(completas, norm(f.producto)) -> 4
                                todas(completas, hastaPrecio) -> 3
                                todas(completas, titulo) -> 2
                                // Anuncio de una sola oferta: la palabra solo tras el precio cuenta poco.
                                todas(prefijos, hastaPrecio) || (!varias && todas(completas, t)) -> 1
                                else -> 0
                            }
                            if (n >= minimo) nota[f] = n
                        }
                    }
                    nota
                }
            }.awaitAll().fold(HashMap<FilaOferta, Int>()) { acc, m -> acc.apply { putAll(m) } }
        }
        val buenas = puntuar(fuertes, 2)
        // «playa» solo si no hay ningún «play».
        return if (buenas.isNotEmpty()) buenas else puntuar(fuertes + debiles, 1)
    }

    /** Ofertas de un texto, con caché: escribir letra a letra repite casi las mismas búsquedas. */
    private val cacheOfertas = object : java.util.LinkedHashMap<String, List<arviko.motor.modelo.Oferta>>(256, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<arviko.motor.modelo.Oferta>>) = size > 3000
    }
    private val extractor = arviko.motor.extraccion.ExtractorOfertas()
    private fun ofertasDe(huella: String, texto: String): List<arviko.motor.modelo.Oferta> {
        synchronized(cacheOfertas) { cacheOfertas[huella]?.let { return it } }
        val o = extractor.extraer(arviko.motor.modelo.Publicacion("p", "g", null, texto)).ofertas
        synchronized(cacheOfertas) { cacheOfertas[huella] = o }
        return o
    }

    /** El anuncio dice que lleva a domicilio («Sin domicilio» no cuenta). */
    fun haceDomicilio(f: FilaOferta): Boolean =
        arviko.motor.reglas.DetectorDetalles.decodificar(f.detalles).any { it.tipo == arviko.motor.reglas.TipoDetalle.DOMICILIO && it.texto != "Sin domicilio" }

    /** Texto del anuncio (sin teléfonos ni enlaces), o null si ya se borró por antigüedad. */
    /** Grupo de origen del anuncio: id de la exportación/Telegram y tipo («private_group», «public_supergroup»…). */
    suspend fun origenDe(f: FilaOferta): Pair<Long, String>? = dao.grupo(f.grupoId)?.let { g -> g.chatIdOrigen?.let { it to g.tipoOrigen } }

    suspend fun textoDe(f: FilaOferta): String? = if (f.textoPurgado) null else dao.textoDe(f.grupoId, f.mensajeIdOrigen)?.takeIf { it.isNotBlank() }

    /** Comparación de un producto exacto («arroz importado» no se compara con «arroz»). */
    suspend fun comparar(canonico: String, incluirAgotados: Boolean = false): ComparacionDatos = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val filas = unaPorAnuncio(dao.buscarOfertas(null, canonico, null, null, null, null, null, null, incluirAgotados, null, 5_000,
            orden = Orden.PRECIO_UNITARIO.name)).first
        val (comparables, no) = filas.partition { it.precioUnitario != null && it.moneda != null && it.unidadBase != null }
        val grupos = comparables.groupBy { it.moneda!! to it.unidadBase!! }
            .map { (k, v) -> GrupoComparacion(k.first, k.second, v.sortedBy { it.precioUnitario }) }
            .sortedWith(compareBy({ it.moneda != "CUP" }, { it.moneda }, { it.unidadBase }))
        ComparacionDatos(grupos, no)
    }

    /** Historial de precios de un producto exacto, del más antiguo al más reciente (incluye textos ya purgados). */
    suspend fun historial(canonico: String): List<FilaOferta> =
        dao.buscarOfertas(null, canonico, null, null, null, null, null, null, true, null, 50_000, incluirCompras = true)
            // Un anuncio republicado el mismo día cuenta una vez en el historial.
            .groupBy { Triple(it.huellaTexto, it.indice, it.fechaDia) }.values.map { g -> g.maxBy { it.fechaHoraUtc ?: 0 } }
            .sortedWith(compareBy(nullsFirst()) { it.fechaHoraUtc ?: it.fechaDia?.let(DiaCuba::inicio) })

    private fun ordenar(l: List<FilaOferta>, orden: Orden): List<FilaOferta> {
        // Los precios dudosos van al final: se muestran, pero no encabezan «el más barato».
        // También al final: combos (precio de varios productos) y precios de una caja entera.
        val porMoneda = compareBy<FilaOferta>({ it.precioDudoso }, { it.esCombo || it.avisos.contains(arviko.motor.extraccion.ExtractorOfertas.AVISO_POR_CAJA) },
            { it.moneda == null }, { it.moneda != "CUP" }, { it.moneda })
        val c: Comparator<FilaOferta> = when (orden) {
            Orden.PRECIO -> porMoneda.thenBy(nullsLast()) { it.precioCentimos }
            Orden.PRECIO_DESC -> porMoneda.thenBy(nullsLast()) { it.precioCentimos?.let { p -> -p } }
            Orden.PRECIO_UNITARIO -> porMoneda.thenBy { it.unidadBase ?: "~" }.thenBy(nullsLast()) { it.precioUnitario }
            Orden.FECHA -> compareByDescending<FilaOferta, Long?>(nullsFirst()) { it.fechaHoraUtc ?: it.fechaDia?.let(DiaCuba::inicio) }
        }
        return l.sortedWith(c)
    }

    companion object {
        private val MARCAS_TELEFONO = setOf("iphone", "samsung", "galaxy", "xiaomi", "redmi", "poco", "motorola", "moto",
            "huawei", "honor", "tecno", "infinix", "oppo", "vivo", "realme", "nokia", "zte", "alcatel", "itel", "pixel", "oneplus")
        private val MISMA_MARCA = mapOf("motorola" to listOf("moto", "motorola"), "xiaomi" to listOf("xiaomi", "redmi", "poco"),
            "galaxy" to listOf("galaxy", "samsung"))
        /**
         * Sinónimos de palabras sueltas que no están en el léxico (forma normalizada). Pocos y claros:
         * un sinónimo de más trae resultados que no se pidieron.
         */
        private val SINONIMOS: List<Set<String>> = listOf(
            setOf("play", "playstation", "ps2", "ps3", "ps4", "ps5", "psp"),
            setOf("compu", "computadora", "pc", "laptop"),
            setOf("cel", "celular", "movil"),
            setOf("bici", "bicicleta"),
            setOf("refri", "refrigerador", "nevera", "frigidaire"),
            setOf("tele", "tv", "televisor"),
            setOf("aire", "split"),
            setOf("mouse", "mause", "maus"),
        )

        /** La palabra y sus sinónimos (la palabra primero). */
        fun sinonimos(t: String): List<String> = (listOf(t) + SINONIMOS.filter { t in it }.flatten()).distinct()

        /** Todas las combinaciones de alternativas (como mucho 12, para no multiplicar consultas). */
        fun combinaciones(alts: List<List<String>>): List<List<String>> =
            alts.fold(listOf(emptyList<String>())) { acc, a -> acc.flatMap { pre -> a.map { pre + it } } }
                .map { v -> v.map { it.removePrefix("sin ").substringBefore(' ') } }.distinct().take(12)

        /** Productos del léxico que son divisas. */
        val DIVISAS_CANONICAS = setOf("dolar (usd)", "euro", "mlc", "zelle")

        /** «Compra dólares» / «Vende dólares»: lo que hace quien publica el anuncio de una divisa. */
        fun accionDivisa(f: FilaOferta): String? {
            if (f.categoria != "divisas") return null
            val nombre = when (f.producto) { "dolar (usd)" -> "dólares"; "euro" -> "euros"; "mlc" -> "MLC"; "zelle" -> "Zelle"; else -> f.producto }
            return if (f.tipo == "COMPRA") "Compra $nombre" else "Vende $nombre"
        }
        fun dia(epochDay: Long?): LocalDate? = epochDay?.let(LocalDate::ofEpochDay)

        /**
         * Anuncios repetidos (mismo texto, o duplicado confirmado): se queda la publicación más
         * reciente. Decisión del proyecto (2 dic 2026). Devuelve las filas y cuántas veces se publicó cada una.
         */
        fun unaPorAnuncio(filas: List<FilaOferta>): Pair<List<FilaOferta>, Map<Long, Int>> {
            // Mismo grupo, producto, precio, moneda y cantidad = el mismo anuncio, aunque el vendedor
            // cambie otras líneas del texto (catálogos que se republican con retoques).
            fun clave(f: FilaOferta) = f.clusterId?.let { "c$it#${f.producto}" }
                ?: if (f.precioCentimos != null) "${f.grupoId}#${f.producto}#${f.precioCentimos}#${f.moneda}#${f.cantidadBase}#${f.tipo}"
                else "${f.huellaTexto}#${f.indice}"
            // El mismo texto publicado en varios grupos (el vendedor lo pone en 3 o 4) es UN anuncio: antes
            // salía repetido una vez por grupo (prueba con datos reales de la 0.18, 5 dic 2026).
            val raiz = HashMap<String, String>()
            fun buscar(k: String): String { var r = k; while (raiz[r] != null && raiz[r] != r) r = raiz[r]!!; return r }
            for (f in filas) {
                val a = buscar(clave(f)); val b = buscar("h${f.huellaTexto}#${f.indice}")
                raiz.putIfAbsent(a, a); raiz.putIfAbsent(b, b)
                if (a != b) raiz[b] = a
            }
            val grupos = filas.groupBy { buscar(clave(it)) }
            val veces = HashMap<Long, Int>()
            val unicas = grupos.values.map { g ->
                g.maxWith(compareBy<FilaOferta>({ it.fechaHoraUtc ?: it.fechaDia?.let(DiaCuba::inicio) ?: 0 }, { it.ofertaId }))
                    .also { veces[it.ofertaId] = g.sumOf { f -> f.veces } }
            }
            return unicas to veces
        }

        /**
         * Enlace al mensaje original para el botón «Contactar». Solo existe para supergrupos
         * (los grupos básicos no tienen enlaces a mensajes). Formato por verificar con un
         * grupo real cuando se use TDLib o una exportación JSON con `id`.
         */
        fun enlaceTelegram(f: FilaOferta): String? = enlaceTelegram(f.chatIdOrigen, f.tipoOrigen, f.mensajeIdOrigen)

        fun enlaceTelegram(chatIdOrigen: Long?, tipoOrigen: String?, mensajeIdOrigen: Long): String? {
            val chat = chatIdOrigen ?: return null
            if (tipoOrigen !in setOf("private_supergroup", "public_supergroup")) return null
            val interno = kotlin.math.abs(chat).toString().removePrefix("100").takeIf { chat < 0 } ?: chat.toString()
            return "https://t.me/c/$interno/$mensajeIdOrigen"
        }
    }
}
