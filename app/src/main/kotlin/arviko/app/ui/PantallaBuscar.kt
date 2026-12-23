package arviko.app.ui

import arviko.app.Recientes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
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
import androidx.compose.foundation.layout.wrapContentHeight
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

    /** Sale de Guardadas sin tocar el texto, los resultados ni los filtros: se vuelve a lo que había. Dice si estaba dentro. */
    fun salirDeGuardadas(): Boolean { val estaba = verGuardadas; verGuardadas = false; return estaba }
}

private val SUGERENCIAS = listOf("arroz", "pollo", "aceite", "huevos", "dólares", "leche en polvo")

@Composable
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
fun PantallaBuscar(app: ArvikoApp, estado: EstadoBusqueda, alComparar: (String) -> Unit, alImportar: () -> Unit,
                   alTendencias: () -> Unit = {}, modifier: Modifier = Modifier) {
    var ocultarMedicamentos by remember { mutableStateOf(app.ajustes.ocultarMedicamentos) }
    val totalOfertas = estado.totalOfertas
    val totalCabecera = totalOfertas ?: app.ajustes.ultimoTotalOfertas.takeIf { it > 0 }
    val estadoFilas = androidx.compose.foundation.lazy.rememberLazyListState()
    val alcance = rememberCoroutineScope()
    val contexto = LocalContext.current
    val foco = LocalFocusManager.current
    val colores = MaterialTheme.colorScheme

    val pendientes = estado.pendientes
    var verFiltros by remember { mutableStateOf(false) }
    // Al entrar o salir de Guardadas la fila vuelve al principio: así el chip de salida siempre se ve sin deslizar.
    LaunchedEffect(estado.verGuardadas) { estadoFilas.scrollToItem(0) }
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
        val hoy = arviko.motor.modelo.DiaCuba.hoy()
        niveles = filas.take(25).mapNotNull { f ->
            runCatching { app.tendencias.valorar(f, app.ciudad, hoy) }.getOrNull()?.let { f.ofertaId to it.nivel }
        }.toMap()
    }
    var grupos by remember { mutableStateOf<List<arviko.datos.entidades.GrupoEntidad>>(emptyList()) }
    // Búsquedas recientes (cifradas) y lo más anunciado hoy: botones bajo la búsqueda (0.21).
    var recientes by remember { mutableStateOf<List<String>>(emptyList()) }
    var masAnunciados by remember { mutableStateOf<List<arviko.datos.ProductoFrecuente>>(emptyList()) }
    LaunchedEffect(Unit) { recientes = withContext(Dispatchers.Default) { app.ajustes.recientes } }
    LaunchedEffect(app.tareas.terminadas, app.ciudad) {
        masAnunciados = runCatching { app.tendencias.masAnunciadosConConteo(app.ciudad, arviko.motor.modelo.DiaCuba.hoy()) }.getOrDefault(emptyList())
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
        app.ajustes.ultimoTotalOfertas = estado.totalOfertas ?: 0
        estado.pendientes = app.servicio.pendientesDeRecalcular()
        estado.cargadoTras = app.tareas.terminadas
        app.tareas.recalcularTrasActualizar(estado.pendientes)
    }

    fun alternarGuardadas() {
        if (!estado.salirDeGuardadas()) { estado.verGuardadas = true; recargarGuardados() }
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
                desde = c.desde ?: if (fl.dias > 0) arviko.motor.modelo.DiaCuba.hoy().minusDays(fl.dias - 1L) else null,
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
    val enResultados = estado.resultado != null || estado.verGuardadas || estado.buscando
    LazyVerticalGrid(columns = GridCells.Adaptive(340.dp),
        modifier = Modifier.fillMaxSize().graphicsLayer { translationY = altoPanel.toPx() * apertura },
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = LocalMargenBarra.current),
        verticalArrangement = Arrangement.spacedBy(3.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        if (!enResultados || estado.verGuardadas) item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.padding(start = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Mascota(Escena.REPOSO, 40.dp)
                Column(Modifier.weight(1f)) {
                    Text("ARVIKO Shop", fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, modifier = Modifier.semantics { heading() })
                    Text(listOfNotNull(app.ciudad, totalCabecera?.takeIf { it > 0 }?.let { String.format(java.util.Locale.forLanguageTag("es-ES"), "%,d ofertas", it) })
                        .joinToString(" · ").ifEmpty { "Ofertas de tus grupos" }, fontSize = 13.sp, color = colores.onSurfaceVariant)
                }
                EstrellaGuardadas(estado.verGuardadas) { alternarGuardadas() }
                BotonComoFunciona(Ayuda.BUSCAR)
            }
        }
        if (ciudades.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { SelectorCiudad(ciudades, app.ciudad, app::elegirCiudad) }
        // Si la ciudad se acaba de elegir, el aviso se quita al momento (aunque la base esté ocupada leyendo).
        val sinCiudad = grupos.firstOrNull { it.ciudad == null && it.id !in app.tareas.ciudadesElegidas }
        // En Guardadas no estorba: con letra grande empujaría el chip de salida bajo la barra flotante.
        if (sinCiudad != null && !app.tareas.trabajando && !estado.verGuardadas) item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colores.surfaceContainerHigh).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("¿De qué ciudad es «${sinCiudad.nombre}»? Así la tasa y los precios no se mezclan.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { app.tareas.pedirCiudad(sinCiudad.id, sinCiudad.nombre) }) { Text("Indicar") }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            CampoBusqueda(estado.texto, { estado.texto = it; Actividad.tocar() }, alBuscar = { buscar() },
                alBorrar = { estado.texto = ""; estado.resultado = null })
        }
        // Alertas de precio que se cumplieron al importar.
        if (app.tareas.avisos.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colores.secondaryContainer).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Iconos.Campana, null, Modifier.balanceo("cumplida" + app.tareas.avisos.joinToString { "${it.alerta.id}-${it.oferta.ofertaId}" }).size(18.dp), tint = Color.White)
                    Text("  Alertas de precio", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.weight(1f))
                    IconButton(onClick = { app.tareas.avisos = emptyList() }) { Icon(Iconos.Cerrar, "Cerrar alertas", Modifier.size(16.dp), tint = Color.White) }
                }
                app.tareas.avisos.forEach { a ->
                    Text("${nombreProducto(a.oferta.producto)}: " +
                        (unitarioCorto(a.oferta)?.takeIf { a.alerta.porUnidad } ?: "${importeTexto(a.oferta)} ${monedaTexto(a.oferta)}") +
                        " · ${grupoCorto(a.oferta.grupo)}", style = MaterialTheme.typography.bodyMedium, color = Color.White,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { estado.abierta = a.oferta }.wrapContentHeight(Alignment.CenterVertically).padding(vertical = 4.dp))
                }
            }
        }
        if (pendientes > 0 || app.tareas.trabajando) item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colores.primaryContainer).padding(12.dp)) {
                if (app.tareas.trabajando) ProgresoTarea(app.tareas)
                else {
                    Text("ARVIKO lee mejor los anuncios desde esta versión. Recalcula $pendientes anuncios guardados para corregir sus precios (sin importar otra vez).",
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { app.tareas.recalcular() }) { Text("Recalcular ahora") }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { TarjetaModoFacil(app) }
        item(span = { GridItemSpan(maxLineSpan) }) {
            LazyRow(state = estadoFilas, horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                item { ChipGuardadas(favoritas.size, estado.verGuardadas) { alternarGuardadas() } }
                if (!estado.verGuardadas) {
                    item {
                        val n = estado.filtros.activos
                        Chip(if (n > 0) "Filtros ($n)" else "Filtros", n > 0, Iconos.Ajustes) { verFiltros = true }
                    }
                    if (estado.filtros.activos > 0) item { Chip("Quitar filtros", false, Iconos.Cerrar) { estado.filtros = Filtros(); buscar() } }
                    item {
                        val barato = estado.filtros.orden == arviko.motor.busqueda.Orden.PRECIO_UNITARIO
                        Chip("Más barato", barato, Iconos.Abajo, alFinal = true) {
                            estado.filtros = estado.filtros.copy(orden = if (barato) arviko.motor.busqueda.Orden.FECHA else arviko.motor.busqueda.Orden.PRECIO_UNITARIO); buscar()
                        }
                    }
                    item { Chip("Hoy", estado.filtros.dias == 1) { estado.filtros = estado.filtros.copy(dias = if (estado.filtros.dias == 1) 0 else 1); buscar() } }
                    item { Chip("Con domicilio", estado.filtros.soloDomicilio, Iconos.Domicilio) { estado.filtros = estado.filtros.copy(soloDomicilio = !estado.filtros.soloDomicilio); buscar() } }
                    item { Chip("7 días", estado.filtros.dias == 7) { estado.filtros = estado.filtros.copy(dias = if (estado.filtros.dias == 7) 0 else 7); buscar() } }
                    item { Chip("Sin precios dudosos", estado.filtros.ocultarDudosos) { estado.filtros = estado.filtros.copy(ocultarDudosos = !estado.filtros.ocultarDudosos); buscar() } }
                    item { Chip("Sin medicamentos", ocultarMedicamentos) { ocultarMedicamentos = !ocultarMedicamentos; app.ajustes.ocultarMedicamentos = ocultarMedicamentos; buscar() } }
                    item { Chip("Ver quién compra", estado.incluirCompras, Iconos.Compra) { estado.incluirCompras = !estado.incluirCompras; buscar() } }
                }
            }
        }

        val r = estado.resultado
        when {
            estado.verGuardadas -> {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (listaGuardadas.isEmpty() && favoritosPerdidos.isEmpty()) Vacio("Aún no has guardado ofertas", "Abre una oferta y toca «Guardar» para tenerla aquí.")
                    else Text("${listaGuardadas.size + favoritosPerdidos.size} guardadas" +
                        (if (agotadas.isNotEmpty()) " · ${agotadas.size} agotadas" else ""), fontSize = 13.sp, color = colores.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
                }
                // Un favorito se consigue más barato: ARVIKO se sorprende.
                items(bajadas, key = { "b${it.favorito.id}" }) { b ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colores.secondaryContainer).clickable { estado.abierta = b.oferta }.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Mascota(Escena.SORPRESA, 56.dp)
                        Column(Modifier.padding(start = 8.dp)) {
                            Text("¡Bajó ${b.favorito.producto}!", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            Text("Ahora " + (unitarioCorto(b.oferta) ?: "${importeTexto(b.oferta)} CUP") + " en ${grupoCorto(b.oferta.grupo)}",
                                style = MaterialTheme.typography.bodySmall, color = Color(0xFFCFE0FF))
                        }
                    }
                }
                // Ya no disponibles: el anuncio se borró. Se muestra lo que se copió al guardarlo.
                items(favoritosPerdidos, key = { "p${it.grupoId}-${it.mensajeIdOrigen}-${it.indice}" }) { fp ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(12.dp)).background(colores.surfaceContainer).padding(start = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                            Text(nombreProducto(fp.producto), fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, color = colores.onSurfaceVariant)
                            Text("Ya no disponible: el anuncio se borró" + (fp.precioCentimos?.let { " · era ${importe(it / 100.0)} ${fp.moneda ?: ""}" } ?: ""),
                                fontSize = 12.sp, color = colores.error)
                        }
                        IconButton(onClick = { alcance.launch { app.guardados.quitarFavorito(fp); recargarGuardados() } }) {
                            Icon(Iconos.Cerrar, "Quitar de guardadas", Modifier.size(18.dp))
                        }
                    }
                }
                items(listaGuardadas, key = { "g" + it.ofertaId }) { f ->
                    OfertaFila(f, alAbrir = { estado.abierta = f }, alAnadir = { alternarLista(f) }, enLista = estaEnLista(f))
                }
            }
            totalOfertas == 0 -> item(span = { GridItemSpan(maxLineSpan) }) { SinDatos(alImportar) }
            estado.buscando && r == null -> {
                item(span = { GridItemSpan(maxLineSpan) }) { BuscandoConArviko() }
                items(3) { TarjetaCargando() }
            }
            r == null -> {
                // Resumen al abrir (0.20): lo nuevo de lo que sigue la persona.
                val nuevas = busquedas.sumOf { it.nuevas }
                if (nuevas > 0) item(span = { GridItemSpan(maxLineSpan) }) {
                    LaminaMascota(if (nuevas == 1) "1 oferta nueva de lo que sigues" else "$nuevas ofertas nuevas de lo que sigues", "Ver las nuevas", Escena.BUSCAR) {
                        busquedas.firstOrNull { it.nuevas > 0 }?.let { estado.texto = it.busqueda.texto; buscar() }
                    }
                }
                if (bajadas.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    LaminaMascota(if (bajadas.size == 1) "1 guardada bajó de precio" else "${bajadas.size} guardadas bajaron de precio", "Verlas", Escena.SORPRESA) {
                        estado.verGuardadas = true; recargarGuardados()
                    }
                }
                if (busquedas.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { TituloSeccion("Sigues estas búsquedas") }
                    items(busquedas, key = { "s" + it.busqueda.id }) { b ->
                        FilaBusquedaSeguida(b, avisando = b.busqueda.avisar, recien = recienEncendida == b.busqueda.id,
                            alAbrir = { estado.texto = b.busqueda.texto; buscar() },
                            alAvisar = {
                                if (!b.busqueda.avisar) { pedirPermisoAvisos(); recienEncendida = b.busqueda.id }
                                alcance.launch { app.guardados.avisar(b.busqueda.id, !b.busqueda.avisar); recargarGuardados() }
                            },
                            alQuitar = { alcance.launch { app.guardados.borrarBusqueda(b.busqueda.id); recargarGuardados() } })
                    }
                }
                if (recientes.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Recientes", fontSize = 13.sp, color = colores.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, end = 10.dp))
                        LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            items(recientes) { s -> Chip(s, false) { estado.texto = s; buscar() } }
                        }
                        Box(Modifier.size(48.dp).clickable(onClickLabel = "Borrar búsquedas recientes") {
                            recientes = emptyList(); app.tareas.enSegundoPlano { app.ajustes.recientes = emptyList() }
                        }, contentAlignment = Alignment.Center) { Icon(Iconos.Cerrar, "Borrar recientes", Modifier.size(16.dp), tint = colores.onSurfaceVariant) }
                    }
                }
                if (masAnunciados.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) { TituloSeccion("Lo más anunciado hoy") }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(masAnunciados, key = { it.producto }) { p ->
                                val nombre = nombreProducto(p.producto)
                                Column(Modifier.width(84.dp).clickable(onClickLabel = "Buscar $nombre") { estado.texto = nombre; buscar() }) {
                                    DibujoProducto(p.producto, categoriaDe(p.producto), Modifier.fillMaxWidth().height(70.dp), lado = 84.dp, ancho = true)
                                    Text(nombre, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, minLines = 2, lineHeight = 15.sp, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                                    Text(if (p.anuncios == 1) "1 oferta" else "${p.anuncios} ofertas", fontSize = 12.sp, color = colores.onSurfaceVariant, maxLines = 1)
                                }
                            }
                        }
                    }
                }
                if (recientes.isEmpty() && masAnunciados.isEmpty() && busquedas.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(start = 8.dp, top = 10.dp)) {
                        Text("Prueba con", fontSize = 13.sp, color = colores.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
                        FlowFilaSugerencias { s -> estado.texto = s; buscar() }
                    }
                }
                if (totalOfertas != 0) item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        TituloSeccion("Tasa de hoy en tus grupos")
                        TarjetaTasa(app, alTendencias)
                    }
                }
            }
            else -> {
                // Buscando otra cosa: las ofertas anteriores se quedan (atenuadas) y ARVIKO busca encima.
                if (estado.buscando) item(span = { GridItemSpan(maxLineSpan) }) { BuscandoConArviko() }
                r.mensajes.filterNot { it.startsWith("sin resultados") }.forEach { m -> item(span = { GridItemSpan(maxLineSpan) }) { Text(mensajeLegible(m), style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp)) } }
                if (r.filas.any { it.esMedicamento }) item(span = { GridItemSpan(maxLineSpan) }) {
                    val a = LocalAvisos.current
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(a.medicamentoFondo).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Iconos.Aviso, null, Modifier.size(20.dp), tint = a.medicamentoTexto)
                        Text("Hay medicamentos. Venderlos sin control puede ser ilegal: comprueba receta, origen y caducidad.",
                            style = MaterialTheme.typography.bodySmall, color = a.medicamentoTexto)
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Encontró algo: ARVIKO celebra un momento (una vez por búsqueda) y se queda quieto.
                        if (r.filas.isNotEmpty() && !estado.buscando) androidx.compose.runtime.key(estado.generacion) {
                            Mascota(Escena.CELEBRAR, 36.dp, Modifier.padding(end = 6.dp))
                        }
                        Text(if (r.total == 1) "1 oferta" else "${r.total} ofertas", fontSize = 13.sp, color = colores.onSurfaceVariant, modifier = Modifier.weight(1f))
                        val yaGuardada = busquedas.any { it.busqueda.texto.equals(estado.texto.trim(), ignoreCase = true) }
                        if (!yaGuardada && estado.texto.isNotBlank()) Row(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable {
                            alcance.launch { app.guardados.guardarBusqueda(estado.texto); recargarGuardados() }
                        }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Iconos.Campana, null, Modifier.size(16.dp), tint = colores.secondary)
                            Text("  Seguir esta búsqueda", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colores.secondary)
                        }
                    }
                }
                if (r.filas.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                    Vacio("No hay ofertas para «${estado.texto}»", "Prueba con otra palabra, otra ciudad o quita filtros.", Escena.TRISTE)
                }
                val posicion = r.filas.withIndex().associate { (i, f) -> f.ofertaId to i }
                val bajaron = bajaronDePrecio(r.filas)
                // La zona (ciudad del grupo) solo si no se está mirando ya una ciudad.
                val zonaDe = if (app.ciudad != null) emptyMap() else grupos.associate { it.id to it.ciudad }
                val mejor = if (r.consulta.orden != arviko.motor.busqueda.Orden.FECHA) mejorPrecio(r.filas) else null
                val fila: @Composable (FilaOferta, Modifier) -> Unit = { f, m0 ->
                    val esLaMejor = f.ofertaId == mejor?.first?.ofertaId
                    OfertaFila(f, alAbrir = { estado.abierta = f }, alAnadir = { alternarLista(f) }, enLista = estaEnLista(f),
                        modifier = m0.aparecer(posicion[f.ofertaId] ?: 0, estado.generacion, atenuada = estado.buscando),
                        esMejor = esLaMejor, destacada = esLaMejor, veces = r.vecesPublicado[f.ofertaId] ?: 1, zona = zonaDe[f.grupoId],
                        bajo = f.ofertaId in bajaron, nivel = niveles[f.ofertaId])
                }
                            // Ordenadas por fecha: un separador por día («Hoy», «Ayer», «Lunes 1 de diciembre»).
                if (r.consulta.orden == arviko.motor.busqueda.Orden.FECHA) {
                    r.filas.groupBy { it.fechaDia }.forEach { (dia, filas) ->
                        item(key = "dia$dia", span = { GridItemSpan(maxLineSpan) }) {
                            Text(etiquetaDia(dia), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colores.secondary,
                                modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 2.dp).then(if (Animaciones.reducir) Modifier else Modifier.animateItem()))
                        }
                        items(filas, key = { it.ofertaId }) { f -> fila(f, (if (Animaciones.reducir) Modifier else Modifier.animateItem())) }
                    }
                } else {
                    // Arriba la mejor oferta; debajo, el resto en su orden.
                    val ordenadas = if (mejor != null) listOf(mejor.first) + r.filas.filter { it.ofertaId != mejor.first.ofertaId } else r.filas
                    items(ordenadas, key = { it.ofertaId }) { f -> fila(f, (if (Animaciones.reducir) Modifier else Modifier.animateItem())) }
                }
            }
        }
    }
    // Al añadir a la lista: una cajita cae al carrito de ARVIKO (abajo a la derecha).
    if (cayendo > 0) androidx.compose.runtime.key(cayendo) { CaidaAlCarrito(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = LocalMargenBarra.current + 4.dp)) }
    }
    }

    app.tareas.preguntarCiudad?.let { (id, nombre, sugerencia) ->
        DialogoCiudad(nombre, null, sugerencia, alCerrar = { app.tareas.cerrarPreguntaCiudad() }) { app.tareas.ciudadElegida(id, it) }
    }
    if (verFiltros) HojaFiltros(estado.filtros, grupos, alCerrar = { verFiltros = false }) { nuevos ->
        estado.filtros = nuevos; verFiltros = false; buscar()
    }
    estado.abierta?.let { f ->
        HojaDetalle(app, f, consulta = estado.resultado?.consulta?.takeIf { !estado.verGuardadas }, veces = estado.resultado?.vecesPublicado?.get(f.ofertaId) ?: 1, alCerrar = { estado.abierta = null },
            alComparar = { estado.abierta = null; alComparar(f.producto) },
            alContactar = { RepositorioOfertas.enlaceTelegram(f)?.let { abrirEnlace(contexto, it) } },
            esFavorita = esFavorita(f), alFavorito = { alternarFavorito(f) })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowFilaSugerencias(alElegir: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        SUGERENCIAS.forEach { s -> Chip(s, false) { alElegir(s) } }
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


/** Botón de filtro o atajo del boceto: 34 dp de alto, esquina 10, azul cuando está activo; la zona de toque mide 48 dp. */
/** Primer chip de la fila: entra en Guardadas y, estando dentro, se ve azul con una ✕ para salir. */
@Composable
internal fun ChipGuardadas(cuantas: Int, activo: Boolean, alTocar: () -> Unit) {
    Chip(if (cuantas == 0) "Guardadas" else "Guardadas ($cuantas)", activo, if (activo) Iconos.Cerrar else Iconos.EstrellaVacia, alFinal = activo, alTocar = alTocar)
}

/** La estrella de la cabecera: entra en Guardadas y, rellena y azul, sale de ellas. */
@Composable
internal fun EstrellaGuardadas(activa: Boolean, alTocar: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val texto = if (activa) "Salir de guardadas" else "Ver guardadas"
    Box(Modifier.size(48.dp).clickable(onClickLabel = texto, role = androidx.compose.ui.semantics.Role.Button, onClick = alTocar).semantics { selected = activa },
        contentAlignment = Alignment.Center) {
        Icon(if (activa) Iconos.Estrella else Iconos.EstrellaVacia, texto, Modifier.size(22.dp), tint = if (activa) c.primary else c.onSurfaceVariant)
    }
}

@Composable
fun Chip(texto: String, activo: Boolean, icono: androidx.compose.ui.graphics.vector.ImageVector? = null, alFinal: Boolean = false, alTocar: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.heightIn(min = 48.dp).clickable(onClickLabel = texto, role = androidx.compose.ui.semantics.Role.Button, onClick = alTocar)
        .semantics { selected = activo }, contentAlignment = Alignment.Center) {
        Row(Modifier.heightIn(min = 34.dp).clip(RoundedCornerShape(10.dp)).background(if (activo) c.primary else c.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val tinte = if (activo) Color.White else c.onSurface
            if (icono != null && !alFinal) Icon(icono, null, Modifier.size(14.dp), tint = tinte)
            Text(texto, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = tinte, maxLines = 1, softWrap = false)
            if (icono != null && alFinal) Icon(icono, null, Modifier.size(14.dp), tint = tinte)
        }
    }
}

/** Lámina azul con ARVIKO y un botón blanco (banner «5 ofertas nuevas de lo que sigues»). */
@Composable
fun LaminaMascota(titulo: String, boton: String, escena: Escena, alTocar: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF0B3FA6)).padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(titulo, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White, letterSpacing = (-0.2).sp)
            Box(Modifier.padding(top = 10.dp).heightIn(min = 48.dp).clickable(onClickLabel = boton, onClick = alTocar), contentAlignment = Alignment.CenterStart) {
                Text(boton, Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White).padding(horizontal = 16.dp, vertical = 9.dp),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0A56CC))
            }
        }
        Mascota(escena, 72.dp)
    }
}

