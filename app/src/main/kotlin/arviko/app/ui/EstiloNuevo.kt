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

/** Verde de «mejor precio», legible en los dos temas. */
@Composable
internal fun verdeAhorro(): Color = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) Color(0xFF69F0AE) else Color(0xFF1B7A3E)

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

/** Precio por unidad o, si no lo hay, el precio con su moneda. */
private fun precioPrincipal(f: FilaOferta): String = unitarioCorto(f) ?: "${importeTexto(f) ?: "?"} ${monedaTexto(f)}"

/** Arriba de los resultados: la mejor oferta, con ARVIKO sorprendido. */
@Composable
fun MejorPrecio(f: FilaOferta, alAbrir: () -> Unit, modifier: Modifier = Modifier) {
    val verde = verdeAhorro()
    val c = MaterialTheme.colorScheme
    Surface(color = c.secondaryContainer, contentColor = c.onSecondaryContainer, shape = RoundedCornerShape(20.dp),
        modifier = modifier.fillMaxWidth().saltoDeEntrada("mejor${f.ofertaId}").brillo("mejor${f.ofertaId}").clickable(onClickLabel = "Ver la oferta", onClick = alAbrir)
            .clearAndSetSemantics { contentDescription = "Mejor precio: ${f.producto}, ${precioPrincipal(f)}, en ${grupoCorto(f.grupo)}, ${fechaRelativa(f)}" }) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Mascota(Escena.SORPRESA, 60.dp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text("MEJOR PRECIO", style = MaterialTheme.typography.labelLarge, color = verde, fontWeight = FontWeight.Bold)
                Text(tituloOferta(f), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(precioPrincipal(f), style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = CIFRAS), fontWeight = FontWeight.ExtraBold)
                if (unitarioCorto(f) != null) importeTexto(f)?.let {
                    Text("$it ${monedaTexto(f)} en total", style = MaterialTheme.typography.bodySmall)
                }
                Text("${grupoCorto(f.grupo)} · ${fechaRelativa(f)}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * Oferta en fila compacta: producto, grupo y hora a la izquierda; precio a la derecha; debajo, una
 * barra que compara su precio con el más caro de las comparables (más corta = más barata).
 */
@Composable
fun FilaCompacta(f: FilaOferta, maximo: Double?, esMejor: Boolean, alAbrir: () -> Unit, alAnadir: (() -> Unit)?, enLista: Boolean,
                 modifier: Modifier = Modifier, zona: String? = null, bajo: Boolean = false,
                 nivel: arviko.motor.tendencias.NivelPrecio? = null) {
    val c = MaterialTheme.colorScheme
    val verde = verdeAhorro()
    val valor = valorComparable(f)
    val proporcion = if (maximo != null && valor != null && maximo > 0) (valor / maximo).toFloat().coerceIn(0.05f, 1f) else null
    // Pantalla estrecha o letra muy grande: el precio va debajo del nombre; al lado dejaría el nombre sin ancho
    // y sus letras saldrían una debajo de otra.
    val apilar = pocoAncho()
    val precio: @Composable () -> Unit = {
        importeTexto(f)?.let { Text("$it", style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = CIFRAS), fontWeight = FontWeight.ExtraBold) }
        Text(unitarioCorto(f) ?: monedaTexto(f), style = MaterialTheme.typography.labelMedium, color = c.secondary, fontWeight = FontWeight.Bold)
    }
    Surface(color = c.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clickable(onClickLabel = "Ver la oferta", onClick = alAbrir).padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 8.dp)
                .semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                if (!apilar) IconoCategoria(f.categoria, Modifier.padding(end = 10.dp), tamano = 36.dp)
                Column(Modifier.weight(1f)) {
                    Text(tituloOferta(f), style = MaterialTheme.typography.titleSmall, maxLines = if (apilar) 3 else 2, overflow = TextOverflow.Ellipsis)
                    if (apilar) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.Bottom) { precio() }
                    val nueva = esNueva(f)
                    val marcaNivel = nivel == arviko.motor.tendencias.NivelPrecio.BARATO || nivel == arviko.motor.tendencias.NivelPrecio.CARO
                    if (bajo || nueva || marcaNivel || posiblementeVendido(f)) androidx.compose.foundation.layout.FlowRow(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val a = LocalAvisos.current
                        if (bajo) Etiqueta("Bajó", Iconos.Abajo, verde.copy(alpha = 0.16f), verde, Modifier.caidaRebote("bajo${f.ofertaId}"))
                        if (nueva) Etiqueta("Nuevo hoy", null, c.secondaryContainer, c.onSecondaryContainer)
                        EtiquetaNivel(nivel)
                        if (posiblementeVendido(f)) Etiqueta("¿Vendido?", null, a.dudosoFondo, a.dudosoTexto)
                    }
                    Text(listOfNotNull(grupoCorto(f.grupo), zona, fechaRelativa(f)).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (proporcion != null) Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                        .background(c.surfaceContainerHighest).clearAndSetSemantics { }) {
                        Box(Modifier.fillMaxWidth(proporcion).height(6.dp).clip(RoundedCornerShape(3.dp)).background(if (esMejor) verde else c.primary))
                    }
                }
                if (!apilar) Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 10.dp)) { precio() }
            }
            if (alAnadir != null) IconButton(onClick = alAnadir) {
                Icon(if (enLista) Iconos.Hecho else Iconos.Mas, if (enLista) "Quitar de la lista" else "Añadir a la lista", tint = c.primary)
            }
        }
    }
}

/**
 * Para quien sigue con el estilo clásico: se le ofrece probar el nuevo UNA vez. Nunca se cambia solo;
 * se puede volver al clásico en Ajustes → Apariencia.
 */
@Composable
fun TarjetaProbarEstilo(app: ArvikoApp) {
    var ver by remember { mutableStateOf(!Estilo.nuevo && !app.ajustes.estiloOfrecido) }
    if (!ver) return
    val c = MaterialTheme.colorScheme
    Surface(color = c.secondaryContainer, contentColor = c.onSecondaryContainer, shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mascota(Escena.SALUDO, 48.dp)
                Column(Modifier.padding(start = 10.dp)) {
                    Text("¿Pruebas el estilo nuevo?", style = MaterialTheme.typography.titleMedium)
                    Text("Destaca el mejor precio y ordena la lista por vendedor. Puedes volver al de siempre en Ajustes → Apariencia.",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { app.ajustes.estiloOfrecido = true; ver = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("No, gracias") }
                Button(onClick = { Estilo.elegir(app, true); ver = false }, modifier = Modifier.hundir().heightIn(min = 48.dp)) { Text("Probarlo") }
            }
        }
    }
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
