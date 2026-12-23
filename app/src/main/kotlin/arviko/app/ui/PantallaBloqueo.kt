package arviko.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import arviko.app.Bloqueo
import kotlinx.coroutines.delay

/** Teclado numérico para el PIN. Sirve para desbloquear y para elegir un PIN nuevo. */
@Composable
fun TecladoPin(titulo: String, subtitulo: String?, error: String?, alCompletar: (String) -> Unit, extra: @Composable () -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    // Al cambiar de paso («Elige un PIN» → «Repítelo») el campo empieza vacío: cada paso compara solo lo suyo.
    var pin by remember(titulo) { mutableStateOf("") }
    LaunchedEffect(error) { if (error != null) pin = "" }
    // Vibración corta al pulsar, como el teclado del teléfono (respeta el ajuste del sistema; sin permisos).
    val vista = androidx.compose.ui.platform.LocalView.current
    Column(Modifier.fillMaxSize().background(c.background).systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Mascota(Escena.CANDADO, 110.dp)
        Text(titulo, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
        subtitulo?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp)) }
        Row(Modifier.padding(vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(maxOf(4, pin.length)) { i ->
                Box(Modifier.size(14.dp).clip(CircleShape).background(if (i < pin.length) c.primary else c.outlineVariant))
            }
        }
        Text(error ?: " ", color = c.error, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "⌫")).forEach { fila ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                fila.forEach { k ->
                    Box(Modifier.size(72.dp).clip(CircleShape).background(if (k.isEmpty()) c.background else c.surfaceContainerHigh)
                        .then(if (k.isEmpty()) Modifier else Modifier.clickable {
                            vista.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                            pin = if (k == "⌫") pin.dropLast(1) else (pin + k).take(8)
                        }).semantics { contentDescription = if (k == "⌫") "Borrar" else k }, contentAlignment = Alignment.Center) {
                        Text(k, fontSize = 26.sp)
                    }
                }
            }
        }
        TextButton(onClick = { if (Bloqueo.valido(pin)) { val p = pin; pin = ""; alCompletar(p) } }, enabled = Bloqueo.valido(pin), modifier = Modifier.padding(top = 8.dp)) {
            Text("Aceptar")
        }
        extra()
    }
}

/** Pantalla que tapa la app mientras está bloqueada. */
@Composable
fun PantallaBloqueo(bloqueo: Bloqueo, alPedirHuella: (() -> Unit)?) {
    var error by remember { mutableStateOf<String?>(null) }
    var espera by remember { mutableLongStateOf(bloqueo.espera()) }
    LaunchedEffect(espera) { if (espera > 0) { delay(1000); espera = bloqueo.espera() } }
    LaunchedEffect(Unit) { alPedirHuella?.invoke() }
    TecladoPin("ARVIKO está bloqueada", if (espera > 0) "Demasiados intentos. Espera $espera s." else "Escribe tu PIN",
        error, alCompletar = { pin ->
            if (!bloqueo.comprobar(pin)) { error = "PIN incorrecto"; espera = bloqueo.espera() }
        }) {
        if (alPedirHuella != null) TextButton(onClick = alPedirHuella) { Text("Usar la huella") }
    }
}
