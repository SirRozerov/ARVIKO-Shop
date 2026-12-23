package arviko.motor.extraccion

import arviko.motor.modelo.Cantidad
import arviko.motor.modelo.Confianza
import arviko.motor.modelo.Moneda
import arviko.motor.modelo.Precio
import arviko.motor.modelo.TipoAnuncio
import arviko.motor.modelo.Disponibilidad
import arviko.motor.modelo.UnidadBase
import arviko.motor.modelo.Extraccion
import arviko.motor.modelo.Oferta
import arviko.motor.modelo.Publicacion
import arviko.motor.normalizacion.Canonizador
import arviko.motor.normalizacion.ProductoDetectado
import arviko.motor.normalizacion.Texto

/**
 * Convierte una publicación en una o varias ofertas.
 *
 * Regla del proyecto (heredada de Buscador-Colón): si un dato no está en el texto,
 * queda en null y se avisa. Nunca se inventan precio, cantidad ni disponibilidad.
 *
 * Varios productos: cada línea (o viñeta) que nombra un producto abre un segmento; las
 * líneas sin producto se añaden al segmento anterior; si una sola línea nombra varios
 * productos y tiene varios números candidatos, se corta por el inicio de cada producto.
 */
class ExtractorOfertas(private val canonizador: Canonizador = Canonizador()) {

    /** @param sinIdentificar línea con precio propio cuyo producto no está en el léxico: es su propia oferta. */
    private data class Segmento(val texto: String, val producto: ProductoDetectado?, val esCombo: Boolean = false,
                                val sinIdentificar: Boolean = false, val nombre: String? = null)
    private data class Segmentacion(val segmentos: List<Segmento>, val cabecera: String)

    fun extraer(publicacion: Publicacion): Extraccion {
        val normalizado = Texto.normalizar(publicacion.texto)
        if (normalizado.isEmpty()) {
            return Extraccion(publicacion, emptyList(), listOf("publicación vacía"))
        }
        // «precious de los frijoles negros», «a como el X», «le queda Y?»: alguien pregunta, no vende (prueba de la 0.18).
        if (esPregunta(publicacion.texto, normalizado)) return Extraccion(publicacion, emptyList(), listOf("pregunta: no es una oferta"))
        // Mensajes de propaganda en inglés («tap below to binge…»): no son ofertas (datos reales, 5 dic 2026).
        if (esPropagandaEnIngles(normalizado)) return Extraccion(publicacion, emptyList(), listOf("propaganda: no es una oferta"))
        val avisos = mutableListOf<String>()
        val (segmentos, cabecera) = segmentar(normalizado)
        // Solo la cabecera («Todo disponible:») habla de todas las ofertas. Lo que diga
        // una línea concreta («aceite agotado») no se extiende a las demás.
        val disponibilidadGlobal = Disponibilidades.analizar(cabecera)

        val tipoPublicacion = tipoDe(normalizado.substringBefore('\n'), TipoAnuncio.VENTA)
        // Compraventa de divisas: solo si la publicación no nombra ningún otro producto.
        if (segmentos.none { it.producto != null }) {
            val divisas = arviko.motor.reglas.DetectorDivisas.buscar(normalizado)
            if (divisas.isNotEmpty()) {
                val ofertas = divisas.map { ofertaDivisa(it, normalizado, tipoDe(normalizado, tipoPublicacion), publicacion.fecha) }
                if (ofertas.size > 1) avisos += "publicación con ${ofertas.size} productos"
                return Extraccion(publicacion, ofertas, avisos)
            }
        }
        val ofertas = if (segmentos.none { it.producto != null || it.sinIdentificar }) {
            listOf(construir(Segmento(normalizado, null), disponibilidadGlobal.disponibilidad, publicacion.fecha, normalizado, tipoPublicacion))
        } else {
            segmentos.filter { it.producto != null || it.sinIdentificar }
                .map { construir(it, disponibilidadGlobal.disponibilidad, publicacion.fecha, normalizado, tipoPublicacion) }
        }
        // Una línea que habla del domicilio («domicilio incluido… de ser uno, $100 el fili») y se
        // queda sin precio al quitar lo que cuesta el domicilio no es una oferta (prueba real 0.12).
        val finales = sinMencionesSinPrecio(ofertas).filterNot { it.precio == null && LINEA_SERVICIO.containsMatchIn(it.textoSegmento) }
        if (finales.size > 1) avisos += "publicación con ${finales.size} productos"
        return Extraccion(publicacion, finales, avisos)
    }

    /**
     * En una lista con precios, una mención SIN precio que va ANTES de ofertas con precio del
     * mismo producto (o de una parte suya) es un título o una explicación: «Paquetes de pollo:»,
     * «los productos por libra (pollo y embutidos) se pesan en su casa». Saldría como «Precio no
     * indicado». Las líneas que dicen su disponibilidad («pollo 5 lb agotado») y las que van
     * después se conservan. Prueba real de la 0.6 (3 dic 2026).
     */
    private fun sinMencionesSinPrecio(ofertas: List<Oferta>): List<Oferta> {
        if (ofertas.none { it.precio != null } || ofertas.all { it.precio != null }) return ofertas
        return ofertas.filterIndexed { i, o ->
            if (o.precio != null) return@filterIndexed true
            if (Disponibilidades.analizar(o.textoSegmento).disponibilidad != Disponibilidad.NO_DECLARADA) return@filterIndexed true
            val esTitulo = ofertas.drop(i + 1).any { p ->
                p.precio != null && (p.productoBase == o.productoBase || p.productoBase.endsWith(" de ${o.productoBase}"))
            }
            !esTitulo
        }
    }

    /** Atajo para pruebas: extrae la primera oferta de un texto suelto. */
    fun extraerTexto(texto: String): Oferta? =
        extraer(Publicacion("tmp", "tmp", null, texto)).ofertas.firstOrNull()

