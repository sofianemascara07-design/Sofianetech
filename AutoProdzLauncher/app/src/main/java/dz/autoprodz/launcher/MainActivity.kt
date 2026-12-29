package dz.autoprodz.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.SearchManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.roundToInt
import kotlin.math.sqrt

class MainActivity : Activity(), SensorEventListener {

    data class AppItem(
        val label: String,
        val pkg: String,
        val icon: Drawable,
        val intent: Intent
    )

    private val prefs by lazy { getSharedPreferences("autoprodz_launcher", MODE_PRIVATE) }
    private val uiHandler = Handler(Looper.getMainLooper())

    // Root & Layout Containers (thématisables + profils tablettes)
    private lateinit var rootCockpit: FrameLayout
    private var liveThemeView: LiveThemeBackgroundView? = null
    private lateinit var cockpitHome: LinearLayout
    private lateinit var colLeft: LinearLayout
    private lateinit var colCenter: LinearLayout
    private lateinit var colRight: LinearLayout
    private lateinit var dockBar: LinearLayout
    private lateinit var appDrawer: LinearLayout
    private lateinit var tvDrawerTitle: TextView

    // Cockpit Header
    private lateinit var btnApBrand: LinearLayout
    private lateinit var tvApBrandSub: TextView
    private lateinit var cardClock: LinearLayout
    private lateinit var clockAccentBar: View
    private lateinit var clock: TextView
    private lateinit var dateView: TextView
    private lateinit var tvWifiStatus: TextView
    private lateinit var ivWifi: ImageView
    private lateinit var tvBtStatus: TextView
    private lateinit var ivBt: ImageView
    private lateinit var btnObd: LinearLayout
    private lateinit var ivObd: ImageView
    private lateinit var tvObdStatus: TextView
    private lateinit var btnTheme: LinearLayout
    private lateinit var ivTheme: ImageView
    private lateinit var tvThemeBadge: TextView
    private lateinit var btnDayNight: LinearLayout
    private lateinit var tvDayNight: TextView
    private lateinit var btnLspiMonitor: LinearLayout
    private lateinit var tvLspiBadge: TextView
    private lateinit var btnVoiceAi: LinearLayout
    private lateinit var ivVoice: ImageView
    private lateinit var tvVoiceBadge: TextView
    private lateinit var btnHeroVoiceAi: LinearLayout
    private lateinit var ivHeroVoice: ImageView
    private lateinit var tvHeroVoiceBadge: TextView
    private lateinit var boxTripTotal: LinearLayout
    private lateinit var tvTripKm: TextView
    private lateinit var tvTotalKm: TextView
    private var lspiOverlay: LspiFloatingOverlay? = null

    // Left Column
    private lateinit var cardSpeed: LinearLayout
    private lateinit var homeSpeedDial: HomeSpeedDialView
    private lateinit var tvSpeedValue: TextView
    private lateinit var tvRpmValue: TextView
    private lateinit var cardRange: LinearLayout
    private lateinit var tvRangeTitle: TextView
    private lateinit var tvRangeValue: TextView
    private lateinit var tvSysSensorsLine: TextView
    private lateinit var fuelTrack: View
    private lateinit var fuelFill: View

    // Center Hero
    private lateinit var tvEcuBrandVin: TextView
    private lateinit var carFloorGlow: View
    private lateinit var ivHeroCar: ImageView
    private lateinit var gearViews: List<Pair<String, TextView>>

    // Right Column
    private lateinit var cardHealth: LinearLayout
    private lateinit var cardBattery: LinearLayout
    private lateinit var cardTpms: LinearLayout
    private lateinit var dotCoolant: View
    private lateinit var tvCoolantLbl: TextView
    private lateinit var tvCoolantVal: TextView
    private lateinit var dotOil: View
    private lateinit var tvOilLbl: TextView
    private lateinit var tvOilVal: TextView
    private lateinit var dotLoad: View
    private lateinit var tvLoadLbl: TextView
    private lateinit var tvLoadVal: TextView
    private lateinit var dotIntake: View
    private lateinit var tvIntakeLbl: TextView
    private lateinit var tvIntakeVal: TextView
    private lateinit var tvMaintLbl: TextView
    private lateinit var tvMaintValue: TextView
    private lateinit var tvBatteryValue: TextView
    private lateinit var tvTpmsSummary: TextView
    private lateinit var btnCapteurs: LinearLayout
    private lateinit var ivTileObd: ImageView
    private lateinit var btnScanDtc: LinearLayout
    private lateinit var btnThemeGpsTile: LinearLayout

    // Quick Actions Strip & 4 Interactive Touch Widgets
    private lateinit var quickActionsStrip: LinearLayout
    private lateinit var btnQaMaps: LinearLayout
    private lateinit var btnQaCamera: LinearLayout
    private lateinit var btnQaEq: LinearLayout
    private lateinit var btnQaAmbient: LinearLayout
    private lateinit var btnQaObd: LinearLayout
    private lateinit var btnQaThemes: LinearLayout
    private lateinit var ivQaMaps: ImageView
    private lateinit var ivQaCamera: ImageView
    private lateinit var ivQaEq: ImageView
    private lateinit var ivQaAmbient: ImageView
    private lateinit var ivQaObd: ImageView
    private lateinit var tvQaObdLabel: TextView
    private lateinit var ivQaThemes: ImageView

    private lateinit var widgetCardsRow: LinearLayout
    private lateinit var widgetAppsSuggest: LinearLayout
    private lateinit var widgetDriveMode: LinearLayout
    private lateinit var widgetRamManager: LinearLayout
    private lateinit var widgetQuickTools: LinearLayout
    private lateinit var qaAppSlots: List<FrameLayout>
    private lateinit var qaAppIcons: List<ImageView>
    private lateinit var tvWidgetGearBadge: TextView
    private lateinit var tvDriveModeLabel: TextView
    private lateinit var tvRamValue: TextView
    private lateinit var tvRamSub: TextView
    private lateinit var btnWidgetAppMgr: TextView
    private lateinit var btnUtilGauges: FrameLayout
    private lateinit var btnUtilRadio: FrameLayout
    private lateinit var btnUtilLspi: FrameLayout
    private lateinit var btnUtilSettings: FrameLayout
    private lateinit var ivUtilGauges: ImageView
    private lateinit var ivUtilRadio: ImageView
    private lateinit var ivUtilLspi: ImageView

    // Climate Controls
    private lateinit var dockClimate: LinearLayout
    private lateinit var dockClimateTemp: TextView
    private lateinit var btnTempDown: TextView
    private lateinit var btnTempUp: TextView
    private lateinit var btnFanDown: TextView
    private lateinit var btnFanUp: TextView
    private lateinit var fanBars: List<View>
    private lateinit var btnAc: TextView
    private lateinit var btnAuto: TextView
    private lateinit var btnRecy: TextView

    // Dock App Slots
    private lateinit var dockSlot1: FrameLayout
    private lateinit var dockSlot2: FrameLayout
    private lateinit var dockCarplay: LinearLayout
    private lateinit var dockAndroidAuto: LinearLayout
    private lateinit var dockRadio: FrameLayout
    private lateinit var dockAllApps: FrameLayout
    private lateinit var dockIcon1: ImageView
    private lateinit var dockLetter1: TextView
    private lateinit var dockIcon2: ImageView
    private lateinit var dockLetter2: TextView
    private lateinit var tvCarplayStatus: TextView
    private lateinit var tvAaStatus: TextView

    // Drawer
    private lateinit var drawerFavorites: LinearLayout
    private lateinit var grid: GridView

    private var allApps: List<AppItem> = emptyList()

    private val isPro: Boolean get() = LicenseManager.isPro(this)

    // Active Car Theme, Ambient Color, Day/Night, 3D & Tablet Screen Profile
    private var activeTheme: CockpitCarTheme = CockpitThemes.ALL_THEMES.first()
    private var activeColorId: String = "theme"
    private var dayNightMode: DayNightMode = if (BuildConfig.IS_PRO) DayNightMode.AUTO else DayNightMode.NIGHT
    private var is3DMode: Boolean = BuildConfig.IS_PRO
    private var resolvedIsDay: Boolean = false
    private var activeProfile: TabletSizeProfile = TabletSizeProfile.AUTO

    // Hardware & ECU state
    private lateinit var obdClient: Obd2ProClient
    private lateinit var flymeBridge: FlymeVehicleBridge
    private lateinit var autoTelemetry: AutonomousVehicleTelemetry
    private lateinit var nativeSensors: NativeVehicleSensorEngine
    private lateinit var tripAndMaint: AutoProTripAndMaintManager
    private lateinit var fuelStationFinder: NearestFuelStationFinder
    private var latestFuelStationLabel: String? = null
    private var lastRefuelToastMs: Long = 0L
    private val mainUiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var autoTelemetryJob: Job? = null
    private var latestObd = ObdTelemetry()
    private var latestDirectVehicle = OemVehicleBridge.DirectVehicleTelemetry()
    private var directApiAvailableChecked = false
    private var directApiSupported = false
    private var directPollActive = false
    private val directTelemetryRunnable = object : Runnable {
        override fun run() {
            if (!directPollActive) return
            if (OemVehicleBridge.isDirectTelemetryEnabled(prefs) && !latestObd.connected && (!directApiAvailableChecked || directApiSupported)) {
                thread(name = "oem-direct-poll") {
                    val snap = OemVehicleBridge.readDirectTelemetry(this@MainActivity)
                    directApiAvailableChecked = true
                    directApiSupported = snap.bydApiDetected || snap.carApiDetected
                    uiHandler.post {
                        if (!isFinishing && directPollActive) {
                            applyDirectTelemetry(snap)
                        }
                    }
                }
            }
            uiHandler.postDelayed(this, 1500L)
        }
    }
    private lateinit var tpmsClient: TpmsLiteClient
    private var latestTpms: Map<TirePos, TireReading> = emptyMap()
    private var sensorManager: SensorManager? = null
    private var locationManager: LocationManager? = null
    private var lastLocation: Location? = null
    private var tripMeters: Float = 0f
    private var gpsSpeedKmh: Int? = null
    private var gpsAltitudeM: Int? = null

    private var accelVals: FloatArray? = null
    private var magVals: FloatArray? = null
    private var gForce: Float = 1.00f
    private var headingDeg: Int? = null
    private var lightLux: Int? = null
    private var pressureHpa: Int? = null
    private var deviceBatteryPct: Int? = null
    private var deviceBatteryVolt: Float? = null
    private var deviceBatteryTempC: Float? = null
    private var pendingDtcPopup = false
    private var pendingActionAfterBtPerm: (() -> Unit)? = null

