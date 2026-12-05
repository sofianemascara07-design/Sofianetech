package dz.autoprodz.launcher

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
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
    val label: String
)

object VoiceMatrixEngine {

    private const val REMOTE_VOICE_URL = "https://autopro-suitebacken.onrender.com/api/ai/voice-command"

    val LANG_OPTIONS = listOf(
        VoiceLangOption("fr-FR", "FR · Français"),
        VoiceLangOption("ar-DZ", "DZ · Darija / عربي"),
        VoiceLangOption("ar-SA", "AR · العربية"),
        VoiceLangOption("en-US", "EN · English")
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

    fun getMatrixName(prefs: SharedPreferences): String =
        prefs.getString("autopro_matrix_name", "Jarvis")?.takeIf { it.isNotBlank() } ?: "Jarvis"

    fun saveMatrixName(prefs: SharedPreferences, name: String): String {
        val clean = name.trim().ifBlank { "Jarvis" }
        prefs.edit().putString("autopro_matrix_name", clean).apply()
        return clean
    }

    fun getVoiceLang(prefs: SharedPreferences): String {
        val saved = prefs.getString("autopro_voice_lang", "fr-FR") ?: "fr-FR"
        return if (LANG_OPTIONS.any { it.code == saved }) saved else "fr-FR"
    }

    fun saveVoiceLang(prefs: SharedPreferences, code: String) {
        val safe = if (LANG_OPTIONS.any { it.code == code }) code else "fr-FR"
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
            "^(?:(?:dis|hey|ok|salut|salam|ya|يا)\\s+)?(?:$escapedWake|jarvis|جارفيس)[,\\s:!-]*",
            RegexOption.IGNORE_CASE
        )
        val matched = wakeRegex.containsMatchIn(clean)
        val stripped = if (matched) clean.replaceFirst(wakeRegex, "").trim() else clean
        return matched to stripped
    }

