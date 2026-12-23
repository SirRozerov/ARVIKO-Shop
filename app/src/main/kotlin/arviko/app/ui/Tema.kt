package arviko.app.ui
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Colores tomados del logo aprobado (el logo no se modifica). */
object Marca {
    val Fondo = Color(0xFF01020B)
    val Azul = Color(0xFF0A6CFF)
    val AzulClaro = Color(0xFF3D8BFF)
    val Cian = Color(0xFF1BFBFD)
    val Marino = Color(0xFF020F4F)
}

/** Modo fácil (Ajustes → Apariencia): letra y botones más grandes, para leer sin gafas. */
object ModoFacil {
    var activo by androidx.compose.runtime.mutableStateOf(false)
    /** Cuánto crece todo (botones, márgenes) y cuánto más la letra. */
    const val ESCALA = 1.12f
    const val LETRA = 1.15f
}

enum class ModoTema(val titulo: String) { OSCURO("Oscuro"), CLARO("Claro"), SISTEMA("Sistema") }

@Composable
fun ModoTema.esOscuro(): Boolean = when (this) {
    ModoTema.OSCURO -> true
    ModoTema.CLARO -> false
    ModoTema.SISTEMA -> isSystemInDarkTheme()
}

/** Rediseño aprobado (22 dic 2026): fondo #000, cajas #0C0F16 y altas #121824 sin borde. Medidas en docs/bocetos-rediseno/fuente/project/estilo.css. */
private val Oscuro = darkColorScheme(
    primary = Color(0xFF0A6CFF), onPrimary = Color.White,
    primaryContainer = Color(0xFF071B3B), onPrimaryContainer = Color(0xFF7DB2FF),
    secondary = Color(0xFF7DB2FF), onSecondary = Color(0xFF00183F),
    secondaryContainer = Color(0xFF0B3FA6), onSecondaryContainer = Color.White,
    tertiary = Color(0xFFFFC94D), onTertiary = Color(0xFF3A2600),
    background = Color.Black, onBackground = Color(0xFFF2F5FF),
    surface = Color.Black, onSurface = Color(0xFFF2F5FF),
    surfaceVariant = Color(0xFF121824), onSurfaceVariant = Color(0xFF98A5C4),
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0C0F16),
    surfaceContainer = Color(0xFF0C0F16), surfaceContainerHigh = Color(0xFF121824),
    surfaceContainerHighest = Color(0xFF131B2B),
    outline = Color(0xFF3A4561), outlineVariant = Color(0xFF1B2333),
    error = Color(0xFFFF8A8A), onError = Color(0xFF3A0000),
    errorContainer = Color(0xFF3B0E14), onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color.Black,
)

/** Tema claro: `.tel.dia` de estilo.css. */
private val Claro = lightColorScheme(
    primary = Color(0xFF0A6CFF), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE9FF), onPrimaryContainer = Color(0xFF0A56CC),
    secondary = Color(0xFF0A56CC), onSecondary = Color.White,
    secondaryContainer = Color(0xFF0B3FA6), onSecondaryContainer = Color.White,
    tertiary = Color(0xFF8A5A00), onTertiary = Color.White,
    background = Color(0xFFF3F6FC), onBackground = Color(0xFF0B1530),
    surface = Color(0xFFF3F6FC), onSurface = Color(0xFF0B1530),
    surfaceVariant = Color(0xFFE6ECF8), onSurfaceVariant = Color(0xFF55617F),
    surfaceContainerLowest = Color(0xFFF3F6FC), surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFE6ECF8),
    surfaceContainerHighest = Color(0xFFCFDBF2),
    outline = Color(0xFF8A97B5), outlineVariant = Color(0xFFDDE4F2),
    error = Color(0xFFB3261E), onError = Color.White,
    errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
)

/** Esquinas del boceto: filas y botones 12, cajas 14, láminas 14, hojas 22. */
private val Formas = androidx.compose.material3.Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(9.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(22.dp),
)

/** Colores con significado propio (avisos), que Material 3 no trae. */
@Immutable
data class ColoresAviso(
    val medicamentoFondo: Color, val medicamentoTexto: Color,
    val dudosoFondo: Color, val dudosoTexto: Color,
    val neutroFondo: Color, val neutroTexto: Color,
)

