package arviko.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Licencia de un componente incluido en ARVIKO; el texto completo va en `assets/licencias/`. */
data class Licencia(val titulo: String, val componentes: String, val archivo: String?)

/**
 * Textos completos de las licencias (auditoría L-1): Apache 2.0 §4 y la BSD de SQLCipher exigen
 * entregarlos con el binario. Todo sale de los archivos de la app; no usa internet.
 */
object Licencias {
    val lista = listOf(
        Licencia("GNU GPL 3.0", "ARVIKO (código propio). El nombre y el logo de ARVIKO no están incluidos.", "gpl-3.0.txt"),
        Licencia("Apache License 2.0", "AndroidX (Compose, Room, WorkManager, Biometric…), Kotlin, kotlinx.coroutines y OpenSSL 3", "apache-2.0.txt"),
        Licencia("Boost Software License 1.0", "TDLib (conexión con Telegram)", "boost-1.0-tdlib.txt"),
        Licencia("BSD (Zetetic)", "SQLCipher Community Edition (base de datos cifrada)", "bsd-sqlcipher.txt"),
        Licencia("SIL Open Font License 1.1", "Fuente Inter", "ofl-1.1-inter.txt"),
        Licencia("GNU GPL 2.0 con excepción de enlace (Classpath)", "desugar_jdk_libs (fechas en Android antiguos)", "gpl-2.0-classpath-exception.txt"),
        Licencia("Dominio público", "SQLite y LibTomCrypt (dentro de SQLCipher)", null),
    )
}

/** Pantalla completa con la lista de licencias; al tocar una, se ve su texto completo. */
@Composable
fun PantallaLicencias(alCerrar: () -> Unit) {
    val contexto = LocalContext.current
    var abierta by remember { mutableStateOf<Licencia?>(null) }
    Dialog(onDismissRequest = { if (abierta != null) abierta = null else alCerrar() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(abierta?.titulo ?: "Licencias", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = { if (abierta != null) abierta = null else alCerrar() }) {
                        Text(if (abierta != null) "Volver" else "Cerrar")
                    }
                }
                val l = abierta
                if (l == null) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(Licencias.lista) { lic ->
                            Column(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .then(if (lic.archivo != null) Modifier.clickable { abierta = lic } else Modifier)
                                .padding(vertical = 10.dp)) {
                                Text(lic.titulo, style = MaterialTheme.typography.bodyLarge)
                                Text(lic.componentes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                } else {
                    val texto = remember(l) {
                        runCatching { contexto.assets.open("licencias/${l.archivo}").bufferedReader().use { it.readText() } }
                            .getOrDefault("No se pudo abrir el texto de esta licencia.")
                    }
                    Text(l.componentes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SelectionContainer(Modifier.weight(1f).padding(top = 8.dp)) {
                        Text(texto, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            modifier = Modifier.verticalScroll(rememberScrollState()))
                    }
                }
            }
        }
    }
}
