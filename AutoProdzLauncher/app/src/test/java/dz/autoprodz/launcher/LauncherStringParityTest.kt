package dz.autoprodz.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class LauncherStringParityTest {

    private fun resolveResDir(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("app/src/main/res"),
            File("AutoProdzLauncher/app/src/main/res")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Impossible de localiser src/main/res depuis ${File(".").absolutePath}")
    }

    private fun loadStringMap(xmlFile: File): LinkedHashMap<String, String> {
        assertTrue("Fichier manquant : ${xmlFile.absolutePath}", xmlFile.isFile)
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
        val nodes = doc.getElementsByTagName("string")
        val map = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as Element
            val name = el.getAttribute("name")
            assertTrue("Nom de string vide dans ${xmlFile.name}", name.isNotBlank())
            assertFalse("Doublon '$name' dans ${xmlFile.name}", map.containsKey(name))
            map[name] = el.textContent ?: ""
        }
        return map
    }

    private fun extractPlaceholders(value: String): List<String> =
        Regex("%(?:\\d+\\u0024)?[sdfox]").findAll(value).map { it.value }.toList().sorted()

    @Test
    fun frArEnStringsHaveExactKeyAndPlaceholderParity() {
        val resDir = resolveResDir()
        val fr = loadStringMap(File(resDir, "values/strings.xml"))
        val ar = loadStringMap(File(resDir, "values-ar/strings.xml"))
        val en = loadStringMap(File(resDir, "values-en/strings.xml"))

        assertTrue("values/strings.xml doit contenir les clés attendues", fr.size >= 50)
        assertEquals("Parité des clés FR vs AR", fr.keys, ar.keys)
        assertEquals("Parité des clés FR vs EN", fr.keys, en.keys)

        fr.forEach { (key, frVal) ->
            val arVal = ar.getValue(key)
            val enVal = en.getValue(key)
            assertTrue("Valeur FR vide pour '$key'", frVal.isNotBlank())
            assertTrue("Valeur AR vide pour '$key'", arVal.isNotBlank())
            assertTrue("Valeur EN vide pour '$key'", enVal.isNotBlank())
            assertEquals("Placeholders FR vs AR pour '$key'", extractPlaceholders(frVal), extractPlaceholders(arVal))
            assertEquals("Placeholders FR vs EN pour '$key'", extractPlaceholders(frVal), extractPlaceholders(enVal))
        }
    }
}
