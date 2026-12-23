package arviko.datos

import arviko.motor.busqueda.InterpreteConsulta
import kotlin.test.Test
import kotlin.test.assertEquals

class ResaltadorTest {
    private val i = InterpreteConsulta()
    private val r = Resaltador()
    private fun marcado(busqueda: String, texto: String) = r.tramos(texto, i.interpretar(busqueda)).map { texto.substring(it) }

    @Test fun `todas las apariciones, con tildes, mayusculas y plural`() {
        assertEquals(listOf("arroz", "ARROZ", "Arroz"), marcado("arroz", "Vendo arroz blanco\nARROZ importado 5 kg 3000 cup\nfrijoles con Arroz"))
        assertEquals(listOf("Azúcar", "azucar"), marcado("azucar", "Azúcar 1 kg 700\ntambién azucar prieta"))
        assertEquals(listOf("Colchón", "colchones"), marcado("colchón", "Colchón de 2 plazas\nhay más colchones"))
        assertEquals(listOf("brocha", "brochas"), marcado("brochas", "brocha fina\nbrochas 1 pulg"))
    }

    @Test fun `las variantes con las que se encontro`() {
        assertEquals(listOf("mouse"), marcado("mause", "cable usb\nmouse inalambrico"))
        assertEquals(listOf("pendrive", "memoria usb"), marcado("memoria usb", "pendrive 32gb 9 usd\nmemoria usb 64gb\nmicro sd 32gb"))
        assertEquals(listOf("arros"), marcado("arroz", "arros 5 kg 3000"))
        assertEquals(listOf("nevera"), marcado("refrigerador", "nevera lg 300 usd"))
    }

    @Test fun `dos palabras y modelos`() {
        assertEquals(listOf("bateria", "moto"), marcado("batería de moto", "vendo bateria de moto 60 usd\npago de contado"))
        assertEquals(listOf("cargador", "iphone"), marcado("cargador iphone", "cargador original para iphone 20 usd"))
        assertEquals(listOf("iphone 13", "iphone"), marcado("iphone 13", "iphone 13 pro 350 usd\niphone 12 en 13 mil"))
        assertEquals(listOf("leche", "sin lactosa"), marcado("leche sin lactosa", "leche sin lactosa 900\npan sin sal"))
    }

    @Test fun `ni trozos, ni filtros, ni lo excluido`() {
        assertEquals(emptyList(), marcado("té", "teclado usb\narroz te lo llevo\ntelefono"))
        assertEquals(emptyList(), marcado("pc", "adaptador interno pci"))
        assertEquals(listOf("arroz"), marcado("arroz hasta 3000 cup sin frijoles", "arroz de 3000 cup con domicilio hasta frijoles"))
        assertEquals(listOf("usb"), marcado("usb", "extension con puerto usb y c"))
    }

    @Test fun `sin coincidencias o sin texto no se señala nada`() {
        assertEquals(emptyList(), marcado("lavadora", "arroz 5 kg"))
        assertEquals(emptyList(), marcado("arroz", ""))
    }
}
