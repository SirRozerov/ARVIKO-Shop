package arviko.motor.extraccion

import arviko.motor.modelo.Confianza
import arviko.motor.modelo.Moneda
import arviko.motor.modelo.Precio
import arviko.motor.modelo.Tramo

/** Resultado del análisis de precio de un segmento. */
data class AnalisisPrecio(val precio: Precio?, val avisos: List<String>)

/**
 * Elige el precio de un segmento entre los números que no son cantidad, teléfono,
 * fecha, hora, año, porcentaje ni especificación técnica.
 *
 * Diferencias deliberadas con `extraer.py`:
 * - No se descartan precios entre 1900 y 2100 («pollo 2000 cup» tiene precio). Solo se
 *   ignora un año cuando el contexto lo indica («modelo 2020», «del 2019», «año 2018»).
 * - El número de un envase («cartón de 30») queda ocupado y no puede ser precio.
 * - Todas las posiciones se calculan sobre el mismo texto normalizado.
 */
object Precios {
    private val MONEDAS = mapOf(
        "cup" to Moneda.CUP, "mn" to Moneda.CUP, "peso" to Moneda.CUP, "pesos" to Moneda.CUP,
        "usd" to Moneda.USD, "dolar" to Moneda.USD, "dolares" to Moneda.USD, "divisa" to Moneda.USD,
        "divisas" to Moneda.USD, "mlc" to Moneda.MLC, "eur" to Moneda.EUR, "euro" to Moneda.EUR,
        "euros" to Moneda.EUR, "€" to Moneda.EUR,
        // Pago por Zelle: dólares.
        "zelle" to Moneda.USD,
    )
    private val alternativaMonedas = MONEDAS.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private val patronMoneda = Regex("(?<![\\p{L}])($alternativaMonedas)(?![\\p{L}])")

