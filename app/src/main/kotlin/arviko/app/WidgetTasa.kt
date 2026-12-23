package arviko.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Widget «Tasa de hoy» (idea 3 de la 0.21): lo que pagan por 1 USD quienes compran, con los grupos del
 * usuario y su ciudad. Respeta el PIN: con el bloqueo de ARVIKO activado NO muestra ninguna cifra, solo
 * «Abre ARVIKO». Sin red: lee la base local. Al tocarlo se abre la app (que pide el PIN si lo hay).
 */
class WidgetTasa : AppWidgetProvider() {
    override fun onUpdate(c: Context, gestor: AppWidgetManager, ids: IntArray) {
        val pendiente = goAsync()
        alcance.launch {
            try { actualizarAhora(c, gestor, ids) } finally { pendiente.finish() }
        }
    }

    companion object {
        private val alcance = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /** Texto que enseña el widget. Público para probarlo sin teléfono. */
        fun texto(conPin: Boolean, usd: Double?, ciudad: String?): Pair<String, String> = when {
            conPin -> "ARVIKO Shop" to "Abre ARVIKO para ver la tasa"
            usd == null -> "Tasa de hoy" + (ciudad?.let { " · $it" } ?: "") to "Pocos datos hoy"
            else -> "Tasa de hoy" + (ciudad?.let { " · $it" } ?: "") to
                "1 USD = " + String.format(java.util.Locale.forLanguageTag("es"), "%,.0f", usd) + " CUP"
        }

        @Volatile private var ultimo = 0L

        /**
         * Redibuja los widgets (tras leer los grupos o cambiar el PIN). Durante una lectura se llama
         * muchas veces: como mucho una vez por minuto, salvo [forzar] (PIN).
         */
        fun refrescar(c: Context, forzar: Boolean = false) {
            val ahora = System.currentTimeMillis()
            if (!forzar && ahora - ultimo < 60_000) return
            ultimo = ahora
            val gestor = AppWidgetManager.getInstance(c) ?: return
            val ids = runCatching { gestor.getAppWidgetIds(ComponentName(c, WidgetTasa::class.java)) }.getOrNull() ?: return
            if (ids.isEmpty()) return
            alcance.launch { runCatching { actualizarAhora(c, gestor, ids) } }
        }

        private suspend fun actualizarAhora(c: Context, gestor: AppWidgetManager, ids: IntArray) {
            val app = c.applicationContext as? ArvikoApp ?: return
            val conPin = app.bloqueo.activo
            val ciudad = app.ajustes.ciudad
            val usd = if (conPin) null else runCatching {
                app.tendencias.tasasHoy(ciudad, arviko.motor.modelo.DiaCuba.hoy()).firstOrNull { it.divisa == "USD" }?.compran?.mediana
            }.getOrNull()
            val (titulo, valor) = texto(conPin, usd, ciudad)
            val abrir = PendingIntent.getActivity(c, 7001, Intent(c, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val vistas = RemoteViews(c.packageName, R.layout.widget_tasa).apply {
                setTextViewText(R.id.widget_titulo, titulo)
                setTextViewText(R.id.widget_valor, valor)
                setOnClickPendingIntent(R.id.widget_raiz, abrir)
            }
            ids.forEach { gestor.updateAppWidget(it, vistas) }
        }
    }
}
