package arviko.app.ui

import arviko.app.Recientes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.style.TextOverflow
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import arviko.app.ArvikoApp
import arviko.datos.FilaOferta
import arviko.datos.RepositorioOfertas
import arviko.datos.ResultadoBusquedaDatos
import arviko.motor.busqueda.InterpreteConsulta
import kotlinx.coroutines.launch

/** Estado de la búsqueda, guardado fuera de la pantalla para no perderlo al navegar. */
@Stable
class EstadoBusqueda {
    var texto by mutableStateOf("")
    var resultado by mutableStateOf<ResultadoBusquedaDatos?>(null)
    var incluirCompras by mutableStateOf(false)
    var filtros by mutableStateOf(Filtros())
    /** Mostrando las ofertas guardadas (★) en lugar de una búsqueda. */
    var verGuardadas by mutableStateOf(false)
    var buscando by mutableStateOf(false)
    /** Datos de cabecera ya calculados: al volver a la pestaña no se repiten consultas pesadas. */
    var cargadoTras by mutableStateOf(-1)
    var totalOfertas by mutableStateOf<Int?>(null)
    var pendientes by mutableStateOf(0)
    /** Oferta abierta en la hoja de detalle. */
    var abierta by mutableStateOf<FilaOferta?>(null)
    /** Sube con cada búsqueda terminada: las tarjetas nuevas aparecen escalonadas. */
    var generacion by mutableStateOf(0)
    /** Último texto buscado: escribir lo mismo no repite la búsqueda. */
    var ultimoBuscado = ""
}

private val SUGERENCIAS = listOf("arroz", "pollo", "aceite", "huevos", "dólares", "leche en polvo")

