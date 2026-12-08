package dz.autoprodz.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.audiofx.AudioEffect
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import kotlin.math.roundToInt

data class EqPreset(
    val id: String,
    val label: String,
    /** 5 normalized bands in -1.0f..+1.0f interpolated smoothly to hardware band count */
    val curve: FloatArray,
    val bassPct: Int,
    val virtPct: Int,
    val loudPct: Int
)

object AudioEqualizer {

    private const val PREFS = "autoprodz_launcher"
    private const val K_ON = "eq_enabled"
    private const val K_PRESET = "eq_preset"
    private const val K_BANDS = "eq_bands_norm"
    private const val K_BASS = "eq_bass"
    private const val K_VIRT = "eq_virt"
    private const val K_LOUD = "eq_loud"

    val PRESETS = listOf(
        EqPreset("flat", "Plat (Référence)", floatArrayOf(0.0f, 0.0f, 0.0f, 0.0f, 0.0f), 0, 0, 0),
        EqPreset("dz_rai", "Basses DZ / Raï", floatArrayOf(0.70f, 0.45f, 0.10f, 0.35f, 0.55f), 65, 35, 30),
        EqPreset("deep_bass", "Deep Bass / Sub", floatArrayOf(0.95f, 0.70f, 0.05f, 0.15f, 0.30f), 90, 20, 35),
        EqPreset("voice", "Voix / Coran", floatArrayOf(-0.20f, 0.15f, 0.60f, 0.45f, 0.10f), 10, 15, 25),
        EqPreset("pop", "Pop / Électro", floatArrayOf(0.35f, 0.20f, -0.10f, 0.35f, 0.60f), 45, 45, 25),
        EqPreset("rock", "Rock / Live", floatArrayOf(0.55f, 0.25f, -0.15f, 0.45f, 0.65f), 50, 40, 25),
        EqPreset("hiphop", "Hip-Hop / Rap", floatArrayOf(0.85f, 0.55f, -0.10f, 0.25f, 0.45f), 80, 30, 30),
        EqPreset("manual", "Manuel", floatArrayOf(0.0f, 0.0f, 0.0f, 0.0f, 0.0f), 40, 25, 20)
    )

