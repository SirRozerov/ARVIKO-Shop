package arviko.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val yaVistos = HashSet<String>()
private val ORO_MONEDA = Color(0xFFFFC850)

/**
 * De 0 a 1 una sola vez. Con [clave], una vez mientras la app siga abierta; sin ella, una vez mientras
 * la pantalla recuerde el elemento (al hacer scroll no se repite). Sin animaciones vale 1 desde el principio.
 */
@Composable
internal fun unaVez(clave: String? = null, retraso: Int = 0, spec: AnimationSpec<Float> = tween(350)): State<Float> {
    val quieta = sinAnimaciones()
    var hecho by rememberSaveable(clave) { mutableStateOf(clave != null && clave in yaVistos) }
    val a = remember(clave) { Animatable(if (quieta || hecho) 1f else 0f) }
    LaunchedEffect(clave, quieta) {
        if (quieta || hecho) { a.snapTo(1f); return@LaunchedEffect }
        if (clave != null) yaVistos.add(clave)
        kotlinx.coroutines.delay(retraso.toLong())
        a.animateTo(1f, spec)
        hecho = true
    }
    return a.asState()
}

@Composable
internal fun Modifier.saltoDeEntrada(clave: String? = null): Modifier {
    val e by unaVez(clave, spec = spring(dampingRatio = 0.45f, stiffness = 260f))
    return graphicsLayer {
        alpha = e.coerceIn(0f, 1f); translationY = (1f - e) * 20.dp.toPx()
        scaleX = 0.85f + 0.15f * e; scaleY = scaleX
    }
}

@Composable
internal fun Modifier.enCascada(indice: Int): Modifier {
    val e by unaVez(retraso = 60 * indice.coerceAtMost(6), spec = tween(280))
    return graphicsLayer { alpha = e; translationY = (1f - e) * 18.dp.toPx() }
}

@Composable
internal fun Modifier.brillo(clave: String): Modifier {
    val e by unaVez("brillo$clave", retraso = 350, spec = tween(800, easing = LinearEasing))
    // La capa aparte hace que SrcAtop pinte solo sobre la tarjeta, no sobre lo que hay detrás.
    return graphicsLayer { compositingStrategy = if (e < 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto }.drawWithContent {
        drawContent()
        if (e > 0f && e < 1f) {
            val ancho = size.width * 0.35f
            val x = -ancho + (size.width + ancho * 2) * e
            drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.3f), Color.Transparent),
                start = Offset(x - ancho, 0f), end = Offset(x, size.height)), blendMode = BlendMode.SrcAtop)
        }
    }
}

@Composable
internal fun Modifier.balanceo(clave: String? = null): Modifier {
    val e by unaVez(clave, retraso = 150, spec = tween(900, easing = LinearEasing))
    return graphicsLayer {
        transformOrigin = TransformOrigin(0.5f, 0.1f)
        rotationZ = 28f * sin(e * 6 * PI.toFloat()) * (1f - e)
    }
}

@Composable
internal fun Modifier.sello(clave: String, retraso: Int): Modifier {
    val e by unaVez(clave, retraso, tween(260, easing = FastOutLinearInEasing))
    return graphicsLayer {
        alpha = e; scaleX = 2.2f - 1.2f * e; scaleY = scaleX; rotationZ = -14f * (1f - e)
    }
}

@Composable
internal fun Modifier.caidaRebote(clave: String): Modifier {
    val e by unaVez(clave, retraso = 250, spec = spring(dampingRatio = 0.3f, stiffness = 350f))
    return graphicsLayer { translationY = (e - 1f) * 14.dp.toPx(); alpha = e.coerceIn(0f, 1f) }
}

/** [desde]: 1 entra desde abajo (sube), -1 desde arriba (baja). */
@Composable
internal fun Modifier.llegando(desde: Int): Modifier {
    val e by unaVez(retraso = 200, spec = spring(dampingRatio = 0.5f, stiffness = 250f))
    return graphicsLayer { translationY = desde * (1f - e) * 12.dp.toPx(); alpha = e.coerceIn(0f, 1f) }
}

/** El botón se hunde mientras se toca. Solo mira el toque, no lo consume. */
@Composable
internal fun Modifier.hundir(): Modifier {
    if (sinAnimaciones()) return this
    var apretado by remember { mutableStateOf(false) }
    val escala by animateFloatAsState(if (apretado) 0.94f else 1f, spring(dampingRatio = 0.5f, stiffness = 900f), label = "hundir")
    return graphicsLayer { scaleX = escala; scaleY = escala }.pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            apretado = true
            waitForUpOrCancellation()
            apretado = false
        }
    }
}

