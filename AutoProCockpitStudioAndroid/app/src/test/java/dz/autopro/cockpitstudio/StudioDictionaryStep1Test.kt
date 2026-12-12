package dz.autopro.cockpitstudio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class StudioDictionaryStep1Test {

    @Test
    fun loadsDictFusionneJsonAndPreservesExactAndLegacyRules() {
        val dict = DictionaryRepository()
        val fusedFile = File("src/main/assets/dicts/dict_fusionne.json")
        assertTrue("dict_fusionne.json asset must exist", fusedFile.exists())

        val count = fusedFile.inputStream().use { dict.loadFusionneJson(it) }
        assertTrue("Expected >= 1700 entries in dict_fusionne.json, got $count", count >= 1700)
        assertEquals("Moyen", dict.translate("中", TargetLang.FR))
        assertEquals("Débogage USB", dict.translate("USB调试", TargetLang.FR))
        assertEquals("Surchauffe moteur", dict.translate("冷却液温度过高", TargetLang.FR))
    }

    @Test
    fun exactTrueEntryNeverCorruptsLongerWordsLikeZhongWen() {
        val dict = DictionaryRepository()
        val json = """
            {
              "nom": "Test Exact",
              "entrees": [
                {"zh": "中", "fr": "Moyen", "en": "Medium", "ar": "متوسط", "exact": true, "src": "dictionnaire_menus.json"},
                {"zh": "选择中文", "fr": "Choisir le chinois", "en": "Choose Chinese", "ar": "", "exact": false, "src": "mycar_cockpit_extra.json"}
              ]
            }
        """.trimIndent()
        dict.loadFusionneJson(json.byteInputStream(Charsets.UTF_8))

        // "中" exact:true s'applique uniquement sur "中" entier, jamais à l'intérieur de "中文"
        assertEquals("Moyen", dict.translate("中", TargetLang.FR))
        assertNull(dict.translate("中文", TargetLang.FR))
        assertNull(dict.translate("中：", TargetLang.FR))
        assertEquals("Choisir le chinois", dict.translate("选择中文", TargetLang.FR))
    }

    @Test
    fun appliesLongestPatternFirstWithoutTouchingVariablesOrTags() {
        val dict = DictionaryRepository()
        val json = """
            {
              "entrees": [
                {"zh": "无线", "fr": "Sans fil", "exact": false, "src": "dictionnaire_menus.json"},
                {"zh": "网络", "fr": "Réseau", "exact": false, "src": "dictionnaire_menus.json"},
                {"zh": "无线网络", "fr": "Wi-Fi", "exact": false, "src": "coolrayGlossary.json"},
                {"zh": "无线网络设置", "fr": "Paramètres Wi-Fi", "exact": false, "src": "adb_settings_dict.json"},
                {"zh": "请打开", "fr": "Ouvrir", "exact": false, "src": "mycar_cockpit_extra.json"}
              ]
            }
        """.trimIndent()
        dict.loadFusionneJson(json.byteInputStream(Charsets.UTF_8))

        assertEquals(
            "Ouvrir Paramètres Wi-Fi",
            dict.translate("请打开无线网络设置", TargetLang.FR)
        )
        assertEquals(
            "<b>Wi-Fi</b> %1${'$'}s {0}",
            dict.translate("<b>无线网络</b> %1${'$'}s {0}", TargetLang.FR)
        )
    }

    @Test
    fun respectsPriorityOrderAppSpecificThenCockpitThenGeneral() {
        val dict = DictionaryRepository()
        val json = """
            {
              "entrees": [
                {"zh": "连接模式", "fr": "Mode générique", "exact": false, "src": "dictionnaire_menus.json"},
                {"zh": "连接模式", "fr": "Mode cockpit", "exact": false, "src": "mycar_cockpit_extra.json"},
                {"zh": "连接模式", "fr": "Mode ADB app", "exact": false, "src": "adb_settings_dict.json"}
              ]
            }
        """.trimIndent()
        dict.loadFusionneJson(json.byteInputStream(Charsets.UTF_8))
        assertEquals("Mode ADB app", dict.translate("连接模式", TargetLang.FR))

        // Même si le dictionnaire général est rechargé après, il ne doit pas écraser cockpit/app
        val generalOverride = """[{"zh": "连接模式", "fr": "Écrasement général"}]"""
        dict.loadExtraJson(generalOverride.byteInputStream(Charsets.UTF_8), DictTier.GENERAL)
        assertEquals("Mode ADB app", dict.translate("连接模式", TargetLang.FR))
    }

    @Test
    fun rejectsIsolatedPercentSuchAsPercentOneDPercentDot() {
        assertTrue(RegexParityGuard.hasIsolatedPercent("%1${'$'}d %."))
        assertFalse(RegexParityGuard.hasIsolatedPercent("%1${'$'}d %%"))
        assertFalse(RegexParityGuard.hasIsolatedPercent("Batterie 50%"))

        assertFalse(RegexParityGuard.verifyParity("进度 %1${'$'}d", "%1${'$'}d %.").first)
        assertFalse(RegexParityGuard.verifyParity("进度 %1${'$'}d%", "%1${'$'}d %.").first)
        assertTrue(RegexParityGuard.verifyParity("进度 %1${'$'}d%%", "Progression %1${'$'}d%%").first)

        val dict = DictionaryRepository()
        val brokenJson = """
            {
              "entrees": [
                {"zh": "当前进度 %1${'$'}d", "fr": "%1${'$'}d %.", "exact": false, "src": "custom.json"}
              ]
            }
        """.trimIndent()
        val loaded = dict.loadFusionneJson(brokenJson.byteInputStream(Charsets.UTF_8))
        assertEquals(0, loaded)
        assertNull(dict.translate("当前进度 %1${'$'}d", TargetLang.FR))
    }
}
