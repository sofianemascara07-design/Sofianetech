package dz.autoprodz.launcher

import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.PI
import kotlin.math.min

/**
 * Son moteur synthétisé en temps réel (aucun enregistrement : tout est calculé).
 * Entrées : vitesse (OBD2 ou GPS), et si disponibles le régime et la position de pédale OBD2.
 * Sans OBD2, une boîte de vitesses virtuelle déduit le régime de la vitesse.
 * Compatible API 21+ (AudioTrack en mode flux, tables de sinus, aucun accès au micro).
 */
class EngineSound(private val ctx: Context) {

    class Profile(
        val name: String,
        val cylinders: Int,
        val idleRpm: Int,
        val redlineRpm: Int,
        val harmonics: FloatArray,   // poids des harmoniques de l'allumage (1, 2, 3…)
        val rough: Float,            // irrégularité (le « ronronnement » des V8)
        val noise: Float,            // souffle
        val turbo: Boolean = false
    )

    companion object {
        const val SR = 22050
        private const val CHUNK = 512
        private const val TWO_PI = 2.0 * PI
        private const val TBL = 8192
        private val TABLE = FloatArray(TBL) { Math.sin(TWO_PI * it / TBL).toFloat() }
        private val GEAR_TOP_KMH = floatArrayOf(55f, 95f, 135f, 175f, 215f, 255f)

        val PROFILES = listOf(
            Profile("4 cylindres atmosphérique", 4, 800, 6500, floatArrayOf(1f, .55f, .30f, .18f, .10f, .07f, .05f, .03f, .02f, .01f), .02f, .04f),
            Profile("4 cylindres turbo", 4, 850, 6500, floatArrayOf(1f, .60f, .40f, .25f, .15f, .10f, .07f, .05f, .03f, .02f), .03f, .08f, true),
            Profile("6 cylindres en ligne", 6, 750, 7000, floatArrayOf(1f, .35f, .50f, .15f, .20f, .08f, .10f, .04f, .05f, .02f), .015f, .05f),
            Profile("V6", 6, 800, 7000, floatArrayOf(1f, .50f, .35f, .25f, .18f, .12f, .08f, .05f, .03f, .02f), .04f, .06f),
            Profile("Flat-6", 6, 850, 8000, floatArrayOf(1f, .40f, .55f, .20f, .25f, .10f, .12f, .05f, .06f, .02f), .05f, .06f),
            Profile("V8 muscle", 8, 700, 6500, floatArrayOf(1f, .70f, .50f, .40f, .30f, .20f, .15f, .10f, .07f, .05f), .12f, .10f),
            Profile("V10", 10, 900, 9000, floatArrayOf(1f, .45f, .30f, .35f, .20f, .15f, .10f, .07f, .05f, .03f), .02f, .06f),
            Profile("V12", 12, 850, 8500, floatArrayOf(1f, .30f, .45f, .15f, .20f, .10f, .07f, .05f, .03f, .02f), .01f, .05f)
        )
    }

    @Volatile var profileIndex = 5
    @Volatile var volume = 0.6f
    @Volatile var pops = true
    @Volatile var running = false
        private set

    @Volatile private var inSpeed = 0f
    @Volatile private var inRpm = -1
    @Volatile private var inThrottle = -1
    @Volatile private var demoStartMs = 0L
    @Volatile private var stopAfterDemo = false

