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
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Moteur de fonds d'écran animés en temps réel (GPU/Canvas, 100% hors-ligne, léger pour autoradio).
 * Reproduit les 11 ambiances vidéo + 5 créations bonus optimisées OLED.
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
    private var timeSec: Float = 0f
    private var lastTickMs: Long = 0L
    private var animator: ValueAnimator? = null

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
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
    private val pebbles = mutableListOf<Particle>()

    init {
        seedParticles()
    }

    fun setTheme(sceneId: String, accentHex: String, isDay: Boolean, animate: Boolean) {
        this.accentColor = try {
            Color.parseColor(accentHex)
        } catch (_: Exception) {
            Color.parseColor("#22D3EE")
        }
        this.isDayMode = isDay
        val sceneChanged = this.sceneId != sceneId
        this.sceneId = sceneId
        this.animationEnabled = animate
        if (!sceneChanged) invalidate()
    }

    fun pauseAnimation() {
        stopLoop()
    }

    fun resumeAnimation() {
        if (animationEnabled && isAttachedToWindow && visibility == VISIBLE) {
            startLoop()
        }
    }

    private fun seedParticles() {
        val rng = Random(sceneId.hashCode())
        particles.clear()
        val count = when (sceneId) {
            "cyber_rain" -> 58
            "campfire", "volcanic_lava" -> 42
            "saturn_cosmos", "black_hole", "earth_orbit", "sahara_stars", "aurora" -> 54
            "koi_pond" -> 18
            "ocean_turtles" -> 28
            "dandelion" -> 34
            else -> 26
        }
        for (i in 0 until count) {
            particles.add(
                Particle(
                    x = rng.nextFloat(),
                    y = rng.nextFloat(),
                    size = 0.4f + rng.nextFloat() * 1.4f,
                    speed = 0.35f + rng.nextFloat() * 1.1f,
                    phase = rng.nextFloat() * 2f * PI.toFloat(),
                    colorIdx = rng.nextInt(4)
                )
            )
        }
        pebbles.clear()
        if (sceneId == "koi_pond") {
            for (i in 0 until 24) {
                pebbles.add(
                    Particle(
                        x = rng.nextFloat(),
                        y = rng.nextFloat(),
                        size = 0.04f + rng.nextFloat() * 0.06f,
                        speed = 0.6f + rng.nextFloat() * 0.6f,
                        phase = rng.nextFloat() * 180f,
                        colorIdx = rng.nextInt(4)
                    )
                )
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animationEnabled && visibility == VISIBLE) startLoop()
    }

    override fun onDetachedFromWindow() {
        stopLoop()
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

        when (sceneId) {
            "campfire" -> drawCampfire(canvas, w, h)
            "koi_pond" -> drawKoiPond(canvas, w, h)
            "dandelion" -> drawDandelionMeadow(canvas, w, h)
            "black_hole" -> drawBlackHole(canvas, w, h)
            "neon_showroom" -> drawNeonShowroom(canvas, w, h)
            "saturn_cosmos" -> drawSaturnCosmos(canvas, w, h)
            "cyber_grid" -> drawCyberGrid(canvas, w, h)
            "fluid_ink" -> drawFluidInk(canvas, w, h)
            "ocean_turtles" -> drawOceanTurtles(canvas, w, h)
            "liquid_chrome" -> drawLiquidChrome(canvas, w, h)
            "earth_orbit" -> drawEarthOrbit(canvas, w, h)
            "aurora" -> drawAurora(canvas, w, h)
            "cyber_rain" -> drawCyberRain(canvas, w, h)
            "thunderstorm" -> drawThunderstorm(canvas, w, h)
            "volcanic_lava" -> drawVolcanicLava(canvas, w, h)
            "sahara_stars" -> drawSaharaStars(canvas, w, h)
            else -> drawBlackHole(canvas, w, h)
        }

        // Voile lumineux doux en mode Jour pour conserver une lisibilité parfaite
        if (isDayMode) {
            fillPaint.shader = null
            fillPaint.color = Color.argb(115, 232, 240, 248)
            canvas.drawRect(0f, 0f, w, h, fillPaint)
        } else {
            // Vignette cinématique légère sur les bords pour détacher les widgets du cockpit
            fillPaint.shader = RadialGradient(
                w * 0.5f, h * 0.48f, min(w, h) * 0.88f,
                intArrayOf(Color.TRANSPARENT, Color.argb(110, 3, 6, 14)),
                floatArrayOf(0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, 0f, w, h, fillPaint)
        }
    }

    // 1. Feu de camp & braises animées
    private fun drawCampfire(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#0B0605"), Color.parseColor("#240E06"), Color.parseColor("#130603")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        val pulse = 0.90f + 0.10f * sin(timeSec * 5.2f)
        fillPaint.shader = RadialGradient(
            w * 0.55f, h * 0.78f, w * 0.58f * pulse,
            intArrayOf(
                Color.argb(200, 255, 130, 30),
                Color.argb(105, 220, 60, 10),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Flammes multicouches dansantes
        val baseX = w * 0.56f
        val baseY = h * 0.88f
        val flameColors = intArrayOf(
            Color.argb(165, 220, 40, 10),
            Color.argb(190, 255, 115, 20),
            Color.argb(210, 255, 215, 70)
        )
        for (layer in 0..2) {
            val scale = 1f - layer * 0.24f
            fillPaint.shader = null
            fillPaint.color = flameColors[layer]
            for (k in -2..2) {
                val fx = baseX + k * w * 0.055f * scale
                val sway = sin(timeSec * (4.0f + k * 0.5f) + layer * 1.3f) * w * 0.028f
                val fh = h * (0.28f + 0.14f * ((k + 3) % 3) / 2f) * scale * (0.88f + 0.12f * sin(timeSec * 6.5f + k))
                val fw = w * 0.055f * scale
                path.reset()
                path.moveTo(fx - fw, baseY)
                path.quadTo(fx - fw * 0.6f + sway * 0.5f, baseY - fh * 0.55f, fx + sway, baseY - fh)
                path.quadTo(fx + fw * 0.6f + sway * 0.5f, baseY - fh * 0.55f, fx + fw, baseY)
                path.close()
                c.drawPath(path, fillPaint)
            }
        }

        // Braises & étincelles montantes
        fillPaint.shader = null
        for (p in particles) {
            val y = ((p.y - timeSec * (0.09f + p.speed * 0.08f)) % 1f + 1f) % 1f
            val x = p.x + sin(timeSec * 2.2f + p.phase) * 0.03f
            val alpha = ((1f - (1f - y) * 0.7f) * 235).toInt().coerceIn(25, 245)
            fillPaint.color = if (p.colorIdx == 0) {
                Color.argb(alpha, 255, 230, 120)
            } else {
                Color.argb(alpha, 255, 115, 30)
            }
            c.drawCircle(x * w, y * h, (1.6f + p.size * 3.0f) * densityScale(), c.let { fillPaint })
        }
    }

    // 2. Bassin Koï & feuilles d'érable
    private fun drawKoiPond(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(Color.parseColor("#084F5A"), Color.parseColor("#0B7285"), Color.parseColor("#083D47")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Galets sous-marins
        fillPaint.shader = null
        val pebbleColors = intArrayOf(
            Color.argb(120, 40, 130, 125),
            Color.argb(110, 80, 170, 150),
            Color.argb(100, 150, 165, 130),
            Color.argb(120, 20, 95, 105)
        )
        for (pb in pebbles) {
            val rx = pb.size * w
            val ry = rx * pb.speed
            c.save()
            c.rotate(pb.phase, pb.x * w, pb.y * h)
            rect.set(pb.x * w - rx, pb.y * h - ry, pb.x * w + rx, pb.y * h + ry)
            fillPaint.color = pebbleColors[pb.colorIdx]
            c.drawOval(rect, fillPaint)
            c.restore()
        }

        // Carpes Koï & combattant bleu nageant doucement
        val fishColors = intArrayOf(
            Color.parseColor("#F97316"),
            Color.parseColor("#38BDF8"),
            Color.parseColor("#FDE68A")
        )
        for (f in 0..2) {
            val t = timeSec * (0.20f + f * 0.05f) + f * 2.1f
            val cx = w * (0.5f + 0.36f * sin(t))
            val cy = h * (0.48f + 0.28f * cos(t * 0.72f))
            val angle = Math.toDegrees(
                kotlin.math.atan2(
                    (-0.28f * 0.72f * sin(t * 0.72f) * h).toDouble(),
                    (0.36f * cos(t) * w).toDouble()
                )
            ).toFloat()
            drawFish(c, cx, cy, angle, (24f + f * 6f) * densityScale(), fishColors[f], timeSec * 5f + f)
        }

        // Ondulations de surface
        strokePaint.shader = null
        strokePaint.strokeWidth = 1.6f * densityScale()
        for (i in 0..2) {
            val ripple = ((timeSec * 0.28f + i * 0.33f) % 1f)
            val rx = w * (0.22f + 0.30f * i)
            val ry = h * (0.32f + 0.16f * ((i + 1) % 2))
            strokePaint.color = Color.argb(((1f - ripple) * 95).toInt(), 186, 245, 255)
            c.drawCircle(rx, ry, ripple * min(w, h) * 0.22f, strokePaint)
        }

        // Feuilles d'érable flottantes sur les bords
        drawLeaf(c, w * 0.14f + sin(timeSec * 0.6f) * 14f, h * 0.22f, 26f * densityScale(), Color.parseColor("#EA580C"), 18f)
        drawLeaf(c, w * 0.88f + cos(timeSec * 0.5f) * 14f, h * 0.26f, 24f * densityScale(), Color.parseColor("#DC2626"), -26f)
        drawLeaf(c, w * 0.82f + sin(timeSec * 0.7f) * 10f, h * 0.76f, 20f * densityScale(), Color.parseColor("#F97316"), 42f)
    }

    private fun drawFish(c: Canvas, x: Float, y: Float, angle: Float, size: Float, color: Int, swimPhase: Float) {
        c.save()
        c.translate(x, y)
        c.rotate(angle)
        val tailWag = sin(swimPhase) * size * 0.35f
        fillPaint.shader = null
        fillPaint.color = Color.argb(215, Color.red(color), Color.green(color), Color.blue(color))
        // Corps
        rect.set(-size * 0.65f, -size * 0.28f, size * 0.65f, size * 0.28f)
        c.drawOval(rect, fillPaint)
        // Queue ondulante
        path.reset()
        path.moveTo(-size * 0.55f, 0f)
        path.lineTo(-size * 1.25f, -size * 0.36f + tailWag)
        path.lineTo(-size * 1.25f, size * 0.36f + tailWag)
        path.close()
        c.drawPath(path, fillPaint)
        // Nageoires pectorales
        fillPaint.color = Color.argb(120, 255, 255, 255)
        rect.set(-size * 0.1f, -size * 0.58f, size * 0.25f, -size * 0.12f)
        c.drawOval(rect, fillPaint)
        rect.set(-size * 0.1f, size * 0.12f, size * 0.25f, size * 0.58f)
        c.drawOval(rect, fillPaint)
        c.restore()
    }

    private fun drawLeaf(c: Canvas, x: Float, y: Float, size: Float, color: Int, rot: Float) {
        c.save()
        c.translate(x, y)
        c.rotate(rot)
        fillPaint.shader = null
        fillPaint.color = Color.argb(195, Color.red(color), Color.green(color), Color.blue(color))
        path.reset()
        path.moveTo(0f, -size)
        path.quadTo(size * 0.85f, -size * 0.35f, size * 0.45f, size * 0.5f)
        path.lineTo(0f, size * 0.8f)
        path.lineTo(-size * 0.45f, size * 0.5f)
        path.quadTo(-size * 0.85f, -size * 0.35f, 0f, -size)
        path.close()
        c.drawPath(path, fillPaint)
        c.restore()
    }

    // 3. Prairie Pissenlit & Soleil doré
    private fun drawDandelionMeadow(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#0B5E3F"), Color.parseColor("#2A9D4E"), Color.parseColor("#134E2E")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Rayon de soleil doré en haut à droite
        fillPaint.shader = RadialGradient(
            w * 0.82f, h * 0.16f, w * 0.65f,
            intArrayOf(
                Color.argb(200, 255, 245, 160),
                Color.argb(85, 190, 235, 90),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Silhouettes de pissenlits balancés par la brise
        val centers = listOf(0.28f to 0.56f, 0.68f to 0.46f, 0.50f to 0.72f)
        centers.forEachIndexed { idx, (fx, fy) ->
            val sway = sin(timeSec * 0.9f + idx * 1.4f) * 14f
            val cx = w * fx + sway
            val cy = h * fy
            strokePaint.shader = null
            strokePaint.strokeWidth = 2.4f * densityScale()
            strokePaint.color = Color.argb(120, 220, 255, 200)
            c.drawLine(w * fx, h * 1.02f, cx, cy, strokePaint)
            val r = (34f + idx * 10f) * densityScale()
            fillPaint.shader = RadialGradient(
                cx, cy, r,
                intArrayOf(Color.argb(190, 255, 255, 240), Color.argb(70, 240, 255, 220), Color.TRANSPARENT),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP
            )
            c.drawCircle(cx, cy, r, fillPaint)
            strokePaint.strokeWidth = 1.1f * densityScale()
            for (ray in 0 until 12) {
                val a = ray * (2f * PI.toFloat() / 12f) + timeSec * 0.1f
                c.drawLine(cx, cy, cx + cos(a) * r * 0.92f, cy + sin(a) * r * 0.92f, strokePaint)
            }
        }

        // Pollen & graines dorées flottantes
        fillPaint.shader = null
        for (p in particles) {
            val x = ((p.x + timeSec * 0.025f * p.speed) % 1f)
            val y = ((p.y + sin(timeSec * 1.2f + p.phase) * 0.03f) % 1f + 1f) % 1f
            fillPaint.color = Color.argb(145, 255, 248, 175)
            c.drawCircle(x * w, y * h, (1.5f + p.size * 2.5f) * densityScale(), fillPaint)
        }
    }

    // 4. Trou Noir & Vortex Spatial
    private fun drawBlackHole(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = RadialGradient(
            w * 0.5f, h * 0.45f, min(w, h) * 0.95f,
            intArrayOf(Color.parseColor("#1D4ED8"), Color.parseColor("#0B1638"), Color.parseColor("#02040B")),
            floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        val cx = w * 0.36f
        val cy = h * 0.44f
        val coreR = min(w, h) * 0.17f

        // Disques d'accrétion lumineux en rotation
        strokePaint.shader = null
        for (ring in 0 until 5) {
            val r = coreR * (1.28f + ring * 0.28f)
            rect.set(cx - r * 1.55f, cy - r * 0.72f, cx + r * 1.55f, cy + r * 0.72f)
            c.save()
            c.rotate(-18f + sin(timeSec * 0.4f + ring) * 3f, cx, cy)
            strokePaint.strokeWidth = (4.8f - ring * 0.6f) * densityScale()
            strokePaint.color = if (ring % 2 == 0) {
                Color.argb(145 - ring * 18, 96, 165, 250)
            } else {
                Color.argb(130 - ring * 15, 224, 242, 254)
            }
            c.drawArc(rect, (timeSec * (45f + ring * 12f)) % 360f, 220f, false, strokePaint)
            c.restore()
        }

        // Horizon des événements noir pur + liseré électrique
        fillPaint.shader = null
        fillPaint.color = Color.BLACK
        c.drawCircle(cx, cy, coreR, fillPaint)
        strokePaint.color = Color.argb(210, 125, 211, 252)
        strokePaint.strokeWidth = 2.8f * densityScale()
        c.drawCircle(cx, cy, coreR, strokePaint)

        // Étoiles aspirées vers le vortex
        fillPaint.color = Color.WHITE
        for (p in particles) {
            val pull = ((p.speed * timeSec * 0.22f + p.phase) % 1f)
            val dist = (1f - pull) * min(w, h) * 0.75f + coreR * 1.05f
            val ang = p.phase * 3f + pull * 1.6f
            val sx = cx + cos(ang) * dist
            val sy = cy + sin(ang) * dist
            fillPaint.alpha = ((1f - pull * 0.4f) * 210).toInt().coerceIn(20, 230)
            c.drawCircle(sx, sy, (1.0f + p.size * 1.6f) * densityScale(), fillPaint)
        }
    }

    // 5. Showroom Néon Rouge & Grille 3D (inspiré de la vidéo)
    private fun drawNeonShowroom(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#0A0609"), Color.parseColor("#1B070E"), Color.parseColor("#070305")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        val d = densityScale()
        val pulse = 0.78f + 0.22f * sin(timeSec * 2.4f)
        strokePaint.shader = null

        // Barres néon verticales rouges façon tunnel showroom
        for (i in 0 until 7) {
            val x = w * (0.08f + i * 0.14f)
            val alpha = (145 * pulse * (0.6f + 0.4f * sin(timeSec * 2f + i))).toInt().coerceIn(50, 220)
            strokePaint.color = Color.argb(alpha, 239, 68, 68)
            strokePaint.strokeWidth = 3.2f * d
            c.drawLine(x, h * 0.08f, x, h * 0.62f, strokePaint)
            strokePaint.color = Color.argb(alpha / 3, 251, 113, 133)
            strokePaint.strokeWidth = 10f * d
            c.drawLine(x, h * 0.08f, x, h * 0.62f, strokePaint)
        }

        // Sol réfléchissant en perspective
        val horizonY = h * 0.62f
        strokePaint.strokeWidth = 1.6f * d
        strokePaint.color = Color.argb(120, 244, 63, 94)
        c.drawLine(0f, horizonY, w, horizonY, strokePaint)
        for (k in -5..5) {
            c.drawLine(w * 0.5f + k * w * 0.06f, horizonY, w * 0.5f + k * w * 0.22f, h, strokePaint)
        }
        for (r in 1..4) {
            val t = ((r / 4f) + timeSec * 0.18f) % 1f
            val y = horizonY + (h - horizonY) * (t * t)
            strokePaint.color = Color.argb((t * 140).toInt(), 244, 63, 94)
            c.drawLine(0f, y, w, y, strokePaint)
        }
    }

    // 6. Saturne & Anneaux Cosmiques dorés
    private fun drawSaturnCosmos(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(Color.parseColor("#020617"), Color.parseColor("#0C1A33"), Color.parseColor("#050811")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Étoiles scintillantes
        fillPaint.shader = null
        for (p in particles) {
            val tw = 0.45f + 0.55f * sin(timeSec * 2.5f + p.phase)
            fillPaint.color = Color.argb((tw * 215).toInt(), 255, 255, 255)
            c.drawCircle(p.x * w, p.y * h, (0.9f + p.size * 1.4f) * densityScale(), fillPaint)
        }

        val cx = w * 0.52f + sin(timeSec * 0.18f) * w * 0.02f
        val cy = h * 0.42f + cos(timeSec * 0.15f) * h * 0.015f
        val pr = min(w, h) * 0.26f

        // Anneau arrière
        c.save()
        c.rotate(-19f, cx, cy)
        strokePaint.shader = null
        val ringColors = intArrayOf(
            Color.argb(190, 251, 191, 36),
            Color.argb(175, 56, 189, 248),
            Color.argb(150, 253, 224, 71)
        )
        for (i in 0..2) {
            val rx = pr * (1.75f + i * 0.22f)
            val ry = pr * (0.42f + i * 0.06f)
            rect.set(cx - rx, cy - ry, cx + rx, cy + ry)
            strokePaint.color = ringColors[i]
            strokePaint.strokeWidth = (9f - i * 1.5f) * densityScale()
            c.drawArc(rect, 180f, 180f, false, strokePaint)
        }
        c.restore()

        // Corps de Saturne ombré
        fillPaint.shader = RadialGradient(
            cx - pr * 0.25f, cy - pr * 0.28f, pr * 1.45f,
            intArrayOf(Color.parseColor("#38BDF8"), Color.parseColor("#0F294A"), Color.parseColor("#030816")),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, pr, fillPaint)

        // Anneau avant
        c.save()
        c.rotate(-19f, cx, cy)
        for (i in 0..2) {
            val rx = pr * (1.75f + i * 0.22f)
            val ry = pr * (0.42f + i * 0.06f)
            rect.set(cx - rx, cy - ry, cx + rx, cy + ry)
            strokePaint.color = ringColors[i]
            strokePaint.strokeWidth = (10f - i * 1.5f) * densityScale()
            c.drawArc(rect, 0f, 180f, false, strokePaint)
        }
        c.restore()
    }

    // 7. Grille Cyber Tron Bleue 3D
    private fun drawCyberGrid(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#020817"), Color.parseColor("#071C47"), Color.parseColor("#0A2E73")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        val d = densityScale()
        val horizonY = h * 0.42f
        // Halo horizon
        fillPaint.shader = RadialGradient(
            w * 0.5f, horizonY, w * 0.55f,
            intArrayOf(Color.argb(130, 59, 130, 246), Color.TRANSPARENT),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        strokePaint.shader = null
        strokePaint.strokeWidth = 1.5f * d
        // Lignes fuyantes
        for (i in -8..8) {
            strokePaint.color = Color.argb(150, 56, 189, 248)
            c.drawLine(w * 0.5f + i * w * 0.04f, horizonY, w * 0.5f + i * w * 0.19f, h, strokePaint)
        }
        // Lignes horizontales en défilement continu
        for (j in 0 until 9) {
            val t = ((j / 9f) + timeSec * 0.22f) % 1f
            val y = horizonY + (h - horizonY) * (t * t)
            strokePaint.color = Color.argb((t * 210).toInt().coerceIn(30, 220), 96, 165, 250)
            c.drawLine(0f, y, w, y, strokePaint)
        }
        // Grille fine haute inversée
        for (j in 0 until 5) {
            val t = j / 5f
            val y = horizonY * (1f - t * t)
            strokePaint.color = Color.argb(((1f - t) * 85).toInt(), 59, 130, 246)
            c.drawLine(0f, y, w, y, strokePaint)
        }
    }

    // 8. Encres fluides & fumée néon multicolore
    private fun drawFluidInk(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(Color.parseColor("#0D1B4D"), Color.parseColor("#0A1026"), Color.parseColor("#1A0C2E")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        val blobs = listOf(
            Triple(0.28f, 0.36f, Color.argb(185, 59, 130, 246)),
            Triple(0.68f, 0.34f, Color.argb(180, 249, 115, 22)),
            Triple(0.50f, 0.62f, Color.argb(175, 192, 132, 252)),
            Triple(0.76f, 0.68f, Color.argb(165, 250, 204, 21)),
            Triple(0.22f, 0.68f, Color.argb(160, 6, 182, 212))
        )
        blobs.forEachIndexed { idx, (bx, by, col) ->
            val x = w * (bx + 0.14f * sin(timeSec * (0.45f + idx * 0.08f) + idx * 1.4f))
            val y = h * (by + 0.12f * cos(timeSec * (0.38f + idx * 0.07f) + idx * 1.9f))
            val r = min(w, h) * (0.36f + 0.08f * sin(timeSec * 0.7f + idx))
            fillPaint.shader = RadialGradient(
                x, y, r,
                intArrayOf(col, Color.TRANSPARENT),
                floatArrayOf(0f, 1f), Shader.TileMode.CLAMP
            )
            c.drawCircle(x, y, r, fillPaint)
        }
    }

    // 9. Océan & Tortues marines
    private fun drawOceanTurtles(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#0EA5E9"), Color.parseColor("#0369A1"), Color.parseColor("#062A44")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Rayons de soleil sous-marins
        fillPaint.shader = null
        for (i in 0..4) {
            val rx = w * (0.12f + i * 0.19f) + sin(timeSec * 0.6f + i) * 20f
            path.reset()
            path.moveTo(rx - 22f, 0f)
            path.lineTo(rx + 26f, 0f)
            path.lineTo(rx + 110f, h)
            path.lineTo(rx - 70f, h)
            path.close()
            fillPaint.color = Color.argb(30, 224, 242, 254)
            c.drawPath(path, fillPaint)
        }

        // Deux tortues marines planant doucement
        drawTurtle(c, w * ((0.25f + timeSec * 0.04f) % 1.25f - 0.12f), h * (0.42f + 0.04f * sin(timeSec)), 32f * densityScale())
        drawTurtle(c, w * ((0.72f + timeSec * 0.03f) % 1.25f - 0.12f), h * (0.64f + 0.04f * cos(timeSec * 0.8f)), 26f * densityScale())

        // Bulles montantes
        strokePaint.shader = null
        strokePaint.strokeWidth = 1.4f * densityScale()
        for (p in particles) {
            val y = ((p.y - timeSec * (0.06f + p.speed * 0.06f)) % 1f + 1f) % 1f
            val x = p.x + sin(timeSec * 2.1f + p.phase) * 0.015f
            strokePaint.color = Color.argb(120, 224, 242, 254)
            c.drawCircle(x * w, y * h, (2.2f + p.size * 3.8f) * densityScale(), strokePaint)
        }
    }

    private fun drawTurtle(c: Canvas, cx: Float, cy: Float, size: Float) {
        c.save()
        c.translate(cx, cy)
        val flap = sin(timeSec * 2.4f) * 14f
        fillPaint.shader = null
        fillPaint.color = Color.argb(175, 16, 65, 72)
        // Nageoires
        c.save()
        c.rotate(-25f + flap)
        rect.set(-size * 0.25f, -size * 1.15f, size * 0.25f, -size * 0.25f)
        c.drawOval(rect, fillPaint)
        c.restore()
        c.save()
        c.rotate(25f - flap)
        rect.set(-size * 0.25f, size * 0.25f, size * 0.25f, size * 1.15f)
        c.drawOval(rect, fillPaint)
        c.restore()
        // Tête & carapace
        c.drawCircle(size * 0.85f, 0f, size * 0.26f, fillPaint)
        rect.set(-size * 0.78f, -size * 0.56f, size * 0.65f, size * 0.56f)
        fillPaint.color = Color.argb(200, 34, 110, 96)
        c.drawOval(rect, fillPaint)
        c.restore()
    }

    // 10. Chrome Liquide & Verre 3D
    private fun drawLiquidChrome(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(Color.parseColor("#0B0F17"), Color.parseColor("#1E293B"), Color.parseColor("#090C12")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        val cx = w * 0.52f
        val cy = h * 0.48f
        val d = densityScale()
        strokePaint.shader = null
        for (i in 0..3) {
            val rx = min(w, h) * (0.28f + i * 0.08f)
            val ry = rx * 0.62f
            c.save()
            c.rotate(timeSec * (10f + i * 4f) + i * 38f, cx, cy)
            rect.set(cx - rx, cy - ry, cx + rx, cy + ry)
            strokePaint.strokeWidth = (14f - i * 2.2f) * d
            strokePaint.color = Color.argb(80 + i * 22, 226, 232, 240)
            c.drawArc(rect, 0f, 250f, false, strokePaint)
            strokePaint.strokeWidth = 2.6f * d
            strokePaint.color = Color.argb(210, 255, 255, 255)
            c.drawArc(rect, 15f, 110f, false, strokePaint)
            c.restore()
        }
    }

    // 11. Terre de Nuit en Orbite
    private fun drawEarthOrbit(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#01030A"), Color.parseColor("#040B1C"), Color.parseColor("#020612")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Étoiles lointaines
        fillPaint.shader = null
        for (p in particles.take(32)) {
            val tw = 0.45f + 0.55f * sin(timeSec * 1.8f + p.phase)
            fillPaint.color = Color.argb((tw * 195).toInt(), 255, 255, 255)
            c.drawCircle(p.x * w, p.y * h * 0.62f, (0.9f + p.size * 1.3f) * densityScale(), fillPaint)
        }

        val r = w * 0.92f
        val cx = w * 0.50f
        val cy = h * 1.36f

        // Halo atmosphérique bleu
        fillPaint.shader = RadialGradient(
            cx, cy, r * 1.09f,
            intArrayOf(Color.parseColor("#020A1E"), Color.parseColor("#1D4ED8"), Color.argb(210, 56, 189, 248), Color.TRANSPARENT),
            floatArrayOf(0.86f, 0.93f, 0.965f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, r * 1.09f, fillPaint)

        // Villes illuminées dorées scintillant le long du globe
        fillPaint.shader = null
        for (p in particles.drop(32)) {
            val angle = -1.1f + p.x * 2.2f + sin(timeSec * 0.08f) * 0.08f
            val dist = r * (0.76f + p.y * 0.16f)
            val lx = cx + sin(angle) * dist
            val ly = cy - cos(angle) * dist
            if (ly in 0f..h) {
                val tw = 0.55f + 0.45f * sin(timeSec * 3.0f + p.phase)
                fillPaint.color = Color.argb((tw * 215).toInt(), 251, 191, 36)
                c.drawCircle(lx, ly, (1.4f + p.size * 2.4f) * densityScale(), fillPaint)
            }
        }
    }

    // 12. Bonus : Aurore Boréale Arctique
    private fun drawAurora(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#020917"), Color.parseColor("#06212E"), Color.parseColor("#040B14")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Étoiles
        fillPaint.shader = null
        for (p in particles) {
            fillPaint.color = Color.argb(((0.4f + 0.6f * sin(timeSec * 1.9f + p.phase)) * 185).toInt(), 255, 255, 255)
            c.drawCircle(p.x * w, p.y * h * 0.65f, (0.8f + p.size * 1.1f) * densityScale(), fillPaint)
        }

        val ribbons = listOf(
            Color.argb(120, 16, 185, 129),
            Color.argb(105, 6, 182, 212),
            Color.argb(90, 168, 85, 247)
        )
        ribbons.forEachIndexed { idx, col ->
            path.reset()
            val baseY = h * (0.28f + idx * 0.11f)
            path.moveTo(0f, h)
            val steps = 20
            for (s in 0..steps) {
                val u = s.toFloat() / steps
                val y = baseY + sin(u * 5.0f + timeSec * (0.7f + idx * 0.18f) + idx) * h * 0.08f
                path.lineTo(u * w, y)
            }
            path.lineTo(w, h * 0.65f)
            path.close()
            fillPaint.shader = LinearGradient(0f, baseY - h * 0.1f, 0f, h * 0.68f, intArrayOf(col, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawPath(path, fillPaint)
        }
    }

    // 13. Bonus : Pluie Néon Tokyo / Cyberpunk
    private fun drawCyberRain(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#070314"), Color.parseColor("#13072A"), Color.parseColor("#040914")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Bokeh de néons flous
        val bokehs = listOf(
            Triple(0.22f, 0.35f, Color.argb(70, 236, 72, 153)),
            Triple(0.76f, 0.30f, Color.argb(70, 34, 211, 238)),
            Triple(0.50f, 0.60f, Color.argb(55, 168, 85, 247))
        )
        bokehs.forEach { (bx, by, col) ->
            val r = min(w, h) * 0.34f
            fillPaint.shader = RadialGradient(w * bx, h * by, r, intArrayOf(col, Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawCircle(w * bx, h * by, r, fillPaint)
        }

        // Gouttes diagonales néon
        strokePaint.shader = null
        strokePaint.strokeWidth = 1.6f * densityScale()
        for (p in particles) {
            val y = ((p.y + timeSec * (0.45f + p.speed * 0.45f)) % 1.15f) - 0.1f
            val x = ((p.x + y * 0.14f) % 1f)
            val len = (18f + p.size * 22f) * densityScale()
            strokePaint.color = if (p.colorIdx % 2 == 0) {
                Color.argb(155, 34, 211, 238)
            } else {
                Color.argb(145, 244, 114, 182)
            }
            c.drawLine(x * w, y * h, x * w + len * 0.18f, y * h + len, strokePaint)
        }
    }

    // 14. Bonus : Orage Électrique Bleu
    private fun drawThunderstorm(c: Canvas, w: Float, h: Float) {
        val flashPhase = (timeSec % 4.6f)
        val flash = if (flashPhase in 0.0f..0.14f || flashPhase in 0.22f..0.30f) 0.55f else 0f

        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                Color.parseColor("#040914"),
                if (flash > 0f) Color.parseColor("#1D4ED8") else Color.parseColor("#0F1D3A"),
                Color.parseColor("#030712")
            ),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Nuages profonds mouvants
        for (i in 0..3) {
            val cx = w * ((0.18f + i * 0.26f + sin(timeSec * 0.25f + i) * 0.06f))
            val cy = h * (0.20f + (i % 2) * 0.08f)
            val r = w * 0.34f
            fillPaint.shader = RadialGradient(cx, cy, r, intArrayOf(Color.argb(110, 30, 58, 138), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r, fillPaint)
        }

        // Éclair ramifié lors des flashs
        if (flash > 0f) {
            strokePaint.shader = null
            path.reset()
            var bx = w * 0.54f
            var by = 0f
            path.moveTo(bx, by)
            for (s in 1..6) {
                bx += if (s % 2 == 0) -w * 0.03f else w * 0.035f
                by = h * (s * 0.11f)
                path.lineTo(bx, by)
            }
            strokePaint.strokeWidth = 6f * densityScale()
            strokePaint.color = Color.argb(110, 125, 211, 252)
            c.drawPath(path, strokePaint)
            strokePaint.strokeWidth = 2.2f * densityScale()
            strokePaint.color = Color.argb(245, 255, 255, 255)
            c.drawPath(path, strokePaint)
        }
    }

    // 15. Bonus : Magma & Volcan Obsidienne
    private fun drawVolcanicLava(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, w, h,
            intArrayOf(Color.parseColor("#0D0504"), Color.parseColor("#2A0805"), Color.parseColor("#110403")),
            null, Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        val pulse = 0.75f + 0.25f * sin(timeSec * 1.9f)
        strokePaint.shader = null
        // Rivières de lave incandescentes
        for (i in 0..2) {
            path.reset()
            val yStart = h * (0.28f + i * 0.24f)
            path.moveTo(0f, yStart)
            for (s in 1..10) {
                val u = s / 10f
                path.lineTo(u * w, yStart + sin(u * 7f + i * 2.1f + timeSec * 0.35f) * h * 0.06f)
            }
            strokePaint.strokeWidth = 14f * densityScale()
            strokePaint.color = Color.argb((125 * pulse).toInt(), 220, 38, 38)
            c.drawPath(path, strokePaint)
            strokePaint.strokeWidth = 4.2f * densityScale()
            strokePaint.color = Color.argb((210 * pulse).toInt(), 251, 191, 36)
            c.drawPath(path, strokePaint)
        }

        // Étincelles volcaniques
        fillPaint.shader = null
        for (p in particles) {
            val y = ((p.y - timeSec * (0.05f + p.speed * 0.06f)) % 1f + 1f) % 1f
            fillPaint.color = Color.argb(185, 251, 146, 60)
            c.drawCircle(p.x * w, y * h, (1.4f + p.size * 2.4f) * densityScale(), fillPaint)
        }
    }

    // 16. Bonus : Sahara Étoilé DZ (dunes & étoiles filantes)
    private fun drawSaharaStars(c: Canvas, w: Float, h: Float) {
        fillPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(Color.parseColor("#040818"), Color.parseColor("#1D1B4B"), Color.parseColor("#92400E"), Color.parseColor("#1C0F08")),
            floatArrayOf(0f, 0.42f, 0.72f, 1f), Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w, h, fillPaint)

        // Étoiles scintillantes
        fillPaint.shader = null
        for (p in particles) {
            val tw = 0.45f + 0.55f * sin(timeSec * 2.2f + p.phase)
            fillPaint.color = Color.argb((tw * 215).toInt(), 255, 248, 220)
            c.drawCircle(p.x * w, p.y * h * 0.62f, (0.9f + p.size * 1.4f) * densityScale(), fillPaint)
        }

        // Étoile filante périodique
        val shoot = (timeSec % 5.5f)
        if (shoot < 0.75f) {
            val u = shoot / 0.75f
            val sx = w * (0.18f + u * 0.45f)
            val sy = h * (0.10f + u * 0.22f)
            strokePaint.shader = null
            strokePaint.strokeWidth = 2.2f * densityScale()
            strokePaint.color = Color.argb(((1f - u) * 230).toInt(), 255, 245, 200)
            c.drawLine(sx, sy, sx - 55f * densityScale(), sy - 26f * densityScale(), strokePaint)
        }

        // Dunes du Sahara en couches
        val dunes = listOf(
            Triple(0.70f, 0.045f, Color.parseColor("#451A03")),
            Triple(0.78f, 0.055f, Color.parseColor("#291005")),
            Triple(0.86f, 0.040f, Color.parseColor("#140803"))
        )
        dunes.forEachIndexed { idx, (dy, amp, col) ->
            path.reset()
            path.moveTo(0f, h)
            for (s in 0..16) {
                val u = s / 16f
                path.lineTo(u * w, h * (dy + amp * sin(u * 4.5f + idx * 1.9f)))
            }
            path.lineTo(w, h)
            path.close()
            fillPaint.shader = null
            fillPaint.color = col
            c.drawPath(path, fillPaint)
        }
    }

    private fun densityScale(): Float = resources.displayMetrics.density.coerceAtLeast(1f)
}
