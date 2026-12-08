package dz.autoprodz.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.net.Uri
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.Normalizer
import java.util.Locale
import kotlin.math.roundToInt

data class DzDestination(
    val code: String,
    val name: String,
    val arName: String,
    val region: String,
    val lat: Double,
    val lon: Double,
    val isPoi: Boolean = false
)

data class InstalledGpsApp(
    val label: String,
    val pkg: String
)

object AlgeriaMaps {

    private const val PREFS = "autoprodz_launcher"
    private const val K_GPS_APP = "dz_maps_pref_pkg"

    private val KNOWN_GPS_PKGS = listOf(
        "app.organicmaps" to "Organic Maps (Offline DZ)",
        "net.osmand.plus" to "OsmAnd+ (Offline DZ)",
        "net.osmand" to "OsmAnd (Offline DZ)",
        "com.waze" to "Waze",
        "com.google.android.apps.maps" to "Google Maps",
        "us.spotco.maps" to "GMaps WV",
        "com.generalmagic.magic" to "Magic Earth",
        "com.huawei.maps.app" to "Petal Maps"
    )

    val WILAYAS_AND_POIS = listOf(
        // 58 Wilayas d'Algérie
        DzDestination("01", "Adrar", "أدرار", "Sud", 27.8742, -0.2939),
        DzDestination("02", "Chlef", "الشلف", "Ouest", 36.1652, 1.3345),
        DzDestination("03", "Laghouat", "الأغواط", "Sud", 33.8000, 2.8651),
        DzDestination("04", "Oum El Bouaghi", "أم البواقي", "Est", 35.8754, 7.1135),
        DzDestination("05", "Batna", "باتنة", "Est", 35.5560, 6.1741),
        DzDestination("06", "Béjaïa", "بجاية", "Centre", 36.7509, 5.0567),
        DzDestination("07", "Biskra", "بسكرة", "Sud", 34.8504, 5.7281),
        DzDestination("08", "Béchar", "بشار", "Sud", 31.6167, -2.2167),
        DzDestination("09", "Blida", "البليدة", "Centre", 36.4700, 2.8277),
        DzDestination("10", "Bouira", "البويرة", "Centre", 36.3749, 3.9020),
        DzDestination("11", "Tamanrasset", "تمنراست", "Sud", 22.7850, 5.5228),
        DzDestination("12", "Tébessa", "تبسة", "Est", 35.4042, 8.1242),
        DzDestination("13", "Tlemcen", "تلمسان", "Ouest", 34.8783, -1.3150),
        DzDestination("14", "Tiaret", "تيارت", "Ouest", 35.3710, 1.3170),
        DzDestination("15", "Tizi Ouzou", "تيزي وزو", "Centre", 36.7118, 4.0459),
        DzDestination("16", "Alger", "الجزائر العاصمة", "Centre", 36.7538, 3.0588),
        DzDestination("17", "Djelfa", "الجلفة", "Sud", 34.6728, 3.2630),
        DzDestination("18", "Jijel", "جيجل", "Est", 36.8205, 5.7667),
        DzDestination("19", "Sétif", "سطيف", "Est", 36.1911, 5.4137),
        DzDestination("20", "Saïda", "سعيدة", "Ouest", 34.8303, 0.1517),
        DzDestination("21", "Skikda", "سكيكدة", "Est", 36.8762, 6.9092),
        DzDestination("22", "Sidi Bel Abbès", "سيدي بلعباس", "Ouest", 35.1899, -0.6309),
        DzDestination("23", "Annaba", "عنابة", "Est", 36.9000, 7.7667),
        DzDestination("24", "Guelma", "قالمة", "Est", 36.4621, 7.4261),
        DzDestination("25", "Constantine", "قسنطينة", "Est", 36.3650, 6.6147),
        DzDestination("26", "Médéa", "المدية", "Centre", 36.2642, 2.7539),
        DzDestination("27", "Mostaganem", "مستغانم", "Ouest", 35.9312, 0.0892),
        DzDestination("28", "M'Sila", "المسيلة", "Est", 35.7058, 4.5419),
        DzDestination("29", "Mascara", "معسكر", "Ouest", 35.3966, 0.1403),
        DzDestination("30", "Ouargla", "ورقلة", "Sud", 31.9493, 5.3250),
        DzDestination("31", "Oran", "وهران", "Ouest", 35.6971, -0.6308),
        DzDestination("32", "El Bayadh", "البيض", "Sud", 33.6832, 1.0193),
        DzDestination("33", "Illizi", "إليزي", "Sud", 26.4833, 8.4667),
        DzDestination("34", "Bordj Bou Arréridj", "برج بوعريريج", "Est", 36.0732, 4.7611),
        DzDestination("35", "Boumerdès", "بومرداس", "Centre", 36.7594, 3.4717),
        DzDestination("36", "El Tarf", "الطارف", "Est", 36.7672, 8.3138),
        DzDestination("37", "Tindouf", "تندوف", "Sud", 27.6711, -8.1474),
        DzDestination("38", "Tissemsilt", "تيسمسيلت", "Ouest", 35.6072, 1.8108),
        DzDestination("39", "El Oued", "الوادي", "Sud", 33.3683, 6.8674),
        DzDestination("40", "Khenchela", "خنشلة", "Est", 35.4358, 7.1433),
        DzDestination("41", "Souk Ahras", "سوق أهراس", "Est", 36.2864, 7.9511),
        DzDestination("42", "Tipaza", "تيبازة", "Centre", 36.5897, 2.4475),
        DzDestination("43", "Mila", "ميلة", "Est", 36.4503, 6.2644),
        DzDestination("44", "Aïn Defla", "عين الدفلى", "Centre", 36.2640, 1.9679),
        DzDestination("45", "Naâma", "النعامة", "Sud", 33.2667, -0.3167),
        DzDestination("46", "Aïn Témouchent", "عين تموشنت", "Ouest", 35.2975, -1.1404),
        DzDestination("47", "Ghardaïa", "غرداية", "Sud", 32.4909, 3.6735),
        DzDestination("48", "Relizane", "غليزان", "Ouest", 35.7373, 0.5560),
        DzDestination("49", "Timimoun", "تيميمون", "Sud", 29.2639, 0.2308),
        DzDestination("50", "Bordj Badji Mokhtar", "برج باجي مختار", "Sud", 21.3292, 0.9539),
        DzDestination("51", "Ouled Djellal", "أولاد جلال", "Sud", 34.4167, 5.0667),
        DzDestination("52", "Béni Abbès", "بني عباس", "Sud", 30.1333, -2.1667),
        DzDestination("53", "In Salah", "عين صالح", "Sud", 27.1935, 2.4607),
        DzDestination("54", "In Guezzam", "عين قزام", "Sud", 19.5667, 5.7667),
        DzDestination("55", "Touggourt", "تقرت", "Sud", 33.1053, 6.0580),
        DzDestination("56", "Djanet", "جانت", "Sud", 24.5542, 9.4844),
        DzDestination("57", "El M'Ghair", "المغير", "Sud", 33.9506, 5.9242),
        DzDestination("58", "El Meniaa", "المنيعة", "Sud", 30.5792, 2.8792),
        // Hubs & Repères Routiers DZ
        DzDestination("POI", "Aéroport Alger (Houari Boumediene)", "مطار هواري بومدين", "Centre", 36.6910, 3.2154, true),
        DzDestination("POI", "Djamaâ El Djazaïr (Grande Mosquée)", "جامع الجزائر", "Centre", 36.7375, 3.1361, true),
        DzDestination("POI", "Makam Echahid (Alger)", "مقام الشهيد", "Centre", 36.7458, 3.0695, true),
        DzDestination("POI", "Aéroport Oran (Ahmed Ben Bella)", "مطار وهران", "Ouest", 35.6239, -0.6212, true),
        DzDestination("POI", "Front de Mer Oran / Santa Cruz", "وهران الواجهة البحرية", "Ouest", 35.7099, -0.6645, true),
        DzDestination("POI", "Pont Sidi M'Cid (Constantine)", "جسر سيدي مسيد", "Est", 36.3725, 6.6147, true),
        DzDestination("POI", "Cap Carbon (Béjaïa)", "كاب كاربون بجاية", "Centre", 36.7747, 5.1069, true),
        DzDestination("POI", "Ruines Romaines de Tipaza", "تيبازة الآثار الرومانية", "Centre", 36.5936, 2.4397, true),
        DzDestination("POI", "Timgad (Batna)", "تيمقاد باتنة", "Est", 35.4847, 6.4686, true),
        DzDestination("POI", "Assekrem (Hoggar · Tamanrasset)", "أسكرام الهقار", "Sud", 23.2683, 5.6350, true)
    )

