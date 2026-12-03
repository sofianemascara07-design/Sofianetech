package dz.autoprodz.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Color
import android.graphics.drawable.Drawable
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

class MainActivity : Activity() {

    data class AppItem(
        val label: String,
        val pkg: String,
        val icon: Drawable,
        val intent: Intent
    )

    private val prefs by lazy { getSharedPreferences("autoprodz_launcher", MODE_PRIVATE) }

    // Views — Cockpit
    private lateinit var cockpitHome: LinearLayout
    private lateinit var appDrawer: LinearLayout
    private lateinit var clock: TextView
    private lateinit var dateView: TextView
    private lateinit var tvWifiStatus: TextView
    private lateinit var ivWifi: ImageView
    private lateinit var tvBtStatus: TextView
    private lateinit var ivBt: ImageView
    private lateinit var tvTripKm: TextView
    private lateinit var tvTotalKm: TextView
    private lateinit var tvSpeedValue: TextView
    private lateinit var tvBatteryValue: TextView

    // Gear & Quick Toggles
    private lateinit var gearViews: List<Pair<String, TextView>>
    private lateinit var btnSteering: LinearLayout
    private lateinit var btnWasher: LinearLayout
    private lateinit var btnDefrost: LinearLayout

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
    private var locationManager: LocationManager? = null
    private var lastLocation: Location? = null
    private var tripMeters: Float = 0f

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
            val kmh = (location.speed * 3.6f).toInt().coerceAtLeast(0)
            tvSpeedValue.text = if (location.hasSpeed()) kmh.toString() else "0"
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
        }

        @Deprecated("API 29 compatibility")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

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
        cockpitHome = findViewById(R.id.cockpit_home)
        appDrawer = findViewById(R.id.app_drawer)
        clock = findViewById(R.id.clock)
        dateView = findViewById(R.id.date)
        tvWifiStatus = findViewById(R.id.tv_wifi_status)
        ivWifi = findViewById(R.id.iv_wifi)
        tvBtStatus = findViewById(R.id.tv_bt_status)
        ivBt = findViewById(R.id.iv_bt)
        tvTripKm = findViewById(R.id.tv_trip_km)
        tvTotalKm = findViewById(R.id.tv_total_km)
        tvSpeedValue = findViewById(R.id.tv_speed_value)
        tvBatteryValue = findViewById(R.id.tv_battery_value)

        gearViews = listOf(
            "P" to findViewById(R.id.gear_p),
            "R" to findViewById(R.id.gear_r),
            "N" to findViewById(R.id.gear_n),
            "D" to findViewById(R.id.gear_d)
        )

        btnSteering = findViewById(R.id.btn_toggle_steering)
        btnWasher = findViewById(R.id.btn_toggle_washer)
        btnDefrost = findViewById(R.id.btn_toggle_defrost)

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
        findViewById<ImageButton>(R.id.btn_top_settings).setOnClickListener {
            openSystemSettings(Settings.ACTION_SETTINGS)
        }

        findViewById<LinearLayout>(R.id.card_speed).setOnClickListener {
            requestGpsIfNeeded()
        }

        gearViews.forEach { (gear, view) ->
            view.setOnClickListener { selectGear(gear) }
        }

        btnSteering.setOnClickListener { toggleQuickTile("toggle_steering", btnSteering) }
        btnWasher.setOnClickListener { toggleQuickTile("toggle_washer", btnWasher) }
        btnDefrost.setOnClickListener { toggleQuickTile("toggle_defrost", btnDefrost) }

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
        renderQuickTile(btnSteering, prefs.getBoolean("toggle_steering", false))
        renderQuickTile(btnWasher, prefs.getBoolean("toggle_washer", false))
        renderQuickTile(btnDefrost, prefs.getBoolean("toggle_defrost", false))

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
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(timeReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(packageReceiver) } catch (_: Exception) {}
        try { locationManager?.removeUpdates(gpsListener) } catch (_: Exception) {}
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
            val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
            val voltsText = if (mv > 500) String.format(Locale.US, "%.1f V", mv / 1000f) else "— V"
            tvBatteryValue.text = if (pct >= 0) "$pct% · $voltsText" else voltsText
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
        Toast.makeText(this, "Vitesse GPS active", Toast.LENGTH_SHORT).show()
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

    private fun toggleQuickTile(key: String, view: LinearLayout) {
        val next = !prefs.getBoolean(key, false)
        prefs.edit().putBoolean(key, next).apply()
        renderQuickTile(view, next)
    }

    private fun renderQuickTile(view: LinearLayout, active: Boolean) {
        view.setBackgroundResource(if (active) R.drawable.glass_card_active else R.drawable.glass_card)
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
