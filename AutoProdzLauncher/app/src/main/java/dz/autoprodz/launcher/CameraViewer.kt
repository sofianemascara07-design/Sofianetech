package dz.autoprodz.launcher

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.min

/* ===========================================================================
 * Caméras Multi-Sources (Wi-Fi MJPEG, RTSP, Webcam USB UVC, Caméra interne Camera2) :
 * affichage plein écran, enregistrement en boucle, verrouillage, miroir, lignes de guidage.
 * Aide visuelle uniquement : ce n'est PAS un système de sécurité (ADAS).
 * ========================================================================= */

/** Extrait les images JPEG d'un flux MJPEG, quelle que soit la façon dont les octets arrivent. */
class MjpegParser(private val onFrame: (ByteArray, Int, Int) -> Unit) {
    private var buf = ByteArray(256 * 1024)
    private var len = 0

    companion object {
        const val MAX = 4 * 1024 * 1024
    }

    fun feed(data: ByteArray, n: Int) {
        if (n <= 0) return
        if (len + n > MAX) {
            len = 0
        }
        if (n > MAX) return
        if (len + n > buf.size) buf = buf.copyOf(max(buf.size * 2, len + n))
        System.arraycopy(data, 0, buf, len, n)
        len += n
        var pos = 0
        while (true) {
            val s = indexOf(0xFF, 0xD8, pos)
            if (s < 0) {
                pos = max(0, len - 1)
                break
            }
            val e = indexOf(0xFF, 0xD9, s + 2)
            if (e < 0) {
                pos = s
                break
            }
            onFrame(buf, s, e + 2 - s)
            pos = e + 2
        }
        if (pos > 0) {
            System.arraycopy(buf, pos, buf, 0, len - pos)
            len -= pos
        }
    }

    private fun indexOf(a: Int, b: Int, from: Int): Int {
        var i = from
        while (i < len - 1) {
            if ((buf[i].toInt() and 0xFF) == a && (buf[i + 1].toInt() and 0xFF) == b) return i
            i++
        }
        return -1
    }
}

/** Connexion HTTP à une caméra MJPEG, avec reconnexion automatique. */
class MjpegStream(
    private val url: String,
    private val onFrame: (ByteArray, Int, Int) -> Unit,
    private val onStatus: (String) -> Unit
) {
    @Volatile private var running = false
    @Volatile private var conn: HttpURLConnection? = null

    fun start() {
        if (running) return
        running = true
        Thread { run() }.start()
    }

    fun stop() {
        running = false
        try { conn?.disconnect() } catch (_: Exception) {}
    }

    private fun run() {
        var wait = 1000L
        while (running) {
            try {
                onStatus("Connexion…")
                val u = URL(url)
                val c = u.openConnection() as HttpURLConnection
                conn = c
                c.connectTimeout = 5000
                c.readTimeout = 8000
                u.userInfo?.let {
                    c.setRequestProperty(
                        "Authorization",
                        "Basic " + Base64.encodeToString(it.toByteArray(), Base64.NO_WRAP)
                    )
                }
                val parser = MjpegParser(onFrame)
                var first = true
                c.inputStream.use { ins ->
                    val b = ByteArray(16384)
                    while (running) {
                        val n = ins.read(b)
                        if (n < 0) break
                        if (first) {
                            onStatus("Connecté")
                            first = false
                            wait = 1000L
                        }
                        parser.feed(b, n)
                    }
                }
            } catch (_: Exception) {
                if (running) onStatus("Pas de signal : nouvelle tentative…")
            } finally {
                try { conn?.disconnect() } catch (_: Exception) {}
            }
            var slept = 0L
            while (running && slept < wait) {
                try { Thread.sleep(200) } catch (_: InterruptedException) { return }
                slept += 200
            }
            wait = min(wait * 2, 8000L)
        }
    }
}

