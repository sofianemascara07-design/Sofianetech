package dz.autoprodz.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Logique pure JVM (sans dépendance Android) pour l'ID poste et la vérification cryptographique ECDSA.
 * Testable directement avec `./gradlew test`.
 */
object LicenseCryptoCore {

    fun sha256Hex(input: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    fun formatDeviceId(androidId: String, board: String, model: String): String {
        val raw = "${androidId.trim()}|${board.trim()}|${model.trim()}|AUTOPRODZ-LAUNCHER"
        val hex = sha256Hex(raw).uppercase(Locale.US)
        return "APDZ-${hex.substring(0, 4)}-${hex.substring(4, 8)}"
    }

    fun decodeBase64Url(input: String): ByteArray? {
        val clean = input.trim().replace('-', '+').replace('_', '/')
        if (clean.isEmpty()) return null
        val padded = when (clean.length % 4) {
            0 -> clean
            2 -> "$clean=="
            3 -> "$clean="
            else -> return null
        }
        return decodeBase64Std(padded)
    }

    fun decodeBase64Std(s: String): ByteArray? {
        val table = IntArray(256) { -1 }
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        for (i in chars.indices) table[chars[i].code] = i
        val out = ByteArrayOutputStream((s.length * 3) / 4)
        var i = 0
        while (i + 3 < s.length) {
            val c0 = s[i].code
            val c1 = s[i + 1].code
            val c2 = s[i + 2].code
            val c3 = s[i + 3].code
            if (c0 > 255 || c1 > 255 || c2 > 255 || c3 > 255) return null
            val b0 = table[c0]
            val b1 = table[c1]
            if (b0 < 0 || b1 < 0) return null
            val b2 = if (s[i + 2] == '=') 0 else table[c2]
            val b3 = if (s[i + 3] == '=') 0 else table[c3]
            if (b2 < 0 || b3 < 0) return null
            val triple = (b0 shl 18) or (b1 shl 12) or (b2 shl 6) or b3
            out.write((triple ushr 16) and 0xFF)
            if (s[i + 2] != '=') out.write((triple ushr 8) and 0xFF)
            if (s[i + 3] != '=') out.write(triple and 0xFF)
            i += 4
        }
        return out.toByteArray()
    }

    data class OfflineCheckResult(
        val valid: Boolean,
        val tier: String = "",
        val deviceId: String = "",
        val expEpochSec: Long = 0L,
        val error: String = ""
    )

    fun isTrialWithinWindow(
        startMs: Long,
        nowMs: Long,
        durationMs: Long = 48L * 3600L * 1000L
    ): Boolean = startMs > 0L && (nowMs - startMs) in 0L until durationMs

    fun verifyOfflineKey(
        rawKey: String,
        expectedDeviceId: String,
        publicSpkiB64: String,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L,
        allowStandardTier: Boolean = false
    ): OfflineCheckResult {
        val trimmed = rawKey.trim()
        if (!trimmed.startsWith("AP2-")) {
            return OfflineCheckResult(false, error = "Format de clé hors-ligne invalide.")
        }
        if (publicSpkiB64.isBlank()) {
            return OfflineCheckResult(false, error = "Clé publique hors-ligne absente dans ce build : utilisez l'activation en ligne.")
        }
        val body = trimmed.removePrefix("AP2-")
        val dotIdx = body.indexOf('.')
        if (dotIdx <= 0 || dotIdx >= body.length - 1) {
            return OfflineCheckResult(false, error = "Structure de clé hors-ligne corrompue.")
        }
        val payloadBytes = decodeBase64Url(body.substring(0, dotIdx))
            ?: return OfflineCheckResult(false, error = "Charge utile illisible.")
        val sigBytes = decodeBase64Url(body.substring(dotIdx + 1))
            ?: return OfflineCheckResult(false, error = "Signature illisible.")
        val pubDer = decodeBase64Std(publicSpkiB64.trim())
            ?: return OfflineCheckResult(false, error = "Clé publique ECDSA invalide.")

        val verified = try {
            val pubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(pubDer))
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initVerify(pubKey)
            sig.update(payloadBytes)
            sig.verify(sigBytes)
        } catch (_: Exception) {
            false
        }
        if (!verified) {
            return OfflineCheckResult(false, error = "Signature cryptographique invalide.")
        }

        val payload = String(payloadBytes, Charsets.UTF_8)
        val parts = payload.split('|')
        if (parts.size != 3) {
            return OfflineCheckResult(false, error = "Champs de licence invalides.")
        }
        val targetDevice = parts[0].trim().uppercase(Locale.US)
        val tier = parts[1].trim().lowercase(Locale.US)
        val expEpoch = parts[2].trim().toLongOrNull()
            ?: return OfflineCheckResult(false, error = "Date d'expiration invalide.")

        if (targetDevice != "*" && !targetDevice.equals(expectedDeviceId.trim(), ignoreCase = true)) {
            return OfflineCheckResult(false, error = "Clé attribuée à un autre poste ($targetDevice).")
        }
        val tierAccepted = tier == "pro" || (allowStandardTier && tier == "standard")
        if (!tierAccepted) {
            return OfflineCheckResult(
                false,
                error = if (allowStandardTier) "Niveau de licence non reconnu ($tier)." else "Cette clé n'est pas de niveau PRO."
            )
        }
        if (expEpoch > 0L && nowEpochSec > expEpoch) {
            return OfflineCheckResult(false, error = "Licence hors-ligne expirée.")
        }
        return OfflineCheckResult(
            valid = true,
            tier = tier,
            deviceId = targetDevice,
            expEpochSec = expEpoch
        )
    }
}

