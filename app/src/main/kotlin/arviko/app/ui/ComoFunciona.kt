package arviko.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Un paso de la guía: lo que hace ARVIKO, un título corto y una o dos frases sencillas. */
data class PasoGuia(val escena: Escena, val titulo: String, val texto: String)

/**
 * «¿Cómo funciona?»: guía corta de cada pantalla, contada por ARVIKO (decisión del proyecto, 4 dic 2026).
 * Pocos pasos, frases cortas y letra grande, pensada para personas mayores o con poca experiencia.
 */
enum class Ayuda(val pantalla: String) {
    BUSCAR("Buscar"), TENDENCIAS("Tendencias"), LISTA("Lista de la compra"), IMPORTAR("Importar"), AJUSTES("Ajustes");

    fun pasos(conTelegram: Boolean = arviko.app.telegram.Telegram.disponible): List<PasoGuia> = when (this) {
        BUSCAR -> listOf(
            PasoGuia(Escena.BUSCAR, "Escribe lo que buscas", "Escribe como hablas: «pollo», «aceite» o «pollo hasta 900 la libra». ARVIKO busca en las ofertas de tus grupos."),
            PasoGuia(Escena.SENALA, "Lo más barato, primero", "Cada oferta dice el precio y cuánto sale la libra o el kilo, para que compares fácil."),
            PasoGuia(Escena.COMPRAR, "Guárdalo para luego", "Toca + para añadir a la lista de la compra. Guarda la búsqueda y toca la campana para que ARVIKO te avise de ofertas nuevas."),
            PasoGuia(Escena.CAER, "Actualizar", "Desliza la pantalla hacia abajo para ver las ofertas más nuevas."),
        )
        TENDENCIAS -> listOf(
            PasoGuia(Escena.SENALA, "¿Sube o baja?", "Aquí ves cómo cambian el dólar, el euro, el MLC y los productos con el paso de los días."),
            PasoGuia(Escena.PENSAR, "Elige qué mirar", "Elige 7 o 30 días y toca un producto para ver su gráfica. Se calcula solo con los anuncios de tus grupos."),
            PasoGuia(Escena.REPOSO, "Es una guía, no una regla", "Si hay pocos anuncios, ARVIKO te avisa con «Pocos datos»: entonces tómalo solo como una idea."),
        )
        LISTA -> listOf(
            PasoGuia(Escena.COMPRAR, "Tu lista de la compra", "Lo que añades con + en Buscar aparece aquí, con su precio."),
            PasoGuia(Escena.SALUDO, "Marca lo que compras", "Marca la casilla cuando ya lo tengas. Abajo ves el total estimado, y puedes quitar lo comprado o compartir la lista."),
        )
        IMPORTAR -> if (conTelegram) listOf(
            PasoGuia(Escena.SALUDO, "Conecta tu Telegram", "Sigue los pasos para entrar con tu número de Telegram. ARVIKO te guía en cada uno. ARVIKO usa la API de Telegram, pero no es una app de Telegram."),
            PasoGuia(Escena.PENSAR, "Elige tus grupos", "Marca solo los grupos de compraventa. ARVIKO solo lee esos grupos y nunca escribe en ellos. Los grupos que no dejan copiar su contenido no aparecen."),
            PasoGuia(Escena.BAILE, "Pulsa «Leer lo nuevo»", "ARVIKO lee las ofertas y las guarda en tu teléfono. Nada sale de tu teléfono."),
        ) else listOf(
            PasoGuia(Escena.PENSAR, "Exporta el grupo", "En Telegram Desktop, abre el grupo y expórtalo en formato JSON."),
            PasoGuia(Escena.BAILE, "Impórtalo aquí", "Pulsa «Elegir result.json» y busca la exportación. ARVIKO guarda las ofertas solo en tu teléfono."),
        )
        AJUSTES -> listOf(
            PasoGuia(Escena.PENSAR, "Busca un ajuste", "Escribe arriba lo que quieres cambiar, por ejemplo «letra», «PIN» o «kilos»."),
            PasoGuia(Escena.REPOSO, "Modo fácil", "En Apariencia puedes poner la letra más grande y el Modo fácil, con menos cosas en pantalla."),
            PasoGuia(Escena.CANDADO, "Protege tus datos", "En Seguridad puedes poner un PIN o tu huella para abrir ARVIKO."),
        )
    }
}

/** Botón «¿Cómo funciona?» (48 dp de alto): abre la guía de la pantalla. */
@Composable
fun BotonComoFunciona(ayuda: Ayuda, modifier: Modifier = Modifier) {
    var abierta by rememberSaveable { mutableStateOf(false) }
    androidx.compose.material3.IconButton(onClick = { abierta = true }, modifier = modifier.size(48.dp)) {
        androidx.compose.material3.Icon(Iconos.Ayuda, "¿Cómo funciona?", Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (abierta) GuiaComoFunciona(ayuda.pantalla, ayuda.pasos()) { abierta = false }
}

/** La guía en sí: ARVIKO, un paso cada vez, con «Atrás», «Siguiente» y «Entendido». Sin animaciones si se reducen. */
@Composable
fun GuiaComoFunciona(pantalla: String, pasos: List<PasoGuia>, alCerrar: () -> Unit) {
    var i by rememberSaveable { mutableIntStateOf(0) }
    val paso = pasos[i.coerceIn(0, pasos.lastIndex)]
    val ultimo = i >= pasos.lastIndex
    val c = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = alCerrar,
        icon = { Mascota(paso.escena, 88.dp) },
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text("$pantalla · paso ${i + 1} de ${pasos.size}", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                Text(paso.titulo, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 4.dp))
            }
        },
        text = {
            Column {
                Text(paso.texto, style = MaterialTheme.typography.bodyLarge)
                if (pasos.size > 1) Row(Modifier.fillMaxWidth().padding(top = 16.dp)
                    .semantics { contentDescription = "Paso ${i + 1} de ${pasos.size}" },
                    horizontalArrangement = Arrangement.Center) {
                    pasos.indices.forEach { n ->
                        Box(Modifier.padding(3.dp).size(10.dp).clip(CircleShape).background(if (n == i) c.secondary else c.outlineVariant))
                    }
                }
            }
        },
        confirmButton = {
            FilledTonalButton(onClick = { if (ultimo) alCerrar() else i++ }, modifier = Modifier.hundir().heightIn(min = 48.dp)) {
                Text(if (ultimo) "Entendido" else "Siguiente")
            }
        },
        dismissButton = {
            TextButton(onClick = { if (i == 0) alCerrar() else i-- }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (i == 0) "Cerrar" else "Atrás")
            }
        },
    )
}