    private fun segmentar(normalizado: String): Segmentacion {
        // (normalizado también da el contexto de farmacia de toda la publicación)
        val lineas = normalizado.split('\n').flatMap { it.split(';', '|') }.map { it.trim() }.filter { it.isNotEmpty() }
        val salida = mutableListOf<Segmento>()
        var cabecera = ""
        // Catálogo sin precios («se vende: nevera / espejo / lavadora / play station 2…»): cada línea es
        // un artículo distinto, aunque el léxico no lo conozca. Pegarlas a la anterior juntaba un
        // televisor con un play station (prueba real de la 0.18, 5 dic 2026).
        // Solo si ninguna línea tiene precio y nombra al menos dos productos distintos del léxico (una
        // ficha de un solo televisor con «nuevo en su caja», «con su control» no es un catálogo).
        val detectados = lineas.mapIndexed { n, l ->
            // «memoria 64gb» sin precio, debajo de otro artículo, es una línea de su ficha.
            canonizador.detectarTodos(l).let { if (n > 0 && it.singleOrNull()?.base == "memoria usb" && FICHA_MEMORIA.containsMatchIn(l) && !tienePrecio(l)) emptyList() else it }
        }
        val primero = detectados.indexOfFirst { it.isNotEmpty() }
        // «Calle D 192, tenemos:» o «horario 9:00 a 17:00»: esos números no son precios, y uno solo bastaba para
        // pegar la lista entera al último producto conocido (anuncio real, 22 dic 2026).
        val sinPrecios = lineas.size > 1 && lineas.withIndex().none { (n, l) ->
            !(detectados[n].isEmpty() && (esAjena(l) || n < primero && !nombraAlgo(l))) && tienePrecio(l)
        }
        val catalogo = lineas.size >= 5 && sinPrecios && detectados.flatten().map { it.canonico }.distinct().size >= 2
        fun esAparte(n: Int) = sinPrecios && primero in 0 until n && detectados[n].isEmpty() &&
            ARTICULO_APARTE.containsMatchIn(lineas[n]) && !DE_REGALO.containsMatchIn(lineas[n])
        val lista = catalogo || lineas.indices.any(::esAparte)
        for ((n, linea) in lineas.withIndex()) {
            val productos = detectados[n]
            when {
                productos.isEmpty() && lista && esAjena(linea) -> if (salida.isEmpty()) cabecera = "$cabecera $linea".trim()
                productos.isEmpty() && (catalogo && esArticuloDeCatalogo(linea) || esAparte(n)) ->
                    salida += Segmento(linea, null, sinIdentificar = true, nombre = nombreFiel(linea))
                // Una línea con nombre y precio propios es una oferta aunque el léxico no conozca el
                // producto («Mortadela 500 g 1800»). Pegarla a la anterior le cambiaría el precio.
                productos.isEmpty() && esLineaDeProductoDesconocido(linea) && (!lista || nombraAlgo(linea)) &&
                    (salida.isEmpty() || tienePrecio(salida.last().texto)) ->
                    salida += Segmento(linea, null, sinIdentificar = true)
                productos.isEmpty() && salida.isEmpty() -> cabecera = "$cabecera $linea".trim()
                productos.isEmpty() -> {
                    val ultimo = salida.removeAt(salida.lastIndex)
                    salida += ultimo.copy(texto = "${ultimo.texto} $linea")
                }
                // «Base para neveras», «dispensador de aceite»: se vende el accesorio, no el producto (0.20).
                else -> salida += accesorio(linea, productos.first())?.let { listOf(Segmento(linea, null, sinIdentificar = true, nombre = it)) }
                    ?: partirLinea(linea, productos).flatMap(::partirPresentaciones)
            }
        }
        if (salida.isEmpty()) return Segmentacion(listOf(Segmento(cabecera, null)), cabecera)
        if (cabecera.isNotEmpty() && salida.size == 1) {
            salida[0] = salida[0].copy(texto = "$cabecera ${salida[0].texto}")
        }
        return Segmentacion(salida, cabecera)
    }

    /** Si una línea tiene varios productos distintos y varios números, se corta por producto. */
    private fun partirLinea(linea: String, todosDetectados: List<ProductoDetectado>): List<Segmento> {
        val tokens = Texto.tokens(linea)
        val detectados = fusionarPartes(tokens, todosDetectados)
        // «celular Samsung» son dos formas del mismo producto; «con cargador» es un accesorio incluido.
        val productos = detectados
            .filterIndexed { i, p -> i == 0 || p.canonico != detectados[i - 1].canonico }
            .filterIndexed { i, p -> i == 0 || tokens.getOrNull(p.indiceToken - 1) !in ACOMPANANTES }
            // «sardina en aceite», «atún en aceite»: lo que va tras «en» describe al anterior (0.20).
            .filterIndexed { i, p -> i == 0 || tokens.getOrNull(p.indiceToken - 1) != "en" }
            // «traen 10 muslos», «caja de 30 huevos»: un número justo delante cuenta piezas del
            // producto anterior; no es otro producto (y ese número no es un precio).
            // Un número de 100 o más ya es un precio («arroz 1 lb 280, frijoles 1 lb 300»; prueba de la 0.18.1).
            .filterIndexed { i, p -> i == 0 || tokens.getOrNull(p.indiceToken - 1)?.let { t -> t.all(Char::isDigit) && t.length < 3 } != true }
        val unico = listOf(Segmento(linea, productos.first()))
        if (productos.distinctBy { it.canonico }.size < 2) return unico
        val inicios = productos.map { posicionToken(linea, tokens, it.indiceToken) }
        val partes = productos.indices.map { k ->
            val desde = if (k == 0) 0 else inicios[k]
            val hasta = if (k == productos.lastIndex) linea.length else inicios[k + 1]
            Segmento(linea.substring(desde, hasta).replace(FINAL_CONJUNCION, "").trim(' ', ','), productos[k])
        }
        // Se corta si cada parte tiene su propio precio o su propia disponibilidad
        // («arroz disponible, frijoles agotados»).
        val todasConPrecio = partes.all { p -> tienePrecio(p.texto) }
        val todasConDisponibilidad = partes.all { p ->
            Disponibilidades.analizar(p.texto).disponibilidad != Disponibilidad.NO_DECLARADA
        }
        if (todasConPrecio || todasConDisponibilidad) return partes
        // Varios productos y un único precio: es un combo. No se atribuye ese precio al
        // primer producto, porque contaminaría su comparación.
        if (tienePrecio(linea)) {
            val nombres = productos.map { it.canonico }.distinct()
            val nombreCombo = "combo (${nombres.joinToString(", ")})"
            val combo = ProductoDetectado(nombreCombo, "combo", productos.first().indiceToken, 0, esCombo = true)
            return listOf(Segmento(linea, combo, esCombo = true))
        }
        return unico
    }

