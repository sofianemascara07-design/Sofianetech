package dz.autoprodz.launcher

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Bus mémoire léger partageant la télémétrie OBD2 entre MainActivity et GaugeClusterActivity
 * sans ouvrir de deuxième session Bluetooth/Wi-Fi.
 */
object ObdTelemetryBus {
    @Volatile
    var latest: ObdTelemetry = ObdTelemetry()
        private set

    fun post(telemetry: ObdTelemetry) {
        latest = telemetry
    }
}

enum class ClusterSpeedSource {
    NONE,
    GPS_ESTIMATED,
    OBD2,
    DEMO
}

/**
 * Tableau de bord virtuel vectoriel dessiné au Canvas (aucune bibliothèque externe, aucun firmware écrit).
 * - 5 thèmes originaux jour/nuit : Classique sobre, Sport, Prestige, Néon, Désert/Maghreb + 8 styles hérités
 * - Mention explicite « estimé (GPS) » lorsque la vitesse vient du GPS
 * - État d'attente explicite « Branchez un adaptateur OBD2 » pour RPM / Carburant / Température / DTC
 *   lorsque l'adaptateur n'est pas connecté (jamais un 0 trompeur)
 * - Mode lecture seule strict : zéro écriture OBD2 / zéro effacement Mode 04
 * - Plafonné à 30 FPS max, version simplifiée si isLowRamDevice()
 */
