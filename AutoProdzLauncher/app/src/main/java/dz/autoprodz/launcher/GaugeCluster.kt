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
import android.graphics.Paint
import android.graphics.RectF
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

/**
 * TÂCHE 5 : Tableau de bord sportif dessiné au Canvas (aucune bibliothèque externe).
 * - Compte-tours (RPM), rapport engagé, compteur vitesse (km/h), Vmax, trajet
 * - Force G latérale & longitudinale (uniquement si capteur disponible, sinon masquée)
 * - Données OBD2 en direct (températures, tension batterie, pression) quand OBD2 connecté
 * - Plafonné à 30 FPS max, mis en pause hors écran, version 2D simplifiée si isLowRamDevice()
 */
class GaugeClusterView(
    context: Context,
    private val isLowRam: Boolean
) : View(context) {

    var style: CockpitThemes.GaugeStyle = CockpitThemes.GAUGE_STYLES.first()
    var accentColor: Int = Color.parseColor("#22D3EE")
    var speedKmh: Float = 0f
    var rpm: Float = 800f
    var redlineRpm: Int = 6500
    var gearIndex: Int = 0
    var maxSpeedKmh: Float = 0f
    var tripKm: Float = 0f
    var hasGForceSensor: Boolean = false
    var gLat: Float = 0f
    var gLong: Float = 0f
    var obd: ObdTelemetry = ObdTelemetry()
    var engineProfileName: String = ""

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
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

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val st = style
        canvas.drawColor(Color.parseColor(st.dialBgHex))

        val dialRadius = min(w * 0.21f, h * 0.38f)
        val centerY = h * 0.46f
        val leftCx = w * 0.24f
        val rightCx = w * 0.76f

        // 1. Compte-tours (gauche)
        val maxRpmScale = ((redlineRpm / 1000f) + 1f).coerceIn(6f, 12f) * 1000f
        val rpmNorm = (rpm / maxRpmScale).coerceIn(0f, 1f)
        drawDial(
            canvas = canvas,
            cx = leftCx,
            cy = centerY,
            r = dialRadius,
            progress = rpmNorm,
            redFractionStart = (redlineRpm / maxRpmScale).coerceIn(0.65f, 0.95f),
            majorTicks = st.majorTicks,
            mainText = "${rpm.roundToInt()}",
            unitText = "TR/MIN · RAPPORT ${if (speedKmh < 1.5f) "N" else "${gearIndex + 1}"}",
            maxLabel = (maxRpmScale / 1000f).roundToInt(),
            st = st
        )

        // 2. Compteur de vitesse (droite)
        val maxSpeedScale = 260f
        val spdNorm = (speedKmh / maxSpeedScale).coerceIn(0f, 1f)
        drawDial(
            canvas = canvas,
            cx = rightCx,
            cy = centerY,
            r = dialRadius,
            progress = spdNorm,
            redFractionStart = 0.88f,
            majorTicks = 13,
            mainText = "${speedKmh.roundToInt()}",
            unitText = "KM/H",
            maxLabel = maxSpeedScale.toInt(),
            st = st
        )

        // 3. Bloc central : Force-G (si capteur présent), Vmax, Trajet
        val midX = w * 0.50f
        if (hasGForceSensor) {
            val gRadius = min(w * 0.085f, h * 0.17f)
            val gCy = h * 0.34f
            ringPaint.color = Color.parseColor(st.ringHex)
            ringPaint.strokeWidth = 3f
            canvas.drawCircle(midX, gCy, gRadius, ringPaint)
            if (!isLowRam) {
                canvas.drawCircle(midX, gCy, gRadius * 0.5f, ringPaint)
            }
            tickPaint.color = Color.argb(120, 148, 163, 184)
            tickPaint.strokeWidth = 2f
            canvas.drawLine(midX - gRadius, gCy, midX + gRadius, gCy, tickPaint)
            canvas.drawLine(midX, gCy - gRadius, midX, gCy + gRadius, tickPaint)

            val gx = (midX + (gLat.coerceIn(-1.5f, 1.5f) / 1.5f) * (gRadius * 0.85f))
            val gy = (gCy - (gLong.coerceIn(-1.5f, 1.5f) / 1.5f) * (gRadius * 0.85f))
            fillPaint.color = accentColor
            canvas.drawCircle(gx, gy, gRadius * 0.16f, fillPaint)

            subTextPaint.color = Color.parseColor("#CBD5E1")
            subTextPaint.textAlign = Paint.Align.CENTER
            subTextPaint.textSize = h * 0.030f
            canvas.drawText(
                String.format(Locale.US, "G LAT %.2f · LONG %.2f", gLat, gLong),
                midX,
                gCy + gRadius + h * 0.045f,
                subTextPaint
            )
        }

        val infoStartY = if (hasGForceSensor) h * 0.63f else h * 0.42f
        textPaint.color = Color.WHITE
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = h * 0.044f
        canvas.drawText("VMAX ${maxSpeedKmh.roundToInt()} km/h", midX, infoStartY, textPaint)

        subTextPaint.color = accentColor
        subTextPaint.textAlign = Paint.Align.CENTER
        subTextPaint.textSize = h * 0.036f
        canvas.drawText(
            String.format(Locale.US, "TRAJET %.2f km", tripKm),
            midX,
            infoStartY + h * 0.06f,
            subTextPaint
        )

        if (engineProfileName.isNotBlank()) {
            subTextPaint.color = Color.parseColor("#94A3B8")
            subTextPaint.textSize = h * 0.028f
            canvas.drawText(engineProfileName, midX, infoStartY + h * 0.11f, subTextPaint)
        }

        // 4. Bandeau OBD2 en direct (affiché uniquement si OBD2 connecté)
        if (obd.connected) {
            val stripY = h * 0.84f
            val ldr = obd.coolantTempC?.let { "$it°C" } ?: "—"
            val oil = obd.oilTempC?.let { "$it°C" } ?: "—"
            val volt = obd.batteryVoltageV?.let { String.format(Locale.US, "%.1fV", it) } ?: "—"
            val map = obd.mapKpa?.let { "${it} kPa" } ?: (obd.engineLoadPct?.let { "Charge $it%" } ?: "—")
            subTextPaint.color = Color.parseColor("#34D399")
            subTextPaint.textSize = h * 0.034f
            canvas.drawText(
                "OBD2 DIRECT · LDR $ldr · HUILE $oil · BATT $volt · PRESSION $map",
                midX,
                stripY,
                subTextPaint
            )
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
        st: CockpitThemes.GaugeStyle
    ) {
        val startAngle = 135f
        val sweepTotal = 270f
        ovalRect.set(cx - r, cy - r, cx + r, cy + r)

        // Fond & anneau
        ringPaint.color = Color.parseColor(st.ringHex)
        ringPaint.strokeWidth = r * 0.10f
        canvas.drawArc(ovalRect, startAngle, sweepTotal, false, ringPaint)

        // Zone rouge
        val redSweep = sweepTotal * (1f - redFractionStart)
        if (redSweep > 1f) {
            arcPaint.color = Color.parseColor(st.redlineHex)
            arcPaint.strokeWidth = r * 0.09f
            canvas.drawArc(ovalRect, startAngle + sweepTotal * redFractionStart, redSweep, false, arcPaint)
        }

        // Arc actif
        arcPaint.color = if (progress >= redFractionStart) Color.parseColor(st.redlineHex) else accentColor
        arcPaint.strokeWidth = r * 0.10f
        canvas.drawArc(ovalRect, startAngle, sweepTotal * progress.coerceIn(0f, 1f), false, arcPaint)

        if (!isLowRam && st.showInnerArc) {
            val ir = r * 0.78f
            ovalRect.set(cx - ir, cy - ir, cx + ir, cy + ir)
            ringPaint.strokeWidth = 2.5f
            ringPaint.color = Color.argb(110, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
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
            tickPaint.color = if (frac >= redFractionStart) Color.parseColor(st.redlineHex) else Color.parseColor("#CBD5E1")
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
                subTextPaint.color = Color.parseColor("#94A3B8")
                subTextPaint.textSize = r * 0.13f
                subTextPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(
                    "$lblVal",
                    (cx + cos(rad) * lblR).toFloat(),
                    (cy + sin(rad) * lblR).toFloat() + r * 0.05f,
                    subTextPaint
                )
            }
        }

        // Aiguille (masquée en mode très épuré si digitalEmphasis + lowRam)
        if (!st.digitalEmphasis || !isLowRam) {
            val needleDeg = startAngle + sweepTotal * progress.coerceIn(0f, 1f)
            val rad = needleDeg * PI / 180.0
            needlePaint.color = Color.parseColor(st.needleHex)
            needlePaint.strokeWidth = if (st.digitalEmphasis) r * 0.025f else r * 0.042f
            canvas.drawLine(
                cx,
                cy,
                (cx + cos(rad) * (r * 0.82f)).toFloat(),
                (cy + sin(rad) * (r * 0.82f)).toFloat(),
                needlePaint
            )
            fillPaint.color = accentColor
            canvas.drawCircle(cx, cy, r * 0.08f, fillPaint)
        }

        // Lecture numérique centrale
        textPaint.color = Color.WHITE
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = if (st.digitalEmphasis) r * 0.36f else r * 0.30f
        canvas.drawText(mainText, cx, cy + r * 0.44f, textPaint)

        subTextPaint.color = accentColor
        subTextPaint.textAlign = Paint.Align.CENTER
        subTextPaint.textSize = r * 0.12f
        canvas.drawText(unitText, cx, cy + r * 0.62f, subTextPaint)
    }
}

