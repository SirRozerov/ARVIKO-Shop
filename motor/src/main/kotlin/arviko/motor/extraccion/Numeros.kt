package arviko.motor.extraccion

import arviko.motor.modelo.Tramo

/** Número encontrado en el texto normalizado. */
data class NumeroDetectado(val valor: Double, val tramo: Tramo, val bruto: String, val conMultiplicador: Boolean)

/**
 * Lectura de números escritos de forma informal: 250 · 1.500 · 1,500 · 2,5 · 2k · 2.5k · 2k5 · 1.5 mil.
 *
 * Diferencia importante con `extraer.py`: el sufijo «k» solo cuenta si NO va seguido de
 * otra letra. Así «5 kg» nunca se lee como 5 000.
 */
object Numeros {
    /** Compilada una vez (antes se compilaba en cada número: lento al leer muchos grupos). */
    private val MILES = Regex("\\d{1,3}(?:[.,]\\d{3})+")

    /** Miles y decimales con separadores distintos (1.425,50 · 1,425.50), miles solos (1.500) o decimal simple (2,5). */
    const val NUMERO = "\\d{1,3}(?:\\.\\d{3})+,\\d{1,2}|\\d{1,3}(?:,\\d{3})+\\.\\d{1,2}|\\d{1,3}(?:[.,]\\d{3})+|\\d+(?:[.,]\\d{1,2})?"

    /** Número no pegado a letras por delante (descarta «a15», «x3»). */
    private val patron = Regex(
        "(?<![\\p{L}\\d.,])($NUMERO)(?:\\s*(k(?![a-z])(\\d)?|mil(?![a-z])))?(?![\\d])"
    )

    private val CON_ESPACIOS = Regex("(?<![\\p{L}\\d.,/:-])[1-9]\\d{0,2}(?: \\d{3})+(?![\\d.,/:-])")
    private val MONEDA_LOCAL = Regex("^\\s*(?:cup|mn|pesos?)(?![\\p{L}])")
    private val MONEDA_DIVISA = Regex("^\\s*(?:usd|dolares|mlc|eur|euros?)(?![\\p{L}])")
    private val MEDIDA = Regex("^\\s*(?:kgs?|kilos?|g|grs?|gramos?|lbs?|libras?|ml|l|lts?|litros?|u|unidades|w|v|mah?|btu|km|gb)(?![\\p{L}])")
    /** Tras estas palabras, el primer número es del modelo («iphone 11 250 000 cup»). */
    private val ANTES_DE_MODELO = setOf("iphone", "galaxy", "note", "redmi", "poco", "samsung", "xiaomi", "honor", "tecno", "infinix",
        "pixel", "play", "ps", "switch", "modelo", "talla", "numero", "no", "pro", "max", "s", "a", "m", "f", "g")
    private val ANTES_DE_CONTEO = setOf("de", "x", "trae", "traen", "huevo", "huevos", "croquetas")

    /**
     * Miles separados con un espacio: «150 000 cup», «9 200 cup». Entre dos números sueltos el espacio
     * también separa cosas distintas («iphone 13 500 usd», «cartón de 30 900 cup»), así que solo se unen
     * si acaban en 000 o si llevan la moneda detrás y nada delante reclama el primer número.
     */
    private fun tramosConEspacios(texto: String): List<Tramo> = CON_ESPACIOS.findAll(texto).mapNotNull { m ->
        val resto = texto.substring(m.range.last + 1).take(12)
        if (MEDIDA.containsMatchIn(resto)) return@mapNotNull null
        var inicio = m.range.first
        var grupos = m.value.split(' ')
        val previas = texto.substring(0, inicio).trimEnd(' ').takeLast(24).split(' ', '\n')
        val previa = previas.last()
        val redondo = grupos.last() == "000"
        if (!redondo && previa.length in 1..2 && previa.all(Char::isDigit)) return@mapNotNull null
        // «a 150 000»: «a» es la preposición del precio; «galaxy a 15 90 000», la serie del modelo.
        val esModelo = previa in ANTES_DE_MODELO && (previa.length > 1 || previas.getOrNull(previas.size - 2) in ANTES_DE_MODELO)
        val trasCantidad = previa == "x" && previas.getOrNull(previas.size - 2).orEmpty().let { it in Cantidades.UNIDADES || it.lastOrNull()?.isDigit() == true }
        val esConteo = previa in ANTES_DE_CONTEO && !trasCantidad && !(redondo && grupos.size == 2)
        if (esModelo || esConteo) { inicio += grupos.first().length + 1; grupos = grupos.drop(1) }
        if (grupos.size < 2 || grupos.first().startsWith("0")) return@mapNotNull null
        val vale = grupos.last() == "000" || MONEDA_LOCAL.containsMatchIn(resto) ||
            (MONEDA_DIVISA.containsMatchIn(resto) && grupos.size == 2 && grupos.first() == "1")
        if (vale) Tramo(inicio, m.range.last + 1) else null
    }.toList()

    /** «iphone 11 250 000 cup», «12 500 000 cup»: tienen forma de teléfono y son un precio. */
    internal fun esPrecioConEspacios(texto: String, telefono: Tramo): Boolean = tramosConEspacios(texto).any {
        Cantidades.solapa(it, telefono) && (it.inicio > telefono.inicio || MONEDA_LOCAL.containsMatchIn(texto.substring(it.fin)))
    }

    /** El texto con esos miles juntos («150 000» → «150000»); para las búsquedas escritas. */
    fun unirMiles(texto: String): String =
        tramosConEspacios(texto).asReversed().fold(texto) { t, x -> t.replaceRange(x.inicio, x.fin, t.substring(x.inicio, x.fin).replace(" ", "")) }

    fun buscar(texto: String): List<NumeroDetectado> {
        val unidos = tramosConEspacios(texto)
        if (unidos.isEmpty()) return sueltos(texto)
        val conEspacios = unidos.map { t ->
            val bruto = texto.substring(t.inicio, t.fin)
            NumeroDetectado(bruto.replace(" ", "").toDouble(), t, bruto, false)
        }
        return (conEspacios + sueltos(texto).filter { n -> unidos.none { Cantidades.solapa(it, n.tramo) } }).sortedBy { it.tramo.inicio }
    }

    private fun sueltos(texto: String): List<NumeroDetectado> = patron.findAll(texto).mapNotNull { m ->
        val bruto = m.groupValues[1]
        val base = aNumero(bruto) ?: return@mapNotNull null
        val sufijo = m.groupValues[2]
        val decimaK = m.groupValues[3]
        val valor = when {
            sufijo.isEmpty() -> base
            decimaK.isNotEmpty() -> (base + decimaK.toInt() / 10.0) * 1000.0
            else -> base * 1000.0
        }
        NumeroDetectado(valor, Tramo(m.range.first, m.range.last + 1), m.value, sufijo.isNotEmpty())
    }.toList()

    /** '1.500' y '1,500' -> 1500 (tres cifras tras el separador = miles); '2,5' -> 2.5. */
    fun aNumero(bruto: String): Double? {
        val t = bruto.trim()
        if ('.' in t && ',' in t) {
            // El último separador es el decimal: 1.425,50 -> 1425.50; 1,425.50 -> 1425.50.
            val decimal = if (t.lastIndexOf(',') > t.lastIndexOf('.')) ',' else '.'
            val miles = if (decimal == ',') "." else ","
            return t.replace(miles, "").replace(decimal, '.').toDoubleOrNull()
        }
        if (MILES.matches(t)) return t.replace(".", "").replace(",", "").toDoubleOrNull()
        return t.replace(',', '.').toDoubleOrNull()
    }
}
