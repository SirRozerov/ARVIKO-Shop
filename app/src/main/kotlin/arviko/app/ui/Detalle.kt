@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package arviko.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.clickable
import arviko.app.ArvikoApp
import arviko.datos.FilaOferta
import arviko.datos.RepositorioOfertas
import arviko.datos.entidades.GrupoEntidad
import arviko.motor.busqueda.Orden
import arviko.motor.reglas.Detalle
import arviko.motor.reglas.DetectorDetalles
import arviko.motor.reglas.TipoDetalle
import kotlinx.coroutines.launch

/** Filtros de Buscar. Lo que se escribe en la búsqueda («hasta 3000») tiene prioridad. */
@Immutable
data class Filtros(
    val precioMin: Double? = null,
    val precioMax: Double? = null,
    val soloDomicilio: Boolean = false,
    val grupoId: Long? = null,
    /** Lo más reciente primero por defecto (decisión del proyecto, 3 dic 2026). */
    val orden: Orden = Orden.FECHA,
    /** 0 = todo, 1 = solo hoy, 7 = últimos 7 días. */
    val dias: Int = 0,
    val excluirGrupoId: Long? = null,
    val ocultarDudosos: Boolean = false,
) {
    val activos: Int get() = listOf(precioMin != null || precioMax != null, soloDomicilio, grupoId != null, orden != Orden.FECHA,
        dias != 0, excluirGrupoId != null, ocultarDudosos).count { it }
}

val TIPOS_EN_TARJETA = setOf(TipoDetalle.DOMICILIO, TipoDetalle.PAGO, TipoDetalle.ESTADO, TipoDetalle.GARANTIA)

/** «Nuevo/usado» solo tiene sentido en artículos, no en comida, medicinas ni divisas. */
fun detallesParaMostrar(f: FilaOferta): List<Detalle> = DetectorDetalles.decodificar(f.detalles).filter { d ->
    d.tipo != TipoDetalle.ESTADO || f.categoria !in setOf("alimentos", "medicamentos", "insumos_medicos", "divisas", "aseo", "bebidas")
}

@Composable
fun EtiquetaDetalle(d: Detalle) {
    val c = MaterialTheme.colorScheme
    val a = LocalAvisos.current
    when (d.tipo) {
        TipoDetalle.DOMICILIO -> if (d.texto == "Sin domicilio") Etiqueta(d.texto, Iconos.Domicilio, a.neutroFondo, a.neutroTexto)
            else Etiqueta(d.texto, Iconos.Domicilio, c.secondaryContainer, c.onSecondaryContainer)
        TipoDetalle.PAGO -> Etiqueta(d.texto, Iconos.Pago, c.primaryContainer, c.onPrimaryContainer)
        TipoDetalle.BILLETES -> Etiqueta(d.texto, Iconos.Pago, a.dudosoFondo, a.dudosoTexto)
        TipoDetalle.PRESENTACION -> Etiqueta(d.texto, Iconos.Compra, c.tertiaryContainer, c.onTertiaryContainer)
        else -> Etiqueta(d.texto, null, a.neutroFondo, a.neutroTexto)
    }
}

/** [texto] con los [tramos] en otro color y en negrita, para no depender solo del color. */
internal fun resaltar(texto: String, tramos: List<IntRange>, fondo: androidx.compose.ui.graphics.Color, letra: androidx.compose.ui.graphics.Color): AnnotatedString =
    AnnotatedString(texto, tramos.map {
        AnnotatedString.Range(androidx.compose.ui.text.SpanStyle(color = letra, background = fondo, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), it.first, it.last + 1)
    })

