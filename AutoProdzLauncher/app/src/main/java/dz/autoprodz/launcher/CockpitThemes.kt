package dz.autoprodz.launcher

import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import java.util.Calendar

data class CockpitCarTheme(
    val id: String,
    val title: String,
    val subtitle: String,
    val badge: String,
    val topBgHex: String,
    val centerMistHex: String,
    val bottomBgHex: String,
    val glowHex: String,
    val accentHex: String,
    val cardTopHex: String,
    val cardBottomHex: String,
    val cardStrokeHex: String,
    val carDrawableRes: Int
)

data class CockpitAccentColor(
    val id: String,
    val name: String,
    val nightHex: String,
    val dayHex: String
)

enum class DayNightMode(val id: String, val label: String, val shortLabel: String) {
    AUTO("auto", "Automatique (Capteur Lumière / Heure)", "AUTO"),
    NIGHT("night", "Mode Nuit (Cockpit Sombre OLED)", "NUIT"),
    DAY("day", "Mode Jour (Cockpit Clair Soleil)", "JOUR")
}

enum class TabletSizeProfile(val id: String, val label: String) {
    AUTO("auto", "Automatique (Écran détecté)"),
    COMPACT("compact", "Compact / Smartphone 6\"–7\" (1024×600)"),
    MEDIUM("medium", "Autoradio Standard 9\"–10\" (1280×720)"),
    LARGE("large", "Grande Tablette / Ultrawide 11\"–14\"")
}

object CockpitThemes {

    val ACCENT_COLORS = listOf(
        CockpitAccentColor("theme", "Couleur d'origine du modèle", "#22D3EE", "#0284C7"),
        CockpitAccentColor("cyan", "Cyan Néon AutoPro", "#22D3EE", "#0284C7"),
        CockpitAccentColor("blue", "Bleu R-Line Sport", "#38BDF8", "#1D4ED8"),
        CockpitAccentColor("amber", "Or Ambré Prestige", "#F59E0B", "#B45309"),
        CockpitAccentColor("emerald", "Émeraude i-Cockpit", "#10B981", "#047857"),
        CockpitAccentColor("crimson", "Rouge Racing AMG", "#FB7185", "#BE123C"),
        CockpitAccentColor("violet", "Violet Néon Futur", "#C084FC", "#7E22CE"),
        CockpitAccentColor("orange", "Orange GT Turbo", "#FB923C", "#C2410C"),
        CockpitAccentColor("titanium", "Blanc Titane Glace", "#E2E8F0", "#334155"),
        CockpitAccentColor("gti_red", "Rouge GTI / Corsa Italia", "#EF4444", "#B91C1C"),
        CockpitAccentColor("bmw_cobalt", "Bleu Cobalt BMW M-Sport", "#3B82F6", "#1D4ED8"),
        CockpitAccentColor("dacia_lime", "Vert Cuivré Extreme", "#84CC16", "#4D7C0F"),
        CockpitAccentColor("pink_cyber", "Magenta Cyber Studio", "#EC4899", "#BE185D")
    )

