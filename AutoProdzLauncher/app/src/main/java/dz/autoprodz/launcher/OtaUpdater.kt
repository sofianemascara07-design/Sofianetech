package dz.autoprodz.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.roundToInt

data class OtaReleaseInfo(
    val available: Boolean,
    val edition: String,
    val versionCode: Int,
    val versionName: String,
    val sizeBytes: Long,
    val sha256: String,
    val changelog: String,
    val downloadUrl: String
)

object OtaCore {
    fun shouldUpdate(currentVersionCode: Int, remoteVersionCode: Int): Boolean =
        remoteVersionCode > currentVersionCode

    fun resolveAbsoluteUrl(baseUrl: String, relativeOrFull: String): String {
        val trimmed = relativeOrFull.trim()
        if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) return trimmed
        val base = baseUrl.trimEnd('/')
        val path = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
        return "$base$path"
    }
}

object OtaUpdater {

    private const val PREF_LAST_CHECK = "ota_last_check_ms"
    private const val CHECK_INTERVAL_MS = 12L * 3600L * 1000L

    fun checkInBackgroundIfDue(activity: Activity) {
        val prefs = activity.getSharedPreferences("autoprodz_launcher", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val last = prefs.getLong(PREF_LAST_CHECK, 0L)
        if (now - last < CHECK_INTERVAL_MS) return
        prefs.edit().putLong(PREF_LAST_CHECK, now).apply()

        fetchLatestMeta(activity) { info ->
            if (info != null && info.available && OtaCore.shouldUpdate(BuildConfig.VERSION_CODE, info.versionCode)) {
                if (!activity.isFinishing) {
                    showUpdateAvailableDialog(activity, info)
                }
            }
        }
    }

    fun checkManually(activity: Activity) {
        val prefs = activity.getSharedPreferences("autoprodz_launcher", Context.MODE_PRIVATE)
        prefs.edit().putLong(PREF_LAST_CHECK, System.currentTimeMillis()).apply()
        Toast.makeText(activity, "Recherche de mise à jour OTA…", Toast.LENGTH_SHORT).show()

        fetchLatestMeta(activity) { info ->
            if (activity.isFinishing) return@fetchLatestMeta
            if (info == null) {
                Toast.makeText(activity, "Serveur OTA injoignable (vérifiez Internet)", Toast.LENGTH_SHORT).show()
                return@fetchLatestMeta
            }
            if (!info.available || !OtaCore.shouldUpdate(BuildConfig.VERSION_CODE, info.versionCode)) {
                AlertDialog.Builder(activity)
                    .setTitle("AutoProdz Launcher à jour")
                    .setMessage(
                        "Version installée : v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})\n" +
                            "Aucune version plus récente disponible sur le serveur."
                    )
                    .setPositiveButton("OK", null)
                    .show()
                return@fetchLatestMeta
            }
            showUpdateAvailableDialog(activity, info)
        }
    }

    private fun fetchLatestMeta(context: Context, onResult: (OtaReleaseInfo?) -> Unit) {
        val mainHandler = Handler(Looper.getMainLooper())
        val edition = if (BuildConfig.IS_PRO) "pro" else "standard"
        val base = BuildConfig.LICENSE_API_BASE.trimEnd('/')
        Thread({
            var conn: HttpURLConnection? = null
            try {
                val url = URL("$base/api/launcher/latest?edition=$edition&versionCode=${BuildConfig.VERSION_CODE}")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 8_000
                    readTimeout = 10_000
                    setRequestProperty("Accept", "application/json")
                }
                if (conn.responseCode !in 200..299) {
                    mainHandler.post { onResult(null) }
                    return@Thread
                }
                val txt = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val j = JSONObject(txt)
                val info = OtaReleaseInfo(
                    available = j.optBoolean("available", false),
                    edition = j.optString("edition", edition),
                    versionCode = j.optInt("versionCode", BuildConfig.VERSION_CODE),
                    versionName = j.optString("versionName", BuildConfig.VERSION_NAME),
                    sizeBytes = j.optLong("sizeBytes", 0L),
                    sha256 = j.optString("sha256", ""),
                    changelog = j.optString("changelog", "Nouvelle version disponible."),
                    downloadUrl = j.optString("downloadUrl", "")
                )
                mainHandler.post { onResult(info) }
            } catch (_: Exception) {
                mainHandler.post { onResult(null) }
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
        }, "AutoProOtaMeta").start()
    }

    private fun showUpdateAvailableDialog(activity: Activity, info: OtaReleaseInfo) {
        val mb = if (info.sizeBytes > 0) String.format(Locale.US, " (%.1f Mo)", info.sizeBytes / (1024f * 1024f)) else ""
        AlertDialog.Builder(activity)
            .setTitle("Mise à jour OTA disponible")
            .setMessage(
                "Nouvelle version : ${info.versionName} (build ${info.versionCode})$mb\n" +
                    "Installée : v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})\n\n" +
                    info.changelog
            )
            .setPositiveButton("Télécharger & Installer") { _, _ ->
                if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
                    AlertDialog.Builder(activity)
                        .setTitle("Autoriser l'installation")
                        .setMessage("Autorisez AutoProdz Launcher à installer les mises à jour dans les réglages Android, puis relancez la mise à jour.")
                        .setPositiveButton("Ouvrir Réglages") { _, _ ->
                            try {
                                activity.startActivity(
                                    Intent(
                                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:${activity.packageName}")
                                    )
                                )
                            } catch (_: Exception) {}
                        }
                        .setNegativeButton("Annuler", null)
                        .show()
                } else {
                    downloadAndInstall(activity, info)
                }
            }
            .setNegativeButton("Plus tard", null)
            .show()
    }