    private var eq: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudness: LoudnessEnhancer? = null
    private var attachedSessionId: Int = -1
    var hardwareSupported: Boolean = false
        private set
    var statusMessage: String = "Initialisation DSP..."
        private set

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(K_ON, false)
    fun setEnabled(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean(K_ON, on).apply()

    fun getPresetId(ctx: Context): String = prefs(ctx).getString(K_PRESET, "dz_rai") ?: "dz_rai"
    fun setPresetId(ctx: Context, id: String) = prefs(ctx).edit().putString(K_PRESET, id).apply()

    fun getBassPct(ctx: Context): Int = prefs(ctx).getInt(K_BASS, 55).coerceIn(0, 100)
    fun setBassPct(ctx: Context, pct: Int) = prefs(ctx).edit().putInt(K_BASS, pct.coerceIn(0, 100)).apply()

    fun getVirtPct(ctx: Context): Int = prefs(ctx).getInt(K_VIRT, 30).coerceIn(0, 100)
    fun setVirtPct(ctx: Context, pct: Int) = prefs(ctx).edit().putInt(K_VIRT, pct.coerceIn(0, 100)).apply()

    fun getLoudPct(ctx: Context): Int = prefs(ctx).getInt(K_LOUD, 25).coerceIn(0, 100)
    fun setLoudPct(ctx: Context, pct: Int) = prefs(ctx).edit().putInt(K_LOUD, pct.coerceIn(0, 100)).apply()

    fun getSavedBands(ctx: Context, bandCount: Int): FloatArray {
        val raw = prefs(ctx).getString(K_BANDS, null)
        if (!raw.isNullOrBlank()) {
            val parsed = raw.split(',').mapNotNull { it.trim().toFloatOrNull() }
            if (parsed.size == bandCount) {
                return FloatArray(bandCount) { i -> parsed[i].coerceIn(-1f, 1f) }
            }
        }
        val preset = PRESETS.find { it.id == getPresetId(ctx) } ?: PRESETS[1]
        return resampleCurve(preset.curve, bandCount)
    }

    fun saveBands(ctx: Context, bands: FloatArray) {
        val csv = bands.joinToString(",") { String.format(Locale.US, "%.3f", it.coerceIn(-1f, 1f)) }
        prefs(ctx).edit().putString(K_BANDS, csv).apply()
    }

    private fun resampleCurve(src: FloatArray, targetCount: Int): FloatArray {
        if (targetCount <= 0) return FloatArray(0)
        if (src.size == targetCount) return src.copyOf()
        if (targetCount == 1) return floatArrayOf(src[src.size / 2])
        return FloatArray(targetCount) { i ->
            val pos = (i.toFloat() / (targetCount - 1)) * (src.size - 1)
            val lo = pos.toInt().coerceIn(0, src.size - 1)
            val hi = (lo + 1).coerceIn(0, src.size - 1)
            val frac = pos - lo
            (src[lo] * (1f - frac) + src[hi] * frac).coerceIn(-1f, 1f)
        }
    }

    @Synchronized
    fun ensureAttached(sessionIdOverride: Int? = null): Boolean {
        val targetSession = sessionIdOverride ?: AlgerianRadioEngine.currentAudioSessionId() ?: 0
        if (eq != null && attachedSessionId == targetSession) {
            return true
        }
        val candidates = listOf(0, targetSession).distinct()
        for (sid in candidates) {
            release()
            try {
                val createdEq = Equalizer(100, sid)
                eq = createdEq
                attachedSessionId = sid
                hardwareSupported = true
                statusMessage = if (sid == 0) {
                    "DSP Global Android (${createdEq.numberOfBands} bandes)"
                } else {
                    "DSP Radio DZ (${createdEq.numberOfBands} bandes)"
                }
                try { bassBoost = BassBoost(100, sid) } catch (_: Exception) {}
                try { virtualizer = Virtualizer(100, sid) } catch (_: Exception) {}
                try { loudness = LoudnessEnhancer(sid) } catch (_: Exception) {}
                return true
            } catch (_: Exception) {
                release()
            }
        }
        hardwareSupported = false
        statusMessage = "DSP système géré par l'autoradio — utilisez le bouton DSP Poste"
        return false
    }

    @Synchronized
    fun applySaved(ctx: Context, sessionIdOverride: Int? = null) {
        val enabled = isEnabled(ctx)
        if (!ensureAttached(sessionIdOverride)) return
        val e = eq ?: return

        try {
            val count = e.numberOfBands.toInt().coerceAtLeast(0)
            val range = e.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()
            val bands = getSavedBands(ctx, count)
            for (b in 0 until count) {
                val norm = bands[b].coerceIn(-1f, 1f)
                val targetMb = if (norm >= 0f) {
                    (norm * maxMb).roundToInt()
                } else {
                    (-norm * minMb).roundToInt()
                }.coerceIn(minMb, maxMb)
                e.setBandLevel(b.toShort(), targetMb.toShort())
            }
            e.enabled = enabled
        } catch (_: Exception) {}

        try {
            bassBoost?.let { bb ->
                if (bb.strengthSupported) {
                    bb.setStrength((getBassPct(ctx) * 10).coerceIn(0, 1000).toShort())
                }
                bb.enabled = enabled && getBassPct(ctx) > 0
            }
        } catch (_: Exception) {}

        try {
            virtualizer?.let { vz ->
                if (vz.strengthSupported) {
                    vz.setStrength((getVirtPct(ctx) * 10).coerceIn(0, 1000).toShort())
                }
                vz.enabled = enabled && getVirtPct(ctx) > 0
            }
        } catch (_: Exception) {}

        try {
            loudness?.let { le ->
                val gainMb = (getLoudPct(ctx) * 10).coerceIn(0, 1000) // max +10 dB sans saturation
                le.setTargetGain(gainMb)
                le.enabled = enabled && gainMb > 0
            }
        } catch (_: Exception) {}
    }

    fun applyPreset(ctx: Context, preset: EqPreset) {
        setPresetId(ctx, preset.id)
        setEnabled(ctx, true)
        val count = bandCountOrDefault()
        val resampled = resampleCurve(preset.curve, count)
        saveBands(ctx, resampled)
        setBassPct(ctx, preset.bassPct)
        setVirtPct(ctx, preset.virtPct)
        setLoudPct(ctx, preset.loudPct)
        applySaved(ctx)
    }

    fun bandCountOrDefault(): Int {
        return try {
            eq?.numberOfBands?.toInt()?.coerceIn(3, 10) ?: 5
        } catch (_: Exception) {
            5
        }
    }

    fun bandLabels(): List<String> {
        val e = eq
        if (e != null) {
            try {
                val n = e.numberOfBands.toInt()
                return (0 until n).map { idx ->
                    val hz = e.getCenterFreq(idx.toShort()) / 1000
                    if (hz >= 1000) {
                        val khz = hz / 1000f
                        if (khz % 1f == 0f) "${khz.toInt()} kHz" else String.format(Locale.US, "%.1f kHz", khz)
                    } else {
                        "$hz Hz"
                    }
                }
            } catch (_: Exception) {}
        }
        return listOf("60 Hz", "230 Hz", "910 Hz", "3.6 kHz", "14 kHz")
    }

    fun maxDbText(): Float {
        return try {
            val range = eq?.bandLevelRange
            if (range != null && range.size >= 2) (range[1] / 100f) else 15f
        } catch (_: Exception) {
            15f
        }
    }

    @Synchronized
    fun release() {
        try { eq?.release() } catch (_: Exception) {}
        try { bassBoost?.release() } catch (_: Exception) {}
        try { virtualizer?.release() } catch (_: Exception) {}
        try { loudness?.release() } catch (_: Exception) {}
        eq = null
        bassBoost = null
        virtualizer = null
        loudness = null
        attachedSessionId = -1
    }
}

object AudioEqualizerDialog {

