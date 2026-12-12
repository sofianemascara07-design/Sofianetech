package dz.autopro.cockpitstudio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

enum class TargetLang(val code: String, val label: String, val apiName: String) {
    FR("fr", "Français (FR)", "Français"),
    EN("en", "Anglais (EN)", "English"),
    AR("ar", "Arabe (AR)", "Arabe")
}

enum class DictTier(val weight: Int) {
    GENERAL(1),
    COCKPIT(2),
    APP_SPECIFIC(3)
}

class DictionaryRepository {

    private data class DictEntry(
        val zh: String,
        val value: String,
        val exact: Boolean,
        val tier: DictTier,
        val src: String = ""
    )

    private sealed class Segment {
        data class Protected(val text: String) : Segment()
        data class Plain(val text: String) : Segment()
        data class Translated(val text: String) : Segment()
    }

    private val frEntries = ConcurrentHashMap<String, DictEntry>(2560)
    private val enEntries = ConcurrentHashMap<String, DictEntry>(768)
    private val arEntries = ConcurrentHashMap<String, DictEntry>(768)

    private val learnedFr = ConcurrentHashMap<String, String>()
    private val learnedEn = ConcurrentHashMap<String, String>()
    private val learnedAr = ConcurrentHashMap<String, String>()

    private val versionCounter = AtomicLong(0L)

    @Volatile
    private var cachedIndexVersion = -1L

    @Volatile
    private var cachedNonExactByLang: Map<TargetLang, Map<Char, List<DictEntry>>> = emptyMap()

    private val indexLock = Any()
    private var learnedCacheFile: File? = null

    val totalEntries: Int
        get() = maxOf(frEntries.size, enEntries.size, arEntries.size)

    fun loadFromAndroidAssets(context: Context) {
        val loadedFusionne = runCatching {
            context.assets.open("dicts/dict_fusionne.json").use { loadFusionneJson(it) }
        }.getOrDefault(0)

        if (loadedFusionne == 0) {
            runCatching {
                context.assets.open("dicts/dictionnaire_menus.json").use { loadMasterJson(it) }
            }
            runCatching {
                context.assets.open("dicts/coolrayGlossary.json").use { loadCoolrayJson(it) }
            }
            runCatching {
                context.assets.open("dicts/mycar_cockpit_extra.json").use { loadExtraJson(it, DictTier.COCKPIT) }
            }
            runCatching {
                context.assets.open("dicts/adb_settings_dict.json").use { loadExtraJson(it, DictTier.APP_SPECIFIC) }
            }
        }

        val userDir = File(context.filesDir, "dicts").apply { mkdirs() }
        val localDictFile = File(userDir, "dict_local.json")
        learnedCacheFile = localDictFile
        if (localDictFile.exists()) {
            runCatching {
                localDictFile.inputStream().use { loadLearnedJson(it) }
            }
        }
        val legacyLearnedFile = File(userDir, "cloud_learned_dict.json")
        if (legacyLearnedFile.exists()) {
            runCatching {
                legacyLearnedFile.inputStream().use { loadLearnedJson(it) }
            }
        }
        val customFile = File(userDir, "custom_user_dict.json")
        if (customFile.exists()) {
            runCatching {
                customFile.inputStream().use { loadFlexibleJson(it, TargetLang.FR, DictTier.APP_SPECIFIC) }
            }
        }
    }

    fun attachLocalMemoryFile(file: File, loadExisting: Boolean = true) {
        learnedCacheFile = file
        if (loadExisting && file.isFile && file.length() > 0L) {
            runCatching {
                file.inputStream().use { loadLearnedJson(it) }
            }
        }
    }

    fun getLocalMemoryFile(): File? = learnedCacheFile

    fun localMemoryEntryCount(): Int {
        return LinkedHashSet<String>().apply {
            addAll(learnedFr.keys)
            addAll(learnedEn.keys)
            addAll(learnedAr.keys)
        }.size
    }

    fun hasPartialCoverage(text: String): Boolean {
        if (text.length < 3) return false
        for (k in frEntries.keys) {
            if (k.length >= 3 && text.contains(k)) return true
        }
        for (k in enEntries.keys) {
            if (k.length >= 3 && text.contains(k)) return true
        }
        for (k in arEntries.keys) {
            if (k.length >= 3 && text.contains(k)) return true
        }
        return false
    }

