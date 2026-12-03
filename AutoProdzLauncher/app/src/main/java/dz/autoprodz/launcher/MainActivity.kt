package dz.autoprodz.launcher

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ResolveInfo
import android.graphics.drawable.Drawable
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
import android.widget.GridView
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

    private lateinit var grid: GridView
    private lateinit var favorites: LinearLayout
    private lateinit var clock: TextView
    private lateinit var dateView: TextView
    private val prefs by lazy { getSharedPreferences("autoprodz_launcher", MODE_PRIVATE) }

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = updateClock()
    }

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = load()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        grid = findViewById(R.id.grid)
        favorites = findViewById(R.id.favorites)
        clock = findViewById(R.id.clock)
        dateView = findViewById(R.id.date)

        findViewById<Button>(R.id.btn_settings).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                Toast.makeText(this, R.string.erreur_lancement, Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btn_refresh).setOnClickListener {
            load()
        }

        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) {
                // Rester sur l'écran d'accueil
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val timeFilter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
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
        load()
    }

    override fun onPause() {
        super.onPause()
        try { unregisterReceiver(timeReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(packageReceiver) } catch (_: Exception) {}
    }

    private fun updateClock() {
        val now = Date()
        clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        dateView.text = SimpleDateFormat("EEEE d MMMM", Locale.FRENCH).format(now)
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
        // Rester sur l'accueil
    }

    private fun load() {
        val pm = packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(main, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { toItem(it) }
            .sortedBy { it.label.lowercase(Locale.getDefault()) }

        grid.adapter = AppAdapter(apps)
        grid.setOnItemClickListener { _, _, i, _ -> start(apps[i]) }
        grid.setOnItemLongClickListener { _, _, i, _ ->
            toggleFav(apps[i].pkg)
            true
        }
        fillFavorites(apps)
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

    private fun start(app: AppItem) {
        try {
            startActivity(app.intent)
        } catch (_: Exception) {
            Toast.makeText(this, R.string.erreur_lancement, Toast.LENGTH_SHORT).show()
        }
    }

    private fun favs(): MutableSet<String> =
        HashSet(prefs.getStringSet("favs", emptySet()) ?: emptySet())

    private fun toggleFav(pkg: String) {
        val s = favs()
        if (!s.add(pkg)) s.remove(pkg)
        prefs.edit().putStringSet("favs", s).apply()
        load()
    }

    private fun fillFavorites(apps: List<AppItem>) {
        favorites.removeAllViews()
        val f = favs()
        val chosen = apps.filter { it.pkg in f }
        if (chosen.isEmpty()) {
            favorites.addView(TextView(this).apply {
                setText(R.string.hint_favoris)
                @Suppress("DEPRECATION")
                setTextColor(resources.getColor(R.color.texte_discret))
                textSize = 13f
            })
            return
        }
        chosen.forEach { app ->
            val v = LayoutInflater.from(this).inflate(R.layout.item_app, favorites, false)
            v.findViewById<ImageView>(R.id.icon).setImageDrawable(app.icon)
            v.findViewById<TextView>(R.id.label).text = app.label
            v.setOnClickListener { start(app) }
            v.setOnLongClickListener {
                toggleFav(app.pkg)
                true
            }
            favorites.addView(v)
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
}
