@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package arviko.app.telegram

import arviko.app.ui.hundir
import android.content.Context
import android.webkit.WebView
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import arviko.app.ArvikoApp
import arviko.app.ui.Animaciones
import arviko.app.ui.Escena
import arviko.app.ui.Iconos
import arviko.app.ui.Mascota
import arviko.datos.CodigosTelegram
import kotlinx.coroutines.delay

/**
 * Asistente para que cada persona ponga SUS claves de Telegram (plan B, o versiones sin clave oficial).
 *
 * my.telegram.org se abre DENTRO de la app y ARVIKO avanza solo según la pantalla en la que va la persona.
 * Privacidad (decisión del proyecto):
 * - Nunca se lee ni se guarda lo que la persona escribe en la página: el guion solo mira QUÉ pantalla
 *   está a la vista (si hay un campo de número, de código, el formulario de la app…) y devuelve una palabra.
 * - Solo se ejecuta en https://my.telegram.org; no hay puente JavaScript hacia la app.
 * - El portapapeles se lee solo al tocar «Pegar».
 * - La sesión de la página se mantiene hasta guardar las dos claves (para no tener que pedir otro código);
 *   se borra al guardar, al tocar «Empezar de nuevo» o al salir de esta pantalla.
 */
internal object AsistenteClaves {

    private const val INICIO = "https://my.telegram.org/auth?to=apps"

    /** Pantallas de my.telegram.org, en el orden en que se recorren. */
    enum class Pantalla(val orden: Int) { NUMERO(0), CODIGO(1), MENU(2), CREAR(3), CLAVES(4), ESPERA(-2), DESCONOCIDA(-1) }

    /**
     * Mira qué pantalla está a la vista. No lee valores de ningún campo: solo si existen y se ven, y
     * los títulos fijos de la página. Devuelve una palabra.
     */
    private const val DETECTAR = """(function(){
  function ve(s){var e=document.querySelector(s);if(!e)return false;var r=e.getBoundingClientRect();
    return r.width>0&&r.height>0&&getComputedStyle(e).visibility!=='hidden';}
  var t=((document.body&&document.body.innerText)||'').toLowerCase();
  if(t.indexOf('too many tries')>=0||t.indexOf('flood')>=0)return 'espera';
  if(t.indexOf('api_hash')>=0&&t.indexOf('api_id')>=0)return 'claves';
  if(document.querySelector('#app_title,input[name=app_title]'))return 'crear';
  if(ve('#my_password,input[name=password]'))return 'codigo';
  if(ve('#my_login_phone,input[name=phone]'))return 'numero';
  if(document.querySelector('a[href="/apps"]'))return 'menu';
  return '';})()"""

    /**
     * Posición en pantalla de la etiqueta «App api_id» o «App api_hash» y de su recuadro. Solo devuelve
     * números (izquierda, arriba, derecha, abajo, ancho de la ventana): nunca el valor de la clave.
     */
    private fun ubicar(clave: String) = """(function(k){
  var el=null,ls=document.querySelectorAll('label');
  for(var i=0;i<ls.length&&!el;i++){if((ls[i].textContent||'').toLowerCase().indexOf(k)>=0)el=ls[i];}
  if(!el){var xs=document.querySelectorAll('div,span,td,th,b,strong,p');
    for(var j=0;j<xs.length&&!el;j++){var t=(xs[j].textContent||'').trim().toLowerCase();if(t.length<20&&t.indexOf(k)>=0)el=xs[j];}}
  if(!el)return '';
  var a=el.getBoundingClientRect(),v=el.parentElement&&el.parentElement.querySelector('.uneditable-input,.form-control'),b=v?v.getBoundingClientRect():a;
  return [Math.min(a.left,b.left),Math.min(a.top,b.top),Math.max(a.right,b.right),Math.max(a.bottom,b.bottom),window.innerWidth].map(Math.round).join(',');
})('$clave')"""

    /** Pasa la posición de la página (px de CSS) a píxeles de la pantalla, con el zoom que tenga. */
    private fun rectDe(r: String?, anchoWeb: Int): android.graphics.Rect? {
        val n = r?.trim('"')?.split(',')?.mapNotNull { it.toFloatOrNull() }?.takeIf { it.size == 5 && it[4] > 0f } ?: return null
        val k = anchoWeb / n[4]
        return android.graphics.Rect((n[0] * k).toInt(), (n[1] * k).toInt(), (n[2] * k).toInt(), (n[3] * k).toInt())
    }