    fun processCommandBlocking(
        transcript: String,
        matrixName: String,
        voiceLang: String,
        vehicleLabel: String
    ): VoiceMatrixResult {
        val localCockpit = parseLauncherCockpitCommand(transcript, matrixName, voiceLang)
        if (localCockpit != null) {
            return localCockpit
        }

        // Try online AutoPro AI Backend (/api/ai/voice-command) first, matching autoprodz-a7071.web.app
        try {
            val remote = queryRemoteVoiceApi(transcript, matrixName, voiceLang, vehicleLabel)
            if (remote != null) {
                return remote
            }
        } catch (_: Exception) {
        }

        // Full offline multilingual DZ/FR/AR/EN fallback identical to site NLP rules
        return parseOfflineMultilingual(transcript, matrixName, voiceLang)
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
                connectTimeout = 3500
                readTimeout = 4500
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
                    actions.add(VoiceAction(type, pMap))
                }
            }

            val suggestedTab = json.optString("suggestedTab", "").trim()
            if (suggestedTab.isNotEmpty() && actions.none { it.type == "switch_tab" }) {
                actions.add(VoiceAction("switch_tab", mapOf("tab" to suggestedTab)))
            }

            val reply = json.optString("speechReply", "").trim()
                .ifEmpty { "Ordre exécuté par $matrixName." }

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

        if (lower.contains("obd") || lower.contains("dtc") || lower.contains("défaut") ||
            lower.contains("defaut") || lower.contains("سكانير") || lower.contains("diag")
        ) {
            if (lower.contains("scan") || lower.contains("dtc") || lower.contains("défaut") ||
                lower.contains("defaut") || lower.contains("efface")
            ) {
                actions.add(VoiceAction("dtc_scan"))
                replies.add(localized(voiceLang, "Lancement du scan calculateur OBD2.", "جاري فحص أعطال المحرك OBD2.", "Running OBD2 fault scan."))
            } else {
                actions.add(VoiceAction("obd_connect"))
                replies.add(localized(voiceLang, "Ouverture de la connexion OBD2 Pro.", "فتح اتصال OBD2 Pro.", "Opening OBD2 Pro connection."))
            }
        }

        if (lower.contains("pneu") || lower.contains("tpms") || lower.contains("pression") ||
            lower.contains("عجلات") || lower.contains("ضغط")
        ) {
            actions.add(VoiceAction("tpms_open"))
            replies.add(localized(voiceLang, "Affichage de la pression des pneus TPMS.", "عرض ضغط الإطارات TPMS.", "Showing TPMS tire pressures."))
        }

        if (lower.contains("mode nuit") || lower.contains("nuit") || lower.contains("sombre") ||
            lower.contains("الليل") || lower.contains("night")
        ) {
            actions.add(VoiceAction("day_night_set", mapOf("mode" to "night")))
            replies.add(localized(voiceLang, "Cockpit passé en mode Nuit.", "تفعيل الوضع الليلي.", "Night cockpit enabled."))
        } else if (lower.contains("mode jour") || lower.contains("jour") || lower.contains("clair") ||
            lower.contains("النهار") || lower.contains("day")
        ) {
            actions.add(VoiceAction("day_night_set", mapOf("mode" to "day")))
            replies.add(localized(voiceLang, "Cockpit passé en mode Jour.", "تفعيل الوضع النهاري.", "Day cockpit enabled."))
        } else if (lower.contains("thème 3d") || lower.contains("theme 3d") || lower.contains("3d") ||
            lower.contains("thème") || lower.contains("theme") || lower.contains("changer voiture") ||
            lower.contains("modèle voiture") || lower.contains("modele voiture") || lower.contains("ثيم")
        ) {
            actions.add(VoiceAction("theme_dialog"))
            replies.add(localized(voiceLang, "Ouverture du sélecteur de thèmes 3D et modèles.", "فتح قائمة الثيمات ثلاثية الأبعاد.", "Opening 3D themes selector."))
        }

        if (lower.contains("carplay") || lower.contains("zlink")) {
            actions.add(VoiceAction("open_carplay"))
            replies.add(localized(voiceLang, "Ouverture d'Apple CarPlay.", "تشغيل CarPlay.", "Opening Apple CarPlay."))
        } else if (lower.contains("android auto")) {
            actions.add(VoiceAction("open_android_auto"))
            replies.add(localized(voiceLang, "Ouverture d'Android Auto.", "تشغيل Android Auto.", "Opening Android Auto."))
        } else if (lower.contains("radio") || lower.contains("راديو") || lower.contains("musique")) {
            actions.add(VoiceAction("open_radio"))
            replies.add(localized(voiceLang, "Ouverture de la Radio / Médias.", "تشغيل الراديو.", "Opening Radio / Media."))
        } else if (lower.contains("paramètre") || lower.contains("parametre") || lower.contains("réglage") ||
            lower.contains("reglage") || lower.contains("settings") || lower.contains("الاعدادات")
        ) {
            actions.add(VoiceAction("open_settings"))
            replies.add(localized(voiceLang, "Ouverture des paramètres Android.", "فتح الإعدادات.", "Opening Android settings."))
        } else if (lower.contains("applications") || lower.contains("tiroir") || lower.contains("apps")) {
            actions.add(VoiceAction("open_drawer"))
            replies.add(localized(voiceLang, "Ouverture du tiroir d'applications.", "فتح قائمة التطبيقات.", "Opening app drawer."))
        }

        if (actions.isEmpty()) return null
        return VoiceMatrixResult(replies.joinToString(" "), actions, usedRemoteAi = false)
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

        // 1. Calls (FR / AR / Darija / EN)
        val callRegex = Regex(
            "(?:appelle|appeler|téléphone à|telephone a|sonne à|3ayet l|3ayat l|عيط لـ?|اتصل بـ?|كلم|call|dial)\\s+([^,.;]+)",
            RegexOption.IGNORE_CASE
        )
        callRegex.find(cleanText)?.let { m ->
            val target = m.groupValues[1].trim()
            if (target.isNotEmpty()) {
                actions.add(VoiceAction("make_call", mapOf("target" to target)))
                replies.add(
                    localized(
                        voiceLang,
                        "Préparation de l'appel vers $target.",
                        "جاري تحضير الاتصال بـ $target.",
                        "Preparing call to $target."
                    )
                )
            }
        }

        // 2. Social networks & car apps (FR / AR / Darija / EN)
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
                actions.add(VoiceAction("open_social", mapOf("app" to appKey, "label" to label)))
                replies.add(
                    localized(
                        voiceLang,
                        "Ouverture de $label.",
                        "جاري فتح $label.",
                        "Opening $label."
                    )
                )
            }
        }

        // 3. Tasks & Reminders (FR / AR / Darija / EN)
        val taskRegex = Regex(
            "(?:rappelle[- ]moi de|rappel|ajoute(?:r)?(?: une)? tâche|tâche|tache|note|fakerni|فكرني|دير مهمة|مهمة|تذكير|remind me to|add task)\\s+([^,.;]+)",
            RegexOption.IGNORE_CASE
        )
        taskRegex.find(cleanText)?.let { m ->
            val title = m.groupValues[1].trim()
            if (title.isNotEmpty()) {
                actions.add(VoiceAction("create_task", mapOf("title" to title)))
                replies.add(
                    localized(
                        voiceLang,
                        "Tâche enregistrée : $title.",
                        "تم تسجيل المهمة: $title.",
                        "Task saved: $title."
                    )
                )
            }
        }

        // 4. Cabin / Habitacle
        if (lower.contains("verrouill") || lower.contains("ferme les porte") || lower.contains("ghlaq lbiban") ||
            lower.contains("غلق البيبان") || lower.contains("اغلق الابواب") || lower.contains("lock")
        ) {
            actions.add(VoiceAction("doors_lock"))
            replies.add(localized(voiceLang, "Verrouillage centralisé activé.", "تم قفل الأبواب.", "Doors locked."))
        } else if (lower.contains("déverrouill") || lower.contains("ouvre les porte") || lower.contains("7el lbiban") ||
            lower.contains("افتح البيبان") || lower.contains("افتح الابواب") || lower.contains("unlock")
        ) {
            actions.add(VoiceAction("doors_unlock"))
            replies.add(localized(voiceLang, "Portes déverrouillées.", "تم فتح الأبواب.", "Doors unlocked."))
        }

        if (lower.contains("mâle") || lower.contains("male") || lower.contains("coffre") ||
            lower.contains("hayon") || lower.contains("trunk") || lower.contains("الصندوق") || lower.contains("الكوفر")
        ) {
            actions.add(VoiceAction("trunk_release"))
            replies.add(localized(voiceLang, "Commande d'ouverture du coffre envoyée.", "تم إرسال أمر فتح الصندوق.", "Trunk release requested."))
        }

        if (lower.contains("vitre") || lower.contains("fenêtre") || lower.contains("window") ||
            lower.contains("zoudjadj") || lower.contains("الزجاج") || lower.contains("النوافذ")
        ) {
            val closeWin = lower.contains("ferme") || lower.contains("monte") || lower.contains("ghlaq") ||
                lower.contains("غلق") || lower.contains("اغلق") || lower.contains("close")
            actions.add(VoiceAction("windows_set", mapOf("pos" to if (closeWin) "0" else "100")))
            replies.add(
                localized(
                    voiceLang,
                    if (closeWin) "Fermeture des vitres." else "Ouverture des vitres.",
                    if (closeWin) "غلق النوافذ." else "فتح النوافذ.",
                    if (closeWin) "Closing windows." else "Opening windows."
                )
            )
        }

        if (lower.contains("clim") || lower.contains("climatisation") || lower.contains("température") ||
            lower.contains("chauffage") || lower.contains("المكيف") || lower.contains("كليم") ||
            Regex("\\bac\\b").containsMatchIn(lower) || lower.contains("froid") || lower.contains("chaud")
        ) {
            val numMatch = Regex("\\b(1[6-9]|2[0-8])\\b").find(lower)
            val tempInt = numMatch?.groupValues?.get(1)?.toIntOrNull() ?: 20
            actions.add(VoiceAction("climate_set", mapOf("tempDriver" to "$tempInt", "ac" to "true")))
            replies.add(
                localized(
                    voiceLang,
                    "Clim réglée à $tempInt degrés.",
                    "تم ضبط المكيف على $tempInt درجة.",
                    "Climate set to $tempInt degrees."
                )
            )
        }

        // 5. Try matching any installed app label by keyword if user says "ouvre ..." / "افتح ..." / "7el ..."
        if (actions.isEmpty()) {
            val openMatch = Regex("(?:ouvre|lancer|lance|démarre|7el|افتح|شغل|open|launch)\\s+([^,.;]+)", RegexOption.IGNORE_CASE).find(cleanText)
            if (openMatch != null) {
                val query = openMatch.groupValues[1].trim()
                if (query.isNotEmpty()) {
                    actions.add(VoiceAction("open_app_query", mapOf("query" to query)))
                    replies.add(
                        localized(
                            voiceLang,
                            "Recherche de l'application $query.",
                            "جاري البحث عن تطبيق $query.",
                            "Opening $query."
                        )
                    )
                }
            }
        }

        val finalReply = if (replies.isNotEmpty()) {
            replies.joinToString(" ")
        } else {
            when (voiceLang) {
                "en-US" -> "Yes, $matrixName is listening."
                "ar-SA" -> "نعم، $matrixName في خدمتك."
                "ar-DZ" -> "Oui, $matrixName راهو يسمع فيك."
                else -> "Oui, $matrixName est à votre écoute."
            }
        }

        return VoiceMatrixResult(finalReply, actions, usedRemoteAi = false)
    }

    private fun localized(voiceLang: String, fr: String, ar: String, en: String): String =
        when (voiceLang) {
            "en-US" -> en
            "ar-SA", "ar-DZ" -> ar
            else -> fr
        }
}