    fun show(a: Activity, accentHex: String) {
        AudioEqualizer.applySaved(a)
        val d = a.resources.displayMetrics.density
        val pad = (14 * d).roundToInt()
        val accent = try { Color.parseColor(accentHex) } catch (_: Exception) { Color.CYAN }

        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B111E"))
            setPadding(pad, (10 * d).roundToInt(), pad, (10 * d).roundToInt())
        }

        val tvStatus = TextView(a).apply {
            text = AudioEqualizer.statusMessage
            setTextColor(if (AudioEqualizer.hardwareSupported) Color.parseColor("#34D399") else Color.parseColor("#F59E0B"))
            textSize = 11.5f
            setPadding(0, 0, 0, (6 * d).roundToInt())
        }
        root.addView(tvStatus)

        val switchOn = Switch(a).apply {
            text = "Activer Égaliseur Sono AutoPro"
            isChecked = AudioEqualizer.isEnabled(a)
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(0, (2 * d).roundToInt(), 0, (8 * d).roundToInt())
        }
        switchOn.setOnCheckedChangeListener { _, checked ->
            AudioEqualizer.setEnabled(a, checked)
            AudioEqualizer.applySaved(a)
        }
        root.addView(switchOn)

        // Presets Grid
        root.addView(TextView(a).apply {
            text = "Préréglages Audio Véhicule :"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11.5f
            setPadding(0, (2 * d).roundToInt(), 0, (6 * d).roundToInt())
        })

        val presetButtons = mutableListOf<Pair<EqPreset, Button>>()
        fun refreshPresetButtons() {
            val activeId = AudioEqualizer.getPresetId(a)
            presetButtons.forEach { (p, b) ->
                val isSel = p.id == activeId
                b.background = GradientDrawable().apply {
                    cornerRadius = 9 * d
                    setColor(Color.parseColor(if (isSel) "#1E3A5F" else "#141D2F"))
                    setStroke((1.3f * d).roundToInt(), if (isSel) accent else Color.parseColor("#334155"))
                }
                b.setTextColor(if (isSel) accent else Color.parseColor("#CBD5E1"))
            }
        }

        // Dynamic references to sliders so selecting a preset updates all sliders cleanly
        val bandCount = AudioEqualizer.bandCountOrDefault()
        val bandLabels = AudioEqualizer.bandLabels()
        val maxDb = AudioEqualizer.maxDbText()
        val currentBands = AudioEqualizer.getSavedBands(a, bandCount)
        val bandSeekBars = mutableListOf<SeekBar>()
        val bandValueLabels = mutableListOf<TextView>()

        var sbBassRef: SeekBar? = null
        var tvBassRef: TextView? = null
        var sbVirtRef: SeekBar? = null
        var tvVirtRef: TextView? = null
        var sbLoudRef: SeekBar? = null
        var tvLoudRef: TextView? = null

