package dz.autoprodz.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

enum class AmbientEffect(val id: String, val label: String) {
    STATIC("static", "Fixe (Couleur continue)"),
    PULSE("pulse", "Respiration douce (Néon)"),
    RAINBOW("rainbow", "Arc-en-ciel dynamique"),
    RPM_REACTIVE("rpm", "Réactif Régime / Vitesse")
}

data class AmbientSwatch(
    val id: String,
    val name: String,
    val hex: String
)

object AmbientLightingController {

    private const val PREFS = "autoprodz_launcher"
    private const val K_ON = "ambient_on"
    private const val K_EFFECT = "ambient_effect"
    private const val K_COLOR = "ambient_color"
    private const val K_INTENSITY = "ambient_intensity"
    private const val K_WLED_SYNC = "ambient_wled_sync"
    private const val K_WLED_IP = "ambient_wled_ip"

    val SWATCHES = listOf(
        AmbientSwatch("theme", "Thème Voiture", "#22D3EE"),
        AmbientSwatch("ice", "Cyan Glace", "#22D3EE"),
        AmbientSwatch("bmw_blue", "Bleu BMW M", "#3B82F6"),
        AmbientSwatch("emerald", "Vert Émeraude", "#10B981"),
        AmbientSwatch("violet", "Violet Futur", "#A855F7"),
        AmbientSwatch("crimson", "Rouge GTI / AMG", "#EF4444"),
        AmbientSwatch("amber", "Orange Jetour", "#F97316"),
        AmbientSwatch("gold", "Or Ambré", "#F59E0B"),
        AmbientSwatch("magenta", "Rose Cyber", "#EC4899"),
        AmbientSwatch("white", "Blanc Pur", "#F8FAFC")
    )

    private val handler = Handler(Looper.getMainLooper())
    private var glowView: AmbientGlowView? = null
    private var running = false
    private var themeAccentHex = "#22D3EE"
    private var phase = 0f
    private var liveRpm: Int? = null
    private var liveSpeedKmh: Int? = null
    private var lastWledPushMs = 0L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(K_ON, true)

