package arviko.app.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import arviko.app.ArvikoApp
import arviko.motor.importacion.ErrorImportacion
import arviko.motor.importacion.MotivoIgnorado
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PantallaImportar(app: ArvikoApp, modifier: Modifier = Modifier) {
    val contexto = LocalContext.current
    val tareas = app.tareas
    val trabajando = tareas.trabajando
    MantenerPantallaEncendida(trabajando)

    val selector = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { tareas.importar(contexto.applicationContext, it) } }

    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = LocalMargenBarra.current), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Encabezado("Importar", subtitulo = if (arviko.app.telegram.Telegram.disponible) null
            else "Añade las ofertas de un grupo desde su exportación.", ayuda = Ayuda.IMPORTAR,
            acciones = { arviko.app.telegram.Telegram.EstadoConexion(app) })
        arviko.app.telegram.Telegram.Bloque(app)
        if (!arviko.app.telegram.Telegram.ocultarJson) {
        Bloque("Cómo exportar", Iconos.Archivo) {
            listOf(
                "En Telegram Desktop abre el grupo → ⋮ → Exportar historial del chat.",
                "Desmarca fotos y vídeos y elige «JSON legible por máquina».",
                "Pasa el archivo result.json al teléfono y elígelo aquí.",
            ).forEachIndexed { i, paso ->
                Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(24.dp)) {
                        Box(contentAlignment = Alignment.Center) { Text("${i + 1}", style = MaterialTheme.typography.labelMedium) }
                    }
                    Text(paso, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Bloque("Privacidad", Iconos.Escudo) {
            Text("Solo se guardan los textos, sin remitentes ni teléfonos. Los reenvíos se descartan. " +
                "Se guardan las publicaciones de los últimos ${app.ajustes.diasMaximos} días.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Button(onClick = { selector.launch(arrayOf("application/json", "text/plain", "*/*")) }, enabled = !trabajando,
            modifier = Modifier.hundir().fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) {
            Icon(Iconos.Importar, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Elegir result.json")
        }
        }
        if (trabajando) {
            ProgresoTarea(tareas)
            tareas.progreso?.let { OfertasCayendo((it * 20).toInt(), Modifier.align(Alignment.CenterHorizontally)) }
        }
        tareas.mensaje?.let {
            Bloque("Resultado", null) {
                tareas.importadas?.let { (n, cuando) -> ResumenLeidas(n, "import$cuando", "ofertas importadas") }
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    tareas.preguntarCiudad?.let { (id, nombre, sugerencia) ->
        DialogoCiudad(nombre, null, sugerencia, alCerrar = { tareas.cerrarPreguntaCiudad() }) { tareas.ciudadElegida(id, it) }
    }
}

/** Palomita y número que sube al terminar de importar o leer. */
@Composable
internal fun ResumenLeidas(n: Int, clave: String, texto: String) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Palomita(clave, c.secondary)
        Text("${contando(n, "n$clave")} $texto", style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = CIFRAS))
    }
}
