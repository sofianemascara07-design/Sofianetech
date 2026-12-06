package dz.autoprodz.launcher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Size
import android.view.Surface
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

enum class CameraSourceType(val id: String, val label: String) {
    MJPEG("mjpeg", "Wi-Fi MJPEG (HTTP)"),
    RTSP("rtsp", "Caméra IP RTSP"),
    USB("usb", "Webcam USB (UVC)"),
    INTERNAL("internal", "Caméra interne du poste");

    fun isNetwork(): Boolean = (this == MJPEG || this == RTSP)

    companion object {
        fun fromId(id: String?): CameraSourceType =
            values().find { it.id == id } ?: MJPEG
    }
}

data class InternalCamInfo(
    val id: String,
    val label: String
)

/**
 * TÂCHE 1 : Lecteur RTSP (ExoPlayer Media3) avec identifiants dans l'URL,
 * reconnexion automatique exponentielle et affichage uniquement (pas d'enregistrement).
 */
@OptIn(UnstableApi::class)
class RtspCameraSource(
    private val context: Context,
    private val textureView: TextureView,
    private val onStatus: (String) -> Unit
) {
    private val uiHandler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var activeUrl: String = ""
    private var running = false
    private var retryDelayMs = 1200L
    private var useTcpNext = false

    private val retryRunnable = Runnable {
        if (running && activeUrl.isNotBlank()) {
            connectInternal(activeUrl)
        }
    }

    fun start(rawUrl: String) {
        val url = if (rawUrl.contains("://")) rawUrl.trim() else "rtsp://${rawUrl.trim()}"
        stop()
        activeUrl = url
        running = true
        retryDelayMs = 1200L
        useTcpNext = false
        connectInternal(url)
    }

    private fun connectInternal(url: String) {
        if (!running) return
        uiHandler.removeCallbacks(retryRunnable)
        releasePlayer()
        onStatus("Connexion RTSP…")
        try {
            val factory = RtspMediaSource.Factory()
                .setForceUseRtpTcp(useTcpNext)
                .setTimeoutMs(6000L)

            val exo = ExoPlayer.Builder(context.applicationContext)
                .setMediaSourceFactory(factory)
                .build()

            exo.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (!running) return
                    when (playbackState) {
                        Player.STATE_BUFFERING -> onStatus("Flux RTSP en tampon…")
                        Player.STATE_READY -> {
                            retryDelayMs = 1200L
                            onStatus("RTSP connecté (affichage uniquement)")
                        }
                        Player.STATE_ENDED -> scheduleRetry("Flux RTSP terminé : reconnexion…")
                        else -> {}
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (!running) return
                    useTcpNext = !useTcpNext
                    scheduleRetry("Signal RTSP perdu : nouvelle tentative…")
                }
            })

            exo.setVideoTextureView(textureView)
            exo.setMediaSource(factory.createMediaSource(MediaItem.fromUri(url)))
            exo.playWhenReady = true
            exo.prepare()
            player = exo
        } catch (_: Exception) {
            scheduleRetry("Erreur RTSP : reconnexion…")
        }
    }

    private fun scheduleRetry(msg: String) {
        if (!running) return
        onStatus(msg)
        val delay = retryDelayMs
        retryDelayMs = min(retryDelayMs * 2L, 8000L)
        uiHandler.removeCallbacks(retryRunnable)
        uiHandler.postDelayed(retryRunnable, delay)
    }

    private fun releasePlayer() {
        try {
            player?.clearVideoTextureView(textureView)
            player?.stop()
            player?.release()
        } catch (_: Exception) {}
        player = null
    }

    fun stop() {
        running = false
        uiHandler.removeCallbacks(retryRunnable)
        releasePlayer()
    }
}

/**
 * TÂCHE 3 : Caméras internes du poste via Camera2 (aperçu TextureView + enregistrement MP4 H.264 en boucle 3 min).
 */