    fun getPreferredGpsPackage(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(K_GPS_APP, "") ?: ""

    fun setPreferredGpsPackage(ctx: Context, pkg: String) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(K_GPS_APP, pkg).apply()
    }

    fun detectInstalledGpsApps(ctx: Context): List<InstalledGpsApp> {
        val pm = ctx.packageManager
        val found = mutableListOf<InstalledGpsApp>()
        for ((pkg, defaultName) in KNOWN_GPS_PKGS) {
            if (pm.getLaunchIntentForPackage(pkg) != null) {
                val appLabel = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                } catch (_: Exception) {
                    defaultName
                }
                found.add(InstalledGpsApp(appLabel, pkg))
            }
        }
        return found
    }

    fun hasOfflineDzApp(ctx: Context): InstalledGpsApp? {
        val pm = ctx.packageManager
        val offlinePkgs = listOf("app.organicmaps" to "Organic Maps", "net.osmand.plus" to "OsmAnd+", "net.osmand" to "OsmAnd")
        for ((pkg, label) in offlinePkgs) {
            if (pm.getLaunchIntentForPackage(pkg) != null) {
                return InstalledGpsApp(label, pkg)
            }
        }
        return null
    }

    fun navigateTo(ctx: Context, dest: DzDestination, preferredPkg: String? = null) {
        val labelEncoded = Uri.encode("${dest.name}, Algérie")
        val targetPkg = preferredPkg?.takeIf { it.isNotBlank() }
            ?: getPreferredGpsPackage(ctx).takeIf { it.isNotBlank() }
            ?: detectInstalledGpsApps(ctx).firstOrNull()?.pkg

        val intents = mutableListOf<Intent>()
        when (targetPkg) {
            "com.waze" -> {
                intents.add(Intent(Intent.ACTION_VIEW, Uri.parse("https://waze.com/ul?ll=${dest.lat},${dest.lon}&navigate=yes")).setPackage("com.waze"))
            }
            "com.google.android.apps.maps" -> {
                intents.add(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=${dest.lat},${dest.lon}")).setPackage("com.google.android.apps.maps"))
                intents.add(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${dest.lat},${dest.lon}?q=${dest.lat},${dest.lon}($labelEncoded)")).setPackage("com.google.android.apps.maps"))
            }
            else -> {
                val geoUri = Uri.parse("geo:${dest.lat},${dest.lon}?q=${dest.lat},${dest.lon}($labelEncoded)")
                if (!targetPkg.isNullOrBlank()) {
                    intents.add(Intent(Intent.ACTION_VIEW, geoUri).setPackage(targetPkg))
                }
            }
        }
        intents.add(Intent(Intent.ACTION_VIEW, Uri.parse("geo:${dest.lat},${dest.lon}?q=${dest.lat},${dest.lon}($labelEncoded)")))
        intents.add(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/?mlat=${dest.lat}&mlon=${dest.lon}#map=12/${dest.lat}/${dest.lon}")))

        for (intent in intents) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
                return
            } catch (_: Exception) {}
        }
        Toast.makeText(ctx, "Aucune application GPS détectée (installez Organic Maps, OsmAnd ou Waze)", Toast.LENGTH_LONG).show()
    }

    fun distanceKm(from: Location?, dest: DzDestination): Int? {
        if (from == null) return null
        val res = FloatArray(1)
        Location.distanceBetween(from.latitude, from.longitude, dest.lat, dest.lon, res)
        return (res[0] / 1000f).roundToInt()
    }

    fun normalize(s: String): String {
        val d = Normalizer.normalize(s.lowercase(Locale.getDefault()), Normalizer.Form.NFD)
        return d.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").trim()
    }
}

