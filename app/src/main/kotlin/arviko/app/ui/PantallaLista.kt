@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package arviko.app.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import arviko.app.ArvikoApp
import arviko.datos.RepositorioCompras
import arviko.datos.entidades.ElementoListaEntidad
import kotlinx.coroutines.launch
import java.util.Locale

internal val ES_LISTA = Locale.forLanguageTag("es-ES")
internal fun importe(v: Double) = if (v % 1.0 == 0.0) String.format(ES_LISTA, "%,.0f", v) else String.format(ES_LISTA, "%,.2f", v)

/** Lista de la compra: lo que piensas comprar, con el total estimado por moneda. */
@Composable
fun PantallaLista(app: ArvikoApp, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val contexto = LocalContext.current
    val alcance = rememberCoroutineScope()
    var lista by remember { mutableStateOf<List<ElementoListaEntidad>>(emptyList()) }
    var noDisponibles by remember { mutableStateOf<Map<Triple<Long, Long, Int>, String>>(emptyMap()) }
    var masBaratas by remember { mutableStateOf<Map<Long, arviko.datos.FilaOferta>>(emptyMap()) }
    fun recargar() = alcance.launch {
        lista = app.compras.lista(); noDisponibles = app.guardados.noDisponibles()
        masBaratas = runCatching { app.compras.masBaratas(lista) }.getOrDefault(emptyMap())
    }
    LaunchedEffect(app.tareas.terminadas) { recargar() }
    var lluvia by remember { mutableStateOf(0) }
    val total = RepositorioCompras.total(lista)

    // Una cosa de la lista (igual en los dos estilos).
    val filaLista: @Composable (ElementoListaEntidad, Modifier) -> Unit = { e, mod ->
        FilaDeLista(e, mod,
            masBarata = masBaratas[e.id],
            noDisponible = noDisponibles[Triple(e.grupoId, e.mensajeIdOrigen, e.indice)],
            alMarcar = { v ->
                if (v && lista.all { it.id == e.id || it.hecho }) lluvia++
                alcance.launch { app.compras.marcar(e.id, v); recargar() }
            },
            alSumar = { alcance.launch { app.compras.unidades(e.id, e.unidades + 1); recargar() } },
            alQuitar = { alcance.launch { app.compras.quitar(e.id); recargar() } })
    }
    // Total, quitar lo comprado y compartir (igual en los dos estilos; en el nuevo va fijo abajo).
    val totalLista: @Composable (Modifier) -> Unit = { mod ->
        Column(mod.fillMaxWidth(), horizontalAlignment = Alignment.End) {
            Text("Total estimado", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
            total.porMoneda.forEach { (m, v) ->
                androidx.compose.runtime.key(m) { Text(importeContando(v) + " " + m, style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = CIFRAS), color = c.secondary) }
            }
            // Todo junto en CUP y en USD, con la tasa que se use.
            val tasa = Conversion.tasaUsdLista()
            if (tasa != null && total.porMoneda.keys.all { it == "CUP" || it == "USD" } && total.porMoneda.isNotEmpty()) {
                val (t, origen) = tasa
                val enCup = (total.porMoneda["CUP"] ?: 0.0) + (total.porMoneda["USD"] ?: 0.0) * t
                if (total.porMoneda.size > 1 || total.porMoneda.containsKey("CUP")) {
                    Text("En total ≈ " + importe(enCup) + " CUP · ≈ " + importe(enCup / t) + " USD",
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = CIFRAS), modifier = Modifier.padding(top = 6.dp))
                    Text("A " + importe(t) + " CUP por USD (" + origen + ")", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            } else if (tasa == null && total.porMoneda.isNotEmpty())
                Text("Total en CUP y USD: tasa sin configurar (escríbela en Ajustes → Precios y unidades).",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            if (total.sinPrecio > 0) Text("${total.sinPrecio} sin precio", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                if (lista.any { it.hecho }) TextButton(onClick = { alcance.launch { app.compras.quitarHechos(); recargar() } }) { Text("Quitar lo comprado") }
                Button(onClick = {
                    val texto = RepositorioCompras.textoLista(lista, ::importe, ::nombreProducto)
                    runCatching {
                        contexto.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texto), "Compartir lista"))
                    }
                }, modifier = Modifier.hundir()) { Icon(Iconos.Compartir, null, Modifier.size(18.dp)); Text("  Compartir") }
            }
        }
    }
    val nuevo = Estilo.nuevo && lista.isNotEmpty()
    androidx.compose.foundation.layout.Box(modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = if (nuevo) 200.dp else 12.dp)) {
        item { Encabezado("Lista de la compra", subtitulo = "Añade ofertas desde Buscar con el botón +.", escena = Escena.COMPRAR, ayuda = Ayuda.LISTA) }
        if (lista.isEmpty()) item { Vacio("Tu lista está vacía", "Cuando veas una oferta que te interese, tócala y pulsa «Añadir a la lista».", Escena.COMPRAR) }
        // Todo comprado: ARVIKO lo celebra.
        if (lista.isNotEmpty() && lista.all { it.hecho }) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Mascota(remember { Escena.baileAlAzar(null) }, 96.dp)
                Text("¡Lo compraste todo!", style = MaterialTheme.typography.titleMedium)
            }
        }
        if (nuevo) {
            // Estilo nuevo: avance de la compra y las cosas agrupadas por vendedor (grupo).
            item { AvanceCompra(lista.count { it.hecho }, lista.size, Modifier.padding(bottom = 4.dp)) }
            lista.groupBy { it.grupo }.forEach { (grupo, cosas) ->
                item(key = "v$grupo") { CabeceraVendedor(grupo, cosas.size) }
                item(key = "c$grupo") {
                    androidx.compose.material3.Surface(color = c.surfaceContainer, shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)) {
                        Column(Modifier.padding(horizontal = 8.dp)) {
                            cosas.forEachIndexed { i, e ->
                                if (i > 0) HorizontalDivider(color = c.outlineVariant)
                                androidx.compose.runtime.key(e.id) { filaLista(e, Modifier) }
                            }
                        }
                    }
                }
            }
        } else {
            items(lista, key = { it.id }) { e ->
                filaLista(e, if (Animaciones.reducir) Modifier else Modifier.animateItem())
                HorizontalDivider(color = c.outlineVariant)
            }
            if (lista.isNotEmpty()) item { totalLista(Modifier.padding(top = 16.dp)) }
        }
    }
    // Estilo nuevo: el total, siempre a la vista abajo.
    if (nuevo) androidx.compose.material3.Surface(color = c.surfaceContainerHigh, tonalElevation = 3.dp, shadowElevation = 6.dp,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
        Column(Modifier.heightIn(max = 260.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)) { totalLista(Modifier) }
    }
    LluviaMonedas(lluvia, Modifier.matchParentSize())
    }
}