@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
fun PantallaBuscar(app: ArvikoApp, estado: EstadoBusqueda, alComparar: (String) -> Unit, alImportar: () -> Unit,
                   alTendencias: () -> Unit = {}, modifier: Modifier = Modifier) {
    var ocultarMedicamentos by remember { mutableStateOf(app.ajustes.ocultarMedicamentos) }
    val totalOfertas = estado.totalOfertas
    val alcance = rememberCoroutineScope()
    val contexto = LocalContext.current
    val foco = LocalFocusManager.current
    val colores = MaterialTheme.colorScheme

    val pendientes = estado.pendientes
    var verFiltros by remember { mutableStateOf(false) }
    var ciudades by remember { mutableStateOf<List<String>>(emptyList()) }
    var favoritas by remember { mutableStateOf<Set<Triple<Long, Long, Int>>>(emptySet()) }
    var listaGuardadas by remember { mutableStateOf<List<FilaOferta>>(emptyList()) }
    var bajadas by remember { mutableStateOf<List<arviko.datos.RepositorioGuardados.Bajada>>(emptyList()) }
    var favoritosPerdidos by remember { mutableStateOf<List<arviko.datos.entidades.FavoritoEntidad>>(emptyList()) }
    var agotadas by remember { mutableStateOf<Set<Triple<Long, Long, Int>>>(emptySet()) }
    var busquedas by remember { mutableStateOf<List<arviko.datos.BusquedaConNuevas>>(emptyList()) }
    fun recargarGuardados() = alcance.launch {
        favoritas = app.guardados.clavesFavoritas()
        listaGuardadas = app.guardados.favoritas()
        favoritosPerdidos = app.guardados.favoritosPerdidos()
        bajadas = runCatching { app.guardados.bajadasDeFavoritos(System.currentTimeMillis() / 1000 - 7 * 86_400) }.getOrDefault(emptyList())
        agotadas = app.guardados.noDisponibles().filterValues { it == "AGOTADA" }.keys
        busquedas = app.guardados.busquedasConNuevas(app.ciudad)
    }
    var recienEncendida by remember { mutableStateOf<Long?>(null) }
    var buscarDesdeFuera by remember { mutableStateOf(false) }
    // Android 13+: permiso para notificar (si lo niega, la alerta sigue saliendo dentro de la app).
    val permisoAvisos = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
    fun pedirPermisoAvisos() {
        if (!arviko.app.Notificaciones.permitidas(app)) permisoAvisos.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    // Una notificación pidió abrir una búsqueda.
    LaunchedEffect(app.tareas.consultaPendiente) {
        app.tareas.consultaPendiente?.let { estado.texto = it; app.tareas.consultaPendiente = null; buscarDesdeFuera = true }
    }
    fun alternarFavorito(f: FilaOferta) {
        val k = Triple(f.grupoId, f.mensajeIdOrigen, f.indice)
        favoritas = if (k in favoritas) favoritas - k else favoritas + k
        app.tareas.enSegundoPlano { app.guardados.alternarFavorito(f); recargarGuardados() }
    }
    fun esFavorita(f: FilaOferta) = Triple(f.grupoId, f.mensajeIdOrigen, f.indice) in favoritas
    var enLista by remember { mutableStateOf<Set<Triple<Long, Long, Int>>>(emptySet()) }
    LaunchedEffect(Unit) { enLista = app.compras.clavesEnLista() }
    // La marca cambia al momento; la base se actualiza detrás (si está ocupada leyendo Telegram, espera su turno).
    var cayendo by remember { mutableStateOf(0) }
    fun alternarLista(f: FilaOferta) {
        val k = Triple(f.grupoId, f.mensajeIdOrigen, f.indice)
        if (k !in enLista) cayendo++
        enLista = if (k in enLista) enLista - k else enLista + k
        app.tareas.enSegundoPlano { app.compras.alternar(f); enLista = app.compras.clavesEnLista() }
    }
    fun estaEnLista(f: FilaOferta) = Triple(f.grupoId, f.mensajeIdOrigen, f.indice) in enLista
    // «¿Es buen precio?» (0.21): frente a los últimos 30 días, solo para las primeras ofertas (una consulta cada una).
    var niveles by remember { mutableStateOf<Map<Long, arviko.motor.tendencias.NivelPrecio>>(emptyMap()) }
    LaunchedEffect(estado.resultado, app.ciudad) {
        val filas = estado.resultado?.filas.orEmpty()
        val hoy = java.time.LocalDate.now()
        niveles = filas.take(25).mapNotNull { f ->
            runCatching { app.tendencias.valorar(f, app.ciudad, hoy) }.getOrNull()?.let { f.ofertaId to it.nivel }
        }.toMap()
    }
    var grupos by remember { mutableStateOf<List<arviko.datos.entidades.GrupoEntidad>>(emptyList()) }
    // Búsquedas recientes (cifradas) y lo más anunciado hoy: botones bajo la búsqueda (0.21).
    var recientes by remember { mutableStateOf<List<String>>(emptyList()) }
    var masAnunciados by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) { recientes = withContext(Dispatchers.Default) { app.ajustes.recientes } }
    LaunchedEffect(app.tareas.terminadas, app.ciudad) {
        masAnunciados = runCatching { app.tendencias.masAnunciadosHoy(app.ciudad, java.time.LocalDate.now()) }.getOrDefault(emptyList())
    }
    LaunchedEffect(app.tareas.terminadas) {
        grupos = app.db.dao().grupos()
        ciudades = app.tendencias.ciudades()
        recargarGuardados()
        // Lo pesado (recuento de 480.000 ofertas) solo tras importar o recalcular, no en cada visita.
        if (estado.cargadoTras == app.tareas.terminadas) return@LaunchedEffect
        // Al abrir, se borra lo que ya supera el límite de antigüedad.
        if (!app.tareas.trabajando) app.servicio.aplicarAntiguedad(app.ajustes.diasMaximos)
        estado.totalOfertas = app.db.dao().recuento().anunciosDistintos
        estado.pendientes = app.servicio.pendientesDeRecalcular()
        estado.cargadoTras = app.tareas.terminadas
    }

    fun buscar(cerrarTeclado: Boolean = true) = alcance.launch {
        if (cerrarTeclado) foco.clearFocus()
        estado.verGuardadas = false
        // Abrir una búsqueda guardada la marca como vista: sus «nuevas» vuelven a cero.
        busquedas.firstOrNull { it.busqueda.texto.equals(estado.texto.trim(), ignoreCase = true) }?.let {
            app.guardados.marcarVista(it.busqueda.id); recargarGuardados()
        }
        if (estado.texto.isBlank()) { estado.resultado = null; return@launch }
        if (app.ajustes.guardarRecientes) {
            val texto = estado.texto
            recientes = Recientes.anadir(recientes, texto)
            val nuevas = recientes
            withContext(Dispatchers.Default) { app.ajustes.recientes = nuevas }
        }
        estado.buscando = true
        estado.ultimoBuscado = estado.texto.trim()
        val inicio = System.currentTimeMillis()
        val c = InterpreteConsulta().interpretar(estado.texto)
        val fl = estado.filtros
        estado.resultado = app.repositorio.buscar(
            c.copy(
                ocultarMedicamentos = c.ocultarMedicamentos || ocultarMedicamentos,
                incluirCompras = c.incluirCompras || estado.incluirCompras,
                // Lo que se escribe en la búsqueda («hasta 3000») manda sobre los filtros.
                precioMin = c.precioMin ?: fl.precioMin, precioMax = c.precioMax ?: fl.precioMax,
                // «arroz más barato» en la búsqueda manda; si no, el orden de los filtros (más reciente).
                orden = if (Regex("\\b(barat|car[oa]s?\\b|economic)", RegexOption.IGNORE_CASE).containsMatchIn(estado.texto)) c.orden else fl.orden,
                desde = c.desde ?: if (fl.dias > 0) java.time.LocalDate.now().minusDays(fl.dias - 1L) else null,
            ),
            limite = 100, grupoId = fl.grupoId, soloDomicilio = fl.soloDomicilio, ciudad = app.ciudad,
            excluirGrupoId = fl.excluirGrupoId, ocultarDudosos = fl.ocultarDudosos,
        ).also {
            // Un momento mínimo con ARVIKO buscando: los resultados no saltan de golpe.
            val falta = 450 - (System.currentTimeMillis() - inicio)
            if (falta > 0) kotlinx.coroutines.delay(falta)
        }
        estado.generacion++
        estado.buscando = false
    }
    // Mientras escribes: busca sola cuando paras ~0,5 s (sin cerrar el teclado).
    LaunchedEffect(estado.texto) {
        val t = estado.texto.trim()
        if (t.length < 3 || t.equals(estado.ultimoBuscado, ignoreCase = true) || estado.verGuardadas) return@LaunchedEffect
        kotlinx.coroutines.delay(500)
        buscar(cerrarTeclado = false)
    }

    // Al cambiar de ciudad se repite la búsqueda.
    LaunchedEffect(app.ciudad) { if (estado.resultado != null) buscar() }

    // Una columna en el teléfono; dos o más en pantallas anchas (tablet, horizontal).
    LaunchedEffect(buscarDesdeFuera) { if (buscarDesdeFuera) { buscarDesdeFuera = false; buscar() } }
    // Deslizar hacia abajo desde arriba: ARVIKO cae mientras arrastras y baila mientras busca lo nuevo.
    val estadoRefresco = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
    val refrescando = arviko.app.telegram.Telegram.ocupado
    // Al terminar de refrescar, ARVIKO se despide un momento.
    var despedida by remember { mutableStateOf(false) }
    var estabaRefrescando by remember { mutableStateOf(false) }
    LaunchedEffect(refrescando) {
        if (estabaRefrescando && !refrescando) {
            // Lo nuevo ya está guardado: se recuentan las ofertas y se repite la búsqueda en pantalla.
            estado.cargadoTras = -1
            if (estado.texto.isNotBlank()) buscar()
            despedida = true; kotlinx.coroutines.delay(2500); despedida = false
        }
        estabaRefrescando = refrescando
    }
    // Cada vez que se actualiza, ARVIKO elige otro baile (nunca repite el de la vez anterior).
    var baile by remember { mutableStateOf(Escena.BAILE) }
    LaunchedEffect(refrescando) { if (refrescando) baile = Escena.baileAlAzar(baile) }
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(isRefreshing = refrescando, state = estadoRefresco,
        onRefresh = { arviko.app.telegram.Telegram.refrescar(app); app.tareas.avisarCambios() }, modifier = modifier.fillMaxSize(),
        indicator = {}) {
    // Se abre un panel propio arriba (como un escenario) y la lista baja; ARVIKO cae dentro con los
    // bracitos arriba, baila mientras lee y se despide al terminar. Rebota al soltar.
    val tirando = estadoRefresco.distanceFraction
    val abierto = refrescando || despedida
    val altoPanel = 150.dp
    val objetivo = if (abierto) 1f else tirando.coerceIn(0f, 1.25f)
    val apertura by androidx.compose.animation.core.animateFloatAsState(objetivo,
        if (tirando > 0f && !abierto) androidx.compose.animation.core.snap()
        else androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 300f), label = "panel")
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    if (apertura > 0.01f) androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(altoPanel * apertura)
        .background(colores.surfaceContainerLowest)) {
        NubesPixel(Modifier.matchParentSize())
        Mascota(when { refrescando -> baile; despedida -> Escena.SALUDO; else -> Escena.CAER }, 88.dp,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp), estirar = tirando.coerceIn(0f, 1f))
    }
    LazyVerticalGrid(columns = GridCells.Adaptive(340.dp),
        modifier = Modifier.fillMaxSize().graphicsLayer { translationY = altoPanel.toPx() * apertura },
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                LogoArviko(44.dp)
                Column(Modifier.weight(1f)) {
                    Text("ARVIKO Shop", style = MaterialTheme.typography.titleLarge)
                    Text(listOfNotNull(app.ciudad, totalOfertas?.takeIf { it > 0 }?.let { String.format(java.util.Locale.forLanguageTag("es-ES"), "%,d ofertas", it) })
                        .joinToString(" · ").ifEmpty { "Ofertas de tus grupos" },
                        style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                }
                BotonComoFunciona(Ayuda.BUSCAR)
            }
        }
        if (ciudades.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { SelectorCiudad(ciudades, app.ciudad, app::elegirCiudad) }
        // Si la ciudad se acaba de elegir, el aviso se quita al momento (aunque la base esté ocupada leyendo).
        val sinCiudad = grupos.firstOrNull { it.ciudad == null && it.id !in app.tareas.ciudadesElegidas }
        if (sinCiudad != null && !app.tareas.trabajando) item(span = { GridItemSpan(maxLineSpan) }) {
            Surface(color = colores.surfaceContainerHigh, shape = RoundedCornerShape(16.dp)) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("¿De qué ciudad es «${sinCiudad.nombre}»? Así la tasa y los precios no se mezclan.",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { app.tareas.pedirCiudad(sinCiudad.id, sinCiudad.nombre) }) { Text("Indicar") }
                }
            }
        }
        if (totalOfertas != 0) item(span = { GridItemSpan(maxLineSpan) }) { TarjetaTasa(app, alTendencias) }
        // Alertas de precio que se cumplieron al importar.
        if (app.tareas.avisos.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Surface(color = colores.secondaryContainer, contentColor = colores.onSecondaryContainer, shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Iconos.Campana, null, Modifier.balanceo("cumplida" + app.tareas.avisos.joinToString { "${it.alerta.id}-${it.oferta.ofertaId}" }).size(18.dp))
                        Text("  Alertas de precio", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = { app.tareas.avisos = emptyList() }) { Icon(Iconos.Cerrar, "Cerrar alertas", Modifier.size(16.dp)) }
                    }
                    app.tareas.avisos.forEach { a ->
                        Text("${nombreProducto(a.oferta.producto)}: " +
                            (unitarioCorto(a.oferta)?.takeIf { a.alerta.porUnidad } ?: "${importeTexto(a.oferta)} ${monedaTexto(a.oferta)}") +
                            " · ${grupoCorto(a.oferta.grupo)}", style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.fillMaxWidth().clickable { estado.abierta = a.oferta }.padding(vertical = 4.dp))
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            TextField(
                value = estado.texto, onValueChange = { estado.texto = it; Actividad.tocar() }, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("¿Qué buscas? «arroz hasta 3000»") }, singleLine = true,
                shape = RoundedCornerShape(28.dp),
                leadingIcon = { Icon(Iconos.Buscar, contentDescription = null, tint = colores.primary) },
                trailingIcon = {
                    if (estado.texto.isNotEmpty()) IconButton(onClick = { estado.texto = ""; estado.resultado = null }) {
                        Icon(Iconos.Cerrar, contentDescription = "Borrar", modifier = Modifier.size(18.dp))
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = colores.surfaceContainerHigh, unfocusedContainerColor = colores.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { buscar() }),
            )
        }
        if (busquedas.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(busquedas, key = { it.busqueda.id }) { b ->
                    androidx.compose.material3.InputChip(
                        selected = b.nuevas > 0,
                        onClick = { estado.texto = b.busqueda.texto; buscar() },
                        label = { Text(b.busqueda.texto + if (b.nuevas > 0) " · ${b.nuevas} nuevas" else "") },
                        // La campana enciende la alerta: notificación cuando aparezcan ofertas nuevas.
                        leadingIcon = {
                            Icon(Iconos.Campana, if (b.busqueda.avisar) "Apagar alerta" else "Avisarme de ofertas nuevas",
                                // El dibujo sigue pequeño, pero la zona para tocar mide 48 dp.
                                Modifier.minimumInteractiveComponentSize().size(18.dp)
                                    .then(if (recienEncendida == b.busqueda.id && b.busqueda.avisar) Modifier.balanceo() else Modifier).clickable(
                                    onClickLabel = if (b.busqueda.avisar) "Apagar alerta" else "Encender alerta",
                                    role = androidx.compose.ui.semantics.Role.Switch) {
                                    if (!b.busqueda.avisar) { pedirPermisoAvisos(); recienEncendida = b.busqueda.id }
                                    alcance.launch { app.guardados.avisar(b.busqueda.id, !b.busqueda.avisar); recargarGuardados() }
                                }, tint = if (b.busqueda.avisar) colores.primary else colores.onSurfaceVariant.copy(alpha = 0.6f))
                        },
                        trailingIcon = {
                            Icon(Iconos.Cerrar, "Quitar búsqueda guardada", Modifier.size(16.dp)
                                .then(Modifier.clickable { alcance.launch { app.guardados.borrarBusqueda(b.busqueda.id); recargarGuardados() } }))
                        },
                    )
                }
            }
        }
        if (pendientes > 0 || app.tareas.trabajando) item(span = { GridItemSpan(maxLineSpan) }) {
            Surface(color = colores.primaryContainer, contentColor = colores.onPrimaryContainer, shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    if (app.tareas.trabajando) ProgresoTarea(app.tareas)
                    else {
                        Text("ARVIKO lee mejor los anuncios desde esta versión. Recalcula $pendientes anuncios guardados para corregir sus precios (sin importar otra vez).",
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { app.tareas.recalcular() }) { Text("Recalcular ahora") }
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { TarjetaModoFacil(app) }
        item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(selected = estado.verGuardadas, onClick = { estado.verGuardadas = !estado.verGuardadas; recargarGuardados() },
                        label = { Text(if (favoritas.isEmpty()) "Guardadas" else "Guardadas (${favoritas.size})") },
                        leadingIcon = { Icon(Iconos.Estrella, null, Modifier.size(16.dp)) }, colors = colorFiltro())
                }
                item {
                    val n = estado.filtros.activos
                    FilterChip(selected = n > 0, onClick = { verFiltros = true },
                        label = { Text(if (n > 0) "Filtros ($n)" else "Filtros") },
                        leadingIcon = { Icon(Iconos.Ajustes, null, Modifier.size(16.dp)) }, colors = colorFiltro())
                }
                item {
                    FilterChip(selected = estado.filtros.dias == 1, onClick = {
                        estado.filtros = estado.filtros.copy(dias = if (estado.filtros.dias == 1) 0 else 1); buscar()
                    }, label = { Text("Hoy") }, colors = colorFiltro())
                }
                // Filtros rápidos (0.20): un toque, sin entrar al menú.
                item {
                    val barato = estado.filtros.orden == arviko.motor.busqueda.Orden.PRECIO_UNITARIO
                    FilterChip(selected = barato, onClick = {
                        estado.filtros = estado.filtros.copy(orden = if (barato) arviko.motor.busqueda.Orden.FECHA else arviko.motor.busqueda.Orden.PRECIO_UNITARIO); buscar()
                    }, label = { Text("Más barato") }, leadingIcon = { Icon(Iconos.Abajo, null, Modifier.size(16.dp)) }, colors = colorFiltro())
                }
                item {
                    FilterChip(selected = estado.filtros.dias == 7, onClick = {
                        estado.filtros = estado.filtros.copy(dias = if (estado.filtros.dias == 7) 0 else 7); buscar()
                    }, label = { Text("7 días") }, colors = colorFiltro())
                }
                item {
                    FilterChip(selected = estado.filtros.ocultarDudosos, onClick = {
                        estado.filtros = estado.filtros.copy(ocultarDudosos = !estado.filtros.ocultarDudosos); buscar()
                    }, label = { Text("Sin precios dudosos") }, colors = colorFiltro())
                }
                item {
                    FilterChip(selected = estado.filtros.soloDomicilio, onClick = {
                        estado.filtros = estado.filtros.copy(soloDomicilio = !estado.filtros.soloDomicilio); buscar()
                    }, label = { Text("Con domicilio") }, leadingIcon = { Icon(Iconos.Domicilio, null, Modifier.size(16.dp)) }, colors = colorFiltro())
                }
                item {
                    FilterChip(selected = ocultarMedicamentos, onClick = {
                        ocultarMedicamentos = !ocultarMedicamentos; app.ajustes.ocultarMedicamentos = ocultarMedicamentos; buscar()
                    }, label = { Text("Sin medicamentos") }, colors = colorFiltro())
                }
                item {
                    FilterChip(selected = estado.incluirCompras, onClick = { estado.incluirCompras = !estado.incluirCompras; buscar() },
                        label = { Text("Ver quién compra") }, leadingIcon = { Icon(Iconos.Compra, null, Modifier.size(16.dp)) },
                        colors = colorFiltro())
                }
            }
        }

        val r = estado.resultado
        when {
            estado.verGuardadas -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (listaGuardadas.isEmpty() && favoritosPerdidos.isEmpty()) Vacio("Aún no has guardado ofertas", "Toca la estrella de una oferta para tenerla aquí.")
                    else Text("${listaGuardadas.size + favoritosPerdidos.size} guardadas" +
                        (if (agotadas.isNotEmpty()) " · ${agotadas.size} agotadas" else ""), style = MaterialTheme.typography.labelLarge, color = colores.onSurfaceVariant)
                }
                // Un favorito se consigue más barato: ARVIKO se sorprende.
                items(bajadas, key = { "b${it.favorito.id}" }) { b ->
                    Surface(color = colores.secondaryContainer, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        .clickable { estado.abierta = b.oferta }) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Mascota(Escena.SORPRESA, 56.dp)
                            Column(Modifier.padding(start = 8.dp)) {
                                Text("¡Bajó ${b.favorito.producto}!", style = MaterialTheme.typography.titleSmall, color = colores.onSecondaryContainer)
                                Text("Ahora " + (unitarioCorto(b.oferta) ?: "${importeTexto(b.oferta)} CUP") + " en ${grupoCorto(b.oferta.grupo)}",
                                    style = MaterialTheme.typography.bodySmall, color = colores.onSecondaryContainer)
                            }
                        }
                    }
                }
                // Ya no disponibles: el anuncio se borró. Se muestra lo que se copió al guardarlo.
                items(favoritosPerdidos, key = { "p${it.grupoId}-${it.mensajeIdOrigen}-${it.indice}" }) { fp ->
                    Surface(color = colores.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(nombreProducto(fp.producto), style = MaterialTheme.typography.titleMedium, color = colores.onSurfaceVariant)
                                Text("Ya no disponible: el anuncio se borró" + (fp.precioCentimos?.let { " · era ${importe(it / 100.0)} ${fp.moneda ?: ""}" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall, color = colores.error)
                            }
                            IconButton(onClick = { alcance.launch { app.guardados.quitarFavorito(fp); recargarGuardados() } }) {
                                Icon(Iconos.Cerrar, "Quitar de guardadas", Modifier.size(18.dp))
                            }
                        }
                    }
                }
                items(listaGuardadas, key = { "g" + it.ofertaId }) { f ->
                    TarjetaOferta(f, veces = 1, alComparar = { alComparar(f.producto) }, alContactar = {
                        RepositorioOfertas.enlaceTelegram(f)?.let { abrirEnlace(contexto, it) }
                    }, alAbrir = { estado.abierta = f }, esFavorita = true, alFavorito = { alternarFavorito(f) },
                        alAnadir = { alternarLista(f) }, enLista = estaEnLista(f))
                }
            }
            totalOfertas == 0 -> item(span = { GridItemSpan(maxLineSpan) }) { SinDatos(alImportar) }
            estado.buscando && r == null -> {
                item(span = { GridItemSpan(maxLineSpan) }) { BuscandoConArviko() }
                items(3) { TarjetaCargando() }
            }
            r == null -> item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    // ARVIKO saluda al abrir, descansa y se duerme si nadie toca la pantalla.
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MascotaViva(64.dp)
                        Column {
                            Text("¡Hola! ¿Qué buscamos hoy?", style = MaterialTheme.typography.titleMedium)
                            // Resumen al abrir (0.20): lo nuevo de lo que sigue la persona.
                            val nuevas = busquedas.sumOf { it.nuevas }
                            val resumen = listOfNotNull(
                                when { nuevas == 1 -> "Hay 1 oferta nueva de lo que sigues"; nuevas > 1 -> "Hay $nuevas ofertas nuevas de lo que sigues"; else -> null },
                                when { bajadas.size == 1 -> "1 guardada bajó de precio"; bajadas.size > 1 -> "${bajadas.size} guardadas bajaron de precio"; else -> null },
                            ).joinToString(" y ").ifEmpty { if (busquedas.isEmpty()) "Guarda una búsqueda y aquí te cuento lo nuevo." else "Nada nuevo de lo que sigues por ahora." }
                            Text(resumen, style = MaterialTheme.typography.bodyMedium,
                                color = if (nuevas > 0 || bajadas.isNotEmpty()) colores.secondary else colores.onSurfaceVariant)
                        }
                    }
                    if (recientes.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Tus búsquedas recientes", style = MaterialTheme.typography.labelLarge, color = colores.onSurfaceVariant,
                                modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                recientes = emptyList(); app.tareas.enSegundoPlano { app.ajustes.recientes = emptyList() }
                            }) { Text("Borrar") }
                        }
                        FilaBotones(recientes) { s -> estado.texto = s; buscar() }
                    }
                    if (masAnunciados.isNotEmpty()) {
                        Text("Lo más anunciado hoy", style = MaterialTheme.typography.labelLarge, color = colores.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp))
                        FilaBotones(masAnunciados.map { nombreProducto(it) }) { s -> estado.texto = s; buscar() }
                    }
                    if (recientes.isEmpty() && masAnunciados.isEmpty()) {
                        Text("Prueba con", style = MaterialTheme.typography.labelLarge, color = colores.onSurfaceVariant)
                        FlowFilaSugerencias { s -> estado.texto = s; buscar() }
                    }
                }
            }
            else -> {
                // Buscando otra cosa: las ofertas anteriores se quedan (atenuadas) y ARVIKO busca encima.
                if (estado.buscando) item(span = { GridItemSpan(maxLineSpan) }) { BuscandoConArviko() }
                r.mensajes.forEach { m -> item(span = { GridItemSpan(maxLineSpan) }) { Text(m, style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant) } }
                if (r.filas.any { it.esMedicamento }) item(span = { GridItemSpan(maxLineSpan) }) {
                    val a = LocalAvisos.current
                    Surface(color = a.medicamentoFondo, contentColor = a.medicamentoTexto, shape = RoundedCornerShape(16.dp)) {
                        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Iconos.Aviso, null, Modifier.size(20.dp))
                            Text("Hay medicamentos. Venderlos sin control puede ser ilegal: comprueba receta, origen y caducidad.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Encontró algo: ARVIKO celebra un momento (una vez por búsqueda) y se queda quieto.
                            if (r.filas.isNotEmpty() && !estado.buscando) androidx.compose.runtime.key(estado.generacion) {
                                Mascota(Escena.CELEBRAR, 36.dp, Modifier.padding(end = 6.dp))
                            }
                            Text(if (r.total == 1) "1 oferta" else "${r.total} ofertas", style = MaterialTheme.typography.labelLarge,
                                color = colores.onSurfaceVariant)
                        }
                        val yaGuardada = busquedas.any { it.busqueda.texto.equals(estado.texto.trim(), ignoreCase = true) }
                        if (!yaGuardada && estado.texto.isNotBlank()) TextButton(onClick = {
                            alcance.launch { app.guardados.guardarBusqueda(estado.texto); recargarGuardados() }
                        }) { Text("Guardar búsqueda") }
                    }
                }
                if (r.filas.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Vacio("No hay ofertas para «${estado.texto}»", "Prueba con otra palabra, otra ciudad o quita filtros.", Escena.TRISTE)
                }
                val posicion = r.filas.withIndex().associate { (i, f) -> f.ofertaId to i }
                val bajaron = bajaronDePrecio(r.filas)
                // La zona (ciudad del grupo) solo si no se está mirando ya una ciudad.
                val zonaDe = if (app.ciudad != null) emptyMap() else grupos.associate { it.id to it.ciudad }
                val tarjeta: @Composable (FilaOferta, Modifier) -> Unit = { f, m0 ->
                    val m = m0.then(Modifier.aparecer(posicion[f.ofertaId] ?: 0, estado.generacion, atenuada = estado.buscando))
                    // Vista compacta (Ajustes → Apariencia): una fila por oferta, más ofertas por pantalla.
                    if (app.ajustes.vistaCompacta) FilaCompacta(f, null, esMejor = false, alAbrir = { estado.abierta = f },
                        alAnadir = { alternarLista(f) }, enLista = estaEnLista(f), modifier = m, zona = zonaDe[f.grupoId],
                        bajo = f.ofertaId in bajaron, nivel = niveles[f.ofertaId])
                    else TarjetaOferta(f, veces = r.vecesPublicado[f.ofertaId] ?: 1, alComparar = { alComparar(f.producto) }, alContactar = {
                        RepositorioOfertas.enlaceTelegram(f)?.let { abrirEnlace(contexto, it) }
                    }, alAbrir = { estado.abierta = f }, esFavorita = esFavorita(f), alFavorito = { alternarFavorito(f) }, modifier = m,
                        alAnadir = { alternarLista(f) }, enLista = estaEnLista(f), zona = zonaDe[f.grupoId], bajo = f.ofertaId in bajaron,
                        nivel = niveles[f.ofertaId])
                }
                if (Estilo.nuevo && r.consulta.orden != arviko.motor.busqueda.Orden.FECHA) {
                    // Estilo nuevo: arriba la mejor oferta; debajo, filas compactas con barra para comparar.
                    val mejor = mejorPrecio(r.filas)
                    val porClave = r.filas.groupBy { claveComparable(it) }
                    val maximos = porClave.filterKeys { it != null }.filterValues { it.size >= 2 }
                        .mapValues { (_, l) -> l.maxOf { valorComparable(it)!! } }
                    if (mejor != null) item(key = "mejor", span = { GridItemSpan(maxLineSpan) }) {
                        MejorPrecio(mejor.first, alAbrir = { estado.abierta = mejor.first },
                            modifier = Modifier.aparecer(0, estado.generacion, atenuada = estado.buscando))
                    }
                    items(r.filas.filter { it.ofertaId != mejor?.first?.ofertaId }, key = { it.ofertaId }) { f ->
                        FilaCompacta(f, maximos[claveComparable(f)], esMejor = false, alAbrir = { estado.abierta = f },
                            alAnadir = { alternarLista(f) }, enLista = estaEnLista(f), zona = zonaDe[f.grupoId], bajo = f.ofertaId in bajaron,
                            nivel = niveles[f.ofertaId], modifier = (if (Animaciones.reducir) Modifier else Modifier.animateItem())
                                .aparecer(posicion[f.ofertaId] ?: 0, estado.generacion, atenuada = estado.buscando))
                    }
                }
                // Ordenadas por fecha: un separador por día («Hoy», «Ayer», «Lunes 1 de diciembre»).
                else if (r.consulta.orden == arviko.motor.busqueda.Orden.FECHA) {
                    r.filas.groupBy { it.fechaDia }.forEach { (dia, filas) ->
                        item(key = "dia$dia", span = { GridItemSpan(maxLineSpan) }) {
                            Text(etiquetaDia(dia), style = MaterialTheme.typography.titleSmall, color = colores.primary,
                                modifier = Modifier.padding(top = 6.dp).animateItem())
                        }
                        items(filas, key = { it.ofertaId }) { f -> tarjeta(f, (if (Animaciones.reducir) Modifier else Modifier.animateItem())) }
                    }
                } else items(r.filas, key = { it.ofertaId }) { f -> tarjeta(f, (if (Animaciones.reducir) Modifier else Modifier.animateItem())) }
            }
        }
    }
    // Al añadir a la lista: una cajita cae al carrito de ARVIKO (abajo a la derecha).
    if (cayendo > 0) androidx.compose.runtime.key(cayendo) { CaidaAlCarrito(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp)) }
    }
    }

    app.tareas.preguntarCiudad?.let { (id, nombre, sugerencia) ->
        DialogoCiudad(nombre, null, sugerencia, alCerrar = { app.tareas.cerrarPreguntaCiudad() }) { app.tareas.ciudadElegida(id, it) }
    }
    if (verFiltros) HojaFiltros(estado.filtros, grupos, alCerrar = { verFiltros = false }) { nuevos ->
        estado.filtros = nuevos; verFiltros = false; buscar()
    }
    estado.abierta?.let { f ->
        HojaDetalle(app, f, veces = estado.resultado?.vecesPublicado?.get(f.ofertaId) ?: 1, alCerrar = { estado.abierta = null },
            alComparar = { estado.abierta = null; alComparar(f.producto) },
            alContactar = { RepositorioOfertas.enlaceTelegram(f)?.let { abrirEnlace(contexto, it) } })
    }
}

