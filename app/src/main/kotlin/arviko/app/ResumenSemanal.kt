package arviko.app

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import arviko.datos.CambioProducto
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

/**
 * Resumen semanal (idea 7 de la 0.21): los domingos por la mañana, un aviso con lo que más subió y bajó
 * en tus grupos («El pollo bajó 8 %, el aceite subió 5 %»). Opcional (apagado de fábrica), sin red: sale
 * de la base local. Respeta el PIN como el resto de avisos (Notificaciones).
 */
class ResumenSemanal(contexto: Context, parametros: WorkerParameters) : CoroutineWorker(contexto, parametros) {
    override suspend fun doWork(): Result {
        val app = applicationContext as ArvikoApp
        if (!app.ajustes.resumenSemanal) return Result.success()
        val cambios = runCatching { app.tendencias.cambiosSemana(app.ajustes.ciudad, arviko.motor.modelo.DiaCuba.hoy()) }.getOrDefault(emptyList())
        val texto = texto(cambios) ?: return Result.success()
        Notificaciones.mostrar(app, ID, "Tu semana en precios", texto, null)
        return Result.success()
    }

    companion object {
        private const val NOMBRE = "resumen-semanal"
        private const val ID = 900

        /** Las 3 subidas o bajadas más grandes (de al menos un 3 %); null si la semana fue tranquila o no hay datos. */
        fun texto(cambios: List<CambioProducto>): String? {
            val fuertes = cambios.filter { kotlin.math.abs(it.cambio) >= 3.0 }.sortedByDescending { kotlin.math.abs(it.cambio) }.take(3)
            if (fuertes.isEmpty()) return null
            val frases = fuertes.map {
                val pct = "%.0f".format(kotlin.math.abs(it.cambio))
                arviko.app.ui.nombreProducto(it.producto).replaceFirstChar(Char::uppercase) +
                    (if (it.cambio < 0) " bajó " else " subió ") + "$pct %"
            }
            return "Esta semana en tus grupos: " + frases.joinToString(", ") + "."
        }

        /** Primer domingo a las 10:00 desde [ahora] (si ya pasó, el siguiente). */
        fun esperaHastaDomingo(ahora: LocalDateTime): Duration {
            var objetivo = ahora.toLocalDate().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).atTime(10, 0)
            if (!objetivo.isAfter(ahora)) objetivo = objetivo.plusWeeks(1)
            return Duration.between(ahora, objetivo)
        }

        fun programar(c: Context, activo: Boolean) {
            val wm = WorkManager.getInstance(c)
            if (!activo) { wm.cancelUniqueWork(NOMBRE); return }
            val pedido = PeriodicWorkRequestBuilder<ResumenSemanal>(7, TimeUnit.DAYS)
                .setInitialDelay(esperaHastaDomingo(LocalDateTime.now()).toMinutes(), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
            wm.enqueueUniquePeriodicWork(NOMBRE, ExistingPeriodicWorkPolicy.UPDATE, pedido)
        }
    }
}
