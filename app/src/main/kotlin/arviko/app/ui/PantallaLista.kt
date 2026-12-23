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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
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
    var enlaces by remember { mutableStateOf<Map<Long, String>>(emptyMap()) }
    var elegirContacto by remember { mutableStateOf<List<ElementoListaEntidad>?>(null) }
    fun recargar() = alcance.launch {
        lista = app.compras.lista(); enlaces = runCatching { app.compras.enlaces() }.getOrDefault(emptyMap()); noDisponibles = app.guardados.noDisponibles()
        masBaratas = runCatching { app.compras.masBaratas(lista) }.getOrDefault(emptyMap())
    }
    LaunchedEffect(app.tareas.terminadas) { recargar() }
    val avisos = remember { androidx.compose.material3.SnackbarHostState() }
    var lluvia by remember { mutableStateOf(0) }
    var compartiendo by remember { mutableStateOf(false) }
    val agotados = lista.filter { noDisponibles[Triple(it.grupoId, it.mensajeIdOrigen, it.indice)] == "AGOTADA" }.map { it.id }.toSet()
    val total = RepositorioCompras.total(lista, agotados)
    val textoLista = { RepositorioCompras.textoLista(lista, ::importe, ::nombreProducto) }

    val filaLista: @Composable (ElementoListaEntidad, Modifier) -> Unit = { e, mod ->
        FilaDeLista(e, mod,
            masBarata = masBaratas[e.id],
            noDisponible = noDisponibles[Triple(e.grupoId, e.mensajeIdOrigen, e.indice)],
            alMarcar = { v ->
                if (v && lista.all { it.id == e.id || it.hecho }) lluvia++
                alcance.launch { app.compras.marcar(e.id, v); recargar() }
            },
            alCambiar = { d ->
                lista = lista.map { if (it.id == e.id) it.copy(unidades = (it.unidades + d).coerceIn(1, 99)) else it }
                alcance.launch { app.compras.cambiarUnidades(e.id, d); recargar() }
            },
            alQuitar = {
                val borrado = lista.firstOrNull { it.id == e.id } ?: e
                lista = lista.filter { it.id != e.id }
                alcance.launch {
                    app.compras.quitar(e.id)
                    val r = avisos.showSnackbar("Quitaste ${nombreProducto(e.producto)}", "Deshacer", duration = androidx.compose.material3.SnackbarDuration.Short)
                    if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) app.compras.restaurar(borrado)
                    recargar()
                }
            })
    }
    val densidad = androidx.compose.ui.platform.LocalDensity.current
    var altoTotal by remember { mutableStateOf(0.dp) }
    androidx.compose.foundation.layout.Box(modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = if (lista.isEmpty()) LocalMargenBarra.current else 12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        item {
            Encabezado("Lista", cuenta = if (lista.isEmpty()) null else if (lista.size == 1) "1 cosa" else "${lista.size} cosas", ayuda = Ayuda.LISTA,
                acciones = {
                    if (lista.isNotEmpty()) androidx.compose.foundation.layout.Box(Modifier.size(48.dp).clickable(onClickLabel = "Compartir la lista") { compartiendo = true },
                        contentAlignment = Alignment.Center) { Icon(Iconos.Compartir, "Compartir la lista", Modifier.size(22.dp), tint = c.onSurfaceVariant) }
                })
        }
        if (lista.isEmpty()) item { Vacio("Tu lista está vacía", "Cuando veas una oferta que te interese, toca el «+» o ábrela y pulsa «A la lista».", Escena.COMPRAR) }
        // Todo comprado: ARVIKO lo celebra.
        if (lista.isNotEmpty() && lista.all { it.hecho }) item {
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Mascota(remember { Escena.baileAlAzar(null) }, 96.dp)
                Text("¡Lo compraste todo!", style = MaterialTheme.typography.titleMedium)
            }
        }
        lista.groupBy { it.grupo }.forEach { (grupo, cosas) ->
            item(key = "v$grupo") {
                val conEnlace = cosas.filter { it.id in enlaces }
                TituloSeccion(grupoCorto(grupo), derecha = {
                    if (conEnlace.isNotEmpty()) TextButton(onClick = {
                        if (conEnlace.size == 1) abrirTelegram(contexto, enlaces.getValue(conEnlace.single().id)) else elegirContacto = conEnlace
                    }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Contactar") }
                })
            }
            items(cosas, key = { it.id }) { e -> filaLista(e, if (Animaciones.reducir) Modifier else Modifier.animateItem()) }
        }
        if (lista.any { it.hecho }) item {
            TextButton(onClick = { alcance.launch { app.compras.quitarHechos(); recargar() } }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Quitar lo comprado") }
        }
    }
    if (lista.isNotEmpty()) androidx.compose.foundation.layout.Box(Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = LocalMargenBarra.current)
        .onSizeChanged { altoTotal = with(densidad) { it.height.toDp() } }) {
        TotalLista(total, agotados.isNotEmpty())
    }
    }
    androidx.compose.material3.SnackbarHost(avisos, Modifier.align(Alignment.BottomCenter).padding(bottom = if (lista.isNotEmpty()) altoTotal + LocalMargenBarra.current + 16.dp else LocalMargenBarra.current + 8.dp))
    LluviaMonedas(lluvia, Modifier.matchParentSize())
    }
    elegirContacto?.let { opciones ->
        androidx.compose.material3.AlertDialog(onDismissRequest = { elegirContacto = null },
            title = { Text("¿Con qué anuncio?") },
            text = { Column { opciones.forEach { o ->
                TextButton(onClick = { elegirContacto = null; enlaces[o.id]?.let { abrirTelegram(contexto, it) } }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(nombreProducto(o.producto), modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Start)
                }
            } } },
            confirmButton = { TextButton(onClick = { elegirContacto = null }) { Text("Cancelar") } })
    }
    if (compartiendo) HojaCompartirLista(app, lista, total, agotados, textoLista, alCerrar = { compartiendo = false })
}