    val ALL_THEMES = listOf(
        CockpitCarTheme(
            id = "suv_ice",
            title = "Geely Coolray / Belgee X50",
            subtitle = "Studio Glace & Cyan Sport",
            badge = "COOLRAY / X50",
            topBgHex = "#0B0F18",
            centerMistHex = "#1A2230",
            bottomBgHex = "#060910",
            glowHex = "#4422D3EE",
            accentHex = "#22D3EE",
            cardTopHex = "#59222C3D",
            cardBottomHex = "#7A121926",
            cardStrokeHex = "#33FFFFFF",
            carDrawableRes = R.drawable.hero_car_suv
        ),
        CockpitCarTheme(
            id = "vag_r",
            title = "Volkswagen Golf 8 R / Tiguan R-Line",
            subtitle = "Bleu R-Line & Studio Nuit",
            badge = "VW · GOLF 8 R",
            topBgHex = "#060B15",
            centerMistHex = "#0E182B",
            bottomBgHex = "#04070E",
            glowHex = "#4D38BDF8",
            accentHex = "#38BDF8",
            cardTopHex = "#5E11203B",
            cardBottomHex = "#80091224",
            cardStrokeHex = "#4038BDF8",
            carDrawableRes = R.drawable.car_vag_r
        ),
        CockpitCarTheme(
            id = "vw_gti",
            title = "Volkswagen Golf GTI / Passat / Touareg",
            subtitle = "Rouge Tornado GTI & Carbone",
            badge = "VW · GTI",
            topBgHex = "#110709",
            centerMistHex = "#240E12",
            bottomBgHex = "#080304",
            glowHex = "#4DEF4444",
            accentHex = "#EF4444",
            cardTopHex = "#5E2B1115",
            cardBottomHex = "#8015070A",
            cardStrokeHex = "#40EF4444",
            carDrawableRes = R.drawable.car_vag_r
        ),
        CockpitCarTheme(
            id = "vw_tharu",
            title = "Volkswagen Tharu / Tharu XR",
            subtitle = "Bleu Cobalt & Studio Glace",
            badge = "VW · THARU",
            topBgHex = "#060D1A",
            centerMistHex = "#0F1E36",
            bottomBgHex = "#040810",
            glowHex = "#4D3B82F6",
            accentHex = "#3B82F6",
            cardTopHex = "#5E122447",
            cardBottomHex = "#80091326",
            cardStrokeHex = "#403B82F6",
            carDrawableRes = R.drawable.car_vw_tharu
        ),
        CockpitCarTheme(
            id = "vw_troc",
            title = "Volkswagen T-Roc R-Line",
            subtitle = "Champagne Titane & Studio Nuit",
            badge = "VW · T-ROC",
            topBgHex = "#0F0C07",
            centerMistHex = "#1E180E",
            bottomBgHex = "#070503",
            glowHex = "#45F59E0B",
            accentHex = "#F59E0B",
            cardTopHex = "#5E261E10",
            cardBottomHex = "#80141008",
            cardStrokeHex = "#40F59E0B",
            carDrawableRes = R.drawable.car_vw_troc
        ),
        CockpitCarTheme(
            id = "bmw_m",
            title = "BMW Série 3 / X5 M-Sport",
            subtitle = "Bleu Bavarois M & Obsidienne",
            badge = "BMW · M-SPORT",
            topBgHex = "#050A18",
            centerMistHex = "#0B1633",
            bottomBgHex = "#03060E",
            glowHex = "#4D3B82F6",
            accentHex = "#3B82F6",
            cardTopHex = "#5E101F42",
            cardBottomHex = "#80081024",
            cardStrokeHex = "#403B82F6",
            carDrawableRes = R.drawable.car_bmw_m
        ),
        CockpitCarTheme(
            id = "bmw_laser",
            title = "BMW Série 5 / X6 Laser Night",
            subtitle = "Cyan Laser iDrive & Anthracite",
            badge = "BMW · LASER",
            topBgHex = "#041016",
            centerMistHex = "#0A202B",
            bottomBgHex = "#02080B",
            glowHex = "#4D06B6D4",
            accentHex = "#06B6D4",
            cardTopHex = "#5E0F2936",
            cardBottomHex = "#8007161E",
            cardStrokeHex = "#4006B6D4",
            carDrawableRes = R.drawable.car_bmw_laser
        ),
        CockpitCarTheme(
            id = "jetour_dashing",
            title = "Jetour Dashing / T2 / X70 Plus",
            subtitle = "Orange Cyber & Titane Futur",
            badge = "JETOUR · T2",
            topBgHex = "#120B05",
            centerMistHex = "#24160B",
            bottomBgHex = "#090502",
            glowHex = "#4DFB923C",
            accentHex = "#FB923C",
            cardTopHex = "#5E2B1A0D",
            cardBottomHex = "#80160D06",
            cardStrokeHex = "#40FB923C",
            carDrawableRes = R.drawable.hero_car_suv
        ),
        CockpitCarTheme(
            id = "fiat_tipo",
            title = "Fiat Tipo / 500X / Doblo Sport",
            subtitle = "Rouge Corsa & Graphite Italia",
            badge = "FIAT · ITALIA",
            topBgHex = "#12060B",
            centerMistHex = "#240C16",
            bottomBgHex = "#080305",
            glowHex = "#4DE11D48",
            accentHex = "#FB7185",
            cardTopHex = "#5E2A0F1A",
            cardBottomHex = "#8015070D",
            cardStrokeHex = "#40FB7185",
            carDrawableRes = R.drawable.car_renault_amber
        ),
        CockpitCarTheme(
            id = "audi_rs",
            title = "Audi A3 / RS3 / Q8 S-Line",
            subtitle = "Rouge Audi Sport & Virtual Cockpit",
            badge = "AUDI · RS",
            topBgHex = "#0F070A",
            centerMistHex = "#1E0E14",
            bottomBgHex = "#070305",
            glowHex = "#4DF43F5E",
            accentHex = "#F43F5E",
            cardTopHex = "#5E261017",
            cardBottomHex = "#8014070B",
            cardStrokeHex = "#40F43F5E",
            carDrawableRes = R.drawable.car_audi_rs
        ),
        CockpitCarTheme(
            id = "renault_amber",
            title = "Renault Megane / Clio RS-Line",
            subtitle = "Or Ambré & Graphite Studio",
            badge = "RENAULT · RS-LINE",
            topBgHex = "#0B0A08",
            centerMistHex = "#171410",
            bottomBgHex = "#060504",
            glowHex = "#45F59E0B",
            accentHex = "#F59E0B",
            cardTopHex = "#5E211B13",
            cardBottomHex = "#80120F0B",
            cardStrokeHex = "#40F59E0B",
            carDrawableRes = R.drawable.car_renault_amber
        ),
        CockpitCarTheme(
            id = "psa_emerald",
            title = "Peugeot 3008 GT / i-Cockpit",
            subtitle = "Émeraude Nuit & Titane",
            badge = "PEUGEOT · 3008 GT",
            topBgHex = "#060F0D",
            centerMistHex = "#0D1E1A",
            bottomBgHex = "#040908",
            glowHex = "#4510B981",
            accentHex = "#10B981",
            cardTopHex = "#5E10241F",
            cardBottomHex = "#80081411",
            cardStrokeHex = "#4010B981",
            carDrawableRes = R.drawable.car_psa_emerald
        ),
        CockpitCarTheme(
            id = "cn_neon",
            title = "Chery Tiggo 8 Pro / Haval / BYD",
            subtitle = "Néon Violet & Horizon Noir",
            badge = "CHERY · TIGGO 8",
            topBgHex = "#090612",
            centerMistHex = "#150F26",
            bottomBgHex = "#05030A",
            glowHex = "#4DC084FC",
            accentHex = "#C084FC",
            cardTopHex = "#5E1E1433",
            cardBottomHex = "#800E091A",
            cardStrokeHex = "#40C084FC",
            carDrawableRes = R.drawable.car_cn_neon
        ),
        CockpitCarTheme(
            id = "amg_crimson",
            title = "Mercedes-Benz Classe C AMG",
            subtitle = "Obsidienne & Rouge Racing",
            badge = "MERCEDES · AMG",
            topBgHex = "#0E0608",
            centerMistHex = "#1C0C11",
            bottomBgHex = "#070304",
            glowHex = "#4DFB7185",
            accentHex = "#FB7185",
            cardTopHex = "#5E261016",
            cardBottomHex = "#8014070B",
            cardStrokeHex = "#40FB7185",
            carDrawableRes = R.drawable.car_amg_crimson
        ),
        CockpitCarTheme(
            id = "dacia_extreme",
            title = "Dacia Duster / Sandero Stepway",
            subtitle = "Kaki Cuivré Extreme & Adventure",
            badge = "DACIA · EXTREME",
            topBgHex = "#0A0F07",
            centerMistHex = "#172110",
            bottomBgHex = "#050804",
            glowHex = "#4584CC16",
            accentHex = "#84CC16",
            cardTopHex = "#5E1A2611",
            cardBottomHex = "#800D1408",
            cardStrokeHex = "#4084CC16",
            carDrawableRes = R.drawable.car_dacia_duster
        ),
        CockpitCarTheme(
            id = "byd_livan",
            title = "BYD Atto 3 / Livan X3 Pro / Geely",
            subtitle = "Bleu Galaxie EV & Néon Pur",
            badge = "BYD · LIVAN",
            topBgHex = "#060B18",
            centerMistHex = "#0F1A33",
            bottomBgHex = "#03060E",
            glowHex = "#4D60A5FA",
            accentHex = "#60A5FA",
            cardTopHex = "#5E142240",
            cardBottomHex = "#800A1124",
            cardStrokeHex = "#4060A5FA",
            carDrawableRes = R.drawable.car_cn_neon
        ),
        CockpitCarTheme(
            id = "toyota_gr",
            title = "Toyota Corolla / Hilux GR Sport",
            subtitle = "Rouge Gazoo Racing & Titane",
            badge = "TOYOTA · GR",
            topBgHex = "#110708",
            centerMistHex = "#210E10",
            bottomBgHex = "#080304",
            glowHex = "#4DDC2626",
            accentHex = "#EF4444",
            cardTopHex = "#5E261114",
            cardBottomHex = "#8014080A",
            cardStrokeHex = "#40EF4444",
            carDrawableRes = R.drawable.car_psa_emerald
        ),
        CockpitCarTheme(
            id = "gac_gs3",
            title = "GAC GS3 Emzoom R-Style",
            subtitle = "Ardoise Métal & Orange R-Style",
            badge = "GAC · GS3 R",
            topBgHex = "#0B0E14",
            centerMistHex = "#182231",
            bottomBgHex = "#07090E",
            glowHex = "#4DF97316",
            accentHex = "#F97316",
            cardTopHex = "#5E1C2636",
            cardBottomHex = "#800E141E",
            cardStrokeHex = "#45F97316",
            carDrawableRes = R.drawable.car_gac_gs3
        ),
        CockpitCarTheme(
            id = "byd_qin",
            title = "BYD Qin Plus DM-i / Seal / Han",
            subtitle = "Titane Argent & Bleu DiLink EV",
            badge = "BYD · QIN PLUS",
            topBgHex = "#060D1A",
            centerMistHex = "#101E33",
            bottomBgHex = "#040811",
            glowHex = "#4D38BDF8",
            accentHex = "#38BDF8",
            cardTopHex = "#5E122238",
            cardBottomHex = "#80091220",
            cardStrokeHex = "#4538BDF8",
            carDrawableRes = R.drawable.car_byd_qin
        )
    )