        fun syncSlidersFromPrefs() {
            val updatedBands = AudioEqualizer.getSavedBands(a, bandCount)
            for (i in 0 until bandCount) {
                currentBands[i] = updatedBands[i]
                val prog = ((updatedBands[i] + 1f) * 100f).roundToInt().coerceIn(0, 200)
                bandSeekBars.getOrNull(i)?.progress = prog
                val db = updatedBands[i] * maxDb
                bandValueLabels.getOrNull(i)?.text = String.format(Locale.US, "%+.1f dB", db)
            }
            val bass = AudioEqualizer.getBassPct(a)
            sbBassRef?.progress = bass
            tvBassRef?.text = "Basses Boost : $bass %"
            val virt = AudioEqualizer.getVirtPct(a)
            sbVirtRef?.progress = virt
            tvVirtRef?.text = "Effet 3D Surround : $virt %"
            val loud = AudioEqualizer.getLoudPct(a)
            sbLoudRef?.progress = loud
            tvLoudRef?.text = "Gain / Loudness : +${String.format(Locale.US, "%.1f", loud / 10f)} dB"
        }

        val presetGrid = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        AudioEqualizer.PRESETS.chunked(4).forEach { rowPresets ->
            val r = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (6 * d).roundToInt() }
            }
            rowPresets.forEach { p ->
                val b = Button(a).apply {
                    text = p.label
                    isAllCaps = false
                    textSize = 11f
                    layoutParams = LinearLayout.LayoutParams(0, (36 * d).roundToInt(), 1f).apply {
                        marginEnd = (6 * d).roundToInt()
                    }
                    setOnClickListener {
                        AudioEqualizer.applyPreset(a, p)
                        switchOn.isChecked = true
                        refreshPresetButtons()
                        syncSlidersFromPrefs()
                    }
                }
                presetButtons.add(p to b)
                r.addView(b)
            }
            presetGrid.addView(r)
        }
        refreshPresetButtons()
        root.addView(presetGrid)

        // Frequency Band Sliders
        root.addView(TextView(a).apply {
            text = "Bandes de fréquences ($bandCount bandes) :"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11.5f
            setPadding(0, (6 * d).roundToInt(), 0, (4 * d).roundToInt())
        })

        for (i in 0 until bandCount) {
            val row = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (4 * d).roundToInt() }
            }
            val tvFreq = TextView(a).apply {
                text = bandLabels.getOrElse(i) { "B${i + 1}" }
                setTextColor(Color.parseColor("#E2E8F0"))
                textSize = 11.5f
                layoutParams = LinearLayout.LayoutParams((72 * d).roundToInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            val tvDb = TextView(a).apply {
                val db = currentBands[i] * maxDb
                text = String.format(Locale.US, "%+.1f dB", db)
                setTextColor(accent)
                textSize = 11.5f
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams((68 * d).roundToInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            val sb = SeekBar(a).apply {
                max = 200
                progress = ((currentBands[i] + 1f) * 100f).roundToInt().coerceIn(0, 200)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, prog: Int, fromUser: Boolean) {
                        val norm = ((prog - 100) / 100f).coerceIn(-1f, 1f)
                        val db = norm * maxDb
                        tvDb.text = String.format(Locale.US, "%+.1f dB", db)
                        if (fromUser) {
                            currentBands[i] = norm
                            AudioEqualizer.saveBands(a, currentBands)
                            AudioEqualizer.setPresetId(a, "manual")
                            if (!switchOn.isChecked) {
                                switchOn.isChecked = true
                                AudioEqualizer.setEnabled(a, true)
                            }
                            refreshPresetButtons()
                            AudioEqualizer.applySaved(a)
                        }
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
            }
            bandSeekBars.add(sb)
            bandValueLabels.add(tvDb)
            row.addView(tvFreq)
            row.addView(sb)
            row.addView(tvDb)
            root.addView(row)
        }

        // Bass Boost, Virtualizer, Loudness
        val effectsBox = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#111A2B"))
            setPadding((10 * d).roundToInt(), (8 * d).roundToInt(), (10 * d).roundToInt(), (8 * d).roundToInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (6 * d).roundToInt() }
        }

        val tvBass = TextView(a).apply {
            text = "Basses Boost : ${AudioEqualizer.getBassPct(a)} %"
            setTextColor(Color.WHITE)
            textSize = 11.5f
        }
        val sbBass = SeekBar(a).apply {
            max = 100
            progress = AudioEqualizer.getBassPct(a)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    tvBass.text = "Basses Boost : $p %"
                    if (fromUser) {
                        AudioEqualizer.setBassPct(a, p)
                        AudioEqualizer.setEnabled(a, true)
                        switchOn.isChecked = true
                        AudioEqualizer.applySaved(a)
                    }
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        sbBassRef = sbBass
        tvBassRef = tvBass

        val tvVirt = TextView(a).apply {
            text = "Effet 3D Surround : ${AudioEqualizer.getVirtPct(a)} %"
            setTextColor(Color.WHITE)
            textSize = 11.5f
            setPadding(0, (4 * d).roundToInt(), 0, 0)
        }
        val sbVirt = SeekBar(a).apply {
            max = 100
            progress = AudioEqualizer.getVirtPct(a)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    tvVirt.text = "Effet 3D Surround : $p %"
                    if (fromUser) {
                        AudioEqualizer.setVirtPct(a, p)
                        AudioEqualizer.setEnabled(a, true)
                        switchOn.isChecked = true
                        AudioEqualizer.applySaved(a)
                    }
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        sbVirtRef = sbVirt
        tvVirtRef = tvVirt

        val tvLoud = TextView(a).apply {
            text = "Gain / Loudness : +${String.format(Locale.US, "%.1f", AudioEqualizer.getLoudPct(a) / 10f)} dB"
            setTextColor(Color.WHITE)
            textSize = 11.5f
            setPadding(0, (4 * d).roundToInt(), 0, 0)
        }
        val sbLoud = SeekBar(a).apply {
            max = 100
            progress = AudioEqualizer.getLoudPct(a)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    tvLoud.text = "Gain / Loudness : +${String.format(Locale.US, "%.1f", p / 10f)} dB"
                    if (fromUser) {
                        AudioEqualizer.setLoudPct(a, p)
                        AudioEqualizer.setEnabled(a, true)
                        switchOn.isChecked = true
                        AudioEqualizer.applySaved(a)
                    }
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        sbLoudRef = sbLoud
        tvLoudRef = tvLoud

        effectsBox.addView(tvBass); effectsBox.addView(sbBass)
        effectsBox.addView(tvVirt); effectsBox.addView(sbVirt)
        effectsBox.addView(tvLoud); effectsBox.addView(sbLoud)
        root.addView(effectsBox)

        // Bottom quick DSP buttons
        val btnRow = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (8 * d).roundToInt() }
        }
        val btnSystemDsp = Button(a).apply {
            text = "🎚️ DSP / Égaliseur du Poste"
            isAllCaps = false
            textSize = 11.5f
            setTextColor(accent)
            setBackgroundColor(Color.parseColor("#162235"))
            layoutParams = LinearLayout.LayoutParams(0, (38 * d).roundToInt(), 1f).apply {
                marginEnd = (6 * d).roundToInt()
            }
            setOnClickListener {
                try {
                    val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                        putExtra(AudioEffect.EXTRA_PACKAGE_NAME, a.packageName)
                        putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
                        val sid = AlgerianRadioEngine.currentAudioSessionId() ?: 0
                        putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sid)
                    }
                    @Suppress("DEPRECATION")
                    a.startActivityForResult(intent, 0)
                } catch (_: Exception) {
                    Toast.makeText(a, "Aucun égaliseur DSP système externe détecté", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val btnReset = Button(a).apply {
            text = "↺ Réinitialiser"
            isAllCaps = false
            textSize = 11.5f
            setTextColor(Color.parseColor("#CBD5E1"))
            setBackgroundColor(Color.parseColor("#162235"))
            layoutParams = LinearLayout.LayoutParams((125 * d).roundToInt(), (38 * d).roundToInt())
            setOnClickListener {
                AudioEqualizer.applyPreset(a, AudioEqualizer.PRESETS.first())
                switchOn.isChecked = true
                refreshPresetButtons()
                syncSlidersFromPrefs()
                Toast.makeText(a, "Égaliseur remis à Plat (0 dB)", Toast.LENGTH_SHORT).show()
            }
        }
        btnRow.addView(btnSystemDsp)
        btnRow.addView(btnReset)
        root.addView(btnRow)

        val scroll = ScrollView(a).apply { addView(root) }
        AlertDialog.Builder(a)
            .setTitle("🎛️ Égaliseur Sono AutoPro")
            .setView(scroll)
            .setPositiveButton("Fermer", null)
            .show()
    }
}