/** Enregistrement en boucle par segments, avec verrouillage et plafond d'espace. */
class CamRecorder(
    private val dir: File,
    private val segmentMs: Long = 3 * 60_000L,
    private val capBytes: Long = 2L * 1024 * 1024 * 1024
) {
    companion object {
        const val MIN_FREE = 300L * 1024 * 1024

        /** Supprime les plus anciens segments non verrouillés jusqu'à passer sous le plafond. */
        fun enforceCap(dir: File, cap: Long) {
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".mjpg") } ?: return
            var total = files.sumOf { it.length() }
            val deletable = files.filter { !it.name.startsWith("LOCK_") }
                .sortedWith(compareBy({ it.lastModified() }, { it.name }))
            for (f in deletable) {
                if (total <= cap) break
                total -= f.length()
                f.delete()
            }
        }
    }

    private var out: FileOutputStream? = null
    private var file: File? = null
    private var lastClosed: File? = null
    private var segStart = 0L
    private var lockCurrent = false
    private val fmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    @Volatile var recording = false
        private set

    @Synchronized fun start(): Boolean {
        if (!dir.exists() && !dir.mkdirs()) return false
        if (dir.usableSpace < MIN_FREE) return false
        recording = true
        openSegment()
        if (out == null) recording = false
        return recording
    }

    @Synchronized fun write(b: ByteArray, off: Int, len: Int) {
        if (!recording) return
        if (out == null || System.currentTimeMillis() - segStart >= segmentMs) {
            closeSegment()
            enforceCap(dir, capBytes)
            if (dir.usableSpace < MIN_FREE) {
                recording = false
                return
            }
            openSegment()
        }
        try {
            out?.write(b, off, len)
        } catch (_: Exception) {
            recording = false
            closeSegment()
        }
    }

    /** Garde la séquence en cours et la précédente : elles ne seront jamais effacées par la boucle. */
    @Synchronized fun lock() {
        lockCurrent = true
        lastClosed?.let { f ->
            if (f.exists()) f.renameTo(File(dir, "LOCK_" + f.name))
            lastClosed = null
        }
    }

    @Synchronized fun stop() {
        recording = false
        closeSegment()
    }

    private fun openSegment() {
        val f = File(dir, "cam_${fmt.format(Date())}.mjpg")
        out = try { FileOutputStream(f) } catch (_: Exception) { null }
        file = if (out != null) f else null
        segStart = System.currentTimeMillis()
        lockCurrent = false
    }

    private fun closeSegment() {
        try { out?.close() } catch (_: Exception) {}
        out = null
        val f = file
        if (f != null) {
            if (lockCurrent) {
                f.renameTo(File(dir, "LOCK_" + f.name))
                lastClosed = null
            } else {
                lastClosed = f
            }
        }
        file = null
        lockCurrent = false
    }
}

/** Lignes de guidage pour la marche arrière (aide visuelle, sans calibrage). */
class GuideView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 6f
        style = Paint.Style.STROKE
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        p.color = Color.argb(200, 255, 255, 255)
        c.drawLine(w * 0.22f, h, w * 0.40f, h * 0.45f, p)
        c.drawLine(w * 0.78f, h, w * 0.60f, h * 0.45f, p)
        val marks = listOf(0.85f to Color.GREEN, 0.68f to Color.YELLOW, 0.52f to Color.RED)
        for ((y, col) in marks) {
            val t = (y - 0.45f) / 0.55f
            val xl = w * (0.40f - 0.18f * t)
            val xr = w * (0.60f + 0.18f * t)
            p.color = col
            c.drawLine(xl, h * y, xr, h * y, p)
        }
    }
}

class CameraActivity : Activity() {

    companion object {
        private const val REQ_INTERNAL_CAM_PERMS = 301
        private const val REQ_AUDIO_REC_PERM = 302
    }

    private lateinit var image: ImageView
    private lateinit var textureView: TextureView
    private lateinit var status: TextView
    private lateinit var guides: GuideView
    private lateinit var btnRec: Button
    private val prefs by lazy { getSharedPreferences("autoprodz_launcher", MODE_PRIVATE) }
    private val ui = Handler(Looper.getMainLooper())
    private val busy = AtomicBoolean(false)

    private var stream: MjpegStream? = null
    private var recorder: CamRecorder? = null
    private var rtspSource: RtspCameraSource? = null
    private var usbSource: UsbCameraSource? = null
    private var internalCam: InternalCameraController? = null

