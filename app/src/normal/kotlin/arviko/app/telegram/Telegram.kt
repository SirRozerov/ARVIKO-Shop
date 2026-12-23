package arviko.app.telegram

import androidx.compose.runtime.Composable
import arviko.app.ArvikoApp

/**
 * Versión publicada (sin claves de Telegram): la conexión directa no está incluida; los datos
 * llegan importando exportaciones JSON de Telegram Desktop.
 */
object Telegram {
    const val disponible = false
    /** En esta versión la importación JSON es la única vía y se muestra. */
    const val ocultarJson = false

    @Composable
    fun Bloque(app: ArvikoApp) {}

    @Composable
    fun EstadoConexion(app: ArvikoApp) {}

    fun alAbrir(app: ArvikoApp) {}

    suspend fun liberar(app: ArvikoApp) {}

    /** Sin conexión directa no hay nada que marcar como visto. */
    fun alVerAnuncio(app: ArvikoApp, f: arviko.datos.FilaOferta) {}

    fun refrescar(app: ArvikoApp) {}

    /** Sin Telegram nunca hay una lectura en curso. */
    val ocupado: Boolean get() = false

    @Composable
    fun Ajustes(app: ArvikoApp) {}
}
