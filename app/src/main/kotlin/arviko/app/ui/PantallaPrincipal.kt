package arviko.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.add
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import arviko.app.ArvikoApp
import kotlinx.coroutines.delay

enum class Seccion(val titulo: String, val icono: ImageVector) {
    BUSCAR("Buscar", Iconos.Buscar), TENDENCIAS("Tendencias", Iconos.Tendencias), LISTA("Lista", Iconos.Lista), IMPORTAR("Importar", Iconos.Importar),
    AJUSTES("Ajustes", Iconos.Ajustes)
}

/** Pantalla de inicio con el logo y después la navegación con barra inferior; «Comparar» se abre desde un resultado. */
@Composable
fun PantallaPrincipal(app: ArvikoApp, modo: ModoTema, alCambiarTema: (ModoTema) -> Unit,
                      letra: Float = 1f, alCambiarLetra: (Float) -> Unit = {}) {
    var inicio by rememberSaveable { mutableStateOf(true) }
    // Sin animaciones, la pantalla de inicio dura menos (arranque más rápido en móviles sencillos).
    val quieta = sinAnimaciones()
    LaunchedEffect(Unit) { if (inicio) { delay(if (quieta) 500 else 1100); inicio = false } }
    // Ninguna pantalla se enseña hasta que los datos estén abiertos: todas los leen.
    val esperando = inicio || app.estadoBase != ArvikoApp.EstadoBase.LISTA
    if (app.estadoBase == ArvikoApp.EstadoBase.NO_DISPONIBLE) AvisoDatosNoDisponibles(
        alReintentar = { app.abrirBaseEnSegundoPlano() }, alEmpezarDeCero = { app.abrirBaseEnSegundoPlano(deCero = true) })
    if (quieta) { if (esperando) PantallaInicio() else Navegacion(app, modo, alCambiarTema, letra, alCambiarLetra) }
    else Crossfade(targetState = esperando, label = "inicio") { mostrarInicio ->
        if (mostrarInicio) PantallaInicio() else Navegacion(app, modo, alCambiarTema, letra, alCambiarLetra)
    }
}

/** Siempre sobre el fondo del logo, sea cual sea el tema. */
@Composable
fun PantallaInicio() {
    Box(Modifier.fillMaxSize().background(Marca.Fondo), contentAlignment = Alignment.Center) {
        Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            LogoArviko(176.dp)
            Spacer(Modifier.height(20.dp))
            Text("ARVIKO Shop", color = Marca.Cian, fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp)
            Text("Ofertas de tus grupos, en tu teléfono", color = Marca.Cian.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
            Mascota(Escena.SALUDO, 88.dp, Modifier.padding(top = 18.dp))
        }
    }
}