    /**
     * «Base para neveras», «soporte para tu celular», «dispensador de aceite», «hervidor de huevo»:
     * antes del primer producto va un accesorio o «para». Devuelve un nombre corto («base para
     * neveras») o null si la línea vende el producto de verdad. Datos reales, 7 dic 2026.
     */
    private fun accesorio(linea: String, primero: ProductoDetectado): String? {
        val tokens = Texto.tokens(linea)
        val antes = tokens.take(primero.indiceToken)
        // «goma de moto», «motor de la lavadora»: la pieza tiene que ir unida al producto con «de» o «para».
        val pieza = antes.indexOfLast { it in PIEZAS }
        if (pieza >= 0 && antes.drop(pieza + 1).let { h -> h.any { it in CONECTORES } && (h.size <= 3 || h.size <= 7 && h.last() in CONECTORES) })
            return "${antes[pieza]} ${antes.drop(pieza + 1).first { it in CONECTORES }} ${tokens[primero.indiceToken]}"
        val k = antes.indexOfFirst { it in ACCESORIOS }
        val para = antes.indexOf("para")
        if (k < 0 && para < 0) return null
        val nucleo = if (k >= 0) antes[k] else antes.take(para).lastOrNull { it !in RELLENO && it.none(Char::isDigit) && it.length > 2 } ?: return null
        val conector = if (para >= 0 && (k < 0 || para > k)) "para" else "de"
        return "$nucleo $conector ${tokens[primero.indiceToken]}"
    }

    /**
     * Un mismo producto en dos presentaciones con su precio cada una: «aceite de 900 ml a 2550 y
     * porrones de 17.25 litros a 45000» son dos ofertas. Se corta por «y», «,» u «o» delante de la
     * segunda cantidad, y solo si cada parte tiene su precio. Las cantidades de pedido mínimo
     * («a partir de 5 lb») no cuentan. 0.20.
     */
    private fun partirPresentaciones(s: Segmento): List<Segmento> {
        if (s.esCombo || s.producto == null) return listOf(s)
        val cantidades = Cantidades.buscar(s.texto).filterNot { esPedidoMinimo(s.texto, it) }
        if (cantidades.size < 2 || cantidades.map { it.valorBase to it.unidadBase }.distinct().size < 2) return listOf(s)
        val cortes = mutableListOf<Int>()
        for (k in 1 until cantidades.size) {
            val desde = cantidades[k - 1].tramo.fin; val hasta = cantidades[k].tramo.inicio
            val corte = SEPARADOR_PRESENTACION.findAll(s.texto.substring(desde, hasta)).lastOrNull() ?: return listOf(s)
            cortes += desde + corte.range.first
        }
        val limites = listOf(0) + cortes + s.texto.length
        val partes = limites.zipWithNext { a, b -> s.texto.substring(a, b).replace(INICIO_SEPARADOR, "").trim(' ', ',') }
        if (partes.any { it.isEmpty() || !tienePrecio(it) }) return listOf(s)
        return partes.map { s.copy(texto = it) }
    }

    /** «malta 250, caja de 24 5500»: el 24 es del lote, y el precio elegido es el de una. */
    private fun esDelLote(texto: String, c: Cantidad, cantidades: List<Cantidad>, mayor: List<arviko.motor.modelo.Tramo>): Boolean {
        val lote = mayor.firstOrNull { Cantidades.solapa(it, c.tramo) } ?: return false
        val precio = Precios.analizar(texto, cantidades.map { it.tramo }).precio ?: return false
        return !Cantidades.solapa(lote, precio.tramo)
    }

    private fun esPedidoMinimo(texto: String, c: Cantidad): Boolean =
        PEDIDO_MINIMO_ANTES.containsMatchIn(texto.substring(0, c.tramo.inicio).takeLast(25)) ||
            PEDIDO_MINIMO_DESPUES.containsMatchIn(texto.substring(c.tramo.fin))

    /** «jabita de 4 muslos», «javas de pollo de 4 muslos»: piezas contadas delante del producto. */
    private fun piezasDe(texto: String): Cantidad? {
        val m = PIEZAS_DE.findAll(texto).firstOrNull { m ->
            val w = m.groupValues[2]
            w !in Cantidades.UNIDADES && canonizador.lexico.buscarForma(w) != null
        } ?: return null
        val n = m.groupValues[1].toDouble()
        if (n <= 0.0) return null
        val g = m.groups[1]!!.range
        return Cantidad(n, UnidadBase.UNIDAD, n, "u", arviko.motor.modelo.Tramo(g.first, g.last + 1))
    }

    /**
     * «Pollo 10 lb de muslo», «jaba de pollo de 5 lb de muslos y contramuslos», «pollo… trae 10
     * muslos»: el producto genérico y su parte describen lo mismo; queda la parte («muslo de
     * pollo»). No se fusionan si entre los dos hay un precio («pollo 3000, pechuga de pollo 2500»).
     */
    private fun fusionarPartes(tokens: List<String>, detectados: List<ProductoDetectado>): List<ProductoDetectado> {
        if (detectados.size < 2) return detectados
        val quitar = detectados.filter { generico ->
            detectados.any { parte ->
                parte !== generico && parte.base.endsWith(" de ${generico.base}") && !hayPrecioEntre(tokens, generico, parte)
            }
        }.toSet()
        return if (quitar.isEmpty()) detectados else detectados.filter { it !in quitar }
    }

