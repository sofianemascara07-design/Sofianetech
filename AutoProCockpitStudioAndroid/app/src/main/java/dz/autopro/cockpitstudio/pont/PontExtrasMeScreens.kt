package dz.autopro.cockpitstudio.pont

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dz.autopro.cockpitstudio.BuildConfig
import dz.autopro.cockpitstudio.LicenseManager
import dz.autopro.cockpitstudio.LicenseState
import dz.autopro.cockpitstudio.R
import java.io.File
import java.util.concurrent.Executors

private const val PONT_WIFI_PREFS_NAME = "pont_wifi_prefs"
private const val KEY_SAVED_HOST = "last_wifi_host"
private const val KEY_SAVED_PORT = "last_wifi_port"

@Composable
fun PontStep6Screen(
    state: PontUiState,
    formattedLogs: String,
    onViewExtrasRestore: () -> Unit,
    onNewInstall: () -> Unit,
) {
    val context = LocalContext.current
    var showLogDialog by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(id = R.string.pont_step6_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )

        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0A221A)),
            border = BorderStroke(1.dp, Color(0xFF10B981)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_step6_success),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF6EE7B7),
                )
                state.installSummary?.let { (installed, failed) ->
                    Text(
                        text = stringResource(id = R.string.pont_install_summary, installed, failed),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                    )
                }
                Text(
                    text = stringResource(id = R.string.pont_step6_restart_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFCBD5E1),
                )
            }
        }

        OutlinedButton(
            onClick = { showLogDialog = true },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text(text = stringResource(id = R.string.pont_step6_view_log))
        }

        OutlinedButton(
            onClick = onViewExtrasRestore,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text(text = stringResource(id = R.string.pont_step6_restore))
        }

        Button(
            onClick = onNewInstall,
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFF22D3EE),
                contentColor = Color(0xFF020617),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
        ) {
            Text(
                text = stringResource(id = R.string.pont_step6_new_install),
                fontWeight = FontWeight.Bold,
            )
        }
    }

    if (showLogDialog) {
        AlertDialog(
            onDismissRequest = { showLogDialog = false },
            containerColor = Color(0xFF0F172A),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFE2E8F0),
            title = { Text(text = stringResource(id = R.string.pont_log_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (formattedLogs.isBlank()) {
                        Text(
                            text = stringResource(id = R.string.pont_log_empty),
                            color = Color(0xFF94A3B8),
                        )
                    } else {
                        Text(
                            text = formattedLogs,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFE2E8F0),
                        )
                    }
                    if (copiedNotice) {
                        Text(
                            text = stringResource(id = R.string.pont_log_exported),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF6EE7B7),
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (formattedLogs.isNotBlank()) {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("pont_log", formattedLogs))
                            copiedNotice = true
                        }
                    },
                ) {
                    Text(text = stringResource(id = R.string.pont_log_export))
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogDialog = false }) {
                    Text(text = stringResource(id = R.string.pont_common_close))
                }
            },
        )
    }
}

