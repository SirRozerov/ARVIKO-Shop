package arviko.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import arviko.app.ArvikoApp
import arviko.datos.FilaOferta

/**
 * Estilo nuevo de Buscar, Lista y Tendencias (maquetas «B» elegidas por el proyecto, 4 dic 2026).
 * Solo cambia cómo se ve: los datos, la búsqueda y las acciones son las mismas que en el clásico.
 * El clásico se mantiene para quien ya usaba la app; se pensará quitarlo en versiones futuras.
 */
object Estilo {
    var nuevo by mutableStateOf(false)

    fun elegir(app: ArvikoApp, nuevo: Boolean) {
        this.nuevo = nuevo
        app.ajustes.estilo = if (nuevo) "nuevo" else "clasico"
        app.ajustes.estiloOfrecido = true
    }
}

/** Verde de «bueno» (#4ADE9A en oscuro, #0B7A4B en claro, del boceto). */
@Composable
internal fun verdeAhorro(): Color = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFF4ADE9A) else Color(0xFF0B7A4B)

/** Lo mismo que [verdeAhorro] para código fuera del paquete de pantallas (Telegram). */
@Composable
fun verdeAhorroColor(): Color = verdeAhorro()

/** Ámbar de «alto» o «cuidado» (#FFC94D en oscuro, #8A5A00 en claro). */
@Composable
internal fun ambarAviso(): Color = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFFFFC94D) else Color(0xFF8A5A00)

/** Valor para comparar ofertas: el precio por unidad si lo hay; si no, el precio. Null: no se puede comparar. */
internal fun valorComparable(f: FilaOferta): Double? = f.precioUnitario ?: f.precioCentimos?.let { it / 100.0 }

/** Ofertas comparables entre sí: misma moneda y misma unidad (no se compara una libra con un litro). */
internal fun claveComparable(f: FilaOferta): String? =
    if (valorComparable(f) == null || f.tipo == "COMPRA") null else "${f.moneda}|${if (f.precioUnitario != null) f.unidadBase else "total"}"

/**
 * La mejor oferta para destacar arriba: la más barata del grupo comparable más grande. Solo si hay al
 * menos 2 comparables (si no, no hay con qué comparar). Devuelve la oferta y el valor más alto del grupo.
 */
internal fun mejorPrecio(filas: List<FilaOferta>): Pair<FilaOferta, Double>? {
    val grupo = filas.filter { claveComparable(it) != null }.groupBy { claveComparable(it)!! }.values.maxByOrNull { it.size } ?: return null
    if (grupo.size < 2) return null
    val mejor = grupo.minBy { valorComparable(it)!! }
    return mejor to grupo.maxOf { valorComparable(it)!! }
}

/** Barra de avance de la lista: «3 de 7 comprados». */
@Composable
fun AvanceCompra(hechos: Int, total: Int, modifier: Modifier = Modifier) {
    if (total == 0) return
    val c = MaterialTheme.colorScheme
    val avance by androidx.compose.animation.core.animateFloatAsState((hechos.toFloat() / total).coerceIn(0f, 1f),
        if (sinAnimaciones()) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(500), label = "avance")
    Column(modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text("$hechos de $total comprados", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(c.surfaceContainerHighest)) {
            Box(Modifier.fillMaxWidth(avance).height(10.dp).clip(RoundedCornerShape(5.dp)).background(c.secondary))
        }
    }
}

/** Cabecera de un vendedor (grupo) en la lista nueva. */
@Composable
fun CabeceraVendedor(grupo: String, cosas: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp).semantics { contentDescription = "En ${grupoCorto(grupo)}: $cosas" },
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Iconos.Compra, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.secondary)
        Text("  " + grupoCorto(grupo), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(if (cosas == 1) "1 cosa" else "$cosas cosas", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
