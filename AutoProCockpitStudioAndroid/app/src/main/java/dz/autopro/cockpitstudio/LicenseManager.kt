package dz.autopro.cockpitstudio

import android.content.Context
import android.os.Build
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest

data class LicenseState(
    val valid: Boolean = false,
    val hwid: String = "",
    val token: String = "",
    val clientName: String = "",
    val maskedKey: String = "",
    val tier: String = "",
    val tierLabel: String = "",
    val isAdmin: Boolean = false,
    val statusMessage: String = "Licence non activée",
    val lastCheckedMs: Long = 0L,
    val globalDownloadsEnabled: Boolean = true
)

data class CloudBatchOutcome(
    val translations: Map<String, String> = emptyMap(),
    val httpCode: Int = 0,
    val errorReason: String? = null,
    val rejectedRegexCount: Int = 0,
    val rejectedDetails: List<String> = emptyList(),
    val fallbackPrefixCount: Int = 0,
    val providerNotes: String = "",
    val attemptsUsed: Int = 1,
    val authRejected: Boolean = false,
    val bodyTooLarge: Boolean = false,
    val serverSleepingOrTimeout: Boolean = false,
    val aiUnavailableOnServer: Boolean = false
)

class LicenseManager(private val context: Context) {

    companion object {
        private const val PREFS_NAME = "autopro_cockpit_studio_lic"
        private const val SEAL_PEPPER = "AUTOPRO-COCKPIT-STUDIO-V2-HWID-SEAL"
        private const val OFFLINE_GRACE_MS = 7L * 24L * 3600L * 1000L

        fun parseAndVerifyCloudResponse(
            keyToSource: Map<String, String>,
            json: JSONObject,
            targetLang: TargetLang,
            httpCode: Int,
            attemptsUsed: Int = 1
        ): CloudBatchOutcome {
            val notes = json.optString("notes", "").trim()
            val provider = json.optJSONObject("aiVerification")
                ?.optString("provider", "")
                ?.trim()
                .orEmpty()
            val translatedObj = json.optJSONObject("translatedStrings")
                ?: return CloudBatchOutcome(
                    httpCode = httpCode,
                    errorReason = "Réponse JSON invalide (champ translatedStrings absent, HTTP $httpCode)${if (notes.isNotEmpty()) " · $notes" else ""}",
                    providerNotes = notes,
                    attemptsUsed = attemptsUsed
                )

            val result = HashMap<String, String>(keyToSource.size)
            val rejectedDetails = ArrayList<String>()
            var rejectedRegexCount = 0
            var fallbackPrefixCount = 0

            val keys = translatedObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val src = keyToSource[k] ?: continue
                val rawDst = translatedObj.optString(k, "")
                    .replace("\r\n", "\n")
                    .replace("\r", "\n")
                val dst = rawDst.trim(' ', '\t')
                if (dst.isBlank()) continue
                // Rejeter le marqueur de repli sans IA "[Français] ..." ou les chaînes restées en chinois
                if (dst.startsWith("[${targetLang.apiName}]") || RegexParityGuard.containsCjk(dst)) {
                    fallbackPrefixCount++
                    continue
                }
                val cleanDst = RegexParityGuard.sanitizeTranslation(dst)
                val parity = RegexParityGuard.verifyParity(src, cleanDst)
                if (!parity.first) {
                    rejectedRegexCount++
                    if (rejectedDetails.size < 3) {
                        rejectedDetails.add("${src.take(24)} (${parity.second})")
                    }
                    continue
                }
                result[src] = cleanDst
            }

            var aiUnavailableOnServer = false
            var errorReason: String? = null
            if (result.isEmpty()) {
                if (fallbackPrefixCount > 0 && provider == "offline-verified-rules") {
                    aiUnavailableOnServer = true
                    errorReason = "IA serveur indisponible ($fallbackPrefixCount repli(s) [${targetLang.apiName}]) : ${notes.ifBlank { "clé IA ou modèle Gemini indisponible sur Render" }}"
                } else if (fallbackPrefixCount > 0) {
                    errorReason = "Cloud a retourné $fallbackPrefixCount texte(s) non traduit(s)${if (notes.isNotEmpty()) " · $notes" else ""}"
                } else if (rejectedRegexCount > 0) {
                    errorReason = "Lot rejeté par RegexParity ($rejectedRegexCount rejet(s) : ${rejectedDetails.firstOrNull().orEmpty()})"
                } else {
                    errorReason = "Réponse Cloud vide (0 traduction valide, HTTP $httpCode)${if (notes.isNotEmpty()) " · $notes" else ""}"
                }
            }

            return CloudBatchOutcome(
                translations = result,
                httpCode = httpCode,
                errorReason = errorReason,
                rejectedRegexCount = rejectedRegexCount,
                rejectedDetails = rejectedDetails,
                fallbackPrefixCount = fallbackPrefixCount,
                providerNotes = notes,
                attemptsUsed = attemptsUsed,
                aiUnavailableOnServer = aiUnavailableOnServer
            )
        }
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val apiBase: String = BuildConfig.LICENSE_API_BASE.trimEnd('/')