    // Tramos que nunca son precio.
    private val patronTelefono = Regex(
        "(?:\\+?53[\\s-]?)?(?<!\\d)(?:5\\d{7}|\\d{4}[\\s-]\\d{4}|(?<!\\p{L})\\d{2}[\\s-]\\d{3}[\\s-]\\d{3}|\\d{3}[\\s-]\\d{2}[\\s-]\\d{3})(?!\\d)" +
            "|(?<!\\d)\\d{8,}(?!\\d)" +
            // «54 890616», «5 3890616»: el móvil partido en dos (datos reales, 7 dic 2026).
            "|(?<![\\d.,])5\\d[\\s-]\\d{6}(?![\\d.,])|(?<![\\d.,])5[\\s-]\\d{7}(?![\\d.,])"
    )
    private val patronFecha = Regex("(?<!\\d)\\d{1,2}/\\d{1,2}(?:/\\d{2,4})?(?!\\d)|(?<!\\d)\\d{4}-\\d{2}-\\d{2}(?!\\d)")
    private val patronHora = Regex("(?<!\\d)\\d{1,2}:\\d{2}(?!\\d)|(?<![\\p{L}\\d.,])\\d{1,2}\\s*(?:am|pm|hrs?|horas?)(?![\\p{L}])")
    private val patronAnio = Regex("\\b(?:modelo|del|ano|anio|version|desde el|en el)\\s+(?:19|20)\\d{2}\\b")
    private val patronPorcentaje = Regex("(?<![\\d.,])\\d+(?:[.,]\\d+)?\\s*%")
    private val patronEspecificacion = Regex(
        "(?<![\\p{L}\\d.,])\\d+(?:[.,]\\d+)?\\s*(?:gb|tb|mb|mah|ma|ah|wh|kwh?|kva|awg|hz|w|v|hp|mp|pulgadas|pulg|cm|mm|mts|metros|km|kms|pies|btu|toneladas?|amp|amperes|mg|mcg|dosis|tabletas?|tab|capsulas?|pcs|piezas)(?![\\p{L}])" +
            // «8/256» es una ficha; «900 / 500g 480» son dos presentaciones.
            "|(?<![\\p{L}\\d.,])\\d+\\s*/\\s*\\d+(?!\\d)\\s*(?:gb)?(?![\\p{L}])(?!\\s*(?:kgs?|kilos?|g|grs?|gramos|lbs?|libras?|ml|l|lts?|litros?)(?![\\p{L}]))"
    )
    /** «de 10 a 11 muslos», «entre 9 y 10»: un recuento aproximado, no un precio. */
    private val patronRango = Regex("\\b(?:de|entre)\\s+\\d{1,2}\\s+(?:a|y)\\s+\\d{1,2}(?![\\d.,])")
    /** «i5-1335u», «i7 12700h», «ryzen 5 5600x»: modelo de procesador; «pantalla 14»: medida. En «cargador iphone 20 usd» el 20 es el precio. */
    private val patronModelo = Regex("\\b(?:i[3579]|ryzen\\s*\\d)[\\s-]*\\d{3,5}[a-z]{0,2}\\b|\\b(?:iphone|galaxy\\s*[asmz]|redmi(?:\\s*note)?|note|poco\\s*[xfm])\\s*\\d{1,2}\\b(?!\\s*(?:usd|dolares|cup|mn|pesos|mlc|eur|euros?)\\b)|\\b(?:pantalla|display|monitor)\\s*(?:de\\s*)?\\d{1,2}(?:[.,]\\d)?\\b")
    /** «Windows 11», «Android 13», «Bluetooth 5.3», «USB 3.2», «Wi-Fi 6», «HDMI 2.1», «2x USB»: versiones y recuentos de ficha técnica. */
    private val patronVersion = Regex("\\b(?:windows|android|ios|bluetooth|usb|wi-?fi|hdmi|gen|ddr|lte|version|thunderbolt|displayport|rj)\\s*-?\\d+(?:[.,]\\d+)?\\b|(?<![\\p{L}\\d])\\d{1,2}x(?![\\p{L}\\d])")
    /** «a partir de 5 lb menos x 100 pesos»: un descuento o recargo, no el precio (datos reales, 7 dic 2026). */
    private val patronMenos = Regex("\\bmenos\\s+(?:de\\s+|x\\s+|por\\s+)?\\$?\\s?\\d[\\d.,]*")
    private val patronDiaDelMes = Regex("\\b(?:hasta el|el dia|dia)\\s+\\d{1,2}(?![\\d.,/])\\s*(?:de\\s+[a-z]+)?")

    /** Palabras que anuncian un precio inmediatamente después. */
    private val patronIntroductor = Regex("(?:\\ba|\\ben|\\bprecio|\\bpor|\\bvale|\\bcuesta|\\bsale|\\bsolo)\\s*$")
    /** «x 2500» suele ser precio («5 lb x 2500»), pero también cantidad («huevos x 30»): pista más débil. */
    private val patronPor = Regex("\\bx\\s*$")
    /** Texto que termina en un número: la moneda siguiente ya pertenece a ese número. */
    private val terminaEnNumero = Regex("\\d\\s*(?:k|mil)?\\s*$")

    private val CADA_UNO_DESPUES = Regex("^\\s*(?:c/u|cada un[oa]|xu|x u|la unidad|por unidad|el par)\\b")
    private const val PRECIO_MINIMO_SIN_MONEDA = 10.0
    private const val PRECIO_MINIMO_SUELTO = 100.0

    fun monedasEn(texto: String): List<Pair<Moneda, Tramo>> =
        patronMoneda.findAll(texto).map { MONEDAS.getValue(it.groupValues[1]) to Tramo(it.range.first, it.range.last + 1) }.toList()

    fun tramosExcluidos(texto: String): List<Tramo> =
        patronTelefono.findAll(texto).map { Tramo(it.range.first, it.range.last + 1) }.filterNot { Numeros.esPrecioConEspacios(texto, it) }.toList() +
        listOf(patronFecha, patronHora, patronAnio, patronPorcentaje, patronEspecificacion, patronDiaDelMes, patronRango, patronModelo, patronVersion, patronMenos)
            .flatMap { p -> p.findAll(texto).map { Tramo(it.range.first, it.range.last + 1) } }

