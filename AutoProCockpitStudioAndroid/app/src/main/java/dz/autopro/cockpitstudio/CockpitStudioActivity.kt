package dz.autopro.cockpitstudio

import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dz.autopro.cockpitstudio.geely.GeelyCockpitMasterController
import dz.autopro.cockpitstudio.geely.GeelyDeviceDiagnostic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class CockpitLocaleOption(
    val label: String,
    val langTag: String,
    val language: String,
    val country: String
)

private val COCKPIT_LOCALES = listOf(
    CockpitLocaleOption("Français", "fr-FR", "fr", "FR"),
    CockpitLocaleOption("English", "en-US", "en", "US"),
    CockpitLocaleOption("العربية", "ar-DZ", "ar", "DZ")
)

private val BgDark = Color(0xFF0A0F18)
private val CardDark = Color(0xFF121A28)
private val BorderDark = Color(0xFF233046)
private val AccentCyan = Color(0xFF06B6D4)
private val AccentEmerald = Color(0xFF10B981)
private val AccentAmber = Color(0xFFF59E0B)
private val AccentRed = Color(0xFFEF4444)
private val TextPrimary = Color(0xFFF1F5F9)
private val TextMuted = Color(0xFF94A3B8)

/**
 * Écran de pilotage avancé "AutoPro Cockpit Studio — Geely Master" via ADB Wi-Fi (`dadb`).
 * Permet de traduire le cockpit Flyme Auto / combiné IPK, d'installer et d'activer
 * AutoProdz Launcher Pro, et d'exécuter les commandes rapides Sunray / VHAL.
 */
class CockpitStudioActivity : ComponentActivity() {

    private lateinit var controller: GeelyCockpitMasterController
    private val logLines = mutableStateListOf<String>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        controller = GeelyCockpitMasterController(this) { msg ->
            runOnUiThread { appendLog(msg) }
        }
        appendLog("Prêt. Saisissez l'adresse IP ADB Wi-Fi du véhicule (port 5555).")

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AccentCyan,
                    background = BgDark,
                    surface = CardDark,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = BgDark) {
                    CockpitStudioScreen(
                        controller = controller,
                        logs = logLines,
                        onClearLogs = { logLines.clear() },
                        onAppendLog = ::appendLog
                    )
                }
            }
        }
    }

    private fun appendLog(message: String) {
        val stamp = timeFmt.format(Date())
        logLines.add("[$stamp] $message")
        if (logLines.size > 250) {
            logLines.removeAt(0)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        // Fermeture sécurisée de la socket ADB lors de la destruction de l'activité.
        runCatching { controller.close() }
    }
}

