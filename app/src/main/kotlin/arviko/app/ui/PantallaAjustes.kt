package arviko.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import arviko.app.ArvikoApp
import arviko.datos.entidades.GrupoEntidad
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> Selector(opciones: List<T>, elegida: T, texto: (T) -> String, alElegir: (T) -> Unit) {
    // Sin sitio para tres botones en fila, los nombres saldrían cortados.
    if (pocoAncho() || anchoEnLetras() < 400f) androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        opciones.forEach { o -> androidx.compose.material3.FilterChip(o == elegida, { alElegir(o) }, { Text(texto(o)) }) }
    } else SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        opciones.forEachIndexed { i, o ->
            SegmentedButton(selected = o == elegida, onClick = { alElegir(o) },
                shape = SegmentedButtonDefaults.itemShape(i, opciones.size), label = { Text(texto(o), maxLines = 1) })
        }
    }
}

@Composable
fun PantallaAjustes(app: ArvikoApp, modo: ModoTema, alCambiarTema: (ModoTema) -> Unit, letra: Float = 1f,
                    alCambiarLetra: (Float) -> Unit = {}, modifier: Modifier = Modifier) {
    val contexto = androidx.compose.ui.platform.LocalContext.current
    var confirmarBorrarTodo by remember { mutableStateOf(false) }
    var restaurarDe by remember { mutableStateOf<android.net.Uri?>(null) }
    // Contraseña de la copia: se pide antes de elegir dónde guardarla y no se guarda en ningún sitio.
    var pedirContrasenaCopia by remember { mutableStateOf(false) }
    var contrasenaCopia by remember { mutableStateOf<CharArray?>(null) }
    val guardarCopia = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val c = contrasenaCopia; contrasenaCopia = null
        if (uri != null && c != null) app.tareas.guardarCopia(contexto.applicationContext, uri, c) else c?.fill(' ')
    }
    val elegirCopia = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> restaurarDe = uri }
    val alcance = rememberCoroutineScope()
    val colores = MaterialTheme.colorScheme
    var ocultar by remember { mutableStateOf(app.ajustes.ocultarMedicamentos) }
    var dias by remember { mutableStateOf(app.ajustes.diasMaximos) }
    var grupos by remember { mutableStateOf<List<GrupoEntidad>>(emptyList()) }
    var aBorrar by remember { mutableStateOf<GrupoEntidad?>(null) }
    var ciudadDe by remember { mutableStateOf<GrupoEntidad?>(null) }
    var pendientes by remember { mutableStateOf(0) }
    val tareas = app.tareas
    fun recargar() = alcance.launch { grupos = app.db.dao().grupos(); pendientes = app.servicio.pendientesDeRecalcular() }
    LaunchedEffect(tareas.terminadas) { recargar() }
    MantenerPantallaEncendida(tareas.trabajando)

    var filtro by remember { mutableStateOf("") }
    // La sección abierta se recuerda al volver a Ajustes (vive en la app, no en la pantalla).
    var abierta by app::seccionAjustes
    // Modo fácil: ajustes reducidos a lo básico salvo que la persona pida verlos todos.
    var mostrarTodo by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val reducido = ModoFacil.activo && !mostrarTodo
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = LocalMargenBarra.current), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Encabezado("Ajustes", ayuda = Ayuda.AJUSTES)

        // Buscador: filtra las secciones y abre las que coinciden.
        androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).background(colores.surfaceContainerHigh).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.material3.Icon(Iconos.Buscar, null, Modifier.size(18.dp), tint = colores.onSurfaceVariant)
            androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
                if (filtro.isEmpty()) Text("Buscar un ajuste", color = colores.onSurfaceVariant)
                androidx.compose.foundation.text.BasicTextField(filtro, { filtro = it }, Modifier.fillMaxWidth().semantics { contentDescription = "Buscar un ajuste" }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colores.onSurface), cursorBrush = androidx.compose.ui.graphics.SolidColor(colores.secondary))
            }
            if (filtro.isNotEmpty()) androidx.compose.material3.IconButton({ filtro = "" }) { androidx.compose.material3.Icon(Iconos.Cerrar, "Borrar búsqueda", Modifier.size(18.dp)) }
        }
        SeccionAjustes("Apariencia", Iconos.Ver, "tema oscuro claro bateria letra tamaño modo facil grande mayores animaciones lento rapido fluido diseño", filtro, abierta, { abierta = it }) {
            Bloque("Tema y letra", null) {
                Selector(ModoTema.entries, modo, { it.titulo }, alCambiarTema)
                Text("Tamaño de letra", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                Selector(listOf(1f, 1.15f, 1.3f), letra, { when (it) { 1f -> "Normal"; 1.15f -> "Grande"; else -> "Muy grande" } }, alCambiarLetra)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 14.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Modo fácil", style = MaterialTheme.typography.bodyLarge)
                        Text("Letra y botones más grandes en toda la app.", style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                    }
                    Switch(checked = ModoFacil.activo, onCheckedChange = { ModoFacil.activo = it; app.ajustes.modoFacil = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 14.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Reducir animaciones", style = MaterialTheme.typography.bodyLarge)
                        Text("Si la app te va lenta: ARVIKO y las pantallas se quedan quietos y todo va más fluido.",
                            style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                    }
                    Switch(checked = Animaciones.reducir, onCheckedChange = {
                        Animaciones.reducir = it; app.ajustes.reducirAnimaciones = it
                    })
                }
            }

        }
        SeccionAjustes("Precios y unidades", Iconos.Pago, "dolar euro usd conversion tasa peso libras kilos kg lb", filtro, abierta, { abierta = it }, oculta = reducido) {
            Bloque("Dólares y euros", Iconos.Pago) {
                Text("Muestra al lado «≈ X CUP» como orientación.", style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp))
                Selector(ModoConversion.entries, Conversion.modo, { it.titulo }) { Conversion.modo = it; app.ajustes.modoConversion = it }
                // Tu tasa: la usan «Mi tasa» y el total de la lista de la compra (que nunca usa la de los grupos).
                run {
                    var texto by remember { mutableStateOf(Conversion.tasaMia?.let { "%.0f".format(it) } ?: "") }
                    androidx.compose.material3.OutlinedTextField(texto, { v ->
                        texto = v.filter(Char::isDigit).take(5)
                        val t = texto.toDoubleOrNull()?.takeIf { it > 0 }
                        Conversion.tasaMia = t; app.ajustes.tasaMia = t
                    }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text("Tu tasa: CUP por 1 USD") },
                        supportingText = { Text("Para «Mi tasa» y el total de la lista en CUP y USD.") }, singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                }
                if (Conversion.modo == ModoConversion.HOY) {
                    val usd = Conversion.tasasHoy["USD"]
                    Text(if (usd != null) "Hoy en tus grupos: ${"%,.0f".format(usd)} CUP por 1 USD." else "Hoy no hay datos suficientes de la tasa: no se convierte.",
                        style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
            }

            Bloque("Peso", null) {
                Text("Mostrar el precio por peso en", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(bottom = 8.dp))
                Selector(ModoPeso.entries, Peso.modo, { it.titulo }) { Peso.modo = it; app.ajustes.modoPeso = it }
                Text("«Como el anuncio»: por libra si el anuncio está en libras y por kg si está en kilos. Comparar y Tendencias usan libras salvo que elijas kilos.",
                    style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }

        }
        SeccionAjustes("Búsqueda y datos", Iconos.Buscar, "medicamentos dias guardar recalcular grupos ciudad borrar grupo", filtro, abierta, { abierta = it }, oculta = reducido) {
            Bloque("Búsqueda", Iconos.Buscar) {
                var recientesOn by remember { mutableStateOf(app.ajustes.guardarRecientes) }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 14.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Recordar búsquedas recientes", style = MaterialTheme.typography.bodyLarge)
                        Text("Se guardan cifradas en este teléfono. Al apagarlo se borran.", style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                    }
                    Switch(checked = recientesOn, onCheckedChange = {
                        recientesOn = it; app.ajustes.guardarRecientes = it
                        if (!it) app.ajustes.recientes = emptyList()
                    })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Ocultar medicamentos", style = MaterialTheme.typography.bodyLarge)
                        Text("Recomendado: su venta sin control puede ser ilegal.", style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                    }
                    Switch(checked = ocultar, onCheckedChange = { ocultar = it; app.ajustes.ocultarMedicamentos = it })
                }
                Text("Guardar publicaciones de los últimos", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
                Selector(listOf(30, 60, 90), dias, { "$it días" }) { d ->
                    dias = d; app.ajustes.diasMaximos = d
                    alcance.launch { app.servicio.aplicarAntiguedad(d) }
                }
                Text("Lo más antiguo se borra: suele estar obsoleto.", style = MaterialTheme.typography.bodySmall,
                    color = colores.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }

            Bloque("Recalcular ofertas", Iconos.Comparar) {
                Text("Vuelve a leer los anuncios guardados con las reglas más nuevas, sin importar otra vez. " +
                    "Solo los de los últimos 30 días: de los más antiguos ya no se guarda el texto y conservan sus ofertas.",
                    style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                Text(if (pendientes > 0) "$pendientes anuncios se leyeron con reglas anteriores." else "Todo está al día.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                if (tareas.trabajando) Column(Modifier.padding(top = 8.dp)) { ProgresoTarea(tareas) }
                else androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(modifier = Modifier.hundir(), onClick = { tareas.recalcular() }, enabled = pendientes > 0) { Text("Recalcular") }
                    TextButton(onClick = { tareas.recalcular(todos = true) }) { Text("Recalcular todo") }
                }
                tareas.mensaje?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
            }

            Bloque("Grupos importados", Iconos.Archivo) {
                if (grupos.isEmpty()) Text("Ninguno todavía.", color = colores.onSurfaceVariant)
                grupos.forEachIndexed { i, g ->
                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colores.outlineVariant)
                    Text(g.nombre, style = MaterialTheme.typography.bodyLarge)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Ciudad: ${g.ciudad ?: "sin indicar"}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { ciudadDe = g }) { Text("Cambiar") }
                    }
                    Text("Moneda si el anuncio no la escribe", style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
                    Selector(listOf("CUP", "USD", null), g.monedaPorDefecto, { it ?: "Ninguna" }) { m ->
                        alcance.launch {
                            app.db.dao().fijarMonedaPorDefecto(g.id, m)
                            app.db.dao().cambiarMonedaSupuesta(g.id, m)
                            recargar()
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Mostrar en búsquedas y tendencias", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Switch(checked = g.seleccionado, onCheckedChange = { v -> alcance.launch { app.db.dao().fijarVisible(g.id, v); recargar() } })
                    }
                    TextButton(onClick = { aBorrar = g }) { Text("Borrar grupo", color = colores.error) }
                }
            }
        }
        SeccionAjustes("Alertas", Iconos.Campana, "alerta precio ocultas esto esta mal", filtro, abierta, { abierta = it }) {

            var alertas by remember { mutableStateOf<List<arviko.datos.entidades.AlertaEntidad>>(emptyList()) }
            var ocultas by remember { mutableStateOf<List<arviko.datos.entidades.OfertaOcultaEntidad>>(emptyList()) }
            LaunchedEffect(tareas.terminadas, "compras") { alertas = app.compras.alertas(); ocultas = app.compras.ocultas() }
            Bloque("Resumen semanal", Iconos.Campana) {
                var resumen by remember { mutableStateOf(app.ajustes.resumenSemanal) }
                val permisoResumen = androidx.activity.compose.rememberLauncherForActivityResult(
                    androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Avisarme los domingos", style = MaterialTheme.typography.bodyLarge)
                        Text("Un aviso con lo que más subió y bajó en tus grupos esa semana. Sale de lo guardado en el teléfono, sin internet.",
                            style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                    }
                    Switch(checked = resumen, onCheckedChange = {
                        resumen = it; app.ajustes.resumenSemanal = it; arviko.app.ResumenSemanal.programar(contexto, it)
                        if (it && !arviko.app.Notificaciones.permitidas(contexto) && android.os.Build.VERSION.SDK_INT >= 33)
                            permisoResumen.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    })
                }
            }
            Bloque("Alertas de precio", Iconos.Campana) {
                if (alertas.isEmpty()) Text("No tienes alertas. Créalas desde el detalle de una oferta.", style = MaterialTheme.typography.bodySmall,
                    color = colores.onSurfaceVariant)
                alertas.forEach { a ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val valor = if (a.porUnidad && Peso.librasEnListas) a.valor * Peso.KG_POR_LB else a.valor
                        Text("${nombreProducto(a.producto)}: si ${if (a.sentido == "BAJA") "baja" else "sube"} de " +
                            "%,.0f".format(valor) + " CUP" + if (a.porUnidad) " por unidad de peso" else "",
                            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { alcance.launch { app.compras.borrarAlerta(a.id); alertas = app.compras.alertas() } }) { Text("Quitar") }
                    }
                }
            }

            if (ocultas.isNotEmpty()) Bloque("Ofertas ocultas (${ocultas.size})", Iconos.Ocultar) {
                Text("Las que marcaste con «Esto está mal». Se guardan solo en tu teléfono como ejemplos para mejorar la lectura de anuncios.",
                    style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                ocultas.take(20).forEach { o ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(nombreProducto(o.producto) + (o.precioCentimos?.let { " · " + "%,.0f".format(it / 100.0) } ?: ""),
                                style = MaterialTheme.typography.bodyMedium)
                            Text(o.motivo.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                        }
                        TextButton(onClick = { alcance.launch { app.compras.mostrar(o); ocultas = app.compras.ocultas() } }) { Text("Mostrar") }
                    }
                }
                // Compartir a mano (WhatsApp, Telegram, correo…) para ayudar a mejorar ARVIKO. Nunca se envía solo.
                androidx.compose.material3.OutlinedButton(onClick = {
                    alcance.launch {
                        val texto = app.compras.textoMalLeidas { "%,.0f".format(it) }
                        runCatching {
                            contexto.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND)
                                .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, texto), "Enviar ejemplos"))
                        }
                    }
                }, modifier = Modifier.hundir().fillMaxWidth().heightIn(min = 48.dp).padding(top = 6.dp)) {
                    androidx.compose.material3.Icon(Iconos.Compartir, null, Modifier.size(18.dp)); Text("  Enviar ejemplos para mejorar ARVIKO")
                }
            }

        }
        SeccionAjustes("Seguridad y privacidad", Iconos.Escudo, "pin huella bloqueo privacidad capturas", filtro, abierta, { abierta = it }) {
            Bloque("Seguridad", Iconos.Escudo) {
                var conPin by remember { mutableStateOf(app.bloqueo.activo) }
                var conHuella by remember { mutableStateOf(app.bloqueo.conHuella) }
                var dialogo by remember { mutableStateOf<String?>(null) } // "poner" o "quitar"
                val actividad = contexto as? arviko.app.MainActivity
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Bloquear con PIN", style = MaterialTheme.typography.bodyLarge)
                        Text("Se pide al abrir y al volver tras ${arviko.app.Bloqueo.MINUTOS_GRACIA} minuto fuera. La app no sale en capturas ni en «recientes».",
                            style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                    }
                    Switch(checked = conPin, onCheckedChange = { dialogo = if (it) "poner" else "quitar" })
                }
                val huellaPosible = remember {
                    androidx.biometric.BiometricManager.from(contexto).canAuthenticate(
                        androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG) == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS
                }
                if (conPin && huellaPosible) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                    Text("Desbloquear también con la huella", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = conHuella, onCheckedChange = { conHuella = it; app.bloqueo.conHuella = it })
                }
                dialogo?.let { tipo ->
                    var primero by remember { mutableStateOf<String?>(null) }
                    var error by remember { mutableStateOf<String?>(null) }
                    androidx.compose.ui.window.Dialog(onDismissRequest = { dialogo = null },
                        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
                        if (tipo == "quitar") TecladoPin("Escribe tu PIN actual", "Para quitar el bloqueo", error, alCompletar = { pin ->
                            if (app.bloqueo.comprobar(pin)) { app.bloqueo.quitarPin(); conPin = false; conHuella = false; dialogo = null; actividad?.protegerPantalla() }
                            else error = "PIN incorrecto"
                        }) { TextButton(onClick = { dialogo = null }) { Text("Cancelar") } }
                        else TecladoPin(if (primero == null) "Elige un PIN" else "Repítelo",
                            "De 4 a 8 cifras. Si lo olvidas, tendrás que borrar los datos de la app.", error, alCompletar = { pin ->
                                when {
                                    primero == null -> { primero = pin; error = null }
                                    primero == pin && app.bloqueo.ponerPin(pin) -> { conPin = true; dialogo = null; actividad?.protegerPantalla() }
                                    else -> { primero = null; error = "No coinciden. Empieza otra vez." }
                                }
                            }) { TextButton(onClick = { dialogo = null }) { Text("Cancelar") } }
                    }
                }
            }

            Bloque("Privacidad", Iconos.Escudo) {
                Text("Tus grupos, ofertas y listas se guardan cifrados en este teléfono y no se envían a ningún servidor. ARVIKO solo se conecta a Telegram (para leer los grupos que elijas) y a GitHub para ver si hay versión nueva (al pulsar «Buscar actualizaciones» o cada 6 horas si está encendido el aviso), sin datos tuyos. Los anuncios que abres en detalle cuentan como vistos en Telegram. La conexión con Telegram guarda cifrada la información básica de tus chats, como cualquier app de Telegram. «Escribir por correo» y «Reportar en GitHub» solo abren tu app de correo o el navegador. No guarda remitentes ni teléfonos; para contactar abre el mensaje original en Telegram. " +
                    "Solo se guardan las publicaciones de los últimos $dias días; los textos se borran a los 30 días y quedan solo los precios.",
                    style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
            }

        }
        if (arviko.app.telegram.Telegram.disponible) {
            SeccionAjustes("Telegram", Iconos.Mensaje, "telegram cuenta claves sesion cerrar revisar app cerrada", filtro, abierta, { abierta = it }) {
                arviko.app.telegram.Telegram.Ajustes(app)
            }
        }
        SeccionAjustes("Copias de seguridad", Iconos.Archivo, "copia guardar restaurar contraseña espacio liberar borrar todo datos", filtro, abierta, { abierta = it }, oculta = reducido) {
            Bloque("Copia de seguridad y datos", Iconos.Archivo) {
                Text("La copia de seguridad guarda tus ofertas, grupos y guardados en un archivo cifrado con una contraseña, para pasarlos a otro teléfono o recuperarlos.",
                    style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(modifier = Modifier.hundir(), onClick = { pedirContrasenaCopia = true }, enabled = !tareas.trabajando) { Text("Guardar copia") }
                    TextButton(onClick = { elegirCopia.launch(arrayOf("*/*")) }, enabled = !tareas.trabajando) { Text("Restaurar copia") }
                }
                // Copia guardada: ARVIKO lo celebra.
            if (tareas.mensaje?.startsWith("Copia cifrada guardada") == true) Row(verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 8.dp)) {
                Mascota(Escena.SALUDO, 48.dp)
                Text(tareas.mensaje!!, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp))
            }
            // Cuánto ocupa y botón para liberar espacio (compactar la base y borrar archivos de Telegram).
                val ocupa = remember(tareas.terminadas) { tareas.espacio(contexto) }
                Text("Ocupa ${ocupa.first} MB de ofertas" + (if (ocupa.second > 0) " y ${ocupa.second} MB de Telegram" else "") + ".",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 10.dp))
                TextButton(onClick = { tareas.liberarEspacio(contexto.applicationContext) }, enabled = !tareas.trabajando) { Text("Liberar espacio") }
                // Auditoría S-1: las copias de antes de la 0.14 (.db) no van cifradas.
                Text("Si guardaste copias con versiones anteriores (archivos .db), no van cifradas: bórralas y guarda una nueva.",
                    style = MaterialTheme.typography.bodySmall, color = colores.error, modifier = Modifier.padding(top = 6.dp))
                TextButton(onClick = { confirmarBorrarTodo = true }, enabled = !tareas.trabajando) { Text("Borrar todos los datos", color = colores.error) }
            }

        }
        // Modo fácil: se ven solo los ajustes básicos; el resto, con un toque.
        if (ModoFacil.activo && filtro.isBlank()) TextButton(onClick = { mostrarTodo = !mostrarTodo }, modifier = Modifier.fillMaxWidth()) {
            Text(if (mostrarTodo) "Mostrar solo lo básico" else "Mostrar todos los ajustes")
        }
        SeccionAjustes("Acerca de", Iconos.Ayuda, "version actualizaciones fallo sugerir github apoyar donar", filtro, abierta, { abierta = it }) {
            Bloque("Versión", null) {
                // «Buscar actualizaciones» ya no está aquí: va a la vista, encima de «Síguenos» (decisión de Roz, 7 dic 2026).
                var aviso by remember { mutableStateOf(app.ajustes.avisoVersion) }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Avisarme de versiones nuevas", style = MaterialTheme.typography.bodyLarge)
                        Text("Cada 6 horas como mucho (con internet) ARVIKO pregunta a GitHub cuál es la última versión, sin enviar ningún dato tuyo.",
                            style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                    }
                    Switch(checked = aviso, onCheckedChange = {
                        aviso = it; app.ajustes.avisoVersion = it; arviko.app.AvisoVersion.programar(contexto, it)
                    })
                }
                Text("ARVIKO Shop usa la API de Telegram y forma parte del ecosistema de Telegram, pero es una app independiente: no es de Telegram ni está afiliada ni respaldada por Telegram.",
                style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
            Text("El código de ARVIKO es GPL-3.0. Incluye componentes con su propia licencia: TDLib (Boost 1.0), OpenSSL y AndroidX (Apache 2.0), SQLCipher (tipo BSD) y la fuente Inter (OFL).",
                style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
            var verLicencias by remember { mutableStateOf(false) }
            TextButton(onClick = { verLicencias = true }) { Text("Ver licencias") }
            if (verLicencias) PantallaLicencias { verLicencias = false }
            // Fallos e ideas: abre el perfil de GitHub en el navegador. La app no envía nada.
                fun abrir(url: String) = runCatching { contexto.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
                HorizontalDivider(Modifier.padding(vertical = 12.dp), color = colores.outlineVariant)
                Text("¿Encontraste un fallo o quieres una función nueva?", style = MaterialTheme.typography.bodyLarge)
                Text("Escríbenos un correo: se abre tu app de correo con el mensaje empezado y tú decides si lo envías. " +
                    "Solo lleva la versión de ARVIKO y de Android, nada de tus grupos ni tus datos.",
                    style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
                androidx.compose.material3.Button(onClick = {
                    val v = runCatching { contexto.packageManager.getPackageInfo(contexto.packageName, 0).versionName }.getOrNull() ?: "?"
                    val asunto = "ARVIKO Shop $v: fallo o sugerencia"
                    val cuerpo = "Cuéntanos qué pasó o qué te gustaría que hiciera ARVIKO:\n\n\n\n---\nVersión de ARVIKO: $v\nAndroid: ${android.os.Build.VERSION.RELEASE}"
                    val correo = android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:")).apply {
                        putExtra(android.content.Intent.EXTRA_EMAIL, arrayOf(arviko.app.Enlaces.CORREO))
                        putExtra(android.content.Intent.EXTRA_SUBJECT, asunto)
                        putExtra(android.content.Intent.EXTRA_TEXT, cuerpo)
                    }
                    if (runCatching { contexto.startActivity(correo) }.isFailure)
                        android.widget.Toast.makeText(contexto, "No hay app de correo. Escribe a ${arviko.app.Enlaces.CORREO}", android.widget.Toast.LENGTH_LONG).show()
                }, modifier = Modifier.hundir().padding(top = 8.dp).fillMaxWidth().heightIn(min = 48.dp)) {
                    androidx.compose.material3.Icon(Iconos.Mensaje, null, Modifier.size(18.dp))
                    Text("  Escribir por correo")
                }
                Text(arviko.app.Enlaces.CORREO, style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp))
                androidx.compose.material3.OutlinedButton(onClick = { abrir(arviko.app.Enlaces.CONTACTO) },
                    modifier = Modifier.hundir().padding(top = 8.dp).fillMaxWidth().heightIn(min = 48.dp)) {
                    androidx.compose.material3.Icon(Iconos.Github, null, Modifier.size(18.dp))
                    Text("  Reportar en GitHub (con cuenta)")
                }
                arviko.app.Enlaces.DONAR?.let { url ->
                    HorizontalDivider(Modifier.padding(vertical = 12.dp), color = colores.outlineVariant)
                    Text("ARVIKO es gratis y sin anuncios. Si te ayuda, puedes apoyarlo.", style = MaterialTheme.typography.bodySmall,
                        color = colores.onSurfaceVariant)
                    TextButton(onClick = { abrir(url) }) { Text("Apoyar ARVIKO") }
                }
            }

        }
        // Versión y «Buscar actualizaciones»: siempre a la vista, sin desplegar (0.20, decisión de Roz).
        val versionApp = remember { runCatching { contexto.packageManager.getPackageInfo(contexto.packageName, 0).versionName }.getOrNull() ?: "?" }
        TarjetaVersion(versionApp, Modifier.padding(vertical = 8.dp))
        // Síguenos: siempre a la vista (no plegable), con el logo de cada red.
        Bloque("Síguenos", null) {
            Text("Novedades, consejos y avisos de ARVIKO Shop.", style = MaterialTheme.typography.bodySmall, color = colores.onSurfaceVariant)
            fun abrirRed(url: String) = runCatching { contexto.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
                androidx.compose.material3.FilledTonalButton(onClick = { abrirRed(arviko.app.Enlaces.INSTAGRAM) }, modifier = Modifier.hundir().weight(1f)) {
                    androidx.compose.material3.Icon(Iconos.Instagram, null, Modifier.size(18.dp)); Text("  Instagram")
                }
                androidx.compose.material3.FilledTonalButton(onClick = { abrirRed(arviko.app.Enlaces.WHATSAPP) }, modifier = Modifier.hundir().weight(1f)) {
                    androidx.compose.material3.Icon(Iconos.Whatsapp, null, Modifier.size(18.dp)); Text("  Canal")
                }
            }
            androidx.compose.material3.FilledTonalButton(onClick = { abrirRed(arviko.app.Enlaces.WEB) }, modifier = Modifier.hundir().fillMaxWidth().padding(top = 6.dp)) {
                androidx.compose.material3.Icon(Iconos.Web, null, Modifier.size(18.dp)); Text("  Página web")
            }
            arviko.app.Enlaces.GITHUB_REPO?.let { url ->
                androidx.compose.material3.OutlinedButton(onClick = { abrirRed(url) }, modifier = Modifier.hundir().fillMaxWidth().padding(top = 6.dp)) {
                    androidx.compose.material3.Icon(Iconos.Github, null, Modifier.size(18.dp)); Text("  Código en GitHub")
                }
            }
        }
    }

    ciudadDe?.let { g ->
        DialogoCiudad(g.nombre, g.ciudad, arviko.motor.tendencias.Ciudades.sugerir(g.nombre), alCerrar = { ciudadDe = null }) { c ->
            ciudadDe = null
            alcance.launch {
                app.db.dao().fijarCiudad(g.id, c)
                if (c != null && c != arviko.motor.tendencias.Ciudades.VARIAS && app.ciudad == null) app.elegirCiudad(c)
                recargar()
            }
        }
    }

    if (confirmarBorrarTodo) AlertDialog(
        onDismissRequest = { confirmarBorrarTodo = false },
        title = { Text("¿Borrar todos los datos?") },
        text = { Text("Se borran todos los grupos importados, sus ofertas, tus guardadas y búsquedas guardadas. No se puede deshacer (salvo con una copia de seguridad).") },
        confirmButton = { TextButton(onClick = { confirmarBorrarTodo = false; tareas.borrarTodo() }) { Text("Borrar todo", color = colores.error) } },
        dismissButton = { TextButton(onClick = { confirmarBorrarTodo = false }) { Text("Cancelar") } },
    )
    if (pedirContrasenaCopia) {
        var a by remember { mutableStateOf("") }
        var b by remember { mutableStateOf("") }
        val valida = a.length >= 8 && a == b
        AlertDialog(
            onDismissRequest = { pedirContrasenaCopia = false },
            title = { Text("Contraseña de la copia") },
            text = {
                Column {
                    Text("La copia irá cifrada. Elige una contraseña de al menos 8 caracteres y apúntala: sin ella no se puede abrir.",
                        style = MaterialTheme.typography.bodySmall)
                    CampoContrasena(a, { a = it }, "Contraseña", Modifier.fillMaxWidth().padding(top = 8.dp))
                    CampoContrasena(b, { b = it }, "Repítela", Modifier.fillMaxWidth().padding(top = 6.dp), error = b.isNotEmpty() && a != b)
                    // Por qué no se puede seguir todavía, en vivo.
                    val falta = when {
                        a.length < 8 -> "Faltan ${8 - a.length} caracteres (mínimo 8)."
                        b.isNotEmpty() && a != b -> "Las contraseñas no coinciden."
                        b.isEmpty() -> "Repite la contraseña para seguir."
                        else -> null
                    }
                    falta?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colores.error, modifier = Modifier.padding(top = 6.dp)) }
                }
            },
            confirmButton = { TextButton(enabled = valida, onClick = {
                contrasenaCopia = a.toCharArray(); pedirContrasenaCopia = false
                guardarCopia.launch("arviko-copia-${java.time.LocalDate.now()}.arviko")
            }) { Text("Seguir") } },
            dismissButton = { TextButton(onClick = { pedirContrasenaCopia = false }) { Text("Cancelar") } },
        )
    }
    restaurarDe?.let { uri ->
        val tipoCopia = remember(uri) { tareas.tipoDeCopia(contexto, uri) }
        val cifrada = tipoCopia == arviko.app.BaseCifrada.Copia.Cifrada
        var contrasena by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { restaurarDe = null },
            title = { Text("¿Restaurar esta copia?") },
            text = {
                Column {
                    Text("Lo que tienes ahora en ARVIKO se sustituye por lo de la copia. La app se cerrará y tendrás que volver a abrirla.")
                    if (cifrada) CampoContrasena(contrasena, { contrasena = it }, "Contraseña de la copia", Modifier.fillMaxWidth().padding(top = 8.dp))
                    // Copias de antes de la 0.14: no van cifradas (auditoría de seguridad, S-1).
                    if (tipoCopia == arviko.app.BaseCifrada.Copia.EnClaro) Text(
                        "Esta copia es antigua y no está cifrada: quien tenga el archivo puede leerla. Después de restaurarla, " +
                            "borra ese archivo y guarda una copia nueva (con contraseña).",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = { TextButton(enabled = !cifrada || contrasena.isNotEmpty(), onClick = {
                restaurarDe = null
                tareas.restaurarCopia(contexto.applicationContext, uri, if (cifrada) contrasena.toCharArray() else null) {
                    // Reinicio limpio con la base restaurada.
                    val i = contexto.packageManager.getLaunchIntentForPackage(contexto.packageName)
                    i?.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    i?.let { contexto.startActivity(it) }
                    Runtime.getRuntime().exit(0)
                }
            }) { Text("Restaurar") } },
            dismissButton = { TextButton(onClick = { restaurarDe = null }) { Text("Cancelar") } },
        )
    }
    aBorrar?.let { g ->
        AlertDialog(
            onDismissRequest = { aBorrar = null },
            title = { Text("¿Borrar «${g.nombre}»?") },
            text = { Text("Se borran todos sus mensajes, ofertas e importaciones. No se puede deshacer.") },
            confirmButton = { TextButton(onClick = { alcance.launch { app.db.dao().borrarGrupo(g.id); aBorrar = null; recargar() } }) { Text("Borrar", color = colores.error) } },
            dismissButton = { TextButton(onClick = { aBorrar = null }) { Text("Cancelar") } },
        )
    }
}




/**
 * Sección de Ajustes plegable: título e icono; al tocarla se abre (y se cierra la que estuviera
 * abierta). Con el buscador, se muestran abiertas solo las que coinciden con lo escrito.
 */
@Composable
internal fun SeccionAjustes(titulo: String, icono: androidx.compose.ui.graphics.vector.ImageVector?, palabras: String, filtro: String,
                           abierta: String?, alAbrir: (String?) -> Unit, oculta: Boolean = false, contenido: @Composable () -> Unit) {
    val q = sinTildes(filtro.trim())
    // Modo fácil: las secciones avanzadas solo salen con «Mostrar todos los ajustes» o al buscarlas.
    if (oculta && q.isEmpty()) return
    val coincide = q.isEmpty() || sinTildes("$titulo $palabras").contains(q)
    if (!coincide) return
    val abiertaAhora = q.isNotEmpty() || abierta == titulo
    val c = MaterialTheme.colorScheme
    androidx.compose.material3.Surface(color = c.surfaceContainer, shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(Modifier.fillMaxWidth().clickable(onClickLabel = if (abiertaAhora) "Cerrar $titulo" else "Abrir $titulo") {
                    alAbrir(if (abierta == titulo) null else titulo)
                }.heightIn(min = 58.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (icono != null) androidx.compose.foundation.layout.Box(Modifier.padding(end = 12.dp).size(38.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).background(c.surfaceContainerHighest), contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Icon(icono, null, tint = c.secondary, modifier = Modifier.size(20.dp))
                }
                Text(titulo, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                // La flecha gira al abrir; el contenido se despliega solo hacia abajo (antes entraba
                // también desde la izquierda y se veía raro; prueba real de la 0.18, 5 dic 2026).
                val quieto = sinAnimaciones()
                val giro by androidx.compose.animation.core.animateFloatAsState(if (abiertaAhora) 180f else 0f,
                    if (quieto) androidx.compose.animation.core.snap() else androidx.compose.animation.core.tween(220), label = "flecha")
                androidx.compose.material3.Icon(Iconos.Abajo, null, tint = c.onSurfaceVariant,
                    modifier = Modifier.graphicsLayer { rotationZ = giro })
            }
            val quieto = sinAnimaciones()
            androidx.compose.animation.AnimatedVisibility(abiertaAhora,
                enter = if (quieto) androidx.compose.animation.EnterTransition.None
                    else androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(240), expandFrom = Alignment.Top) +
                        androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(200, delayMillis = 60)),
                exit = if (quieto) androidx.compose.animation.ExitTransition.None
                    else androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(200), shrinkTowards = Alignment.Top) +
                        androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120))) {
                Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { contenido() }
            }
        }
    }
}

private fun sinTildes(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")


/**
 * Campo de contraseña: ojo para verla u ocultarla, teclado sin autocorrección ni sugerencias
 * (algunos teclados añaden un espacio tras el punto) y aviso si empieza o acaba con espacio.
 */
@Composable
fun CampoContrasena(valor: String, alCambiar: (String) -> Unit, etiqueta: String, modifier: Modifier = Modifier, error: Boolean = false) {
    var ver by remember { mutableStateOf(false) }
    val espacio = valor.isNotEmpty() && (valor.first() == ' ' || valor.last() == ' ')
    androidx.compose.material3.OutlinedTextField(valor, alCambiar, modifier, label = { Text(etiqueta) }, singleLine = true,
        isError = error || espacio,
        visualTransformation = if (ver) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
            autoCorrectEnabled = false),
        trailingIcon = {
            androidx.compose.material3.IconButton(onClick = { ver = !ver }) {
                androidx.compose.material3.Icon(if (ver) Iconos.Ocultar else Iconos.Ver, if (ver) "Ocultar contraseña" else "Ver contraseña")
            }
        },
        supportingText = if (espacio) ({ Text("Tiene un espacio al principio o al final: ¿lo puso el teclado?") }) else null)
}