    // Matrice Vocale IA (Pro uniquement)
    private var voiceTts: TextToSpeech? = null
    private var voiceTtsReady: Boolean = false
    private var speechRecognizer: SpeechRecognizer? = null
    private var voiceHandsFreeMode: Boolean = false
    private var voiceDialogOpen: Boolean = false
    private var activeVoiceDialog: AlertDialog? = null
    private var voiceIsListening: Boolean = false
    private var pendingVoiceAutoListen: Boolean = false
    private var voiceTranscriptSetter: ((String) -> Unit)? = null
    private var voiceListeningUiUpdater: ((Boolean) -> Unit)? = null
    private var voiceStatusSetter: ((String) -> Unit)? = null
    private var voiceCommandDispatcher: ((String) -> Unit)? = null
    private var voiceRmsSetter: ((Float) -> Unit)? = null
    private var voiceOrbStateSetter: ((JarvisOrbView.OrbState) -> Unit)? = null
    private var voiceLastPartialText: String = ""
    private var voiceSpeechRetryStage: Int = 0
    private var voiceUsedIntentFallback: Boolean = false
    private var pendingVoiceCallTarget: String? = null
    private var pendingVoiceCallCallback: ((String) -> Unit)? = null
    private var activeRadioDialog: AlertDialog? = null
    private var standardPaywallDialog: AlertDialog? = null
    private val engineSound by lazy { EngineSoundHolder.get(applicationContext) }

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            updateClock()
            updateConnectivityStatus()
            updateBatteryInfo()
        }
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = loadApps()
    }

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            gpsSpeedKmh = if (location.hasSpeed()) (location.speed * 3.6f).roundToInt().coerceAtLeast(0) else 0
            feedEngine()
            if (location.hasAltitude()) {
                gpsAltitudeM = location.altitude.roundToInt()
            }
            val prev = lastLocation
            if (prev != null) {
                val delta = prev.distanceTo(location)
                if (delta in 3f..500f) {
                    tripMeters += delta
                    val totalKm = prefs.getFloat("total_km", 0f) + (delta / 1000f)
                    prefs.edit().putFloat("total_km", totalKm).apply()
                    updateTripCounters()
                }
            }
            lastLocation = location
            refreshSpeedAndRpm()
            refreshDashboardIndicators()
        }

        @Deprecated("API 29 compatibility")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        CockpitLocaleHelper.applyLocale(this, getSharedPreferences("autoprodz_launcher", MODE_PRIVATE))
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        obdClient = Obd2ProClient(applicationContext) { telemetry ->
            runOnUiThread {
                applyObdTelemetry(telemetry)
            }
        }
        flymeBridge = FlymeVehicleBridge(this)
        autoTelemetry = AutonomousVehicleTelemetry(this)
        tripAndMaint = AutoProTripAndMaintManager(this)
        fuelStationFinder = NearestFuelStationFinder(this)
        nativeSensors = NativeVehicleSensorEngine(this).apply {
            setListener(object : VehicleTelemetryListener {
                override fun onVehicleTelemetryUpdated(telemetry: NativeVehicleTelemetry) {
                    if (!isFinishing) {
                        applyNativeVehicleTelemetry(telemetry)
                    }
                }
            })
        }
        tpmsClient = TpmsLiteClient(applicationContext, prefs) { map ->
            runOnUiThread {
                applyTpmsReadings(map)
            }
        }
        latestTpms = tpmsClient.snapshot()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager

        bindViews()
        lspiOverlay = LspiFloatingOverlay(
            context = this,
            hostRoot = rootCockpit,
            speedProvider = {
                val nativeSpd = if (::nativeSensors.isInitialized) nativeSensors.latestSnapshot().speedKmh?.roundToInt() else null
                SpeedSafetyGuard.currentSpeedKmh(latestObd.speedKmh ?: nativeSpd, gpsSpeedKmh)
            },
            onSpeakAlert = { msg -> speakLspiOrVoiceAlert(msg) },
            onConnectRealObd = { showObdProConnectorDialog() }
        )
        LicenseManager.ensureStandardTrialStarted(this)
        configureEditionUi()
        setupListeners()
        restoreState()
        autoTelemetryJob = mainUiScope.launch {
            autoTelemetry.state.collect { st ->
                applyAutonomousTelemetry(st)
            }
        }
        initVoiceTts()
        checkHeadUnitProfileWarning()

        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) {
                if (appDrawer.visibility == View.VISIBLE) {
                    closeDrawer()
                }
            }
        }

        if (OnboardingWizard.shouldShowOnStartup(prefs)) {
            uiHandler.post {
                if (!isFinishing) {
                    OnboardingWizard.show(
                        this,
                        prefs,
                        onOpenObd = { if (isPro) handleObdClick() }
                    ) {
                        recreate()
                    }
                }
            }
        } else {
            enforceStandardPaywallIfExpired()
            uiHandler.postDelayed({
                if (!isFinishing) {
                    OtaUpdater.checkInBackgroundIfDue(this)
                }
            }, 4500L)
        }
    }

    private fun bindViews() {
        rootCockpit = findViewById(R.id.root_cockpit)
        if (liveThemeView == null) {
            liveThemeView = LiveThemeBackgroundView(this).also { lv ->
                lv.layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
                lv.isClickable = false
                lv.isFocusable = false
                rootCockpit.addView(lv, 0)
            }
        }
        cockpitHome = findViewById(R.id.cockpit_home)
        colLeft = findViewById(R.id.col_left)
        colCenter = findViewById(R.id.col_center)
        colRight = findViewById(R.id.col_right)
        dockBar = findViewById(R.id.dock_bar)
        appDrawer = findViewById(R.id.app_drawer)
        tvDrawerTitle = findViewById(R.id.tv_drawer_title)

        btnApBrand = findViewById(R.id.btn_ap_brand)
        tvApBrandSub = findViewById(R.id.tv_ap_brand_sub)
        cardClock = findViewById(R.id.card_clock)
        clockAccentBar = findViewById(R.id.clock_accent_bar)
        clock = findViewById(R.id.clock)
        dateView = findViewById(R.id.date)
        tvWifiStatus = findViewById(R.id.tv_wifi_status)
        ivWifi = findViewById(R.id.iv_wifi)
        tvBtStatus = findViewById(R.id.tv_bt_status)
        ivBt = findViewById(R.id.iv_bt)
        btnObd = findViewById(R.id.btn_obd)
        ivObd = findViewById(R.id.iv_obd)
        tvObdStatus = findViewById(R.id.tv_obd_status)
        btnTheme = findViewById(R.id.btn_theme)
        ivTheme = findViewById(R.id.iv_theme)
        tvThemeBadge = findViewById(R.id.tv_theme_badge)
        btnDayNight = findViewById(R.id.btn_day_night)
        tvDayNight = findViewById(R.id.tv_day_night)
        btnLspiMonitor = findViewById(R.id.btn_lspi_monitor)
        tvLspiBadge = findViewById(R.id.tv_lspi_badge)
        btnVoiceAi = findViewById(R.id.btn_voice_ai)
        ivVoice = findViewById(R.id.iv_voice)
        tvVoiceBadge = findViewById(R.id.tv_voice_badge)
        btnHeroVoiceAi = findViewById(R.id.btn_hero_voice_ai)
        ivHeroVoice = findViewById(R.id.iv_hero_voice)
        tvHeroVoiceBadge = findViewById(R.id.tv_hero_voice_badge)
        boxTripTotal = findViewById(R.id.box_trip_total)
        tvTripKm = findViewById(R.id.tv_trip_km)
        tvTotalKm = findViewById(R.id.tv_total_km)

        cardSpeed = findViewById(R.id.card_speed)
        homeSpeedDial = findViewById(R.id.home_speed_dial)
        tvSpeedValue = findViewById(R.id.tv_speed_value)
        tvRpmValue = findViewById(R.id.tv_rpm_value)
        cardRange = findViewById(R.id.card_range)
        tvRangeTitle = findViewById(R.id.tv_range_title)
        tvRangeValue = findViewById(R.id.tv_range_value)
        tvSysSensorsLine = findViewById(R.id.tv_sys_sensors_line)
        fuelTrack = findViewById(R.id.fuel_track)
        fuelFill = findViewById(R.id.fuel_fill)

        tvEcuBrandVin = findViewById(R.id.tv_ecu_brand_vin)
        carFloorGlow = findViewById(R.id.car_floor_glow)
        ivHeroCar = findViewById(R.id.iv_hero_car)
        gearViews = listOf(
            "P" to findViewById(R.id.gear_p),
            "R" to findViewById(R.id.gear_r),
            "N" to findViewById(R.id.gear_n),
            "D" to findViewById(R.id.gear_d)
        )

        cardHealth = findViewById(R.id.card_health)
        cardBattery = findViewById(R.id.card_battery)
        cardTpms = findViewById(R.id.card_tpms)
        dotCoolant = findViewById(R.id.dot_coolant)
        tvCoolantLbl = findViewById(R.id.tv_coolant_lbl)
        tvCoolantVal = findViewById(R.id.tv_coolant_val)
        dotOil = findViewById(R.id.dot_oil)
        tvOilLbl = findViewById(R.id.tv_oil_lbl)
        tvOilVal = findViewById(R.id.tv_oil_val)
        dotLoad = findViewById(R.id.dot_load)
        tvLoadLbl = findViewById(R.id.tv_load_lbl)
        tvLoadVal = findViewById(R.id.tv_load_val)
        dotIntake = findViewById(R.id.dot_intake)
        tvIntakeLbl = findViewById(R.id.tv_intake_lbl)
        tvIntakeVal = findViewById(R.id.tv_intake_val)
        tvMaintLbl = findViewById(R.id.tv_maint_lbl)
        tvMaintValue = findViewById(R.id.tv_maint_value)
        tvBatteryValue = findViewById(R.id.tv_battery_value)
        tvTpmsSummary = findViewById(R.id.tv_tpms_summary)

        btnCapteurs = findViewById(R.id.btn_toggle_steering)
        ivTileObd = findViewById(R.id.iv_tile_obd)
        btnScanDtc = findViewById(R.id.btn_toggle_washer)
        btnThemeGpsTile = findViewById(R.id.btn_toggle_defrost)

        quickActionsStrip = findViewById(R.id.quick_actions_strip)
        btnQaMaps = findViewById(R.id.btn_qa_maps)
        btnQaCamera = findViewById(R.id.btn_qa_camera)
        btnQaEq = findViewById(R.id.btn_qa_eq)
        btnQaAmbient = findViewById(R.id.btn_qa_ambient)
        btnQaObd = findViewById(R.id.btn_qa_obd)
        btnQaThemes = findViewById(R.id.btn_qa_themes)
        ivQaMaps = findViewById(R.id.iv_qa_maps)
        ivQaCamera = findViewById(R.id.iv_qa_camera)
        ivQaEq = findViewById(R.id.iv_qa_eq)
        ivQaAmbient = findViewById(R.id.iv_qa_ambient)
        ivQaObd = findViewById(R.id.iv_qa_obd)
        tvQaObdLabel = findViewById(R.id.tv_qa_obd_label)
        ivQaThemes = findViewById(R.id.iv_qa_themes)

        widgetCardsRow = findViewById(R.id.widget_cards_row)
        widgetAppsSuggest = findViewById(R.id.widget_apps_suggest)
        widgetDriveMode = findViewById(R.id.widget_drive_mode)
        widgetRamManager = findViewById(R.id.widget_ram_manager)
        widgetQuickTools = findViewById(R.id.widget_quick_tools)
        qaAppSlots = listOf(
            findViewById(R.id.qa_app_slot_1),
            findViewById(R.id.qa_app_slot_2),
            findViewById(R.id.qa_app_slot_3),
            findViewById(R.id.qa_app_slot_4)
        )
        qaAppIcons = listOf(
            findViewById(R.id.qa_app_icon_1),
            findViewById(R.id.qa_app_icon_2),
            findViewById(R.id.qa_app_icon_3),
            findViewById(R.id.qa_app_icon_4)
        )
        tvWidgetGearBadge = findViewById(R.id.tv_widget_gear_badge)
        tvDriveModeLabel = findViewById(R.id.tv_drive_mode_label)
        tvRamValue = findViewById(R.id.tv_ram_value)
        tvRamSub = findViewById(R.id.tv_ram_sub)
        btnWidgetAppMgr = findViewById(R.id.btn_widget_app_mgr)
        btnUtilGauges = findViewById(R.id.btn_util_gauges)
        btnUtilRadio = findViewById(R.id.btn_util_radio)
        btnUtilLspi = findViewById(R.id.btn_util_lspi)
        btnUtilSettings = findViewById(R.id.btn_util_settings)
        ivUtilGauges = findViewById(R.id.iv_util_gauges)
        ivUtilRadio = findViewById(R.id.iv_util_radio)
        ivUtilLspi = findViewById(R.id.iv_util_lspi)

        dockClimate = findViewById(R.id.dock_climate)
        dockClimateTemp = findViewById(R.id.dock_climate_temp)
        btnTempDown = findViewById(R.id.btn_temp_down)
        btnTempUp = findViewById(R.id.btn_temp_up)
        btnFanDown = findViewById(R.id.btn_fan_down)
        btnFanUp = findViewById(R.id.btn_fan_up)
        fanBars = listOf(
            findViewById(R.id.fan_bar_1),
            findViewById(R.id.fan_bar_2),
            findViewById(R.id.fan_bar_3),
            findViewById(R.id.fan_bar_4),
            findViewById(R.id.fan_bar_5),
            findViewById(R.id.fan_bar_6)
        )
        btnAc = findViewById(R.id.btn_ac)
        btnAuto = findViewById(R.id.btn_auto)
        btnRecy = findViewById(R.id.btn_recy)

        dockSlot1 = findViewById(R.id.dock_slot_1)
        dockSlot2 = findViewById(R.id.dock_slot_2)
        dockCarplay = findViewById(R.id.dock_carplay)
        dockAndroidAuto = findViewById(R.id.dock_android_auto)
        dockRadio = findViewById(R.id.dock_radio)
        dockAllApps = findViewById(R.id.dock_all_apps)
        dockIcon1 = findViewById(R.id.dock_icon_1)
        dockLetter1 = findViewById(R.id.dock_letter_1)
        dockIcon2 = findViewById(R.id.dock_icon_2)
        dockLetter2 = findViewById(R.id.dock_letter_2)
        tvCarplayStatus = findViewById(R.id.tv_carplay_status)
        tvAaStatus = findViewById(R.id.tv_aa_status)

        drawerFavorites = findViewById(R.id.drawer_favorites)
        grid = findViewById(R.id.grid)
    }

    private fun setupListeners() {
        btnApBrand.setOnClickListener { showThemeAndTabletDialog() }
        findViewById<LinearLayout>(R.id.btn_wifi).setOnClickListener {
            openSystemSettings(Settings.ACTION_WIFI_SETTINGS)
        }
        findViewById<LinearLayout>(R.id.btn_bt).setOnClickListener {
            openSystemSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
        }
        btnObd.setOnClickListener { if (isPro) handleObdClick() }
        btnTheme.setOnClickListener { showThemeAndTabletDialog() }
        btnDayNight.setOnClickListener { if (isPro) cycleDayNightMode() }
        btnLspiMonitor.setOnClickListener { openLspiOverlay() }
        btnVoiceAi.setOnClickListener { if (isPro) showVoiceMatrixDialog(autoStartListening = false) }
        btnVoiceAi.setOnLongClickListener {
            if (isPro) {
                showVoiceMatrixDialog(autoStartListening = true)
                true
            } else {
                false
            }
        }
        btnHeroVoiceAi.setOnClickListener {
            if (isPro) {
                showVoiceMatrixDialog(autoStartListening = false)
            } else {
                launchCoolrayVoiceOrPicker(forcePicker = false)
            }
        }
        btnHeroVoiceAi.setOnLongClickListener {
            if (isPro) {
                showVoiceMatrixDialog(autoStartListening = true)
            } else {
                launchCoolrayVoiceOrPicker(forcePicker = true)
            }
            true
        }
        ivHeroCar.setOnClickListener { showThemeAndTabletDialog() }
        tvEcuBrandVin.setOnClickListener { showThemeAndTabletDialog() }

        cardHealth.setOnClickListener {
            if (isPro && !latestObd.connected) {
                handleObdClick()
            } else {
                showAllSensorsDialog()
            }
        }
        cardBattery.setOnClickListener {
            if (!isPro) {
                showAllSensorsDialog()
            } else if (latestObd.connected) {
                showAllSensorsDialog()
            } else {
                handleObdClick()
            }
        }
        cardTpms.setOnClickListener { if (isPro) showTpmsDialog() }
        findViewById<ImageButton>(R.id.btn_top_settings).setOnClickListener {
            openSystemSettings(Settings.ACTION_SETTINGS)
        }

        cardSpeed.setOnClickListener {
            if (isPro) {
                startActivity(Intent(this, GaugeClusterActivity::class.java))
            } else {
                requestGpsIfNeeded()
            }
        }
        cardSpeed.setOnLongClickListener {
            requestGpsIfNeeded()
            true
        }
        cardRange.setOnClickListener { showAllSensorsDialog() }

        gearViews.forEach { (gear, view) ->
            view.setOnClickListener { selectGear(gear) }
        }

        btnQaMaps.setOnClickListener { openAlgeriaMapsDialog() }
        btnQaCamera.setOnClickListener {
            if (!SpeedSafetyGuard.blockIfMoving(this, latestObd.speedKmh, gpsSpeedKmh)) {
                startActivity(Intent(this, CameraActivity::class.java))
            }
        }
        btnQaEq.setOnClickListener { openAudioEqualizerDialog() }
        btnQaAmbient.setOnClickListener { openAmbientLightingDialog() }
        btnQaAmbient.setOnLongClickListener {
            toggleAmbientLighting()
            true
        }
        btnQaObd.setOnClickListener {
            if (!isPro) {
                showAllSensorsDialog()
            } else if (latestObd.connected) {
                triggerDtcScan()
            } else {
                handleObdClick()
            }
        }
        btnQaThemes.setOnClickListener {
            if (isPro) showRealCarModelsDialog() else showThemeAndTabletDialog()
        }
        btnQaThemes.setOnLongClickListener {
            showThemeAndTabletDialog()
            true
        }

        qaAppSlots.forEachIndexed { idx, slot ->
            slot.setOnClickListener { launchQaAppSlot(idx) }
            slot.setOnLongClickListener {
                showAppPicker("qa_app_${idx + 1}", "Épingler App Rapide ${idx + 1}")
                true
            }
        }
        widgetDriveMode.setOnClickListener {
            if (OemVehicleBridge.isEnabled(prefs) && OemVehicleBridge.isModeOpenOnTap(prefs)) {
                if (!OemVehicleBridge.openModeApp(this, prefs, oemAppEntries(), notifyMissing = false)) {
                    openOemBridgeConfig()
                }
            } else {
                cycleDriveMode()
            }
        }
        widgetDriveMode.setOnLongClickListener {
            openOemBridgeConfig()
            true
        }
        widgetRamManager.setOnClickListener { optimizeRamAndRefresh() }
        btnWidgetAppMgr.setOnClickListener { openDrawer() }
        btnWidgetAppMgr.setOnLongClickListener {
            openSystemSettings(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)
            true
        }
        btnUtilGauges.setOnClickListener {
            if (isPro) {
                startActivity(Intent(this, GaugeClusterActivity::class.java))
            } else {
                showAllSensorsDialog()
            }
        }
        btnUtilRadio.setOnClickListener { showAlgerianRadioDialog(autoPlayIfIdle = false) }
        btnUtilLspi.setOnClickListener { openLspiOverlay() }
        btnUtilSettings.setOnClickListener { showThemeAndTabletDialog() }
        btnUtilSettings.setOnLongClickListener {
            openFlymeVehicleHubDialog()
            true
        }

        btnCapteurs.setOnClickListener {
            if (!isPro) {
                requestGpsIfNeeded()
            } else if (latestObd.connected) {
                showAllSensorsDialog()
            } else {
                showObdProConnectorDialog()
            }
        }
        btnScanDtc.setOnClickListener {
            if (!isPro) {
                openSystemSettings(Settings.ACTION_SETTINGS)
            } else {
                triggerDtcScan()
            }
        }
        btnThemeGpsTile.setOnClickListener {
            showThemeAndTabletDialog()
        }
        btnThemeGpsTile.setOnLongClickListener {
            tripMeters = 0f
            updateTripCounters()
            Toast.makeText(this, "Compteur trajet remis à 0", Toast.LENGTH_SHORT).show()
            true
        }

        dockClimate.setOnClickListener {
            val openedOem = OemVehicleBridge.isEnabled(prefs) &&
                OemVehicleBridge.openAcApp(this, prefs, oemAppEntries(), notifyMissing = false)
            if (!openedOem && !flymeBridge.openHvacClimate()) {
                openFlymeVehicleHubDialog()
            }
        }
        dockClimate.setOnLongClickListener {
            openFlymeVehicleHubDialog()
            true
        }
        dockClimateTemp.setOnClickListener { adjustClimateTemp(+1) }
        dockClimateTemp.setOnLongClickListener {
            openOemBridgeConfig()
            true
        }
        btnTempDown.setOnClickListener { adjustClimateTemp(-1) }
        btnTempUp.setOnClickListener { adjustClimateTemp(+1) }

        findViewById<LinearLayout>(R.id.btn_fan_bars).setOnClickListener { adjustClimateFan(+1) }
        btnFanDown.setOnClickListener { adjustClimateFan(-1) }
        btnFanUp.setOnClickListener { adjustClimateFan(+1) }

        btnAc.setOnClickListener { toggleClimatePill("climate_ac", btnAc) }
        btnAuto.setOnClickListener { toggleClimatePill("climate_auto", btnAuto) }
        btnRecy.setOnClickListener { toggleClimatePill("climate_recy", btnRecy) }

        dockSlot1.apply {
            setOnClickListener { launchDockSlot("dock_slot_1", SLOT1_KEYWORDS, "Bouton Rapide 1") }
            setOnLongClickListener {
                showAppPicker("dock_slot_1", "Choisir l'app pour Bouton 1")
                true
            }
        }

        dockSlot2.apply {
            setOnClickListener { launchDockSlot("dock_slot_2", SLOT2_KEYWORDS, "Bouton Rapide 2") }
            setOnLongClickListener {
                showAppPicker("dock_slot_2", "Choisir l'app pour Bouton 2")
                true
            }
        }

        dockCarplay.apply {
            setOnClickListener { launchDockSlot("dock_carplay", CARPLAY_KEYWORDS, "Apple CarPlay / ZLink") }
            setOnLongClickListener {
                showAppPicker("dock_carplay", "Associer Apple CarPlay / ZLink")
                true
            }
        }

        dockAndroidAuto.apply {
            setOnClickListener { launchDockSlot("dock_aa", AA_KEYWORDS, "Android Auto") }
            setOnLongClickListener {
                showAppPicker("dock_aa", "Associer Android Auto")
                true
            }
        }

        dockRadio.apply {
            setOnClickListener { showAlgerianRadioDialog(autoPlayIfIdle = false) }
            setOnLongClickListener {
                showAppPicker("dock_radio", "Associer Radio / Lecteur Média")
                true
            }
        }

        dockAllApps.setOnClickListener { openDrawer() }
        findViewById<Button>(R.id.btn_drawer_close).setOnClickListener { closeDrawer() }
        findViewById<Button>(R.id.btn_drawer_settings).setOnClickListener {
            openSystemSettings(Settings.ACTION_SETTINGS)
        }
        findViewById<Button>(R.id.btn_drawer_refresh).setOnClickListener { loadApps() }
    }

    /** Envoie vitesse, régime et pédale au son moteur et à la lumière d'ambiance réactive. */
    private fun feedEngine() {
        val o = latestObd
        val d = latestDirectVehicle
        val spd = when {
            o.connected && o.speedKmh != null -> o.speedKmh
            d.speedKmh != null -> d.speedKmh
            else -> gpsSpeedKmh
        }
        val rpm = when {
            o.connected && o.rpm != null -> o.rpm
            d.rpm != null -> d.rpm
            else -> null
        }
        AmbientLightingController.updateTelemetry(rpm, spd)
        if (!isPro) return
        engineSound.update(
            spd,
            rpm,
            if (o.connected) o.throttlePct else null
        )
    }

    private fun startDirectTelemetryPolling() {
        if (!OemVehicleBridge.isDirectTelemetryEnabled(prefs)) {
            stopDirectTelemetryPolling()
            return
        }
        if (directPollActive) return
        directPollActive = true
        directApiAvailableChecked = false
        uiHandler.removeCallbacks(directTelemetryRunnable)
        uiHandler.post(directTelemetryRunnable)
    }

    private fun stopDirectTelemetryPolling() {
        directPollActive = false
        uiHandler.removeCallbacks(directTelemetryRunnable)
    }

    private fun applyDirectTelemetry(d: OemVehicleBridge.DirectVehicleTelemetry) {
        val prevGear = latestDirectVehicle.gear
        latestDirectVehicle = d
        if (latestObd.connected || !d.hasAnyLiveValue()) return

        feedEngine()
        refreshSpeedAndRpm()

        val barPct = d.evBatteryPct ?: d.fuelLevelPct
        if (barPct != null || d.rangeKm != null) {
            tvRangeTitle.text = if (d.evBatteryPct != null) "Batterie EV / Autonomie" else getString(R.string.range_title)
            (fuelFill.parent as? View)?.visibility = View.VISIBLE
            val label = when {
                d.evBatteryPct != null && d.fuelLevelPct != null -> "EV ${d.evBatteryPct}% · Carb ${d.fuelLevelPct}%"
                d.evBatteryPct != null && d.rangeKm != null -> "EV ${d.evBatteryPct}% · ${d.rangeKm} km"
                d.evBatteryPct != null -> "Batterie EV : ${d.evBatteryPct}%"
                d.fuelLevelPct != null && d.rangeKm != null -> "Carb ${d.fuelLevelPct}% · ${d.rangeKm} km"
                d.fuelLevelPct != null -> "Carburant : ${d.fuelLevelPct} %"
                else -> "Autonomie : ${d.rangeKm} km"
            }
            tvRangeValue.text = label
            updateFuelBar(barPct ?: 0)
        }

        if (d.gear != null && d.gear != prevGear) {
            selectGear(d.gear)
        }

        if (d.totalOdometerKm != null && d.totalOdometerKm > 0) {
            tvTotalKm.text = "${d.totalOdometerKm} km"
            boxTripTotal.visibility = View.VISIBLE
        }

        if (d.tpmsLabel != null && cardTpms.visibility == View.VISIBLE) {
            tvTpmsSummary.text = d.tpmsLabel
        }

        if (d.batteryVoltageV != null) {
            tvBatteryValue.text = String.format(Locale.US, "%.1f V (Direct)", d.batteryVoltageV)
            tvBatteryValue.setTextColor(
                when {
                    d.batteryVoltageV < 11.9f || d.batteryVoltageV > 15.1f -> Color.parseColor("#EF4444")
                    d.batteryVoltageV >= 13.2f -> Color.parseColor("#10B981")
                    else -> Color.parseColor(currentAccentHex())
                }
            )
        }

        refreshDashboardIndicators()
    }

    /**
     * Applique la télémétrie native sans OBD2 (android.car.Car / MCU / GPS / BatteryManager),
     * tout en laissant la priorité absolue à l'OBD2/ELM327 lorsqu'il est connecté.
     */
    private fun applyNativeVehicleTelemetry(v: NativeVehicleTelemetry) {
        if (::tripAndMaint.isInitialized && !latestObd.connected) {
            val snap = tripAndMaint.onTelemetrySample(
                speedKmh = v.speedKmh,
                engineRunning = v.engineRunning,
                odometerKm = v.odometerKm,
                fuelLevelPct = v.fuelLevelPct,
                lat = v.latitude ?: lastLocation?.latitude,
                lon = v.longitude ?: lastLocation?.longitude
            )
            updateTripAndMaintViews(snap, allowMaintOverwrite = true)
        }

        // Recherche automatique de station-service si autonomie < 60 km (cache 30 min)
        val lat = v.latitude ?: lastLocation?.latitude
        val lon = v.longitude ?: lastLocation?.longitude
        if (::fuelStationFinder.isInitialized && v.rangeKm != null && v.rangeKm in 1f..59.9f) {
            fuelStationFinder.checkLowRangeAndFind(
                rangeKm = v.rangeKm,
                lat = lat,
                lon = lon,
                onResult = { station ->
                    latestFuelStationLabel = station.formatLabel()
                    if (!latestObd.connected && !isFinishing) {
                        val suffix = if (station.fromCache) "" else " (${station.formatLabel()})"
                        if (suffix.isNotEmpty()) {
                            Toast.makeText(
                                this,
                                "⛽ Autonomie faible · Station proche : ${station.formatLabel()}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            )
        }

        // Priorité stricte à l'OBD2/ELM327 lorsqu'il est connecté (surveillance LSPI 1.5T intacte)
        if (latestObd.connected) return

        // Alimente le widget LSPI avec la vitesse & RPM natifs (Charge/MAP/Mode $06 restent marqués OBD2 requis)
        if (!LspiMonitorController.isSimulatorRunning()) {
            LspiMonitorController.feedNativeSensors(
                rpm = v.rpm,
                speedKmh = (v.speedKmh?.roundToInt() ?: gpsSpeedKmh),
                loadPct = null
            )
        }

        if (v.speedFromVehicleBus && v.speedKmh != null) {
            val spd = v.speedKmh.roundToInt()
            tvSpeedValue.text = "$spd"
            homeSpeedDial.speedKmh = spd
        }

        if (v.rpm != null) {
            tvRpmValue.text = "${v.rpm} tr/min"
        }

        if (v.batteryVoltageV != null && v.batterySource != "SYS") {
            tvBatteryValue.text = v.formatBatteryLabel()
            tvBatteryValue.setTextColor(
                when {
                    v.batteryVoltageV < 11.9f || v.batteryVoltageV > 15.1f -> Color.parseColor("#EF4444")
                    v.batteryVoltageV >= 13.2f -> Color.parseColor("#10B981")
                    else -> Color.parseColor(currentAccentHex())
                }
            )
        }

        if (v.fuelLevelPct != null || v.rangeKm != null) {
            val stationHint = latestFuelStationLabel?.takeIf { (v.rangeKm ?: 999f) < 60f }
            val rangeTxt = v.formatRangeLabel()
            tvRangeValue.text = if (stationHint != null) "$rangeTxt · ⛽ $stationHint" else rangeTxt
            v.fuelLevelPct?.let { pct ->
                (fuelFill.parent as? View)?.visibility = View.VISIBLE
                updateFuelBar(pct.roundToInt())
            }
        }

        if (v.coolantTempC != null) {
            val clt = v.coolantTempC.roundToInt()
            tvCoolantVal.text = "$clt °C"
            tvCoolantVal.setTextColor(
                when {
                    clt > 105 -> Color.parseColor("#EF4444")
                    clt > 96 -> Color.parseColor("#F59E0B")
                    else -> Color.parseColor("#10B981")
                }
            )
        }

        if (v.oilTempC != null) {
            val oil = v.oilTempC.roundToInt()
            tvOilVal.text = "$oil °C"
            tvOilVal.setTextColor(
                if (oil > 125) Color.parseColor("#EF4444") else Color.parseColor("#10B981")
            )
        }

        if (v.tires.hasAnyValue()) {
            tvTpmsSummary.text = v.tires.formatBarSummary()
            if (v.tires.hasUnderInflation || v.tires.hasImbalance) {
                tvTpmsSummary.setTextColor(Color.parseColor("#EF4444"))
            } else {
                tvTpmsSummary.setTextColor(Color.parseColor("#10B981"))
            }
        }
    }

    private fun updateTripAndMaintViews(snap: TripAndMaintSnapshot, allowMaintOverwrite: Boolean) {
        if (snap.currentTripKm > 0.0) {
            tvTripKm.text = tripAndMaint.formatTripKm(snap.currentTripKm)
            boxTripTotal.visibility = View.VISIBLE
        }
        if (snap.totalAccumulatedKm > 0.0) {
            tvTotalKm.text = tripAndMaint.formatTotalKm(snap.totalAccumulatedKm)
            boxTripTotal.visibility = View.VISIBLE
        }
        snap.nextMaintenance?.let { maint ->
            if (allowMaintOverwrite || maint.isUrgent) {
                tvMaintValue.text = maint.displayText
                tvMaintValue.setTextColor(
                    when {
                        maint.isUrgent && ((maint.remainingKm ?: 1.0) <= 0.0 || (maint.remainingDays ?: 1L) <= 0L) ->
                            Color.parseColor("#EF4444")
                        maint.isUrgent ->
                            Color.parseColor("#F59E0B")
                        else ->
                            Color.parseColor("#10B981")
                    }
                )
            }
        }
        snap.recentRefuelDetected?.let { refuel ->
            val now = System.currentTimeMillis()
            if (now - lastRefuelToastMs > 15_000L) {
                lastRefuelToastMs = now
                val consStr = refuel.avgConsumptionL100?.let {
                    String.format(Locale.US, " · Conso %.1f L/100", it)
                } ?: ""
                Toast.makeText(
                    this,
                    String.format(Locale.US, "⛽ Plein détecté (+%.1f L)%s", refuel.estimatedLitersAdded, consStr),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun requestEngineBgNotificationPermIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_POST_NOTIF)
        }
    }

    private fun configureEditionUi() {
        if (isPro) return
        btnObd.visibility = View.GONE
        btnDayNight.visibility = View.GONE
        btnVoiceAi.visibility = View.GONE
        // Coolray Voice reste visible sur le hero en Standard; cardHealth reste visible pour les voyants Sans BLE
        btnHeroVoiceAi.visibility = View.VISIBLE
        cardHealth.visibility = View.VISIBLE
        cardTpms.visibility = View.GONE

        // Adapter la carte gauche sans carburant ECU
        tvRangeValue.text = "Capteurs GPS & Sys"
        (fuelFill.parent as? View)?.visibility = View.GONE

        // Adapter les 3 tuiles bas-droite + bande tactile en mode Standard
        (btnCapteurs.getChildAt(1) as? TextView)?.text = "GPS"
        (btnScanDtc.getChildAt(1) as? TextView)?.text = "Réglages"
        (btnThemeGpsTile.getChildAt(1) as? TextView)?.text = "Écran"
        tvQaObdLabel.text = "Capteurs"
        tvApBrandSub.text = "STANDARD"
    }

    private fun enforceStandardPaywallIfExpired() {
        if (BuildConfig.IS_PRO) return
        LicenseManager.ensureStandardTrialStarted(this)
        if (!LicenseManager.isAccessBlocked(this)) {
            standardPaywallDialog?.dismiss()
            standardPaywallDialog = null
            return
        }
        if (standardPaywallDialog?.isShowing == true || isFinishing) return
        standardPaywallDialog = LicenseManager.showActivationDialog(this, lockedPaywall = true) {
            standardPaywallDialog = null
            recreate()
        }
    }

    private fun restoreState() {
        if (isPro) {
            activeTheme = CockpitThemes.byId(prefs.getString("car_theme_id", "suv_ice"))
            activeColorId = prefs.getString("color_id", "theme") ?: "theme"
            val savedDn = prefs.getString("day_night_mode", DayNightMode.AUTO.id)
            dayNightMode = DayNightMode.values().find { it.id == savedDn } ?: DayNightMode.AUTO
            is3DMode = prefs.getBoolean("cockpit_3d", true)
            resolvedIsDay = CockpitThemes.resolveIsDay(dayNightMode, lightLux)
            val savedStyle = DrivingStyle.values().find { it.id == prefs.getString("engine_style", "sport") } ?: DrivingStyle.SPORT
            engineSound.configure(
                prefs.getInt("engine_profile", 5),
                prefs.getInt("engine_vol", 40) / 100f,
                prefs.getBoolean("engine_pops", true),
                savedStyle
            )
        } else {
            activeTheme = CockpitThemes.ALL_THEMES.first()
            activeColorId = "theme"
            dayNightMode = DayNightMode.NIGHT
            is3DMode = false
            resolvedIsDay = false
        }

        val savedProfileId = prefs.getString("tablet_profile", TabletSizeProfile.AUTO.id)
        activeProfile = TabletSizeProfile.values().find { it.id == savedProfileId } ?: TabletSizeProfile.AUTO

        applyCarTheme(activeTheme)
        applyTabletProfile(activeProfile)

        selectGear(prefs.getString("gear", "P") ?: "P")
        renderDriveMode()
        refreshRamWidget()
        dockClimateTemp.text = "${prefs.getInt("climate_temp", 22)}°"
        renderFanBars(prefs.getInt("climate_fan", 2))
        renderClimatePill(btnAc, prefs.getBoolean("climate_ac", true))
        renderClimatePill(btnAuto, prefs.getBoolean("climate_auto", false))
        renderClimatePill(btnRecy, prefs.getBoolean("climate_recy", false))
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (SteeringWheel.onKey(this, event, engineSound)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        AmbientLightingController.attach(rootCockpit, currentAccentHex())
        AmbientLightingController.start(this)
        liveThemeView?.resumeAnimation()
        AudioEqualizer.applySaved(this)
        if (isPro && prefs.getBoolean("engine_on", false)) {
            engineSound.start()
            if (prefs.getBoolean("engine_bg", false)) {
                EngineSoundService.start(this)
            }
        }
        SteeringWheel.attach(this, engineSound)
        val timeFilter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            @Suppress("DEPRECATION")
            addAction(ConnectivityManager.CONNECTIVITY_ACTION)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        val pkgFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(timeReceiver, timeFilter, Context.RECEIVER_EXPORTED)
            registerReceiver(packageReceiver, pkgFilter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(timeReceiver, timeFilter)
            registerReceiver(packageReceiver, pkgFilter)
        }
        updateClock()
        updateConnectivityStatus()
        updateBatteryInfo()
        refreshRamWidget()
        refreshDashboardIndicators()
        updateTripCounters()
        loadApps()
        startGpsIfPermitted()
        registerSystemSensors()
        autoTelemetry.start()
        nativeSensors.start()
        startDirectTelemetryPolling()
        if (isPro) {
            tryAutoConnectSavedObd()
            if (hasBtPermissions() && hasBleScanLocationPermission() && isBluetoothEnabled()) {
                tpmsClient.startBackgroundListenIfPaired()
            }
            applyTpmsReadings(tpmsClient.snapshot())
        }
        enforceStandardPaywallIfExpired()
    }

    override fun onPause() {
        super.onPause()
        autoTelemetry.stop()
        nativeSensors.stop()
        tripAndMaint.flushState()
        stopDirectTelemetryPolling()
        AmbientLightingController.stop()
        liveThemeView?.pauseAnimation()
        SteeringWheel.detach(this)
        if (!prefs.getBoolean("engine_bg", false) && !engineSound.isDemoActive()) {
            engineSound.stop()
        }
        try { unregisterReceiver(timeReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(packageReceiver) } catch (_: Exception) {}
        try { locationManager?.removeUpdates(gpsListener) } catch (_: Exception) {}
        try { sensorManager?.unregisterListener(this) } catch (_: Exception) {}
        tpmsClient.stopScan()
    }

    override fun onDestroy() {
        super.onDestroy()
        autoTelemetryJob?.cancel()
        autoTelemetryJob = null
        autoTelemetry.release()
        nativeSensors.release()
        fuelStationFinder.shutdown()
        flymeBridge.close()
        mainUiScope.cancel()
        stopDirectTelemetryPolling()
        lspiOverlay?.destroy()
        lspiOverlay = null
        AmbientLightingController.stop()
        AudioEqualizer.release()
        tpmsClient.stopScan()
        obdClient.disconnect()
        AlgerianRadioEngine.setStateListener(null)
        AlgerianRadioEngine.stop()
        stopVoiceListening()
        try {
            speechRecognizer?.destroy()
        } catch (_: Exception) {}
        speechRecognizer = null
        try {
            voiceTts?.stop()
            voiceTts?.shutdown()
        } catch (_: Exception) {}
        voiceTts = null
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

    @Deprecated("Un launcher reste sur l'accueil")
    override fun onBackPressed() {
        if (appDrawer.visibility == View.VISIBLE) {
            closeDrawer()
        }
    }

    private fun openDrawer() {
        appDrawer.visibility = View.VISIBLE
    }

    private fun closeDrawer() {
        appDrawer.visibility = View.GONE
    }

    // --- THÈMES VOITURES & PROFILS ÉCRAN TABLETTE ---

    private fun resolvedTabletProfile(profile: TabletSizeProfile): TabletSizeProfile {
        if (profile != TabletSizeProfile.AUTO) return profile
        val dm = resources.displayMetrics
        val widthDp = dm.widthPixels / dm.density
        val heightDp = dm.heightPixels / dm.density
        return when {
            widthDp < 780f || heightDp < 410f -> TabletSizeProfile.COMPACT
            widthDp >= 1080f && heightDp >= 600f -> TabletSizeProfile.LARGE
            else -> TabletSizeProfile.MEDIUM
        }
    }

    private fun currentAccentHex(): String =
        CockpitThemes.resolveAccentHex(activeTheme, activeColorId, resolvedIsDay)

    private fun cycleDayNightMode() {
        dayNightMode = when (dayNightMode) {
            DayNightMode.AUTO -> DayNightMode.DAY
            DayNightMode.DAY -> DayNightMode.NIGHT
            DayNightMode.NIGHT -> DayNightMode.AUTO
        }
        prefs.edit().putString("day_night_mode", dayNightMode.id).apply()
        resolvedIsDay = CockpitThemes.resolveIsDay(dayNightMode, lightLux)
        applyCarTheme(activeTheme)
        Toast.makeText(this, "Affichage : ${dayNightMode.label}", Toast.LENGTH_SHORT).show()
    }

    fun openAmbientLightingDialog() {
        AmbientLightingDialog.show(this, currentAccentHex()) {
            applyCarTheme(activeTheme)
        }
    }

    fun openAudioEqualizerDialog() {
        AudioEqualizerDialog.show(this, currentAccentHex())
    }

    fun openAlgeriaMapsDialog() {
        AlgeriaMapsDialog.show(this, currentAccentHex(), lastLocation, gpsSpeedKmh, headingDeg)
    }

    fun toggleAmbientLighting() {
        val on = AmbientLightingController.toggle(this)
        if (on) AmbientLightingController.start(this)
        Toast.makeText(
            this,
            if (on) "Lumière d'ambiance activée" else "Lumière d'ambiance coupée",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showThemeAndTabletDialog() {
        val ambientLabel = if (AmbientLightingController.isEnabled(this)) "Activée ✓" else "Coupée"
        val eqLabel = if (AudioEqualizer.isEnabled(this)) "Activé ✓" else "Plat"
        if (!isPro) {
            if (BuildConfig.IS_PRO) {
                val licStatus = LicenseManager.getStatus(this)
                AlertDialog.Builder(this)
                    .setTitle("AutoProdz PRO · ${licStatus.deviceId}")
                    .setItems(
                        arrayOf(
                            "🔑 Activer Licence PRO / Essai 48h",
                            "🛡 Surveillance LSPI 1.5T (Mode $01 + $06)",
                            "🗺️ Maps Algérie · 58 Wilayas & GPS",
                            "💡 Lumière d'ambiance ($ambientLabel)",
                            "🎛️ Égaliseur Sono & Basses ($eqLabel)",
                            "🌐 ${getString(R.string.lang_selector_title)}",
                            "📻 ${getString(R.string.compat_title)}",
                            "🔄 Vérifier les mises à jour OTA (v${BuildConfig.VERSION_NAME})",
                            "🧭 Assistant de configuration initiale",
                            "Adapter la taille d'écran (${activeProfile.label})",
                            "Importer une photo de ma voiture (Galerie)",
                            "❄️ Pont Véhicule · Clim & Modes OEM / BYD",
                            "Touches du volant",
                            "ℹ ${getString(R.string.credits_title)}"
                        )
                    ) { _, which ->
                        when (which) {
                            0 -> LicenseManager.showActivationDialog(this) { recreate() }
                            1 -> openLspiOverlay()
                            2 -> openAlgeriaMapsDialog()
                            3 -> openAmbientLightingDialog()
                            4 -> openAudioEqualizerDialog()
                            5 -> CockpitLocaleHelper.showLanguagePicker(this, prefs) { recreate() }
                            6 -> CockpitComplianceDialogs.showCompatibilityDialog(this)
                            7 -> OtaUpdater.checkManually(this)
                            8 -> OnboardingWizard.show(this, prefs, onOpenObd = { if (isPro) handleObdClick() }) { recreate() }
                            9 -> showTabletProfilePickerDialog()
                            10 -> openCarPhotoPicker()
                            11 -> openOemBridgeConfig()
                            12 -> SteeringWheelDialog.show(this, engineSound)
                            13 -> CockpitComplianceDialogs.showCreditsDialog(this)
                        }
                    }
                    .setNegativeButton(getString(R.string.btn_close), null)
                    .show()
                return
            }
            val stdLic = LicenseManager.getStatus(this)
            val coolrayLabel = resolveCoolrayVoiceApp()?.label ?: "Associer APK"
            AlertDialog.Builder(this)
                .setTitle("AutoProdz Standard · ${stdLic.deviceId}")
                .setItems(
                    arrayOf(
                        "🔑 Licence Standard (${stdLic.modeLabel})",
                        "🎙 Coolray Voice ($coolrayLabel)",
                        "🛡 Surveillance LSPI 1.5T (Mode $01 + $06)",
                        "🗺️ Maps Algérie · 58 Wilayas & GPS",
                        "💡 Lumière d'ambiance ($ambientLabel)",
                        "🎛️ Égaliseur Sono & Basses ($eqLabel)",
                        "🌐 ${getString(R.string.lang_selector_title)}",
                        "📻 ${getString(R.string.compat_title)}",
                        "Adapter la taille d'écran (${activeProfile.label})",
                        "Importer une photo de ma voiture (Galerie)",
                        "🔄 Vérifier les mises à jour OTA (v${BuildConfig.VERSION_NAME})",
                        "🧭 Assistant de configuration initiale",
                        "Débloquer Version PRO (Thèmes 3D · OBD2 Pro · Pneus TPMS)",
                        "❄️ Pont Véhicule · Clim & Modes OEM / BYD",
                        "Touches du volant",
                        "ℹ ${getString(R.string.credits_title)}"
                    )
                ) { _, which ->
                    when (which) {
                        0 -> LicenseManager.showActivationDialog(this) { recreate() }
                        1 -> launchCoolrayVoiceOrPicker(forcePicker = false)
                        2 -> openLspiOverlay()
                        3 -> openAlgeriaMapsDialog()
                        4 -> openAmbientLightingDialog()
                        5 -> openAudioEqualizerDialog()
                        6 -> CockpitLocaleHelper.showLanguagePicker(this, prefs) { recreate() }
                        7 -> CockpitComplianceDialogs.showCompatibilityDialog(this)
                        8 -> showTabletProfilePickerDialog()
                        9 -> openCarPhotoPicker()
                        10 -> OtaUpdater.checkManually(this)
                        11 -> OnboardingWizard.show(this, prefs, onOpenObd = {}) { recreate() }
                        12 -> AlertDialog.Builder(this)
                            .setTitle("AutoProdz Launcher PRO (Payante)")
                            .setMessage(
                                "La version Standard offre 48h d'essai gratuit puis nécessite une clé.\n\n" +
                                    "La version PRO inclut en plus :\n" +
                                    "• Thèmes Cockpit 3D et silhouettes vectorielles\n" +
                                    "• OBD2 Pro complet (Bluetooth, BLE, Wi-Fi + Scan DTC lecture seule)\n" +
                                    "• Capteur pression pneus TPMS BLE léger\n" +
                                    "• Matrice Vocale IA (Jarvis / Darija DZ / Arabe / FR)\n\n" +
                                    "Contactez AutoPro DZ : 05 57 76 78 04 (autoprodz-a7071.web.app)."
                            )
                            .setPositiveButton("OK", null)
                            .show()
                        13 -> openOemBridgeConfig()
                        14 -> SteeringWheelDialog.show(this, engineSound)
                        15 -> CockpitComplianceDialogs.showCreditsDialog(this)
                    }
                }
                .setNegativeButton(getString(R.string.btn_close), null)
                .show()
            return
        }

        val colorObj = CockpitThemes.accentById(activeColorId)
        val licStatus = LicenseManager.getStatus(this)
        val coolrayProLabel = resolveCoolrayVoiceApp()?.label ?: "Associer APK"
        AlertDialog.Builder(this)
            .setTitle("Thèmes 3D, Ambiance, Sono & Maps DZ")
            .setItems(
                arrayOf(
                    "Catalogue Modèles Réels (Télécharger / Importer)",
                    "Thèmes Animés Live (${activeTheme.badge})",
                    "🛡 Surveillance LSPI 1.5T (Mode $01 + $06)",
                    "💡 Lumière d'ambiance ($ambientLabel)",
                    "🎛️ Égaliseur Sono & Basses ($eqLabel)",
                    "🗺️ Maps Algérie · 58 Wilayas & GPS",
                    "Effet Cockpit 3D (${if (is3DMode) "Activé ✓" else "Désactivé"})",
                    "Couleur d'ambiance (${colorObj.name})",
                    "Mode Jour / Nuit (${dayNightMode.shortLabel})",
                    "🌐 ${getString(R.string.lang_selector_title)}",
                    "📻 ${getString(R.string.compat_title)}",
                    "Matrice Vocale IA (${VoiceMatrixEngine.getMatrixName(prefs)})",
                    "🎙 Coolray Voice ($coolrayProLabel)",
                    "Importer une photo de ma voiture (Galerie)",
                    "Adapter la taille d'écran (${activeProfile.label})",
                    "Son moteur (${if (prefs.getBoolean("engine_on", false)) "Activé" else "Désactivé"})",
                    "Jauges Sport & Force-G (Canvas)",
                    "Caméras (Wi-Fi / RTSP / USB / Interne)",
                    "🔑 Licence (${licStatus.modeLabel})",
                    "🔄 Mise à jour OTA (v${BuildConfig.VERSION_NAME})",
                    "🧭 Assistant 1er démarrage",
                    "❄️ Pont Véhicule · Clim & Modes OEM / BYD",
                    "Touches du volant",
                    "ℹ ${getString(R.string.credits_title)}"
                )
            ) { _, which ->
                when (which) {
                    0 -> showRealCarModelsDialog()
                    1 -> showCarThemePickerDialog()
                    2 -> openLspiOverlay()
                    3 -> openAmbientLightingDialog()
                    4 -> openAudioEqualizerDialog()
                    5 -> openAlgeriaMapsDialog()
                    6 -> {
                        is3DMode = !is3DMode
                        prefs.edit().putBoolean("cockpit_3d", is3DMode).apply()
                        applyCarTheme(activeTheme)
                        Toast.makeText(
                            this,
                            if (is3DMode) "Cockpit 3D activé" else "Cockpit 2D classique activé",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    7 -> showAccentColorPickerDialog()
                    8 -> showDayNightPickerDialog()
                    9 -> CockpitLocaleHelper.showLanguagePicker(this, prefs) { recreate() }
                    10 -> CockpitComplianceDialogs.showCompatibilityDialog(this)
                    11 -> showVoiceMatrixDialog(autoStartListening = false)
                    12 -> launchCoolrayVoiceOrPicker(forcePicker = false)
                    13 -> openCarPhotoPicker()
                    14 -> showTabletProfilePickerDialog()
                    15 -> EngineSoundDialog.show(
                        this,
                        engineSound,
                        prefs,
                        onBackgroundPermRequest = { requestEngineBgNotificationPermIfNeeded() }
                    ) {}
                    16 -> startActivity(Intent(this, GaugeClusterActivity::class.java))
                    17 -> {
                        if (!SpeedSafetyGuard.blockIfMoving(this, latestObd.speedKmh, gpsSpeedKmh)) {
                            startActivity(Intent(this, CameraActivity::class.java))
                        }
                    }
                    18 -> LicenseManager.showActivationDialog(this) { recreate() }
                    19 -> OtaUpdater.checkManually(this)
                    20 -> OnboardingWizard.show(this, prefs, onOpenObd = { handleObdClick() }) { recreate() }
                    21 -> openOemBridgeConfig()
                    22 -> SteeringWheelDialog.show(this, engineSound)
                    23 -> CockpitComplianceDialogs.showCreditsDialog(this)
                }
            }
            .setNegativeButton(getString(R.string.btn_close), null)
            .show()
    }

    private fun showAccentColorPickerDialog() {
        val labels = CockpitThemes.ACCENT_COLORS.map { c ->
            val mark = if (c.id == activeColorId) "✓ " else ""
            "$mark${c.name}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Couleur d'ambiance Cockpit")
            .setItems(labels) { _, idx ->
                val chosen = CockpitThemes.ACCENT_COLORS[idx]
                activeColorId = chosen.id
                prefs.edit().putString("color_id", chosen.id).apply()
                applyCarTheme(activeTheme)
                Toast.makeText(this, "Couleur appliquée : ${chosen.name}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Retour") { _, _ -> showThemeAndTabletDialog() }
            .show()
    }

    private fun showDayNightPickerDialog() {
        val modes = DayNightMode.values()
        val labels = modes.map { m ->
            val mark = if (m == dayNightMode) "✓ " else ""
            "$mark${m.label}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Mode Jour / Nuit")
            .setItems(labels) { _, idx ->
                val chosen = modes[idx]
                dayNightMode = chosen
                prefs.edit().putString("day_night_mode", chosen.id).apply()
                resolvedIsDay = CockpitThemes.resolveIsDay(dayNightMode, lightLux)
                applyCarTheme(activeTheme)
                Toast.makeText(this, "Mode activé : ${chosen.label}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Retour") { _, _ -> showThemeAndTabletDialog() }
            .show()
    }

    private fun openCarPhotoPicker() {
        try {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            @Suppress("DEPRECATION")
            startActivityForResult(Intent.createChooser(intent, "Choisir la photo de votre voiture"), REQ_PICK_CAR_IMAGE)
        } catch (_: Exception) {
            Toast.makeText(this, "Sélecteur d'images indisponible", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Compatibility API 21-34")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_CAR_IMAGE && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            Thread {
                val saved = CarModelStore.importUserImageFromUri(applicationContext, uri)
                runOnUiThread {
                    if (saved != null) {
                        prefs.edit()
                            .putString("custom_car_file", saved.absolutePath)
                            .putString("custom_car_label", "MA VOITURE")
                            .apply()
                        applyCarTheme(activeTheme)
                        Toast.makeText(this, "Photo de votre voiture appliquée", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, "Impossible de charger cette image", Toast.LENGTH_SHORT).show()
                    }
                }
            }.start()
        } else if (requestCode == REQ_SPEECH_INTENT && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
            if (!spoken.isNullOrEmpty() && isPro) {
                voiceTranscriptSetter?.invoke(spoken)
                voiceCommandDispatcher?.invoke(spoken)
            }
        }
    }

    private fun showRealCarModelsDialog() {
        val density = resources.displayMetrics.density
        val pad = (14 * density).roundToInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (10 * density).roundToInt(), pad, (6 * density).roundToInt())
            setBackgroundColor(Color.parseColor("#0D131F"))
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, (8 * density).roundToInt())
        }
        val statusLabel = TextView(this).apply {
            text = "Modèles studio HD · Téléchargement direct ou Galerie"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val accentHex = currentAccentHex()
        val btnImportPhoto = Button(this).apply {
            text = "Ma Photo"
            isAllCaps = false
            textSize = 11f
            setTextColor(Color.parseColor("#081018"))
            setBackgroundColor(Color.parseColor(accentHex))
        }
        headerRow.addView(statusLabel)
        headerRow.addView(btnImportPhoto)
        root.addView(headerRow)

        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val scroll = ScrollView(this).apply {
            addView(listContainer)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (310 * density).roundToInt()
            )
        }
        root.addView(scroll)

        var dialogRef: AlertDialog? = null
        btnImportPhoto.setOnClickListener {
            dialogRef?.dismiss()
            openCarPhotoPicker()
        }

        fun renderEntries(entries: List<CarModelEntry>) {
            listContainer.removeAllViews()
            val activeCustom = prefs.getString("custom_car_file", null)

            entries.forEach { entry ->
                val localFile = CarModelStore.localFileForId(this, entry.id)
                val isDownloaded = localFile.exists()
                val isBuiltin = entry.builtinDrawableRes != null
                val isCurrentlyActive = (activeCustom != null && activeCustom == localFile.absolutePath) ||
                    (activeCustom == null && isBuiltin && activeTheme.id == entry.themeId)

                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding((10 * density).roundToInt(), (8 * density).roundToInt(), (10 * density).roundToInt(), (8 * density).roundToInt())
                    background = CockpitThemes.buildCardDrawable(
                        activeTheme,
                        accentHex,
                        12f,
                        density,
                        isDay = false,
                        is3D = is3DMode,
                        active = isCurrentlyActive
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = (8 * density).roundToInt()
                    }
                }

                val thumb = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(Color.parseColor("#080B12"))
                    layoutParams = LinearLayout.LayoutParams(
                        (112 * density).roundToInt(),
                        (52 * density).roundToInt()
                    ).apply {
                        marginEnd = (10 * density).roundToInt()
                    }
                }
                if (isBuiltin && entry.builtinDrawableRes != null) {
                    thumb.setImageResource(entry.builtinDrawableRes)
                } else if (isDownloaded) {
                    CarModelStore.decodeSampledFile(localFile, 320)?.let { thumb.setImageBitmap(it) }
                } else {
                    thumb.setImageResource(R.drawable.ic_carplay)
                    Thread {
                        val preview = CarModelStore.fetchPreviewBitmap(entry)
                        if (preview != null) {
                            runOnUiThread { thumb.setImageBitmap(preview) }
                        }
                    }.start()
                }

                val infoCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = (8 * density).roundToInt()
                    }
                }
                val tvName = TextView(this).apply {
                    text = entry.name
                    setTextColor(Color.WHITE)
                    textSize = 13f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                }
                val tvCat = TextView(this).apply {
                    text = if (isDownloaded && !isBuiltin) "${entry.brand} · Téléchargé ✓" else "${entry.brand} · ${entry.category}"
                    setTextColor(Color.parseColor("#94A3B8"))
                    textSize = 11f
                }
                infoCol.addView(tvName)
                infoCol.addView(tvCat)

                val btnAction = Button(this).apply {
                    isAllCaps = false
                    textSize = 11f
                    text = when {
                        isCurrentlyActive -> "Actif ✓"
                        isBuiltin || isDownloaded -> "Appliquer"
                        else -> "Télécharger"
                    }
                    setTextColor(Color.WHITE)
                    background = CockpitThemes.buildCardDrawable(
                        activeTheme,
                        accentHex,
                        8f,
                        density,
                        isDay = false,
                        is3D = is3DMode,
                        active = isCurrentlyActive
                    )
                }

                btnAction.setOnClickListener {
                    val targetTheme = CockpitThemes.byId(entry.themeId)
                    if (isBuiltin) {
                        activeTheme = targetTheme
                        prefs.edit()
                            .putString("car_theme_id", targetTheme.id)
                            .remove("custom_car_file")
                            .remove("custom_car_label")
                            .apply()
                        applyCarTheme(targetTheme)
                        dialogRef?.dismiss()
                        Toast.makeText(this, "${entry.name} appliqué", Toast.LENGTH_SHORT).show()
                    } else if (isDownloaded) {
                        activeTheme = targetTheme
                        prefs.edit()
                            .putString("car_theme_id", targetTheme.id)
                            .putString("custom_car_file", localFile.absolutePath)
                            .putString("custom_car_label", entry.name.uppercase(Locale.US))
                            .apply()
                        applyCarTheme(targetTheme)
                        dialogRef?.dismiss()
                        Toast.makeText(this, "${entry.name} appliqué", Toast.LENGTH_SHORT).show()
                    } else {
                        btnAction.isEnabled = false
                        btnAction.text = "..."
                        statusLabel.text = "Téléchargement de ${entry.name}..."
                        Thread {
                            val downloaded = CarModelStore.downloadModelPng(applicationContext, entry)
                            runOnUiThread {
                                if (downloaded != null) {
                                    activeTheme = targetTheme
                                    prefs.edit()
                                        .putString("car_theme_id", targetTheme.id)
                                        .putString("custom_car_file", downloaded.absolutePath)
                                        .putString("custom_car_label", entry.name.uppercase(Locale.US))
                                        .apply()
                                    applyCarTheme(targetTheme)
                                    dialogRef?.dismiss()
                                    Toast.makeText(this, "${entry.name} téléchargé et activé", Toast.LENGTH_SHORT).show()
                                } else {
                                    btnAction.isEnabled = true
                                    btnAction.text = "Réessayer"
                                    statusLabel.text = "Connexion requise pour télécharger ${entry.name}"
                                    Toast.makeText(this, "Vérifiez votre connexion Wi-Fi/4G", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }.start()
                    }
                }

                card.addView(thumb)
                card.addView(infoCol)
                card.addView(btnAction)
                listContainer.addView(card)
            }
        }

        renderEntries(CarModelStore.builtinFallbackCatalog())

        dialogRef = AlertDialog.Builder(this)
            .setTitle("Modèles de Voitures Réels")
            .setView(root)
            .setNegativeButton("Fermer", null)
            .create()
        dialogRef.show()

        Thread {
            val (onlineList, fromNetwork) = CarModelStore.fetchOnlineCatalog()
            runOnUiThread {
                if (dialogRef?.isShowing == true) {
                    statusLabel.text = if (fromNetwork) {
                        "Catalogue AutoPro DZ connecté (${onlineList.size} modèles réels)"
                    } else {
                        "Mode hors-ligne · ${onlineList.size} modèles studio inclus"
                    }
                    renderEntries(onlineList)
                }
            }
        }.start()
    }

    private fun showCarThemePickerDialog() {
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        var animEnabled = prefs.getBoolean("live_theme_anim", true)
        var showCarGlobal = prefs.getBoolean("live_theme_show_car", false)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(14))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#F50B1220"), Color.parseColor("#F8060A14"))
            ).apply {
                cornerRadius = 18f * density
                setStroke(dp(1), Color.parseColor("#4438BDF8"))
            }
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(10))
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "🎨 Thèmes Animés Live (${CockpitThemes.ALL_THEMES.size})"
            setTextColor(Color.WHITE)
            textSize = 17f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        titleCol.addView(TextView(this).apply {
            text = "11 scènes inspirées de votre vidéo + 5 créations bonus · 100% hors-ligne"
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 11.5f
        })
        headerRow.addView(titleCol)
        root.addView(headerRow)

        val toggleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(12))
        }

        fun styleTogglePill(tv: TextView, active: Boolean, activeHex: String) {
            val activeCol = Color.parseColor(activeHex)
            tv.setTextColor(if (active) Color.WHITE else Color.parseColor("#CBD5E1"))
            tv.background = GradientDrawable().apply {
                cornerRadius = 20f * density
                setColor(
                    if (active) Color.argb(68, Color.red(activeCol), Color.green(activeCol), Color.blue(activeCol))
                    else Color.parseColor("#221E293B")
                )
                setStroke(dp(1), if (active) activeCol else Color.parseColor("#4464748B"))
            }
        }

        val btnAnimToggle = TextView(this).apply {
            text = if (animEnabled) "✨ Animation : ON" else "⏸ Animation : OFF"
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(9), dp(14), dp(9))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }
        styleTogglePill(btnAnimToggle, animEnabled, "#22D3EE")

        val btnCarToggle = TextView(this).apply {
            text = if (showCarGlobal) "🚗 Voiture centrale : ON" else "🌌 Plein écran pur : ON"
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(9), dp(14), dp(9))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        styleTogglePill(btnCarToggle, showCarGlobal, "#FB923C")

        btnAnimToggle.setOnClickListener {
            animEnabled = !animEnabled
            prefs.edit().putBoolean("live_theme_anim", animEnabled).apply()
            btnAnimToggle.text = if (animEnabled) "✨ Animation : ON" else "⏸ Animation : OFF"
            styleTogglePill(btnAnimToggle, animEnabled, "#22D3EE")
            applyCarTheme(activeTheme)
        }
        btnCarToggle.setOnClickListener {
            showCarGlobal = !showCarGlobal
            prefs.edit().putBoolean("live_theme_show_car", showCarGlobal).apply()
            btnCarToggle.text = if (showCarGlobal) "🚗 Voiture centrale : ON" else "🌌 Plein écran pur : ON"
            styleTogglePill(btnCarToggle, showCarGlobal, "#FB923C")
            applyCarTheme(activeTheme)
        }

        toggleRow.addView(btnAnimToggle)
        toggleRow.addView(btnCarToggle)
        root.addView(toggleRow)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(360)
            )
            isVerticalScrollBarEnabled = true
        }
        val listCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, dp(4), dp(4))
        }

        var dialogRef: AlertDialog? = null

        fun addCategorySection(label: String, themes: List<CockpitCarTheme>) {
            if (themes.isEmpty()) return
            listCol.addView(TextView(this).apply {
                text = label
                setTextColor(Color.parseColor("#38BDF8"))
                textSize = 11.5f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(dp(4), dp(10), dp(4), dp(6))
            })

            themes.forEach { t ->
                val isSelected = t.id == activeTheme.id
                val swatchColor = try { Color.parseColor(t.accentHex) } catch (_: Exception) { Color.CYAN }
                val bgTop = try { Color.parseColor(t.topBgHex) } catch (_: Exception) { Color.parseColor("#0F172A") }
                val bgBot = try { Color.parseColor(t.bottomBgHex) } catch (_: Exception) { Color.parseColor("#020617") }

                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(7) }
                    background = GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT,
                        intArrayOf(
                            Color.argb(if (isSelected) 220 else 165, Color.red(bgTop), Color.green(bgTop), Color.blue(bgTop)),
                            Color.argb(if (isSelected) 200 else 145, Color.red(bgBot), Color.green(bgBot), Color.blue(bgBot))
                        )
                    ).apply {
                        cornerRadius = 14f * density
                        setStroke(
                            dp(if (isSelected) 2 else 1),
                            if (isSelected) swatchColor else Color.argb(85, Color.red(swatchColor), Color.green(swatchColor), Color.blue(swatchColor))
                        )
                    }
                }

                if (t.backdropRes != 0) {
                    val thumb = ImageView(this).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(72), dp(42)).apply { marginEnd = dp(12) }
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        background = GradientDrawable().apply {
                            cornerRadius = 8f * density
                            setColor(bgTop)
                            setStroke(dp(1), if (isSelected) swatchColor else Color.argb(110, 255, 255, 255))
                        }
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
                            outlineProvider = object : android.view.ViewOutlineProvider() {
                                override fun getOutline(view: View, outline: android.graphics.Outline) {
                                    outline.setRoundRect(0, 0, view.width, view.height, 8f * density)
                                }
                            }
                            clipToOutline = true
                        }
                        try {
                            val opts = android.graphics.BitmapFactory.Options().apply {
                                inSampleSize = 8
                                inPreferredConfig = Bitmap.Config.RGB_565
                            }
                            val bmp = android.graphics.BitmapFactory.decodeResource(resources, t.backdropRes, opts)
                            if (bmp != null) setImageBitmap(bmp)
                        } catch (_: Throwable) {}
                    }
                    row.addView(thumb)
                } else {
                    val swatch = View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(72), dp(42)).apply { marginEnd = dp(12) }
                        background = GradientDrawable(
                            GradientDrawable.Orientation.TL_BR,
                            intArrayOf(swatchColor, bgTop, bgBot)
                        ).apply {
                            cornerRadius = 8f * density
                            setStroke(dp(1), if (isSelected) swatchColor else Color.argb(110, 255, 255, 255))
                        }
                    }
                    row.addView(swatch)
                }

                val textCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val titleRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                titleRow.addView(TextView(this).apply {
                    text = t.title
                    setTextColor(Color.WHITE)
                    textSize = 13f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                })
                if (t.isPhotoReal) {
                    titleRow.addView(TextView(this).apply {
                        text = " 4K RÉEL"
                        setTextColor(swatchColor)
                        textSize = 9.5f
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        setPadding(dp(6), 0, 0, 0)
                    })
                }
                textCol.addView(titleRow)
                textCol.addView(TextView(this).apply {
                    text = if (t.showHeroCar) "${t.subtitle} · Voiture incluse" else t.subtitle
                    setTextColor(Color.parseColor("#CBD5E1"))
                    textSize = 10.5f
                })
                row.addView(textCol)

                row.addView(TextView(this).apply {
                    text = if (isSelected) "✓ ACTIF" else "Choisir"
                    setTextColor(if (isSelected) swatchColor else Color.parseColor("#94A3B8"))
                    textSize = 11f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setPadding(dp(8), dp(4), dp(4), dp(4))
                })

                row.setOnClickListener {
                    activeTheme = t
                    prefs.edit()
                        .putString("car_theme_id", t.id)
                        .remove("custom_car_file")
                        .remove("custom_car_label")
                        .apply()
                    applyCarTheme(t)
                    Toast.makeText(this, "Thème live activé : ${t.badge}", Toast.LENGTH_SHORT).show()
                    dialogRef?.dismiss()
                }

                listCol.addView(row)
            }
        }

        val realThemes = CockpitThemes.ALL_THEMES.filter { it.isPhotoReal }
        val videoVolumetric = CockpitThemes.ALL_THEMES.filter { !it.isPhotoReal && it.category == "VIDÉO" }
        val bonusThemes = CockpitThemes.ALL_THEMES.filter { it.category != "VIDÉO" }
        addCategorySection("📸 THÈMES 4K PHOTORÉALISTES LIVE (${realThemes.size})", realThemes)
        addCategorySection("🎬 SCÈNES VIDÉO VOLUMÉTRIQUES (${videoVolumetric.size})", videoVolumetric)
        addCategorySection("✨ CRÉATIONS BONUS (${bonusThemes.size})", bonusThemes)

        scroll.addView(listCol)
        root.addView(scroll)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10), 0, 0)
        }
        val btnBack = TextView(this).apply {
            text = "← Retour"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable().apply {
                cornerRadius = 16f * density
                setColor(Color.parseColor("#331E293B"))
                setStroke(dp(1), Color.parseColor("#5564748B"))
            }
            setOnClickListener {
                dialogRef?.dismiss()
                showThemeAndTabletDialog()
            }
        }
        val btnClose = TextView(this).apply {
            text = "Fermer"
            setTextColor(Color.WHITE)
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(dp(18), dp(8), dp(18), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
            background = GradientDrawable().apply {
                cornerRadius = 16f * density
                setColor(Color.parseColor("#4438BDF8"))
                setStroke(dp(1), Color.parseColor("#AA38BDF8"))
            }
            setOnClickListener { dialogRef?.dismiss() }
        }
        btnRow.addView(btnBack)
        btnRow.addView(btnClose)
        root.addView(btnRow)

        val dialog = AlertDialog.Builder(this)
            .setView(root)
            .create()
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dialogRef = dialog
        dialog.show()
    }

    private fun showTabletProfilePickerDialog() {
        val profiles = TabletSizeProfile.values()
        val labels = profiles.map { p ->
            val mark = if (p == activeProfile) "✓ " else ""
            "$mark${p.label}"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Taille Écran / Autoradio")
            .setItems(labels) { _, idx ->
                val chosen = profiles[idx]
                activeProfile = chosen
                prefs.edit().putString("tablet_profile", chosen.id).apply()
                applyTabletProfile(chosen)
                applyCarTheme(activeTheme)
                Toast.makeText(this, "Profil écran : ${chosen.label}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Retour") { _, _ -> showThemeAndTabletDialog() }
            .show()
    }

    private fun applyCarTheme(theme: CockpitCarTheme) {
        val density = resources.displayMetrics.density
        val effectiveTheme = if (isPro) theme else CockpitThemes.ALL_THEMES.first()
        val effective3D = isPro && is3DMode
        resolvedIsDay = if (isPro) CockpitThemes.resolveIsDay(dayNightMode, lightLux) else false
        val accentHex = if (isPro) currentAccentHex() else "#22D3EE"
        val accent = Color.parseColor(accentHex)

        rootCockpit.background = CockpitThemes.buildBackgroundDrawable(effectiveTheme, accentHex, resolvedIsDay, effective3D)
        val liveAnimEnabled = prefs.getBoolean("live_theme_anim", true)
        liveThemeView?.setTheme(
            effectiveTheme.sceneId,
            accentHex,
            resolvedIsDay,
            liveAnimEnabled,
            effectiveTheme.backdropRes
        )
        AmbientLightingController.attach(rootCockpit, accentHex)
        AmbientLightingController.updateThemeAccent(this, accentHex)
        carFloorGlow.background = CockpitThemes.buildFloorGlowDrawable(accentHex, resolvedIsDay, effective3D, density)
        btnTheme.background = CockpitThemes.buildCardDrawable(effectiveTheme, accentHex, 20f, density, resolvedIsDay, effective3D)
        btnDayNight.background = CockpitThemes.buildCardDrawable(
            effectiveTheme,
            accentHex,
            20f,
            density,
            resolvedIsDay,
            effective3D,
            active = dayNightMode != DayNightMode.AUTO
        )
        ivTheme.setColorFilter(accent)
        btnHeroVoiceAi.background = CockpitThemes.buildCardDrawable(effectiveTheme, accentHex, 20f, density, resolvedIsDay, effective3D)
        ivHeroVoice.setColorFilter(accent)
        if (isPro) {
            val matrixName = VoiceMatrixEngine.getMatrixName(prefs)
            btnVoiceAi.background = CockpitThemes.buildCardDrawable(effectiveTheme, accentHex, 20f, density, resolvedIsDay, effective3D)
            ivVoice.setColorFilter(accent)
            tvVoiceBadge.text = matrixName
            tvHeroVoiceBadge.text = matrixName
        } else {
            tvHeroVoiceBadge.text = resolveCoolrayVoiceApp()?.label ?: "Coolray Voice"
        }

        tvDayNight.text = when (dayNightMode) {
            DayNightMode.DAY -> "☀ JOUR"
            DayNightMode.NIGHT -> "🌙 NUIT"
            DayNightMode.AUTO -> if (resolvedIsDay) "◐ AUTO·J" else "◐ AUTO·N"
        }

        val sizeTag = when (resolvedTabletProfile(activeProfile)) {
            TabletSizeProfile.COMPACT -> "7\""
            TabletSizeProfile.MEDIUM -> "10\""
            TabletSizeProfile.LARGE -> "12\"+"
            TabletSizeProfile.AUTO -> "AUTO"
        }
        tvThemeBadge.text = if (isPro) {
            "${effectiveTheme.badge.take(10)} · ${if (effective3D) "3D" else "2D"} · $sizeTag"
        } else {
            "STANDARD · $sizeTag"
        }

        // Voiture centrale : photo téléchargée/importée OU rendu studio photoréaliste du thème
        val customPath = prefs.getString("custom_car_file", null)
        val customBmp: Bitmap? = if (!customPath.isNullOrBlank()) {
            CarModelStore.decodeSampledFile(File(customPath))
        } else {
            null
        }
        if (customBmp != null) {
            ivHeroCar.setImageBitmap(customBmp)
        } else {
            ivHeroCar.setImageResource(effectiveTheme.carDrawableRes)
        }
        val showHeroCar = customBmp != null || prefs.getBoolean("live_theme_show_car", false) || effectiveTheme.showHeroCar
        val heroVis = if (showHeroCar) View.VISIBLE else View.INVISIBLE
        ivHeroCar.visibility = heroVis
        carFloorGlow.visibility = heroVis

        // Cartes verre teintées au thème + profondeur 3D + Jour/Nuit
        listOf(
            cardSpeed, cardRange, cardHealth, cardBattery, cardTpms,
            btnCapteurs, btnScanDtc, btnThemeGpsTile,
            widgetAppsSuggest, widgetDriveMode, widgetRamManager, widgetQuickTools,
            dockSlot1, dockSlot2, dockCarplay, dockClimate, dockAndroidAuto, dockRadio, dockAllApps
        ).forEach { v ->
            v.background = CockpitThemes.buildCardDrawable(effectiveTheme, accentHex, 14f, density, resolvedIsDay, effective3D)
        }

        btnApBrand.background = CockpitThemes.buildCardDrawable(effectiveTheme, accentHex, 18f, density, resolvedIsDay, effective3D)
        tvApBrandSub.setTextColor(accent)
        cardClock.background = CockpitThemes.buildCardDrawable(effectiveTheme, accentHex, 16f, density, resolvedIsDay, effective3D)
        clockAccentBar.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = 3f * density
            setColor(accent)
        }
        boxTripTotal.background = CockpitThemes.buildCardDrawable(effectiveTheme, accentHex, 16f, density, resolvedIsDay, effective3D)
        listOf(btnQaMaps, btnQaCamera, btnQaEq, btnQaAmbient, btnQaObd, btnQaThemes).forEach { pill ->
            pill.background = CockpitThemes.buildCardDrawable(effectiveTheme, accentHex, 18f, density, resolvedIsDay, effective3D)
        }
        listOf(ivQaMaps, ivQaCamera, ivQaEq, ivQaAmbient, ivQaObd, ivQaThemes, ivUtilGauges, ivUtilRadio, ivUtilLspi).forEach { iv ->
            iv.setColorFilter(accent)
        }
        btnWidgetAppMgr.background = CockpitThemes.buildCardDrawable(effectiveTheme, accentHex, 12f, density, resolvedIsDay, effective3D, active = true)
        btnWidgetAppMgr.setTextColor(if (resolvedIsDay) Color.parseColor("#0F172A") else Color.WHITE)

        homeSpeedDial.accentColor = accent
        homeSpeedDial.isDayMode = resolvedIsDay
        homeSpeedDial.invalidate()

        apply3DCockpitPerspective(effective3D, density)
        applyDayNightTextPalette(cockpitHome, resolvedIsDay)

        ivTileObd.setColorFilter(accent)
        tvRpmValue.setTextColor(accent)
        tvDrawerTitle.setTextColor(accent)
        fuelTrack.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = 4f * density
            setColor(if (resolvedIsDay) Color.argb(38, 15, 23, 42) else Color.argb(55, 255, 255, 255))
        }
        fuelFill.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = 4f * density
            setColor(accent)
        }
        renderFanBars(prefs.getInt("climate_fan", 2))
        renderDriveMode()

        if (isPro && latestObd.connected) {
            btnObd.background = CockpitThemes.buildCardDrawable(effectiveTheme, accentHex, 20f, density, resolvedIsDay, effective3D, active = true)
            ivObd.setColorFilter(accent)
            tvObdStatus.setTextColor(accent)
        } else {
            btnObd.background = CockpitThemes.buildCardDrawable(effectiveTheme, accentHex, 20f, density, resolvedIsDay, effective3D, active = false)
            val offClr = Color.parseColor(if (resolvedIsDay) "#475569" else "#94A3B8")
            ivObd.setColorFilter(offClr)
            tvObdStatus.setTextColor(offClr)
            if (isPro && !latestObd.connecting) tvObdStatus.text = "OBD2"
        }

        updateConnectivityStatus()
        updateBatteryInfo()
        updateTripCounters()
        refreshDashboardIndicators()
        refreshSpeedAndRpm()
        applyAutoCleanMode()
        if (isPro) {
            applyTpmsReadings(latestTpms)
        }
        selectGear(prefs.getString("gear", "P") ?: "P")
        renderClimatePill(btnAc, prefs.getBoolean("climate_ac", true))
        renderClimatePill(btnAuto, prefs.getBoolean("climate_auto", false))
        renderClimatePill(btnRecy, prefs.getBoolean("climate_recy", false))

        refreshBrandVinLabel()
    }

    private fun apply3DCockpitPerspective(is3D: Boolean, density: Float) {
        val camDist = 12000f * density
        colLeft.cameraDistance = camDist
        colCenter.cameraDistance = camDist
        colRight.cameraDistance = camDist

        colLeft.rotationY = if (is3D) 5.5f else 0f
        colRight.rotationY = if (is3D) -5.5f else 0f
        colLeft.scaleY = if (is3D) 0.985f else 1f
        colRight.scaleY = if (is3D) 0.985f else 1f

        if (!is3D) {
            ivHeroCar.rotationY = 0f
        }

        val elev = if (is3D) 8f * density else 0f
        listOf(
            cardSpeed, cardRange, cardHealth, cardBattery, cardTpms,
            btnCapteurs, btnScanDtc, btnThemeGpsTile,
            widgetAppsSuggest, widgetDriveMode, widgetRamManager, widgetQuickTools,
            dockSlot1, dockSlot2, dockCarplay, dockClimate, dockAndroidAuto, dockRadio, dockAllApps
        ).forEach { v ->
            v.elevation = elev
        }
    }

    private fun applyDayNightTextPalette(view: View, isDay: Boolean) {
        val primary = Color.parseColor(if (isDay) "#0F172A" else "#FFFFFF")
        val secondary = Color.parseColor(if (isDay) "#475569" else "#94A3B8")
        if (view is TextView) {
            when (view.tag) {
                "txt_primary" -> view.setTextColor(primary)
                "txt_secondary" -> view.setTextColor(secondary)
            }
        } else if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                applyDayNightTextPalette(view.getChildAt(i), isDay)
            }
        }
    }

    private fun applyTabletProfile(profile: TabletSizeProfile) {
        val resolved = resolvedTabletProfile(profile)
        val density = resources.displayMetrics.density
        when (resolved) {
            TabletSizeProfile.COMPACT -> {
                val pad = (8 * density).roundToInt()
                cockpitHome.setPadding(pad, (5 * density).roundToInt(), pad, (6 * density).roundToInt())
                clock.textSize = 21f
                tvSpeedValue.textSize = 26f
                tvRangeValue.textSize = 13f
                dockClimateTemp.textSize = 17f
                tvObdStatus.setMaxWidth((88 * density).roundToInt())
                tvThemeBadge.setMaxWidth((86 * density).roundToInt())
                tvVoiceBadge.setMaxWidth((58 * density).roundToInt())
                dockBar.layoutParams = (dockBar.layoutParams as LinearLayout.LayoutParams).apply {
                    height = (48 * density).roundToInt()
                }
                quickActionsStrip.layoutParams = (quickActionsStrip.layoutParams as LinearLayout.LayoutParams).apply {
                    height = (30 * density).roundToInt()
                }
                widgetCardsRow.layoutParams = (widgetCardsRow.layoutParams as LinearLayout.LayoutParams).apply {
                    height = (48 * density).roundToInt()
                }
                setColumnWeights(26f, 48f, 26f)
            }
            TabletSizeProfile.LARGE -> {
                val pad = (18 * density).roundToInt()
                cockpitHome.setPadding(pad, (12 * density).roundToInt(), pad, (12 * density).roundToInt())
                clock.textSize = 29f
                tvSpeedValue.textSize = 40f
                tvRangeValue.textSize = 17f
                dockClimateTemp.textSize = 23f
                tvObdStatus.setMaxWidth((150 * density).roundToInt())
                tvThemeBadge.setMaxWidth((140 * density).roundToInt())
                tvVoiceBadge.setMaxWidth((96 * density).roundToInt())
                dockBar.layoutParams = (dockBar.layoutParams as LinearLayout.LayoutParams).apply {
                    height = (66 * density).roundToInt()
                }
                quickActionsStrip.layoutParams = (quickActionsStrip.layoutParams as LinearLayout.LayoutParams).apply {
                    height = (38 * density).roundToInt()
                }
                widgetCardsRow.layoutParams = (widgetCardsRow.layoutParams as LinearLayout.LayoutParams).apply {
                    height = (64 * density).roundToInt()
                }
                setColumnWeights(23f, 54f, 23f)
            }
            else -> {
                val pad = (14 * density).roundToInt()
                cockpitHome.setPadding(pad, (8 * density).roundToInt(), pad, (10 * density).roundToInt())
                clock.textSize = 25f
                tvSpeedValue.textSize = 32f
                tvRangeValue.textSize = 15f
                dockClimateTemp.textSize = 20f
                tvObdStatus.setMaxWidth((135 * density).roundToInt())
                tvThemeBadge.setMaxWidth((120 * density).roundToInt())
                tvVoiceBadge.setMaxWidth((84 * density).roundToInt())
                dockBar.layoutParams = (dockBar.layoutParams as LinearLayout.LayoutParams).apply {
                    height = (56 * density).roundToInt()
                }
                quickActionsStrip.layoutParams = (quickActionsStrip.layoutParams as LinearLayout.LayoutParams).apply {
                    height = (34 * density).roundToInt()
                }
                widgetCardsRow.layoutParams = (widgetCardsRow.layoutParams as LinearLayout.LayoutParams).apply {
                    height = (56 * density).roundToInt()
                }
                setColumnWeights(24f, 52f, 24f)
            }
        }
        cockpitHome.requestLayout()
    }

    private fun setColumnWeights(left: Float, center: Float, right: Float) {
        (colLeft.layoutParams as LinearLayout.LayoutParams).weight = left
        (colCenter.layoutParams as LinearLayout.LayoutParams).weight = center
        (colRight.layoutParams as LinearLayout.LayoutParams).weight = right
    }

    private fun refreshBrandVinLabel() {
        val customLabel = prefs.getString("custom_car_label", null)
        if (!isPro) {
            tvEcuBrandVin.text = if (!customLabel.isNullOrBlank()) customLabel else "AUTOPRODZ · STANDARD"
            return
        }
        val vin = latestObd.vin
        val brand = latestObd.vinBrand
        tvEcuBrandVin.text = when {
            vin.isNotBlank() && brand.isNotBlank() -> "$brand · VIN $vin"
            vin.isNotBlank() -> "VIN $vin"
            !customLabel.isNullOrBlank() -> customLabel
            else -> activeTheme.badge
        }
    }

    // --- CAPTEURS SYSTÈME ANDROID ---

    private fun registerSystemSensors() {
        val sm = sensorManager ?: return
        listOf(
            Sensor.TYPE_ACCELEROMETER,
            Sensor.TYPE_MAGNETIC_FIELD,
            Sensor.TYPE_LIGHT,
            Sensor.TYPE_PRESSURE
        ).forEach { type ->
            sm.getDefaultSensor(type)?.let { sensor ->
                sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
            }
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        val ev = event ?: return
        when (ev.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                accelVals = ev.values.clone()
                val x = ev.values[0]
                val y = ev.values[1]
                val z = ev.values[2]
                gForce = sqrt(x * x + y * y + z * z) / 9.81f
                if (isPro && is3DMode) {
                    ivHeroCar.rotationY = (x * 0.45f).coerceIn(-3.5f, 3.5f)
                }
                computeCompassHeading()
                refreshSystemSensorLine()
                refreshDashboardIndicators()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                magVals = ev.values.clone()
                computeCompassHeading()
                refreshDashboardIndicators()
            }
            Sensor.TYPE_LIGHT -> {
                lightLux = ev.values[0].roundToInt()
                if (isPro && dayNightMode == DayNightMode.AUTO) {
                    val nextIsDay = CockpitThemes.resolveIsDay(dayNightMode, lightLux)
                    if (nextIsDay != resolvedIsDay) {
                        applyCarTheme(activeTheme)
                    }
                }
            }
            Sensor.TYPE_PRESSURE -> {
                pressureHpa = ev.values[0].roundToInt()
                refreshSystemSensorLine()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private fun computeCompassHeading() {
        val a = accelVals ?: return
        val m = magVals ?: return
        val r = FloatArray(9)
        val i = FloatArray(9)
        if (SensorManager.getRotationMatrix(r, i, a, m)) {
            val orientation = FloatArray(3)
            SensorManager.getOrientation(r, orientation)
            val deg = Math.toDegrees(orientation[0].toDouble()).roundToInt()
            headingDeg = (deg + 360) % 360
        }
    }

    private fun refreshSystemSensorLine() {
        val parts = mutableListOf<String>()
        parts.add(String.format(Locale.US, "G : %.2f", gForce))
        headingDeg?.let { parts.add("Cap : ${it}°") }
        pressureHpa?.let { parts.add("${it} hPa") }
        tvSysSensorsLine.text = parts.joinToString("  ·  ")
        if (!hasLiveVehicleData()) applyAutoCleanMode()
    }

    // --- OBD2 PRO (BLUETOOTH CLASSIC / BLE GATT / WI-FI TCP) ---

    private fun hasBtPermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= 31) {
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun hasBleScanLocationPermission(): Boolean {
        return Build.VERSION.SDK_INT < 23 || Build.VERSION.SDK_INT >= 31 ||
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestBtPermissionsAndRun(action: () -> Unit) {
        if (Build.VERSION.SDK_INT >= 31 && !hasBtPermissions()) {
            pendingActionAfterBtPerm = action
            requestPermissions(
                arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN),
                102
            )
            return
        }
        action()
    }

    private fun tryAutoConnectSavedObd() {
        if (obdClient.isConnected() || obdClient.isConnecting()) return
        val mode = prefs.getString("obd_transport", null) ?: return
        when (mode) {
            ObdTransport.WIFI.id -> {
                val host = prefs.getString("obd_wifi_host", null) ?: return
                val port = prefs.getInt("obd_wifi_port", 35000)
                obdClient.connectWifi(host, port)
            }
            ObdTransport.BLE.id -> {
                val mac = prefs.getString("obd_mac", null) ?: return
                val name = prefs.getString("obd_name", "BLE OBD2") ?: "BLE OBD2"
                if (hasBtPermissions() && isBluetoothEnabled()) {
                    obdClient.connectBle(mac, name)
                }
            }
            else -> {
                val mac = prefs.getString("obd_mac", null) ?: return
                val name = prefs.getString("obd_name", "ELM327") ?: "ELM327"
                if (hasBtPermissions() && isBluetoothEnabled()) {
                    obdClient.connectBluetoothClassic(mac, name)
                }
            }
        }
    }

    private fun isBluetoothEnabled(): Boolean {
        return try {
            @Suppress("DEPRECATION")
            BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
        } catch (_: Exception) {
            false
        }
    }

    private fun openLspiOverlay() {
        lspiOverlay?.toggleQuick()
    }

    private fun checkHeadUnitProfileWarning() {
        if (prefs.getBoolean("compat_warn_shown_v1", false)) return
        val check = HeadUnitProfileManager.inspectCurrentDevice(this)
        if (check.requiresWarning) {
            prefs.edit().putBoolean("compat_warn_shown_v1", true).apply()
            uiHandler.postDelayed({
                if (!isFinishing) {
                    Toast.makeText(
                        this,
                        getString(R.string.compat_unvalidated_banner, check.profile.label),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }, 1800L)
        }
    }

    private fun handleObdClick() {
        if (obdClient.isConnected()) {
            AlertDialog.Builder(this)
                .setTitle("OBD2 Pro · ${latestObd.deviceName}")
                .setItems(
                    arrayOf(
                        "🛡 Surveillance LSPI 1.5T (Mode $01 + Mode $06)",
                        "Télémétrie complète (16+ PIDs & VIN)",
                        "Diagnostic Défauts (Modes 03 / 07 · Lecture seule)",
                        "Changer d'interface OBD2 (BT / BLE / Wi-Fi)",
                        "Déconnecter l'adaptateur"
                    )
                ) { _, which ->
                    when (which) {
                        0 -> openLspiOverlay()
                        1 -> showAllSensorsDialog()
                        2 -> triggerDtcScan()
                        3 -> showObdProConnectorDialog()
                        4 -> {
                            prefs.edit()
                                .remove("obd_transport")
                                .remove("obd_mac")
                                .remove("obd_name")
                                .remove("obd_wifi_host")
                                .apply()
                            obdClient.disconnect()
                        }
                    }
                }
                .show()
            return
        }

        showObdProConnectorDialog()
    }

    private fun showObdProConnectorDialog() {
        AlertDialog.Builder(this)
            .setTitle("OBD2 Pro — Choisir l'interface")
            .setItems(
                arrayOf(
                    "Bluetooth Classic (ELM327 v1.5 / v2.1 appairé)",
                    "Bluetooth BLE (Vgate iCar Pro / Viecar / Konnwei)",
                    "Wi-Fi OBD2 TCP (192.168.0.10:35000)"
                )
            ) { _, which ->
                when (which) {
                    0 -> requestBtPermissionsAndRun { showObdDevicePicker() }
                    1 -> requestBtPermissionsAndRun { showBleScannerDialog() }
                    2 -> showWifiObdDialog()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    @SuppressLint("MissingPermission")
    private fun showObdDevicePicker() {
        val adapter = try {
            @Suppress("DEPRECATION")
            BluetoothAdapter.getDefaultAdapter()
        } catch (_: Exception) {
            null
        }
        if (adapter == null) {
            Toast.makeText(this, "Bluetooth absent sur cet appareil", Toast.LENGTH_SHORT).show()
            return
        }
        if (!adapter.isEnabled) {
            openSystemSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
            Toast.makeText(this, "Activez Bluetooth et appairez l'ELM327 (PIN 1234/0000)", Toast.LENGTH_LONG).show()
            return
        }

        val bonded = try {
            adapter.bondedDevices?.toList().orEmpty()
        } catch (_: SecurityException) {
            emptyList<BluetoothDevice>()
        }

        if (bonded.isEmpty()) {
            openSystemSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
            Toast.makeText(this, "Aucun appareil appairé. Appairez d'abord votre OBDII / ELM327.", Toast.LENGTH_LONG).show()
            return
        }

        val sorted = bonded.sortedByDescending { dev ->
            val n = (dev.name ?: "").lowercase(Locale.US)
            n.contains("obd") || n.contains("elm") || n.contains("vgate") ||
                n.contains("viecar") || n.contains("konnwei") || n.contains("icar") || n.contains("autopro")
        }
        val labels = sorted.map { "${it.name ?: "Appareil BT"} (${it.address})" }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Bluetooth Classic — ELM327")
            .setItems(labels) { _, idx ->
                val chosen = sorted[idx]
                val name = chosen.name ?: "ELM327"
                prefs.edit()
                    .putString("obd_transport", ObdTransport.BT_CLASSIC.id)
                    .putString("obd_mac", chosen.address)
                    .putString("obd_name", name)
                    .apply()
                obdClient.connectBluetoothClassic(chosen.address, name)
            }
            .setNegativeButton("Paramètres BT") { _, _ ->
                openSystemSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
            }
            .show()
    }

    @SuppressLint("MissingPermission")
    private fun showBleScannerDialog() {
        if (!hasBleScanLocationPermission()) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 103)
            return
        }
        val adapter = try {
            @Suppress("DEPRECATION")
            BluetoothAdapter.getDefaultAdapter()
        } catch (_: Exception) {
            null
        }
        if (adapter == null || !adapter.isEnabled) {
            openSystemSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
            Toast.makeText(this, "Activez le Bluetooth pour scanner en BLE", Toast.LENGTH_LONG).show()
            return
        }
        val scanner: BluetoothLeScanner? = adapter.bluetoothLeScanner
        if (scanner == null) {
            Toast.makeText(this, "Scanner BLE indisponible sur cet appareil", Toast.LENGTH_SHORT).show()
            return
        }

        val foundDevices = mutableListOf<BluetoothDevice>()
        val foundLabels = mutableListOf<String>()
        val listAdapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, foundLabels)

        val scanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                val addr = dev.address ?: return
                if (foundDevices.any { it.address == addr }) return
                val name = try { dev.name } catch (_: Exception) { null } ?: "BLE OBD (${addr.takeLast(5)})"
                runOnUiThread {
                    if (foundDevices.none { it.address == addr }) {
                        foundDevices.add(dev)
                        foundLabels.add("$name · $addr (${result.rssi} dBm)")
                        listAdapter.notifyDataSetChanged()
                    }
                }
            }
        }

        var stopped = false
        fun stopBleScan() {
            if (stopped) return
            stopped = true
            try { scanner.stopScan(scanCallback) } catch (_: Exception) {}
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Scan Bluetooth BLE (OBD2 Pro)...")
            .setAdapter(listAdapter) { _, idx ->
                stopBleScan()
                val chosen = foundDevices[idx]
                val name = try { chosen.name } catch (_: Exception) { null } ?: "BLE OBD2"
                prefs.edit()
                    .putString("obd_transport", ObdTransport.BLE.id)
                    .putString("obd_mac", chosen.address)
                    .putString("obd_name", name)
                    .apply()
                obdClient.connectBle(chosen.address, name)
            }
            .setNegativeButton("Annuler") { _, _ -> stopBleScan() }
            .create()

        dialog.setOnDismissListener { stopBleScan() }
        dialog.show()

        try {
            scanner.startScan(scanCallback)
            uiHandler.postDelayed({ stopBleScan() }, 10_000L)
        } catch (_: Exception) {
            stopBleScan()
            Toast.makeText(this, "Impossible de démarrer le scan BLE", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showWifiObdDialog() {
        val density = resources.displayMetrics.density
        val pad = (16 * density).roundToInt()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (8 * density).roundToInt(), pad, (4 * density).roundToInt())
        }
        val etHost = EditText(this).apply {
            hint = "Adresse IP ELM327 (ex: 192.168.0.10)"
            setText(prefs.getString("obd_wifi_host", "192.168.0.10"))
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val etPort = EditText(this).apply {
            hint = "Port TCP (ex: 35000)"
            setText(prefs.getInt("obd_wifi_port", 35000).toString())
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        box.addView(etHost)
        box.addView(etPort)

        AlertDialog.Builder(this)
            .setTitle("OBD2 Wi-Fi (TCP)")
            .setMessage("Connectez la tablette au point d'accès Wi-Fi de votre ELM327 puis validez :")
            .setView(box)
            .setPositiveButton("Connecter") { _, _ ->
                val host = etHost.text.toString().trim().ifBlank { "192.168.0.10" }
                val port = etPort.text.toString().trim().toIntOrNull() ?: 35000
                prefs.edit()
                    .putString("obd_transport", ObdTransport.WIFI.id)
                    .putString("obd_wifi_host", host)
                    .putInt("obd_wifi_port", port)
                    .apply()
                obdClient.connectWifi(host, port)
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun applyObdTelemetry(t: ObdTelemetry) {
        latestObd = t
        if (::autoTelemetry.isInitialized) {
            autoTelemetry.updateExternalSources(isObdConnected = t.connected, isSimulatorEnabled = false)
        }
        if (::nativeSensors.isInitialized) {
            nativeSensors.setExternalObdOverride(t.connected)
        }
        if (!t.connected) {
            LspiMonitorController.onObdDisconnected()
        }
        if (t.connected && ::tripAndMaint.isInitialized) {
            val snap = tripAndMaint.onTelemetrySample(
                speedKmh = t.speedKmh?.toFloat(),
                engineRunning = (t.rpm ?: 0) > 200 || (t.speedKmh ?: 0) > 3,
                odometerKm = if (::nativeSensors.isInitialized) nativeSensors.latestSnapshot().odometerKm else null,
                fuelLevelPct = t.fuelLevelPct?.toFloat(),
                lat = lastLocation?.latitude,
                lon = lastLocation?.longitude
            )
            updateTripAndMaintViews(snap, allowMaintOverwrite = t.dtcCount == null)
        }
        ObdTelemetryBus.post(t)
        feedEngine()
        val density = resources.displayMetrics.density
        val accentHex = currentAccentHex()
        val accent = Color.parseColor(accentHex)
        val mutedColor = Color.parseColor(if (resolvedIsDay) "#475569" else "#94A3B8")

        if (t.connected) {
            btnObd.background = CockpitThemes.buildCardDrawable(activeTheme, accentHex, 20f, density, resolvedIsDay, is3DMode, active = true)
            ivObd.setColorFilter(accent)
            tvObdStatus.setTextColor(accent)
            tvObdStatus.text = t.protocol.ifBlank { getString(R.string.obd_connected) }
        } else if (t.connecting) {
            btnObd.background = CockpitThemes.buildCardDrawable(activeTheme, accentHex, 20f, density, resolvedIsDay, is3DMode, active = false)
            ivObd.setColorFilter(Color.parseColor("#F59E0B"))
            tvObdStatus.setTextColor(Color.parseColor("#F59E0B"))
            tvObdStatus.text = getString(R.string.obd_connecting)
        } else {
            btnObd.background = CockpitThemes.buildCardDrawable(activeTheme, accentHex, 20f, density, resolvedIsDay, is3DMode, active = false)
            ivObd.setColorFilter(mutedColor)
            tvObdStatus.setTextColor(mutedColor)
            tvObdStatus.text = "OBD2"
        }

        refreshBrandVinLabel()
        refreshSpeedAndRpm()

        // Carburant (012F) ou mode épuré automatique Sans OBD2
        val fuelPct = t.fuelLevelPct
        if (t.connected && fuelPct != null) {
            tvRangeTitle.text = getString(R.string.range_title)
            tvRangeValue.text = "Carburant : $fuelPct %"
            (fuelFill.parent as? View)?.visibility = View.VISIBLE
            updateFuelBar(fuelPct)
        } else if (t.connected) {
            tvRangeTitle.text = getString(R.string.range_title)
            tvRangeValue.text = "Carburant : N/D"
            (fuelFill.parent as? View)?.visibility = View.GONE
        } else {
            applyAutoCleanMode()
        }

        refreshDashboardIndicators()
        updateBatteryInfo()

        // Température extérieure réelle (0146)
        t.ambientTempC?.let { amb ->
            dockClimateTemp.text = "${amb}°"
        }

        // Popup Scan DTC Mode 03 / 07 terminé
        if (pendingDtcPopup && t.connected && t.dtcScanCompleted) {
            pendingDtcPopup = false
            showDtcResultDialog(t.dtcCodes, t.pendingDtcCodes)
        }
    }

    /**
     * Voyants hybrides :
     * - Sans BLE : capteurs Android/GPS en direct (Température système, Alim/Batterie, Force-G, Fix GPS/Cap).
     * - Avec BLE / OBD2 connecté : télémétrie ECU précise (LDR 0105, Huile 015C, Charge 0104, Admission 010F, MIL/DTC 0101).
     */
    private fun refreshDashboardIndicators() {
        val t = latestObd
        val valClr = Color.parseColor(if (resolvedIsDay) "#1E293B" else "#E2E8F0")
        val noDataClr = Color.parseColor("#64748B")

        if (isPro && t.connected) {
            tvCoolantLbl.text = getString(R.string.health_coolant)
            tvOilLbl.text = getString(R.string.health_oil)
            tvLoadLbl.text = getString(R.string.health_load)
            tvIntakeLbl.text = getString(R.string.health_intake)
            tvMaintLbl.text = getString(R.string.next_service)

            // LDR (0105)
            val clt = t.coolantTempC
            if (clt != null) {
                tvCoolantVal.text = "$clt °C"
                when {
                    clt >= 105 -> {
                        dotCoolant.setBackgroundResource(R.drawable.status_dot_err)
                        tvCoolantVal.setTextColor(Color.parseColor("#EF4444"))
                    }
                    clt < 55 -> {
                        dotCoolant.setBackgroundResource(R.drawable.status_dot_warn)
                        tvCoolantVal.setTextColor(Color.parseColor("#F59E0B"))
                    }
                    else -> {
                        dotCoolant.setBackgroundResource(R.drawable.status_dot_ok)
                        tvCoolantVal.setTextColor(Color.parseColor("#10B981"))
                    }
                }
            } else {
                dotCoolant.setBackgroundResource(R.drawable.status_dot)
                tvCoolantVal.text = getString(R.string.no_data)
                tvCoolantVal.setTextColor(noDataClr)
            }

            // Huile (015C)
            val oil = t.oilTempC
            if (oil != null) {
                tvOilVal.text = "$oil °C"
                dotOil.setBackgroundResource(if (oil > 125) R.drawable.status_dot_err else R.drawable.status_dot_ok)
                tvOilVal.setTextColor(if (oil > 125) Color.parseColor("#EF4444") else Color.parseColor("#10B981"))
            } else {
                dotOil.setBackgroundResource(R.drawable.status_dot)
                tvOilVal.text = "N/D ECU"
                tvOilVal.setTextColor(noDataClr)
            }

            // Charge Moteur ECU (0104)
            val load = t.engineLoadPct
            if (load != null) {
                tvLoadVal.text = "$load %"
                dotLoad.setBackgroundResource(if (load > 85) R.drawable.status_dot_warn else R.drawable.status_dot_ok)
                tvLoadVal.setTextColor(valClr)
            } else {
                dotLoad.setBackgroundResource(R.drawable.status_dot)
                tvLoadVal.text = getString(R.string.no_data)
                tvLoadVal.setTextColor(noDataClr)
            }

            // Air Admission (010F)
            val iat = t.intakeTempC
            if (iat != null) {
                tvIntakeVal.text = "$iat °C"
                dotIntake.setBackgroundResource(R.drawable.status_dot_ok)
                tvIntakeVal.setTextColor(valClr)
            } else {
                dotIntake.setBackgroundResource(R.drawable.status_dot)
                tvIntakeVal.text = getString(R.string.no_data)
                tvIntakeVal.setTextColor(noDataClr)
            }

            // Défauts Calculateur / MIL (0101)
            if (t.dtcCount != null) {
                val cnt = t.dtcCount
                if (cnt > 0 || t.milOn) {
                    tvMaintValue.text = "$cnt défaut(s) · MIL ON"
                    tvMaintValue.setTextColor(Color.parseColor("#EF4444"))
                } else {
                    tvMaintValue.text = "0 défaut · ECU OK"
                    tvMaintValue.setTextColor(Color.parseColor("#10B981"))
                }
            } else {
                tvMaintValue.text = "ECU BLE/OBD Actif"
                tvMaintValue.setTextColor(Color.parseColor("#10B981"))
            }
            return
        }

        // Mode SANS BLE : voyants temps réel basés sur les capteurs Android & GPS du poste
        tvCoolantLbl.text = "Temp. Sys"
        tvOilLbl.text = "Alim. Sys"
        tvLoadLbl.text = "Force-G"
        tvIntakeLbl.text = "GPS / Cap"
        tvMaintLbl.text = "Mode Voyants"

        // 1. Température système / batterie poste
        val sysTemp = deviceBatteryTempC
        if (sysTemp != null) {
            tvCoolantVal.text = String.format(Locale.US, "%.0f °C", sysTemp)
            when {
                sysTemp >= 50f -> {
                    dotCoolant.setBackgroundResource(R.drawable.status_dot_err)
                    tvCoolantVal.setTextColor(Color.parseColor("#EF4444"))
                }
                sysTemp >= 42f -> {
                    dotCoolant.setBackgroundResource(R.drawable.status_dot_warn)
                    tvCoolantVal.setTextColor(Color.parseColor("#F59E0B"))
                }
                else -> {
                    dotCoolant.setBackgroundResource(R.drawable.status_dot_ok)
                    tvCoolantVal.setTextColor(Color.parseColor("#10B981"))
                }
            }
        } else {
            dotCoolant.setBackgroundResource(R.drawable.status_dot)
            tvCoolantVal.text = "—"
            tvCoolantVal.setTextColor(noDataClr)
        }

        // 2. Alimentation / Tension poste
        val sysVolt = deviceBatteryVolt
        val sysPct = deviceBatteryPct
        if (sysVolt != null || sysPct != null) {
            val lowPower = (sysVolt != null && sysVolt < 3.55f) || (sysPct != null && sysPct < 15)
            dotOil.setBackgroundResource(if (lowPower) R.drawable.status_dot_warn else R.drawable.status_dot_ok)
            tvOilVal.text = sysVolt?.let { String.format(Locale.US, "%.2f V", it) } ?: "${sysPct}%"
            tvOilVal.setTextColor(Color.parseColor(if (lowPower) "#F59E0B" else "#10B981"))
        } else {
            dotOil.setBackgroundResource(R.drawable.status_dot)
            tvOilVal.text = "—"
            tvOilVal.setTextColor(noDataClr)
        }

        // 3. Dynamique Force-G (accéléromètre)
        tvLoadVal.text = String.format(Locale.US, "%.2f G", gForce)
        when {
            gForce >= 1.45f -> {
                dotLoad.setBackgroundResource(R.drawable.status_dot_err)
                tvLoadVal.setTextColor(Color.parseColor("#EF4444"))
            }
            gForce >= 1.25f -> {
                dotLoad.setBackgroundResource(R.drawable.status_dot_warn)
                tvLoadVal.setTextColor(Color.parseColor("#F59E0B"))
            }
            else -> {
                dotLoad.setBackgroundResource(R.drawable.status_dot_ok)
                tvLoadVal.setTextColor(valClr)
            }
        }

        // 4. Signal GPS / Boussole
        val gps = gpsSpeedKmh
        val hdg = headingDeg
        when {
            gps != null -> {
                dotIntake.setBackgroundResource(R.drawable.status_dot_ok)
                tvIntakeVal.text = "$gps km/h"
                tvIntakeVal.setTextColor(Color.parseColor("#10B981"))
            }
            hdg != null -> {
                dotIntake.setBackgroundResource(R.drawable.status_dot_warn)
                tvIntakeVal.text = "Cap ${hdg}°"
                tvIntakeVal.setTextColor(Color.parseColor("#F59E0B"))
            }
            else -> {
                dotIntake.setBackgroundResource(R.drawable.status_dot_warn)
                tvIntakeVal.text = "GPS attente"
                tvIntakeVal.setTextColor(noDataClr)
            }
        }

        if (!t.connected && latestDirectVehicle.hasAnyLiveValue()) {
            val d = latestDirectVehicle
            val srcShort = d.energyMode?.let { "${d.source} · $it" } ?: d.source
            if (d.coolantTempC != null) {
                tvCoolantLbl.text = getString(R.string.health_coolant)
                tvCoolantVal.text = "${d.coolantTempC} °C"
                dotCoolant.setBackgroundResource(
                    when {
                        d.coolantTempC >= 105 -> R.drawable.status_dot_err
                        d.coolantTempC < 55 -> R.drawable.status_dot_warn
                        else -> R.drawable.status_dot_ok
                    }
                )
            }
            tvMaintValue.text = srcShort
            tvMaintValue.setTextColor(Color.parseColor("#10B981"))
            return
        }

        tvMaintValue.text = if (gpsSpeedKmh != null) "Mode GPS · Actif" else "Mode GPS · Prêt"
        tvMaintValue.setTextColor(Color.parseColor(if (gpsSpeedKmh != null) "#10B981" else "#38BDF8"))
    }

    private fun hasLiveVehicleData(): Boolean =
        (isPro && latestObd.connected) || latestDirectVehicle.hasAnyLiveValue()

    /**
     * Mode adaptatif unique (remplace 2 APK séparés) :
     * - Sans OBD2 ni API BYD active : masque les tirets vides (-- %, RPM : —, barre vide)
     *   et met en valeur GPS / Cap / Force-G / horloge.
     * - Avec OBD2 ou API BYD active : réaffiche automatiquement carburant, RPM, DTC et jauges ECU.
     */
    private fun applyAutoCleanMode() {
        val liveVehicle = hasLiveVehicleData()
        if (liveVehicle) {
            if (isPro) tvQaObdLabel.text = "OBD / DTC"
            return
        }

        tvQaObdLabel.text = "Capteurs"
        tvRangeTitle.text = "Dynamique & GPS"
        val gps = gpsSpeedKmh
        val hdg = headingDeg
        tvRangeValue.text = when {
            gps != null && hdg != null -> "$gps km/h · Cap ${hdg}°"
            gps != null -> "GPS Actif · $gps km/h"
            hdg != null -> "Cap ${hdg}° · Prêt"
            else -> "GPS Actif · Prêt"
        }
        (fuelFill.parent as? View)?.visibility = View.GONE
    }

    private fun updateFuelBar(pct: Int) {
        val parent = fuelFill.parent as? View ?: return
        parent.post {
            val w = parent.width
            if (w > 0) {
                val lp = fuelFill.layoutParams
                lp.width = ((w * pct.coerceIn(0, 100)) / 100f).roundToInt()
                fuelFill.layoutParams = lp
            }
        }
    }

    private fun refreshSpeedAndRpm() {
        val d = latestDirectVehicle
        val spd = when {
            isPro && latestObd.connected && latestObd.speedKmh != null -> latestObd.speedKmh
            d.speedKmh != null -> d.speedKmh
            else -> gpsSpeedKmh
        }
        tvSpeedValue.text = spd?.toString() ?: "—"
        homeSpeedDial.speedKmh = spd
        homeSpeedDial.rpmValue = when {
            isPro && latestObd.connected -> latestObd.rpm
            d.rpm != null -> d.rpm
            else -> null
        }
        homeSpeedDial.sourceLabel = when {
            isPro && latestObd.connected -> "ECU"
            d.speedKmh != null -> "BYD"
            gpsSpeedKmh != null -> "GPS"
            else -> "PRÊT"
        }

        if (!isPro) {
            val srcText = when {
                d.speedKmh != null -> d.source
                gpsSpeedKmh != null -> "Vitesse GPS · Actif"
                else -> "Toucher pour GPS"
            }
            tvRpmValue.text = srcText
            return
        }

        val rpm = if (latestObd.connected && latestObd.rpm != null) latestObd.rpm else d.rpm
        val srcText = when {
            latestObd.connected -> "ECU ${latestObd.transport.label}"
            d.hasAnyLiveValue() -> d.source
            gpsSpeedKmh != null -> "Vitesse GPS · Actif"
            else -> "Toucher pour GPS"
        }
        tvRpmValue.text = if (rpm != null) "$rpm tr/min  ·  $srcText" else srcText
        applyAutoCleanMode()
    }

    private fun triggerDtcScan() {
        if (!obdClient.isConnected()) {
            handleObdClick()
            return
        }
        pendingDtcPopup = true
        obdClient.requestDtcScan()
        Toast.makeText(this, "Scan OBD2 Pro Modes 03 & 07 en cours...", Toast.LENGTH_SHORT).show()
    }

    private fun showDtcResultDialog(confirmed: List<String>, pending: List<String>) {
        if (SpeedSafetyGuard.blockIfMoving(this, latestObd.speedKmh, gpsSpeedKmh)) return
        val sb = StringBuilder()
        sb.append("Témoin moteur (MIL) : ").append(if (latestObd.milOn) "ALLUMÉ" else "ÉTEINT").append("\n\n")

        val dtcLang = CockpitLocaleHelper.getSavedLanguage(prefs).let {
            if (it in listOf("fr", "ar", "en")) it else Locale.getDefault().language.lowercase(Locale.US).take(2)
        }
        sb.append("▶ Défauts Confirmés (Mode 03) : ").append(confirmed.size).append("\n")
        if (confirmed.isEmpty()) {
            sb.append("   Aucun défaut confirmé.\n")
        } else {
            confirmed.forEach { code ->
                sb.append("• ").append(code).append(" — ").append(DtcDictionary.describeWithSeverity(code, dtcLang)).append("\n")
            }
        }

        sb.append("\n▶ Défauts En Attente / Intermittents (Mode 07) : ").append(pending.size).append("\n")
        if (pending.isEmpty()) {
            sb.append("   Aucun défaut en attente.\n")
        } else {
            pending.forEach { code ->
                sb.append("• ").append(code).append(" — ").append(DtcDictionary.describeWithSeverity(code, dtcLang)).append("\n")
            }
        }
        sb.append("\n").append(getString(R.string.obd_readonly_notice))

        AlertDialog.Builder(this)
            .setTitle("Diagnostic OBD2 Pro (Lecture seule)")
            .setMessage(sb.toString().trim())
            .setPositiveButton(getString(R.string.btn_close), null)
            .setNeutralButton("LSPI Mode $06") { _, _ -> openLspiOverlay() }
            .show()
    }

    private fun showAllSensorsDialog() {
        if (SpeedSafetyGuard.blockIfMoving(this, latestObd.speedKmh, gpsSpeedKmh)) return
        val t = latestObd
        val lines = mutableListOf<String>()
        lines.add("=== SANS BLE : VOYANTS SYSTÈME & GPS (ACTIFS) ===")
        lines.add("Vitesse GPS : ${gpsSpeedKmh?.let { "$it km/h" } ?: "Autoriser GPS"}")
        lines.add("Altitude GPS : ${gpsAltitudeM?.let { "$it m" } ?: "—"}")
        lines.add("Force G (Accél.) : ${String.format(Locale.US, "%.2f G", gForce)}")
        lines.add("Boussole / Cap : ${headingDeg?.let { "$it°" } ?: "—"}")
        lines.add("Luminosité : ${lightLux?.let { "$it lux" } ?: "—"}")
        lines.add("Pression Baro Tablet : ${pressureHpa?.let { "$it hPa" } ?: "Non équipé"}")
        lines.add("Alim. / Temp. Poste : ${deviceBatteryPct?.let { "$it%" } ?: "—"} · ${deviceBatteryVolt?.let { String.format(Locale.US, "%.2f V", it) } ?: "—"} (${deviceBatteryTempC?.let { String.format(Locale.US, "%.1f °C", it) } ?: "—"})")
        lines.add("")
        if (isPro) {
            lines.add("=== AVEC BLE / OBD2 : TÉLÉMÉTRIE ECU PRÉCISE ===")
            lines.add("Interface : ${if (t.connected) "${t.deviceName} · ${t.transport.label} (${t.protocol})" else "Non connecté — branchez BLE/BT/Wi-Fi pour lire le calculateur"}")
            if (t.vin.isNotBlank()) {
                lines.add("VIN / Châssis : ${t.vin} (${t.vinBrand})")
            }
            lines.add("Vitesse ECU : ${t.speedKmh?.let { "$it km/h" } ?: "—"}")
            lines.add("Régime moteur : ${t.rpm?.let { "$it tr/min" } ?: "—"}")
            lines.add("Batterie 12V ECU : ${t.batteryVoltageV?.let { String.format(Locale.US, "%.2f V", it) } ?: "—"}")
            lines.add("Température LDR : ${t.coolantTempC?.let { "$it °C" } ?: "—"}")
            lines.add("Température Huile : ${t.oilTempC?.let { "$it °C" } ?: "—"}")
            lines.add("Air Admission (IAT) : ${t.intakeTempC?.let { "$it °C" } ?: "—"}")
            lines.add("Charge Moteur : ${t.engineLoadPct?.let { "$it %" } ?: "—"}")
            lines.add("Papillon Gaz (TPS) : ${t.throttlePct?.let { "$it %" } ?: "—"}")
            lines.add("Pression Turbo / MAP : ${t.mapKpa?.let { "$it kPa" } ?: "—"}")
            lines.add("Débitmètre Air (MAF) : ${t.mafGs?.let { String.format(Locale.US, "%.1f g/s", it) } ?: "—"}")
            lines.add("Avance Allumage : ${t.timingAdvanceDeg?.let { String.format(Locale.US, "%.1f°", it) } ?: "—"}")
            lines.add("Trim Court (STFT) : ${t.stftPct?.let { String.format(Locale.US, "%+.1f %%", it) } ?: "—"}")
            lines.add("Trim Long (LTFT) : ${t.ltftPct?.let { String.format(Locale.US, "%+.1f %%", it) } ?: "—"}")
            lines.add("Pression Rampe Carb. : ${t.fuelRailKpa?.let { "$it kPa" } ?: "—"}")
            lines.add("Pression Baro ECU : ${t.baroKpa?.let { "$it kPa" } ?: "—"}")
            lines.add("Niveau Carburant : ${t.fuelLevelPct?.let { "$it %" } ?: "—"}")
            lines.add("Temp. Extérieure ECU : ${t.ambientTempC?.let { "$it °C" } ?: "—"}")
            lines.add("Défauts DTC : ${t.dtcCount?.toString() ?: "—"} (MIL ${if (t.milOn) "ON" else "OFF"})")
            lines.add("")
            lines.add("=== PRESSION PNEUS (TPMS BLE) ===")
            TirePos.values().forEach { pos ->
                val r = latestTpms[pos]
                val pTxt = r?.pressureBar?.let { String.format(Locale.US, "%.2f bar", it) } ?: "—"
                val tTxt = r?.tempC?.let { " · $it °C" } ?: ""
                val macTxt = if (!r?.mac.isNullOrBlank()) " [${r?.mac}]" else " [Non associé]"
                lines.add("${pos.shortLabel} : $pTxt$tTxt$macTxt")
            }
        } else {
            lines.add("=== AVEC BLE / OBD2 (VERSION PRO) ===")
            lines.add("Les voyants moteur calculateur (LDR 0105, Huile, Charge ECU, Pression Turbo, codes défauts MIL/DTC) nécessitent un boîtier OBD2 BLE/BT/Wi-Fi connecté.")
        }

        val builder = AlertDialog.Builder(this)
            .setTitle(if (isPro) "Voyants & Télémétrie (Sans BLE + BLE/ECU)" else "Voyants Sans BLE (Capteurs & GPS)")
            .setMessage(lines.joinToString("\n"))
            .setPositiveButton("OK", null)
        if (isPro) {
            builder.setNeutralButton(if (t.connected) "Scan DTC" else "Connecter OBD2 / BLE") { _, _ ->
                if (t.connected) triggerDtcScan() else showObdProConnectorDialog()
            }
        }
        builder.show()
    }

    // --- CAPTEUR PRESSION PNEUS (TPMS BLE LÉGER) ---

    private fun applyTpmsReadings(map: Map<TirePos, TireReading>) {
        latestTpms = map
        val anyPaired = tpmsClient.hasAnyPairedSensor()
        if (!anyPaired) {
            tvTpmsSummary.text = "TPMS · Associer"
            tvTpmsSummary.setTextColor(Color.parseColor(if (resolvedIsDay) "#475569" else "#94A3B8"))
            return
        }
        val parts = TirePos.values().map { pos ->
            val p = map[pos]?.pressureBar
            if (p != null) String.format(Locale.US, "%.1f", p) else "—"
        }
        tvTpmsSummary.text = "${parts.joinToString(" · ")} bar"
        val anyAlert = map.values.any { it.isAlert }
        val hasLive = map.values.any { it.pressureBar != null }
        val clr = when {
            anyAlert -> Color.parseColor("#EF4444")
            hasLive -> Color.parseColor("#10B981")
            resolvedIsDay -> Color.parseColor("#475569")
            else -> Color.parseColor("#94A3B8")
        }
        tvTpmsSummary.setTextColor(clr)
    }

    private fun showTpmsDialog() {
        val snap = tpmsClient.snapshot()
        val lines = TirePos.values().map { pos ->
            val r = snap[pos]
            val mac = r?.mac.orEmpty()
            val bar = r?.pressureBar
            val pStr = if (bar != null) {
                val psi = (bar * 14.5038f).roundToInt()
                String.format(Locale.US, "%.2f bar (%d PSI)", bar, psi)
            } else {
                if (mac.isBlank()) "Non associé" else "En attente signal BLE..."
            }
            val tempStr = r?.tempC?.let { " · $it°C" } ?: ""
            val batStr = r?.batteryPct?.let { " · Bat $it%" } ?: ""
            val alertStr = if (r?.isAlert == true) " ⚠" else ""
            "${pos.fullLabel}\n   $pStr$tempStr$batStr$alertStr"
        }

        val b = AlertDialog.Builder(this)
            .setTitle("Capteurs Pression Pneus (TPMS BLE)")
            .setMessage(lines.joinToString("\n\n"))
            .setPositiveButton("Scanner capteurs BLE") { _, _ ->
                requestBtPermissionsAndRun { startTpmsScanPicker() }
            }
            .setNegativeButton("Fermer", null)
        if (tpmsClient.hasAnyPairedSensor()) {
            b.setNeutralButton("Effacer") { _, _ ->
                tpmsClient.clearAllPairs()
                applyTpmsReadings(tpmsClient.snapshot())
                Toast.makeText(this, "Capteurs TPMS dissociés", Toast.LENGTH_SHORT).show()
            }
        }
        b.show()
    }

    private fun startTpmsScanPicker() {
        if (!hasBleScanLocationPermission()) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 104)
            return
        }
        if (!isBluetoothEnabled()) {
            openSystemSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
            Toast.makeText(this, "Activez Bluetooth pour détecter vos valves TPMS BLE", Toast.LENGTH_LONG).show()
            return
        }

        val beacons = mutableListOf<DetectedTpmsBeacon>()
        val labels = mutableListOf<String>("Recherche capteurs TPMS BLE à proximité...")
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)

        val ok = tpmsClient.startDiscoveryScan { found ->
            runOnUiThread {
                beacons.clear()
                beacons.addAll(found)
                labels.clear()
                if (beacons.isEmpty()) {
                    labels.add("En attente de trame TPMS BLE...")
                } else {
                    beacons.forEach { b ->
                        val pTxt = b.pressureBar?.let { String.format(Locale.US, "%.2f bar", it) } ?: "Signal BLE"
                        val posHint = b.suggestedPos?.let { " · ${it.shortLabel}" } ?: ""
                        labels.add("${b.name}$posHint\n${b.mac} · $pTxt (${b.rssi} dBm)")
                    }
                }
                adapter.notifyDataSetChanged()
            }
        }
        if (!ok) {
            Toast.makeText(this, "Scanner BLE indisponible sur cet appareil", Toast.LENGTH_SHORT).show()
            return
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Associer un capteur TPMS BLE")
            .setAdapter(adapter) { _, idx ->
                if (idx >= beacons.size) return@setAdapter
                val chosen = beacons[idx]
                tpmsClient.stopScan()
                val positions = TirePos.values()
                val posLabels = positions.map { p ->
                    val rec = if (chosen.suggestedPos == p) " (Détecté)" else ""
                    "${p.fullLabel}$rec"
                }.toTypedArray()
                AlertDialog.Builder(this)
                    .setTitle("${chosen.name} (${chosen.mac})")
                    .setItems(posLabels) { _, wIdx ->
                        val targetPos = positions[wIdx]
                        tpmsClient.pairSensor(targetPos, chosen.mac)
                        tpmsClient.startBackgroundListenIfPaired()
                        Toast.makeText(this, "Capteur associé : ${targetPos.shortLabel}", Toast.LENGTH_SHORT).show()
                        showTpmsDialog()
                    }
                    .setNegativeButton("Annuler") { _, _ -> tpmsClient.startBackgroundListenIfPaired() }
                    .show()
            }
            .setNegativeButton("Fermer") { _, _ ->
                tpmsClient.stopScan()
                tpmsClient.startBackgroundListenIfPaired()
            }
            .create()

        dialog.setOnDismissListener {
            tpmsClient.stopScan()
            tpmsClient.startBackgroundListenIfPaired()
        }
        dialog.show()
        uiHandler.postDelayed({
            if (dialog.isShowing && beacons.isEmpty()) {
                labels[0] = "Aucun capteur TPMS BLE détecté (vérifiez piles/valves)"
                adapter.notifyDataSetChanged()
            }
        }, 12_000L)
    }

    // --- HORLOGE, CONNECTIVITÉ, BATTERIE, GPS ---

    private fun updateClock() {
        val now = Date()
        clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        val rawDate = SimpleDateFormat("EEE d MMM", Locale.FRENCH).format(now)
        dateView.text = rawDate.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.FRENCH) else it.toString() }
    }

    private fun updateConnectivityStatus() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val wifiOn = if (cm != null && Build.VERSION.SDK_INT >= 23) {
            val net = cm.activeNetwork
            val caps = net?.let { cm.getNetworkCapabilities(it) }
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } else {
            @Suppress("DEPRECATION")
            cm?.getNetworkInfo(ConnectivityManager.TYPE_WIFI)?.isConnected == true
        }

        val accent = Color.parseColor(currentAccentHex())
        val offColor = Color.parseColor(if (resolvedIsDay) "#475569" else "#94A3B8")
        if (wifiOn) {
            tvWifiStatus.text = getString(R.string.status_connected)
            tvWifiStatus.setTextColor(accent)
            ivWifi.setColorFilter(accent)
        } else {
            tvWifiStatus.text = getString(R.string.status_offline)
            tvWifiStatus.setTextColor(offColor)
            ivWifi.setColorFilter(offColor)
        }

        val btOn = isBluetoothEnabled()
        if (btOn) {
            tvBtStatus.text = getString(R.string.status_connected)
            tvBtStatus.setTextColor(accent)
            ivBt.setColorFilter(accent)
        } else {
            tvBtStatus.text = getString(R.string.status_disconnected)
            tvBtStatus.setTextColor(offColor)
            ivBt.setColorFilter(offColor)
        }
    }

    private fun updateBatteryInfo() {
        val batIntent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        if (batIntent != null) {
            val level = batIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = batIntent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val mv = batIntent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
            val tenthC = batIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1)
            deviceBatteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else null
            deviceBatteryVolt = if (mv > 500) mv / 1000f else null
            deviceBatteryTempC = if (tenthC > 0) tenthC / 10f else null
        }

        val ecuVolt = if (latestObd.connected) latestObd.batteryVoltageV else null
        if (ecuVolt != null) {
            tvBatteryValue.text = String.format(Locale.US, "%.1f V (ECU)", ecuVolt)
            tvBatteryValue.setTextColor(
                when {
                    ecuVolt < 11.9f || ecuVolt > 15.1f -> Color.parseColor("#EF4444")
                    ecuVolt >= 13.2f -> Color.parseColor("#10B981")
                    else -> Color.parseColor(currentAccentHex())
                }
            )
        } else {
            val pctStr = deviceBatteryPct?.let { "$it%" } ?: "—"
            val vStr = deviceBatteryVolt?.let { String.format(Locale.US, "%.1f V", it) } ?: "— V"
            tvBatteryValue.text = "$pctStr · $vStr"
            tvBatteryValue.setTextColor(if (resolvedIsDay) Color.parseColor("#0F172A") else Color.WHITE)
        }
        refreshDashboardIndicators()
        refreshRamWidget()
    }

    private fun updateTripCounters() {
        val tripKm = tripMeters / 1000f
        val totalKm = prefs.getFloat("total_km", 0f)
        val hasTrip = tripKm >= 0.1f
        val hasTotal = totalKm >= 0.1f || (latestDirectVehicle.totalOdometerKm ?: 0) > 0
        tvTripKm.text = if (hasTrip) String.format(Locale.US, "%.1f km", tripKm) else "0.0 km"
        tvTotalKm.text = when {
            (latestDirectVehicle.totalOdometerKm ?: 0) > 0 -> "${latestDirectVehicle.totalOdometerKm} km"
            totalKm >= 0.1f -> String.format(Locale.US, "%.0f km", totalKm)
            else -> "— km"
        }
        boxTripTotal.visibility = if (hasTrip || hasTotal || hasLiveVehicleData()) View.VISIBLE else View.GONE
    }

    private fun requestGpsIfNeeded() {
        if (Build.VERSION.SDK_INT >= 23 &&
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 101)
            return
        }
        startGpsIfPermitted()
        Toast.makeText(this, "Vitesse GPS & Trajet actifs", Toast.LENGTH_SHORT).show()
    }

    @SuppressLint("MissingPermission")
    private fun startGpsIfPermitted() {
        val granted = Build.VERSION.SDK_INT < 23 ||
            checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!granted) return
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
            locationManager = lm
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1200L, 1f, gpsListener)
            }
        } catch (_: Exception) {}
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_CALL_AND_CONTACTS) {
            val target = pendingVoiceCallTarget
            pendingVoiceCallTarget = null
            if (!target.isNullOrEmpty() && isPro) {
                val cb = pendingVoiceCallCallback
                if (voiceDialogOpen && cb != null) {
                    cb.invoke(target)
                } else {
                    launchDirectVoiceCall(target, allowPermPrompt = false, actionRow = null, onReplyUpdate = null)
                }
            }
            return
        }
        if (requestCode == OnboardingWizard.REQ_ONBOARDING_PERMS) {
            startGpsIfPermitted()
            Toast.makeText(this, "Autorisations mises à jour", Toast.LENGTH_SHORT).show()
            return
        }
        if (grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED) {
            if (requestCode == REQ_RECORD_AUDIO) {
                pendingVoiceAutoListen = false
                val isAr = VoiceMatrixEngine.isArabic(VoiceMatrixEngine.getVoiceLang(prefs))
                val msg = if (isAr) {
                    "تم رفض إذن الميكروفون — فعّله من إعدادات التطبيق"
                } else {
                    "Permission micro refusée — autorisez-la dans les réglages"
                }
                voiceStatusSetter?.invoke(msg)
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
            return
        }
        when (requestCode) {
            101 -> startGpsIfPermitted()
            102 -> {
                pendingActionAfterBtPerm?.invoke()
                pendingActionAfterBtPerm = null
            }
            103 -> showBleScannerDialog()
            104 -> startTpmsScanPicker()
            REQ_RECORD_AUDIO -> {
                if (isPro && (pendingVoiceAutoListen || voiceDialogOpen)) {
                    pendingVoiceAutoListen = false
                    startVoiceListening()
                }
            }
        }
    }

    private fun selectGear(selected: String) {
        prefs.edit().putString("gear", selected).apply()
        val density = resources.displayMetrics.density
        val accentHex = currentAccentHex()
        val activeTxt = if (resolvedIsDay) Color.parseColor("#0F172A") else Color.WHITE
        val idleTxt = Color.parseColor(if (resolvedIsDay) "#475569" else "#94A3B8")
        gearViews.forEach { (gear, tv) ->
            if (gear == selected) {
                tv.background = CockpitThemes.buildCardDrawable(activeTheme, accentHex, 10f, density, resolvedIsDay, is3DMode, active = true)
                tv.setTextColor(activeTxt)
            } else {
                tv.background = CockpitThemes.buildCardDrawable(activeTheme, accentHex, 10f, density, resolvedIsDay, is3DMode, active = false)
                tv.setTextColor(idleTxt)
            }
        }
        tvWidgetGearBadge.text = selected
        tvWidgetGearBadge.background = CockpitThemes.buildCardDrawable(activeTheme, accentHex, 10f, density, resolvedIsDay, is3DMode, active = true)
        tvWidgetGearBadge.setTextColor(activeTxt)
    }

    private fun oemAppEntries(): List<OemVehicleBridge.OemAppEntry> =
        allApps.map { OemVehicleBridge.OemAppEntry(it.label, it.pkg, it.intent) }

    private fun openOemBridgeConfig() {
        OemVehicleBridge.showConfigDialog(this, prefs, oemAppEntries()) {
            if (OemVehicleBridge.isDirectTelemetryEnabled(prefs)) {
                startDirectTelemetryPolling()
            } else {
                stopDirectTelemetryPolling()
                latestDirectVehicle = OemVehicleBridge.DirectVehicleTelemetry()
                refreshSpeedAndRpm()
                refreshDashboardIndicators()
            }
        }
    }

    private fun adjustClimateTemp(delta: Int) {
        val current = prefs.getInt("climate_temp", 22)
        val next = (current + delta).coerceIn(16, 30)
        prefs.edit().putInt("climate_temp", next).apply()
        dockClimateTemp.text = "${next}°"
        val vhalOk = flymeBridge.hasVhalAccess && flymeBridge.setHvacTemperature(next.toFloat())
        if (!vhalOk && OemVehicleBridge.isEnabled(prefs) && !OemVehicleBridge.trySetTemperature(this, next)) {
            OemVehicleBridge.openAcApp(this, prefs, oemAppEntries(), notifyMissing = false)
        }
    }

    private fun adjustClimateFan(delta: Int) {
        val current = prefs.getInt("climate_fan", 2)
        val next = (current + delta).coerceIn(1, 6)
        prefs.edit().putInt("climate_fan", next).apply()
        renderFanBars(next)
        val vhalOk = flymeBridge.hasVhalAccess && flymeBridge.setHvacFanSpeed(next)
        if (!vhalOk && OemVehicleBridge.isEnabled(prefs) && !OemVehicleBridge.trySetFanLevel(this, next)) {
            OemVehicleBridge.openAcApp(this, prefs, oemAppEntries(), notifyMissing = false)
        }
    }

    private fun setClimateTempAbsolute(tempC: Int): Boolean {
        val next = tempC.coerceIn(16, 30)
        prefs.edit().putInt("climate_temp", next).putBoolean("climate_ac", true).apply()
        if (::dockClimateTemp.isInitialized) dockClimateTemp.text = "${next}°"
        if (::btnAc.isInitialized) renderClimatePill(btnAc, true)
        val vhalOk = if (flymeBridge.hasVhalAccess) {
            val okTemp = flymeBridge.setHvacTemperature(next.toFloat())
            if (okTemp) flymeBridge.setHvacAcOn(true)
            okTemp
        } else {
            false
        }
        if (!vhalOk && OemVehicleBridge.isEnabled(prefs)) {
            val oemOk = OemVehicleBridge.trySetTemperature(this, next)
            OemVehicleBridge.trySetAcPower(this, true)
            return oemOk
        }
        return vhalOk
    }

    private fun setClimateFanAbsolute(level: Int): Boolean {
        val next = level.coerceIn(1, 6)
        prefs.edit().putInt("climate_fan", next).apply()
        renderFanBars(next)
        val vhalOk = flymeBridge.hasVhalAccess && flymeBridge.setHvacFanSpeed(next)
        if (!vhalOk && OemVehicleBridge.isEnabled(prefs)) {
            return OemVehicleBridge.trySetFanLevel(this, next)
        }
        return vhalOk
    }

    private fun setClimatePillState(key: String, tv: TextView, enabled: Boolean): Boolean {
        prefs.edit().putBoolean(key, enabled).apply()
        renderClimatePill(tv, enabled)
        val vhalHandled = if (flymeBridge.hasVhalAccess) {
            when (key) {
                "climate_ac" -> flymeBridge.setHvacAcOn(enabled)
                "climate_auto" -> flymeBridge.setHvacAutoOn(enabled)
                "climate_recy" -> flymeBridge.setHvacRecircOn(enabled)
                else -> false
            }
        } else {
            false
        }
        if (!vhalHandled && OemVehicleBridge.isEnabled(prefs)) {
            return when (key) {
                "climate_ac" -> OemVehicleBridge.trySetAcPower(this, enabled)
                "climate_recy" -> OemVehicleBridge.trySetRecirculation(this, enabled)
                else -> false
            }
        }
        return vhalHandled
    }

    private fun setClimateAirflow(dir: String): Boolean {
        prefs.edit().putString("climate_airflow", dir).putBoolean("climate_ac", true).apply()
        if (::btnAc.isInitialized) renderClimatePill(btnAc, true)
        if (!flymeBridge.hasVhalAccess) return false
        return when (dir) {
            "feet" -> {
                flymeBridge.setHvacAcOn(true)
                flymeBridge.setHvacDefroster(false)
                flymeBridge.setHvacFanDirection(FlymeVehicleBridge.FAN_DIR_FLOOR)
            }
            "face" -> {
                flymeBridge.setHvacDefroster(false)
                flymeBridge.setHvacFanDirection(FlymeVehicleBridge.FAN_DIR_FACE)
            }
            "face_feet" -> {
                flymeBridge.setHvacDefroster(false)
                flymeBridge.setHvacFanDirection(FlymeVehicleBridge.FAN_DIR_FACE_FLOOR)
            }
            "windshield" -> {
                val okDir = flymeBridge.setHvacFanDirection(FlymeVehicleBridge.FAN_DIR_DEFROST)
                val okDef = flymeBridge.setHvacDefroster(true)
                okDir || okDef
            }
            else -> false
        }
    }

    private fun setDriveModeAbsolute(mode: String) {
        val clean = when (mode.uppercase(Locale.getDefault())) {
            "SPORT" -> "SPORT"
            "ÉCO", "ECO" -> "ÉCO"
            else -> "CONFORT"
        }
        prefs.edit().putString("drive_mode", clean).apply()
        if (isPro) {
            val style = if (clean == "SPORT") DrivingStyle.SPORT else DrivingStyle.CALM
            engineSound.drivingStyle = style
            prefs.edit().putString("engine_style", style.id).apply()
        }
        renderDriveMode()
    }

    private fun adjustMediaVolume(dir: String) {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            when (dir) {
                "up" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                "down" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                "mute" -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
                    } else {
                        @Suppress("DEPRECATION")
                        am.setStreamMute(AudioManager.STREAM_MUSIC, true)
                    }
                }
            }
        } catch (_: Exception) {}
    }

    private fun cycleDriveMode() {
        val modes = listOf("CONFORT", "ÉCO", "SPORT")
        val cur = prefs.getString("drive_mode", "CONFORT") ?: "CONFORT"
        val next = modes[(modes.indexOf(cur) + 1) % modes.size]
        setDriveModeAbsolute(next)
        Toast.makeText(this, "Mode conduite : $next", Toast.LENGTH_SHORT).show()
    }

    private fun renderDriveMode() {
        val mode = prefs.getString("drive_mode", "CONFORT") ?: "CONFORT"
        tvDriveModeLabel.text = mode
        val clr = when (mode) {
            "SPORT" -> Color.parseColor("#FB7185")
            "ÉCO" -> Color.parseColor("#10B981")
            else -> Color.parseColor(if (isPro) currentAccentHex() else "#22D3EE")
        }
        tvDriveModeLabel.setTextColor(clr)
    }

    private fun refreshRamWidget() {
        try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            val availGb = mi.availMem / (1024f * 1024f * 1024f)
            val totalGb = (mi.totalMem / (1024f * 1024f * 1024f)).coerceAtLeast(0.5f)
            val freePct = ((mi.availMem * 100L) / mi.totalMem.coerceAtLeast(1L)).toInt()
            tvRamValue.text = String.format(Locale.US, "%.1f Go", availGb)
            tvRamSub.text = "Libre $freePct% / ${String.format(Locale.US, "%.0f", totalGb)} Go"
        } catch (_: Exception) {}
    }

    private fun optimizeRamAndRefresh() {
        val before = tvRamValue.text.toString()
        System.gc()
        refreshRamWidget()
        Toast.makeText(this, "Mémoire actualisée ($before → ${tvRamValue.text})", Toast.LENGTH_SHORT).show()
    }

    private fun toggleClimatePill(key: String, tv: TextView) {
        val defaultOn = key == "climate_ac"
        val next = !prefs.getBoolean(key, defaultOn)
        prefs.edit().putBoolean(key, next).apply()
        renderClimatePill(tv, next)
        val vhalHandled = if (flymeBridge.hasVhalAccess) {
            when (key) {
                "climate_ac" -> flymeBridge.setHvacAcOn(next)
                "climate_auto" -> flymeBridge.setHvacAutoOn(next)
                "climate_recy" -> flymeBridge.setHvacRecircOn(next)
                else -> false
            }
        } else {
            false
        }
        if (!vhalHandled && OemVehicleBridge.isEnabled(prefs)) {
            val handled = when (key) {
                "climate_ac" -> OemVehicleBridge.trySetAcPower(this, next)
                "climate_recy" -> OemVehicleBridge.trySetRecirculation(this, next)
                else -> false
            }
            if (!handled) {
                OemVehicleBridge.openAcApp(this, prefs, oemAppEntries(), notifyMissing = false)
            }
        }
    }

    private fun applyAutonomousTelemetry(st: AutonomousTelemetryState) {
        if (!::tvSysSensorsLine.isInitialized ||
            !::tvRamValue.isInitialized ||
            !::tvBatteryValue.isInitialized ||
            !::tvSpeedValue.isInitialized ||
            !::homeSpeedDial.isInitialized ||
            !::tvTripKm.isInitialized
        ) return
        if (st.source != TelemetrySource.AUTONOMOUS_GPS_SYS || hasLiveVehicleData()) return
        tvSysSensorsLine.text = st.formattedSensorsLine()
        if (st.ramFreeMb > 0L) {
            tvRamValue.text = st.formattedRam()
        }
        if (st.voltageVolts != null && latestDirectVehicle.batteryVoltageV == null) {
            tvBatteryValue.text = st.formattedVoltage()
        }
        if (gpsSpeedKmh == null && st.speedKmh != null) {
            tvSpeedValue.text = st.speedKmh.toString()
            homeSpeedDial.speedKmh = st.speedKmh
            homeSpeedDial.sourceLabel = "GPS"
        }
        if (tripMeters <= 0f && st.tripDistanceKm > 0f) {
            tvTripKm.text = String.format(Locale.US, "%.2f km", st.tripDistanceKm)
        }
    }

    private fun openFlymeVehicleHubDialog() {
        val vhalStatus = if (flymeBridge.hasVhalAccess) "VHAL actif" else "Mode Intent"
        val items = arrayOf(
            "Climatisation (Flyme / ECARX)",
            "Réglages Sièges",
            "Caméra 360° (AVM)",
            "Apple CarPlay / Android Auto",
            "CarLink / Huawei HiCar",
            "FlymeLink",
            "Mode Camping",
            "Mode Repos / Sieste",
            "Énergie / Consommation",
            "Paramètres Véhicule",
            "Écran Scindé (Maps)",
            "Gestionnaire de Tâches",
            "Configurer Pont OEM (BYD / Autre)"
        )
        AlertDialog.Builder(this)
            .setTitle("Hub Véhicule · ${flymeBridge.platform.name} ($vhalStatus)")
            .setItems(items) { _, which ->
                val ok = when (which) {
                    0 -> flymeBridge.openHvacClimate()
                    1 -> flymeBridge.openSeatSettings()
                    2 -> flymeBridge.openCamera360()
                    3 -> flymeBridge.openSmartphoneLink(LinkType.CARPLAY)
                    4 -> flymeBridge.openSmartphoneLink(LinkType.HICAR)
                    5 -> flymeBridge.openSmartphoneLink(LinkType.FLYMELINK)
                    6 -> flymeBridge.openSceneMode(SceneMode.CAMPING)
                    7 -> flymeBridge.openSceneMode(SceneMode.NAP)
                    8 -> flymeBridge.openEnergyMonitor()
                    9 -> flymeBridge.openVehicleSettings()
                    10 -> flymeBridge.launchSplitScreen("com.google.android.apps.maps")
                    11 -> flymeBridge.openTaskManager()
                    12 -> {
                        openOemBridgeConfig()
                        true
                    }
                    else -> false
                }
                if (!ok) {
                    Toast.makeText(this, "Fonction non disponible sur ce poste", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun renderClimatePill(tv: TextView, active: Boolean) {
        val density = resources.displayMetrics.density
        val accentHex = currentAccentHex()
        val activeTxt = if (resolvedIsDay) Color.parseColor("#0F172A") else Color.WHITE
        val idleTxt = Color.parseColor(if (resolvedIsDay) "#475569" else "#94A3B8")
        if (active) {
            tv.background = CockpitThemes.buildCardDrawable(activeTheme, accentHex, 10f, density, resolvedIsDay, is3DMode, active = true)
            tv.setTextColor(activeTxt)
        } else {
            tv.background = CockpitThemes.buildCardDrawable(activeTheme, accentHex, 10f, density, resolvedIsDay, is3DMode, active = false)
            tv.setTextColor(idleTxt)
        }
    }

    private fun renderFanBars(level: Int) {
        val accent = Color.parseColor(currentAccentHex())
        val idle = Color.parseColor(if (resolvedIsDay) "#330F172A" else "#33FFFFFF")
        fanBars.forEachIndexed { idx, bar ->
            bar.setBackgroundColor(if (idx < level) accent else idle)
        }
    }

    // --- APPS & DOCK ---

    private fun loadApps() {
        val pm = packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        allApps = pm.queryIntentActivities(main, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { toItem(it) }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }

        grid.adapter = AppAdapter(allApps)
        grid.setOnItemClickListener { _, _, i, _ ->
            startApp(allApps[i])
            closeDrawer()
        }
        grid.setOnItemLongClickListener { _, _, i, _ ->
            showDrawerItemOptions(allApps[i])
            true
        }
        fillDrawerFavorites()
        refreshDockSlots()
        refreshCoolrayVoiceBadges()
    }

    private fun toItem(ri: ResolveInfo): AppItem {
        val ai = ri.activityInfo
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(ComponentName(ai.packageName, ai.name))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return AppItem(
            ri.loadLabel(packageManager).toString(),
            ai.packageName,
            ri.loadIcon(packageManager),
            intent
        )
    }

    private fun resolveSlotApp(prefKey: String, keywords: List<String>): AppItem? {
        val savedPkg = prefs.getString(prefKey, null)
        if (!savedPkg.isNullOrBlank()) {
            // Nettoie si dock_radio avait été lié par erreur à TikTok (com.zhiliaoapp.musically)
            if (prefKey == "dock_radio" && (savedPkg.contains("musically", ignoreCase = true) || savedPkg.contains("tiktok", ignoreCase = true))) {
                prefs.edit().remove("dock_radio").apply()
            } else {
                allApps.find { it.pkg == savedPkg }?.let { return it }
            }
        }
        for (kw in keywords) {
            allApps.find {
                val p = it.pkg.lowercase(Locale.US)
                val l = it.label.lowercase(Locale.US)
                val excluded = prefKey == "dock_radio" && (p.contains("musically") || p.contains("tiktok"))
                !excluded && (p.contains(kw) || l.contains(kw))
            }?.let { return it }
        }
        return null
    }

    private fun refreshDockSlots() {
        val app1 = resolveSlotApp("dock_slot_1", SLOT1_KEYWORDS)
        if (app1 != null) {
            dockIcon1.setImageDrawable(app1.icon)
            dockIcon1.visibility = View.VISIBLE
            dockLetter1.visibility = View.GONE
        } else {
            dockIcon1.visibility = View.GONE
            dockLetter1.visibility = View.VISIBLE
        }

        val app2 = resolveSlotApp("dock_slot_2", SLOT2_KEYWORDS)
        if (app2 != null) {
            dockIcon2.setImageDrawable(app2.icon)
            dockIcon2.visibility = View.VISIBLE
            dockLetter2.visibility = View.GONE
        } else {
            dockIcon2.visibility = View.GONE
            dockLetter2.visibility = View.VISIBLE
        }

        val cp = resolveSlotApp("dock_carplay", CARPLAY_KEYWORDS)
        tvCarplayStatus.text = cp?.label ?: getString(R.string.status_disconnected)

        val aa = resolveSlotApp("dock_aa", AA_KEYWORDS)
        tvAaStatus.text = aa?.label ?: getString(R.string.status_disconnected)

        refreshQaAppSlots()
    }

    private fun resolveQaSlotApp(index: Int): AppItem? {
        val key = "qa_app_${index + 1}"
        val kw = QA_SLOT_KEYWORDS.getOrNull(index) ?: emptyList()
        return resolveSlotApp(key, kw) ?: allApps.getOrNull(index)
    }

    private fun refreshQaAppSlots() {
        val fallbackDrawables = listOf(
            R.drawable.ic_map,
            R.drawable.ic_radio,
            R.drawable.ic_carplay,
            R.drawable.ic_apps_grid
        )
        val accent = Color.parseColor(if (isPro) currentAccentHex() else "#22D3EE")
        qaAppIcons.forEachIndexed { idx, iv ->
            val app = resolveQaSlotApp(idx)
            if (app != null) {
                iv.clearColorFilter()
                iv.setImageDrawable(app.icon)
            } else {
                iv.setImageResource(fallbackDrawables[idx])
                iv.setColorFilter(accent)
            }
        }
    }

    private fun launchQaAppSlot(index: Int) {
        val target = resolveQaSlotApp(index)
        if (target != null) {
            startApp(target)
        } else if (index == 3) {
            openDrawer()
        } else {
            showAppPicker("qa_app_${index + 1}", "Épingler App Rapide ${index + 1}")
        }
    }

    private fun launchDockSlot(prefKey: String, keywords: List<String>, title: String) {
        val target = resolveSlotApp(prefKey, keywords)
        if (target != null) {
            startApp(target)
        } else {
            showAppPicker(prefKey, "Associer $title")
        }
    }

    private fun showAppPicker(prefKey: String, title: String) {
        if (allApps.isEmpty()) return
        val labels = allApps.map { it.label }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(title)
            .setItems(labels) { _, which ->
                val chosen = allApps[which]
                prefs.edit().putString(prefKey, chosen.pkg).apply()
                refreshDockSlots()
                Toast.makeText(this, "${chosen.label} épinglé", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun resolveCoolrayVoiceApp(): AppItem? =
        resolveSlotApp("coolray_voice_pkg", COOLRAY_VOICE_KEYWORDS)

    private fun refreshCoolrayVoiceBadges() {
        if (!isPro) {
            tvHeroVoiceBadge.text = resolveCoolrayVoiceApp()?.label ?: "Coolray Voice"
        }
    }

    private fun launchCoolrayVoiceOrPicker(forcePicker: Boolean = false) {
        if (!forcePicker) {
            val target = resolveCoolrayVoiceApp()
            if (target != null) {
                startApp(target)
                return
            }
        }
        showCoolrayVoicePicker()
    }

    private fun showCoolrayVoicePicker() {
        if (allApps.isEmpty()) {
            Toast.makeText(this, "Aucune application détectée. Actualisez la liste.", Toast.LENGTH_SHORT).show()
            return
        }
        val prioritized = allApps.sortedByDescending { app ->
            val p = app.pkg.lowercase(Locale.US)
            val l = app.label.lowercase(Locale.US)
            COOLRAY_VOICE_KEYWORDS.any { kw -> p.contains(kw) || l.contains(kw) } ||
                l.contains("voice") || l.contains("voix") || l.contains("assistant")
        }
        val savedPkg = prefs.getString("coolray_voice_pkg", null)
        val labels = prioritized.map { app ->
            val mark = if (app.pkg == savedPkg) "✓ " else ""
            "$mark${app.label} (${app.pkg})"
        }.toTypedArray()

        val b = AlertDialog.Builder(this)
            .setTitle("Associer l'application Coolray Voice")
            .setItems(labels) { _, which ->
                val chosen = prioritized[which]
                prefs.edit().putString("coolray_voice_pkg", chosen.pkg).apply()
                refreshCoolrayVoiceBadges()
                Toast.makeText(this, "${chosen.label} associée à Coolray Voice", Toast.LENGTH_SHORT).show()
                startApp(chosen)
            }
            .setNegativeButton("Fermer", null)
        if (isPro) {
            b.setNeutralButton("Matrice Vocale IA") { _, _ ->
                showVoiceMatrixDialog(autoStartListening = false)
            }
        }
        b.show()
    }

    private fun showDrawerItemOptions(app: AppItem) {
        val isFav = favs().contains(app.pkg)
        val options = arrayOf(
            if (isFav) "Retirer des Favoris" else "Ajouter aux Favoris",
            "Épingler sur Bouton Dock 1",
            "Épingler sur Bouton Dock 2",
            "Associer à Apple CarPlay",
            "Associer à Android Auto",
            "Associer à Radio / Médias",
            "Associer à Coolray Voice"
        )
        AlertDialog.Builder(this)
            .setTitle(app.label)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> toggleFav(app.pkg)
                    1 -> {
                        prefs.edit().putString("dock_slot_1", app.pkg).apply()
                        refreshDockSlots()
                    }
                    2 -> {
                        prefs.edit().putString("dock_slot_2", app.pkg).apply()
                        refreshDockSlots()
                    }
                    3 -> {
                        prefs.edit().putString("dock_carplay", app.pkg).apply()
                        refreshDockSlots()
                    }
                    4 -> {
                        prefs.edit().putString("dock_aa", app.pkg).apply()
                        refreshDockSlots()
                    }
                    5 -> {
                        prefs.edit().putString("dock_radio", app.pkg).apply()
                        refreshDockSlots()
                    }
                    6 -> {
                        prefs.edit().putString("coolray_voice_pkg", app.pkg).apply()
                        refreshCoolrayVoiceBadges()
                        Toast.makeText(this, "${app.label} associée à Coolray Voice", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    private fun startApp(app: AppItem) {
        try {
            startActivity(app.intent)
        } catch (_: Exception) {
            Toast.makeText(this, R.string.erreur_lancement, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openSystemSettings(action: String) {
        try {
            startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                Toast.makeText(this, R.string.erreur_lancement, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun favs(): MutableSet<String> =
        HashSet(prefs.getStringSet("favs", emptySet()) ?: emptySet())

    private fun toggleFav(pkg: String) {
        val s = favs()
        if (!s.add(pkg)) s.remove(pkg)
        prefs.edit().putStringSet("favs", s).apply()
        fillDrawerFavorites()
    }

    private fun fillDrawerFavorites() {
        drawerFavorites.removeAllViews()
        val f = favs()
        val chosen = allApps.filter { it.pkg in f }
        if (chosen.isEmpty()) {
            drawerFavorites.addView(TextView(this).apply {
                setText(R.string.hint_favoris)
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 12f
            })
            return
        }
        chosen.forEach { app ->
            val pill = LayoutInflater.from(this).inflate(R.layout.item_app, drawerFavorites, false)
            pill.layoutParams = LinearLayout.LayoutParams(150, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = 10
            }
            pill.findViewById<ImageView>(R.id.icon).setImageDrawable(app.icon)
            pill.findViewById<TextView>(R.id.label).text = app.label
            pill.setOnClickListener {
                startApp(app)
                closeDrawer()
            }
            pill.setOnLongClickListener {
                showDrawerItemOptions(app)
                true
            }
            drawerFavorites.addView(pill)
        }
    }

    private inner class AppAdapter(private val items: List<AppItem>) : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val v = convertView ?: LayoutInflater.from(this@MainActivity)
                .inflate(R.layout.item_app, parent, false)
            val app = items[position]
            v.findViewById<ImageView>(R.id.icon).setImageDrawable(app.icon)
            v.findViewById<TextView>(R.id.label).text = app.label
            return v
        }
    }

    companion object {
        private const val REQ_PICK_CAR_IMAGE = 201
        private const val REQ_SPEECH_INTENT = 202
        private const val REQ_RECORD_AUDIO = 105
        private const val REQ_CALL_AND_CONTACTS = 106
        private const val REQ_POST_NOTIF = 107
        private val SLOT1_KEYWORDS = listOf("organicmaps", "osmand", "waze", "maps", "navi")
        private val SLOT2_KEYWORDS = listOf("smarttube", "newpipe", "youtube", "spotube", "outertune", "vlc", "chrome")
        private val CARPLAY_KEYWORDS = listOf("zlink", "carlink", "autokit", "carletter", "tlink", "speedplay", "carbit")
        private val AA_KEYWORDS = listOf("projection.gearhead", "gb.xxy.hr", "openheadunit", "zlink", "carlink")
        private val RADIO_KEYWORDS = listOf("radiodroid", "fmradio", "com.android.fmradio", "radio", "tunein")
        private val COOLRAY_VOICE_KEYWORDS = listOf(
            "coolrayvoice", "coolray voice", "coolray_voice", "coolray",
            "ecarx.voice", "geely.voice", "aispeech", "iflytek", "txz"
        )
        private val QA_SLOT_KEYWORDS = listOf(
            listOf("waze", "maps", "organicmaps", "osmand", "navi"),
            listOf("youtube", "smarttube", "newpipe", "vlc", "mxtech"),
            listOf("spotify", "spotube", "outertune", "music", "radiodroid"),
            listOf("chrome", "browser", "dialer", "contacts", "settings")
        )
    }

    // --- MATRICE VOCALE IA (AUTOPRODZ LAUNCHER PRO UNIQUEMENT) ---

    private fun initVoiceTts() {
        try {
            voiceTts = TextToSpeech(applicationContext) { status ->
                voiceTtsReady = (status == TextToSpeech.SUCCESS)
                if (voiceTtsReady) {
                    applyTtsLocale(VoiceMatrixEngine.getVoiceLang(prefs))
                    voiceTts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            runOnUiThread {
                                if (voiceDialogOpen && utteranceId?.startsWith("autopro_voice_") == true) {
                                    voiceOrbStateSetter?.invoke(JarvisOrbView.OrbState.SPEAKING)
                                }
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            runOnUiThread {
                                if (voiceDialogOpen && !voiceIsListening && utteranceId?.startsWith("autopro_voice_") == true) {
                                    voiceOrbStateSetter?.invoke(JarvisOrbView.OrbState.IDLE)
                                    if (voiceHandsFreeMode) {
                                        uiHandler.postDelayed({
                                            if (voiceHandsFreeMode && voiceDialogOpen && !voiceIsListening) {
                                                startVoiceListening()
                                            }
                                        }, 350L)
                                    }
                                }
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            runOnUiThread {
                                if (voiceDialogOpen && !voiceIsListening) {
                                    voiceOrbStateSetter?.invoke(JarvisOrbView.OrbState.IDLE)
                                }
                            }
                        }
                    })
                }
            }
        } catch (_: Exception) {
            voiceTtsReady = false
        }
    }

    private fun applyTtsLocale(langCode: String) {
        val tts = voiceTts ?: return
        val locale = if (VoiceMatrixEngine.isArabic(langCode)) {
            Locale("ar", "DZ")
        } else {
            Locale.FRANCE
        }
        try {
            val res = tts.setLanguage(locale)
            if ((res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) &&
                VoiceMatrixEngine.isArabic(langCode)
            ) {
                val resSa = tts.setLanguage(Locale("ar", "SA"))
                if (resSa == TextToSpeech.LANG_MISSING_DATA || resSa == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setLanguage(Locale("ar"))
                }
            }
            tts.setSpeechRate(1.02f)
        } catch (_: Exception) {}
    }

    private fun speakVoiceReply(text: String) {
        if (!isPro || !VoiceMatrixEngine.isSpeechEnabled(prefs) || !voiceTtsReady) return
        val tts = voiceTts ?: return
        try {
            val effectiveLang = if (VoiceMatrixEngine.containsArabicScript(text)) "ar-DZ" else VoiceMatrixEngine.getVoiceLang(prefs)
            applyTtsLocale(effectiveLang)
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "autopro_voice_${System.currentTimeMillis()}")
        } catch (_: Exception) {}
    }

    private fun speakLspiOrVoiceAlert(text: String) {
        if (!voiceTtsReady) return
        val tts = voiceTts ?: return
        try {
            applyTtsLocale(VoiceMatrixEngine.getVoiceLang(prefs))
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "autopro_lspi_${System.currentTimeMillis()}")
        } catch (_: Exception) {}
    }

    private fun hasRecordAudioPermission(): Boolean {
        if (Build.VERSION.SDK_INT < 23) return true
        return checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }

    private fun dispatchRecognizedSpeech(rawText: String) {
        val text = rawText.trim()
        if (text.isEmpty()) return
        voiceLastPartialText = ""
        voiceSpeechRetryStage = 0
        voiceOrbStateSetter?.invoke(JarvisOrbView.OrbState.THINKING)
        val matrixName = VoiceMatrixEngine.getMatrixName(prefs)
        val (woke, stripped) = VoiceMatrixEngine.stripWakePrefix(text, matrixName)
        val commandText = if (woke) stripped.ifEmpty { matrixName } else text
        voiceTranscriptSetter?.invoke(text)
        voiceCommandDispatcher?.invoke(commandText)
    }

    private fun buildSpeechErrorText(error: Int, isAr: Boolean): String = when (error) {
        SpeechRecognizer.ERROR_AUDIO ->
            if (isAr) "تعذر الوصول للميكروفون" else "Erreur audio micro"
        SpeechRecognizer.ERROR_CLIENT ->
            if (isAr) "الميكروفون غير متاح حالياً" else "Service vocal occupé (client)"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
            if (isAr) "يرجى السماح باستخدام الميكروفون" else "Autorisation micro requise"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            if (isAr) "تحقق من الإنترنت أو ثبّت اللغة دون اتصال" else "Réseau requis pour la dictée vocale"
        SpeechRecognizer.ERROR_NO_MATCH ->
            if (isAr) "لم أفهم — أعد المحاولة بصوت أوضح" else "Non compris — répétez ou parlez plus près"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
            if (isAr) "الميكروفون مشغول — انتظر ثانية" else "Micro occupé — réessayez"
        SpeechRecognizer.ERROR_SERVER ->
            if (isAr) "خطأ من خدمة الصوت — جاري تجربة نافذة النظام" else "Erreur serveur vocal — bascule vers micro système"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
            if (isAr) "لم أسمع شيئاً — اضغط على الدائرة وتكلم" else "Aucun son détecté — touchez le cercle et parlez"
        12, 13 ->
            if (isAr) "اللغة غير مثبتة — جاري تجربة العربية العامة" else "Pack vocal absent — bascule automatique"
        else ->
            if (isAr) "الميكروفون جاهز (رمز $error)" else "Micro prêt (code $error)"
    }

    private fun launchSystemSpeechPopup(langCode: String, isAr: Boolean) {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, langCode)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, langCode)
                putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(
                    RecognizerIntent.EXTRA_PROMPT,
                    if (isAr) "« ${VoiceMatrixEngine.getMatrixName(prefs)} » يسمعك..."
                    else "« ${VoiceMatrixEngine.getMatrixName(prefs)} » à l'écoute..."
                )
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_SPEECH_INTENT)
        } catch (_: Exception) {
            voiceOrbStateSetter?.invoke(JarvisOrbView.OrbState.IDLE)
            voiceStatusSetter?.invoke(
                if (isAr) "التعرف الصوتي غير مثبت — استعمل الأزرار أو الكتابة"
                else "Reconnaissance vocale absente — utilisez les raccourcis ou le clavier"
            )
        }
    }

    private fun startVoiceListening(overrideLang: String? = null, forceSystemPopup: Boolean = false) {
        if (!isPro) return
        if (!hasRecordAudioPermission()) {
            pendingVoiceAutoListen = true
            if (Build.VERSION.SDK_INT >= 23) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_RECORD_AUDIO)
            }
            return
        }

        try { voiceTts?.stop() } catch (_: Exception) {}
        val selectedLang = VoiceMatrixEngine.getVoiceLang(prefs)
        val langCode = overrideLang ?: selectedLang
        val isAr = VoiceMatrixEngine.isArabic(selectedLang)

        if (overrideLang == null) {
            voiceSpeechRetryStage = 0
            voiceUsedIntentFallback = false
        }
        voiceLastPartialText = ""

        if (forceSystemPopup) {
            voiceUsedIntentFallback = true
            launchSystemSpeechPopup(langCode, isAr)
            return
        }

        val recognizerIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, langCode)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, langCode)
            putExtra(RecognizerIntent.EXTRA_ONLY_RETURN_LANGUAGE_PREFERENCE, false)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1200L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }

        if (SpeechRecognizer.isRecognitionAvailable(this)) {
            try {
                voiceIsListening = true
                voiceListeningUiUpdater?.invoke(true)
                voiceOrbStateSetter?.invoke(JarvisOrbView.OrbState.LISTENING)
                voiceStatusSetter?.invoke(
                    if (isAr) "جاري تشغيل الميكروفون ($langCode)..." else "Micro actif ($langCode) — parlez..."
                )
                AlgerianRadioEngine.setDucked(true)

                val rec = speechRecognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also {
                    speechRecognizer = it
                }
                rec.cancel()
                rec.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        voiceIsListening = true
                        voiceOrbStateSetter?.invoke(JarvisOrbView.OrbState.LISTENING)
                        val activeAr = VoiceMatrixEngine.isArabic(VoiceMatrixEngine.getVoiceLang(prefs))
                        voiceStatusSetter?.invoke(
                            if (activeAr) "تكلم الآن (عربي / Darija / FR)..." else "Parlez maintenant (FR / عربي / Darija)..."
                        )
                    }

                    override fun onBeginningOfSpeech() {
                        voiceOrbStateSetter?.invoke(JarvisOrbView.OrbState.LISTENING)
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        voiceRmsSetter?.invoke(rmsdB)
                    }

                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        voiceIsListening = false
                        voiceOrbStateSetter?.invoke(JarvisOrbView.OrbState.THINKING)
                        AlgerianRadioEngine.setDucked(false)
                    }

                    override fun onError(error: Int) {
                        voiceIsListening = false
                        voiceListeningUiUpdater?.invoke(false)
                        AlgerianRadioEngine.setDucked(false)
                        val activeLang = VoiceMatrixEngine.getVoiceLang(prefs)
                        val activeAr = VoiceMatrixEngine.isArabic(activeLang)

                        // Si des mots ont déjà été capturés en temps réel, on les exécute directement !
                        val savedPartial = voiceLastPartialText.trim()
                        if (savedPartial.isNotEmpty() &&
                            (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        ) {
                            dispatchRecognizedSpeech(savedPartial)
                            return
                        }

                        // Auto-fallback langue : ar-DZ -> ar-SA -> ar (ou fr-FR -> fr)
                        if ((error == 12 || error == 13 || error == SpeechRecognizer.ERROR_CLIENT) &&
                            voiceSpeechRetryStage == 0
                        ) {
                            voiceSpeechRetryStage = 1
                            val fallbackLang = if (activeAr) "ar-SA" else "fr"
                            uiHandler.postDelayed({
                                if (voiceDialogOpen && !voiceIsListening) {
                                    startVoiceListening(overrideLang = fallbackLang)
                                }
                            }, 180L)
                            return
                        }
                        if ((error == 12 || error == 13) && voiceSpeechRetryStage == 1) {
                            voiceSpeechRetryStage = 2
                            val fallbackLang = if (activeAr) "ar" else "fr-FR"
                            uiHandler.postDelayed({
                                if (voiceDialogOpen && !voiceIsListening) {
                                    startVoiceListening(overrideLang = fallbackLang)
                                }
                            }, 180L)
                            return
                        }

                        // Si le service silencieux échoue (client/serveur/audio/réseau), bascule auto vers la fenêtre micro Google/système
                        val shouldFallbackPopup = error == SpeechRecognizer.ERROR_CLIENT ||
                            error == SpeechRecognizer.ERROR_SERVER ||
                            error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                            error == SpeechRecognizer.ERROR_AUDIO ||
                            error == 12 || error == 13
                        if (shouldFallbackPopup && !voiceUsedIntentFallback && voiceDialogOpen) {
                            voiceUsedIntentFallback = true
                            voiceStatusSetter?.invoke(buildSpeechErrorText(error, activeAr))
                            launchSystemSpeechPopup(if (activeAr) "ar-SA" else "fr-FR", activeAr)
                            return
                        }

                        voiceOrbStateSetter?.invoke(JarvisOrbView.OrbState.IDLE)
                        voiceStatusSetter?.invoke(buildSpeechErrorText(error, activeAr))

                        if (voiceHandsFreeMode && voiceDialogOpen &&
                            (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
                        ) {
                            uiHandler.postDelayed({
                                if (voiceHandsFreeMode && voiceDialogOpen && !voiceIsListening) startVoiceListening()
                            }, 600L)
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        voiceIsListening = false
                        voiceListeningUiUpdater?.invoke(false)
                        AlgerianRadioEngine.setDucked(false)
                        val text = results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                            .takeUnless { it.isNullOrEmpty() }
                            ?: voiceLastPartialText.trim().takeIf { it.isNotEmpty() }

                        if (!text.isNullOrEmpty()) {
                            dispatchRecognizedSpeech(text)
                        } else {
                            voiceOrbStateSetter?.invoke(JarvisOrbView.OrbState.IDLE)
                            val activeAr = VoiceMatrixEngine.isArabic(VoiceMatrixEngine.getVoiceLang(prefs))
                            voiceStatusSetter?.invoke(buildSpeechErrorText(SpeechRecognizer.ERROR_NO_MATCH, activeAr))
                            if (voiceHandsFreeMode && voiceDialogOpen) {
                                uiHandler.postDelayed({
                                    if (voiceHandsFreeMode && voiceDialogOpen && !voiceIsListening) startVoiceListening()
                                }, 650L)
                            }
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val partial = partialResults
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                            ?.trim()
                        if (!partial.isNullOrBlank()) {
                            voiceLastPartialText = partial
                            voiceTranscriptSetter?.invoke(partial)
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                rec.startListening(recognizerIntent)
                return
            } catch (_: Exception) {
                voiceIsListening = false
                voiceListeningUiUpdater?.invoke(false)
                AlgerianRadioEngine.setDucked(false)
            }
        }

        // Fallback via fenêtre micro système Android si service silencieux absent
        voiceUsedIntentFallback = true
        launchSystemSpeechPopup(langCode, isAr)
    }

    private fun stopVoiceListening(dispatchPartial: Boolean = false) {
        voiceIsListening = false
        voiceListeningUiUpdater?.invoke(false)
        voiceOrbStateSetter?.invoke(JarvisOrbView.OrbState.IDLE)
        AlgerianRadioEngine.setDucked(false)
        try {
            val saved = voiceLastPartialText.trim()
            if (dispatchPartial && saved.isNotEmpty()) {
                speechRecognizer?.cancel()
                dispatchRecognizedSpeech(saved)
            } else {
                voiceLastPartialText = ""
                speechRecognizer?.cancel()
            }
        } catch (_: Exception) {}
    }

    private fun findBestInstalledApp(keywords: List<String>): AppItem? {
        for (kw in keywords) {
            val k = kw.lowercase(Locale.US)
            allApps.find {
                it.pkg.lowercase(Locale.US).contains(k) || it.label.lowercase(Locale.US).contains(k)
            }?.let { return it }
        }
        return null
    }

    private fun hasPerm(permission: String): Boolean {
        if (Build.VERSION.SDK_INT < 23) return true
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
    }

    private fun normalizeSearchText(input: String): String {
        val decomposed = Normalizer.normalize(input.lowercase(Locale.getDefault()), Normalizer.Form.NFD)
        return decomposed.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "").trim()
    }

    private fun findPhoneContactsByName(queryName: String): List<Pair<String, String>> {
        if (!hasPerm(Manifest.permission.READ_CONTACTS)) return emptyList()
        val normQ = normalizeSearchText(queryName)
        if (normQ.isBlank()) return emptyList()

        val scored = mutableListOf<Triple<Int, String, String>>()
        val seenDigits = HashSet<String>()
        try {
            contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                null
            )?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx)?.trim() ?: "" else ""
                    val num = if (numIdx >= 0) cursor.getString(numIdx)?.trim() ?: "" else ""
                    if (name.isEmpty() || num.isEmpty()) continue
                    val cleanDigits = num.replace(Regex("[^\\d+]"), "")
                    if (cleanDigits.length < 3) continue
                    val normName = normalizeSearchText(name)
                    val score = when {
                        normName == normQ -> 3
                        normName.startsWith(normQ) || normName.split(" ").any { it.startsWith(normQ) } -> 2
                        normName.contains(normQ) || (normName.length >= 2 && normQ.contains(normName)) -> 1
                        else -> 0
                    }
                    if (score > 0 && seenDigits.add(cleanDigits)) {
                        scored.add(Triple(score, name, cleanDigits))
                    }
                }
            }
        } catch (_: Exception) {}

        return scored.sortedByDescending { it.first }
            .take(5)
            .map { it.second to it.third }
    }

    private fun placePhoneCallOrDial(number: String, displayLabel: String) {
        val cleanNum = number.replace(Regex("[^\\d+*#]"), "")
        if (cleanNum.isEmpty()) return
        val telUri = Uri.parse("tel:$cleanNum")
        if (hasPerm(Manifest.permission.CALL_PHONE)) {
            try {
                startActivity(Intent(Intent.ACTION_CALL, telUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Toast.makeText(this, "Appel vers $displayLabel ($cleanNum)", Toast.LENGTH_SHORT).show()
                return
            } catch (_: Exception) {}
        }
        try {
            startActivity(Intent(Intent.ACTION_DIAL, telUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(this, "Application Téléphone indisponible", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchDirectVoiceCall(
        target: String,
        allowPermPrompt: Boolean,
        actionRow: LinearLayout?,
        onReplyUpdate: ((String) -> Unit)?
    ): String {
        val cleanTarget = target.trim()
        val rawDigits = cleanTarget.replace(Regex("[^\\d+]"), "")
        val isPhoneNumber = rawDigits.length >= 6

        if (isPhoneNumber) {
            if (!hasPerm(Manifest.permission.CALL_PHONE) && allowPermPrompt && Build.VERSION.SDK_INT >= 23) {
                pendingVoiceCallTarget = rawDigits
                requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), REQ_CALL_AND_CONTACTS)
                return "Autorisez l'appel direct pour appeler $rawDigits"
            }
            actionRow?.addView(Button(this).apply {
                text = "📞 Appeler $rawDigits"
                textSize = 11f
                isAllCaps = false
                setBackgroundColor(Color.parseColor("#10B981"))
                setTextColor(Color.parseColor("#062118"))
                setOnClickListener { placePhoneCallOrDial(rawDigits, rawDigits) }
            })
            placePhoneCallOrDial(rawDigits, rawDigits)
            return "Appel : $rawDigits"
        }

        // Recherche dans le répertoire téléphonique
        if (!hasPerm(Manifest.permission.READ_CONTACTS)) {
            if (allowPermPrompt && Build.VERSION.SDK_INT >= 23) {
                pendingVoiceCallTarget = cleanTarget
                requestPermissions(
                    arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE),
                    REQ_CALL_AND_CONTACTS
                )
                return "Autorisation Répertoire demandée pour appeler $cleanTarget"
            }
            val msg = "Accès au répertoire refusé. Ouvrez le composeur."
            onReplyUpdate?.invoke(msg)
            actionRow?.addView(Button(this).apply {
                text = "📞 Ouvrir Téléphone"
                textSize = 11f
                isAllCaps = false
                setBackgroundColor(Color.parseColor("#10B981"))
                setTextColor(Color.parseColor("#062118"))
                setOnClickListener {
                    try { startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                }
            })
            return "Répertoire bloqué"
        }

        val matches = findPhoneContactsByName(cleanTarget)
        if (matches.isEmpty()) {
            val msg = "Contact « $cleanTarget » introuvable dans votre répertoire."
            onReplyUpdate?.invoke(msg)
            speakVoiceReply(msg)
            actionRow?.addView(Button(this).apply {
                text = "📞 Chercher dans Téléphone"
                textSize = 11f
                isAllCaps = false
                setBackgroundColor(Color.parseColor("#162133"))
                setTextColor(Color.WHITE)
                setOnClickListener {
                    try { startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                }
            })
            return "Introuvable : $cleanTarget"
        }

        if (matches.size == 1 || normalizeSearchText(matches[0].first) == normalizeSearchText(cleanTarget)) {
            val (name, num) = matches[0]
            if (!hasPerm(Manifest.permission.CALL_PHONE) && allowPermPrompt && Build.VERSION.SDK_INT >= 23) {
                pendingVoiceCallTarget = num
                requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), REQ_CALL_AND_CONTACTS)
                return "Autorisez les appels directs pour $name"
            }
            val msg = "Appel de $name ($num) en cours."
            onReplyUpdate?.invoke(msg)
            actionRow?.addView(Button(this).apply {
                text = "📞 $name · $num"
                textSize = 11f
                isAllCaps = false
                setBackgroundColor(Color.parseColor("#10B981"))
                setTextColor(Color.parseColor("#062118"))
                setOnClickListener { placePhoneCallOrDial(num, name) }
            })
            placePhoneCallOrDial(num, name)
            return "Appel : $name"
        }

        // Plusieurs contacts proches trouvés : proposer un bouton direct par contact
        val msg = "Plusieurs contacts trouvés pour $cleanTarget. Touchez celui à appeler :"
        onReplyUpdate?.invoke(msg)
        speakVoiceReply("Plusieurs contacts trouvés pour $cleanTarget.")
        matches.take(3).forEach { (name, num) ->
            actionRow?.addView(Button(this).apply {
                text = "📞 $name"
                textSize = 10.5f
                isAllCaps = false
                setBackgroundColor(Color.parseColor("#10B981"))
                setTextColor(Color.parseColor("#062118"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = (6 * resources.displayMetrics.density).roundToInt() }
                setOnClickListener { placePhoneCallOrDial(num, name) }
            })
        }
        return "Choix contact : $cleanTarget"
    }

    private fun openYoutubeWithQuery(query: String, installed: AppItem?) {
        val searchUrl = "https://www.youtube.com/results?search_query=${Uri.encode(query)}"
        if (installed != null) {
            try {
                val viewInApp = Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl)).apply {
                    setPackage(installed.pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(viewInApp)
                return
            } catch (_: Exception) {}
            try {
                val searchInApp = Intent(Intent.ACTION_SEARCH).apply {
                    setPackage(installed.pkg)
                    putExtra(SearchManager.QUERY, query)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(searchInApp)
                return
            } catch (_: Exception) {}
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(searchUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            if (installed != null) startApp(installed)
        }
    }

    private fun showAlgerianRadioDialog(autoPlayIfIdle: Boolean = false, initialStation: AlgerianStation? = null) {
        activeRadioDialog?.dismiss()
        val density = resources.displayMetrics.density
        val pad = (14 * density).roundToInt()
        val accentHex = currentAccentHex()
        val accentColor = Color.parseColor(accentHex)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (10 * density).roundToInt(), pad, (10 * density).roundToInt())
            setBackgroundColor(Color.parseColor("#0B111E"))
        }

        val tvHeader = TextView(this).apply {
            text = "🇩🇿 Radio Algérienne en Direct (TDA)"
            setTextColor(Color.WHITE)
            textSize = 15f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        root.addView(tvHeader)

        val tvStatus = TextView(this).apply {
            text = AlgerianRadioEngine.statusText
            setTextColor(accentColor)
            textSize = 12f
            setPadding(0, (4 * density).roundToInt(), 0, (8 * density).roundToInt())
        }
        root.addView(tvStatus)

        val ctrlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, (8 * density).roundToInt())
        }
        val btnPlayPause = Button(this).apply {
            textSize = 11.5f
            isAllCaps = false
            layoutParams = LinearLayout.LayoutParams(0, (38 * density).roundToInt(), 1f).apply {
                rightMargin = (6 * density).roundToInt()
            }
        }
        val btnEq = Button(this).apply {
            text = "🎛️ Sono"
            textSize = 11f
            isAllCaps = false
            setTextColor(accentColor)
            setBackgroundColor(Color.parseColor("#162133"))
            layoutParams = LinearLayout.LayoutParams((82 * density).roundToInt(), (38 * density).roundToInt()).apply {
                rightMargin = (6 * density).roundToInt()
            }
            setOnClickListener { openAudioEqualizerDialog() }
        }
        val btnExternalApp = Button(this).apply {
            text = "📻 App FM Externe"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#162133"))
            layoutParams = LinearLayout.LayoutParams(0, (38 * density).roundToInt(), 1f)
        }
        ctrlRow.addView(btnPlayPause)
        ctrlRow.addView(btnEq)
        ctrlRow.addView(btnExternalApp)
        root.addView(ctrlRow)

        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        val stationButtons = mutableListOf<Pair<AlgerianStation, Button>>()
        AlgerianRadioEngine.STATIONS.forEach { st ->
            val b = Button(this).apply {
                text = "${st.name}\n${st.subtitle}"
                textSize = 11.5f
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding((10 * density).roundToInt(), (7 * density).roundToInt(), (10 * density).roundToInt(), (7 * density).roundToInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (5 * density).roundToInt() }
                setOnClickListener {
                    AlgerianRadioEngine.playStation(this@MainActivity, prefs, st)
                }
            }
            stationButtons.add(st to b)
            listContainer.addView(b)
        }

        val scrollStations = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (270 * density).roundToInt()
            )
            addView(listContainer)
        }
        root.addView(scrollStations)

        fun refreshRadioUi() {
            val active = AlgerianRadioEngine.currentStation
            val playing = AlgerianRadioEngine.isPlaying || AlgerianRadioEngine.isBuffering
            tvStatus.text = AlgerianRadioEngine.statusText
            btnPlayPause.text = if (playing) "⏹ Arrêter la Radio" else "▶ Écouter ${(active ?: AlgerianRadioEngine.getLastStation(prefs)).name}"
            btnPlayPause.setBackgroundColor(if (playing) Color.parseColor("#EF4444") else accentColor)
            btnPlayPause.setTextColor(if (playing) Color.WHITE else Color.parseColor("#08101C"))
            stationButtons.forEach { (st, b) ->
                val isCurrent = active?.id == st.id && playing
                b.setBackgroundColor(if (isCurrent) accentColor else Color.parseColor("#162133"))
                b.setTextColor(if (isCurrent) Color.parseColor("#08101C") else Color.WHITE)
            }
        }

        btnPlayPause.setOnClickListener {
            if (AlgerianRadioEngine.isPlaying || AlgerianRadioEngine.isBuffering) {
                AlgerianRadioEngine.stop()
            } else {
                val targetSt = AlgerianRadioEngine.currentStation ?: AlgerianRadioEngine.getLastStation(prefs)
                AlgerianRadioEngine.playStation(this, prefs, targetSt)
            }
        }
        btnExternalApp.setOnClickListener {
            activeRadioDialog?.dismiss()
            launchDockSlot("dock_radio", RADIO_KEYWORDS, "Radio FM / Lecteur Média")
        }

        AlgerianRadioEngine.setStateListener {
            if (activeRadioDialog?.isShowing == true) {
                refreshRadioUi()
            }
        }

        val dialog = AlertDialog.Builder(this)
            .setView(root)
            .setNegativeButton("Fermer") { d, _ -> d.dismiss() }
            .create()
        dialog.setOnDismissListener {
            if (activeRadioDialog === dialog) activeRadioDialog = null
        }
        activeRadioDialog = dialog
        refreshRadioUi()
        dialog.show()

        if (initialStation != null) {
            AlgerianRadioEngine.playStation(this, prefs, initialStation)
        } else if (autoPlayIfIdle && !AlgerianRadioEngine.isPlaying && !AlgerianRadioEngine.isBuffering) {
            AlgerianRadioEngine.playStation(this, prefs, AlgerianRadioEngine.getLastStation(prefs))
        }
    }

    private fun showVoiceMatrixDialog(autoStartListening: Boolean = false) {
        if (!isPro) return
        activeVoiceDialog?.dismiss()
        voiceHandsFreeMode = false
        voiceDialogOpen = true

        val density = resources.displayMetrics.density
        val pad = (16 * density).roundToInt()
        val accentHex = currentAccentHex()
        val accentColor = Color.parseColor(accentHex)

        fun pillBg(fillColor: Int, strokeColor: Int = Color.TRANSPARENT, radiusDp: Float = 14f) =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusDp * density
                setColor(fillColor)
                if (strokeColor != Color.TRANSPARENT) {
                    setStroke((1f * density).roundToInt().coerceAtLeast(1), strokeColor)
                }
            }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (12 * density).roundToInt(), pad, (12 * density).roundToInt())
            background = pillBg(
                Color.parseColor("#EC071020"),
                Color.parseColor("#5538BDF8"),
                22f
            )
        }

        // --- En-tête : Nom + 2 langues (FR / AR) + TTS + Nom + Fermer ---
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val tvTitle = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            text = VoiceMatrixEngine.getMatrixName(prefs)
            setTextColor(Color.WHITE)
            textSize = 16.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val langSwitch = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = pillBg(Color.parseColor("#111C2E"), Color.parseColor("#3338BDF8"), 18f)
            setPadding((3 * density).roundToInt(), (3 * density).roundToInt(), (3 * density).roundToInt(), (3 * density).roundToInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = (6 * density).roundToInt() }
        }
        val langButtons = mutableListOf<Pair<String, TextView>>()
        VoiceMatrixEngine.LANG_OPTIONS.forEach { opt ->
            val tvLang = TextView(this).apply {
                text = opt.label
                textSize = 11f
                setTypeface(null, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding((10 * density).roundToInt(), (5 * density).roundToInt(), (10 * density).roundToInt(), (5 * density).roundToInt())
            }
            langButtons.add(opt.code to tvLang)
            langSwitch.addView(tvLang)
        }

        val btnTts = TextView(this).apply {
            val on = VoiceMatrixEngine.isSpeechEnabled(prefs)
            text = if (on) "🔊" else "🔇"
            textSize = 13f
            gravity = Gravity.CENTER
            background = pillBg(Color.parseColor("#162133"), Color.parseColor("#2A94A3B8"), 14f)
            layoutParams = LinearLayout.LayoutParams((34 * density).roundToInt(), (32 * density).roundToInt()).apply {
                rightMargin = (5 * density).roundToInt()
            }
        }
        val btnRename = TextView(this).apply {
            text = "⚙"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#38BDF8"))
            background = pillBg(Color.parseColor("#162133"), Color.parseColor("#2A38BDF8"), 14f)
            layoutParams = LinearLayout.LayoutParams((34 * density).roundToInt(), (32 * density).roundToInt()).apply {
                rightMargin = (5 * density).roundToInt()
            }
        }
        val btnClose = TextView(this).apply {
            text = "✕"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#CBD5E1"))
            background = pillBg(Color.parseColor("#162133"), Color.parseColor("#2A94A3B8"), 14f)
            layoutParams = LinearLayout.LayoutParams((34 * density).roundToInt(), (32 * density).roundToInt())
        }

        headerRow.addView(tvTitle)
        headerRow.addView(langSwitch)
        headerRow.addView(btnTts)
        headerRow.addView(btnRename)
        headerRow.addView(btnClose)
        root.addView(headerRow)

        // Panneau de renommage (caché par défaut)
        val namePanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = pillBg(Color.parseColor("#0B1424"), Color.parseColor("#3338BDF8"), 12f)
            setPadding((10 * density).roundToInt(), (8 * density).roundToInt(), (10 * density).roundToInt(), (8 * density).roundToInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (8 * density).roundToInt() }
        }
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val etCustomName = EditText(this).apply {
            hint = "Jarvis, AutoPro, Karim..."
            setText(VoiceMatrixEngine.getMatrixName(prefs))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 12f
        }
        val btnSaveName = Button(this).apply {
            text = "OK"
            textSize = 11f
            isAllCaps = false
            background = pillBg(accentColor, radiusDp = 10f)
            setTextColor(Color.parseColor("#08101C"))
        }
        val btnCoolrayShortcut = Button(this).apply {
            text = "🎙 Coolray Voice"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#38BDF8"))
            background = pillBg(Color.parseColor("#162133"), radiusDp = 10f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (34 * density).roundToInt()
            ).apply { topMargin = (6 * density).roundToInt() }
            setOnClickListener {
                activeVoiceDialog?.dismiss()
                launchCoolrayVoiceOrPicker(forcePicker = false)
            }
        }
        namePanel.addView(presetRow)
        namePanel.addView(etCustomName)
        namePanel.addView(btnSaveName)
        namePanel.addView(btnCoolrayShortcut)
        root.addView(namePanel)

        btnRename.setOnClickListener {
            namePanel.visibility = if (namePanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        // --- CERCLE / SPHÈRE ANIMÉE JARVIS AU CENTRE ---
        val orbContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, (6 * density).roundToInt(), 0, (4 * density).roundToInt())
        }
        val orbSize = (164 * density).roundToInt()
        val orbView = JarvisOrbView(this).apply {
            setAccentColor(accentColor)
            layoutParams = LinearLayout.LayoutParams(orbSize, orbSize)
        }
        val tvVoiceStatus = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 12f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding((8 * density).roundToInt(), (2 * density).roundToInt(), (8 * density).roundToInt(), (4 * density).roundToInt())
        }
        val tvTranscript = TextView(this).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = pillBg(Color.parseColor("#101E36"), Color.parseColor("#4438BDF8"), 14f)
            setPadding((14 * density).roundToInt(), (7 * density).roundToInt(), (14 * density).roundToInt(), (7 * density).roundToInt())
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (2 * density).roundToInt() }
        }
        orbContainer.addView(orbView)
        orbContainer.addView(tvVoiceStatus)
        orbContainer.addView(tvTranscript)
        root.addView(orbContainer)

        // --- Carte réponse vocale + actions exécutées ---
        val replyCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = pillBg(Color.parseColor("#0D243C"), Color.parseColor("#5538BDF8"), 14f)
            setPadding((12 * density).roundToInt(), (9 * density).roundToInt(), (12 * density).roundToInt(), (9 * density).roundToInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (6 * density).roundToInt()
                bottomMargin = (6 * density).roundToInt()
            }
        }
        val tvReply = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13.5f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val tvActionsPerformed = TextView(this).apply {
            setTextColor(Color.parseColor("#34D399"))
            textSize = 10.5f
            setPadding(0, (4 * density).roundToInt(), 0, 0)
        }
        val replyFooter = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (4 * density).roundToInt(), 0, 0)
        }
        val btnReplay = TextView(this).apply {
            text = "🔊 Réécouter"
            textSize = 11f
            setTextColor(accentColor)
            setPadding((6 * density).roundToInt(), (3 * density).roundToInt(), (10 * density).roundToInt(), (3 * density).roundToInt())
        }
        val actionLaunchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        replyFooter.addView(btnReplay)
        replyFooter.addView(actionLaunchRow)
        replyCard.addView(tvReply)
        replyCard.addView(tvActionsPerformed)
        replyCard.addView(replyFooter)
        root.addView(replyCard)

        // --- Ligne Mains-Libres + Saisie texte ---
        val controlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (4 * density).roundToInt(), 0, (4 * density).roundToInt())
        }
        val btnHandsFree = TextView(this).apply {
            textSize = 11f
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding((10 * density).roundToInt(), (7 * density).roundToInt(), (10 * density).roundToInt(), (7 * density).roundToInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (38 * density).roundToInt()
            ).apply { rightMargin = (6 * density).roundToInt() }
        }
        val etCommand = EditText(this).apply {
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            textSize = 12f
            isSingleLine = true
            background = pillBg(Color.parseColor("#0D1829"), Color.parseColor("#3338BDF8"), 12f)
            setPadding((12 * density).roundToInt(), (6 * density).roundToInt(), (12 * density).roundToInt(), (6 * density).roundToInt())
            layoutParams = LinearLayout.LayoutParams(0, (38 * density).roundToInt(), 1f).apply {
                rightMargin = (6 * density).roundToInt()
            }
        }
        val btnSend = TextView(this).apply {
            text = "➤"
            textSize = 14f
            gravity = Gravity.CENTER
            setTypeface(null, android.graphics.Typeface.BOLD)
            background = pillBg(accentColor, radiusDp = 12f)
            setTextColor(Color.parseColor("#06111E"))
            layoutParams = LinearLayout.LayoutParams((42 * density).roundToInt(), (38 * density).roundToInt())
        }
        controlRow.addView(btnHandsFree)
        controlRow.addView(etCommand)
        controlRow.addView(btnSend)
        root.addView(controlRow)

        // --- Tâches vocales ---
        val tasksContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(Color.parseColor("#091322"), Color.parseColor("#2A34D399"), 12f)
            setPadding((10 * density).roundToInt(), (6 * density).roundToInt(), (10 * density).roundToInt(), (6 * density).roundToInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (4 * density).roundToInt() }
        }
        var renderTasksRef: (() -> Unit)? = null
        renderTasksRef = {
            tasksContainer.removeAllViews()
            val tasks = VoiceMatrixEngine.loadTasks(prefs)
            if (tasks.isEmpty()) {
                tasksContainer.visibility = View.GONE
            } else {
                tasksContainer.visibility = View.VISIBLE
                val hdr = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                val isAr = VoiceMatrixEngine.isArabic(VoiceMatrixEngine.getVoiceLang(prefs))
                hdr.addView(TextView(this@MainActivity).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    text = if (isAr) "المهام الصوتية (${tasks.size})" else "Tâches vocales (${tasks.size})"
                    setTextColor(Color.parseColor("#34D399"))
                    textSize = 11f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                })
                hdr.addView(TextView(this@MainActivity).apply {
                    text = if (isAr) "مسح" else "Vider"
                    textSize = 10.5f
                    setTextColor(Color.parseColor("#FB7185"))
                    setPadding((8 * density).roundToInt(), (2 * density).roundToInt(), (4 * density).roundToInt(), (2 * density).roundToInt())
                    setOnClickListener {
                        VoiceMatrixEngine.saveTasks(prefs, emptyList())
                        renderTasksRef?.invoke()
                    }
                })
                tasksContainer.addView(hdr)
                tasks.forEach { t ->
                    tasksContainer.addView(CheckBox(this@MainActivity).apply {
                        text = t.title
                        isChecked = t.done
                        setTextColor(if (t.done) Color.parseColor("#64748B") else Color.WHITE)
                        textSize = 11.5f
                        setOnCheckedChangeListener { _, checked ->
                            val updated = VoiceMatrixEngine.loadTasks(prefs).map { item ->
                                if (item.id == t.id) item.copy(done = checked) else item
                            }
                            VoiceMatrixEngine.saveTasks(prefs, updated)
                            renderTasksRef?.invoke()
                        }
                    })
                }
            }
        }
        renderTasksRef?.invoke()
        root.addView(tasksContainer)

        // --- Raccourcis bilingues (Clim/Air, Véhicule 360°/Scènes, Média, Diagnostic) ---
        val tvChipsTitle = TextView(this).apply {
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 10.5f
            setPadding(0, (8 * density).roundToInt(), 0, (4 * density).roundToInt())
        }
        root.addView(tvChipsTitle)

        val chipsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(chipsContainer)

        fun buildChipRow(items: List<Pair<String, String>>): HorizontalScrollView {
            val hsv = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (5 * density).roundToInt() }
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            items.forEach { (label, cmd) ->
                row.addView(TextView(this).apply {
                    text = label
                    textSize = 11f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    background = pillBg(Color.parseColor("#132035"), Color.parseColor("#3338BDF8"), 16f)
                    setPadding((12 * density).roundToInt(), (7 * density).roundToInt(), (12 * density).roundToInt(), (7 * density).roundToInt())
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = (6 * density).roundToInt() }
                    setOnClickListener { voiceCommandDispatcher?.invoke(cmd) }
                })
            }
            hsv.addView(row)
            return hsv
        }

        fun refreshBilingualUi() {
            val activeLang = VoiceMatrixEngine.getVoiceLang(prefs)
            val isAr = VoiceMatrixEngine.isArabic(activeLang)
            val mName = VoiceMatrixEngine.getMatrixName(prefs)

            langButtons.forEach { (code, tv) ->
                val sel = code == activeLang
                tv.background = if (sel) pillBg(accentColor, radiusDp = 15f) else null
                tv.setTextColor(if (sel) Color.parseColor("#06111E") else Color.parseColor("#CBD5E1"))
            }

            if (!voiceIsListening) {
                tvVoiceStatus.text = if (isAr) {
                    "اضغط على الدائرة للتحدث (عربي · Darija · FR)"
                } else {
                    "Touchez le cercle pour parler (FR · عربي · Darija)"
                }
            }
            btnHandsFree.text = if (voiceHandsFreeMode) {
                if (isAr) "🎙 حر" else "🎙 Actif"
            } else {
                if (isAr) "🎙 قل $mName" else "🎙 Dis $mName"
            }
            btnHandsFree.background = pillBg(
                if (voiceHandsFreeMode) Color.parseColor("#10B981") else Color.parseColor("#132035"),
                if (voiceHandsFreeMode) Color.parseColor("#10B981") else Color.parseColor("#3334D399"),
                12f
            )
            btnHandsFree.setTextColor(if (voiceHandsFreeMode) Color.parseColor("#062118") else Color.parseColor("#34D399"))
            etCommand.hint = if (isAr) {
                "مثال: يضرب في رجلي · نقصي فونتيلاسيون · كاميرا 360..."
            } else {
                "Ex: Air sur les pieds · Fan min · Caméra 360 · Scan OBD2..."
            }
            btnReplay.text = if (isAr) "🔊 إعادة" else "🔊 Réécouter"
            tvChipsTitle.text = if (isAr) {
                "اختصارات متصلة بجميع خيارات السيارة :"
            } else {
                "Commandes rapides connectées à toutes les options :"
            }

            chipsContainer.removeAllViews()
            val rowClimate = if (isAr) listOf(
                "🦶 الهواء للقدمين" to "يضرب في رجلي",
                "👤 الهواء للوجه" to "ديريه يضرب في الوجه",
                "🌬 الزجاج الأمامي" to "يضرب في البارابريز",
                "🔉 مروحة أدنى" to "نقصي فونتيلاسيون مينيموم",
                "❄ مكيف 20°" to "المكيف 20 درجة",
                "⏻ إيقاف المكيف" to "طفي المكيف"
            ) else listOf(
                "🦶 Air pieds" to "Air vers les pieds",
                "👤 Air visage" to "Air vers le visage",
                "🌬 Pare-brise" to "Air vers le pare-brise",
                "🔉 Ventilo min" to "Ventilation minimum",
                "❄ Clim 20°C" to "Mets la clim à 20 degrés",
                "⏻ Stop Clim" to "Coupe la clim"
            )
            val rowVehicle = if (isAr) listOf(
                "📷 كاميرا 360°" to "افتح كاميرا 360",
                "💺 المقاعد" to "إعدادات المقاعد",
                "⛺ تخييم" to "وضع التخييم",
                "🛋 راحة" to "وضع الراحة",
                "◫ تقسيم الشاشة" to "تقسيم الشاشة",
                "⚡ الطاقة" to "شاشة الطاقة"
            ) else listOf(
                "📷 Caméra 360°" to "Ouvre caméra 360",
                "💺 Sièges" to "Réglages sièges",
                "⛺ Camping" to "Mode camping",
                "🛋 Repos" to "Mode repos",
                "◫ Écran scindé" to "Écran scindé",
                "⚡ Énergie" to "Énergie"
            )
            val rowMediaDiag = if (isAr) listOf(
                "🔧 فحص OBD2" to "فحص أعطال OBD2",
                "🛞 ضغط الإطارات" to "ضغط الإطارات TPMS",
                "📻 راديو جيل FM" to "شغل راديو جيل FM",
                "▶ يوتيوب" to "افتح يوتيوب",
                "🌙 وضع الليل" to "الوضع الليلي",
                "🎨 ثيمات 3D" to "ثيمات 3D"
            ) else listOf(
                "🔧 Scan OBD2" to "Scan défauts OBD2",
                "🛞 Pneus TPMS" to "Pression pneus TPMS",
                "📻 Radio Jil FM" to "Mets radio Jil FM",
                "▶ YouTube" to "Ouvre YouTube",
                "🌙 Mode Nuit" to "Mode nuit",
                "🎨 Thèmes 3D" to "Ouvre thèmes 3D"
            )
            chipsContainer.addView(buildChipRow(rowClimate))
            chipsContainer.addView(buildChipRow(rowVehicle))
            chipsContainer.addView(buildChipRow(rowMediaDiag))
            renderTasksRef?.invoke()
        }

        fun applyNewMatrixName(newName: String) {
            val clean = VoiceMatrixEngine.saveMatrixName(prefs, newName)
            tvTitle.text = clean
            if (::tvVoiceBadge.isInitialized) tvVoiceBadge.text = clean
            if (::tvHeroVoiceBadge.isInitialized) tvHeroVoiceBadge.text = clean
            etCustomName.setText(clean)
            namePanel.visibility = View.GONE
            refreshBilingualUi()
        }

        VoiceMatrixEngine.PRESET_NAMES.take(5).forEach { preset ->
            presetRow.addView(Button(this).apply {
                text = preset
                textSize = 10f
                isAllCaps = false
                setTextColor(Color.WHITE)
                background = pillBg(Color.parseColor("#162133"), radiusDp = 8f)
                layoutParams = LinearLayout.LayoutParams(0, (32 * density).roundToInt(), 1f).apply {
                    rightMargin = (4 * density).roundToInt()
                }
                setOnClickListener { applyNewMatrixName(preset) }
            })
        }
        btnSaveName.setOnClickListener { applyNewMatrixName(etCustomName.text.toString()) }

        langButtons.forEach { (code, tv) ->
            tv.setOnClickListener {
                VoiceMatrixEngine.saveVoiceLang(prefs, code)
                applyTtsLocale(code)
                refreshBilingualUi()
            }
        }
        btnTts.setOnClickListener {
            val next = !VoiceMatrixEngine.isSpeechEnabled(prefs)
            VoiceMatrixEngine.setSpeechEnabled(prefs, next)
            btnTts.text = if (next) "🔊" else "🔇"
            if (!next) {
                try { voiceTts?.stop() } catch (_: Exception) {}
                orbView.orbState = if (voiceIsListening) JarvisOrbView.OrbState.LISTENING else JarvisOrbView.OrbState.IDLE
            }
        }

        refreshBilingualUi()

        pendingVoiceCallCallback = { resolvedTarget ->
            if (voiceDialogOpen) {
                replyCard.visibility = View.VISIBLE
                actionLaunchRow.removeAllViews()
                val resText = launchDirectVoiceCall(resolvedTarget, allowPermPrompt = false, actionRow = actionLaunchRow) { msg ->
                    tvReply.text = msg
                }
                tvActionsPerformed.text = "✓ $resText"
            }
        }

        fun executeVoiceResult(result: VoiceMatrixResult) {
            replyCard.visibility = View.VISIBLE
            tvReply.text = result.speechReply
            val replyIsAr = VoiceMatrixEngine.containsArabicScript(result.speechReply)
            tvReply.gravity = if (replyIsAr) Gravity.END else Gravity.START
            btnReplay.setOnClickListener { speakVoiceReply(result.speechReply) }

            val ttsOn = VoiceMatrixEngine.isSpeechEnabled(prefs) && voiceTtsReady
            if (ttsOn) {
                orbView.orbState = JarvisOrbView.OrbState.SPEAKING
                speakVoiceReply(result.speechReply)
            } else {
                orbView.orbState = JarvisOrbView.OrbState.IDLE
            }

            actionLaunchRow.removeAllViews()
            val performed = mutableListOf<String>()

            result.actions.forEach { act ->
                when (act.type) {
                    "make_call" -> {
                        val target = (act.params["target"] ?: "").trim()
                        if (target.isNotEmpty()) {
                            performed.add(
                                launchDirectVoiceCall(
                                    target = target,
                                    allowPermPrompt = true,
                                    actionRow = actionLaunchRow,
                                    onReplyUpdate = { newMsg -> tvReply.text = newMsg }
                                )
                            )
                        }
                    }
                    "open_social" -> {
                        val appKey = (act.params["app"] ?: "").lowercase(Locale.US)
                        val query = (act.params["query"] ?: "").trim()
                        val info = VoiceMatrixEngine.SOCIAL_URLS[appKey]
                        val kwList = VoiceMatrixEngine.APP_KEYWORD_MAP[appKey] ?: listOf(appKey)
                        val installed = findBestInstalledApp(kwList)
                        val label = installed?.label ?: info?.first ?: appKey

                        if (appKey == "youtube" && query.isNotEmpty()) {
                            performed.add("YouTube: $query")
                            activeVoiceDialog?.dismiss()
                            openYoutubeWithQuery(query, installed)
                        } else if ((appKey == "waze" || appKey == "maps") && query.isNotEmpty()) {
                            val navUrl = if (appKey == "waze") {
                                "https://waze.com/ul?q=${Uri.encode(query)}&navigate=yes"
                            } else {
                                "geo:0,0?q=${Uri.encode(query)}"
                            }
                            performed.add("$label: $query")
                            activeVoiceDialog?.dismiss()
                            try {
                                val navIntent = Intent(Intent.ACTION_VIEW, Uri.parse(navUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                if (installed != null) navIntent.setPackage(installed.pkg)
                                startActivity(navIntent)
                            } catch (_: Exception) {
                                try {
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(navUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                } catch (_: Exception) {
                                    if (installed != null) startApp(installed)
                                }
                            }
                        } else {
                            performed.add(label)
                            if (installed != null) {
                                activeVoiceDialog?.dismiss()
                                startApp(installed)
                            } else if (info != null) {
                                actionLaunchRow.addView(Button(this).apply {
                                    text = "🌐 ${info.first}"
                                    textSize = 11f
                                    isAllCaps = false
                                    background = pillBg(Color.parseColor("#10B981"), radiusDp = 10f)
                                    setTextColor(Color.parseColor("#062118"))
                                    setOnClickListener {
                                        try {
                                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.second)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        } catch (_: Exception) {}
                                    }
                                })
                            }
                        }
                    }
                    "open_app_query" -> {
                        val q = (act.params["query"] ?: "").trim()
                        val installed = findBestInstalledApp(listOf(q))
                        if (installed != null) {
                            performed.add(installed.label)
                            activeVoiceDialog?.dismiss()
                            startApp(installed)
                        }
                    }
                    "create_task" -> {
                        val title = (act.params["title"] ?: "").trim()
                        if (title.isNotEmpty()) {
                            val list = VoiceMatrixEngine.loadTasks(prefs)
                            list.add(0, VoiceTaskItem("${System.currentTimeMillis()}", title, false))
                            VoiceMatrixEngine.saveTasks(prefs, list)
                            renderTasksRef?.invoke()
                            performed.add("✓ $title")
                        }
                    }
                    // --- Climatisation complète (VHAL + OEM + Dock) ---
                    "climate_set" -> {
                        val t = act.params["tempDriver"]?.toFloatOrNull()?.roundToInt()?.coerceIn(16, 30) ?: 21
                        val hwOk = setClimateTempAbsolute(t)
                        performed.add("Clim ${t}°C${if (hwOk) " (VHAL)" else ""}")
                    }
                    "climate_temp_delta" -> {
                        val delta = act.params["delta"]?.toIntOrNull() ?: 1
                        adjustClimateTemp(delta)
                        performed.add("Temp ${prefs.getInt("climate_temp", 22)}°C")
                    }
                    "climate_fan_set" -> {
                        val lvl = act.params["level"]?.toIntOrNull()?.coerceIn(1, 6) ?: 2
                        val hwOk = setClimateFanAbsolute(lvl)
                        performed.add("Fan $lvl/6${if (hwOk) " (VHAL)" else ""}")
                    }
                    "climate_fan_delta" -> {
                        val delta = act.params["delta"]?.toIntOrNull() ?: 1
                        adjustClimateFan(delta)
                        performed.add("Fan ${prefs.getInt("climate_fan", 2)}/6")
                    }
                    "climate_airflow" -> {
                        val dir = act.params["dir"] ?: "face"
                        val hwOk = setClimateAirflow(dir)
                        val label = when (dir) {
                            "feet" -> "Air → Pieds"
                            "face" -> "Air → Visage"
                            "face_feet" -> "Air → Visage+Pieds"
                            "windshield" -> "Air → Pare-brise"
                            else -> "Air → $dir"
                        }
                        performed.add("$label${if (hwOk) " (VHAL)" else ""}")
                    }
                    "climate_ac_set" -> {
                        val on = act.params["enabled"]?.toBooleanStrictOrNull() ?: true
                        val hwOk = setClimatePillState("climate_ac", btnAc, on)
                        performed.add("A/C ${if (on) "ON" else "OFF"}${if (hwOk) " (VHAL)" else ""}")
                    }
                    "climate_auto_set" -> {
                        val on = act.params["enabled"]?.toBooleanStrictOrNull() ?: true
                        val hwOk = setClimatePillState("climate_auto", btnAuto, on)
                        performed.add("AUTO ${if (on) "ON" else "OFF"}${if (hwOk) " (VHAL)" else ""}")
                    }
                    "climate_recy_set" -> {
                        val on = act.params["enabled"]?.toBooleanStrictOrNull() ?: true
                        val hwOk = setClimatePillState("climate_recy", btnRecy, on)
                        performed.add("Recy ${if (on) "ON" else "OFF"}${if (hwOk) " (VHAL)" else ""}")
                    }
                    "open_hvac_app" -> {
                        performed.add("Clim native")
                        val ok = (OemVehicleBridge.isEnabled(prefs) && OemVehicleBridge.openAcApp(this, prefs, oemAppEntries(), notifyMissing = false)) ||
                            flymeBridge.openHvacClimate()
                        if (!ok) openFlymeVehicleHubDialog()
                    }
                    // --- Sièges, Volant, Caméra 360°, Scènes, Multitâche ---
                    "open_seat_settings" -> {
                        performed.add("Sièges")
                        if (!flymeBridge.openSeatSettings()) {
                            Toast.makeText(this, "Réglages sièges non disponibles sur ce poste", Toast.LENGTH_SHORT).show()
                        }
                    }
                    "seat_heat_set" -> {
                        val lvl = act.params["level"]?.toIntOrNull() ?: 0
                        val ok = flymeBridge.hasVhalAccess && flymeBridge.setSeatTemperature(lvl)
                        performed.add(if (ok) "Siège $lvl (VHAL)" else "Siège (Mode Intent)")
                        if (!ok) flymeBridge.openSeatSettings()
                    }
                    "steering_heat_set" -> {
                        val lvl = act.params["level"]?.toIntOrNull() ?: 0
                        val ok = flymeBridge.hasVhalAccess && flymeBridge.setSteeringWheelHeat(lvl)
                        performed.add(if (ok) "Volant $lvl (VHAL)" else "Volant (Mode Intent)")
                    }
                    "open_camera_360" -> {
                        performed.add("Caméra 360°")
                        val opened = flymeBridge.openCamera360()
                        if (!opened) {
                            if (!SpeedSafetyGuard.blockIfMoving(this, latestObd.speedKmh, gpsSpeedKmh)) {
                                startActivity(Intent(this, CameraActivity::class.java))
                            }
                        }
                    }
                    "open_camera_app" -> {
                        performed.add("Caméra")
                        activeVoiceDialog?.dismiss()
                        if (!SpeedSafetyGuard.blockIfMoving(this, latestObd.speedKmh, gpsSpeedKmh)) {
                            startActivity(Intent(this, CameraActivity::class.java))
                        }
                    }
                    "scene_camping" -> {
                        performed.add("Mode Camping")
                        if (!flymeBridge.openSceneMode(SceneMode.CAMPING)) {
                            Toast.makeText(this, "Mode Camping non disponible sur ce poste", Toast.LENGTH_SHORT).show()
                        }
                    }
                    "scene_nap" -> {
                        performed.add("Mode Repos")
                        if (!flymeBridge.openSceneMode(SceneMode.NAP)) {
                            Toast.makeText(this, "Mode Repos non disponible sur ce poste", Toast.LENGTH_SHORT).show()
                        }
                    }
                    "drive_mode_set" -> {
                        val m = act.params["mode"] ?: "CONFORT"
                        setDriveModeAbsolute(m)
                        performed.add("Mode $m")
                    }
                    "open_energy" -> {
                        performed.add("Énergie")
                        if (!flymeBridge.openEnergyMonitor()) {
                            Toast.makeText(this, "Moniteur énergie non disponible sur ce poste", Toast.LENGTH_SHORT).show()
                        }
                    }
                    "split_screen" -> {
                        val pkg = act.params["pkg"] ?: "com.google.android.apps.maps"
                        performed.add("Écran scindé")
                        activeVoiceDialog?.dismiss()
                        if (!flymeBridge.launchSplitScreen(pkg)) {
                            Toast.makeText(this, "Écran scindé non disponible pour cette app", Toast.LENGTH_SHORT).show()
                        }
                    }
                    "open_tasks" -> {
                        performed.add("Tâches")
                        if (!flymeBridge.openTaskManager()) {
                            Toast.makeText(this, "Gestionnaire de tâches indisponible", Toast.LENGTH_SHORT).show()
                        }
                    }
                    "volume_adjust" -> {
                        val d = act.params["dir"] ?: "up"
                        adjustMediaVolume(d)
                        performed.add("Volume $d")
                    }
                    "open_display_settings" -> {
                        performed.add("Affichage")
                        openSystemSettings(Settings.ACTION_DISPLAY_SETTINGS)
                    }
                    "open_wifi" -> {
                        performed.add("Wi-Fi")
                        openSystemSettings(Settings.ACTION_WIFI_SETTINGS)
                    }
                    "open_bluetooth" -> {
                        performed.add("Bluetooth")
                        openSystemSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
                    }
                    "optimize_ram" -> {
                        performed.add("RAM optimisée")
                        optimizeRamAndRefresh()
                    }
                    "open_vehicle_settings" -> {
                        performed.add("Paramètres véhicule")
                        flymeBridge.openVehicleSettings()
                    }
                    "open_vehicle_hub" -> {
                        performed.add("Hub Véhicule")
                        activeVoiceDialog?.dismiss()
                        openFlymeVehicleHubDialog()
                    }
                    "open_oem_bridge" -> {
                        performed.add("Pont OEM")
                        activeVoiceDialog?.dismiss()
                        openOemBridgeConfig()
                    }
                    // --- Passerelles Smartphone ---
                    "open_carplay" -> {
                        performed.add("CarPlay")
                        activeVoiceDialog?.dismiss()
                        if (!flymeBridge.openSmartphoneLink(LinkType.CARPLAY)) {
                            launchDockSlot("dock_carplay", CARPLAY_KEYWORDS, "Apple CarPlay / ZLink")
                        }
                    }
                    "open_android_auto" -> {
                        performed.add("Android Auto")
                        activeVoiceDialog?.dismiss()
                        if (!flymeBridge.openSmartphoneLink(LinkType.ANDROID_AUTO)) {
                            launchDockSlot("dock_aa", AA_KEYWORDS, "Android Auto")
                        }
                    }
                    "open_hicar" -> {
                        performed.add("HiCar / CarLink")
                        if (!flymeBridge.openSmartphoneLink(LinkType.HICAR)) {
                            Toast.makeText(this, "HiCar / CarLink non installé", Toast.LENGTH_SHORT).show()
                        }
                    }
                    "open_flymelink" -> {
                        performed.add("FlymeLink")
                        if (!flymeBridge.openSmartphoneLink(LinkType.FLYMELINK)) {
                            Toast.makeText(this, "FlymeLink non installé", Toast.LENGTH_SHORT).show()
                        }
                    }
                    // --- Diagnostic & Launcher Pro ---
                    "obd_connect" -> {
                        performed.add("OBD2 Pro")
                        activeVoiceDialog?.dismiss()
                        handleObdClick()
                    }
                    "dtc_scan" -> {
                        performed.add("Scan DTC")
                        activeVoiceDialog?.dismiss()
                        triggerDtcScan()
                    }
                    "tpms_open" -> {
                        performed.add("TPMS Pneus")
                        activeVoiceDialog?.dismiss()
                        showTpmsDialog()
                    }
                    "theme_dialog" -> {
                        performed.add("Thèmes 3D")
                        activeVoiceDialog?.dismiss()
                        showThemeAndTabletDialog()
                    }
                    "day_night_set" -> {
                        val modeStr = act.params["mode"] ?: "auto"
                        dayNightMode = when (modeStr) {
                            "night" -> DayNightMode.NIGHT
                            "day" -> DayNightMode.DAY
                            else -> DayNightMode.AUTO
                        }
                        prefs.edit().putString("day_night_mode", dayNightMode.id).apply()
                        applyCarTheme(activeTheme)
                        performed.add("Mode ${dayNightMode.shortLabel}")
                    }
                    "open_radio" -> {
                        val stId = (act.params["station"] ?: "").trim()
                        val station = AlgerianRadioEngine.STATIONS.find { it.id == stId }
                            ?: AlgerianRadioEngine.getLastStation(prefs)
                        performed.add("Radio DZ: ${station.name}")
                        activeVoiceDialog?.dismiss()
                        showAlgerianRadioDialog(autoPlayIfIdle = true, initialStation = station)
                    }
                    "stop_radio" -> {
                        performed.add("Radio arrêtée")
                        AlgerianRadioEngine.stop()
                    }
                    "open_ambient" -> {
                        performed.add("Lumière d'ambiance")
                        activeVoiceDialog?.dismiss()
                        openAmbientLightingDialog()
                    }
                    "toggle_ambient" -> {
                        performed.add("Ambiance basculée")
                        toggleAmbientLighting()
                    }
                    "open_equalizer" -> {
                        performed.add("Égaliseur Sono")
                        activeVoiceDialog?.dismiss()
                        openAudioEqualizerDialog()
                    }
                    "open_algeria_maps" -> {
                        performed.add("Maps Algérie")
                        activeVoiceDialog?.dismiss()
                        openAlgeriaMapsDialog()
                    }
                    "open_drawer" -> {
                        performed.add("Applications")
                        activeVoiceDialog?.dismiss()
                        openDrawer()
                    }
                    "open_coolray_voice" -> {
                        performed.add("Coolray Voice")
                        activeVoiceDialog?.dismiss()
                        launchCoolrayVoiceOrPicker(forcePicker = false)
                    }
                    "open_lspi" -> {
                        performed.add("Surveillance LSPI")
                        activeVoiceDialog?.dismiss()
                        openLspiOverlay()
                    }
                    "open_sensors" -> {
                        performed.add("Voyants & Capteurs")
                        activeVoiceDialog?.dismiss()
                        showAllSensorsDialog()
                    }
                    "open_settings" -> {
                        performed.add("Paramètres")
                        activeVoiceDialog?.dismiss()
                        openSystemSettings(Settings.ACTION_SETTINGS)
                    }
                    "switch_tab" -> {
                        val tab = (act.params["tab"] ?: "").lowercase(Locale.US)
                        when (tab) {
                            "diagnostic" -> {
                                performed.add("OBD2 / Diagnostic")
                                activeVoiceDialog?.dismiss()
                                handleObdClick()
                            }
                            "apps" -> {
                                performed.add("Applications")
                                activeVoiceDialog?.dismiss()
                                openDrawer()
                            }
                            "aa_cp_deployer" -> {
                                performed.add("CarPlay / Android Auto")
                                activeVoiceDialog?.dismiss()
                                launchDockSlot("dock_carplay", CARPLAY_KEYWORDS, "Apple CarPlay / ZLink")
                            }
                            else -> performed.add("Cockpit: $tab")
                        }
                    }
                    else -> performed.add(act.type)
                }
            }

            tvActionsPerformed.text = if (performed.isNotEmpty()) {
                "✓ ${performed.joinToString(" · ")}"
            } else {
                if (result.usedRemoteAi) "IA AutoPro Cloud" else "Local FR / AR"
            }
        }

        voiceRmsSetter = { rms -> orbView.setAudioRmsDb(rms) }
        voiceOrbStateSetter = { state -> orbView.orbState = state }
        voiceTranscriptSetter = { txt ->
            tvTranscript.visibility = View.VISIBLE
            tvTranscript.text = "« $txt »"
        }
        voiceStatusSetter = { st -> tvVoiceStatus.text = st }
        voiceListeningUiUpdater = { listening ->
            orbView.orbState = if (listening) JarvisOrbView.OrbState.LISTENING else JarvisOrbView.OrbState.IDLE
            if (!listening) {
                val isAr = VoiceMatrixEngine.isArabic(VoiceMatrixEngine.getVoiceLang(prefs))
                tvVoiceStatus.text = if (isAr) {
                    "اضغط على الدائرة للتحدث (عربي · Darija · FR)"
                } else {
                    "Touchez le cercle pour parler (FR · عربي · Darija)"
                }
            }
        }
        voiceCommandDispatcher = { rawText ->
            val clean = rawText.trim()
            if (clean.isNotEmpty()) {
                val activeLang = VoiceMatrixEngine.getVoiceLang(prefs)
                val isAr = VoiceMatrixEngine.isArabic(activeLang)
                val matrixName = VoiceMatrixEngine.getMatrixName(prefs)
                tvVoiceStatus.text = if (isAr) "جاري تحليل الأمر..." else "Analyse par $matrixName..."
                orbView.orbState = JarvisOrbView.OrbState.THINKING
                etCommand.setText("")
                val vehLabel = activeTheme.title
                thread(start = true) {
                    val result = VoiceMatrixEngine.processCommandBlocking(clean, matrixName, activeLang, vehLabel)
                    runOnUiThread {
                        if (voiceDialogOpen) {
                            tvVoiceStatus.text = if (isAr) "تم التنفيذ" else "Commande traitée"
                            executeVoiceResult(result)
                        }
                    }
                }
            }
        }

        orbView.setOnClickListener {
            if (voiceIsListening) {
                stopVoiceListening(dispatchPartial = true)
            } else {
                startVoiceListening()
            }
        }
        orbView.setOnLongClickListener {
            startVoiceListening(forceSystemPopup = true)
            true
        }
        btnSend.setOnClickListener {
            voiceCommandDispatcher?.invoke(etCommand.text.toString())
        }
        btnHandsFree.setOnClickListener {
            voiceHandsFreeMode = !voiceHandsFreeMode
            refreshBilingualUi()
            if (voiceHandsFreeMode) {
                startVoiceListening()
            } else {
                stopVoiceListening()
            }
        }

        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(root)
        }
        val dialog = AlertDialog.Builder(this)
            .setView(scroll)
            .create()

        btnClose.setOnClickListener { dialog.dismiss() }

        dialog.setOnDismissListener {
            voiceDialogOpen = false
            voiceHandsFreeMode = false
            stopVoiceListening()
            voiceRmsSetter = null
            voiceOrbStateSetter = null
            voiceTranscriptSetter = null
            voiceListeningUiUpdater = null
            voiceStatusSetter = null
            voiceCommandDispatcher = null
            pendingVoiceCallCallback = null
            if (activeVoiceDialog === dialog) activeVoiceDialog = null
        }

        activeVoiceDialog = dialog
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val dm = resources.displayMetrics
            val targetW = (dm.widthPixels * 0.90f).roundToInt().coerceAtMost((640 * density).roundToInt())
            setLayout(targetW, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        if (autoStartListening) {
            uiHandler.postDelayed({
                if (voiceDialogOpen) startVoiceListening()
            }, 220L)
        }
    }
}