@Composable
private fun colorFiltro() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilaBotones(textos: List<String>, alElegir: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        textos.forEach { s -> SuggestionChip(onClick = { alElegir(s) }, label = { Text(s, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            shape = RoundedCornerShape(50)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowFilaSugerencias(alElegir: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SUGERENCIAS.forEach { s -> SuggestionChip(onClick = { alElegir(s) }, label = { Text(s) }, shape = RoundedCornerShape(50)) }
    }
}

@Composable
private fun SinDatos(alImportar: () -> Unit) {
    // Con Telegram: conectar y leer; sin Telegram: importar una exportación JSON.
    val tg = arviko.app.telegram.Telegram.disponible
    Vacio("Todavía no hay ofertas", if (tg) "Conecta tu Telegram en Importar, elige tus grupos de compraventa y pulsa «Leer»."
        else "Exporta un grupo desde Telegram Desktop en formato JSON y luego impórtalo aquí.") {
        Button(onClick = alImportar, modifier = Modifier.hundir().padding(top = 12.dp)) { Text(if (tg) "Conectar Telegram" else "Importar exportación") }
    }
}

/** Estado vacío: el logo, qué pasa y qué hacer. */
@Composable
fun Vacio(titulo: String, texto: String, escena: Escena = Escena.DORMIR, accion: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Mascota(escena, 120.dp, Modifier.saltoDeEntrada())
        Text(titulo, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(texto, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        accion()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TarjetaOferta(f: FilaOferta, veces: Int, alComparar: () -> Unit, alContactar: () -> Unit, alAbrir: () -> Unit = {},
                  esFavorita: Boolean = false, alFavorito: (() -> Unit)? = null, modifier: Modifier = Modifier,
                  alAnadir: (() -> Unit)? = null, enLista: Boolean = false, zona: String? = null, bajo: Boolean = false,
                  nivel: arviko.motor.tendencias.NivelPrecio? = null) {
    val colores = MaterialTheme.colorScheme
    val avisos = LocalAvisos.current
    val vibrar = androidx.compose.ui.platform.LocalHapticFeedback.current
    val detalles = remember(f.detalles, f.categoria) { detallesParaMostrar(f).filter { it.tipo in TIPOS_EN_TARJETA }.take(3) }
    val escala by androidx.compose.animation.core.animateFloatAsState(
        if (esFavorita) 1.15f else 1f, androidx.compose.animation.core.spring(dampingRatio = 0.4f), label = "estrella")
    var chispas by remember { mutableStateOf(0) }
    // Fila de lista de precios: lo descriptivo a la izquierda, el precio alineado a la derecha.
    Column(modifier.fillMaxWidth().clickable(onClick = alAbrir).padding(top = 12.dp, bottom = 4.dp)) {
        // Con letra muy grande el precio va debajo del producto: al lado no cabe y los textos se partían letra a letra.
        val apilar = pocoAncho()
        val precio: @Composable () -> Unit = {
            Column(horizontalAlignment = if (apilar) Alignment.Start else Alignment.End,
                modifier = if (apilar) Modifier.padding(top = 4.dp) else Modifier.widthIn(max = 180.dp)) {
                val importe = importeTexto(f)
                if (importe != null) {
                    // El precio, grande y claro: es lo primero que se busca con la vista.
                    Text(importe, style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = CIFRAS), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    Text(monedaTexto(f), style = MaterialTheme.typography.labelSmall, color = colores.onSurfaceVariant)
                } else Text(if (f.categoria == "divisas") "Tasa no indicada" else "Sin precio",
                    style = MaterialTheme.typography.bodyMedium, color = colores.onSurfaceVariant)
                equivalenteCup(f)?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = colores.onSurfaceVariant) }
            }
        }
        if (apilar) Column { DatosOferta(f, veces, Modifier, zona); precio() }
        else Row(verticalAlignment = Alignment.Top) {
            DatosOferta(f, veces, Modifier.weight(1f).padding(end = 12.dp), zona)
            precio()
        }

        val nueva = esNueva(f)
        val enCasa = remember(f.ofertaId, f.detalles) { precioEnCasa(f) }
        val hayEtiquetas = nueva || bajo || enCasa != null || nivel == arviko.motor.tendencias.NivelPrecio.BARATO ||
            nivel == arviko.motor.tendencias.NivelPrecio.CARO || detalles.isNotEmpty() || f.esMedicamento || f.precioDudoso || (f.tipo == "COMPRA" && f.categoria != "divisas") ||
            f.disponibilidad == "NO_DISPONIBLE" || posiblementeVendido(f) || f.esCombo || porCaja(f)
        if (hayEtiquetas) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Etiquetas de color (0.20): verde = buena noticia, ámbar = cuidado, gris = información.
            if (bajo) Etiqueta("Bajó de precio", Iconos.Abajo, verdeAhorro().copy(alpha = 0.16f), verdeAhorro(), Modifier.caidaRebote("bajo${f.ofertaId}"))
            if (nueva) Etiqueta("Nuevo hoy", null, colores.secondaryContainer, colores.onSecondaryContainer)
            EtiquetaNivel(nivel)
            enCasa?.let { Etiqueta(textoEnCasa(it), null, avisos.neutroFondo, avisos.neutroTexto) }
            if (f.medicamentoControlado) Etiqueta("Medicamento controlado", Iconos.Aviso, avisos.medicamentoFondo, avisos.medicamentoTexto)
            else if (f.esMedicamento) Etiqueta("Medicamento", Iconos.Aviso, avisos.medicamentoFondo, avisos.medicamentoTexto)
            if (f.precioDudoso) Etiqueta("Precio dudoso", Iconos.Aviso, avisos.dudosoFondo, avisos.dudosoTexto)
            if (f.tipo == "COMPRA" && f.categoria != "divisas") Etiqueta("Busca comprar", Iconos.Compra, colores.primaryContainer, colores.onPrimaryContainer)
            if (f.disponibilidad == "NO_DISPONIBLE") Etiqueta("Agotado", null, avisos.neutroFondo, avisos.neutroTexto)
            else if (posiblementeVendido(f)) Etiqueta("Posiblemente vendido", Iconos.Aviso, avisos.dudosoFondo, avisos.dudosoTexto)
            if (f.esCombo) Etiqueta("Combo: un precio para todo", null, avisos.neutroFondo, avisos.neutroTexto)
            if (porCaja(f)) Etiqueta("Precio por caja", null, avisos.neutroFondo, avisos.neutroTexto)
            detalles.forEach { EtiquetaDetalle(it) }
        }

        // Acciones discretas; «Contactar» con texto porque es la principal.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            if (alFavorito != null) IconButton(onClick = {
                vibrar.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); if (!esFavorita) chispas++; alFavorito()
            }) {
                Icon(if (esFavorita) Iconos.Estrella else Iconos.EstrellaVacia,
                    contentDescription = if (esFavorita) "Quitar de guardadas" else "Guardar oferta",
                    tint = if (esFavorita) colores.secondary else colores.onSurfaceVariant,
                    modifier = Modifier.size(20.dp).chispas(chispas, colores.secondary).graphicsLayer { scaleX = escala; scaleY = escala })
            }
            if (alAnadir != null) {
                // «+» da una vuelta y se convierte en ✔ al añadir; al revés al quitar.
                val giro by androidx.compose.animation.core.animateFloatAsState(if (enLista) 360f else 0f,
                    androidx.compose.animation.core.tween(350), label = "giro")
                IconButton(onClick = {
                    vibrar.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); alAnadir()
                }) {
                    Icon(if (giro > 180f) Iconos.Hecho else Iconos.Mas,
                        if (enLista) "Quitar ${f.producto} de la lista" else "Añadir ${f.producto} a la lista de la compra",
                        Modifier.size(20.dp).graphicsLayer { rotationZ = giro },
                        tint = if (enLista) colores.secondary else colores.onSurfaceVariant)
                }
            }
            IconButton(onClick = alComparar) { Icon(Iconos.Comparar, "Comparar precios de ${f.producto}", Modifier.size(20.dp), tint = colores.onSurfaceVariant) }
            if (RepositorioOfertas.enlaceTelegram(f) != null) TextButton(onClick = alContactar) {
                Icon(Iconos.Mensaje, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Contactar")
            }
        }
        HorizontalDivider(color = colores.outlineVariant.copy(alpha = 0.6f))
    }
}


