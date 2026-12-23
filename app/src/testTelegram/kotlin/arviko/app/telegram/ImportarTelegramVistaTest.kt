package arviko.app.telegram

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import arviko.app.ui.Escena
import arviko.app.ui.TemaArviko
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Importar con Telegram con datos falsos (TDLib no corre en el emulador): pasos de entrada y lista de grupos.
 * Los datos viven solo en esta prueba; la app no los lleva.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w360dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImportarTelegramVistaTest {
    @get:Rule val regla = createComposeRule()
    private val salida = File(System.getProperty("arviko.capturas") ?: "build/capturas-telegram").also { it.mkdirs() }

    private fun foto(nombre: String) {
        val b = regla.onRoot().captureToImage().asAndroidBitmap()
        File(salida, "$nombre.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val grupos = listOf(
        "Compraventa Centro Habana", "Mercado del Vedado", "Venta y trueque Playa", "Compro y vendo Plaza", "Ofertas Marianao",
        "Familia", "Trabajo", "Amigos del barrio", "Noticias",
    ).mapIndexed { i, n -> ClienteTelegram.GrupoTg(1000L + i, n, "supergroup", archivado = i == 4) }

    private fun listo(elegidos: Set<Long>, ultima: Long = 1_766_400_000L, vio: Boolean = false, alElegir: (Set<Long>) -> Unit = {},
                      alLeer: () -> Unit = {}, alAntiguo: () -> Unit = {}, alCerrar: () -> Unit = {}) {
        regla.setContent {
            TemaArviko { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                    Telegram.ListoGrupos(60, grupos, elegidos, mapOf(1000L to 812, 1001L to 1, 1002L to 240), ultima, vio, false, null,
                        alElegir, alLeer, alAntiguo, alCerrar)
                }
            } }
        }
    }

    @Test fun conSesionAbierta() {
        var leer = 0; var antiguo = 0; var cerrar = 0
        var elegidos by mutableStateOf(setOf(1000L, 1001L, 1002L))
        regla.setContent {
            TemaArviko { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                    Telegram.ListoGrupos(60, grupos, elegidos, mapOf(1000L to 812, 1001L to 1, 1002L to 240), 1_766_400_000L, false, false, null,
                        { elegidos = it }, { leer++ }, { antiguo++ }, { cerrar++ })
                }
            } }
        }
        regla.onNodeWithText("Leer lo nuevo de 3 grupos").assertIsDisplayed()
        regla.onNodeWithText("812 ofertas · Se lee").assertIsDisplayed()
        regla.onNodeWithText("1 oferta · Se lee").assertIsDisplayed()
        regla.onNodeWithText("3 de 9").assertIsDisplayed()
        foto("telegram-importar-listo")
        regla.onNodeWithText("Ninguno").performClick(); regla.waitForIdle()
        regla.onNodeWithText("Elige al menos un grupo").assertIsDisplayed()
        regla.onNodeWithText("0 de 9").assertIsDisplayed()
        regla.onNodeWithText("Todos").performClick(); regla.waitForIdle()
        regla.onNodeWithText("9 de 9").assertIsDisplayed()
        regla.onNodeWithText("Leer ahora").performClick(); assertEquals(1, leer)
        regla.onNodeWithText("Leer más antiguo, hasta 60 días").performClick(); assertEquals(1, antiguo)
        regla.onNodeWithText("Cerrar sesión de Telegram").performClick(); assertEquals(1, cerrar)
    }

    @Test fun buscarGrupo() {
        var elegidos by mutableStateOf(setOf(1000L))
        regla.setContent {
            TemaArviko { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                    Telegram.ListoGrupos(60, grupos, elegidos, emptyMap(), 0L, false, false, null, { elegidos = it }, {}, {}, {})
                }
            } }
        }
        regla.onNodeWithText("Buscar grupo", useUnmergedTree = true).assertIsDisplayed()
        regla.onNodeWithText("Compraventa Centro Habana").assertIsDisplayed()
        regla.onNodeWithContentDescription("Buscar grupo").performTextInput("famil")
        regla.waitForIdle()
        regla.onNodeWithText("Familia").assertIsDisplayed()
        regla.onNodeWithText("Compraventa Centro Habana").assertDoesNotExist()
    }

    @Test fun leyendoConAvance() {
        Telegram.leyendo = "Leyendo 42 %: Compraventa 120 · Mercado 87"; Telegram.porcentaje = 0.42f
        try {
            listo(setOf(1000L, 1001L))
            regla.onNodeWithText("Leyendo 42 %", substring = true).assertIsDisplayed()
            regla.onNodeWithText("Puedes cambiar de pantalla", substring = true).assertIsDisplayed()
            foto("telegram-importar-leyendo")
        } finally { Telegram.leyendo = null; Telegram.porcentaje = 0f }
    }

    @Test fun errorYResultadoDeLectura() {
        Telegram.errorLectura = "Se perdió la conexión. La lectura se cortó."
        try {
            listo(setOf(1000L))
            regla.onNodeWithText("Se perdió la conexión", substring = true).assertIsDisplayed()
            foto("telegram-importar-error")
        } finally { Telegram.errorLectura = null }
    }

    @Test fun entradaNumero() {
        var numero by mutableStateOf("")
        regla.setContent {
            TemaArviko { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                    Telegram.Pasos(1)
                    Telegram.GuiaEntrada(null, Escena.SALUDO, "Escribe tu número. Te enviaré un código a tu app de Telegram.")
                    Telegram.Paso("Tu número de teléfono", "Sin el prefijo.", numero, { numero = it }, KeyboardType.Phone, false, "Recibir código",
                        delante = { Telegram.SelectorPais(Paises.porDefecto) {} }) {}
                }
            } }
        }
        regla.onNodeWithText("Recibir código").assertIsDisplayed()
        foto("telegram-entrada-numero")
    }

    @Test fun entradaCodigo() {
        regla.setContent {
            TemaArviko { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    Telegram.Pasos(2)
                    Telegram.GuiaEntrada("Código incorrecto. Revísalo e inténtalo otra vez.", Escena.BUSCAR, "¡Ya te envié el código!")
                    Telegram.Paso("Código de Telegram", "Te llegó en la app de Telegram o por SMS.", "", {}, KeyboardType.Number, false, "Entrar") {}
                }
            } }
        }
        regla.onNodeWithText("Código de Telegram").assertIsDisplayed()
        foto("telegram-entrada-codigo")
    }

    @Test fun entradaContrasena() {
        regla.setContent {
            TemaArviko { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    Telegram.Pasos(3)
                    Telegram.GuiaEntrada(null, Escena.CANDADO, "Tu cuenta tiene contraseña en dos pasos.")
                    Telegram.Paso("Contraseña en dos pasos", "La que pusiste en Telegram.", "secreto", {}, KeyboardType.Password, false, "Entrar", oculto = true) {}
                }
            } }
        }
        regla.onNodeWithText("Contraseña en dos pasos").assertIsDisplayed()
        regla.onNodeWithText("Entrar").assertIsDisplayed()
        foto("telegram-entrada-contrasena")
    }
}
