package dz.autoprodz.launcher

import android.app.ActivityManager
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.IBinder
import android.os.Process
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.PI
import kotlin.math.sqrt

enum class DrivingStyle(val id: String, val label: String) {
    CALM("calm", "Calme"),
    SPORT("sport", "Sport")
}

/**
 * Cœur pur JVM (aucune dépendance Android) de la synthèse sonore et de la boîte virtuelle.
 * Aucune allocation d'objet dans [processBlock] : tables précalculées et tampons réutilisés.
 */
class EngineSynthCore(
    val profiles: List<EngineSound.Profile>,
    val sampleRate: Int = 22050,
    val chunkSize: Int = 512,
    maxHarmonicsCap: Int = 10
) {
    companion object {
        const val TWO_PI = 2.0 * PI
        const val TBL = 8192
        val SIN_TABLE = FloatArray(TBL) { Math.sin(TWO_PI * it / TBL).toFloat() }
    }

    private val cappedHarmonics = maxHarmonicsCap.coerceIn(2, 12)
    private val curWeights = FloatArray(12)
    private val targetWeights = FloatArray(12)
    private val dt = chunkSize.toDouble() / sampleRate

    private var phase = 0.0
    private var phaseHalf = 0.0
    private var whine = 0.0
    private var seed = 12345
    private var nLp = 0f
    private var popEnv = 0f
    private var gain = 0f
    private var speedS = 0f
    private var prevSpeedS = 0f
    private var accelF = 0f
    private var load = 0.05f
    private var rpmNow = 800f
    private var gear = 0
    private var curRough = 0.05f
    private var curNoise = 0.05f
    private var curTurbo = 0f
    private var curElectric = 0f
    private var shiftCutTimer = 0f
    private var blipTimer = 0f
    private var limiterPhase = 0f
    private var initializedProfile = -1

    var currentRpm: Float = 800f
        private set
    var currentGear: Int = 0
        private set
    var currentLoad: Float = 0.05f
        private set
    var currentSpeedSmoothed: Float = 0f
        private set
    var lastFundamentalHz: Double = 26.67
        private set
    var lastPeakAbsSample: Float = 0f
        private set
    var shiftTorqueCutActive: Boolean = false
        private set
    var downshiftBlipActive: Boolean = false
        private set
    var revLimiterCutActive: Boolean = false
        private set

    fun reset(initialRpm: Float = 800f) {
        phase = 0.0
        phaseHalf = 0.0
        whine = 0.0
        nLp = 0f
        popEnv = 0f
        gain = 0f
        speedS = 0f
        prevSpeedS = 0f
        accelF = 0f
        load = 0.05f
        rpmNow = initialRpm
        gear = 0
        shiftCutTimer = 0f
        blipTimer = 0f
        limiterPhase = 0f
        initializedProfile = -1
        lastPeakAbsSample = 0f
    }

    fun processBlock(
        profileIndex: Int,
        volume: Float,
        pops: Boolean,
        style: DrivingStyle,
        speedInKmh: Float,
        obdRpm: Int,
        throttlePct: Int,
        linearAccelMs2: Float?,
        outPcm: ShortArray
    ) {
        val safeIdx = profileIndex.coerceIn(0, profiles.size - 1)
        val p = profiles[safeIdx]
        val gears = p.gearTopKmh
        if (gear >= gears.size) gear = gears.size - 1

        if (initializedProfile != safeIdx) {
            if (initializedProfile < 0) {
                for (k in 0 until curWeights.size) {
                    curWeights[k] = if (k < p.harmonics.size) p.harmonics[k] else 0f
                }
                curRough = p.rough
                curNoise = p.noise
                curTurbo = if (p.turbo) 1f else 0f
                curElectric = if (p.isElectric) 1f else 0f
                rpmNow = p.idleRpm.toFloat()
            }
            initializedProfile = safeIdx
        }

        // Lissage des paramètres du profil (zéro clic lors d'un changement à chaud)
        curRough += (p.rough - curRough) * 0.08f
        curNoise += (p.noise - curNoise) * 0.08f
        curTurbo += ((if (p.turbo) 1f else 0f) - curTurbo) * 0.08f
        curElectric += ((if (p.isElectric) 1f else 0f) - curElectric) * 0.08f

        // Vitesse lissée et estimation de l'accélération (capteur linéaire prioritaire si présent)
        val maxStep = (42.0 * dt).toFloat()
        speedS += (speedInKmh.coerceAtLeast(0f) - speedS).coerceIn(-maxStep, maxStep)
        val speedDeriv = ((speedS - prevSpeedS) / dt).toFloat() / 3.6f
        prevSpeedS = speedS
        val rawAccel = linearAccelMs2 ?: speedDeriv
        accelF += (rawAccel - accelF) * 0.14f

        val baseLoadTarget = when {
            throttlePct >= 0 -> (throttlePct / 100f).coerceIn(0f, 1f)
            speedS < 1.5f -> 0.05f
            accelF < -1.0f -> 0f
            else -> (0.12f + accelF / 3.2f).coerceIn(0f, 1f)
        }
        val loadRate = if (style == DrivingStyle.SPORT) 10.0 else 6.0
        val effectiveTargetLoad = if (blipTimer > 0f) max(baseLoadTarget, 0.78f) else baseLoadTarget
        load += (effectiveTargetLoad - load) * min(1.0, loadRate * dt).toFloat()

        // Boîte virtuelle réaliste (5 à 8 rapports)
        val rpmTarget: Float
        if (obdRpm > 0) {
            rpmTarget = obdRpm.toFloat()
        } else if (speedS < 1.5f) {
            gear = 0
            rpmTarget = p.idleRpm + load * (p.redlineRpm - p.idleRpm) * 0.55f
        } else {
            val topAtGear = gears[gear]
            val ratioRpm = speedS / topAtGear * p.redlineRpm
            val upThreshold = if (style == DrivingStyle.SPORT) {
                p.redlineRpm * (0.72f + 0.22f * load)
            } else {
                p.redlineRpm * (0.50f + 0.22f * load)
            }
            val downThreshold = p.redlineRpm * if (style == DrivingStyle.SPORT) 0.42f else 0.26f

            if (ratioRpm > upThreshold && gear < gears.size - 1) {
                gear++
                shiftCutTimer = if (style == DrivingStyle.SPORT) 0.11f else 0.16f
            } else if (gear > 0 && ratioRpm < downThreshold) {
                gear--
                blipTimer = if (style == DrivingStyle.SPORT) 0.24f else 0.14f
            }

            val gearBaseRpm = max(p.idleRpm.toFloat(), speedS / gears[gear] * p.redlineRpm)
            rpmTarget = if (blipTimer > 0f) {
                min(p.redlineRpm * 0.96f, gearBaseRpm + p.redlineRpm * 0.16f)
            } else {
                gearBaseRpm
            }
        }

        val upRate = if (style == DrivingStyle.SPORT) 5800f else 3600f
        val downRate = if (style == DrivingStyle.SPORT) 4200f else 2800f
        val upStep = (upRate * (0.25f + load) * dt).toFloat()
        val downStep = (downRate * dt).toFloat()
        rpmNow = if (rpmTarget > rpmNow) min(rpmTarget, rpmNow + upStep) else max(rpmTarget, rpmNow - downStep)
        rpmNow = rpmNow.coerceIn(p.idleRpm * 0.85f, p.redlineRpm * 1.02f)

        if (shiftCutTimer > 0f) shiftCutTimer = max(0f, shiftCutTimer - dt.toFloat())
        if (blipTimer > 0f) blipTimer = max(0f, blipTimer - dt.toFloat())

        shiftTorqueCutActive = shiftCutTimer > 0f
        downshiftBlipActive = blipTimer > 0f

        // Coupure d'allumage au rupteur
        val atLimiter = !p.isElectric && rpmNow >= p.redlineRpm * 0.992f && load > 0.35f
        revLimiterCutActive = atLimiter
        val limiterMul = if (atLimiter) {
            limiterPhase = (limiterPhase + dt.toFloat() * 14f) % 1f
            if (limiterPhase < 0.42f) 0.22f else 1.0f
        } else {
            limiterPhase = 0f
            1.0f
        }

        // Pétarades au lâcher (hors profil électrique)
        if (pops && !p.isElectric && load < 0.12f && rpmNow > p.redlineRpm * 0.44f && speedS > 18f && accelF < -0.6f) {
            seed = seed * 1664525 + 1013904223
            val chance = if (style == DrivingStyle.SPORT) 5200 else 2400
            if (((seed ushr 8) and 0xFFFF) < chance) popEnv = 1f
        }

        val f = if (p.isElectric) {
            85.0 + speedS.coerceIn(0f, 260f) * 3.1 + load * 45.0
        } else {
            (rpmNow / 60.0) * (p.cylinders / 2.0)
        }
        lastFundamentalHz = f

        val inc = TWO_PI * f / sampleRate
        val harmonicCount = min(p.harmonics.size, cappedHarmonics)
        val nyquistLimit = max(1, floor(0.45 * sampleRate / max(10.0, f)).toInt())
        val kmax = min(harmonicCount, nyquistLimit)
        val bright = 0.50f + 0.50f * load

        var sum = 0f
        var b = 1f
        for (k in 0 until curWeights.size) {
            val targetW = if (k < kmax) p.harmonics[k] * b else 0f
            targetWeights[k] = targetW
            curWeights[k] += (targetW - curWeights[k]) * 0.12f
            sum += curWeights[k]
            if (k < kmax) b *= bright
        }
        val norm = if (sum > 0.0001f) 1f / sum else 1f

        val shiftCutGain = if (shiftTorqueCutActive) 0.45f else 1.0f
        val safeVol = volume.coerceIn(0f, 1f)
        val gainTarget = safeVol * (0.50f + 0.40f * load) * shiftCutGain * limiterMul
        val toIdx = TBL / TWO_PI

        var blockPeak = 0f
        val n = min(chunkSize, outPcm.size)
        for (i in 0 until n) {
            phase += inc
            if (phase >= TWO_PI) phase -= TWO_PI
            phaseHalf += inc * 0.5
            if (phaseHalf >= TWO_PI) phaseHalf -= TWO_PI

            val base = phase * toIdx
            var s = 0f
            for (k in 0 until kmax) {
                val idx = ((base * (k + 1)).toLong() and (TBL - 1).toLong()).toInt()
                s += curWeights[k] * SIN_TABLE[idx]
            }
            s *= norm

            val lope = 1f + curRough * SIN_TABLE[(phaseHalf * toIdx).toInt() and (TBL - 1)]
            seed = seed * 1664525 + 1013904223
            val r = (seed shr 8) / 8388608f - 1f
            nLp += (r - nLp) * 0.35f

            val combustionMix = 1f - curElectric
            var x = s * lope +
                combustionMix * (nLp * curNoise * 1.8f * (0.4f + 0.6f * load) + r * popEnv * 0.85f)
            popEnv *= 0.9985f

            if (curTurbo > 0.01f) {
                whine += TWO_PI * (1850.0 + 0.92 * rpmNow) / sampleRate
                if (whine >= TWO_PI) whine -= TWO_PI
                x += curTurbo * 0.035f * load * SIN_TABLE[(whine * toIdx).toInt() and (TBL - 1)]
            } else if (curElectric > 0.01f) {
                whine += TWO_PI * (f * 2.5) / sampleRate
                if (whine >= TWO_PI) whine -= TWO_PI
                x += curElectric * 0.24f * (0.35f + 0.65f * load) * SIN_TABLE[(whine * toIdx).toInt() and (TBL - 1)]
            }

            gain += (gainTarget - gain) * 0.0025f
            var y = x * 1.18f
            // Soft clipper strict : |y| < 1.0, puis marge <= 0.90 pour garantir amplitude max < 0.95
            y = (y / (1f + abs(y))) * 0.90f
            val finalSample = (y * gain).coerceIn(-0.94f, 0.94f)
            val absSample = abs(finalSample)
            if (absSample > blockPeak) blockPeak = absSample
            outPcm[i] = (finalSample * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }

        lastPeakAbsSample = blockPeak
        currentRpm = rpmNow
        currentGear = gear
        currentLoad = load
        currentSpeedSmoothed = speedS
    }
}

/**
 * Son moteur synthétisé en temps réel (aucun enregistrement : tout est calculé).
 * Compatible API 21+ (AudioTrack en mode flux, tables de sinus, zéro allocation en boucle audio).
 */
class EngineSound(private val ctx: Context) {

    class Profile(
        val name: String,
        val cylinders: Int,
        val idleRpm: Int,
        val redlineRpm: Int,
        val harmonics: FloatArray,
        val rough: Float,
        val noise: Float,
        val turbo: Boolean = false,
        val gearTopKmh: FloatArray = floatArrayOf(55f, 95f, 135f, 175f, 215f, 255f),
        val isElectric: Boolean = false
    )

    companion object {
        const val SR = 22050
        private const val CHUNK = 512

        val PROFILES = listOf(
            // 0..7 : index et ordre d'origine préservés pour la préférence "engine_profile"
            Profile("4 cylindres atmosphérique", 4, 800, 6500, floatArrayOf(1f, .55f, .30f, .18f, .10f, .07f, .05f, .03f, .02f, .01f), .02f, .04f, false, floatArrayOf(48f, 88f, 130f, 172f, 205f, 235f)),
            Profile("4 cylindres turbo", 4, 850, 6500, floatArrayOf(1f, .60f, .40f, .25f, .15f, .10f, .07f, .05f, .03f, .02f), .03f, .08f, true, floatArrayOf(52f, 94f, 138f, 182f, 222f, 255f)),
            Profile("6 cylindres en ligne", 6, 750, 7000, floatArrayOf(1f, .35f, .50f, .15f, .20f, .08f, .10f, .04f, .05f, .02f), .015f, .05f, false, floatArrayOf(55f, 98f, 142f, 186f, 228f, 260f)),
            Profile("V6", 6, 800, 7000, floatArrayOf(1f, .50f, .35f, .25f, .18f, .12f, .08f, .05f, .03f, .02f), .04f, .06f, false, floatArrayOf(55f, 95f, 138f, 180f, 220f, 255f)),
            Profile("Flat-6", 6, 850, 8000, floatArrayOf(1f, .40f, .55f, .20f, .25f, .10f, .12f, .05f, .06f, .02f), .05f, .06f, false, floatArrayOf(58f, 102f, 146f, 190f, 232f, 270f, 305f)),
            Profile("V8 muscle", 8, 700, 6500, floatArrayOf(1f, .70f, .50f, .40f, .30f, .20f, .15f, .10f, .07f, .05f), .12f, .10f, false, floatArrayOf(62f, 106f, 152f, 198f, 240f, 275f)),
            Profile("V10", 10, 900, 9000, floatArrayOf(1f, .45f, .30f, .35f, .20f, .15f, .10f, .07f, .05f, .03f), .02f, .06f, false, floatArrayOf(64f, 112f, 160f, 208f, 252f, 290f, 325f)),
            Profile("V12", 12, 850, 8500, floatArrayOf(1f, .30f, .45f, .15f, .20f, .10f, .07f, .05f, .03f, .02f), .01f, .05f, false, floatArrayOf(65f, 115f, 165f, 215f, 260f, 300f, 335f)),
            // 8..21 : 14 nouveaux profils synthétisés (total 22)
            Profile("3 cylindres turbo", 3, 900, 6500, floatArrayOf(1f, .62f, .38f, .24f, .14f, .09f, .06f, .03f), .05f, .07f, true, floatArrayOf(44f, 80f, 118f, 155f, 195f)),
            Profile("Flat-4 boxer", 4, 800, 7200, floatArrayOf(1f, .72f, .32f, .42f, .16f, .12f, .07f, .04f), .09f, .06f, true, floatArrayOf(52f, 92f, 134f, 176f, 216f, 248f)),
            Profile("5 cylindres en ligne", 5, 800, 7200, floatArrayOf(1f, .48f, .62f, .28f, .34f, .14f, .11f, .06f, .04f), .06f, .06f, true, floatArrayOf(54f, 96f, 140f, 184f, 226f, 262f)),
            Profile("V6 90°", 6, 850, 7400, floatArrayOf(1f, .58f, .38f, .32f, .20f, .14f, .08f, .05f), .07f, .06f, false, floatArrayOf(54f, 94f, 136f, 178f, 218f, 252f)),
            Profile("V8 plan plat", 8, 950, 8500, floatArrayOf(1f, .52f, .60f, .32f, .28f, .18f, .12f, .08f, .05f, .03f), .03f, .07f, false, floatArrayOf(62f, 108f, 154f, 200f, 246f, 286f, 320f)),
            Profile("V8 biturbo", 8, 750, 7000, floatArrayOf(1f, .68f, .44f, .36f, .24f, .16f, .10f, .06f, .04f), .08f, .09f, true, floatArrayOf(52f, 88f, 126f, 166f, 206f, 245f, 282f, 315f)),
            Profile("V10 hautes révolutions", 10, 1100, 9500, floatArrayOf(1f, .42f, .56f, .30f, .26f, .18f, .14f, .09f, .06f, .04f), .015f, .05f, false, floatArrayOf(66f, 116f, 166f, 216f, 264f, 304f, 340f)),
            Profile("W12", 12, 680, 6500, floatArrayOf(1f, .40f, .30f, .22f, .14f, .09f, .05f, .03f), .02f, .04f, true, floatArrayOf(50f, 86f, 124f, 164f, 204f, 242f, 278f, 310f)),
            Profile("W16 quad-turbo", 16, 700, 6800, floatArrayOf(1f, .55f, .42f, .28f, .20f, .14f, .09f, .06f), .04f, .08f, true, floatArrayOf(70f, 125f, 182f, 240f, 295f, 345f, 395f)),
            Profile("4 cylindres sportif haut régime", 4, 1000, 8800, floatArrayOf(1f, .46f, .58f, .34f, .26f, .18f, .12f, .08f, .05f, .03f), .02f, .05f, false, floatArrayOf(58f, 100f, 142f, 184f, 224f, 258f)),
            Profile("Rotatif bi-rotor", 4, 1050, 9000, floatArrayOf(1f, .64f, .52f, .42f, .30f, .20f, .14f, .09f, .05f), .01f, .04f, false, floatArrayOf(60f, 104f, 148f, 192f, 234f, 270f)),
            Profile("Électrique futuriste", 2, 0, 14000, floatArrayOf(1f, .38f, .18f, .10f, .04f), 0f, 0f, false, floatArrayOf(60f, 110f, 160f, 210f, 260f), isElectric = true),
            Profile("V6 Turbo hybride", 6, 900, 8000, floatArrayOf(1f, .54f, .42f, .28f, .20f, .13f, .08f, .05f), .035f, .06f, true, floatArrayOf(50f, 86f, 124f, 164f, 202f, 240f, 276f, 308f)),
            Profile("V8 Diesel coupleux", 8, 650, 4600, floatArrayOf(1f, .76f, .48f, .30f, .16f, .08f, .04f), .14f, .11f, true, floatArrayOf(38f, 66f, 98f, 132f, 166f, 200f, 230f, 255f))
        )
    }

    @Volatile var profileIndex = 5
    @Volatile var volume = 0.40f
    @Volatile var pops = true
    @Volatile var drivingStyle = DrivingStyle.SPORT
    @Volatile var running = false
        private set

    @Volatile private var inSpeed = 0f
    @Volatile private var inRpm = -1
    @Volatile private var inThrottle = -1
    @Volatile private var inSensorAccel: Float? = null
    @Volatile private var demoStartMs = 0L
    @Volatile private var stopAfterDemo = false

    @Volatile var liveRpm: Float = 800f
        private set
    @Volatile var liveGear: Int = 0
        private set
    @Volatile var liveDemoSpeedKmh: Float? = null
        private set

    private var thread: Thread? = null
    private var track: AudioTrack? = null
    private val appCtx = ctx.applicationContext
    private val audio = appCtx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val sensorMgr = appCtx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val linearAccelSensor: Sensor? = sensorMgr?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val isLowRam: Boolean = try {
        val am = appCtx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        Build.VERSION.SDK_INT >= 19 && (am?.isLowRamDevice == true)
    } catch (_: Exception) {
        false
    }
    private val synthCore = EngineSynthCore(PROFILES, SR, CHUNK, maxHarmonicsCap = if (isLowRam) 4 else 10)

    private val accelListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type == Sensor.TYPE_LINEAR_ACCELERATION && event.values.size >= 3) {
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]
                val mag = sqrt(ax * ax + ay * ay + az * az)
                inSensorAccel = if (mag < 0.25f) 0f else mag.coerceAtMost(8f)
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS) stop()
    }

    fun configure(profile: Int, volume: Float, pops: Boolean, style: DrivingStyle = drivingStyle) {
        profileIndex = profile.coerceIn(0, PROFILES.size - 1)
        this.volume = volume.coerceIn(0f, 1f)
        this.pops = pops
        this.drivingStyle = style
    }

    fun update(speedKmh: Int?, obdRpm: Int?, throttlePct: Int?) {
        inSpeed = (speedKmh ?: 0).toFloat()
        inRpm = obdRpm ?: -1
        inThrottle = throttlePct ?: -1
    }

    fun startDemo(stopWhenDone: Boolean) {
        stopAfterDemo = stopWhenDone
        demoStartMs = System.currentTimeMillis()
    }

    fun isDemoActive(): Boolean = demoStartMs > 0L

    @Suppress("DEPRECATION")
    fun start() {
        if (running) return
        if (track != null) stop()
        val minBuf = AudioTrack.getMinBufferSize(SR, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return
        val t = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                AudioTrack(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SR)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                    max(minBuf, CHUNK * 2 * 4),
                    AudioTrack.MODE_STREAM,
                    AudioManager.AUDIO_SESSION_ID_GENERATE
                )
            } else {
                AudioTrack(
                    AudioManager.STREAM_MUSIC, SR, AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, max(minBuf, CHUNK * 2 * 4), AudioTrack.MODE_STREAM
                )
            }
        } catch (_: Exception) {
            return
        }
        if (t.state != AudioTrack.STATE_INITIALIZED) {
            t.release()
            return
        }
        try {
            audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        } catch (_: Exception) {}
        try {
            linearAccelSensor?.let { sensorMgr?.registerListener(accelListener, it, SensorManager.SENSOR_DELAY_GAME) }
        } catch (_: Exception) {}

        synthCore.reset(PROFILES[profileIndex.coerceIn(0, PROFILES.size - 1)].idleRpm.toFloat())
        track = t
        running = true
        t.play()
        thread = Thread({ loop(t) }, "AutoProdzEngineAudio").also {
            it.priority = Thread.MAX_PRIORITY
            it.start()
        }
    }

    @Suppress("DEPRECATION")
    fun stop() {
        if (!running && track == null) return
        running = false
        liveDemoSpeedKmh = null
        try { sensorMgr?.unregisterListener(accelListener) } catch (_: Exception) {}
        try { thread?.join(350) } catch (_: Exception) {}
        thread = null
        try { track?.stop() } catch (_: Exception) {}
        try { track?.release() } catch (_: Exception) {}
        track = null
        try { audio.abandonAudioFocus(focusListener) } catch (_: Exception) {}
    }

    private fun loop(t: AudioTrack) {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        } catch (_: Exception) {}

        val buf = ShortArray(CHUNK)
        while (running) {
            var speedIn = inSpeed
            var rpmIn = inRpm
            var thrIn = inThrottle
            var accelIn = inSensorAccel

            if (demoStartMs > 0L) {
                val s = (System.currentTimeMillis() - demoStartMs) / 1000f
                rpmIn = -1
                thrIn = -1
                accelIn = null
                when {
                    s < 3f -> { speedIn = 0f; thrIn = if (s > 1.2f) 45 else 5 }
                    s < 18f -> { speedIn = 145f * (s - 3f) / 15f; thrIn = 85 }
                    s < 22f -> { speedIn = 145f - 45f * (s - 18f) / 4f; thrIn = 0 }
                    s < 26f -> { speedIn = 100f; thrIn = 35 }
                    else -> {
                        demoStartMs = 0L
                        liveDemoSpeedKmh = null
                        if (stopAfterDemo) {
                            running = false
                            break
                        }
                    }
                }
                if (demoStartMs > 0L) liveDemoSpeedKmh = speedIn
            } else {
                liveDemoSpeedKmh = null
            }

            synthCore.processBlock(
                profileIndex = profileIndex,
                volume = volume,
                pops = pops,
                style = drivingStyle,
                speedInKmh = speedIn,
                obdRpm = rpmIn,
                throttlePct = thrIn,
                linearAccelMs2 = accelIn,
                outPcm = buf
            )
            liveRpm = synthCore.currentRpm
            liveGear = synthCore.currentGear

            try {
                t.write(buf, 0, CHUNK)
            } catch (_: Exception) {
                break
            }
        }
    }
}

