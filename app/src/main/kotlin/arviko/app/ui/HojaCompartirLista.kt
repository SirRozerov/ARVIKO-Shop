package arviko.app.ui

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import arviko.app.ArvikoApp
import arviko.app.FotoLista
import arviko.datos.TotalLista
import arviko.datos.entidades.ElementoListaEntidad
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** «Compartir la lista»: vista previa de la foto, «Como texto» (lo de siempre) y «Compartir foto». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HojaCompartirLista(app: ArvikoApp, lista: List<ElementoListaEntidad>, total: TotalLista, agotados: Set<Long>, textoLista: () -> String, alCerrar: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    val plan = remember(lista, agotados) {
        FotoLista.planificar(lista, agotados, fechaDeHoy(), ::importe, ::nombreProducto, Conversion.tasaUsdLista()?.first)
    }
    var vista by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var trabajando by remember { mutableStateOf(false) }
    var fallo by remember { mutableStateOf(false) }
    LaunchedEffect(plan) {
        vista = withContext(Dispatchers.Default) { runCatching { FotoLista.dibujar(contexto, plan, 0, 360) }.getOrNull() }
        if (vista == null) fallo = true
    }
    fun comoTexto() {
        runCatching { contexto.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, textoLista()), "Compartir lista")) }
    }
    ModalBottomSheet(onDismissRequest = alCerrar, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (c.surface.luminance() < 0.5f) Color(0xFF0A0D14) else c.surface, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp)) {
            Text("Compartir la lista", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 2.dp))
            Text("No salen vendedores, grupos ni teléfonos.", fontSize = 13.sp, color = c.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp))
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                val v = vista
                if (v != null) {
                    Image(v.asImageBitmap(), "Vista previa de la foto de la lista", Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)),
                        contentScale = androidx.compose.ui.layout.ContentScale.FillWidth)
                    if (plan.paginas.size > 1) Text("Son ${plan.paginas.size} fotos; se comparten juntas.", fontSize = 13.sp, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                } else if (!fallo) Row(Modifier.fillMaxWidth().heightIn(min = 160.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator() }
                if (fallo) Text("No pude preparar la foto en este teléfono. Puedes compartir la lista como texto.", fontSize = 14.sp, color = c.error, modifier = Modifier.padding(bottom = 6.dp))
            }
            val botonTexto: @Composable (Modifier) -> Unit = { m ->
                Row(m.heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceContainerHigh)
                    .clickable(onClickLabel = "Compartir la lista como texto") { comoTexto(); alCerrar() },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Text("Como texto", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            val botonFoto: @Composable (Modifier) -> Unit = { m ->
                Row(m.heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(if (trabajando) c.surfaceContainerHigh else c.primary)
                    .clickable(enabled = !trabajando && !fallo, onClickLabel = "Compartir la foto de la lista") {
                        trabajando = true
                        alcance.launch {
                            val archivos = withContext(Dispatchers.Default) { runCatching { FotoLista.guardar(contexto, plan) }.getOrNull() }
                            trabajando = false
                            if (archivos == null) fallo = true
                            else if (runCatching { FotoLista.compartir(contexto, archivos) }.isSuccess) alCerrar() else fallo = true
                        }
                    }, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    if (trabajando) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                    else { Icon(Iconos.Compartir, null, Modifier.size(18.dp), tint = Color.White); Spacer(Modifier.width(8.dp)) }
                    Text(if (trabajando) "Preparando…" else "Compartir foto", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
            // Con letra grande en pantalla pequeña los dos botones no caben en fila: uno bajo otro, sin partir palabras.
            if (pocoAncho()) Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                botonFoto(Modifier.fillMaxWidth()); botonTexto(Modifier.fillMaxWidth())
            } else Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                botonTexto(Modifier.weight(1f)); botonFoto(Modifier.weight(1.3f))
            }
        }
    }
}

/** «22 de diciembre» en la hora de Cuba. */
internal fun fechaDeHoy(): String {
    val h = arviko.motor.modelo.DiaCuba.hoy()
    val mes = h.month.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.forLanguageTag("es"))
    return "${h.dayOfMonth} de $mes"
}