class GaugeClusterActivity : Activity(), SensorEventListener {

    companion object {
        private const val FRAME_INTERVAL_MS = 34L // <= 30 FPS max
    }

    private val prefs by lazy { getSharedPreferences("autoprodz_launcher", MODE_PRIVATE) }
    private val uiHandler = Handler(Looper.getMainLooper())
    private lateinit var gaugeView: GaugeClusterView
    private var sensorManager: SensorManager? = null
    private var accelSensor: Sensor? = null
    private var locationManager: LocationManager? = null
    private var lastLoc: Location? = null

    private var gpsSpeedKmh: Float = 0f
    private var maxSpeedKmh: Float = 0f
    private var tripKm: Float = 0f
    private var gLat: Float = 0f
    private var gLong: Float = 0f
    private var animActive = false

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            gpsSpeedKmh = if (location.hasSpeed()) (location.speed * 3.6f).coerceAtLeast(0f) else 0f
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

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(0x88000000.toInt())
        }
        val dp = { v: Int -> (v * resources.displayMetrics.density).roundToInt() }
        fun makeBtn(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label
            textSize = 11.5f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { onClick() }
        }

        bar.addView(makeBtn("🎨 Style (8)") { pickGaugeStyle() }, LinearLayout.LayoutParams(0, dp(42), 1f))
        bar.addView(makeBtn("🔊 Mode essai") { openEngineTestDialog() }, LinearLayout.LayoutParams(0, dp(42), 1f))
        bar.addView(makeBtn("🧭 Navigation GPS") { openDefaultNavigationApp() }, LinearLayout.LayoutParams(0, dp(42), 1f))
        bar.addView(makeBtn("↺ Trajet 0") {
            tripKm = 0f
            maxSpeedKmh = 0f
        }, LinearLayout.LayoutParams(0, dp(42), 0.8f))
        bar.addView(makeBtn("Fermer") { finish() }, LinearLayout.LayoutParams(0, dp(42), 0.7f))

        root.addView(gaugeView, FrameLayout.LayoutParams(-1, -1))
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
    }

    private fun applyThemeAndStyle() {
        val theme = CockpitThemes.byId(prefs.getString("car_theme_id", "suv_ice"))
        val colorId = prefs.getString("color_id", "theme")
        val dnMode = DayNightMode.values().find { it.id == prefs.getString("day_night_mode", "auto") } ?: DayNightMode.AUTO
        val isDay = CockpitThemes.resolveIsDay(dnMode, null)
        val accentHex = CockpitThemes.resolveAccentHex(theme, colorId, isDay)
        gaugeView.accentColor = Color.parseColor(accentHex)
        gaugeView.style = CockpitThemes.gaugeStyleById(prefs.getString("gauge_style_id", "sport_chrono"))
    }

    private fun updateViewData() {
        val engine = EngineSoundHolder.get(this)
        val obd = ObdTelemetryBus.latest
        val demoSpd = engine.liveDemoSpeedKmh

        val spd = when {
            demoSpd != null -> demoSpd
            obd.connected && obd.speedKmh != null -> obd.speedKmh.toFloat()
            else -> gpsSpeedKmh
        }
        if (spd > maxSpeedKmh) maxSpeedKmh = spd

        val profile = EngineSound.PROFILES[engine.profileIndex.coerceIn(0, EngineSound.PROFILES.size - 1)]
        val rpmVal = when {
            demoSpd != null || engine.running -> engine.liveRpm
            obd.connected && obd.rpm != null -> obd.rpm.toFloat()
            else -> profile.idleRpm.toFloat()
        }

        engine.update(spd.roundToInt(), if (obd.connected) obd.rpm else null, if (obd.connected) obd.throttlePct else null)

        gaugeView.speedKmh = spd
        gaugeView.rpm = rpmVal
        gaugeView.redlineRpm = profile.redlineRpm.coerceAtLeast(4000)
        gaugeView.gearIndex = engine.liveGear
        gaugeView.maxSpeedKmh = maxSpeedKmh
        gaugeView.tripKm = tripKm
        gaugeView.gLat = gLat
        gaugeView.gLong = gLong
        gaugeView.obd = obd
        gaugeView.engineProfileName = "${profile.name} · ${engine.drivingStyle.label}"
    }

    private fun pickGaugeStyle() {
        val curId = gaugeView.style.id
        val labels = CockpitThemes.GAUGE_STYLES.map { st ->
            (if (st.id == curId) "✓ " else "") + st.name
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Style de Jauges (8)")
            .setItems(labels) { _, which ->
                val chosen = CockpitThemes.GAUGE_STYLES[which]
                prefs.edit().putString("gauge_style_id", chosen.id).apply()
                gaugeView.style = chosen
                gaugeView.invalidate()
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun openEngineTestDialog() {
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
