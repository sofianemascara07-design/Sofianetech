package dz.autoprodz.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Cadran circulaire digital haut de gamme (style cluster sport / EV OEM) :
 * - Fond radial verre/porcelaine adapté Jour & Nuit
 * - Anneau extérieur fin + halo lumineux doux sous l'arc actif
 * - Arc dégradé multi-couleurs avec animation fluide de la vitesse
 * - Graduations majeures/mineures, zone rouge et repères numériques (0..200)
 * - Point lumineux double couche en bout d'arc + badge KM/H & source (GPS / ECU / BYD)
 */
class HomeSpeedDialView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var speedKmh: Int? = null
        set(value) {
            if (field != value) {
                field = value
                animateToTarget()
            }
        }

    var rpmValue: Int? = null
        set(value) {
            if (field != value) {
                field = value
                if (speedKmh == null) animateToTarget()
                else invalidate()
            }
        }

    var sourceLabel: String = "GPS"
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    var accentColor: Int = Color.parseColor("#22D3EE")
        set(value) {
            if (field != value) {
                field = value
                cachedShaderKey = ""
                invalidate()
            }
        }

    var isDayMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                cachedShaderKey = ""
                invalidate()
            }
        }

    private var displayedProgress: Float = 0.02f
    private var progressAnimator: ValueAnimator? = null
    private var cachedShaderKey: String = ""
    private var cachedFaceShader: RadialGradient? = null
    private var cachedArcShader: SweepGradient? = null

    private val facePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val innerRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val speedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val unitBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val unitStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val srcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val dotHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val dotCorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private val arcRect = RectF()
    private val innerRect = RectF()
    private val pillRect = RectF()
    private val sweepMatrix = Matrix()

    private val startAngle = 138f
    private val sweepTotal = 264f
    private val maxSpeed = 220f

    private fun targetProgress(): Float {
        val spd = speedKmh ?: 0
        return when {
            speedKmh != null && spd > 0 -> (spd / maxSpeed).coerceIn(0.025f, 1f)
            rpmValue != null && rpmValue!! > 0 -> ((rpmValue!! - 500) / 6500f).coerceIn(0.03f, 1f)
            else -> 0.018f
        }
    }

    private fun animateToTarget() {
        val target = targetProgress()
        progressAnimator?.cancel()
        if (windowToken == null) {
            displayedProgress = target
            invalidate()
            return
        }
        progressAnimator = ValueAnimator.ofFloat(displayedProgress, target).apply {
            duration = 320L
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                displayedProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        progressAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    private fun blendColor(a: Int, b: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * t).roundToInt()
        val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * t).roundToInt()
        val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).roundToInt()
        return Color.rgb(r, g, bl)
    }

    private fun ensureShaders(cx: Float, cy: Float, radius: Float) {
        val key = "${cx.roundToInt()}x${cy.roundToInt()}x${radius.roundToInt()}_${accentColor}_$isDayMode"
        if (key == cachedShaderKey && cachedFaceShader != null && cachedArcShader != null) return
        cachedShaderKey = key

        val r = Color.red(accentColor)
        val g = Color.green(accentColor)
        val b = Color.blue(accentColor)

        cachedFaceShader = if (isDayMode) {
            RadialGradient(
                cx, cy - radius * 0.14f, radius * 1.15f,
                intArrayOf(
                    Color.argb(235, 255, 255, 255),
                    Color.argb(215, 234, 242, 252),
                    blendColor(Color.rgb(212, 224, 240), accentColor, 0.10f)
                ),
                floatArrayOf(0f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
        } else {
            RadialGradient(
                cx, cy - radius * 0.16f, radius * 1.18f,
                intArrayOf(
                    blendColor(Color.rgb(19, 28, 46), accentColor, 0.16f),
                    Color.rgb(10, 16, 29),
                    Color.rgb(5, 9, 18)
                ),
                floatArrayOf(0f, 0.68f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        val startTone = blendColor(accentColor, Color.parseColor("#38BDF8"), 0.35f)
        val brightTone = blendColor(accentColor, Color.WHITE, if (isDayMode) 0.10f else 0.30f)
        val warnTone = Color.parseColor("#F59E0B")
        val redTone = Color.parseColor("#F43F5E")

        // Positions alignées sur l'arc (0..264° / 360°)
        val endFrac = sweepTotal / 360f
        val sweep = SweepGradient(
            cx, cy,
            intArrayOf(startTone, accentColor, brightTone, warnTone, redTone, startTone),
            floatArrayOf(0f, endFrac * 0.32f, endFrac * 0.62f, endFrac * 0.80f, endFrac * 0.98f, 1f)
        )
        sweepMatrix.setRotate(startAngle - 6f, cx, cy)
        sweep.setLocalMatrix(sweepMatrix)
        cachedArcShader = sweep
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 12f || h <= 12f) return

        val cx = w * 0.5f
        val cy = h * 0.525f
        val radius = (min(w, h) * 0.435f).coerceAtLeast(24f)
        val stroke = (radius * 0.125f).coerceIn(5f, 16f)
        val r = Color.red(accentColor)
        val g = Color.green(accentColor)
        val b = Color.blue(accentColor)

        ensureShaders(cx, cy, radius)

        // 1. Disque de cadran radial (effet profondeur cockpit)
        facePaint.shader = cachedFaceShader
        canvas.drawCircle(cx, cy, radius * 1.07f, facePaint)

        // 2. Couronne extérieure fine (bezel métallique)
        bezelPaint.strokeWidth = (stroke * 0.16f).coerceIn(1.2f, 2.4f)
        bezelPaint.color = if (isDayMode) {
            Color.argb(65, r, g, b)
        } else {
            Color.argb(85, r, g, b)
        }
        canvas.drawCircle(cx, cy, radius * 1.07f, bezelPaint)

        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        // 3. Piste de fond épaisse
        trackPaint.strokeWidth = stroke
        trackPaint.color = if (isDayMode) {
            Color.argb(38, 15, 23, 42)
        } else {
            Color.argb(46, 226, 232, 240)
        }
        canvas.drawArc(arcRect, startAngle, sweepTotal, false, trackPaint)

        // 4. Anneau interne ultra-fin accentué
        val innerR = radius * 0.77f
        innerRect.set(cx - innerR, cy - innerR, cx + innerR, cy + innerR)
        innerRingPaint.strokeWidth = (stroke * 0.16f).coerceIn(1.1f, 2.2f)
        innerRingPaint.color = Color.argb(if (isDayMode) 75 else 90, r, g, b)
        canvas.drawArc(innerRect, startAngle, sweepTotal, false, innerRingPaint)

        // 5. Graduations fines (0..220 km/h : 22 segments) + repères majeurs & chiffres
        val totalTicks = 22
        val labelSize = (radius * 0.115f).coerceIn(7f, 13f)
        labelPaint.textSize = labelSize
        for (i in 0..totalTicks) {
            val frac = i / totalTicks.toFloat()
            val deg = startAngle + sweepTotal * frac
            val rad = deg * PI / 180.0
            val isMajor = (i % 4 == 0) || i == totalTicks
            val isMid = (i % 2 == 0) && !isMajor
            val outer = radius * 0.895f
            val inner = when {
                isMajor -> radius * 0.765f
                isMid -> radius * 0.81f
                else -> radius * 0.845f
            }
            val isActiveTick = frac <= displayedProgress + 0.01f
            val isRedZone = frac >= 0.76f
            tickPaint.strokeWidth = when {
                isMajor -> (radius * 0.028f).coerceIn(1.8f, 3.4f)
                isMid -> (radius * 0.018f).coerceIn(1.2f, 2.2f)
                else -> (radius * 0.011f).coerceIn(0.9f, 1.5f)
            }
            tickPaint.color = when {
                isRedZone -> Color.argb(if (isActiveTick) 255 else 175, 244, 63, 94)
                isActiveTick -> accentColor
                isDayMode -> Color.argb(if (isMajor) 145 else 80, 30, 41, 59)
                else -> Color.argb(if (isMajor) 155 else 82, 203, 213, 225)
            }
            canvas.drawLine(
                (cx + cos(rad) * inner).toFloat(),
                (cy + sin(rad) * inner).toFloat(),
                (cx + cos(rad) * outer).toFloat(),
                (cy + sin(rad) * outer).toFloat(),
                tickPaint
            )

            // Chiffres de l'échelle (0, 40, 80, 120, 160, 200)
            if (i % 4 == 0 && radius >= 54f) {
                val labelR = radius * 0.635f
                labelPaint.color = when {
                    isRedZone -> Color.argb(215, 244, 63, 94)
                    isActiveTick -> if (isDayMode) blendColor(accentColor, Color.BLACK, 0.25f) else Color.WHITE
                    isDayMode -> Color.argb(150, 51, 65, 85)
                    else -> Color.argb(155, 148, 163, 184)
                }
                val lx = (cx + cos(rad) * labelR).toFloat()
                val ly = (cy + sin(rad) * labelR).toFloat() + labelSize * 0.34f
                canvas.drawText((i * 10).toString(), lx, ly, labelPaint)
            }
        }

        // 6. Halo lumineux large sous l'arc actif
        val activeSweep = (sweepTotal * displayedProgress).coerceAtLeast(3f)
        glowPaint.strokeWidth = stroke * 1.9f
        glowPaint.color = if ((speedKmh ?: 0) >= 160) {
            Color.argb(if (isDayMode) 48 else 72, 244, 63, 94)
        } else {
            Color.argb(if (isDayMode) 42 else 68, r, g, b)
        }
        canvas.drawArc(arcRect, startAngle, activeSweep, false, glowPaint)

        // 7. Arc actif dégradé
        arcPaint.strokeWidth = stroke * 1.02f
        arcPaint.shader = cachedArcShader
        canvas.drawArc(arcRect, startAngle, activeSweep, false, arcPaint)
        arcPaint.shader = null

        // 8. Point lumineux double couche à la pointe de l'arc
        val tipRad = (startAngle + activeSweep) * PI / 180.0
        val tipX = (cx + cos(tipRad) * radius).toFloat()
        val tipY = (cy + sin(tipRad) * radius).toFloat()
        val tipHighlight = if ((speedKmh ?: 0) >= 160) Color.parseColor("#F43F5E") else accentColor
        dotHaloPaint.color = Color.argb(115, Color.red(tipHighlight), Color.green(tipHighlight), Color.blue(tipHighlight))
        canvas.drawCircle(tipX, tipY, stroke * 0.88f, dotHaloPaint)
        dotCorePaint.color = Color.WHITE
        canvas.drawCircle(tipX, tipY, stroke * 0.42f, dotCorePaint)

        // 9. Chiffre vitesse centré (gros, net, lisible plein soleil)
        val spdText = speedKmh?.toString() ?: "0"
        speedPaint.color = if (isDayMode) Color.parseColor("#0F172A") else Color.WHITE
        speedPaint.textSize = (radius * 0.62f).coerceIn(20f, 54f)
        if (!isDayMode) {
            speedPaint.setShadowLayer(radius * 0.12f, 0f, 0f, Color.argb(110, r, g, b))
        } else {
            speedPaint.clearShadowLayer()
        }
        val numBaseline = cy + speedPaint.textSize * 0.18f
        canvas.drawText(spdText, cx, numBaseline, speedPaint)
        speedPaint.clearShadowLayer()

        // 10. Capsule compacte "KM/H"
        unitPaint.textSize = (radius * 0.155f).coerceIn(8f, 13f)
        val unitText = "KM/H"
        val pillW = unitPaint.measureText(unitText) + radius * 0.24f
        val pillH = unitPaint.textSize * 1.65f
        val pillTop = numBaseline + radius * 0.08f
        pillRect.set(cx - pillW * 0.5f, pillTop, cx + pillW * 0.5f, pillTop + pillH)
        unitBgPaint.color = if (isDayMode) Color.argb(26, r, g, b) else Color.argb(38, r, g, b)
        unitStrokePaint.strokeWidth = 1.1f
        unitStrokePaint.color = Color.argb(if (isDayMode) 85 else 110, r, g, b)
        canvas.drawRoundRect(pillRect, pillH * 0.5f, pillH * 0.5f, unitBgPaint)
        canvas.drawRoundRect(pillRect, pillH * 0.5f, pillH * 0.5f, unitStrokePaint)
        unitPaint.color = if (isDayMode) blendColor(accentColor, Color.parseColor("#0F172A"), 0.35f) else accentColor
        canvas.drawText(unitText, cx, pillRect.centerY() + unitPaint.textSize * 0.35f, unitPaint)

        // 11. Micro-badge source dans l'ouverture basse du cadran (GPS / ECU / BYD)
        if (sourceLabel.isNotBlank() && radius >= 48f) {
            srcPaint.textSize = (radius * 0.13f).coerceIn(7f, 11f)
            srcPaint.color = if (isDayMode) Color.argb(185, 51, 65, 85) else Color.argb(190, 203, 213, 225)
            val srcY = cy + radius * 0.80f
            canvas.drawText(sourceLabel, cx, srcY, srcPaint)
        }
    }
}