object AlgeriaMapsDialog {

    fun show(
        a: Activity,
        accentHex: String,
        currentLoc: Location?,
        speedKmh: Int?,
        headingDeg: Int?
    ) {
        val d = a.resources.displayMetrics.density
        val pad = (14 * d).roundToInt()
        val accent = try { Color.parseColor(accentHex) } catch (_: Exception) { Color.CYAN }

        val installedGps = AlgeriaMaps.detectInstalledGpsApps(a)
        var selectedPkg = AlgeriaMaps.getPreferredGpsPackage(a).ifBlank { installedGps.firstOrNull()?.pkg ?: "" }
        var regionFilter = "Toutes"

        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B111E"))
            setPadding(pad, (10 * d).roundToInt(), pad, (10 * d).roundToInt())
        }

        // Top GPS Telemetry Card
        val gpsCard = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                cornerRadius = 10 * d
                setColor(Color.parseColor("#111B2E"))
                setStroke((1f * d).roundToInt().coerceAtLeast(1), Color.parseColor("#243B5C"))
            }
            setPadding((10 * d).roundToInt(), (8 * d).roundToInt(), (10 * d).roundToInt(), (8 * d).roundToInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).roundToInt() }
        }

        val coordText = if (currentLoc != null) {
            String.format(Locale.US, "GPS Actif : %.4f° N, %.4f° E · %d km/h", currentLoc.latitude, currentLoc.longitude, speedKmh ?: 0)
        } else {
            "Signal GPS en attente (autorisez la localisation pour calculer les km)"
        }
        val capText = headingDeg?.let { " · Cap $it°" } ?: ""
        gpsCard.addView(TextView(a).apply {
            text = "$coordText$capText"
            setTextColor(if (currentLoc != null) Color.parseColor("#34D399") else Color.parseColor("#F59E0B"))
            textSize = 12f
        })

        val gpsBtnRow = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (6 * d).roundToInt() }
        }

        val activeAppLabel = installedGps.find { it.pkg == selectedPkg }?.label
            ?: installedGps.firstOrNull()?.label
            ?: "Navigateur / Par défaut"
        val btnGpsEngine = Button(a).apply {
            text = "🛰️ GPS : $activeAppLabel"
            isAllCaps = false
            textSize = 11f
            setTextColor(accent)
            setBackgroundColor(Color.parseColor("#17253B"))
            layoutParams = LinearLayout.LayoutParams(0, (34 * d).roundToInt(), 1.2f).apply {
                marginEnd = (6 * d).roundToInt()
            }
        }
        btnGpsEngine.setOnClickListener {
            if (installedGps.isEmpty()) {
                Toast.makeText(a, "Aucune app GPS installée (OsmAnd / Organic Maps / Waze / Maps)", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            AlertDialog.Builder(a)
                .setTitle("Choisir l'application GPS Algérie")
                .setItems(installedGps.map { it.label }.toTypedArray()) { _, idx ->
                    val chosen = installedGps[idx]
                    selectedPkg = chosen.pkg
                    AlgeriaMaps.setPreferredGpsPackage(a, chosen.pkg)
                    btnGpsEngine.text = "🛰️ GPS : ${chosen.label}"
                }
                .show()
        }

        val btnOfflineMap = Button(a).apply {
            val offline = AlgeriaMaps.hasOfflineDzApp(a)
            text = if (offline != null) "📥 ${offline.label} Offline" else "📥 Carte DZ Offline"
            isAllCaps = false
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#133329"))
            layoutParams = LinearLayout.LayoutParams(0, (34 * d).roundToInt(), 1f).apply {
                marginEnd = (6 * d).roundToInt()
            }
            setOnClickListener {
                val off = AlgeriaMaps.hasOfflineDzApp(a)
                if (off != null) {
                    a.packageManager.getLaunchIntentForPackage(off.pkg)?.let {
                        a.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                } else {
                    try {
                        a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://organicmaps.app/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {}
                }
            }
        }

        val btnSharePos = Button(a).apply {
            text = "📍 Partager"
            isAllCaps = false
            textSize = 11f
            setTextColor(Color.parseColor("#E2E8F0"))
            setBackgroundColor(Color.parseColor("#1E293B"))
            layoutParams = LinearLayout.LayoutParams((86 * d).roundToInt(), (34 * d).roundToInt())
            setOnClickListener {
                if (currentLoc == null) {
                    Toast.makeText(a, "Position GPS non encore acquise", Toast.LENGTH_SHORT).show()
                } else {
                    val shareTxt = String.format(
                        Locale.US,
                        "Ma position AutoPro DZ : https://maps.google.com/?q=%.6f,%.6f",
                        currentLoc.latitude,
                        currentLoc.longitude
                    )
                    val cm = a.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("Position GPS", shareTxt))
                    try {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, shareTxt)
                        }
                        a.startActivity(Intent.createChooser(send, "Partager ma position GPS"))
                    } catch (_: Exception) {
                        Toast.makeText(a, "Coordonnées copiées dans le presse-papiers", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        gpsBtnRow.addView(btnGpsEngine)
        gpsBtnRow.addView(btnOfflineMap)
        gpsBtnRow.addView(btnSharePos)
        gpsCard.addView(gpsBtnRow)
        root.addView(gpsCard)

        // Search input
        val etSearch = EditText(a).apply {
            hint = "Rechercher wilaya (ex: 29, Mascara, Alger, Oran, 16, Timgad...)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 13f
            setSingleLine(true)
            setBackgroundColor(Color.parseColor("#111A2B"))
            setPadding((10 * d).roundToInt(), (8 * d).roundToInt(), (10 * d).roundToInt(), (8 * d).roundToInt())
        }
        root.addView(etSearch)

        // Region Filter Chips
        val regions = listOf("Toutes", "Centre", "Ouest", "Est", "Sud")
        val regionButtons = mutableListOf<Pair<String, Button>>()
        val filterRow = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (6 * d).roundToInt()
                bottomMargin = (6 * d).roundToInt()
            }
        }

        val listContainer = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        var dialogRef: AlertDialog? = null

        fun refreshList() {
            val q = AlgeriaMaps.normalize(etSearch.text.toString())
            val items = AlgeriaMaps.WILAYAS_AND_POIS.filter { item ->
                val regionOk = (regionFilter == "Toutes") || (item.region == regionFilter)
                val queryOk = q.isBlank() ||
                    item.code.lowercase(Locale.US).contains(q) ||
                    AlgeriaMaps.normalize(item.name).contains(q) ||
                    item.arName.contains(q)
                regionOk && queryOk
            }
            val sorted = if (currentLoc != null && q.isBlank() && regionFilter == "Toutes") {
                // Garde les repères proches et les wilayas en ordre numérique
                items
            } else {
                items
            }

            listContainer.removeAllViews()
            if (sorted.isEmpty()) {
                listContainer.addView(TextView(a).apply {
                    text = "Aucun résultat pour « ${etSearch.text} »"
                    setTextColor(Color.parseColor("#94A3B8"))
                    setPadding(0, (12 * d).roundToInt(), 0, (12 * d).roundToInt())
                })
                return
            }

            sorted.forEach { dest ->
                val row = LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = GradientDrawable().apply {
                        cornerRadius = 8 * d
                        setColor(Color.parseColor("#121C2E"))
                        setStroke((1f * d).roundToInt(), Color.parseColor("#1E293B"))
                    }
                    setPadding((10 * d).roundToInt(), (7 * d).roundToInt(), (10 * d).roundToInt(), (7 * d).roundToInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = (5 * d).roundToInt() }
                }

                val tvBadge = TextView(a).apply {
                    text = dest.code
                    setTextColor(if (dest.isPoi) Color.parseColor("#F59E0B") else accent)
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setBackgroundColor(Color.parseColor("#0A101D"))
                    layoutParams = LinearLayout.LayoutParams((40 * d).roundToInt(), (32 * d).roundToInt()).apply {
                        marginEnd = (10 * d).roundToInt()
                    }
                }

                val distKm = AlgeriaMaps.distanceKm(currentLoc, dest)
                val distStr = if (distKm != null) " · ~$distKm km" else ""
                val infoCol = LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = (8 * d).roundToInt()
                    }
                }
                infoCol.addView(TextView(a).apply {
                    text = "${dest.name} (${dest.arName})"
                    setTextColor(Color.WHITE)
                    textSize = 13f
                })
                infoCol.addView(TextView(a).apply {
                    text = "${dest.region}$distStr"
                    setTextColor(Color.parseColor("#94A3B8"))
                    textSize = 11f
                })

                val btnNav = Button(a).apply {
                    text = "Aller ▶"
                    isAllCaps = false
                    textSize = 11.5f
                    setTextColor(Color.parseColor("#061018"))
                    setBackgroundColor(accent)
                    layoutParams = LinearLayout.LayoutParams((76 * d).roundToInt(), (34 * d).roundToInt())
                    setOnClickListener {
                        dialogRef?.dismiss()
                        AlgeriaMaps.navigateTo(a, dest, selectedPkg)
                    }
                }

                row.addView(tvBadge)
                row.addView(infoCol)
                row.addView(btnNav)
                row.setOnClickListener {
                    dialogRef?.dismiss()
                    AlgeriaMaps.navigateTo(a, dest, selectedPkg)
                }
                listContainer.addView(row)
            }
        }

        fun refreshFilterChips() {
            regionButtons.forEach { (reg, b) ->
                val sel = reg == regionFilter
                b.background = GradientDrawable().apply {
                    cornerRadius = 8 * d
                    setColor(Color.parseColor(if (sel) "#1E3A5F" else "#141D2F"))
                    setStroke((1.2f * d).roundToInt(), if (sel) accent else Color.parseColor("#334155"))
                }
                b.setTextColor(if (sel) accent else Color.parseColor("#CBD5E1"))
            }
        }

        regions.forEach { reg ->
            val btn = Button(a).apply {
                text = reg
                isAllCaps = false
                textSize = 11.5f
                layoutParams = LinearLayout.LayoutParams(0, (32 * d).roundToInt(), 1f).apply {
                    marginEnd = (5 * d).roundToInt()
                }
                setOnClickListener {
                    regionFilter = reg
                    refreshFilterChips()
                    refreshList()
                }
            }
            regionButtons.add(reg to btn)
            filterRow.addView(btn)
        }
        refreshFilterChips()
        root.addView(filterRow)

        val scroll = ScrollView(a).apply {
            addView(listContainer)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (235 * d).roundToInt()
            )
        }
        root.addView(scroll)

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                refreshList()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        refreshList()

        dialogRef = AlertDialog.Builder(a)
            .setTitle("🗺️ Maps Algérie · 58 Wilayas & GPS")
            .setView(root)
            .setNegativeButton("Fermer", null)
            .create()
        dialogRef.show()
    }
}
