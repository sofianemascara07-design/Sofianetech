package dz.autoprodz.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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

    // Views — Cockpit Header
    private lateinit var appDrawer: LinearLayout
    private lateinit var clock: TextView
    private lateinit var dateView: TextView
    private lateinit var tvWifiStatus: TextView
    private lateinit var ivWifi: ImageView
    private lateinit var tvBtStatus: TextView
    private lateinit var ivBt: ImageView
    private lateinit var btnObd: LinearLayout
    private lateinit var ivObd: ImageView
    private lateinit var tvObdStatus: TextView
    private lateinit var tvTripKm: TextView
    private lateinit var tvTotalKm: TextView

    // Left Column
    private lateinit var tvSpeedValue: TextView
    private lateinit var tvRpmValue: TextView
    private lateinit var tvRangeValue: TextView
    private lateinit var tvSysSensorsLine: TextView
    private lateinit var fuelFill: View

    // Right Column
    private lateinit var dotCoolant: View
    private lateinit var tvCoolantVal: TextView
    private lateinit var dotOil: View
    private lateinit var tvOilVal: TextView
    private lateinit var dotLoad: View
    private lateinit var tvLoadVal: TextView
    private lateinit var dotIntake: View
    private lateinit var tvIntakeVal: TextView
    private lateinit var tvMaintValue: TextView
    private lateinit var tvBatteryValue: TextView

    // Gear & Action Tiles
    private lateinit var gearViews: List<Pair<String, TextView>>
    private lateinit var btnCapteurs: LinearLayout
    private lateinit var btnScanDtc: LinearLayout
    private lateinit var btnGpsTile: LinearLayout

    // Climate Controls
    private lateinit var dockClimateTemp: TextView
    private lateinit var fanBars: List<View>
    private lateinit var btnAc: TextView
    private lateinit var btnAuto: TextView
    private lateinit var btnRecy: TextView

    // Dock App Slots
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

    // Hardware & ECU state
    private lateinit var obdClient: Obd2BluetoothClient
    private var latestObd = ObdTelemetry()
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
        }

        @Deprecated("API 29 compatibility")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        obdClient = Obd2BluetoothClient { telemetry ->
            runOnUiThread {
                applyObdTelemetry(telemetry)
            }
        }
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager

        bindViews()
        setupListeners()
        restoreState()

        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) {
                if (appDrawer.visibility == View.VISIBLE) {
                    closeDrawer()
                }
            }
        }
    }

    private fun bindViews() {
        appDrawer = findViewById(R.id.app_drawer)
        clock = findViewById(R.id.clock)
        dateView = findViewById(R.id.date)
        tvWifiStatus = findViewById(R.id.tv_wifi_status)
        ivWifi = findViewById(R.id.iv_wifi)
        tvBtStatus = findViewById(R.id.tv_bt_status)
        ivBt = findViewById(R.id.iv_bt)
        btnObd = findViewById(R.id.btn_obd)
        ivObd = findViewById(R.id.iv_obd)
        tvObdStatus = findViewById(R.id.tv_obd_status)
        tvTripKm = findViewById(R.id.tv_trip_km)
        tvTotalKm = findViewById(R.id.tv_total_km)

        tvSpeedValue = findViewById(R.id.tv_speed_value)
        tvRpmValue = findViewById(R.id.tv_rpm_value)
        tvRangeValue = findViewById(R.id.tv_range_value)
        tvSysSensorsLine = findViewById(R.id.tv_sys_sensors_line)
        fuelFill = findViewById(R.id.fuel_fill)

        dotCoolant = findViewById(R.id.dot_coolant)
        tvCoolantVal = findViewById(R.id.tv_coolant_val)
        dotOil = findViewById(R.id.dot_oil)
        tvOilVal = findViewById(R.id.tv_oil_val)
        dotLoad = findViewById(R.id.dot_load)
        tvLoadVal = findViewById(R.id.tv_load_val)
        dotIntake = findViewById(R.id.dot_intake)
        tvIntakeVal = findViewById(R.id.tv_intake_val)
        tvMaintValue = findViewById(R.id.tv_maint_value)
        tvBatteryValue = findViewById(R.id.tv_battery_value)

        gearViews = listOf(
            "P" to findViewById(R.id.gear_p),
            "R" to findViewById(R.id.gear_r),
            "N" to findViewById(R.id.gear_n),
            "D" to findViewById(R.id.gear_d)
        )

        btnCapteurs = findViewById(R.id.btn_toggle_steering)
        btnScanDtc = findViewById(R.id.btn_toggle_washer)
        btnGpsTile = findViewById(R.id.btn_toggle_defrost)

        dockClimateTemp = findViewById(R.id.dock_climate_temp)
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
        findViewById<LinearLayout>(R.id.btn_wifi).setOnClickListener {
            openSystemSettings(Settings.ACTION_WIFI_SETTINGS)
        }
        findViewById<LinearLayout>(R.id.btn_bt).setOnClickListener {
            openSystemSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
        }
        btnObd.setOnClickListener { handleObdClick() }
        findViewById<LinearLayout>(R.id.card_health).setOnClickListener {
            if (latestObd.connected) showAllSensorsDialog() else handleObdClick()
        }
        findViewById<LinearLayout>(R.id.card_battery).setOnClickListener {
            if (latestObd.connected) showAllSensorsDialog() else handleObdClick()
        }
        findViewById<ImageButton>(R.id.btn_top_settings).setOnClickListener {
            openSystemSettings(Settings.ACTION_SETTINGS)
        }

        findViewById<LinearLayout>(R.id.card_speed).setOnClickListener {
            requestGpsIfNeeded()
        }
        findViewById<LinearLayout>(R.id.card_range).setOnClickListener {
            showAllSensorsDialog()
        }

        gearViews.forEach { (gear, view) ->
            view.setOnClickListener { selectGear(gear) }
        }

        btnCapteurs.setOnClickListener { showAllSensorsDialog() }
        btnScanDtc.setOnClickListener { triggerDtcScan() }
        btnGpsTile.setOnClickListener { requestGpsIfNeeded() }
        btnGpsTile.setOnLongClickListener {
            tripMeters = 0f
            updateTripCounters()
            Toast.makeText(this, "Compteur trajet remis à 0", Toast.LENGTH_SHORT).show()
            true
        }

        dockClimateTemp.setOnClickListener {
            val current = prefs.getInt("climate_temp", 22)
            val next = if (current >= 28) 18 else current + 1
            prefs.edit().putInt("climate_temp", next).apply()
            dockClimateTemp.text = "${next}°"
        }

        findViewById<LinearLayout>(R.id.btn_fan_bars).setOnClickListener {
            val level = prefs.getInt("climate_fan", 2)
            val next = if (level >= 6) 1 else level + 1
            prefs.edit().putInt("climate_fan", next).apply()
            renderFanBars(next)
        }

        btnAc.setOnClickListener { toggleClimatePill("climate_ac", btnAc) }
        btnAuto.setOnClickListener { toggleClimatePill("climate_auto", btnAuto) }
        btnRecy.setOnClickListener { toggleClimatePill("climate_recy", btnRecy) }

        findViewById<FrameLayout>(R.id.dock_slot_1).apply {
            setOnClickListener { launchDockSlot("dock_slot_1", SLOT1_KEYWORDS, "Bouton Rapide 1") }
            setOnLongClickListener {
                showAppPicker("dock_slot_1", "Choisir l'app pour Bouton 1")
                true
            }
        }

        findViewById<FrameLayout>(R.id.dock_slot_2).apply {
            setOnClickListener { launchDockSlot("dock_slot_2", SLOT2_KEYWORDS, "Bouton Rapide 2") }
            setOnLongClickListener {
                showAppPicker("dock_slot_2", "Choisir l'app pour Bouton 2")
                true
            }
        }

        findViewById<LinearLayout>(R.id.dock_carplay).apply {
            setOnClickListener { launchDockSlot("dock_carplay", CARPLAY_KEYWORDS, "Apple CarPlay / ZLink") }
            setOnLongClickListener {
                showAppPicker("dock_carplay", "Associer Apple CarPlay / ZLink")
                true
            }
        }

        findViewById<LinearLayout>(R.id.dock_android_auto).apply {
            setOnClickListener { launchDockSlot("dock_aa", AA_KEYWORDS, "Android Auto") }
            setOnLongClickListener {
                showAppPicker("dock_aa", "Associer Android Auto")
                true
            }
        }

        findViewById<FrameLayout>(R.id.dock_radio).apply {
            setOnClickListener { launchDockSlot("dock_radio", RADIO_KEYWORDS, "Radio / Médias") }
            setOnLongClickListener {
                showAppPicker("dock_radio", "Associer Radio / Lecteur Média")
                true
            }
        }

        findViewById<FrameLayout>(R.id.dock_all_apps).setOnClickListener { openDrawer() }
        findViewById<Button>(R.id.btn_drawer_close).setOnClickListener { closeDrawer() }
        findViewById<Button>(R.id.btn_drawer_settings).setOnClickListener {
            openSystemSettings(Settings.ACTION_SETTINGS)
        }
        findViewById<Button>(R.id.btn_drawer_refresh).setOnClickListener { loadApps() }
    }

    private fun restoreState() {
        selectGear(prefs.getString("gear", "P") ?: "P")
        dockClimateTemp.text = "${prefs.getInt("climate_temp", 22)}°"
        renderFanBars(prefs.getInt("climate_fan", 2))
        renderClimatePill(btnAc, prefs.getBoolean("climate_ac", true))
        renderClimatePill(btnAuto, prefs.getBoolean("climate_auto", false))
        renderClimatePill(btnRecy, prefs.getBoolean("climate_recy", false))
    }

    override fun onResume() {
        super.onResume()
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
        updateTripCounters()
        loadApps()
        startGpsIfPermitted()
        registerSystemSensors()
        tryAutoConnectSavedObd()
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(timeReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(packageReceiver) } catch (_: Exception) {}
        try { locationManager?.removeUpdates(gpsListener) } catch (_: Exception) {}
        try { sensorManager?.unregisterListener(this) } catch (_: Exception) {}
    }

    override fun onDestroy() {
        super.onDestroy()
        obdClient.disconnect()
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
                computeCompassHeading()
                refreshSystemSensorLine()
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                magVals = ev.values.clone()
                computeCompassHeading()
            }
            Sensor.TYPE_LIGHT -> {
                lightLux = ev.values[0].roundToInt()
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
    }

    // --- CONNEXION & TÉLÉMÉTRIE CALCULATEUR OBD2 ---

    private fun hasBluetoothConnectPermission(): Boolean {
        return Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }

    private fun tryAutoConnectSavedObd() {
        if (obdClient.isConnected()) return
        val mac = prefs.getString("obd_mac", null) ?: return
        val name = prefs.getString("obd_name", "OBD2") ?: "OBD2"
        if (hasBluetoothConnectPermission()) {
            val btOn = try {
                @Suppress("DEPRECATION")
                BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
            } catch (_: Exception) {
                false
            }
            if (btOn) {
                obdClient.connect(mac, name)
            }
        }
    }

    private fun handleObdClick() {
        if (Build.VERSION.SDK_INT >= 31 && !hasBluetoothConnectPermission()) {
            requestPermissions(
                arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN),
                102
            )
            return
        }

        if (obdClient.isConnected()) {
            AlertDialog.Builder(this)
                .setTitle("Calculateur ECU · ${latestObd.deviceName}")
                .setItems(
                    arrayOf(
                        "Voir tous les capteurs en direct",
                        "Scanner les codes défauts (Mode 03)",
                        "Changer d'adaptateur OBD2",
                        "Déconnecter ELM327"
                    )
                ) { _, which ->
                    when (which) {
                        0 -> showAllSensorsDialog()
                        1 -> triggerDtcScan()
                        2 -> showObdDevicePicker()
                        3 -> {
                            prefs.edit().remove("obd_mac").remove("obd_name").apply()
                            obdClient.disconnect()
                        }
                    }
                }
                .show()
            return
        }

        showObdDevicePicker()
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
            n.contains("obd") || n.contains("elm") || n.contains("vgate") || n.contains("viecar") || n.contains("autopro")
        }
        val labels = sorted.map { "${it.name ?: "Appareil BT"} (${it.address})" }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("Choisir votre Calculateur / ELM327")
            .setItems(labels) { _, idx ->
                val chosen = sorted[idx]
                val name = chosen.name ?: "ELM327"
                prefs.edit()
                    .putString("obd_mac", chosen.address)
                    .putString("obd_name", name)
                    .apply()
                obdClient.connect(chosen.address, name)
            }
            .setNegativeButton("Paramètres BT") { _, _ ->
                openSystemSettings(Settings.ACTION_BLUETOOTH_SETTINGS)
            }
            .show()
    }

    private fun applyObdTelemetry(t: ObdTelemetry) {
        latestObd = t

        if (t.connected) {
            btnObd.setBackgroundResource(R.drawable.glass_card_active)
            ivObd.setColorFilter(Color.parseColor("#22D3EE"))
            tvObdStatus.setTextColor(Color.parseColor("#22D3EE"))
            tvObdStatus.text = t.protocol.ifBlank { getString(R.string.obd_connected) }
        } else if (t.connecting) {
            btnObd.setBackgroundResource(R.drawable.glass_pill)
            ivObd.setColorFilter(Color.parseColor("#F59E0B"))
            tvObdStatus.setTextColor(Color.parseColor("#F59E0B"))
            tvObdStatus.text = getString(R.string.obd_connecting)
        } else {
            btnObd.setBackgroundResource(R.drawable.glass_pill)
            ivObd.setColorFilter(Color.parseColor("#94A3B8"))
            tvObdStatus.setTextColor(Color.parseColor("#94A3B8"))
            tvObdStatus.text = t.statusText.ifBlank { getString(R.string.obd_disconnected) }
        }

        refreshSpeedAndRpm()

        // Carburant (012F)
        val fuelPct = t.fuelLevelPct
        if (fuelPct != null) {
            tvRangeValue.text = "Carburant : $fuelPct %"
            updateFuelBar(fuelPct)
        } else {
            tvRangeValue.text = "Carburant : — %"
            updateFuelBar(0)
        }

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
            tvCoolantVal.setTextColor(Color.parseColor("#64748B"))
        }

        // Huile (015C)
        val oil = t.oilTempC
        if (oil != null) {
            tvOilVal.text = "$oil °C"
            dotOil.setBackgroundResource(if (oil > 125) R.drawable.status_dot_err else R.drawable.status_dot_ok)
            tvOilVal.setTextColor(if (oil > 125) Color.parseColor("#EF4444") else Color.parseColor("#10B981"))
        } else {
            dotOil.setBackgroundResource(R.drawable.status_dot)
            tvOilVal.text = if (t.connected) "N/D ECU" else getString(R.string.no_data)
            tvOilVal.setTextColor(Color.parseColor("#64748B"))
        }

        // Charge Moteur ECU (0104)
        val load = t.engineLoadPct
        if (load != null) {
            tvLoadVal.text = "$load %"
            dotLoad.setBackgroundResource(if (load > 85) R.drawable.status_dot_warn else R.drawable.status_dot_ok)
            tvLoadVal.setTextColor(Color.parseColor("#E2E8F0"))
        } else {
            dotLoad.setBackgroundResource(R.drawable.status_dot)
            tvLoadVal.text = getString(R.string.no_data)
            tvLoadVal.setTextColor(Color.parseColor("#64748B"))
        }

        // Air Admission (010F)
        val iat = t.intakeTempC
        if (iat != null) {
            tvIntakeVal.text = "$iat °C"
            dotIntake.setBackgroundResource(R.drawable.status_dot_ok)
            tvIntakeVal.setTextColor(Color.parseColor("#E2E8F0"))
        } else {
            dotIntake.setBackgroundResource(R.drawable.status_dot)
            tvIntakeVal.text = getString(R.string.no_data)
            tvIntakeVal.setTextColor(Color.parseColor("#64748B"))
        }

        // Défauts Calculateur / MIL (0101)
        if (t.connected && t.dtcCount != null) {
            val cnt = t.dtcCount
            if (cnt > 0 || t.milOn) {
                tvMaintValue.text = "$cnt défaut(s) · MIL ON"
                tvMaintValue.setTextColor(Color.parseColor("#EF4444"))
            } else {
                tvMaintValue.text = "0 défaut · Sain"
                tvMaintValue.setTextColor(Color.parseColor("#10B981"))
            }
        } else {
            tvMaintValue.text = "—"
            tvMaintValue.setTextColor(Color.WHITE)
        }

        // Batterie 12V ECU (ATRV / 0142) vs Système
        updateBatteryInfo()

        // Température extérieure réelle (0146)
        t.ambientTempC?.let { amb ->
            dockClimateTemp.text = "${amb}°"
        }

        // Si un scan DTC Mode 03 vient de finir
        if (pendingDtcPopup && t.connected && t.dtcCodes.isNotEmpty()) {
            pendingDtcPopup = false
            showDtcResultDialog(t.dtcCodes)
        } else if (pendingDtcPopup && t.connected && t.dtcCount == 0) {
            pendingDtcPopup = false
            showDtcResultDialog(emptyList())
        }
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
        val spd = if (latestObd.connected && latestObd.speedKmh != null) {
            latestObd.speedKmh
        } else {
            gpsSpeedKmh
        }
        tvSpeedValue.text = spd?.toString() ?: "—"

        val rpm = latestObd.rpm
        val rpmText = if (rpm != null) "$rpm tr/min" else "RPM : —"
        val srcText = when {
            latestObd.connected -> "ECU OBD2"
            gpsSpeedKmh != null -> "GPS Actif"
            else -> "Toucher pour GPS"
        }
        tvRpmValue.text = "$rpmText  ·  $srcText"
    }

    private fun triggerDtcScan() {
        if (!obdClient.isConnected()) {
            handleObdClick()
            return
        }
        pendingDtcPopup = true
        obdClient.requestDtcScan()
        Toast.makeText(this, "Lecture défauts calculateur (Mode 03)...", Toast.LENGTH_SHORT).show()
    }

    private fun showDtcResultDialog(codes: List<String>) {
        val msg = if (codes.isEmpty()) {
            "Aucun code défaut (DTC) détecté dans le calculateur moteur.\n\nTémoin MIL : ${if (latestObd.milOn) "ALLUMÉ" else "ÉTEINT"}"
        } else {
            "Codes défauts trouvés (${codes.size}) :\n\n" + codes.joinToString("\n") { "• $it" }
        }
        val b = AlertDialog.Builder(this)
            .setTitle("Diagnostic Calculateur OBD2")
            .setMessage(msg)
            .setPositiveButton("Fermer", null)
        if (codes.isNotEmpty() || latestObd.milOn) {
            b.setNeutralButton("Effacer défauts (Mode 04)") { _, _ ->
                obdClient.requestClearDtcs()
                Toast.makeText(this, "Effacement Mode 04 envoyé au calculateur", Toast.LENGTH_SHORT).show()
            }
        }
        b.show()
    }

    private fun showAllSensorsDialog() {
        val t = latestObd
        val lines = mutableListOf<String>()
        lines.add("=== CALCULATEUR MOTEUR (OBD2) ===")
        lines.add("Connexion : ${if (t.connected) "${t.deviceName} (${t.protocol})" else "Non connecté (toucher Calculateur ECU)"}")
        lines.add("Vitesse ECU : ${t.speedKmh?.let { "$it km/h" } ?: "—"}")
        lines.add("Régime moteur : ${t.rpm?.let { "$it tr/min" } ?: "—"}")
        lines.add("Batterie 12V ECU : ${t.batteryVoltageV?.let { String.format(Locale.US, "%.2f V", it) } ?: "—"}")
        lines.add("Température LDR : ${t.coolantTempC?.let { "$it °C" } ?: "—"}")
        lines.add("Température Huile : ${t.oilTempC?.let { "$it °C" } ?: "—"}")
        lines.add("Air Admission : ${t.intakeTempC?.let { "$it °C" } ?: "—"}")
        lines.add("Charge Moteur : ${t.engineLoadPct?.let { "$it %" } ?: "—"}")
        lines.add("Papillon Gaz : ${t.throttlePct?.let { "$it %" } ?: "—"}")
        lines.add("Niveau Carburant : ${t.fuelLevelPct?.let { "$it %" } ?: "—"}")
        lines.add("Temp. Extérieure ECU : ${t.ambientTempC?.let { "$it °C" } ?: "—"}")
        lines.add("Défauts DTC : ${t.dtcCount?.toString() ?: "—"} (MIL ${if (t.milOn) "ON" else "OFF"})")
        lines.add("")
        lines.add("=== CAPTEURS SYSTÈME ANDROID ===")
        lines.add("Vitesse GPS : ${gpsSpeedKmh?.let { "$it km/h" } ?: "Autoriser GPS"}")
        lines.add("Altitude GPS : ${gpsAltitudeM?.let { "$it m" } ?: "—"}")
        lines.add("Force G (Accél.) : ${String.format(Locale.US, "%.2f G", gForce)}")
        lines.add("Boussole / Cap : ${headingDeg?.let { "$it°" } ?: "—"}")
        lines.add("Luminosité : ${lightLux?.let { "$it lux" } ?: "—"}")
        lines.add("Pression Baro : ${pressureHpa?.let { "$it hPa" } ?: "Non équipé"}")
        lines.add("Batterie Appareil : ${deviceBatteryPct?.let { "$it%" } ?: "—"} · ${deviceBatteryVolt?.let { String.format(Locale.US, "%.2f V", it) } ?: "—"} (${deviceBatteryTempC?.let { String.format(Locale.US, "%.1f °C", it) } ?: "—"})")

        AlertDialog.Builder(this)
            .setTitle("Capteurs Système & Calculateur")
            .setMessage(lines.joinToString("\n"))
            .setPositiveButton("OK", null)
            .setNeutralButton(if (t.connected) "Scan DTC" else "Connecter OBD2") { _, _ ->
                if (t.connected) triggerDtcScan() else handleObdClick()
            }
            .show()
    }

    // --- HORLOGE, CONNECTIVITÉ, BATTERIE, GPS ---

    private fun updateClock() {
        val now = Date()
        clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        dateView.text = SimpleDateFormat("EEEE d MMMM", Locale.FRENCH).format(now)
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

        if (wifiOn) {
            tvWifiStatus.text = getString(R.string.status_connected)
            tvWifiStatus.setTextColor(Color.parseColor("#22D3EE"))
            ivWifi.setColorFilter(Color.parseColor("#22D3EE"))
        } else {
            tvWifiStatus.text = getString(R.string.status_offline)
            tvWifiStatus.setTextColor(Color.parseColor("#94A3B8"))
            ivWifi.setColorFilter(Color.parseColor("#94A3B8"))
        }

        val btOn = try {
            @Suppress("DEPRECATION")
            BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }

        if (btOn) {
            tvBtStatus.text = getString(R.string.status_connected)
            tvBtStatus.setTextColor(Color.parseColor("#22D3EE"))
            ivBt.setColorFilter(Color.parseColor("#22D3EE"))
        } else {
            tvBtStatus.text = getString(R.string.status_disconnected)
            tvBtStatus.setTextColor(Color.parseColor("#94A3B8"))
            ivBt.setColorFilter(Color.parseColor("#94A3B8"))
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
                    else -> Color.parseColor("#22D3EE")
                }
            )
        } else {
            val pctStr = deviceBatteryPct?.let { "$it%" } ?: "—"
            val vStr = deviceBatteryVolt?.let { String.format(Locale.US, "%.1f V", it) } ?: "— V"
            tvBatteryValue.text = "$pctStr · $vStr"
            tvBatteryValue.setTextColor(Color.WHITE)
        }
    }

    private fun updateTripCounters() {
        val tripKm = tripMeters / 1000f
        val totalKm = prefs.getFloat("total_km", 0f)
        tvTripKm.text = if (tripKm >= 0.1f) String.format(Locale.US, "%.1f km", tripKm) else "— km"
        tvTotalKm.text = if (totalKm >= 0.1f) String.format(Locale.US, "%.0f km", totalKm) else "— km"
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
        if (requestCode == 101 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startGpsIfPermitted()
        } else if (requestCode == 102 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            showObdDevicePicker()
        }
    }

    private fun selectGear(selected: String) {
        prefs.edit().putString("gear", selected).apply()
        gearViews.forEach { (gear, tv) ->
            if (gear == selected) {
                tv.setBackgroundResource(R.drawable.glass_pill_selected)
                tv.setTextColor(Color.WHITE)
            } else {
                tv.setBackgroundResource(R.drawable.glass_pill)
                tv.setTextColor(Color.parseColor("#94A3B8"))
            }
        }
    }

    private fun toggleClimatePill(key: String, tv: TextView) {
        val defaultOn = key == "climate_ac"
        val next = !prefs.getBoolean(key, defaultOn)
        prefs.edit().putBoolean(key, next).apply()
        renderClimatePill(tv, next)
    }

    private fun renderClimatePill(tv: TextView, active: Boolean) {
        if (active) {
            tv.setBackgroundResource(R.drawable.glass_pill_selected)
            tv.setTextColor(Color.WHITE)
        } else {
            tv.setBackgroundResource(R.drawable.glass_pill)
            tv.setTextColor(Color.parseColor("#94A3B8"))
        }
    }

    private fun renderFanBars(level: Int) {
        fanBars.forEachIndexed { idx, bar ->
            bar.setBackgroundColor(
                if (idx < level) Color.parseColor("#22D3EE") else Color.parseColor("#33FFFFFF")
            )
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
            allApps.find { it.pkg == savedPkg }?.let { return it }
        }
        for (kw in keywords) {
            allApps.find {
                it.pkg.lowercase(Locale.US).contains(kw) ||
                    it.label.lowercase(Locale.US).contains(kw)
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

    private fun showDrawerItemOptions(app: AppItem) {
        val isFav = favs().contains(app.pkg)
        val options = arrayOf(
            if (isFav) "Retirer des Favoris" else "Ajouter aux Favoris",
            "Épingler sur Bouton Dock 1",
            "Épingler sur Bouton Dock 2",
            "Associer à Apple CarPlay",
            "Associer à Android Auto",
            "Associer à Radio / Médias"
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
        private val SLOT1_KEYWORDS = listOf("organicmaps", "osmand", "waze", "maps", "navi")
        private val SLOT2_KEYWORDS = listOf("smarttube", "newpipe", "youtube", "spotube", "outertune", "vlc", "chrome")
        private val CARPLAY_KEYWORDS = listOf("zlink", "carlink", "autokit", "carletter", "tlink", "speedplay", "carbit")
        private val AA_KEYWORDS = listOf("projection.gearhead", "gb.xxy.hr", "openheadunit", "zlink", "carlink")
        private val RADIO_KEYWORDS = listOf("radiodroid", "fmradio", "radio", "spotube", "spotify", "outertune", "music")
    }
}