/** Lo descriptivo de una oferta: producto, precio por unidad, cantidad, grupo y fecha. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DatosOferta(f: FilaOferta, veces: Int, modifier: Modifier, zona: String? = null) {
    val colores = MaterialTheme.colorScheme
    Row(modifier, verticalAlignment = Alignment.Top) {
    IconoCategoria(f.categoria, Modifier.padding(end = 10.dp, top = 2.dp))
    Column(Modifier.weight(1f)) {
        Text(tituloOferta(f), style = MaterialTheme.typography.titleMedium, maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        RepositorioOfertas.accionDivisa(f)?.let { accion ->
            Text(accion, style = MaterialTheme.typography.labelMedium,
                color = if (f.tipo == "COMPRA") colores.secondary else colores.primary, modifier = Modifier.padding(top = 2.dp))
        }
        val unitario = unitarioCorto(f)
        val cantidad = cantidadTexto(f)
        if (unitario != null || cantidad != null) FlowRow(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (unitario != null) Text(unitario, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = CIFRAS),
                color = colores.secondary)
            if (cantidad != null) Text(cantidad, style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
        }
        Text(listOfNotNull(grupoCorto(f.grupo), zona, fechaRelativa(f), if (veces > 1) "×$veces" else null).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant, maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
    }
    }
}

/** Dibujo de líneas inspirado en el logo: la órbita y la estrella de cuatro puntas. */
@Composable
fun DibujoVacio(modifier: Modifier = Modifier) {
    val trazo = MaterialTheme.colorScheme.outline
    val acento = MaterialTheme.colorScheme.secondary
    androidx.compose.foundation.Canvas(modifier.size(96.dp)) {
        val w = size.width; val h = size.height
        val grosor = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        drawCircle(trazo, radius = w * 0.42f, style = grosor)
        rotate(-22f) { drawOval(acento.copy(alpha = 0.8f), topLeft = androidx.compose.ui.geometry.Offset(w * 0.02f, h * 0.36f),
            size = androidx.compose.ui.geometry.Size(w * 0.96f, h * 0.28f), style = grosor) }
        val c = androidx.compose.ui.geometry.Offset(w / 2, h / 2); val r = w * 0.16f
        val estrella = androidx.compose.ui.graphics.Path().apply {
            moveTo(c.x, c.y - r); quadraticTo(c.x + r * 0.15f, c.y - r * 0.15f, c.x + r, c.y)
            quadraticTo(c.x + r * 0.15f, c.y + r * 0.15f, c.x, c.y + r); quadraticTo(c.x - r * 0.15f, c.y + r * 0.15f, c.x - r, c.y)
            quadraticTo(c.x - r * 0.15f, c.y - r * 0.15f, c.x, c.y - r); close()
        }
        drawPath(estrella, acento, style = grosor)
    }
}