    fun getDeviceHwid(): String {
        val cached = prefs.getString("hwid", null)
        if (!cached.isNullOrBlank()) return cached

        val androidId = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()

        val rawSeed = "android|$androidId|${Build.MANUFACTURER}|${Build.MODEL}|${Build.BOARD}|$SEAL_PEPPER"
        val digest = sha256Hex(rawSeed).uppercase()
        val hwid = "AND-${digest.substring(0, 4)}-${digest.substring(4, 8)}-${digest.substring(8, 12)}"
        prefs.edit().putString("hwid", hwid).apply()
        return hwid
    }

    fun loadCachedState(): LicenseState {
        val hwid = getDeviceHwid()
        val token = prefs.getString("token", "") ?: ""
        val clientName = prefs.getString("clientName", "") ?: ""
        val maskedKey = prefs.getString("maskedKey", "") ?: ""
        val tier = prefs.getString("tier", "") ?: ""
        val tierLabel = prefs.getString("tierLabel", "") ?: ""
        val isAdmin = prefs.getBoolean("isAdmin", false)
        val lastChecked = prefs.getLong("lastCheckedMs", 0L)
        val savedSeal = prefs.getString("seal", "") ?: ""

        if (token.isBlank() || savedSeal.isBlank()) {
            return LicenseState(valid = false, hwid = hwid, statusMessage = "Activation requise")
        }

        val expectedSeal = computeSeal(hwid, token, tier, maskedKey)
        if (savedSeal != expectedSeal) {
            clearCache("Intégrité du cache licence invalide.")
            return LicenseState(valid = false, hwid = hwid, statusMessage = "Réactivation requise")
        }

        val now = System.currentTimeMillis()
        if (tier == "demo") {
            clearCache("Le pass Démo ne permet pas l’usage du logiciel Flash commercial.")
            return LicenseState(valid = false, hwid = hwid, statusMessage = "Clé payante requise")
        }

        if (now - lastChecked > OFFLINE_GRACE_MS) {
            return LicenseState(
                valid = false,
                hwid = hwid,
                token = token,
                clientName = clientName,
                maskedKey = maskedKey,
                tier = tier,
                tierLabel = tierLabel,
                isAdmin = isAdmin,
                lastCheckedMs = lastChecked,
                statusMessage = "Vérification en ligne requise (>7j hors ligne)."
            )
        }

        return LicenseState(
            valid = true,
            hwid = hwid,
            token = token,
            clientName = clientName,
            maskedKey = maskedKey,
            tier = tier,
            tierLabel = tierLabel,
            isAdmin = isAdmin,
            lastCheckedMs = lastChecked,
            statusMessage = "Licence active (cache vérifié)"
        )
    }