object EngineSoundHolder {
    @Volatile
    private var instance: EngineSound? = null

    fun get(ctx: Context): EngineSound {
        return instance ?: synchronized(this) {
            instance ?: EngineSound(ctx.applicationContext).also { instance = it }
        }
    }
}

/**
 * TÂCHE 6 (Optionnelle) : Service de premier plan mediaPlayback (désactivé par défaut).
 * Permet de maintenir le son moteur quand une autre application (Waze/Maps) est au premier plan.
 */
class EngineSoundService : Service() {

    companion object {
        private const val CHANNEL_ID = "autoprodz_engine_sound"
        private const val NOTIF_ID = 4402
        const val ACTION_STOP = "dz.autoprodz.launcher.ACTION_STOP_ENGINE_SOUND"

        fun start(ctx: Context) {
            val intent = Intent(ctx, EngineSoundService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ctx.startForegroundService(intent)
                } else {
                    ctx.startService(intent)
                }
            } catch (_: Exception) {}
        }

        fun stop(ctx: Context) {
            try {
                ctx.stopService(Intent(ctx, EngineSoundService::class.java))
            } catch (_: Exception) {}
        }
    }

    private val shutdownReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            EngineSoundHolder.get(applicationContext).stop()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter(Intent.ACTION_SHUTDOWN)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(shutdownReceiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(shutdownReceiver, filter)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            EngineSoundHolder.get(applicationContext).stop()
            stopSelf()
            return START_NOT_STICKY
        }

        val notif = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (_: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }

        val prefs = getSharedPreferences("autoprodz_launcher", MODE_PRIVATE)
        val style = DrivingStyle.values().find { it.id == prefs.getString("engine_style", "sport") } ?: DrivingStyle.SPORT
        val engine = EngineSoundHolder.get(applicationContext)
        engine.configure(
            prefs.getInt("engine_profile", 5),
            prefs.getInt("engine_vol", 40) / 100f,
            prefs.getBoolean("engine_pops", true),
            style
        )
        if (!engine.running) engine.start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        try { unregisterReceiver(shutdownReceiver) } catch (_: Exception) {}
        val prefs = getSharedPreferences("autoprodz_launcher", MODE_PRIVATE)
        if (!prefs.getBoolean("engine_on", false)) {
            EngineSoundHolder.get(applicationContext).stop()
        }
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Son moteur AutoProdz",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }
        val stopIntent = Intent(this, EngineSoundService::class.java).apply { action = ACTION_STOP }
        val piFlags = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0
        val stopPi = PendingIntent.getService(this, 1, stopIntent, piFlags)

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("Son moteur actif")
            .setContentText("Synthèse temps réel en arrière-plan")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .addAction(android.R.drawable.ic_media_pause, "Arrêter", stopPi)
            .build()
    }
}

