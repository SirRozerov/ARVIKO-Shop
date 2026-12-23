package arviko.motor.modelo

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * El día de un anuncio es siempre el de Cuba. El día UTC cambia a las 7 u 8 de la noche en La Habana:
 * mezclarlos hacía que lo publicado de noche no avisara nunca.
 */
object DiaCuba {
    val ZONA: ZoneId = ZoneId.of("America/Havana")

    fun hoy(): LocalDate = LocalDate.now(ZONA)
    fun de(segundosUtc: Long): LocalDate = Instant.ofEpochSecond(segundosUtc).atZone(ZONA).toLocalDate()
    /** Segundos UTC en que empieza ese día en Cuba. */
    fun inicio(dia: Long): Long = LocalDate.ofEpochDay(dia).atStartOfDay(ZONA).toEpochSecond()
}
