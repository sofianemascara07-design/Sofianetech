package dz.autopro.cockpitstudio

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.FileProvider
import dz.autopro.cockpitstudio.pont.AdbClient
import dz.autopro.cockpitstudio.pont.PontScreen
import dz.autopro.cockpitstudio.pont.WifiAdbClient
import java.io.File
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var licenseManager: LicenseManager
    private val dictRepo = DictionaryRepository()
    private val executor = Executors.newSingleThreadExecutor()
    private val adbClient: AdbClient by lazy { WifiAdbClient(applicationContext) }

    private val studioPackageInstaller: StudioPackageInstaller by lazy { StudioPackageInstaller(this) }

    private lateinit var tvLicenseBadge: TextView
    private lateinit var tvHwid: TextView
    private lateinit var etLicenseKey: EditText
    private lateinit var btnActivate: Button
    private lateinit var btnRefreshSession: Button
    private lateinit var tvSafetyStatus: TextView

    private lateinit var workSection: LinearLayout
    private lateinit var tvSelectedApk: TextView
    private lateinit var spinnerLang: Spinner
    private lateinit var cbCloudTranslate: CheckBox
    private lateinit var btnTranslateSign: Button
    private lateinit var tvBuildResult: TextView
    private lateinit var tvFingerprints: TextView
    private lateinit var btnInstallApk: Button
    private lateinit var btnShareWhatsapp: Button
    private lateinit var btnUninstallExisting: Button
    private lateinit var btnImportDict: Button
    private lateinit var btnExportMissing: Button
    private lateinit var btnExportLocalDict: Button
    private lateinit var btnExportKey: Button
    private lateinit var btnImportKey: Button
    private lateinit var etAdbIp: EditText
    private lateinit var btnPingAdb: Button
    private lateinit var tvLogs: TextView
    private lateinit var studioView: ScrollView
    private lateinit var pontComposeView: ComposeView

    private val pontBackCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            closePontScreen()
        }
    }

    private var selectedInputApkFile: File? = null
    private var selectedOriginInspection: ApkOriginInspection? = null
    private var lastSignedApkFile: File? = null
    private var lastSignedPackageName: String = ""
    private var lastSignerSha256: String = ""
    private var lastMissingStringsFile: File? = null
    private var pendingExportKeyJson: String? = null

    private val pickApkLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            copyPickedApk(uri)
        }
    }

    private val pickDictLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importCustomDictionary(uri)
        }
    }

    private val createKeyBackupLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            writePendingExportKey(uri)
        } else {
            pendingExportKeyJson = null
        }
    }

    private val pickKeyBackupLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            readKeyBackupAndPromptPassphrase(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        licenseManager = LicenseManager(this)
        onBackPressedDispatcher.addCallback(this, pontBackCallback)
        buildUi()

        executor.execute {
            runCatching { dictRepo.loadFromAndroidAssets(this) }
            val existingSignerSha = runCatching { DeviceSignerKeyManager.peekExistingSignerSha256(this) }.getOrNull()
            runOnUiThread {
                refreshLocalMemoryUi()
                appendLog("Dictionnaires hors-ligne chargés : ${dictRepo.totalEntries} entrées.")
                if (existingSignerSha != null) {
                    appendLog("Clé signataire locale prête (SHA-256 : ${existingSignerSha.take(16)}...).")
                } else {
                    appendLog("Clé signataire RSA 2048 : générée sur l’appareil au 1er usage.")
                }
            }
        }

        val cached = licenseManager.loadCachedState()
        updateLicenseUi(cached)
        if (cached.valid) {
            refreshSessionAsync()
        }
        runSafetyCheck()
    }

    private fun buildUi() {
        val root = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#070B12"))
            isFillViewport = true
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(28))
        }

        // Header
        val title = TextView(this).apply {
            text = "AUTOPRO COCKPIT STUDIO"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#22D3EE"))
        }
        val subtitle = TextView(this).apply {
            text = "Traduction, Re-signature & Flash APK Android · Anti-Brick §3/§10 · v${BuildConfig.VERSION_NAME}"
            textSize = 12f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, dp(2), 0, dp(12))
        }
        container.addView(title)
        container.addView(subtitle)

        // Navigation Studio / Pont
        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(12))
        }
        val btnNavStudio = makeButton(getString(R.string.studio_nav_studio), "#22D3EE", "#020617").apply {
            setOnClickListener { closePontScreen() }
        }
        val btnNavPont = makeButton(getString(R.string.studio_nav_pont), "#1E293B", "#22D3EE").apply {
            setOnClickListener { openPontScreen() }
        }
        navRow.addView(btnNavStudio, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) })
        navRow.addView(btnNavPont, LinearLayout.LayoutParams(0, dp(40), 1f))
        container.addView(navRow)

        // Card 1: Licence
        val licCard = makeCard("#0F172A", "#1E293B")
        tvLicenseBadge = TextView(this).apply {
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
        }
        tvHwid = TextView(this).apply {
            textSize = 11f
            setTextColor(Color.parseColor("#94A3B8"))
            typeface = Typeface.MONOSPACE
            setPadding(0, dp(4), 0, dp(8))
        }
        etLicenseKey = EditText(this).apply {
            hint = "Collez votre clé client AutoPro DZ..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundBg("#020617", "#334155")
        }
        val licBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        btnActivate = makeButton("Activer Licence", "#FBBF24", "#020617").apply {
            setOnClickListener { activateKeyAsync() }
        }
        btnRefreshSession = makeButton("Vérifier Serveur", "#1E293B", "#22D3EE").apply {
            setOnClickListener { refreshSessionAsync() }
        }
        licBtnRow.addView(btnActivate, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(8) })
        licBtnRow.addView(btnRefreshSession, LinearLayout.LayoutParams(0, dp(44), 1f))
        licCard.addView(tvLicenseBadge)
        licCard.addView(tvHwid)
        licCard.addView(etLicenseKey)
        licCard.addView(licBtnRow)
        container.addView(licCard, cardLp())

        // Card 2: Anti-Brick Check
        val safeCard = makeCard("#0F172A", "#1E293B")
        tvSafetyStatus = TextView(this).apply {
            text = "Contrôle Anti-Brick en cours..."
            textSize = 12f
            setTextColor(Color.parseColor("#E2E8F0"))
        }
        safeCard.addView(tvSafetyStatus)
        container.addView(safeCard, cardLp())

        // Card 3: Studio APK Workflow
        workSection = makeCard("#0F172A", "#0EA5E9")
        val step1Title = TextView(this).apply {
            text = "1. Choisir un APK à traduire & signer"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(8))
        }
        val btnPickApk = makeButton("Sélectionner fichier .APK", "#22D3EE", "#020617").apply {
            setOnClickListener {
                pickApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
            }
        }
        tvSelectedApk = TextView(this).apply {
            text = "Aucun APK sélectionné."
            textSize = 12f
            setTextColor(Color.parseColor("#CBD5E1"))
            setPadding(0, dp(6), 0, dp(10))
        }

        val langLabel = TextView(this).apply {
            text = "Langue cible :"
            textSize = 12f
            setTextColor(Color.parseColor("#94A3B8"))
        }
        spinnerLang = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                TargetLang.values().map { it.label }
            )
            setBackgroundColor(Color.parseColor("#020617"))
        }
        cbCloudTranslate = CheckBox(this).apply {
            text = "Traduire aussi accueil & longs textes via Cloud AutoPro"
            isChecked = true
            textSize = 12f
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(0, dp(4), 0, dp(8))
        }
        btnTranslateSign = makeButton("2. Traduire + Aligner + Signer l'APK", "#10B981", "#020617").apply {
            setOnClickListener { runApkTranslation() }
        }
        tvBuildResult = TextView(this).apply {
            text = ""
            textSize = 12f
            setTextColor(Color.parseColor("#34D399"))
            setPadding(0, dp(8), 0, dp(4))
        }
        tvFingerprints = TextView(this).apply {
            text = ""
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#94A3B8"))
            setTextIsSelectable(true)
            visibility = View.GONE
            setPadding(0, 0, 0, dp(8))
        }

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        btnInstallApk = makeButton("Installer sur Poste", "#FBBF24", "#020617").apply {
            isEnabled = false
            alpha = 0.45f
            setOnClickListener { installSignedApk() }
        }
        btnShareWhatsapp = makeButton("Envoyer WhatsApp", "#22C55E", "#020617").apply {
            isEnabled = false
            alpha = 0.45f
            setOnClickListener { shareSignedApk() }
        }
        actionRow.addView(btnInstallApk, LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(8) })
        actionRow.addView(btnShareWhatsapp, LinearLayout.LayoutParams(0, dp(44), 1f))

        btnUninstallExisting = makeButton("Désinstaller l’application d’origine", "#F97316", "#020617").apply {
            visibility = View.GONE
            setOnClickListener { openSystemUninstallForTarget() }
        }

        val dictRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        btnImportDict = makeButton("Importer Dico (.JSON)", "#1E293B", "#22D3EE").apply {
            setOnClickListener {
                pickDictLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
            }
        }
        btnExportMissing = makeButton("Exporter Manquantes (.TSV)", "#1E293B", "#FBBF24").apply {
            isEnabled = false
            alpha = 0.45f
            setOnClickListener { shareMissingStrings() }
        }
        dictRow.addView(btnImportDict, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) })
        dictRow.addView(btnExportMissing, LinearLayout.LayoutParams(0, dp(40), 1f))

        btnExportLocalDict = makeButton("Exporter dict_local.json (mémoire Cloud)", "#1E293B", "#34D399").apply {
            isEnabled = false
            alpha = 0.45f
            setOnClickListener { shareLocalDictionary() }
        }

        val keyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        btnExportKey = makeButton("Exporter ma clé", "#1E293B", "#22D3EE").apply {
            setOnClickListener { promptExportSignerKey() }
        }
        btnImportKey = makeButton("Importer ma clé", "#1E293B", "#FBBF24").apply {
            setOnClickListener {
                pickKeyBackupLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
            }
        }
        keyRow.addView(btnExportKey, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) })
        keyRow.addView(btnImportKey, LinearLayout.LayoutParams(0, dp(40), 1f))

        workSection.addView(step1Title)
        workSection.addView(btnPickApk, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)))
        workSection.addView(tvSelectedApk)
        workSection.addView(langLabel)
        workSection.addView(spinnerLang, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)).apply { bottomMargin = dp(4) })
        workSection.addView(cbCloudTranslate)
        workSection.addView(btnTranslateSign, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)))
        workSection.addView(tvBuildResult)
        workSection.addView(tvFingerprints)
        workSection.addView(actionRow)
        workSection.addView(
            btnUninstallExisting,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)).apply { topMargin = dp(8) }
        )
        workSection.addView(dictRow)
        workSection.addView(
            btnExportLocalDict,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(40)).apply { topMargin = dp(8) }
        )
        workSection.addView(keyRow)
        container.addView(workSection, cardLp())

        // Card 4: Test connexion ADB Wi-Fi autoradio
        val adbCard = makeCard("#0F172A", "#1E293B")
        val adbTitle = TextView(this).apply {
            text = "Diagnostic Réseau Autoradio (ADB Wi-Fi :5555)"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#22D3EE"))
            setPadding(0, 0, 0, dp(6))
        }
        etAdbIp = EditText(this).apply {
            hint = "IP autoradio (ex: 192.168.43.100:5555)"
            setText("192.168.43.100:5555")
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = roundBg("#020617", "#334155")
        }
        btnPingAdb = makeButton("Tester Port ADB Wi-Fi", "#1E293B", "#22D3EE").apply {
            setOnClickListener { pingAdbWifi() }
        }
        adbCard.addView(adbTitle)
        adbCard.addView(etAdbIp)
        adbCard.addView(btnPingAdb, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)).apply { topMargin = dp(8) })
        container.addView(adbCard, cardLp())

        // Logs
        val logCard = makeCard("#020617", "#1E293B")
        tvLogs = TextView(this).apply {
            text = "Journal AutoPro Studio prêt."
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#94A3B8"))
        }
        logCard.addView(tvLogs)
        container.addView(logCard, cardLp())

        root.addView(container)
        studioView = root
        pontComposeView = ComposeView(this).apply {
            visibility = View.GONE
            setContent {
                PontScreen(onBack = { closePontScreen() })
            }
        }
        val shell = FrameLayout(this).apply {
            addView(
                studioView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                pontComposeView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
        }
        setContentView(shell)
    }

    private fun activateKeyAsync() {
        val key = etLicenseKey.text.toString().trim()
        if (key.isEmpty()) {
            appendLog("Collez votre clé client AutoPro DZ avant d'appuyer sur Activer.")
            return
        }
        btnActivate.isEnabled = false
        appendLog("Activation de la clé auprès du serveur AutoPro...")
        executor.execute {
            val state = licenseManager.activate(key)
            runOnUiThread {
                btnActivate.isEnabled = true
                updateLicenseUi(state)
                appendLog(state.statusMessage)
            }
        }
    }

    private fun refreshSessionAsync() {
        btnRefreshSession.isEnabled = false
        executor.execute {
            val globalOk = licenseManager.checkGlobalStatusEnabled()
            val state = licenseManager.checkSessionRemote().copy(globalDownloadsEnabled = globalOk)
            runOnUiThread {
                btnRefreshSession.isEnabled = true
                updateLicenseUi(state)
                appendLog(state.statusMessage)
            }
        }
    }

    private fun updateLicenseUi(state: LicenseState) {
        tvHwid.text = "ID Appareil (HWID) : ${state.hwid}"
        if (state.valid) {
            tvLicenseBadge.text = "ACTIF · ${state.clientName} (${state.tierLabel})"
            tvLicenseBadge.setTextColor(Color.parseColor("#34D399"))
            workSection.visibility = View.VISIBLE
        } else {
            tvLicenseBadge.text = "VERROUILLÉ · ${state.statusMessage}"
            tvLicenseBadge.setTextColor(Color.parseColor("#F87171"))
            workSection.visibility = View.GONE
        }
    }

    private fun runSafetyCheck() {
        val report = AntiBrickGuard.evaluate()
        if (report.safe) {
            tvSafetyStatus.text = "Anti-Brick §3/§10 : COMPATIBLE (${report.manufacturer} ${report.model} · Android ${report.androidRelease})"
            tvSafetyStatus.setTextColor(Color.parseColor("#34D399"))
        } else {
            tvSafetyStatus.text = report.blockedReason ?: "Unité bloquée par sécurité."
            tvSafetyStatus.setTextColor(Color.parseColor("#F87171"))
            btnTranslateSign.isEnabled = false
            btnTranslateSign.alpha = 0.45f
        }
    }

    private fun copyPickedApk(uri: Uri) {
        executor.execute {
            val name = resolveFileName(uri)
            val cacheDir = File(cacheDir, "studio_work").apply { mkdirs() }
            val dest = File(cacheDir, name)
            contentResolver.openInputStream(uri)?.use { ins ->
                dest.outputStream().use { out -> ins.copyTo(out) }
            }
            val inspection = PreInstallChecker.inspectPickedInputApk(this, dest)
            selectedInputApkFile = dest
            selectedOriginInspection = inspection
            runOnUiThread {
                val m = inspection.manifestInfo
                val pkgLine = m.packageName.ifBlank { "-" }
                val verLine = m.versionName.ifBlank { m.versionCode.toString() }
                val origSigner = inspection.originalSignerSha256s.firstOrNull()?.take(16)?.plus("...") ?: "-"
                val classLabel = if (inspection.isSystemBlocked) {
                    "système : ne pas re-signer"
                } else {
                    "remplaçable"
                }
                tvSelectedApk.text =
                    "APK : $name (${dest.length() / 1024} Ko)\nPaquet : $pkgLine · v$verLine · targetSdk ${m.targetSdkVersion} · Chaînes chinoises : ${inspection.chineseStringCount}\nSignataire d'origine : $origSigner · Classe : $classLabel"
                tvFingerprints.text = "APK d'origine SHA-256 : ${inspection.originalApkSha256}"
                tvFingerprints.visibility = View.VISIBLE
                btnUninstallExisting.visibility = View.GONE
                lastSignedApkFile = null
                btnInstallApk.isEnabled = false
                btnInstallApk.alpha = 0.45f
                btnShareWhatsapp.isEnabled = false
                btnShareWhatsapp.alpha = 0.45f

                if (inspection.isSystemBlocked) {
                    tvSelectedApk.setTextColor(Color.parseColor("#F87171"))
                    btnTranslateSign.isEnabled = false
                    btnTranslateSign.alpha = 0.45f
                    tvBuildResult.setTextColor(Color.parseColor("#F87171"))
                    tvBuildResult.text = inspection.systemBlockMessage ?: PreInstallChecker.SYSTEM_APP_BLOCK_MESSAGE
                    appendLog(inspection.systemBlockMessage ?: PreInstallChecker.SYSTEM_APP_BLOCK_MESSAGE)
                } else {
                    tvSelectedApk.setTextColor(Color.parseColor("#CBD5E1"))
                    val antiBrickOk = AntiBrickGuard.evaluate().safe
                    btnTranslateSign.isEnabled = antiBrickOk
                    btnTranslateSign.alpha = if (antiBrickOk) 1f else 0.45f
                    tvBuildResult.text = ""
                    appendLog("APK importé ($pkgLine v$verLine, ${inspection.chineseStringCount} chaînes chinoises, $classLabel) : $name")
                }
            }
        }
    }

    private fun runApkTranslation() {
        val input = selectedInputApkFile
        if (input == null || !input.exists()) {
            appendLog("Sélectionnez d'abord un fichier .APK.")
            return
        }
        val originCheck = selectedOriginInspection ?: PreInstallChecker.inspectPickedInputApk(this, input)
        if (originCheck.isSystemBlocked) {
            val msg = originCheck.systemBlockMessage ?: PreInstallChecker.SYSTEM_APP_BLOCK_MESSAGE
            tvBuildResult.setTextColor(Color.parseColor("#F87171"))
            tvBuildResult.text = msg
            appendLog(msg)
            return
        }
        val safety = AntiBrickGuard.evaluate()
        if (!safety.safe) {
            appendLog(safety.blockedReason ?: "Blocage anti-brick.")
            return
        }

        val lang = TargetLang.values()[spinnerLang.selectedItemPosition]
        val useCloud = cbCloudTranslate.isChecked
        lastSignedApkFile = null
        btnTranslateSign.isEnabled = false
        btnInstallApk.isEnabled = false
        btnInstallApk.alpha = 0.45f
        btnShareWhatsapp.isEnabled = false
        btnShareWhatsapp.alpha = 0.45f
        btnUninstallExisting.visibility = View.GONE
        tvBuildResult.setTextColor(Color.parseColor("#34D399"))
        tvBuildResult.text = "Traitement en cours (vérification session + traduction + signature APK)..."
        executor.execute {
            val live = licenseManager.checkSessionRemote()
            if (!live.valid) {
                runOnUiThread {
                    btnTranslateSign.isEnabled = true
                    updateLicenseUi(live)
                    tvBuildResult.text = live.statusMessage
                }
                return@execute
            }

            try {
                if (dictRepo.totalEntries == 0) {
                    dictRepo.loadFromAndroidAssets(this)
                }
                val outDir = File(filesDir, "exports").apply { mkdirs() }
                val cloudDiagFn: ((List<String>, Int, Int) -> CloudBatchOutcome)? =
                    if (useCloud && live.token.isNotBlank()) {
                        { batch, batchIdx, _ ->
                            licenseManager.translateBatchRemoteWithDiagnostics(
                                bearerToken = live.token,
                                sources = batch,
                                targetLang = lang,
                                appName = input.nameWithoutExtension,
                                isFirstCall = (batchIdx == 0)
                            )
                        }
                    } else {
                        if (useCloud && live.token.isBlank()) {
                            runOnUiThread {
                                appendLog("Cloud ignoré : jeton de session absent (réactivez votre licence).")
                            }
                        }
                        null
                    }
                val signerIdentity = DeviceSignerKeyManager.loadOrCreateSigner(this@MainActivity)
                val report = ApkPipeline.processAndSign(
                    inputApk = input,
                    workDir = outDir,
                    dict = dictRepo,
                    lang = lang,
                    signerIdentity = signerIdentity,
                    onProgress = { statusMsg ->
                        runOnUiThread {
                            tvBuildResult.text = statusMsg
                        }
                    },
                    cloudBatchDiagnosticTranslator = cloudDiagFn,
                    onLog = { logMsg ->
                        runOnUiThread {
                            appendLog(logMsg)
                        }
                    }
                )
                lastSignedApkFile = report.signedApkFile
                lastSignedPackageName = report.manifestInfo.packageName
                lastSignerSha256 = report.signerSha256
                lastMissingStringsFile = report.missingStringsFile
                val preInstallVerdict = PreInstallChecker.inspectBeforeInstall(
                    this,
                    report.signedApkFile,
                    report.signerSha256
                )
                runOnUiThread {
                    btnTranslateSign.isEnabled = true
                    val blockedSystem = preInstallVerdict is PreInstallVerdict.BlockedSystem
                    btnInstallApk.isEnabled = !blockedSystem && report.verifiedByApkVerifier && report.signedApkFile.exists()
                    btnInstallApk.alpha = if (btnInstallApk.isEnabled) 1f else 0.45f
                    btnShareWhatsapp.isEnabled = !blockedSystem && report.verifiedByApkVerifier && report.signedApkFile.exists()
                    btnShareWhatsapp.alpha = if (btnShareWhatsapp.isEnabled) 1f else 0.45f
                    val hasMissing = report.missingStringsFile != null && report.remainingUntranslatedCount > 0
                    btnExportMissing.isEnabled = hasMissing
                    btnExportMissing.alpha = if (hasMissing) 1f else 0.45f
                    refreshLocalMemoryUi()
                    val cloudNoteLine = if (report.cloudDiagnosticNote.isNotBlank()) {
                        "\nCloud : ${report.cloudDiagnosticNote}"
                    } else {
                        ""
                    }
                    val missingLine = if (report.remainingUntranslatedCount > 0) {
                        " · Restantes CJK: ${report.remainingUntranslatedCount}"
                    } else {
                        ""
                    }
                    val sigLabel = if (report.v1Signed) "v1+v2+v3" else "v2+v3"
                    val preNote = when (preInstallVerdict) {
                        is PreInstallVerdict.BlockedSystem -> {
                            tvBuildResult.setTextColor(Color.parseColor("#F87171"))
                            "\n${preInstallVerdict.message}"
                        }
                        is PreInstallVerdict.SignatureMismatchNeedsUninstall -> {
                            tvBuildResult.setTextColor(Color.parseColor("#FBBF24"))
                            btnUninstallExisting.visibility = View.VISIBLE
                            "\n${preInstallVerdict.message}"
                        }
                        is PreInstallVerdict.DowngradeBlocked -> {
                            tvBuildResult.setTextColor(Color.parseColor("#FBBF24"))
                            "\n${preInstallVerdict.message}"
                        }
                        else -> {
                            tvBuildResult.setTextColor(Color.parseColor("#34D399"))
                            btnUninstallExisting.visibility = View.GONE
                            ""
                        }
                    }
                    tvBuildResult.text =
                        "Prêt ! ${report.translatedStrings} chaînes traduites (ARSC: ${report.arscStringsTranslated} · DEX: ${report.dexStringsTranslated} · XML: ${report.xmlStringsTranslated} [${report.xmlFilesTranslated} f.] · Cloud: ${report.cloudTranslatedStrings}$missingLine) · Signé $sigLabel (minSdk ${report.minSdkVersion}, ApkVerifier OK · ${report.outputSizeBytes / 1024} Ko)$cloudNoteLine$preNote"
                    tvFingerprints.text =
                        "Empreinte SHA-256 signataire :\n${report.signerSha256}\nEmpreinte SHA-256 APK d’origine :\n${report.backupSha256}"
                    tvFingerprints.visibility = View.VISIBLE
                    appendLog(
                        "APK généré : ${report.signedApkFile.name} (${report.translatedStrings} traductions = ${report.arscStringsTranslated} ARSC + ${report.dexStringsTranslated} DEX + ${report.xmlStringsTranslated} XML, Cloud: ${report.cloudTranslatedStrings}, restantes: ${report.remainingUntranslatedCount}, ApkVerifier OK)."
                    )
                }
            } catch (exc: Exception) {
                lastSignedApkFile = null
                runOnUiThread {
                    btnTranslateSign.isEnabled = true
                    btnInstallApk.isEnabled = false
                    btnInstallApk.alpha = 0.45f
                    btnShareWhatsapp.isEnabled = false
                    btnShareWhatsapp.alpha = 0.45f
                    tvBuildResult.setTextColor(Color.parseColor("#F87171"))
                    tvBuildResult.text = "Erreur : ${exc.message}"
                    appendLog("Échec traitement APK : ${exc.message}")
                }
            }
        }
    }

    private fun installSignedApk() {
        val apk = lastSignedApkFile ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:$packageName")
            )
            startActivity(permIntent)
            appendLog("Autorisez l'installation d'applications inconnues puis réappuyez sur Installer.")
            return
        }

        val verdict = PreInstallChecker.inspectBeforeInstall(this, apk, lastSignerSha256)
        when (verdict) {
            is PreInstallVerdict.BlockedSystem -> {
                tvBuildResult.setTextColor(Color.parseColor("#F87171"))
                tvBuildResult.text = verdict.message
                appendLog(verdict.message)
                return
            }
            is PreInstallVerdict.SignatureMismatchNeedsUninstall -> {
                tvBuildResult.setTextColor(Color.parseColor("#FBBF24"))
                tvBuildResult.text = verdict.message
                btnUninstallExisting.visibility = View.VISIBLE
                appendLog(verdict.message)
                return
            }
            is PreInstallVerdict.DowngradeBlocked -> {
                tvBuildResult.setTextColor(Color.parseColor("#FBBF24"))
                tvBuildResult.text = verdict.message
                appendLog(verdict.message)
                return
            }
            is PreInstallVerdict.ReadyNewInstall,
            is PreInstallVerdict.ReadyUpdate -> Unit
        }

        btnInstallApk.isEnabled = false
        appendLog("Lancement de l'installation via PackageInstaller...")
        studioPackageInstaller.installApk(apk) { event ->
            runOnUiThread {
                when (event) {
                    is StudioInstallEvent.PendingUserAction -> {
                        startActivity(event.confirmIntent)
                    }
                    is StudioInstallEvent.Success -> {
                        btnInstallApk.isEnabled = true
                        btnUninstallExisting.visibility = View.GONE
                        tvBuildResult.setTextColor(Color.parseColor("#34D399"))
                        tvBuildResult.text = "Installation réussie !"
                        appendLog("PackageInstaller : installation réussie.")
                    }
                    is StudioInstallEvent.Failure -> {
                        btnInstallApk.isEnabled = true
                        tvBuildResult.setTextColor(Color.parseColor("#F87171"))
                        tvBuildResult.text = event.frenchMessage
                        if (event.isSignatureConflict && lastSignedPackageName.isNotBlank()) {
                            btnUninstallExisting.visibility = View.VISIBLE
                        }
                        appendLog("PackageInstaller : ${event.frenchMessage}")
                    }
                }
            }
        }
    }

    private fun openSystemUninstallForTarget() {
        val pkg = lastSignedPackageName.ifBlank {
            selectedOriginInspection?.manifestInfo?.packageName.orEmpty()
        }
        if (pkg.isBlank()) {
            appendLog("Nom de paquet introuvable pour la désinstallation.")
            return
        }
        startActivity(PreInstallChecker.openSystemUninstallDialogIntent(pkg))
    }

    override fun onDestroy() {
        studioPackageInstaller.unregisterReceiver()
        super.onDestroy()
    }

    private fun shareSignedApk() {
        val apk = lastSignedApkFile ?: return
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apk)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "Voici votre APK AutoPro Cockpit traduit & signé prêt à installer.")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(shareIntent, "Envoyer l'APK au client"))
    }

    private fun shareMissingStrings() {
        val f = lastMissingStringsFile ?: return
        if (!f.exists()) return
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/tab-separated-values"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "Chaînes chinoises manquantes au format TSV (compatible dict_tools.py merge).")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(shareIntent, "Exporter a_traduire.tsv"))
    }

    private fun refreshLocalMemoryUi() {
        val count = dictRepo.localMemoryEntryCount()
        val hasFile = dictRepo.getLocalMemoryFile()?.let { it.exists() && it.length() > 0L } == true
        val enabled = count > 0 || hasFile
        btnExportLocalDict.isEnabled = enabled
        btnExportLocalDict.alpha = if (enabled) 1f else 0.45f
        btnExportLocalDict.text = if (count > 0) {
            "Exporter dict_local.json ($count)"
        } else {
            "Exporter dict_local.json (mémoire Cloud)"
        }
    }

    private fun shareLocalDictionary() {
        executor.execute {
            runCatching {
                dictRepo.flushLearnedCache()
                val f = dictRepo.getLocalMemoryFile()
                    ?: File(File(filesDir, "dicts"), "dict_local.json")
                require(f.exists() && f.length() > 0L) { "Aucune traduction Cloud enregistrée dans dict_local.json." }
                f
            }.onSuccess { file ->
                runOnUiThread {
                    val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_TEXT, "Mémoire de traduction Cloud AutoPro Studio (dict_local.json).")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(shareIntent, "Exporter dict_local.json"))
                }
            }.onFailure { exc ->
                runOnUiThread {
                    appendLog("Export dict_local.json impossible : ${exc.message}")
                }
            }
        }
    }

    private fun importCustomDictionary(uri: Uri) {
        executor.execute {
            runCatching {
                val raw = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (dictRepo.totalEntries == 0) {
                    dictRepo.loadFromAndroidAssets(this)
                }
                val added = dictRepo.saveCustomDictionaryJson(this, raw)
                runOnUiThread {
                    appendLog("Dictionnaire personnalisé importé : +$added entrées validées (total ${dictRepo.totalEntries}).")
                }
            }.onFailure { exc ->
                runOnUiThread {
                    appendLog("Échec import dictionnaire JSON : ${exc.message}")
                }
            }
        }
    }

    private fun promptExportSignerKey() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(4))
        }
        val info = TextView(this).apply {
            text = "Choisissez une phrase secrète (6 caractères min.) pour chiffrer votre clé RSA de signature avant transfert sur un autre appareil."
            textSize = 12f
            setPadding(0, 0, 0, dp(8))
        }
        val etPass1 = EditText(this).apply {
            hint = "Phrase secrète"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        val etPass2 = EditText(this).apply {
            hint = "Confirmer la phrase secrète"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(info)
        box.addView(etPass1)
        box.addView(etPass2)

        AlertDialog.Builder(this)
            .setTitle("Exporter ma clé de signature")
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Exporter") { _, _ ->
                val p1 = etPass1.text.toString()
                val p2 = etPass2.text.toString()
                etPass1.text?.clear()
                etPass2.text?.clear()
                if (p1.length < 6) {
                    appendLog("Export clé annulé : phrase secrète trop courte (min. 6 caractères).")
                    return@setPositiveButton
                }
                if (p1 != p2) {
                    appendLog("Export clé annulé : les deux phrases secrètes ne correspondent pas.")
                    return@setPositiveButton
                }
                executor.execute {
                    runCatching {
                        DeviceSignerKeyManager.exportSignerJson(this, p1)
                    }.onSuccess { exportedJson ->
                        runOnUiThread {
                            pendingExportKeyJson = exportedJson
                            createKeyBackupLauncher.launch("autopro_signer_key.apkey")
                        }
                    }.onFailure { exc ->
                        runOnUiThread {
                            appendLog("Échec export clé : ${exc.message}")
                        }
                    }
                }
            }
            .show()
    }

    private fun writePendingExportKey(uri: Uri) {
        val json = pendingExportKeyJson ?: return
        pendingExportKeyJson = null
        executor.execute {
            runCatching {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("Impossible d’ouvrir le fichier de destination.")
            }.onSuccess {
                runOnUiThread {
                    appendLog("Clé signataire exportée et chiffrée avec succès.")
                }
            }.onFailure { exc ->
                runOnUiThread {
                    appendLog("Échec écriture sauvegarde clé : ${exc.message}")
                }
            }
        }
    }

    private fun readKeyBackupAndPromptPassphrase(uri: Uri) {
        executor.execute {
            runCatching {
                val raw = contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
                require(raw.isNotBlank()) { "Fichier de sauvegarde vide." }
                require(raw.length <= 256_000) { "Fichier de sauvegarde trop volumineux." }
                raw
            }.onSuccess { rawJson ->
                runOnUiThread {
                    promptImportPassphrase(rawJson)
                }
            }.onFailure { exc ->
                runOnUiThread {
                    appendLog("Lecture sauvegarde clé impossible : ${exc.message}")
                }
            }
        }
    }

    private fun promptImportPassphrase(rawJson: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(4))
        }
        val info = TextView(this).apply {
            text = "Entrez la phrase secrète utilisée lors de l’exportation de cette clé."
            textSize = 12f
            setPadding(0, 0, 0, dp(8))
        }
        val etPass = EditText(this).apply {
            hint = "Phrase secrète"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(info)
        box.addView(etPass)

        AlertDialog.Builder(this)
            .setTitle("Importer ma clé de signature")
            .setView(box)
            .setNegativeButton("Annuler", null)
            .setPositiveButton("Importer") { _, _ ->
                val passphrase = etPass.text.toString()
                etPass.text?.clear()
                executor.execute {
                    runCatching {
                        DeviceSignerKeyManager.importSignerJson(this, rawJson, passphrase)
                    }.onSuccess { identity ->
                        runOnUiThread {
                            lastSignerSha256 = identity.sha256Hex
                            tvFingerprints.text = "Empreinte SHA-256 signataire importée :\n${identity.sha256Hex}"
                            tvFingerprints.visibility = View.VISIBLE
                            appendLog("Clé signataire importée (SHA-256 : ${identity.sha256Hex.take(16)}...).")
                        }
                    }.onFailure { exc ->
                        runOnUiThread {
                            tvBuildResult.setTextColor(Color.parseColor("#F87171"))
                            tvBuildResult.text = "Import clé échoué : ${exc.message}"
                            appendLog("Échec import clé : ${exc.message}")
                        }
                    }
                }
            }
            .show()
    }

    private fun pingAdbWifi() {
        val raw = etAdbIp.text.toString().trim()
        val parts = raw.split(":")
        val host = parts[0].trim()
        val port = parts.getOrNull(1)?.toIntOrNull() ?: 5555
        if (host.isEmpty()) return
        appendLog("Test connexion TCP vers $host:$port...")
        executor.execute {
            val ok = adbClient.isTcpPortOpen(host, port, 3000)
            runOnUiThread {
                appendLog(
                    if (ok) "Port ADB $host:$port OUVERT : le poste voiture est prêt sur le Wi-Fi !"
                    else "Port ADB $host:$port fermé ou poste non joignable sur ce réseau."
                )
            }
        }
    }

    private fun resolveFileName(uri: Uri): String {
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                val n = cursor.getString(idx)
                if (!n.isNullOrBlank()) return n
            }
        }
        return "target_cockpit.apk"
    }

    private fun appendLog(msg: String) {
        val prev = tvLogs.text.toString()
        val lines = (prev.lines() + "• $msg").takeLast(15)
        tvLogs.text = lines.joinToString("\n")
    }

    private fun makeCard(bgHex: String, strokeHex: String): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
            background = roundBg(bgHex, strokeHex)
        }
    }

    private fun makeButton(label: String, bgHex: String, textHex: String): Button {
        return Button(this).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textHex))
            background = roundBg(bgHex, bgHex)
            gravity = Gravity.CENTER
        }
    }

    private fun roundBg(bgHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(Color.parseColor(bgHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun cardLp(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(12)
        }
    }

    private fun openPontScreen() {
        studioView.visibility = View.GONE
        pontComposeView.visibility = View.VISIBLE
        pontBackCallback.isEnabled = true
    }

    private fun closePontScreen() {
        pontBackCallback.isEnabled = false
        pontComposeView.visibility = View.GONE
        studioView.visibility = View.VISIBLE
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
