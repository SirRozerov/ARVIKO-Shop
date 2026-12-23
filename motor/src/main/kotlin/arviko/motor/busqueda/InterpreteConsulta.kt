package arviko.motor.busqueda

import arviko.motor.extraccion.Cantidades
import arviko.motor.extraccion.ExtractorOfertas
import arviko.motor.extraccion.Fechas
import arviko.motor.extraccion.Numeros
import arviko.motor.modelo.Moneda
import arviko.motor.normalizacion.Canonizador
import arviko.motor.normalizacion.ProductoDetectado
import arviko.motor.normalizacion.Texto
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * Interpreta consultas en lenguaje natural («arroz hasta 3000 cup», «pollo más barato
 * por kilo», «aceite de esta semana sin soya»). Subconjunto de `buscar.py` pensado
 * para la barra de búsqueda de la app: lo dudoso va a `dudas`, no a los filtros.
 */
class InterpreteConsulta(
    private val canonizador: Canonizador = Canonizador(),
    private val hoy: () -> LocalDate = { arviko.motor.modelo.DiaCuba.hoy() },
) {
    private val monedas = mapOf("cup" to Moneda.CUP, "mn" to Moneda.CUP, "pesos" to Moneda.CUP, "usd" to Moneda.USD,
        "dolares" to Moneda.USD, "divisa" to Moneda.USD, "mlc" to Moneda.MLC, "eur" to Moneda.EUR, "euros" to Moneda.EUR)
    private val num = Numeros.NUMERO
    private val mon = "(?:\\s*(cup|mn|pesos|usd|dolares|divisa|mlc|eur|euros))?"
    private val rango = Regex("\\bentre\\s+($num)\\s*(k|mil)?$mon\\s+y\\s+($num)\\s*(k|mil)?$mon")
    private val maximo = Regex("\\b(?:hasta|maximo|menos de|no mas de|por debajo de)\\s+($num)\\s*(k|mil)?$mon(?!\\s*(?:/|de\\s+\\p{L}+\\b))")
    private val minimo = Regex("\\b(?:desde|minimo|mas de|por encima de|a partir de)\\s+($num)\\s*(k|mil)?$mon")
    private val excluir = Regex("\\b(?:sin|excepto|salvo|menos|que no sea)\\s+([a-zñ]{3,})")
    private val limite = Regex("\\b(?:top|dame|muestrame|solo)\\s+(\\d{1,2})\\b(?!\\s*(?:kg|kilos?|lb|libras?|l|litros?|unidades?))")
    private val noExcluibles = setOf("precio", "moneda", "filtro", "filtros", "fecha", "limite", "cantidad", "disponibles", "disponible")

    fun interpretar(texto: String): Consulta {
        val t = Numeros.unirMiles(Texto.normalizar(texto).replace('\n', ' '))
        val dudas = mutableListOf<String>()

        val monedaGlobal = monedas.entries.firstOrNull { Regex("\\b${it.key}\\b").containsMatchIn(t) }?.value
        var precioMin: Double? = null
        var precioMax: Double? = null
        var moneda: Moneda? = monedaGlobal
        val usados = mutableListOf<IntRange>()

        rango.find(t)?.let { m ->
            usados += m.range
            val a = valor(m.groupValues[1], m.groupValues[2]); val b = valor(m.groupValues[4], m.groupValues[5])
            val ma = m.groupValues[3].ifEmpty { null }?.let(monedas::get); val mb = m.groupValues[6].ifEmpty { null }?.let(monedas::get)
            when {
                ma != null && mb != null && ma != mb -> dudas += "monedas_distintas_en_el_rango"
                a != null && b != null && a > b -> dudas += "rango_invertido"
                else -> { precioMin = a; precioMax = b; moneda = ma ?: mb ?: monedaGlobal }
            }
        } ?: run {
            maximo.find(t)?.let { m ->
                usados += m.range
                precioMax = valor(m.groupValues[1], m.groupValues[2])
                m.groupValues[3].ifEmpty { null }?.let { moneda = monedas[it] }
            }
            minimo.find(t)?.let { m ->
                usados += m.range
                precioMin = valor(m.groupValues[1], m.groupValues[2])
                m.groupValues[3].ifEmpty { null }?.let { moneda = monedas[it] }
            }
        }
        // «pollo hasta 900» sin moneda: en los grupos casi todo va en CUP, así que se supone CUP
        // (antes el tope se descartaba y salían precios mayores). Prueba de calidad, 4 dic 2026.
        if ((precioMin != null || precioMax != null) && moneda == null) {
            dudas += "moneda_supuesta_cup"
            moneda = Moneda.CUP
        }

        val orden = when {
            Regex("\\bpor (?:kilo|kg|libra|lb|litro|unidad)\\b|precio unitario").containsMatchIn(t) -> Orden.PRECIO_UNITARIO
            Regex("\\bmas recientes?\\b|\\bpor fecha\\b|\\bultimas?\\b").containsMatchIn(t) -> Orden.FECHA
            Regex("\\bmas car[oa]s?\\b").containsMatchIn(t) -> Orden.PRECIO_DESC
            else -> Orden.PRECIO
        }

        val (desde, hasta) = rangoFechas(t)
        val ocultarMedicamentos = SIN_MEDICAMENTOS.containsMatchIn(t)
        // «leche sin lactosa», «champú sin sal»: pegado al producto es lo que se pide, no lo que se quita.
        val caracteristicas = excluir.findAll(t).filter { m ->
            m.value.startsWith("sin ") && m.groupValues[1] in CARACTERISTICAS && t.substring(0, m.range.first).let { antes ->
                canonizador.detectarTodos(antes).lastOrNull()?.let { it.indiceToken + it.tokensUsados == Texto.tokens(antes).size } == true
            }
        }.map { it.groupValues[1] }.toSet()
        val excluidos = excluir.findAll(t).map { it.groupValues[1] }.filter { it !in caracteristicas }.filter { it !in noExcluibles && it !in PALABRAS_MEDICAMENTOS }
            .map { canonizador.corrector.corregir(it) }.distinct().toList()

        // El producto se busca en el texto sin las exclusiones («arroz sin frijoles»).
        // Mismo largo que [t]: los tramos de precio ya usados se midieron sobre él.
        val sinExclusiones = excluir.replace(t) { " ".repeat(it.value.length) }
        // Una sola palabra que es un producto del léxico («teléfono») se toma tal cual: en una búsqueda
        // no es la etiqueta de contacto de un anuncio.
        val enConsulta = canonizador.detectarTodos(sinExclusiones)
        // «batería de moto», «tanque de agua»: se busca la batería o el tanque, por palabras.
        val pideOtraCosa = enConsulta.firstOrNull()?.let { nombraOtraCosa(Texto.tokens(sinExclusiones), it.indiceToken) } == true
        val detectado = if (pideOtraCosa) null else enConsulta.firstOrNull()
        val exacto = if (detectado == null && !pideOtraCosa) canonizador.lexico.buscarForma(sinExclusiones.trim())?.canonico else null
        // «iphone», «redmi note 12»: una marca no es «cualquier teléfono» (antes «iphone» traía Redmi).
        // Solo la marca → búsqueda por palabras (también «televisor samsung»); «celular samsung» → teléfonos de esa marca.
        val marcas = if ((detectado?.base ?: exacto) == "telefono") Texto.tokens(sinExclusiones).filter { it in MARCAS_TELEFONO } else emptyList()
        // «moto g» o «motorola» sueltos traerían también «motos»: se quedan en teléfonos, buscando «moto…».
        val motorola = marcas.isNotEmpty() && marcas.all { it == "moto" || it == "motorola" }
        val soloMarca = marcas.isNotEmpty() && !motorola && Texto.tokens(sinExclusiones).none { it in GENERICOS_TELEFONO }
        val producto = if (soloMarca) null else detectado?.canonico ?: exacto
        val terminos = when {
            producto == null -> terminosLibres(sinExclusiones, usados)
            motorola -> listOf("moto")
            marcas.isNotEmpty() -> terminosLibres(sinExclusiones, usados).filter { it !in GENERICOS_TELEFONO }
            detectado == null -> emptyList()
            else -> palabrasDeMas(Texto.tokens(sinExclusiones), enConsulta) + caracteristicas.map { "sin $it" }
        }
        // «dólares», «compro usd», «euros»: se busca la divisa como producto, no como moneda del precio.
        val buscaDivisas = producto == null && terminos.none { it in CATEGORIAS && CATEGORIAS[it] != "divisas" } &&
            Regex("\\b(?:dolar(?:es)?|usd|fulas?|euros?|mlc|divisas?|zelle)\\b").containsMatchIn(t) &&
            !Regex("\\b(?:hasta|desde|entre|menos de|mas de)\\s+\\d").containsMatchIn(t)
        val categoria = if (buscaDivisas) "divisas" else if (producto == null) CATEGORIAS[terminos.firstOrNull()] else null
        // «dólares» busca solo dólares; «divisas» busca todas.
        val divisaPedida = if (!buscaDivisas) null else when {
            Regex("\\b(?:dolar(?:es)?|usd|fulas?)\\b").containsMatchIn(t) -> "dolar (usd)"
            Regex("\\b(?:euros?|eur)\\b").containsMatchIn(t) -> "euro"
            Regex("\\bmlc\\b").containsMatchIn(t) -> "mlc"
            Regex("\\bzelle\\b").containsMatchIn(t) -> "zelle"
            else -> null
        }

        return Consulta(
            texto = texto,
            producto = producto ?: divisaPedida,
            terminos = if (categoria != null) emptyList() else terminos,
            categoria = categoria,
            moneda = if (buscaDivisas) null else moneda,
            precioMin = precioMin,
            precioMax = precioMax,
            desde = desde,
            hasta = hasta,
            excluir = excluidos,
            orden = orden,
            limite = limite.find(t)?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..50 },
            ocultarMedicamentos = ocultarMedicamentos,
            incluirCompras = Regex("\\b(?:quien compra|quienes compran|compradores|incluso compras|tambien compras|compras)\\b").containsMatchIn(t),
            incluirNoDisponibles = Regex("\\bincluso agotad|\\btambien agotad|\\bincluye agotad").containsMatchIn(t),
            dudas = dudas,
        )
    }

    private fun valor(bruto: String, multiplicador: String): Double? =
        Numeros.aNumero(bruto)?.let { if (multiplicador.isNotEmpty()) it * 1000 else it }

    private fun rangoFechas(t: String): Pair<LocalDate?, LocalDate?> {
        val ref = hoy()
        return when {
            Regex("\\bhoy\\b").containsMatchIn(t) -> ref to ref
            Regex("\\bayer\\b").containsMatchIn(t) -> ref.minusDays(1) to ref.minusDays(1)
            Regex("\\besta semana\\b").containsMatchIn(t) -> ref.with(DayOfWeek.MONDAY) to ref
            Regex("\\bultimos? (\\d{1,2}) dias\\b").containsMatchIn(t) -> {
                val n = Regex("\\bultimos? (\\d{1,2}) dias\\b").find(t)!!.groupValues[1].toLong()
                ref.minusDays(n - 1) to ref
            }
            Regex("\\beste mes\\b").containsMatchIn(t) -> ref.withDayOfMonth(1) to ref
            else -> {
                // «hasta el 5/12» o «desde el 1 de diciembre»
                val desde = Regex("\\bdesde el\\s+(.{3,20})").find(t)?.let { Fechas.buscar(it.groupValues[1], ref).firstOrNull()?.fecha }
                val hasta = Regex("\\bhasta el\\s+(.{1,20})").find(t)?.let { Fechas.buscar("hasta el " + it.groupValues[1], ref).firstOrNull()?.fecha }
                desde to hasta
            }
        }
    }

    /** «iphone 13», «redmi note 12»: el número que sigue a la marca o a su serie es parte de lo que se busca. */
    private fun esNumeroDeModelo(tokens: List<String>, i: Int): Boolean {
        val n = tokens[i]
        if (n.length > 2 || !n.all(Char::isDigit)) return false
        val siguiente = tokens.getOrNull(i + 1)
        return tokens.getOrNull(i - 1).let { it in MARCAS_TELEFONO || it in SERIES } && siguiente !in monedas && siguiente !in Cantidades.UNIDADES && siguiente != "gb"
    }

    /** Lo que va delante del producto unido con «de» o «para» es lo que se busca, salvo un envase («paquete de pollo»). */
    private fun nombraOtraCosa(tokens: List<String>, producto: Int): Boolean {
        val antes = tokens.take(producto).dropLastWhile { it in ARTICULOS }
        val pegada = antes.lastOrNull() ?: return false
        if (pegada in ExtractorOfertas.PIEZAS || pegada in ExtractorOfertas.ACCESORIOS) return true
        if (pegada !in setOf("de", "del", "para")) return false
        val nucleo = antes.dropLast(1).lastOrNull() ?: return false
        return nucleo.length > 2 && nucleo.none(Char::isDigit) && nucleo !in ENVASES && !sobra(nucleo)
    }

    /** Palabras de la consulta que no son el producto pero lo precisan: «cargador iphone», «queso gouda». */
    private fun palabrasDeMas(tokens: List<String>, detectados: List<ProductoDetectado>): List<String> = tokens.filterIndexed { i, w ->
        val delProducto = detectados.any { i in it.indiceToken until it.indiceToken + it.tokensUsados }
        if (delProducto) w in MARCAS_TELEFONO && i != detectados.first().indiceToken
        else esNumeroDeModelo(tokens, i) || (w.length > 2 && w !in ENVASES && !sobra(w) && (w.none(Char::isDigit) || MODELO.matches(w)))
    }.map { canonizador.corrector.corregir(it) }.distinct()

    /** Lo que se escribió para buscar, sin palabras vacías, filtros, precios ni lo excluido: es lo que se señala en el anuncio. */
    fun palabrasBuscadas(texto: String): List<String> {
        val t = Numeros.unirMiles(Texto.normalizar(texto).replace('\n', ' '))
        val caracteristica = Regex("\\bsin (?:${CARACTERISTICAS.joinToString("|")})\\b")
        val pedidas = caracteristica.findAll(t).map { it.value }.toList()
        var limpio = caracteristica.replace(t, " ")
        for (r in listOf(rango, maximo, minimo, excluir, limite)) limpio = r.replace(limpio, " ")
        val tokens = Texto.tokens(limpio)
        return (tokens.filterIndexed { i, w -> esNumeroDeModelo(tokens, i) || !sobra(w) && w !in ENVASES && w !in PALABRAS_MENORES &&
            (w.none(Char::isDigit) && w.length > 1 || MODELO.matches(w)) } + pedidas).distinct()
    }

    private fun sobra(w: String): Boolean = w in VACIAS || w in SIN_PESO || w in monedas || w in noExcluibles || w in PALABRAS_MEDICAMENTOS ||
        w in ExtractorOfertas.RELLENO || w in Cantidades.UNIDADES

    private fun terminosLibres(t: String, usados: List<IntRange>): List<String> {
        var limpio = t
        for (r in usados.sortedByDescending { it.first }) limpio = limpio.replaceRange(r, " ")
        val tokens = Texto.tokens(limpio)
        return tokens
            // «ps4», «a15», «s23»: modelos con letras y números también se buscan (prueba de la 0.18.1).
            .filterIndexed { i, it -> esNumeroDeModelo(tokens, i) ||
                it !in VACIAS && (it.none(Char::isDigit) || MODELO.matches(it)) && (it.length > 2 || it in CORTAS) && it !in monedas }
            .map { canonizador.corrector.corregir(it) }
    }

    companion object {
        private val MODELO = Regex("[a-z]{1,3}\\d{1,4}[a-z]?")
        private val CORTAS = setOf("pc")
        private val PALABRAS_MENORES = setOf("de", "la", "el", "un", "una", "en", "a", "al", "y", "o", "e", "mi", "su", "se", "lo", "es", "no", "si")
        private val SERIES = setOf("note", "pro", "plus", "mini", "max", "ultra", "play", "ps", "poco", "spark", "hot", "camon")
        private val ARTICULOS = setOf("la", "el", "los", "las", "un", "una", "mi", "su")
        private val CARACTERISTICAS = setOf("lactosa", "sal", "azucar", "gluten", "alcohol", "gas", "hueso", "huesos", "piel", "grasa",
            "cafeina", "sulfato", "sulfatos", "parabenos", "semilla", "semillas", "olor", "espinas")
        private val ENVASES = setOf("paquete", "paquetes", "pqt", "caja", "cajas", "saco", "sacos", "bolsa", "bolsas", "jaba", "jabas", "java",
            "javas", "jabita", "fardo", "fardos", "paca", "pacas", "bandeja", "bandejas", "carton", "cartones", "fili", "filis", "file", "files",
            "mazo", "mazos", "bulto", "bultos", "porron", "porrones", "tubo", "tubos", "blister", "cubeta", "cubetas", "par", "pares", "juego")
        /** Palabras de una consulta que no describen el producto (solo se descartan cuando ya hay producto). */
        private val SIN_PESO = setOf("vende", "venden", "vendo", "comprar", "compro", "busco", "tienen", "alguien", "mejor", "mejores",
            "economico", "economica", "economicos", "baratas", "cara", "caras", "maximo", "minimo", "menos", "debajo", "encima", "partir", "costo",
            "bueno", "buena", "buenos", "buenas", "muy", "bien", "como", "algo", "tipo", "marca", "ahora", "todo", "toda", "todos", "todas",
            "cerca", "agotado", "agotada", "agotadas", "incluye", "sin", "excepto", "salvo", "unitario", "ultima", "ultimas", "ultimo", "dia",
            "enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "setiembre", "octubre", "noviembre",
            "diciembre", "lunes", "martes", "miercoles", "jueves", "viernes", "sabado", "domingo", "vs", "contra", "oculta", "ocultar", "ocultando")
        private val MARCAS_TELEFONO = setOf("iphone", "samsung", "galaxy", "xiaomi", "redmi", "poco", "motorola", "moto",
            "huawei", "honor", "tecno", "infinix", "oppo", "vivo", "realme", "nokia", "zte", "alcatel", "itel", "pixel", "oneplus")
        private val GENERICOS_TELEFONO = setOf("telefono", "telefonos", "celular", "celulares", "movil", "moviles", "cel")
        private val PALABRAS_MEDICAMENTOS = setOf("medicamentos", "medicamento", "medicinas", "medicina", "farmacia", "farmacias")
        private val SIN_MEDICAMENTOS = Regex("\\b(?:sin|excepto|salvo|menos|oculta|ocultar|ocultando)\\s+(?:los\\s+|las\\s+)?(?:medicamentos?|medicinas?|farmacias?)\\b")
        private val VACIAS = setOf("quien", "compra", "compran", "compras", "compradores", "quienes", "busca", "buscar", "buscame", "quiero", "necesito", "hay", "donde", "que", "ofertas", "oferta",
            "precio", "precios", "barato", "barata", "baratos", "mas", "por", "kilo", "libra", "litro", "unidad", "hoy", "ayer",
            "esta", "semana", "este", "mes", "ultimos", "dias", "hasta", "desde", "entre", "los", "las", "del", "con", "para",
            "compara", "comparar", "ordena", "dame", "muestrame", "top", "solo", "caro", "caros", "reciente", "recientes",
            "fecha", "disponible", "disponibles", "incluso", "agotados", "tambien")
        private val CATEGORIAS = mapOf("telefonos" to "telefonia", "celulares" to "telefonia", "comida" to "alimentos",
            "alimentos" to "alimentos", "limpieza" to "limpieza", "aseo" to "aseo_personal", "bebidas" to "bebidas",
            "electrodomesticos" to "electrodomesticos", "ferreteria" to "ferreteria",
            "divisas" to "divisas", "dolares" to "divisas", "dolar" to "divisas", "usd" to "divisas", "euros" to "divisas",
            "medicamentos" to "medicamentos", "medicamento" to "medicamentos", "medicinas" to "medicamentos", "farmacia" to "medicamentos")
    }
}