    /** Un número de 10 o más que no es cantidad («10 lb») ni cuenta piezas («10 muslos») separa dos ofertas. */
    private fun hayPrecioEntre(tokens: List<String>, a: ProductoDetectado, b: ProductoDetectado): Boolean {
        val (primero, segundo) = if (a.indiceToken < b.indiceToken) a to b else b to a
        for (k in (primero.indiceToken + primero.tokensUsados) until segundo.indiceToken) {
            val t = tokens[k]
            if (!t.all(Char::isDigit) || (t.toIntOrNull() ?: Int.MAX_VALUE) < 10) continue
            val siguiente = tokens.getOrNull(k + 1)
            if (siguiente in Cantidades.UNIDADES || k + 1 == segundo.indiceToken) continue
            // «de 10 a 12 muslos»: un rango de piezas.
            if (tokens.getOrNull(k - 1) in setOf("de", "entre") && tokens.getOrNull(k + 1) in setOf("a", "y")) continue
            if (tokens.getOrNull(k - 1) in setOf("a", "y") && tokens.getOrNull(k - 2)?.all(Char::isDigit) == true) continue
            return true
        }
        return false
    }

    /** Línea de un catálogo que nombra un artículo («cover para los telefonos», «puerta de madera»), no la ficha del anterior («color gris»). */
    private fun esArticuloDeCatalogo(linea: String): Boolean {
        val tokens = Texto.tokens(linea)
        if (tokens.isEmpty() || tokens.size > 20) return false
        if (tokens.first() in ACOMPANANTES || TIPO_COMPRA.containsMatchIn(linea) || TIPO_VENTA.containsMatchIn(linea)) return false
        if (LINEA_SERVICIO.containsMatchIn(linea) || EN_SU_CAJA.containsMatchIn(linea)) return false
        val palabras = palabrasPropias(tokens)
        return nombraAlgo(linea) && palabras.first() !in DE_FICHA && palabras.none { it in NO_SON_PRODUCTO }
    }

    private fun palabrasPropias(tokens: List<String>) =
        tokens.filter { it.length >= 3 && it.none(Char::isDigit) && it !in RELLENO && it !in Cantidades.UNIDADES && it !in ESPECIFICACIONES }

    private fun nombraAlgo(linea: String): Boolean = palabrasPropias(Texto.tokens(linea)).any { it !in DE_FICHA && it !in NO_SON_PRODUCTO && it != "producto" && it != "productos" }

    /** Pagos, horario, contacto, separadores y frases dirigidas a quien lee: no son un artículo ni describen al anterior. */
    private fun esAjena(linea: String): Boolean =
        linea.none(Char::isLetterOrDigit) || LINEA_AJENA.containsMatchIn(linea) ||
            // «adornos para tu casa» sí es un artículo.
            Texto.tokens(linea).let { t -> t.indices.any { t[it] in FRASE && t.getOrNull(it - 1) != "para" } }

    /** El principio de la línea tal como está escrita: en un artículo desconocido no se puede resumir mejor. */
    private fun nombreFiel(linea: String): String? {
        val tokens = Texto.tokens(linea).dropWhile { it in RELLENO }.take(7)
        return tokens.dropLastWhile { it in RELLENO || it == "sin" || it == "o" }.joinToString(" ").ifEmpty { null }
    }

    /** Línea con al menos una palabra de producto y un precio de 10 o más. */
    private fun esLineaDeProductoDesconocido(linea: String): Boolean {
        val palabras = Texto.tokens(linea).filter { it.length >= 3 && it.none(Char::isDigit) && it !in RELLENO && it !in Cantidades.UNIDADES }
        if (palabras.isEmpty() || palabras.any { it in NO_SON_PRODUCTO }) return false
        if (TIPO_COMPRA.containsMatchIn(linea)) return false
        val precio = Precios.analizar(linea, Cantidades.buscar(linea).map { it.tramo }).precio ?: return false
        if (precio.valor >= 10.0) return true
        // «Mouse inalámbrico en 8 usd»: con la divisa escrita, un precio pequeño también es un precio.
        return precio.confianza == Confianza.ALTA && precio.moneda != null && precio.moneda != Moneda.CUP &&
            palabras.any { it !in GENERICAS }
    }

    private fun tipoDe(texto: String, porDefecto: TipoAnuncio): TipoAnuncio = when {
        TIPO_COMPRA.containsMatchIn(texto) && !TIPO_VENTA.containsMatchIn(texto) -> TipoAnuncio.COMPRA
        TIPO_VENTA.containsMatchIn(texto) -> TipoAnuncio.VENTA
        else -> porDefecto
    }

    private fun ofertaDivisa(t: arviko.motor.reglas.DetectorDivisas.Tasa, texto: String, tipo: TipoAnuncio, fecha: java.time.LocalDate?): Oferta {
        val avisos = mutableListOf(arviko.motor.reglas.DetectorDivisas.AVISO)
        if (t.tasa == null) avisos += "sin precio declarado"
        val precio = t.tasa?.let { Precio(it, Moneda.CUP, Confianza.MEDIA, arviko.motor.modelo.Tramo(t.inicio, t.fin)) }
        return Oferta(
            producto = t.nombre,
            categoria = "divisas",
            precio = precio,
            cantidad = Cantidad(1.0, UnidadBase.UNIDAD, 1.0, t.divisa.lowercase(), arviko.motor.modelo.Tramo(t.inicio, t.fin)),
            disponibilidad = Disponibilidad.NO_DECLARADA,
            productoReconocido = true,
            avisos = avisos,
            textoSegmento = texto,
            tipo = tipo,
        )
    }

