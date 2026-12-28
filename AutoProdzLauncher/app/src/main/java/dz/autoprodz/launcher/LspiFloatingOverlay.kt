package dz.autoprodz.launcher

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlin.math.abs
import kotlin.math.roundToInt

enum class LspiOverlayMode {
    HIDDEN,
    PILL,
    SURVEILLANCE,
    RAW_MODE06
}

/**
 * Fenêtre flottante sombre haute lisibilité (3 états : Pilule / Surveillance LSPI / Diagnostic Mode $06 Brut)
 * superposable par-dessus le launcher, avec alerte sonore + TTS et export JSON/CSV.
 */
class LspiFloatingOverlay(
    private val context: Context,
    private val hostRoot: FrameLayout,
    private val speedProvider: () -> Int,
    private val onSpeakAlert: (String) -> Unit,
    private val onConnectRealObd: () -> Unit
) {
    private val d = context.resources.displayMetrics.density
    private val uiHandler = Handler(Looper.getMainLooper())
    private var mode: LspiOverlayMode = LspiOverlayMode.HIDDEN
    private var lastAlertPulseSeen = 0L
    private var toneGenerator: ToneGenerator? = null
    private var flashAnimator: ObjectAnimator? = null

    private var rootContainer: FrameLayout? = null
    private var pillCard: LinearLayout? = null
    private var expandedCard: LinearLayout? = null

    // Pill views
    private lateinit var pillDot: View
    private lateinit var pillTitle: TextView
    private lateinit var pillMetrics: TextView

    // Expanded header & tabs
    private lateinit var tvHeaderTitle: TextView
    private lateinit var tvStatusBanner: TextView
    private lateinit var btnTabMonitor: Button
    private lateinit var btnTabRaw: Button
    private lateinit var btnSimToggle: Button
    private lateinit var btnSimScenario: Button
    private lateinit var monitorBody: LinearLayout
    private lateinit var rawBody: LinearLayout

    // Surveillance gauges
    private lateinit var valSpeed: TextView
    private lateinit var barSpeed: ProgressBar
    private lateinit var valRpm: TextView
    private lateinit var barRpm: ProgressBar
    private lateinit var valLoad: TextView
    private lateinit var barLoad: ProgressBar
    private lateinit var valMap: TextView
    private lateinit var barMap: ProgressBar
    private lateinit var valIat: TextView
    private lateinit var barIat: ProgressBar
    private lateinit var tvFreezeSummary: TextView

    private val cylValTexts = mutableListOf<TextView>()
    private val cylSubTexts = mutableListOf<TextView>()
    private val cylBars = mutableListOf<ProgressBar>()

    // Raw Mode $06 views
    private lateinit var tvSafetyBlock: TextView
    private lateinit var rawTableContainer: LinearLayout
    private lateinit var freezeListContainer: LinearLayout

    private val listener: (LspiUiSnapshot) -> Unit = { snap ->
        uiHandler.post { render(snap) }
    }

    fun getMode(): LspiOverlayMode = mode

    fun open(initialMode: LspiOverlayMode = LspiOverlayMode.SURVEILLANCE) {
        ensureAttached()
        setMode(initialMode)
        LspiMonitorController.realObdMonitoringActive = true
        LspiMonitorController.addListener(listener)
    }

    fun close() {
        mode = LspiOverlayMode.HIDDEN
        LspiMonitorController.realObdMonitoringActive = false
        LspiMonitorController.stopSimulator()
        LspiMonitorController.removeListener(listener)
        stopFlash()
        rootContainer?.visibility = View.GONE
    }

    fun destroy() {
        close()
        try {
            toneGenerator?.release()
        } catch (_: Exception) {}
        toneGenerator = null
        rootContainer?.let { hostRoot.removeView(it) }
        rootContainer = null
    }

    fun toggleQuick() {
        when (mode) {
            LspiOverlayMode.HIDDEN -> open(LspiOverlayMode.SURVEILLANCE)
            LspiOverlayMode.PILL -> setMode(LspiOverlayMode.SURVEILLANCE)
            else -> setMode(LspiOverlayMode.PILL)
        }
    }

    private fun setMode(next: LspiOverlayMode) {
        mode = next
        val container = rootContainer ?: return
        container.visibility = if (next == LspiOverlayMode.HIDDEN) View.GONE else View.VISIBLE
        pillCard?.visibility = if (next == LspiOverlayMode.PILL) View.VISIBLE else View.GONE
        expandedCard?.visibility = if (next == LspiOverlayMode.SURVEILLANCE || next == LspiOverlayMode.RAW_MODE06) View.VISIBLE else View.GONE

        if (next == LspiOverlayMode.SURVEILLANCE) {
            monitorBody.visibility = View.VISIBLE
            rawBody.visibility = View.GONE
            styleTabButton(btnTabMonitor, true)
            styleTabButton(btnTabRaw, false)
        } else if (next == LspiOverlayMode.RAW_MODE06) {
            monitorBody.visibility = View.GONE
            rawBody.visibility = View.VISIBLE
            styleTabButton(btnTabMonitor, false)
            styleTabButton(btnTabRaw, true)
        }
        render(LspiMonitorController.latestSnapshot)
    }

    private fun ensureAttached() {
        if (rootContainer != null) return

        val container = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.TOP or Gravity.END
                topMargin = (54 * d).roundToInt()
                marginEnd = (16 * d).roundToInt()
            }
            elevation = 18 * d
        }

        val pill = buildPillCard()
        val expanded = buildExpandedCard()
        expanded.visibility = View.GONE

        container.addView(pill)
        container.addView(expanded)
        attachDragBehaviour(pill, container) { setMode(LspiOverlayMode.SURVEILLANCE) }

        hostRoot.addView(container)
        rootContainer = container
        pillCard = pill
        expandedCard = expanded
    }

    private fun buildPillCard(): LinearLayout {
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * d).roundToInt(), (8 * d).roundToInt(), (12 * d).roundToInt(), (8 * d).roundToInt())
            background = roundRect("#E60B1220", "#38BDF8", 22f, 1.5f)
        }
        pillDot = View(context).apply {
            layoutParams = LinearLayout.LayoutParams((12 * d).roundToInt(), (12 * d).roundToInt()).apply {
                marginEnd = (8 * d).roundToInt()
            }
            background = circleDrawable("#10B981")
        }
        val textCol = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        pillTitle = TextView(context).apply {
            text = context.getString(R.string.lspi_badge)
            setTextColor(Color.WHITE)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
        }
        pillMetrics = TextView(context).apply {
            text = "0 rpm · 0%"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 10f
            typeface = Typeface.MONOSPACE
        }
        textCol.addView(pillTitle)
        textCol.addView(pillMetrics)
        card.addView(pillDot)
        card.addView(textCol)
        return card
    }

    private fun buildExpandedCard(): LinearLayout {
        val widthPx = (hostRoot.width.takeIf { it > 0 }?.let { (it * 0.72f).roundToInt() } ?: (560 * d).roundToInt())
            .coerceIn((420 * d).roundToInt(), (680 * d).roundToInt())
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(widthPx, FrameLayout.LayoutParams.WRAP_CONTENT)
            setPadding((14 * d).roundToInt(), (12 * d).roundToInt(), (14 * d).roundToInt(), (12 * d).roundToInt())
            background = roundRect("#F4070B13", "#22D3EE", 16f, 1.6f)
        }

        // Top Bar
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tvHeaderTitle = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            text = context.getString(R.string.lspi_title)
            setTextColor(Color.WHITE)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
        }
        val btnMinimize = compactBtn("—") { setMode(LspiOverlayMode.PILL) }
        val btnClose = compactBtn("✕") { close() }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = (6 * d).roundToInt()
        }
        topRow.addView(tvHeaderTitle)
        topRow.addView(btnMinimize)
        topRow.addView(btnClose)
        card.addView(topRow)

        // Risk Banner
        tvStatusBanner = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (8 * d).roundToInt()
                bottomMargin = (8 * d).roundToInt()
            }
            setPadding((10 * d).roundToInt(), (7 * d).roundToInt(), (10 * d).roundToInt(), (7 * d).roundToInt())
            text = context.getString(R.string.lspi_state_normal)
            setTextColor(Color.parseColor("#A7F3D0"))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            background = roundRect("#1D064E3B", "#10B981", 10f, 1.2f)
        }
        card.addView(tvStatusBanner)

        // Tab & Simulator Toolbar
        val toolRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * d).roundToInt() }
        }
        btnTabMonitor = tabBtn(context.getString(R.string.lspi_tab_monitor)) { setMode(LspiOverlayMode.SURVEILLANCE) }
        btnTabRaw = tabBtn(context.getString(R.string.lspi_tab_raw)) { setMode(LspiOverlayMode.RAW_MODE06) }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = (6 * d).roundToInt()
        }
        btnSimToggle = tabBtn(context.getString(R.string.lspi_sim_off)) {
            if (LspiMonitorController.isSimulatorRunning()) {
                LspiMonitorController.stopSimulator()
            } else {
                LspiMonitorController.startSimulator()
            }
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = (6 * d).roundToInt()
        }
        btnSimScenario = tabBtn("Scénario") {
            val values = LspiSimScenario.values()
            val curIdx = values.indexOf(LspiMonitorController.latestSnapshot.simScenario)
            val next = values[(curIdx + 1) % values.size]
            LspiMonitorController.setSimScenario(next)
            Toast.makeText(context, next.label, Toast.LENGTH_SHORT).show()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = (6 * d).roundToInt()
        }
        toolRow.addView(btnTabMonitor)
        toolRow.addView(btnTabRaw)
        toolRow.addView(btnSimToggle)
        toolRow.addView(btnSimScenario)
        card.addView(toolRow)

        // Scrollable Body
        val scroll = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (290 * d).roundToInt()
            )
        }
        val bodyWrapper = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        monitorBody = buildMonitorBody()
        rawBody = buildRawBody()
        rawBody.visibility = View.GONE
        bodyWrapper.addView(monitorBody)
        bodyWrapper.addView(rawBody)
        scroll.addView(bodyWrapper)
        card.addView(scroll)

        // Footer bar
        val footer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (8 * d).roundToInt() }
        }
        tvFreezeSummary = TextView(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            text = context.getString(R.string.lspi_freeze_count, 0)
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11f
        }
        val btnConnectObd = tabBtn("ELM327 BT/Wi-Fi") { onConnectRealObd() }
        footer.addView(tvFreezeSummary)
        footer.addView(btnConnectObd)
        card.addView(footer)

        return card
    }

    private fun buildMonitorBody(): LinearLayout {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        // 2x2 Gauge Grid
        val row1 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (6 * d).roundToInt() }
        }
        val row2 = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (8 * d).roundToInt() }
        }

        val (cSpeed, tSpeed, pSpeed) = gaugeCell("Vitesse (Bus/GPS)", 240)
        val (cRpm, tRpm, pRpm) = gaugeCell("Régime (010C1)", 7000)
        val (cLoad, tLoad, pLoad) = gaugeCell("Charge (01041)", 100)
        val (cMap, tMap, pMap) = gaugeCell("MAP (010B1)", 255)
        val (cIat, tIat, pIat) = gaugeCell("IAT (010F1)", 100)
        valSpeed = tSpeed; barSpeed = pSpeed
        valRpm = tRpm; barRpm = pRpm
        valLoad = tLoad; barLoad = pLoad
        valMap = tMap; barMap = pMap
        valIat = tIat; barIat = pIat

        (cSpeed.layoutParams as LinearLayout.LayoutParams).marginEnd = (6 * d).roundToInt()
        (cRpm.layoutParams as LinearLayout.LayoutParams).marginEnd = (6 * d).roundToInt()
        (cMap.layoutParams as LinearLayout.LayoutParams).marginEnd = (6 * d).roundToInt()
        row1.addView(cSpeed)
        row1.addView(cRpm)
        row1.addView(cLoad)
        row2.addView(cMap)
        row2.addView(cIat)
        box.addView(row1)
        box.addView(row2)

        // 4 Cylinders Mode $06 section
        val cylTitle = TextView(context).apply {
            text = "Compteurs Ratés d'Allumage Mode \u002406 (MID \u0024A2–\u0024A5)"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, (2 * d).roundToInt(), 0, (6 * d).roundToInt())
        }
        box.addView(cylTitle)

        cylValTexts.clear()
        cylSubTexts.clear()
        cylBars.clear()

        val cylGrid = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for (i in 1..4) {
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i < 4) marginEnd = (6 * d).roundToInt()
                }
                setPadding((8 * d).roundToInt(), (8 * d).roundToInt(), (8 * d).roundToInt(), (8 * d).roundToInt())
                background = roundRect("#0F172A", "#1E293B", 10f, 1f)
            }
            val lbl = TextView(context).apply {
                text = "Cyl $i ($" + "A${1 + i})"
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
            }
            val vTxt = TextView(context).apply {
                text = "0"
                setTextColor(Color.WHITE)
                textSize = 16f
                typeface = Typeface.MONOSPACE
                setTypeface(typeface, Typeface.BOLD)
            }
            val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 20
                progress = 0
                layoutParams = LinearLayout.LayoutParams(-1, (6 * d).roundToInt()).apply {
                    topMargin = (4 * d).roundToInt()
                    bottomMargin = (4 * d).roundToInt()
                }
            }
            val sub = TextView(context).apply {
                text = "10c: 0 · Max —"
                setTextColor(Color.parseColor("#64748B"))
                textSize = 9.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            cell.addView(lbl)
            cell.addView(vTxt)
            cell.addView(bar)
            cell.addView(sub)
            cylGrid.addView(cell)

            cylValTexts.add(vTxt)
            cylBars.add(bar)
            cylSubTexts.add(sub)
        }
        box.addView(cylGrid)
        return box
    }

    private fun buildRawBody(): LinearLayout {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

        tvSafetyBlock = TextView(context).apply {
            visibility = View.GONE
            setPadding((10 * d).roundToInt(), (10 * d).roundToInt(), (10 * d).roundToInt(), (10 * d).roundToInt())
            setTextColor(Color.parseColor("#FDE68A"))
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            background = roundRect("#3378350F", "#F59E0B", 10f, 1.2f)
        }
        box.addView(tvSafetyBlock)

        val exportRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = (6 * d).roundToInt() }
        }
        val btnJson = tabBtn(context.getString(R.string.lspi_export_json)) { exportAndShare("json") }
        val btnCsv = tabBtn(context.getString(R.string.lspi_export_csv)) { exportAndShare("csv") }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = (6 * d).roundToInt()
        }
        exportRow.addView(btnJson)
        exportRow.addView(btnCsv)
        box.addView(exportRow)

        rawTableContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        freezeListContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        box.addView(rawTableContainer)
        box.addView(freezeListContainer)
        return box
    }

    private fun gaugeCell(label: String, maxVal: Int): Triple<LinearLayout, TextView, ProgressBar> {
        val cell = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setPadding((10 * d).roundToInt(), (8 * d).roundToInt(), (10 * d).roundToInt(), (8 * d).roundToInt())
            background = roundRect("#0F172A", "#1E293B", 10f, 1f)
        }
        val lbl = TextView(context).apply {
            text = label
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 10f
        }
        val valTv = TextView(context).apply {
            text = "—"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
        }
        val pb = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = maxVal
            progress = 0
            layoutParams = LinearLayout.LayoutParams(-1, (6 * d).roundToInt()).apply {
                topMargin = (4 * d).roundToInt()
            }
        }
        cell.addView(lbl)
        cell.addView(valTv)
        cell.addView(pb)
        return Triple(cell, valTv, pb)
    }

    private fun render(snap: LspiUiSnapshot) {
        if (mode == LspiOverlayMode.HIDDEN || rootContainer == null) return

        val isNativeOnly = snap.nativeModeActive && !snap.connected && !snap.simulatorActive

        // Pill updates
        pillMetrics.text = if (isNativeOnly) {
            val rpmLabel = if (snap.rpm > 0) "${snap.rpm} rpm" else "— rpm"
            val loadLabel = if (snap.loadAvailable) "${snap.loadPct}%" else "Charge: OBD2"
            "${snap.speedKmh} km/h · $rpmLabel · $loadLabel"
        } else {
            "${snap.speedKmh} km/h · ${snap.rpm} rpm · ${snap.loadPct}%"
        }
        val dotColor = when {
            isNativeOnly -> "#38BDF8"
            snap.riskState == LspiRiskState.NORMAL -> "#10B981"
            snap.riskState == LspiRiskState.WARNING_CRITICAL_ZONE -> "#F59E0B"
            else -> "#EF4444"
        }
        pillDot.background = circleDrawable(dotColor)

        if (!isNativeOnly && snap.riskState == LspiRiskState.ALERT_LSPI_EVENT) {
            startFlash(pillDot)
            if (snap.alertPulseTimestampMs > lastAlertPulseSeen) {
                lastAlertPulseSeen = snap.alertPulseTimestampMs
                triggerAudioAndTtsAlert(snap)
            }
        } else {
            stopFlash()
        }

        // Banner updates
        when {
            isNativeOnly -> {
                val loadInfo = if (snap.loadAvailable) "Charge ${snap.loadPct}%" else "Charge/MAP/Mode \$06 → OBD2 requis"
                tvStatusBanner.text = "Bus natif / GPS · ${snap.speedKmh} km/h · $loadInfo"
                tvStatusBanner.setTextColor(Color.parseColor("#BAE6FD"))
                tvStatusBanner.background = roundRect("#260C4A6E", "#38BDF8", 10f, 1.2f)
                expandedCard?.background = roundRect("#F4070B13", "#38BDF8", 16f, 1.5f)
            }
            snap.riskState == LspiRiskState.NORMAL -> {
                tvStatusBanner.text = context.getString(R.string.lspi_state_normal)
                tvStatusBanner.setTextColor(Color.parseColor("#A7F3D0"))
                tvStatusBanner.background = roundRect("#1D064E3B", "#10B981", 10f, 1.2f)
                expandedCard?.background = roundRect("#F4070B13", "#22D3EE", 16f, 1.5f)
            }
            snap.riskState == LspiRiskState.WARNING_CRITICAL_ZONE -> {
                val extra = if (snap.heatAggravated) " · IAT ${snap.iatC}°C !" else ""
                tvStatusBanner.text = context.getString(R.string.lspi_state_warning) + extra
                tvStatusBanner.setTextColor(Color.parseColor("#FDE68A"))
                tvStatusBanner.background = roundRect("#3B78350F", "#F59E0B", 10f, 1.5f)
                expandedCard?.background = roundRect("#F4070B13", "#F59E0B", 16f, 1.8f)
            }
            else -> {
                tvStatusBanner.text = context.getString(R.string.lspi_state_alert)
                tvStatusBanner.setTextColor(Color.WHITE)
                tvStatusBanner.background = roundRect("#557F1D1D", "#EF4444", 10f, 1.8f)
                expandedCard?.background = roundRect("#F4070B13", "#EF4444", 16f, 2.2f)
            }
        }

        btnSimToggle.text = if (snap.simulatorActive) context.getString(R.string.lspi_sim_on) else context.getString(R.string.lspi_sim_off)
        btnSimToggle.setTextColor(if (snap.simulatorActive) Color.parseColor("#10B981") else Color.WHITE)
        btnSimScenario.visibility = if (snap.simulatorActive) View.VISIBLE else View.GONE
        btnSimScenario.text = snap.simScenario.label.substringBefore(" (")

        // Gauges
        valSpeed.text = "${snap.speedKmh} km/h"
        valSpeed.setTextColor(if (snap.speedKmh >= 120) Color.parseColor("#F59E0B") else Color.WHITE)
        barSpeed.progress = snap.speedKmh.coerceIn(0, 240)

        if (isNativeOnly && snap.rpm <= 0) {
            valRpm.text = "— (OBD2)"
            valRpm.setTextColor(Color.parseColor("#94A3B8"))
            barRpm.progress = 0
        } else {
            valRpm.text = "${snap.rpm} tr/min"
            valRpm.setTextColor(if (snap.rpm in 1500..2500 && snap.loadAvailable && snap.loadPct > 75) Color.parseColor("#F59E0B") else Color.WHITE)
            barRpm.progress = snap.rpm.coerceIn(0, 7000)
        }

        if (snap.loadAvailable || snap.connected || snap.simulatorActive) {
            valLoad.text = "${snap.loadPct} %"
            valLoad.setTextColor(if (snap.loadPct > 75) Color.parseColor("#F59E0B") else Color.WHITE)
            barLoad.progress = snap.loadPct.coerceIn(0, 100)
        } else {
            valLoad.text = "— (OBD2)"
            valLoad.setTextColor(Color.parseColor("#94A3B8"))
            barLoad.progress = 0
        }

        if (isNativeOnly) {
            valMap.text = "— (OBD2)"
            valMap.setTextColor(Color.parseColor("#94A3B8"))
            barMap.progress = 0
            valIat.text = "— (OBD2)"
            valIat.setTextColor(Color.parseColor("#94A3B8"))
            barIat.progress = 0
        } else {
            valMap.text = "${snap.mapKpa} kPa"
            valMap.setTextColor(if (snap.mapKpa > 165) Color.parseColor("#F59E0B") else Color.WHITE)
            barMap.progress = snap.mapKpa.coerceIn(0, 255)

            valIat.text = "${snap.iatC} °C"
            valIat.setTextColor(if (snap.iatC > 45) Color.parseColor("#FB7185") else Color.WHITE)
            barIat.progress = (snap.iatC + 20).coerceIn(0, 100)
        }

        // Cylinders
        snap.cylinders.forEachIndexed { idx, c ->
            if (idx < cylValTexts.size) {
                val deltaStr = if (c.lastDelta > 0) " (+${c.lastDelta})" else ""
                cylValTexts[idx].text = "${c.currentCycleCount}$deltaStr"
                cylValTexts[idx].setTextColor(
                    when {
                        c.lastDelta > 0 -> Color.parseColor("#EF4444")
                        c.currentCycleCount > 0 -> Color.parseColor("#F59E0B")
                        else -> Color.parseColor("#10B981")
                    }
                )
                cylBars[idx].max = c.maxThreshold.coerceIn(10, 100)
                cylBars[idx].progress = c.currentCycleCount.coerceAtMost(cylBars[idx].max)
                cylSubTexts[idx].text = "10c:${c.tenCycleCount} · Max:${c.maxThreshold}"
            }
        }

        tvFreezeSummary.text = context.getString(R.string.lspi_freeze_count, snap.freezeFrames.size)

        // Raw Mode $06 Table (with driving speed safety lock!)
        if (mode == LspiOverlayMode.RAW_MODE06) {
            val spd = speedProvider()
            if (spd >= SpeedSafetyGuard.MOVING_THRESHOLD_KMH) {
                tvSafetyBlock.visibility = View.VISIBLE
                tvSafetyBlock.text = context.getString(R.string.driving_lock_banner, spd)
                rawTableContainer.visibility = View.GONE
            } else {
                tvSafetyBlock.visibility = View.GONE
                rawTableContainer.visibility = View.VISIBLE
                renderRawTable(snap)
            }
        }
    }

    private fun renderRawTable(snap: LspiUiSnapshot) {
        rawTableContainer.removeAllViews()
        val hdr = TextView(context).apply {
            text = "CAN ID · MID · TID · VAL / MIN / MAX · TRAME"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setPadding(0, (4 * d).roundToInt(), 0, (4 * d).roundToInt())
        }
        rawTableContainer.addView(hdr)

        if (snap.rawMode06Records.isEmpty()) {
            rawTableContainer.addView(TextView(context).apply {
                text = "Aucune trame Mode $06 reçue. Activez le simulateur ELM327 ou connectez un adaptateur CAN."
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 11f
            })
        } else {
            snap.rawMode06Records.take(16).forEach { r ->
                rawTableContainer.addView(TextView(context).apply {
                    text = "${r.canId} · \u0024${r.midHex} (Cyl ${r.cylinderIndex}) · \u0024${r.tidHex} · Val=${r.value} [${r.min}..${r.max}]\n  ${r.rawFrame}"
                    setTextColor(if (r.value > 0) Color.parseColor("#FDE68A") else Color.parseColor("#CBD5E1"))
                    textSize = 10f
                    typeface = Typeface.MONOSPACE
                    setPadding(0, (3 * d).roundToInt(), 0, (3 * d).roundToInt())
                })
            }
        }

        freezeListContainer.removeAllViews()
        if (snap.freezeFrames.isNotEmpty()) {
            freezeListContainer.addView(TextView(context).apply {
                text = "\nInstantanés LSPI (Freeze Frames) :"
                setTextColor(Color.parseColor("#FB7185"))
                textSize = 10.5f
                typeface = Typeface.DEFAULT_BOLD
            })
            snap.freezeFrames.take(5).forEach { ff ->
                freezeListContainer.addView(TextView(context).apply {
                    text = "${ff.id} [${ff.timestampIso}] ${ff.triggerSummary} @ ${ff.rpm}rpm · ${ff.loadPct}% · ${ff.mapKpa}kPa · ${ff.iatC}°C"
                    setTextColor(Color.parseColor("#FCA5A5"))
                    textSize = 10f
                    typeface = Typeface.MONOSPACE
                })
            }
        }
    }

    private fun exportAndShare(ext: String) {
        val snap = LspiMonitorController.latestSnapshot
        val content = if (ext == "json") {
            LspiReportExporter.buildJsonReport(snap)
        } else {
            LspiReportExporter.buildCsvReport(snap)
        }
        try {
            val file = LspiReportExporter.writeReportFile(context, ext, content)
            val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = if (ext == "json") "application/json" else "text/csv"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Exporter rapport LSPI ($ext)").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(context, "Rapport enregistré (${e.message})", Toast.LENGTH_SHORT).show()
        }
    }

    private fun triggerAudioAndTtsAlert(snap: LspiUiSnapshot) {
        try {
            if (toneGenerator == null) {
                toneGenerator = ToneGenerator(AudioManager.STREAM_ALARM, 90)
            }
            toneGenerator?.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 350)
        } catch (_: Exception) {}

        val latestFf = snap.freezeFrames.firstOrNull()
        val msg = if (latestFf != null) {
            "Alerte L S P I sur ${latestFf.triggerSummary}. Rétrogradez et réduisez la charge."
        } else {
            "Alerte cliquetis L S P I détectée. Rétrogradez immédiatement."
        }
        onSpeakAlert(msg)
    }

    private fun startFlash(v: View) {
        if (flashAnimator?.isRunning == true) return
        flashAnimator = ObjectAnimator.ofFloat(v, View.ALPHA, 1f, 0.25f).apply {
            duration = 320L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun stopFlash() {
        flashAnimator?.cancel()
        flashAnimator = null
        if (::pillDot.isInitialized) pillDot.alpha = 1f
    }

    private fun attachDragBehaviour(handle: View, target: FrameLayout, onTap: () -> Unit) {
        var downX = 0f
        var downY = 0f
        var startLeft = 0
        var startTop = 0
        var moved = false
        handle.setOnTouchListener { _, ev ->
            val lp = target.layoutParams as FrameLayout.LayoutParams
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    if (lp.gravity != (Gravity.TOP or Gravity.START)) {
                        lp.gravity = Gravity.TOP or Gravity.START
                        lp.leftMargin = target.left
                        lp.topMargin = target.top
                        lp.marginEnd = 0
                        target.layoutParams = lp
                    }
                    startLeft = lp.leftMargin
                    startTop = lp.topMargin
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (ev.rawX - downX).roundToInt()
                    val dy = (ev.rawY - downY).roundToInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    val maxX = (hostRoot.width - target.width).coerceAtLeast(0)
                    val maxY = (hostRoot.height - target.height).coerceAtLeast(0)
                    lp.leftMargin = (startLeft + dx).coerceIn(0, maxX)
                    lp.topMargin = (startTop + dy).coerceIn(0, maxY)
                    target.layoutParams = lp
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onTap()
                    true
                }
                else -> false
            }
        }
    }

    private fun compactBtn(label: String, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setPadding((10 * d).roundToInt(), 0, (10 * d).roundToInt(), 0)
            background = roundRect("#162133", "#334155", 8f, 1f)
            layoutParams = LinearLayout.LayoutParams((34 * d).roundToInt(), (30 * d).roundToInt())
            setOnClickListener { onClick() }
        }

    private fun tabBtn(label: String, onClick: () -> Unit): Button =
        Button(context).apply {
            text = label
            textSize = 10.5f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setPadding((10 * d).roundToInt(), 0, (10 * d).roundToInt(), 0)
            background = roundRect("#162133", "#334155", 8f, 1f)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (32 * d).roundToInt())
            setOnClickListener { onClick() }
        }

    private fun styleTabButton(btn: Button, selected: Boolean) {
        btn.background = if (selected) roundRect("#164E63", "#22D3EE", 8f, 1.3f) else roundRect("#162133", "#334155", 8f, 1f)
        btn.setTextColor(if (selected) Color.parseColor("#67E8F9") else Color.WHITE)
    }

    private fun roundRect(fillHex: String, strokeHex: String, radiusDp: Float, strokeDp: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * d
            setColor(Color.parseColor(fillHex))
            setStroke((strokeDp * d).roundToInt().coerceAtLeast(1), Color.parseColor(strokeHex))
        }

    private fun circleDrawable(fillHex: String): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(fillHex))
            setStroke((1.5f * d).roundToInt().coerceAtLeast(1), Color.WHITE)
        }
}
