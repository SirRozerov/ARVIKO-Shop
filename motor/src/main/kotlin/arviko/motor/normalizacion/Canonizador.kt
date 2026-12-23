package arviko.motor.normalizacion

import arviko.motor.extraccion.Cantidades

/** Producto reconocido en un texto, con la posición (en tokens) donde empieza. */
data class ProductoDetectado(
    val canonico: String,
    val categoria: String,
    val indiceToken: Int,
    val tokensUsados: Int,
    /** El producto se vende por piezas (huevos): «x 30» es un número de unidades. */
    val contable: Boolean = false,
    /** Producto sin variante («arroz» en «arroz importado»). */
    val base: String = canonico,
    /** Variante reconocida («importado», «negro») o null. */
    val variante: String? = null,
    val esCombo: Boolean = false,
)

/**
 * Reconoce productos en texto ya normalizado. Prefiere la coincidencia más larga
 * («pechuga de pollo» antes que «pollo») y añade la variante que la sigue
 * («frijoles negros» -> «frijoles negro»), igual que `canonizar_producto` en Python.
 */
class Canonizador(
    val lexico: Lexico = Lexico.PREDETERMINADO,
    val corrector: Corrector = Corrector(lexico.vocabulario, protegidas = PALABRAS_PROTEGIDAS),
) {
    /** Tokens normalizados y corregidos. */
    fun tokensCorregidos(textoNormalizado: String): List<String> =
        Texto.tokens(textoNormalizado).map { corrector.corregir(it) }

    /** Todos los productos que aparecen, en orden y sin solaparse. */
    fun detectarTodos(textoNormalizado: String): List<ProductoDetectado> {
        val tokens = tokensCorregidos(textoNormalizado)
        val salida = mutableListOf<ProductoDetectado>()
        var i = 0
        var ultimaSecundaria: ProductoDetectado? = null
        while (i < tokens.size) {
            val encontrado = mejorDesde(tokens, i)
            if (encontrado == null) { i++; continue }
            if (esMencionSecundaria(tokens, encontrado, salida.lastOrNull()) || sigueASecundaria(tokens, encontrado, ultimaSecundaria))
                ultimaSecundaria = encontrado
            else salida += encontrado
            i += maxOf(1, encontrado.tokensUsados)
        }
        return sinMarcasDeOtroAparato(tokens, sinTelefonoDelAccesorio(tokens, salida))
    }

    /**
     * «Cargador iphone», «audifonos iphone 13»: el teléfono dice para cuál es el accesorio. Aquí ya no hay comas,
     * así que en una lista seguida («cargador, iphone 13, audifonos») se deja como artículo.
     */
    private fun sinTelefonoDelAccesorio(tokens: List<String>, l: List<ProductoDetectado>): List<ProductoDetectado> =
        l.filterIndexed { n, p ->
            val a = l.getOrNull(n - 1)
            if (a == null || p.base != "telefono" || a.base == "telefono" || a.categoria != "telefonia") return@filterIndexed true
            val fin = a.indiceToken + a.tokensUsados
            val enLista = l.getOrNull(n + 1)?.let { it.indiceToken - p.indiceToken <= 2 } == true
            enLista || p.indiceToken - fin > 1 || tokens.subList(fin, p.indiceToken).any { it != "original" && it != "originales" }
        }

    /**
     * «Lavadora samsung», «samsung smart tv», «aspiradora samsung»: la marca fabrica muchas cosas y aquí no
     * nombra un teléfono. Con su modelo («samsung a15») o sola, sí.
     */
    private fun sinMarcasDeOtroAparato(tokens: List<String>, l: List<ProductoDetectado>): List<ProductoDetectado> =
        l.filterIndexed { n, p ->
            val marca = tokens[p.indiceToken]
            if (p.base != "telefono" || p.tokensUsados != 1 || marca !in MARCAS_DE_VARIOS) return@filterIndexed true
            val sigue = tokens.getOrNull(p.indiceToken + 1)
            val trasSigue = tokens.getOrNull(p.indiceToken + 2)
            val conModelo = sigue != null && (sigue == "galaxy" || sigue == "note" || MODELO_TELEFONO.matches(sigue) &&
                !(sigue.all(Char::isDigit) && (trasSigue in Cantidades.UNIDADES || trasSigue in MONEDAS || trasSigue in setOf("pulg", "pulgadas", "pies"))))
            val anteriorPegado = l.getOrNull(n - 1)?.takeIf { it.base != "telefono" && it.categoria == "telefonia" && it.indiceToken + it.tokensUsados == p.indiceToken }
            // «cargador samsung a15»: el accesorio para ese modelo.
            if (conModelo && anteriorPegado == null) return@filterIndexed true
            fun unidos(desde: Int, hasta: Int) = hasta - desde in 0..2 &&
                tokens.subList(desde, hasta).none { t -> t.any(Char::isDigit) || t in SEPARAN_PRODUCTOS }
            val anterior = l.getOrNull(n - 1)?.takeIf { it.base != "telefono" }
            val siguiente = l.getOrNull(n + 1)?.takeIf { it.base != "telefono" }
            val deOtro = anterior != null && unidos(anterior.indiceToken + anterior.tokensUsados, p.indiceToken) ||
                siguiente != null && unidos(p.indiceToken + 1, siguiente.indiceToken) ||
                (maxOf(0, p.indiceToken - 3)..minOf(tokens.lastIndex, p.indiceToken + 2)).any { tokens[it] in OTROS_APARATOS }
            !deOtro
        }

    /**
     * Menciones que no son un producto en venta:
     * - «… sin sal», «sin gluten»: una característica negada.
     * - «salchicha de pollo», «hamburguesas de pollo»: el segundo producto describe al primero.
     * - «teléfono contacto», «llamar al teléfono», «teléfono 5XXXXXXX»: un medio de contacto.
     */
    private fun esMencionSecundaria(tokens: List<String>, p: ProductoDetectado, anterior: ProductoDetectado?): Boolean {
        val previo = tokens.getOrNull(p.indiceToken - 1)
        if (previo == "sin") return true
        // «casa en la colonia»: un barrio, no un perfume.
        if (p.base == "colonia" && (tokens.take(p.indiceToken).any { it in INMUEBLES } || previo == "la" && tokens.getOrNull(p.indiceToken - 2) == "en")) return true
        // «puerto usb para memoria», «lector de micro sd»: lo que admite un equipo, no lo que se vende.
        if ((p.base == "memoria usb" || p.base == "micro sd") &&
            tokens.subList(maxOf(0, p.indiceToken - 5), p.indiceToken).any { it in RANURAS }) return true
        // «te lo llevo»: el pronombre se escribe igual que la infusión una vez quitada la tilde.
        if (p.base == "te" && p.tokensUsados == 1 && !(
                (previo == null || previo in setOf("vendo", "hay", "tengo", "y", "de") || previo.any(Char::isDigit)) &&
                    tokens.getOrNull(p.indiceToken + 1).let { it == null || it.any(Char::isDigit) || it == "en" })) return true
        // «helado sabor chocolate», «sabores fresa y vainilla»: el sabor describe, no es otro producto.
        if (previo in setOf("sabor", "sabores", "olor", "aroma") && anterior != null) return true
        // «discos de laptop», «cargador para laptop»: el aparato describe al accesorio que va delante.
        if ((previo == "de" || previo == "para") && p.categoria == "telefonia" && p.indiceToken >= 2 &&
            tokens[p.indiceToken - 2].length >= 4 && tokens[p.indiceToken - 2].all { it.isLetter() } &&
            tokens[p.indiceToken - 2] !in setOf("venta", "ventas", "oferta", "ofertas", "precio", "precios", "modelo")) return true
        // «pollo de muslos»: la parte de un producto genérico no lo describe, ES el producto (muslo de pollo).
        if (previo == "de" && anterior != null && p.base.endsWith(" de ${anterior.base}")) return false
        // También con una palabra en medio: «sazón tropical de pollo».
        if (previo == "de" && anterior != null) {
            val hueco = p.indiceToken - 1 - (anterior.indiceToken + anterior.tokensUsados)
            if (hueco == 0) return true
            val enMedio = tokens[p.indiceToken - 2]
            // Una palabra o una cantidad pegada («salchicha de 10u de pollo»).
            if (hueco == 1 && (enMedio.none(Char::isDigit) && enMedio !in Cantidades.UNIDADES || CANTIDAD_PEGADA.matches(enMedio))) return true
            // «salchicha de 10 u de pollo»: entre los dos solo hay una cantidad.
            val tramo = tokens.subList(anterior.indiceToken + anterior.tokensUsados, p.indiceToken - 1)
            if (hueco in 2..4 && tramo.any { it.any(Char::isDigit) } &&
                tramo.all { it == "de" || it in Cantidades.UNIDADES || CANTIDAD_PEGADA.matches(it) }) return true
        }
        val palabra = tokens.getOrNull(p.indiceToken)
        if (p.base == "telefono" && palabra in setOf("telefono", "celular", "movil") && p.tokensUsados == 1) {
            val siguiente = tokens.getOrNull(p.indiceToken + 1)
            if (siguiente in TRAS_CONTACTO || (siguiente != null && siguiente.length >= 8 && siguiente.all(Char::isDigit))) return true
            if (previo in ANTES_CONTACTO) return true
            // «Teléfono» solo al final de una línea es una etiqueta («Teléfono:»); «celular» no.
            if (palabra == "telefono" && siguiente == null) return true
            // «Móvil» o «celular» solos en su línea: donde iba el número (que ya se quitó), no un teléfono en venta.
            if (tokens.size == 1) return true
        }
        return false
    }

    /**
     * «jamón de pollo ahumado y cerdo»: lo que se une con «y»/«o» a una mención secundaria
     * también la describe (como mucho dos palabras sin números entre ambas).
     */
    private fun sigueASecundaria(tokens: List<String>, p: ProductoDetectado, secundaria: ProductoDetectado?): Boolean {
        if (secundaria == null || tokens.getOrNull(p.indiceToken - 1) !in setOf("y", "o", "e")) return false
        val entre = tokens.subList(secundaria.indiceToken + secundaria.tokensUsados, p.indiceToken - 1)
        return entre.size <= 2 && entre.none { t -> t.any(Char::isDigit) }
    }

    /** El primer producto (el más largo en su posición) o null. */
    fun detectar(textoNormalizado: String): ProductoDetectado? = detectarTodos(textoNormalizado).firstOrNull()

    private fun mejorDesde(tokens: List<String>, i: Int): ProductoDetectado? {
        val maximo = minOf(lexico.maxTokensForma, tokens.size - i)
        for (n in maximo downTo 1) {
            val forma = tokens.subList(i, i + n).joinToString(" ")
            val entrada = lexico.buscarForma(forma) ?: memoriaConCapacidad(tokens, i, n) ?: continue
            var canonico = entrada.canonico
            var base = entrada.canonico
            var variante: String? = null
            var usados = n
            val siguiente = tokens.getOrNull(i + n)
            val trasSin = tokens.getOrNull(i + n + 1)
            if (siguiente != null && siguiente in entrada.variantes) {
                variante = singularVariante(siguiente)
                canonico = "$canonico $variante"
                usados++
            } else if (siguiente == "sin" && trasSin != null && trasSin.length >= 3 && trasSin.all { it.isLetter() } &&
                trasSin !in PALABRAS_NO_CARACTERISTICA) {
                // «champú sin sal», «leche sin lactosa», «cerveza sin alcohol»: un producto propio.
                variante = "sin $trasSin"
                canonico = "$canonico $variante"
                usados += 2
            } else {
                // La variante puede ir DETRÁS de la cantidad: «arroz 5 kg importado»,
                // «leche 1 kg en polvo». Solo se mira el token justo después de la cantidad.
                val trasCantidad = finDeCantidad(tokens, i + n)
                if (trasCantidad != null) {
                    val tras = varianteTrasCantidad(tokens, forma, entrada, trasCantidad)
                    if (tras != null) {
                        canonico = tras.canonico
                        base = tras.base
                        variante = tras.variante
                        usados = trasCantidad + tras.tokens - i
                    }
                }
            }
            return ProductoDetectado(canonico, entrada.categoria, i, usados, entrada.contable, base, variante)
        }
        return null
    }

    /** «memoria 32gb» al empezar la línea: una memoria USB. Más grandes o en medio, es la ficha de un equipo. */
    private fun memoriaConCapacidad(tokens: List<String>, i: Int, n: Int): EntradaLexico? {
        if (n != 1 || tokens[i] != "memoria" && tokens[i] != "memorias") return null
        if (tokens.take(i).any { it !in PALABRAS_PROTEGIDAS }) return null
        val resto = tokens.drop(i + 1).dropWhile { it == "de" }.take(3)
        val capacidad = resto.firstOrNull().orEmpty().let { if (it.all(Char::isDigit)) it + resto.getOrNull(1).orEmpty() else it }
        if (!CAPACIDAD_USB.matches(capacidad) || "ram" in resto || "interna" in resto) return null
        return lexico.buscarForma("memoria usb")
    }

    /**
     * Si en `desde` empieza una cantidad («5 kg», «1 lb», «1 2 kg» de «1/2 kg», «2 x 1 kg»),
     * devuelve la posición del primer token tras ella; si no, null.
     */
    private fun finDeCantidad(tokens: List<String>, desde: Int): Int? {
        var j = desde
        var numeros = 0
        while (j < tokens.size && j - desde < 5) {
            val t = tokens[j]
            when {
                t.first().isDigit() && t.all { it.isDigit() || it == '.' || it == ',' } -> numeros++
                t == "x" && numeros > 0 -> {}
                // «5kg», «1lb»: número y unidad en un solo token.
                NUMERO_CON_UNIDAD.matchEntire(t)?.let { it.groupValues[1] in Cantidades.UNIDADES } == true -> return j + 1
                t in Cantidades.UNIDADES && numeros > 0 -> return j + 1
                else -> return null
            }
            j++
        }
        return null
    }

    private data class VarianteTras(val canonico: String, val base: String, val variante: String?, val tokens: Int)

    /** Variante o forma más larga del mismo producto justo después de la cantidad. */
    private fun varianteTrasCantidad(tokens: List<String>, forma: String, entrada: EntradaLexico, j: Int): VarianteTras? {
        val t = tokens.getOrNull(j) ?: return null
        if (t in entrada.variantes) {
            val v = singularVariante(t)
            return VarianteTras("${entrada.canonico} $v", entrada.canonico, v, 1)
        }
        // «leche» + «en polvo» = «leche en polvo», que es otra entrada del léxico.
        for (k in minOf(lexico.maxTokensForma, tokens.size - j) downTo 1) {
            val larga = lexico.buscarForma("$forma ${tokens.subList(j, j + k).joinToString(" ")}") ?: continue
            if (larga.canonico != entrada.canonico) return VarianteTras(larga.canonico, larga.canonico, null, k)
        }
        return null
    }

    /** «negros», «negras», «negra» -> «negro»: una sola clave por variedad. */
    private fun singularVariante(v: String): String {
        val sinPlural = if (v.endsWith("s")) v.dropLast(1) else v
        return if (sinPlural.endsWith("a") && sinPlural != "prieta" && sinPlural != "blanca") sinPlural.dropLast(1) + "o" else sinPlural
    }

    companion object {
        /** Lo que sigue a «teléfono» cuando es un dato de contacto. */
        private val TRAS_CONTACTO = setOf("contacto", "contactos", "whatsapp", "wa", "llamar", "al", "o", "y", "fijo",
            "movil", "celular", "de", "para", "info", "informacion", "pv", "privado")
        private val ANTES_CONTACTO = setOf("llamar", "llame", "llama", "al", "mi", "su", "escribir", "escriba", "contacto", "por", "nuestro")
        /** «sin» seguido de esto no forma un nombre de producto («champú sin usar» es otra cosa). */
        private val PALABRAS_NO_CARACTERISTICA = setOf("usar", "uso", "abrir", "estrenar", "detalles", "problemas", "precio",
            "domicilio", "mensajeria", "envio", "caja", "garantia", "rayones", "cambio")
        /** Marcas que además de teléfonos fabrican electrodomésticos y accesorios. */
        val MARCAS_DE_VARIOS = setOf("samsung", "xiaomi", "motorola", "redmi")
        private val MODELO_TELEFONO = Regex("[a-z]{1,2}\\d{1,3}[a-z]?|\\d{1,2}[a-z]?")
        private val MONEDAS = setOf("cup", "mn", "pesos", "usd", "dolares", "mlc", "eur", "euros")
        private val SEPARAN_PRODUCTOS = setOf("y", "e", "o", "con", "mas", "incluye", "trae", "para", "tambien")
        /** Aparatos que el léxico no conoce y que se anuncian con esas marcas. */
        private val OTROS_APARATOS = setOf("aspiradora", "reloj", "relojes", "watch", "smartwatch", "band", "buds", "airdots", "impresora",
            "microondas", "microwave", "horno", "camara", "camaras", "proyector", "teclado", "mouse", "scooter", "patineta", "freezer",
            "congelador", "secadora", "soundbar", "barra", "robot", "balanza", "pulsera", "manilla", "plancha", "batidora", "purificador")
        private val INMUEBLES = setOf("casa", "casas", "apartamento", "apartamentos", "apto", "terreno", "cuarto", "habitacion", "renta",
            "rento", "alquilo", "alquiler", "permuto", "permuta", "reparto", "barrio")
        private val RANURAS = setOf("puerto", "puertos", "entrada", "entradas", "ranura", "ranuras", "lector", "lee", "soporta", "admite",
            "acepta", "reproduce", "para")
        private val CAPACIDAD_USB = Regex("(?:4|8|16|32|64)(?:gb|gigas?)")
        private val NUMERO_CON_UNIDAD = Regex("\\d+(?:[.,]\\d+)?(\\p{L}+)")
        private val CANTIDAD_PEGADA = Regex("\\d+(?:[.,]\\d+)?[a-z]{0,3}")

        /** Palabras frecuentes que el corrector no debe «arreglar» hacia un producto. */
        val PALABRAS_PROTEGIDAS: Set<String> = setOf(
            "vendo", "venta", "vende", "oferta", "ofertas", "precio", "precios", "disponible",
            "disponibles", "quedan", "queda", "tengo", "tenemos", "nuevo", "nueva", "nuevos", "privado",
            "interesados", "escribir", "whatsapp", "telegram", "grupo", "entrega", "domicilio",
            "mensajeria", "calidad", "barato", "barata", "baratos", "importado", "importada",
            "paquete", "paquetes", "carton", "bolsa", "bolsas", "litro", "litros", "libra", "libras",
            "kilo", "kilos", "gramos", "unidad", "unidades", "docena", "pesos", "divisa", "dolares",
            "euros", "agotado", "agotada", "vendido", "vendida", "reservado", "reservada", "llamar",
            "manana", "pasado", "semana", "tienda", "existencia", "polvo", "liquido", "entero", "entera",
            // Palabras funcionales frecuentes que quedan a un error de algún producto.
            "hasta", "desde", "entre", "sobre", "donde", "cuando", "porque", "tambien", "todos", "todas", "pocos",
            "pocas", "buena", "bueno", "buenas", "cambio", "precio", "bateria", "cargo", "carga", "pasta", "costo",
            "cuesta", "champ", "ahora", "llega", "llegan", "mañana", "quiero", "busco", "compro", "cambiar", "regalo",
            // Quedan a un error de productos del léxico ampliado («calle» → «cable», «ventas» → «vendas»).
            "calle", "calles", "ventas", "table", "tablas", "juego", "juegos", "cables", "papeles", "vende", "venden",
            "pilar", "panes", "tienes", "tiene", "salsas", "media", "medio", "cajas", "pintar", "tenia", "talle",
            "huecos", "hueco", "hielo", "tintas", "tinta",
            // Falsas correcciones vistas con datos reales de la 0.18 (5 dic 2026): «colgador» → cargador, «cansado» → candado.
            "colgador", "colgadores", "motor", "motores", "cansado", "cansada", "cansados", "cansadas",
            // Quedan a un error de «sazón», «caldo» o «contramuslo».
            "salon", "salones", "razon", "calor", "calvo", "calzo", "hueso", "huesos", "huesitos",
            // Correcciones erróneas vistas en datos reales (0.10): «talla»→toalla, «gasolina»→gallina…
            "talla", "tallas", "motorina", "motorinas", "diarias", "conector", "conectores", "gotas", "bolsita", "bolsitas",
            "blanco", "blancos", "medidas", "medida", "medios", "mediano", "medianos", "mediana", "medianas", "gasolina",
            "placenta", "puerto", "puertos", "poder", "matanzas", "plata", "gasas", "gasa", "marta", "micas", "mica", "mundo", "condimentado", "condimentada", "condimentados",
        )
    }
}
