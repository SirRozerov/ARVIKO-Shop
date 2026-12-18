package arviko.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import arviko.app.Actualizador
import arviko.app.ErrorActualizacion
import arviko.datos.ApkPublicado
import kotlinx.coroutines.launch

/** Pasos de «Descargar la versión nueva». */
private sealed interface PasoActualizar {
    data object Buscando : PasoActualizar
    data class Listo(val apk: ApkPublicado) : PasoActualizar
    data class Fallo(val mensaje: String) : PasoActualizar
}

private fun mb(bytes: Long) = String.format(java.util.Locale.forLanguageTag("es-ES"), "%.0f MB", bytes / 1_048_576.0)

/** Pasos que se muestran antes de abrir la descarga: en ellos se apoya la prueba de la pantalla. */
internal fun pasosDescarga(megas: String): String =
    "1. Toca «Descargar». Tu navegador baja el archivo ($megas). Gasta datos: mejor con Wi-Fi.\n" +
        "2. Ábrelo desde el aviso de descarga o desde «Descargas».\n" +
        "3. Toca «Actualizar» o «Instalar». Tus datos se conservan.\n\n" +
        "Si Google avisa de que la app puede ser dañina: toca «Más detalles» y luego «Instalar de todos modos». " +
        "Pasa con muchas apps que no vienen de Play Store."

/**
 * Descargar la versión nueva sin complicaciones (decisión del proyecto, 5 dic 2026): busca el enlace
 * DIRECTO al APK de esa versión y lo abre en el navegador, que lo descarga en un toque. Si no lo
 * encuentra, ofrece la página web de ARVIKO (0.20, decisión de Roz: no mandar a GitHub). [alWeb] la abre.
 */
@Composable
fun ActualizarAhora(version: String, alWeb: () -> Unit, alCerrar: () -> Unit) {
    val c = LocalContext.current
    val alcance = rememberCoroutineScope()
    var paso by remember { mutableStateOf<PasoActualizar>(PasoActualizar.Buscando) }

    fun buscar() {
        paso = PasoActualizar.Buscando
        alcance.launch {
            paso = try {
                Actualizador.apkDe(version)?.let { PasoActualizar.Listo(it) }
                    ?: PasoActualizar.Fallo("No encontré el archivo de esta versión. Descárgala desde la página web de ARVIKO.")
            } catch (e: ErrorActualizacion) { PasoActualizar.Fallo(e.message.orEmpty()) }
            catch (e: java.io.IOException) { PasoActualizar.Fallo("Sin conexión o el servidor no responde. Prueba más tarde.") }
        }
    }
    androidx.compose.runtime.LaunchedEffect(Unit) { buscar() }

    val p = paso
    val (escena, titulo) = when (p) {
        PasoActualizar.Buscando -> Escena.BUSCAR to "Preparando…"
        is PasoActualizar.Listo -> Escena.ANUNCIO to "Versión $version"
        is PasoActualizar.Fallo -> Escena.SORPRESA to "No se pudo preparar"
    }
    AlertDialog(
        onDismissRequest = alCerrar,
        icon = { Mascota(escena, 80.dp) },
        title = { Text(titulo, textAlign = TextAlign.Center) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when (p) {
                    PasoActualizar.Buscando -> {
                        Text("Buscando el archivo de la versión $version.", style = MaterialTheme.typography.bodyLarge)
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                    }
                    is PasoActualizar.Listo -> {
                        Text(pasosDescarga(mb(p.apk.bytes)), style = MaterialTheme.typography.bodyLarge)
                        // Para quien quiera comprobar el archivo: la huella se puede seleccionar y copiar.
                        Text("Huella SHA-256 (opcional):", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
                        SelectionContainer {
                            Text(p.apk.sha256, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    is PasoActualizar.Fallo -> Text(p.mensaje, style = MaterialTheme.typography.bodyLarge)
                }
            }
        },
        // Botones uno debajo de otro, anchos y altos: fáciles de tocar con letra grande.
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val ancho = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                when (p) {
                    is PasoActualizar.Listo -> Button(onClick = { if (abrirDescarga(c, p.apk.url)) alCerrar() }, modifier = ancho.hundir()) {
                        Text("Descargar ${mb(p.apk.bytes)}")
                    }
                    is PasoActualizar.Fallo -> Button(onClick = { alWeb(); alCerrar() }, modifier = ancho.hundir()) { Text("Ir a la página web") }
                    else -> {}
                }
                if (p is PasoActualizar.Listo) TextButton(onClick = { copiar(c, p.apk.sha256) }, modifier = ancho) { Text("Copiar la huella") }
                if (p is PasoActualizar.Fallo) TextButton(onClick = ::buscar, modifier = ancho) { Text("Reintentar") }
                TextButton(onClick = alCerrar, modifier = ancho) { Text(if (p is PasoActualizar.Buscando) "Cancelar" else "Ahora no") }
            }
        },
    )
}

/** Abre el enlace directo del APK en el navegador. Solo enlaces de descarga de este repositorio. */
private fun abrirDescarga(c: Context, url: String): Boolean {
    if (!url.startsWith(arviko.datos.Actualizaciones.PREFIJO_DESCARGA)) return false
    return runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
}

private fun copiar(c: Context, texto: String) {
    (c.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText("SHA-256", texto))
}
