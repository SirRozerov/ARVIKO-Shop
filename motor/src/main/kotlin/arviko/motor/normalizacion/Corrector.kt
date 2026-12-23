package arviko.motor.normalizacion

import kotlin.math.min

/**
 * Corrector ortográfico tolerante y conservador.
 *
 * 1. Primero aplica abreviaturas y errores frecuentes explícitos (como `CORRECCIONES`
 *    en Python, pero sin la entrada errónea «esparrago -> espagueti»).
 * 2. Después, para palabras desconocidas, busca en el vocabulario la más cercana por
 *    distancia de Damerau-Levenshtein con un umbral que crece con la longitud.
 *    Palabras de 4 letras o menos nunca se corrigen por distancia: «sal», «pan» o
 *    «ron» están a un error de demasiadas cosas.
 * 3. Exige que la primera letra coincida y no adivina si hay empate.
 */
class Corrector(
    private val vocabulario: Set<String>,
    private val explicitas: Map<String, String> = CORRECCIONES_EXPLICITAS,
    /** Palabras que nunca se corrigen (relleno, unidades, monedas). */
    private val protegidas: Set<String> = emptySet(),
) {
    // Concurrente: la lectura de varios grupos analiza anuncios en varios hilos a la vez.
    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun corregir(palabra: String): String {
        explicitas[palabra]?.let { return it }
        if (palabra in vocabulario || palabra in protegidas) return palabra
        // Letras repetidas al teclear («cafee», «arrozz»): si sin ellas es una palabra conocida, vale.
        // «rr», «ll» y «cc» se respetan (son de la lengua).
        val sinRepetir = palabra.replace(LETRAS_REPETIDAS) { m -> if (m.value[0] in "rlc") m.value.take(2) else m.value.take(1) }
        if (sinRepetir != palabra && sinRepetir in vocabulario) return sinRepetir
        if (palabra.length <= 4 || palabra.any { it.isDigit() }) return palabra
        return cache.getOrPut(palabra) { masCercana(palabra) ?: palabra }
    }

    private fun masCercana(palabra: String): String? {
        val umbral = umbralPara(palabra.length)
        var mejor: String? = null
        var mejorDistancia = Int.MAX_VALUE
        var empate = false
        for (candidata in vocabulario) {
            if (kotlin.math.abs(candidata.length - palabra.length) > umbral) continue
            // Candidatas de 4 letras o menos tampoco: «juego» no debe convertirse en «jugo».
            if (candidata.length <= 4) continue
            // Los errores de tecleo casi nunca afectan a la primera letra; exigirla evita
            // falsos positivos como «hasta» -> «pasta».
            if (candidata[0] != palabra[0]) continue
            val d = damerauLevenshtein(palabra, candidata, umbral)
            if (d < mejorDistancia) {
                mejorDistancia = d; mejor = candidata; empate = false
            } else if (d == mejorDistancia) {
                empate = true
            }
        }
        // Si dos palabras quedan a la misma distancia no se adivina.
        return if (mejorDistancia <= umbral && !empate) mejor else null
    }

    companion object {
        private val LETRAS_REPETIDAS = Regex("([a-z])\\1+")
        fun umbralPara(longitud: Int): Int = when {
            longitud <= 4 -> 0
            longitud <= 7 -> 1
            else -> 2
        }

        /** Distancia de Damerau-Levenshtein (transposiciones adyacentes) con corte temprano. */
        fun damerauLevenshtein(a: String, b: String, limite: Int = Int.MAX_VALUE): Int {
            val n = a.length; val m = b.length
            if (n == 0) return m
            if (m == 0) return n
            var anterior2 = IntArray(m + 1)
            var anterior = IntArray(m + 1) { it }
            var actual = IntArray(m + 1)
            for (i in 1..n) {
                actual[0] = i
                var minimoFila = actual[0]
                for (j in 1..m) {
                    val coste = if (a[i - 1] == b[j - 1]) 0 else 1
                    var v = min(min(anterior[j] + 1, actual[j - 1] + 1), anterior[j - 1] + coste)
                    if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                        v = min(v, anterior2[j - 2] + 1)
                    }
                    actual[j] = v
                    if (v < minimoFila) minimoFila = v
                }
                if (minimoFila > limite) return limite + 1
                val t = anterior2; anterior2 = anterior; anterior = actual; actual = t
            }
            return anterior[m]
        }

        /** Errores y abreviaturas observados en los grupos (origen: normalizar.py). */
        val CORRECCIONES_EXPLICITAS: Map<String, String> = mapOf(
            "pehcuga" to "pechuga", "pechgu" to "pechuga", "pechu" to "pechuga",
            "polllo" to "pollo", "poyo" to "pollo", "polio" to "pollo",
            "arro" to "arroz", "arrroz" to "arroz", "aroz" to "arroz",
            "asite" to "aceite", "aseite" to "aceite", "acetie" to "aceite", "aseit" to "aceite",
            "deterg" to "detergente", "detergen" to "detergente", "detergnete" to "detergente",
            "telf" to "telefono", "telef" to "telefono", "cel" to "celular", "celu" to "celular",
            "jbn" to "jabon", "asucar" to "azucar", "asúcar" to "azucar",
            "huebo" to "huevos", "huebos" to "huevos", "uevos" to "huevos",
            "lece" to "leche", "harin" to "harina", "frijoless" to "frijoles",
            "spaguetti" to "espagueti", "espaguetti" to "espagueti",
            "refri" to "refrigerador", "mause" to "mouse", "maus" to "mouse",
            // «fondos perdidos» no son «perritos» (salchichas): datos reales, 7 dic 2026.
            "perdidos" to "perdidos", "perdido" to "perdido", "perdida" to "perdida", "perdidas" to "perdidas",
        )
    }
}