    private var thread: Thread? = null
    private var track: AudioTrack? = null
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS) stop()
    }

    fun configure(profile: Int, volume: Float, pops: Boolean) {
        profileIndex = profile.coerceIn(0, PROFILES.size - 1)
        this.volume = volume.coerceIn(0f, 1f)
        this.pops = pops
    }

    /** À appeler quand la vitesse, le régime ou la pédale changent. */
    fun update(speedKmh: Int?, obdRpm: Int?, throttlePct: Int?) {
        inSpeed = (speedKmh ?: 0).toFloat()
        inRpm = obdRpm ?: -1
        inThrottle = throttlePct ?: -1
    }

    /** Essai sans conduire : accélération simulée de 25 secondes. */
    fun startDemo(stopWhenDone: Boolean) {
        stopAfterDemo = stopWhenDone
        demoStartMs = System.currentTimeMillis()
    }

    @Suppress("DEPRECATION")
    fun start() {
        if (running) return
        if (track != null) stop()          // nettoie un flux resté ouvert après un essai
        val minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return
        val t = try {
            AudioTrack(
                AudioManager.STREAM_MUSIC, SR, AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT, max(minBuf, CHUNK * 2 * 4), AudioTrack.MODE_STREAM
            )
        } catch (e: Exception) { return }
        if (t.state != AudioTrack.STATE_INITIALIZED) { t.release(); return }
        audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        track = t
        running = true
        t.play()
        thread = Thread { loop(t) }.also { it.priority = Thread.MAX_PRIORITY; it.start() }
    }

    @Suppress("DEPRECATION")
    fun stop() {
        if (!running && track == null) return
        running = false
        try { thread?.join(300) } catch (e: Exception) { }
        thread = null
        try { track?.stop() } catch (e: Exception) { }
        try { track?.release() } catch (e: Exception) { }
        track = null
        try { audio.abandonAudioFocus(focusListener) } catch (e: Exception) { }
    }

    // ------------------------------------------------------------------ synthèse

    private fun loop(t: AudioTrack) {
        val dt = CHUNK.toDouble() / SR
        val buf = ShortArray(CHUNK)
        var phase = 0.0
        var phaseHalf = 0.0
        var whine = 0.0
        var seed = 12345
        var nLp = 0f
        var popEnv = 0f
        var gain = 0f
        var speedS = 0f
        var prevSpeedS = 0f
        var accelF = 0f
        var load = 0f
        var rpmNow = 800f
        var gear = 0
        val w = FloatArray(10)

        while (running) {
            val p = PROFILES[profileIndex.coerceIn(0, PROFILES.size - 1)]
            var speedIn = inSpeed
            var rpmIn = inRpm
            var thrIn = inThrottle

            if (demoStartMs > 0L) {                      // mode essai
                val s = (System.currentTimeMillis() - demoStartMs) / 1000f
                rpmIn = -1; thrIn = -1
                when {
                    s < 3f -> speedIn = 0f
                    s < 18f -> speedIn = 130f * (s - 3f) / 15f
                    s < 22f -> speedIn = 130f - 30f * (s - 18f) / 4f
                    s < 26f -> speedIn = 100f
                    else -> { demoStartMs = 0L; if (stopAfterDemo) { running = false; break } }
                }
            }

            // vitesse lissée (le GPS n'envoie qu'une mesure par seconde)
            val maxStep = (35.0 * dt).toFloat()
            speedS += (speedIn - speedS).coerceIn(-maxStep, maxStep)
            val accel = ((speedS - prevSpeedS) / dt).toFloat()
            prevSpeedS = speedS
            accelF += (accel - accelF) * 0.1f

            val loadTarget = when {
                thrIn >= 0 -> thrIn / 100f
                speedS < 1.5f -> 0.05f
                accelF < -3f -> 0f
                else -> (0.1f + accelF / 7f).coerceIn(0f, 1f)
            }
            val rate = if (loadTarget > load) 8.0 else 4.0
            load += (loadTarget - load) * min(1.0, rate * dt).toFloat()

            // régime : réel (OBD2) ou boîte de vitesses virtuelle
            val rpmTarget: Float
            if (rpmIn > 0) {
                rpmTarget = rpmIn.toFloat()
            } else if (speedS < 1.5f) {
                gear = 0
                rpmTarget = p.idleRpm + load * (p.redlineRpm - p.idleRpm) * 0.6f
            } else {
                val upAt = p.redlineRpm * (0.62f + 0.30f * load)
                if (speedS / GEAR_TOP_KMH[gear] * p.redlineRpm > upAt && gear < GEAR_TOP_KMH.size - 1) gear++
                else if (gear > 0 && speedS / GEAR_TOP_KMH[gear] * p.redlineRpm < p.redlineRpm * 0.28f) gear--
                rpmTarget = max(p.idleRpm.toFloat(), speedS / GEAR_TOP_KMH[gear] * p.redlineRpm)
            }
            val up = (4500f * (0.25f + load) * dt).toFloat()
            val down = (3500f * dt).toFloat()
            rpmNow = if (rpmTarget > rpmNow) min(rpmTarget, rpmNow + up) else max(rpmTarget, rpmNow - down)
            rpmNow = min(rpmNow, p.redlineRpm * 1.02f)

            if (pops && load < 0.1f && rpmNow > p.redlineRpm * 0.45f && speedS > 20f && accelF < -1.5f) {
                seed = seed * 1664525 + 1013904223
                if (((seed ushr 8) and 0xFFFF) < 3300) popEnv = 1f      // environ 5 % par bloc
            }

            val f = rpmNow / 60.0 * p.cylinders / 2.0
            val inc = TWO_PI * f / SR
            val kmax = min(p.harmonics.size, max(1, floor(0.45 * SR / f).toInt()))
            val bright = 0.5f + 0.5f * load
            var sum = 0f
            var b = 1f
            for (k in 0 until kmax) { w[k] = p.harmonics[k] * b; sum += w[k]; b *= bright }
            val norm = 1f / sum
            val gainTarget = volume * (0.55f + 0.45f * load)
            val toIdx = TBL / TWO_PI

            for (i in 0 until CHUNK) {
                phase += inc; if (phase >= TWO_PI) phase -= TWO_PI
                phaseHalf += inc * 0.5; if (phaseHalf >= TWO_PI) phaseHalf -= TWO_PI
                val base = phase * toIdx
                var s = 0f
                for (k in 0 until kmax) s += w[k] * TABLE[((base * (k + 1)).toLong() and (TBL - 1).toLong()).toInt()]
                s *= norm
                val lope = 1f + p.rough * TABLE[(phaseHalf * toIdx).toInt() and (TBL - 1)]
                seed = seed * 1664525 + 1013904223
                val r = (seed shr 8) / 8388608f - 1f
                nLp += (r - nLp) * 0.35f
                var x = s * lope + nLp * p.noise * 2f * (0.4f + 0.6f * load) + r * popEnv * 0.9f
                popEnv *= 0.9985f
                if (p.turbo) {
                    whine += TWO_PI * (1800.0 + 0.9 * rpmNow) / SR
                    if (whine >= TWO_PI) whine -= TWO_PI
                    x += 0.03f * load * TABLE[(whine * toIdx).toInt() and (TBL - 1)]
                }
                gain += (gainTarget - gain) * 0.002f
                var y = x * 1.4f
                y /= (1f + abs(y))
                buf[i] = (y * gain * 32000f).toInt().coerceIn(-32768, 32767).toShort()
            }
            try { t.write(buf, 0, CHUNK) } catch (e: Exception) { break }
        }
    }
}