private fun abrirTelegram(c: android.content.Context, url: String) {
    val ok = runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }.isSuccess
    if (!ok) android.widget.Toast.makeText(c, "No hay ninguna app para abrir Telegram en este teléfono.", android.widget.Toast.LENGTH_LONG).show()
}

/** El total fijo abajo: lámina azul con ARVIKO y su carrito. */
@Composable
private fun TotalLista(total: arviko.datos.TotalLista, sinAgotados: Boolean) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF0B3FA6)).padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).heightIn(max = if (pocoAncho()) 120.dp else 170.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            Text("Total por comprar", fontSize = 13.sp, color = Color(0xFFCFE0FF))
            total.porMoneda.forEach { (m, v) ->
                androidx.compose.runtime.key(m) { Text(importeContando(v) + " " + m, style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, fontFeatureSettings = CIFRAS), color = Color.White) }
            }
            // Todo junto en CUP y en USD, con la tasa que se use.
            val tasa = Conversion.tasaUsdLista()
            val resto = if (sinAgotados) ", sin contar lo agotado" else ""
            if (tasa != null && total.porMoneda.keys.all { it == "CUP" || it == "USD" } && total.porMoneda.isNotEmpty()) {
                val (t, origen) = tasa
                val enCup = (total.porMoneda["CUP"] ?: 0.0) + (total.porMoneda["USD"] ?: 0.0) * t
                if (total.porMoneda.size > 1 || total.porMoneda.containsKey("CUP")) {
                    Text("≈ " + importe(enCup / t) + " USD$resto · en total ≈ " + importe(enCup) + " CUP", fontSize = 13.sp, color = Color(0xFFCFE0FF))
                    Text("A " + importe(t) + " CUP por USD (" + origen + ")", fontSize = 12.sp, color = Color(0xFFCFE0FF))
                } else if (resto.isNotEmpty()) Text(resto.removePrefix(", ").replaceFirstChar(Char::uppercase), fontSize = 13.sp, color = Color(0xFFCFE0FF))
            } else if (tasa == null && total.porMoneda.isNotEmpty())
                Text("Total en CUP y USD: tasa sin configurar (Ajustes → Precios y unidades)$resto.", fontSize = 12.sp, color = Color(0xFFCFE0FF))
            else if (resto.isNotEmpty()) Text(resto.removePrefix(", ").replaceFirstChar(Char::uppercase), fontSize = 13.sp, color = Color(0xFFCFE0FF))
            if (total.sinPrecio > 0) Text("${total.sinPrecio} sin precio", fontSize = 12.sp, color = Color(0xFFCFE0FF))
        }
        Mascota(Escena.COMPRAR, 80.dp)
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
                         noDisponible: String? = null, alMarcar: (Boolean) -> Unit, alCambiar: (Int) -> Unit, alQuitar: () -> Unit) {
    val c = MaterialTheme.colorScheme
    // Con la casilla y los dos botones, en menos de 400 el nombre se queda sin sitio junto al precio.
    val apilar = anchoEnLetras() < 400f
    val categoria = remember(e.producto) { categoriaDe(e.producto) }
    val precio: @Composable () -> Unit = {
        e.precioCentimos?.let {
            Text(androidx.compose.ui.text.buildAnnotatedString {
                append(importe(it * e.unidades / 100.0))
                e.moneda?.let { m -> append(" "); pushStyle(androidx.compose.ui.text.SpanStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, color = c.onSurfaceVariant)); append(m); pop() }
            }, style = TextStyle(fontSize = 15.5.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = CIFRAS), maxLines = 1)
        }
    }
    val cantidad: @Composable () -> Unit = {
            Row(Modifier.clip(RoundedCornerShape(10.dp)).background(c.surfaceContainerHigh), verticalAlignment = Alignment.CenterVertically) {
                val uno = e.unidades <= 1
                Box(Modifier.size(48.dp, 48.dp).then(if (uno) Modifier else Modifier.clickable(onClickLabel = "Una unidad menos") { alCambiar(-1) })
                    .semantics { if (uno) disabled() }, contentAlignment = Alignment.Center) {
                    Icon(Iconos.Menos, "Una unidad menos", Modifier.size(18.dp), tint = if (uno) c.onSurfaceVariant.copy(alpha = 0.35f) else c.onSurface)
                }
                Text("${e.unidades}", fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min = 20.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = TextStyle(fontFeatureSettings = CIFRAS))
                Box(Modifier.size(48.dp, 48.dp).clickable(onClickLabel = "Una unidad más") { alCambiar(1) }, contentAlignment = Alignment.Center) {
                    Icon(Iconos.Mas, "Una unidad más", Modifier.size(18.dp), tint = c.onSurface)
                }
            }
    }
    Row(mod.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceContainer).padding(start = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clickable(onClickLabel = if (e.hecho) "Marcar como pendiente" else "Marcar como comprado",
            role = androidx.compose.ui.semantics.Role.Checkbox) { alMarcar(!e.hecho) }.semantics { stateDescription = if (e.hecho) "Comprado" else "Pendiente" },
            contentAlignment = Alignment.Center) {
            Box(Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(if (e.hecho) c.primary else Color.Transparent)
                .border(if (e.hecho) 0.dp else 2.dp, c.onSurfaceVariant, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                if (e.hecho) Icon(Iconos.Hecho, null, Modifier.size(16.dp), tint = Color.White)
            }
        }
        if (anchoEnLetras() >= 330f) DibujoProducto(e.producto, categoria, Modifier.padding(end = 10.dp), lado = 38.dp)
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            val trazo = androidx.compose.animation.core.animateFloatAsState(if (e.hecho) 1f else 0f,
                if (sinAnimaciones()) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(350), label = "tachar")
            var medida by remember { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
            Text(nombreProducto(e.producto),
                fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold,
                onTextLayout = { medida = it },
                modifier = Modifier.tachado({ trazo.value }, { medida }, c.onSurfaceVariant),
                color = if (e.hecho) c.onSurfaceVariant else c.onSurface)
            if (apilar) precio()
            // Lista inteligente: dónde sale más barato esta semana.
            val barata = masBarata?.let { m -> "A " + (unitarioCorto(m) ?: (importe(m.precioCentimos!! / 100.0) + " CUP")) + " en ${grupoCorto(m.grupo)}" }
            if (noDisponible != null) Text(if (noDisponible == "AGOTADA") "Agotado" else "Ya no disponible: el anuncio se borró", fontSize = 12.sp, color = ambarAviso())
            else if (barata != null) Text(barata, fontSize = 12.sp, color = verdeAhorro())
            else Text(listOfNotNull(e.precioCentimos?.let { "${importe(it / 100.0)} ${e.moneda ?: ""}".trim() + " cada uno" }.takeIf { e.unidades > 1 }, grupoCorto(e.grupo)).joinToString(" · "),
                fontSize = 12.sp, color = c.onSurfaceVariant)
            if (apilar) Box(Modifier.padding(top = 2.dp)) { cantidad() }
        }
        if (!apilar) Column(Modifier.padding(start = 4.dp), horizontalAlignment = Alignment.End) { precio(); cantidad() }
        Box(Modifier.size(44.dp, 56.dp).clickable(onClickLabel = "Quitar de la lista", onClick = alQuitar), contentAlignment = Alignment.Center) {
            Icon(Iconos.Cerrar, "Quitar de la lista", Modifier.size(18.dp), tint = c.onSurfaceVariant)
        }
    }
}