    fun activate(rawKey: String, customName: String = ""): LicenseState {
        val hwid = getDeviceHwid()
        val key = rawKey.trim()
        if (key.isEmpty()) {
            return LicenseState(valid = false, hwid = hwid, statusMessage = "Saisissez votre clé AutoPro DZ.")
        }

        val defaultClient = customName.ifBlank { "Android ${Build.MANUFACTURER} ${Build.MODEL}" }
        val payload = JSONObject().apply {
            put("key", key)
            put("hwid", hwid)
            put("clientName", defaultClient)
        }

        val (code, json) = httpPostJson("/api/license/verify", payload, null, 15_000)
        if (code < 0) {
            return LicenseState(valid = false, hwid = hwid, statusMessage = json.optString("message", "Serveur injoignable"))
        }

        if (code >= 400 || !json.optBoolean("valid", false)) {
            val msg = json.optString("message").ifBlank { json.optString("error", "Clé refusée ($code)") }
            return LicenseState(valid = false, hwid = hwid, statusMessage = msg)
        }

        val lic = json.optJSONObject("license") ?: JSONObject()
        val tier = lic.optString("tier", "standard")
        val isAdmin = lic.optBoolean("isAdmin", false)
        if (tier == "demo" && !isAdmin) {
            return LicenseState(
                valid = false,
                hwid = hwid,
                statusMessage = "Pass Démo refusé : une clé abonné payante est requise."
            )
        }

        val token = json.optString("token", "")
        val clientName = lic.optString("clientName", defaultClient)
        val maskedKey = lic.optString("maskedKey", "AUTO-PRO")
        val tierLabel = lic.optString("tierLabel", "Abonné AutoPro DZ")
        val now = System.currentTimeMillis()
        val seal = computeSeal(hwid, token, tier, maskedKey)

        prefs.edit()
            .putString("hwid", hwid)
            .putString("token", token)
            .putString("clientName", clientName)
            .putString("maskedKey", maskedKey)
            .putString("tier", tier)
            .putString("tierLabel", tierLabel)
            .putBoolean("isAdmin", isAdmin)
            .putLong("lastCheckedMs", now)
            .putString("seal", seal)
            .apply()

        return LicenseState(
            valid = true,
            hwid = hwid,
            token = token,
            clientName = clientName,
            maskedKey = maskedKey,
            tier = tier,
            tierLabel = tierLabel,
            isAdmin = isAdmin,
            lastCheckedMs = now,
            statusMessage = json.optString("message", "Licence activée sur cet appareil.")
        )
    }

    fun checkSessionRemote(): LicenseState {
        val current = loadCachedState()
        if (current.token.isBlank()) return current

        val body = JSONObject().apply {
            put("connectionMode", "android_apk_studio")
            put("stabilityScore", 100)
        }

        val (code, json) = httpPostJson("/api/license/check-session", body, current.token, 10_000)
        if (code < 0) {
            return if (current.valid) {
                current.copy(statusMessage = "Mode atelier hors ligne (licence valide en cache)")
            } else {
                current.copy(statusMessage = "Serveur AutoPro injoignable")
            }
        }

        val blocked = code == 401 || code == 403 ||
            json.optBoolean("blocked", false) ||
            json.optBoolean("explicitlyRevoked", false) ||
            !json.optBoolean("valid", false)

        if (blocked) {
            val reason = json.optString("reason")
                .ifBlank { json.optString("message") }
                .ifBlank { json.optString("error", "Accès suspendu ou révoqué à distance.") }
            clearCache(reason)
            return LicenseState(valid = false, hwid = current.hwid, statusMessage = reason)
        }

        val now = System.currentTimeMillis()
        prefs.edit().putLong("lastCheckedMs", now).apply()
        return current.copy(
            valid = true,
            lastCheckedMs = now,
            statusMessage = "Connecté · Licence active"
        )
    }

