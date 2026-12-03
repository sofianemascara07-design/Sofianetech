package dz.autoprodz.launcher

import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable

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

enum class TabletSizeProfile(val id: String, val label: String) {
    AUTO("auto", "Automatique (Écran détecté)"),
    COMPACT("compact", "Compact / Smartphone 6\"–7\" (1024×600)"),
    MEDIUM("medium", "Autoradio Standard 9\"–10\" (1280×720)"),
    LARGE("large", "Grande Tablette / Ultrawide 11\"–14\"")
}

object CockpitThemes {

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

    fun buildBackgroundDrawable(theme: CockpitCarTheme): Drawable {
        val base = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor(theme.topBgHex),
                Color.parseColor(theme.centerMistHex),
                Color.parseColor(theme.bottomBgHex)
            )
        )
        val spotlight = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            setGradientCenter(0.50f, 0.50f)
            gradientRadius = 560f
            colors = intArrayOf(
                Color.parseColor(theme.glowHex),
                Color.TRANSPARENT
            )
        }
        return LayerDrawable(arrayOf(base, spotlight))
    }

    fun buildFloorGlowDrawable(theme: CockpitCarTheme): Drawable {
        return GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            setGradientCenter(0.50f, 0.50f)
            gradientRadius = 260f
            colors = intArrayOf(
                Color.parseColor(theme.glowHex),
                Color.TRANSPARENT
            )
        }
    }

    fun buildCardDrawable(theme: CockpitCarTheme, radiusDp: Float, density: Float, active: Boolean = false): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            orientation = GradientDrawable.Orientation.TOP_BOTTOM
            cornerRadius = radiusDp * density
            if (active) {
                val accentNoHash = theme.accentHex.removePrefix("#")
                colors = intArrayOf(
                    Color.parseColor("#44$accentNoHash"),
                    Color.parseColor("#1F$accentNoHash")
                )
                setStroke((1.5f * density).toInt().coerceAtLeast(1), Color.parseColor(theme.accentHex))
            } else {
                colors = intArrayOf(
                    Color.parseColor(theme.cardTopHex),
                    Color.parseColor(theme.cardBottomHex)
                )
                setStroke((1f * density).toInt().coerceAtLeast(1), Color.parseColor(theme.cardStrokeHex))
            }
        }
    }
}
