package arviko.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest

/**
 * ARVIKO, la mascota (decisión del proyecto, 3 dic 2026): pixel-art 2D con el lado sombreado, el pico
 * de estrella del logo y sus colores. Se dibuja en una rejilla de 32×32 con rectángulos: no lleva
 * imágenes. Mismo dibujo que docs/img/mascota-pixel.py.
 */
enum class Escena(val fotogramas: Int, val msPorFotograma: Long, val descripcion: String, val vueltas: Int = 0) {
    REPOSO(6, 250, "ARVIKO descansa"), BAILE(8, 160, "ARVIKO baila"), BUSCAR(4, 300, "ARVIKO busca con su lupa"),
    COMPRAR(4, 250, "ARVIKO empuja el carrito"), DORMIR(2, 600, "ARVIKO duerme"), CANDADO(4, 350, "ARVIKO cuida tus datos"),
    PENSAR(8, 250, "ARVIKO piensa"), SALUDO(8, 180, "ARVIKO saluda"), SENALA(4, 350, "ARVIKO señala la gráfica"), SORPRESA(4, 350, "ARVIKO se sorprende"), CAER(1, 1000, "ARVIKO cae"),
    ANUNCIO(4, 220, "ARVIKO anuncia una versión nueva con su megáfono"),
    // 0.20: emociones de la búsqueda. Las que celebran o lloran se repiten unas vueltas y se quedan
    // quietas en su primer fotograma (que ya dice la emoción): así no gastan batería sin parar.
    CELEBRAR(6, 150, "ARVIKO celebra que encontró ofertas", vueltas = 3), TRISTE(4, 400, "ARVIKO está triste: no encontró nada", vueltas = 4),
    BOLSA(4, 320, "ARVIKO compara precios con su bolsa de la compra"),
    // Más bailes (0.20): al actualizar baila uno distinto cada vez.
    BAILE_SALTOS(4, 170, "ARVIKO salta con los brazos abiertos"), BAILE_ROBOT(8, 200, "ARVIKO baila como un robot"),
    BAILE_MENEO(8, 140, "ARVIKO se menea de lado a lado"), BAILE_MARACAS(6, 150, "ARVIKO baila con maracas");

    companion object {
        val BAILES = listOf(BAILE, BAILE_SALTOS, BAILE_ROBOT, BAILE_MENEO, BAILE_MARACAS)

        /** Un baile al azar, nunca el mismo que el anterior. */
        fun baileAlAzar(anterior: Escena?): Escena = BAILES.filter { it != anterior }.random()
    }
}

private val CUERPO = Color(0xFF2496FF); private val SOMBRA = Color(0xFF105CC8); private val LUZ = Color(0xFF78C8FF)
private val PICO = Color(0xFF1BFBFD); private val OJO = Color(0xFF01020B); private val MEJ = Color(0xFFFF8CAA)
private val BLANCO = Color(0xFFEBF0FF); private val LADO = Color(0xFF0E46AA); private val LADO2 = Color(0xFF093080)
private val METAL = Color(0xFFC8D2E6); private val MADERA = Color(0xFF785A3C); private val ORO = Color(0xFFFFC850)

/**
 * «Reducir animaciones» (Ajustes → Apariencia): apagada de fábrica; la enciende el usuario si la
 * app le va lenta. No se activa sola (decisión del proyecto, 4 dic 2026).
 */
object Animaciones {
    var reducir by androidx.compose.runtime.mutableStateOf(false)

