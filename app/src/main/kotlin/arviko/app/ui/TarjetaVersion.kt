package arviko.app.ui

import androidx.compose.animation.core.animateFloat

import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import arviko.datos.EstadoActualizacion
import kotlinx.coroutines.launch

/**
 * Versión y actualizaciones en Ajustes → Acerca de: ARVIKO, la versión instalada, un botón ancho
 * para comprobar y el resultado en su propia tarjeta (al día, versión nueva o error). Sustituye al
 * botón suelto de antes, que se veía tosco (prueba real de la 0.18, 5 dic 2026).
 */
@Composable
fun TarjetaVersion(version: String, modifier: Modifier = Modifier) {
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    var estado by remember { mutableStateOf<EstadoActualizacion?>(null) }
    var comprobando by remember { mutableStateOf(false) }
    var actualizar by remember { mutableStateOf(false) }
    fun abrir(url: String) = runCatching {
        contexto.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
    }
    val ancho = Modifier.fillMaxWidth().heightIn(min = 48.dp)

    // Estrellitas del logo que brillan despacio y el botón que «respira»; quietos si se reducen las animaciones.
    val quieta = sinAnimaciones()
    val brillo = if (quieta) 0.6f else androidx.compose.animation.core.rememberInfiniteTransition(label = "brillo").animateFloat(0.25f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1400), androidx.compose.animation.core.RepeatMode.Reverse), label = "estrellas").value
    val respira = if (quieta || comprobando) 1f else androidx.compose.animation.core.rememberInfiniteTransition(label = "respira").animateFloat(1f, 1.03f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1100), androidx.compose.animation.core.RepeatMode.Reverse), label = "boton").value
    Surface(color = Color(0xFF0B3FA6), contentColor = Color.White, shape = RoundedCornerShape(14.dp), modifier = modifier.fillMaxWidth()) {
        androidx.compose.foundation.layout.Box {
        androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            val p = 3.dp.toPx()
            for ((i, xy) in listOf(0.88f to 0.12f, 0.72f to 0.28f, 0.94f to 0.42f).withIndex()) {
                val a = if (i % 2 == 0) brillo else 1.25f - brillo
                val col = Marca.Cian.copy(alpha = (a * 0.8f).coerceIn(0f, 1f))
                val x = size.width * xy.first; val y = size.height * xy.second
                for ((dx, dy) in listOf(0 to 0, 0 to -1, 0 to 1, -1 to 0, 1 to 0))
                    drawRect(col, androidx.compose.ui.geometry.Offset(x + dx * p, y + dy * p), androidx.compose.ui.geometry.Size(p, p))
            }
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mascota(when {
                    comprobando -> Escena.BUSCAR
                    estado is EstadoActualizacion.Nueva -> Escena.ANUNCIO
                    estado == EstadoActualizacion.AlDia -> Escena.CELEBRAR
                    estado is EstadoActualizacion.NoSePudo -> Escena.TRISTE
                    else -> Escena.SALUDO
                }, 76.dp)
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    Text("ARVIKO Shop", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Versión ${version.removeSuffix("-prueba")}" + if (version.endsWith("-prueba")) " · beta" else "",
                        style = MaterialTheme.typography.bodyMedium, color = Color(0xFFCFE0FF))
                    Text(when {
                        comprobando -> "Estoy mirando si hay algo nuevo…"
                        estado is EstadoActualizacion.Nueva -> "¡Tengo novedades para ti!"
                        estado == EstadoActualizacion.AlDia -> "¡Estás al día!"
                        estado is EstadoActualizacion.NoSePudo -> "Hoy no pude mirar. Prueba otra vez."
                        else -> "¿Quieres ver si hay una versión nueva? Tus datos siempre se quedan."
                    }, style = MaterialTheme.typography.bodySmall, color = Color.White, modifier = Modifier.padding(top = 4.dp))
                }
            }
            Button(onClick = {
                comprobando = true
                alcance.launch {
                    estado = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { arviko.app.comprobarActualizacion(version) }
                    comprobando = false
                }
            }, enabled = !comprobando, shape = RoundedCornerShape(12.dp),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0A56CC), disabledContainerColor = Color(0x66FFFFFF), disabledContentColor = Color(0xFF0A56CC)),
                modifier = ancho.hundir().heightIn(min = 52.dp).graphicsLayer { scaleX = respira; scaleY = respira }) {
                if (comprobando) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(Iconos.Importar, null, Modifier.size(20.dp))
                Text(if (comprobando) "  Comprobando…" else "  Buscar actualizaciones")
            }
            AnimatedContent(estado, label = "estadoVersion") { e ->
                Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (e) {
                        is EstadoActualizacion.Nueva -> {
                            Surface(color = c.secondaryContainer, contentColor = c.onSecondaryContainer, shape = RoundedCornerShape(16.dp)) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Mascota(Escena.ANUNCIO, 44.dp)
                                    Column(Modifier.padding(start = 10.dp)) {
                                        Text("¡Hay una versión nueva!", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                        Text("ARVIKO ${e.version}. Tus datos se conservan.", style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                            Button(onClick = { actualizar = true }, modifier = ancho.hundir()) { Text("Descargar la versión nueva") }
                            OutlinedButton(onClick = { abrir(arviko.app.Enlaces.WEB) }, modifier = ancho.hundir()) {
                                Icon(Iconos.Web, null, Modifier.size(18.dp)); Text("  Ver en la página web")
                            }
                            if (actualizar) ActualizarAhora(e.version, alWeb = { abrir(arviko.app.Enlaces.WEB) }) { actualizar = false }
                        }
                        EstadoActualizacion.AlDia -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Iconos.Hecho, null, tint = verdeAhorro(), modifier = Modifier.size(20.dp))
                            Text("  Tienes la última versión.", style = MaterialTheme.typography.bodyLarge)
                        }
                        is EstadoActualizacion.NoSePudo -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Iconos.Aviso, null, tint = c.error, modifier = Modifier.size(20.dp))
                            Text("  No se pudo comprobar: ${e.motivo}.", style = MaterialTheme.typography.bodyMedium)
                        }
                        null -> {}
                    }
                }
            }
        }
        }
    }
}