    private fun tienePrecio(texto: String): Boolean =
        Precios.analizar(texto, Cantidades.buscar(texto).map { it.tramo }).precio != null

    private fun posicionToken(linea: String, tokens: List<String>, indice: Int): Int {
        var desde = 0
        for (i in 0..indice) {
            val p = linea.indexOf(tokens[i], desde)
            if (p < 0) return desde
            if (i == indice) return p
            desde = p + tokens[i].length
        }
        return desde
    }

    private fun construir(
        segmento: Segmento, disponibilidadGlobal: Disponibilidad, fechaPublicacion: java.time.LocalDate?, publicacion: String,
        tipoPublicacion: TipoAnuncio = TipoAnuncio.VENTA,
    ): Oferta {
        val avisos = mutableListOf<String>()
        val texto = segmento.texto
        val producto = segmento.producto
        // «telefono» a secas no distingue un Samsung A15 de un iPhone 13: se añade el modelo si se ve.
        val modelo = if (producto?.base == "telefono" && producto.variante == null) ModelosTelefono.de(texto) else null
        val nombre = modelo?.let { "telefono $it" } ?: producto?.canonico ?: segmento.nombre ?: nombreProvisional(texto)
        // «arroz guyanes»: lo que dice el anuncio tras el nombre, para el título (no cambia la comparación).
        val descripcion = if (producto == null || modelo != null || segmento.esCombo) null else
            canonizador.detectarTodos(texto).firstOrNull { it.base == producto.base }?.let { p ->
                Descripcion.de(texto, p.indiceToken, p.tokensUsados) { w -> w !in Canonizador.MARCAS_DE_VARIOS && canonizador.lexico.buscarForma(w) != null }
            }
        if (producto == null) avisos += "producto no reconocido en el léxico"

        if (segmento.esCombo) avisos += "un solo precio para varios productos (combo): no se compara por producto"
        val propia = Disponibilidades.analizar(texto)
        avisos += propia.avisos

        val cantidades = Cantidades.buscar(texto)
        val mayor = Precios.tramosMayor(texto)
        // Las cantidades de una presentación agotada («vendido el de 5 kg») no son la de la oferta.
        val vigentes = cantidades.filter { c -> propia.tramosParciales.none { Cantidades.solapa(it, c.tramo) } }
            // «domicilio a partir de 5 lb», «de 3 lb en adelante»: es el pedido mínimo, no lo que se vende (0.20).
            .filterNot { esPedidoMinimo(texto, it) }
            .filterNot { c -> c.unidadBase == UnidadBase.UNIDAD && esDelLote(texto, c, cantidades, mayor) }
        // «Huevos x 30»: «x N» sin unidad ni moneda, justo tras el nombre, puede ser un número
        // de piezas. Lo es si hay otro precio en el texto o si el producto se vende por piezas.
        val porPiezas = if (vigentes.isEmpty()) piezasTrasX(texto) ?: piezasTrae(texto) ?: piezasDe(texto) else null
        val analisisConPiezas = porPiezas?.let { Precios.analizar(texto, cantidades.map { c -> c.tramo } + it.tramo) }
        val usarPiezas = porPiezas != null && (analisisConPiezas?.precio != null || producto?.contable == true)
        val analisis = if (usarPiezas) analisisConPiezas!! else Precios.analizar(texto, cantidades.map { it.tramo })
        avisos += analisis.avisos
        // «10 lb a 855 la libra»: el precio por libra manda sobre el tamaño del paquete.
        val trasPrecio = analisis.precio?.let { precioPorUnidad(texto, it.tramo) }
        val cantidad = trasPrecio?.takeIf { it.unidadBase != UnidadBase.UNIDAD }
            ?: vigentes.firstOrNull() ?: (if (usarPiezas) porPiezas else null)
            ?: trasPrecio
            ?: analisis.precio?.let { porUnidadAntesDelPrecio(texto, it.tramo) }
            // «Libra de muslos de pollo $1100»: el anuncio empieza por la unidad (0.20).
            ?: analisis.precio?.let { UNIDAD_AL_INICIO.find(texto) }?.let { m ->
                val u = m.groupValues[1]
                Cantidades.UNIDADES[u]?.let { (f, b) -> Cantidad(f, b, 1.0, u, arviko.motor.modelo.Tramo(m.groups[1]!!.range.first, m.groups[1]!!.range.last + 1)) }
            }
            // «huevo suelto 130»: el precio es de una pieza (no se compara con el cartón de 30).
            ?: SUELTO.find(texto)?.let { m -> Cantidad(1.0, UnidadBase.UNIDAD, 1.0, "u", arviko.motor.modelo.Tramo(m.range.first, m.range.last + 1)) }
        if (cantidad == null) avisos += "sin cantidad declarada"
        cantidad?.nota?.let { avisos += it }
        if (analisis.precio != null && cantidad == null) avisos += "sin precio por unidad: falta la cantidad"
        // «Malta guajira caja 6000»: el único precio es el de la caja entera (no se mezcla con el de una).
        val precioDeUna = analisis.precio?.let { p -> mayor.none { Cantidades.solapa(it, p.tramo) } } == true
        val sinLote = if (precioDeUna) mayor.asReversed().fold(texto) { t, x -> t.replaceRange(x.inicio, x.fin, " ") } else texto
        if (analisis.precio != null && cantidad == null && BULTO.containsMatchIn(sinLote) && !EN_SU_CAJA.containsMatchIn(texto))
            avisos += AVISO_POR_CAJA

        val disponibilidad = if (propia.disponibilidad == Disponibilidad.NO_DECLARADA) disponibilidadGlobal else propia.disponibilidad
        val vigencia = vigenciaDe(texto, fechaPublicacion)
        val detectado = arviko.motor.reglas.DetectorMedicamentos.analizar(texto, publicacion)
        // Un producto del léxico de la categoría «medicamentos» siempre lo es.
        val medicamento = if (producto?.categoria == "medicamentos") detectado.copy(
            esMedicamento = true,
            controlado = detectado.controlado || arviko.motor.reglas.DetectorMedicamentos.esControlado(producto.base),
        ) else detectado
        if (medicamento.esMedicamento) avisos += arviko.motor.reglas.DetectorMedicamentos.AVISO
        if (medicamento.controlado) avisos += arviko.motor.reglas.DetectorMedicamentos.AVISO_CONTROLADO

        return Oferta(
            producto = nombre,
            categoria = producto?.categoria ?: if (medicamento.esMedicamento) "medicamentos" else "otros",
            precio = analisis.precio,
            cantidad = cantidad,
            disponibilidad = disponibilidad,
            productoReconocido = producto != null,
            avisos = avisos.distinct(),
            textoSegmento = texto,
            productoBase = producto?.base ?: nombre,
            variante = modelo ?: producto?.variante,
            descripcion = descripcion,
            esCombo = producto?.esCombo == true,
            vigenteHasta = vigencia?.fecha,
            fechaAmbigua = vigencia?.ambigua == true,
            esMedicamento = medicamento.esMedicamento,
            medicamentoControlado = medicamento.controlado,
            tipo = tipoDe(texto, tipoPublicacion),
        )
    }