    fun loadFusionneJson(stream: InputStream): Int {
        val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
        if (raw.isEmpty()) return 0
        val entries: JSONArray = if (raw.startsWith("[")) {
            JSONArray(raw)
        } else {
            JSONObject(raw).optJSONArray("entrees") ?: return 0
        }

        var count = 0
        for (i in 0 until entries.length()) {
            val obj = entries.optJSONObject(i) ?: continue
            val zh = obj.optString("zh").ifBlank { obj.optString("chinois") }.trim()
            if (zh.isEmpty()) continue
            val fr = obj.optString("fr").ifBlank { obj.optString("francais") }.trim()
            val en = obj.optString("en").ifBlank { obj.optString("english") }.trim()
            val ar = obj.optString("ar").ifBlank { obj.optString("arabe") }.trim()
            val src = obj.optString("src").trim()
            val exact = obj.optBoolean("exact", false)
            val tier = parseTier(obj.optString("tier"), src, defaultTier = DictTier.GENERAL)

            var addedAny = false
            if (fr.isNotEmpty() && putEntry(TargetLang.FR, zh, fr, exact, tier, src, verifyParity = true, overwriteSameTier = false)) {
                addedAny = true
            }
            if (en.isNotEmpty() && putEntry(TargetLang.EN, zh, en, exact, tier, src, verifyParity = true, overwriteSameTier = false)) {
                addedAny = true
            }
            if (ar.isNotEmpty() && putEntry(TargetLang.AR, zh, ar, exact, tier, src, verifyParity = true, overwriteSameTier = false)) {
                addedAny = true
            }
            if (addedAny) count++
        }
        return count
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
            val exact = obj.optBoolean("exact", false)
            if (fr.isNotEmpty()) putEntry(TargetLang.FR, zh, fr, exact, DictTier.COCKPIT, "coolrayGlossary.json", verifyParity = false, overwriteSameTier = true)
            if (en.isNotEmpty()) putEntry(TargetLang.EN, zh, en, exact, DictTier.COCKPIT, "coolrayGlossary.json", verifyParity = false, overwriteSameTier = true)
            if (ar.isNotEmpty()) putEntry(TargetLang.AR, zh, ar, exact, DictTier.COCKPIT, "coolrayGlossary.json", verifyParity = false, overwriteSameTier = true)
        }
    }

    fun loadMasterJson(stream: InputStream) {
        val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val root = JSONObject(raw)
        val entries = root.optJSONArray("entrees") ?: return
        for (i in 0 until entries.length()) {
            val obj = entries.optJSONObject(i) ?: continue
            val zh = obj.optString("zh").trim()
            if (zh.isEmpty()) continue
            val fr = obj.optString("fr").trim()
            val en = obj.optString("en").trim()
            val ar = obj.optString("ar").trim()
            val src = obj.optString("src").trim()
            val exact = obj.optBoolean("exact", false)
            val tier = parseTier(obj.optString("tier"), src, defaultTier = DictTier.GENERAL)
            if (fr.isNotEmpty()) putEntry(TargetLang.FR, zh, fr, exact, tier, src, verifyParity = false, overwriteSameTier = false)
            if (en.isNotEmpty()) putEntry(TargetLang.EN, zh, en, exact, tier, src, verifyParity = false, overwriteSameTier = false)
            if (ar.isNotEmpty()) putEntry(TargetLang.AR, zh, ar, exact, tier, src, verifyParity = false, overwriteSameTier = false)
        }
    }

    fun loadExtraJson(stream: InputStream, tier: DictTier = DictTier.COCKPIT): Int {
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
            val src = obj.optString("src").trim()
            val exact = obj.optBoolean("exact", false)
            val entryTier = parseTier(obj.optString("tier"), src, defaultTier = tier)
            if (fr.isNotEmpty() && putEntry(TargetLang.FR, zh, fr, exact, entryTier, src, verifyParity = false, overwriteSameTier = true)) added++
            if (en.isNotEmpty() && putEntry(TargetLang.EN, zh, en, exact, entryTier, src, verifyParity = false, overwriteSameTier = true)) added++
            if (ar.isNotEmpty() && putEntry(TargetLang.AR, zh, ar, exact, entryTier, src, verifyParity = false, overwriteSameTier = true)) added++
        }
        return added
    }

    fun loadFlexibleJson(
        stream: InputStream,
        targetLangIfFlat: TargetLang = TargetLang.FR,
        tier: DictTier = DictTier.APP_SPECIFIC
    ): Int {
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
                val src = obj.optString("src").trim()
                val exact = obj.optBoolean("exact", false)
                val entryTier = parseTier(obj.optString("tier"), src, defaultTier = tier)
                var entryAdded = false
                if (fr.isNotEmpty() && putEntry(TargetLang.FR, zh, fr, exact, entryTier, src, verifyParity = true, overwriteSameTier = true)) {
                    entryAdded = true
                }
                if (en.isNotEmpty() && putEntry(TargetLang.EN, zh, en, exact, entryTier, src, verifyParity = true, overwriteSameTier = true)) {
                    entryAdded = true
                }
                if (ar.isNotEmpty() && putEntry(TargetLang.AR, zh, ar, exact, entryTier, src, verifyParity = true, overwriteSameTier = true)) {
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
                val zh = obj.optString("zh").ifBlank { obj.optString("chinois") }.trim()
                if (zh.isEmpty()) continue
                val fr = obj.optString("fr").ifBlank { obj.optString("francais") }.trim()
                val en = obj.optString("en").ifBlank { obj.optString("english") }.trim()
                val ar = obj.optString("ar").ifBlank { obj.optString("arabe") }.trim()
                val src = obj.optString("src").trim()
                val exact = obj.optBoolean("exact", false)
                val entryTier = parseTier(obj.optString("tier"), src, defaultTier = tier)
                var entryAdded = false
                if (fr.isNotEmpty() && putEntry(TargetLang.FR, zh, fr, exact, entryTier, src, verifyParity = true, overwriteSameTier = true)) {
                    entryAdded = true
                }
                if (en.isNotEmpty() && putEntry(TargetLang.EN, zh, en, exact, entryTier, src, verifyParity = true, overwriteSameTier = true)) {
                    entryAdded = true
                }
                if (ar.isNotEmpty() && putEntry(TargetLang.AR, zh, ar, exact, entryTier, src, verifyParity = true, overwriteSameTier = true)) {
                    entryAdded = true
                }
                if (entryAdded) count++
            }
            return count
        }

        val keys = root.keys()
        while (keys.hasNext()) {
            val zh = keys.next().trim()
            val dst = root.optString(zh, "").trim()
            if (zh.isEmpty() || dst.isEmpty() || RegexParityGuard.containsCjk(dst)) continue
            if (putEntry(targetLangIfFlat, zh, dst, exact = false, tier = tier, src = "flat_json", verifyParity = true, overwriteSameTier = true)) {
                count++
            }
        }
        return count
    }

    private fun loadLearnedJson(stream: InputStream) {
        val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }.trim()
        if (raw.isEmpty()) return
        val arr: JSONArray = when {
            raw.startsWith("[") -> JSONArray(raw)
            raw.startsWith("{") -> JSONObject(raw).optJSONArray("entrees") ?: return
            else -> return
        }
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val zh = obj.optString("zh").ifBlank { obj.optString("chinois") }.trim()
            if (zh.isEmpty()) continue
            val fr = obj.optString("fr").ifBlank { obj.optString("francais") }.trim()
            val en = obj.optString("en").ifBlank { obj.optString("english") }.trim()
            val ar = obj.optString("ar").ifBlank { obj.optString("arabe") }.trim()
            val exact = obj.optBoolean("exact", zh.length <= 3)
            if (fr.isNotEmpty() && putEntry(TargetLang.FR, zh, fr, exact, DictTier.APP_SPECIFIC, "dict_local", verifyParity = true, overwriteSameTier = true)) {
                learnedFr[zh] = fr
            }
            if (en.isNotEmpty() && putEntry(TargetLang.EN, zh, en, exact, DictTier.APP_SPECIFIC, "dict_local", verifyParity = true, overwriteSameTier = true)) {
                learnedEn[zh] = en
            }
            if (ar.isNotEmpty() && putEntry(TargetLang.AR, zh, ar, exact, DictTier.APP_SPECIFIC, "dict_local", verifyParity = true, overwriteSameTier = true)) {
                learnedAr[zh] = ar
            }
        }
    }

    fun putCloudTranslation(source: String, lang: TargetLang, translated: String): Boolean {
        val src = source.trim()
        val dst = translated.trim()
        if (src.isEmpty() || dst.isEmpty()) return false
        if (RegexParityGuard.containsCjk(dst)) return false
        val sanitized = RegexParityGuard.sanitizeTranslation(dst)
        if (!RegexParityGuard.verifyParity(src, sanitized).first) return false
        if (!putEntry(lang, src, sanitized, exact = src.length <= 3, tier = DictTier.APP_SPECIFIC, src = "cloud", verifyParity = true, overwriteSameTier = true)) {
            return false
        }
        when (lang) {
            TargetLang.FR -> learnedFr[src] = sanitized
            TargetLang.EN -> learnedEn[src] = sanitized
            TargetLang.AR -> learnedAr[src] = sanitized
        }
        return true
    }

    fun flushLearnedCache(): Int {
        val file = learnedCacheFile ?: return 0
        val allKeys = LinkedHashSet<String>().apply {
            addAll(learnedFr.keys)
            addAll(learnedEn.keys)
            addAll(learnedAr.keys)
        }.sorted()
        if (allKeys.isEmpty()) return 0
        val arr = JSONArray()
        for (zh in allKeys) {
            arr.put(JSONObject().apply {
                put("zh", zh)
                put("fr", learnedFr[zh] ?: "")
                put("en", learnedEn[zh] ?: "")
                put("ar", learnedAr[zh] ?: "")
                put("exact", zh.length <= 3)
                put("src", "dict_local.json")
            })
        }
        val root = JSONObject().apply {
            put("nom", "Mémoire locale AutoPro Studio")
            put("nombre", allKeys.size)
            put("entrees", arr)
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(root.toString(2), Charsets.UTF_8)
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            file.writeText(root.toString(2), Charsets.UTF_8)
            tmp.delete()
        }
        return allKeys.size
    }

    fun saveCustomDictionaryJson(context: Context, rawJson: String): Int {
        val count = loadFlexibleJson(rawJson.byteInputStream(Charsets.UTF_8), TargetLang.FR, DictTier.APP_SPECIFIC)
        if (count > 0) {
            val userDir = File(context.filesDir, "dicts").apply { mkdirs() }
            val customFile = File(userDir, "custom_user_dict.json")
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
                            if (o.has("exact")) put("exact", o.optBoolean("exact"))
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

        // 1. Correspondance exacte sur la chaîne entière (obligatoire si exact == true)
        val exactMatch = lookupEntry(core, lang)
        if (exactMatch != null) {
            val candidate = "$leading${RegexParityGuard.sanitizeTranslation(exactMatch.value)}$trailing"
            return if (!RegexParityGuard.containsCjk(candidate) && RegexParityGuard.verifyParity(source, candidate).first) {
                candidate
            } else {
                null
            }
        }

        // 1b. Motifs avec ponctuation périphérique (uniquement pour les entrées non-exactes)
        val punctMatch = lookupWithPunctuationNonExact(core, lang)
        if (punctMatch != null) {
            val candidate = "$leading${RegexParityGuard.sanitizeTranslation(punctMatch)}$trailing"
            if (!RegexParityGuard.containsCjk(candidate) && RegexParityGuard.verifyParity(source, candidate).first) {
                return candidate
            }
        }

        // 1c. Motifs numériques d'assistant ("第 2 步" -> "Étape 2")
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

        // 2. Remplacement par plus long motif d'abord hors balises et variables (%1$s, {0}, <...>)
        if (core.length <= 240) {
            val replaced = replaceNonExactLongestFirst(core, lang)
            if (replaced != null && !RegexParityGuard.containsCjk(replaced)) {
                val candidate = "$leading${RegexParityGuard.sanitizeTranslation(replaced)}$trailing"
                if (RegexParityGuard.verifyParity(source, candidate).first) return candidate
            }
        }

        return null
    }

    private fun mapFor(lang: TargetLang): ConcurrentHashMap<String, DictEntry> = when (lang) {
        TargetLang.FR -> frEntries
        TargetLang.EN -> enEntries
        TargetLang.AR -> arEntries
    }

    private fun parseTier(rawTier: String, src: String, defaultTier: DictTier): DictTier {
        val normTier = rawTier.trim().lowercase()
        when (normTier) {
            "app", "app_specific", "local", "custom" -> return DictTier.APP_SPECIFIC
            "cockpit" -> return DictTier.COCKPIT
            "general" -> return DictTier.GENERAL
        }
        val lowerSrc = src.lowercase()
        return when {
            lowerSrc.isEmpty() -> defaultTier
            lowerSrc.contains("adb_settings") || lowerSrc.contains("custom") ||
                lowerSrc.contains("dict_local") || lowerSrc.contains("cloud") ||
                lowerSrc.startsWith("app_") -> DictTier.APP_SPECIFIC
            lowerSrc.contains("mycar") || lowerSrc.contains("coolray") ||
                lowerSrc.contains("cockpit") -> DictTier.COCKPIT
            lowerSrc.contains("dictionnaire_menus") || lowerSrc.contains("general") -> DictTier.GENERAL
            else -> defaultTier
        }
    }

    private fun putEntry(
        lang: TargetLang,
        zh: String,
        value: String,
        exact: Boolean,
        tier: DictTier,
        src: String,
        verifyParity: Boolean,
        overwriteSameTier: Boolean
    ): Boolean {
        if (zh.isEmpty() || value.isEmpty() || RegexParityGuard.containsCjk(value)) return false
        if (verifyParity && !RegexParityGuard.verifyParity(zh, RegexParityGuard.sanitizeTranslation(value)).first) {
            return false
        }
        val effectiveExact = exact || zh.trim().length <= 1
        val map = mapFor(lang)
        val old = map[zh]
        if (old != null) {
            if (tier.weight < old.tier.weight) return false
            if (tier.weight == old.tier.weight && !overwriteSameTier) return false
        }
        map[zh] = DictEntry(zh = zh, value = value, exact = effectiveExact, tier = tier, src = src)
        versionCounter.incrementAndGet()
        return true
    }

    private fun lookupEntry(core: String, lang: TargetLang): DictEntry? {
        return when (lang) {
            TargetLang.FR -> frEntries[core]
            TargetLang.EN -> enEntries[core] ?: frEntries[core]
            TargetLang.AR -> arEntries[core] ?: frEntries[core]
        }
    }

    private fun lookupWithPunctuationNonExact(core: String, lang: TargetLang): String? {
        val strippedColon = core.trimEnd(':', '：', ' ', '\t')
        if (strippedColon != core && strippedColon.isNotEmpty()) {
            val inner = lookupEntry(strippedColon, lang)
            if (inner != null && !inner.exact) {
                val suffix = if (core.endsWith("：") || core.endsWith(":")) " :" else ""
                return "${inner.value}$suffix"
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
                val inner = lookupEntry(innerSrc, lang)
                if (inner != null && !inner.exact) {
                    return "${dstPair.first}${inner.value}${dstPair.second}"
                }
            }
        }
        return null
    }

    private fun getNonExactByFirstChar(lang: TargetLang): Map<Char, List<DictEntry>> {
        val currentVersion = versionCounter.get()
        if (cachedIndexVersion == currentVersion) {
            cachedNonExactByLang[lang]?.let { return it }
        }
        synchronized(indexLock) {
            val latest = versionCounter.get()
            if (cachedIndexVersion != latest) {
                val rebuilt = HashMap<TargetLang, Map<Char, List<DictEntry>>>(3)
                for (targetLang in TargetLang.values()) {
                    val effectiveEntries = buildEffectiveNonExactMap(targetLang)
                    val grouped = HashMap<Char, MutableList<DictEntry>>()
                    for (entry in effectiveEntries.values) {
                        if (entry.exact || entry.zh.length < 2 || !RegexParityGuard.containsCjk(entry.zh[0].toString())) continue
                        grouped.getOrPut(entry.zh[0]) { ArrayList() }.add(entry)
                    }
                    for (list in grouped.values) {
                        list.sortWith(compareByDescending<DictEntry> { it.zh.length }.thenByDescending { it.tier.weight })
                    }
                    rebuilt[targetLang] = grouped
                }
                cachedNonExactByLang = rebuilt
                cachedIndexVersion = latest
            }
            return cachedNonExactByLang[lang] ?: emptyMap()
        }
    }

    private fun buildEffectiveNonExactMap(lang: TargetLang): Map<String, DictEntry> {
        if (lang == TargetLang.FR) return frEntries
        val combined = HashMap<String, DictEntry>(frEntries.size + 64)
        for ((k, v) in frEntries) {
            combined[k] = v
        }
        val specific = mapFor(lang)
        for ((k, v) in specific) {
            val prev = combined[k]
            if (prev == null || v.tier.weight >= prev.tier.weight) {
                combined[k] = v
            }
        }
        return combined
    }

    private fun replaceNonExactLongestFirst(core: String, lang: TargetLang): String? {
        val byFirstChar = getNonExactByFirstChar(lang)
        if (byFirstChar.isEmpty()) return null

        val tokens = RegexParityGuard.splitProtectedTokens(core)
        val resolvedSegments = ArrayList<Segment>(tokens.size * 2)
        var anyMatched = false

        for ((isProtected, rawText) in tokens) {
            if (isProtected) {
                resolvedSegments.add(Segment.Protected(rawText))
            } else if (rawText.isNotEmpty()) {
                val pieces = replacePlainLongestFirst(rawText, byFirstChar)
                if (pieces.any { it is Segment.Translated }) {
                    anyMatched = true
                }
                resolvedSegments.addAll(pieces)
            }
        }

        if (!anyMatched) return null

        // Normaliser la ponctuation CJK uniquement sur les segments non protégés et non déjà traduits
        val normalizedSegments = resolvedSegments.map { seg ->
            when (seg) {
                is Segment.Plain -> Segment.Plain(normalizeCjkPunctuation(seg.text))
                else -> seg
            }
        }

        val out = StringBuilder(core.length * 2)
        var prevSeg: Segment? = null
        for (seg in normalizedSegments) {
            val chunk = when (seg) {
                is Segment.Protected -> seg.text
                is Segment.Plain -> seg.text
                is Segment.Translated -> seg.text
            }
            if (chunk.isEmpty()) continue
            if (shouldInsertSpace(prevSeg, seg, out, chunk)) {
                out.append(' ')
            }
            out.append(chunk)
            prevSeg = seg
        }

        return out.toString().trim()
    }

    private fun replacePlainLongestFirst(
        text: String,
        byFirstChar: Map<Char, List<DictEntry>>
    ): List<Segment> {
        if (text.isEmpty()) return emptyList()

        var bestStart = -1
        var bestEntry: DictEntry? = null
        var bestLen = 0

        for (i in text.indices) {
            val bucket = byFirstChar[text[i]] ?: continue
            for (entry in bucket) {
                val len = entry.zh.length
                if (len <= bestLen) break
                if (i + len <= text.length && text.startsWith(entry.zh, i)) {
                    bestStart = i
                    bestEntry = entry
                    bestLen = len
                    break
                }
            }
        }

        if (bestEntry == null || bestStart < 0) {
            return listOf(Segment.Plain(text))
        }

        val result = ArrayList<Segment>(3)
        if (bestStart > 0) {
            result.addAll(replacePlainLongestFirst(text.substring(0, bestStart), byFirstChar))
        }
        result.add(Segment.Translated(bestEntry.value))
        val after = bestStart + bestLen
        if (after < text.length) {
            result.addAll(replacePlainLongestFirst(text.substring(after), byFirstChar))
        }
        return result
    }

    private fun shouldInsertSpace(
        prevSeg: Segment?,
        currSeg: Segment,
        out: StringBuilder,
        currChunk: String
    ): Boolean {
        if (prevSeg == null || out.isEmpty()) return false
        val involvesTranslation = prevSeg is Segment.Translated || currSeg is Segment.Translated
        if (!involvesTranslation) return false

        val lastChar = out.last()
        val firstChar = currChunk.first()
        if (lastChar.isWhitespace() || firstChar.isWhitespace()) return false
        if (lastChar in charArrayOf('(', '[', '«', '>', '/', '-', '’', '\'')) return false
        if (firstChar in charArrayOf(':', ';', ',', '.', '!', '?', ')', ']', '»', '<', '/', '-')) return false
        if (prevSeg is Segment.Protected && prevSeg.text.startsWith("<") && prevSeg.text.endsWith(">")) {
            return false
        }
        if (currSeg is Segment.Protected && currSeg.text.startsWith("<") && currSeg.text.endsWith(">")) {
            return false
        }
        return true
    }

    private fun normalizeCjkPunctuation(text: String): String {
        return text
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
    }
}