/** Chispas alrededor cada vez que [disparo] sube. */
@Composable
internal fun Modifier.chispas(disparo: Int, color: Color): Modifier {
    if (disparo == 0 || sinAnimaciones()) return this
    val a = remember(disparo) { Animatable(0f) }
    LaunchedEffect(disparo) { a.animateTo(1f, tween(500, easing = FastOutSlowInEasing)) }
    return drawBehind {
        val t = a.value
        if (t >= 1f) return@drawBehind
        val centro = Offset(size.width / 2, size.height / 2)
        for (k in 0 until 8) {
            val ang = k * PI / 4
            val dir = Offset(cos(ang).toFloat(), sin(ang).toFloat())
            val lejos = size.width * (0.55f + 0.55f * t)
            drawLine(color.copy(alpha = 1f - t), centro + dir * lejos, centro + dir * (lejos + 4.dp.toPx() * (1f - t)),
                strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}

/** Tacha el texto de un trazo según [fraccion] (0 a 1), línea a línea. */
internal fun Modifier.tachado(fraccion: () -> Float, medida: () -> TextLayoutResult?, color: Color): Modifier =
    drawWithContent {
        drawContent()
        val m = medida() ?: return@drawWithContent
        val anchos = (0 until m.lineCount).map { m.getLineRight(it) - m.getLineLeft(it) }
        var queda = anchos.sum() * fraccion()
        anchos.forEachIndexed { i, ancho ->
            if (queda <= 0f) return@drawWithContent
            val y = (m.getLineTop(i) + m.getLineBottom(i)) / 2
            drawLine(color, Offset(m.getLineLeft(i), y), Offset(m.getLineLeft(i) + minOf(queda, ancho), y), strokeWidth = 2.dp.toPx())
            queda -= ancho
        }
    }

@Composable
internal fun Palomita(clave: String, color: Color, modifier: Modifier = Modifier) {
    val e by unaVez(clave, spec = tween(450))
    Canvas(modifier.size(24.dp).clearAndSetSemantics { }) {
        val a = Offset(size.width * 0.15f, size.height * 0.52f)
        val b = Offset(size.width * 0.40f, size.height * 0.76f)
        val c = Offset(size.width * 0.86f, size.height * 0.28f)
        val g = 3.dp.toPx()
        val primero = (e / 0.4f).coerceIn(0f, 1f)
        val segundo = ((e - 0.4f) / 0.6f).coerceIn(0f, 1f)
        if (primero > 0f) drawLine(color, a, a + (b - a) * primero, g, StrokeCap.Round)
        if (segundo > 0f) drawLine(color, b, b + (c - b) * segundo, g, StrokeCap.Round)
    }
}

/** El número sube desde cero hasta [n] una sola vez. */
@Composable
internal fun contando(n: Int, clave: String): Int {
    val e by unaVez(clave, spec = tween(800, easing = FastOutSlowInEasing))
    return if (e >= 1f) n else (n * e).toInt()
}

/** Lluvia corta de monedas (al terminar la compra). Cada vez que [disparo] sube. */
@Composable
internal fun LluviaMonedas(disparo: Int, modifier: Modifier = Modifier) {
    if (disparo == 0 || sinAnimaciones()) return
    val a = remember(disparo) { Animatable(0f) }
    LaunchedEffect(disparo) { a.animateTo(1f, tween(1400, easing = LinearEasing)) }
    Canvas(modifier.clearAndSetSemantics { }) {
        val t = a.value
        if (t >= 1f) return@Canvas
        val r = 6.dp.toPx()
        for (k in 0 until 18) {
            val retraso = (k * 7 % 18) / 45f
            val p = ((t - retraso) / (1f - retraso)).coerceIn(0f, 1f)
            if (p <= 0f) continue
            val x = size.width * ((k * 11 % 18) + 0.5f) / 18
            val y = -r + size.height * 0.6f * p * p
            val alfa = ((1f - p) * 3).coerceIn(0f, 1f)
            drawCircle(ORO_MONEDA.copy(alpha = alfa), r, Offset(x, y))
            drawCircle(Color.White.copy(alpha = alfa * 0.6f), r * 0.45f, Offset(x, y))
        }
    }
}

/** Una oferta cae al carrito cada vez que cambia [paso] (avance de una importación). */
@Composable
internal fun OfertasCayendo(paso: Int, modifier: Modifier = Modifier) {
    val a = remember { Animatable(1f) }
    val quieta = sinAnimaciones()
    LaunchedEffect(paso) { if (!quieta) { a.snapTo(0f); a.animateTo(1f, tween(500, easing = FastOutLinearInEasing)) } }
    Box(modifier.size(48.dp).clearAndSetSemantics { }, contentAlignment = Alignment.BottomCenter) {
        Icon(Iconos.Compra, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(32.dp))
        Canvas(Modifier.size(48.dp)) {
            val t = a.value
            if (t >= 1f) return@Canvas
            val lado = 10.dp.toPx()
            drawRoundRect(ORO_MONEDA, Offset((size.width - lado) / 2, (size.height * 0.5f - lado) * t),
                Size(lado, lado), CornerRadius(2.dp.toPx()))
        }
    }
}
