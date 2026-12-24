package dz.autoprodz.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Sphère / cercle animé style cockpit IA (inspiré des assistants embarqués Flyme / Jetour).
 * Réagit en temps réel au volume du microphone (onRmsChanged) et à la synthèse vocale (TTS).
 */
class JarvisOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    enum class OrbState {
        IDLE,
        LISTENING,
        THINKING,
        SPEAKING
    }

    var orbState: OrbState = OrbState.IDLE
        set(value) {
            if (field != value) {
                field = value
                if (value == OrbState.IDLE) {
                    targetAudioLevel = 0f
                }
                invalidate()
            }
        }

    private var accentColor: Int = Color.parseColor("#22D3EE")
    private var phase: Float = 0f
    private var smoothAudioLevel: Float = 0f
    private var targetAudioLevel: Float = 0f
    private var animator: ValueAnimator? = null

    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val spherePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val specPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val wavePath = Path()
    private val clipPath = Path()
    private val orbRect = RectF()
    private val arcRect = RectF()

    fun setAccentColor(color: Int) {
        accentColor = color
        invalidate()
    }

    /** Alimente l'amplitude sonore du micro (`rmsdB` typiquement entre -2 et 12). */
    fun setAudioRmsDb(rmsDb: Float) {
        val normalized = ((rmsDb + 1f) / 11f).coerceIn(0f, 1f)
        targetAudioLevel = normalized
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        startLoop()
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isAttachedToWindow) {
            startLoop()
        } else {
            stopLoop()
        }
    }

    private fun startLoop() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 4000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val speed = when (orbState) {
                    OrbState.IDLE -> 0.022f
                    OrbState.LISTENING -> 0.058f
                    OrbState.THINKING -> 0.088f
                    OrbState.SPEAKING -> 0.072f
                }
                phase = (phase + speed) % (2f * PI.toFloat())
                val synthLevel = when (orbState) {
                    OrbState.SPEAKING -> 0.42f + 0.30f * ((sin(phase * 3.1f) + 1f) * 0.5f)
                    OrbState.THINKING -> 0.25f + 0.15f * ((sin(phase * 2.4f) + 1f) * 0.5f)
                    OrbState.LISTENING -> maxOf(targetAudioLevel, 0.18f + 0.12f * ((sin(phase * 2.2f) + 1f) * 0.5f))
                    OrbState.IDLE -> 0.06f
                }
                smoothAudioLevel += (synthLevel - smoothAudioLevel) * 0.22f
                invalidate()
            }
            start()
        }
    }

    private fun stopLoop() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val cx = w * 0.5f
        val cy = h * 0.5f
        val minDim = min(w, h)
        val baseRadius = minDim * 0.30f
        val breath = when (orbState) {
            OrbState.IDLE -> 1f + 0.035f * sin(phase)
            OrbState.LISTENING -> 1f + 0.045f * sin(phase * 1.8f) + smoothAudioLevel * 0.11f
            OrbState.THINKING -> 1f + 0.03f * sin(phase * 2.2f)
            OrbState.SPEAKING -> 1f + 0.04f * sin(phase * 2.5f) + smoothAudioLevel * 0.10f
        }
        val radius = baseRadius * breath

        val (coreBright, coreMid, coreDeep, glowColor) = when (orbState) {
            OrbState.IDLE -> QuadColors(
                Color.parseColor("#7DD3FC"),
                Color.parseColor("#0EA5E9"),
                Color.parseColor("#0C2A5A"),
                blendWithAlpha(Color.parseColor("#38BDF8"), 105)
            )
            OrbState.LISTENING -> QuadColors(
                Color.parseColor("#E0F2FE"),
                Color.parseColor("#0284C7"),
                Color.parseColor("#1D4ED8"),
                blendWithAlpha(Color.parseColor("#38BDF8"), 165)
            )
            OrbState.THINKING -> QuadColors(
                Color.parseColor("#A5F3FC"),
                Color.parseColor("#6366F1"),
                Color.parseColor("#1E1B4B"),
                blendWithAlpha(Color.parseColor("#818CF8"), 160)
            )
            OrbState.SPEAKING -> QuadColors(
                Color.parseColor("#BAE6FD"),
                accentColor,
                Color.parseColor("#0369A1"),
                blendWithAlpha(accentColor, 170)
            )
        }

        // 1. Halo externe diffus multi-couches
        val haloRadius = minDim * 0.49f
        haloPaint.shader = RadialGradient(
            cx, cy, haloRadius,
            intArrayOf(glowColor, blendWithAlpha(coreMid, 45), Color.TRANSPARENT),
            floatArrayOf(0.28f, 0.64f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, haloRadius, haloPaint)

        // 2. Anneaux d'onde pulsés externes
        val density = resources.displayMetrics.density
        val ringCount = if (orbState == OrbState.IDLE) 2 else 3
        for (i in 0 until ringCount) {
            val t = ((phase / (2f * PI.toFloat())) + i.toFloat() / ringCount) % 1f
            val r = radius * (1.04f + t * (0.34f + smoothAudioLevel * 0.24f))
            val alpha = ((1f - t) * (if (orbState == OrbState.IDLE) 72 else 145)).toInt().coerceIn(0, 255)
            ringPaint.shader = null
            ringPaint.strokeWidth = (1.5f + (1f - t) * 1.4f) * density
            ringPaint.color = blendWithAlpha(coreBright, alpha)
            canvas.drawCircle(cx, cy, r, ringPaint)
        }

        // 3. Anneau orbital lumineux (spécialement visible en écoute / réflexion / parole)
        val orbitR = radius * 1.13f
        arcRect.set(cx - orbitR, cy - orbitR, cx + orbitR, cy + orbitR)
        val sweep = SweepGradient(
            cx, cy,
            intArrayOf(
                Color.TRANSPARENT,
                blendWithAlpha(coreBright, if (orbState == OrbState.IDLE) 85 else 220),
                blendWithAlpha(coreMid, 160),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.35f, 0.65f, 1f)
        )
        canvas.save()
        canvas.rotate((phase * 180f / PI.toFloat()) * (if (orbState == OrbState.THINKING) 2f else 1f), cx, cy)
        ringPaint.shader = sweep
        ringPaint.strokeWidth = (if (orbState == OrbState.THINKING) 3.4f else 2.4f) * density
        canvas.drawOval(arcRect, ringPaint)
        canvas.restore()
        ringPaint.shader = null

        // 4. Corps principal de la sphère 3D (dégradé radial décentré)
        val shiftX = radius * 0.26f * cos(phase * 0.7f)
        val shiftY = radius * 0.22f * sin(phase * 0.7f) - radius * 0.14f
        spherePaint.shader = RadialGradient(
            cx - radius * 0.22f + shiftX * 0.35f,
            cy - radius * 0.28f + shiftY * 0.35f,
            radius * 1.45f,
            intArrayOf(coreBright, coreMid, coreDeep),
            floatArrayOf(0.0f, 0.50f, 1.0f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, spherePaint)

        // 5. Ondes fluides organiques à l'intérieur de la sphère
        clipPath.reset()
        clipPath.addCircle(cx, cy, radius * 0.985f, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipPath)

        val orbWaveAmp = radius * (0.06f + smoothAudioLevel * 0.16f)
        drawInnerWave(canvas, cx, cy, radius, orbWaveAmp, phase * 2.1f, 2.2f, blendWithAlpha(Color.WHITE, 130), 2.1f * density)
        drawInnerWave(canvas, cx, cy, radius, orbWaveAmp * 0.75f, -phase * 1.6f + 1.4f, 3.0f, blendWithAlpha(Color.parseColor("#E0F2FE"), 185), 1.6f * density)

        // Reflet vitré supérieur (aspect sphère brillante comme dans l'habitacle)
        orbRect.set(cx - radius * 0.78f, cy - radius * 0.92f, cx + radius * 0.78f, cy + radius * 0.12f)
        specPaint.shader = LinearGradient(
            cx, orbRect.top, cx, orbRect.bottom,
            intArrayOf(blendWithAlpha(Color.WHITE, 135), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawOval(orbRect, specPaint)
        canvas.restore()

        // 6. Contour subtil haute définition autour de la sphère
        ringPaint.color = blendWithAlpha(Color.parseColor("#E0F2FE"), if (orbState == OrbState.IDLE) 125 else 210)
        ringPaint.strokeWidth = 1.6f * density
        canvas.drawCircle(cx, cy, radius, ringPaint)
    }

    private fun drawInnerWave(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        amplitude: Float,
        phaseOffset: Float,
        frequency: Float,
        color: Int,
        strokeWidthPx: Float
    ) {
        wavePath.reset()
        val steps = 36
        val startX = cx - radius * 1.05f
        val spanX = radius * 2.10f
        for (i in 0..steps) {
            val u = i.toFloat() / steps
            val x = startX + u * spanX
            val envelope = sin(u * PI).toFloat()
            val y = cy + sin(u * frequency * PI * 2f + phaseOffset).toFloat() * amplitude * envelope
            if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
        }
        wavePaint.color = color
        wavePaint.strokeWidth = strokeWidthPx
        canvas.drawPath(wavePath, wavePaint)
    }

    private fun blendWithAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private data class QuadColors(
        val bright: Int,
        val mid: Int,
        val deep: Int,
        val glow: Int
    )
}
