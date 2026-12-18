package arviko.app

import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import arviko.app.ui.PantallaPrincipal
import arviko.app.ui.TemaArviko
import arviko.app.ui.esOscuro

class MainActivity : androidx.fragment.app.FragmentActivity() {
    private val app get() = application as ArvikoApp

    override fun onStart() { super.onStart(); app.bloqueo.alVolver(); protegerPantalla() }
    override fun onStop() { super.onStop(); app.bloqueo.alSalir() }

    /** Con PIN: la app no sale en capturas ni en la vista de apps recientes. */
    fun protegerPantalla() {
        if (app.bloqueo.activo) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }

    /** El teléfono tiene huella segura (clase 3). La cara en 2D no vale (auditoría de seguridad, A-2). */
    private fun huellaFuerte() = androidx.biometric.BiometricManager.from(this).canAuthenticate(
        androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG) == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS

    /** Pide la huella (si está activada y el teléfono la tiene). */
    fun pedirHuella() {
        val p = androidx.biometric.BiometricPrompt(this, androidx.core.content.ContextCompat.getMainExecutor(this),
            object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: androidx.biometric.BiometricPrompt.AuthenticationResult) { app.bloqueo.desbloquearConHuella() }
            })
        p.authenticate(androidx.biometric.BiometricPrompt.PromptInfo.Builder().setTitle("Desbloquear ARVIKO")
            .setNegativeButtonText("Usar el PIN")
            .setAllowedAuthenticators(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG).build())
    }

    /** Al tocar una notificación de alerta: abre Buscar con esa búsqueda. */
    private fun abrirConsulta(i: android.content.Intent?) {
        i?.getStringExtra(Notificaciones.EXTRA_CONSULTA)?.let { (application as ArvikoApp).tareas.consultaPendiente = it }
        // Solo una versión con forma de número (0.21.0): el valor viene de nuestra notificación, pero se comprueba igual.
        i?.getStringExtra(AvisoVersion.EXTRA_ACTUALIZAR)?.takeIf { Regex("[0-9]+(\\.[0-9]+){1,3}(-[a-z]+)?").matches(it) }
            ?.let { (application as ArvikoApp).tareas.actualizarPendiente = it }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        abrirConsulta(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        val app = application as ArvikoApp
        if (savedInstanceState == null) app.abrirBaseEnSegundoPlano()
        // Con Telegram conectado, al abrir se leen solos los mensajes nuevos (si pasaron 15 minutos).
        if (savedInstanceState == null) arviko.app.telegram.Telegram.alAbrir(app)
        abrirConsulta(intent)
        setContent {
            var modo by remember { mutableStateOf(app.ajustes.tema) }
            val oscuro = modo.esOscuro()
            // Iconos de la barra de estado legibles en ambos temas.
            LaunchedEffect(oscuro) {
                val estilo = if (oscuro) SystemBarStyle.dark(Color.TRANSPARENT) else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(estilo, estilo)
            }
            var letra by remember { mutableStateOf(app.ajustes.tamanoLetra) }
            TemaArviko(oscuro) {
                // Tamaño de letra de la app, encima del que tenga el sistema.
                val d = androidx.compose.ui.platform.LocalDensity.current
                val anchoVentana = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width
                val ajuste = arviko.app.ui.factorPantallaPequena(anchoVentana / d.density)
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides (if (arviko.app.ui.ModoFacil.activo)
                        androidx.compose.ui.unit.Density(d.density * arviko.app.ui.ModoFacil.ESCALA, arviko.app.ui.letraTope(d.fontScale, letra * arviko.app.ui.ModoFacil.LETRA))
                    else androidx.compose.ui.unit.Density(d.density * ajuste, arviko.app.ui.letraTope(d.fontScale, letra))),
                ) {
                    if (app.bloqueo.bloqueada) arviko.app.ui.PantallaBloqueo(app.bloqueo,
                        alPedirHuella = if (app.bloqueo.conHuella && huellaFuerte()) ({ pedirHuella() }) else null)
                    else PantallaPrincipal(app, modo, alCambiarTema = { modo = it; app.ajustes.tema = it },
                        letra = letra, alCambiarLetra = { letra = it; app.ajustes.tamanoLetra = it })
                }
            }
        }
    }
}
