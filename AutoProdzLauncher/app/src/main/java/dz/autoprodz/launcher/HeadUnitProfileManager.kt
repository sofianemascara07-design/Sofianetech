package dz.autoprodz.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import org.json.JSONObject
import java.util.Locale

enum class HeadUnitValidationStatus(val id: String) {
    VALIDATED("valide"),
    UNVALIDATED("non_valide"),
    BLOCKED("bloque")
}

data class HeadUnitProfile(
    val id: String,
    val label: String,
    val matchManufacturers: List<String>,
    val matchModels: List<String>,
    val matchBoards: List<String>,
    val androidSdkMin: Int,
    val resolution: String,
    val densityDpi: Int,
    val tabletProfile: String,
    val homeReplaceable: Boolean,
    val autostartSupported: Boolean,
    val status: HeadUnitValidationStatus,
    val engineNotes: String,
    val warningMessage: String
)

data class HeadUnitRuntimeCheck(
    val profile: HeadUnitProfile,
    val manufacturer: String,
    val model: String,
    val board: String,
    val sdkInt: Int,
    val widthPx: Int,
    val heightPx: Int,
    val densityDpi: Int,
    val currentHomePkg: String,
    val hasGms: Boolean
) {
    val requiresWarning: Boolean
        get() = profile.status != HeadUnitValidationStatus.VALIDATED
}

object HeadUnitProfileCore {

    fun parseProfiles(jsonText: String): List<HeadUnitProfile> {
        val root = JSONObject(jsonText)
        val arr = root.optJSONArray("profiles") ?: return emptyList()
        val list = mutableListOf<HeadUnitProfile>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val statusStr = o.optString("status", "non_valide").lowercase(Locale.US)
            val status = when (statusStr) {
                "valide" -> HeadUnitValidationStatus.VALIDATED
                "bloque" -> HeadUnitValidationStatus.BLOCKED
                else -> HeadUnitValidationStatus.UNVALIDATED
            }
            list.add(
                HeadUnitProfile(
                    id = o.optString("id", "generic_android_headunit"),
                    label = o.optString("label", "Poste Android"),
                    matchManufacturers = jsonStringList(o, "matchManufacturers"),
                    matchModels = jsonStringList(o, "matchModels"),
                    matchBoards = jsonStringList(o, "matchBoards"),
                    androidSdkMin = o.optInt("androidSdkMin", 21),
                    resolution = o.optString("resolution", "auto"),
                    densityDpi = o.optInt("densityDpi", 0),
                    tabletProfile = o.optString("tabletProfile", "auto"),
                    homeReplaceable = o.optBoolean("homeReplaceable", false),
                    autostartSupported = o.optBoolean("autostartSupported", false),
                    status = status,
                    engineNotes = o.optString("engineNotes", ""),
                    warningMessage = o.optString("warningMessage", "")
                )
            )
        }
        return list
    }

    fun matchProfile(
        profiles: List<HeadUnitProfile>,
        manufacturer: String,
        model: String,
        board: String
    ): HeadUnitProfile {
        val mfg = manufacturer.lowercase(Locale.US)
        val mdl = model.lowercase(Locale.US)
        val brd = board.lowercase(Locale.US)

        for (p in profiles) {
            if (p.id == "generic_android_headunit") continue
            val modelHit = p.matchModels.any { it.isNotBlank() && mdl.contains(it.lowercase(Locale.US)) }
            val boardHit = p.matchBoards.any { it.isNotBlank() && brd.contains(it.lowercase(Locale.US)) }
            val mfgHit = p.matchManufacturers.any { it.isNotBlank() && mfg.contains(it.lowercase(Locale.US)) }
            if (modelHit || boardHit || mfgHit) return p
        }
        return profiles.firstOrNull { it.id == "generic_android_headunit" }
            ?: HeadUnitProfile(
                id = "generic_android_headunit",
                label = "Poste Android Générique (Non Validé)",
                matchManufacturers = emptyList(),
                matchModels = emptyList(),
                matchBoards = emptyList(),
                androidSdkMin = 21,
                resolution = "auto",
                densityDpi = 0,
                tabletProfile = "auto",
                homeReplaceable = false,
                autostartSupported = false,
                status = HeadUnitValidationStatus.UNVALIDATED,
                engineNotes = "Couche A (Android standard) + Couche B (OBD-II ELM327 lecture seule).",
                warningMessage = "Poste non validé : fonctionnement en mode standard Couches A + B."
            )
    }

    private fun jsonStringList(obj: JSONObject, key: String): List<String> {
        val arr = obj.optJSONArray(key) ?: return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optString(i).trim()
            if (v.isNotEmpty()) out.add(v)
        }
        return out
    }
}

object HeadUnitProfileManager {

    fun loadBundledProfiles(context: Context): List<HeadUnitProfile> {
        return try {
            val txt = context.resources.openRawResource(R.raw.profils_postes)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            HeadUnitProfileCore.parseProfiles(txt)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun inspectCurrentDevice(context: Context): HeadUnitRuntimeCheck {
        val profiles = loadBundledProfiles(context)
        val mfg = Build.MANUFACTURER ?: ""
        val mdl = Build.MODEL ?: ""
        val brd = Build.BOARD ?: ""
        val matched = HeadUnitProfileCore.matchProfile(profiles, mfg, mdl, brd)

        val dm = context.resources.displayMetrics
        val homePkg = try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val info = context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
            info?.activityInfo?.packageName ?: "inconnu"
        } catch (_: Exception) {
            "inconnu"
        }
        val hasGms = try {
            context.packageManager.getPackageInfo("com.google.android.gms", 0)
            true
        } catch (_: Exception) {
            false
        }

        return HeadUnitRuntimeCheck(
            profile = matched,
            manufacturer = mfg,
            model = mdl,
            board = brd,
            sdkInt = Build.VERSION.SDK_INT,
            widthPx = dm.widthPixels,
            heightPx = dm.heightPixels,
            densityDpi = dm.densityDpi,
            currentHomePkg = homePkg,
            hasGms = hasGms
        )
    }
}
