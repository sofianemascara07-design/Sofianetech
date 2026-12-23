package dz.autopro.cockpitstudio.pack

import org.json.JSONArray
import org.json.JSONObject

/**
 * Type de module supporté dans `pack.json` :
 * - OVERLAY  : surcouche RRO (traduction sans risque de remplacement système)
 * - PRIV_APP : APK système dans `/system/priv-app/...` (sauvegarde obligatoire + root requis)
 * - USER_APP : application standard installée avec `-r -g`
 */
enum class PackModuleType(val rawType: String, val badgeLabel: String) {
    OVERLAY("overlay", "OVERLAY RRO"),
    PRIV_APP("priv-app", "PRIV-APP SYSTÈME"),
    USER_APP("user-app", "USER-APP");

    companion object {
        fun fromRaw(raw: String): PackModuleType = when (raw.trim().lowercase()) {
            "overlay" -> OVERLAY
            "priv-app", "priv_app", "privapp" -> PRIV_APP
            "user-app", "user_app", "userapp" -> USER_APP
            else -> throw IllegalArgumentException("Type de module inconnu : « $raw »")
        }
    }
}

data class PackModule(
    val id: String,
    val title: String,
    val type: PackModuleType,
    val targetPackage: String,
    val overlayPackage: String? = null,
    val systemPath: String? = null,
    val file: String
)

data class PackTarget(
    val id: String,
    val name: String,
    val propCheck: String,
    val expectedPrefix: String,
    val modules: List<PackModule>
)

data class CommunityPack(
    val studio: String,
    val version: String,
    val targets: List<PackTarget>
)

data class PackDeviceInfo(
    val host: String,
    val port: Int,
    val model: String,
    val firmware: String,
    val androidVersion: String,
    val propCheckKey: String,
    val propCheckValue: String,
    val expectedPrefix: String,
    val isCompatible: Boolean
)

/**
 * Parseur JSON pur Kotlin basé sur `org.json` (aucune dépendance externe ajoutée).
 */
object CommunityPackParser {

    fun parse(jsonText: String): CommunityPack {
        val root = JSONObject(jsonText.trim())
        val studio = root.optString("studio", "AutoPro Cockpit Studio").trim()
        val version = root.optString("version", "1.0.0").trim()
        val targetsArray = root.getJSONArray("targets")
        val targets = mutableListOf<PackTarget>()

        for (i in 0 until targetsArray.length()) {
            val tObj = targetsArray.getJSONObject(i)
            val modulesArray = tObj.optJSONArray("modules") ?: JSONArray()
            val modules = mutableListOf<PackModule>()

            for (j in 0 until modulesArray.length()) {
                val mObj = modulesArray.getJSONObject(j)
                val type = PackModuleType.fromRaw(mObj.getString("type"))
                val id = mObj.getString("id").trim()
                val title = mObj.getString("title").trim()
                val targetPkg = mObj.getString("target_package").trim()
                val file = mObj.getString("file").trim()
                val overlayPkg = mObj.optString("overlay_package").trim().ifEmpty { null }
                val systemPath = mObj.optString("system_path").trim().ifEmpty { null }

                require(id.isNotEmpty()) { "ID de module vide à l'index $j" }
                require(title.isNotEmpty()) { "Titre de module vide pour « $id »" }
                require(file.isNotEmpty()) { "Chemin de fichier vide pour « $id »" }
                if (type == PackModuleType.OVERLAY) {
                    require(!overlayPkg.isNullOrEmpty()) { "overlay_package requis pour « $id »" }
                }
                if (type == PackModuleType.PRIV_APP) {
                    require(!systemPath.isNullOrEmpty()) { "system_path requis pour « $id »" }
                }

                modules.add(
                    PackModule(
                        id = id,
                        title = title,
                        type = type,
                        targetPackage = targetPkg,
                        overlayPackage = overlayPkg,
                        systemPath = systemPath,
                        file = file
                    )
                )
            }

            targets.add(
                PackTarget(
                    id = tObj.getString("id").trim(),
                    name = tObj.getString("name").trim(),
                    propCheck = tObj.optString("prop_check", "ro.build.display.id").trim(),
                    expectedPrefix = tObj.optString("expected_prefix", "").trim(),
                    modules = modules
                )
            )
        }

        require(targets.isNotEmpty()) { "Le fichier pack.json ne contient aucune cible (targets)." }
        return CommunityPack(
            studio = studio,
            version = version,
            targets = targets
        )
    }
}
