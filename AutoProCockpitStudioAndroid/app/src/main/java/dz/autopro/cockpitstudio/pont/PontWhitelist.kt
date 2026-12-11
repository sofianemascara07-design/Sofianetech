package dz.autopro.cockpitstudio.pont

import android.content.Context
import dz.autopro.cockpitstudio.R
import org.json.JSONObject
import java.io.InputStream

data class DeviceInfo(
    val model: String,
    val platform: String,
    val androidRelease: String,
    val buildFingerprint: String,
)

enum class Compat {
    VALIDATED,
    UNTESTED,
    BLOCKED,
}

data class WhitelistEntry(
    val platform: String,
    val model: String,
    val androidRelease: String?,
    val status: Compat,
    val note: String,
)

data class PrecheckEvaluation(
    val deviceInfo: DeviceInfo,
    val compat: Compat,
    val reason: String? = null,
    val vehicleMismatch: Boolean = false,
)

object PontWhitelistRepository {

    fun loadFromResources(context: Context): List<WhitelistEntry> {
        return context.resources.openRawResource(R.raw.whitelist).use { parseWhitelistJson(it) }
    }

    fun parseWhitelistJson(input: InputStream): List<WhitelistEntry> {
        val raw = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val root = JSONObject(raw)
        val arr = root.optJSONArray("devices") ?: return emptyList()
        val list = ArrayList<WhitelistEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val platform = obj.optString("platform").trim()
            val model = obj.optString("model").trim().ifEmpty { "*" }
            if (platform.isEmpty() && model == "*") continue
            val release = if (obj.isNull("androidRelease")) {
                null
            } else {
                obj.optString("androidRelease").trim().ifEmpty { null }
            }
            val status = when (obj.optString("status").trim().lowercase()) {
                "validated" -> Compat.VALIDATED
                "blocked" -> Compat.BLOCKED
                else -> Compat.UNTESTED
            }
            val note = obj.optString("note").trim()
            list.add(
                WhitelistEntry(
                    platform = platform,
                    model = model,
                    androidRelease = release,
                    status = status,
                    note = note,
                )
            )
        }
        return list
    }

    fun evaluate(
        deviceInfo: DeviceInfo,
        whitelist: List<WhitelistEntry>,
        selectedVehicle: PontVehicle?,
    ): PrecheckEvaluation {
        val devPlatform = deviceInfo.platform.trim().lowercase()
        val devModel = deviceInfo.model.trim().lowercase()
        val devRelease = deviceInfo.androidRelease.trim().lowercase()

        val matches = whitelist.filter { entry ->
            val pOk = entry.platform == "*" || entry.platform.trim().lowercase() == devPlatform
            val mOk = entry.model == "*" || entry.model.trim().lowercase() == devModel
            val rOk = entry.androidRelease == null || entry.androidRelease.trim().lowercase() == devRelease
            pOk && mOk && rOk
        }

        val blockedMatch = matches.firstOrNull { it.status == Compat.BLOCKED }
        val validatedMatch = matches.firstOrNull { it.status == Compat.VALIDATED }

        val compat = when {
            blockedMatch != null -> Compat.BLOCKED
            validatedMatch != null -> Compat.VALIDATED
            else -> Compat.UNTESTED
        }
        val reason = blockedMatch?.note?.takeIf { it.isNotEmpty() }
            ?: validatedMatch?.note?.takeIf { it.isNotEmpty() }

        val mismatch = isVehicleMismatch(deviceInfo.model, selectedVehicle)

        return PrecheckEvaluation(
            deviceInfo = deviceInfo,
            compat = compat,
            reason = reason,
            vehicleMismatch = mismatch,
        )
    }

    fun isVehicleMismatch(detectedModel: String, selectedVehicle: PontVehicle?): Boolean {
        if (selectedVehicle == null || selectedVehicle.id == "autre-modele") return false
        val detected = detectedModel.trim().lowercase()
        if (detected.isEmpty() || detected == "unknown") return false

        val tokens = listOf(selectedVehicle.name, selectedVehicle.series, selectedVehicle.brand)
            .map { it.trim().lowercase() }
            .filter { it.length >= 3 }
        if (tokens.isEmpty()) return false
        return tokens.none { detected.contains(it) }
    }
}
