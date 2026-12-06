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
        CockpitAccentColor("titanium", "Blanc Titane Glace", "#E2E8F0", "#334155")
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
                    Color.parseColor("#CFDCEB"),
                    Color.parseColor("#E8EFF8"),
                    Color.parseColor("#BACAE0")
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

        val spotlight = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            setGradientCenter(0.50f, if (is3D) 0.54f else 0.50f)
            gradientRadius = if (is3D) 640f else 520f
            colors = intArrayOf(
                Color.parseColor(if (isDay) "#30$noHash" else "#55$noHash"),
                Color.TRANSPARENT
            )
        }

        if (!is3D) {
            return LayerDrawable(arrayOf(base, spotlight))
        }

        // 3D Cockpit horizon lighting sheen
        val horizonBeam = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(
                Color.TRANSPARENT,
                Color.parseColor(if (isDay) "#38$noHash" else "#40$noHash"),
                Color.TRANSPARENT
            )
        )
        return LayerDrawable(arrayOf(base, spotlight, horizonBeam))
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
            gradientRadius = if (is3D) 290f else 240f
            colors = intArrayOf(
                Color.parseColor(if (isDay) "#3D$noHash" else "#66$noHash"),
                Color.TRANSPARENT
            )
        }
        if (!is3D) return radial

        // 3D Showroom turntable glowing ellipse ring beneath the car
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(if (isDay) "#180F172A" else "#55030712"))
            setStroke((2f * density).toInt().coerceAtLeast(2), Color.parseColor("#88$noHash"))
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
                    Color.parseColor(if (isDay) "#44$noHash" else "#52$noHash"),
                    Color.parseColor(if (isDay) "#22$noHash" else "#24$noHash")
                )
                setStroke((1.7f * density).toInt().coerceAtLeast(2), Color.parseColor(accentHex))
            } else if (isDay) {
                colors = intArrayOf(
                    Color.parseColor("#EBF7FAFF"),
                    Color.parseColor("#D4E4EEF8")
                )
                val strokeColor = if (is3D) "#70$noHash" else "#401E293B"
                setStroke(((if (is3D) 1.3f else 1.0f) * density).toInt().coerceAtLeast(1), Color.parseColor(strokeColor))
            } else {
                colors = intArrayOf(
                    Color.parseColor(theme.cardTopHex),
                    Color.parseColor(theme.cardBottomHex)
                )
                val strokeColor = if (is3D) "#52$noHash" else theme.cardStrokeHex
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