class InternalCameraController(
    private val context: Context,
    private val textureView: TextureView,
    private val recordDir: File,
    private val onStatus: (String) -> Unit,
    private val onRecState: (Boolean) -> Unit
) {
    companion object {
        const val SEGMENT_MS = 3 * 60_000
        const val CAP_BYTES = 2L * 1024 * 1024 * 1024
        const val MIN_FREE = 300L * 1024 * 1024

        fun listCameras(context: Context): List<InternalCamInfo> {
            return try {
                val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                    ?: return emptyList()
                cm.cameraIdList.map { id ->
                    val chars = cm.getCameraCharacteristics(id)
                    val facing = when (chars.get(CameraCharacteristics.LENS_FACING)) {
                        CameraCharacteristics.LENS_FACING_BACK -> "Arrière"
                        CameraCharacteristics.LENS_FACING_FRONT -> "Avant"
                        CameraCharacteristics.LENS_FACING_EXTERNAL -> "Externe"
                        else -> "Caméra"
                    }
                    InternalCamInfo(id, "ID $id ($facing)")
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        fun enforceMp4Cap(dir: File, cap: Long = CAP_BYTES) {
            val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".mp4") } ?: return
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

    private val uiHandler = Handler(Looper.getMainLooper())
    private var bgThread: HandlerThread? = null
    private var bgHandler: Handler? = null
    private var cameraManager: CameraManager? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewSurface: Surface? = null
    private var mediaRecorder: MediaRecorder? = null

    private var activeCamId: String = ""
    private var previewSize: Size = Size(1280, 720)
    private var withAudio: Boolean = false
    private var running = false
    private var currentFile: File? = null
    private var lastClosedFile: File? = null
    private var lockCurrent = false
    private val fmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    @Volatile
    var recording: Boolean = false
        private set

    private val surfaceListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            if (running && cameraDevice == null) {
                openSelectedCamera()
            }
        }

        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean = true
        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
    }

    fun start(preferredId: String?, recordAudio: Boolean) {
        stop()
        withAudio = recordAudio
        val cams = listCameras(context)
        if (cams.isEmpty()) {
            onStatus("Aucune caméra exposée par ce poste")
            return
        }
        activeCamId = if (!preferredId.isNullOrBlank() && cams.any { it.id == preferredId }) {
            preferredId
        } else {
            cams.first().id
        }
        running = true
        bgThread = HandlerThread("AutoProdzCam2").apply { start() }
        bgHandler = Handler(bgThread!!.looper)
        textureView.surfaceTextureListener = surfaceListener

        if (textureView.isAvailable) {
            openSelectedCamera()
        } else {
            onStatus("Préparation caméra interne ($activeCamId)…")
        }
    }

    @SuppressLint("MissingPermission")
    private fun openSelectedCamera() {
        val h = bgHandler ?: return
        try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            if (cm == null) {
                onStatus("Aucune caméra exposée par ce poste")
                return
            }
            cameraManager = cm
            previewSize = chooseSize(cm, activeCamId)
            onStatus("Ouverture caméra interne $activeCamId…")
            cm.openCamera(activeCamId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (!running) {
                        camera.close()
                        return
                    }
                    cameraDevice = camera
                    startPreviewSession()
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                    onStatus("Caméra interne déconnectée")
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    if (cameraDevice === camera) cameraDevice = null
                    onStatus("Erreur Camera2 (code $error)")
                }
            }, h)
        } catch (_: SecurityException) {
            onStatus("Permission caméra requise")
        } catch (_: Exception) {
            onStatus("Impossible d'ouvrir la caméra interne")
        }
    }

    private fun chooseSize(cm: CameraManager, id: String): Size {
        return try {
            val map = cm.getCameraCharacteristics(id)
                .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val sizes = map?.getOutputSizes(SurfaceTexture::class.java) ?: return Size(1280, 720)
            sizes.filter { it.width <= 1280 && it.height <= 720 }
                .minByOrNull { abs(it.width - 1280) + abs(it.height - 720) }
                ?: sizes.firstOrNull()
                ?: Size(1280, 720)
        } catch (_: Exception) {
            Size(1280, 720)
        }
    }

    @Suppress("DEPRECATION")
    private fun startPreviewSession() {
        val cam = cameraDevice ?: return
        val st = textureView.surfaceTexture ?: return
        val h = bgHandler ?: return
        closeSessionOnly()

        st.setDefaultBufferSize(previewSize.width, previewSize.height)
        val pSurf = Surface(st)
        previewSurface = pSurf

        val recSurf = if (recording) prepareRecorderSurface() else null
        val outputs = if (recSurf != null) listOf(pSurf, recSurf) else listOf(pSurf)
        val template = if (recSurf != null) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW

        try {
            cam.createCaptureSession(outputs, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (!running || cameraDevice == null) {
                        session.close()
                        return
                    }
                    captureSession = session
                    try {
                        val req = cam.createCaptureRequest(template).apply {
                            addTarget(pSurf)
                            if (recSurf != null) addTarget(recSurf)
                            set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
                        }.build()
                        session.setRepeatingRequest(req, null, h)
                        if (recSurf != null) {
                            mediaRecorder?.start()
                            onStatus("Caméra $activeCamId · MP4 ENREGISTREMENT")
                            notifyRec(true)
                        } else {
                            onStatus("Caméra $activeCamId · ${previewSize.width}×${previewSize.height}")
                        }
                    } catch (_: Exception) {
                        if (recording) {
                            stopRecorderInternal()
                            recording = false
                            notifyRec(false)
                        }
                        onStatus("Erreur flux Camera2")
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    if (recording) {
                        stopRecorderInternal()
                        recording = false
                        notifyRec(false)
                    }
                    onStatus("Configuration Camera2 échouée")
                }
            }, h)
        } catch (_: Exception) {
            onStatus("Session Camera2 indisponible")
        }
    }

    private fun prepareRecorderSurface(): Surface? {
        if (!recordDir.exists() && !recordDir.mkdirs()) return null
        enforceMp4Cap(recordDir, CAP_BYTES)
        if (recordDir.usableSpace < MIN_FREE) {
            uiHandler.post { onStatus("Espace libre < 300 Mo : enregistrement stoppé") }
            return null
        }
        val outFile = File(recordDir, "cam_${fmt.format(Date())}.mp4")
        val mr = if (Build.VERSION.SDK_INT >= 31) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return try {
            if (withAudio) {
                mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            }
            mr.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setOutputFile(outFile.absolutePath)
            mr.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            mr.setVideoEncodingBitRate(4_500_000)
            mr.setVideoFrameRate(30)
            mr.setVideoSize(previewSize.width, previewSize.height)
            if (withAudio) {
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                mr.setAudioSamplingRate(44100)
                mr.setAudioEncodingBitRate(96000)
            }
            mr.setMaxDuration(SEGMENT_MS)
            mr.setOnInfoListener { _, what, _ ->
                if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED && recording) {
                    bgHandler?.post { rotateSegment() }
                }
            }
            mr.prepare()
            mediaRecorder = mr
            currentFile = outFile
            lockCurrent = false
            mr.surface
        } catch (_: Exception) {
            try { mr.reset(); mr.release() } catch (_: Exception) {}
            mediaRecorder = null
            outFile.delete()
            null
        }
    }

    fun startRecording(recordAudio: Boolean): Boolean {
        if (!running || cameraDevice == null) return false
        if (!recordDir.exists() && !recordDir.mkdirs()) return false
        if (recordDir.usableSpace < MIN_FREE) return false
        withAudio = recordAudio
        recording = true
        bgHandler?.post { startPreviewSession() }
        return true
    }

    fun stopRecording() {
        if (!recording) return
        recording = false
        bgHandler?.post {
            stopRecorderInternal()
            if (running && cameraDevice != null) startPreviewSession()
            notifyRec(false)
        }
    }

    private fun rotateSegment() {
        if (!recording) return
        stopRecorderInternal()
        enforceMp4Cap(recordDir, CAP_BYTES)
        if (recordDir.usableSpace < MIN_FREE) {
            recording = false
            notifyRec(false)
            if (running && cameraDevice != null) startPreviewSession()
            onStatus("Espace insuffisant (< 300 Mo)")
            return
        }
        if (running && cameraDevice != null) startPreviewSession()
    }

    fun lockSequence(): Boolean {
        if (!recording) return false
        lockCurrent = true
        lastClosedFile?.let { f ->
            if (f.exists()) f.renameTo(File(recordDir, "LOCK_${f.name}"))
            lastClosedFile = null
        }
        return true
    }

    private fun stopRecorderInternal() {
        try { mediaRecorder?.stop() } catch (_: Exception) {}
        try { mediaRecorder?.reset(); mediaRecorder?.release() } catch (_: Exception) {}
        mediaRecorder = null
        val f = currentFile
        if (f != null && f.exists()) {
            if (lockCurrent) {
                f.renameTo(File(recordDir, "LOCK_${f.name}"))
                lastClosedFile = null
            } else {
                lastClosedFile = f
            }
        }
        currentFile = null
        lockCurrent = false
    }

    private fun notifyRec(rec: Boolean) {
        uiHandler.post { onRecState(rec) }
    }

    private fun closeSessionOnly() {
        try { captureSession?.close() } catch (_: Exception) {}
        captureSession = null
        try { previewSurface?.release() } catch (_: Exception) {}
        previewSurface = null
    }

    fun stop() {
        running = false
        recording = false
        stopRecorderInternal()
        closeSessionOnly()
        try { cameraDevice?.close() } catch (_: Exception) {}
        cameraDevice = null
        textureView.surfaceTextureListener = null
        try {
            bgThread?.quitSafely()
        } catch (_: Exception) {}
        bgThread = null
        bgHandler = null
        notifyRec(false)
    }
}