/** Todo lo que se sabe de una oferta, con el texto del anuncio (sin teléfonos ni enlaces). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HojaDetalle(app: ArvikoApp, f: FilaOferta, veces: Int, alCerrar: () -> Unit, alComparar: () -> Unit, alContactar: () -> Unit,
                consulta: arviko.motor.busqueda.Consulta? = null, esFavorita: Boolean = false, alFavorito: () -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    var tramos by remember { mutableStateOf<List<IntRange>>(emptyList()) }
    var texto by remember { mutableStateOf<String?>(null) }
    var cargado by remember { mutableStateOf(false) }
    var linea by remember { mutableStateOf<String?>(null) }
    val contexto = androidx.compose.ui.platform.LocalContext.current
    val alcance = androidx.compose.runtime.rememberCoroutineScope()
    var historial by remember { mutableStateOf<arviko.datos.SerieProducto?>(null) }
    var mensaje by remember { mutableStateOf<String?>(null) }
    var crearAlerta by remember { mutableStateOf(false) }
    var alertasCreadas by remember { mutableStateOf(0) }
    var confirmarOcultar by remember { mutableStateOf(false) }
    LaunchedEffect(f.ofertaId, "historial") {
        historial = app.tendencias.serie(f.producto, app.ciudad, arviko.motor.modelo.DiaCuba.hoy(), 30,
            if (f.tipo == "COMPRA") "COMPRA" else "VENTA")
    }
    LaunchedEffect(f.ofertaId) {
        arviko.app.telegram.Telegram.alVerAnuncio(app, f)
        texto = app.repositorio.textoDe(f); cargado = true
        // La línea concreta de esta oferta: se vuelve a leer el anuncio (rápido, sin tocar la base).
        linea = texto?.let { t ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                val ofertas = arviko.motor.extraccion.ExtractorOfertas().extraer(arviko.motor.modelo.Publicacion("", "", null, t)).ofertas
                // Mientras se recalcula, la posición guardada puede ser ya de otro producto.
                (ofertas.getOrNull(f.indice)?.takeIf { it.producto == f.producto } ?: ofertas.firstOrNull { it.producto == f.producto })?.textoSegmento?.takeIf { it.isNotBlank() && it.trim() != t.trim() }
            }
        }
    }
    LaunchedEffect(texto, consulta) {
        val t = texto; val q = consulta
        tramos = if (t == null || q == null) emptyList()
            else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { arviko.datos.Resaltador().tramos(t, q) }
    }
    val avisosColor = LocalAvisos.current
    val completo = remember(texto, tramos, avisosColor) { resaltar(texto.orEmpty(), tramos, avisosColor.dudosoFondo, avisosColor.dudosoTexto) }
    var valoracion by remember(f.ofertaId) { mutableStateOf<arviko.motor.tendencias.Valoracion?>(null) }
    LaunchedEffect(f.ofertaId) { valoracion = runCatching { app.tendencias.valorar(f, app.ciudad, arviko.motor.modelo.DiaCuba.hoy()) }.getOrNull() }
    var masBarata by remember(f.ofertaId) { mutableStateOf(false) }
    LaunchedEffect(f.ofertaId) {
        masBarata = runCatching {
            app.repositorio.comparar(f.producto).grupos.firstOrNull { it.moneda == f.moneda && it.unidadBase == f.unidadBase }
                ?.filas?.firstOrNull()?.ofertaId == f.ofertaId
        }.getOrDefault(false)
    }
    val oscuro = c.surface.luminance() < 0.5f
    val desplazamiento = rememberScrollState()
    val compacta by remember { derivedStateOf { desplazamiento.value > 260 } }
    val verde = verdeAhorro(); val ambar = ambarAviso()
    val precioGrande: @Composable (Boolean) -> Unit = { pequeno ->
        val importe = importeTexto(f)
        if (importe != null) Text(importe, style = TextStyle(fontSize = if (pequeno) 17.sp else 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp, fontFeatureSettings = CIFRAS))
        else Text(if (f.categoria == "divisas") "Tasa sin indicar" else "Sin precio", fontSize = if (pequeno) 15.sp else 22.sp, fontWeight = FontWeight.SemiBold, color = c.onSurfaceVariant)
        if (f.precioCentimos != null) Text(monedaTexto(f), fontSize = if (pequeno) 12.sp else 17.sp, fontWeight = FontWeight.Medium, color = c.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp, bottom = if (pequeno) 0.dp else 5.dp))
    }
    ModalBottomSheet(onDismissRequest = alCerrar, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (oscuro) Color(0xFF0A0D14) else c.surface, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            if (compacta) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                DibujoProducto(f.base, f.categoria, lado = 40.dp)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(tituloOferta(f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${grupoCorto(f.grupo)} · ${fechaRelativa(f)}", fontSize = 12.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.Bottom) { precioGrande(true) }
            }
            Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(desplazamiento).padding(horizontal = 20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DibujoProducto(f.base, f.categoria, lado = 56.dp)
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(tituloOferta(f), fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Text("${grupoCorto(f.grupo)} · ${fechaRelativa(f)}" + if (veces > 1) " · publicado $veces veces" else "", fontSize = 13.sp, color = c.onSurfaceVariant)
                    }
                    // ARVIKO busca contigo; si es lo más barato de ese producto, se sorprende.
                    if (masBarata) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Mascota(Escena.SORPRESA, 48.dp)
                        Text("¡La más barata!", fontSize = 11.sp, color = verde)
                    }
                }
                RepositorioOfertas.accionDivisa(f)?.let {
                    Etiqueta(it, if (f.tipo == "COMPRA") Iconos.Compra else Iconos.Pago, c.secondaryContainer, c.onSecondaryContainer)
                }
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.Bottom) {
                    // Precio y moneda saltan de línea si la letra es muy grande.
                    androidx.compose.foundation.layout.FlowRow(Modifier.weight(1f), itemVerticalAlignment = Alignment.Bottom) { precioGrande(false) }
                    valoracion?.let { v ->
                        val (t, col) = when (v.nivel) {
                            arviko.motor.tendencias.NivelPrecio.BARATO -> "Buen precio" to verde
                            arviko.motor.tendencias.NivelPrecio.NORMAL -> "Precio normal" to c.secondary
                            arviko.motor.tendencias.NivelPrecio.CARO -> "Precio alto" to ambar
                        }
                        Text(t, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = col, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
                    }
                }
                listOfNotNull(cantidadTexto(f), unitarioCorto(f)).takeIf { it.isNotEmpty() }?.let {
                    Text(it.joinToString(" · "), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                }
                // Precio puesto en casa (0.21): solo si el anuncio dice cuánto cuesta el domicilio o que es gratis.
                remember(f.ofertaId) { precioEnCasa(f) }?.let { p ->
                    Text(textoEnCasa(p) + (if (p.domicilio > 0) " (domicilio ${String.format(java.util.Locale.forLanguageTag("es"), "%,.0f", p.domicilio)} CUP)" else " (domicilio gratis)") +
                        if (p.aproximado) ". Aproximado: el domicilio tiene condiciones." else "",
                        style = MaterialTheme.typography.bodyMedium, color = c.secondary, modifier = Modifier.padding(top = 4.dp))
                }
                // ¿Es buen precio? (0.21): frente a los anuncios de los últimos 30 días; nada si hay menos de 5.
                valoracion?.let { BarraBuenPrecio(it, f) }

                Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AccionDetalle(if (esFavorita) Iconos.Estrella else Iconos.EstrellaVacia, if (esFavorita) "Guardada" else "Guardar", Modifier.weight(1f),
                        activa = esFavorita, descripcion = if (esFavorita) "Quitar de guardadas" else "Guardar oferta", alTocar = alFavorito)
                    AccionDetalle(Iconos.Comparar, "Comparar", Modifier.weight(1f), descripcion = "Comparar precios de ${f.producto}", alTocar = alComparar)
                    AccionDetalle(Iconos.Campana, "Avisarme", Modifier.weight(1f), descripcion = "Crear una alerta de precio") { crearAlerta = true }
                    AccionDetalle(Iconos.Compartir, "Compartir", Modifier.weight(1f), descripcion = "Compartir la oferta como texto") {
                        val texto = "${tituloOferta(f)}: " + (importeTexto(f)?.let { "$it ${monedaTexto(f)}" } ?: "sin precio") +
                            (cantidadTexto(f)?.let { " · $it" } ?: "") + (unitarioCorto(f)?.let { " ($it)" } ?: "") +
                            "\n${grupoCorto(f.grupo)} · ${fechaTexto(f)}" +
                            // Enlace al mensaje original (se abre a quien esté en el grupo). Sin teléfonos ni nombres.
                            (RepositorioOfertas.enlaceTelegram(f)?.let { "\nAnuncio: $it" } ?: "") + "\nVisto en ARVIKO"
                        runCatching { contexto.startActivity(android.content.Intent.createChooser(
                            android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, texto), "Compartir oferta")) }
                    }
                }

                val detalles = detallesParaMostrar(f)
                if (detalles.isNotEmpty()) {
                    FlowRow(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        detalles.forEach { EtiquetaDetalle(it) }
                    }
                    // Las condiciones (límite del domicilio…) solo aquí, no en la fila de la lista.
                    detalles.filter { it.condicion != null }.forEach {
                        Text(it.completo.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.bodyMedium,
                            color = c.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                    }
                }
                if (posiblementeVendido(f)) Text("Posiblemente vendido: tiene más de 7 días y no se ha vuelto a publicar.",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))

                linea?.let { l ->
                    Text("Esta oferta", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
                    Text(l, style = MaterialTheme.typography.bodyLarge, color = Color.White, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(c.secondaryContainer).padding(12.dp))
                }
                Text("Anuncio completo", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 18.dp, bottom = 6.dp))
                Text(
                    when {
                        !cargado -> AnnotatedString("…")
                        texto == null -> AnnotatedString("El texto de este anuncio se borró al cumplir 30 días; se conservan solo sus precios.")
                        else -> completo
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp), modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(c.surfaceContainer).padding(14.dp),
                )
                Text("Sin teléfonos ni enlaces: para hablar con quien publicó el anuncio, «Contactar» abre el mensaje en Telegram.",
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                // Mensajes listos para el vendedor (0.21): solo se COPIAN; ARVIKO nunca envía nada.
                Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.Bottom) {
                    Text("Preguntar al vendedor", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text("toca para copiar", fontSize = 12.sp, color = c.onSurfaceVariant)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(top = 6.dp)) {
                    preguntasVendedor(f).forEach { p ->
                        Chip(p, false) {
                            (contexto.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)
                                ?.setPrimaryClip(android.content.ClipData.newPlainText("Pregunta", p))
                            mensaje = "Copiado: «$p». Pégalo en el chat del vendedor."
                        }
                    }
                }

                // Historial del precio de este producto (30 días, tus grupos de la ciudad elegida).
                historial?.takeIf { s -> s.puntos.count { it.second != null } >= 2 }?.let { s ->
                    Text("Precio en los últimos 30 días", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 20.dp, bottom = 6.dp))
                    val k = if (s.unidad.endsWith("kg") && Peso.librasEnListas) Peso.KG_POR_LB else 1.0
                    GraficoSerie(s.puntos.map { (d, v) -> d to v?.times(k) }, unidad = if (k != 1.0) s.unidad.replace("kg", "lb") else s.unidad)
                }

                Text("Publicado", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
                Text("${grupoCorto(f.grupo)} · ${fechaRelativa(f)} (${fechaTexto(f)})" + if (veces > 1) " · publicado $veces veces" else "", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
                val avisos = buildList {
                    if (f.medicamentoControlado) add("Medicamento controlado: su venta sin receta puede ser ilegal.")
                    else if (f.esMedicamento) add("Medicamento: comprueba receta, origen y caducidad.")
                    if (f.precioDudoso) add("Precio dudoso: muy por debajo de lo habitual para este producto.")
                    if (f.monedaSupuesta) add("El anuncio no dice la moneda: se supone ${f.moneda}.")
                }
                avisos.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp)) }

                Text("Más opciones", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 20.dp, bottom = 6.dp))
                // Imagen con la marca ARVIKO (0.21): producto, precio y fecha; sin grupo, vendedor ni enlace.
                if (f.precioCentimos != null) FilaOpcion(Iconos.Compartir, "Compartir como imagen", c.onSurface) {
                    arviko.app.TarjetaCompartir.compartir(contexto, arviko.app.TarjetaCompartir.Contenido(
                        tituloOferta(f), "${importeTexto(f)} ${monedaTexto(f)}",
                        listOfNotNull(cantidadTexto(f), unitarioCorto(f)).joinToString(" · ").ifEmpty { "Precio visto en anuncios" },
                        "Visto el ${fechaTexto(f)} · ARVIKO Shop"))
                }
                FilaOpcion(Iconos.Aviso, "Esto está mal", c.error) { confirmarOcultar = true }
                Text("Si algo se leyó mal, márcalo: la oferta deja de salir.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
            }
            mensaje?.let { m ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                    if (alertasCreadas > 0 && m.startsWith("Alerta creada")) androidx.compose.runtime.key(alertasCreadas) {
                        val clave = "alerta${f.ofertaId}-$alertasCreadas"
                        Icon(Iconos.Campana, null, Modifier.balanceo().size(22.dp), tint = c.secondary)
                        Palomita(clave, c.secondary)
                    }
                    Text(m, style = MaterialTheme.typography.bodySmall, color = c.secondary)
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceContainerHigh)
                    .clickable(onClickLabel = "Añadir a la lista de la compra") { mensaje = "Añadido a la lista de la compra."; app.tareas.enSegundoPlano { app.compras.anadir(f) } },
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Iconos.Mas, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("A la lista", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                if (RepositorioOfertas.enlaceTelegram(f) != null) Row(Modifier.weight(1.4f).heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp)).background(c.primary)
                    .clickable(onClickLabel = "Contactar por Telegram", onClick = alContactar),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Iconos.Mensaje, null, Modifier.size(18.dp), tint = Color.White); Spacer(Modifier.width(8.dp))
                    Text("Contactar", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        }
    }

    if (crearAlerta) DialogoAlerta(f, alCerrar = { crearAlerta = false }) { a ->
        crearAlerta = false
        alcance.launch { app.compras.crearAlerta(a); alertasCreadas++; mensaje = "Alerta creada: te avisaré cuando aparezca." }
    }
    // «Mal leída» (0.19): la persona dice QUÉ está mal; se guarda solo en el teléfono como ejemplo para
    // mejorar el lector, y se puede compartir a mano desde Ajustes → Alertas.
    if (confirmarOcultar) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmarOcultar = false },
        title = { Text("¿Qué está mal?") },
        text = {
            Column {
                Text("La oferta deja de salir y queda guardada en tu teléfono como ejemplo para mejorar ARVIKO. Puedes volver a mostrarla en Ajustes.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 8.dp))
                MOTIVOS_MAL_LEIDA.forEach { m ->
                    androidx.compose.material3.OutlinedButton(onClick = {
                        confirmarOcultar = false
                        alcance.launch { app.compras.ocultar(f, m); alCerrar() }
                    }, modifier = Modifier.hundir().fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 2.dp)) { Text(m) }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { confirmarOcultar = false }) { Text("Cancelar") } },
    )
}

/** Crear una alerta: «avísame si baja de…» o «si sube de…», por libra/kg/unidad o por precio total. */
@Composable
fun DialogoAlerta(f: FilaOferta, alCerrar: () -> Unit, alCrear: (arviko.datos.entidades.AlertaEntidad) -> Unit) {
    val porUnidad = f.precioUnitario != null
    val libras = f.unidadBase == "kg" && Peso.librasEnListas
    val actual = unitario(f, libras)?.first ?: f.precioCentimos?.div(100.0)
    val unidadTexto = if (porUnidad) (unitario(f, libras)?.second ?: "") else "en total"
    var baja by remember { mutableStateOf(f.tipo != "COMPRA") }
    var texto by remember { mutableStateOf(actual?.let { "%.0f".format(it) } ?: "") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = alCerrar,
        title = { Text("Alerta de precio: ${nombreProducto(f.producto)}") },
        text = {
            Column {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(baja, { baja = true }, { Text("Si baja de") })
                    FilterChip(!baja, { baja = false }, { Text("Si sube de") })
                }
                OutlinedTextField(texto, { texto = it.filter(Char::isDigit).take(7) }, Modifier.fillMaxWidth().padding(top = 8.dp),
                    label = { Text("CUP " + if (porUnidad) "por $unidadTexto" else unidadTexto) }, singleLine = true,
                    supportingText = { if (texto.isEmpty()) Text("Escribe el precio para poder crear la alerta.") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                Text("Se comprueba cada vez que se leen tus grupos (o importas), con los anuncios nuevos. Te avisa con una notificación.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = { TextButton(enabled = texto.toDoubleOrNull() != null, onClick = {
            val v = texto.toDouble()
            // Se guarda por la unidad base (kg): si se escribió por libra, se convierte.
            val valor = if (porUnidad && libras) v / Peso.KG_POR_LB else v
            alCrear(arviko.datos.entidades.AlertaEntidad(producto = f.producto, sentido = if (baja) "BAJA" else "SUBE", valor = valor,
                porUnidad = porUnidad, tipo = if (f.tipo == "COMPRA") "COMPRA" else "VENTA"))
        }) { Text("Crear alerta") } },
        dismissButton = { TextButton(onClick = alCerrar) { Text("Cancelar") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HojaFiltros(actuales: Filtros, grupos: List<GrupoEntidad>, alCerrar: () -> Unit, alAplicar: (Filtros) -> Unit) {
    val c = MaterialTheme.colorScheme
    var min by remember { mutableStateOf(actuales.precioMin?.let { formatoNumero(it) } ?: "") }
    var max by remember { mutableStateOf(actuales.precioMax?.let { formatoNumero(it) } ?: "") }
    var domicilio by remember { mutableStateOf(actuales.soloDomicilio) }
    var grupo by remember { mutableStateOf(actuales.grupoId) }
    var orden by remember { mutableStateOf(actuales.orden) }
    var dias by remember { mutableStateOf(actuales.dias) }
    var excluir by remember { mutableStateOf(actuales.excluirGrupoId) }
    var sinDudosos by remember { mutableStateOf(actuales.ocultarDudosos) }
    ModalBottomSheet(onDismissRequest = alCerrar, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surfaceContainer) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Filtros", style = MaterialTheme.typography.headlineSmall)

            Text("Ordenar", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Orden.FECHA to "Más reciente", Orden.PRECIO to "Más barato", Orden.PRECIO_DESC to "Más caro", Orden.PRECIO_UNITARIO to "Por libra, litro o unidad")
                    .forEach { (o, t) -> FilterChip(selected = orden == o, onClick = { orden = o }, label = { Text(t) }) }
            }

            Text("Fecha", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Todo", 1 to "Solo hoy", 7 to "Últimos 7 días").forEach { (d, t) -> FilterChip(selected = dias == d, onClick = { dias = d }, label = { Text(t) }) }
            }

            Text("Precio", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(min, { min = it.filter { ch -> ch.isDigit() || ch == ',' || ch == '.' } }, Modifier.weight(1f),
                    label = { Text("Desde") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(max, { max = it.filter { ch -> ch.isDigit() || ch == ',' || ch == '.' } }, Modifier.weight(1f),
                    label = { Text("Hasta") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
            Text("En la moneda de cada anuncio (normalmente CUP).", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Solo con domicilio", style = MaterialTheme.typography.bodyLarge)
                    Text("Anuncios que dicen que llevan a casa.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
                Switch(domicilio, { domicilio = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Ocultar precios dudosos", style = MaterialTheme.typography.bodyLarge)
                    Text("Los muy por debajo de lo habitual.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
                Switch(sinDudosos, { sinDudosos = it })
            }

            if (grupos.size > 1) {
                HorizontalDivider(color = c.outlineVariant)
                Text("Grupo", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = grupo == null, onClick = { grupo = null }, label = { Text("Todos") })
                    grupos.forEach { g -> FilterChip(selected = grupo == g.id, onClick = { grupo = g.id; if (excluir == g.id) excluir = null },
                        label = { Text(grupoCorto(g.nombre), maxLines = 1) }) }
                }
                Text("Excluir un grupo", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = excluir == null, onClick = { excluir = null }, label = { Text("Ninguno") })
                    grupos.forEach { g -> FilterChip(selected = excluir == g.id, onClick = { excluir = g.id; if (grupo == g.id) grupo = null },
                        label = { Text(grupoCorto(g.nombre), maxLines = 1) }) }
                }
            }

            androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                TextButton(onClick = { alAplicar(Filtros()) }) { Text("Quitar filtros") }
                Button(modifier = Modifier.hundir(), onClick = {
                    alAplicar(Filtros(numero(min), numero(max), domicilio, grupo, orden, dias, excluir, sinDudosos))
                }) { Text("Aplicar") }
            }
        }
    }
}

private fun numero(s: String): Double? = s.replace(".", "").replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 }
private fun formatoNumero(d: Double): String = if (d % 1.0 == 0.0) d.toLong().toString() else d.toString().replace('.', ',')

/** Motivos de «Esto está mal» (0.19). Se guardan tal cual en la oferta oculta. */
internal val MOTIVOS_MAL_LEIDA = listOf("El precio está mal", "El producto está mal", "No es una venta", "Está repetida", "Otra cosa")

/** Preguntas listas para copiar (sin IA): las que más se repiten al comprar en grupos. */
fun preguntasVendedor(f: FilaOferta): List<String> = buildList {
    add("¿Sigue disponible?")
    if (f.unidadBase in setOf("lb", "kg") || f.categoria == "comida") add("¿Cuál es el precio por libra?")
    val dom = DetectorDetalles.decodificar(f.detalles).firstOrNull { it.tipo == arviko.motor.reglas.TipoDetalle.DOMICILIO }
    if (dom == null || dom.texto == "Hace domicilio") add("¿Tiene domicilio? ¿Cuánto cuesta?")
    add("¿Dónde se recoge?")
    add("¿Acepta transferencia?")
}

/** Barra «¿Es buen precio?»: dónde cae esta oferta entre lo más barato y lo más caro de 30 días (boceto: pista fina, punto y tres cifras). */
@Composable
fun BarraBuenPrecio(v: arviko.motor.tendencias.Valoracion, f: FilaOferta) {
    val c = MaterialTheme.colorScheme
    val valor = (if (f.precioUnitario != null && f.unidadBase != null) f.precioUnitario else f.precioCentimos?.div(100.0)) ?: return
    val (titulo, color) = when (v.nivel) {
        arviko.motor.tendencias.NivelPrecio.BARATO -> "Buen precio" to verdeAhorro()
        arviko.motor.tendencias.NivelPrecio.NORMAL -> "Precio normal" to c.secondary
        arviko.motor.tendencias.NivelPrecio.CARO -> "Precio alto" to ambarAviso()
    }
    val f0 = java.util.Locale.forLanguageTag("es")
    fun n(x: Double) = String.format(f0, "%,.0f", x)
    val pos = if (v.maximo > v.minimo) ((valor - v.minimo) / (v.maximo - v.minimo)).toFloat().coerceIn(0f, 1f) else 0.5f
    Column(Modifier.padding(top = 10.dp).fillMaxWidth().semantics(mergeDescendants = true) {
        contentDescription = "¿Es buen precio? $titulo. Lo normal en 30 días: ${n(v.mediana)}, entre ${n(v.minimo)} y ${n(v.maximo)}, con ${v.anuncios} anuncios."
    }) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(16.dp)) {
            Box(Modifier.fillMaxWidth().height(6.dp).align(Alignment.CenterStart).clip(RoundedCornerShape(3.dp)).background(c.surfaceContainerHighest))
            Box(Modifier.fillMaxWidth(pos).height(6.dp).align(Alignment.CenterStart).clip(RoundedCornerShape(3.dp)).background(color))
            Box(Modifier.offset(x = (maxWidth - 14.dp) * pos).size(14.dp).align(Alignment.CenterStart).clip(androidx.compose.foundation.shape.CircleShape).background(color))
        }
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(n(v.minimo), fontSize = 12.5.sp, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text("lo normal: ${n(v.mediana)}", fontSize = 12.5.sp, color = c.onSurfaceVariant)
            Text(n(v.maximo), fontSize = 12.5.sp, color = c.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f))
        }
        Text("Frente a ${v.anuncios} anuncios de los últimos 30 días en tus grupos.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Botón cuadrado del detalle (Guardar, Comparar, Avisarme, Compartir): caja alta con icono y nombre debajo. */
@Composable
fun AccionDetalle(icono: androidx.compose.ui.graphics.vector.ImageVector, texto: String, modifier: Modifier = Modifier, activa: Boolean = false,
                  descripcion: String = texto, alTocar: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(modifier.heightIn(min = 64.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceContainer)
        .clickable(onClickLabel = descripcion, onClick = alTocar).padding(vertical = 10.dp, horizontal = 2.dp)
        .semantics(mergeDescendants = true) { contentDescription = descripcion },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icono, null, Modifier.size(22.dp), tint = if (activa) c.secondary else c.onSurfaceVariant)
        Text(texto, fontSize = 12.5.sp, color = if (activa) c.secondary else c.onSurfaceVariant, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 5.dp))
    }
}

/** Fila de «Más opciones»: caja con icono, texto y flecha. */
@Composable
fun FilaOpcion(icono: androidx.compose.ui.graphics.vector.ImageVector, texto: String, color: Color, alTocar: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(bottom = 3.dp).heightIn(min = 54.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceContainer)
        .clickable(onClickLabel = texto, onClick = alTocar).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icono, null, Modifier.size(20.dp), tint = if (color == c.error) color else c.secondary)
        Text(texto, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = color, modifier = Modifier.weight(1f).padding(start = 12.dp))
        Icon(Iconos.Abajo, null, Modifier.size(16.dp).graphicsLayer { rotationZ = -90f }, tint = c.onSurfaceVariant)
    }
}