    private const val SERVICIO = "(?:domicilios?|envios?|mensajerias?|delivery|entregas?)"
    /**
     * Lo que cuesta el domicilio no es el precio del producto: «domicilio 100 pesos», «hago
     * domicilio por 50», «se cobra domicilio 100», «100 pesos el domicilio», «costo adicional de
     * 50». «Mensajería incluida por 35 usd» sí es el precio (no se excluye). Prueba real 0.12.
     */
    private val patronRecargo = Regex(
        "\\b$SERVICIO\\s+(?:(?:lo|le|se|hacemos|hago|hace|cobr[a-z]*|tiene|cuesta|vale|costo|precio|adicional|de|a|al|por|en|un|el|con|solo|x|\\$)\\s*){0,5}\\$?\\s?(\\d[\\d.,]*)" +
        "|\\b\\d[\\d.,]*\\s*(?:pesos|cup|mn)?\\s+(?:adicionales\\s+)?(?:el|de|del|por|x|para)\\s+(?:el\\s+)?$SERVICIO\\b" +
        "|\\b(?:costo|cargo|recargo|cobro)\\s+(?:adicional\\s+)?(?:de\\s+)?\\$?\\s?\\d[\\d.,]*" +
        "|\\b\\d[\\d.,]*\\s*(?:pesos|cup|mn)?\\s+adicionales\\b")
    private val haySERVICIO = Regex("\\b$SERVICIO\\b")

    /**
     * Precios por mayor que siguen a un precio suelto: «por caja $2400», «por saco de 12 $1950»,
     * «más de tres sacos $1900», «malta 240 o caja 5600». Se descartan solo si queda otro precio:
     * manda el de una unidad.
     */
    private val patronMayor = Regex(
        // «malta 250, caja de 24 5500», «aceite 2300, dos por 4400»: el lote va detrás del precio de una.
        "(?<=[\\d,/)]\\s?)(?:la\\s+)?(?:caja|cajas|saco|sacos|bulto|bultos|paca|pacas|fardo|fardos)\\s+(?:de|x|con)\\s+\\d{1,3}(?!\\d)\\s*(?:[a-z]{1,12}\\s+)?(?:a\\s+|en\\s+)?\\$?\\s?\\d[\\d.,]*" +
        "|(?<![\\p{L}\\d])(?:dos|tres|cuatro|cinco|seis|[2-6])\\s+(?:por|x|en)\\s+\\$?\\s?\\d{3}[\\d.,]*" +
        "|\\b(?:por|x|la|el|o|y|en)\\s+(?:caja|cajas|saco|sacos|bulto|bultos|paca|pacas|mayor|mayoreo|cantidad)\\b[^\\n]{0,20}?\\$?\\s?\\d[\\d.,]*(?:\\s*c/u)?" +
        "|\\bmas de (?:\\d+|dos|tres|cuatro|cinco|seis|diez)\\s+[a-z]*\\s*\\$?\\s?\\d[\\d.,]*" +
        // «leche evaporada 950 a partir de 5 a 850»: el 850 es precio por cantidad (datos reales, 5 dic 2026).
        "|\\ba partir de (?:\\d+|dos|tres|cuatro|cinco|seis|diez)\\s*[a-z]*\\s+(?:a|en)\\s+\\$?\\s?\\d[\\d.,]*" +
        // «450 la libra o 50 usd por sacos o 49500 pesos»: el bulto va DETRÁS del precio (datos reales, 7 dic 2026).
        "|\\$?\\s?\\d[\\d.,]*\\s*(?:cup|mn|pesos?|usd|dolares?|mlc)?\\s+(?:por|x|el|la)\\s+(?:saco|sacos|caja|cajas|bulto|bultos|paca|pacas|porron|porrones|fardo|fardos)\\b(?!\\s*(?:de\\s+\\d+\\s*[a-z]*\\s*)?\\$?\\s?\\d)" +
            "(?:\\s+o\\s+\\$?\\s?\\d[\\d.,]*\\s*(?:cup|mn|pesos?|usd|dolares?|mlc)?)?")

