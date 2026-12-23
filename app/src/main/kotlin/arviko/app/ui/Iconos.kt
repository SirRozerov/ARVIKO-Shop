package arviko.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Iconos de trazo dibujados aquí mismo (24×24), para no añadir la librería de iconos
 * (más descargas y más tamaño). El color lo pone `Icon` con su `tint`.
 */
object Iconos {
    private fun icono(nombre: String, relleno: (PathBuilder.() -> Unit)? = null, trazo: PathBuilder.() -> Unit): ImageVector =
        ImageVector.Builder(nombre, 24.dp, 24.dp, 24f, 24f).apply {
            path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f, strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round, pathBuilder = trazo)
            if (relleno != null) path(fill = SolidColor(Color.Black), pathBuilder = relleno)
        }.build()

    private fun PathBuilder.circulo(cx: Float, cy: Float, r: Float) {
        moveTo(cx + r, cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = cx - r, y1 = cy)
        arcTo(r, r, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = cx + r, y1 = cy)
        close()
    }

    val Buscar = icono("buscar") {
        circulo(10.5f, 10.5f, 6.5f)
        moveTo(15.4f, 15.4f); lineTo(20.5f, 20.5f)
    }

    val Importar = icono("importar") {
        moveTo(12f, 3.5f); lineTo(12f, 15f)
        moveTo(7f, 10.5f); lineTo(12f, 15.5f); lineTo(17f, 10.5f)
        moveTo(4.5f, 15.5f); lineTo(4.5f, 19.5f); lineTo(19.5f, 19.5f); lineTo(19.5f, 15.5f)
    }

    val Ajustes = icono("ajustes", relleno = {
        circulo(9f, 7f, 2.4f); circulo(15f, 12f, 2.4f); circulo(7f, 17f, 2.4f)
    }) {
        moveTo(4f, 7f); lineTo(20f, 7f)
        moveTo(4f, 12f); lineTo(20f, 12f)
        moveTo(4f, 17f); lineTo(20f, 17f)
    }

    val Atras = icono("atras") {
        moveTo(19f, 12f); lineTo(5f, 12f)
        moveTo(11f, 6f); lineTo(5f, 12f); lineTo(11f, 18f)
    }

    val Cerrar = icono("cerrar") {
        moveTo(6f, 6f); lineTo(18f, 18f)
        moveTo(18f, 6f); lineTo(6f, 18f)
    }

    val Aviso = icono("aviso") {
        moveTo(12f, 3.5f); lineTo(21.5f, 20f); lineTo(2.5f, 20f); close()
        moveTo(12f, 9.5f); lineTo(12f, 14f)
        moveTo(12f, 17f); lineTo(12f, 17.01f)
    }

    val Repetido = icono("repetido") {
        moveTo(8f, 8f); lineTo(20f, 8f); lineTo(20f, 20f); lineTo(8f, 20f); close()
        moveTo(4f, 16f); lineTo(4f, 4f); lineTo(16f, 4f)
    }

    val Comparar = icono("comparar") {
        moveTo(6f, 20f); lineTo(6f, 12f)
        moveTo(12f, 20f); lineTo(12f, 5f)
        moveTo(18f, 20f); lineTo(18f, 9f)
    }

    val Mensaje = icono("mensaje") {
        moveTo(4f, 5f); lineTo(20f, 5f); lineTo(20f, 16f); lineTo(10f, 16f); lineTo(5.5f, 20f); lineTo(5.5f, 16f); lineTo(4f, 16f); close()
    }

    val Compra = icono("compra") {
        moveTo(3f, 4f); lineTo(5.5f, 4f); lineTo(8f, 15f); lineTo(18f, 15f); lineTo(20f, 8f); lineTo(6.5f, 8f)
        circulo(9f, 19f, 1.2f); circulo(17f, 19f, 1.2f)
    }

    /** Estrella de cuatro puntas, como la del logo: marca la opción más barata. */
    val Estrella = icono("estrella", relleno = {
        moveTo(12f, 2f)
        quadTo(13f, 11f, 22f, 12f); quadTo(13f, 13f, 12f, 22f)
        quadTo(11f, 13f, 2f, 12f); quadTo(11f, 11f, 12f, 2f); close()
    }) {}

    /** La misma estrella de cuatro puntas, solo el contorno: «guardar». */
    val EstrellaVacia = icono("estrella-vacia") {
        moveTo(12f, 3f)
        quadTo(13f, 11f, 21f, 12f); quadTo(13f, 13f, 12f, 21f)
        quadTo(11f, 13f, 3f, 12f); quadTo(11f, 11f, 12f, 3f); close()
    }

    val Ayuda = icono("ayuda") {
        circulo(12f, 12f, 9f)
        moveTo(9.4f, 9.6f); quadTo(9.4f, 7f, 12f, 7f); quadTo(14.6f, 7f, 14.6f, 9.3f); quadTo(14.6f, 10.9f, 12f, 12.1f); lineTo(12f, 13.4f)
        moveTo(12f, 16.2f); lineTo(12f, 16.3f)
    }

    val Abajo = icono("abajo") { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }
    val Arriba = icono("arriba") { moveTo(6f, 15f); lineTo(12f, 9f); lineTo(18f, 15f) }

    /** Lista con casillas: la lista de la compra. */
    val Lista = icono("lista") {
        moveTo(9f, 6f); lineTo(20f, 6f); moveTo(9f, 12f); lineTo(20f, 12f); moveTo(9f, 18f); lineTo(20f, 18f)
        moveTo(4f, 6f); lineTo(5f, 7f); lineTo(6.5f, 5f)
        moveTo(4f, 12f); lineTo(5f, 13f); lineTo(6.5f, 11f)
        moveTo(4f, 18f); lineTo(5f, 19f); lineTo(6.5f, 17f)
    }
    val Hecho = icono("hecho") { moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7f) }
    val Mas = icono("mas") { moveTo(12f, 5f); lineTo(12f, 19f); moveTo(5f, 12f); lineTo(19f, 12f) }
    val Menos = icono("menos") { moveTo(5f, 12f); lineTo(19f, 12f) }
    val Compartir = icono("compartir") {
        circulo(18f, 5.5f, 2.5f); circulo(6f, 12f, 2.5f); circulo(18f, 18.5f, 2.5f)
        moveTo(8.2f, 10.8f); lineTo(15.8f, 6.7f); moveTo(8.2f, 13.2f); lineTo(15.8f, 17.3f)
    }
    val Campana = icono("campana") {
        moveTo(6f, 16f); lineTo(6f, 11f); quadTo(6f, 5f, 12f, 5f); quadTo(18f, 5f, 18f, 11f); lineTo(18f, 16f); lineTo(19.5f, 17.5f); lineTo(4.5f, 17.5f); close()
        moveTo(10f, 20f); quadTo(12f, 21.5f, 14f, 20f)
    }
    /** Cámara de fotos redondeada (Instagram), dibujada en trazo, en el color del tema. */
    val Instagram = icono("instagram", relleno = { circulo(16.8f, 7.2f, 0.9f) }) {
        moveTo(7f, 3.5f); lineTo(17f, 3.5f); quadTo(20.5f, 3.5f, 20.5f, 7f); lineTo(20.5f, 17f); quadTo(20.5f, 20.5f, 17f, 20.5f)
        lineTo(7f, 20.5f); quadTo(3.5f, 20.5f, 3.5f, 17f); lineTo(3.5f, 7f); quadTo(3.5f, 3.5f, 7f, 3.5f); close()
        circulo(12f, 12f, 4f)
    }
    /** Globo de conversación redondo con teléfono (canal de WhatsApp). */
    val Whatsapp = icono("whatsapp") {
        moveTo(4.5f, 20f); lineTo(5.6f, 16.2f)
        arcTo(8.5f, 8.5f, 0f, isMoreThanHalf = true, isPositiveArc = true, x1 = 8.2f, y1 = 19.4f); close()
        moveTo(9f, 8.5f); quadTo(9f, 12.5f, 13f, 15f); quadTo(14.5f, 15.6f, 15.3f, 14.3f)
    }
    /** Gato-pulpo estilizado (GitHub): solo un contorno simple. */
    val Github = icono("github") {
        circulo(12f, 12f, 8.5f)
        moveTo(9.5f, 20f); lineTo(9.5f, 16.5f); moveTo(14.5f, 20f); lineTo(14.5f, 16.5f)
    }

    /** Globo terráqueo: la web del proyecto. */
    val Web = icono("web") {
        circulo(12f, 12f, 8.5f)
        moveTo(3.5f, 12f); lineTo(20.5f, 12f)
        moveTo(12f, 3.5f); quadTo(7.5f, 12f, 12f, 20.5f)
        moveTo(12f, 3.5f); quadTo(16.5f, 12f, 12f, 20.5f)
    }

    /** Ojo abierto: ver la contraseña. */
    val Ver = icono("ver") {
        moveTo(3f, 12f); quadTo(12f, 3f, 21f, 12f); quadTo(12f, 21f, 3f, 12f); close()
        circulo(12f, 12f, 3f)
    }
    val Ocultar = icono("ocultar") {
        moveTo(3f, 12f); quadTo(12f, 3f, 21f, 12f); quadTo(12f, 21f, 3f, 12f); close()
        circulo(12f, 12f, 3f)
        moveTo(4f, 4f); lineTo(20f, 20f)
    }

    val Archivo = icono("archivo") {
        moveTo(6f, 3f); lineTo(14f, 3f); lineTo(19f, 8f); lineTo(19f, 21f); lineTo(6f, 21f); close()
        moveTo(14f, 3f); lineTo(14f, 8f); lineTo(19f, 8f)
    }

    /** Moto de reparto: domicilio. */
    val Domicilio = icono("domicilio") {
        circulo(6f, 17f, 2.5f); circulo(18f, 17f, 2.5f)
        moveTo(8.5f, 17f); lineTo(15.5f, 17f)
        moveTo(6f, 14.5f); lineTo(9f, 9f); lineTo(14f, 9f); lineTo(18f, 14.5f)
        moveTo(14f, 9f); lineTo(13f, 5f); lineTo(16f, 5f)
    }

    /** Billete: forma de pago. */
    val Pago = icono("pago") {
        moveTo(3f, 7f); lineTo(21f, 7f); lineTo(21f, 17f); lineTo(3f, 17f); close()
        circulo(12f, 12f, 2.5f)
    }

    /** Marcador de lugar: ciudad. */
    val Lugar = icono("lugar") {
        moveTo(12f, 21f); quadTo(5f, 14f, 5f, 9.5f)
        arcTo(7f, 7f, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = 19f, y1 = 9.5f)
        quadTo(19f, 14f, 12f, 21f); close()
        circulo(12f, 9.5f, 2.5f)
    }

    /** Línea que sube: tendencias. */
    val Tendencias = icono("tendencias") {
        moveTo(3f, 17f); lineTo(9f, 11f); lineTo(13f, 15f); lineTo(21f, 7f)
        moveTo(15f, 7f); lineTo(21f, 7f); lineTo(21f, 13f)
    }

    val Escudo = icono("escudo") {
        moveTo(12f, 3f); lineTo(19f, 6f); lineTo(19f, 11f)
        quadTo(19f, 17.5f, 12f, 21f); quadTo(5f, 17.5f, 5f, 11f); lineTo(5f, 6f); close()
        moveTo(9f, 12f); lineTo(11f, 14f); lineTo(15f, 10f)
    }

    // --- Categorías de producto (0.20): un icono por tipo, sin fotos (la app no pesa ni gasta datos). ---
    val Comida = icono("comida") {
        moveTo(4f, 11f); lineTo(20f, 11f); quadTo(20f, 19f, 12f, 19f); quadTo(4f, 19f, 4f, 11f); close()
        moveTo(9f, 8f); quadTo(8f, 6f, 9f, 4f); moveTo(13f, 8f); quadTo(12f, 6f, 13f, 4f)
    }
    val Bebida = icono("bebida") {
        moveTo(10f, 3f); lineTo(14f, 3f); lineTo(14f, 7f); lineTo(17f, 10f); lineTo(17f, 20f); lineTo(7f, 20f); lineTo(7f, 10f); lineTo(10f, 7f); close()
        moveTo(7f, 13f); lineTo(17f, 13f)
    }
    val Aseo = icono("aseo") {
        moveTo(12f, 3f); quadTo(18f, 10f, 18f, 14f); arcTo(6f, 6f, 0f, isMoreThanHalf = false, isPositiveArc = true, x1 = 6f, y1 = 14f)
        quadTo(6f, 10f, 12f, 3f); close()
    }
    val Limpieza = icono("limpieza") {
        moveTo(8f, 9f); lineTo(16f, 9f); lineTo(17f, 21f); lineTo(7f, 21f); close()
        moveTo(10f, 9f); lineTo(10f, 5f); lineTo(15f, 5f); moveTo(15f, 3.5f); lineTo(19f, 3.5f); moveTo(17f, 6f); lineTo(20f, 7f)
    }
    val Electro = icono("electro") {
        moveTo(6f, 3f); lineTo(18f, 3f); lineTo(18f, 21f); lineTo(6f, 21f); close()
        moveTo(6f, 10f); lineTo(18f, 10f); moveTo(9f, 6f); lineTo(9f, 8f); moveTo(9f, 13f); lineTo(9f, 16f)
    }
    val Telefono = icono("telefono") {
        moveTo(7f, 2.5f); lineTo(17f, 2.5f); lineTo(17f, 21.5f); lineTo(7f, 21.5f); close()
        moveTo(11f, 18.5f); lineTo(13f, 18.5f)
    }
    val Ropa = icono("ropa") {
        moveTo(9f, 4f); lineTo(4f, 7f); lineTo(6f, 11f); lineTo(8f, 10f); lineTo(8f, 20f); lineTo(16f, 20f); lineTo(16f, 10f); lineTo(18f, 11f)
        lineTo(20f, 7f); lineTo(15f, 4f); quadTo(12f, 7f, 9f, 4f); close()
    }
    val Medicina = icono("medicina") {
        moveTo(4f, 7f); lineTo(20f, 7f); lineTo(20f, 19f); lineTo(4f, 19f); close()
        moveTo(12f, 10f); lineTo(12f, 16f); moveTo(9f, 13f); lineTo(15f, 13f); moveTo(9f, 7f); lineTo(9f, 4.5f); lineTo(15f, 4.5f); lineTo(15f, 7f)
    }
    val Herramienta = icono("herramienta") {
        moveTo(14.5f, 4f); arcTo(4.5f, 4.5f, 0f, isMoreThanHalf = false, isPositiveArc = false, x1 = 19.5f, y1 = 10f)
        lineTo(10f, 19.5f); lineTo(6.5f, 20.5f); lineTo(4f, 18f); lineTo(5f, 14.5f); lineTo(14.5f, 5f)
    }
    val Energia = icono("energia") { moveTo(13f, 2.5f); lineTo(5f, 13.5f); lineTo(12f, 13.5f); lineTo(11f, 21.5f); lineTo(19f, 10.5f); lineTo(12f, 10.5f); close() }
    val Hogar = icono("hogar") {
        moveTo(3.5f, 11f); lineTo(12f, 4f); lineTo(20.5f, 11f); moveTo(6f, 9f); lineTo(6f, 20f); lineTo(18f, 20f); lineTo(18f, 9f)
        moveTo(10f, 20f); lineTo(10f, 14f); lineTo(14f, 14f); lineTo(14f, 20f)
    }
    val Vehiculo = icono("vehiculo") {
        circulo(6f, 16f, 3.5f); circulo(18f, 16f, 3.5f)
        moveTo(6f, 16f); lineTo(10f, 9f); lineTo(15f, 9f); lineTo(18f, 16f); moveTo(10f, 9f); lineTo(12f, 16f); lineTo(15f, 9f); moveTo(14f, 6f); lineTo(16f, 6f)
    }
    val Divisa = icono("divisa") {
        circulo(12f, 12f, 9f)
        moveTo(15f, 8.5f); quadTo(12f, 6.5f, 9.5f, 8.5f); quadTo(8f, 11f, 12f, 12f); quadTo(16f, 13f, 14.5f, 15.5f); quadTo(12f, 17.5f, 9f, 15.5f)
        moveTo(12f, 5.5f); lineTo(12f, 18.5f)
    }
    val Etiqueta = icono("etiqueta", relleno = { circulo(8.5f, 8.5f, 1.4f) }) {
        moveTo(3.5f, 3.5f); lineTo(11f, 3.5f); lineTo(20.5f, 13f); lineTo(13f, 20.5f); lineTo(3.5f, 11f); close()
    }

    /** Icono y tono (0..1 en la rueda de color) de una categoría del motor. */
    fun deCategoria(categoria: String): Pair<androidx.compose.ui.graphics.vector.ImageVector, Float> = when (categoria) {
        "alimentos" -> Comida to 0.08f
        "bebidas" -> Bebida to 0.55f
        "aseo_personal" -> Aseo to 0.5f
        "limpieza" -> Limpieza to 0.45f
        "electrodomesticos" -> Electro to 0.62f
        "telefonia" -> Telefono to 0.7f
        "ropa_calzado" -> Ropa to 0.85f
        "medicamentos", "insumos_medicos" -> Medicina to 0.98f
        "ferreteria" -> Herramienta to 0.12f
        "energia" -> Energia to 0.15f
        "hogar", "oficina" -> Hogar to 0.3f
        "auto_moto", "vehiculos" -> Vehiculo to 0.65f
        "divisas" -> Divisa to 0.36f
        else -> Etiqueta to 0.6f
    }
}
