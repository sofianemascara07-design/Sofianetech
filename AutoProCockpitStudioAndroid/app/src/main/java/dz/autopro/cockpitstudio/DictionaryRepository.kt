package dz.autopro.cockpitstudio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

enum class TargetLang(val code: String, val label: String, val apiName: String) {
    FR("fr", "Français (FR)", "Français"),
    EN("en", "Anglais (EN)", "English"),
    AR("ar", "Arabe (AR)", "Arabe")
}

class DictionaryRepository {

    private val frMap = ConcurrentHashMap<String, String>(2560)
    private val enMap = ConcurrentHashMap<String, String>(768)
    private val arMap = ConcurrentHashMap<String, String>(768)
    private val learnedFr = ConcurrentHashMap<String, String>()
    private val learnedEn = ConcurrentHashMap<String, String>()
    private val learnedAr = ConcurrentHashMap<String, String>()
    private val cjkRunRegex = Regex("""[\u4E00-\u9FFF\u3400-\u4DBF]+""")

    private var learnedCacheFile: File? = null

    val totalEntries: Int
        get() = maxOf(frMap.size, enMap.size, arMap.size)

    fun loadFromAndroidAssets(context: Context) {
        context.assets.open("dicts/dictionnaire_menus.json").use { loadMasterJson(it) }
        context.assets.open("dicts/coolrayGlossary.json").use { loadCoolrayJson(it) }
        runCatching {
            context.assets.open("dicts/mycar_cockpit_extra.json").use { loadExtraJson(it) }
        }
        runCatching {
            context.assets.open("dicts/adb_settings_dict.json").use { loadExtraJson(it) }
        }

        val userDir = File(context.filesDir, "dicts").apply { mkdirs() }
        val learnedFile = File(userDir, "cloud_learned_dict.json")
        learnedCacheFile = learnedFile
        if (learnedFile.exists()) {
            runCatching {
                learnedFile.inputStream().use { loadLearnedJson(it) }
            }
        }
        val customFile = File(userDir, "custom_user_dict.json")
        if (customFile.exists()) {
            runCatching {
                customFile.inputStream().use { loadFlexibleJson(it) }
            }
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

    fun loadExtraJson(stream: InputStream): Int {
        val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val arr = JSONArray(raw)
        var added = 0
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val zh = obj.optString("zh").trim()
            if (zh.isEmpty()) continue
            val fr = obj.optString("fr").trim()
            val en = obj.optString("en").trim()
            val ar = obj.optString("ar").trim()
            if (fr.isNotEmpty()) { frMap[zh] = fr; added++ }
            if (en.isNotEmpty()) { enMap[zh] = en; added++ }
            if (ar.isNotEmpty()) { arMap[zh] = ar; added++ }
        }
        return added
    }

    fun loadFlexibleJson(stream: InputStream, targetLangIfFlat: TargetLang = TargetLang.FR): Int {
        val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
        if (raw.isEmpty()) return 0
        var count = 0
        if (raw.startsWith("[")) {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val zh = obj.optString("zh").ifBlank { obj.optString("chinois") }.trim()
                if (zh.isEmpty()) continue
                val fr = obj.optString("fr").ifBlank { obj.optString("francais") }.trim()
                val en = obj.optString("en").ifBlank { obj.optString("english") }.trim()
                val ar = obj.optString("ar").ifBlank { obj.optString("arabe") }.trim()
                var entryAdded = false
                if (fr.isNotEmpty() && RegexParityGuard.verifyParity(zh, RegexParityGuard.sanitizeTranslation(fr)).first) {
                    frMap[zh] = fr
                    entryAdded = true
                }
                if (en.isNotEmpty() && RegexParityGuard.verifyParity(zh, RegexParityGuard.sanitizeTranslation(en)).first) {
                    enMap[zh] = en
                    entryAdded = true
                }
                if (ar.isNotEmpty() && RegexParityGuard.verifyParity(zh, RegexParityGuard.sanitizeTranslation(ar)).first) {
                    arMap[zh] = ar
                    entryAdded = true
                }
                if (entryAdded) count++
            }
            return count
        }

        val root = JSONObject(raw)
        val entrees = root.optJSONArray("entrees")
        if (entrees != null) {
            for (i in 0 until entrees.length()) {
                val obj = entrees.optJSONObject(i) ?: continue
                val zh = obj.optString("zh").trim()
                val fr = obj.optString("fr").trim()
                if (zh.isNotEmpty() && fr.isNotEmpty() &&
                    RegexParityGuard.verifyParity(zh, RegexParityGuard.sanitizeTranslation(fr)).first
                ) {
                    frMap[zh] = fr
                    count++
                }
            }
            return count
        }

        val keys = root.keys()
        while (keys.hasNext()) {
            val zh = keys.next().trim()
            val dst = root.optString(zh, "").trim()
            if (zh.isEmpty() || dst.isEmpty() || RegexParityGuard.containsCjk(dst)) continue
            if (!RegexParityGuard.verifyParity(zh, RegexParityGuard.sanitizeTranslation(dst)).first) continue
            when (targetLangIfFlat) {
                TargetLang.FR -> frMap[zh] = dst
                TargetLang.EN -> enMap[zh] = dst
                TargetLang.AR -> arMap[zh] = dst
            }
            count++
        }
        return count
    }

