package dz.autoprodz.launcher

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Locale

data class VoiceAction(
    val type: String,
    val params: Map<String, String> = emptyMap()
)

data class VoiceMatrixResult(
    val speechReply: String,
    val actions: List<VoiceAction>,
    val usedRemoteAi: Boolean = false
)

data class VoiceTaskItem(
    val id: String,
    val title: String,
    val done: Boolean
)

data class VoiceLangOption(
    val code: String,
    val label: String,
    val shortLabel: String
)

object VoiceMatrixEngine {

    private const val REMOTE_VOICE_URL = "https://autopro-suitebacken.onrender.com/api/ai/voice-command"

    /** Interface bilingue : Français et Arabe (avec support Darija DZ intégré). */
    val LANG_OPTIONS = listOf(
        VoiceLangOption("fr-FR", "🇫🇷 Français", "FR"),
        VoiceLangOption("ar-DZ", "🇩🇿 العربية / DZ", "AR")
    )

    val PRESET_NAMES = listOf(
        "Jarvis", "AutoPro", "Smartech", "Matrix DZ", "Yacine", "Karim", "Atlas", "Titan"
    )

    val SOCIAL_URLS = mapOf(
        "whatsapp" to ("WhatsApp" to "https://wa.me/"),
        "facebook" to ("Facebook" to "https://www.facebook.com/"),
        "instagram" to ("Instagram" to "https://www.instagram.com/"),
        "tiktok" to ("TikTok" to "https://www.tiktok.com/"),
        "youtube" to ("YouTube" to "https://www.youtube.com/"),
        "telegram" to ("Telegram" to "https://t.me/"),
        "messenger" to ("Messenger" to "https://www.messenger.com/"),
        "waze" to ("Waze" to "https://www.waze.com/live-map"),
        "maps" to ("Google Maps" to "https://maps.google.com/")
    )