@Composable
private fun CockpitStudioScreen(
    controller: GeelyCockpitMasterController,
    logs: List<String>,
    onClearLogs: () -> Unit,
    onAppendLog: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val logListState = rememberLazyListState()

    var vehicleIp by remember { mutableStateOf("192.168.43.100") }
    var isConnected by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var diagnostic by remember { mutableStateOf<GeelyDeviceDiagnostic?>(null) }

    var selectedLocale by remember { mutableStateOf(COCKPIT_LOCALES.first()) }
    var selectedApkFile by remember { mutableStateOf<File?>(null) }
    var selectedApkName by remember { mutableStateOf<String?>(null) }
    var launcherPkg by remember { mutableStateOf(GeelyCockpitMasterController.DEFAULT_LAUNCHER_PACKAGE) }
    var launcherActivity by remember { mutableStateOf(GeelyCockpitMasterController.DEFAULT_LAUNCHER_ACTIVITY) }

    var screenShieldActive by remember { mutableStateOf(false) }
    var showRebootDialog by remember { mutableStateOf(false) }

    // Défilement automatique vers le dernier log en temps réel.
    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) {
            logListState.animateScrollToItem(logs.size - 1)
        }
    }

    val apkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            val result = withContext(Dispatchers.IO) {
                copyUriToCacheApk(context, uri)
            }
            result.onSuccess { (file, displayName) ->
                selectedApkFile = file
                selectedApkName = displayName
                onAppendLog("APK sélectionné : $displayName (${file.length() / 1024L} Ko)")
            }.onFailure { err ->
                onAppendLog("ERREUR lecture APK : ${err.message ?: err.javaClass.simpleName}")
            }
            isBusy = false
        }
    }

    fun runAction(block: suspend () -> Unit) {
        if (isBusy) return
        scope.launch {
            isBusy = true
            try {
                block()
            } finally {
                isConnected = controller.isConnected
                isBusy = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        // En-tête compact
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "AutoPro Cockpit Studio",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
                Text(
                    text = "Geely Coolray / Monjaro · ADB Wi-Fi :5555",
                    color = TextMuted,
                    fontSize = 12.sp
                )
            }
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.height(22.dp).width(22.dp),
                    color = AccentCyan,
                    strokeWidth = 2.dp
                )
            } else {
                Text(
                    text = if (isConnected) "● CONNECTÉ" else "○ DÉCONNECTÉ",
                    color = if (isConnected) AccentEmerald else TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Zone principale scrollable des commandes
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Bloc Connexion & Diagnostic
            StudioCard(title = "Connexion ADB Wi-Fi") {
                OutlinedTextField(
                    value = vehicleIp,
                    onValueChange = { vehicleIp = it },
                    label = { Text("IP du véhicule (port 5555)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentCyan,
                        unfocusedBorderColor = BorderDark,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    )
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            runAction {
                                val res = controller.connectAndDiagnose(vehicleIp)
                                res.onSuccess { diagnostic = it }
                                res.onFailure { diagnostic = null }
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan)
                    ) {
                        Text("Connecter & Diagnostic Boîtier", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (isConnected) {
                        OutlinedButton(
                            onClick = {
                                runAction {
                                    controller.disconnect()
                                    diagnostic = null
                                }
                            },
                            enabled = !isBusy
                        ) {
                            Text("Couper", color = AccentAmber)
                        }
                    }
                }
                diagnostic?.let { d ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "${d.manufacturer} ${d.model} · Android ${d.androidVersion} · ${d.currentLocale} · SELinux: ${d.selinuxMode}\nRAM: ${d.ramSummary} · MCU/Plateforme: ${d.mcuOrPlatform}",
                        color = AccentEmerald,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                }
            }

            // Bloc 1 : Force Traduction Complète Cockpit & IPK
            StudioCard(title = "1. Traduction Complète Cockpit & Combiné (IPK)") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    COCKPIT_LOCALES.forEach { opt ->
                        val active = selectedLocale.langTag == opt.langTag
                        OutlinedButton(
                            onClick = { selectedLocale = opt },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (active) AccentCyan.copy(alpha = 0.2f) else Color.Transparent
                            )
                        ) {
                            Text(
                                text = "${opt.label}\n${opt.langTag}",
                                fontSize = 11.sp,
                                lineHeight = 13.sp,
                                color = if (active) AccentCyan else TextMuted,
                                maxLines = 2
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        runAction {
                            controller.forceFullCockpitTranslation(
                                langTag = selectedLocale.langTag,
                                language = selectedLocale.language,
                                country = selectedLocale.country
                            )
                        }
                    },
                    enabled = isConnected && !isBusy,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald)
                ) {
                    Text(
                        text = "1. Forcer Traduction Cockpit (${selectedLocale.langTag.substringAfter('-').ifEmpty { "FR" }})",
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Bloc 2 : Installation & Activation AutoProdz Launcher Pro
            StudioCard(title = "2. Installer & Activer AutoProdz Launcher Pro") {
                OutlinedButton(
                    onClick = { apkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*")) },
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = selectedApkName?.let { "APK : $it" } ?: "Choisir le fichier APK du launcher...",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = TextPrimary
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = launcherPkg,
                        onValueChange = { launcherPkg = it },
                        label = { Text("Package", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentCyan,
                            unfocusedBorderColor = BorderDark,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                    OutlinedTextField(
                        value = launcherActivity,
                        onValueChange = { launcherActivity = it },
                        label = { Text("Activité", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentCyan,
                            unfocusedBorderColor = BorderDark,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        )
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        val file = selectedApkFile
                        if (file == null) {
                            onAppendLog("Veuillez d'abord sélectionner un fichier APK.")
                        } else {
                            runAction {
                                controller.installAndSetLauncher(
                                    apkFile = file,
                                    launcherPackage = launcherPkg,
                                    launcherActivity = launcherActivity
                                )
                            }
                        }
                    },
                    enabled = isConnected && !isBusy && selectedApkFile != null,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = AccentCyan)
                ) {
                    Text("2. Installer & Activer AutoProdz Launcher Pro", fontWeight = FontWeight.Bold)
                }
            }

            // Bloc 3 : Options Sunray / Contrôles Véhicule
            StudioCard(title = "Options Sunray / Contrôles Véhicule") {
                ActionRow(
                    leftLabel = "Débloquer VHAL (SELinux)",
                    leftEnabled = isConnected && !isBusy,
                    onLeft = { runAction { controller.unlockVehicleHardwareAccess() } },
                    rightLabel = "Caméra 360° (AVM)",
                    rightEnabled = isConnected && !isBusy,
                    onRight = { runAction { controller.toggleCamera360Avm() } }
                )
                Spacer(modifier = Modifier.height(6.dp))
                ActionRow(
                    leftLabel = "Store Toit : Ouvrir",
                    leftEnabled = isConnected && !isBusy,
                    onLeft = { runAction { controller.controlSunshade(open = true) } },
                    rightLabel = "Store Toit : Fermer",
                    rightEnabled = isConnected && !isBusy,
                    onRight = { runAction { controller.controlSunshade(open = false) } }
                )
                Spacer(modifier = Modifier.height(6.dp))
                ActionRow(
                    leftLabel = "Feux Détresse : ON",
                    leftEnabled = isConnected && !isBusy,
                    onLeft = { runAction { controller.controlHazards(on = true) } },
                    rightLabel = "Feux Détresse : OFF",
                    rightEnabled = isConnected && !isBusy,
                    onRight = { runAction { controller.controlHazards(on = false) } }
                )
                Spacer(modifier = Modifier.height(6.dp))
                ActionRow(
                    leftLabel = if (screenShieldActive) "Rallumer Écran" else "Écran Noir / Veille",
                    leftEnabled = isConnected && !isBusy,
                    onLeft = {
                        runAction {
                            val next = !screenShieldActive
                            controller.toggleScreenShield(next).onSuccess {
                                screenShieldActive = next
                            }
                        }
                    },
                    rightLabel = "Wi-Fi & Scan Rapide",
                    rightEnabled = isConnected && !isBusy,
                    onRight = { runAction { controller.enableWifiAndFastScan() } }
                )
                Spacer(modifier = Modifier.height(6.dp))
                ActionRow(
                    leftLabel = "Nettoyer RAM (Apps)",
                    leftEnabled = isConnected && !isBusy,
                    onLeft = { runAction { controller.closeAllBackgroundApps() } },
                    rightLabel = "Redémarrer Cockpit (IPK)",
                    rightEnabled = isConnected && !isBusy,
                    rightColor = AccentRed,
                    onRight = { showRebootDialog = true }
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Console de logs en temps réel fixée en bas de l'écran
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(175.dp)
                .background(Color(0xFF060A11), RoundedCornerShape(10.dp))
                .border(1.dp, BorderDark, RoundedCornerShape(10.dp))
                .padding(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "CONSOLE EN TEMPS RÉEL (${logs.size})",
                    color = AccentCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = onClearLogs) {
                    Text("Effacer", color = TextMuted, fontSize = 11.sp)
                }
            }
            LazyColumn(
                state = logListState,
                modifier = Modifier.fillMaxSize()
            ) {
                items(logs) { line ->
                    val color = when {
                        line.contains("ERREUR") -> AccentRed
                        line.contains("⚠") || line.contains("!") -> AccentAmber
                        line.contains("✓") || line.contains("Connecté") -> AccentEmerald
                        else -> TextPrimary
                    }
                    Text(
                        text = line,
                        color = color,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                        lineHeight = 14.sp
                    )
                }
            }
        }
    }

    if (showRebootDialog) {
        AlertDialog(
            onDismissRequest = { showRebootDialog = false },
            title = { Text("Redémarrer le cockpit ?") },
            text = {
                Text("L'unité centrale va redémarrer pour appliquer la langue sur le combiné IPK. La session ADB sera coupée.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRebootDialog = false
                        runAction {
                            controller.rebootHeadUnit()
                            diagnostic = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AccentRed)
                ) {
                    Text("Redémarrer")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRebootDialog = false }) {
                    Text("Annuler")
                }
            }
        )
    }
}

@Composable
private fun StudioCard(
    title: String,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CardDark, RoundedCornerShape(12.dp))
            .border(1.dp, BorderDark, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Text(
            text = title,
            color = AccentCyan,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun ActionRow(
    leftLabel: String,
    leftEnabled: Boolean,
    onLeft: () -> Unit,
    rightLabel: String,
    rightEnabled: Boolean,
    rightColor: Color = AccentCyan,
    onRight: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Button(
            onClick = onLeft,
            enabled = leftEnabled,
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E293B))
        ) {
            Text(leftLabel, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Button(
            onClick = onRight,
            enabled = rightEnabled,
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.buttonColors(containerColor = rightColor.copy(alpha = 0.85f))
        ) {
            Text(rightLabel, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private fun copyUriToCacheApk(context: android.content.Context, uri: Uri): Result<Pair<File, String>> =
    runCatching {
        val resolver = context.contentResolver
        var displayName = "launcher.apk"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val found = cursor.getString(idx)
                    if (!found.isNullOrBlank()) displayName = found
                }
            }
        }

        val target = File(context.cacheDir, "selected_launcher.apk")
        resolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Impossible d'ouvrir le flux du fichier APK sélectionné.")

        require(target.length() > 0L) { "Le fichier APK copié est vide." }
        target to displayName
    }