/** Fenêtre de réglage du son moteur (réservée à la version PRO). */
object EngineSoundDialog {

    fun show(
        ctx: Context,
        engine: EngineSound,
        prefs: SharedPreferences,
        onBackgroundPermRequest: (() -> Unit)? = null,
        onChange: () -> Unit
    ) {
        val on = prefs.getBoolean("engine_on", false)
        val bg = prefs.getBoolean("engine_bg", false)
        val style = DrivingStyle.values().find { it.id == prefs.getString("engine_style", "sport") } ?: DrivingStyle.SPORT
        engine.drivingStyle = style
        val currentProfile = EngineSound.PROFILES[engine.profileIndex.coerceIn(0, EngineSound.PROFILES.size - 1)]

        val labels = arrayOf(
            "Son moteur : ${if (on) "Activé ✓" else "Désactivé"}",
            "Moteur (${EngineSound.PROFILES.size} profils) : ${currentProfile.name}",
            "Style de conduite : ${style.label}",
            "Volume : ${(engine.volume * 100).toInt()} %",
            "Pétarades au lâcher : ${if (engine.pops) "Oui ✓" else "Non"}",
            "Continuer en arrière-plan : ${if (bg) "Oui ✓" else "Non"}",
            "Essai sans conduire (25 secondes)"
        )
        AlertDialog.Builder(ctx)
            .setTitle("Son moteur")
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> {
                        val n = !on
                        prefs.edit().putBoolean("engine_on", n).apply()
                        if (n) {
                            engine.start()
                            if (bg) EngineSoundService.start(ctx)
                        } else {
                            EngineSoundService.stop(ctx)
                            engine.stop()
                        }
                        onChange()
                        show(ctx, engine, prefs, onBackgroundPermRequest, onChange)
                    }
                    1 -> pick(ctx, engine, prefs, onBackgroundPermRequest, onChange)
                    2 -> {
                        val next = if (style == DrivingStyle.SPORT) DrivingStyle.CALM else DrivingStyle.SPORT
                        engine.drivingStyle = next
                        prefs.edit().putString("engine_style", next.id).apply()
                        onChange()
                        show(ctx, engine, prefs, onBackgroundPermRequest, onChange)
                    }
                    3 -> {
                        val v = when {
                            engine.volume < 0.30f -> 0.40f
                            engine.volume < 0.50f -> 0.60f
                            engine.volume < 0.72f -> 0.80f
                            else -> 0.25f
                        }
                        engine.volume = v
                        prefs.edit().putInt("engine_vol", (v * 100).toInt()).apply()
                        show(ctx, engine, prefs, onBackgroundPermRequest, onChange)
                    }
                    4 -> {
                        engine.pops = !engine.pops
                        prefs.edit().putBoolean("engine_pops", engine.pops).apply()
                        show(ctx, engine, prefs, onBackgroundPermRequest, onChange)
                    }
                    5 -> {
                        val nextBg = !bg
                        prefs.edit().putBoolean("engine_bg", nextBg).apply()
                        if (nextBg) {
                            onBackgroundPermRequest?.invoke()
                            if (prefs.getBoolean("engine_on", false)) EngineSoundService.start(ctx)
                        } else {
                            EngineSoundService.stop(ctx)
                        }
                        show(ctx, engine, prefs, onBackgroundPermRequest, onChange)
                    }
                    6 -> {
                        val wasRunning = engine.running
                        if (!wasRunning) engine.start()
                        engine.startDemo(stopWhenDone = !wasRunning)
                    }
                }
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun pick(
        ctx: Context,
        engine: EngineSound,
        prefs: SharedPreferences,
        onBackgroundPermRequest: (() -> Unit)?,
        onChange: () -> Unit
    ) {
        val names = EngineSound.PROFILES.mapIndexed { i, p ->
            val mark = if (i == engine.profileIndex) "✓ " else ""
            val tag = if (p.isElectric) "Électrique" else "${p.cylinders} cyl · ${p.gearTopKmh.size} vit"
            "$mark${p.name} ($tag)"
        }.toTypedArray()
        AlertDialog.Builder(ctx)
            .setTitle("Choisir le moteur (${EngineSound.PROFILES.size})")
            .setItems(names) { _, i ->
                engine.profileIndex = i
                prefs.edit().putInt("engine_profile", i).apply()
                onChange()
                show(ctx, engine, prefs, onBackgroundPermRequest, onChange)
            }
            .setNegativeButton("Retour") { _, _ -> show(ctx, engine, prefs, onBackgroundPermRequest, onChange) }
            .show()
    }
}