    fun sistemaSinAnimaciones(c: android.content.Context) =
        android.provider.Settings.Global.getFloat(c.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}

/** Sin animaciones: lo pidió el usuario en Ajustes o Android las tiene quitadas (accesibilidad, como antes). Todo se queda quieto. */
@Composable
internal fun sinAnimaciones(): Boolean {
    val c = LocalContext.current
    val sistema = remember { Animaciones.sistemaSinAnimaciones(c) }
    return Animaciones.reducir || sistema
}

/**
 * @param estirar 0..1 al arrastrar para refrescar (CAER): la mascota se estira hacia abajo.
 */
@Composable
fun Mascota(escena: Escena, tamano: Dp = 96.dp, modifier: Modifier = Modifier, estirar: Float = 0f, vueltas: Int = escena.vueltas) {
    var f by remember(escena) { mutableIntStateOf(0) }
    val quieta = sinAnimaciones()
    val c = LocalContext.current
    // Ahorro de batería del teléfono encendido: la mascota se mueve a la mitad de ritmo (no se para:
    // quitar las animaciones solo lo decide la persona).
    val ahorro = remember { (c.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager)?.isPowerSaveMode == true }
    LaunchedEffect(escena, quieta, vueltas) {
        f = 0
        if (quieta || escena.fotogramas <= 1) return@LaunchedEffect
        val espera = escena.msPorFotograma * (if (ahorro) 2 else 1)
        val limite = if (vueltas > 0) vueltas * escena.fotogramas else Int.MAX_VALUE
        var pasos = 0
        while (pasos < limite) {
            delay(espera)
            // Espera al siguiente cuadro de la pantalla: con la app en segundo plano o la pantalla
            // apagada, Compose no da cuadros y la mascota se queda dormida sin gastar.
            withFrameNanos { }
            pasos++
            f = pasos % escena.fotogramas
        }
    }
    // Cada fotograma se dibuja una sola vez en una imagen de 32×32 y se reutiliza: en cada paso de
    // la animación solo se pinta esa imagen ampliada (antes, cientos de rectángulos por fotograma).
    val paso = (estirar * 3).toInt()
    val imagen = remember(escena, f, paso) { fotograma(escena, f, paso) }
    Canvas(modifier.size(tamano).semantics { contentDescription = escena.descripcion }) {
        drawImage(imagen, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()),
            filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
    }
}

/** Fotogramas ya dibujados (32×32, unos 4 KB cada uno). Hay pocos: se guardan todos. */
private val fotogramas = HashMap<Triple<Escena, Int, Int>, androidx.compose.ui.graphics.ImageBitmap>()

internal fun fotograma(escena: Escena, f: Int, paso: Int): androidx.compose.ui.graphics.ImageBitmap =
    synchronized(fotogramas) {
        fotogramas.getOrPut(Triple(escena, f, paso)) {
            val px = HashMap<Long, Color>()
            fun put(x: Int, y: Int, c: Color) { if (x in 0..31 && y in 0..31) px[x.toLong() shl 32 or (y.toLong() and 0xffffffff)] = c }
            fun rect(x: Int, y: Int, w: Int, h: Int, c: Color) { for (i in 0 until w) for (j in 0 until h) put(x + i, y + j, c) }
            dibujar(escena, f, paso / 3f, ::put, ::rect)
            val bmp = androidx.compose.ui.graphics.ImageBitmap(32, 32)
            val lienzo = androidx.compose.ui.graphics.Canvas(bmp)
            val pincel = androidx.compose.ui.graphics.Paint()
            for ((k, c) in px) {
                val x = (k shr 32).toInt(); val y = (k and 0xffffffff).toInt()
                pincel.color = c
                lienzo.drawRect(x.toFloat(), y.toFloat(), x + 1f, y + 1f, pincel)
            }
            bmp
        }
    }

private fun dibujar(e: Escena, f: Int, estirar: Float, put: (Int, Int, Color) -> Unit, rect: (Int, Int, Int, Int, Color) -> Unit) {
    fun cuerpo(dx: Int = 0, dy: Int = 0, ojos: String = "normal", brazoI: Int = 0, brazoD: Int = 0, pies: Int = 0, alargar: Int = 0) {
        val x0 = 9 + dx; val y0 = 10 + dy
        val alto = 12 + alargar
        val frente = ArrayList<Pair<Int, Int>>()
        for (j in 0 until alto) { val r = if (j == 0 || j == alto - 1) 1 else 0; for (i in r until 14 - r) frente += (x0 + i) to (y0 + j) }
        listOf(1, 3, 5).forEachIndexed { k, w -> for (i in 0 until w) frente += (x0 + 9 - w / 2 + i) to (y0 - 3 + k) }
        // Patitas con su lado.
        val yp = y0 + alto
        for (x in listOf(x0 + 2, x0 + 3, x0 + 5, x0 + 6, x0 + 8, x0 + 9, x0 + 11, x0 + 12)) {
            val larga = ((x - x0) in setOf(2, 3, 11, 12)) != (pies % 2 == 1)
            for (k in 0 until if (larga) 2 else 1) { put(x - 1, yp + k + 1, LADO2); put(x, yp + k, LADO) }
        }
        val bI = (0..1).flatMap { i -> (0..2).map { j -> (x0 - 2 + i) to (y0 + 6 - brazoI + j) } }
        bI.forEach { (x, y) -> put(x - 1, y + 1, LADO2) }
        // «Falso 3D»: la silueta corrida a la izquierda en tono oscuro hace de lado.
        frente.forEach { (x, y) -> put(x - 2, y + 1, LADO2) }
        frente.forEach { (x, y) -> put(x - 1, y, LADO) }
        bI.forEach { (x, y) -> put(x, y, LADO) }
        frente.forEach { (x, y) ->
            val yy = y - y0
            val c = when {
                yy < -1 -> PICO
                yy < 0 -> CUERPO
                yy >= alto - 2 -> SOMBRA
                yy <= 1 && x - x0 >= 8 -> LUZ
                else -> CUERPO
            }
            put(x, y, c)
        }
        put(x0 + 9, y0 - 4, BLANCO)
        for (i in 0..1) for (j in 0..2) put(x0 + 14 + i, y0 + 6 - brazoD + j, if (i == 0) CUERPO else SOMBRA)
        val ex = x0 + 3; val ey = y0 + 4
        when (ojos) {
            "feliz" -> for (o in listOf(ex, ex + 6)) { put(o, ey + 1, OJO); put(o + 1, ey, OJO); put(o + 2, ey + 1, OJO) }
            "cerrados" -> { rect(ex, ey + 1, 3, 1, OJO); rect(ex + 6, ey + 1, 3, 1, OJO) }
            "lupa" -> { rect(ex, ey, 2, 2, OJO); rect(ex + 6, ey, 3, 3, OJO) }
            "concentrado" -> { rect(ex, ey + 1, 2, 1, OJO); rect(ex + 6, ey + 1, 2, 1, OJO); rect(ex - 1, ey - 1, 3, 1, OJO); rect(ex + 6, ey - 1, 3, 1, OJO) }
            "sorpresa" -> { rect(ex - 1, ey - 1, 3, 3, OJO); rect(ex + 6, ey - 1, 3, 3, OJO); put(ex - 1, ey - 1, BLANCO); put(ex + 6, ey - 1, BLANCO); rect(ex + 3, ey + 4, 2, 2, OJO) }
            "mira_der" -> { rect(ex + 1, ey, 2, 2, OJO); rect(ex + 7, ey, 2, 2, OJO) }
            // Cejas caídas hacia fuera y boquita hacia abajo.
            "triste" -> {
                rect(ex, ey + 1, 2, 2, OJO); rect(ex + 6, ey + 1, 2, 2, OJO)
                put(ex - 1, ey - 1, OJO); put(ex, ey - 2, OJO); put(ex + 7, ey - 2, OJO); put(ex + 8, ey - 1, OJO)
                rect(ex + 3, ey + 4, 3, 1, OJO); put(ex + 2, ey + 5, OJO); put(ex + 6, ey + 5, OJO)
            }
            // Ojos felices y la boca abierta de alegría.
            "fiesta" -> {
                for (o in listOf(ex, ex + 6)) { put(o, ey + 1, OJO); put(o + 1, ey, OJO); put(o + 2, ey + 1, OJO) }
                rect(ex + 3, ey + 3, 3, 2, OJO); put(ex + 4, ey + 4, MEJ)
            }
            else -> { rect(ex, ey, 2, 2, OJO); rect(ex + 6, ey, 2, 2, OJO) }
        }
        put(ex - 1, ey + 3, MEJ); put(ex + 9, ey + 3, MEJ)
    }
    when (e) {
        Escena.REPOSO -> cuerpo(dy = if (f in 2..3) 1 else 0, ojos = if (f == 5) "cerrados" else "normal")
        Escena.BAILE -> {
            cuerpo(dx = listOf(-1, 0, 1, 0)[f % 4], dy = listOf(0, -1, 0, -1)[f % 4], ojos = "feliz",
                brazoI = if (f % 2 == 1) 2 else 0, brazoD = if (f % 2 == 1) 0 else 2, pies = f)
            val c = if (f % 2 == 0) PICO else ORO
            rect(4, 6 - f % 2, 1, 4, c); rect(2, 9 - f % 2, 2, 2, c); rect(28, 4 - (f + 1) % 2, 1, 4, ORO); rect(26, 7 - (f + 1) % 2, 2, 2, ORO)
        }
        Escena.BUSCAR -> {
            cuerpo(dy = 1, ojos = "lupa", brazoD = 2)
            rect(8, 9, 16, 1, Color(0xFF503C28)); rect(11, 7, 10, 2, MADERA)
            val y = 12 + f % 2
            listOf(1 to 0, 2 to 0, 3 to 0, 0 to 1, 4 to 1, 0 to 2, 4 to 2, 0 to 3, 4 to 3, 1 to 4, 2 to 4, 3 to 4).forEach { (i, j) -> put(24 + i, y + j, METAL) }
            rect(25, y + 1, 3, 3, Color(0xFF4678BE)); put(26, y + 2, BLANCO)
            for (k in 0..2) { put(28 + k, y + 4 + k, MADERA); put(29 + k, y + 4 + k, MADERA) }
        }
        Escena.COMPRAR -> {
            cuerpo(dx = -4 + f % 2, brazoD = 1, pies = f)
            val x = 22; val y = 19
            rect(x, y, 9, 1, METAL); rect(x, y, 1, 5, METAL); rect(x + 8, y, 1, 5, METAL); rect(x, y + 5, 9, 1, METAL)
            rect(x + 1, y + 7, 2, 2, METAL); rect(x + 6, y + 7, 2, 2, METAL)
            rect(x + 1, y - 2, 2, 2, PICO); rect(x + 4, y - 3, 2, 3, ORO); rect(x + 6, y - 1, 2, 1, MEJ)
        }
        Escena.DORMIR -> {
            cuerpo(dy = 2, ojos = "cerrados")
            for (n in 0..2) { val s = 2 + n; val x = 24 + n * 3; val y = 9 - n * 3 - f % 2; rect(x, y, s, 1, PICO); rect(x, y + s - 1, s, 1, PICO) }
        }
        Escena.CANDADO -> {
            cuerpo(dx = -3, brazoD = 1 + f % 2)
            rect(25, 16, 4, 1, METAL); rect(24, 17, 1, 3, METAL); rect(29, 17, 1, 3, METAL); rect(23, 20, 8, 6, ORO); rect(26, 22, 2, 2, OJO)
        }
        // Señala hacia la derecha (la gráfica) con una flechita que se mueve.
        Escena.SENALA -> {
            cuerpo(dx = -3, ojos = "mira_der", brazoD = 3)
            val x = 25 + f % 2
            rect(x, 12, 4, 1, PICO); put(x + 3, 11, PICO); put(x + 3, 13, PICO); put(x + 4, 12, PICO)
        }
        Escena.SALUDO -> cuerpo(ojos = if (f % 4 < 2) "feliz" else "normal", brazoD = listOf(2, 4, 2, 4)[f % 4])
        Escena.PENSAR -> { cuerpo(ojos = "concentrado", brazoD = 1); for (k in 0 until f % 4) rect(24 + k * 2, 8 - k, 1, 1, PICO) }
        Escena.SORPRESA -> cuerpo(dy = if (f == 1) -2 else 0, ojos = if (f >= 1) "sorpresa" else "normal", brazoI = if (f >= 1) 2 else 0, brazoD = if (f >= 1) 2 else 0)
        // Versión nueva: salta con un megáfono dorado, ondas que salen y estrellitas.
        Escena.ANUNCIO -> {
            val dy = listOf(0, -1, 0, -1)[f % 4]
            cuerpo(dx = -3, dy = dy, ojos = "feliz", brazoD = 3, brazoI = listOf(0, 2, 0, 2)[f % 4], pies = f)
            val x = 22; val y = 13 + dy
            rect(x, y + 1, 1, 2, METAL); rect(x + 1, y, 1, 4, ORO); rect(x + 2, y - 1, 1, 6, ORO); rect(x + 3, y - 2, 1, 8, ORO)
            rect(x + 1, y + 1, 1, 2, Color(0xFFFFE696))
            if (f % 2 == 0) rect(x + 5, y, 1, 4, PICO) else rect(x + 7, y - 2, 1, 8, PICO)
            listOf(4 to 5, 7 to 2, 26 to 3, 3 to 14).drop(f % 3).forEach { (ex, ey) ->
                put(ex, ey, ORO); put(ex - 1, ey, ORO); put(ex + 1, ey, ORO); put(ex, ey - 1, ORO); put(ex, ey + 1, ORO)
            }
        }
        // Encontró ofertas: salta con los dos brazos arriba y cae confeti de colores.
        Escena.CELEBRAR -> {
            val dy = listOf(0, -2, -3, -2, 0, 1)[f]
            cuerpo(dy = dy, ojos = "fiesta", brazoI = 5, brazoD = 5, pies = f)
            val colores = listOf(PICO, ORO, MEJ, LUZ, BLANCO)
            listOf(3 to 2, 8 to 5, 14 to 1, 21 to 4, 27 to 2, 5 to 11, 25 to 9, 29 to 14).forEachIndexed { k, (x, y0) ->
                val y = (y0 + f * 2 + k) % 18
                put(x + (if ((f + k) % 2 == 0) 0 else 1), y, colores[k % colores.size])
            }
        }
        // Sin resultados: cabizbaja, los brazos caídos y una lagrimita que cae.
        Escena.TRISTE -> {
            cuerpo(dy = 1, ojos = "triste", brazoI = -1, brazoD = -1)
            if (f > 0) { put(12, 17 + f, LUZ); put(12, 18 + f, LUZ) }
        }
        // Comparar precios: lleva la bolsa de la compra y mira la etiqueta del precio, que se balancea.
        Escena.BOLSA -> {
            cuerpo(dx = -3, ojos = if (f < 2) "mira_der" else "normal", brazoD = 1, pies = f / 2)
            val vaiven = if (f % 2 == 0) 0 else 1
            val x = 23; val y = 18 + vaiven
            rect(x + 2, y - 3, 1, 3, METAL); rect(x + 5, y - 3, 1, 3, METAL); rect(x + 2, y - 3, 4, 1, METAL)
            rect(x, y, 8, 8, ORO); rect(x, y, 8, 1, Color(0xFFFFE696)); rect(x + 7, y + 1, 1, 7, Color(0xFFC89632))
            rect(x + 2, y + 3, 4, 3, BLANCO); rect(x + 3, y + 4, 2, 1, CUERPO)
            // Etiqueta de precio colgando a la derecha.
            val ty = 11 + (if (f % 2 == 0) 0 else 1)
            put(29, ty - 1, METAL); rect(28, ty, 3, 2, PICO); put(29, ty, OJO)
        }
        Escena.BAILE_SALTOS -> {
            val arriba = f % 2 == 1
            cuerpo(dy = if (arriba) -2 else 0, ojos = "feliz", brazoI = if (arriba) 5 else -1, brazoD = if (arriba) 5 else -1, pies = if (arriba) 1 else 0)
            if (arriba) { rect(4, 22, 2, 1, PICO); rect(26, 22, 2, 1, PICO) }
        }
        Escena.BAILE_ROBOT -> {
            // Movimientos rígidos: un brazo cada vez, un paso a cada lado y luces que parpadean.
            val paso = listOf(0, 0, 1, 1, 0, 0, -1, -1)[f]
            cuerpo(dx = paso, ojos = if (f % 4 < 2) "mira_der" else "normal",
                brazoI = if (f % 4 == 1 || f % 4 == 2) 4 else 0, brazoD = if (f % 4 == 3 || f % 4 == 0) 4 else 0, pies = f / 2)
            put(18 + paso, 3, if (f % 2 == 0) MEJ else PICO)
            listOf(4 to 8, 27 to 12).forEach { (x, y) -> if ((f + x) % 3 != 0) rect(x, y, 2, 2, if (f % 2 == 0) PICO else ORO) }
        }
        Escena.BAILE_MENEO -> {
            val dx = listOf(-2, -1, 0, 1, 2, 1, 0, -1)[f]
            cuerpo(dx = dx, dy = if (f % 2 == 0) 0 else -1, ojos = "feliz", brazoI = 1 - dx, brazoD = 1 + dx, pies = f)
            // Notas musicales que suben.
            val y = 9 - f % 4
            rect(3, y, 1, 4, PICO); rect(4, y, 2, 1, PICO); rect(2, y + 3, 2, 2, PICO)
            rect(27, y + 2, 1, 4, ORO); rect(25, y + 5, 2, 2, ORO)
        }
        Escena.BAILE_MARACAS -> {
            val alto = f % 2 == 0
            cuerpo(dy = if (f % 3 == 0) -1 else 0, ojos = "fiesta", brazoI = if (alto) 4 else 2, brazoD = if (alto) 2 else 4, pies = f)
            // Maracas en cada mano (bolita dorada con palito) y chispitas.
            val yI = 10 + 6 - (if (alto) 4 else 2) - 3; val yD = 10 + 6 - (if (alto) 2 else 4) - 3
            rect(5, yI, 3, 3, ORO); rect(6, yI + 3, 1, 2, MADERA)
            rect(25, yD, 3, 3, MEJ); rect(26, yD + 3, 1, 2, MADERA)
            if (alto) { put(4, yI - 2, BLANCO); put(29, yD - 2, PICO) } else { put(8, yI - 2, PICO); put(24, yD - 2, BLANCO) }
        }
        // Al arrastrar para refrescar: se estira hacia abajo y abre los ojos de sorpresa al final.
        Escena.CAER -> cuerpo(dy = -3 + (estirar * 3).toInt(), ojos = if (estirar > 0.9f) "sorpresa" else "normal",
            brazoI = 4, brazoD = 4, alargar = (estirar * 3).toInt())
    }
}

/**
 * Cuándo tocó la persona la pantalla por última vez (milisegundos desde el arranque). Se apunta como
 * mucho una vez por segundo para no despertar a nadie con cada movimiento del dedo.
 */
object Actividad {
    const val INACTIVO_MS = 45_000L
    val ultima = MutableStateFlow(android.os.SystemClock.uptimeMillis())
    fun tocar() {
        val ahora = android.os.SystemClock.uptimeMillis()
        if (ahora - ultima.value > 1_000) ultima.value = ahora
    }
}

/**
 * ARVIKO con vida propia: entra con [entrada] (saluda), luego descansa en [reposo]; si nadie toca la
 * pantalla en un rato se duerme y, al volver, se despierta sorprendido.
 */
@Composable
fun MascotaViva(tamano: Dp, modifier: Modifier = Modifier, reposo: Escena = Escena.REPOSO, entrada: Escena? = Escena.SALUDO) {
    var fase by remember { mutableStateOf(entrada ?: reposo) }
    var dormido by remember { mutableStateOf(false) }
    var despertando by remember { mutableStateOf(false) }
    LaunchedEffect(entrada) {
        if (entrada != null) { delay(entrada.msPorFotograma * entrada.fotogramas * 2); fase = reposo }
    }
    LaunchedEffect(Unit) {
        Actividad.ultima.collectLatest {
            if (dormido) { dormido = false; despertando = true }
            if (despertando) { delay(1_400); despertando = false }
            delay(Actividad.INACTIVO_MS)
            withFrameNanos { }
            dormido = true
        }
    }
    Mascota(when { dormido -> Escena.DORMIR; despertando -> Escena.SORPRESA; else -> fase }, tamano, modifier)
}
