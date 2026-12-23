package arviko.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import arviko.datos.FilaOferta
import arviko.datos.RepositorioOfertas
import arviko.motor.tendencias.NivelPrecio

/** Marca de estado que va delante del grupo en la fila: «La más barata», «Bajó de precio», «Precio alto»… */
internal enum class EstadoFila { MAS_BARATA, BAJO, BUEN_PRECIO, PRECIO_ALTO }

internal fun estadoDeFila(esMejor: Boolean, bajo: Boolean, nivel: NivelPrecio?): EstadoFila? = when {
    esMejor -> EstadoFila.MAS_BARATA
    bajo -> EstadoFila.BAJO
    nivel == NivelPrecio.CARO -> EstadoFila.PRECIO_ALTO
    nivel == NivelPrecio.BARATO -> EstadoFila.BUEN_PRECIO
    else -> null
}

/** Texto de estado de una fila; «Nuevo hoy» se queda como etiqueta aparte. */
internal fun textoDeEstado(e: EstadoFila): String = when (e) {
    EstadoFila.MAS_BARATA -> "La más barata"
    EstadoFila.BAJO -> "Bajó de precio"
    EstadoFila.BUEN_PRECIO -> "Buen precio"
    EstadoFila.PRECIO_ALTO -> "Precio alto"
}