    fun tramosRecargo(texto: String): List<Tramo> =
        if (!haySERVICIO.containsMatchIn(texto)) emptyList()
        else patronRecargo.findAll(texto).map { Tramo(it.range.first, it.range.last + 1) }.toList()

    internal fun tramosMayor(texto: String): List<Tramo> =
        patronMayor.findAll(texto).map { Tramo(it.range.first, it.range.last + 1) }.toList()

    private data class Candidato(val numero: NumeroDetectado, val puntuacion: Int, val moneda: Moneda?, val simboloDolar: Boolean)

    /**
     * @param ocupados tramos de cantidades ya reconocidas (no pueden ser precio).
     */
    fun analizar(texto: String, ocupados: List<Tramo>): AnalisisPrecio {
        val avisos = mutableListOf<String>()
        val excluidos = ocupados + tramosExcluidos(texto) + tramosRecargo(texto)
        val monedas = monedasEn(texto)
        val mayor = tramosMayor(texto)
        val todos = Numeros.buscar(texto)
            .filter { n -> excluidos.none { Cantidades.solapa(it, n.tramo) } }
        val sueltos = todos.filter { n -> mayor.none { Cantidades.solapa(it, n.tramo) } }
        val candidatos = (if (sueltos.any { it.valor >= PRECIO_MINIMO_SUELTO }) sueltos else todos)
            .filter { it.valor > 0.0 }
            .map { puntuar(texto, it, monedas) }
            // Un número menor de 10 sin moneda pegada no es un precio verosímil: es un recuento
            // («traen 4 muslos»), una numeración («1-») o un código de color («7.3 rubio»).
            .filter { it.numero.valor >= PRECIO_MINIMO_SIN_MONEDA || it.puntuacion >= 4 }
            // Un número suelto (sin moneda ni «a/en/precio») por debajo de 100 casi nunca es un precio:
            // suele ser una medida, una talla o un dato de ficha técnica (prueba real de la 0.11).
            .filter { it.puntuacion > 1 || it.numero.valor >= PRECIO_MINIMO_SUELTO }
            // «moto g play 2023», «0 milla 2026»: un año suelto no es un precio (datos reales, 5 dic 2026).
            .filter { it.puntuacion > 1 || !pareceAnio(texto, it.numero) }

        if (candidatos.isEmpty()) {
            avisos += "sin precio declarado"
            return AnalisisPrecio(null, avisos)
        }

        val maxPuntuacion = candidatos.maxOf { it.puntuacion }
        val mejores = candidatos.filter { it.puntuacion == maxPuntuacion }
        // Con pistas (moneda o introductor) gana el primero; sin pistas, el mayor número.
        // («detergente 1 kg 900 500 g 480»: el que va pegado a la primera cantidad es el suyo.)
        val elegido = if (maxPuntuacion >= 2) mejores.first()
            else mejores.firstOrNull { c -> ocupados.any { it.fin <= c.numero.tramo.inicio && texto.substring(it.fin, c.numero.tramo.inicio).none(Char::isLetterOrDigit) } }
                ?: mejores.maxBy { it.numero.valor }

        val distintosConMoneda = candidatos.filter { it.puntuacion >= 4 }.map { it.numero.valor to it.moneda }.distinct()
        if (distintosConMoneda.size > 1) avisos += "varios precios en el mismo segmento: se toma el primero"

        // Las monedas de los precios por bulto no cuentan para el precio suelto elegido.
        val elegidoEnMayor = mayor.any { Cantidades.solapa(it, elegido.numero.tramo) }
        val monedaGlobal = monedas.filter { (_, t) -> elegidoEnMayor || mayor.none { Cantidades.solapa(it, t) } }.map { it.first }.distinct()
        val (moneda, confianza) = when {
            elegido.moneda != null -> elegido.moneda to Confianza.ALTA
            elegido.simboloDolar -> {
                avisos += "moneda ambigua: solo símbolo \$ (no se asume CUP ni USD)"
                null to Confianza.BAJA
            }
            monedaGlobal.size == 1 -> monedaGlobal.first() to Confianza.MEDIA
            monedaGlobal.size > 1 -> {
                avisos += "varias monedas en el segmento: moneda no asignada"
                null to Confianza.BAJA
            }
            else -> {
                avisos += if (texto.contains('$')) "moneda ambigua: solo símbolo \$ (no se asume CUP ni USD)" else "moneda no declarada"
                null to Confianza.BAJA
            }
        }
        val confianzaFinal = if (maxPuntuacion == 1 && confianza == Confianza.MEDIA) Confianza.BAJA else confianza
        return AnalisisPrecio(Precio(elegido.numero.valor, moneda, confianzaFinal, elegido.numero.tramo), avisos)
    }