    private var cm: ConnectivityManager? = null
    private var netCb: ConnectivityManager.NetworkCallback? = null
    private var frames = 0
    private var fpsTs = 0L
    private var statusText = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!LicenseManager.isPro(this)) {
            Toast.makeText(this, "Fonction réservée à la version PRO", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        handleUsbAttachIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleUsbAttachIntent(intent)
    }

    private fun handleUsbAttachIntent(i: Intent?) {
        if (i?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            prefs.edit().putString("cam_source_type", CameraSourceType.USB.id).apply()
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val mirror = prefs.getBoolean("cam_mirror", false)

        image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            scaleX = if (mirror) -1f else 1f
        }
        textureView = TextureView(this).apply {
            visibility = View.GONE
            scaleX = if (mirror) -1f else 1f
        }
        guides = GuideView(this).apply {
            visibility = if (prefs.getBoolean("cam_guides", false)) View.VISIBLE else View.GONE
        }
        status = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 15f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(0x88000000.toInt())
        }
        val warn = TextView(this).apply {
            text = "Aide visuelle uniquement : gardez votre vigilance"
            setTextColor(Color.LTGRAY)
            textSize = 12f
            setPadding(dp(12), dp(4), dp(12), dp(4))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setBackgroundColor(0x99000000.toInt())
        }
        fun btn(t: String, a: () -> Unit) = Button(this).apply {
            text = t
            setOnClickListener { a() }
        }
        btnRec = btn("● REC") { toggleRec() }
        listOf(
            btn("Réglages") { showSettings() },
            btnRec,
            btn("Verrouiller") { lockSeq() },
            btn("Miroir") { toggleMirror() },
            btn("Guides") { toggleGuides() },
            btn("Fermer") { finish() }
        ).forEach { bar.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }

        root.addView(image, FrameLayout.LayoutParams(-1, -1))
        root.addView(textureView, FrameLayout.LayoutParams(-1, -1))
        root.addView(guides, FrameLayout.LayoutParams(-1, -1))
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
        root.addView(warn, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply { bottomMargin = dp(64) })
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        if (!::image.isInitialized) return
        startActiveSource()
    }

    override fun onStop() {
        super.onStop()
        stopAllSources()
    }

    private fun currentSourceType(): CameraSourceType =
        CameraSourceType.fromId(prefs.getString("cam_source_type", CameraSourceType.MJPEG.id))

    private fun stopAllSources() {
        stream?.stop()
        stream = null
        recorder?.stop()
        recorder = null
        rtspSource?.stop()
        rtspSource = null
        usbSource?.stop()
        usbSource = null
        internalCam?.stop()
        internalCam = null
        if (::btnRec.isInitialized) btnRec.text = "● REC"
        unbindWifi()
    }

    private fun startActiveSource() {
        stopAllSources()
        val type = currentSourceType()
        val useTexture = (type != CameraSourceType.MJPEG)
        image.visibility = if (useTexture) View.GONE else View.VISIBLE
        textureView.visibility = if (useTexture) View.VISIBLE else View.GONE

        // bindProcessToNetwork ne s'applique qu'aux sources réseau (MJPEG et RTSP)
        if (type.isNetwork()) {
            bindWifi()
        }

        when (type) {
            CameraSourceType.MJPEG -> {
                val url = prefs.getString("cam_url", "") ?: ""
                if (url.isBlank()) {
                    setStatus("Aucune caméra MJPEG configurée")
                    showSettings()
                } else {
                    startStream(url)
                }
            }
            CameraSourceType.RTSP -> {
                val url = prefs.getString("cam_rtsp_url", "") ?: ""
                if (url.isBlank()) {
                    setStatus("Aucune adresse RTSP configurée")
                    showSettings()
                } else {
                    rtspSource = RtspCameraSource(this, textureView) { s -> setStatus(s) }.also {
                        it.start(url)
                    }
                }
            }
            CameraSourceType.USB -> {
                usbSource = UsbCameraSource(this, textureView) { s -> setStatus(s) }.also {
                    it.start()
                }
            }
            CameraSourceType.INTERNAL -> {
                val cams = InternalCameraController.listCameras(this)
                if (cams.isEmpty()) {
                    setStatus("Aucune caméra exposée par ce poste")
                    return
                }
                if (!hasPerm(Manifest.permission.CAMERA)) {
                    setStatus("Permission caméra requise…")
                    if (Build.VERSION.SDK_INT >= 23) {
                        requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_INTERNAL_CAM_PERMS)
                    }
                    return
                }
                val camId = prefs.getString("cam_internal_id", cams.first().id)
                val audioOn = prefs.getBoolean("cam_internal_audio", false) && hasPerm(Manifest.permission.RECORD_AUDIO)
                val dir = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir, "AutoProdzCam")
                internalCam = InternalCameraController(
                    context = this,
                    textureView = textureView,
                    recordDir = dir,
                    onStatus = { s -> setStatus(s) },
                    onRecState = { rec -> btnRec.text = if (rec) "■ STOP" else "● REC" }
                ).also {
                    it.start(camId, audioOn)
                }
            }
        }
    }

    private fun hasPerm(permission: String): Boolean {
        if (Build.VERSION.SDK_INT < 23) return true
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            REQ_INTERNAL_CAM_PERMS -> {
                if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                    startActiveSource()
                } else {
                    setStatus("Permission caméra refusée")
                }
            }
            REQ_AUDIO_REC_PERM -> {
                if (grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
                    prefs.edit().putBoolean("cam_internal_audio", false).apply()
                    Toast.makeText(this, "Micro refusé : enregistrement sans audio", Toast.LENGTH_SHORT).show()
                }
                startInternalRecordingNow()
            }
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
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    private fun setStatus(s: String) {
        statusText = s
        ui.post { status.text = s }
    }

    private fun startStream(url: String) {
        stream?.stop()
        val full = if (url.contains("://")) url else "http://$url"
        stream = MjpegStream(full, { b, off, len ->
            recorder?.write(b, off, len)
            if (busy.compareAndSet(false, true)) {
                val bmp = BitmapFactory.decodeByteArray(b, off, len)
                if (bmp == null) busy.set(false) else ui.post {
                    image.setImageBitmap(bmp)
                    busy.set(false)
                    countFrame()
                }
            }
        }, { s -> setStatus(s) }).also { it.start() }
    }

    private fun countFrame() {
        frames++
        val now = System.currentTimeMillis()
        if (now - fpsTs >= 1000) {
            status.text = "Connecté · $frames img/s" + if (recorder?.recording == true) " · ENREGISTREMENT" else ""
            frames = 0
            fpsTs = now
        }
    }

    private fun toggleRec() {
        val type = currentSourceType()
        when (type) {
            CameraSourceType.MJPEG -> {
                val r = recorder
                if (r != null && r.recording) {
                    r.stop()
                    recorder = null
                    btnRec.text = "● REC"
                    Toast.makeText(this, "Enregistrement arrêté", Toast.LENGTH_SHORT).show()
                    return
                }
                val dir = File(getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir, "AutoProdzCam")
                val n = CamRecorder(dir)
                if (n.start()) {
                    recorder = n
                    btnRec.text = "■ STOP"
                    Toast.makeText(this, "Enregistrement en boucle démarré", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Impossible d'enregistrer (espace insuffisant ?)", Toast.LENGTH_LONG).show()
                }
            }
            CameraSourceType.INTERNAL -> {
                val ic = internalCam
                if (ic == null) {
                    Toast.makeText(this, "Caméra interne non active", Toast.LENGTH_SHORT).show()
                    return
                }
                if (ic.recording) {
                    ic.stopRecording()
                    btnRec.text = "● REC"
                    Toast.makeText(this, "Enregistrement MP4 arrêté", Toast.LENGTH_SHORT).show()
                    return
                }
                val wantAudio = prefs.getBoolean("cam_internal_audio", false)
                if (wantAudio && !hasPerm(Manifest.permission.RECORD_AUDIO) && Build.VERSION.SDK_INT >= 23) {
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO_REC_PERM)
                    return
                }
                startInternalRecordingNow()
            }
            CameraSourceType.RTSP -> {
                Toast.makeText(this, "RTSP : affichage uniquement (pas d'enregistrement)", Toast.LENGTH_SHORT).show()
            }
            CameraSourceType.USB -> {
                Toast.makeText(this, "Webcam USB : affichage en direct", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun startInternalRecordingNow() {
        val ic = internalCam ?: return
        val audio = prefs.getBoolean("cam_internal_audio", false) && hasPerm(Manifest.permission.RECORD_AUDIO)
        if (ic.startRecording(audio)) {
            btnRec.text = "■ STOP"
            Toast.makeText(this, "Enregistrement MP4 (3 min/segment) démarré", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Impossible d'enregistrer (300 Mo libres min.)", Toast.LENGTH_LONG).show()
        }
    }

    private fun lockSeq() {
        val type = currentSourceType()
        when (type) {
            CameraSourceType.MJPEG -> {
                val r = recorder
                if (r != null && r.recording) {
                    r.lock()
                    Toast.makeText(this, "Séquence verrouillée", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Lancez d'abord l'enregistrement", Toast.LENGTH_SHORT).show()
                }
            }
            CameraSourceType.INTERNAL -> {
                val ic = internalCam
                if (ic != null && ic.lockSequence()) {
                    Toast.makeText(this, "Séquence MP4 verrouillée (LOCK_)", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Lancez d'abord l'enregistrement", Toast.LENGTH_SHORT).show()
                }
            }
            else -> Toast.makeText(this, "Verrouillage réservé à l'enregistrement", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleMirror() {
        val m = !prefs.getBoolean("cam_mirror", false)
        prefs.edit().putBoolean("cam_mirror", m).apply()
        val sx = if (m) -1f else 1f
        image.scaleX = sx
        textureView.scaleX = sx
    }

    private fun toggleGuides() {
        val g = !prefs.getBoolean("cam_guides", false)
        prefs.edit().putBoolean("cam_guides", g).apply()
        guides.visibility = if (g) View.VISIBLE else View.GONE
    }

    private fun showSettings() {
        val currentType = currentSourceType()
        val cams = InternalCameraController.listCameras(this)
        val savedCamId = prefs.getString("cam_internal_id", cams.firstOrNull()?.id ?: "")

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
        }

        box.addView(TextView(this).apply {
            text = "Source vidéo :"
            textSize = 14f
        })

        val srcGroup = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val srcButtons = mutableMapOf<CameraSourceType, RadioButton>()
        CameraSourceType.values().forEach { t ->
            val rb = RadioButton(this).apply {
                text = t.label
                id = View.generateViewId()
            }
            srcButtons[t] = rb
            srcGroup.addView(rb)
        }
        srcButtons[currentType]?.isChecked = true
        box.addView(srcGroup)

        val mjpegUrl = EditText(this).apply {
            hint = "http://adresse:port/flux (MJPEG)"
            setText(prefs.getString("cam_url", ""))
            setSingleLine(true)
        }
        val rtspUrl = EditText(this).apply {
            hint = "rtsp://utilisateur:mdp@ip:554/stream1"
            setText(prefs.getString("cam_rtsp_url", ""))
            setSingleLine(true)
        }
        val wifi = CheckBox(this).apply {
            text = "Forcer le Wi-Fi caméra (sources réseau MJPEG/RTSP uniquement)"
            isChecked = prefs.getBoolean("cam_wifi", true)
        }

        box.addView(TextView(this).apply {
            text = "\nURL MJPEG Wi-Fi :"
            textSize = 12f
        })
        box.addView(mjpegUrl)
        box.addView(TextView(this).apply {
            text = "URL RTSP (identifiants dans l'URL) :"
            textSize = 12f
        })
        box.addView(rtspUrl)
        box.addView(wifi)

        // Section Caméras internes Camera2
        box.addView(TextView(this).apply {
            text = "\nCaméras internes du poste (Camera2) :"
            textSize = 12f
        })
        val camGroup = RadioGroup(this).apply { orientation = RadioGroup.VERTICAL }
        val camIdMap = mutableMapOf<Int, String>()
        if (cams.isEmpty()) {
            box.addView(TextView(this).apply {
                text = "Aucune caméra exposée par ce poste"
                setTextColor(Color.GRAY)
                textSize = 12f
            })
        } else {
            cams.forEach { c ->
                val rb = RadioButton(this).apply {
                    text = c.label
                    id = View.generateViewId()
                    isChecked = (c.id == savedCamId)
                }
                camIdMap[rb.id] = c.id
                camGroup.addView(rb)
            }
            box.addView(camGroup)
        }

        val audioCheck = CheckBox(this).apply {
            text = "Enregistrer l'audio micro (désactivé par défaut)"
            isChecked = prefs.getBoolean("cam_internal_audio", false)
        }
        box.addView(audioCheck)

        val scroll = ScrollView(this).apply { addView(box) }

        AlertDialog.Builder(this)
            .setTitle("Réglages Caméras")
            .setView(scroll)
            .setPositiveButton("Enregistrer") { _, _ ->
                val chosenType = srcButtons.entries.firstOrNull { it.value.isChecked }?.key ?: CameraSourceType.MJPEG
                val chosenCamId = camIdMap[camGroup.checkedRadioButtonId] ?: cams.firstOrNull()?.id ?: ""
                prefs.edit()
                    .putString("cam_source_type", chosenType.id)
                    .putString("cam_url", mjpegUrl.text.toString().trim())
                    .putString("cam_rtsp_url", rtspUrl.text.toString().trim())
                    .putBoolean("cam_wifi", wifi.isChecked)
                    .putString("cam_internal_id", chosenCamId)
                    .putBoolean("cam_internal_audio", audioCheck.isChecked)
                    .apply()
                startActiveSource()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    /** Les caméras Wi-Fi créent leur propre réseau sans Internet : on force le trafic vers ce réseau. */
    private fun bindWifi() {
        if (Build.VERSION.SDK_INT < 23 || !prefs.getBoolean("cam_wifi", true)) return
        try {
            val c = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            cm = c
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    c.bindProcessToNetwork(network)
                }
            }
            netCb = cb
            c.requestNetwork(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
                cb
            )
        } catch (_: Exception) {}
    }

    private fun unbindWifi() {
        if (Build.VERSION.SDK_INT < 23) return
        try { cm?.bindProcessToNetwork(null) } catch (_: Exception) {}
        try { netCb?.let { cm?.unregisterNetworkCallback(it) } } catch (_: Exception) {}
        netCb = null
    }
}
