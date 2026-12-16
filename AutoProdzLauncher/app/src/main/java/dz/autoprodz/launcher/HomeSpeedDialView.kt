package dz.autoprodz.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Cadran circulaire tactique intégré sur l'écran d'accueil du cockpit :
 * affiche la vitesse en temps réel (OBD2 ou GPS), un arc lumineux dynamique
 * harmonisé au thème actif et les graduations façon cluster sportif.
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
                invalidate()
            }
        }

    var rpmValue: Int? = null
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
                invalidate()
            }
        }

    var isDayMode: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val speedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val needleDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val arcRect = RectF()

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 8f || h <= 8f) return

        val cx = w * 0.5f
        val cy = h * 0.54f
        val radius = (min(w, h) * 0.43f).coerceAtLeast(18f)
        val stroke = (radius * 0.14f).coerceIn(4f, 16f)

        arcRect.set(cx - radius, cy - radius, cx + radius, cy + radius)

        val startAngle = 140f
        val sweepTotal = 260f

        // Piste de fond
        trackPaint.strokeWidth = stroke
        trackPaint.color = if (isDayMode) Color.argb(45, 15, 23, 42) else Color.argb(55, 255, 255, 255)
        canvas.drawArc(arcRect, startAngle, sweepTotal, false, trackPaint)

        // Anneau interne discret
        val innerR = radius * 0.76f
        innerPaint.strokeWidth = (stroke * 0.22f).coerceAtLeast(1.5f)
        innerPaint.color = Color.argb(95, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
        canvas.drawArc(
            RectF(cx - innerR, cy - innerR, cx + innerR, cy + innerR),
            startAngle,
            sweepTotal,
            false,
            innerPaint
        )

        // Graduations
        val ticks = 10
        for (i in 0..ticks) {
            val frac = i / ticks.toFloat()
            val deg = startAngle + sweepTotal * frac
            val rad = deg * PI / 180.0
            val outer = radius * 0.88f
            val inner = if (i % 2 == 0) radius * 0.72f else radius * 0.78f
            tickPaint.strokeWidth = if (i % 2 == 0) 2.5f else 1.5f
            tickPaint.color = if (frac >= 0.80f) {
                Color.parseColor("#EF4444")
            } else if (isDayMode) {
                Color.argb(140, 30, 41, 59)
            } else {
                Color.argb(150, 203, 213, 225)
            }
            canvas.drawLine(
                (cx + cos(rad) * inner).toFloat(),
                (cy + sin(rad) * inner).toFloat(),
                (cx + cos(rad) * outer).toFloat(),
                (cy + sin(rad) * outer).toFloat(),
                tickPaint
            )
        }

        // Arc actif (vitesse 0..220 km/h ou RPM fallback)
        val spd = speedKmh ?: 0
        val progress = when {
            speedKmh != null && spd > 0 -> (spd / 220f).coerceIn(0.03f, 1f)
            rpmValue != null && rpmValue!! > 0 -> ((rpmValue!! - 500) / 6500f).coerceIn(0.04f, 1f)
            else -> 0.04f
        }
        val activeColor = if (spd >= 140) Color.parseColor("#FB7185") else accentColor
        arcPaint.strokeWidth = stroke
        arcPaint.color = activeColor
        canvas.drawArc(arcRect, startAngle, sweepTotal * progress, false, arcPaint)

        // Point lumineux à l'extrémité de l'arc
        val tipRad = (startAngle + sweepTotal * progress) * PI / 180.0
        needleDotPaint.color = Color.WHITE
        canvas.drawCircle(
            (cx + cos(tipRad) * radius).toFloat(),
            (cy + sin(tipRad) * radius).toFloat(),
            stroke * 0.45f,
            needleDotPaint
        )

        // Chiffre vitesse centré
        speedPaint.color = if (isDayMode) Color.parseColor("#0F172A") else Color.WHITE
        speedPaint.textSize = (radius * 0.66f).coerceIn(18f, 52f)
        val spdText = speedKmh?.toString() ?: "0"
        canvas.drawText(spdText, cx, cy + speedPaint.textSize * 0.25f, speedPaint)

        // Unité
        unitPaint.color = if (isDayMode) Color.parseColor("#475569") else Color.parseColor("#94A3B8")
        unitPaint.textSize = (radius * 0.20f).coerceIn(8f, 15f)
        canvas.drawText("KM/H", cx, cy + speedPaint.textSize * 0.25f + unitPaint.textSize * 1.35f, unitPaint)
    }
}