    private fun downloadAndInstall(activity: Activity, info: OtaReleaseInfo) {
        val d = activity.resources.displayMetrics.density
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            val pad = (16 * d).roundToInt()
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.parseColor("#0D131F"))
        }
        val tv = TextView(activity).apply {
            text = "Téléchargement de la mise à jour…"
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
            progress = 0
        }
        box.addView(tv)
        box.addView(bar, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (10 * d).roundToInt() })

        val dlg = AlertDialog.Builder(activity)
            .setTitle("Mise à jour AutoProdz OTA")
            .setView(box)
            .setCancelable(false)
            .create()
        dlg.show()

        val mainHandler = Handler(Looper.getMainLooper())
        Thread({
            var conn: HttpURLConnection? = null
            val outDir = File(activity.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(outDir, "autoprodz-update.apk")
            if (outFile.exists()) outFile.delete()

            try {
                val fullUrl = OtaCore.resolveAbsoluteUrl(BuildConfig.LICENSE_API_BASE, info.downloadUrl)
                conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    setRequestProperty("X-Device-Hwid", LicenseManager.getDeviceId(activity))
                    val bearer = LicenseManager.getBearerToken(activity)
                    if (bearer.isNotBlank()) {
                        setRequestProperty("Authorization", "Bearer $bearer")
                    }
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    val err = if (code == 401 || code == 403) {
                        "Licence en ligne requise pour télécharger la mise à jour PRO."
                    } else {
                        "Téléchargement refusé (HTTP $code)."
                    }
                    mainHandler.post {
                        dlg.dismiss()
                        Toast.makeText(activity, err, Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }

                val expectedSha = (conn.getHeaderField("X-AutoPro-Sha256") ?: info.sha256).trim().lowercase(Locale.US)
                val total = conn.contentLengthLong.coerceAtLeast(info.sizeBytes)
                val md = MessageDigest.getInstance("SHA-256")
                var received = 0L

                conn.inputStream.use { ins ->
                    FileOutputStream(outFile).use { fos ->
                        val buf = ByteArray(16384)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            fos.write(buf, 0, n)
                            md.update(buf, 0, n)
                            received += n
                            if (total > 0) {
                                val pct = ((received * 100L) / total).toInt().coerceIn(0, 100)
                                mainHandler.post {
                                    bar.progress = pct
                                    tv.text = "Téléchargement… $pct%"
                                }
                            }
                        }
                    }
                }

                val actualSha = md.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
                if (expectedSha.isNotEmpty() && actualSha != expectedSha) {
                    outFile.delete()
                    mainHandler.post {
                        dlg.dismiss()
                        Toast.makeText(activity, "Échec de vérification SHA-256 : fichier ignoré.", Toast.LENGTH_LONG).show()
                    }
                    return@Thread
                }

                mainHandler.post {
                    dlg.dismiss()
                    launchApkInstaller(activity, outFile)
                }
            } catch (_: Exception) {
                outFile.delete()
                mainHandler.post {
                    dlg.dismiss()
                    Toast.makeText(activity, "Erreur de téléchargement OTA.", Toast.LENGTH_LONG).show()
                }
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
        }, "AutoProOtaDownload").start()
    }

    private fun launchApkInstaller(activity: Activity, apkFile: File) {
        try {
            val uri = if (Build.VERSION.SDK_INT >= 24) {
                FileProvider.getUriForFile(activity, "${BuildConfig.APPLICATION_ID}.fileprovider", apkFile)
            } else {
                Uri.fromFile(apkFile)
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(activity, "Impossible d'ouvrir l'installateur Android.", Toast.LENGTH_LONG).show()
        }
    }
}