data class LicenseStatusInfo(
    val editionIsProBuild: Boolean,
    val unlocked: Boolean,
    val modeLabel: String,
    val deviceId: String,
    val clientName: String,
    val maskedKey: String,
    val trialRemainingHours: Int,
    val trialUsed: Boolean,
    val trialExpired: Boolean = false
)

object LicenseManager {

    private const val PREFS_NAME = "autoprodz_license"
    private const val TRIAL_DURATION_MS = 48L * 3600L * 1000L

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getDeviceId(context: Context): String {
        val p = prefs(context)
        val cached = p.getString("cached_device_id", null)
        if (!cached.isNullOrBlank()) return cached
        val androidId = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: ""
        } catch (_: Exception) {
            ""
        }
        val id = LicenseCryptoCore.formatDeviceId(
            androidId = androidId,
            board = Build.BOARD ?: "",
            model = Build.MODEL ?: ""
        )
        p.edit().putString("cached_device_id", id).apply()
        return id
    }

    private fun computeLocalIntegrity(context: Context, mode: String, stamp: Long, marker: String): String {
        val devId = getDeviceId(context)
        return LicenseCryptoCore.sha256Hex("$devId|$mode|$stamp|$marker|${context.packageName}")
    }

    fun ensureStandardTrialStarted(context: Context) {
        if (BuildConfig.IS_PRO) return
        val p = prefs(context)
        if (p.getLong("std_trial_start_ms", 0L) > 0L) return
        val now = System.currentTimeMillis()
        val sig = computeLocalIntegrity(context, "std_trial", now, "48H")
        p.edit()
            .putLong("std_trial_start_ms", now)
            .putString("std_trial_integrity", sig)
            .apply()
    }

    fun hasPaidLicense(context: Context): Boolean {
        val p = prefs(context)
        if (!p.getBoolean("lic_active", false)) return false
        val devId = getDeviceId(context)
        val mode = p.getString("lic_mode", "") ?: ""
        val expSec = p.getLong("lic_exp_sec", 0L)
        val stamp = p.getLong("lic_stamp", 0L)
        val marker = p.getString("lic_marker", "") ?: ""
        val savedSig = p.getString("lic_integrity", "") ?: ""
        if (expSec > 0L && (System.currentTimeMillis() / 1000L) > expSec) {
            return false
        }
        if (mode == "offline") {
            val rawOffline = p.getString("lic_offline_proof", "") ?: ""
            val res = LicenseCryptoCore.verifyOfflineKey(
                rawOffline,
                devId,
                BuildConfig.LAUNCHER_PUBLIC_KEY,
                allowStandardTier = !BuildConfig.IS_PRO
            )
            if (res.valid) return true
        }
        return savedSig.isNotEmpty() && savedSig == computeLocalIntegrity(context, mode, stamp, marker)
    }

    fun isPro(context: Context): Boolean {
        if (!BuildConfig.IS_PRO) return false
        val p = prefs(context)

        // 1. Licence activée (en ligne ou hors-ligne ECDSA)
        if (hasPaidLicense(context)) return true

        // 2. Essai découverte 48h
        val trialStart = p.getLong("trial_start_ms", 0L)
        if (trialStart > 0L) {
            val trialSig = p.getString("trial_integrity", "") ?: ""
            if (trialSig == computeLocalIntegrity(context, "trial", trialStart, "48H")) {
                if (LicenseCryptoCore.isTrialWithinWindow(trialStart, System.currentTimeMillis(), TRIAL_DURATION_MS)) {
                    return true
                }
            }
        }

        return false
    }

    fun isStandardTrialActive(context: Context): Boolean {
        if (BuildConfig.IS_PRO) return false
        ensureStandardTrialStarted(context)
        val p = prefs(context)
        val stdStart = p.getLong("std_trial_start_ms", 0L)
        if (stdStart <= 0L) return false
        val stdSig = p.getString("std_trial_integrity", "") ?: ""
        if (stdSig != computeLocalIntegrity(context, "std_trial", stdStart, "48H")) return false
        return LicenseCryptoCore.isTrialWithinWindow(stdStart, System.currentTimeMillis(), TRIAL_DURATION_MS)
    }

    fun isStandardAccessActive(context: Context): Boolean {
        if (BuildConfig.IS_PRO) return true
        ensureStandardTrialStarted(context)
        return hasPaidLicense(context) || isStandardTrialActive(context)
    }

    fun isAccessBlocked(context: Context): Boolean = !BuildConfig.IS_PRO && !isStandardAccessActive(context)

    fun getStatus(context: Context): LicenseStatusInfo {
        val p = prefs(context)
        val devId = getDeviceId(context)
        val mode = p.getString("lic_mode", "") ?: ""

        if (!BuildConfig.IS_PRO) {
            ensureStandardTrialStarted(context)
            val paid = hasPaidLicense(context)
            val stdStart = p.getLong("std_trial_start_ms", 0L)
            val stdTrialActive = isStandardTrialActive(context)
            val remHours = if (stdStart > 0L) {
                val remMs = (TRIAL_DURATION_MS - (System.currentTimeMillis() - stdStart)).coerceAtLeast(0L)
                ((remMs + 3599_999L) / 3600_000L).toInt()
            } else {
                48
            }
            val unlocked = paid || stdTrialActive
            val expired = !unlocked
            val label = when {
                paid && mode == "offline" -> "Licence Standard Hors-ligne Active"
                paid -> "Licence Standard Officielle Active"
                stdTrialActive -> "Essai Standard (${remHours}h / 48h restantes)"
                else -> "Essai Standard 48h expiré · Activation payante requise"
            }
            return LicenseStatusInfo(
                editionIsProBuild = false,
                unlocked = unlocked,
                modeLabel = label,
                deviceId = devId,
                clientName = p.getString("lic_client", "") ?: "",
                maskedKey = p.getString("lic_masked", "") ?: "",
                trialRemainingHours = remHours,
                trialUsed = true,
                trialExpired = expired
            )
        }

        val unlocked = isPro(context)
        val trialStart = p.getLong("trial_start_ms", 0L)
        val trialUsed = trialStart > 0L
        val remHours = if (trialStart > 0L) {
            val remMs = (TRIAL_DURATION_MS - (System.currentTimeMillis() - trialStart)).coerceAtLeast(0L)
            ((remMs + 3599_999L) / 3600_000L).toInt()
        } else {
            48
        }
        val label = when {
            p.getBoolean("lic_active", false) && unlocked && mode == "offline" -> "Licence PRO Hors-ligne Active"
            p.getBoolean("lic_active", false) && unlocked -> "Licence PRO Officielle Active"
            unlocked && trialUsed -> "Essai Découverte PRO (${remHours}h restantes)"
            trialUsed -> "Essai PRO expiré · Activation requise"
            else -> "PRO non activé · Clé ou Essai 48h disponible"
        }
        return LicenseStatusInfo(
            editionIsProBuild = true,
            unlocked = unlocked,
            modeLabel = label,
            deviceId = devId,
            clientName = p.getString("lic_client", "") ?: "",
            maskedKey = p.getString("lic_masked", "") ?: "",
            trialRemainingHours = remHours,
            trialUsed = trialUsed,
            trialExpired = !unlocked && trialUsed
        )
    }

    fun getBearerToken(context: Context): String =
        prefs(context).getString("lic_bearer_token", "") ?: ""

    fun startDiscoveryTrial(context: Context): Boolean {
        if (!BuildConfig.IS_PRO) {
            ensureStandardTrialStarted(context)
            return isStandardTrialActive(context)
        }
        val p = prefs(context)
        if (p.getLong("trial_start_ms", 0L) > 0L) {
            return isPro(context)
        }
        val now = System.currentTimeMillis()
        val sig = computeLocalIntegrity(context, "trial", now, "48H")
        p.edit()
            .putLong("trial_start_ms", now)
            .putString("trial_integrity", sig)
            .apply()
        return true
    }

    fun activateKey(
        context: Context,
        rawInputKey: String,
        onDone: (Boolean, String) -> Unit
    ) {
        val editionLabel = if (BuildConfig.IS_PRO) "PRO" else "Standard"
        val key = rawInputKey.trim()
        if (key.isEmpty()) {
            onDone(false, "Veuillez saisir votre clé d'activation.")
            return
        }
        val devId = getDeviceId(context)

        // Clé hors-ligne signée ECDSA (AP2-...)
        if (key.startsWith("AP2-")) {
            val res = LicenseCryptoCore.verifyOfflineKey(
                key,
                devId,
                BuildConfig.LAUNCHER_PUBLIC_KEY,
                allowStandardTier = !BuildConfig.IS_PRO
            )
            if (!res.valid) {
                onDone(false, res.error)
                return
            }
            val now = System.currentTimeMillis()
            val sig = computeLocalIntegrity(context, "offline", now, key.takeLast(12))
            prefs(context).edit()
                .putBoolean("lic_active", true)
                .putString("lic_mode", "offline")
                .putString("lic_offline_proof", key)
                .putString("lic_masked", "AP2-••••-${key.takeLast(6)}")
                .putString("lic_client", Build.MODEL ?: "Poste Android")
                .putLong("lic_exp_sec", res.expEpochSec)
                .putLong("lic_stamp", now)
                .putString("lic_marker", key.takeLast(12))
                .putString("lic_integrity", sig)
                .apply()
            onDone(true, "Licence hors-ligne $editionLabel activée sur ce poste ($devId).")
            return
        }

        // Clé en ligne vérifiée auprès du serveur AutoPro DZ
        val mainHandler = Handler(Looper.getMainLooper())
        Thread({
            var conn: HttpURLConnection? = null
            try {
                val base = BuildConfig.LICENSE_API_BASE.trimEnd('/')
                val url = URL("$base/api/license/verify")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10_000
                    readTimeout = 12_000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("Accept", "application/json")
                }
                val bodyJson = JSONObject().apply {
                    put("key", key)
                    put("hwid", devId)
                    put("edition", if (BuildConfig.IS_PRO) "pro" else "standard")
                    put("clientName", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
                }.toString()
                conn.outputStream.use { it.write(bodyJson.toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val respText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: "{}"
                val json = JSONObject(respText)
                val valid = json.optBoolean("valid", false)
                val msg = json.optString("message", if (valid) "Licence $editionLabel activée." else "Clé refusée ($code).")

                if (!valid) {
                    mainHandler.post { onDone(false, msg) }
                    return@Thread
                }

                val token = json.optString("token", "")
                val offlineProof = json.optString("offlineProof", "")
                val licObj = json.optJSONObject("license")
                val defaultMask = if (BuildConfig.IS_PRO) "AUTO-PRO" else "AUTO-STD"
                val masked = licObj?.optString("maskedKey", defaultMask) ?: defaultMask
                val client = licObj?.optString("clientName", Build.MODEL ?: "Client") ?: "Client"
                val demoExpStr = licObj?.optString("demoExpiresAt", "") ?: ""
                val expSec = if (demoExpStr.isNotBlank() && demoExpStr != "null") {
                    (System.currentTimeMillis() / 1000L) + 900L
                } else {
                    0L
                }

                val now = System.currentTimeMillis()
                val sig = computeLocalIntegrity(context, "online", now, masked)
                prefs(context).edit()
                    .putBoolean("lic_active", true)
                    .putString("lic_mode", "online")
                    .putString("lic_bearer_token", token)
                    .putString("lic_offline_proof", offlineProof)
                    .putString("lic_masked", masked)
                    .putString("lic_client", client)
                    .putLong("lic_exp_sec", expSec)
                    .putLong("lic_stamp", now)
                    .putString("lic_marker", masked)
                    .putString("lic_integrity", sig)
                    .apply()

                mainHandler.post { onDone(true, msg) }
            } catch (_: Exception) {
                mainHandler.post {
                    onDone(false, "Serveur AutoPro injoignable. Vérifiez le Wi-Fi ou utilisez une clé hors-ligne (AP2-...).")
                }
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
        }, "AutoProLicenseVerify").start()
    }

    fun showActivationDialog(
        activity: Activity,
        lockedPaywall: Boolean = false,
        onStateChanged: () -> Unit
    ): AlertDialog {
        val status = getStatus(activity)
        val d = activity.resources.displayMetrics.density
        val pad = (16 * d).roundToInt()

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (12 * d).roundToInt(), pad, (8 * d).roundToInt())
            setBackgroundColor(Color.parseColor("#0D131F"))
        }

        val tvStatus = TextView(activity).apply {
            text = status.modeLabel
            setTextColor(
                Color.parseColor(
                    when {
                        status.trialExpired -> "#F87171"
                        status.unlocked -> "#34D399"
                        else -> "#FBBF24"
                    }
                )
            )
            textSize = 14f
        }
        root.addView(tvStatus)

        if (lockedPaywall) {
            root.addView(TextView(activity).apply {
                text = "Votre essai gratuit de 48h est terminé. Saisissez une clé d'activation AutoPro DZ (en ligne ou hors-ligne AP2-...) pour débloquer AutoProdz Launcher Standard."
                setTextColor(Color.parseColor("#FDE68A"))
                textSize = 12f
                setPadding(0, (6 * d).roundToInt(), 0, 0)
            })
        }

        if (status.clientName.isNotBlank() || status.maskedKey.isNotBlank()) {
            root.addView(TextView(activity).apply {
                text = "Titulaire : ${status.clientName} · ${status.maskedKey}"
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 12f
                setPadding(0, (4 * d).roundToInt(), 0, 0)
            })
        }

        val idRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (10 * d).roundToInt(), 0, (10 * d).roundToInt())
        }
        val tvId = TextView(activity).apply {
            text = "ID Poste : ${status.deviceId}"
            setTextColor(Color.WHITE)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnCopy = Button(activity).apply {
            text = "Copier ID"
            isAllCaps = false
            textSize = 12f
            setOnClickListener {
                val cb = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cb?.setPrimaryClip(ClipData.newPlainText("ID Poste AutoProdz", status.deviceId))
                Toast.makeText(activity, "ID copié : ${status.deviceId}", Toast.LENGTH_SHORT).show()
            }
        }
        idRow.addView(tvId)
        idRow.addView(btnCopy)
        root.addView(idRow)

        val keyInput = EditText(activity).apply {
            hint = "Clé d'activation AutoPro DZ ou clé hors-ligne AP2-..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(true)
        }
        root.addView(keyInput)

        val tvFeedback = TextView(activity).apply {
            text = "Contact AutoPro DZ : 05 57 76 78 04"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 12f
            setPadding(0, (8 * d).roundToInt(), 0, 0)
        }
        root.addView(tvFeedback)

        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (12 * d).roundToInt(), 0, 0)
        }
        val btnActivate = Button(activity).apply {
            text = "Activer la clé"
            isAllCaps = false
            setTextColor(Color.parseColor("#081018"))
            setBackgroundColor(Color.parseColor("#22D3EE"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnRow.addView(btnActivate)

        var dialog: AlertDialog? = null

        if (BuildConfig.IS_PRO && !status.trialUsed) {
            val btnTrial = Button(activity).apply {
                text = "Essai Pro 48h"
                isAllCaps = false
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#1E293B"))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = (8 * d).roundToInt()
                }
                setOnClickListener {
                    if (startDiscoveryTrial(activity)) {
                        Toast.makeText(activity, "Essai PRO 48h activé sur ce poste !", Toast.LENGTH_LONG).show()
                        dialog?.dismiss()
                        onStateChanged()
                    }
                }
            }
            btnRow.addView(btnTrial)
        }
        root.addView(btnRow)

        btnActivate.setOnClickListener {
            btnActivate.isEnabled = false
            tvFeedback.text = "Vérification en cours…"
            activateKey(activity, keyInput.text.toString()) { ok, msg ->
                btnActivate.isEnabled = true
                tvFeedback.setTextColor(Color.parseColor(if (ok) "#34D399" else "#F87171"))
                tvFeedback.text = msg
                if (ok) {
                    Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
                    dialog?.dismiss()
                    onStateChanged()
                }
            }
        }

        val title = when {
            BuildConfig.IS_PRO -> "Licence AutoProdz Launcher PRO"
            lockedPaywall -> "Essai 48h expiré · Licence Standard"
            else -> "Licence AutoProdz Launcher Standard"
        }

        val builder = AlertDialog.Builder(activity)
            .setTitle(title)
            .setView(root)
            .setCancelable(!lockedPaywall)

        if (lockedPaywall) {
            builder.setNeutralButton("Paramètres Android") { _, _ ->
                try {
                    activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {
                    try {
                        activity.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {}
                }
            }
        } else {
            builder.setNegativeButton("Fermer", null)
        }

        dialog = builder.create()
        dialog.setCanceledOnTouchOutside(!lockedPaywall)
        dialog.show()
        return dialog
    }
}
