package arviko.app.ui

import androidx.compose.foundation.layout.Box

import androidx.compose.ui.graphics.luminance

import androidx.compose.foundation.Image
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.heightIn
import arviko.app.R

/** El logo aprobado, tal cual (solo se escala). */
@Composable
fun LogoArviko(tamano: Dp, modifier: Modifier = Modifier) {
    Image(painterResource(R.drawable.logo_arviko), contentDescription = "Logo de ARVIKO Shop",
        modifier = modifier.size(tamano).clip(RoundedCornerShape(tamano / 5)))
}

/** Pastilla pequeña con icono: avisos y datos de una oferta. */
@Composable
fun Etiqueta(texto: String, icono: ImageVector?, fondo: Color, color: Color, modIcono: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(8.dp), color = fondo, contentColor = color) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (icono != null) Icon(icono, contentDescription = null, modifier = modIcono.size(13.dp))
            Text(texto, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium)
        }
    }
}

/** Título de pantalla del boceto: 22 sp negrita, cuenta pequeña al lado, acciones y «?» a la derecha. */
@Composable
fun Encabezado(titulo: String, modifier: Modifier = Modifier, subtitulo: String? = null, escena: Escena? = null, ayuda: Ayuda? = null,
               cuenta: String? = null, acciones: @Composable () -> Unit = {}) {
    Row(modifier.padding(start = 8.dp, bottom = 6.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(titulo, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, modifier = Modifier.semantics { heading() })
                if (cuenta != null) Text(cuenta, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, bottom = 3.dp))
            }
            if (subtitulo != null) Text(subtitulo, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        acciones()
        if (ayuda != null) BotonComoFunciona(ayuda)
    }
}

/**
 * ARVIKO en la cabecera: entra con un saltito al abrir la pantalla y, si lo tocas, saluda un momento.
 * Con «Reducir animaciones» (o sin animaciones en Android) aparece quieto y sin saltos.
 */
@Composable
fun MascotaCabecera(escena: Escena, tamano: Dp) {
    val quieta = sinAnimaciones()
    var saludando by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val entrada = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(if (quieta) 1f else 0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (!quieta) entrada.animateTo(1f, androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 260f))
    }
    androidx.compose.runtime.LaunchedEffect(saludando) { if (saludando) { kotlinx.coroutines.delay(2_000); saludando = false } }
    Mascota(if (saludando && !quieta) Escena.SALUDO else escena, tamano,
        Modifier.graphicsLayer {
            val e = entrada.value
            translationY = (1f - e) * 24.dp.toPx()
            alpha = e.coerceIn(0f, 1f)
            scaleX = 0.85f + 0.15f * e; scaleY = scaleX
        }.clickable(onClickLabel = "Saludar a ARVIKO") { saludando = true })
}

/** Tarjeta de bloque con icono y título (Importar, Ajustes). */
@Composable
fun Bloque(titulo: String, icono: ImageVector?, modifier: Modifier = Modifier, contenido: @Composable () -> Unit) {
    // animateContentSize: al abrir o cerrar algo dentro, la tarjeta crece y encoge suave.
    Card(modifier.fillMaxWidth().then(if (Animaciones.reducir) Modifier else Modifier.animateContentSize()), shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(bottom = 8.dp)) {
                if (icono != null) Icon(icono, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(20.dp))
                Text(titulo, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            }
            contenido()
        }
    }
}

/** Barra de progreso de la tarea en curso (importar o recalcular), con su etapa y porcentaje. */
@Composable
fun ProgresoTarea(tareas: arviko.app.Tareas) {
    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
    // ARVIKO piensa mientras se recalcula o se guarda una copia.
    Mascota(Escena.PENSAR, 56.dp)
    Column(Modifier.padding(start = 8.dp)) {
        val p = tareas.progreso
        Text(tareas.etapa + (p?.let { " ${(it * 100).toInt()} %" } ?: ""), style = MaterialTheme.typography.bodyMedium)
        if (p != null) androidx.compose.material3.LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        else androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
        Text("Puedes cambiar de pestaña; no cierres la app hasta que termine.", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    }
    }
}