@Composable
private fun Navegacion(app: ArvikoApp, modo: ModoTema, alCambiarTema: (ModoTema) -> Unit, letra: Float, alCambiarLetra: (Float) -> Unit) {
    var seccion by rememberSaveable { mutableStateOf(Seccion.BUSCAR) }
    var comparando by rememberSaveable { mutableStateOf<String?>(null) }
    // La búsqueda vive aquí para que siga ahí al volver de «Comparar» o de otra sección.
    val busqueda = remember { EstadoBusqueda() }
    LaunchedEffect(app.tareas.consultaPendiente) { if (app.tareas.consultaPendiente != null) { seccion = Seccion.BUSCAR; comparando = null } }
    // «Atrás» del teléfono: primero cierra Comparar, luego vuelve a Buscar; desde Buscar, sale de la app.
    androidx.activity.compose.BackHandler(enabled = comparando != null || seccion != Seccion.BUSCAR || busqueda.verGuardadas) {
        if (comparando != null) comparando = null else if (seccion != Seccion.BUSCAR) seccion = Seccion.BUSCAR else busqueda.salirDeGuardadas()
    }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, contentWindowInsets = androidx.compose.foundation.layout.WindowInsets.Companion.statusBars.union(
            androidx.compose.foundation.layout.WindowInsets.Companion.systemBars.union(androidx.compose.foundation.layout.WindowInsets.Companion.displayCutout)
                .only(androidx.compose.foundation.layout.WindowInsetsSides.Horizontal)),
        ) { relleno ->
        val sentido = androidx.compose.ui.platform.LocalLayoutDirection.current
        // En horizontal la barra de Android (botones) queda a un lado: el contenido y la barra flotante no pasan por debajo.
        val ladoIzq = relleno.calculateLeftPadding(sentido); val ladoDer = relleno.calculateRightPadding(sentido)
        val m = Modifier.padding(top = relleno.calculateTopPadding(), start = ladoIzq, end = ladoDer)
        val densidad = androidx.compose.ui.platform.LocalDensity.current
        val inferior = androidx.compose.foundation.layout.WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        var altoBarra by remember { mutableStateOf(70.dp) }
        // Lo último de cada pantalla (y lo que flota sobre ella) se detiene aquí: el contenido pasa por detrás de la barra.
        val margen = inferior + SEPARACION_BARRA + altoBarra + 12.dp
        // Cualquier toque despierta a ARVIKO (se mira sin consumir el toque).
        androidx.compose.runtime.CompositionLocalProvider(LocalMargenBarra provides margen) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope { while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); Actividad.tocar() } }
        }) {
        AnimatedContent(targetState = comparando to seccion, label = "seccion",
            transitionSpec = { if (Animaciones.reducir) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                else fadeIn() togetherWith fadeOut() }) { (comp, sec) ->
            val columna = m.anchoMaximo(if (comp == null && sec == Seccion.BUSCAR) ANCHO_REJILLA else ANCHO_LECTURA)
            when {
                comp != null -> PantallaComparar(app, comp, alVolver = { comparando = null }, modifier = columna)
                sec == Seccion.BUSCAR -> PantallaBuscar(app, busqueda, alComparar = { comparando = it }, alImportar = { seccion = Seccion.IMPORTAR },
                    alTendencias = { seccion = Seccion.TENDENCIAS }, modifier = columna)
                sec == Seccion.TENDENCIAS -> PantallaTendencias(app, modifier = columna)
                sec == Seccion.LISTA -> PantallaLista(app, modifier = columna)
                sec == Seccion.IMPORTAR -> PantallaImportar(app, modifier = columna)
                else -> PantallaAjustes(app, modo, alCambiarTema, letra = letra, alCambiarLetra = alCambiarLetra, modifier = columna)
            }
        }
        // Guía corta la primera vez que se abre la app.
        var verGuia by remember { mutableStateOf(!app.ajustes.guiaVista) }
        if (verGuia) GuiaInicial(alTerminar = { app.ajustes.guiaVista = true; verGuia = false; seccion = Seccion.IMPORTAR })
        else if (arviko.app.BaseCifrada.reiniciada || remember { arviko.app.BaseCifrada.hayAviso(app) }) AvisoDatosReiniciados(app)
        else AvisoVersionNueva(app)
        BarraFlotante(seccion.takeIf { comparando == null }, Modifier.align(Alignment.BottomCenter)
            .padding(bottom = inferior + SEPARACION_BARRA, start = 16.dp + ladoIzq, end = 16.dp + ladoDer)
            .onSizeChanged { altoBarra = with(densidad) { it.height.toDp() } }) { if (it == Seccion.BUSCAR) busqueda.salirDeGuardadas(); seccion = it; comparando = null }
        }
        }
    }
}

private val SEPARACION_BARRA = 12.dp

/** Espacio que ocupa la barra flotante abajo: las pantallas lo dejan al final de lo que se desplaza. */
internal val LocalMargenBarra = androidx.compose.runtime.compositionLocalOf { 0.dp }

