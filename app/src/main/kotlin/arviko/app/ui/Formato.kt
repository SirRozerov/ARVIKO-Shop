package arviko.app.ui

import arviko.datos.FilaOferta
import java.time.LocalDate
import java.util.Locale
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

private val ES = Locale.forLanguageTag("es-ES")

fun precioTexto(f: FilaOferta): String {
    val p = f.precioCentimos ?: return "Precio no indicado"
    val moneda = when {
        f.moneda == null -> "(moneda ?)"
        f.monedaSupuesta -> "${f.moneda} (supuesto)"
        else -> f.moneda
    }
    return String.format(ES, "%,.2f", p / 100.0) + " " + moneda
}

fun cantidadTexto(f: FilaOferta): String? = f.cantidadOriginal?.let {
    "${String.format(ES, "%.3f", it).trimEnd('0').trimEnd(',', '.')} ${f.unidadOriginal}"
}

/** Cómo mostrar el precio por peso. En Cuba se piensa en libras: «Como el anuncio» usa libras salvo que el anuncio diga kg. */
enum class ModoPeso(val titulo: String) { AUTO("Como el anuncio"), LIBRAS("Libras"), KILOS("Kilos") }

/** Preferencia de peso (la fija la app desde Ajustes). Por dentro todo se compara en kg. */
object Peso {
    var modo by androidx.compose.runtime.mutableStateOf(ModoPeso.AUTO)
    const val KG_POR_LB = 0.45359237
    private val LIBRAS = setOf("lb", "lbs", "libra", "libras")

    /** Para una oferta concreta: con AUTO, libras si el anuncio está en libras. */
    fun enLibras(f: FilaOferta): Boolean = when (modo) {
        ModoPeso.LIBRAS -> true
        ModoPeso.KILOS -> false
        ModoPeso.AUTO -> f.unidadOriginal?.lowercase() in LIBRAS
    }

    /** Para listas que mezclan anuncios (Comparar, Tendencias): libras salvo que se elija kilos. */
    val librasEnListas: Boolean get() = modo != ModoPeso.KILOS

    /** Precio por kg pasado a la unidad que toca, con su abreviatura. */
    fun convertir(porKg: Double, libras: Boolean): Pair<Double, String> = if (libras) porKg * KG_POR_LB to "lb" else porKg to "kg"
}

/** Precio por unidad para mostrar: por libra o por kg según el ajuste (litros y unidades no cambian). */
fun unitario(f: FilaOferta, libras: Boolean = Peso.enLibras(f)): Pair<Double, String>? {
    val v = f.precioUnitario ?: return null
    return if (f.unidadBase == "kg") Peso.convertir(v, libras) else v to (f.unidadBase ?: "")
}

fun unidadNombre(u: String): String = when (u) { "u" -> "unidad"; "l" -> "litro"; "lb" -> "libra"; else -> u }

fun unidadLegible(u: String): String = u.replace(Regex("(?<=por |/)(u|l|lb)$")) { unidadNombre(it.value) }

fun unitarioTexto(f: FilaOferta): String? = unitario(f)?.let { (v, u) -> "${String.format(ES, "%,.2f", v)} por ${unidadNombre(u)}" }

fun fechaTexto(f: FilaOferta): String = f.fechaDia?.let { LocalDate.ofEpochDay(it).toString() } ?: "sin fecha"

/** Importe sin «,00» cuando no hay céntimos: «1.250» o «12,50». */
fun importeTexto(f: FilaOferta): String? = f.precioCentimos?.let { c ->
    if (c % 100 == 0L) String.format(ES, "%,d", c / 100) else String.format(ES, "%,.2f", c / 100.0)
}

fun monedaTexto(f: FilaOferta): String = when {
    f.moneda == null -> "moneda ?"
    f.monedaSupuesta -> "${f.moneda} (supuesto)"
    else -> f.moneda!!
}

fun unitarioCorto(f: FilaOferta, libras: Boolean = Peso.enLibras(f)): String? =
    unitario(f, libras)?.let { (v, u) -> "${String.format(ES, "%,.2f", v)} ${f.moneda ?: ""}/${unidadNombre(u)}" }

fun porcentajeTexto(p: Double): String = String.format(ES, "+%.0f %%", p)

/** De dónde sale la tasa para mostrar «≈ X CUP» junto a precios en USD o EUR. */
enum class ModoConversion(val titulo: String) { HOY("Tasa de hoy"), MIA("Mi tasa"), NO("No convertir") }

