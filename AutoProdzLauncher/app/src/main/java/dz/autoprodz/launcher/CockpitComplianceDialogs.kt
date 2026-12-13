package dz.autoprodz.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.net.Uri
import android.widget.Toast
import java.util.Locale

object SpeedSafetyGuard {
    const val MOVING_THRESHOLD_KMH = 5

    fun currentSpeedKmh(obdSpeedKmh: Int?, gpsSpeedKmh: Int?): Int =
        (obdSpeedKmh ?: gpsSpeedKmh ?: 0).coerceAtLeast(0)

    fun isVehicleMoving(obdSpeedKmh: Int?, gpsSpeedKmh: Int?): Boolean =
        currentSpeedKmh(obdSpeedKmh, gpsSpeedKmh) >= MOVING_THRESHOLD_KMH

    fun blockIfMoving(
        context: Context,
        obdSpeedKmh: Int?,
        gpsSpeedKmh: Int?
    ): Boolean {
        val spd = currentSpeedKmh(obdSpeedKmh, gpsSpeedKmh)
        if (spd < MOVING_THRESHOLD_KMH) return false
        Toast.makeText(
            context,
            context.getString(R.string.driving_lock_banner, spd),
            Toast.LENGTH_LONG
        ).show()
        return true
    }
}

object CockpitLocaleHelper {
    private const val PREF_LANG = "cockpit_lang_code"

    fun getSavedLanguage(prefs: SharedPreferences): String =
        prefs.getString(PREF_LANG, "auto") ?: "auto"

    fun applyLocale(context: Context, prefs: SharedPreferences): Context {
        val code = getSavedLanguage(prefs)
        val locale = when (code) {
            "fr" -> Locale.FRENCH
            "ar" -> Locale("ar")
            "en" -> Locale.ENGLISH
            else -> return context
        }
        Locale.setDefault(locale)
        val cfg = Configuration(context.resources.configuration)
        cfg.setLocale(locale)
        cfg.setLayoutDirection(locale)
        @Suppress("DEPRECATION")
        context.resources.updateConfiguration(cfg, context.resources.displayMetrics)
        return context
    }

    fun showLanguagePicker(activity: Activity, prefs: SharedPreferences, onChanged: () -> Unit) {
        val options = arrayOf(
            activity.getString(R.string.lang_system),
            activity.getString(R.string.lang_fr),
            activity.getString(R.string.lang_ar),
            activity.getString(R.string.lang_en)
        )
        val codes = arrayOf("auto", "fr", "ar", "en")
        val current = getSavedLanguage(prefs)
        val checkedIdx = codes.indexOf(current).coerceAtLeast(0)

        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.lang_selector_title))
            .setSingleChoiceItems(options, checkedIdx) { dlg, which ->
                prefs.edit().putString(PREF_LANG, codes[which]).apply()
                dlg.dismiss()
                onChanged()
            }
            .setNegativeButton(activity.getString(R.string.btn_close), null)
            .show()
    }
}

object CockpitComplianceDialogs {

    fun showCompatibilityDialog(activity: Activity) {
        val check = HeadUnitProfileManager.inspectCurrentDevice(activity)
        val p = check.profile
        val statusBadge = when (p.status) {
            HeadUnitValidationStatus.VALIDATED -> "VALIDÉ ✓"
            HeadUnitValidationStatus.BLOCKED -> "BLOQUÉ ✕"
            HeadUnitValidationStatus.UNVALIDATED -> "NON VALIDÉ (Mode Standard A+B) ⚠"
        }
        val msg = buildString {
            append("Profil détecté : ${p.label}\n")
            append("Statut : $statusBadge\n\n")
            append("Matériel : ${check.manufacturer} ${check.model} (${check.board})\n")
            append("Android SDK : ${check.sdkInt} · Résolution : ${check.widthPx}×${check.heightPx} (${check.densityDpi} dpi)\n")
            append("Accueil HOME actuel : ${check.currentHomePkg}\n")
            append("Services Google (GMS) : ${if (check.hasGms) "Présents" else "Absents"}\n")
            append("Remplacement HOME : ${if (p.homeReplaceable) "Oui" else "Verrouillé / Non vérifié"}\n\n")
            append("Architecture 3 couches :\n")
            append("• Couche A (Android standard) : Active\n")
            append("• Couche B (OBD-II ELM327 lecture seule) : Active\n")
            append("• Couche C (Profil matériel) : ${p.id}\n")
            if (p.engineNotes.isNotBlank()) {
                append("\nNote moteur : ${p.engineNotes}\n")
            }
            if (p.warningMessage.isNotBlank()) {
                append("\n⚠ ${p.warningMessage}")
            }
        }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.compat_title))
            .setMessage(msg)
            .setPositiveButton("OK", null)
            .setNeutralButton("AutoPro Pont & Studio") { _, _ ->
                openAutoProStudioOrHelp(activity)
            }
            .show()
    }

    fun showCreditsDialog(activity: Activity) {
        val body = buildString {
            append("AutoProdz Cockpit Launcher · v${BuildConfig.VERSION_NAME}\n\n")
            append("Visuels véhicules :\n")
            append("• Modèles de voitures réels studio intégrés (Geely Coolray, VW Golf 8 R, Renault Megane, Peugeot 3008, Chery Tiggo 8, Mercedes AMG, Dacia Duster).\n")
            append("• Photos personnalisées importées par l'utilisateur ou pack sous licence vérifiée (vehicle_images.py).\n")
            append("• Diagnostic OBD-II strictement en lecture seule (Modes 01 / 03 / 06 / 07 / 09).\n\n")
            append(activity.getString(R.string.credits_disclaimer))
        }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.credits_title))
            .setMessage(body)
            .setPositiveButton("OK", null)
            .show()
    }

    fun openAutoProStudioOrHelp(activity: Activity) {
        val studioPkg = "dz.autopro.cockpitstudio"
        val launch = try {
            activity.packageManager.getLaunchIntentForPackage(studioPkg)
        } catch (_: Exception) {
            null
        }
        if (launch != null) {
            try {
                activity.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {}
        }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.pont_studio_help))
            .setMessage(
                "AutoPro Cockpit Studio & Pont permet d'installer et de traduire AutoProdz Launcher sur les autoradios Geely Coolray Super Max, Livan et Android via ADB Wi-Fi (:5555).\n\n" +
                    "• Ouvrez AutoPro Cockpit Studio sur votre téléphone Android.\n" +
                    "• Activez ADB Wi-Fi sur l'autoradio.\n" +
                    "• Utilisez l'onglet Pont pour déployer l'APK et collecter le profil diag_compat.sh."
            )
            .setPositiveButton("OK", null)
            .setNeutralButton("Site AutoPro DZ") { _, _ ->
                try {
                    activity.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://autoprodz-a7071.web.app"))
                    )
                } catch (_: Exception) {}
            }
            .show()
    }
}