/** Fenêtre de réglage du son moteur (réservée à la version PRO par MainActivity). */
object EngineSoundDialog {

    fun show(ctx: Context, engine: EngineSound, prefs: SharedPreferences, onChange: () -> Unit) {
        val on = prefs.getBoolean("engine_on", false)
        val labels = arrayOf(
            "Son moteur : ${if (on) "Activé ✓" else "Désactivé"}",
            "Moteur : ${EngineSound.PROFILES[engine.profileIndex].name}",
            "Volume : ${(engine.volume * 100).toInt()} %",
            "Pétarades au lâcher : ${if (engine.pops) "Oui ✓" else "Non"}",
            "Essai sans conduire (25 secondes)"
        )
        AlertDialog.Builder(ctx)
            .setTitle("Son moteur")
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> {
                        val n = !on
                        prefs.edit().putBoolean("engine_on", n).apply()
                        if (n) engine.start() else engine.stop()
                        onChange(); show(ctx, engine, prefs, onChange)
                    }
                    1 -> pick(ctx, engine, prefs, onChange)
                    2 -> {
                        val v = when {
                            engine.volume < 0.35f -> 0.5f
                            engine.volume < 0.6f -> 0.7f
                            engine.volume < 0.85f -> 1.0f
                            else -> 0.25f
                        }
                        engine.volume = v
                        prefs.edit().putInt("engine_vol", (v * 100).toInt()).apply()
                        show(ctx, engine, prefs, onChange)
                    }
                    3 -> {
                        engine.pops = !engine.pops
                        prefs.edit().putBoolean("engine_pops", engine.pops).apply()
                        show(ctx, engine, prefs, onChange)
                    }
                    4 -> {
                        val wasRunning = engine.running
                        if (!wasRunning) engine.start()
                        engine.startDemo(stopWhenDone = !wasRunning)
                    }
                }
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun pick(ctx: Context, engine: EngineSound, prefs: SharedPreferences, onChange: () -> Unit) {
        val names = EngineSound.PROFILES.mapIndexed { i, p -> (if (i == engine.profileIndex) "✓ " else "") + p.name }.toTypedArray()
        AlertDialog.Builder(ctx)
            .setTitle("Choisir le moteur")
            .setItems(names) { _, i ->
                engine.profileIndex = i
                prefs.edit().putInt("engine_profile", i).apply()
                show(ctx, engine, prefs, onChange)
            }
            .setNegativeButton("Retour") { _, _ -> show(ctx, engine, prefs, onChange) }
            .show()
    }
}