@Composable
fun PontExtrasScreen(
    state: PontUiState,
    adbClient: AdbClient,
    backupStore: PontBackupStore,
    onOpenStoreStep: () -> Unit,
    onPickLocalApkClick: () -> Unit = {},
    onAppendLog: (String, String) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val ioExecutor = remember { Executors.newSingleThreadExecutor() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var showCableHelp by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var feedbackError by remember { mutableStateOf(false) }

    var freeSpaceKb by remember { mutableStateOf<Long?>(null) }
    var installedCount by remember { mutableStateOf<Int?>(null) }
    var systemInfo by remember { mutableStateOf<DeviceInfo?>(state.precheckEvaluation?.deviceInfo) }
    var isReadingSystem by remember { mutableStateOf(false) }

    var thirdPartyApps by remember { mutableStateOf<List<String>>(emptyList()) }
    var isLoadingApps by remember { mutableStateOf(false) }
    var pkgToUninstall by remember { mutableStateOf<String?>(null) }

    var backups by remember { mutableStateOf<List<Backup>>(emptyList()) }
    var backupToRestore by remember { mutableStateOf<Backup?>(null) }
    var backupToDelete by remember { mutableStateOf<Backup?>(null) }
    var isRestoring by remember { mutableStateOf(false) }

    val wifiPrefs = remember(context) {
        context.getSharedPreferences(PONT_WIFI_PREFS_NAME, Context.MODE_PRIVATE)
    }
    var savedEndpoint by remember {
        val h = wifiPrefs.getString(KEY_SAVED_HOST, null)
        val p = wifiPrefs.getInt(KEY_SAVED_PORT, 5555)
        mutableStateOf(if (!h.isNullOrBlank()) "$h:$p" else null)
    }
    var showForgetDialog by remember { mutableStateOf(false) }

    val isConnected = !state.connectedDeviceLabel.isNullOrBlank()
    val notConnectedMsg = stringResource(id = R.string.pont_error_not_connected)
    val pairedDeletedMsg = stringResource(id = R.string.pont_paired_deleted)
    val restoreSuccessMsg = stringResource(id = R.string.pont_restore_success)
    val exportedMsg = stringResource(id = R.string.pont_log_exported)

    LaunchedEffect(Unit) {
        ioExecutor.execute {
            val loaded = backupStore.listBackups()
            mainHandler.post { backups = loaded }
        }
    }

    val sendRemoteKey: (Int) -> Unit = { keyCode ->
        if (!isConnected) {
            feedbackMessage = notConnectedMsg
            feedbackError = true
        } else {
            ioExecutor.execute {
                val ok = adbClient.sendSafeKeyEvent(keyCode)
                mainHandler.post {
                    if (!ok) {
                        feedbackMessage = notConnectedMsg
                        feedbackError = true
                    } else {
                        feedbackError = false
                    }
                }
            }
        }
    }

    val readSystemTools: () -> Unit = {
        if (!isConnected) {
            feedbackMessage = notConnectedMsg
            feedbackError = true
        } else {
            isReadingSystem = true
            ioExecutor.execute {
                val info = adbClient.readDeviceInfo()
                val free = adbClient.getFreeSpaceKb()
                val pkgs = adbClient.countInstalledPackages()
                mainHandler.post {
                    isReadingSystem = false
                    systemInfo = info ?: systemInfo
                    freeSpaceKb = free
                    installedCount = pkgs
                    if (info == null && free == null) {
                        feedbackMessage = notConnectedMsg
                        feedbackError = true
                    }
                }
            }
        }
    }

    val readThirdPartyApps: () -> Unit = {
        if (!isConnected) {
            feedbackMessage = notConnectedMsg
            feedbackError = true
        } else {
            isLoadingApps = true
            ioExecutor.execute {
                val pkgs = adbClient.listThirdPartyPackages()
                mainHandler.post {
                    isLoadingApps = false
                    thirdPartyApps = pkgs
                    onAppendLog("EXTRAS_APPS", "${pkgs.size}")
                }
            }
        }
    }

    val diagnosticLines = remember(state, systemInfo, backups.size, savedEndpoint) {
        buildList {
            add(state.connectedDeviceLabel ?: "-")
            systemInfo?.let {
                add("${it.model} | ${it.platform} | Android ${it.androidRelease}")
            }
            savedEndpoint?.let { add(it) }
            add("${backups.size}")
            state.executionLogs.forEach { entry ->
                add("[${entry.timestampMs}] ${entry.tag}: ${entry.detail}")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0E293B)),
            border = BorderStroke(1.dp, Color(0xFF22D3EE)),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(id = R.string.pont_extras_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFE2E8F0),
                modifier = Modifier.padding(12.dp),
            )
        }

        if (!feedbackMessage.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (feedbackError) Color(0xFF2A0E14) else Color(0xFF064E3B),
                ),
                border = BorderStroke(
                    1.dp,
                    if (feedbackError) Color(0xFFEF4444) else Color(0xFF10B981),
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = feedbackMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        // Boutique d'applications
        ExtrasSectionCard(
            title = stringResource(id = R.string.pont_extras_store),
            subtitle = stringResource(id = R.string.pont_extras_store_desc),
        ) {
            Button(
                onClick = {
                    if (isConnected) {
                        onOpenStoreStep()
                    } else {
                        feedbackMessage = notConnectedMsg
                        feedbackError = true
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF22D3EE),
                    contentColor = Color(0xFF020617),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_extras_store),
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // Installer un fichier .APK reçu (local)
        ExtrasSectionCard(
            title = stringResource(id = R.string.pont_local_apk_title),
            subtitle = stringResource(id = R.string.pont_local_apk_desc),
        ) {
            OutlinedButton(
                onClick = {
                    if (isConnected) {
                        onPickLocalApkClick()
                    } else {
                        feedbackMessage = notConnectedMsg
                        feedbackError = true
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(id = R.string.pont_local_apk_pick_button),
                    color = Color(0xFF22D3EE),
                )
            }
        }

        // Guides et accessoires
        ExtrasSectionCard(
            title = stringResource(id = R.string.pont_extras_guides),
            subtitle = stringResource(id = R.string.pont_extras_guides_desc),
        ) {
            OutlinedButton(
                onClick = { showCableHelp = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(id = R.string.pont_step1_no_cable))
            }
        }

        // Télécommande du poste
        ExtrasSectionCard(
            title = stringResource(id = R.string.pont_extras_remote),
            subtitle = stringResource(id = R.string.pont_extras_remote_desc),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { sendRemoteKey(88) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(id = R.string.pont_remote_previous))
                }
                Button(
                    onClick = { sendRemoteKey(85) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF22D3EE),
                        contentColor = Color(0xFF020617),
                    ),
                    modifier = Modifier.weight(1.3f),
                ) {
                    Text(
                        text = stringResource(id = R.string.pont_remote_play_pause),
                        fontWeight = FontWeight.Bold,
                    )
                }
                OutlinedButton(
                    onClick = { sendRemoteKey(87) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(id = R.string.pont_remote_next))
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { sendRemoteKey(3) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(id = R.string.pont_remote_home))
                }
                OutlinedButton(
                    onClick = { sendRemoteKey(4) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(id = R.string.pont_remote_back))
                }
            }
        }

        // Outils système (lecture seule)
        ExtrasSectionCard(
            title = stringResource(id = R.string.pont_extras_system_tools),
            subtitle = stringResource(id = R.string.pont_extras_system_tools_desc),
        ) {
            Text(
                text = stringResource(id = R.string.pont_tools_readonly),
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF22D3EE),
            )
            Spacer(modifier = Modifier.height(8.dp))
            systemInfo?.let { info ->
                InfoRow(stringResource(id = R.string.pont_precheck_model), info.model)
                InfoRow(stringResource(id = R.string.pont_precheck_platform), info.platform)
                InfoRow(stringResource(id = R.string.pont_precheck_android), info.androidRelease)
            }
            freeSpaceKb?.let { kb ->
                val mb = PontCatalogRepository.formatMegabytes(kb * 1024L)
                InfoRow(
                    stringResource(id = R.string.pont_tools_storage),
                    stringResource(id = R.string.pont_app_size, mb),
                )
            }
            installedCount?.let { count ->
                InfoRow(stringResource(id = R.string.pont_tools_apps_count), count.toString())
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = readSystemTools,
                enabled = !isReadingSystem,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (isReadingSystem) {
                        stringResource(id = R.string.pont_precheck_running)
                    } else {
                        stringResource(id = R.string.pont_rights_refresh)
                    },
                )
            }
        }

        // Appareils jumelés
        ExtrasSectionCard(
            title = stringResource(id = R.string.pont_extras_paired),
            subtitle = stringResource(id = R.string.pont_extras_paired_desc),
        ) {
            if (savedEndpoint.isNullOrBlank()) {
                Text(
                    text = stringResource(id = R.string.pont_paired_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                )
            } else {
                Text(
                    text = savedEndpoint.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                    color = Color.White,
                )
                Text(
                    text = stringResource(id = R.string.pont_paired_direct),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF6EE7B7),
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showForgetDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(id = R.string.pont_common_delete),
                        color = Color(0xFFFCA5A5),
                    )
                }
            }
        }

        // Applications installées (tierces uniquement, confirmation obligatoire)
        ExtrasSectionCard(
            title = stringResource(id = R.string.pont_extras_installed_apps),
            subtitle = stringResource(id = R.string.pont_tools_readonly),
        ) {
            if (thirdPartyApps.isEmpty()) {
                Text(
                    text = stringResource(id = R.string.pont_catalog_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    thirdPartyApps.take(25).forEach { pkg ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = pkg,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = Color.White,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { pkgToUninstall = pkg }) {
                                Text(
                                    text = stringResource(id = R.string.pont_app_uninstall),
                                    color = Color(0xFFFCA5A5),
                                )
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = readThirdPartyApps,
                enabled = !isLoadingApps,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = if (isLoadingApps) {
                        stringResource(id = R.string.pont_common_loading)
                    } else {
                        stringResource(id = R.string.pont_rights_refresh)
                    },
                )
            }
        }

        // Sauvegardes et restauration
        ExtrasSectionCard(
            title = stringResource(id = R.string.pont_extras_backups),
            subtitle = stringResource(id = R.string.pont_restore_title),
        ) {
            if (backups.isEmpty()) {
                Text(
                    text = stringResource(id = R.string.pont_restore_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    backups.forEach { backup ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF020617)),
                            border = BorderStroke(1.dp, Color(0xFF1E293B)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = stringResource(
                                        id = R.string.pont_restore_item,
                                        backup.packageName,
                                        backup.versionName,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { backupToRestore = backup },
                                        enabled = !isRestoring,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(text = stringResource(id = R.string.pont_step6_restore))
                                    }
                                    OutlinedButton(
                                        onClick = { backupToDelete = backup },
                                        enabled = !isRestoring,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Text(
                                            text = stringResource(id = R.string.pont_common_delete),
                                            color = Color(0xFFFCA5A5),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Diagnostic de connexion & Journal
        ExtrasSectionCard(
            title = stringResource(id = R.string.pont_extras_diagnostic),
            subtitle = stringResource(id = R.string.pont_log_title),
        ) {
            if (diagnosticLines.isEmpty()) {
                Text(
                    text = stringResource(id = R.string.pont_log_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                )
            } else {
                diagnosticLines.forEach { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFFCBD5E1),
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(
                        ClipData.newPlainText("pont_diag", diagnosticLines.joinToString("\n"))
                    )
                    feedbackMessage = exportedMsg
                    feedbackError = false
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(id = R.string.pont_log_export))
            }
        }
    }

    if (showCableHelp) {
        AlertDialog(
            onDismissRequest = { showCableHelp = false },
            containerColor = Color(0xFF0F172A),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFE2E8F0),
            title = { Text(text = stringResource(id = R.string.pont_cable_help_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = stringResource(id = R.string.pont_cable_help_body))
                    Text(
                        text = stringResource(id = R.string.pont_cable_help_wifi),
                        color = Color(0xFF22D3EE),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showCableHelp = false }) {
                    Text(text = stringResource(id = R.string.pont_common_close))
                }
            },
        )
    }

    backupToRestore?.let { target ->
        AlertDialog(
            onDismissRequest = { backupToRestore = null },
            containerColor = Color(0xFF0F172A),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFE2E8F0),
            title = { Text(text = stringResource(id = R.string.pont_restore_confirm_title)) },
            text = { Text(text = stringResource(id = R.string.pont_restore_confirm_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val b = target
                        backupToRestore = null
                        if (!isConnected) {
                            feedbackMessage = notConnectedMsg
                            feedbackError = true
                        } else {
                            isRestoring = true
                            ioExecutor.execute {
                                val res = backupStore.restoreBackup(adbClient, b)
                                mainHandler.post {
                                    isRestoring = false
                                    when (res) {
                                        AdbInstallResult.Success -> {
                                            feedbackMessage = restoreSuccessMsg
                                            feedbackError = false
                                        }
                                        else -> {
                                            val detail = when (res) {
                                                AdbInstallResult.InsufficientSpace -> "storage"
                                                AdbInstallResult.SignatureConflict -> "signature"
                                                is AdbInstallResult.Failed -> res.detail
                                                else -> "-"
                                            }
                                            feedbackMessage = context.getString(R.string.pont_restore_fail, detail)
                                            feedbackError = true
                                        }
                                    }
                                }
                            }
                        }
                    }
                ) {
                    Text(text = stringResource(id = R.string.pont_common_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { backupToRestore = null }) {
                    Text(text = stringResource(id = R.string.pont_common_cancel))
                }
            },
        )
    }

    backupToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { backupToDelete = null },
            containerColor = Color(0xFF0F172A),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFE2E8F0),
            title = { Text(text = stringResource(id = R.string.pont_common_delete)) },
            text = { Text(text = stringResource(id = R.string.pont_restore_delete_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val id = target.id
                        backupToDelete = null
                        ioExecutor.execute {
                            backupStore.deleteBackup(id)
                            val updated = backupStore.listBackups()
                            mainHandler.post { backups = updated }
                        }
                    }
                ) {
                    Text(text = stringResource(id = R.string.pont_common_ok), color = Color(0xFFFCA5A5))
                }
            },
            dismissButton = {
                TextButton(onClick = { backupToDelete = null }) {
                    Text(text = stringResource(id = R.string.pont_common_cancel))
                }
            },
        )
    }

    if (showForgetDialog) {
        val label = savedEndpoint.orEmpty()
        AlertDialog(
            onDismissRequest = { showForgetDialog = false },
            containerColor = Color(0xFF0F172A),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFE2E8F0),
            title = { Text(text = stringResource(id = R.string.pont_paired_delete_title)) },
            text = { Text(text = stringResource(id = R.string.pont_paired_delete_body, label)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showForgetDialog = false
                        wifiPrefs.edit().remove(KEY_SAVED_HOST).remove(KEY_SAVED_PORT).apply()
                        AdbRsaKeyStore.deleteKeyPair(File(context.applicationContext.noBackupFilesDir, "adb_keys"))
                        savedEndpoint = null
                        feedbackMessage = pairedDeletedMsg
                        feedbackError = false
                        onAppendLog("PAIR_DEL", label)
                    }
                ) {
                    Text(text = stringResource(id = R.string.pont_common_ok), color = Color(0xFFFCA5A5))
                }
            },
            dismissButton = {
                TextButton(onClick = { showForgetDialog = false }) {
                    Text(text = stringResource(id = R.string.pont_common_cancel))
                }
            },
        )
    }

    pkgToUninstall?.let { pkg ->
        AlertDialog(
            onDismissRequest = { pkgToUninstall = null },
            containerColor = Color(0xFF0F172A),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFE2E8F0),
            title = { Text(text = stringResource(id = R.string.pont_app_uninstall)) },
            text = { Text(text = pkg, fontFamily = FontFamily.Monospace) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val target = pkg
                        pkgToUninstall = null
                        ioExecutor.execute {
                            val ok = adbClient.uninstallThirdPartyPackage(target)
                            val updated = if (ok) adbClient.listThirdPartyPackages() else thirdPartyApps
                            mainHandler.post {
                                thirdPartyApps = updated
                                onAppendLog(if (ok) "UNINSTALL_OK" else "UNINSTALL_ERR", target)
                                if (!ok) {
                                    feedbackMessage = context.getString(R.string.pont_error_unknown)
                                    feedbackError = true
                                }
                            }
                        }
                    }
                ) {
                    Text(text = stringResource(id = R.string.pont_app_uninstall), color = Color(0xFFFCA5A5))
                }
            },
            dismissButton = {
                TextButton(onClick = { pkgToUninstall = null }) {
                    Text(text = stringResource(id = R.string.pont_common_cancel))
                }
            },
        )
    }
}