/** ARVIKO piensa un momento y luego busca con la lupa. */
@Composable
private fun BuscandoConArviko() {
    var conLupa by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(900); conLupa = true }
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Mascota(if (conLupa) Escena.BUSCAR else Escena.PENSAR, tamano = 44.dp)
        Text("Buscando…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * Las tarjetas de una búsqueda nueva aparecen una tras otra (40 ms de diferencia, como mucho 8),
 * subiendo un poco. Sin animación si el sistema las reduce. [atenuada]: hay otra búsqueda en curso.
 */
@Composable
private fun Modifier.aparecer(indice: Int, generacion: Int, atenuada: Boolean): Modifier {
    val quieta = sinAnimaciones()
    val progreso = remember(generacion) { androidx.compose.animation.core.Animatable(if (quieta) 1f else 0f) }
    LaunchedEffect(generacion) {
        if (quieta) return@LaunchedEffect
        kotlinx.coroutines.delay(40L * indice.coerceAtMost(8))
        progreso.animateTo(1f, androidx.compose.animation.core.tween(260))
    }
    val atenuar by androidx.compose.animation.core.animateFloatAsState(if (atenuada) 0.45f else 1f, label = "atenuar")
    return this.graphicsLayer {
        alpha = progreso.value * atenuar
        translationY = (1f - progreso.value) * 14.dp.toPx()
    }
}

/** Tarjeta gris mientras carga una búsqueda, con un destello que la recorre. */
@Composable
fun TarjetaCargando(modifier: Modifier = Modifier) {
    val paso = if (sinAnimaciones()) null else androidx.compose.animation.core.rememberInfiniteTransition(label = "cargando")
        .animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(1200, easing = androidx.compose.animation.core.LinearEasing)), label = "destello")
    val gris = MaterialTheme.colorScheme.surfaceContainerHighest
    val luz = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.22f)
    Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0.35f, 0.6f, 0.45f).forEach { w ->
                androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth(w).height(14.dp).drawBehind {
                    val esquina = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx())
                    drawRoundRect(gris, cornerRadius = esquina)
                    val t = paso?.value ?: return@drawBehind
                    val ancho = 90.dp.toPx()
                    val x = -ancho + (size.width + ancho * 2) * t
                    drawRoundRect(androidx.compose.ui.graphics.Brush.horizontalGradient(
                        listOf(Color.Transparent, luz, Color.Transparent), startX = x - ancho, endX = x + ancho), cornerRadius = esquina)
                })
            }
        }
    }
}