/** Fila de «Sigues estas búsquedas»: la lupa, el texto, «N nuevas», la campana de alerta y quitarla. */
@Composable
fun FilaBusquedaSeguida(b: arviko.datos.BusquedaConNuevas, avisando: Boolean, recien: Boolean, alAbrir: () -> Unit, alAvisar: () -> Unit, alQuitar: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(12.dp)).background(c.surfaceContainer), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClickLabel = "Buscar ${b.busqueda.texto}", onClick = alAbrir).padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Iconos.Buscar, null, Modifier.size(18.dp), tint = c.onSurface)
            Text(b.busqueda.texto, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (b.nuevas > 0) Text(if (b.nuevas == 1) "1 nueva" else "${b.nuevas} nuevas", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c.primary).padding(horizontal = 9.dp, vertical = 4.dp))
        }
        Box(Modifier.size(44.dp).clickable(onClickLabel = if (avisando) "Apagar alerta" else "Encender alerta", role = androidx.compose.ui.semantics.Role.Switch, onClick = alAvisar),
            contentAlignment = Alignment.Center) {
            Icon(Iconos.Campana, if (avisando) "Apagar alerta" else "Avisarme de ofertas nuevas",
                Modifier.size(18.dp).then(if (recien && avisando) Modifier.balanceo() else Modifier),
                tint = if (avisando) c.secondary else c.onSurfaceVariant.copy(alpha = 0.6f))
        }
        Box(Modifier.size(44.dp).clickable(onClickLabel = "Quitar búsqueda guardada", onClick = alQuitar), contentAlignment = Alignment.Center) {
            Icon(Iconos.Cerrar, "Quitar búsqueda guardada", Modifier.size(16.dp), tint = c.onSurfaceVariant)
        }
    }
}

/** Los avisos del motor llevan claves internas: se cuentan en palabras de persona. */
internal fun mensajeLegible(m: String): String = when (m.removePrefix("pendiente de aclarar: ")) {
    "moneda_supuesta_cup" -> "Sin moneda en la búsqueda: se muestran precios en CUP."
    "rango_invertido" -> "El rango de precios está al revés: pon primero el más bajo."
    "monedas_distintas_en_el_rango" -> "El rango mezcla dos monedas: usa una sola."
    else -> m
}