    /**
     * La misma oferta con la vigencia calculada para otra fecha de publicación: las
     * republicaciones de un texto comparten el análisis y solo cambia «hasta mañana».
     */
    fun conVigencia(o: Oferta, fecha: java.time.LocalDate?): Oferta {
        if (o.categoria == "divisas") return o
        val v = vigenciaDe(o.textoSegmento, fecha)
        val ambigua = v?.ambigua == true
        return if (v?.fecha == o.vigenteHasta && ambigua == o.fechaAmbigua) o else o.copy(vigenteHasta = v?.fecha, fechaAmbigua = ambigua)
    }

    /** «hasta el 5/12», «válido hasta mañana»: solo cuenta la fecha que sigue a «hasta». */
    private fun vigenciaDe(texto: String, referencia: java.time.LocalDate?): FechaDetectada? {
        if (referencia == null) return null
        for (m in HASTA.findAll(texto)) {
            val tramo = texto.substring(m.range.first, minOf(texto.length, m.range.first + 30))
            Fechas.buscar(tramo, referencia).firstOrNull { it.fecha != null }?.let { return it }
        }
        return null
    }

    /**
     * «500 cup la libra», «a 500 la libra», «500 cup/lb», «120 cup por libra», «90 cup c/u»:
     * el precio ya es por unidad, así que la cantidad es 1 de esa unidad.
     */
    private fun precioPorUnidad(texto: String, tramoPrecio: arviko.motor.modelo.Tramo): Cantidad? {
        val resto = texto.substring(tramoPrecio.fin)
        PRECIO_CADA_UNO.find(resto)?.let { m ->
            val t = arviko.motor.modelo.Tramo(tramoPrecio.fin + m.range.first, tramoPrecio.fin + m.range.last + 1)
            return Cantidad(1.0, UnidadBase.UNIDAD, 1.0, "u", t)
        }
        val m = PRECIO_POR_UNIDAD.find(resto) ?: return null
        val unidad = m.groupValues[1]
        val (factor, base) = Cantidades.UNIDADES[unidad] ?: return null
        val t = arviko.motor.modelo.Tramo(tramoPrecio.fin + m.range.first, tramoPrecio.fin + m.range.last + 1)
        return Cantidad(factor, base, 1.0, unidad, t)
    }

    /** «Muslos de pollo por libra $1000», «jamón x libra 1500»: la unidad va antes del precio. */
    private fun porUnidadAntesDelPrecio(texto: String, tramoPrecio: arviko.motor.modelo.Tramo): Cantidad? {
        val m = POR_UNIDAD_ANTES.findAll(texto.substring(0, tramoPrecio.inicio)).lastOrNull() ?: return null
        val unidad = m.groupValues[1].lowercase()
        val (factor, base) = Cantidades.UNIDADES[unidad] ?: return null
        return Cantidad(factor, base, 1.0, unidad, arviko.motor.modelo.Tramo(m.range.first, m.range.last + 1))
    }

    /** «traen 4 muslos», «trae 25 en (800)»: número de piezas del paquete. */
    private fun piezasTrae(texto: String): Cantidad? {
        val m = TRAE_PIEZAS.find(texto) ?: return null
        val n = m.groupValues[1].toDouble()
        if (n <= 0.0) return null
        val g = m.groups[1]!!.range
        return Cantidad(n, UnidadBase.UNIDAD, n, "u", arviko.motor.modelo.Tramo(g.first, g.last + 1))
    }

    /** «x 30» / «x30» que no va detrás de otra cantidad y no lleva moneda ni unidad. */
    private fun piezasTrasX(texto: String): Cantidad? {
        val m = POR_PIEZAS.find(texto) ?: return null
        val antes = texto.substring(0, m.range.first).trimEnd()
        // «5 lb x 2500»: tras una cantidad, «x N» es el precio.
        if (antes.isEmpty() || antes.last().isDigit() || antes.substringAfterLast(' ') in Cantidades.UNIDADES) return null
        val n = m.groupValues[1].toDouble()
        if (n <= 0.0) return null
        return Cantidad(n, UnidadBase.UNIDAD, n, "x", arviko.motor.modelo.Tramo(m.range.first, m.range.last + 1))
    }

    /** Pregunta corta sin ningún número que pueda ser precio. */
    private fun esPregunta(original: String, t: String): Boolean {
        if (t.length > 160 || CIFRAS.containsMatchIn(t)) return false
        if (INICIO_PREGUNTA.containsMatchIn(t)) return true
        // «¿Tienen aceite?»: una sola línea que acaba en «?» y no dice que vende.
        return original.trim().endsWith("?") && t.lines().size <= 2 && !TIPO_VENTA.containsMatchIn(t)
    }