    private fun loadLearnedJson(stream: InputStream) {
        val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
        if (!raw.startsWith("[")) return
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val zh = obj.optString("zh").trim()
            if (zh.isEmpty()) continue
            val fr = obj.optString("fr").trim()
            val en = obj.optString("en").trim()
            val ar = obj.optString("ar").trim()
            if (fr.isNotEmpty()) { frMap[zh] = fr; learnedFr[zh] = fr }
            if (en.isNotEmpty()) { enMap[zh] = en; learnedEn[zh] = en }
            if (ar.isNotEmpty()) { arMap[zh] = ar; learnedAr[zh] = ar }
        }
    }

    fun putCloudTranslation(source: String, lang: TargetLang, translated: String) {
        val src = source.trim()
        val dst = translated.trim()
        if (src.isEmpty() || dst.isEmpty()) return
        when (lang) {
            TargetLang.FR -> { frMap[src] = dst; learnedFr[src] = dst }
            TargetLang.EN -> { enMap[src] = dst; learnedEn[src] = dst }
            TargetLang.AR -> { arMap[src] = dst; learnedAr[src] = dst }
        }
    }

    fun flushLearnedCache(): Int {
        val file = learnedCacheFile ?: return 0
        val allKeys = LinkedHashSet<String>().apply {
            addAll(learnedFr.keys)
            addAll(learnedEn.keys)
            addAll(learnedAr.keys)
        }
        if (allKeys.isEmpty()) return 0
        val arr = JSONArray()
        for (zh in allKeys) {
            arr.put(JSONObject().apply {
                put("zh", zh)
                learnedFr[zh]?.let { put("fr", it) }
                learnedEn[zh]?.let { put("en", it) }
                learnedAr[zh]?.let { put("ar", it) }
            })
        }
        file.parentFile?.mkdirs()
        file.writeText(arr.toString(2), Charsets.UTF_8)
        return allKeys.size
    }

    fun saveCustomDictionaryJson(context: Context, rawJson: String): Int {
        val count = loadFlexibleJson(rawJson.byteInputStream(Charsets.UTF_8))
        if (count > 0) {
            val userDir = File(context.filesDir, "dicts").apply { mkdirs() }
            val customFile = File(userDir, "custom_user_dict.json")
            // Fusionner avec l'existant dans learned/custom
            val existing = HashMap<String, JSONObject>()
            if (customFile.exists()) {
                runCatching {
                    val prev = JSONArray(customFile.readText(Charsets.UTF_8))
                    for (i in 0 until prev.length()) {
                        val o = prev.optJSONObject(i) ?: continue
                        val k = o.optString("zh").trim()
                        if (k.isNotEmpty()) existing[k] = o
                    }
                }
            }
            runCatching {
                val parsed = JSONArray(rawJson.trim())
                for (i in 0 until parsed.length()) {
                    val o = parsed.optJSONObject(i) ?: continue
                    val k = o.optString("zh").ifBlank { o.optString("chinois") }.trim()
                    if (k.isNotEmpty()) {
                        existing[k] = JSONObject().apply {
                            put("zh", k)
                            val fr = o.optString("fr").ifBlank { o.optString("francais") }.trim()
                            val en = o.optString("en").ifBlank { o.optString("english") }.trim()
                            val ar = o.optString("ar").ifBlank { o.optString("arabe") }.trim()
                            if (fr.isNotEmpty()) put("fr", fr)
                            if (en.isNotEmpty()) put("en", en)
                            if (ar.isNotEmpty()) put("ar", ar)
                        }
                    }
                }
                val outArr = JSONArray()
                existing.values.forEach { outArr.put(it) }
                customFile.writeText(outArr.toString(2), Charsets.UTF_8)
            }
        }
        return count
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
        // e.g. "步骤 1 / 6" -> "Étape 1 / 6", "ADB 端口: %d" -> "ADB Port: %d"
        if (core.length <= 180) {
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
            val tr = lookupCore(run, lang) ?: decomposeCompoundCjkRun(run, lang) ?: return null
            if (out.isNotEmpty() && !out.last().isWhitespace()) {
                out.append(' ')
            }
            out.append(tr)
            val nextIdx = match.range.last + 1
            if (nextIdx < core.length && !core[nextIdx].isWhitespace() &&
                core[nextIdx] !in charArrayOf(':', '：', ',', '，', '。', '；', '!', '！', '?', '？', ')')
            ) {
                out.append(' ')
            }
            matchedAny = true
            lastEnd = nextIdx
        }
        if (!matchedAny) return null
        out.append(core, lastEnd, core.length)
        return out.toString()
            .replace("：", ": ")
            .replace("，", ", ")
            .replace("、", ", ")
            .replace("；", "; ")
            .replace("。", ".")
            .replace("！", "!")
            .replace("？", "?")
            .replace("（", "(")
            .replace("）", ")")
            .replace(Regex("""\s{2,}"""), " ")
            .trim()
    }

    private fun decomposeCompoundCjkRun(run: String, lang: TargetLang): String? {
        if (run.length !in 3..18) return null
        val n = run.length
        val dp = arrayOfNulls<List<String>>(n + 1)
        dp[0] = emptyList()
        for (i in 0 until n) {
            val prefix = dp[i] ?: continue
            // Priorité aux plus longs segments (>= 2 caractères)
            for (end in n downTo (i + 2)) {
                val sub = run.substring(i, end)
                val tr = lookupCore(sub, lang) ?: continue
                val candidate = prefix + tr
                val prev = dp[end]
                if (prev == null || candidate.size < prev.size) {
                    dp[end] = candidate
                }
            }
        }
        return dp[n]?.joinToString(" ")
    }

    private fun lookupCore(core: String, lang: TargetLang): String? {
        return when (lang) {
            TargetLang.FR -> frMap[core]
            TargetLang.EN -> enMap[core] ?: frMap[core]
            TargetLang.AR -> arMap[core] ?: frMap[core]
        }
    }
}
