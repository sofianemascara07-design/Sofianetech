package dz.autopro.cockpitstudio

import android.content.Context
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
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
import dz.autopro.cockpitstudio.pack.CommunityPack
import dz.autopro.cockpitstudio.pack.CommunityPackEngine
import dz.autopro.cockpitstudio.pack.CommunityPackParser
import dz.autopro.cockpitstudio.pack.PackDeviceInfo
import dz.autopro.cockpitstudio.pack.PackModule
import dz.autopro.cockpitstudio.pack.PackModuleType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val PackBgDark = Color(0xFF0A0F18)
private val PackCardDark = Color(0xFF121A28)
private val PackBorderDark = Color(0xFF233046)
private val PackCyan = Color(0xFF06B6D4)
private val PackEmerald = Color(0xFF10B981)
private val PackAmber = Color(0xFFF59E0B)
private val PackRed = Color(0xFFEF4444)
private val PackTextPrimary = Color(0xFFF1F5F9)
private val PackTextMuted = Color(0xFF94A3B8)

/**
 * Interface graphique modulaire "Community Pack" (`pack.json`) basée sur `dadb`.
 * Affiche chaque module (`overlay`, `priv-app`, `user-app`), son bouton d'installation,
 * la barre de progression globale, la gestion de sauvegarde et le bouton Rollback.
 */
class CommunityPackActivity : ComponentActivity() {

    private lateinit var engine: CommunityPackEngine
    private val logs = mutableStateListOf<String>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    private var progressValue by mutableFloatStateOf(0f)
    private var progressLabel by mutableStateOf("En attente de connexion")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        engine = CommunityPackEngine(
            context = this,
            onLog = { msg -> runOnUiThread { appendLog(msg) } },
            onProgress = { pct, label ->
                runOnUiThread {
                    progressValue = pct.coerceIn(0f, 1f)
                    progressLabel = label
                }
            }
        )

        val initialPack = runCatching {
            val raw = resources.openRawResource(R.raw.community_pack).bufferedReader().use { it.readText() }
            CommunityPackParser.parse(raw)
        }.onFailure { err ->
            appendLog("ERREUR chargement pack.json intégré : ${err.message}")
        }.getOrNull()

        appendLog("Moteur Community Pack prêt. Chargez un APK par module ou importez un pack.json.")

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = PackCyan,
                    background = PackBgDark,
                    surface = PackCardDark,
                    onBackground = PackTextPrimary,
                    onSurface = PackTextPrimary
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = PackBgDark) {
                    CommunityPackScreen(
                        engine = engine,
                        initialPack = initialPack,
                        progress = progressValue,
                        progressLabel = progressLabel,
                        logs = logs,
                        onClearLogs = { logs.clear() },
                        onAppendLog = ::appendLog
                    )
                }
            }
        }
    }

    private fun appendLog(message: String) {
        logs.add("[${timeFmt.format(Date())}] $message")
        if (logs.size > 250) logs.removeAt(0)
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching { engine.close() }
    }
}