    fun checkGlobalStatusEnabled(): Boolean {
        return runCatching {
            val conn = (URL("$apiBase/api/vault/cockpit-studio/status").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7_000
                readTimeout = 7_000
            }
            val code = conn.responseCode
            if (code in 200..299) {
                val txt = conn.inputStream.bufferedReader().use { it.readText() }
                JSONObject(txt).optBoolean("enabled", true)
            } else {
                true
            }
        }.getOrDefault(true)
    }

    fun translateBatchRemote(
        bearerToken: String,
        sources: List<String>,
        targetLang: TargetLang,
        appName: String = "Cockpit APK"
    ): Map<String, String> {
        return translateBatchRemoteWithDiagnostics(
            bearerToken = bearerToken,
            sources = sources,
            targetLang = targetLang,
            appName = appName,
            isFirstCall = false
        ).translations
    }

    fun translateBatchRemoteWithDiagnostics(
        bearerToken: String,
        sources: List<String>,
        targetLang: TargetLang,
        appName: String = "Cockpit APK",
        isFirstCall: Boolean = false
    ): CloudBatchOutcome {
        if (bearerToken.isBlank()) {
            return CloudBatchOutcome(
                errorReason = "Jeton de session absent (reconnectez votre licence AutoPro)",
                authRejected = true
            )
        }
        if (sources.isEmpty()) return CloudBatchOutcome()

        val sourceArr = JSONArray()
        val keyToSource = HashMap<String, String>(sources.size)
        sources.forEachIndexed { idx, txt ->
            val key = "k_$idx"
            keyToSource[key] = txt
            sourceArr.put(JSONObject().apply {
                put("key", key)
                put("text", txt)
            })
        }

        val payload = JSONObject().apply {
            put("targetLanguage", targetLang.apiName)
            put("appName", appName)
            put("sourceStrings", sourceArr)
        }

        // Premier appel plus long (65s) + 3 tentatives pour tolérer le réveil à froid de Render
        val timeoutMs = if (isFirstCall) 65_000 else 45_000
        val maxAttempts = if (isFirstCall) 3 else 2

        for (attempt in 1..maxAttempts) {
            val res = httpPostJsonDetailed("/api/translate/ai", payload, bearerToken, timeoutMs)
            val code = res.code
            val json = res.json

            if (code in 200..299) {
                val parsed = parseAndVerifyCloudResponse(keyToSource, json, targetLang, code, attempt)
                val transientAiSpike = parsed.translations.isEmpty() &&
                    parsed.aiUnavailableOnServer &&
                    attempt < maxAttempts &&
                    (parsed.providerNotes.contains("timeout", ignoreCase = true) ||
                        parsed.providerNotes.contains("abort", ignoreCase = true) ||
                        parsed.providerNotes.contains("429") ||
                        parsed.providerNotes.contains("503"))
                if (transientAiSpike) {
                    runCatching { Thread.sleep(2_500L) }
                    continue
                }
                return parsed
            }

            if (code == 401 || code == 403) {
                val msg = json.optString("message").ifBlank {
                    json.optString("error", "Jeton refusé ou accès Coffre verrouillé")
                }
                return CloudBatchOutcome(
                    httpCode = code,
                    errorReason = "Jeton refusé / accès bloqué (HTTP $code) : $msg",
                    attemptsUsed = attempt,
                    authRejected = true
                )
            }

            if (code == 413) {
                return CloudBatchOutcome(
                    httpCode = code,
                    errorReason = "Corps de requête trop gros (HTTP 413) pour ${sources.size} textes",
                    attemptsUsed = attempt,
                    bodyTooLarge = true
                )
            }

            if (code == 429) {
                val retryAfterSec = json.optInt("retryAfterSeconds", 4).coerceIn(2, 12)
                val msg = json.optString("message").ifBlank {
                    json.optString("error", "Limite de requêtes IA atteinte")
                }
                if (attempt < maxAttempts) {
                    runCatching { Thread.sleep(retryAfterSec * 1000L) }
                    continue
                }
                return CloudBatchOutcome(
                    httpCode = code,
                    errorReason = "Quota IA dépassé (HTTP 429) : $msg",
                    attemptsUsed = attempt
                )
            }

            if (code in 502..504) {
                if (attempt < maxAttempts) {
                    runCatching { Thread.sleep(if (isFirstCall) 4_000L else 3_000L) }
                    continue
                }
                return CloudBatchOutcome(
                    httpCode = code,
                    errorReason = "Serveur Render en réveil / passerelle indisponible (HTTP $code)",
                    attemptsUsed = attempt,
                    serverSleepingOrTimeout = true
                )
            }

            if (code >= 400) {
                val msg = json.optString("message").ifBlank {
                    json.optString("error", "Erreur serveur HTTP $code")
                }
                return CloudBatchOutcome(
                    httpCode = code,
                    errorReason = "HTTP $code : $msg",
                    attemptsUsed = attempt
                )
            }

            // code < 0 : timeout ou erreur réseau
            val timeoutOrWake = code == -2
            if (attempt < maxAttempts) {
                runCatching { Thread.sleep(if (isFirstCall) 4_000L else 2_500L) }
                continue
            }
            return CloudBatchOutcome(
                httpCode = code,
                errorReason = res.errorMessage ?: "Serveur injoignable",
                attemptsUsed = attempt,
                serverSleepingOrTimeout = timeoutOrWake
            )
        }

        return CloudBatchOutcome(errorReason = "Échec Cloud après $maxAttempts tentatives")
    }