/**
 * Fila de oferta del rediseño (boceto «Resultados»): dibujo del producto, nombre, estado + grupo + fecha, precio
 * y un solo botón «+». Guardar, comparar, contactar, avisar y compartir están en el detalle.
 * Las etiquetas de aviso (medicamento, dudoso, combo, caja…) siguen saliendo debajo, como antes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OfertaFila(f: FilaOferta, alAbrir: () -> Unit, alAnadir: (() -> Unit)?, enLista: Boolean, modifier: Modifier = Modifier,
               esMejor: Boolean = false, destacada: Boolean = false, veces: Int = 1, zona: String? = null, bajo: Boolean = false,
               nivel: NivelPrecio? = null) {
    val c = MaterialTheme.colorScheme
    val avisos = LocalAvisos.current
    val verde = verdeAhorro(); val ambar = ambarAviso()
    val estado = estadoDeFila(esMejor, bajo, nivel)
    val apilar = pocoAncho()
    val nueva = esNueva(f)
    val enCasa = androidx.compose.runtime.remember(f.ofertaId, f.detalles) { precioEnCasa(f) }
    val detalles = androidx.compose.runtime.remember(f.detalles, f.categoria) { detallesParaMostrar(f).filter { it.tipo in TIPOS_EN_TARJETA }.take(3) }
    val sinPrecio = f.precioCentimos == null
    val extranjera = f.moneda != null && f.moneda != "CUP"
    val precio: @Composable () -> Unit = {
        Column(horizontalAlignment = if (apilar) Alignment.Start else Alignment.End, modifier = Modifier.padding(top = if (apilar) 4.dp else 0.dp)) {
            if (sinPrecio) Text(if (f.categoria == "divisas") "Tasa no indicada" else "Sin precio", fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
            else {
                val importe = importeTexto(f) ?: "?"
                Text(if (extranjera) "$importe ${monedaTexto(f)}" else importe,
                    style = TextStyle(fontSize = if (destacada) 20.sp else 15.5.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp, fontFeatureSettings = CIFRAS),
                    color = if (destacada) c.secondary else c.onSurface)
                val segunda = if (extranjera) equivalenteCup(f)?.substringBefore(" (")?.trim() ?: unitarioCorto(f) else unitarioCorto(f) ?: monedaTexto(f)
                if (segunda != null) Text(segunda, fontSize = 11.5.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    val resumen = "${tituloOferta(f)}, " + (if (sinPrecio) "sin precio" else "${importeTexto(f)} ${monedaTexto(f)}") + ", ${grupoCorto(f.grupo)}, ${fechaRelativa(f)}"
    Row(modifier.fillMaxWidth().heightIn(min = if (destacada) 78.dp else 58.dp).clip(RoundedCornerShape(12.dp))
        .background(if (destacada) c.primaryContainer else c.surfaceContainer),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClickLabel = "Ver la oferta", onClick = alAbrir).padding(start = 7.dp, top = 8.dp, bottom = 8.dp)
            .semantics(mergeDescendants = true) { contentDescription = resumen }, verticalAlignment = Alignment.CenterVertically) {
            if (!apilar) DibujoProducto(f.base, f.categoria, Modifier.padding(end = 11.dp), lado = if (destacada) 56.dp else 42.dp)
            Column(Modifier.weight(1f)) {
                Text(tituloOferta(f), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp,
                    maxLines = if (apilar) 3 else 2, overflow = TextOverflow.Ellipsis)
                if (apilar) precio()
                RepositorioOfertas.accionDivisa(f)?.let { accion ->
                    Text(accion, fontSize = 12.sp, color = if (f.tipo == "COMPRA") c.secondary else c.primary, modifier = Modifier.padding(top = 2.dp))
                }
                val cantidad = cantidadTexto(f)
                val resto = listOfNotNull(cantidad, grupoCorto(f.grupo), zona, fechaRelativa(f), if (veces > 1) "×$veces" else null).joinToString(" · ")
                val lineaEstado: @Composable () -> Unit = {
                    if (estado != null) Text(textoDeEstado(estado), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                        color = if (estado == EstadoFila.PRECIO_ALTO) ambar else verde,
                        modifier = (if (estado == EstadoFila.BAJO) Modifier.caidaRebote("bajo${f.ofertaId}") else Modifier).padding(end = 7.dp))
                    Text(resto, fontSize = 12.sp, color = c.onSurfaceVariant, maxLines = if (apilar) 3 else 2, overflow = TextOverflow.Ellipsis)
                }
                // Con letra grande el estado y la fecha no caben en una línea: se apilan para no partir palabras.
                if (apilar) Column(Modifier.padding(top = 2.dp)) { lineaEstado() } else FlowRow(Modifier.padding(top = 2.dp)) { lineaEstado() }
                val hayEtiquetas = nueva || enCasa != null || detalles.isNotEmpty() || f.esMedicamento || f.precioDudoso ||
                    (f.tipo == "COMPRA" && f.categoria != "divisas") || f.disponibilidad == "NO_DISPONIBLE" || posiblementeVendido(f) || f.esCombo || porCaja(f)
                if (hayEtiquetas) FlowRow(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (nueva) Etiqueta("Nuevo hoy", null, c.primaryContainer, c.secondary)
                    enCasa?.let { Etiqueta(textoEnCasa(it), null, avisos.neutroFondo, avisos.neutroTexto) }
                    if (f.medicamentoControlado) Etiqueta("Medicamento controlado", Iconos.Aviso, avisos.medicamentoFondo, avisos.medicamentoTexto)
                    else if (f.esMedicamento) Etiqueta("Medicamento", Iconos.Aviso, avisos.medicamentoFondo, avisos.medicamentoTexto)
                    if (f.precioDudoso) Etiqueta("Precio dudoso", Iconos.Aviso, avisos.dudosoFondo, avisos.dudosoTexto)
                    if (f.tipo == "COMPRA" && f.categoria != "divisas") Etiqueta("Busca comprar", Iconos.Compra, c.primaryContainer, c.secondary)
                    if (f.disponibilidad == "NO_DISPONIBLE") Etiqueta("Agotado", null, avisos.neutroFondo, avisos.neutroTexto)
                    else if (posiblementeVendido(f)) Etiqueta("Posiblemente vendido", Iconos.Aviso, avisos.dudosoFondo, avisos.dudosoTexto)
                    if (f.esCombo) Etiqueta("Combo: un precio para todo", null, avisos.neutroFondo, avisos.neutroTexto)
                    if (porCaja(f)) Etiqueta("Precio por caja", null, avisos.neutroFondo, avisos.neutroTexto)
                    detalles.forEach { EtiquetaDetalle(it) }
                }
            }
            if (!apilar) Box(Modifier.padding(start = 10.dp).widthIn(max = 150.dp)) { precio() }
        }
        if (alAnadir != null) Box(Modifier.size(width = 48.dp, height = 56.dp).clickable(onClickLabel = if (enLista) "Quitar de la lista" else "Añadir a la lista", onClick = alAnadir),
            contentAlignment = Alignment.Center) {
            Icon(if (enLista) Iconos.Hecho else Iconos.Mas, if (enLista) "Quitar ${f.producto} de la lista" else "Añadir ${f.producto} a la lista de la compra",
                Modifier.size(19.dp), tint = if (enLista) verde else c.onSurfaceVariant)
        }
    }
}

/** Campo de búsqueda del boceto: caja alta de 50 dp con el botón azul de 40 dp dentro. */
@Composable
fun CampoBusqueda(texto: String, alCambiar: (String) -> Unit, alBuscar: () -> Unit, alBorrar: () -> Unit, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(14.dp)).background(c.surfaceContainerHigh).padding(start = 14.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).padding(vertical = 8.dp), contentAlignment = Alignment.CenterStart) {
            if (texto.isEmpty()) Text("¿Qué buscas? «arroz hasta 3000»", fontSize = 16.sp, fontWeight = FontWeight.Medium, color = c.onSurfaceVariant,
                modifier = Modifier.clearAndSetSemantics { })
            BasicTextField(texto, alCambiar, Modifier.fillMaxWidth().semantics { contentDescription = "Buscar ofertas" }, singleLine = true,
                textStyle = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = c.onSurface), cursorBrush = SolidColor(c.secondary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { alBuscar() }))
        }
        if (texto.isNotEmpty()) Box(Modifier.size(44.dp).clickable(onClickLabel = "Borrar lo escrito", onClick = alBorrar), contentAlignment = Alignment.Center) {
            Icon(Iconos.Cerrar, "Borrar", Modifier.size(18.dp), tint = c.onSurfaceVariant)
        }
        Box(Modifier.size(44.dp).clickable(onClickLabel = "Buscar", onClick = alBuscar), contentAlignment = Alignment.Center) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(11.dp)).background(c.primary), contentAlignment = Alignment.Center) {
                Icon(Iconos.Buscar, "Buscar", Modifier.size(20.dp), tint = Color.White)
            }
        }
    }
}

/** Título de sección del boceto: 15 sp seminegrita, con un enlace opcional a la derecha. */
@Composable
fun TituloSeccion(texto: String, modifier: Modifier = Modifier, derecha: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, top = 15.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(texto, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp, modifier = Modifier.weight(1f).semantics { heading() })
        derecha()
    }
}