@Composable
private fun CommunityPackScreen(
    engine: CommunityPackEngine,
    initialPack: CommunityPack?,
    progress: Float,
    progressLabel: String,
    logs: List<String>,
    onClearLogs: () -> Unit,
    onAppendLog: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val logListState = rememberLazyListState()

    var pack by remember { mutableStateOf(initialPack) }
    var selectedTargetIndex by remember { mutableIntStateOf(0) }
    var vehicleIp by remember { mutableStateOf("192.168.43.100") }
    var isConnected by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var deviceInfo by remember { mutableStateOf<PackDeviceInfo?>(null) }

    // Map moduleId -> fichier APK local choisi ou trouvé automatiquement dans filesDir/community_packs/
    val selectedApks = remember { mutableStateMapOf<String, File>() }
    val selectedApkNames = remember { mutableStateMapOf<String, String>() }
    var backupRefreshTick by remember { mutableIntStateOf(0) }

    var pendingModuleForApkPick by remember { mutableStateOf<PackModule?>(null) }
    var confirmPrivInstall by remember { mutableStateOf<Pair<PackModule, File>?>(null) }
    var confirmPrivRollback by remember { mutableStateOf<PackModule?>(null) }

    val target = pack?.targets?.getOrNull(selectedTargetIndex) ?: pack?.targets?.firstOrNull()

    // Auto-détection d'éventuels APK déjà placés dans `filesDir/community_packs/<module.file>`
    LaunchedEffect(target) {
        target?.modules?.forEach { mod ->
            if (mod.id !in selectedApks) {
                val autoFile = File(engine.localPacksDir, mod.file)
                if (autoFile.isFile && autoFile.length() > 0L) {
                    selectedApks[mod.id] = autoFile
                    selectedApkNames[mod.id] = autoFile.name
                }
            }
        }
    }

    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) logListState.animateScrollToItem(logs.size - 1)
    }

    val packJsonPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)
                        ?.bufferedReader()
                        ?.use { it.readText() }
                        ?: throw IllegalStateException("Flux pack.json illisible.")
                    CommunityPackParser.parse(text)
                }
            }
            res.onSuccess { loaded ->
                pack = loaded
                selectedTargetIndex = 0
                selectedApks.clear()
                selectedApkNames.clear()
                onAppendLog("Pack importé : ${loaded.studio} v${loaded.version} (${loaded.targets.size} cible(s)).")
            }.onFailure { err ->
                onAppendLog("ERREUR import pack.json : ${err.message}")
            }
            isBusy = false
        }
    }

    val moduleApkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val mod = pendingModuleForApkPick
        pendingModuleForApkPick = null
        if (uri == null || mod == null) return@rememberLauncherForActivityResult
        scope.launch {
            isBusy = true
            val res = withContext(Dispatchers.IO) {
                copyUriToPackCache(context, uri, mod.id)
            }
            res.onSuccess { (file, name) ->
                selectedApks[mod.id] = file
                selectedApkNames[mod.id] = name
                onAppendLog("APK prêt pour « ${mod.title} » : $name (${file.length() / 1024L} Ko)")
            }.onFailure { err ->
                onAppendLog("ERREUR lecture APK (${mod.title}) : ${err.message}")
            }
            isBusy = false
        }
    }

    fun runBusy(action: suspend () -> Unit) {
        if (isBusy) return
        scope.launch {
            isBusy = true
            try {
                action()
            } finally {
                isConnected = engine.isConnected
                backupRefreshTick++
                isBusy = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // En-tête
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pack?.studio ?: "AutoPro Community Pack",
                    color = PackTextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Pack v${pack?.version ?: "—"} · ${target?.name ?: "Aucune cible"}",
                    color = PackTextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = if (isConnected) "● CONNECTÉ" else "○ HORS LIGNE",
                color = if (isConnected) PackEmerald else PackTextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }

        // Connexion ADB + import pack.json
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(PackCardDark, RoundedCornerShape(10.dp))
                .border(1.dp, PackBorderDark, RoundedCornerShape(10.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = vehicleIp,
                    onValueChange = { vehicleIp = it },
                    label = { Text("IP véhicule (:5555)", fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = PackCyan,
                        unfocusedBorderColor = PackBorderDark,
                        focusedTextColor = PackTextPrimary,
                        unfocusedTextColor = PackTextPrimary
                    )
                )
                Button(
                    onClick = {
                        runBusy {
                            engine.connectAndIdentify(vehicleIp, target = target)
                                .onSuccess { deviceInfo = it }
                                .onFailure { deviceInfo = null }
                        }
                    },
                    enabled = !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = PackCyan)
                ) {
                    Text(if (isConnected) "Revérifier" else "Connecter", fontSize = 12.sp)
                }
            }

            deviceInfo?.let { info ->
                Text(
                    text = "${info.model} · Android ${info.androidVersion} · ${info.firmware} · " +
                        if (info.isCompatible) "Compatible ✓" else "Préfixe inattendu ⚠",
                    color = if (info.isCompatible) PackEmerald else PackAmber,
                    fontSize = 11.sp
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { packJsonPicker.launch(arrayOf("application/json", "*/*")) },
                    enabled = !isBusy,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Importer pack.json", fontSize = 11.sp, color = PackCyan)
                }
                if (isConnected) {
                    OutlinedButton(
                        onClick = {
                            runBusy {
                                engine.disconnect()
                                deviceInfo = null
                            }
                        },
                        enabled = !isBusy
                    ) {
                        Text("Couper", fontSize = 11.sp, color = PackAmber)
                    }
                }
            }
        }

        // Sélecteur de cible si le pack contient plusieurs véhicules
        val targetsList = pack?.targets.orEmpty()
        if (targetsList.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                targetsList.forEachIndexed { idx, t ->
                    val active = idx == selectedTargetIndex
                    OutlinedButton(
                        onClick = { selectedTargetIndex = idx },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (active) PackCyan.copy(alpha = 0.2f) else Color.Transparent
                        )
                    ) {
                        Text(
                            text = t.id,
                            fontSize = 10.sp,
                            color = if (active) PackCyan else PackTextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Barre de progression globale
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(PackCardDark, RoundedCornerShape(8.dp))
                .border(1.dp, PackBorderDark, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = progressLabel,
                    color = PackTextPrimary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${(progress * 100f).toInt()}%",
                    color = PackCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
                color = if (progress >= 1f) PackEmerald else PackCyan,
                trackColor = Color(0xFF1E293B)
            )
        }

        // Liste des modules du pack.json
        val modules = target?.modules.orEmpty()
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(modules, key = { it.id }) { mod ->
                val pickedFile = selectedApks[mod.id]
                val pickedName = selectedApkNames[mod.id]
                val hasBackup = remember(mod.targetPackage, backupRefreshTick) {
                    engine.findBackupFile(mod.targetPackage) != null
                }
                ModuleCard(
                    module = mod,
                    pickedApkName = pickedName,
                    hasBackup = hasBackup,
                    isConnected = isConnected,
                    isBusy = isBusy,
                    onPickApk = {
                        pendingModuleForApkPick = mod
                        moduleApkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*"))
                    },
                    onInstall = {
                        val file = pickedFile
                        if (file == null) {
                            onAppendLog("Choisissez d'abord le fichier APK local pour « ${mod.title} ».")
                        } else if (mod.type == PackModuleType.PRIV_APP) {
                            confirmPrivInstall = mod to file
                        } else {
                            runBusy { engine.installModule(mod, file) }
                        }
                    },
                    onRollback = {
                        if (mod.type == PackModuleType.PRIV_APP) {
                            confirmPrivRollback = mod
                        } else {
                            runBusy { engine.rollbackModule(mod) }
                        }
                    }
                )
            }
        }

        // Console de logs en temps réel
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .background(Color(0xFF060A11), RoundedCornerShape(10.dp))
                .border(1.dp, PackBorderDark, RoundedCornerShape(10.dp))
                .padding(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "JOURNAL (${logs.size})",
                    color = PackCyan,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = onClearLogs) {
                    Text("Effacer", color = PackTextMuted, fontSize = 10.5.sp)
                }
            }
            LazyColumn(state = logListState, modifier = Modifier.fillMaxSize()) {
                items(logs) { line ->
                    val col = when {
                        line.contains("ERREUR") -> PackRed
                        line.contains("⚠") || line.contains("!") -> PackAmber
                        line.contains("✓") -> PackEmerald
                        else -> PackTextPrimary
                    }
                    Text(
                        text = line,
                        color = col,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        lineHeight = 13.sp
                    )
                }
            }
        }
    }

    // Confirmation obligatoire avant tout remplacement `/system/priv-app`
    confirmPrivInstall?.let { (mod, file) ->
        AlertDialog(
            onDismissRequest = { confirmPrivInstall = null },
            title = { Text("Remplacer un APK système ?") },
            text = {
                Text(
                    "Module : ${mod.title}\nDestination : ${mod.systemPath}\n\n" +
                        "Une sauvegarde automatique de ${mod.targetPackage} sera créée avant toute écriture. " +
                        "Ne coupez pas le contact pendant l'opération."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmPrivInstall = null
                        runBusy { engine.installModule(mod, file) }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PackAmber)
                ) {
                    Text("Sauvegarder & Installer", color = Color(0xFF020617), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmPrivInstall = null }) {
                    Text("Annuler")
                }
            }
        )
    }

    // Confirmation Rollback système
    confirmPrivRollback?.let { mod ->
        AlertDialog(
            onDismissRequest = { confirmPrivRollback = null },
            title = { Text("Restaurer l'APK d'origine ?") },
            text = {
                Text(
                    "La sauvegarde locale de ${mod.targetPackage} va être réinjectée dans ${mod.systemPath} " +
                        "avec redémarrage optionnel du cockpit."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmPrivRollback = null
                        runBusy {
                            engine.rollbackModule(mod, rebootAfterPrivApp = true)
                            deviceInfo = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = PackRed)
                ) {
                    Text("Restaurer & Redémarrer")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        confirmPrivRollback = null
                        runBusy { engine.rollbackModule(mod, rebootAfterPrivApp = false) }
                    }
                ) {
                    Text("Restaurer sans redémarrer")
                }
            }
        )
    }
}