    fun clearCache(reason: String = "Déconnecté") {
        val hwid = getDeviceHwid()
        prefs.edit().clear().putString("hwid", hwid).apply()
    }

    private fun computeSeal(hwid: String, token: String, tier: String, maskedKey: String): String {
        return sha256Hex("$hwid|$token|$tier|$maskedKey|$SEAL_PEPPER")
    }

    private fun sha256Hex(input: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(input.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private data class HttpPostResult(
        val code: Int,
        val json: JSONObject,
        val errorMessage: String? = null
    )

    private fun httpPostJson(
        path: String,
        body: JSONObject,
        bearerToken: String?,
        timeoutMs: Int
    ): Pair<Int, JSONObject> {
        val res = httpPostJsonDetailed(path, body, bearerToken, timeoutMs)
        return res.code to res.json
    }

    private fun httpPostJsonDetailed(
        path: String,
        body: JSONObject,
        bearerToken: String?,
        timeoutMs: Int
    ): HttpPostResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("$apiBase$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "AutoProCockpitStudioAndroid/2.0")
                if (!bearerToken.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $bearerToken")
                }
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val raw = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else {
                "{}"
            }
            val parsed = runCatching { JSONObject(raw.ifBlank { "{}" }) }
                .getOrDefault(JSONObject().put("message", raw.take(240)))
            HttpPostResult(code = code, json = parsed)
        } catch (exc: SocketTimeoutException) {
            val msg = "Délai dépassé (${timeoutMs / 1000}s) : serveur Render en veille ou réseau lent"
            HttpPostResult(code = -2, json = JSONObject().put("message", msg), errorMessage = msg)
        } catch (exc: UnknownHostException) {
            val msg = "Serveur introuvable (DNS / hors connexion)"
            HttpPostResult(code = -3, json = JSONObject().put("message", msg), errorMessage = msg)
        } catch (exc: ConnectException) {
            val msg = "Connexion refusée par le serveur AutoPro (${exc.message ?: "port fermé"})"
            HttpPostResult(code = -4, json = JSONObject().put("message", msg), errorMessage = msg)
        } catch (exc: Exception) {
            val msg = "Erreur réseau : ${exc.javaClass.simpleName} (${exc.message ?: "inconnue"})"
            HttpPostResult(code = -1, json = JSONObject().put("message", msg), errorMessage = msg)
        } finally {
            conn?.disconnect()
        }
    }
}
