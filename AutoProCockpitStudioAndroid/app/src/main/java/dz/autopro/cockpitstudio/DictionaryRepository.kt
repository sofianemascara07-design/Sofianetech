package dz.autopro.cockpitstudio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

enum class TargetLang(val code: String, val label: String, val apiName: String) {
    FR("fr", "Français (FR)", "Français"),
    EN("en", "Anglais (EN)", "English"),
    AR("ar", "Arabe (AR)", "Arabe")
}

class DictionaryRepository {

    private val frMap = ConcurrentHashMap<String, String>(2048)
    private val enMap = ConcurrentHashMap<String, String>(512)
    private val arMap = ConcurrentHashMap<String, String>(512)
    private val cjkRunRegex = Regex("""[\u4E00-\u9FFF\u3400-\u4DBF]+""")

    val totalEntries: Int
        get() = frMap.size

    fun loadFromAndroidAssets(context: Context) {
        context.assets.open("dicts/dictionnaire_menus.json").use { loadMasterJson(it) }
        context.assets.open("dicts/coolrayGlossary.json").use { loadCoolrayJson(it) }
        runCatching {
            context.assets.open("dicts/mycar_cockpit_extra.json").use { loadExtraJson(it) }
        }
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

    fun loadExtraJson(stream: InputStream) {
        val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val zh = obj.optString("zh").trim()
            if (zh.isEmpty()) continue
            val fr = obj.optString("fr").trim()
            val en = obj.optString("en").trim()
            val ar = obj.optString("ar").trim()
            if (fr.isNotEmpty()) frMap[zh] = fr
            if (en.isNotEmpty()) enMap[zh] = en
            if (ar.isNotEmpty()) arMap[zh] = ar
        }
    }

    fun putCloudTranslation(source: String, lang: TargetLang, translated: String) {
        val src = source.trim()
        val dst = translated.trim()
        if (src.isEmpty() || dst.isEmpty()) return
        when (lang) {
            TargetLang.FR -> frMap[src] = dst
            TargetLang.EN -> enMap[src] = dst
            TargetLang.AR -> arMap[src] = dst
        }
    }

    fun translate(source: String, lang: TargetLang): String? {
        if (RegexParityGuard.shouldSkip(source)) return null

        val leading = source.takeWhile { it.isWhitespace() }
        val trailing = source.takeLastWhile { it.isWhitespace() }
        val core = source.trim()

        // 1. Exact lookup (or stripping trailing colon/whitespace)
        val directMatch = lookupWithPunctuation(core, lang)
        if (directMatch != null) {
            val candidate = "$leading${RegexParityGuard.sanitizeTranslation(directMatch)}$trailing"
            if (RegexParityGuard.verifyParity(source, candidate).first) return candidate
        }

        // 1b. Motifs numériques d'assistant ("第 2 步" -> "Étape 2")
        val diStep = Regex("""^第\s*(\d+)\s*步$""").matchEntire(core)
        if (diStep != null) {
            val n = diStep.groupValues[1]
            val stepText = when (lang) {
                TargetLang.FR -> "Étape $n"
                TargetLang.EN -> "Step $n"
                TargetLang.AR -> "الخطوة $n"
            }
            val candidate = "$leading${RegexParityGuard.sanitizeTranslation(stepText)}$trailing"
            if (RegexParityGuard.verifyParity(source, candidate).first) return candidate
        }

        // 2. Replace embedded CJK runs when ALL CJK segments match known dictionary entries
        // e.g. "步骤 1 / 6" -> "Étape 1 / 6", "步骤 %1$d / %2$d" -> "Étape %1$d / %2$d"
        if (core.length <= 64) {
            val replaced = replaceCompleteCjkRuns(core, lang)
            if (replaced != null && !RegexParityGuard.containsCjk(replaced)) {
                val candidate = "$leading${RegexParityGuard.sanitizeTranslation(replaced)}$trailing"
                if (RegexParityGuard.verifyParity(source, candidate).first) return candidate
            }
        }

        return null
    }

    private fun lookupWithPunctuation(core: String, lang: TargetLang): String? {
        lookupCore(core, lang)?.let { return it }

        val strippedColon = core.trimEnd(':', '：', ' ', '\t')
        if (strippedColon != core) {
            lookupCore(strippedColon, lang)?.let { inner ->
                val suffix = if (core.endsWith("：") || core.endsWith(":")) " :" else ""
                return "$inner$suffix"
            }
        }

        val brackets = listOf(
            "（" to "）" to ("(" to ")"),
            "(" to ")" to ("(" to ")"),
            "【" to "】" to ("[" to "]"),
            "[" to "]" to ("[" to "]")
        )
        for ((srcPair, dstPair) in brackets) {
            if (core.startsWith(srcPair.first) && core.endsWith(srcPair.second) && core.length > 2) {
                val innerSrc = core.substring(srcPair.first.length, core.length - srcPair.second.length).trim()
                val innerTr = lookupCore(innerSrc, lang)
                if (innerTr != null) {
                    return "${dstPair.first}$innerTr${dstPair.second}"
                }
            }
        }

        return null
    }

    private fun replaceCompleteCjkRuns(core: String, lang: TargetLang): String? {
        var matchedAny = false
        val out = StringBuilder(core.length * 2)
        var lastEnd = 0
        for (match in cjkRunRegex.findAll(core)) {
            out.append(core, lastEnd, match.range.first)
            val run = match.value
            val tr = lookupCore(run, lang) ?: return null
            if (out.isNotEmpty() && !out.last().isWhitespace()) {
                out.append(' ')
            }
            out.append(tr)
            val nextIdx = match.range.last + 1
            if (nextIdx < core.length && !core[nextIdx].isWhitespace() && core[nextIdx] != ':' && core[nextIdx] != '：') {
                out.append(' ')
            }
            matchedAny = true
            lastEnd = nextIdx
        }
        if (!matchedAny) return null
        out.append(core, lastEnd, core.length)
        return out.toString()
            .replace("：", ":")
            .replace("（", "(")
            .replace("）", ")")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    private fun lookupCore(core: String, lang: TargetLang): String? {
        return when (lang) {
            TargetLang.FR -> frMap[core]
            TargetLang.EN -> enMap[core] ?: frMap[core]
            TargetLang.AR -> arMap[core] ?: frMap[core]
        }
    }
}