@Composable
private fun ModuleCard(
    module: PackModule,
    pickedApkName: String?,
    hasBackup: Boolean,
    isConnected: Boolean,
    isBusy: Boolean,
    onPickApk: () -> Unit,
    onInstall: () -> Unit,
    onRollback: () -> Unit
) {
    val badgeColor = when (module.type) {
        PackModuleType.OVERLAY -> PackEmerald
        PackModuleType.PRIV_APP -> PackAmber
        PackModuleType.USER_APP -> PackCyan
    }
    val canRollback = isConnected && !isBusy && (module.type != PackModuleType.PRIV_APP || hasBackup)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PackCardDark, RoundedCornerShape(12.dp))
            .border(1.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = module.type.badgeLabel,
                color = badgeColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold
            )
            if (module.type == PackModuleType.PRIV_APP) {
                Text(
                    text = if (hasBackup) "Sauvegarde OK" else "Aucune sauvegarde",
                    color = if (hasBackup) PackEmerald else PackTextMuted,
                    fontSize = 10.sp
                )
            }
        }
        Text(
            text = module.title,
            color = PackTextPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Cible : ${module.targetPackage}" +
                (module.overlayPackage?.let { "\nOverlay : $it" } ?: "") +
                (module.systemPath?.let { "\nSystème : $it" } ?: "") +
                "\nFichier : ${module.file}",
            color = PackTextMuted,
            fontSize = 11.sp,
            lineHeight = 14.sp
        )

        OutlinedButton(
            onClick = onPickApk,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = pickedApkName?.let { "APK : $it" } ?: "Sélectionner l'APK local...",
                color = if (pickedApkName != null) PackEmerald else PackTextPrimary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = onInstall,
                enabled = isConnected && !isBusy && pickedApkName != null,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = badgeColor)
            ) {
                Text(
                    text = "Installer",
                    color = Color(0xFF020617),
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
            OutlinedButton(
                onClick = onRollback,
                enabled = canRollback,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "Rollback",
                    color = if (canRollback) PackRed else PackTextMuted,
                    fontSize = 12.sp
                )
            }
        }
    }
}

private fun copyUriToPackCache(context: Context, uri: Uri, moduleId: String): Result<Pair<File, String>> =
    runCatching {
        val resolver = context.contentResolver
        var displayName = "$moduleId.apk"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    val found = cursor.getString(idx)
                    if (!found.isNullOrBlank()) displayName = found
                }
            }
        }
        val safeId = moduleId.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dir = File(context.cacheDir, "community_pack_apks").apply { mkdirs() }
        val target = File(dir, "$safeId.apk")
        resolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: throw IllegalStateException("Impossible d'ouvrir le fichier sélectionné.")
        require(target.length() > 0L) { "Fichier APK vide." }
        target to displayName
    }
