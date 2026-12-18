package dz.autoprodz.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

data class CarModelEntry(
    val id: String,
    val name: String,
    val brand: String,
    val category: String,
    val themeId: String,
    val fileName: String,
    val downloadUrl: String,
    val builtinDrawableRes: Int? = null
)

object CarModelStore {

    private const val HOSTING_BASE = "https://autoprodz-a7071.web.app/car-models/"
    private const val GITHUB_RAW_BASE =
        "https://raw.githubusercontent.com/sofianemascara07-design/Sofianetech/main/public/car-models/"

    fun localModelsDir(context: Context): File {
        val dir = File(context.filesDir, "car_models")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun localFileForId(context: Context, id: String): File =
        File(localModelsDir(context), "$id.png")

    fun customUserCarFile(context: Context): File =
        File(localModelsDir(context), "custom_user_car.png")

    fun builtinFallbackCatalog(): List<CarModelEntry> = listOf(
        CarModelEntry(
            id = "coolray_x50",
            name = "Geely Coolray / Belgee X50",
            brand = "Geely",
            category = "SUV Sport · Inclus",
            themeId = "suv_ice",
            fileName = "coolray_x50.png",
            downloadUrl = "${HOSTING_BASE}coolray_x50.png",
            builtinDrawableRes = R.drawable.hero_car_suv
        ),
        CarModelEntry(
            id = "golf8_r",
            name = "Volkswagen Golf 8 R-Line",
            brand = "Volkswagen",
            category = "Compacte Sport · Inclus",
            themeId = "vag_r",
            fileName = "golf8_r.png",
            downloadUrl = "${HOSTING_BASE}golf8_r.png",
            builtinDrawableRes = R.drawable.car_vag_r
        ),
        CarModelEntry(
            id = "megane_rs",
            name = "Renault Megane / RS-Line",
            brand = "Renault",
            category = "Berline / Crossover · Inclus",
            themeId = "renault_amber",
            fileName = "megane_rs.png",
            downloadUrl = "${HOSTING_BASE}megane_rs.png",
            builtinDrawableRes = R.drawable.car_renault_amber
        ),
        CarModelEntry(
            id = "peugeot_3008",
            name = "Peugeot 3008 GT",
            brand = "Peugeot",
            category = "SUV i-Cockpit · Inclus",
            themeId = "psa_emerald",
            fileName = "peugeot_3008.png",
            downloadUrl = "${HOSTING_BASE}peugeot_3008.png",
            builtinDrawableRes = R.drawable.car_psa_emerald
        ),
        CarModelEntry(
            id = "tiggo8_pro",
            name = "Chery Tiggo 8 Pro",
            brand = "Chery",
            category = "SUV Luxe · Inclus",
            themeId = "cn_neon",
            fileName = "tiggo8_pro.png",
            downloadUrl = "${HOSTING_BASE}tiggo8_pro.png",
            builtinDrawableRes = R.drawable.car_cn_neon
        ),
        CarModelEntry(
            id = "mercedes_amg",
            name = "Mercedes-Benz Classe C AMG",
            brand = "Mercedes-Benz",
            category = "Berline AMG · Inclus",
            themeId = "amg_crimson",
            fileName = "mercedes_amg.png",
            downloadUrl = "${HOSTING_BASE}mercedes_amg.png",
            builtinDrawableRes = R.drawable.car_amg_crimson
        ),
        CarModelEntry(
            id = "dacia_duster",
            name = "Dacia Duster / Sandero Stepway",
            brand = "Dacia",
            category = "SUV Extreme · Inclus",
            themeId = "dacia_extreme",
            fileName = "dacia_duster.png",
            downloadUrl = "${HOSTING_BASE}dacia_duster.png",
            builtinDrawableRes = R.drawable.car_dacia_duster
        ),
        CarModelEntry(
            id = "vw_gti_passat",
            name = "Volkswagen Golf GTI / Passat / Touareg",
            brand = "Volkswagen",
            category = "GTI Tornado · Inclus",
            themeId = "vw_gti",
            fileName = "vw_gti.png",
            downloadUrl = "${HOSTING_BASE}vw_gti.png",
            builtinDrawableRes = R.drawable.car_vag_r
        ),
        CarModelEntry(
            id = "vw_tharu",
            name = "Volkswagen Tharu / Tharu XR",
            brand = "Volkswagen",
            category = "SUV Cobalt · Inclus",
            themeId = "vw_tharu",
            fileName = "vw_tharu.png",
            downloadUrl = "${HOSTING_BASE}vw_tharu.png",
            builtinDrawableRes = R.drawable.car_vw_tharu
        ),
        CarModelEntry(
            id = "vw_troc",
            name = "Volkswagen T-Roc R-Line",
            brand = "Volkswagen",
            category = "SUV Compact · Inclus",
            themeId = "vw_troc",
            fileName = "vw_troc.png",
            downloadUrl = "${HOSTING_BASE}vw_troc.png",
            builtinDrawableRes = R.drawable.car_vw_troc
        ),
        CarModelEntry(
            id = "bmw_msport",
            name = "BMW Série 3 / X5 M-Sport",
            brand = "BMW",
            category = "M-Sport Bavarois · Inclus",
            themeId = "bmw_m",
            fileName = "bmw_msport.png",
            downloadUrl = "${HOSTING_BASE}bmw_msport.png",
            builtinDrawableRes = R.drawable.car_bmw_m
        ),
        CarModelEntry(
            id = "bmw_laser_x6",
            name = "BMW Série 5 / X6 Laser Night",
            brand = "BMW",
            category = "Laser Night · Inclus",
            themeId = "bmw_laser",
            fileName = "bmw_laser.png",
            downloadUrl = "${HOSTING_BASE}bmw_laser.png",
            builtinDrawableRes = R.drawable.car_bmw_laser
        ),
        CarModelEntry(
            id = "jetour_dashing_t2",
            name = "Jetour Dashing / T2 / X70 Plus",
            brand = "Jetour",
            category = "SUV Cyber · Inclus",
            themeId = "jetour_dashing",
            fileName = "jetour_dashing.png",
            downloadUrl = "${HOSTING_BASE}jetour_dashing.png",
            builtinDrawableRes = R.drawable.hero_car_suv
        ),
        CarModelEntry(
            id = "fiat_tipo_500x",
            name = "Fiat Tipo / 500X / Doblo",
            brand = "Fiat",
            category = "Italia Corsa · Inclus",
            themeId = "fiat_tipo",
            fileName = "fiat_tipo.png",
            downloadUrl = "${HOSTING_BASE}fiat_tipo.png",
            builtinDrawableRes = R.drawable.car_renault_amber
        ),
        CarModelEntry(
            id = "audi_rs_q8",
            name = "Audi A3 / RS3 / Q8 S-Line",
            brand = "Audi",
            category = "Sport Quattro · Inclus",
            themeId = "audi_rs",
            fileName = "audi_rs.png",
            downloadUrl = "${HOSTING_BASE}audi_rs.png",
            builtinDrawableRes = R.drawable.car_audi_rs
        ),
        CarModelEntry(
            id = "byd_livan_x3",
            name = "BYD Atto 3 / Livan X3 Pro",
            brand = "BYD / Livan",
            category = "EV / Crossover · Inclus",
            themeId = "byd_livan",
            fileName = "byd_livan.png",
            downloadUrl = "${HOSTING_BASE}byd_livan.png",
            builtinDrawableRes = R.drawable.car_cn_neon
        ),
        CarModelEntry(
            id = "toyota_gr_sport",
            name = "Toyota Corolla / Hilux GR Sport",
            brand = "Toyota",
            category = "Gazoo Racing · Inclus",
            themeId = "toyota_gr",
            fileName = "toyota_gr.png",
            downloadUrl = "${HOSTING_BASE}toyota_gr.png",
            builtinDrawableRes = R.drawable.car_psa_emerald
        ),
        CarModelEntry(
            id = "gac_gs3",
            name = "GAC GS3 Emzoom R-Style",
            brand = "GAC",
            category = "SUV R-Style · Inclus",
            themeId = "gac_gs3",
            fileName = "gac_gs3.png",
            downloadUrl = "${HOSTING_BASE}gac_gs3.png",
            builtinDrawableRes = R.drawable.car_gac_gs3
        ),
        CarModelEntry(
            id = "byd_qin",
            name = "BYD Qin Plus DM-i / Seal",
            brand = "BYD",
            category = "Berline DM-i · Inclus",
            themeId = "byd_qin",
            fileName = "byd_qin.png",
            downloadUrl = "${HOSTING_BASE}byd_qin.png",
            builtinDrawableRes = R.drawable.car_byd_qin
        )
    )

    fun fetchOnlineCatalog(): Pair<List<CarModelEntry>, Boolean> {
        val bases = listOf(HOSTING_BASE, GITHUB_RAW_BASE)
        for (base in bases) {
            try {
                val conn = (URL("${base}catalog.json").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 6000
                    requestMethod = "GET"
                }
                if (conn.responseCode in 200..299) {
                    val text = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                    val root = JSONObject(text)
                    val arr = root.optJSONArray("models")
                    if (arr != null && arr.length() > 0) {
                        val out = mutableListOf<CarModelEntry>()
                        for (i in 0 until arr.length()) {
                            val o = arr.getJSONObject(i)
                            val id = o.optString("id")
                            val file = o.optString("file")
                            val builtinName = o.optString("builtinDrawable", "")
                            val builtinRes = when {
                                id == "dacia_duster" -> R.drawable.car_dacia_duster
                                id == "vw_tharu" || builtinName == "car_vw_tharu" -> R.drawable.car_vw_tharu
                                id == "vw_troc" || builtinName == "car_vw_troc" -> R.drawable.car_vw_troc
                                id == "bmw_msport" || builtinName == "car_bmw_m" -> R.drawable.car_bmw_m
                                id == "bmw_laser_x6" || builtinName == "car_bmw_laser" -> R.drawable.car_bmw_laser
                                id == "audi_rs_q8" || builtinName == "car_audi_rs" -> R.drawable.car_audi_rs
                                id == "gac_gs3" || builtinName == "car_gac_gs3" -> R.drawable.car_gac_gs3
                                id == "byd_qin" || builtinName == "car_byd_qin" -> R.drawable.car_byd_qin
                                builtinName == "hero_car_suv" || builtinName == "vec_car_suv" -> R.drawable.hero_car_suv
                                builtinName == "car_vag_r" || builtinName == "vec_car_hatchback" -> R.drawable.car_vag_r
                                builtinName == "car_renault_amber" || builtinName == "vec_car_sedan" -> R.drawable.car_renault_amber
                                builtinName == "car_psa_emerald" -> R.drawable.car_psa_emerald
                                builtinName == "car_cn_neon" -> R.drawable.car_cn_neon
                                builtinName == "car_amg_crimson" -> R.drawable.car_amg_crimson
                                else -> R.drawable.hero_car_suv
                            }
                            if (id.isNotBlank() && file.isNotBlank()) {
                                out.add(
                                    CarModelEntry(
                                        id = id,
                                        name = o.optString("name", id),
                                        brand = o.optString("brand", ""),
                                        category = o.optString("category", "Modèle Studio"),
                                        themeId = o.optString("themeId", "suv_ice"),
                                        fileName = file,
                                        downloadUrl = if (file.startsWith("http")) file else "$base$file",
                                        builtinDrawableRes = builtinRes
                                    )
                                )
                            }
                        }
                        if (out.isNotEmpty()) return out to true
                    }
                }
            } catch (_: Exception) {
                // Essaie la source suivante
            }
        }
        return builtinFallbackCatalog() to false
    }

    fun downloadModelPng(context: Context, entry: CarModelEntry): File? {
        val candidates = listOf(
            entry.downloadUrl,
            "$HOSTING_BASE${entry.fileName}",
            "$GITHUB_RAW_BASE${entry.fileName}"
        ).distinct()

        for (urlStr in candidates) {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 7000
                    readTimeout = 12000
                    instanceFollowRedirects = true
                }
                if (conn.responseCode in 200..299) {
                    val bytes = conn.inputStream.use { it.readBytes() }
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bmp != null) {
                        bmp.recycle()
                        val target = localFileForId(context, entry.id)
                        FileOutputStream(target).use { fos ->
                            fos.write(bytes)
                        }
                        return target
                    }
                }
            } catch (_: Exception) {
                // Essayer miroir suivant
            }
        }
        return null
    }

    fun importUserImageFromUri(context: Context, uri: Uri): File? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (bounds.outWidth / sample > 1100 || bounds.outHeight / sample > 700) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            } ?: return null

            val out = customUserCarFile(context)
            FileOutputStream(out).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
            bmp.recycle()
            out
        } catch (_: Exception) {
            null
        }
    }

    fun fetchPreviewBitmap(entry: CarModelEntry): Bitmap? {
        val candidates = listOf(
            entry.downloadUrl,
            "$HOSTING_BASE${entry.fileName}",
            "$GITHUB_RAW_BASE${entry.fileName}"
        ).distinct()
        for (urlStr in candidates) {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 7000
                    instanceFollowRedirects = true
                }
                if (conn.responseCode in 200..299) {
                    val bytes = conn.inputStream.use { it.readBytes() }
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (bounds.outWidth / sample > 320) sample *= 2
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                }
            } catch (_: Exception) {}
        }
        return null
    }

    fun decodeSampledFile(file: File, maxWidth: Int = 960): Bitmap? {
        if (!file.exists()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > maxWidth) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Exception) {
            null
        }
    }
}