    private val ANTES_DE_ANIO = Regex("(?:\\b(?:milla|millas|play|power|stylus|pro|max|plus|ultra|lite|edition|edicion|serie|coleccion)|\\b[a-z]{1,3}\\d{1,3}[a-z]?)\\s*$")

    /**
     * Un número de cuatro cifras entre 1990 y 2030, escrito sin puntos, es un año si no es redondo
     * (2023, 2015: los precios casi siempre acaban en 0) o si va tras un modelo o «0 milla».
     */
    private fun pareceAnio(texto: String, n: NumeroDetectado): Boolean {
        val v = n.valor
        if (v != Math.floor(v) || v < 1990 || v > 2030) return false
        val escrito = texto.substring(n.tramo.inicio, n.tramo.fin)
        if (escrito.length != 4 || !escrito.all(Char::isDigit)) return false
        return v.toInt() % 10 != 0 || ANTES_DE_ANIO.containsMatchIn(texto.substring(0, n.tramo.inicio).takeLast(20))
    }

    /**
     * 4 = moneda pegada (antes o después) o símbolo $ pegado.
     * 3 = introducido por «a», «en», «precio», «vale», «sale»…
     * 2 = introducido por «x».
     * 1 = número suelto.
     * Una moneda que va detrás de otro número («3000 cup 2») pertenece a ese número y no
     * cuenta para el siguiente.
     */
    private fun puntuar(texto: String, n: NumeroDetectado, monedas: List<Pair<Moneda, Tramo>>): Candidato {
        val despues = texto.substring(n.tramo.fin).take(8)
        val antes = texto.substring(0, n.tramo.inicio).takeLast(8)
        val monedaDespues = monedas.firstOrNull { (_, t) -> t.inicio >= n.tramo.fin && texto.substring(n.tramo.fin, t.inicio).isBlank() }
        val monedaAntes = monedas.lastOrNull { (_, t) ->
            t.fin <= n.tramo.inicio && texto.substring(t.fin, n.tramo.inicio).isBlank() &&
                !terminaEnNumero.containsMatchIn(texto.substring(0, t.inicio))
        }
        val antesRecortado = antes.trimEnd()
        val dolarAntes = antesRecortado.endsWith("$") && !terminaEnNumero.containsMatchIn(antesRecortado.dropLast(1))
        // «09 $150»: un «$» seguido de cifras es del número que viene detrás, no del de delante.
        val dolarDetras = despues.trimStart().let { d -> d.startsWith("$") && d.drop(1).trimStart().firstOrNull()?.isDigit() != true }
        val dolarPegado = dolarDetras || dolarAntes
        return when {
            monedaDespues != null -> Candidato(n, 4, monedaDespues.first, false)
            monedaAntes != null -> Candidato(n, 4, monedaAntes.first, false)
            dolarPegado -> Candidato(n, 4, null, true)
            patronIntroductor.containsMatchIn(antes) -> Candidato(n, 3, null, false)
            // «40 cada uno», «75 c/u», «300 xu»: el número va seguido de «por unidad», así que es precio.
            CADA_UNO_DESPUES.containsMatchIn(despues + texto.substring(minOf(texto.length, n.tramo.fin + 8)).take(8)) -> Candidato(n, 3, null, false)
            patronPor.containsMatchIn(antes) -> Candidato(n, 2, null, false)
            else -> Candidato(n, 1, null, false)
        }
    }
}