/**
 * Escenario propio de ARVIKO en el panel de refrescar: la órbita y las estrellas del logo, y
 * etiquetas de precio y monedas de píxeles que flotan despacio (compra y venta). Sutil.
 */
@Composable
private fun NubesPixel(modifier: Modifier = Modifier) {
    val vaiven = if (sinAnimaciones()) 0.5f else androidx.compose.animation.core.rememberInfiniteTransition(label = "escenario").animateFloat(0f, 1f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(3000), androidx.compose.animation.core.RepeatMode.Reverse), label = "vaiven").value
    val tenue = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    val cian = androidx.compose.ui.graphics.Color(0xFF1BFBFD).copy(alpha = 0.55f)
    val oro = androidx.compose.ui.graphics.Color(0xFFFFC850).copy(alpha = 0.7f)
    androidx.compose.foundation.Canvas(modifier) {
        val p = 4.dp.toPx()
        fun px(x: Float, y: Float, c: androidx.compose.ui.graphics.Color) =
            drawRect(c, androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Size(p * 0.75f, p * 0.75f))
        // Órbita del logo, punteada.
        val cx = size.width / 2; val cy = size.height * 0.55f
        for (k in 0 until 60) {
            val a = k / 60f * 2 * Math.PI
            px(cx + (size.width * 0.46f * Math.cos(a)).toFloat(), cy + (size.height * 0.28f * Math.sin(a)).toFloat() - (Math.cos(a) * size.height * 0.12f).toFloat(), tenue)
        }
        // Estrellas de cuatro puntas.
        for ((fx, fy) in listOf(0.3f to 0.12f, 0.86f to 0.3f, 0.12f to 0.45f, 0.58f to 0.08f)) {
            val x = size.width * fx; val y = size.height * fy
            px(x, y - p, cian); px(x, y, cian); px(x, y + p, cian); px(x - p, y, cian); px(x + p, y, cian)
        }
        val sube = vaiven * p * 2
        // Etiqueta de precio (con su agujerito) y monedas que flotan.
        fun etiqueta(x0: Float, y0: Float) {
            val forma = listOf("..####", ".#####", "##.###", ".#####", "..####")
            forma.forEachIndexed { j, f -> f.forEachIndexed { i, ch -> if (ch == '#') px(x0 + i * p, y0 + j * p, cian) } }
        }
        fun moneda(x0: Float, y0: Float) {
            val forma = listOf(".##.", "####", "####", ".##.")
            forma.forEachIndexed { j, f -> f.forEachIndexed { i, ch -> if (ch == '#') px(x0 + i * p, y0 + j * p, oro) } }
        }
        etiqueta(size.width * 0.1f, size.height * 0.18f - sube)
        moneda(size.width * 0.78f, size.height * 0.12f + sube)
        moneda(size.width * 0.24f, size.height * 0.68f + sube / 2)
        etiqueta(size.width * 0.7f, size.height * 0.62f - sube / 2)
    }
}


