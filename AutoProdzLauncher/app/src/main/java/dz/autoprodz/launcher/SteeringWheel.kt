package dz.autoprodz.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.view.KeyEvent
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/**
 * Touches du volant : apprentissage de n'importe quelle touche reçue par le launcher, puis action associée.
 * Deux sources possibles :
 *  1) des touches Android classiques (KeyEvent) : cas le plus courant ;
 *  2) une diffusion (broadcast) personnalisée du poste, si votre poste envoie les touches ainsi (réglage avancé).
 * Un écran de test montre exactement ce que le poste envoie. Aucune permission spéciale. API 21+.
 */
object SteeringWheel {

    enum class Action(val label: String, val media: Boolean = false) {
        MEDIA_NEXT("Piste / station suivante", true),
        MEDIA_PREV("Piste / station précédente", true),
        MEDIA_PLAY_PAUSE("Lecture / pause", true),
        OPEN_CAMERA("Ouvrir la caméra"),
        OPEN_GAUGES("Ouvrir les jauges"),
        OPEN_ALGERIA_MAPS("Ouvrir Maps Algérie DZ"),
        OPEN_EQUALIZER("Ouvrir l'égaliseur sono"),
        TOGGLE_AMBIENT("Lumière d'ambiance : activer / couper"),
        TOGGLE_ENGINE("Son moteur : activer / couper"),
        GO_HOME("Retour à l'accueil"),
        LAUNCH_APP("Lancer une application…")
    }

    data class Binding(val key: Int, val action: Action, val pkg: String)

    private const val PREFS = "autoprodz_launcher"
    private const val K_MAP = "swc_map"
    const val K_BC_ACTION = "swc_bc_action"
    const val K_BC_EXTRA = "swc_bc_extra"
    const val BC_OFFSET = 1_000_000

    val MEDIA_KEYS = setOf(
        KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP,
        KeyEvent.KEYCODE_HEADSETHOOK
    )

    @Volatile private var learning: ((Int) -> Unit)? = null
    @Volatile private var monitor: ((String) -> Unit)? = null
    private var session: MediaSession? = null
    private var receiver: BroadcastReceiver? = null

    fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // ------------------------------------------------------------ association touche -> action

    fun load(ctx: Context): MutableList<Binding> {
        val raw = prefs(ctx).getString(K_MAP, "") ?: ""
        val out = mutableListOf<Binding>()
        for (item in raw.split(';')) {
            val p = item.split('|')
            if (p.size < 2) continue
            val k = p[0].toIntOrNull() ?: continue
            val a = try { Action.valueOf(p[1]) } catch (e: Exception) { continue }
            out.add(Binding(k, a, if (p.size > 2) p[2] else ""))
        }
        return out
    }

    fun save(ctx: Context, list: List<Binding>) {
        prefs(ctx).edit().putString(K_MAP, list.joinToString(";") { "${it.key}|${it.action.name}|${it.pkg}" }).apply()
    }

    fun setBinding(ctx: Context, b: Binding) {
        val l = load(ctx)
        l.removeAll { it.key == b.key }
        l.add(b)
        save(ctx, l)
    }

    fun keyName(code: Int): String =
        if (code >= BC_OFFSET) "Diffusion n°${code - BC_OFFSET}"
        else KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")

    // ------------------------------------------------------------ apprentissage et test

    fun startLearning(cb: (Int) -> Unit) { learning = cb }
    fun cancelLearning() { learning = null }
    fun startMonitor(cb: (String) -> Unit) { monitor = cb }
    fun stopMonitor() { monitor = null }

    // ------------------------------------------------------------ réception