/** Conversión orientativa a CUP. La fija la app (Ajustes y la Tasa de hoy de tus grupos). */
object Conversion {
    var modo by androidx.compose.runtime.mutableStateOf(ModoConversion.HOY)
    /** Tasa escrita por el usuario (CUP por 1 USD). */
    var tasaMia by androidx.compose.runtime.mutableStateOf<Double?>(null)
    /** Lo que piden por 1 USD/EUR hoy en tus grupos (mediana), por divisa. */
    var tasasHoy by androidx.compose.runtime.mutableStateOf<Map<String, Double>>(emptyMap())

    /** Tasa del USD para el total de la lista: SOLO la que escribiste en Ajustes (decisión del proyecto). */
    fun tasaUsdLista(): Pair<Double, String>? = tasaMia?.let { it to "tu tasa" }

    fun tasa(moneda: String): Double? = when (modo) {
        ModoConversion.NO -> null
        ModoConversion.MIA -> if (moneda == "USD") tasaMia else null
        ModoConversion.HOY -> tasasHoy[moneda]
    }
}

/** «≈ 98.000 CUP (a 980)» para precios en USD o EUR; null si no hay tasa o no hace falta. */
fun equivalenteCup(f: FilaOferta): String? {
    val m = f.moneda ?: return null
    if (m != "USD" && m != "EUR" || f.categoria == "divisas") return null
    val p = f.precioCentimos ?: return null
    val t = Conversion.tasa(m) ?: return null
    return "≈ " + String.format(ES, "%,.0f", p / 100.0 * t) + " CUP (a " + String.format(ES, "%,.0f", t) + " por $m)"
}

/**
 * «Posiblemente vendido»: anuncio de venta de hace más de 7 días que no se ha vuelto a publicar
 * (las republicaciones mueven su fecha a la copia más nueva). Solo una pista, no una certeza.
 */