/**
 * Barra de secciones flotante en forma de píldora, separada de los bordes y por encima de la barra de Android.
 * La activa va en una píldora azul que se desliza hasta ella y su icono da un saltito. Si no caben los nombres
 * (pantalla estrecha o letra grande) quedan solo los iconos; TalkBack lee el nombre igual.
 */
@Composable
internal fun BarraFlotante(actual: Seccion?, modifier: Modifier = Modifier, alElegir: (Seccion) -> Unit) {
    val c = MaterialTheme.colorScheme
    val conNombres = anchoEnLetras() >= 330f
    val quieta = sinAnimaciones()
    val forma = androidx.compose.foundation.shape.RoundedCornerShape(50)
    androidx.compose.material3.Surface(modifier.widthIn(max = 460.dp).fillMaxWidth(), shape = forma,
        color = c.surfaceContainerHigh, shadowElevation = 8.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, c.outline.copy(alpha = 0.6f))) {
        val indice = actual?.ordinal ?: -1
        val pildora by androidx.compose.animation.core.animateFloatAsState(indice.coerceAtLeast(0).toFloat(),
            if (quieta) androidx.compose.animation.core.snap() else androidx.compose.animation.core.spring(dampingRatio = 0.7f, stiffness = 400f), label = "pildora")
        Row(Modifier.padding(6.dp).drawBehind {
            if (indice < 0) return@drawBehind
            val ancho = size.width / Seccion.entries.size
            drawRoundRect(c.primary, androidx.compose.ui.geometry.Offset(pildora * ancho, 0f),
                androidx.compose.ui.geometry.Size(ancho, size.height), androidx.compose.ui.geometry.CornerRadius(size.height / 2))
        }, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            Seccion.entries.forEach { s ->
                val activa = s == actual
                val escala by androidx.compose.animation.core.animateFloatAsState(if (activa && !quieta) 1.15f else 1f,
                    androidx.compose.animation.core.spring(dampingRatio = 0.45f, stiffness = 500f), label = "salto")
                val color = if (activa) Color.White else c.onSurfaceVariant
                Column(Modifier.weight(1f).height(if (conNombres) 58.dp else 48.dp).clip(forma)
                    .clickable(onClickLabel = s.titulo) { alElegir(s) }
                    .semantics { contentDescription = s.titulo; selected = activa },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(s.icono, contentDescription = null, tint = color,
                        modifier = Modifier.size(24.dp).graphicsLayer { scaleX = escala; scaleY = escala })
                    if (conNombres) Text(s.titulo, fontSize = 10.5.sp, color = color, maxLines = 1,
                        softWrap = false, fontWeight = if (activa) FontWeight.SemiBold else FontWeight.Medium)
                }
            }
        }
    }
}

/** Términos de la API de Telegram (2.2): aviso destacado en la presentación inicial y en la entrada. */
const val AVISO_API_TELEGRAM = "ARVIKO usa la API de Telegram. No es una app de Telegram ni está afiliada a Telegram."

/** Aviso destacado (recuadro de color) de que ARVIKO usa la API de Telegram. */
@Composable
fun AvisoApiTelegram(modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(modifier.fillMaxWidth(), color = c.secondaryContainer, contentColor = c.onSecondaryContainer,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)) {
        Text(AVISO_API_TELEGRAM, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
    }
}

