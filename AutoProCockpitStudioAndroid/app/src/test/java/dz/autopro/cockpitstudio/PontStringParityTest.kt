package dz.autopro.cockpitstudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class PontStringParityTest {

    private val formatTokenRegex = Regex("""%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z%]""")

    private fun findResDir(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("app/src/main/res"),
            File("AutoProCockpitStudioAndroid/app/src/main/res")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Android res directory not found from ${File(".").absolutePath}")
    }

    private fun extractFormatTokens(text: String, key: String, fileLabel: String): List<String> {
        val tokens = mutableListOf<String>()
        var cursor = 0
        while (cursor < text.length) {
            val pctIdx = text.indexOf('%', cursor)
            if (pctIdx < 0) break
            val match = formatTokenRegex.matchAt(text, pctIdx)
                ?: throw AssertionError("Invalid or unescaped '%' in $fileLabel [$key]: $text")
            tokens.add(match.value)
            cursor = match.range.last + 1
        }
        return tokens
    }

    private fun parsePontStrings(xmlFile: File): Map<String, List<String>> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
        doc.documentElement.normalize()
        val result = linkedMapOf<String, List<String>>()

        val stringNodes = doc.getElementsByTagName("string")
        for (i in 0 until stringNodes.length) {
            val el = stringNodes.item(i) as Element
            val name = el.getAttribute("name")
            val text = el.textContent ?: ""
            assertFalse(
                "Unescaped ASCII apostrophe in ${xmlFile.path} [$name]: $text",
                Regex("""(?<!\\)'""").containsMatchIn(text)
            )
            result["string:$name"] = extractFormatTokens(text, name, xmlFile.path)
        }

        val pluralNodes = doc.getElementsByTagName("plurals")
        for (i in 0 until pluralNodes.length) {
            val pluralEl = pluralNodes.item(i) as Element
            val pluralName = pluralEl.getAttribute("name")
            val items = pluralEl.getElementsByTagName("item")
            for (j in 0 until items.length) {
                val itemEl = items.item(j) as Element
                val qty = itemEl.getAttribute("quantity")
                val text = itemEl.textContent ?: ""
                val key = "plurals:$pluralName[$qty]"
                assertFalse(
                    "Unescaped ASCII apostrophe in ${xmlFile.path} [$key]: $text",
                    Regex("""(?<!\\)'""").containsMatchIn(text)
                )
                result[key] = extractFormatTokens(text, key, xmlFile.path)
            }
        }
        return result
    }

    @Test
    fun pontStringsMaintainFormatPlaceholderParityAcrossLocales() {
        val resDir = findResDir()
        val baseFile = File(resDir, "values/strings_pont.xml")
        val frFile = File(resDir, "values-fr/strings_pont.xml")

        assertTrue("Default values/strings_pont.xml must exist", baseFile.isFile)
        assertTrue("French values-fr/strings_pont.xml must exist", frFile.isFile)

        val baseEntries = parsePontStrings(baseFile)
        assertTrue("Expected pont_ resources in values/strings_pont.xml", baseEntries.size >= 150)

        // Spot-check critical multi-placeholder and percent-escaped keys
        assertEquals(listOf("%1\$d", "%%"), baseEntries["string:pont_prep_battery"])
        assertEquals(listOf("%1\$d", "%2\$d"), baseEntries["string:pont_step_counter"])
        assertEquals(listOf("%1\$s", "%2\$s"), baseEntries["string:pont_install_fail_generic"])
        assertEquals(listOf("%1\$d", "%2\$d"), baseEntries["string:pont_install_summary"])
        assertEquals(listOf("%1\$d"), baseEntries["plurals:pont_selected_count[one]"])
        assertEquals(listOf("%1\$d"), baseEntries["plurals:pont_selected_count[other]"])

        val localeFiles = resDir.listFiles { file ->
            file.isDirectory && file.name.startsWith("values-")
        }?.mapNotNull { dir ->
            File(dir, "strings_pont.xml").takeIf { it.isFile }
        }.orEmpty()

        assertTrue("At least values-fr/strings_pont.xml must be present", localeFiles.isNotEmpty())

        for (localeFile in localeFiles) {
            val localized = parsePontStrings(localeFile)
            assertEquals(
                "Key set mismatch between values/strings_pont.xml and ${localeFile.path}",
                baseEntries.keys,
                localized.keys
            )
            for ((key, expectedTokens) in baseEntries) {
                assertEquals(
                    "Placeholder parity mismatch for $key in ${localeFile.path}",
                    expectedTokens,
                    localized[key]
                )
            }
        }
    }
}
