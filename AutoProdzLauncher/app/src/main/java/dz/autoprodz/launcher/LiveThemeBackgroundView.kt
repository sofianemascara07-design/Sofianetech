package dz.autoprodz.launcher

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Moteur de fonds d'écran live haute qualité (100% hors-ligne, optimisé autoradio).
 * - Pour les 6 thèmes 4K photoréalistes (Feu de camp, Bassin Koï, Pissenlit, Trou Noir, Saturne, Terre ISS) :
 *   affiche la vraie photo haute définition avec Ken Burns cinématique + effets atmosphériques live (braises, ondes, pollen, étoiles).
 * - Pour les 10 autres thèmes : rendu GPU/Canvas volumétrique à fusion additive (ADD/SCREEN), reflets et profondeurs réalistes.
 */
class LiveThemeBackgroundView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var sceneId: String = "campfire"
        set(value) {
            if (field != value) {
                field = value
                seedParticles()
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

    var animationEnabled: Boolean = true
        set(value) {
            if (field != value) {
                field = value
                if (value && isAttachedToWindow && visibility == VISIBLE) {
                    startLoop()
                } else {
                    stopLoop()
                    invalidate()
                }
            }
        }

    private var accentColor: Int = Color.parseColor("#22D3EE")
    private var backdropResId: Int = 0
    private var loadedResId: Int = 0
    private var backdropBitmap: Bitmap? = null

    private var timeSec: Float = 0f
    private var lastTickMs: Long = 0L
    private var animator: ValueAnimator? = null

    private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bmpMatrix = Matrix()
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val addPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val addStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val rect = RectF()

    private data class Particle(
        var x: Float,
        var y: Float,
        var size: Float,
        var speed: Float,
        var phase: Float,
        var colorIdx: Int
    )

    private val particles = mutableListOf<Particle>()
    private val secondaryParticles = mutableListOf<Particle>()

    init {
        seedParticles()
    }

    fun setTheme(
        sceneId: String,
        accentHex: String,
        isDay: Boolean,
        animate: Boolean,
        backdropRes: Int = 0
    ) {
        this.accentColor = try {
            Color.parseColor(accentHex)
        } catch (_: Exception) {
            Color.parseColor("#22D3EE")
        }
        this.isDayMode = isDay
        val resChanged = this.backdropResId != backdropRes
        this.backdropResId = backdropRes
        if (resChanged) {
            loadBackdropIfNeeded()
        }
        val sceneChanged = this.sceneId != sceneId
        this.sceneId = sceneId
        this.animationEnabled = animate
        if (!sceneChanged || resChanged) invalidate()
    }

    fun pauseAnimation() {
        stopLoop()
    }

    fun resumeAnimation() {
        if (animationEnabled && isAttachedToWindow && visibility == VISIBLE) {
            startLoop()
        }
    }

    private fun loadBackdropIfNeeded() {
        if (backdropResId == 0) {
            releaseBackdrop()
            return
        }
        if (loadedResId == backdropResId && backdropBitmap?.isRecycled == false) return
        releaseBackdrop()
        try {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
                inScaled = false
            }
            val bmp = BitmapFactory.decodeResource(resources, backdropResId, opts)
            if (bmp != null) {
                backdropBitmap = bmp
                loadedResId = backdropResId
            }
        } catch (_: Throwable) {
            backdropBitmap = null
            loadedResId = 0
        }
    }

    private fun releaseBackdrop() {
        val old = backdropBitmap
        backdropBitmap = null
        loadedResId = 0
        if (old != null && !old.isRecycled) {
            try { old.recycle() } catch (_: Throwable) {}
        }
    }

    private fun seedParticles() {
        val rng = Random(sceneId.hashCode())
        particles.clear()
        secondaryParticles.clear()
        val count = when (sceneId) {
            "cyber_rain" -> 84
            "campfire", "volcanic_lava" -> 56
            "saturn_cosmos", "black_hole", "earth_orbit", "sahara_stars", "aurora" -> 76
            "koi_pond" -> 12
            "ocean_turtles" -> 38
            "dandelion" -> 34
            "thunderstorm" -> 60
            else -> 32
        }
        for (i in 0 until count) {
            particles.add(
                Particle(
                    x = rng.nextFloat(),
                    y = rng.nextFloat(),
                    size = 0.4f + rng.nextFloat() * 1.4f,
                    speed = 0.35f + rng.nextFloat() * 1.15f,
                    phase = rng.nextFloat() * 2f * PI.toFloat(),
                    colorIdx = rng.nextInt(4)
                )
            )
        }
        val secCount = when (sceneId) {
            "campfire" -> 18
            "dandelion" -> 16
            "black_hole" -> 42
            "cyber_rain" -> 20
            "ocean_turtles" -> 14
            else -> 12
        }
        for (i in 0 until secCount) {
            secondaryParticles.add(
                Particle(
                    x = rng.nextFloat(),
                    y = rng.nextFloat(),
                    size = 0.5f + rng.nextFloat() * 1.3f,
                    speed = 0.25f + rng.nextFloat() * 0.9f,
                    phase = rng.nextFloat() * 2f * PI.toFloat(),
                    colorIdx = rng.nextInt(4)
                )
            )
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (backdropResId != 0 && (backdropBitmap == null || backdropBitmap?.isRecycled == true)) {
            loadBackdropIfNeeded()
        }
        if (animationEnabled && visibility == VISIBLE) startLoop()
    }

    override fun onDetachedFromWindow() {
        stopLoop()
        releaseBackdrop()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && animationEnabled && isAttachedToWindow) {
            startLoop()
        } else {
            stopLoop()
        }
    }

    private fun startLoop() {
        if (animator?.isRunning == true) return
        lastTickMs = System.currentTimeMillis()
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 2000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val now = System.currentTimeMillis()
                val dt = ((now - lastTickMs).coerceIn(0L, 64L)) / 1000f
                lastTickMs = now
                timeSec = (timeSec + dt) % 600f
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

        val bmp = backdropBitmap
        if (backdropResId != 0 && bmp != null && !bmp.isRecycled) {
            drawPhotoBackdropWithKenBurns(canvas, bmp, w, h)
            drawPhotoLiveOverlay(canvas, w, h)
        } else {
            when (sceneId) {
                "neon_showroom" -> drawNeonShowroom(canvas, w, h)
                "cyber_grid" -> drawCyberGrid(canvas, w, h)
                "fluid_ink" -> drawFluidInk(canvas, w, h)
                "ocean_turtles" -> drawOceanDeep(canvas, w, h)
                "liquid_chrome" -> drawLiquidChrome(canvas, w, h)
                "aurora" -> drawAurora(canvas, w, h)
                "cyber_rain" -> drawCyberRain(canvas, w, h)
                "thunderstorm" -> drawThunderstorm(canvas, w, h)
                "volcanic_lava" -> drawVolcanicLava(canvas, w, h)
                "sahara_stars" -> drawSaharaStars(canvas, w, h)
                // Fallbacks propres si le bitmap n'est pas encore chargé
                "campfire" -> drawFallbackGlow(canvas, w, h, "#0B0605", "#2B1107", "#FB923C")
                "koi_pond" -> drawFallbackGlow(canvas, w, h, "#052C34", "#0A4B57", "#22D3EE")
                "dandelion" -> drawFallbackGlow(canvas, w, h, "#0B3A26", "#1F6438", "#A3E635")
                "black_hole" -> drawFallbackGlow(canvas, w, h, "#02040B", "#0B193D", "#38BDF8")
                "saturn_cosmos" -> drawFallbackGlow(canvas, w, h, "#02050E", "#0C1830", "#F59E0B")
                "earth_orbit" -> drawFallbackGlow(canvas, w, h, "#01030A", "#051433", "#60A5FA")
                else -> drawFallbackGlow(canvas, w, h, "#02050E", "#0B193D", "#38BDF8")
            }
        }

        // Adaptation Jour / Nuit cinématique pour préserver la lisibilité des widgets
        if (isDayMode) {
            fillPaint.shader = null
            fillPaint.color = Color.argb(110, 232, 240, 248)
            canvas.drawRect(0f, 0f, w, h, fillPaint)
        } else {
            // Vignette subtile sur les bords et le bas (dock) pour un rendu cockpit OEM ultra net
            fillPaint.shader = RadialGradient(
                w * 0.5f, h * 0.46f, max(w, h) * 0.68f,
                intArrayOf(Color.TRANSPARENT, Color.argb(122, 2, 5, 12)),
                floatArrayOf(0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, fillPaint)
            fillPaint.shader = LinearGradient(
                0f, h * 0.72f, 0f, h,
                intArrayOf(Color.TRANSPARENT, Color.argb(105, 2, 5, 12)),
                null,
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, h * 0.72f, w, h, fillPaint)
        }
    }

    private fun drawFallbackGlow(c: Canvas, w: Float, h: Float, topHex: String, midHex: String, accentHex: String) {
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor(topHex), Color.parseColor(midHex), Color.parseColor(topHex)),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)
        val col = Color.parseColor(accentHex)
        addPaint.shader = RadialGradient(
            w * 0.5f, h * 0.5f, max(w, h) * 0.45f,
            intArrayOf(Color.argb(80, Color.red(col), Color.green(col), Color.blue(col)), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, addPaint)
    }

    /**
     * Affiche la vraie photo 4K en mode CENTER_CROP avec un léger zoom/pan de respiration (Ken Burns)
     * qui donne vie à l'écran sans déformer ni flouter l'image.
     */
    private fun drawPhotoBackdropWithKenBurns(c: Canvas, bmp: Bitmap, w: Float, h: Float) {
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        if (bw <= 0f || bh <= 0f) return

        val baseScale = max(w / bw, h / bh)
        val breath = if (animationEnabled) (0.5f + 0.5f * sin(timeSec * 0.22f)) else 0.5f
        val scale = baseScale * (1.035f + breath * 0.048f)
        val dx = (w - bw * scale) * 0.5f + if (animationEnabled) sin(timeSec * 0.14f) * (w * 0.012f) else 0f
        val dy = (h - bh * scale) * 0.5f + if (animationEnabled) cos(timeSec * 0.11f) * (h * 0.010f) else 0f

        bmpMatrix.reset()
        bmpMatrix.postScale(scale, scale)
        bmpMatrix.postTranslate(dx, dy)
        bmpPaint.alpha = 255
        c.drawBitmap(bmp, bmpMatrix, bmpPaint)
    }

    /**
     * Superpositions atmosphériques photoréalistes (lumière additive, braises, ondulations, pollen, étoiles).
     */
    private fun drawPhotoLiveOverlay(c: Canvas, w: Float, h: Float) {
        val d = densityScale()
        when (sceneId) {
            "campfire" -> {
                // Scintillement chaud vivant autour des flammes
                val flicker = 0.85f + 0.15f * sin(timeSec * 7.2f) * cos(timeSec * 3.1f)
                addPaint.shader = RadialGradient(
                    w * 0.50f, h * 0.66f, min(w, h) * 0.52f * flicker,
                    intArrayOf(
                        Color.argb((68 * flicker).toInt(), 255, 148, 42),
                        Color.argb((30 * flicker).toInt(), 255, 76, 12),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
                c.drawRect(0f, 0f, w, h, addPaint)

                // Braises & étincelles vives montantes
                addPaint.shader = null
                for (p in particles) {
                    val life = ((p.y - timeSec * (0.065f + p.speed * 0.09f)) % 1f + 1f) % 1f
                    val spread = 0.28f + (1f - life) * 0.34f
                    val px = w * (0.50f + (p.x - 0.5f) * spread * 1.4f + sin(timeSec * 2.4f + p.phase) * 0.025f)
                    val py = h * (0.86f - (1f - life) * 0.82f)
                    val fade = (sin(life * PI.toFloat()).coerceIn(0f, 1f) * 235).toInt()
                    val col = when (p.colorIdx) {
                        0 -> Color.argb(fade, 255, 240, 175)
                        1 -> Color.argb(fade, 255, 170, 60)
                        else -> Color.argb(fade, 255, 95, 28)
                    }
                    addPaint.color = col
                    c.drawCircle(px, py, (0.9f + p.size * 1.3f) * d, addPaint)
                    if (p.colorIdx == 0) {
                        addStrokePaint.color = Color.argb((fade * 0.65f).toInt(), 255, 200, 90)
                        addStrokePaint.strokeWidth = 1.0f * d
                        c.drawLine(px, py, px - sin(timeSec * 2.4f + p.phase) * 5f * d, py + (6f + p.speed * 6f) * d, addStrokePaint)
                    }
                }
            }

            "koi_pond" -> {
                // Ondulations d'eau douces & caustiques scintillantes
                addStrokePaint.shader = null
                for (i in 0 until 5) {
                    val phase = (timeSec * 0.24f + i * 0.2f) % 1f
                    val rx = w * (0.20f + (i * 0.17f) % 0.65f)
                    val ry = h * (0.34f + ((i * 29) % 45) / 100f)
                    val rad = (12f + phase * min(w, h) * 0.16f)
                    val alpha = ((1f - phase) * 58).toInt().coerceIn(0, 65)
                    addStrokePaint.strokeWidth = (1.1f + (1f - phase) * 1.2f) * d
                    addStrokePaint.color = Color.argb(alpha, 165, 248, 255)
                    c.drawOval(RectF(rx - rad, ry - rad * 0.58f, rx + rad, ry + rad * 0.58f), addStrokePaint)
                }
                // Scintillements du soleil sur l'eau
                addPaint.shader = null
                for (p in secondaryParticles) {
                    val twinkle = (0.5f + 0.5f * sin(timeSec * (1.8f + p.speed * 1.6f) + p.phase))
                    val alpha = (twinkle * twinkle * 115).toInt()
                    addPaint.color = Color.argb(alpha, 210, 255, 255)
                    c.drawCircle(
                        w * (p.x + sin(timeSec * 0.4f + p.phase) * 0.01f),
                        h * (0.22f + p.y * 0.72f),
                        (1.2f + p.size * 1.8f) * d,
                        addPaint
                    )
                }
            }

            "dandelion" -> {
                // Faisceau solaire doré vivant depuis le coin supérieur droit
                val beamPulse = 0.78f + 0.22f * sin(timeSec * 0.55f)
                addPaint.shader = RadialGradient(
                    w * 0.88f, h * 0.06f, max(w, h) * 0.65f,
                    intArrayOf(
                        Color.argb((66 * beamPulse).toInt(), 255, 240, 160),
                        Color.argb((22 * beamPulse).toInt(), 190, 235, 110),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
                c.drawRect(0f, 0f, w, h, addPaint)

                // Bokeh doux & graines blanches en vol
                addPaint.shader = null
                for (p in secondaryParticles) {
                    val x = ((p.x + timeSec * (0.012f + p.speed * 0.01f)) % 1.1f) - 0.05f
                    val y = p.y + sin(timeSec * 0.75f + p.phase) * 0.025f
                    val alpha = (24 + 28 * (0.5f + 0.5f * sin(timeSec * 1.1f + p.phase))).toInt()
                    addPaint.color = Color.argb(alpha, 255, 252, 195)
                    c.drawCircle(w * x, h * y, (8f + p.size * 14f) * d, addPaint)
                }
                strokePaint.strokeWidth = 1.0f * d
                for (p in particles) {
                    val x = ((p.x + timeSec * (0.018f + p.speed * 0.020f)) % 1.08f) - 0.04f
                    val y = ((p.y - timeSec * 0.008f + sin(timeSec * 1.1f + p.phase) * 0.028f) % 1f + 1f) % 1f
                    val px = w * x
                    val py = h * y
                    val sz = (2.6f + p.size * 2.5f) * d
                    addPaint.color = Color.argb(145, 255, 255, 240)
                    c.drawCircle(px, py, sz * 0.45f, addPaint)
                    strokePaint.color = Color.argb(95, 255, 255, 240)
                    for (r in 0 until 5) {
                        val a = p.phase + timeSec * 0.6f + r * 1.25f
                        c.drawLine(px, py, px + cos(a) * sz * 1.6f, py + sin(a) * sz * 1.2f, strokePaint)
                    }
                }
            }

            "black_hole" -> {
                // Halo énergétique pulsant autour de l'horizon des événements
                val pulse = 0.85f + 0.15f * sin(timeSec * 1.2f)
                addPaint.shader = RadialGradient(
                    w * 0.36f, h * 0.48f, min(w, h) * 0.46f * pulse,
                    intArrayOf(
                        Color.TRANSPARENT,
                        Color.argb((48 * pulse).toInt(), 96, 195, 255),
                        Color.TRANSPARENT
                    ),
                    floatArrayOf(0.28f, 0.54f, 1f),
                    Shader.TileMode.CLAMP
                )
                c.drawRect(0f, 0f, w, h, addPaint)

                // Étoiles scintillantes
                addPaint.shader = null
                for (p in particles) {
                    val tw = 0.35f + 0.65f * (0.5f + 0.5f * sin(timeSec * (1.4f + p.speed * 2.0f) + p.phase))
                    addPaint.color = Color.argb((tw * 160).toInt(), 210, 238, 255)
                    c.drawCircle(w * p.x, h * p.y, (0.6f + p.size * 0.9f) * d, addPaint)
                }

                // Particules orbitales bleues-blanches aspirées par le vortex
                val cx = w * 0.36f
                val cy = h * 0.48f
                val maxR = min(w, h) * 0.42f
                for (p in secondaryParticles) {
                    val orbit = p.phase + timeSec * (0.28f + p.speed * 0.4f)
                    val r = maxR * (0.42f + (p.y * 0.56f))
                    val px = cx + cos(orbit) * r * 1.45f
                    val py = cy + sin(orbit) * r * 0.46f - cos(orbit) * r * 0.16f
                    val alpha = (60 + 95 * (0.5f + 0.5f * sin(orbit * 2f))).toInt()
                    addPaint.color = Color.argb(alpha, 155, 225, 255)
                    c.drawCircle(px, py, (0.9f + p.size * 1.1f) * d, addPaint)
                }
            }

            "saturn_cosmos" -> {
                // Étoiles nettes scintillantes & lueur dorée douce sur le croissant
                val shimmer = 0.85f + 0.15f * sin(timeSec * 0.7f)
                addPaint.shader = RadialGradient(
                    w * 0.28f, h * 0.50f, min(w, h) * 0.45f,
                    intArrayOf(
                        Color.argb((42 * shimmer).toInt(), 255, 198, 108),
                        Color.TRANSPARENT
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                c.drawRect(0f, 0f, w, h, addPaint)

                addPaint.shader = null
                for (p in particles) {
                    val tw = 0.3f + 0.7f * (0.5f + 0.5f * sin(timeSec * (1.2f + p.speed * 1.8f) + p.phase))
                    val alpha = (tw * 165).toInt()
                    addPaint.color = when (p.colorIdx) {
                        0 -> Color.argb(alpha, 255, 232, 185)
                        1 -> Color.argb(alpha, 185, 220, 255)
                        else -> Color.argb(alpha, 255, 255, 255)
                    }
                    c.drawCircle(w * p.x, h * p.y, (0.6f + p.size * 0.9f) * d, addPaint)
                }
            }

            "earth_orbit" -> {
                // Balayage atmosphérique bleu subtil le long de la courbure
                val sweepX = w * (0.18f + 0.64f * (0.5f + 0.5f * sin(timeSec * 0.28f)))
                addPaint.shader = RadialGradient(
                    sweepX, h * 0.24f, min(w, h) * 0.48f,
                    intArrayOf(Color.argb(52, 68, 185, 255), Color.TRANSPARENT),
                    null,
                    Shader.TileMode.CLAMP
                )
                c.drawRect(0f, 0f, w, h, addPaint)

                // Étoiles hautes scintillantes (uniquement dans l'espace sombre supérieur)
                addPaint.shader = null
                for (p in particles) {
                    if (p.y > 0.36f) continue
                    val tw = 0.35f + 0.65f * (0.5f + 0.5f * sin(timeSec * (1.5f + p.speed * 1.6f) + p.phase))
                    addPaint.color = Color.argb((tw * 175).toInt(), 215, 235, 255)
                    c.drawCircle(w * p.x, h * p.y, (0.6f + p.size * 0.85f) * d, addPaint)
                }

                // Étoile filante subtile périodique
                val shootPhase = timeSec % 9f
                if (shootPhase < 0.7f) {
                    val t = shootPhase / 0.7f
                    val sx = w * (0.12f + t * 0.34f)
                    val sy = h * (0.04f + t * 0.14f)
                    val alpha = (sin(t * PI.toFloat()) * 190).toInt()
                    addStrokePaint.strokeWidth = 1.6f * d
                    addStrokePaint.color = Color.argb(alpha, 200, 235, 255)
                    c.drawLine(sx, sy, sx - 44f * d, sy - 18f * d, addStrokePaint)
                }
            }
        }
    }

    // === 10 THÈMES PROCÉDURAUX HAUTE QUALITÉ (LUMIERES VOLUMÉTRIQUES & FUSION ADDITIVE) ===

    // Showroom Néon Rouge Cinématique (conçu pour encadrer la voiture centrale 3D)
    private fun drawNeonShowroom(c: Canvas, w: Float, h: Float) {
        val d = densityScale()
        val horizonY = h * 0.66f

        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                Color.parseColor("#050205"),
                Color.parseColor("#18040A"),
                Color.parseColor("#090205")
            ),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Halo rouge studio derrière la voiture
        val pulse = 0.86f + 0.14f * sin(timeSec * 1.1f)
        addPaint.shader = RadialGradient(
            w * 0.5f, horizonY - h * 0.08f, min(w, h) * 0.62f * pulse,
            intArrayOf(
                Color.argb((125 * pulse).toInt(), 255, 42, 68),
                Color.argb((45 * pulse).toInt(), 180, 18, 42),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, addPaint)

        // Colonnes LED latérales en perspective
        addStrokePaint.shader = null
        val cols = 6
        for (i in 0 until cols) {
            val t = i / (cols - 1f)
            val leftX = w * (0.04f + t * 0.30f)
            val rightX = w - leftX
            val topY = h * (0.08f + t * 0.18f)
            val botY = horizonY + h * (0.02f - t * 0.04f)
            val alpha = (90 + (1f - t) * 135).toInt()
            addStrokePaint.strokeWidth = (5f - t * 2.5f) * d
            addStrokePaint.color = Color.argb((alpha * 0.38f).toInt(), 255, 32, 60)
            c.drawLine(leftX, topY, leftX, botY, addStrokePaint)
            c.drawLine(rightX, topY, rightX, botY, addStrokePaint)
            addStrokePaint.strokeWidth = (1.6f - t * 0.6f) * d
            addStrokePaint.color = Color.argb(alpha, 255, 190, 200)
            c.drawLine(leftX, topY, leftX, botY, addStrokePaint)
            c.drawLine(rightX, topY, rightX, botY, addStrokePaint)
        }

        // Lignes laser du plafond
        for (i in 0..3) {
            val y = h * (0.10f + i * 0.09f)
            val a = (55 + i * 24).coerceAtMost(140)
            addStrokePaint.strokeWidth = 3f * d
            addStrokePaint.color = Color.argb((a * 0.45f).toInt(), 255, 45, 72)
            c.drawLine(w * 0.14f, y, w * 0.86f, y, addStrokePaint)
            addStrokePaint.strokeWidth = 1.0f * d
            addStrokePaint.color = Color.argb(a, 255, 220, 228)
            c.drawLine(w * 0.20f, y, w * 0.80f, y, addStrokePaint)
        }

        // Sol miroir sombre avec reflets lumineux
        fillPaint.shader = LinearGradient(
            0f, horizonY, 0f, h,
            intArrayOf(Color.parseColor("#1D070C"), Color.parseColor("#040204")),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, horizonY, w, h, fillPaint)
        addPaint.shader = RadialGradient(
            w * 0.5f, horizonY + h * 0.04f, w * 0.46f,
            intArrayOf(Color.argb(120, 255, 48, 72), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, horizonY, w, h, addPaint)
        addStrokePaint.strokeWidth = 1.5f * d
        addStrokePaint.color = Color.argb(165, 255, 95, 118)
        c.drawLine(0f, horizonY, w, horizonY, addStrokePaint)
    }

    // Grille Cyber Tron Cobalt Volumétrique
    private fun drawCyberGrid(c: Canvas, w: Float, h: Float) {
        val d = densityScale()
        val horizonY = h * 0.44f

        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#01040E"), Color.parseColor("#041538"), Color.parseColor("#020817")),
            floatArrayOf(0f, 0.44f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Lueur volumétrique d'horizon
        addPaint.shader = RadialGradient(
            w * 0.5f, horizonY, w * 0.58f,
            intArrayOf(Color.argb(145, 56, 148, 255), Color.argb(45, 29, 78, 216), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, addPaint)

        // Perspective au sol (bloom double passe)
        val scroll = (timeSec * 0.36f) % 1f
        for (i in 1..14) {
            val z = ((i + scroll) / 14f)
            val y = horizonY + (z * z) * (h - horizonY)
            val alpha = (28 + z * 165).toInt().coerceIn(0, 210)
            addStrokePaint.strokeWidth = (2.6f * z + 1.0f) * d
            addStrokePaint.color = Color.argb((alpha * 0.4f).toInt(), 38, 128, 255)
            c.drawLine(0f, y, w, y, addStrokePaint)
            addStrokePaint.strokeWidth = (0.7f + z * 1.1f) * d
            addStrokePaint.color = Color.argb(alpha, 140, 215, 255)
            c.drawLine(0f, y, w, y, addStrokePaint)
        }
        for (k in -10..10) {
            val bx = w * 0.5f + k * w * 0.14f
            val tx = w * 0.5f + k * w * 0.015f
            val fade = (1f - kotlin.math.abs(k) / 12f).coerceIn(0.18f, 1f)
            addStrokePaint.strokeWidth = 2.4f * d
            addStrokePaint.color = Color.argb((65 * fade).toInt(), 38, 128, 255)
            c.drawLine(tx, horizonY, bx, h, addStrokePaint)
            addStrokePaint.strokeWidth = 0.9f * d
            addStrokePaint.color = Color.argb((160 * fade).toInt(), 155, 225, 255)
            c.drawLine(tx, horizonY, bx, h, addStrokePaint)
        }
        // Ligne laser d'horizon
        addStrokePaint.strokeWidth = 4f * d
        addStrokePaint.color = Color.argb(120, 56, 189, 248)
        c.drawLine(0f, horizonY, w, horizonY, addStrokePaint)
        addStrokePaint.strokeWidth = 1.4f * d
        addStrokePaint.color = Color.argb(230, 210, 245, 255)
        c.drawLine(0f, horizonY, w, horizonY, addStrokePaint)
    }

    // Encres fluides & fumée lumineuse (fusion additive multicouche)
    private fun drawFluidInk(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(Color.parseColor("#040714"), Color.parseColor("#0A061A"), Color.parseColor("#040814")),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        val blobs = arrayOf(
            Triple(0.24f, 0.36f, Color.rgb(42, 118, 255)),
            Triple(0.76f, 0.30f, Color.rgb(255, 92, 26)),
            Triple(0.56f, 0.66f, Color.rgb(176, 72, 255)),
            Triple(0.32f, 0.72f, Color.rgb(20, 210, 235)),
            Triple(0.68f, 0.48f, Color.rgb(255, 196, 52)),
            Triple(0.46f, 0.28f, Color.rgb(245, 58, 152))
        )
        blobs.forEachIndexed { idx, (bx, by, rgb) ->
            val phase = timeSec * (0.28f + idx * 0.055f) + idx * 1.4f
            val cx = w * (bx + sin(phase) * 0.13f)
            val cy = h * (by + cos(phase * 0.85f) * 0.11f)
            val rad = min(w, h) * (0.36f + 0.10f * sin(phase * 1.2f))
            addPaint.shader = RadialGradient(
                cx, cy, rad,
                intArrayOf(
                    Color.argb(128, Color.red(rgb), Color.green(rgb), Color.blue(rgb)),
                    Color.argb(46, Color.red(rgb), Color.green(rgb), Color.blue(rgb)),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawCircle(cx, cy, rad, addPaint)
        }
    }

    // Océan profond & faisceaux solaires sous-marins (sans formes plates)
    private fun drawOceanDeep(c: Canvas, w: Float, h: Float) {
        val d = densityScale()
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                Color.parseColor("#0A8EC7"),
                Color.parseColor("#035080"),
                Color.parseColor("#021B33")
            ),
            floatArrayOf(0f, 0.46f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Rayons volumétriques traversant la surface
        addPaint.shader = null
        for (i in 0 until 7) {
            val rx = w * (0.04f + i * 0.15f) + sin(timeSec * 0.35f + i * 1.1f) * w * 0.03f
            val rw = w * (0.07f + (i % 3) * 0.025f)
            val sway = w * 0.11f
            path.reset()
            path.moveTo(rx - rw * 0.4f, 0f)
            path.lineTo(rx + rw * 0.4f, 0f)
            path.lineTo(rx + rw * 1.5f + sway, h)
            path.lineTo(rx - rw * 0.9f + sway, h)
            path.close()
            addPaint.shader = LinearGradient(
                rx, 0f, rx + sway, h * 0.85f,
                intArrayOf(Color.argb(46, 175, 245, 255), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            c.drawPath(path, addPaint)
        }

        // Bulles translucides en remontée
        addPaint.shader = null
        addStrokePaint.strokeWidth = 1.0f * d
        for (p in particles) {
            val y = ((p.y - timeSec * (0.045f + p.speed * 0.045f)) % 1f + 1f) % 1f
            val x = p.x + sin(timeSec * 1.5f + p.phase) * 0.018f
            val r = (1.6f + p.size * 3.0f) * d
            addStrokePaint.color = Color.argb(95, 195, 248, 255)
            c.drawCircle(w * x, h * y, r, addStrokePaint)
            addPaint.color = Color.argb(120, 235, 252, 255)
            c.drawCircle(w * x - r * 0.3f, h * y - r * 0.3f, r * 0.25f, addPaint)
        }
    }

    // Chrome liquide & rubans métalliques brossés
    private fun drawLiquidChrome(c: Canvas, w: Float, h: Float) {
        val d = densityScale()
        fillPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(Color.parseColor("#070A10"), Color.parseColor("#161F2E"), Color.parseColor("#05070B")),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        for (i in 0 until 4) {
            val phase = timeSec * (0.35f + i * 0.09f) + i * 1.15f
            val cx = w * (0.28f + i * 0.16f + sin(phase) * 0.06f)
            val cy = h * (0.50f + cos(phase * 0.75f) * 0.07f)
            val rx = min(w, h) * (0.28f + i * 0.06f)
            val ry = min(w, h) * (0.16f + i * 0.045f)
            c.save()
            c.rotate(-18f + i * 11f + sin(phase) * 8f, cx, cy)
            rect.set(cx - rx, cy - ry, cx + rx, cy + ry)

            strokePaint.strokeWidth = (18f - i * 2.5f) * d
            strokePaint.shader = LinearGradient(
                cx - rx, cy - ry, cx + rx, cy + ry,
                intArrayOf(
                    Color.argb(20, 148, 163, 184),
                    Color.argb(185, 241, 245, 249),
                    Color.argb(45, 51, 65, 85),
                    Color.argb(215, 255, 255, 255),
                    Color.argb(28, 100, 116, 139)
                ),
                floatArrayOf(0f, 0.25f, 0.50f, 0.78f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawRoundRect(rect, ry * 0.9f, ry * 0.9f, strokePaint)
            strokePaint.shader = null
            addStrokePaint.strokeWidth = 1.6f * d
            addStrokePaint.color = Color.argb(150, 226, 232, 240)
            c.drawRoundRect(rect, ry * 0.9f, ry * 0.9f, addStrokePaint)
            c.restore()
        }
    }

    // Aurore boréale arctique multicouche
    private fun drawAurora(c: Canvas, w: Float, h: Float) {
        val d = densityScale()
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#010510"), Color.parseColor("#041926"), Color.parseColor("#020812")),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Étoiles fines
        addPaint.shader = null
        for (p in particles) {
            if (p.y > 0.68f) continue
            val tw = 0.35f + 0.65f * (0.5f + 0.5f * sin(timeSec * (1.2f + p.speed * 1.4f) + p.phase))
            addPaint.color = Color.argb((tw * 165).toInt(), 215, 240, 255)
            c.drawCircle(w * p.x, h * p.y, (0.6f + p.size * 0.85f) * d, addPaint)
        }

        // Voiles polaires additifs fluides
        val auroraColors = intArrayOf(
            Color.argb(92, 16, 220, 152),
            Color.argb(80, 45, 212, 240),
            Color.argb(64, 168, 85, 247)
        )
        for (band in 0..2) {
            path.reset()
            val baseY = h * (0.28f + band * 0.10f)
            path.moveTo(0f, baseY)
            var x = 0f
            while (x <= w + 40f) {
                val u = x / w
                val wave = sin(u * 5.2f + timeSec * (0.38f + band * 0.12f) + band * 1.9f) * h * 0.085f
                path.lineTo(x, baseY + wave)
                x += 36f
            }
            path.lineTo(w, baseY + h * 0.30f)
            path.lineTo(0f, baseY + h * 0.30f)
            path.close()
            addPaint.shader = LinearGradient(
                0f, baseY - h * 0.08f, 0f, baseY + h * 0.28f,
                intArrayOf(Color.TRANSPARENT, auroraColors[band], Color.TRANSPARENT),
                floatArrayOf(0f, 0.35f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawPath(path, addPaint)
        }
    }

    // Pluie néon cyberpunk Tokyo
    private fun drawCyberRain(c: Canvas, w: Float, h: Float) {
        val d = densityScale()
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#04020D"), Color.parseColor("#0F0626"), Color.parseColor("#040914")),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Bokeh néon doux d'arrière-plan
        for (p in secondaryParticles) {
            val col = if (p.colorIdx % 2 == 0) Color.rgb(34, 211, 238) else Color.rgb(236, 72, 153)
            val rad = (18f + p.size * 38f) * d
            val pulse = 0.7f + 0.3f * sin(timeSec * 1.1f + p.phase)
            addPaint.shader = RadialGradient(
                w * p.x, h * (0.28f + p.y * 0.56f), rad,
                intArrayOf(Color.argb((42 * pulse).toInt(), Color.red(col), Color.green(col), Color.blue(col)), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            c.drawCircle(w * p.x, h * (0.28f + p.y * 0.56f), rad, addPaint)
        }

        // Fines traînées de pluie diagonale
        addStrokePaint.shader = null
        for (p in particles) {
            val y = ((p.y + timeSec * (0.52f + p.speed * 0.55f)) % 1.15f) - 0.1f
            val x = ((p.x - timeSec * 0.06f) % 1f + 1f) % 1f
            val len = (14f + p.size * 18f) * d
            addStrokePaint.strokeWidth = (0.8f + p.size * 0.55f) * d
            addStrokePaint.color = when (p.colorIdx) {
                0 -> Color.argb(120, 125, 240, 255)
                1 -> Color.argb(105, 255, 115, 195)
                else -> Color.argb(72, 200, 225, 255)
            }
            c.drawLine(w * x, h * y, w * x - len * 0.16f, h * y + len, addStrokePaint)
        }
    }

    // Orage électrique bleu indigo
    private fun drawThunderstorm(c: Canvas, w: Float, h: Float) {
        val d = densityScale()
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#02060F"), Color.parseColor("#0B1A38"), Color.parseColor("#02050C")),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Nuages volumétriques en dérive lente
        addPaint.shader = null
        for (i in 0 until 6) {
            val cx = w * (((i * 0.22f + timeSec * 0.012f) % 1.3f) - 0.15f)
            val cy = h * (0.14f + (i % 3) * 0.09f)
            val rad = min(w, h) * (0.28f + (i % 2) * 0.12f)
            addPaint.shader = RadialGradient(
                cx, cy, rad,
                intArrayOf(Color.argb(38, 96, 165, 250), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            c.drawCircle(cx, cy, rad, addPaint)
        }

        // Flash d'éclair périodique
        val cycle = timeSec % 6.2f
        if (cycle < 0.22f || (cycle > 0.28f && cycle < 0.40f)) {
            addPaint.shader = RadialGradient(
                w * 0.62f, h * 0.18f, max(w, h) * 0.72f,
                intArrayOf(Color.argb(120, 186, 230, 255), Color.argb(40, 56, 189, 248), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, w, h, addPaint)

            addStrokePaint.shader = null
            path.reset()
            var bx = w * 0.62f
            var by = 0f
            path.moveTo(bx, by)
            val rng = Random(((timeSec / 6.2f).toInt()) * 97 + 13)
            for (seg in 1..8) {
                bx += (rng.nextFloat() - 0.5f) * w * 0.07f
                by += h * 0.095f
                path.lineTo(bx, by)
            }
            addStrokePaint.strokeWidth = 6f * d
            addStrokePaint.color = Color.argb(105, 56, 189, 248)
            c.drawPath(path, addStrokePaint)
            addStrokePaint.strokeWidth = 2.0f * d
            addStrokePaint.color = Color.argb(245, 235, 248, 255)
            c.drawPath(path, addStrokePaint)
        }

        // Fines gouttes inclinées
        addStrokePaint.shader = null
        for (p in particles) {
            val y = ((p.y + timeSec * (0.45f + p.speed * 0.4f)) % 1.1f) - 0.05f
            val x = ((p.x - timeSec * 0.04f) % 1f + 1f) % 1f
            addStrokePaint.strokeWidth = 0.8f * d
            addStrokePaint.color = Color.argb(60, 165, 210, 255)
            c.drawLine(w * x, h * y, w * x - 3f * d, h * y + 14f * d, addStrokePaint)
        }
    }

    // Lave volcanique obsidienne & fissures incandescentes
    private fun drawVolcanicLava(c: Canvas, w: Float, h: Float) {
        val d = densityScale()
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#0A0403"), Color.parseColor("#1D0603"), Color.parseColor("#0B0302")),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        val pulse = 0.80f + 0.20f * sin(timeSec * 1.4f)
        for (i in 0 until 4) {
            val cx = w * (0.18f + i * 0.22f)
            val cy = h * (0.76f + sin(timeSec * 0.3f + i) * 0.05f)
            val rad = min(w, h) * 0.46f * pulse
            addPaint.shader = RadialGradient(
                cx, cy, rad,
                intArrayOf(Color.argb((95 * pulse).toInt(), 255, 92, 18), Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
            c.drawCircle(cx, cy, rad, addPaint)
        }

        // Veines de magma lumineuses (double passe bloom)
        addStrokePaint.shader = null
        for (v in 0..3) {
            path.reset()
            val y0 = h * (0.48f + v * 0.14f)
            path.moveTo(0f, y0)
            var x = 0f
            while (x <= w + 40f) {
                val u = x / w
                val wy = sin(u * 8.5f + v * 2.1f + timeSec * 0.22f) * h * 0.04f
                path.lineTo(x, y0 + wy)
                x += 36f
            }
            addStrokePaint.strokeWidth = 7f * d
            addStrokePaint.color = Color.argb((68 * pulse).toInt(), 255, 68, 12)
            c.drawPath(path, addStrokePaint)
            addStrokePaint.strokeWidth = 1.8f * d
            addStrokePaint.color = Color.argb((195 * pulse).toInt(), 255, 205, 95)
            c.drawPath(path, addStrokePaint)
        }

        // Braises flottantes
        addPaint.shader = null
        for (p in particles) {
            val y = ((p.y - timeSec * (0.04f + p.speed * 0.055f)) % 1f + 1f) % 1f
            val x = p.x + sin(timeSec * 1.4f + p.phase) * 0.02f
            val alpha = (110 + 110 * (0.5f + 0.5f * sin(timeSec * 3.1f + p.phase))).toInt()
            addPaint.color = if (p.colorIdx == 0) Color.argb(alpha, 255, 228, 130) else Color.argb(alpha, 255, 110, 32)
            c.drawCircle(w * x, h * y, (0.9f + p.size * 1.3f) * d, addPaint)
        }
    }

    // Nuit étoilée au Sahara DZ (Voie lactée + silhouettes de dunes)
    private fun drawSaharaStars(c: Canvas, w: Float, h: Float) {
        val d = densityScale()
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                Color.parseColor("#020512"),
                Color.parseColor("#0E1538"),
                Color.parseColor("#2B1920"),
                Color.parseColor("#180D08")
            ),
            floatArrayOf(0f, 0.42f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Bande douce de la Voie lactée
        c.save()
        c.rotate(-22f, w * 0.5f, h * 0.34f)
        addPaint.shader = RadialGradient(
            w * 0.5f, h * 0.32f, w * 0.52f,
            intArrayOf(
                Color.argb(65, 165, 180, 255),
                Color.argb(28, 130, 100, 220),
                Color.TRANSPARENT
            ),
            null,
            Shader.TileMode.CLAMP
        )
        c.drawOval(RectF(w * 0.02f, h * 0.14f, w * 0.98f, h * 0.50f), addPaint)
        c.restore()

        // Étoiles nettes
        addPaint.shader = null
        for (p in particles) {
            if (p.y > 0.74f) continue
            val tw = 0.35f + 0.65f * (0.5f + 0.5f * sin(timeSec * (1.2f + p.speed * 1.5f) + p.phase))
            addPaint.color = Color.argb((tw * 195).toInt(), 255, 245, 225)
            c.drawCircle(w * p.x, h * p.y, (0.6f + p.size * 0.95f) * d, addPaint)
        }

        // Étoile filante occasionnelle
        val st = timeSec % 8f
        if (st < 0.65f) {
            val t = st / 0.65f
            val sx = w * (0.20f + t * 0.42f)
            val sy = h * (0.08f + t * 0.22f)
            addStrokePaint.strokeWidth = 1.6f * d
            addStrokePaint.color = Color.argb((sin(t * PI.toFloat()) * 215).toInt(), 255, 242, 200)
            c.drawLine(sx, sy, sx - 42f * d, sy - 20f * d, addStrokePaint)
        }

        // Dunes sahariennes en silhouette multicouche
        val duneBack = Color.parseColor("#1D100B")
        val duneFront = Color.parseColor("#0E0704")
        fillPaint.shader = null
        path.reset()
        path.moveTo(0f, h)
        path.lineTo(0f, h * 0.76f)
        path.quadTo(w * 0.28f, h * 0.62f, w * 0.56f, h * 0.75f)
        path.quadTo(w * 0.80f, h * 0.66f, w, h * 0.74f)
        path.lineTo(w, h)
        path.close()
        fillPaint.color = duneBack
        c.drawPath(path, fillPaint)

        path.reset()
        path.moveTo(0f, h)
        path.lineTo(0f, h * 0.84f)
        path.quadTo(w * 0.36f, h * 0.72f, w * 0.68f, h * 0.86f)
        path.quadTo(w * 0.86f, h * 0.79f, w, h * 0.83f)
        path.lineTo(w, h)
        path.close()
        fillPaint.color = duneFront
        c.drawPath(path, fillPaint)

        // Ligne dorée rasante sur la crête principale
        addStrokePaint.strokeWidth = 1.6f * d
        addStrokePaint.color = Color.argb(95, 245, 178, 92)
        path.reset()
        path.moveTo(0f, h * 0.84f)
        path.quadTo(w * 0.36f, h * 0.72f, w * 0.68f, h * 0.86f)
        c.drawPath(path, addStrokePaint)
    }

    private fun densityScale(): Float = resources.displayMetrics.density.coerceAtLeast(1f)
}