/** Tres pasos para empezar; se ve una sola vez (y se puede saltar). El aviso de la API se ve en todos. */
@Composable
private fun GuiaInicial(alTerminar: () -> Unit) {
    val pasos = listOf(
        Triple(Iconos.Importar, "1. Conecta Telegram", "En Importar entras con tu número y el código que te manda Telegram. ARVIKO solo lee los grupos que elijas."),
        Triple(Iconos.Buscar, "2. Busca como hablas", "«pollo hasta 900 la libra», «aceite», «dólar». Te muestra lo más barato y el precio por libra o por kilo."),
        Triple(Iconos.Campana, "3. Guarda y recibe avisos", "Añade a la lista de la compra con +, guarda búsquedas y toca la campana para que te avise de ofertas nuevas."),
    )
    var paso by remember { mutableStateOf(0) }
    val c = MaterialTheme.colorScheme
    androidx.compose.material3.AlertDialog(
        onDismissRequest = alTerminar,
        icon = { Mascota(Escena.SALUDO, 72.dp) },
        title = { Text(pasos[paso].second) },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(pasos[paso].third, style = MaterialTheme.typography.bodyMedium)
                if (arviko.app.telegram.Telegram.disponible) AvisoApiTelegram(Modifier.padding(top = 12.dp))
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.Center) {
                    pasos.indices.forEach { i ->
                        Box(Modifier.padding(3.dp).size(8.dp).clip(androidx.compose.foundation.shape.CircleShape)
                            .background(if (i == paso) c.secondary else c.outlineVariant))
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = { if (paso < pasos.lastIndex) paso++ else alTerminar() }) {
                Text(if (paso < pasos.lastIndex) "Siguiente" else "Empezar")
            }
        },
        dismissButton = { if (paso < pasos.lastIndex) androidx.compose.material3.TextButton(onClick = alTerminar) { Text("Saltar") } },
    )
}

/**
 * Versión nueva, dentro de la app: ARVIKO lo anuncia con su megáfono. Se comprueba al abrir si pasaron
 * más de [arviko.app.AvisoVersion.HORAS_ENTRE_COMPROBACIONES] horas (antes era una vez al día y una versión
 * publicada por la tarde no se veía hasta el día siguiente; decisión del proyecto, 5 dic 2026), solo con el aviso encendido, y sale una sola vez por versión: si se avisó
 * por notificación o aquí, no se repite. Decisión del proyecto (4 dic 2026).
 */
@Composable
private fun AvisoVersionNueva(app: ArvikoApp) {
    val contexto = androidx.compose.ui.platform.LocalContext.current
    var nueva by remember { mutableStateOf<arviko.datos.EstadoActualizacion.Nueva?>(null) }
    LaunchedEffect(Unit) {
        if (!app.ajustes.avisoVersion) return@LaunchedEffect
        val ahora = System.currentTimeMillis() / 1000
        if (ahora - app.ajustes.ultimaComprobacionVersion < arviko.app.AvisoVersion.HORAS_ENTRE_COMPROBACIONES * 3600) {
            // Se preguntó hace poco (el aviso en segundo plano o una apertura anterior): se usa lo guardado.
            val pendiente = app.ajustes.versionPendiente
            if (pendiente != null && pendiente != app.ajustes.versionVistaEnApp)
                nueva = arviko.datos.EstadoActualizacion.Nueva(pendiente, app.ajustes.enlacePendiente ?: arviko.datos.Actualizaciones.URL_LANZAMIENTOS)
            return@LaunchedEffect
        }
        val instalada = runCatching { contexto.packageManager.getPackageInfo(contexto.packageName, 0).versionName }.getOrNull() ?: return@LaunchedEffect
        val e = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { arviko.app.comprobarActualizacion(instalada) }
        if (e is arviko.datos.EstadoActualizacion.NoSePudo) return@LaunchedEffect
        app.ajustes.ultimaComprobacionVersion = ahora
        if (e is arviko.datos.EstadoActualizacion.Nueva) {
            app.ajustes.versionPendiente = e.version; app.ajustes.enlacePendiente = e.enlace
            if (e.version != app.ajustes.versionVistaEnApp) nueva = e
        } else app.ajustes.versionPendiente = null
    }
    var actualizando by remember { mutableStateOf<arviko.datos.EstadoActualizacion.Nueva?>(null) }
    // Al tocar la notificación de versión nueva se abre directo «Descargar» (0.20, decisión de Roz).
    LaunchedEffect(app.tareas.actualizarPendiente) {
        app.tareas.actualizarPendiente?.let { v ->
            app.tareas.actualizarPendiente = null
            app.ajustes.versionVistaEnApp = v; nueva = null
            actualizando = arviko.datos.EstadoActualizacion.Nueva(v, arviko.app.Enlaces.WEB)
        }
    }
    fun abrirWeb() =
        runCatching { contexto.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(arviko.app.Enlaces.WEB))) }
    actualizando?.let { a -> ActualizarAhora(a.version, alWeb = { abrirWeb() }) { actualizando = null } }
    val n = nueva ?: return
    fun cerrar() { app.ajustes.versionVistaEnApp = n.version; nueva = null }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = ::cerrar,
        icon = { Mascota(Escena.ANUNCIO, if (pocoAncho()) 80.dp else 120.dp) },
        title = { Text("¡Hay una versión nueva!", textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
        text = {
            // Con letra muy grande el texto se desplaza; los botones siguen visibles.
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
            Text("ARVIKO Shop ${n.version} ya está lista. Trae mejoras y arreglos.\n\n" +
                "Toca «Descargar» y tu navegador bajará el archivo. Nada se instala sin que toques «Instalar».",
                style = MaterialTheme.typography.bodyMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth())
            }
        },
        // Botones uno debajo de otro, anchos: fáciles de tocar con letra grande.
        confirmButton = {
            Column(Modifier.fillMaxWidth()) {
                val ancho = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                androidx.compose.material3.Button(onClick = { actualizando = n; cerrar() }, modifier = ancho.hundir()) { Text("Descargar la versión nueva") }
                androidx.compose.material3.TextButton(onClick = { abrirWeb(); cerrar() }, modifier = ancho) { Text("Ir a la página web") }
                androidx.compose.material3.TextButton(onClick = ::cerrar, modifier = ancho) { Text("Ahora no") }
            }
        },
    )
}