/** Evita que el teléfono se bloquee (y Android pause la app) mientras dura una tarea larga. */
@Composable
fun MantenerPantallaEncendida(activo: Boolean) {
    val vista = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(activo) {
        vista.keepScreenOn = activo
        onDispose { vista.keepScreenOn = false }
    }
}

/** Icono del tipo de producto sobre un cuadrito de su color (0.20): sin fotos, la app no pesa ni gasta datos. */
@Composable
fun IconoCategoria(categoria: String, modifier: Modifier = Modifier, tamano: androidx.compose.ui.unit.Dp = 40.dp) {
    val (icono, tono) = Iconos.deCategoria(categoria)
    val oscuro = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val fondo = Color.hsl(tono * 360f, if (oscuro) 0.45f else 0.65f, if (oscuro) 0.22f else 0.92f)
    val trazo = Color.hsl(tono * 360f, if (oscuro) 0.85f else 0.6f, if (oscuro) 0.75f else 0.32f)
    Surface(color = fondo, contentColor = trazo, shape = RoundedCornerShape(12.dp), modifier = modifier.size(tamano)) {
        Box(contentAlignment = Alignment.Center) { Icon(icono, contentDescription = null, modifier = Modifier.size(tamano * 0.55f)) }
    }
}

/** «Nuevo hoy» (0.21): publicada hoy, en la hora del teléfono (antes, hace menos de 3 horas). */
fun esNueva(f: arviko.datos.FilaOferta, ahoraSeg: Long = System.currentTimeMillis() / 1000,
            zona: java.time.ZoneId = java.time.ZoneId.systemDefault()): Boolean = f.fechaHoraUtc?.let {
    it <= ahoraSeg + 300 && java.time.Instant.ofEpochSecond(it).atZone(zona).toLocalDate() ==
        java.time.Instant.ofEpochSecond(ahoraSeg).atZone(zona).toLocalDate()
} == true

/** Precio puesto en casa (precio + domicilio) si el anuncio lo dice claro; null si no. */
fun precioEnCasa(f: arviko.datos.FilaOferta): arviko.motor.reglas.PrecioCasa? =
    arviko.motor.reglas.PrecioEnCasa.calcular(f.precioCentimos?.div(100.0), f.moneda, arviko.motor.reglas.DetectorDetalles.decodificar(f.detalles))

fun textoEnCasa(p: arviko.motor.reglas.PrecioCasa): String =
    (if (p.aproximado) "≈ " else "") + String.format(java.util.Locale.forLanguageTag("es"), "%,.0f", p.total) + " CUP puesto en casa"

/** Etiqueta «Buen precio» / «Precio alto» frente a los últimos 30 días; nada si es normal o hay pocos datos. */
@Composable
fun EtiquetaNivel(n: arviko.motor.tendencias.NivelPrecio?) {
    val a = LocalAvisos.current
    when (n) {
        arviko.motor.tendencias.NivelPrecio.BARATO -> Etiqueta("Buen precio", null, verdeAhorro().copy(alpha = 0.16f), verdeAhorro())
        arviko.motor.tendencias.NivelPrecio.CARO -> Etiqueta("Precio alto", null, a.dudosoFondo, a.dudosoTexto)
        else -> {}
    }
}

/**
 * Ofertas que bajaron de precio: la más reciente de un mismo producto, en el mismo grupo y comparable
 * (misma moneda y unidad), cuesta al menos un 3 % menos que una anterior. Solo con lo que hay en los resultados.
 */
fun bajaronDePrecio(filas: List<arviko.datos.FilaOferta>): Set<Long> =
    filas.filter { claveComparable(it) != null && it.tipo != "COMPRA" }
        .groupBy { Triple(it.grupoId, it.base, claveComparable(it)) }.values
        .mapNotNull { l ->
            if (l.size < 2) return@mapNotNull null
            val porFecha = l.sortedByDescending { it.fechaHoraUtc ?: it.fechaDia?.times(86_400) ?: 0 }
            val actual = porFecha.first(); val v = valorComparable(actual)!!
            actual.ofertaId.takeIf { porFecha.drop(1).any { valorComparable(it)!! >= v * 1.03 } }
        }.toSet()
