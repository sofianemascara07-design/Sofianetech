package dz.autoprodz.launcher

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

/**
 * Assistant de configuration initiale (1er démarrage) adapté aux écrans horizontaux d'autoradios Android.
 */
object OnboardingWizard {

    const val REQ_ONBOARDING_PERMS = 108
    private const val PREF_DONE = "onboarding_done_v1"

    fun shouldShowOnStartup(prefs: SharedPreferences): Boolean =
        !prefs.getBoolean(PREF_DONE, false)

    fun markCompleted(prefs: SharedPreferences) {
        prefs.edit().putBoolean(PREF_DONE, true).apply()
    }

    fun show(
        activity: Activity,
        prefs: SharedPreferences,
        onOpenObd: () -> Unit,
        onCompleted: () -> Unit
    ) {
        if (activity.isFinishing) return
        val d = activity.resources.displayMetrics.density
        val pad = (16 * d).roundToInt()

        var step = 0
        var dialogRef: AlertDialog? = null

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (12 * d).roundToInt(), pad, (10 * d).roundToInt())
            setBackgroundColor(Color.parseColor("#0D131F"))
        }

        val tvStep = TextView(activity).apply {
            setTextColor(Color.parseColor("#22D3EE"))
            textSize = 12f
        }
        val tvTitle = TextView(activity).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(0, (2 * d).roundToInt(), 0, (8 * d).roundToInt())
        }
        root.addView(tvStep)
        root.addView(tvTitle)

        val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(activity).apply {
            addView(body)
            layoutParams = LinearLayout.LayoutParams(-1, (220 * d).roundToInt())
        }
        root.addView(scroll)

        val navRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (10 * d).roundToInt(), 0, 0)
        }
        val btnSkip = Button(activity).apply {
            text = "Ignorer"
            isAllCaps = false
            setTextColor(Color.parseColor("#94A3B8"))
            setBackgroundColor(Color.TRANSPARENT)
        }
        val btnBack = Button(activity).apply {
            text = "◀ Précédent"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1E293B"))
        }
        val btnNext = Button(activity).apply {
            text = "Suivant ▶"
            isAllCaps = false
            setTextColor(Color.parseColor("#081018"))
            setBackgroundColor(Color.parseColor("#22D3EE"))
        }
        navRow.addView(btnSkip, LinearLayout.LayoutParams(0, -2, 0.9f))
        navRow.addView(btnBack, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = (6 * d).roundToInt() })
        navRow.addView(btnNext, LinearLayout.LayoutParams(0, -2, 1.1f).apply { marginStart = (6 * d).roundToInt() })
        root.addView(navRow)

        fun hasPerm(perm: String): Boolean {
            if (Build.VERSION.SDK_INT < 23) return true
            return activity.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
        }

        fun requiredPermissions(): Array<String> {
            val list = mutableListOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.CALL_PHONE,
                Manifest.permission.CAMERA
            )
            if (Build.VERSION.SDK_INT >= 31) {
                list.add(Manifest.permission.BLUETOOTH_CONNECT)
                list.add(Manifest.permission.BLUETOOTH_SCAN)
            }
            if (Build.VERSION.SDK_INT >= 33) {
                list.add(Manifest.permission.POST_NOTIFICATIONS)
            }
            return list.toTypedArray()
        }

        fun renderStep() {
            body.removeAllViews()
            btnBack.isEnabled = (step > 0)
            btnBack.alpha = if (step > 0) 1f else 0.45f
            btnNext.text = if (step == 3) "Terminer ✓" else "Suivant ▶"
            tvStep.text = "ÉTAPE ${step + 1} / 4 · CONFIGURATION INITIALE AUTOPRODZ"

            when (step) {
                0 -> {
                    tvTitle.text = "1. Taille d'écran & Modèle véhicule"
                    val curProf = prefs.getString("tablet_profile", TabletSizeProfile.AUTO.id)
                    val rg = RadioGroup(activity).apply { orientation = RadioGroup.VERTICAL }
                    TabletSizeProfile.values().forEach { prof ->
                        val rb = RadioButton(activity).apply {
                            text = prof.label
                            setTextColor(Color.WHITE)
                            textSize = 13f
                            isChecked = (prof.id == curProf)
                            setOnClickListener {
                                prefs.edit().putString("tablet_profile", prof.id).apply()
                            }
                        }
                        rg.addView(rb)
                    }
                    body.addView(rg)

                    if (BuildConfig.IS_PRO) {
                        val curThemeId = prefs.getString("car_theme_id", "suv_ice")
                        val curTheme = CockpitThemes.byId(curThemeId)
                        val btnTheme = Button(activity).apply {
                            text = "Véhicule actuel : ${curTheme.title} (Changer)"
                            isAllCaps = false
                            setTextColor(Color.WHITE)
                            setBackgroundColor(Color.parseColor("#1E293B"))
                            setOnClickListener {
                                val titles = CockpitThemes.ALL_THEMES.map { it.title }.toTypedArray()
                                AlertDialog.Builder(activity)
                                    .setTitle("Choisir votre modèle cockpit")
                                    .setItems(titles) { _, which ->
                                        val chosen = CockpitThemes.ALL_THEMES[which]
                                        prefs.edit().putString("car_theme_id", chosen.id).apply()
                                        renderStep()
                                    }
                                    .show()
                            }
                        }
                        body.addView(btnTheme, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (10 * d).roundToInt() })
                    }
                }

                1 -> {
                    tvTitle.text = "2. Autorisations (GPS, Micro, Appels, Caméra)"
                    val items = listOf(
                        "GPS (Vitesse, Trajet, Navigation)" to hasPerm(Manifest.permission.ACCESS_FINE_LOCATION),
                        "Microphone (Commandes vocales & Audio)" to hasPerm(Manifest.permission.RECORD_AUDIO),
                        "Répertoire & Appels directs" to (hasPerm(Manifest.permission.READ_CONTACTS) && hasPerm(Manifest.permission.CALL_PHONE)),
                        "Caméra interne" to hasPerm(Manifest.permission.CAMERA)
                    )
                    items.forEach { (label, ok) ->
                        body.addView(TextView(activity).apply {
                            text = if (ok) "✓ $label : Autorisé" else "○ $label : À autoriser"
                            setTextColor(Color.parseColor(if (ok) "#34D399" else "#FBBF24"))
                            textSize = 13f
                            setPadding(0, (4 * d).roundToInt(), 0, (4 * d).roundToInt())
                        })
                    }
                    val btnGrant = Button(activity).apply {
                        text = "Autoriser tout maintenant"
                        isAllCaps = false
                        setTextColor(Color.parseColor("#081018"))
                        setBackgroundColor(Color.parseColor("#34D399"))
                        setOnClickListener {
                            if (Build.VERSION.SDK_INT >= 23) {
                                val missing = requiredPermissions().filter { !hasPerm(it) }.toTypedArray()
                                if (missing.isEmpty()) {
                                    Toast.makeText(activity, "Toutes les autorisations sont déjà accordées", Toast.LENGTH_SHORT).show()
                                } else {
                                    activity.requestPermissions(missing, REQ_ONBOARDING_PERMS)
                                }
                            }
                        }
                    }
                    body.addView(btnGrant, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (10 * d).roundToInt() })
                }

                2 -> {
                    tvTitle.text = "3. Adaptateur OBD2 & Écran d'accueil"
                    body.addView(TextView(activity).apply {
                        text = "Définissez AutoProdz comme écran d'accueil par défaut pour qu'il s'ouvre automatiquement au démarrage du véhicule."
                        setTextColor(Color.parseColor("#CBD5E1"))
                        textSize = 13f
                    })
                    val btnHome = Button(activity).apply {
                        text = "Définir comme Accueil Android par défaut"
                        isAllCaps = false
                        setTextColor(Color.WHITE)
                        setBackgroundColor(Color.parseColor("#1E293B"))
                        setOnClickListener {
                            try {
                                if (Build.VERSION.SDK_INT >= 21) {
                                    activity.startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
                                } else {
                                    activity.startActivity(Intent(Settings.ACTION_SETTINGS))
                                }
                            } catch (_: Exception) {
                                Toast.makeText(activity, "Ouvrez Paramètres > Applications > Accueil", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    body.addView(btnHome, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (10 * d).roundToInt() })

                    if (LicenseManager.isPro(activity)) {
                        val btnObd = Button(activity).apply {
                            text = "Configurer adaptateur OBD2 (Bluetooth / Wi-Fi)"
                            isAllCaps = false
                            setTextColor(Color.parseColor("#081018"))
                            setBackgroundColor(Color.parseColor("#38BDF8"))
                            setOnClickListener {
                                markCompleted(prefs)
                                dialogRef?.dismiss()
                                onCompleted()
                                onOpenObd()
                            }
                        }
                        body.addView(btnObd, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (8 * d).roundToInt() })
                    }
                }

                3 -> {
                    if (!BuildConfig.IS_PRO) {
                        LicenseManager.ensureStandardTrialStarted(activity)
                    }
                    val status = LicenseManager.getStatus(activity)
                    tvTitle.text = if (BuildConfig.IS_PRO) "4. Licence PRO & Mises à jour OTA" else "4. Licence Standard (Essai 48h) & OTA"
                    body.addView(TextView(activity).apply {
                        text = "${status.modeLabel}\nID Poste : ${status.deviceId}\nVersion : v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"
                        setTextColor(Color.parseColor("#CBD5E1"))
                        textSize = 13f
                    })

                    if (BuildConfig.IS_PRO && !status.trialUsed && !status.unlocked) {
                        val btnTrial = Button(activity).apply {
                            text = "Démarrer l'Essai PRO 48h gratuit"
                            isAllCaps = false
                            setTextColor(Color.parseColor("#081018"))
                            setBackgroundColor(Color.parseColor("#34D399"))
                            setOnClickListener {
                                LicenseManager.startDiscoveryTrial(activity)
                                Toast.makeText(activity, "Essai PRO 48h activé !", Toast.LENGTH_SHORT).show()
                                renderStep()
                            }
                        }
                        body.addView(btnTrial, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (10 * d).roundToInt() })
                    }

                    val btnLic = Button(activity).apply {
                        text = if (status.unlocked) "Gérer / Changer la clé de licence" else "Saisir une clé d'activation AutoPro DZ"
                        isAllCaps = false
                        setTextColor(Color.WHITE)
                        setBackgroundColor(Color.parseColor("#1E293B"))
                        setOnClickListener {
                            LicenseManager.showActivationDialog(activity) {
                                renderStep()
                            }
                        }
                    }
                    body.addView(btnLic, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (8 * d).roundToInt() })

                    val btnOta = Button(activity).apply {
                        text = "Vérifier les mises à jour OTA"
                        isAllCaps = false
                        setTextColor(Color.WHITE)
                        setBackgroundColor(Color.parseColor("#1E293B"))
                        setOnClickListener { OtaUpdater.checkManually(activity) }
                    }
                    body.addView(btnOta, LinearLayout.LayoutParams(-1, -2).apply { topMargin = (8 * d).roundToInt() })
                }
            }
        }

        btnSkip.setOnClickListener {
            markCompleted(prefs)
            dialogRef?.dismiss()
            onCompleted()
        }
        btnBack.setOnClickListener {
            if (step > 0) {
                step--
                renderStep()
            }
        }
        btnNext.setOnClickListener {
            if (step < 3) {
                step++
                renderStep()
            } else {
                markCompleted(prefs)
                dialogRef?.dismiss()
                onCompleted()
            }
        }

        renderStep()
        dialogRef = AlertDialog.Builder(activity)
            .setView(root)
            .setCancelable(true)
            .create()
        dialogRef.show()
    }
}