    /** À appeler pour chaque touche reçue. Retourne true si la touche est utilisée (elle est alors consommée). */
    fun onKey(ctx: Context, e: KeyEvent, engine: EngineSound?, execute: Boolean = true): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        monitor?.invoke("${if (down) "↓" else "↑"} ${keyName(e.keyCode)}  (code ${e.keyCode}, scan ${e.scanCode}, périph. ${e.deviceId})")
        if (down && e.repeatCount == 0) {
            val l = learning
            if (l != null) { learning = null; l(e.keyCode); return true }
        } else if (learning != null) {
            return true
        }
        if (!execute) return false
        val b = load(ctx).firstOrNull { it.key == e.keyCode } ?: return false
        if (down && e.repeatCount == 0) run(ctx, b, engine)
        return true
    }

    private fun onCode(ctx: Context, code: Int, engine: EngineSound?) {
        monitor?.invoke("Diffusion : valeur $code")
        val l = learning
        if (l != null) { learning = null; l(BC_OFFSET + code); return }
        load(ctx).firstOrNull { it.key == BC_OFFSET + code }?.let { run(ctx, it, engine) }
    }

    private fun run(ctx: Context, b: Binding, engine: EngineSound?) {
        try {
            when (b.action) {
                Action.MEDIA_NEXT -> media(ctx, KeyEvent.KEYCODE_MEDIA_NEXT)
                Action.MEDIA_PREV -> media(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                Action.MEDIA_PLAY_PAUSE -> media(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                Action.OPEN_CAMERA -> ctx.startActivity(Intent(ctx, CameraActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Action.OPEN_GAUGES -> ctx.startActivity(Intent(ctx, GaugeClusterActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Action.OPEN_ALGERIA_MAPS -> (ctx as? MainActivity)?.openAlgeriaMapsDialog()
                Action.OPEN_EQUALIZER -> (ctx as? MainActivity)?.openAudioEqualizerDialog()
                Action.TOGGLE_AMBIENT -> (ctx as? MainActivity)?.toggleAmbientLighting()
                Action.TOGGLE_ENGINE -> toggleEngine(ctx, engine)
                Action.GO_HOME -> ctx.startActivity(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                Action.LAUNCH_APP -> ctx.packageManager.getLaunchIntentForPackage(b.pkg)
                    ?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        } catch (e: Exception) {
            Toast.makeText(ctx, "Action impossible", Toast.LENGTH_SHORT).show()
        }
    }

    private fun media(ctx: Context, code: Int) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val t = System.currentTimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
    }

    private fun toggleEngine(ctx: Context, engine: EngineSound?) {
        if (engine == null || !LicenseManager.isPro(ctx)) {
            Toast.makeText(ctx, "Fonction réservée à la version PRO", Toast.LENGTH_SHORT).show()
            return
        }
        val on = !prefs(ctx).getBoolean("engine_on", false)
        prefs(ctx).edit().putBoolean("engine_on", on).apply()
        if (on) engine.start() else engine.stop()
        Toast.makeText(ctx, if (on) "Son moteur activé" else "Son moteur coupé", Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------ cycle de vie (à appeler par MainActivity)

    fun attach(ctx: Context, engine: EngineSound?) {
        detach(ctx)
        val p = prefs(ctx)
        val action = p.getString(K_BC_ACTION, "") ?: ""
        val extra = p.getString(K_BC_EXTRA, "keyCode") ?: "keyCode"
        if (action.isNotBlank()) {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    val v = i.getIntExtra(extra, Int.MIN_VALUE)
                    if (v != Int.MIN_VALUE) onCode(c, v, engine)
                }
            }
            val f = IntentFilter(action)
            try {
                if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(r, f, Context.RECEIVER_EXPORTED)
                else ctx.registerReceiver(r, f)
                receiver = r
            } catch (e: Exception) { }
        }
        // Session média : seulement si une touche média est reliée à une action du launcher (sinon on laisserait
        // le lecteur de musique recevoir normalement ses touches suivant / précédent).
        val needSession = load(ctx).any { it.key in MEDIA_KEYS && !it.action.media }
        if (needSession) {
            try {
                val s = MediaSession(ctx, "AutoProdzVolant")
                s.setCallback(object : MediaSession.Callback() {
                    override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
                        @Suppress("DEPRECATION")
                        val e = mediaButtonIntent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT)
                        return e != null && onKey(ctx, e, engine)
                    }
                })
                @Suppress("DEPRECATION")
                s.setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
                s.setPlaybackState(
                    PlaybackState.Builder()
                        .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                        .setState(PlaybackState.STATE_PLAYING, 0L, 1f)
                        .build()
                )
                s.isActive = true
                session = s
            } catch (e: Exception) { }
        }
    }

    fun detach(ctx: Context) {
        receiver?.let { try { ctx.unregisterReceiver(it) } catch (e: Exception) { } }
        receiver = null
        session?.let { try { it.isActive = false; it.release() } catch (e: Exception) { } }
        session = null
    }
}

/** Fenêtres de réglage : liste des touches, apprentissage, test, diffusion personnalisée. */
object SteeringWheelDialog {

    fun show(a: Activity, engine: EngineSound?) {
        val list = SteeringWheel.load(a)
        val labels = ArrayList<String>()
        for (b in list) labels.add("${SteeringWheel.keyName(b.key)}  →  ${describe(a, b)}")
        labels.add("➕ Ajouter une touche (apprentissage)")
        labels.add("🔎 Voir ce que le poste envoie (test)")
        labels.add("⚙ Diffusion personnalisée (avancé)")
        if (list.isNotEmpty()) labels.add("🗑 Tout effacer")

        AlertDialog.Builder(a)
            .setTitle("Touches du volant")
            .setItems(labels.toTypedArray()) { _, i ->
                if (i < list.size) {
                    confirm(a, "Supprimer « ${SteeringWheel.keyName(list[i].key)} » ?") {
                        SteeringWheel.save(a, list.filterIndexed { k, _ -> k != i })
                        SteeringWheel.attach(a, engine)
                        show(a, engine)
                    }
                } else when (i - list.size) {
                    0 -> learn(a, engine)
                    1 -> monitor(a, engine)
                    2 -> broadcast(a, engine)
                    3 -> confirm(a, "Effacer toutes les touches reliées ?") {
                        SteeringWheel.save(a, emptyList())
                        SteeringWheel.attach(a, engine)
                        show(a, engine)
                    }
                }
            }
            .setNegativeButton("Fermer", null)
            .show()
    }

    private fun describe(a: Activity, b: SteeringWheel.Binding): String {
        if (b.action != SteeringWheel.Action.LAUNCH_APP) return b.action.label
        val label = try { a.packageManager.getApplicationLabel(a.packageManager.getApplicationInfo(b.pkg, 0)).toString() } catch (e: Exception) { b.pkg }
        return "Lancer $label"
    }

    private fun confirm(a: Activity, msg: String, ok: () -> Unit) {
        AlertDialog.Builder(a).setMessage(msg).setPositiveButton("Oui") { _, _ -> ok() }.setNegativeButton("Non") { _, _ -> show(a, null) }.show()
    }

    private fun learn(a: Activity, engine: EngineSound?) {
        val d = AlertDialog.Builder(a)
            .setTitle("Appuyez sur la touche du volant")
            .setMessage("Appuyez maintenant sur le bouton à relier.")
            .setNegativeButton("Annuler") { _, _ -> SteeringWheel.cancelLearning(); show(a, engine) }
            .setOnCancelListener { SteeringWheel.cancelLearning() }
            .create()
        d.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK) false else SteeringWheel.onKey(a, event, engine, false)
        }
        SteeringWheel.startLearning { code -> a.runOnUiThread { d.dismiss(); chooseAction(a, engine, code) } }
        d.show()
    }

    private fun chooseAction(a: Activity, engine: EngineSound?, code: Int) {
        val actions = SteeringWheel.Action.values()
        AlertDialog.Builder(a)
            .setTitle("« ${SteeringWheel.keyName(code)} » doit faire quoi ?")
            .setItems(actions.map { it.label }.toTypedArray()) { _, i ->
                val act = actions[i]
                when {
                    act.media && code in SteeringWheel.MEDIA_KEYS -> {
                        Toast.makeText(a, "Cette touche fait déjà cela : rien à relier", Toast.LENGTH_LONG).show()
                        show(a, engine)
                    }
                    act == SteeringWheel.Action.LAUNCH_APP -> chooseApp(a, engine, code)
                    else -> done(a, engine, SteeringWheel.Binding(code, act, ""))
                }
            }
            .setNegativeButton("Annuler") { _, _ -> show(a, engine) }
            .show()
    }

    private fun chooseApp(a: Activity, engine: EngineSound?, code: Int) {
        val pm = a.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .sortedBy { it.first.lowercase() }
        AlertDialog.Builder(a)
            .setTitle("Quelle application ?")
            .setItems(apps.map { it.first }.toTypedArray()) { _, i ->
                done(a, engine, SteeringWheel.Binding(code, SteeringWheel.Action.LAUNCH_APP, apps[i].second))
            }
            .setNegativeButton("Annuler") { _, _ -> show(a, engine) }
            .show()
    }

    private fun done(a: Activity, engine: EngineSound?, b: SteeringWheel.Binding) {
        SteeringWheel.setBinding(a, b)
        SteeringWheel.attach(a, engine)
        Toast.makeText(a, "Touche reliée", Toast.LENGTH_SHORT).show()
        show(a, engine)
    }

    private fun monitor(a: Activity, engine: EngineSound?) {
        val tv = TextView(a).apply {
            textSize = 15f
            text = "Appuyez sur les boutons du volant : ce que le poste envoie s'affiche ici."
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        val lines = ArrayDeque<String>()
        val d = AlertDialog.Builder(a)
            .setTitle("Test des touches")
            .setView(ScrollView(a).apply { addView(tv) })
            .setPositiveButton("Fermer", null)
            .create()
        d.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK) false else { SteeringWheel.onKey(a, event, null, false); true }
        }
        d.setOnDismissListener { SteeringWheel.stopMonitor(); show(a, engine) }
        SteeringWheel.startMonitor { line ->
            a.runOnUiThread {
                lines.addFirst(line)
                while (lines.size > 14) lines.removeLast()
                tv.text = lines.joinToString("\n")
            }
        }
        d.show()
    }

    private fun broadcast(a: Activity, engine: EngineSound?) {
        val p = SteeringWheel.prefs(a)
        val pad = (16 * a.resources.displayMetrics.density).toInt()
        val box = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, 0) }
        val action = EditText(a).apply {
            hint = "Action de la diffusion (laisser vide si inutile)"
            setText(p.getString(SteeringWheel.K_BC_ACTION, ""))
            setSingleLine(true)
        }
        val extra = EditText(a).apply {
            hint = "Nom de la valeur contenant le code (par défaut : keyCode)"
            setText(p.getString(SteeringWheel.K_BC_EXTRA, "keyCode"))
            setSingleLine(true)
        }
        box.addView(TextView(a).apply {
            text = "Réservé aux postes qui envoient les touches du volant par diffusion Android plutôt que par touche classique. " +
                "Si le test des touches n'affiche rien alors que le volant fonctionne, renseignez l'action et le nom de la valeur."
        })
        box.addView(action); box.addView(extra)
        AlertDialog.Builder(a)
            .setTitle("Diffusion personnalisée")
            .setView(box)
            .setPositiveButton("Enregistrer") { _, _ ->
                p.edit().putString(SteeringWheel.K_BC_ACTION, action.text.toString().trim())
                    .putString(SteeringWheel.K_BC_EXTRA, extra.text.toString().trim().ifEmpty { "keyCode" }).apply()
                SteeringWheel.attach(a, engine)
                show(a, engine)
            }
            .setNegativeButton("Annuler") { _, _ -> show(a, engine) }
            .show()
    }
}
