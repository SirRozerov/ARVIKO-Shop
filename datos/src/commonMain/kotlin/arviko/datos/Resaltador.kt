package arviko.datos

import arviko.motor.busqueda.Consulta
import arviko.motor.busqueda.InterpreteConsulta
import arviko.motor.normalizacion.Canonizador
import arviko.motor.normalizacion.Texto

/** Dónde aparece en un anuncio lo que se buscó, para señalarlo sin que haya que encontrarlo a ojo. */
class Resaltador(
    private val interprete: InterpreteConsulta = InterpreteConsulta(),
    private val canonizador: Canonizador = Canonizador(),
) {
    /** Tramos de [texto] que coinciden con la búsqueda, en orden y sin solaparse. Las posiciones son las de [texto] tal cual. */
    fun tramos(texto: String, consulta: Consulta): List<IntRange> {
        if (texto.isBlank()) return emptyList()
        val plano = plegar(texto)
        val (numeros, palabras) = interprete.palabrasBuscadas(consulta.texto).partition { it.all(Char::isDigit) }
        val formas = formasDelProducto(consulta.producto)
        val alternativas = (palabras.flatMap { RepositorioOfertas.sinonimos(it) } + formas).flatMap(::numeroGramatical)
            // «te» es también un pronombre («te lo llevo»): las palabras de dos letras las decide el léxico.
            .filter { it.length > 2 || it in palabras && consulta.producto == null }
        val tramos = mutableListOf<IntRange>()
        if (alternativas.isNotEmpty()) Regex(alternativas.distinct().sortedByDescending { it.length }
            .joinToString("|", "(?<![\\p{L}\\d])(?:", ")(?![\\p{L}\\d])") { a -> a.split(' ').joinToString("\\s+") { Regex.escape(it) } })
            .findAll(plano).forEach { tramos += it.range }
        // «arros» o «mausse»: lo que el lector corrigió al leer el anuncio también es lo buscado.
        consulta.producto?.let { p -> tramos += delLexico(plano, p).filter { t -> tramos.none { it.first <= t.last && t.first <= it.last } } }
        // «iphone 13»: el número solo cuenta pegado al nombre; suelto puede ser un precio.
        for (n in numeros) for (t in tramos.toList())
            Regex("\\s+${Regex.escape(n)}(?![\\p{L}\\d.,])").matchAt(plano, t.last + 1)?.let { tramos += t.first..it.range.last }
        return unir(tramos)
    }

    private fun formasDelProducto(producto: String?): List<String> {
        if (producto == null) return emptyList()
        if (producto in RepositorioOfertas.DIVISAS_CANONICAS) return DIVISAS[producto].orEmpty()
        val e = canonizador.lexico.entradas.filter { producto == it.canonico || producto.startsWith(it.canonico + " ") }.maxByOrNull { it.canonico.length }
        return e?.formas?.toList().orEmpty()
    }

    private fun delLexico(plano: String, producto: String): List<IntRange> {
        val salida = mutableListOf<IntRange>()
        var inicio = 0
        for (linea in plano.split('\n')) {
            val tokens = Texto.tokens(linea)
            var desde = 0
            val posiciones = tokens.map { t -> linea.indexOf(t, desde).also { desde = it + t.length } }
            for (p in canonizador.detectarTodos(linea)) {
                if (p.canonico != producto && p.base != producto) continue
                val fin = minOf(p.indiceToken + p.tokensUsados, tokens.size) - 1
                if (fin >= p.indiceToken) salida += inicio + posiciones[p.indiceToken]..inicio + posiciones[fin] + tokens[fin].length - 1
            }
            inicio += linea.length + 1
        }
        return salida
    }

    /** Minúsculas y sin tildes, letra a letra, para que cada posición siga siendo la misma que en el texto que se ve. */
    private fun plegar(t: String): String = buildString(t.length) {
        for (c in t) append(if (c == '\n') c else Texto.sinAcentos(c.lowercase()).singleOrNull() ?: c)
    }

    private fun numeroGramatical(p: String): List<String> = listOfNotNull(p, "${p}s", "${p}es",
        p.takeIf { it.length > 4 && it.endsWith("s") }?.dropLast(1), p.takeIf { it.length > 5 && it.endsWith("es") }?.dropLast(2))

    private fun unir(l: List<IntRange>): List<IntRange> = l.sortedBy { it.first }.fold(mutableListOf()) { acc, r ->
        val u = acc.lastOrNull()
        if (u != null && r.first <= u.last) acc[acc.lastIndex] = u.first..maxOf(u.last, r.last) else acc += r
        acc
    }

    private companion object {
        val DIVISAS = mapOf("dolar (usd)" to listOf("dolar", "usd", "fula"), "euro" to listOf("euro", "eur"), "mlc" to listOf("mlc"), "zelle" to listOf("zelle"))
    }
}
