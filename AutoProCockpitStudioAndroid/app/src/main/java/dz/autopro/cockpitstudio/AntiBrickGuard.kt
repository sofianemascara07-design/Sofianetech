package dz.autopro.cockpitstudio

import android.os.Build

data class SystemSafetyReport(
    val safe: Boolean,
    val blockedReason: String?,
    val manufacturer: String,
    val model: String,
    val board: String,
    val platform: String,
    val androidRelease: String,
    val verifiedBoot: String
)

object AntiBrickGuard {

    private val CLOSED_LINUX_PATTERNS = listOf(
        "ark1668",
        "arkmicro",
        "carbitlink",
        "easyconnection",
        "easyconn",
        "wince",
        "linux-arm-closed"
    )

    fun evaluate(
        platformOverride: String? = null,
        boardOverride: String? = null,
        manufacturerOverride: String? = null,
        modelOverride: String? = null
    ): SystemSafetyReport {
        val platform = (platformOverride ?: getSysProp("ro.board.platform")).trim()
        val board = (boardOverride ?: Build.BOARD.orEmpty()).trim()
        val manufacturer = (manufacturerOverride ?: Build.MANUFACTURER.orEmpty()).trim()
        val model = (modelOverride ?: Build.MODEL.orEmpty()).trim()
        val androidRelease = Build.VERSION.RELEASE.orEmpty().ifBlank { "Android" }
        val verifiedBoot = getSysProp("ro.boot.verifiedbootstate").ifBlank { "inconnu" }

        val combined = "$platform $board $manufacturer $model".lowercase()
        val matched = CLOSED_LINUX_PATTERNS.firstOrNull { combined.contains(it) }
        if (matched != null) {
            return SystemSafetyReport(
                safe = false,
                blockedReason = "BLOCAGE ANTI-BRICK §3 : Unité Linux fermée / CarbitLink détectée ($matched). Aucun flash APK autorisé.",
                manufacturer = manufacturer,
                model = model,
                board = board,
                platform = platform,
                androidRelease = androidRelease,
                verifiedBoot = verifiedBoot
            )
        }

        return SystemSafetyReport(
            safe = true,
            blockedReason = null,
            manufacturer = manufacturer,
            model = model,
            board = board,
            platform = platform,
            androidRelease = androidRelease,
            verifiedBoot = verifiedBoot
        )
    }

    fun validateTargetApkPath(pathOrName: String): String? {
        val lower = pathOrName.lowercase()
        if (lower.contains("/vendor/") || lower.startsWith("vendor/")) {
            return "BLOCAGE ANTI-BRICK §10 : Partition /vendor protégée en écriture."
        }
        return null
    }

    private fun getSysProp(key: String): String {
        return runCatching {
            val cls = Class.forName("android.os.SystemProperties")
            val m = cls.getMethod("get", String::class.java, String::class.java)
            (m.invoke(null, key, "") as? String).orEmpty()
        }.getOrDefault("")
    }
}