    private fun esPropagandaEnIngles(t: String): Boolean {
        val tokens = Texto.tokens(t)
        if (tokens.size < 6) return false
        return tokens.count { it in INGLES } * 3 >= tokens.size
    }

    private fun nombreProvisional(texto: String): String =
        Texto.tokens(texto).filter {
            it !in RELLENO && it !in Cantidades.UNIDADES && it !in ESPECIFICACIONES && it.none(Char::isDigit) && it.length > 1
        }.take(3).joinToString(" ")

    companion object {
        private val CIFRAS = Regex("\\d{2}")
        private val INICIO_PREGUNTA = Regex("^\\W*(?:hola\\w*\\s+)?(?:precios? de|precious|a como|a cuanto|cuanto (?:cuesta|vale|esta|sale|cobran)|" +
            "les? queda|les? quedan|alguien (?:que )?(?:tiene|tenga|venda|vende|sabe)|quien (?:tiene|tenga|vende|venda)|" +
            "donde (?:hay|venden|puedo|consigo)|hay alguien|tienen\\b|tendran\\b)")
        private val INGLES = setOf("the", "is", "to", "here", "it", "get", "in", "below", "click", "tap", "link", "for", "you",
            "your", "this", "now", "today", "watch", "open", "access", "claim", "grab", "hit", "has", "out", "up", "all", "while",
            "quickly", "seconds", "without", "limits", "binge", "exposed", "posted", "uploaded", "unlocked", "arrived")
        private val TIPO_COMPRA = Regex("(?:^|\\n|[.!]\\s)\\s*(?:compro|compramos|busco|buscamos|necesito|necesitamos|se compra|se busca|compraria)\\b|^\\W*compro")
        private val TIPO_VENTA = Regex("\\b(?:vendo|vendemos|se vende|se venden|venta|ofertas?|oferton|disponibles?)\\b")
        private val LINEA_SERVICIO = Regex("^\\s*(?:servicio a |con |hago |hacemos |se hacen? )?(?:domicilios?|envios?|mensajeria|delivery|entregas?)\\b")
        /** Palabras de servicio que no nombran un producto («domicilio gratis por 50»). */
        private val NO_SON_PRODUCTO = setOf("domicilio", "domicilios", "envio", "envios", "mensajeria", "transferencia",
            "transferencias", "contacto", "llamar", "whatsapp", "pago", "billete", "billetes", "acepto", "aceptamos",
            // Direcciones: «Calle 5 #123 entre 2 y 4».
            "calle", "entre", "avenida", "esquina", "reparto", "edificio", "apto", "apartamento", "municipio", "km")
        private const val MONEDA_OPCIONAL = "(?:\\s*(?:cup|mn|pesos?|usd|dolares?|divisas?|mlc|eur|euros?|\\$|€))?"
        private val PRECIO_POR_UNIDAD = Regex(
            "^$MONEDA_OPCIONAL\\s*(?:/|la|el|por|cada)\\s*(kg|kilo|libra|lb|litro|lt|l|unidad|u|docena)(?![\\p{L}\\d])"
        )
        private val HASTA = Regex("\\bhasta\\b")
        /** Aviso de una oferta cuyo precio es el de una caja o un bulto sin decir cuántas trae. */
        const val AVISO_POR_CAJA = "precio por caja o bulto"
        private val BULTO = Regex("\\b(?:caja|cajas|jaba|jabas|fardo|fardos|paca|pacas|bulto|bultos)\\b")
        private val EN_SU_CAJA = Regex("\\b(?:en|con) su caja\\b")
        private val SUELTO = Regex("\\b(?:suelt[oa]s?|la unidad|por unidad|cada uno|cada una)\\b")
        private val POR_UNIDAD_ANTES = Regex("(?<![\\p{L}])(?:por|x|la|el|cada)\\s+(kg|kilo|libra|lb|litro)(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
        private val TRAE_PIEZAS = Regex(
            "(?<![\\p{L}])tra(?:e|en)\\s+(\\d{1,3})(?![\\d.,])" +
                "(?!\\s*(?:cup|mn|pesos?|usd|dolares?|mlc|\\$|${Cantidades.UNIDADES.keys.joinToString("|") { Regex.escape(it) }})(?![\\p{L}\\d]))",
            RegexOption.IGNORE_CASE,
        )
        private val POR_PIEZAS = Regex(
            "(?<![\\p{L}\\d])x\\s*(\\d{1,3})(?![\\d.,])(?!\\s*(?:k|mil)(?![\\p{L}]))" +
                "(?!\\s*(?:cup|mn|pesos?|usd|dolares?|divisas?|mlc|eur|euros?|\\$|€)(?![\\p{L}]))" +
                "(?!\\s*(?:${Cantidades.UNIDADES.keys.joinToString("|") { Regex.escape(it) }})(?![\\p{L}\\d]))"
        )
        private val PRECIO_CADA_UNO = Regex("^$MONEDA_OPCIONAL\\s*(?:c/u|cada una?|la unidad|por unidad|xu|x u)(?![\\p{L}])")
        private val LINEA_AJENA = Regex("^\\W*(?:(?:formas? de |metodos? de )?pagos?\\b|se acepta|aceptamos|acepto|horarios?\\b|abiert[oa]s?\\b|contact|interesad|escrib|" +
            "llam(?:ar|a|e|en)\\b|whatsapp|direccion|ubicacion|ubicad|mas info|para mas|informacion|porque\\b|si asi\\b|todo lo que|lo que\\b)")
        private val FRASE = setOf("tu", "tus", "tuyo", "nuestro", "nuestra", "nuestros", "nuestras", "somos", "necesitas", "encontraras",
            "ofrecemos", "visitanos", "siguenos", "gracias", "esperamos", "contamos", "contactanos", "escribenos", "llamanos")
        /** Empiezan una línea de la ficha del artículo anterior («color gris», «poco uso», «14 pies»). */
        private val DE_FICHA = setOf("color", "colores", "marca", "modelo", "estado", "garantia", "capacidad", "medida", "medidas", "talla", "tallas",
            "poco", "poca", "uso", "usado", "usada", "usados", "usadas", "buen", "buena", "buenas", "buenos", "excelente", "excelentes", "perfecto", "perfecta",
            "perfectas", "como", "sin", "todo", "todos", "toda", "todas", "original", "originales", "nuevas", "funciona", "funcionan", "funcionando",
            "trabaja", "trabajando", "pies", "detalles", "completo", "completa", "sellado", "sellada", "agotado", "agotada", "agotados", "agotadas",
            "vendido", "vendida", "reservado", "reservada", "disponibilidad", "tenemos", "tambien", "blanco", "blanca",
            "negro", "negra", "gris", "rojo", "roja", "azul", "verde", "plateado", "plateada", "importado", "importada", "ahorrador", "ahorradora", "automatica",
            "semiautomatica", "inverter", "listo", "lista", "calidad", "muy", "bien", "solo", "incluye", "tipo")
        /** En un anuncio corto sin precios, lo que empieza así es otro artículo y no la ficha del anterior. */
        private val ARTICULO_APARTE = Regex("^\\W*(?:(?:vendo|se vende|tambien|un|una|y)\\s+)*(?:combo de|(?:juego|kit|set) de (?:teclado|mouse)|mouse|teclado (?:\\S+ )?y mouse)\\b")
        private val DE_REGALO = Regex("\\b(?:regalo|regalad[oa]s?|inclui\\w*|gratis)\\b")
        private val ESPECIFICACIONES = setOf("gb", "tb", "mb", "mah", "w", "v", "hp", "mp", "pulgadas", "pulg", "btu",
            "ma", "tonelada", "toneladas", "cm", "mm", "mts", "metros", "amp", "amperes", "ram", "ssd").minus(setOf("ram", "ssd"))

        /** Lo que se vende es esto, no el producto que nombra después («base para neveras»). 0.20. */
        internal val ACCESORIOS = setOf("base", "bases", "soporte", "soportes", "funda", "fundas", "forro", "forros", "cover", "covers",
            "protector", "protectores", "mica", "micas", "estuche", "estuches", "dispensador", "dispensadores", "hervidor", "hervidores",
            "organizador", "organizadores", "repuesto", "repuestos", "molde", "moldes", "porta")
        /** Piezas y aparatos que nombran detrás el producto al que sirven («goma de moto», «tanque de agua»). */
        internal val PIEZAS = setOf("goma", "gomas", "motor", "motores", "llanta", "llantas", "correa", "correas", "filtro", "filtros",
            "bomba", "bombas", "compresor", "compresores", "pieza", "piezas", "tapa", "tapas", "puerta", "puertas", "manguera", "mangueras",
            "tanque", "tanques", "bateria", "baterias", "pantalla", "pantallas", "display", "displays", "carcasa", "carcasas", "casco", "cascos",
            "cadena", "cadenas", "espejo", "espejos", "asiento", "asientos", "rueda", "ruedas", "cartucho", "cartuchos", "tarjeta", "tarjetas",
            "control", "controles", "mando", "mandos", "maquina", "maquinas", "molino", "molinos", "amortiguador", "amortiguadores",
            "carburador", "carburadores", "mueble", "muebles", "ram", "disco", "discos", "teclado", "teclados",
            "conector", "conectores", "terminal", "terminales", "clip", "clips", "mesa", "mesas", "termostato", "termostatos")
        private val CONECTORES = setOf("de", "del", "para")
        /** Palabras de un precio por cantidad («3 usd cada uno por mayor»), que no nombran un artículo. */
        private val GENERICAS = setOf("cada", "uno", "una", "par", "mayor", "desde", "partir", "docena", "paquete", "caja", "minimo", "menos", "mas", "solo", "cualquiera")
        private val FICHA_MEMORIA = Regex("\\bmemorias?\\s+(?:de\\s+)?\\d")
        private val SEPARADOR_PRESENTACION = Regex("(?:,|\\s(?:y|o|e|/)\\s)")
        private val INICIO_SEPARADOR = Regex("^\\s*(?:,|/|y\\s|o\\s|e\\s)\\s*")
        private val PEDIDO_MINIMO_ANTES = Regex("(?:a partir de|desde|minimo(?: de)?|mas de)\\s*$")
        private val PEDIDO_MINIMO_DESPUES = Regex("^\\s*(?:en adelante|o mas)\\b")
        private val PIEZAS_DE = Regex("\\bde\\s+(\\d{1,2})\\s+([a-zñ]{4,})")
        private val UNIDAD_AL_INICIO = Regex("^\\W*(?:una\\s+|la\\s+)?(libra|kilo|lb|kg|litro)\\s+de\\b")

        /** Palabras que convierten el producto siguiente en accesorio del anterior. */
        private val ACOMPANANTES = setOf("con", "incluye", "incluido", "mas", "trae")

        private val FINAL_CONJUNCION = Regex("[\\s,]+(?:y|e|o)\\s*$")

        val RELLENO = setOf(
            "vendo", "venta", "se", "vende", "oferta", "ofertas", "oferton", "barato", "buen", "precio", "precios",
            "disponible", "disponibles", "hay", "tengo", "tiene", "quedan", "ultimas", "ultima", "nuevo", "nueva",
            "nuevos", "interesados", "escribir", "privado", "pv", "mp", "dm", "al", "por", "para", "con", "de", "del",
            "la", "el", "los", "las", "un", "una", "y", "en", "info", "informacion", "whatsapp", "telegram", "grupo",
            "cup", "usd", "mlc", "mn", "a", "x", "$",
        )
    }
}