/** El total cuenta hasta el valor nuevo cuando cambia; al abrir la lista sale ya puesto. */
@Composable
private fun importeContando(v: Double): String {
    val animado by androidx.compose.animation.core.animateFloatAsState(v.toFloat(),
        if (sinAnimaciones()) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(500), label = "total")
    return importe(if (animado == v.toFloat()) v else Math.round(animado).toDouble())
}

@Composable
internal fun FilaDeLista(e: ElementoListaEntidad, mod: Modifier = Modifier, masBarata: arviko.datos.FilaOferta? = null,
                         noDisponible: String? = null, alMarcar: (Boolean) -> Unit, alSumar: () -> Unit, alQuitar: () -> Unit) {
    val c = MaterialTheme.colorScheme
    // Con la casilla y los dos botones, en menos de 400 el nombre se queda sin sitio junto al precio.
    val apilar = anchoEnLetras() < 400f
    val precio: @Composable () -> Unit = {
        e.precioCentimos?.let {
            Text(importe(it * e.unidades / 100.0) + " " + (e.moneda ?: ""),
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = CIFRAS))
        }
    }
    Row(mod.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(e.hecho, alMarcar)
        Column(Modifier.weight(1f)) {
            val trazo = androidx.compose.animation.core.animateFloatAsState(if (e.hecho) 1f else 0f,
                if (sinAnimaciones()) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(350), label = "tachar")
            var medida by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
            Text((if (e.unidades > 1) "${e.unidades} × " else "") + nombreProducto(e.producto),
                style = MaterialTheme.typography.titleMedium,
                onTextLayout = { medida = it },
                modifier = Modifier.tachado({ trazo.value }, { medida }, c.onSurfaceVariant)
                    .semantics { if (e.hecho) stateDescription = "Comprado" },
                color = if (e.hecho) c.onSurfaceVariant else c.onSurface)
            if (apilar) precio()
            Text(grupoCorto(e.grupo), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            // Lista inteligente: dónde sale más barato esta semana.
            masBarata?.let { m ->
                Text("Más barato en ${grupoCorto(m.grupo)}: " + (unitarioCorto(m) ?: (importe(m.precioCentimos!! / 100.0) + " CUP")),
                    style = MaterialTheme.typography.labelMedium, color = c.secondary)
            }
            noDisponible?.let { m ->
                Text(if (m == "AGOTADA") "Agotado" else "Ya no disponible: el anuncio se borró",
                    style = MaterialTheme.typography.labelMedium, color = c.error)
            }
        }
        if (!apilar) precio()
        IconButton(onClick = alSumar) { Icon(Iconos.Mas, "Una unidad más", Modifier.size(18.dp)) }
        IconButton(onClick = alQuitar) { Icon(Iconos.Cerrar, "Quitar de la lista", Modifier.size(18.dp)) }
    }
}
