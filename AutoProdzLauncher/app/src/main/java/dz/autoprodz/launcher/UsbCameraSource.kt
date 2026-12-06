package dz.autoprodz.launcher

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import com.serenegiant.usb.DeviceFilter
import com.serenegiant.usb.USBMonitor
import com.serenegiant.usb.UVCCamera

/**
 * TÂCHE 2 : Source webcam USB (UVC) basée sur org.uvccamera:lib:0.0.13 (Apache-2.0 + libuvc BSD + libusb LGPL .so).
 * Gère permission USB, filtres UVC, branchement à chaud, mode hôte USB absent et résolution 640×480 par défaut.
 */
class UsbCameraSource(
    private val context: Context,
    private val textureView: TextureView,
    private val onStatus: (String) -> Unit
) {
    companion object {
        const val DEFAULT_WIDTH = 640
        const val DEFAULT_HEIGHT = 480
    }

    private val uiHandler = Handler(Looper.getMainLooper())
    private var usbMonitor: USBMonitor? = null
    private var uvcCamera: UVCCamera? = null
    private var previewSurface: Surface? = null
    private var running = false
    private var pendingBlock: USBMonitor.UsbControlBlock? = null

    private val surfaceListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
            val block = pendingBlock
            if (running && block != null && uvcCamera == null) {
                pendingBlock = null
                openCameraOnThread(block)
            }
        }

        override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {}
        override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
            closeCamera()
            return true
        }

        override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
    }

    fun start() {
        stop()
        val pm = context.packageManager
        val hasUsbHost = pm.hasSystemFeature(PackageManager.FEATURE_USB_HOST)
        val usbMgr = context.getSystemService(Context.USB_SERVICE) as? UsbManager
        if (!hasUsbHost || usbMgr == null) {
            onStatus("Ce poste n'est pas en mode hôte USB (OTG indisponible)")
            return
        }

        running = true
        textureView.surfaceTextureListener = surfaceListener
        onStatus("Recherche webcam USB (UVC)…")

        val monitor = USBMonitor(context.applicationContext, object : USBMonitor.OnDeviceConnectListener {
            override fun onAttach(device: UsbDevice?) {
                if (!running || device == null || !isUvcDevice(device)) return
                onStatus("Caméra USB détectée : demande d'autorisation…")
                try {
                    usbMonitor?.requestPermission(device)
                } catch (_: Exception) {
                    onStatus("Erreur permission USB")
                }
            }

            override fun onDettach(device: UsbDevice?) {
                if (!running) return
                closeCamera()
                onStatus("Webcam USB débranchée — en attente de branchement…")
            }

            override fun onConnect(
                device: UsbDevice?,
                ctrlBlock: USBMonitor.UsbControlBlock?,
                createNew: Boolean
            ) {
                if (!running || ctrlBlock == null) return
                if (!textureView.isAvailable) {
                    pendingBlock = ctrlBlock
                    onStatus("Initialisation affichage USB…")
                    return
                }
                openCameraOnThread(ctrlBlock)
            }

            override fun onDisconnect(device: UsbDevice?, ctrlBlock: USBMonitor.UsbControlBlock?) {
                closeCamera()
                if (running) onStatus("Webcam USB déconnectée")
            }

            override fun onCancel(device: UsbDevice?) {
                if (running) onStatus("Autorisation USB refusée par l'utilisateur")
            }
        })

        try {
            val filters = DeviceFilter.getDeviceFilters(context, R.xml.usb_device_filter)
            if (!filters.isNullOrEmpty()) {
                monitor.setDeviceFilter(filters)
            }
        } catch (_: Exception) {}

        usbMonitor = monitor
        try {
            monitor.register()
        } catch (_: Exception) {
            onStatus("Impossible d'activer le moniteur USB")
            return
        }

        // Déclenche la connexion immédiate si une caméra UVC est déjà branchée
        try {
            val existing = monitor.deviceList?.firstOrNull { isUvcDevice(it) }
            if (existing != null) {
                onStatus("Webcam USB prête : demande d'autorisation…")
                monitor.requestPermission(existing)
            } else {
                onStatus("Branchez une webcam USB (UVC 640×480)")
            }
        } catch (_: Exception) {
            onStatus("Branchez une webcam USB (UVC)")
        }
    }

    private fun isUvcDevice(device: UsbDevice): Boolean {
        if (device.deviceClass == UsbConstants.USB_CLASS_VIDEO ||
            (device.deviceClass == UsbConstants.USB_CLASS_MISC && device.deviceSubclass == 2)
        ) {
            return true
        }
        for (i in 0 until device.interfaceCount) {
            if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_VIDEO) {
                return true
            }
        }
        return false
    }

    private fun openCameraOnThread(ctrlBlock: USBMonitor.UsbControlBlock) {
        Thread({
            closeCamera()
            val cam = UVCCamera()
            try {
                cam.open(ctrlBlock)
                try {
                    cam.setPreviewSize(DEFAULT_WIDTH, DEFAULT_HEIGHT, UVCCamera.FRAME_FORMAT_MJPEG)
                } catch (_: Exception) {
                    try {
                        cam.setPreviewSize(DEFAULT_WIDTH, DEFAULT_HEIGHT, UVCCamera.FRAME_FORMAT_YUYV)
                    } catch (_: Exception) {
                        cam.setPreviewSize(
                            UVCCamera.DEFAULT_PREVIEW_WIDTH,
                            UVCCamera.DEFAULT_PREVIEW_HEIGHT,
                            UVCCamera.FRAME_FORMAT_MJPEG
                        )
                    }
                }
                val st = textureView.surfaceTexture
                if (!running || st == null) {
                    cam.destroy()
                    return@Thread
                }
                val surface = Surface(st)
                previewSurface = surface
                cam.setPreviewDisplay(surface)
                cam.startPreview()
                uvcCamera = cam
                val sz = try { cam.previewSize } catch (_: Exception) { null }
                val w = sz?.width ?: DEFAULT_WIDTH
                val h = sz?.height ?: DEFAULT_HEIGHT
                uiHandler.post { onStatus("USB UVC connecté · ${w}×${h}") }
            } catch (_: Exception) {
                try { cam.destroy() } catch (_: Exception) {}
                uiHandler.post { onStatus("Échec d'ouverture de la webcam USB") }
            }
        }, "AutoProdzUsbCam").start()
    }

    private fun closeCamera() {
        try { uvcCamera?.stopPreview() } catch (_: Exception) {}
        try { uvcCamera?.close() } catch (_: Exception) {}
        try { uvcCamera?.destroy() } catch (_: Exception) {}
        uvcCamera = null
        try { previewSurface?.release() } catch (_: Exception) {}
        previewSurface = null
    }

    fun stop() {
        running = false
        pendingBlock = null
        textureView.surfaceTextureListener = null
        closeCamera()
        try { usbMonitor?.unregister() } catch (_: Exception) {}
        try { usbMonitor?.destroy() } catch (_: Exception) {}
        usbMonitor = null
    }
}
