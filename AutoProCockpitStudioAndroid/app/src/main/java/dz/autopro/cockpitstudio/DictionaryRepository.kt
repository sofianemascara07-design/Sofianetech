package dz.autopro.cockpitstudio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream

enum class TargetLang(val code: String, val label: String) {
    FR("fr", "Français (FR)"),
    EN("en", "Anglais (EN)"),
    AR("ar", "Arabe (AR)")
}

class DictionaryRepository {

    private val frMap = HashMap<String, String>(2048)
    private val enMap = HashMap<String, String>(256)
    private val arMap = HashMap<String, String>(256)

    val totalEntries: Int
        get() = frMap.size

    fun loadFromAndroidAssets(context: Context) {
        context.assets.open("dicts/coolrayGlossary.json").use { loadCoolrayJson(it) }
        context.assets.open("dicts/dictionnaire_menus.json").use { loadMasterJson(it) }
    }

    fun loadCoolrayJson(stream: InputStream) {
        val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val zh = obj.optString("chinois").trim()
            if (zh.isEmpty()) continue
            val fr = obj.optString("francais").trim()
            val en = obj.optString("english").trim()
            val ar = obj.optString("arabe").trim()
            if (fr.isNotEmpty()) frMap[zh] = fr
            if (en.isNotEmpty()) enMap[zh] = en
            if (ar.isNotEmpty()) arMap[zh] = ar
        }
    }

    fun loadMasterJson(stream: InputStream) {
        val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val root = JSONObject(raw)
        val entries = root.optJSONArray("entrees") ?: return
        for (i in 0 until entries.length()) {
            val obj = entries.optJSONObject(i) ?: continue
            val zh = obj.optString("zh").trim()
            val fr = obj.optString("fr").trim()
            if (zh.isNotEmpty() && fr.isNotEmpty() && !frMap.containsKey(zh)) {
                frMap[zh] = fr
            }
        }
    }

    fun translate(source: String, lang: TargetLang): String? {
        if (RegexParityGuard.shouldSkip(source)) return null

        val leading = source.takeWhile { it.isWhitespace() }
        val trailing = source.takeLastWhile { it.isWhitespace() }
        val core = source.trim()

        val rawMatch = lookupCore(core, lang) ?: run {
            val stripped = core.trimEnd(':', '：', ' ', '\t')
            if (stripped != core) {
                val inner = lookupCore(stripped, lang)
                if (inner != null) {
                    val suffix = if (core.endsWith("：") || core.endsWith(":")) " :" else ""
                    "$inner$suffix"
                } else null
            } else null
        } ?: return null

        val candidate = "$leading${RegexParityGuard.sanitizeTranslation(rawMatch)}$trailing"
        val (ok, _) = RegexParityGuard.verifyParity(source, candidate)
        return if (ok) candidate else null
    }

    private fun lookupCore(core: String, lang: TargetLang): String? {
        return when (lang) {
            TargetLang.FR -> frMap[core]
            TargetLang.EN -> enMap[core] ?: frMap[core]
            TargetLang.AR -> arMap[core] ?: frMap[core]
        }
    }
}