@Composable
fun PontMeScreen(
    licenseManager: LicenseManager,
) {
    val context = LocalContext.current
    val ioExecutor = remember { Executors.newSingleThreadExecutor() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    var licenseState by remember { mutableStateOf<LicenseState>(licenseManager.loadCachedState()) }
    var keyInput by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var statusFeedback by remember { mutableStateOf<String?>(null) }
    var showHelpDialog by remember { mutableStateOf(false) }

    val copiedMsg = stringResource(id = R.string.pont_common_copied)
    val activatedMsg = stringResource(id = R.string.pont_license_activated)
    val invalidMsg = stringResource(id = R.string.pont_license_invalid)

    val refreshRemote: () -> Unit = {
        busy = true
        ioExecutor.execute {
            val updated = licenseManager.checkSessionRemote()
            mainHandler.post {
                busy = false
                licenseState = updated
                statusFeedback = if (updated.valid) activatedMsg else updated.statusMessage
            }
        }
    }

    val activateKey: () -> Unit = {
        val raw = keyInput.trim()
        if (raw.isNotEmpty()) {
            busy = true
            ioExecutor.execute {
                val res = licenseManager.activate(raw)
                mainHandler.post {
                    busy = false
                    licenseState = res
                    statusFeedback = if (res.valid) activatedMsg else res.statusMessage.ifBlank { invalidMsg }
                    if (res.valid) keyInput = ""
                }
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Color(0xFF22D3EE),
        unfocusedBorderColor = Color(0xFF334155),
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
        focusedContainerColor = Color(0xFF020617),
        unfocusedContainerColor = Color(0xFF020617),
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Détails des droits / Licence
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
            border = BorderStroke(1.dp, if (licenseState.valid) Color(0xFF10B981) else Color(0xFF1E293B)),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(id = R.string.pont_rights_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    TextButton(onClick = refreshRemote, enabled = !busy) {
                        Text(text = stringResource(id = R.string.pont_rights_refresh))
                    }
                }

                FeatureRightRow(
                    label = stringResource(id = R.string.pont_feature_guides),
                    badge = stringResource(id = R.string.pont_rights_free),
                    active = true,
                )
                FeatureRightRow(
                    label = stringResource(id = R.string.pont_feature_remote),
                    badge = stringResource(id = R.string.pont_rights_free),
                    active = true,
                )
                FeatureRightRow(
                    label = stringResource(id = R.string.pont_feature_paired),
                    badge = stringResource(id = R.string.pont_rights_free),
                    active = true,
                )
                FeatureRightRow(
                    label = stringResource(id = R.string.pont_feature_system_tools),
                    badge = stringResource(id = R.string.pont_rights_free),
                    active = true,
                )
                FeatureRightRow(
                    label = stringResource(id = R.string.pont_feature_store),
                    badge = stringResource(
                        id = if (licenseState.valid) R.string.pont_rights_active else R.string.pont_rights_inactive
                    ),
                    active = licenseState.valid,
                )
                FeatureRightRow(
                    label = stringResource(id = R.string.pont_feature_backups),
                    badge = stringResource(
                        id = if (licenseState.valid) R.string.pont_rights_active else R.string.pont_rights_inactive
                    ),
                    active = licenseState.valid,
                )

                Text(
                    text = if (licenseState.valid) {
                        stringResource(id = R.string.pont_rights_permanent)
                    } else {
                        stringResource(id = R.string.pont_me_license_none)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (licenseState.valid) Color(0xFF6EE7B7) else Color(0xFF94A3B8),
                )

                if (!statusFeedback.isNullOrBlank()) {
                    Text(
                        text = statusFeedback.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF22D3EE),
                    )
                }

                OutlinedTextField(
                    value = keyInput,
                    onValueChange = { keyInput = it },
                    enabled = !busy,
                    placeholder = {
                        Text(
                            text = stringResource(id = R.string.pont_me_key_hint),
                            color = Color(0xFF64748B),
                        )
                    },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )

                Button(
                    onClick = activateKey,
                    enabled = !busy && keyInput.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF10B981),
                        contentColor = Color(0xFF020617),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(id = R.string.pont_rights_activate_now),
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        // Identifiant appareil
        ExtrasSectionCard(
            title = stringResource(id = R.string.pont_me_device_id),
            subtitle = stringResource(id = R.string.pont_rights_device_code),
        ) {
            Text(
                text = licenseState.hwid,
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = FontFamily.Monospace,
                color = Color(0xFF22D3EE),
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("autopro_hwid", licenseState.hwid))
                    statusFeedback = copiedMsg
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(id = R.string.pont_me_copy_id))
            }
        }

        // Aide & À propos
        ExtrasSectionCard(
            title = stringResource(id = R.string.pont_me_about),
            subtitle = stringResource(id = R.string.pont_common_version, BuildConfig.VERSION_NAME),
        ) {
            OutlinedButton(
                onClick = { showHelpDialog = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(id = R.string.pont_me_help))
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(id = R.string.pont_consent_limits_title),
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(id = R.string.pont_consent_limits_body),
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF94A3B8),
            )
        }
    }

    if (showHelpDialog) {
        AlertDialog(
            onDismissRequest = { showHelpDialog = false },
            containerColor = Color(0xFF0F172A),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFE2E8F0),
            title = { Text(text = stringResource(id = R.string.pont_cable_help_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = stringResource(id = R.string.pont_cable_help_body))
                    Text(
                        text = stringResource(id = R.string.pont_cable_help_wifi),
                        color = Color(0xFF22D3EE),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showHelpDialog = false }) {
                    Text(text = stringResource(id = R.string.pont_common_close))
                }
            },
        )
    }
}

@Composable
private fun ExtrasSectionCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A)),
        border = BorderStroke(1.dp, Color(0xFF1E293B)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color.White,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF94A3B8),
            )
            Spacer(modifier = Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF94A3B8),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = Color.White,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun FeatureRightRow(
    label: String,
    badge: String,
    active: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFFE2E8F0),
            modifier = Modifier.weight(1f),
        )
        Text(
            text = badge,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) Color(0xFF6EE7B7) else Color(0xFF94A3B8),
            fontWeight = FontWeight.SemiBold,
        )
    }
}
