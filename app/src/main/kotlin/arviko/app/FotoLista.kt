package arviko.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.FileProvider
import arviko.app.ui.Dibujos
import arviko.app.ui.Escena
import arviko.app.ui.categoriaDe
import arviko.app.ui.fotograma
import arviko.datos.entidades.ElementoListaEntidad
import arviko.motor.normalizacion.Privacidad
import java.io.File

/**
 * Lista de la compra como foto bonita para compartir (boceto aprobado, 22 dic 2026). Por privacidad NUNCA lleva
 * grupos, vendedores, teléfonos ni enlaces: solo producto, cantidad y precio. Las medidas están sobre 405 de ancho
 * y se escalan; la foto sale a 1080 px de ancho y tan alta como haga falta. Hasta [POR_FOTO] productos por foto.
 */
object FotoLista {
    const val ANCHO = 1080
    const val POR_FOTO = 20
    private const val BASE = 405f

    data class Linea(val nombre: String, val cantidad: String, val precio: String?, val moneda: String?, val comprado: Boolean,
                     val agotado: Boolean, val dibujo: String)

    /** [totales] ya formateados («12.400 CUP»); [usd] solo si hay tasa. El total va solo en la última foto. */
    data class Plan(val fecha: String, val cosas: Int, val paginas: List<List<Linea>>, val totales: List<String>, val usd: String?, val sinPrecio: Int)

    private val enlace = Regex("(?:https?://|www\\.)\\S+|\\b\\S+\\.(?:com|net|org|cu|me)\\b\\S*", RegexOption.IGNORE_CASE)

    /** El nombre del producto sin teléfonos, menciones, enlaces ni el nombre del grupo, aunque vengan dentro. */
    fun limpiarNombre(nombre: String, grupo: String): String {
        var t = Privacidad.depurar(nombre).replace(Privacidad.MARCA, " ")
        t = enlace.replace(t, " ")
        t = Regex("\\b(llamar|llama|llamen|escribir|escribe|contactar|whatsapp|wasap|telegram|tel|cel|movil)\\b(\\s+(al|a|el|por|x))?", RegexOption.IGNORE_CASE).replace(t, " ")
        grupo.split(' ', '-', '·', '|').filter { it.length >= 4 }.forEach { p -> t = Regex("\\b" + Regex.escape(p) + "\\b", RegexOption.IGNORE_CASE).replace(t, " ") }
        t = t.replace(Regex("[\\s,;:–—-]+$|^[\\s,;:–—-]+"), "").replace(Regex("\\s{2,}"), " ").trim()
        return t.ifEmpty { "Producto" }
    }

    fun planificar(lista: List<ElementoListaEntidad>, agotados: Set<Long>, fecha: String, formato: (Double) -> String,
                   nombre: (String) -> String, tasaUsd: Double?): Plan {
        val lineas = lista.map { e ->
            val precio = e.precioCentimos?.let { formato(it * e.unidades / 100.0) }
            Linea(limpiarNombre(nombre(e.producto), e.grupo), if (e.unidades == 1) "1 unidad" else "${e.unidades} unidades", precio,
                e.moneda?.takeIf { precio != null }, e.hecho, e.id in agotados, Dibujos.nombreDe(e.producto, categoriaDe(e.producto)))
        }
        val total = arviko.datos.RepositorioCompras.total(lista, agotados)
        val totales = total.porMoneda.map { (m, v) -> formato(v) + " " + m }
        val usd = tasaUsd?.takeIf { total.porMoneda.isNotEmpty() && total.porMoneda.keys.all { it == "CUP" || it == "USD" } }?.let { t ->
            val enCup = (total.porMoneda["CUP"] ?: 0.0) + (total.porMoneda["USD"] ?: 0.0) * t
            "≈ " + formato(enCup / t) + " USD"
        }
        val paginas = lineas.chunked(POR_FOTO).ifEmpty { listOf(emptyList()) }
        return Plan(fecha, lista.size, paginas, totales, usd, total.sinPrecio)
    }