class GaugeClusterView(
    context: Context,
    private val isLowRam: Boolean
) : View(context) {

    var style: CockpitThemes.GaugeStyle = CockpitThemes.GAUGE_STYLES.first()
    var accentColor: Int = Color.parseColor("#22D3EE")
    var isDayMode: Boolean = false
    var speedKmh: Float = 0f
    var speedSource: ClusterSpeedSource = ClusterSpeedSource.NONE
    var compassHeadingDeg: Float? = null
    var rpm: Float? = null
    var redlineRpm: Int = 6500
    var gearIndex: Int = 0
    var maxSpeedKmh: Float = 0f
    var tripKm: Float = 0f
    var hasGForceSensor: Boolean = false
    var gLat: Float = 0f
    var gLong: Float = 0f
    var obd: ObdTelemetry = ObdTelemetry()
    var engineProfileName: String = ""
    var isDemoActive: Boolean = false

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val motifPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ovalRect = RectF()
    private val barRect = RectF()
    private val motifPath = Path()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val st = style
        val bgColor = Color.parseColor(if (isDayMode) st.dayDialBgHex else st.dialBgHex)
        val ringColor = Color.parseColor(if (isDayMode) st.dayRingHex else st.ringHex)
        val mainTextColor = Color.parseColor(if (isDayMode) st.dayTextHex else "#FFFFFF")
        val mutedTextColor = if (isDayMode) Color.parseColor("#475569") else Color.parseColor("#94A3B8")
        val secondaryColor = Color.parseColor(st.secondaryHex)

        // 0. Fond vectoriel thématique (Jour / Nuit + motifs originaux)
        canvas.drawColor(bgColor)
        drawThemeBackdrop(canvas, w, h, st, secondaryColor)

        val dialRadius = min(w * 0.21f, h * 0.36f)
        val centerY = h * 0.45f
        val leftCx = w * 0.23f
        val rightCx = w * 0.77f
        val midX = w * 0.50f

        // En-tête discret : source de données & boussole GPS si dispo
        drawTopHeader(canvas, w, h, mainTextColor, mutedTextColor, secondaryColor)

        // 1. Compte-tours (gauche) — dépend d'OBD2 (ou mode essai)
        val hasRpm = (obd.connected && obd.rpm != null) || (isDemoActive && rpm != null)
        val maxRpmScale = ((redlineRpm / 1000f) + 1f).coerceIn(6f, 12f) * 1000f
        if (hasRpm) {
            val rpmVal = (rpm ?: 0f).coerceAtLeast(0f)
            val rpmNorm = (rpmVal / maxRpmScale).coerceIn(0f, 1f)
            val gearStr = if (speedKmh < 1.5f) "N" else "${gearIndex + 1}"
            drawDial(
                canvas = canvas,
                cx = leftCx,
                cy = centerY,
                r = dialRadius,
                progress = rpmNorm,
                redFractionStart = (redlineRpm / maxRpmScale).coerceIn(0.65f, 0.95f),
                majorTicks = st.majorTicks,
                mainText = "${rpmVal.roundToInt()}",
                unitText = "${context.getString(R.string.cluster_rpm)} · ${context.getString(R.string.cluster_gear_label)} $gearStr",
                maxLabel = (maxRpmScale / 1000f).roundToInt(),
                st = st,
                ringColor = ringColor,
                textColor = mainTextColor,
                mutedColor = mutedTextColor,
                secondaryColor = secondaryColor,
                waitingLabel = null
            )
        } else {
            // État d'attente honnête : jamais un "0" trompeur
            drawDial(
                canvas = canvas,
                cx = leftCx,
                cy = centerY,
                r = dialRadius,
                progress = 0f,
                redFractionStart = 0.85f,
                majorTicks = st.majorTicks,
                mainText = "—",
                unitText = context.getString(R.string.cluster_rpm),
                maxLabel = (maxRpmScale / 1000f).roundToInt(),
                st = st,
                ringColor = ringColor,
                textColor = mutedTextColor,
                mutedColor = mutedTextColor,
                secondaryColor = secondaryColor,
                waitingLabel = context.getString(R.string.cluster_waiting_obd_short)
            )
        }

        // 2. Compteur de vitesse (droite) — OBD2 ou GPS explicitement marqué « estimé »
        val maxSpeedScale = 260f
        val hasSpeed = speedSource != ClusterSpeedSource.NONE
        val spdNorm = if (hasSpeed) (speedKmh / maxSpeedScale).coerceIn(0f, 1f) else 0f
        val speedBadgeText = when (speedSource) {
            ClusterSpeedSource.GPS_ESTIMATED -> context.getString(R.string.cluster_speed_estimated)
            ClusterSpeedSource.OBD2 -> context.getString(R.string.cluster_obd_badge)
            ClusterSpeedSource.DEMO -> context.getString(R.string.cluster_demo_badge)
            ClusterSpeedSource.NONE -> context.getString(R.string.cluster_no_source_badge)
        }
        drawDial(
            canvas = canvas,
            cx = rightCx,
            cy = centerY,
            r = dialRadius,
            progress = spdNorm,
            redFractionStart = 0.88f,
            majorTicks = 13,
            mainText = if (hasSpeed) "${speedKmh.roundToInt()}" else "—",
            unitText = context.getString(R.string.unit_kmh),
            maxLabel = maxSpeedScale.toInt(),
            st = st,
            ringColor = ringColor,
            textColor = if (hasSpeed) mainTextColor else mutedTextColor,
            mutedColor = mutedTextColor,
            secondaryColor = secondaryColor,
            waitingLabel = if (speedSource == ClusterSpeedSource.GPS_ESTIMATED) speedBadgeText else null
        )

        // Pastille source de vitesse sous le compteur droit
        val pillColor = when (speedSource) {
            ClusterSpeedSource.GPS_ESTIMATED -> Color.parseColor(if (isDayMode) "#B45309" else "#FBBF24")
            ClusterSpeedSource.OBD2 -> Color.parseColor(if (isDayMode) "#047857" else "#34D399")
            ClusterSpeedSource.DEMO -> Color.parseColor(if (isDayMode) "#6D28D9" else "#C084FC")
            ClusterSpeedSource.NONE -> mutedTextColor
        }
        subTextPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        subTextPaint.textSize = h * 0.025f
        subTextPaint.textAlign = Paint.Align.CENTER
        subTextPaint.color = pillColor
        if (speedSource != ClusterSpeedSource.GPS_ESTIMATED) {
            canvas.drawText(speedBadgeText, rightCx, centerY + dialRadius * 0.94f, subTextPaint)
        }

        // 3. Bloc central : Force-G (si capteur présent), jauges Carburant & LDR, Vmax & Trajet
        var cursorY = h * 0.24f
        if (hasGForceSensor) {
            val gRadius = min(w * 0.070f, h * 0.135f)
            val gCy = h * 0.28f
            ringPaint.color = ringColor
            ringPaint.strokeWidth = 2.5f
            canvas.drawCircle(midX, gCy, gRadius, ringPaint)
            if (!isLowRam) {
                canvas.drawCircle(midX, gCy, gRadius * 0.5f, ringPaint)
            }
            tickPaint.color = Color.argb(110, 148, 163, 184)
            tickPaint.strokeWidth = 1.5f
            canvas.drawLine(midX - gRadius, gCy, midX + gRadius, gCy, tickPaint)
            canvas.drawLine(midX, gCy - gRadius, midX, gCy + gRadius, tickPaint)

            val gx = midX + (gLat.coerceIn(-1.5f, 1.5f) / 1.5f) * (gRadius * 0.85f)
            val gy = gCy - (gLong.coerceIn(-1.5f, 1.5f) / 1.5f) * (gRadius * 0.85f)
            fillPaint.color = accentColor
            canvas.drawCircle(gx, gy, gRadius * 0.16f, fillPaint)

            subTextPaint.typeface = Typeface.DEFAULT
            subTextPaint.color = mutedTextColor
            subTextPaint.textSize = h * 0.024f
            canvas.drawText(
                String.format(Locale.US, "G %.2f / %.2f", gLat, gLong),
                midX,
                gCy + gRadius + h * 0.036f,
                subTextPaint
            )
            cursorY = gCy + gRadius + h * 0.085f
        } else {
            cursorY = h * 0.30f
        }

        // Vmax + Trajet
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, if (st.thinDigits) Typeface.NORMAL else Typeface.BOLD)
        textPaint.color = mainTextColor
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = h * 0.040f
        canvas.drawText(
            "${context.getString(R.string.cluster_vmax_label)} ${maxSpeedKmh.roundToInt()} ${context.getString(R.string.unit_kmh)}",
            midX,
            cursorY,
            textPaint
        )

        subTextPaint.typeface = Typeface.DEFAULT
        subTextPaint.color = accentColor
        subTextPaint.textAlign = Paint.Align.CENTER
        subTextPaint.textSize = h * 0.032f
        canvas.drawText(
            String.format(Locale.US, "%s %.2f %s", context.getString(R.string.cluster_trip_label), tripKm, context.getString(R.string.unit_km)),
            midX,
            cursorY + h * 0.052f,
            subTextPaint
        )

        // Barres vectorielles Carburant & Température moteur (OBD2 uniquement)
        val barW = min(w * 0.22f, 260f)
        val barH = maxOf(8f, h * 0.022f)
        val fuelY = cursorY + h * 0.11f
        val fuelPct = if (obd.connected) obd.fuelLevelPct else null
        drawLinearSensorBar(
            canvas = canvas,
            cx = midX,
            y = fuelY,
            barW = barW,
            barH = barH,
            label = context.getString(R.string.cluster_fuel),
            valueText = fuelPct?.let { "$it%" } ?: context.getString(R.string.cluster_waiting_obd_short),
            progress = fuelPct?.let { (it / 100f).coerceIn(0f, 1f) },
            fillColor = if (fuelPct != null && fuelPct < 15) Color.parseColor("#EF4444") else accentColor,
            trackColor = ringColor,
            textColor = mainTextColor,
            mutedColor = mutedTextColor
        )

        val coolantY = fuelY + h * 0.085f
        val coolantC = if (obd.connected) obd.coolantTempC else null
        drawLinearSensorBar(
            canvas = canvas,
            cx = midX,
            y = coolantY,
            barW = barW,
            barH = barH,
            label = context.getString(R.string.cluster_coolant),
            valueText = coolantC?.let { "$it°C" } ?: context.getString(R.string.cluster_waiting_obd_short),
            progress = coolantC?.let { ((it - 40f) / 90f).coerceIn(0f, 1f) },
            fillColor = when {
                coolantC != null && coolantC >= 105 -> Color.parseColor("#EF4444")
                coolantC != null && coolantC >= 98 -> Color.parseColor("#F59E0B")
                else -> Color.parseColor("#10B981")
            },
            trackColor = ringColor,
            textColor = mainTextColor,
            mutedColor = mutedTextColor
        )

        if (engineProfileName.isNotBlank() && coolantY + h * 0.08f < h * 0.78f) {
            subTextPaint.color = mutedTextColor
            subTextPaint.textSize = h * 0.023f
            canvas.drawText(engineProfileName, midX, coolantY + h * 0.075f, subTextPaint)
        }

        // 4. Bandeau d'état bas (OBD2 en direct OU message clair "Branchez un adaptateur OBD2")
        val stripY = h * 0.855f
        subTextPaint.textAlign = Paint.Align.CENTER
        if (obd.connected) {
            val oil = obd.oilTempC?.let { "$it°C" } ?: "—"
            val volt = obd.batteryVoltageV?.let { String.format(Locale.US, "%.1fV", it) } ?: "—"
            val map = obd.mapKpa?.let { "${it} kPa" } ?: (obd.engineLoadPct?.let { "$it%" } ?: "—")
            val dtcCount = obd.dtcCodes.size
            val dtcSegment = if (dtcCount > 0) {
                " · ${context.getString(R.string.cluster_dtc_count_badge, dtcCount)}"
            } else {
                ""
            }
            subTextPaint.color = if (dtcCount > 0 || obd.milOn) {
                Color.parseColor(if (isDayMode) "#B91C1C" else "#FB7185")
            } else {
                Color.parseColor(if (isDayMode) "#047857" else "#34D399")
            }
            subTextPaint.textSize = h * 0.028f
            canvas.drawText(
                "${context.getString(R.string.cluster_obd_badge)} · ${context.getString(R.string.cluster_oil)} $oil · ${context.getString(R.string.cluster_battery)} $volt · MAP $map$dtcSegment",
                midX,
                stripY,
                subTextPaint
            )
        } else {
            subTextPaint.color = Color.parseColor(if (isDayMode) "#B45309" else "#FBBF24")
            subTextPaint.textSize = h * 0.029f
            canvas.drawText(
                context.getString(R.string.cluster_need_adapter),
                midX,
                stripY,
                subTextPaint
            )
        }
    }

    private fun drawThemeBackdrop(
        canvas: Canvas,
        w: Float,
        h: Float,
        st: CockpitThemes.GaugeStyle,
        secondaryColor: Int
    ) {
        if (isLowRam) return
        when (st.motif) {
            "neon" -> {
                val rAlpha = if (isDayMode) 28 else 72
                bgPaint.shader = RadialGradient(
                    w * 0.25f, h * 0.40f, min(w, h) * 0.65f,
                    Color.argb(rAlpha, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = RadialGradient(
                    w * 0.78f, h * 0.50f, min(w, h) * 0.60f,
                    Color.argb(rAlpha, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null
            }
            "prestige" -> {
                val topAlpha = if (isDayMode) 18 else 55
                bgPaint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    Color.argb(topAlpha, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null
                motifPaint.color = Color.argb(if (isDayMode) 45 else 75, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor))
                motifPaint.strokeWidth = 2f
                val pad = min(w, h) * 0.035f
                ovalRect.set(pad, pad, w - pad, h - pad)
                canvas.drawRoundRect(ovalRect, 22f, 22f, motifPaint)
            }
            "sport" -> {
                bgPaint.shader = RadialGradient(
                    w * 0.50f, h * 0.50f, maxOf(w, h) * 0.62f,
                    Color.TRANSPARENT,
                    Color.argb(if (isDayMode) 22 else 64, 239, 68, 68),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null
                motifPaint.color = Color.argb(if (isDayMode) 35 else 65, 239, 68, 68)
                motifPaint.strokeWidth = 2f
                canvas.drawLine(w * 0.06f, h * 0.09f, w * 0.28f, h * 0.09f, motifPaint)
                canvas.drawLine(w * 0.72f, h * 0.09f, w * 0.94f, h * 0.09f, motifPaint)
            }
            "desert" -> {
                // Dégradé chaud ocre/sable discret + frise géométrique inspirée du Maghreb
                bgPaint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    Color.argb(if (isDayMode) 30 else 48, 217, 119, 6),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null

                motifPaint.color = Color.argb(if (isDayMode) 48 else 62, 194, 133, 63)
                motifPaint.strokeWidth = 1.6f
                val step = min(w, h) * 0.06f
                val yTop = h * 0.095f
                val yBot = h * 0.785f
                var x = step * 0.5f
                while (x < w - step * 0.5f) {
                    val r = step * 0.24f
                    motifPath.reset()
                    motifPath.moveTo(x, yTop - r)
                    motifPath.lineTo(x + r, yTop)
                    motifPath.lineTo(x, yTop + r)
                    motifPath.lineTo(x - r, yTop)
                    motifPath.close()
                    canvas.drawPath(motifPath, motifPaint)

                    motifPath.reset()
                    motifPath.moveTo(x, yBot - r)
                    motifPath.lineTo(x + r, yBot)
                    motifPath.lineTo(x, yBot + r)
                    motifPath.lineTo(x - r, yBot)
                    motifPath.close()
                    canvas.drawPath(motifPath, motifPaint)
                    x += step
                }
            }
            "sport_trek" -> {
                // Ambiance rallye / aventure : lignes topographiques discrètes
                bgPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    Color.argb(if (isDayMode) 22 else 46, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor)),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null
                motifPaint.color = Color.argb(if (isDayMode) 40 else 58, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor))
                motifPaint.strokeWidth = 1.6f
                for (i in 0..3) {
                    val yBase = h * (0.11f + i * 0.23f)
                    motifPath.reset()
                    motifPath.moveTo(0f, yBase)
                    motifPath.lineTo(w * 0.16f, yBase - h * 0.025f)
                    motifPath.lineTo(w * 0.34f, yBase + h * 0.015f)
                    motifPath.lineTo(w * 0.66f, yBase - h * 0.018f)
                    motifPath.lineTo(w * 0.84f, yBase + h * 0.022f)
                    motifPath.lineTo(w, yBase - h * 0.010f)
                    canvas.drawPath(motifPath, motifPaint)
                }
            }
            "sport_turbo" -> {
                // Halo ambre/rouge dynamique + double chevron vectoriel
                bgPaint.shader = RadialGradient(
                    w * 0.50f, h * 0.50f, maxOf(w, h) * 0.58f,
                    Color.TRANSPARENT,
                    Color.argb(if (isDayMode) 28 else 72, 234, 88, 12),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null
                motifPaint.color = Color.argb(if (isDayMode) 44 else 72, 251, 146, 60)
                motifPaint.strokeWidth = 2.2f
                for (dx in arrayOf(0f, w * 0.024f)) {
                    val y = h * 0.095f
                    canvas.drawLine(w * 0.05f + dx, y - 9f, w * 0.075f + dx, y, motifPaint)
                    canvas.drawLine(w * 0.075f + dx, y, w * 0.05f + dx, y + 9f, motifPaint)
                    canvas.drawLine(w * 0.95f - dx, y - 9f, w * 0.925f - dx, y, motifPaint)
                    canvas.drawLine(w * 0.925f - dx, y, w * 0.95f - dx, y + 9f, motifPaint)
                }
            }
            "prestige_almaz" -> {
                // Facettes diamant argentées subtiles dans les angles
                val a = if (isDayMode) 22 else 46
                bgPaint.shader = RadialGradient(
                    w * 0.50f, h * 0.18f, maxOf(w, h) * 0.65f,
                    Color.argb(a, 226, 232, 240),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null
                motifPaint.color = Color.argb(if (isDayMode) 45 else 68, 203, 213, 225)
                motifPaint.strokeWidth = 1.5f
                val pad = min(w, h) * 0.032f
                val bevel = min(w, h) * 0.075f
                motifPath.reset()
                motifPath.moveTo(pad + bevel, pad)
                motifPath.lineTo(w - pad - bevel, pad)
                motifPath.lineTo(w - pad, pad + bevel)
                motifPath.lineTo(w - pad, h - pad - bevel)
                motifPath.lineTo(w - pad - bevel, h - pad)
                motifPath.lineTo(pad + bevel, h - pad)
                motifPath.lineTo(pad, h - pad - bevel)
                motifPath.lineTo(pad, pad + bevel)
                motifPath.close()
                canvas.drawPath(motifPath, motifPaint)
            }
            "prestige_saphir" -> {
                // Halo bleu saphir profond + double filet soyeux
                bgPaint.shader = RadialGradient(
                    w * 0.50f, h * 0.48f, min(w, h) * 0.78f,
                    Color.argb(if (isDayMode) 28 else 64, 59, 130, 246),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null
                motifPaint.color = Color.argb(if (isDayMode) 46 else 78, 96, 165, 250)
                motifPaint.strokeWidth = 1.8f
                val p1 = min(w, h) * 0.028f
                val p2 = min(w, h) * 0.042f
                ovalRect.set(p1, p1, w - p1, h - p1)
                canvas.drawRoundRect(ovalRect, 24f, 24f, motifPaint)
                motifPaint.strokeWidth = 1.1f
                ovalRect.set(p2, p2, w - p2, h - p2)
                canvas.drawRoundRect(ovalRect, 18f, 18f, motifPaint)
            }
            "neon_laser" -> {
                // Faisceaux laser diagonaux ultra-fins magenta / acide
                val alpha = if (isDayMode) 26 else 68
                bgPaint.shader = LinearGradient(
                    0f, 0f, w, h,
                    Color.argb(alpha, 217, 70, 239),
                    Color.argb(alpha / 2, 163, 230, 53),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null
                motifPaint.strokeWidth = 1.6f
                motifPaint.color = Color.argb(if (isDayMode) 42 else 74, 217, 70, 239)
                canvas.drawLine(0f, h * 0.14f, w * 0.22f, 0f, motifPaint)
                canvas.drawLine(w * 0.78f, h, w, h * 0.80f, motifPaint)
                motifPaint.color = Color.argb(if (isDayMode) 42 else 74, 163, 230, 53)
                canvas.drawLine(w * 0.78f, 0f, w, h * 0.14f, motifPaint)
                canvas.drawLine(0f, h * 0.80f, w * 0.22f, h, motifPaint)
            }
            "neon_tokyo" -> {
                // Horizon nocturne rose / bleu pluie
                bgPaint.shader = LinearGradient(
                    0f, 0f, w, 0f,
                    Color.argb(if (isDayMode) 24 else 58, 236, 72, 153),
                    Color.argb(if (isDayMode) 24 else 58, 56, 189, 248),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null
                motifPaint.strokeWidth = 1.2f
                motifPaint.color = Color.argb(if (isDayMode) 35 else 52, 56, 189, 248)
                for (i in 1..4) {
                    val y = h * (0.70f + i * 0.032f)
                    canvas.drawLine(w * 0.08f, y, w * 0.92f, y, motifPaint)
                }
            }
            "desert_djurdjura" -> {
                // Silhouette géométrique de crête montagneuse (Kabylie / Atlas) + brume bleutée
                bgPaint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    Color.argb(if (isDayMode) 28 else 56, 96, 165, 250),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null
                motifPaint.color = Color.argb(if (isDayMode) 50 else 68, 148, 163, 184)
                motifPaint.strokeWidth = 1.8f
                val baseY = h * 0.79f
                motifPath.reset()
                motifPath.moveTo(0f, baseY)
                motifPath.lineTo(w * 0.12f, baseY - h * 0.055f)
                motifPath.lineTo(w * 0.22f, baseY - h * 0.025f)
                motifPath.lineTo(w * 0.36f, baseY - h * 0.085f)
                motifPath.lineTo(w * 0.50f, baseY - h * 0.040f)
                motifPath.lineTo(w * 0.64f, baseY - h * 0.092f)
                motifPath.lineTo(w * 0.78f, baseY - h * 0.032f)
                motifPath.lineTo(w * 0.90f, baseY - h * 0.060f)
                motifPath.lineTo(w, baseY)
                canvas.drawPath(motifPath, motifPaint)
            }
            "desert_kasba" -> {
                // Terre cuite & zellige turquoise discret : arcs inspirés des arches maghrébines
                bgPaint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    Color.argb(if (isDayMode) 26 else 52, 20, 184, 166),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, w, h, bgPaint)
                bgPaint.shader = null
                motifPaint.color = Color.argb(if (isDayMode) 48 else 66, 45, 212, 191)
                motifPaint.strokeWidth = 1.6f
                val archR = min(w, h) * 0.09f
                ovalRect.set(w * 0.5f - archR, h * 0.015f, w * 0.5f + archR, h * 0.015f + archR * 1.4f)
                canvas.drawArc(ovalRect, 180f, 180f, false, motifPaint)
                val step = min(w, h) * 0.075f
                var x = step * 0.5f
                val yBot = h * 0.79f
                while (x < w - step * 0.5f) {
                    val r = step * 0.22f
                    canvas.drawRect(x - r, yBot - r, x + r, yBot + r, motifPaint)
                    x += step
                }
            }
        }
    }

    private fun localizedThemeName(st: CockpitThemes.GaugeStyle): String = when (st.id) {
        "classic_sobre" -> context.getString(R.string.cluster_theme_classic)
        "sport_red" -> context.getString(R.string.cluster_theme_sport)
        "sport_trek" -> context.getString(R.string.cluster_theme_sport_trek)
        "sport_turbo" -> context.getString(R.string.cluster_theme_sport_turbo)
        "prestige_gold" -> context.getString(R.string.cluster_theme_prestige)
        "prestige_almaz" -> context.getString(R.string.cluster_theme_prestige_almaz)
        "prestige_saphir" -> context.getString(R.string.cluster_theme_prestige_saphir)
        "neon_cyber" -> context.getString(R.string.cluster_theme_neon)
        "neon_laser" -> context.getString(R.string.cluster_theme_neon_laser)
        "neon_tokyo" -> context.getString(R.string.cluster_theme_neon_tokyo)
        "desert_maghreb" -> context.getString(R.string.cluster_theme_desert)
        "desert_djurdjura" -> context.getString(R.string.cluster_theme_desert_djurdjura)
        "desert_kasba" -> context.getString(R.string.cluster_theme_desert_kasba)
        else -> st.name
    }

    private fun drawTopHeader(
        canvas: Canvas,
        w: Float,
        h: Float,
        mainTextColor: Int,
        mutedColor: Int,
        secondaryColor: Int
    ) {
        val headerY = h * 0.062f
        subTextPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        subTextPaint.textSize = h * 0.028f
        subTextPaint.textAlign = Paint.Align.CENTER
        subTextPaint.color = mainTextColor
        val headingStr = compassHeadingDeg?.let {
            " · ${headingToCardinal(it)} ${it.roundToInt()}°"
        } ?: ""
        canvas.drawText(
            "${context.getString(R.string.cluster_title)} · ${localizedThemeName(style)}$headingStr",
            w * 0.50f,
            headerY,
            subTextPaint
        )

        val statusDotColor = when {
            obd.connected && (obd.milOn || obd.dtcCodes.isNotEmpty()) -> Color.parseColor("#EF4444")
            obd.connected -> Color.parseColor("#10B981")
            else -> secondaryColor
        }
        fillPaint.color = statusDotColor
        val dotX = w * 0.045f
        canvas.drawCircle(dotX, headerY - h * 0.008f, h * 0.009f, fillPaint)
        subTextPaint.textAlign = Paint.Align.LEFT
        subTextPaint.textSize = h * 0.023f
        subTextPaint.color = mutedColor
        val statusLabel = if (obd.connected) {
            context.getString(R.string.cluster_obd_badge)
        } else {
            context.getString(R.string.cluster_not_connected)
        }
        canvas.drawText(statusLabel, dotX + h * 0.020f, headerY, subTextPaint)
    }

    private fun headingToCardinal(deg: Float): String {
        val dirs = arrayOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
        val idx = (((deg % 360f) + 360f) % 360f / 45f).roundToInt() % 8
        return dirs[idx]
    }

    private fun drawLinearSensorBar(
        canvas: Canvas,
        cx: Float,
        y: Float,
        barW: Float,
        barH: Float,
        label: String,
        valueText: String,
        progress: Float?,
        fillColor: Int,
        trackColor: Int,
        textColor: Int,
        mutedColor: Int
    ) {
        val left = cx - barW * 0.5f
        val right = cx + barW * 0.5f
        subTextPaint.textSize = barH * 1.45f
        subTextPaint.typeface = Typeface.DEFAULT
        subTextPaint.color = mutedColor
        subTextPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(label, left, y - barH * 0.5f, subTextPaint)

        subTextPaint.textAlign = Paint.Align.RIGHT
        subTextPaint.color = if (progress != null) textColor else mutedColor
        canvas.drawText(valueText, right, y - barH * 0.5f, subTextPaint)

        barRect.set(left, y, right, y + barH)
        fillPaint.color = trackColor
        canvas.drawRoundRect(barRect, barH * 0.5f, barH * 0.5f, fillPaint)

        if (progress != null && progress > 0f) {
            barRect.set(left, y, left + barW * progress.coerceIn(0.03f, 1f), y + barH)
            fillPaint.color = fillColor
            canvas.drawRoundRect(barRect, barH * 0.5f, barH * 0.5f, fillPaint)
        }
    }

    private fun drawDial(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        progress: Float,
        redFractionStart: Float,
        majorTicks: Int,
        mainText: String,
        unitText: String,
        maxLabel: Int,
        st: CockpitThemes.GaugeStyle,
        ringColor: Int,
        textColor: Int,
        mutedColor: Int,
        secondaryColor: Int,
        waitingLabel: String?
    ) {
        val startAngle = 135f
        val sweepTotal = 270f
        ovalRect.set(cx - r, cy - r, cx + r, cy + r)

        // Anneau de fond
        ringPaint.color = ringColor
        ringPaint.strokeWidth = r * 0.095f
        canvas.drawArc(ovalRect, startAngle, sweepTotal, false, ringPaint)

        // Zone rouge
        val redSweep = sweepTotal * (1f - redFractionStart)
        if (redSweep > 1f) {
            arcPaint.color = Color.parseColor(st.redlineHex)
            arcPaint.strokeWidth = r * 0.085f
            canvas.drawArc(ovalRect, startAngle + sweepTotal * redFractionStart, redSweep, false, arcPaint)
        }

        // Arc actif
        if (progress > 0f) {
            arcPaint.color = if (progress >= redFractionStart) Color.parseColor(st.redlineHex) else accentColor
            arcPaint.strokeWidth = r * 0.095f
            canvas.drawArc(ovalRect, startAngle, sweepTotal * progress.coerceIn(0f, 1f), false, arcPaint)
        }

        if (!isLowRam && st.showInnerArc) {
            val ir = r * 0.78f
            ovalRect.set(cx - ir, cy - ir, cx + ir, cy + ir)
            ringPaint.strokeWidth = 2.5f
            ringPaint.color = Color.argb(115, Color.red(secondaryColor), Color.green(secondaryColor), Color.blue(secondaryColor))
            canvas.drawArc(ovalRect, startAngle, sweepTotal, false, ringPaint)
        }

        // Graduations
        val steps = majorTicks.coerceAtLeast(4)
        for (i in 0..steps) {
            val frac = i.toFloat() / steps
            val deg = startAngle + sweepTotal * frac
            val rad = deg * PI / 180.0
            val outer = r * 0.90f
            val inner = r * 0.78f
            tickPaint.strokeWidth = if (i % 2 == 0) 3.5f else 2f
            tickPaint.color = if (frac >= redFractionStart) Color.parseColor(st.redlineHex) else mutedColor
            canvas.drawLine(
                (cx + cos(rad) * inner).toFloat(),
                (cy + sin(rad) * inner).toFloat(),
                (cx + cos(rad) * outer).toFloat(),
                (cy + sin(rad) * outer).toFloat(),
                tickPaint
            )
            if (!isLowRam && (i % 2 == 0 || steps <= 10)) {
                val lblR = r * 0.64f
                val lblVal = (maxLabel * frac).roundToInt()
                subTextPaint.typeface = Typeface.DEFAULT
                subTextPaint.color = mutedColor
                subTextPaint.textSize = r * 0.125f
                subTextPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(
                    "$lblVal",
                    (cx + cos(rad) * lblR).toFloat(),
                    (cy + sin(rad) * lblR).toFloat() + r * 0.045f,
                    subTextPaint
                )
            }
        }

        // Aiguille (affichée uniquement si valeur réelle présente)
        if (mainText != "—" && (!st.digitalEmphasis || !isLowRam)) {
            val needleDeg = startAngle + sweepTotal * progress.coerceIn(0f, 1f)
            val rad = needleDeg * PI / 180.0
            needlePaint.color = if (isDayMode && st.needleHex.equals("#F8FAFC", ignoreCase = true)) {
                Color.parseColor("#0F172A")
            } else {
                Color.parseColor(st.needleHex)
            }
            needlePaint.strokeWidth = if (st.digitalEmphasis) r * 0.024f else r * 0.040f
            canvas.drawLine(
                cx,
                cy,
                (cx + cos(rad) * (r * 0.82f)).toFloat(),
                (cy + sin(rad) * (r * 0.82f)).toFloat(),
                needlePaint
            )
            fillPaint.color = accentColor
            canvas.drawCircle(cx, cy, r * 0.075f, fillPaint)
        }

        // Lecture numérique centrale
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, if (st.thinDigits) Typeface.NORMAL else Typeface.BOLD)
        textPaint.color = textColor
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = if (st.digitalEmphasis) r * 0.35f else r * 0.29f
        canvas.drawText(mainText, cx, cy + r * 0.42f, textPaint)

        subTextPaint.typeface = Typeface.DEFAULT
        subTextPaint.color = if (mainText != "—") accentColor else mutedColor
        subTextPaint.textAlign = Paint.Align.CENTER
        subTextPaint.textSize = r * 0.115f
        canvas.drawText(unitText, cx, cy + r * 0.60f, subTextPaint)

        if (waitingLabel != null) {
            subTextPaint.color = Color.parseColor(if (isDayMode) "#B45309" else "#FBBF24")
            subTextPaint.textSize = r * 0.098f
            canvas.drawText(waitingLabel, cx, cy + r * 0.82f, subTextPaint)
        }
    }
}

class GaugeClusterActivity : Activity(), SensorEventListener {

    companion object {
        private const val FRAME_INTERVAL_MS = 34L // <= 30 FPS max
        private const val PREF_DISCLAIMER_OK = "cluster_disclaimer_accepted"
    }

    private val prefs by lazy { getSharedPreferences("autoprodz_launcher", MODE_PRIVATE) }
    private val uiHandler = Handler(Looper.getMainLooper())
    private lateinit var gaugeView: GaugeClusterView
    private lateinit var bottomBar: LinearLayout
    private lateinit var btnTheme: Button
    private lateinit var btnColor: Button
    private lateinit var btnDtc: Button
    private lateinit var btnTest: Button
    private lateinit var btnNav: Button
    private lateinit var btnReset: Button
    private lateinit var btnClose: Button

    private var sensorManager: SensorManager? = null
    private var accelSensor: Sensor? = null
    private var locationManager: LocationManager? = null
    private var lastLoc: Location? = null

    private var hasGpsFix: Boolean = false
    private var gpsSpeedKmh: Float = 0f
    private var gpsBearingDeg: Float? = null
    private var maxSpeedKmh: Float = 0f
    private var tripKm: Float = 0f
    private var gLat: Float = 0f
    private var gLong: Float = 0f
    private var animActive = false
    private var lastMovingUiState: Boolean? = null

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            hasGpsFix = true
            gpsSpeedKmh = if (location.hasSpeed()) (location.speed * 3.6f).coerceAtLeast(0f) else 0f
            gpsBearingDeg = if (location.hasBearing()) location.bearing else null
            lastLoc?.let { prev ->
                val d = prev.distanceTo(location)
                if (d in 1f..500f) tripKm += d / 1000f
            }
            lastLoc = location
        }

        @Deprecated("API < 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private val frameTick = object : Runnable {
        override fun run() {
            if (!animActive) return
            updateViewData()
            gaugeView.invalidate()
            uiHandler.postDelayed(this, FRAME_INTERVAL_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        CockpitLocaleHelper.applyLocale(this, prefs)
        super.onCreate(savedInstanceState)
        if (!LicenseManager.isPro(this)) {
            Toast.makeText(this, "Jauges Sport réservées à la version PRO", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = Build.VERSION.SDK_INT >= 19 && (am?.isLowRamDevice == true)

        val root = FrameLayout(this)
        gaugeView = GaugeClusterView(this, isLowRam)
        applyThemeAndStyle()

        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
            ?: sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        gaugeView.hasGForceSensor = (accelSensor != null)

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(0xA6000000.toInt())
        }
        val dp = { v: Int -> (v * resources.displayMetrics.density).roundToInt() }
        fun makeBtn(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { onClick() }
        }

        btnTheme = makeBtn("🎨 ${getString(R.string.cluster_theme)}") { pickGaugeStyle() }
        btnColor = makeBtn("● ${getString(R.string.cluster_car_color)}") { pickAccentColor() }
        btnDtc = makeBtn("⚠ ${getString(R.string.cluster_dtc_btn)}") { openDtcDialog() }
        btnTest = makeBtn("🔊 ${getString(R.string.cluster_engine_test)}") { openEngineTestDialog() }
        btnNav = makeBtn("🧭 ${getString(R.string.cluster_nav_gps)}") { openDefaultNavigationApp() }
        btnReset = makeBtn("↺ ${getString(R.string.cluster_reset_trip)}") {
            tripKm = 0f
            maxSpeedKmh = 0f
        }
        btnClose = makeBtn(getString(R.string.cluster_close)) { finish() }

        bottomBar.addView(btnTheme, LinearLayout.LayoutParams(0, dp(42), 1f))
        bottomBar.addView(btnColor, LinearLayout.LayoutParams(0, dp(42), 1f))
        bottomBar.addView(btnDtc, LinearLayout.LayoutParams(0, dp(42), 0.85f))
        bottomBar.addView(btnTest, LinearLayout.LayoutParams(0, dp(42), 0.9f))
        bottomBar.addView(btnNav, LinearLayout.LayoutParams(0, dp(42), 0.95f))
        bottomBar.addView(btnReset, LinearLayout.LayoutParams(0, dp(42), 0.8f))
        bottomBar.addView(btnClose, LinearLayout.LayoutParams(0, dp(42), 0.7f))

        root.addView(gaugeView, FrameLayout.LayoutParams(-1, -1))
        root.addView(bottomBar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)

        maybeShowFirstLaunchDisclaimer()
    }

    private fun maybeShowFirstLaunchDisclaimer() {
        if (prefs.getBoolean(PREF_DISCLAIMER_OK, false)) return
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.cluster_disclaimer_title))
            .setMessage(getString(R.string.cluster_disclaimer))
            .setCancelable(false)
            .setPositiveButton(getString(R.string.cluster_disclaimer_ok)) { _, _ ->
                prefs.edit().putBoolean(PREF_DISCLAIMER_OK, true).apply()
            }
            .show()
    }

    private fun applyThemeAndStyle() {
        val theme = CockpitThemes.byId(prefs.getString("car_theme_id", "suv_ice"))
        val colorId = prefs.getString("color_id", "theme")
        val dnMode = DayNightMode.values().find { it.id == prefs.getString("day_night_mode", "auto") } ?: DayNightMode.AUTO
        val isDay = CockpitThemes.resolveIsDay(dnMode, null)
        val accentHex = CockpitThemes.resolveAccentHex(theme, colorId, isDay)
        gaugeView.accentColor = Color.parseColor(accentHex)
        gaugeView.isDayMode = isDay
        gaugeView.style = CockpitThemes.gaugeStyleById(prefs.getString("gauge_style_id", "classic_sobre"))
    }

    private fun currentSpeedForSafety(): Pair<Int?, Int?> {
        val obd = ObdTelemetryBus.latest
        return (if (obd.connected) obd.speedKmh else null) to (if (hasGpsFix) gpsSpeedKmh.roundToInt() else null)
    }

    private fun updateViewData() {
        val engine = EngineSoundHolder.get(this)
        val obd = ObdTelemetryBus.latest
        val demoSpd = engine.liveDemoSpeedKmh

        val (spd, source) = when {
            demoSpd != null -> demoSpd to ClusterSpeedSource.DEMO
            obd.connected && obd.speedKmh != null -> obd.speedKmh.toFloat() to ClusterSpeedSource.OBD2
            hasGpsFix -> gpsSpeedKmh to ClusterSpeedSource.GPS_ESTIMATED
            else -> 0f to ClusterSpeedSource.NONE
        }
        if (source != ClusterSpeedSource.NONE && spd > maxSpeedKmh) maxSpeedKmh = spd

        val profile = EngineSound.PROFILES[engine.profileIndex.coerceIn(0, EngineSound.PROFILES.size - 1)]
        val rpmVal: Float? = when {
            demoSpd != null || engine.running -> engine.liveRpm
            obd.connected && obd.rpm != null -> obd.rpm.toFloat()
            else -> null
        }

        engine.update(spd.roundToInt(), if (obd.connected) obd.rpm else null, if (obd.connected) obd.throttlePct else null)

        gaugeView.speedKmh = spd
        gaugeView.speedSource = source
        gaugeView.compassHeadingDeg = if (hasGpsFix) gpsBearingDeg else null
        gaugeView.rpm = rpmVal
        gaugeView.isDemoActive = (demoSpd != null || engine.running)
        gaugeView.redlineRpm = profile.redlineRpm.coerceAtLeast(4000)
        gaugeView.gearIndex = engine.liveGear
        gaugeView.maxSpeedKmh = maxSpeedKmh
        gaugeView.tripKm = tripKm
        gaugeView.gLat = gLat
        gaugeView.gLong = gLong
        gaugeView.obd = obd
        gaugeView.engineProfileName = if (obd.connected || demoSpd != null) {
            "${profile.name} · ${engine.drivingStyle.label}"
        } else {
            ""
        }

        // Badge DTC dynamique
        val dtcCount = obd.dtcCodes.size
        btnDtc.text = if (dtcCount > 0) {
            "⚠ ${getString(R.string.cluster_dtc_count_badge, dtcCount)}"
        } else {
            "⚠ ${getString(R.string.cluster_dtc_btn)}"
        }
        btnDtc.setTextColor(if (dtcCount > 0 || obd.milOn) Color.parseColor("#FB7185") else Color.WHITE)

        // Sécurité conduite : masque les réglages distracteurs lorsque le véhicule roule
        val (obdSpd, gpsSpd) = currentSpeedForSafety()
        val moving = SpeedSafetyGuard.isVehicleMoving(obdSpd, gpsSpd)
        if (lastMovingUiState != moving) {
            lastMovingUiState = moving
            val vis = if (moving) View.GONE else View.VISIBLE
            btnTheme.visibility = vis
            btnColor.visibility = vis
            btnDtc.visibility = vis
            btnTest.visibility = vis
            btnReset.visibility = vis
        }
    }

    private fun pickGaugeStyle() {
        val (obdSpd, gpsSpd) = currentSpeedForSafety()
        if (SpeedSafetyGuard.blockIfMoving(this, obdSpd, gpsSpd)) return

        val curId = gaugeView.style.id
        val labels = CockpitThemes.GAUGE_STYLES.map { st ->
            val localized = when (st.id) {
                "classic_sobre" -> getString(R.string.cluster_theme_classic)
                "sport_red" -> getString(R.string.cluster_theme_sport)
                "sport_trek" -> getString(R.string.cluster_theme_sport_trek)
                "sport_turbo" -> getString(R.string.cluster_theme_sport_turbo)
                "prestige_gold" -> getString(R.string.cluster_theme_prestige)
                "prestige_almaz" -> getString(R.string.cluster_theme_prestige_almaz)
                "prestige_saphir" -> getString(R.string.cluster_theme_prestige_saphir)
                "neon_cyber" -> getString(R.string.cluster_theme_neon)
                "neon_laser" -> getString(R.string.cluster_theme_neon_laser)
                "neon_tokyo" -> getString(R.string.cluster_theme_neon_tokyo)
                "desert_maghreb" -> getString(R.string.cluster_theme_desert)
                "desert_djurdjura" -> getString(R.string.cluster_theme_desert_djurdjura)
                "desert_kasba" -> getString(R.string.cluster_theme_desert_kasba)
                else -> st.name
            }
            (if (st.id == curId) "✓ " else "") + localized
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("${getString(R.string.cluster_theme)} (${CockpitThemes.GAUGE_STYLES.size})")
            .setItems(labels) { _, which ->
                val chosen = CockpitThemes.GAUGE_STYLES[which]
                prefs.edit().putString("gauge_style_id", chosen.id).apply()
                gaugeView.style = chosen
                gaugeView.invalidate()
            }
            .setNegativeButton(getString(R.string.cluster_close), null)
            .show()
    }

    private fun pickAccentColor() {
        val (obdSpd, gpsSpd) = currentSpeedForSafety()
        if (SpeedSafetyGuard.blockIfMoving(this, obdSpd, gpsSpd)) return

        val curColorId = prefs.getString("color_id", "theme")
        val options = CockpitThemes.ACCENT_COLORS
        val labels = options.map { c -> (if (c.id == curColorId) "✓ " else "") + c.name }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.cluster_car_color))
            .setItems(labels) { _, which ->
                prefs.edit().putString("color_id", options[which].id).apply()
                applyThemeAndStyle()
                gaugeView.invalidate()
            }
            .setNegativeButton(getString(R.string.cluster_close), null)
            .show()
    }

    private fun openDtcDialog() {
        val (obdSpd, gpsSpd) = currentSpeedForSafety()
        if (SpeedSafetyGuard.blockIfMoving(this, obdSpd, gpsSpd)) return

        val obd = ObdTelemetryBus.latest
        if (!obd.connected) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.cluster_dtc_title))
                .setMessage(getString(R.string.cluster_need_adapter))
                .setPositiveButton(getString(R.string.cluster_close), null)
                .show()
            return
        }

        val lang = resolveActiveLang()
        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (18 * resources.displayMetrics.density).roundToInt()
            setPadding(p, p / 2, p, p / 2)
        }

        container.addView(TextView(this).apply {
            text = if (obd.milOn) getString(R.string.cluster_mil_on) else getString(R.string.cluster_mil_off)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (obd.milOn) Color.parseColor("#DC2626") else Color.parseColor("#059669"))
        })

        fun appendSection(header: String, codes: List<String>) {
            container.addView(TextView(this).apply {
                text = "\n$header"
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
            })
            if (codes.isEmpty()) {
                container.addView(TextView(this).apply {
                    text = getString(R.string.cluster_dtc_none)
                    textSize = 13f
                    setTextColor(Color.parseColor("#64748B"))
                })
            } else {
                codes.forEach { rawCode ->
                    val norm = DtcDictionary.normalize(rawCode)
                    val entry = DtcDictionary.lookup(norm)
                    val isMaker = entry == null && DtcDictionary.isManufacturerSpecific(norm)
                    val color = when {
                        entry?.severity == DtcSeverity.URGENT -> Color.parseColor("#DC2626")
                        entry?.severity == DtcSeverity.WATCH -> Color.parseColor("#D97706")
                        else -> Color.parseColor("#64748B")
                    }
                    val badge = when {
                        entry?.severity == DtcSeverity.URGENT -> getString(R.string.cluster_dtc_severity_urgent)
                        entry?.severity == DtcSeverity.WATCH -> getString(R.string.cluster_dtc_severity_watch)
                        isMaker -> getString(R.string.cluster_dtc_unknown_maker)
                        else -> getString(R.string.cluster_dtc_unknown_code)
                    }
                    val detail = entry?.label(lang) ?: badge
                    container.addView(TextView(this).apply {
                        text = if (entry != null) "• $norm [$badge] — $detail" else "• $norm — $detail"
                        textSize = 13f
                        setTextColor(color)
                        setPadding(0, 6, 0, 6)
                    })
                }
            }
        }

        appendSection(getString(R.string.cluster_dtc_confirmed_header, obd.dtcCodes.size), obd.dtcCodes)
        appendSection(getString(R.string.cluster_dtc_pending_header, obd.pendingDtcCodes.size), obd.pendingDtcCodes)

        container.addView(TextView(this).apply {
            text = "\n${getString(R.string.obd_readonly_notice)}"
            textSize = 11.5f
            setTextColor(Color.parseColor("#64748B"))
        })

        scroll.addView(container)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.cluster_dtc_title))
            .setView(scroll)
            .setPositiveButton(getString(R.string.cluster_close), null)
            .show()
    }

    private fun resolveActiveLang(): String {
        val saved = CockpitLocaleHelper.getSavedLanguage(prefs)
        if (saved in listOf("fr", "ar", "en")) return saved
        return Locale.getDefault().language.lowercase(Locale.US).take(2).let {
            if (it in listOf("ar", "en")) it else "fr"
        }
    }

    private fun openEngineTestDialog() {
        val (obdSpd, gpsSpd) = currentSpeedForSafety()
        if (SpeedSafetyGuard.blockIfMoving(this, obdSpd, gpsSpd)) return
        val engine = EngineSoundHolder.get(this)
        EngineSoundDialog.show(this, engine, prefs, null) {
            applyThemeAndStyle()
        }
    }

    private fun openDefaultNavigationApp() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(this, "Aucune application de navigation détectée", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onResume() {
        super.onResume()
        CockpitLocaleHelper.applyLocale(this, prefs)
        applyThemeAndStyle()
        val engine = EngineSoundHolder.get(this)
        if (prefs.getBoolean("engine_on", false) && !engine.running) {
            engine.start()
        }
        animActive = true
        uiHandler.post(frameTick)

        try {
            accelSensor?.let { sensorManager?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        } catch (_: Exception) {}

        val gpsOk = Build.VERSION.SDK_INT < 23 ||
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (gpsOk) {
            try {
                val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                locationManager = lm
                if (lm?.isProviderEnabled(LocationManager.GPS_PROVIDER) == true) {
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, gpsListener)
                }
            } catch (_: Exception) {}
        }
    }

    override fun onPause() {
        super.onPause()
        animActive = false
        uiHandler.removeCallbacks(frameTick)
        try { sensorManager?.unregisterListener(this) } catch (_: Exception) {}
        try { locationManager?.removeUpdates(gpsListener) } catch (_: Exception) {}
        val engine = EngineSoundHolder.get(this)
        if (!prefs.getBoolean("engine_bg", false) && !engine.isDemoActive()) {
            engine.stop()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.values.size < 2) return
        if (event.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION) {
            gLat += ((event.values[0] / 9.81f) - gLat) * 0.2f
            gLong += ((event.values[1] / 9.81f) - gLong) * 0.2f
        } else if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            gLat += ((event.values[0] / 9.81f) - gLat) * 0.12f
            gLong += (((event.values[1] - 9.81f) / 9.81f) - gLong) * 0.12f
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
