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
    val carDrawableRes: Int,
    val sceneId: String = id,
    val category: String = "VIDÉO",
    val showHeroCar: Boolean = false,
    val backdropRes: Int = 0,
    val isPhotoReal: Boolean = false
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
        CockpitAccentColor("theme", "Couleur d'origine du thème", "#22D3EE", "#0284C7"),
        CockpitAccentColor("cyan", "Cyan Néon AutoPro", "#22D3EE", "#0284C7"),
        CockpitAccentColor("blue", "Bleu Électrique Spatial", "#38BDF8", "#1D4ED8"),
        CockpitAccentColor("amber", "Or Ambré & Braise", "#F59E0B", "#B45309"),
        CockpitAccentColor("emerald", "Émeraude Aurore", "#10B981", "#047857"),
        CockpitAccentColor("crimson", "Rouge Néon Showroom", "#FB7185", "#BE123C"),
        CockpitAccentColor("violet", "Violet Cyber Fluid", "#C084FC", "#7E22CE"),
        CockpitAccentColor("orange", "Orange Flamme & Magma", "#FB923C", "#C2410C"),
        CockpitAccentColor("titanium", "Chrome Argent Glace", "#E2E8F0", "#334155"),
        CockpitAccentColor("gti_red", "Rouge Volcanique", "#EF4444", "#B91C1C"),
        CockpitAccentColor("bmw_cobalt", "Bleu Cobalt Grille Tron", "#3B82F6", "#1D4ED8"),
        CockpitAccentColor("dacia_lime", "Vert Prairie Soleil", "#84CC16", "#4D7C0F"),
        CockpitAccentColor("pink_cyber", "Magenta Tokyo Pluie", "#EC4899", "#BE185D")
    )

    val ALL_THEMES = listOf(
        // === 6 THÈMES 4K PHOTORÉALISTES LIVE (FIDÈLES À LA VIDÉO) ===
        CockpitCarTheme(
            id = "campfire",
            title = "🔥 Feu de Camp & Braises",
            subtitle = "Photo 4K nocturne, flammes, fumée & étincelles live",
            badge = "FEU DE CAMP",
            topBgHex = "#08090E",
            centerMistHex = "#1E0F08",
            bottomBgHex = "#0F0705",
            glowHex = "#55FB923C",
            accentHex = "#FB923C",
            cardTopHex = "#80180D09",
            cardBottomHex = "#A60C0706",
            cardStrokeHex = "#58FB923C",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "campfire",
            category = "VIDÉO",
            showHeroCar = false,
            backdropRes = R.drawable.bg_theme_campfire,
            isPhotoReal = true
        ),
        CockpitCarTheme(
            id = "koi_pond",
            title = "🐟 Bassin Koï & Érable Zen",
            subtitle = "Photo 4K, carpes réelles, galets & ondulations d'eau",
            badge = "BASSIN KOÏ",
            topBgHex = "#052C34",
            centerMistHex = "#0A4B57",
            bottomBgHex = "#062229",
            glowHex = "#4D22D3EE",
            accentHex = "#22D3EE",
            cardTopHex = "#80071F26",
            cardBottomHex = "#A604141A",
            cardStrokeHex = "#5822D3EE",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "koi_pond",
            category = "VIDÉO",
            showHeroCar = false,
            backdropRes = R.drawable.bg_theme_koi_pond,
            isPhotoReal = true
        ),
        CockpitCarTheme(
            id = "dandelion",
            title = "🌿 Prairie Pissenlit & Soleil",
            subtitle = "Macro 4K, rayons dorés, bokeh & graines au vent",
            badge = "PISSENLIT",
            topBgHex = "#0B3A26",
            centerMistHex = "#1D5E36",
            bottomBgHex = "#0D2B1B",
            glowHex = "#4DA3E635",
            accentHex = "#A3E635",
            cardTopHex = "#800C2418",
            cardBottomHex = "#A607170F",
            cardStrokeHex = "#58A3E635",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "dandelion",
            category = "VIDÉO",
            showHeroCar = false,
            backdropRes = R.drawable.bg_theme_dandelion,
            isPhotoReal = true
        ),
        CockpitCarTheme(
            id = "black_hole",
            title = "🕳️ Trou Noir & Astronaute",
            subtitle = "Rendu IMAX, disque d'accrétion & vortex cosmique",
            badge = "TROU NOIR",
            topBgHex = "#02040B",
            centerMistHex = "#08122E",
            bottomBgHex = "#02040A",
            glowHex = "#5538BDF8",
            accentHex = "#38BDF8",
            cardTopHex = "#80081329",
            cardBottomHex = "#A6040A17",
            cardStrokeHex = "#5838BDF8",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "black_hole",
            category = "VIDÉO",
            showHeroCar = false,
            backdropRes = R.drawable.bg_theme_black_hole,
            isPhotoReal = true
        ),
        CockpitCarTheme(
            id = "saturn_cosmos",
            title = "🪐 Saturne & Anneaux Dorés",
            subtitle = "Photo NASA 4K, croissant doré & étoiles scintillantes",
            badge = "SATURNE",
            topBgHex = "#02050E",
            centerMistHex = "#0A1426",
            bottomBgHex = "#03050C",
            glowHex = "#4DF59E0B",
            accentHex = "#F59E0B",
            cardTopHex = "#800C1424",
            cardBottomHex = "#A6060A14",
            cardStrokeHex = "#58F59E0B",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "saturn_cosmos",
            category = "VIDÉO",
            showHeroCar = false,
            backdropRes = R.drawable.bg_theme_saturn_cosmos,
            isPhotoReal = true
        ),
        CockpitCarTheme(
            id = "earth_orbit",
            title = "🌍 Terre de Nuit & Maghreb",
            subtitle = "Vue ISS 4K, lumières des villes & aura bleue",
            badge = "TERRE ISS",
            topBgHex = "#01030A",
            centerMistHex = "#040B1C",
            bottomBgHex = "#020612",
            glowHex = "#5538BDF8",
            accentHex = "#60A5FA",
            cardTopHex = "#80071226",
            cardBottomHex = "#A6040A17",
            cardStrokeHex = "#5860A5FA",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "earth_orbit",
            category = "VIDÉO",
            showHeroCar = false,
            backdropRes = R.drawable.bg_theme_earth_orbit,
            isPhotoReal = true
        ),

        // === 5 THÈMES ANIMÉS HAUTE PRÉCISION (VIDÉO SUITE) ===
        CockpitCarTheme(
            id = "neon_showroom",
            title = "🚗 Showroom Néon Rouge 3D",
            subtitle = "Studio LED cinématique, sol miroir & voiture 3D",
            badge = "SHOWROOM",
            topBgHex = "#070306",
            centerMistHex = "#1A050B",
            bottomBgHex = "#050204",
            glowHex = "#55EF4444",
            accentHex = "#EF4444",
            cardTopHex = "#78240D12",
            cardBottomHex = "#9E120609",
            cardStrokeHex = "#58EF4444",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "neon_showroom",
            category = "VIDÉO",
            showHeroCar = true
        ),
        CockpitCarTheme(
            id = "cyber_grid",
            title = "🟦 Grille Cyber Tron Bleue",
            subtitle = "Horizon cobalt volumétrique & perspective 3D laser",
            badge = "CYBER GRID",
            topBgHex = "#020612",
            centerMistHex = "#051940",
            bottomBgHex = "#08296B",
            glowHex = "#553B82F6",
            accentHex = "#3B82F6",
            cardTopHex = "#780A1C40",
            cardBottomHex = "#9E050E24",
            cardStrokeHex = "#5860A5FA",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "cyber_grid",
            category = "VIDÉO",
            showHeroCar = false
        ),
        CockpitCarTheme(
            id = "fluid_ink",
            title = "🎨 Encres Fluides & Fumée Néon",
            subtitle = "Voiles bleu, ambre, or & violet en fusion lumineuse",
            badge = "FLUID INK",
            topBgHex = "#09102E",
            centerMistHex = "#070A1A",
            bottomBgHex = "#140924",
            glowHex = "#55C084FC",
            accentHex = "#C084FC",
            cardTopHex = "#7818102E",
            cardBottomHex = "#9E0B0719",
            cardStrokeHex = "#58C084FC",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "fluid_ink",
            category = "VIDÉO",
            showHeroCar = false
        ),
        CockpitCarTheme(
            id = "ocean_turtles",
            title = "🐢 Océan & Rayons Solaires",
            subtitle = "Abysses turquoise, faisceaux lumineux & bulles",
            badge = "OCÉAN ZEN",
            topBgHex = "#0B78AB",
            centerMistHex = "#034B78",
            bottomBgHex = "#041C30",
            glowHex = "#4D06B6D4",
            accentHex = "#22D3EE",
            cardTopHex = "#78062338",
            cardBottomHex = "#9E041524",
            cardStrokeHex = "#5838BDF8",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "ocean_turtles",
            category = "VIDÉO",
            showHeroCar = false
        ),
        CockpitCarTheme(
            id = "liquid_chrome",
            title = "🪞 Chrome Liquide & Miroir 3D",
            subtitle = "Rubans métalliques brossés & reflets spéculaires",
            badge = "CHROME 3D",
            topBgHex = "#080B12",
            centerMistHex = "#1A2433",
            bottomBgHex = "#06080D",
            glowHex = "#4DE2E8F0",
            accentHex = "#E2E8F0",
            cardTopHex = "#78151D2B",
            cardBottomHex = "#9E0B0F17",
            cardStrokeHex = "#58CBD5E1",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "liquid_chrome",
            category = "VIDÉO",
            showHeroCar = false
        ),

        // === 5 CRÉATIONS BONUS IMPROVISÉES (OPTIMISÉES OLED) ===
        CockpitCarTheme(
            id = "aurora",
            title = "✨ Aurore Boréale Arctique",
            subtitle = "Voiles émeraude, cyan & violet sous les étoiles",
            badge = "AURORE",
            topBgHex = "#020917",
            centerMistHex = "#06212E",
            bottomBgHex = "#040B14",
            glowHex = "#4D10B981",
            accentHex = "#10B981",
            cardTopHex = "#5C0B2624",
            cardBottomHex = "#80061616",
            cardStrokeHex = "#4810B981",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "aurora",
            category = "BONUS",
            showHeroCar = false
        ),
        CockpitCarTheme(
            id = "cyber_rain",
            title = "🌧️ Pluie Néon Tokyo",
            subtitle = "Averses cyan/magenta & bokeh nocturne cyberpunk",
            badge = "TOKYO PLUIE",
            topBgHex = "#070314",
            centerMistHex = "#13072A",
            bottomBgHex = "#040914",
            glowHex = "#4DEC4899",
            accentHex = "#EC4899",
            cardTopHex = "#5C221033",
            cardBottomHex = "#8012081D",
            cardStrokeHex = "#48EC4899",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "cyber_rain",
            category = "BONUS",
            showHeroCar = false
        ),
        CockpitCarTheme(
            id = "thunderstorm",
            title = "⚡ Orage Électrique Bleu",
            subtitle = "Nuages indigo mouvants & éclairs haute tension",
            badge = "ORAGE",
            topBgHex = "#040914",
            centerMistHex = "#0F1D3A",
            bottomBgHex = "#030712",
            glowHex = "#5538BDF8",
            accentHex = "#38BDF8",
            cardTopHex = "#5C101F3A",
            cardBottomHex = "#80081124",
            cardStrokeHex = "#4838BDF8",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "thunderstorm",
            category = "BONUS",
            showHeroCar = false
        ),
        CockpitCarTheme(
            id = "volcanic_lava",
            title = "🌋 Magma & Volcan Obsidienne",
            subtitle = "Rivières de lave dorées & braises pulsantes",
            badge = "VOLCAN",
            topBgHex = "#0D0504",
            centerMistHex = "#2A0805",
            bottomBgHex = "#110403",
            glowHex = "#55EF4444",
            accentHex = "#F97316",
            cardTopHex = "#5C2B100A",
            cardBottomHex = "#80170805",
            cardStrokeHex = "#48F97316",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "volcanic_lava",
            category = "BONUS",
            showHeroCar = false
        ),
        CockpitCarTheme(
            id = "sahara_stars",
            title = "🏜️ Sahara Étoilé DZ",
            subtitle = "Dunes au crépuscule, Voie lactée & étoiles filantes",
            badge = "SAHARA DZ",
            topBgHex = "#040818",
            centerMistHex = "#1D1B4B",
            bottomBgHex = "#1C0F08",
            glowHex = "#4DF59E0B",
            accentHex = "#F59E0B",
            cardTopHex = "#5C29180B",
            cardBottomHex = "#80140C06",
            cardStrokeHex = "#48F59E0B",
            carDrawableRes = R.drawable.hero_car_suv,
            sceneId = "sahara_stars",
            category = "BONUS",
            showHeroCar = false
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
        val digitalEmphasis: Boolean,
        val dayDialBgHex: String = "#EEF2F7",
        val dayRingHex: String = "#CBD5E1",
        val dayTextHex: String = "#0F172A",
        val secondaryHex: String = "#38BDF8",
        val motif: String = "none",
        val thinDigits: Boolean = false
    )

    val GAUGE_STYLES = listOf(
        // === CLASSIQUE + 4 FAMILLES × 3 VARIANTES ORIGINALES (JOUR / NUIT + VECTEUR) ===
        GaugeStyle(
            id = "classic_sobre",
            name = "Classique sobre",
            dialBgHex = "#0B0F17",
            ringHex = "#243044",
            redlineHex = "#DC2626",
            needleHex = "#F8FAFC",
            majorTicks = 8,
            showInnerArc = false,
            digitalEmphasis = false,
            dayDialBgHex = "#F1F5F9",
            dayRingHex = "#CBD5E1",
            dayTextHex = "#0F172A",
            secondaryHex = "#64748B",
            motif = "classic"
        ),
        // --- Famille Sport (GT / Trek / Turbo) ---
        GaugeStyle(
            id = "sport_red",
            name = "Sport · GT",
            dialBgHex = "#070709",
            ringHex = "#271418",
            redlineHex = "#EF4444",
            needleHex = "#FF2E43",
            majorTicks = 10,
            showInnerArc = true,
            digitalEmphasis = true,
            dayDialBgHex = "#F8FAFC",
            dayRingHex = "#FECACA",
            dayTextHex = "#111827",
            secondaryHex = "#B91C1C",
            motif = "sport",
            thinDigits = true
        ),
        GaugeStyle(
            id = "sport_trek",
            name = "Sport · Trek",
            dialBgHex = "#090F0D",
            ringHex = "#1E312A",
            redlineHex = "#F97316",
            needleHex = "#FBBF24",
            majorTicks = 9,
            showInnerArc = true,
            digitalEmphasis = false,
            dayDialBgHex = "#F2F7F4",
            dayRingHex = "#B7D0C4",
            dayTextHex = "#0F241C",
            secondaryHex = "#10B981",
            motif = "sport_trek"
        ),
        GaugeStyle(
            id = "sport_turbo",
            name = "Sport · Turbo",
            dialBgHex = "#0A0908",
            ringHex = "#331F12",
            redlineHex = "#FF3B30",
            needleHex = "#FB923C",
            majorTicks = 12,
            showInnerArc = true,
            digitalEmphasis = true,
            dayDialBgHex = "#FFF7ED",
            dayRingHex = "#FED7AA",
            dayTextHex = "#1C1917",
            secondaryHex = "#EA580C",
            motif = "sport_turbo",
            thinDigits = true
        ),
        // --- Famille Prestige (Roy / Almaz / Saphir) ---
        GaugeStyle(
            id = "prestige_gold",
            name = "Prestige · Roy",
            dialBgHex = "#070D1B",
            ringHex = "#26334D",
            redlineHex = "#D97706",
            needleHex = "#FBBF24",
            majorTicks = 8,
            showInnerArc = true,
            digitalEmphasis = false,
            dayDialBgHex = "#F4F6FA",
            dayRingHex = "#CBD5E1",
            dayTextHex = "#0F172A",
            secondaryHex = "#D4AF37",
            motif = "prestige"
        ),
        GaugeStyle(
            id = "prestige_almaz",
            name = "Prestige · Almaz",
            dialBgHex = "#080B10",
            ringHex = "#2A3240",
            redlineHex = "#E11D48",
            needleHex = "#E2E8F0",
            majorTicks = 10,
            showInnerArc = true,
            digitalEmphasis = false,
            dayDialBgHex = "#F8FAFC",
            dayRingHex = "#CBD5E1",
            dayTextHex = "#0F172A",
            secondaryHex = "#94A3B8",
            motif = "prestige_almaz",
            thinDigits = true
        ),
        GaugeStyle(
            id = "prestige_saphir",
            name = "Prestige · Saphir",
            dialBgHex = "#050B1C",
            ringHex = "#172A54",
            redlineHex = "#F43F5E",
            needleHex = "#60A5FA",
            majorTicks = 8,
            showInnerArc = true,
            digitalEmphasis = false,
            dayDialBgHex = "#EFF6FF",
            dayRingHex = "#BFDBFE",
            dayTextHex = "#0F172A",
            secondaryHex = "#3B82F6",
            motif = "prestige_saphir"
        ),
        // --- Famille Néon (Cyber / Laser / Tokyo) ---
        GaugeStyle(
            id = "neon_cyber",
            name = "Néon · Cyber",
            dialBgHex = "#090414",
            ringHex = "#2A154A",
            redlineHex = "#EC4899",
            needleHex = "#22D3EE",
            majorTicks = 12,
            showInnerArc = true,
            digitalEmphasis = true,
            dayDialBgHex = "#F5F3FF",
            dayRingHex = "#DDD6FE",
            dayTextHex = "#1E1B4B",
            secondaryHex = "#A855F7",
            motif = "neon"
        ),
        GaugeStyle(
            id = "neon_laser",
            name = "Néon · Laser",
            dialBgHex = "#05040F",
            ringHex = "#26123B",
            redlineHex = "#F43F5E",
            needleHex = "#A3E635",
            majorTicks = 12,
            showInnerArc = true,
            digitalEmphasis = true,
            dayDialBgHex = "#F4F4FF",
            dayRingHex = "#C7D2FE",
            dayTextHex = "#1E1B4B",
            secondaryHex = "#D946EF",
            motif = "neon_laser",
            thinDigits = true
        ),
        GaugeStyle(
            id = "neon_tokyo",
            name = "Néon · Tokyo",
            dialBgHex = "#060812",
            ringHex = "#1B2340",
            redlineHex = "#FB7185",
            needleHex = "#38BDF8",
            majorTicks = 10,
            showInnerArc = true,
            digitalEmphasis = true,
            dayDialBgHex = "#F0F9FF",
            dayRingHex = "#BAE6FD",
            dayTextHex = "#0C4A6E",
            secondaryHex = "#EC4899",
            motif = "neon_tokyo",
            thinDigits = true
        ),
        // --- Famille Désert / Maghreb (Sahara / Djurdjura / Kasba) ---
        GaugeStyle(
            id = "desert_maghreb",
            name = "Désert · Sahara",
            dialBgHex = "#140F0A",
            ringHex = "#3E2C1A",
            redlineHex = "#EA580C",
            needleHex = "#F59E0B",
            majorTicks = 8,
            showInnerArc = true,
            digitalEmphasis = false,
            dayDialBgHex = "#FAF3E7",
            dayRingHex = "#DFC9A6",
            dayTextHex = "#3B2613",
            secondaryHex = "#C2853F",
            motif = "desert"
        ),
        GaugeStyle(
            id = "desert_djurdjura",
            name = "Désert · Djurdjura",
            dialBgHex = "#0A1016",
            ringHex = "#243447",
            redlineHex = "#F97316",
            needleHex = "#E2E8F0",
            majorTicks = 8,
            showInnerArc = true,
            digitalEmphasis = false,
            dayDialBgHex = "#F0F4F8",
            dayRingHex = "#C2D1E0",
            dayTextHex = "#102A43",
            secondaryHex = "#60A5FA",
            motif = "desert_djurdjura"
        ),
        GaugeStyle(
            id = "desert_kasba",
            name = "Désert · Kasba",
            dialBgHex = "#140B09",
            ringHex = "#42241B",
            redlineHex = "#DC2626",
            needleHex = "#2DD4BF",
            majorTicks = 8,
            showInnerArc = true,
            digitalEmphasis = false,
            dayDialBgHex = "#FDF3EE",
            dayRingHex = "#E5C1B2",
            dayTextHex = "#3E1B12",
            secondaryHex = "#14B8A6",
            motif = "desert_kasba"
        ),
        // === 8 STYLES CLASSIQUES CONSERVÉS ===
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

