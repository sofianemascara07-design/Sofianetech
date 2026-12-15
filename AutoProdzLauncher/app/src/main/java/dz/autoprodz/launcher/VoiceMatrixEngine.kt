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

        val directCommand = parseDirectActionCommand(transcript, matrixName, voiceLang)
        if (directCommand != null) {
            return directCommand
        }

        // Try online AutoPro AI Backend (/api/ai/voice-command) for free-form / cabin commands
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

        if (lower.contains("coolray voice") || lower.contains("coolrayvoice") ||
            lower.contains("assistant coolray") || lower.contains("voix coolray") ||
            lower.contains("كولراي فويس") || (lower.contains("coolray") && (lower.contains("ouvre") || lower.contains("lance") || lower.contains("open")))
        ) {
            actions.add(VoiceAction("open_coolray_voice"))
            replies.add(localized(voiceLang, "Ouverture de Coolray Voice.", "تشغيل Coolray Voice.", "Opening Coolray Voice."))
        } else if (lower.contains("lspi") || lower.contains("cliquetis")) {
            actions.add(VoiceAction("open_lspi"))
            replies.add(localized(voiceLang, "Ouverture de la surveillance LSPI 1.5T.", "فتح مراقبة LSPI 1.5T.", "Opening LSPI 1.5T monitor."))
        } else if (lower.contains("voyant") || lower.contains("capteur") || lower.contains("sensor") || lower.contains("état voiture")) {
            actions.add(VoiceAction("open_sensors"))
            replies.add(localized(voiceLang, "Affichage des voyants et capteurs.", "عرض المؤشرات والمستشعرات.", "Showing indicators and sensors."))
        }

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

        val mentionsYoutubeOrSocial = lower.contains("youtube") || lower.contains("يوتيوب") ||
            lower.contains("tiktok") || lower.contains("تيكتوك") || lower.contains("spotify")
        val matchedStation = if (!mentionsYoutubeOrSocial) {
            AlgerianRadioEngine.findStationByQuery(transcript)
        } else {
            null
        }
        val stopRadio = lower.contains("stop radio") || lower.contains("arrête la radio") ||
            lower.contains("arrete la radio") || lower.contains("coupe la radio") ||
            lower.contains("ferme la radio") || lower.contains("طفي الراديو") ||
            lower.contains("أوقف الراديو") || lower.contains("stop the radio")

        if (lower.contains("carplay") || lower.contains("zlink")) {
            actions.add(VoiceAction("open_carplay"))
            replies.add(localized(voiceLang, "Ouverture d'Apple CarPlay.", "تشغيل CarPlay.", "Opening Apple CarPlay."))
        } else if (lower.contains("android auto")) {
            actions.add(VoiceAction("open_android_auto"))
            replies.add(localized(voiceLang, "Ouverture d'Android Auto.", "تشغيل Android Auto.", "Opening Android Auto."))
        } else if (stopRadio) {
            actions.add(VoiceAction("stop_radio"))
            replies.add(localized(voiceLang, "Radio Algérienne arrêtée.", "تم إيقاف الإذاعة.", "Algerian radio stopped."))
        } else if (matchedStation != null ||
            (!mentionsYoutubeOrSocial && (lower.contains("radio") || lower.contains("راديو") ||
                lower.contains("إذاعة") || lower.contains("اذاعة")))
        ) {
            val params = if (matchedStation != null) {
                mapOf("station" to matchedStation.id, "stationName" to matchedStation.name)
            } else {
                emptyMap()
            }
            actions.add(VoiceAction("open_radio", params))
            val replyText = if (matchedStation != null) {
                localized(voiceLang, "Lecture de ${matchedStation.name}.", "تشغيل ${matchedStation.name}.", "Playing ${matchedStation.name}.")
            } else {
                localized(voiceLang, "Ouverture de la Radio Algérienne.", "تشغيل الإذاعة الجزائرية.", "Opening Algerian Radio.")
            }
            replies.add(replyText)
        } else if (lower.contains("lumière") || lower.contains("lumiere") || lower.contains("ambiance") ||
            lower.contains("أضواء") || lower.contains("اضاءة") || lower.contains("ambient")
        ) {
            actions.add(VoiceAction("open_ambient"))
            replies.add(localized(voiceLang, "Ouverture des réglages lumière d'ambiance.", "فتح إعدادات الإضاءة المحيطية.", "Opening ambient lighting."))
        } else if (lower.contains("égaliseur") || lower.contains("egaliseur") || lower.contains("equalizer") ||
            lower.contains("sono") || lower.contains("basses") || lower.contains("صوت")
        ) {
            actions.add(VoiceAction("open_equalizer"))
            replies.add(localized(voiceLang, "Ouverture de l'égaliseur sono.", "فتح معادل الصوت.", "Opening sound equalizer."))
        } else if (lower.contains("wilaya") || lower.contains("maps alg") || lower.contains("carte alg") ||
            lower.contains("gps alg") || lower.contains("خريطة الجزائر") || lower.contains("الولايات")
        ) {
            actions.add(VoiceAction("open_algeria_maps"))
            replies.add(localized(voiceLang, "Ouverture de Maps Algérie 58 wilayas.", "فتح خرائط الجزائر.", "Opening Algeria Maps."))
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
        // Remove common app markers & surrounding French/Arabic/English prepositions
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
        // Guard against leftover single filler words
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

        // 1. Calls (FR / AR / Darija / EN)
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
                replies.add(
                    localized(
                        voiceLang,
                        "Appel vers $target.",
                        "جاري الاتصال بـ $target.",
                        "Calling $target."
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
                        localized(
                            voiceLang,
                            "Recherche $label : $query.",
                            "جاري البحث في $label عن $query.",
                            "Searching $label for $query."
                        )
                    } else {
                        localized(
                            voiceLang,
                            "Ouverture de $label.",
                            "جاري فتح $label.",
                            "Opening $label."
                        )
                    }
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
