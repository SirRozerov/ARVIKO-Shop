package arviko.app.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val ANCHO_LECTURA = 640.dp
internal val ANCHO_REJILLA = 1100.dp

/**
 * En teléfonos de menos de 360 dp todo se encoge en proporción, para que no se vea gigante ni se corte.
 * Nunca baja de 0,88: más pequeño costaría leerlo, sobre todo a quien subió el zoom a propósito.
 */
fun factorPantallaPequena(anchoDp: Float): Float = if (anchoDp <= 0f) 1f else (anchoDp / 360f).coerceIn(0.88f, 1f)

/** En tablets el contenido queda centrado con un ancho cómodo en vez de estirarse de lado a lado. */
fun Modifier.anchoMaximo(maximo: Dp): Modifier =
    fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = maximo).fillMaxWidth()