    private fun tipografia(c: Context, peso: Int): Typeface {
        val inter = runCatching { androidx.core.content.res.ResourcesCompat.getFont(c, R.font.inter) }.getOrNull() ?: Typeface.DEFAULT
        return if (android.os.Build.VERSION.SDK_INT >= 28) Typeface.create(inter, peso, false)
        else Typeface.create(inter, if (peso >= 600) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun altoCuerpo(plan: Plan, pagina: Int): Float {
        val ultima = pagina == plan.paginas.lastIndex
        val total = if (ultima) 24f + 20f + 36f * plan.totales.size.coerceAtLeast(1) + (if (plan.usd != null) 20f else 0f) + (if (plan.sinPrecio > 0) 18f else 0f) + 18f else 18f
        return 12f + plan.paginas[pagina].size * 50f + total
    }

    private fun alto(plan: Plan, pagina: Int): Float = TICKET_Y + 8f + altoCuerpo(plan, pagina) + 8f + 18f + 56f + 24f

    private const val TICKET_Y = 170f

    /** Dibuja la foto [pagina] (0 = primera) con [anchoPx] de ancho (1080 para compartir; menos para la vista previa). */
    fun dibujar(c: Context, plan: Plan, pagina: Int, anchoPx: Int = ANCHO): Bitmap {
        val e = anchoPx / BASE
        val altoPx = (alto(plan, pagina) * e).toInt()
        val bmp = Bitmap.createBitmap(anchoPx, altoPx, Bitmap.Config.ARGB_8888)
        val l = Canvas(bmp)
        l.drawColor(0xFF0B3FA6.toInt())
        fun pincel(tam: Float, color: Int, peso: Int = 400) = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = tam * e; this.color = color; typeface = tipografia(c, peso) }
        val blanco = 0xFFFFFFFF.toInt()
        val titulo = pincel(31f, blanco, 750)
        l.drawText("Mi lista", 24f * e, (24f + 31f) * e, titulo)
        l.drawText("de la compra", 24f * e, (24f + 31f + 36f) * e, titulo)
        val fecha = plan.fecha + " · " + (if (plan.cosas == 1) "1 cosa" else "${plan.cosas} cosas")
        val claro = pincel(13.5f, 0xFFCFE0FF.toInt())
        l.drawText(fecha, 24f * e, (24f + 31f + 36f + 26f) * e, claro)
        if (plan.paginas.size > 1) l.drawText("Foto ${pagina + 1} de ${plan.paginas.size}", 24f * e, (24f + 31f + 36f + 46f) * e, claro)
        // ARVIKO con el carrito: las ruedas (fila 28 de 32) apoyadas en el borde del ticket.
        val lado = 176f
        val mascota = fotograma(Escena.COMPRAR, 0, 0).asAndroidBitmap()
        val destino = RectF((BASE - 8f - lado) * e, (TICKET_Y - lado * 27f / 32f) * e, (BASE - 8f) * e, (TICKET_Y - lado * 27f / 32f + lado) * e)
        l.drawBitmap(mascota, null, destino, Paint().apply { isFilterBitmap = false })

        val filas = plan.paginas[pagina]
        val ultima = pagina == plan.paginas.lastIndex
        val x0 = (BASE - 360f) / 2f; val x1 = x0 + 360f
        val cuerpoY = TICKET_Y + 8f
        val altoCuerpo = altoCuerpo(plan, pagina)
        val papel = Paint().apply { color = blanco; isAntiAlias = false }
        l.drawRect(x0 * e, cuerpoY * e, x1 * e, (cuerpoY + altoCuerpo) * e, papel)
        // Dientes de píxeles: módulo de 20 = 4 a media altura, 8 a altura completa, 4 a media altura y 4 vacíos.
        fun dientes(base: Float, haciaArriba: Boolean) {
            var x = x0
            while (x < x1) {
                val tramos = listOf(4f to 4f, 8f to 8f, 4f to 4f, 4f to 0f)
                for ((ancho, h) in tramos) {
                    val a = minOf(ancho, x1 - x)
                    if (h > 0f && a > 0f) {
                        if (haciaArriba) l.drawRect(x * e, (base - h) * e, (x + a) * e, base * e, papel)
                        else l.drawRect(x * e, base * e, (x + a) * e, (base + h) * e, papel)
                    }
                    x += ancho
                    if (x >= x1) break
                }
            }
        }
        dientes(cuerpoY, true)
        dientes(cuerpoY + altoCuerpo, false)

        var y = cuerpoY + 12f
        val tinta = 0xFF0B1530.toInt(); val gris = 0xFF55617F.toInt(); val ambar = 0xFF8A5A00.toInt()
        val caja = Paint().apply { color = 0xFF17326F.toInt(); isAntiAlias = true }
        val px = Paint().apply { isAntiAlias = false }
        for (f in filas) {
            val apagada = f.comprado || f.agotado
            val cx = x0 + 16f; val cy = y + 5f
            l.drawRoundRect(RectF(cx * e, cy * e, (cx + 40f) * e, (cy + 40f) * e), 9f * e, 9f * e, caja)
            val datos = Dibujos.argb(f.dibujo)
            val celda = 30f / Dibujos.LADO
            for (i in datos.indices) if (datos[i] != 0) {
                px.color = datos[i]
                val gx = cx + 5f + (i % Dibujos.LADO) * celda; val gy = cy + 5f + (i / Dibujos.LADO) * celda
                l.drawRect(gx * e, gy * e, (gx + celda) * e + 1f, (gy + celda) * e + 1f, px)
            }
            if (apagada) l.drawRoundRect(RectF(cx * e, cy * e, (cx + 40f) * e, (cy + 40f) * e), 9f * e, 9f * e, Paint().apply { color = 0x80FFFFFF.toInt() })
            val textoX = cx + 40f + 12f
            val precioAncho = 96f
            val p = pincel(15.5f, if (apagada) gris else tinta, 700).apply { fontFeatureSettings = "tnum" }
            val precioTexto = f.precio?.let { it + (f.moneda?.let { m -> " $m" } ?: "") } ?: "sin precio"
            if (f.precio == null) { p.typeface = tipografia(c, 500); p.textSize = 12.5f * e; p.color = gris }
            p.textAlign = Paint.Align.RIGHT
            if (f.agotado || f.comprado) p.flags = p.flags or Paint.STRIKE_THRU_TEXT_FLAG
            l.drawText(precioTexto, (x1 - 16f) * e, (cy + 24f) * e, p)
            val nombre = pincel(14.5f, if (apagada) gris else tinta, 600)
            val dos = partir(f.nombre, nombre, (x1 - 16f - precioAncho - textoX) * e).size > 1
            if (dos) nombre.textSize = 13.5f * e
            val maxAncho = (x1 - 16f - precioAncho - textoX) * e
            val lineas = partir(f.nombre, nombre, maxAncho).take(2)
            if (f.comprado) nombre.flags = nombre.flags or Paint.STRIKE_THRU_TEXT_FLAG
            val ay = if (lineas.size == 2) cy + 11f else cy + 17f
            lineas.forEachIndexed { i, t -> l.drawText(t, textoX * e, (ay + i * 14.5f) * e, nombre) }
            val cant = pincel(12f, gris)
            val estado = when { f.agotado -> "Agotado"; f.comprado -> "Comprado"; else -> f.cantidad }
            if (f.agotado) cant.color = ambar
            l.drawText(estado, textoX * e, (cy + 36f + if (lineas.size == 2) 4f else 0f) * e, cant)
            y += 50f
        }
        if (ultima) {
            y += 6f
            val guion = Paint().apply { color = 0xFFC3D0EA.toInt(); style = Paint.Style.STROKE; strokeWidth = 1.5f * e
                pathEffect = android.graphics.DashPathEffect(floatArrayOf(5f * e, 4f * e), 0f) }
            l.drawPath(Path().apply { moveTo((x0 + 16f) * e, y * e); lineTo((x1 - 16f) * e, y * e) }, guion)
            y += 20f
            l.drawText("Total estimado", (x0 + 16f) * e, y * e, pincel(13f, gris))
            if (plan.usd != null) { val pu = pincel(13f, gris, 600).apply { textAlign = Paint.Align.RIGHT }; l.drawText(plan.usd, (x1 - 16f) * e, y * e, pu) }
            y += 4f
            val tot = pincel(31f, 0xFF0A56CC.toInt(), 750).apply { fontFeatureSettings = "tnum" }
            (plan.totales.ifEmpty { listOf("sin precio") }).forEach { t ->
                y += 32f
                if (t == "sin precio") { tot.textSize = 18f * e; tot.color = gris }
                l.drawText(t, (x0 + 16f) * e, y * e, tot); y += 4f
            }
            if (plan.sinPrecio > 0) { y += 14f; l.drawText(if (plan.sinPrecio == 1) "1 sin precio" else "${plan.sinPrecio} sin precio", (x0 + 16f) * e, y * e, pincel(12f, gris)) }
        }
        // Pie: ARVIKO pequeño, el nombre y el aviso.
        val pieY = cuerpoY + altoCuerpo + 8f + 18f
        val pequena = fotograma(Escena.REPOSO, 0, 0).asAndroidBitmap()
        l.drawBitmap(pequena, null, RectF(24f * e, pieY * e, (24f + 56f) * e, (pieY + 56f) * e), Paint().apply { isFilterBitmap = false })
        l.drawText("ARVIKO Shop", 90f * e, (pieY + 26f) * e, pincel(17f, blanco, 700))
        l.drawText("Precios vistos en anuncios, pueden cambiar", 90f * e, (pieY + 46f) * e, pincel(11.5f, 0xFFCFE0FF.toInt()))
        return bmp
    }

    private fun partir(texto: String, p: Paint, ancho: Float): List<String> {
        val lineas = mutableListOf<String>(); var actual = ""
        for (w in texto.split(' ').filter { it.isNotEmpty() }) {
            val prueba = if (actual.isEmpty()) w else "$actual $w"
            if (p.measureText(prueba) <= ancho || actual.isEmpty()) actual = prueba else { lineas += actual; actual = w }
        }
        if (actual.isNotEmpty()) lineas += actual
        val ultima = lineas.getOrNull(1)
        if (lineas.size > 2 && ultima != null) lineas[1] = ultima.trimEnd() + "…"
        return lineas
    }

    /** Dibuja y guarda cada foto una a una (la memoria no se acumula) y devuelve sus archivos. Borra las temporales viejas. */
    fun guardar(c: Context, plan: Plan): List<File> {
        val dir = File(c.cacheDir, "compartir").apply { mkdirs() }
        dir.listFiles { f -> f.name.startsWith("lista-") }?.forEach { it.delete() }
        return plan.paginas.indices.map { i ->
            val f = File(dir, "lista-${i + 1}.png")
            val bmp = dibujar(c, plan, i)
            try { f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } } finally { bmp.recycle() }
            f
        }
    }

    fun compartir(c: Context, archivos: List<File>) {
        val uris = ArrayList(archivos.map { FileProvider.getUriForFile(c, c.packageName + ".archivos", it) })
        val envio = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
        else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        envio.setType("image/png").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (uris.size > 1) envio.clipData = android.content.ClipData.newRawUri("Lista", uris[0]).also { cd -> uris.drop(1).forEach { cd.addItem(android.content.ClipData.Item(it)) } }
        c.startActivity(Intent.createChooser(envio, "Compartir la lista").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