fun posiblementeVendido(f: FilaOferta, hoy: LocalDate = LocalDate.now()): Boolean {
    if (f.tipo == "COMPRA" || f.categoria == "divisas" || f.disponibilidad == "NO_DISPONIBLE") return false
    val dia = f.fechaHoraUtc?.let { java.time.Instant.ofEpochSecond(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }
        ?: f.fechaDia?.let(LocalDate::ofEpochDay) ?: return false
    return dia.isBefore(hoy.minusDays(7))
}

/** Nombre del grupo sin emojis ni adornos: «💥 Ofertas de Colón 🍕🧀💥» → «Ofertas de Colón». */
fun grupoCorto(nombre: String): String {
    val limpio = nombre.filter { ch -> Character.isLetterOrDigit(ch) || ch.isWhitespace() || ch in ".,-'&()" }
        .replace(Regex("\\s+"), " ").trim()
    return limpio.ifEmpty { nombre }.let { if (it.length > 32) it.take(31) + "…" else it }
}

/** «hace 5 min», «hace 2 h», «ayer 18:40», «lun 1 dic»: fecha fácil de leer. */
fun fechaRelativa(f: FilaOferta, ahora: java.time.LocalDateTime = java.time.LocalDateTime.now()): String {
    val zona = java.time.ZoneId.systemDefault()
    val momento = f.fechaHoraUtc?.let { java.time.Instant.ofEpochSecond(it).atZone(zona).toLocalDateTime() }
    val dia = momento?.toLocalDate() ?: f.fechaDia?.let(LocalDate::ofEpochDay) ?: return "sin fecha"
    val hoy = ahora.toLocalDate()
    val hora = momento?.let { String.format(ES, "%02d:%02d", it.hour, it.minute) }
    return when {
        momento != null && dia == hoy -> {
            val min = java.time.Duration.between(momento, ahora).toMinutes()
            when { min < 1 -> "ahora"; min < 60 -> "hace $min min"; else -> "hace ${min / 60} h" }
        }
        dia == hoy -> "hoy"
        dia == hoy.minusDays(1) -> "ayer" + (hora?.let { " $it" } ?: "")
        else -> diaCorto(dia)
    }
}

private val FORMATO_DIA = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", ES)
private val FORMATO_DIA_LARGO = java.time.format.DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", ES)

fun diaCorto(d: LocalDate): String = FORMATO_DIA.format(d).replace(".", "")

/** Separador de la lista por fecha: «Hoy», «Ayer», «Lunes 1 de diciembre». */
fun etiquetaDia(dia: Long?, hoy: LocalDate = LocalDate.now()): String {
    val d = dia?.let(LocalDate::ofEpochDay) ?: return "Sin fecha"
    return when (d) {
        hoy -> "Hoy"
        hoy.minusDays(1) -> "Ayer"
        else -> FORMATO_DIA_LARGO.format(d).replaceFirstChar { it.uppercase() }
    }
}

/** El único precio del anuncio es el de una caja o bulto entero («malta caja 6000»). */
fun porCaja(f: FilaOferta): Boolean = f.avisos.contains(arviko.motor.extraccion.ExtractorOfertas.AVISO_POR_CAJA)

/** Palabras que la base guarda sin tilde y que en pantalla la llevan. */
private val CON_TILDE = mapOf("telefono" to "teléfono", "azucar" to "azúcar", "cafe" to "café", "jabon" to "jabón",
    "champu" to "champú", "platano" to "plátano", "atun" to "atún", "pure" to "puré", "lampara" to "lámpara",
    "bateria" to "batería", "electrica" to "eléctrica", "electrico" to "eléctrico", "maiz" to "maíz",
    "chicharos" to "chícharos", "audifonos" to "audífonos", "jamon" to "jamón", "salmon" to "salmón",
    "limon" to "limón", "melon" to "melón", "algodon" to "algodón", "colchon" to "colchón", "fogon" to "fogón",
    "presion" to "presión", "higado" to "hígado",
    "movil" to "móvil", "guyanes" to "guyanés", "aleman" to "alemán", "carbon" to "carbón", "frances" to "francés", "ingles" to "inglés", "japones" to "japonés", "energia" to "energía", "estacion" to "estación", "dolar" to "dólar")
private val MARCAS = mapOf("iphone" to "iPhone", "samsung" to "Samsung", "galaxy" to "Galaxy", "xiaomi" to "Xiaomi",
    "redmi" to "Redmi", "poco" to "Poco", "moto" to "Moto", "motorola" to "Motorola", "huawei" to "Huawei", "honor" to "Honor",
    "tecno" to "Tecno", "infinix" to "Infinix", "oppo" to "Oppo", "vivo" to "Vivo", "realme" to "Realme", "nokia" to "Nokia",
    "zte" to "ZTE", "alcatel" to "Alcatel", "itel" to "Itel", "pixel" to "Pixel", "oneplus" to "OnePlus", "note" to "Note",
    "pro" to "Pro", "max" to "Max", "plus" to "Plus", "ultra" to "Ultra", "lite" to "Lite", "play" to "Play")

private val ADJETIVOS = setOf("negro", "negra", "rojo", "roja", "blanco", "blanca", "colorado", "colorada", "amarillo",
    "amarilla", "molido", "molida", "importado", "importada", "pequeño", "pequeña")

/**
 * Nombre de producto para la pantalla: «frijoles negro» → «Frijoles negros», «telefono samsung a15» →
 * «Teléfono Samsung A15». La base guarda la forma sin tildes y la variante en singular para comparar.
 */
fun nombreProducto(p: String): String {
    val palabras = p.split(' ').filter { it.isNotEmpty() }
    if (palabras.isEmpty()) return p
    val plural = palabras[0].length > 3 && palabras[0].endsWith("s")
    val salida = palabras.mapIndexed { i, w ->
        when {
            w in MARCAS && palabras[0] == "telefono" -> MARCAS.getValue(w)
            w.any(Char::isDigit) && w.any(Char::isLetter) && palabras[0] == "telefono" -> w.uppercase()
            w in CON_TILDE -> CON_TILDE.getValue(w)
            // La variante concuerda con el nombre: «frijoles negro» → «frijoles negros».
            i == 1 && plural && w in ADJETIVOS -> w + "s"
            else -> w
        }
    }
    return salida.joinToString(" ").replaceFirstChar { it.uppercase() }
}

/**
 * Título de una oferta: el producto y lo que el anuncio dice tras él («Arroz guyanés», «Queso gouda
 * alemán vima»). La comparación sigue usando solo el producto (decisión del proyecto, 5 dic 2026).
 */
fun tituloOferta(f: FilaOferta): String = nombreProducto(listOfNotNull(f.producto, f.descripcion).joinToString(" "))