/** Los datos guardados no se pudieron abrir (copiados de otro teléfono) y se empezó de cero. Se avisa una vez. */
@Composable
private fun AvisoDatosReiniciados(app: ArvikoApp) {
    var abierto by remember { mutableStateOf(true) }
    if (!abierto) return
    fun cerrar() { arviko.app.BaseCifrada.avisoVisto(app); abierto = false }
    androidx.compose.material3.AlertDialog(onDismissRequest = { cerrar() },
        icon = { Mascota(Escena.PENSAR, 64.dp) },
        title = { Text("Empezamos de cero") },
        text = { Text("ARVIKO no pudo abrir los datos guardados en este teléfono. Pasa cuando se copian de otro teléfono: " +
            "por seguridad, solo se pueden abrir en el teléfono donde se crearon. Vuelve a conectar Telegram y elige tus grupos. " +
            "Si tienes una copia de seguridad, puedes restaurarla en Ajustes → Copias de seguridad.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { cerrar() }) { Text("Entendido") } })
}

/** El teléfono no deja abrir los datos ahora mismo (almacén de claves o disco). No se ha perdido nada. */
@Composable
internal fun AvisoDatosNoDisponibles(alReintentar: () -> Unit, alEmpezarDeCero: () -> Unit) {
    var confirmar by remember { mutableStateOf(false) }
    androidx.compose.material3.AlertDialog(onDismissRequest = {},
        icon = { Mascota(Escena.PENSAR, 64.dp) },
        title = { Text(if (confirmar) "¿Empezar de cero?" else "No pude abrir tus datos") },
        text = { Text(if (confirmar) "ARVIKO empezará vacía y tendrás que elegir tus grupos otra vez. " +
                "Tus datos de antes no se borran: quedan guardados aparte en este teléfono."
            else "Siguen guardados en tu teléfono; no se ha borrado nada. A veces el teléfono tarda en dejar abrirlos. " +
                "Vuelve a intentarlo o reinicia el teléfono.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { if (confirmar) { confirmar = false; alEmpezarDeCero() } else alReintentar() }) {
            Text(if (confirmar) "Empezar de cero" else "Volver a intentar") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmar = !confirmar }) { Text(if (confirmar) "Volver" else "Empezar de cero") } })
}
