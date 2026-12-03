package dz.autoprodz.launcher

import android.graphics.Color
import android.graphics.drawable.GradientDrawable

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
    val cardFillHex: String,
    val cardStrokeHex: String,
    val carStyle: String // "suv_x50", "sport_sedan", "suv_gt"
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
            title = "SUV Sport (Geely Coolray / X50)",
            subtitle = "Studio Glace & Cyan Sport",
            badge = "COOLRAY / X50",
            topBgHex = "#0D121C",
            centerMistHex = "#1E2432",
            bottomBgHex = "#090D14",
            glowHex = "#6640475A",
            accentHex = "#22D3EE",
            cardFillHex = "#4D262F40",
            cardStrokeHex = "#28FFFFFF",
            carStyle = "suv_x50"
        ),
        CockpitCarTheme(
            id = "vag_r",
            title = "Volkswagen / Audi (Golf · Tiguan R)",
            subtitle = "Bleu R-Line & Carbone",
            badge = "VAG · R-LINE",
            topBgHex = "#070E1F",
            centerMistHex = "#132347",
            bottomBgHex = "#050A17",
            glowHex = "#662563EB",
            accentHex = "#38BDF8",
            cardFillHex = "#52132544",
            cardStrokeHex = "#3838BDF8",
            carStyle = "sport_sedan"
        ),
        CockpitCarTheme(
            id = "renault_amber",
            title = "Renault / Dacia (Clio 5 · Duster · Megane)",
            subtitle = "Or Ambré & Graphite",
            badge = "RENAULT / DACIA",
            topBgHex = "#120F0A",
            centerMistHex = "#292014",
            bottomBgHex = "#0C0A07",
            glowHex = "#55D97706",
            accentHex = "#F59E0B",
            cardFillHex = "#4D292117",
            cardStrokeHex = "#38F59E0B",
            carStyle = "sport_sedan"
        ),
        CockpitCarTheme(
            id = "psa_emerald",
            title = "Peugeot / Citroën (208 · 3008 i-Cockpit)",
            subtitle = "Émeraude Nuit & Titane",
            badge = "PEUGEOT / PSA",
            topBgHex = "#071412",
            centerMistHex = "#102C26",
            bottomBgHex = "#050D0B",
            glowHex = "#5510B981",
            accentHex = "#10B981",
            cardFillHex = "#4D132924",
            cardStrokeHex = "#3810B981",
            carStyle = "suv_x50"
        ),
        CockpitCarTheme(
            id = "cn_neon",
            title = "Chery / Haval / BYD (Tiggo · H6 · Atto)",
            subtitle = "Néon Violet & Horizon",
            badge = "CHERY / HAVAL / BYD",
            topBgHex = "#110B1F",
            centerMistHex = "#241740",
            bottomBgHex = "#090612",
            glowHex = "#668B5CF6",
            accentHex = "#C084FC",
            cardFillHex = "#4D24183B",
            cardStrokeHex = "#38C084FC",
            carStyle = "suv_gt"
        ),
        CockpitCarTheme(
            id = "amg_crimson",
            title = "Mercedes / BMW (AMG · M-Sport)",
            subtitle = "Carbone & Rouge Racing",
            badge = "AMG / M-SPORT",
            topBgHex = "#16090D",
            centerMistHex = "#2E121A",
            bottomBgHex = "#0C0507",
            glowHex = "#66E11D48",
            accentHex = "#FB7185",
            cardFillHex = "#4D291219",
            cardStrokeHex = "#38FB7185",
            carStyle = "sport_sedan"
        )
    )

    fun byId(id: String?): CockpitCarTheme =
        ALL_THEMES.find { it.id == id } ?: ALL_THEMES.first()

    fun buildBackgroundDrawable(theme: CockpitCarTheme): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(
                Color.parseColor(theme.topBgHex),
                Color.parseColor(theme.centerMistHex),
                Color.parseColor(theme.bottomBgHex)
            )
        )
    }

    fun buildCardDrawable(theme: CockpitCarTheme, radiusDp: Float, density: Float, active: Boolean = false): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density
            if (active) {
                setColor(Color.parseColor("#33" + theme.accentHex.removePrefix("#")))
                setStroke((1.5f * density).toInt().coerceAtLeast(1), Color.parseColor(theme.accentHex))
            } else {
                setColor(Color.parseColor(theme.cardFillHex))
                setStroke((1f * density).toInt().coerceAtLeast(1), Color.parseColor(theme.cardStrokeHex))
            }
        }
    }
}