/** Animación al añadir a la lista: ARVIKO con su carrito y una cajita que cae dentro. */
@Composable
private fun CaidaAlCarrito(modifier: Modifier = Modifier) {
    val caida = remember { androidx.compose.animation.core.Animatable(0f) }
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        caida.animateTo(1f, androidx.compose.animation.core.tween(700, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        kotlinx.coroutines.delay(700); visible = false
    }
    if (!visible) return
    androidx.compose.foundation.layout.Box(modifier.size(110.dp)) {
        Mascota(Escena.COMPRAR, 110.dp)
        // La cajita (oferta) cae desde arriba hasta el carrito.
        androidx.compose.foundation.layout.Box(Modifier.align(Alignment.TopEnd).padding(end = 22.dp)
            .graphicsLayer { translationY = caida.value * 52.dp.toPx() - 40.dp.toPx(); alpha = 1f - (caida.value - 0.85f).coerceAtLeast(0f) * 5 }
            .size(14.dp).background(androidx.compose.ui.graphics.Color(0xFFFFC850), RoundedCornerShape(3.dp)))
    }
}

/**
 * Si el teléfono tiene la letra muy grande, ARVIKO ofrece el Modo fácil UNA vez. Nunca se activa solo:
 * la persona elige (decisión del proyecto).
 */
/** Se ofrece solo si no está activo, no se ofreció antes y la letra del sistema es grande (130 % o más). */
internal fun ofrecerModoFacil(activo: Boolean, yaOfrecido: Boolean, letraSistema: Float) =
    !activo && !yaOfrecido && letraSistema >= 1.3f

@Composable
private fun TarjetaModoFacil(app: ArvikoApp) {
    val letraSistema = androidx.compose.ui.platform.LocalConfiguration.current.fontScale
    var ver by remember { mutableStateOf(ofrecerModoFacil(ModoFacil.activo, app.ajustes.modoFacilOfrecido, letraSistema)) }
    if (!ver) return
    val c = MaterialTheme.colorScheme
    Surface(color = c.secondaryContainer, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Mascota(Escena.SALUDO, 48.dp)
                Text("Veo que usas la letra grande. ¿Activo el Modo fácil? Todo se ve más grande y con botones más cómodos.",
                    style = MaterialTheme.typography.bodyMedium, color = c.onSecondaryContainer, modifier = Modifier.weight(1f).padding(start = 10.dp))
            }
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { ModoFacil.activo = true; app.ajustes.modoFacil = true; app.ajustes.modoFacilOfrecido = true; ver = false }, modifier = Modifier.hundir()) {
                    Text("Sí, activarlo")
                }
                TextButton(onClick = { app.ajustes.modoFacilOfrecido = true; ver = false }) { Text("No, gracias") }
            }
            Text("Puedes cambiarlo cuando quieras en Ajustes → Apariencia.", style = MaterialTheme.typography.bodySmall,
                color = c.onSecondaryContainer.copy(alpha = 0.85f), modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/** Abre un enlace sin cerrar la app si el teléfono no tiene nada que lo abra (auditoría de seguridad, U-1). */
private fun abrirEnlace(c: android.content.Context, url: String) {
    val ok = runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.isSuccess
    if (!ok) android.widget.Toast.makeText(c, "No hay ninguna app para abrir Telegram en este teléfono.", android.widget.Toast.LENGTH_LONG).show()
}
