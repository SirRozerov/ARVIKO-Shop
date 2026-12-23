@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package arviko.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import arviko.app.ArvikoApp
import arviko.datos.ComparacionDatos
import arviko.datos.FilaOferta
import arviko.datos.GrupoComparacion

/** Del más barato al más caro, sin mezclar monedas ni magnitudes (kg con litros). */
@Composable
fun PantallaComparar(app: ArvikoApp, producto: String, alVolver: () -> Unit, modifier: Modifier = Modifier) {
    var c by remember { mutableStateOf<ComparacionDatos?>(null) }
    LaunchedEffect(producto) { c = app.repositorio.comparar(producto) }
    val colores = MaterialTheme.colorScheme

    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = LocalMargenBarra.current), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = alVolver) { Icon(Iconos.Atras, contentDescription = "Volver") }
                Column(Modifier.padding(start = 4.dp).weight(1f)) {
                    Text("Comparar", style = MaterialTheme.typography.labelLarge, color = colores.onSurfaceVariant)
                    Text(nombreProducto(producto), fontSize = 22.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = (-0.5).sp)
                }
                DibujoProducto(producto, categoriaDe(producto), lado = 48.dp)
            }
        }
        val comp = c
        when {
            comp == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            comp.grupos.isEmpty() -> item {
                Text("No hay ofertas comparables (les falta precio, moneda o cantidad).", color = colores.onSurfaceVariant)
            }
            else -> comp.grupos.forEach { g -> item { TablaGrupo(g) } }
        }
        if (comp != null && comp.noComparables.isNotEmpty()) item {
            Text(if (comp.noComparables.size == 1) "1 oferta sin precio, moneda o cantidad: no se puede comparar."
                else "${comp.noComparables.size} ofertas sin precio, moneda o cantidad: no se pueden comparar.",
                style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
        }
    }
}

@Composable
internal fun TablaGrupo(g: GrupoComparacion) {
    val colores = MaterialTheme.colorScheme
    val minimo = g.filas.firstOrNull()?.precioUnitario
    val maximo = g.filas.mapNotNull { it.precioUnitario }.maxOrNull()
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = colores.surfaceContainer)) {
        Column(Modifier.padding(vertical = 8.dp)) {
            Text("En ${g.moneda} por ${if (g.unidadBase == "kg") (if (Peso.librasEnListas) "libra" else "kg") else unidadNombre(g.unidadBase)}", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            g.filas.forEachIndexed { i, f ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colores.outlineVariant)
                FilaComparacion(f, masBarata = i == 0, orden = i,
                    proporcion = f.precioUnitario?.let { p -> maximo?.takeIf { it > 0 }?.let { (p / it).toFloat().coerceIn(0.04f, 1f) } },
                    diferencia = if (i > 0 && minimo != null && minimo > 0 && f.precioUnitario != null) (f.precioUnitario!! / minimo - 1) * 100 else null)
            }
        }
    }
}

@Composable
private fun FilaComparacion(f: FilaOferta, masBarata: Boolean, orden: Int, proporcion: Float?, diferencia: Double?) {
    val colores = MaterialTheme.colorScheme
    val avisos = LocalAvisos.current
    val contenido = @Composable {
        Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (masBarata) {
                        Icon(Iconos.Estrella, contentDescription = null, tint = colores.secondary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(f.precioUnitario?.let { unitarioCorto(f, Peso.librasEnListas) } ?: "—", style = MaterialTheme.typography.titleMedium,
                        color = if (masBarata) colores.onSecondaryContainer else colores.onSurface)
                }
                Text(listOfNotNull(importeTexto(f)?.let { "$it ${monedaTexto(f)}" }, cantidadTexto(f)).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                Text("${grupoCorto(f.grupo)} · ${fechaRelativa(f)}", style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                if (f.precioDudoso || f.esMedicamento) androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (f.precioDudoso) Etiqueta("Precio dudoso", Iconos.Aviso, avisos.dudosoFondo, avisos.dudosoTexto)
                    if (f.esMedicamento) Etiqueta("Medicamento", Iconos.Aviso, avisos.medicamentoFondo, avisos.medicamentoTexto)
                }
            }
            when {
                masBarata -> Text("Más barato", style = MaterialTheme.typography.labelLarge, color = colores.secondary, textAlign = TextAlign.End,
                    modifier = Modifier.sello("sello${f.ofertaId}", retraso = 550))
                diferencia != null -> Text(porcentajeTexto(diferencia), style = MaterialTheme.typography.labelLarge,
                    color = colores.onSurfaceVariant, textAlign = TextAlign.End)
            }
        }
        if (proporcion != null) BarraComparacion(f.ofertaId, proporcion, orden, if (masBarata) colores.secondary else colores.primary)
        }
    }
    if (masBarata) Surface(color = colores.secondaryContainer, shape = RoundedCornerShape(14.dp),
        modifier = Modifier.padding(horizontal = 8.dp)) { contenido() }
    else contenido()
}

@Composable
private fun BarraComparacion(ofertaId: Long, proporcion: Float, orden: Int, color: androidx.compose.ui.graphics.Color) {
    val crece by unaVez("barra$ofertaId", retraso = 90 * orden.coerceAtMost(8), spec = androidx.compose.animation.core.tween(450))
    val fondo = MaterialTheme.colorScheme.surfaceContainerHighest
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp).height(6.dp)
        .clearAndSetSemantics { }) {
        val esquina = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        drawRoundRect(fondo, cornerRadius = esquina)
        drawRoundRect(color, size = androidx.compose.ui.geometry.Size(size.width * proporcion * crece, size.height), cornerRadius = esquina)
    }
}