    val APP_KEYWORD_MAP = mapOf(
        "whatsapp" to listOf("com.whatsapp", "whatsapp"),
        "facebook" to listOf("com.facebook.katana", "com.facebook.lite", "facebook"),
        "instagram" to listOf("com.instagram.android", "instagram"),
        "tiktok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill", "tiktok"),
        "youtube" to listOf("smarttube", "com.google.android.youtube", "newpipe", "youtube"),
        "telegram" to listOf("org.telegram.messenger", "telegram"),
        "messenger" to listOf("com.facebook.orca", "messenger"),
        "waze" to listOf("com.waze", "waze"),
        "maps" to listOf("com.google.android.apps.maps", "organicmaps", "osmand", "spotco.maps", "maps")
    )

    fun isArabic(voiceLang: String): Boolean = voiceLang.startsWith("ar", ignoreCase = true)

    fun containsArabicScript(text: String): Boolean = text.any { ch ->
        val code = ch.code
        code in 0x0600..0x06FF || code in 0x0750..0x077F || code in 0x08A0..0x08FF
    }

    fun getMatrixName(prefs: SharedPreferences): String =
        prefs.getString("autopro_matrix_name", "Jarvis")?.takeIf { it.isNotBlank() } ?: "Jarvis"

    fun saveMatrixName(prefs: SharedPreferences, name: String): String {
        val clean = name.trim().ifBlank { "Jarvis" }
        prefs.edit().putString("autopro_matrix_name", clean).apply()
        return clean
    }

    fun getVoiceLang(prefs: SharedPreferences): String {
        val saved = prefs.getString("autopro_voice_lang", "fr-FR") ?: "fr-FR"
        return if (saved.startsWith("ar", ignoreCase = true)) "ar-DZ" else "fr-FR"
    }

    fun saveVoiceLang(prefs: SharedPreferences, code: String) {
        val safe = if (code.startsWith("ar", ignoreCase = true)) "ar-DZ" else "fr-FR"
        prefs.edit().putString("autopro_voice_lang", safe).apply()
    }

    fun isSpeechEnabled(prefs: SharedPreferences): Boolean =
        prefs.getBoolean("autopro_voice_tts", true)

    fun setSpeechEnabled(prefs: SharedPreferences, enabled: Boolean) {
        prefs.edit().putBoolean("autopro_voice_tts", enabled).apply()
    }

    fun loadTasks(prefs: SharedPreferences): MutableList<VoiceTaskItem> {
        val list = mutableListOf<VoiceTaskItem>()
        val raw = prefs.getString("autopro_voice_tasks", null) ?: return list
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title", "").trim()
                if (title.isNotEmpty()) {
                    list.add(
                        VoiceTaskItem(
                            id = obj.optString("id", "$i"),
                            title = title,
                            done = obj.optBoolean("done", false)
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun saveTasks(prefs: SharedPreferences, tasks: List<VoiceTaskItem>) {
        val arr = JSONArray()
        tasks.take(20).forEach { t ->
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("title", t.title)
                    .put("done", t.done)
            )
        }
        prefs.edit().putString("autopro_voice_tasks", arr.toString()).apply()
    }

    fun stripWakePrefix(transcript: String, matrixName: String): Pair<Boolean, String> {
        val clean = transcript.trim()
        val escapedWake = Regex.escape(matrixName.trim().ifBlank { "jarvis" })
        val wakeRegex = Regex(
            "^(?:(?:dis|hey|ok|salut|salam|ya|يا|أهلا|مرحبا)\\s+)?(?:$escapedWake|jarvis|jervis|جارفيس|جيرفيس|جارفز)[,\\s:!-]*",
            RegexOption.IGNORE_CASE
        )
        val matched = wakeRegex.containsMatchIn(clean)
        val stripped = if (matched) clean.replaceFirst(wakeRegex, "").trim() else clean
        return matched to stripped
    }

    fun normalizeInput(text: String): String {
        val decomposed = Normalizer.normalize(text.trim().lowercase(Locale.getDefault()), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            // Normalisation arabe : tashkeel + variantes alef / ta marbuta / ya
            .replace(Regex("[\\u064B-\\u065F\\u0670\\u0640]"), "")
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ٱ', 'ا')
            .replace('ة', 'ه')
            .replace('ى', 'ي')
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun processCommandBlocking(
        transcript: String,
        matrixName: String,
        voiceLang: String,
        vehicleLabel: String
    ): VoiceMatrixResult {
        val clean = transcript.trim()
        val norm = normalizeInput(clean)
        val normName = normalizeInput(matrixName)

        // 0. Salutations / mot de réveil seul -> réponse instantanée (0 ms)
        if (norm.isEmpty() || norm == normName || norm in setOf(
                "jarvis", "jervis", "جارفيس", "جيرفيس", "ok", "oui", "allô", "allo",
                "salam", "salut", "bonjour", "bonsoir", "hey", "hello", "سلام", "اهلا", "مرحبا", "السلام عليكم"
            )
        ) {
            return VoiceMatrixResult(
                localized(voiceLang, "Oui, $matrixName vous écoute !", "نعم، $matrixName يسمعك!"),
                emptyList(),
                usedRemoteAi = false
            )
        }
        if (norm in setOf("merci", "شكرا", "بارك الله فيك", "يعطيك الصحه", "sahit", "صحيت")) {
            return VoiceMatrixResult(
                localized(voiceLang, "Avec plaisir !", "العفو، في خدمتك دائما!"),
                emptyList(),
                usedRemoteAi = false
            )
        }

        // 1. Toutes les commandes véhicule / climatisation / launcher -> instantané hors-ligne (< 1 ms)
        val localCockpit = parseLauncherCockpitCommand(clean, matrixName, voiceLang)
            ?: parseLauncherCockpitCommand(norm, matrixName, voiceLang)
        if (localCockpit != null) {
            return localCockpit
        }

        // 2. Toutes les actions hors-ligne (appels, apps, réseaux, navigation, tâches, portes, coffre, vitres) -> instantané (< 1 ms)
        val offlineParsed = parseOfflineMultilingual(clean, matrixName, voiceLang)
        if (offlineParsed.actions.isNotEmpty()) {
            return offlineParsed
        }
        val offlineNorm = parseOfflineMultilingual(norm, matrixName, voiceLang)
        if (offlineNorm.actions.isNotEmpty()) {
            return offlineNorm
        }

        // 3. Requête libre sans action locale -> timeout court (max ~2s) pour ne jamais bloquer le cockpit
        try {
            val remote = queryRemoteVoiceApi(clean, matrixName, voiceLang, vehicleLabel)
            if (remote != null) {
                return remote
            }
        } catch (_: Exception) {
        }

        return offlineParsed
    }

    private fun queryRemoteVoiceApi(
        transcript: String,
        matrixName: String,
        voiceLang: String,
        vehicleLabel: String
    ): VoiceMatrixResult? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(REMOTE_VOICE_URL)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 900
                readTimeout = 1200
                doInput = true
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
            }

            val payload = JSONObject()
                .put("transcript", transcript)
                .put("matrixName", matrixName)
                .put("voiceLang", voiceLang)
                .put("vehicle", JSONObject().put("brand", "AutoPro").put("model", vehicleLabel))

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            if (code !in 200..299) return null

            val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use {
                it.readText()
            }
            val json = JSONObject(body)
            if (!json.optBoolean("success", false)) return null

            val actions = mutableListOf<VoiceAction>()
            val arr = json.optJSONArray("actions")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val actObj = arr.optJSONObject(i) ?: continue
                    val type = actObj.optString("type", "").trim()
                    if (type.isEmpty()) continue
                    val pMap = mutableMapOf<String, String>()
                    val pObj = actObj.optJSONObject("params")
                    if (pObj != null) {
                        val keys = pObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            pMap[k] = pObj.opt(k)?.toString() ?: ""
                        }
                    }
                    if (type == "open_social" && pMap["query"].isNullOrBlank()) {
                        val appKey = (pMap["app"] ?: "").lowercase(Locale.US)
                        if (appKey == "youtube" || appKey == "maps" || appKey == "waze") {
                            val q = extractSocialQuery(transcript, appKey)
                            if (q.isNotEmpty()) pMap["query"] = q
                        }
                    }
                    actions.add(VoiceAction(type, pMap))
                }
            }

            val suggestedTab = json.optString("suggestedTab", "").trim()
            if (suggestedTab.isNotEmpty() && actions.none { it.type == "switch_tab" }) {
                actions.add(VoiceAction("switch_tab", mapOf("tab" to suggestedTab)))
            }

            val fallbackReply = localized(
                voiceLang,
                "Ordre exécuté par $matrixName.",
                "تم تنفيذ الأمر بواسطة $matrixName."
            )
            val reply = json.optString("speechReply", "").trim().ifEmpty { fallbackReply }

            VoiceMatrixResult(reply, actions, usedRemoteAi = true)
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseLauncherCockpitCommand(
        transcript: String,
        matrixName: String,
        voiceLang: String
    ): VoiceMatrixResult? {
        val lower = transcript.trim().lowercase(Locale.getDefault())
        val actions = mutableListOf<VoiceAction>()
        val replies = mutableListOf<String>()

        // =========================================================================
        // A. CLIMATISATION COMPLÈTE (DIRECTION D'AIR, DÉGIVRAGE, VENTILATION, TEMP, A/C, AUTO, RECY)
        // =========================================================================
        val wantsFeet = lower.containsAny(
            "pied", "pieds", "rejli", "rejlin", "rejliya",
            "رجل", "رجلي", "رجليا", "القدم", "قدمين", "القدمين", "أسفل", "تحت", "feet", "floor"
        )
        val wantsFace = lower.containsAny(
            "visage", "figure", "wajh", "wejhi", "wjah",
            "وجه", "الوجه", "وجهي", "وش", "وشي", "face"
        )
        val wantsWindshield = lower.containsAny(
            "pare-brise", "parebrise", "pare brise", "parbrise", "par brise", "barabriz", "parabriz",
            "dégivrag", "degivrag", "désembuag", "desembuag", "buée", "buee", "defrost",
            "بارابريز", "باربريز", "البابريز", "زجاج أمامي", "الزجاج الأمامي", "زجاج امامي", "الزجاج الامامي",
            "ازالة الضباب", "إزالة الضباب", "ضباب", "مزيل الضباب", "windshield"
        )
        val wantsFan = lower.containsAny(
            "ventilat", "soufflerie", "souffleur", "ventilo", "fonctil", "fontil", "vantila", "marwaha",
            "مروحة", "المروحة", "فونتيلاسيون", "الفونتيلاسيون", "فونتيل", "تهوية", "fan"
        )
        val wantsAirOnOffWord = lower.containsAny("air", "souffle", "فليو", "هواء", "الهواء", "يضرب", "وجه الهواء")

        if (wantsWindshield) {
            actions.add(VoiceAction("climate_airflow", mapOf("dir" to "windshield")))
            replies.add(
                localized(
                    voiceLang,
                    "Dégivrage activé, air dirigé vers le pare-brise.",
                    "تم توجيه الهواء نحو الزجاج الأمامي."
                )
            )
        } else if (wantsFace && wantsFeet) {
            actions.add(VoiceAction("climate_airflow", mapOf("dir" to "face_feet")))
            replies.add(
                localized(
                    voiceLang,
                    "Air dirigé vers le visage et les pieds.",
                    "تم توجيه الهواء نحو الوجه والقدمين."
                )
            )
        } else if (wantsFeet) {
            actions.add(VoiceAction("climate_airflow", mapOf("dir" to "feet")))
            replies.add(
                localized(
                    voiceLang,
                    "Climatisation activée, air dirigé vers les pieds.",
                    "تم تشغيل المكيف وتوجيه الهواء نحو القدمين."
                )
            )
        } else if (wantsFace) {
            actions.add(VoiceAction("climate_airflow", mapOf("dir" to "face")))
            replies.add(
                localized(
                    voiceLang,
                    "Air dirigé vers le visage.",
                    "تم تغيير اتجاه الهواء نحو الوجه."
                )
            )
        }

        // Ventilation : minimum / maximum / niveau précis / augmenter / diminuer
        if (wantsFan) {
            val isMin = lower.containsAny("min", "minimum", "bas", "doux", "faible", "مينيموم", "أدنى", "ادنى", "أقل", "اقل", "هادئ")
            val isMax = lower.containsAny("max", "maximum", "fort", "fond", "ماكس", "ماكسيموم", "أقصى", "اقصى", "قوي", "أعلى", "اعلى")
            val isUp = lower.containsAny("augment", "plus", "monte", "fort", "zid", "زيد", "ارفع", "زود", "أكثر", "اكثر", "up")
            val isDown = lower.containsAny("baiss", "dimin", "rédu", "redu", "moins", "descend", "nakes", "naks", "نقص", "نقصي", "خفض", "خفف", "قلل", "down")
            val levelMatch = Regex("\\b([1-6])\\b").find(lower)?.groupValues?.get(1)?.toIntOrNull()

            when {
                isMin -> {
                    actions.add(VoiceAction("climate_fan_set", mapOf("level" to "1")))
                    replies.add(
                        localized(
                            voiceLang,
                            "Ventilation réglée au minimum.",
                            "تم خفض سرعة المروحة إلى الحد الأدنى."
                        )
                    )
                }
                isMax -> {
                    actions.add(VoiceAction("climate_fan_set", mapOf("level" to "6")))
                    replies.add(
                        localized(
                            voiceLang,
                            "Ventilation réglée au maximum.",
                            "تم رفع سرعة المروحة إلى الحد الأقصى."
                        )
                    )
                }
                levelMatch != null -> {
                    actions.add(VoiceAction("climate_fan_set", mapOf("level" to "$levelMatch")))
                    replies.add(
                        localized(
                            voiceLang,
                            "Ventilation réglée au niveau $levelMatch.",
                            "تم ضبط سرعة المروحة على المستوى $levelMatch."
                        )
                    )
                }
                isDown -> {
                    actions.add(VoiceAction("climate_fan_delta", mapOf("delta" to "-1")))
                    replies.add(
                        localized(
                            voiceLang,
                            "Ventilation diminuée.",
                            "تم خفض سرعة المروحة."
                        )
                    )
                }
                isUp -> {
                    actions.add(VoiceAction("climate_fan_delta", mapOf("delta" to "1")))
                    replies.add(
                        localized(
                            voiceLang,
                            "Ventilation augmentée.",
                            "تم رفع سرعة المروحة."
                        )
                    )
                }
            }
        }

        // Recirculation / Mode AUTO / A/C / Température / Ouvrir l'écran clim
        val isOffCmd = lower.containsAny(
            "arrête", "arrete", "coupe", "éteins", "eteins", "ferme", "stop", "off", "désactive", "desactive",
            "طفي", "طفّي", "اطفي", "أوقف", "اوقف", "اغلق", "غلق", "إيقاف", "ايقاف"
        )
        val isOnCmd = lower.containsAny(
            "active", "allume", "démarre", "demarre", "mets", "met ", "on", "lance", "ouvre", "7el",
            "شغل", "شغّل", "افتح", "تفعيل", "فعل"
        )

        if (lower.containsAny("recircul", "recyclage", "air intérieur", "air interieur", "تدوير الهواء", "إعادة تدوير", "اعادة تدوير")) {
            val enable = !isOffCmd
            actions.add(VoiceAction("climate_recy_set", mapOf("enabled" to "$enable")))
            replies.add(
                localized(
                    voiceLang,
                    if (enable) "Recirculation d'air activée." else "Recirculation d'air désactivée.",
                    if (enable) "تم تفعيل تدوير الهواء الداخلي." else "تم إيقاف تدوير الهواء الداخلي."
                )
            )
        }

        if (lower.containsAny("clim auto", "auto clim", "mode auto", "مكيف أوتو", "مكيف اوتو", "أوتوماتيك", "اوتوماتيك") ||
            (lower.contains("auto") && lower.containsAny("clim", "مكيف", "hvac"))
        ) {
            val enable = !isOffCmd
            actions.add(VoiceAction("climate_auto_set", mapOf("enabled" to "$enable")))
            replies.add(
                localized(
                    voiceLang,
                    if (enable) "Mode climatisation automatique activé." else "Mode automatique désactivé.",
                    if (enable) "تم تفعيل الوضع التلقائي للمكيف." else "تم إيقاف الوضع التلقائي للمكيف."
                )
            )
        }

        val mentionsClimate = lower.containsAny(
            "clim", "climatisation", "température", "temperature", "chauffage", "hvac",
            "مكيف", "المكيف", "كليم", "تبريد", "تدفئة", "حرارة", "سخونة", "برودة"
        ) || Regex("\\ba/?c\\b").containsMatchIn(lower)

        if (mentionsClimate || (wantsAirOnOffWord && lower.containsAny("16", "17", "18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "28", "29", "30"))) {
            val tempMatch = Regex("\\b(1[6-9]|2[0-9]|30)\\b").find(lower)
            val wantsOpenHvac = lower.containsAny("ouvre la clim", "écran clim", "ecran clim", "menu clim", "افتح المكيف", "شاشة المكيف")
            val wantsWarmer = lower.containsAny("plus chaud", "augmente la temp", "monte la temp", "سخن", "زود الحرارة", "ارفع الحرارة", "ارفع درجة", "زيد درجة", "warmer")
            val wantsColder = lower.containsAny("plus froid", "baisse la temp", "diminue la temp", "descend la temp", "برد", "نقص الحرارة", "خفض الحرارة", "نقص درجة", "أبرد", "colder")

            when {
                wantsOpenHvac -> {
                    actions.add(VoiceAction("open_hvac_app"))
                    replies.add(localized(voiceLang, "Ouverture de la climatisation.", "فتح شاشة المكيف."))
                }
                tempMatch != null -> {
                    val tempInt = tempMatch.groupValues[1].toIntOrNull() ?: 21
                    actions.add(VoiceAction("climate_set", mapOf("tempDriver" to "$tempInt", "ac" to "true")))
                    replies.add(
                        localized(
                            voiceLang,
                            "Climatisation réglée à $tempInt degrés.",
                            "تم ضبط المكيف على $tempInt درجة."
                        )
                    )
                }
                isOffCmd && !wantsWindshield && !wantsFace && !wantsFeet && !wantsFan -> {
                    actions.add(VoiceAction("climate_ac_set", mapOf("enabled" to "false")))
                    replies.add(localized(voiceLang, "Climatisation arrêtée.", "تم إيقاف المكيف."))
                }
                wantsWarmer -> {
                    actions.add(VoiceAction("climate_temp_delta", mapOf("delta" to "1")))
                    replies.add(localized(voiceLang, "Température augmentée.", "تم رفع درجة الحرارة."))
                }
                wantsColder -> {
                    actions.add(VoiceAction("climate_temp_delta", mapOf("delta" to "-1")))
                    replies.add(localized(voiceLang, "Température diminuée.", "تم خفض درجة الحرارة."))
                }
                isOnCmd && !wantsWindshield && !wantsFace && !wantsFeet -> {
                    actions.add(VoiceAction("climate_ac_set", mapOf("enabled" to "true")))
                    replies.add(localized(voiceLang, "Climatisation activée.", "تم تشغيل المكيف."))
                }
            }
        }

        // =========================================================================
        // B. SIÈGES & VOLANT CHAUFFANTS / VENTILÉS
        // =========================================================================
        if (lower.containsAny("volant chauffant", "chauffe volant", "تسخين المقود", "المقود", "steering heat")) {
            val enable = !isOffCmd
            actions.add(VoiceAction("steering_heat_set", mapOf("level" to if (enable) "2" else "0")))
            replies.add(
                localized(
                    voiceLang,
                    if (enable) "Chauffage du volant activé." else "Chauffage du volant arrêté.",
                    if (enable) "تم تشغيل تسخين المقود." else "تم إيقاف تسخين المقود."
                )
            )
        } else if (lower.containsAny("siège", "siege", "مقعد", "المقعد", "مقاعد", "كرسي", "الكراسي", "seat")) {
            val wantsHeat = lower.containsAny("chauff", "سخن", "تسخين", "حار", "heat")
            val wantsCool = lower.containsAny("ventil", "froid", "برد", "تبريد", "بارد", "cool")
            when {
                wantsHeat -> {
                    val lvl = if (isOffCmd) 0 else 2
                    actions.add(VoiceAction("seat_heat_set", mapOf("level" to "$lvl")))
                    replies.add(
                        localized(
                            voiceLang,
                            if (lvl > 0) "Chauffage siège activé." else "Chauffage siège coupé.",
                            if (lvl > 0) "تم تشغيل تسخين المقعد." else "تم إيقاف تسخين المقعد."
                        )
                    )
                }
                wantsCool -> {
                    val lvl = if (isOffCmd) 0 else -2
                    actions.add(VoiceAction("seat_heat_set", mapOf("level" to "$lvl")))
                    replies.add(
                        localized(
                            voiceLang,
                            if (lvl < 0) "Ventilation siège activée." else "Ventilation siège coupée.",
                            if (lvl < 0) "تم تشغيل تبريد المقعد." else "تم إيقاف تبريد المقعد."
                        )
                    )
                }
                else -> {
                    actions.add(VoiceAction("open_seat_settings"))
                    replies.add(localized(voiceLang, "Ouverture des réglages des sièges.", "فتح إعدادات المقاعد."))
                }
            }
        }

        // =========================================================================
        // C. CAMÉRA 360° (AVM) & DASHCAM
        // =========================================================================
        if (lower.containsAny("360", "avm", "caméra 360", "camera 360", "كاميرا 360", "كاميرا محيطية", "رؤية محيطية")) {
            actions.add(VoiceAction("open_camera_360"))
            replies.add(localized(voiceLang, "Ouverture de la caméra 360 degrés.", "فتح الكاميرا 360 درجة."))
        } else if (lower.containsAny("dashcam", "caméra", "camera", "كاميرا", "الكاميرا")) {
            actions.add(VoiceAction("open_camera_app"))
            replies.add(localized(voiceLang, "Ouverture de la caméra embarquée.", "فتح الكاميرا."))
        }

        // =========================================================================
        // D. MODES SCÈNES (CAMPING / REPOS), MODE CONDUITE & ÉNERGIE
        // =========================================================================
        if (lower.containsAny("camping", "تخييم", "وضع التخييم")) {
            actions.add(VoiceAction("scene_camping"))
            replies.add(localized(voiceLang, "Activation du mode Camping.", "تفعيل وضع التخييم."))
        } else if (lower.containsAny("sieste", "repos", "mode nap", "nap", "قيلولة", "راحة", "وضع الراحة", "نوم")) {
            actions.add(VoiceAction("scene_nap"))
            replies.add(localized(voiceLang, "Activation du mode Repos.", "تفعيل وضع الراحة."))
        } else if (lower.containsAny("mode sport", "sport", "سبور", "رياضي", "الوضع الرياضي")) {
            actions.add(VoiceAction("drive_mode_set", mapOf("mode" to "SPORT")))
            replies.add(localized(voiceLang, "Mode conduite Sport activé.", "تم تفعيل الوضع الرياضي."))
        } else if (lower.containsAny("mode éco", "mode eco", "éco", "اقتصادي", "إيكو", "الوضع الاقتصادي")) {
            actions.add(VoiceAction("drive_mode_set", mapOf("mode" to "ÉCO")))
            replies.add(localized(voiceLang, "Mode conduite Éco activé.", "تم تفعيل الوضع الاقتصادي."))
        } else if (lower.containsAny("mode confort", "confort", "مريح", "الوضع المريح", "عادي")) {
            actions.add(VoiceAction("drive_mode_set", mapOf("mode" to "CONFORT")))
            replies.add(localized(voiceLang, "Mode conduite Confort activé.", "تم تفعيل الوضع المريح."))
        } else if (lower.containsAny("énergie", "energie", "consommation", "طاقة", "الطاقة", "استهلاك", "الاستهلاك")) {
            actions.add(VoiceAction("open_energy"))
            replies.add(localized(voiceLang, "Ouverture du moniteur d'énergie.", "فتح شاشة الطاقة والاستهلاك."))
        }

        // =========================================================================
        // E. MULTITÂCHE (ÉCRAN SCINDÉ, TÂCHES), SYSTÈME (VOLUME, RAM, WIFI, BT, LUMINOSITÉ)
        // =========================================================================
        if (lower.containsAny("écran scindé", "ecran scinde", "scind", "split", "تقسيم الشاشة", "شاشة مقسمة", "قسم الشاشة")) {
            val targetPkg = when {
                lower.containsAny("youtube", "يوتيوب") -> "com.google.android.youtube"
                lower.containsAny("waze", "ويز") -> "com.waze"
                else -> "com.google.android.apps.maps"
            }
            actions.add(VoiceAction("split_screen", mapOf("pkg" to targetPkg)))
            replies.add(localized(voiceLang, "Ouverture en écran scindé.", "فتح الشاشة المقسمة."))
        } else if (lower.containsAny("gestionnaire de tâches", "tâches récentes", "applications récentes", "المهام", "التطبيقات المفتوحة", "recents")) {
            actions.add(VoiceAction("open_tasks"))
            replies.add(localized(voiceLang, "Ouverture du gestionnaire de tâches.", "فتح التطبيقات المفتوحة."))
        }

        if (lower.containsAny("volume", "son", "الصوت", "صوت")) {
            when {
                lower.containsAny("muet", "coupe", "silence", "mute", "كتم", "اسكت", "صامت") -> {
                    actions.add(VoiceAction("volume_adjust", mapOf("dir" to "mute")))
                    replies.add(localized(voiceLang, "Son coupé.", "تم كتم الصوت."))
                }
                lower.containsAny("augment", "plus", "monte", "fort", "zid", "زيد", "ارفع", "علي", "زود") -> {
                    actions.add(VoiceAction("volume_adjust", mapOf("dir" to "up")))
                    replies.add(localized(voiceLang, "Volume augmenté.", "تم رفع الصوت."))
                }
                lower.containsAny("baiss", "dimin", "moins", "descend", "nakes", "نقص", "خفض", "وطي") -> {
                    actions.add(VoiceAction("volume_adjust", mapOf("dir" to "down")))
                    replies.add(localized(voiceLang, "Volume diminué.", "تم خفض الصوت."))
                }
            }
        }

        if (lower.containsAny("luminosité", "luminosite", "brightness", "سطوع", "إضاءة الشاشة", "اضاءة الشاشة")) {
            actions.add(VoiceAction("open_display_settings"))
            replies.add(localized(voiceLang, "Ouverture des réglages d'affichage.", "فتح إعدادات السطوع."))
        }
        if (lower.containsAny("wifi", "wi-fi", "ويفي", "واي فاي", "الواي فاي")) {
            actions.add(VoiceAction("open_wifi"))
            replies.add(localized(voiceLang, "Ouverture des paramètres Wi-Fi.", "فتح إعدادات الواي فاي."))
        }
        if (lower.containsAny("bluetooth", "بلوتوث", "البلوتوث")) {
            actions.add(VoiceAction("open_bluetooth"))
            replies.add(localized(voiceLang, "Ouverture des paramètres Bluetooth.", "فتح إعدادات البلوتوث."))
        }
        if (lower.containsAny("ram", "mémoire", "memoire", "nettoie", "optimise", "تنظيف الذاكرة", "رام", "الذاكرة", "تسريع")) {
            actions.add(VoiceAction("optimize_ram"))
            replies.add(localized(voiceLang, "Optimisation de la mémoire en cours.", "جاري تنظيف وتسريع الذاكرة."))
        }

        // =========================================================================
        // F. PASSERELLES SMARTPHONE (CARPLAY, ANDROID AUTO, HICAR, FLYMELINK)
        // =========================================================================
        if (lower.containsAny("carplay", "zlink", "كار بلاي", "كاربلاي")) {
            actions.add(VoiceAction("open_carplay"))
            replies.add(localized(voiceLang, "Ouverture d'Apple CarPlay.", "تشغيل Apple CarPlay."))
        } else if (lower.containsAny("android auto", "أندرويد أوتو", "اندرويد اوتو")) {
            actions.add(VoiceAction("open_android_auto"))
            replies.add(localized(voiceLang, "Ouverture d'Android Auto.", "تشغيل Android Auto."))
        } else if (lower.containsAny("hicar", "carlink", "هاي كار", "كار لينك")) {
            actions.add(VoiceAction("open_hicar"))
            replies.add(localized(voiceLang, "Ouverture de CarLink / HiCar.", "تشغيل CarLink / HiCar."))
        } else if (lower.containsAny("flymelink", "flyme link", "فلاي مي لينك")) {
            actions.add(VoiceAction("open_flymelink"))
            replies.add(localized(voiceLang, "Ouverture de FlymeLink.", "تشغيل FlymeLink."))
        }

        // =========================================================================
        // G. DIAGNOSTIC, LAUNCHER PRO, RADIO, THÈMES, HUB VÉHICULE
        // =========================================================================
        if (lower.containsAny("coolray voice", "coolrayvoice", "assistant coolray", "voix coolray", "كولراي فويس") ||
            (lower.contains("coolray") && lower.containsAny("ouvre", "lance", "open", "افتح", "شغل"))
        ) {
            actions.add(VoiceAction("open_coolray_voice"))
            replies.add(localized(voiceLang, "Ouverture de Coolray Voice.", "تشغيل Coolray Voice."))
        } else if (lower.containsAny("lspi", "cliquetis")) {
            actions.add(VoiceAction("open_lspi"))
            replies.add(localized(voiceLang, "Ouverture de la surveillance LSPI 1.5T.", "فتح مراقبة LSPI 1.5T."))
        } else if (lower.containsAny("voyant", "capteur", "sensor", "état voiture", "etat voiture", "حالة السيارة", "مستشعر")) {
            actions.add(VoiceAction("open_sensors"))
            replies.add(localized(voiceLang, "Affichage des voyants et capteurs.", "عرض المؤشرات والمستشعرات."))
        }

        if (lower.containsAny("obd", "dtc", "défaut", "defaut", "سكانير", "أعطال", "اعطال", "diag", "فحص")) {
            if (lower.containsAny("scan", "dtc", "défaut", "defaut", "efface", "أعطال", "اعطال", "فحص")) {
                actions.add(VoiceAction("dtc_scan"))
                replies.add(localized(voiceLang, "Lancement du scan calculateur OBD2.", "جاري فحص أعطال المحرك OBD2."))
            } else {
                actions.add(VoiceAction("obd_connect"))
                replies.add(localized(voiceLang, "Ouverture de la connexion OBD2 Pro.", "فتح اتصال OBD2 Pro."))
            }
        }

        if (lower.containsAny("pneu", "tpms", "pression", "عجلات", "ضغط", "اطارات", "إطارات")) {
            actions.add(VoiceAction("tpms_open"))
            replies.add(localized(voiceLang, "Affichage de la pression des pneus TPMS.", "عرض ضغط الإطارات TPMS."))
        }

        if (lower.containsAny("mode nuit", "nuit", "sombre", "الليل", "ليلي", "night")) {
            actions.add(VoiceAction("day_night_set", mapOf("mode" to "night")))
            replies.add(localized(voiceLang, "Cockpit passé en mode Nuit.", "تفعيل الوضع الليلي."))
        } else if (lower.containsAny("mode jour", "jour", "clair", "النهار", "نهاري", "day")) {
            actions.add(VoiceAction("day_night_set", mapOf("mode" to "day")))
            replies.add(localized(voiceLang, "Cockpit passé en mode Jour.", "تفعيل الوضع النهاري."))
        } else if (lower.containsAny("thème 3d", "theme 3d", "thème", "theme", "changer voiture", "modèle voiture", "modele voiture", "ثيم", "ثيمات", "موديل السيارة")) {
            actions.add(VoiceAction("theme_dialog"))
            replies.add(localized(voiceLang, "Ouverture du sélecteur de thèmes 3D et modèles.", "فتح قائمة الثيمات ثلاثية الأبعاد."))
        }

        val mentionsYoutubeOrSocial = lower.containsAny("youtube", "يوتيوب", "tiktok", "تيكتوك", "spotify")
        val matchedStation = if (!mentionsYoutubeOrSocial) {
            AlgerianRadioEngine.findStationByQuery(transcript)
        } else {
            null
        }
        val stopRadio = lower.containsAny(
            "stop radio", "arrête la radio", "arrete la radio", "coupe la radio",
            "ferme la radio", "طفي الراديو", "أوقف الراديو", "اوقف الراديو", "stop the radio"
        )

        if (stopRadio) {
            actions.add(VoiceAction("stop_radio"))
            replies.add(localized(voiceLang, "Radio Algérienne arrêtée.", "تم إيقاف الإذاعة الجزائرية."))
        } else if (matchedStation != null ||
            (!mentionsYoutubeOrSocial && lower.containsAny("radio", "راديو", "إذاعة", "اذاعة"))
        ) {
            val params = if (matchedStation != null) {
                mapOf("station" to matchedStation.id, "stationName" to matchedStation.name)
            } else {
                emptyMap()
            }
            actions.add(VoiceAction("open_radio", params))
            replies.add(
                if (matchedStation != null) {
                    localized(voiceLang, "Lecture de ${matchedStation.name}.", "تشغيل ${matchedStation.name}.")
                } else {
                    localized(voiceLang, "Ouverture de la Radio Algérienne.", "تشغيل الإذاعة الجزائرية.")
                }
            )
        } else if (lower.containsAny("lumière", "lumiere", "ambiance", "أضواء", "اضاءة", "ambient", "الإضاءة المحيطية", "اضاءة محيطية")) {
            if (isOffCmd || lower.containsAny("bascule", "toggle")) {
                actions.add(VoiceAction("toggle_ambient"))
                replies.add(localized(voiceLang, "Lumière d'ambiance basculée.", "تم تبديل الإضاءة المحيطية."))
            } else {
                actions.add(VoiceAction("open_ambient"))
                replies.add(localized(voiceLang, "Ouverture des réglages lumière d'ambiance.", "فتح إعدادات الإضاءة المحيطية."))
            }
        } else if (lower.containsAny("égaliseur", "egaliseur", "equalizer", "sono", "basses", "معادل الصوت", "أوديو", "باس")) {
            actions.add(VoiceAction("open_equalizer"))
            replies.add(localized(voiceLang, "Ouverture de l'égaliseur sono.", "فتح معادل الصوت."))
        } else if (lower.containsAny("wilaya", "maps alg", "carte alg", "gps alg", "خريطة الجزائر", "خرائط الجزائر", "الولايات")) {
            actions.add(VoiceAction("open_algeria_maps"))
            replies.add(localized(voiceLang, "Ouverture de Maps Algérie 58 wilayas.", "فتح خرائط الجزائر 58 ولاية."))
        } else if (lower.containsAny("hub véhicule", "hub vehicule", "menu véhicule", "menu vehicule", "خيارات السيارة", "قائمة السيارة")) {
            actions.add(VoiceAction("open_vehicle_hub"))
            replies.add(localized(voiceLang, "Ouverture du Hub Véhicule.", "فتح مركز السيارة."))
        } else if (lower.containsAny("pont oem", "byd", "جسر السيارة")) {
            actions.add(VoiceAction("open_oem_bridge"))
            replies.add(localized(voiceLang, "Ouverture de la configuration du Pont OEM.", "فتح إعدادات جسر السيارة."))
        } else if (lower.containsAny("paramètres véhicule", "parametres vehicule", "réglages véhicule", "reglages vehicule", "إعدادات السيارة", "اعدادات السيارة")) {
            actions.add(VoiceAction("open_vehicle_settings"))
            replies.add(localized(voiceLang, "Ouverture des paramètres du véhicule.", "فتح إعدادات السيارة."))
        } else if (lower.containsAny("paramètre", "parametre", "réglage", "reglage", "settings", "الاعدادات", "الإعدادات", "إعدادات")) {
            actions.add(VoiceAction("open_settings"))
            replies.add(localized(voiceLang, "Ouverture des paramètres Android.", "فتح الإعدادات."))
        } else if (lower.containsAny("applications", "tiroir", "apps", "التطبيقات", "قائمة التطبيقات")) {
            actions.add(VoiceAction("open_drawer"))
            replies.add(localized(voiceLang, "Ouverture du tiroir d'applications.", "فتح قائمة التطبيقات."))
        }

        if (actions.isEmpty()) return null
        return VoiceMatrixResult(replies.joinToString(" "), actions, usedRemoteAi = false)
    }

    private fun parseDirectActionCommand(
        transcript: String,
        matrixName: String,
        voiceLang: String
    ): VoiceMatrixResult? {
        val parsed = parseOfflineMultilingual(transcript, matrixName, voiceLang)
        val hasDirect = parsed.actions.any {
            it.type == "make_call" || it.type == "open_social" || it.type == "create_task"
        }
        return if (hasDirect) parsed else null
    }

    fun extractSocialQuery(transcript: String, appKey: String): String {
        var q = transcript.trim()
        val appPatterns = when (appKey) {
            "youtube" -> listOf(
                "(?:et\\s+)?(?:mets|met|mettre|joue|jouer|cherche|chercher|recherche|rechercher|regarde|regarder|lance|lancer|ouvre|ouvrir|écoute|ecoute|écouter|شغل|ابحث عن|ابحث|دور على|افتح|play|search|watch)\\s+",
                "(?:sur|dans|avec|de|en|on|in|via|في|على|بـ?)\\s+(?:youtube|smarttube|newpipe|يوتيوب)",
                "\\b(?:youtube|smarttube|newpipe)\\b",
                "يوتيوب",
                "^(?:et|puis|pour|و)\\s+",
                "(?:(?:la|le|un|une)\\s+)?(?:vidéo|video|chanson|clip)\\s+(?:de\\s+|d'|du\\s+|sur\\s+)?",
                "\\s+(?:svp|s'il te plaît|s'il vous plaît|merci|please)$"
            )
            "waze", "maps" -> listOf(
                "(?:ouvre|ouvrir|lance|lancer|démarre|mets|met|navigue|itinéraire|route|direction|vers|à|a|pour|aller à|aller|7el|افتح|شغل|روح لـ?|اتجه إلى|إلى|open|navigate to|directions to|go to)\\s+",
                "(?:sur|dans|avec|avec le|via|on|in|في|على)\\s+(?:waze|google maps|maps|gps|ويز|مابس|خرائط)",
                "\\b(?:waze|google maps|maps|gps|navigation)\\b",
                "خرائط|مابس|ويز"
            )
            else -> return ""
        }
        for (pat in appPatterns) {
            q = q.replace(Regex(pat, RegexOption.IGNORE_CASE), " ")
        }
        q = q.replace(Regex("\\s+"), " ").trim(' ', ',', '.', ';', ':', '-', '!', '?')
        val fillerOnly = setOf("et", "sur", "dans", "en", "le", "la", "les", "de", "du", "un", "une", "و", "في", "على")
        return if (q.lowercase(Locale.getDefault()) in fillerOnly || q.length < 2) "" else q
    }

    fun parseOfflineMultilingual(
        transcript: String,
        matrixName: String,
        voiceLang: String
    ): VoiceMatrixResult {
        val cleanText = transcript.trim()
        val lower = cleanText.lowercase(Locale.getDefault())
        val actions = mutableListOf<VoiceAction>()
        val replies = mutableListOf<String>()

        // 1. Appels (FR / AR / Darija)
        val callRegex = Regex(
            "(?:appelle[- ]moi|appelle|appeler|passe un appel à|passe un appel a|téléphone à|telephone a|sonne à|3ayet l|3ayat l|عيط لـ?|اتصل بـ?|كلم|call|dial)\\s+([^,.;]+)",
            RegexOption.IGNORE_CASE
        )
        callRegex.find(cleanText)?.let { m ->
            val target = m.groupValues[1]
                .replace(Regex("^(?:à|au|aux|le|la|les|chez)\\s+", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s+(?:au téléphone|au telephone|sur son numéro|sur son numero|sur mobile|sur portable|svp|s'il te plaît|s'il vous plaît|merci|please)$", RegexOption.IGNORE_CASE), "")
                .trim()
            if (target.isNotEmpty()) {
                actions.add(VoiceAction("make_call", mapOf("target" to target)))
                replies.add(localized(voiceLang, "Appel vers $target.", "جاري الاتصال بـ $target."))
            }
        }

        // 2. Réseaux sociaux & navigation GPS (FR / AR / Darija)
        val socialKeywords = listOf(
            Triple(listOf("whatsapp", "watsap", "واتساب", "واتس"), "whatsapp", "WhatsApp"),
            Triple(listOf("facebook", "fb", "فيسبوك", "فايسبوك"), "facebook", "Facebook"),
            Triple(listOf("instagram", "insta", "انستغرام", "انستا"), "instagram", "Instagram"),
            Triple(listOf("tiktok", "tik tok", "تيكتوك", "تيك توك"), "tiktok", "TikTok"),
            Triple(listOf("youtube", "يوتيوب", "smarttube"), "youtube", "YouTube"),
            Triple(listOf("telegram", "تليغرام", "تيليغرام"), "telegram", "Telegram"),
            Triple(listOf("messenger", "ماسنجر"), "messenger", "Messenger"),
            Triple(listOf("waze", "ويز"), "waze", "Waze"),
            Triple(listOf("maps", "gps", "خرائط", "مابس", "navigation"), "maps", "Google Maps")
        )
        for ((kws, appKey, label) in socialKeywords) {
            if (kws.any { lower.contains(it) }) {
                val query = if (appKey == "youtube" || appKey == "waze" || appKey == "maps") {
                    extractSocialQuery(cleanText, appKey)
                } else {
                    ""
                }
                val params = if (query.isNotEmpty()) {
                    mapOf("app" to appKey, "label" to label, "query" to query)
                } else {
                    mapOf("app" to appKey, "label" to label)
                }
                actions.add(VoiceAction("open_social", params))
                replies.add(
                    if (query.isNotEmpty()) {
                        localized(voiceLang, "Recherche $label : $query.", "جاري البحث في $label عن $query.")
                    } else {
                        localized(voiceLang, "Ouverture de $label.", "جاري فتح $label.")
                    }
                )
            }
        }

        // 3. Tâches & rappels (FR / AR / Darija)
        val taskRegex = Regex(
            "(?:rappelle[- ]moi de|rappel|ajoute(?:r)?(?: une)? tâche|tâche|tache|note|fakerni|فكرني|دير مهمة|مهمة|تذكير|remind me to|add task)\\s+([^,.;]+)",
            RegexOption.IGNORE_CASE
        )
        taskRegex.find(cleanText)?.let { m ->
            val title = m.groupValues[1].trim()
            if (title.isNotEmpty()) {
                actions.add(VoiceAction("create_task", mapOf("title" to title)))
                replies.add(localized(voiceLang, "Tâche enregistrée : $title.", "تم تسجيل المهمة: $title."))
            }
        }

        // 4. Habitacle (portes, coffre, vitres latérales)
        if (lower.containsAny("verrouill", "ferme les porte", "ghlaq lbiban", "غلق البيبان", "اغلق الابواب", "أغلق الأبواب", "قفل", "lock")) {
            actions.add(VoiceAction("doors_lock"))
            replies.add(localized(voiceLang, "Verrouillage centralisé activé.", "تم قفل الأبواب."))
        } else if (lower.containsAny("déverrouill", "ouvre les porte", "7el lbiban", "افتح البيبان", "افتح الابواب", "افتح الأبواب", "unlock")) {
            actions.add(VoiceAction("doors_unlock"))
            replies.add(localized(voiceLang, "Portes déverrouillées.", "تم فتح الأبواب."))
        }

        if (lower.containsAny("mâle", "male", "coffre", "hayon", "trunk", "الصندوق", "الكوفر")) {
            actions.add(VoiceAction("trunk_release"))
            replies.add(localized(voiceLang, "Commande d'ouverture du coffre envoyée.", "تم إرسال أمر فتح الصندوق."))
        }

        // Garde-fou : ne pas confondre "الزجاج الأمامي" (pare-brise) avec les vitres latérales
        val isFrontWindshield = lower.containsAny("زجاج أمامي", "الزجاج الأمامي", "زجاج امامي", "الزجاج الامامي", "بارابريز", "pare-brise")
        if (!isFrontWindshield && lower.containsAny("vitre", "fenêtre", "fenetre", "window", "zoudjadj", "الزجاج", "النوافذ", "النافذة")) {
            val closeWin = lower.containsAny("ferme", "monte", "ghlaq", "غلق", "اغلق", "أغلق", "close")
            actions.add(VoiceAction("windows_set", mapOf("pos" to if (closeWin) "0" else "100")))
            replies.add(
                localized(
                    voiceLang,
                    if (closeWin) "Fermeture des vitres." else "Ouverture des vitres.",
                    if (closeWin) "غلق النوافذ." else "فتح النوافذ."
                )
            )
        }

        // 5. Recherche d'une app installée par son nom ("ouvre ..." / "افتح ..." / "7el ...")
        if (actions.isEmpty()) {
            val openMatch = Regex("(?:ouvre|lancer|lance|démarre|7el|افتح|شغل|open|launch)\\s+([^,.;]+)", RegexOption.IGNORE_CASE).find(cleanText)
            if (openMatch != null) {
                val query = openMatch.groupValues[1].trim()
                if (query.isNotEmpty()) {
                    actions.add(VoiceAction("open_app_query", mapOf("query" to query)))
                    replies.add(localized(voiceLang, "Recherche de l'application $query.", "جاري البحث عن تطبيق $query."))
                }
            }
        }

        val finalReply = if (replies.isNotEmpty()) {
            replies.joinToString(" ")
        } else {
            localized(
                voiceLang,
                "Oui, $matrixName est à votre écoute.",
                "نعم، $matrixName في خدمتك."
            )
        }

        return VoiceMatrixResult(finalReply, actions, usedRemoteAi = false)
    }

    private fun String.containsAny(vararg needles: String): Boolean =
        needles.any { this.contains(it) }

    private fun localized(voiceLang: String, fr: String, ar: String): String =
        if (isArabic(voiceLang)) ar else fr
}