internal val AvisosOscuro = ColoresAviso(
    Color(0xFF3B0E14), Color(0xFFFF8A8A),
    Color(0xFF3A2A05), Color(0xFFFFC94D),
    Color(0xFF121824), Color(0xFFB4BED8),
)
internal val AvisosClaro = ColoresAviso(
    Color(0xFFFFE1E1), Color(0xFFB71C1C),
    Color(0xFFFFF0C7), Color(0xFF8A5A00),
    Color(0xFFE6EAF3), Color(0xFF465170),
)

val LocalAvisos = staticCompositionLocalOf { AvisosOscuro }

/** Inter (licencia OFL), fuente variable: un solo archivo con todos los pesos. */
@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val Inter = androidx.compose.ui.text.font.FontFamily(
    listOf(400 to FontWeight.Normal, 500 to FontWeight.Medium, 600 to FontWeight.SemiBold, 700 to FontWeight.Bold).map { (w, peso) ->
        androidx.compose.ui.text.font.Font(arviko.app.R.font.inter, peso,
            variationSettings = androidx.compose.ui.text.font.FontVariation.Settings(androidx.compose.ui.text.font.FontVariation.weight(w)))
    }
)

/** Cifras de igual ancho: los precios quedan alineados en columna. */
const val CIFRAS = "tnum"

private fun tipografia(): Typography {
    val t = Typography()
    fun androidx.compose.ui.text.TextStyle.inter(peso: FontWeight? = null, espacio: Double? = null) =
        copy(fontFamily = Inter, fontWeight = peso ?: fontWeight,
            letterSpacing = espacio?.let { androidx.compose.ui.unit.TextUnit(it.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp) } ?: letterSpacing)
    return t.copy(
        displaySmall = t.displaySmall.inter(FontWeight.SemiBold, -0.5),
        headlineMedium = t.headlineMedium.inter(FontWeight.SemiBold, -0.4),
        headlineSmall = t.headlineSmall.inter(FontWeight.SemiBold, -0.3),
        titleLarge = t.titleLarge.inter(FontWeight.SemiBold, -0.2),
        titleMedium = t.titleMedium.inter(FontWeight.Medium),
        titleSmall = t.titleSmall.inter(FontWeight.Medium),
        bodyLarge = t.bodyLarge.inter(), bodyMedium = t.bodyMedium.inter(), bodySmall = t.bodySmall.inter(),
        labelLarge = t.labelLarge.inter(FontWeight.SemiBold), labelMedium = t.labelMedium.inter(FontWeight.Medium),
        labelSmall = t.labelSmall.inter(FontWeight.Medium),
    )
}

@Composable
fun TemaArviko(oscuro: Boolean = true, contenido: @Composable () -> Unit) {
    CompositionLocalProvider(LocalAvisos provides if (oscuro) AvisosOscuro else AvisosClaro) {
        MaterialTheme(colorScheme = if (oscuro) Oscuro else Claro, typography = tipografia(), shapes = Formas, content = contenido)
    }
}

/**
 * Pantalla «estrecha» medida en letras: con la letra o el zoom de pantalla muy grandes (personas que
 * ven poco) cabe poco texto por línea. Entonces las filas se apilan en vez de apretar los textos,
 * que si no se parten letra a letra. Un móvil normal da unos 400; con letra al máximo, menos de 250. Por debajo de 330 se apila.
 */
@Composable
fun pocoAncho(): Boolean = anchoEnLetras() < 330f

/** Ancho de la ventana en «sp»: dp divididos por la escala de la letra. */
@Composable
fun anchoEnLetras(): Float {
    val d = androidx.compose.ui.platform.LocalDensity.current
    val anchoPx = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width
    return anchoPx / d.density / d.fontScale
}

/** Letra máxima de la app: la del sistema (hasta 2×) por la de Ajustes y el modo fácil, sin pasar de 2× salvo que el sistema pida más. */
fun letraTope(sistema: Float, app: Float): Float = minOf(sistema * app, maxOf(2f, sistema))