    private fun pantallaDe(r: String?): Pantalla = when (r?.trim('"')) {
        "numero" -> Pantalla.NUMERO; "codigo" -> Pantalla.CODIGO; "menu" -> Pantalla.MENU
        "crear" -> Pantalla.CREAR; "claves" -> Pantalla.CLAVES; "espera" -> Pantalla.ESPERA
        else -> Pantalla.DESCONOCIDA
    }

    private fun esTelegram(url: String?) = url != null && android.net.Uri.parse(url).let { it.scheme == "https" && it.host == "my.telegram.org" }

    /** Estado del asistente: vive mientras se ve la pantalla de Telegram, aunque se cierre la página. */
    private class Estado {
        var web by mutableStateOf<WebView?>(null)
        var verWeb by mutableStateOf(false)
        var pantalla by mutableStateOf(Pantalla.DESCONOCIDA)
        /** «Ya hice este paso»: la persona va por delante de lo que se detecta. */
        var manual by mutableStateOf<Int?>(null)
        var vioCodigo by mutableStateOf(false)
        var id by mutableStateOf("")
        var hash by mutableStateOf("")
        /** Valor pegado en el campo que no era: se ofrece moverlo. */
        var mover by mutableStateOf<Pair<CodigosTelegram.Campo, String>?>(null)
        var aviso by mutableStateOf<String?>(null)
        /** Dónde está en la página la clave que toca copiar (px dentro de la página), o null si no se ve. */
        var objetivo by mutableStateOf<android.graphics.Rect?>(null)
        /** La persona copió algo desde que ARVIKO señaló la clave (solo el aviso de Android, sin leer qué). */
        var copiado by mutableStateOf(false)

        val paso: Int get() = manual?.takeIf { it > pantalla.orden } ?: pantalla.orden
        val idOk get() = CodigosTelegram.idValido(id)
        val hashOk get() = CodigosTelegram.hashValido(hash)
    }

