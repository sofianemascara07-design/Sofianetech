package dz.autopro.cockpitstudio.pont

import android.content.Context
import dz.autopro.cockpitstudio.R
import org.json.JSONObject
import java.io.InputStream

data class PontVehicle(
    val id: String,
    val brand: String,
    val series: String,
    val name: String,
    val imageUrl: String?,
    val status: String,
    val adbSteps: List<String>,
    val adbIssueNote: String? = null,
)

object PontVehicleRepository {

    fun loadFromResources(context: Context): List<PontVehicle> {
        return context.resources.openRawResource(R.raw.vehicles).use { parseVehiclesJson(it) }
    }

    fun parseVehiclesJson(input: InputStream): List<PontVehicle> {
        val raw = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val root = JSONObject(raw)
        val arr = root.optJSONArray("vehicles") ?: return emptyList()
        val list = ArrayList<PontVehicle>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").trim()
            val name = obj.optString("name").trim()
            if (id.isEmpty() || name.isEmpty()) continue
            val brand = obj.optString("brand").trim().ifEmpty { "Autre" }
            val series = obj.optString("series").trim().ifEmpty { name }
            val imageUrl = if (obj.isNull("imageUrl")) null else obj.optString("imageUrl").trim().ifEmpty { null }
            val status = obj.optString("status").trim().ifEmpty { "untested" }
            val adbIssueNote = if (obj.isNull("adbIssueNote")) null else obj.optString("adbIssueNote").trim().ifEmpty { null }
            val stepsArr = obj.optJSONArray("adbSteps")
            val steps = buildList {
                if (stepsArr != null) {
                    for (j in 0 until stepsArr.length()) {
                        val s = stepsArr.optString(j).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
            }
            list.add(
                PontVehicle(
                    id = id,
                    brand = brand,
                    series = series,
                    name = name,
                    imageUrl = imageUrl,
                    status = status,
                    adbSteps = steps,
                    adbIssueNote = adbIssueNote,
                )
            )
        }
        return list
    }

    fun filterAndGroupByBrand(
        vehicles: List<PontVehicle>,
        query: String,
    ): Map<String, List<PontVehicle>> {
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            vehicles
        } else {
            vehicles.filter {
                val combined = "${it.brand} ${it.series} ${it.name}".lowercase()
                it.brand.lowercase().contains(q) ||
                    it.series.lowercase().contains(q) ||
                    it.name.lowercase().contains(q) ||
                    combined.contains(q)
            }
        }
        return filtered.groupBy { it.brand }
    }
}