    fun byId(id: String?): CockpitCarTheme =
        ALL_THEMES.find { it.id == id } ?: ALL_THEMES.first()

    fun accentById(id: String?): CockpitAccentColor =
        ACCENT_COLORS.find { it.id == id } ?: ACCENT_COLORS.first()

    fun resolveAccentHex(theme: CockpitCarTheme, colorId: String?, isDay: Boolean): String {
        if (colorId.isNullOrBlank() || colorId == "theme") {
            return if (isDay) darkenForDay(theme.accentHex) else theme.accentHex
        }
        val color = accentById(colorId)
        return if (isDay) color.dayHex else color.nightHex
    }

    private fun darkenForDay(hex: String): String {
        return when (hex.uppercase()) {
            "#22D3EE" -> "#0284C7"
            "#38BDF8" -> "#1D4ED8"
            "#F59E0B" -> "#B45309"
            "#10B981" -> "#047857"
            "#C084FC" -> "#7E22CE"
            "#FB7185" -> "#BE123C"
            "#EF4444" -> "#B91C1C"
            "#3B82F6" -> "#1D4ED8"
            "#06B6D4" -> "#0E7490"
            "#FB923C" -> "#C2410C"
            "#F97316" -> "#C2410C"
            "#F43F5E" -> "#BE123C"
            "#84CC16" -> "#4D7C0F"
            "#60A5FA" -> "#1D4ED8"
            else -> "#0284C7"
        }
    }