    @Composable
    fun Mostrar(app: ArvikoApp, alGuardar: () -> Unit) {
        val c = MaterialTheme.colorScheme
        val e = remember { Estado() }
        val ctx = LocalContext.current

        fun cerrarSesionPagina() {
            e.web?.let { w -> runCatching { w.stopLoading(); w.clearHistory(); w.destroy() } }
            e.web = null; e.verWeb = false; e.pantalla = Pantalla.DESCONOCIDA; e.manual = null
            android.webkit.CookieManager.getInstance().removeAllCookies(null)
            android.webkit.WebStorage.getInstance().deleteAllData()
        }
        // Al salir de esta pantalla se borra la sesión de la página (no queda nada de Telegram en el WebView).
        DisposableEffect(Unit) { onDispose { cerrarSesionPagina() } }

        fun guardar() {
            val par = Claves.validas(e.id, e.hash) ?: return
            if (runCatching { Claves.guardar(app, par) }.isFailure) {
                android.widget.Toast.makeText(app, "El teléfono no dejó guardar las claves. Vuelve a intentarlo.", android.widget.Toast.LENGTH_LONG).show()
                return
            }
            runCatching {
                val cm = app.getSystemService(android.content.ClipboardManager::class.java)
                if (android.os.Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(android.content.ClipData.newPlainText("", ""))
            }
            cerrarSesionPagina()
            alGuardar()
        }

        Text("Conecta tu cuenta", style = MaterialTheme.typography.titleSmall)
        Text("Para leer tus grupos, Telegram pide unas claves tuyas. Se crean en su página en unos 2 minutos y ARVIKO te guía paso a paso.",
            style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
        Button(onClick = { e.verWeb = true }, modifier = Modifier.hundir().fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) {
            Text(if (e.web == null) "Abrir la página de Telegram aquí" else "Volver a la página de Telegram")
        }
        TextButton(onClick = { abrirEnNavegador(ctx) }, modifier = Modifier.fillMaxWidth()) { Text("Prefiero abrirla en mi navegador") }
        Text("La página es my.telegram.org, la oficial de Telegram. ARVIKO solo mira en qué paso estás para guiarte: no guarda ni envía lo que escribes. El código de entrada te llega a tu app de Telegram: no se lo des a nadie.",
            style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)

        Campos(e, Modifier.padding(top = 12.dp))
        Button(enabled = e.idOk && e.hashOk, onClick = { guardar() },
            modifier = Modifier.hundir().fillMaxWidth().padding(top = 10.dp).heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) { Text("Guardar y seguir") }
        if (e.web != null) TextButton(onClick = { cerrarSesionPagina() }, modifier = Modifier.fillMaxWidth()) {
            Text("Empezar de nuevo (cierra la sesión de la página)", color = c.error)
        }

        if (e.verWeb) Pagina(e, alGuardar = { guardar() })
    }

    private fun abrirEnNavegador(ctx: Context) {
        runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(INICIO))) }
    }

    /** Texto de ARVIKO según los campos: «copia el primero, pégalo, vuelve a la página y copia el segundo». */
    private fun textoClaves(e: Estado): String = when {
        e.idOk && e.hashOk -> "¡Listo! Tengo las dos claves. Toca «Guardar y seguir»."
        e.idOk -> "¡Bien! Ahora vuelve a la página, copia el «App api_hash» (el código largo) y pégalo en su campo."
        e.hashOk -> "¡Bien! Ahora vuelve a la página, copia el «App api_id» (el número) y pégalo en su campo."
        else -> "Copia el primero (el «App api_id», un número), pégalo abajo, vuelve a la página y copia el segundo (el «App api_hash»)."
    }

    /** Los dos campos, cada uno con su «Pegar», validación al momento y aviso si el valor va en el otro. */
    @Composable
    private fun Campos(e: Estado, modifier: Modifier = Modifier) {
        val ctx = LocalContext.current
        val c = MaterialTheme.colorScheme
        fun leerPortapapeles(): String = runCatching {
            val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
            val clip = cm.primaryClip
            (0 until (clip?.itemCount ?: 0)).joinToString("\n") { clip!!.getItemAt(it).coerceToText(ctx)?.toString().orEmpty() }
        }.getOrNull().orEmpty()

        fun aplicar(campo: CodigosTelegram.Campo, texto: String) {
            val p = CodigosTelegram.pegarEn(campo, texto)
            e.aviso = null
            when {
                p.vacio -> e.aviso = "No encontré una clave en lo que copiaste. En la página mantén pulsado el valor, toca «Copiar» y vuelve a tocar «Pegar»."
                p.equivocado -> e.mover = if (campo == CodigosTelegram.Campo.ID) CodigosTelegram.Campo.HASH to p.apiHash!! else CodigosTelegram.Campo.ID to p.apiId!!
                else -> { p.apiId?.let { e.id = it }; p.apiHash?.let { e.hash = it } }
            }
        }

        Column(modifier) {
            Campo("App api_id", "Un número de 5 a 10 cifras.", e.id, e.idOk, KeyboardType.Number,
                alCambiar = { v ->
                    // Si llega de golpe un código largo (pegado con el teclado), probablemente es el api_hash.
                    if (v.length - e.id.length > 3 && CodigosTelegram.pegarEn(CodigosTelegram.Campo.ID, v).equivocado) aplicar(CodigosTelegram.Campo.ID, v)
                    else e.id = v.filter(Char::isDigit).take(10)
                }, alPegar = { aplicar(CodigosTelegram.Campo.ID, leerPortapapeles()) })
            Campo("App api_hash", "32 letras y números. Se guarda cifrado en este teléfono.", e.hash, e.hashOk, KeyboardType.Ascii,
                modifier = Modifier.padding(top = 8.dp),
                alCambiar = { v ->
                    if (v.length - e.hash.length > 3 && CodigosTelegram.pegarEn(CodigosTelegram.Campo.HASH, v).equivocado) aplicar(CodigosTelegram.Campo.HASH, v)
                    else e.hash = v.filter { it.isLetterOrDigit() }.take(32)
                }, alPegar = { aplicar(CodigosTelegram.Campo.HASH, leerPortapapeles()) })
            e.mover?.let { (destino, valor) ->
                Surface(color = c.tertiaryContainer, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(if (destino == CodigosTelegram.Campo.HASH) "Eso parece el api_hash (el código largo), no el api_id. ¿Lo pongo en su sitio?"
                            else "Eso parece el api_id (el número), no el api_hash. ¿Lo pongo en su sitio?",
                            style = MaterialTheme.typography.bodyMedium, color = c.onTertiaryContainer)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(modifier = Modifier.hundir(), onClick = {
                                if (destino == CodigosTelegram.Campo.HASH) e.hash = valor else e.id = valor
                                e.mover = null
                            }) { Text("Sí, moverlo") }
                            TextButton(onClick = { e.mover = null }) { Text("No") }
                        }
                    }
                }
            }
            e.aviso?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = c.secondary, modifier = Modifier.padding(top = 6.dp)) }
        }
    }

    @Composable
    internal fun Campo(etiqueta: String, ayuda: String, valor: String, valido: Boolean, teclado: KeyboardType,
                      alCambiar: (String) -> Unit, alPegar: () -> Unit, modifier: Modifier = Modifier) {
        val c = MaterialTheme.colorScheme
        val verde = if (c.surface.luminance() < 0.5f) Color(0xFF81C784) else Color(0xFF2E7D32)
        Column(modifier.fillMaxWidth()) {
            OutlinedTextField(valor, alCambiar, Modifier.fillMaxWidth(), label = { Text(etiqueta) }, singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = teclado, autoCorrectEnabled = false),
                isError = valor.isNotEmpty() && !valido && (teclado == KeyboardType.Number && valor.length > 10 || teclado != KeyboardType.Number && valor.length >= 32),
                trailingIcon = if (valido) ({ Icon(Iconos.Hecho, "Correcto", tint = verde) }) else null,
                supportingText = { Text(if (valido) "Correcto" else ayuda, color = if (valido) verde else c.onSurfaceVariant) })
            FilledTonalButton(onClick = alPegar, shape = RoundedCornerShape(12.dp), modifier = Modifier.hundir().heightIn(min = 44.dp)) {
                Text("Pegar ${etiqueta.removePrefix("App ")}")
            }
        }
    }

    /** my.telegram.org a pantalla completa, con ARVIKO arriba y los campos abajo cuando toca copiar. */
    @Composable
    private fun Pagina(e: Estado, alGuardar: () -> Unit) {
        val c = MaterialTheme.colorScheme
        val ctx = LocalContext.current
        val alto = LocalConfiguration.current.screenHeightDp.dp
        val prefs = remember { ctx.getSharedPreferences("telegram", Context.MODE_PRIVATE) }
        // Mientras la página está abierta se mira cada poco en qué pantalla va (solo en my.telegram.org).
        LaunchedEffect(Unit) {
            while (true) {
                e.web?.takeIf { esTelegram(it.url) }?.evaluateJavascript(DETECTAR) { r ->
                    val p = pantallaDe(r)
                    if (p != Pantalla.DESCONOCIDA && p != e.pantalla) {
                        e.pantalla = p; e.manual = null
                        if (p == Pantalla.CODIGO) { e.vioCodigo = true; prefs.edit().putLong("codigo_pedido", System.currentTimeMillis()).apply() }
                    }
                }
                delay(1200)
            }
        }
        // Solo el AVISO de que se copió algo (Android no da el contenido aquí): para pasar de «cópialo» a «pégalo».
        DisposableEffect(Unit) {
            val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
            val oyente = android.content.ClipboardManager.OnPrimaryClipChangedListener { e.copiado = true }
            cm.addPrimaryClipChangedListener(oyente)
            onDispose { cm.removePrimaryClipChangedListener(oyente) }
        }
        val claveQueToca = if (!e.idOk) "api_id" else "api_hash"
        val enClaves = e.paso >= Pantalla.CLAVES.orden
        LaunchedEffect(enClaves, claveQueToca) {
            e.copiado = false; e.objetivo = null
            while (enClaves) {
                e.web?.takeIf { esTelegram(it.url) }?.let { w -> w.evaluateJavascript(ubicar(claveQueToca)) { r -> e.objetivo = rectDe(r, w.width) } }
                delay(400)
            }
        }
        androidx.compose.ui.window.Dialog(onDismissRequest = { e.verWeb = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxWidth().fillMaxHeight(), color = c.surface) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { e.verWeb = false }) { Icon(Iconos.Cerrar, "Volver a ARVIKO (la página sigue abierta)") }
                        Column(Modifier.weight(1f)) {
                            Text("my.telegram.org", style = MaterialTheme.typography.titleSmall)
                            Text("Página oficial de Telegram", style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant)
                        }
                        TextButton(onClick = { abrirEnNavegador(ctx) }) { Text("Abrir en mi navegador") }
                    }
                    // ARVIKO arriba: con letra grande no se come la página (máximo un tercio, con desplazamiento).
                    Guia(e, Modifier.heightIn(max = alto * 0.34f), recienPedido = {
                        val t = prefs.getLong("codigo_pedido", 0L)
                        e.vioCodigo || (t > 0 && System.currentTimeMillis() - t < 24 * 3600_000L)
                    })
                    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                        androidx.compose.ui.viewinterop.AndroidView(modifier = Modifier.fillMaxSize(), factory = { cx ->
                            // La misma página se reutiliza al volver: no se pide otro código.
                            (e.web ?: crearWeb(cx).also { e.web = it }).also { (it.parent as? android.view.ViewGroup)?.removeView(it) }
                        })
                        if (e.paso >= Pantalla.CLAVES.orden && !(e.idOk && e.hashOk)) Senalador(e)
                    }
                    if (e.paso >= Pantalla.CLAVES.orden || e.id.isNotEmpty() || e.hash.isNotEmpty()) {
                        Surface(color = c.surfaceContainer, modifier = Modifier.fillMaxWidth().heightIn(max = alto * 0.42f)) {
                            Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                                Campos(e)
                                Button(enabled = e.idOk && e.hashOk, onClick = alGuardar,
                                    modifier = Modifier.hundir().fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) {
                                    Text("Guardar y seguir")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * ARVIKO flota sobre la página junto a la clave que toca: «¡Cópialo!». Cuando Android avisa de que se
     * copió algo, baja junto a los campos: «¡Pégalo abajo!». Si no encuentra la clave en la página (cambió
     * su diseño o no se ve), se queda abajo a la derecha con el mismo texto. Nunca tapa el recuadro de la clave.
     */
    @Composable
    private fun androidx.compose.foundation.layout.BoxWithConstraintsScope.Senalador(e: Estado) {
        val c = MaterialTheme.colorScheme
        val d = androidx.compose.ui.platform.LocalDensity.current
        val anchoMax = constraints.maxWidth; val altoMax = constraints.maxHeight
        var tam by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
        val esId = !e.idOk
        val texto = when {
            !e.copiado -> if (esId) "¡Cópialo! Mantén pulsado el número del api_id" else "¡Cópialo! Mantén pulsado el código del api_hash"
            esId -> "¡Ahora pégalo abajo! Toca «Pegar api_id»"
            else -> "¡Pégalo en el campo de abajo! Toca «Pegar api_hash»"
        }
        val margen = with(d) { 8.dp.roundToPx() }
        val r = e.objetivo?.takeIf { !e.copiado && it.bottom > 0 && it.top < altoMax }
        val destino = if (r != null && tam != androidx.compose.ui.unit.IntSize.Zero) {
            // Encima del recuadro si cabe; si no, debajo. A la derecha, sin salirse de la pantalla.
            val y = if (r.top - tam.height - margen >= 0) r.top - tam.height - margen else minOf(r.bottom + margen, altoMax - tam.height)
            val x = (r.right - tam.width).coerceIn(0, maxOf(0, anchoMax - tam.width))
            androidx.compose.ui.unit.IntOffset(x, y)
        } else androidx.compose.ui.unit.IntOffset(maxOf(0, anchoMax - tam.width - margen), maxOf(0, altoMax - tam.height - margen))
        val pos = if (Animaciones.reducir) destino
            else androidx.compose.animation.core.animateIntOffsetAsState(destino, label = "arviko").value
        Column(Modifier.offset { pos }.onSizeChanged { tam = it }.widthIn(max = 200.dp),
            horizontalAlignment = Alignment.End) {
            Surface(color = c.primary, shape = RoundedCornerShape(12.dp), shadowElevation = 4.dp) {
                Text(texto, style = MaterialTheme.typography.labelLarge, color = c.onPrimary,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
            }
            Mascota(if (e.copiado) Escena.SENALA else Escena.BUSCAR, 44.dp)
        }
    }

    private fun crearWeb(cx: Context) = WebView(cx).apply {
        settings.javaScriptEnabled = true // la página de Telegram lo necesita para entrar
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setGeolocationEnabled(false)
        webViewClient = object : android.webkit.WebViewClient() {
            // Solo my.telegram.org por https; cualquier otro enlace no se abre aquí.
            override fun shouldOverrideUrlLoading(v: WebView, r: android.webkit.WebResourceRequest): Boolean = !esTelegram(r.url.toString())
        }
        loadUrl(INICIO)
    }

    /** ARVIKO explica la pantalla en la que va la persona. Si no la reconoce, «Ya hice este paso» avanza a mano. */
    @Composable
    private fun Guia(e: Estado, modifier: Modifier, recienPedido: () -> Boolean) {
        val c = MaterialTheme.colorScheme
        val portapapeles = LocalContext.current.getSystemService(android.content.ClipboardManager::class.java)
        fun copiar(t: String) = runCatching { portapapeles.setPrimaryClip(android.content.ClipData.newPlainText("ARVIKO", t)) }
        val paso = e.paso
        val (escena, texto) = when {
            e.pantalla == Pantalla.ESPERA && e.manual == null ->
                Escena.SORPRESA to "Telegram dice que hubo demasiados intentos. No pidas más códigos ahora: espera unas horas (a veces hasta 24 h) y vuelve a probar. Mientras tanto puedes cerrar esta página."
            paso <= 0 -> Escena.SALUDO to "Escribe tu número con el prefijo del país (por ejemplo +53…) y toca «Next». Pide el código UNA sola vez."
            paso == 1 -> Escena.BUSCAR to "¡Ya te envié el código a Telegram! Míralo en tu app de Telegram (no llega por SMS), escríbelo aquí en la página y toca «Sign In»."
            paso == 2 -> Escena.SENALA to "¡Entraste! Ahora toca «API development tools»."
            paso == 3 -> Escena.PENSAR to "Rellena el formulario: en «App title» pon ARVIKO Shop y en «Short name» arvikoshop (cópialos con los botones). En «Platform» elige Android, deja la URL vacía y toca «Create application»."
            else -> (if (e.idOk && e.hashOk) Escena.BAILE else Escena.SENALA) to textoClaves(e)
        }
        Surface(color = c.secondaryContainer, modifier = modifier.fillMaxWidth()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(10.dp)
                .then(if (Animaciones.reducir) Modifier else Modifier.animateContentSize())) {
                Row(verticalAlignment = Alignment.Top) {
                    Mascota(escena, 52.dp)
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        if (paso >= 0) Text("Paso ${minOf(paso, 4) + 1} de 5", style = MaterialTheme.typography.labelMedium, color = c.onSecondaryContainer)
                        Text(texto, style = MaterialTheme.typography.bodyMedium, color = c.onSecondaryContainer)
                    }
                }
                // Aviso amable antes de pedir otro código: cada vez cuenta y muchas veces bloquean.
                if (paso <= 0 && e.pantalla != Pantalla.ESPERA && recienPedido()) {
                    Surface(color = c.tertiaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Text("Ojo: hace poco ya pediste un código. Cada vez que lo pides cuenta como un intento y, si son muchos, Telegram te bloquea unas horas. Pide otro solo si el anterior no te sirvió.",
                            style = MaterialTheme.typography.bodySmall, color = c.onTertiaryContainer, modifier = Modifier.padding(10.dp))
                    }
                }
                if (paso == 3) FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { copiar("ARVIKO Shop") }) { Text("Copiar «ARVIKO Shop»") }
                    TextButton(onClick = { copiar("arvikoshop") }) { Text("Copiar «arvikoshop»") }
                }
                if (paso < Pantalla.CLAVES.orden) OutlinedButton(onClick = { e.manual = maxOf(paso, 0) + 1 },
                    modifier = Modifier.hundir().fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) {
                    Text("Ya hice este paso")
                }
            }
        }
    }
}