    fun setEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(K_ON, enabled).apply()
    }

    fun getEffect(ctx: Context): AmbientEffect {
        val id = prefs(ctx).getString(K_EFFECT, AmbientEffect.PULSE.id)
        return AmbientEffect.values().find { it.id == id } ?: AmbientEffect.PULSE
    }

    fun setEffect(ctx: Context, effect: AmbientEffect) {
        prefs(ctx).edit().putString(K_EFFECT, effect.id).apply()
    }

    fun getColorId(ctx: Context): String =
        prefs(ctx).getString(K_COLOR, "theme") ?: "theme"

    fun setColorId(ctx: Context, colorId: String) {
        prefs(ctx).edit().putString(K_COLOR, colorId).apply()
    }

    fun getIntensity(ctx: Context): Int =
        prefs(ctx).getInt(K_INTENSITY, 68).coerceIn(15, 100)

    fun setIntensity(ctx: Context, pct: Int) {
        prefs(ctx).edit().putInt(K_INTENSITY, pct.coerceIn(15, 100)).apply()
    }

    fun isWledSync(ctx: Context): Boolean = prefs(ctx).getBoolean(K_WLED_SYNC, false)

    fun setWledSync(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(K_WLED_SYNC, enabled).apply()
    }

    fun getWledIp(ctx: Context): String =
        prefs(ctx).getString(K_WLED_IP, "192.168.4.1") ?: "192.168.4.1"

    fun setWledIp(ctx: Context, ip: String) {
        prefs(ctx).edit().putString(K_WLED_IP, ip.trim()).apply()
    }

    fun attach(rootCockpit: FrameLayout, accentHex: String) {
        themeAccentHex = accentHex
        val existing = glowView
        if (existing != null && existing.parent === rootCockpit) {
            applyNow(rootCockpit.context)
            return
        }
        (existing?.parent as? ViewGroup)?.removeView(existing)
        val view = AmbientGlowView(rootCockpit.context).apply {
            isClickable = false
            isFocusable = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        rootCockpit.addView(view, 0)
        glowView = view
        applyNow(rootCockpit.context)
    }

    fun updateThemeAccent(ctx: Context, accentHex: String) {
        themeAccentHex = accentHex
        applyNow(ctx)
    }

    fun updateTelemetry(rpm: Int?, speedKmh: Int?) {
        liveRpm = rpm
        liveSpeedKmh = speedKmh
    }

    fun toggle(ctx: Context): Boolean {
        val next = !isEnabled(ctx)
        setEnabled(ctx, next)
        applyNow(ctx)
        return next
    }

    fun start(ctx: Context) {
        running = true
        handler.removeCallbacks(tickRunnable)
        applyNow(ctx)
        if (isEnabled(ctx) && getEffect(ctx) != AmbientEffect.STATIC) {
            handler.postDelayed(tickRunnable, 60L)
        }
    }

    fun stop() {
        running = false
        handler.removeCallbacks(tickRunnable)
    }

    fun applyNow(ctx: Context) {
        val v = glowView ?: return
        val enabled = isEnabled(ctx)
        if (!enabled) {
            v.visibility = View.GONE
            maybePushWled(ctx, false, Color.BLACK, 0)
            return
        }
        v.visibility = View.VISIBLE
        val effect = getEffect(ctx)
        val intensity = getIntensity(ctx) / 100f
        val color = computeFrameColor(ctx, effect)
        val alphaFactor = computeFrameAlpha(effect, intensity)
        v.updateVisual(color, alphaFactor)

        if (running && effect != AmbientEffect.STATIC) {
            handler.removeCallbacks(tickRunnable)
            handler.postDelayed(tickRunnable, 65L)
        } else if (effect == AmbientEffect.STATIC) {
            handler.removeCallbacks(tickRunnable)
        }
        maybePushWled(ctx, true, color, (intensity * 255).roundToInt().coerceIn(20, 255))
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            val v = glowView ?: return
            val ctx = v.context
            if (!isEnabled(ctx)) {
                v.visibility = View.GONE
                return
            }
            val effect = getEffect(ctx)
            if (effect == AmbientEffect.STATIC) return

            phase = (phase + 0.065f) % (2f * PI.toFloat())
            val intensity = getIntensity(ctx) / 100f
            val color = computeFrameColor(ctx, effect)
            val alphaFactor = computeFrameAlpha(effect, intensity)
            v.updateVisual(color, alphaFactor)
            maybePushWled(ctx, true, color, (alphaFactor * 255).roundToInt().coerceIn(20, 255))

            handler.postDelayed(this, 65L)
        }
    }

    private fun baseColor(ctx: Context): Int {
        val id = getColorId(ctx)
        val hex = if (id == "theme") {
            themeAccentHex
        } else {
            SWATCHES.find { it.id == id }?.hex ?: themeAccentHex
        }
        return try {
            Color.parseColor(hex)
        } catch (_: Exception) {
            Color.parseColor("#22D3EE")
        }
    }

    private fun computeFrameColor(ctx: Context, effect: AmbientEffect): Int {
        return when (effect) {
            AmbientEffect.RAINBOW -> {
                val hue = ((phase / (2f * PI.toFloat())) * 360f) % 360f
                Color.HSVToColor(floatArrayOf(hue, 0.85f, 1.0f))
            }
            AmbientEffect.RPM_REACTIVE -> {
                val rpm = liveRpm ?: 0
                val spd = liveSpeedKmh ?: 0
                val load = ((rpm / 6000f).coerceIn(0f, 1f)).coerceAtLeast((spd / 160f).coerceIn(0f, 1f))
                if (load > 0.72f) {
                    Color.rgb(239, 68, 68) // Shift rouge sport
                } else if (load > 0.45f) {
                    blendColors(baseColor(ctx), Color.rgb(249, 115, 22), (load - 0.45f) * 3.0f)
                } else {
                    baseColor(ctx)
                }
            }
            else -> baseColor(ctx)
        }
    }

    private fun computeFrameAlpha(effect: AmbientEffect, intensity: Float): Float {
        return when (effect) {
            AmbientEffect.STATIC -> intensity
            AmbientEffect.PULSE -> {
                val wave = 0.58f + 0.42f * sin(phase.toDouble()).toFloat()
                (intensity * wave).coerceIn(0.12f, 1f)
            }
            AmbientEffect.RAINBOW -> intensity
            AmbientEffect.RPM_REACTIVE -> {
                val rpm = liveRpm ?: 0
                val spd = liveSpeedKmh ?: 0
                val load = ((rpm / 5500f).coerceIn(0f, 1f)).coerceAtLeast((spd / 140f).coerceIn(0f, 1f))
                val pulse = 0.75f + 0.25f * sin((phase * (1.2f + load * 2.5f)).toDouble()).toFloat()
                (intensity * (0.6f + 0.4f * load) * pulse).coerceIn(0.15f, 1f)
            }
        }
    }

    private fun blendColors(c1: Int, c2: Int, ratio: Float): Int {
        val t = ratio.coerceIn(0f, 1f)
        val r = (Color.red(c1) * (1f - t) + Color.red(c2) * t).roundToInt()
        val g = (Color.green(c1) * (1f - t) + Color.green(c2) * t).roundToInt()
        val b = (Color.blue(c1) * (1f - t) + Color.blue(c2) * t).roundToInt()
        return Color.rgb(r, g, b)
    }

    private fun maybePushWled(ctx: Context, on: Boolean, color: Int, bri: Int) {
        if (!isWledSync(ctx)) return
        val ip = getWledIp(ctx).trim()
        if (ip.isBlank()) return
        val now = System.currentTimeMillis()
        if (now - lastWledPushMs < 450L) return
        lastWledPushMs = now
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val json = """{"on":$on,"bri":$bri,"seg":[{"col":[[$r,$g,$b]]}]}"""
        thread(start = true) {
            try {
                val url = URL("http://$ip/json/state")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 900
                    readTimeout = 900
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
                OutputStreamWriter(conn.outputStream).use { it.write(json) }
                conn.responseCode
                conn.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private class AmbientGlowView(context: Context) : View(context) {
        private var color: Int = Color.CYAN
        private var strength: Float = 0.7f
        private var lastW = 0
        private var lastH = 0
        private var topGrad: LinearGradient? = null
        private var bottomGrad: LinearGradient? = null
        private var leftGrad: LinearGradient? = null
        private var rightGrad: LinearGradient? = null

        private val topPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val bottomPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val leftPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }

        fun updateVisual(newColor: Int, newStrength: Float) {
            val changed = (color != newColor)
            color = newColor
            strength = newStrength.coerceIn(0f, 1f)
            if (changed) rebuildShaders()
            invalidate()
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            lastW = w
            lastH = h
            rebuildShaders()
        }

        private fun rebuildShaders() {
            if (lastW <= 0 || lastH <= 0) return
            val r = Color.red(color)
            val g = Color.green(color)
            val b = Color.blue(color)
            val edgeAlpha = Color.argb(120, r, g, b)
            val midAlpha = Color.argb(42, r, g, b)
            val transparent = Color.argb(0, r, g, b)

            val topReach = lastH * 0.24f
            val botReach = lastH * 0.28f
            val sideReach = lastW * 0.16f

            topGrad = LinearGradient(0f, 0f, 0f, topReach, intArrayOf(edgeAlpha, midAlpha, transparent), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            bottomGrad = LinearGradient(0f, lastH.toFloat(), 0f, lastH - botReach, intArrayOf(edgeAlpha, midAlpha, transparent), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            leftGrad = LinearGradient(0f, 0f, sideReach, 0f, intArrayOf(edgeAlpha, transparent), null, Shader.TileMode.CLAMP)
            rightGrad = LinearGradient(lastW.toFloat(), 0f, lastW - sideReach, 0f, intArrayOf(edgeAlpha, transparent), null, Shader.TileMode.CLAMP)

            topPaint.shader = topGrad
            bottomPaint.shader = bottomGrad
            leftPaint.shader = leftGrad
            rightPaint.shader = rightGrad
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f || strength <= 0.01f) return

            val a = (strength * 255).roundToInt().coerceIn(0, 255)
            topPaint.alpha = a
            bottomPaint.alpha = a
            leftPaint.alpha = (a * 0.75f).roundToInt()
            rightPaint.alpha = (a * 0.75f).roundToInt()

            canvas.drawRect(0f, 0f, w, h * 0.25f, topPaint)
            canvas.drawRect(0f, h * 0.72f, w, h, bottomPaint)
            canvas.drawRect(0f, 0f, w * 0.16f, h, leftPaint)
            canvas.drawRect(w * 0.84f, 0f, w, h, rightPaint)

            // Fine dashboard LED light strips (top & bottom cabin perimeter)
            val stripH = (2.5f * resources.displayMetrics.density).coerceAtLeast(2f)
            stripPaint.color = Color.argb((strength * 215).roundToInt().coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
            canvas.drawRect(w * 0.06f, 0f, w * 0.94f, stripH, stripPaint)
            canvas.drawRect(w * 0.08f, h - stripH, w * 0.92f, h, stripPaint)
        }
    }
}

object AmbientLightingDialog {

    private val LED_APP_KEYWORDS = listOf("bledom", "lotus", "happylighting", "duoco", "wled", "magichome", "ledble")

    fun show(a: Activity, accentHex: String, onUpdated: () -> Unit) {
        val d = a.resources.displayMetrics.density
        val pad = (14 * d).roundToInt()
        val accent = try { Color.parseColor(accentHex) } catch (_: Exception) { Color.CYAN }

        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B111E"))
            setPadding(pad, (10 * d).roundToInt(), pad, (10 * d).roundToInt())
        }

        // Toggle row
        val switchOn = Switch(a).apply {
            text = "Activer la lumière d'ambiance cockpit"
            isChecked = AmbientLightingController.isEnabled(a)
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(0, (4 * d).roundToInt(), 0, (10 * d).roundToInt())
        }
        switchOn.setOnCheckedChangeListener { _, checked ->
            AmbientLightingController.setEnabled(a, checked)
            if (checked) AmbientLightingController.start(a) else AmbientLightingController.applyNow(a)
            onUpdated()
        }
        root.addView(switchOn)

        // Effects row
        root.addView(TextView(a).apply {
            text = "Animation d'éclairage :"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11.5f
            setPadding(0, (4 * d).roundToInt(), 0, (6 * d).roundToInt())
        })

        val effectButtons = mutableListOf<Pair<AmbientEffect, Button>>()
        val effectRow = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).roundToInt() }
        }

        fun refreshEffectButtons() {
            val activeEff = AmbientLightingController.getEffect(a)
            effectButtons.forEach { (eff, btn) ->
                val isSel = eff == activeEff
                btn.background = GradientDrawable().apply {
                    cornerRadius = 10 * d
                    setColor(Color.parseColor(if (isSel) "#1E3A5F" else "#141D2F"))
                    setStroke((1.5f * d).roundToInt(), if (isSel) accent else Color.parseColor("#334155"))
                }
                btn.setTextColor(if (isSel) accent else Color.parseColor("#CBD5E1"))
            }
        }

        AmbientEffect.values().forEach { eff ->
            val shortName = when (eff) {
                AmbientEffect.STATIC -> "Fixe"
                AmbientEffect.PULSE -> "Respiration"
                AmbientEffect.RAINBOW -> "Arc-en-ciel"
                AmbientEffect.RPM_REACTIVE -> "Réactif RPM"
            }
            val btn = Button(a).apply {
                text = shortName
                isAllCaps = false
                textSize = 11.5f
                layoutParams = LinearLayout.LayoutParams(0, (38 * d).roundToInt(), 1f).apply {
                    marginEnd = (6 * d).roundToInt()
                }
                setOnClickListener {
                    AmbientLightingController.setEffect(a, eff)
                    AmbientLightingController.setEnabled(a, true)
                    switchOn.isChecked = true
                    AmbientLightingController.start(a)
                    refreshEffectButtons()
                    onUpdated()
                }
            }
            effectButtons.add(eff to btn)
            effectRow.addView(btn)
        }
        refreshEffectButtons()
        root.addView(effectRow)

        // Color palette
        root.addView(TextView(a).apply {
            text = "Couleur LED Habitacle :"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11.5f
            setPadding(0, (2 * d).roundToInt(), 0, (6 * d).roundToInt())
        })

        val swatchViews = mutableListOf<Pair<AmbientSwatch, Button>>()
        fun refreshSwatches() {
            val curId = AmbientLightingController.getColorId(a)
            swatchViews.forEach { (sw, btn) ->
                val isSel = sw.id == curId
                val c = if (sw.id == "theme") accent else Color.parseColor(sw.hex)
                btn.background = GradientDrawable().apply {
                    cornerRadius = 10 * d
                    setColor(c)
                    setStroke(((if (isSel) 3f else 1f) * d).roundToInt().coerceAtLeast(1), if (isSel) Color.WHITE else Color.parseColor("#334155"))
                }
                btn.text = if (sw.id == "theme") "Auto" else if (isSel) "✓" else ""
                btn.setTextColor(if (sw.id == "white") Color.BLACK else Color.WHITE)
            }
        }

        val gridSwatches = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        AmbientLightingController.SWATCHES.chunked(5).forEach { rowList ->
            val r = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (6 * d).roundToInt() }
            }
            rowList.forEach { sw ->
                val b = Button(a).apply {
                    isAllCaps = false
                    textSize = 11f
                    layoutParams = LinearLayout.LayoutParams(0, (36 * d).roundToInt(), 1f).apply {
                        marginEnd = (6 * d).roundToInt()
                    }
                    setOnClickListener {
                        AmbientLightingController.setColorId(a, sw.id)
                        AmbientLightingController.setEnabled(a, true)
                        switchOn.isChecked = true
                        if (AmbientLightingController.getEffect(a) == AmbientEffect.RAINBOW) {
                            AmbientLightingController.setEffect(a, AmbientEffect.PULSE)
                            refreshEffectButtons()
                        }
                        AmbientLightingController.applyNow(a)
                        refreshSwatches()
                        onUpdated()
                    }
                }
                swatchViews.add(sw to b)
                r.addView(b)
            }
            gridSwatches.addView(r)
        }
        refreshSwatches()
        root.addView(gridSwatches)

        // Intensity slider
        val tvIntensity = TextView(a).apply {
            text = "Intensité lumineuse : ${AmbientLightingController.getIntensity(a)} %"
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 12f
            setPadding(0, (6 * d).roundToInt(), 0, (2 * d).roundToInt())
        }
        root.addView(tvIntensity)

        val seek = SeekBar(a).apply {
            max = 85
            progress = (AmbientLightingController.getIntensity(a) - 15).coerceIn(0, 85)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, prog: Int, fromUser: Boolean) {
                    val pct = prog + 15
                    tvIntensity.text = "Intensité lumineuse : $pct %"
                    if (fromUser) {
                        AmbientLightingController.setIntensity(a, pct)
                        AmbientLightingController.applyNow(a)
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        root.addView(seek)

        // Optional WLED Wi-Fi sync & BT LED app shortcut
        val wledBox = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#111A2B"))
            setPadding((10 * d).roundToInt(), (8 * d).roundToInt(), (10 * d).roundToInt(), (8 * d).roundToInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (10 * d).roundToInt() }
        }
        val switchWled = Switch(a).apply {
            text = "Synchroniser bande LED Wi-Fi (WLED)"
            isChecked = AmbientLightingController.isWledSync(a)
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
        }
        val etWledIp = EditText(a).apply {
            hint = "IP WLED (ex: 192.168.4.1)"
            setText(AmbientLightingController.getWledIp(a))
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 12f
        }
        switchWled.setOnCheckedChangeListener { _, checked ->
            AmbientLightingController.setWledIp(a, etWledIp.text.toString())
            AmbientLightingController.setWledSync(a, checked)
            AmbientLightingController.applyNow(a)
        }
        val btnOpenLedApp = Button(a).apply {
            text = "💡 Ouvrir App Bande LED Bluetooth (ELK-BLEDOM / WLED)"
            isAllCaps = false
            textSize = 11.5f
            setTextColor(accent)
            setBackgroundColor(Color.parseColor("#18243A"))
            setOnClickListener {
                val pm = a.packageManager
                val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                val target = apps.firstOrNull { ri ->
                    val pkg = ri.activityInfo.packageName.lowercase()
                    val lbl = ri.loadLabel(pm).toString().lowercase()
                    LED_APP_KEYWORDS.any { kw -> pkg.contains(kw) || lbl.contains(kw) }
                }
                if (target != null) {
                    pm.getLaunchIntentForPackage(target.activityInfo.packageName)?.let {
                        a.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                } else {
                    Toast.makeText(a, "Aucune app LED BT (ELK-BLEDOM / Lotus Lantern / WLED) détectée", Toast.LENGTH_LONG).show()
                }
            }
        }
        wledBox.addView(switchWled)
        wledBox.addView(etWledIp)
        wledBox.addView(btnOpenLedApp)
        root.addView(wledBox)

        val scroll = ScrollView(a).apply { addView(root) }
        AlertDialog.Builder(a)
            .setTitle("💡 Lumière d'ambiance Cockpit")
            .setView(scroll)
            .setPositiveButton("Valider") { _, _ ->
                AmbientLightingController.setWledIp(a, etWledIp.text.toString())
                AmbientLightingController.applyNow(a)
                onUpdated()
            }
            .show()
    }
}