    fun resolveIsDay(mode: DayNightMode, lightLux: Int?): Boolean {
        return when (mode) {
            DayNightMode.DAY -> true
            DayNightMode.NIGHT -> false
            DayNightMode.AUTO -> {
                if (lightLux != null && lightLux > 0) {
                    lightLux >= 350
                } else {
                    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                    hour in 7..18
                }
            }
        }
    }

    fun buildBackgroundDrawable(
        theme: CockpitCarTheme,
        accentHex: String,
        isDay: Boolean,
        is3D: Boolean
    ): Drawable {
        val noHash = accentHex.removePrefix("#")
        val base = if (isDay) {
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#DCE6F2"),
                    Color.parseColor("#F1F5FA"),
                    Color.parseColor("#E3ECF6"),
                    Color.parseColor("#C2D1E4")
                )
            )
        } else {
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor(theme.topBgHex),
                    Color.parseColor(theme.centerMistHex),
                    Color.parseColor(theme.bottomBgHex)
                )
            )
        }

        // Halo central studio derrière la voiture
        val spotlight = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            setGradientCenter(0.50f, if (is3D) 0.50f else 0.46f)
            gradientRadius = if (is3D) 680f else 560f
            colors = intArrayOf(
                Color.parseColor(if (isDay) "#3A$noHash" else "#64$noHash"),
                Color.parseColor(if (isDay) "#14$noHash" else "#20$noHash"),
                Color.TRANSPARENT
            )
        }

        // Éclat lumineux discret dans le coin supérieur gauche (effet showroom)
        val topSheen = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            setGradientCenter(0.14f, 0.08f)
            gradientRadius = 520f
            colors = intArrayOf(
                Color.parseColor(if (isDay) "#99FFFFFF" else "#22$noHash"),
                Color.TRANSPARENT
            )
        }

        if (!is3D) {
            return LayerDrawable(arrayOf(base, spotlight, topSheen))
        }

        // Reflet d'horizon 3D traversant la scène
        val horizonBeam = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(
                Color.TRANSPARENT,
                Color.parseColor(if (isDay) "#42$noHash" else "#48$noHash"),
                Color.TRANSPARENT
            )
        )
        return LayerDrawable(arrayOf(base, spotlight, topSheen, horizonBeam))
    }

    fun buildFloorGlowDrawable(
        accentHex: String,
        isDay: Boolean,
        is3D: Boolean,
        density: Float
    ): Drawable {
        val noHash = accentHex.removePrefix("#")
        val radial = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            setGradientCenter(0.50f, 0.55f)
            gradientRadius = if (is3D) 310f else 255f
            colors = intArrayOf(
                Color.parseColor(if (isDay) "#46$noHash" else "#72$noHash"),
                Color.parseColor(if (isDay) "#16$noHash" else "#24$noHash"),
                Color.TRANSPARENT
            )
        }
        if (!is3D) return radial

        // Plateau tournant 3D lumineux sous la voiture
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(if (isDay) "#1C0F172A" else "#60030712"))
            setStroke((2f * density).toInt().coerceAtLeast(2), Color.parseColor("#99$noHash"))
        }
        return LayerDrawable(arrayOf(ring, radial))
    }

    fun buildCardDrawable(
        theme: CockpitCarTheme,
        accentHex: String,
        radiusDp: Float,
        density: Float,
        isDay: Boolean,
        is3D: Boolean,
        active: Boolean = false
    ): GradientDrawable {
        val noHash = accentHex.removePrefix("#")
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            cornerRadius = radiusDp * density
            if (active) {
                colors = intArrayOf(
                    Color.parseColor(if (isDay) "#52$noHash" else "#62$noHash"),
                    Color.parseColor(if (isDay) "#30$noHash" else "#38$noHash"),
                    Color.parseColor(if (isDay) "#1C$noHash" else "#20$noHash")
                )
                setStroke((1.6f * density).toInt().coerceAtLeast(2), Color.parseColor(accentHex))
            } else if (isDay) {
                colors = intArrayOf(
                    Color.parseColor("#F7FFFFFF"),
                    Color.parseColor("#E6F0F7FF"),
                    Color.parseColor("#D4E3F1FC")
                )
                val strokeColor = if (is3D) "#75$noHash" else "#48$noHash"
                setStroke(((if (is3D) 1.3f else 1.0f) * density).toInt().coerceAtLeast(1), Color.parseColor(strokeColor))
            } else {
                colors = intArrayOf(
                    Color.parseColor(theme.cardTopHex),
                    Color.parseColor(theme.cardBottomHex)
                )
                val strokeColor = if (is3D) "#5E$noHash" else theme.cardStrokeHex
                setStroke(((if (is3D) 1.3f else 1.0f) * density).toInt().coerceAtLeast(1), Color.parseColor(strokeColor))
            }
        }
    }

    data class GaugeStyle(
        val id: String,
        val name: String,
        val dialBgHex: String,
        val ringHex: String,
        val redlineHex: String,
        val needleHex: String,
        val majorTicks: Int,
        val showInnerArc: Boolean,
        val digitalEmphasis: Boolean
    )

    val GAUGE_STYLES = listOf(
        GaugeStyle("sport_chrono", "Sport Chronographe", "#0B111E", "#1E293B", "#EF4444", "#F8FAFC", 9, true, false),
        GaugeStyle("supercar_v12", "Supercar V12", "#09070C", "#2B1E36", "#FB7185", "#FACC15", 10, true, false),
        GaugeStyle("cyber_hud", "Digital Cyber HUD", "#040B14", "#0F2942", "#F43F5E", "#38BDF8", 12, false, true),
        GaugeStyle("circuit_gt", "Circuit GT Minimal", "#0D0F12", "#262A33", "#DC2626", "#FFFFFF", 8, false, false),
        GaugeStyle("rallye_tactique", "Rallye Tactique", "#10120E", "#2C3026", "#F97316", "#FBBF24", 9, true, true),
        GaugeStyle("ev_futur", "Électrique Futur", "#061014", "#12343B", "#06B6D4", "#A7F3D0", 6, true, true),
        GaugeStyle("retro_gold", "Rétro Aiguille Or", "#141009", "#3B2E18", "#EF4444", "#F59E0B", 9, false, false),
        GaugeStyle("track_telemetry", "Track Telemetry Pro", "#080C12", "#1A2433", "#E11D48", "#34D399", 10, true, true)
    )

    fun gaugeStyleById(id: String?): GaugeStyle =
        GAUGE_STYLES.find { it.id == id } ?: GAUGE_STYLES.first()
}

