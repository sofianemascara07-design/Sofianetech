package dz.autopro.cockpitstudio.geely

import android.content.Context
import dadb.AdbKeyPair
import dadb.AdbShellResponse
import dadb.Dadb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

enum class BoostStepStatus {
    RUNNING,
    SUCCESS,
    WARNING,
    SKIPPED,
    ERROR
}

/**
 * Résultat émis en temps réel à chaque étape du profil d'optimisation Flyme Auto / GKUI.
 */
data class BoostStepResult(
    val stepIndex: Int,
    val totalSteps: Int,
    val title: String,
    val status: BoostStepStatus,
    val detail: String = ""
)

/**
 * Paramètres du profil d'optimisation exécuté par `CockpitStudioBoostManager`.
 */
data class BoostConfig(
    val host: String,
    val port: Int = 5555,
    val langTag: String = "fr-FR",
    val leftHandDrive: Boolean = true,
    val panelSlots: Int = 6,
    val launcherApk: File? = null,
    val launcherPackage: String = "dz.autoprodz.launcher",
    val launcherActivity: String = "dz.autoprodz.launcher.MainActivity"
)

/**
 * Contrôleur asynchrone d'optimisation & déploiement ADB (`dev.mobile:dadb`) pour
 * AutoPro Cockpit Studio (Geely Coolray 2025-2027, Binyue L, Belgee X50+ & Super Max Android 9).
 *
 * Exécute dans l'ordre :
 * 1. Connexion ADB Wi-Fi et détection automatique du SDK (Flyme Auto >= 31 vs GKUI <= 28).
 * 2. Sauvegarde de sécurité (`getprop` + `pm list packages -f`) dans `/sdcard/AutoProBackup/`.
 * 3. Déblocage système Flyme Auto (CarPlay/AA, slots dock, volant LHD/RHD, inject safe, freeform).
 * 4. Synchronisation de la langue (`fr-FR`, `en-US`, `ar-DZ`).
 * 5. Installation silencieuse (`-r -g`), permissions critiques et définition du launcher par défaut.
 */
class CockpitStudioBoostManager(context: Context) {

    private val appContext = context.applicationContext

    private fun loadOrCreateKeyPair(): AdbKeyPair {
        val keyDir = File(appContext.filesDir, KEY_DIR_NAME).apply { if (!exists()) mkdirs() }
        val priv = File(keyDir, PRIVATE_KEY_FILE)
        val pub = File(keyDir, PUBLIC_KEY_FILE)
        if (!priv.exists() || !pub.exists() || priv.length() == 0L || pub.length() == 0L) {
            AdbKeyPair.generate(priv, pub)
            priv.setReadable(false, false)
            priv.setReadable(true, true)
        }
        return AdbKeyPair.read(priv, pub)
    }

    /**
     * Exécute le profil complet sur `Dispatchers.IO` en émettant un `Flow<BoostStepResult>`.
     */
    fun runFullBoost(config: BoostConfig): Flow<BoostStepResult> = flow {
        val total = 5
        val host = config.host.trim()

        if (!HOST_REGEX.matches(host) || config.port !in 1..65535) {
            emit(BoostStepResult(1, total, "Validation paramètres", BoostStepStatus.ERROR, "Hôte ou port invalide : $host:${config.port}"))
            return@flow
        }
        if (!LOCALE_REGEX.matches(config.langTag.trim())) {
            emit(BoostStepResult(1, total, "Validation langue", BoostStepStatus.ERROR, "Code langue invalide : ${config.langTag}"))
            return@flow
        }
        if (!PACKAGE_REGEX.matches(config.launcherPackage.trim())) {
            emit(BoostStepResult(1, total, "Validation package", BoostStepStatus.ERROR, "Package invalide : ${config.launcherPackage}"))
            return@flow
        }
        if (!ACTIVITY_REGEX.matches(config.launcherActivity.trim())) {
            emit(BoostStepResult(1, total, "Validation activité", BoostStepStatus.ERROR, "Activité invalide : ${config.launcherActivity}"))
            return@flow
        }

        var client: Dadb? = null
        try {
            // Étape 1 : Connexion TCP + ADB `dadb` et détection de la plateforme
            emit(BoostStepResult(1, total, "Connexion ADB", BoostStepStatus.RUNNING, "Connexion vers $host:${config.port}..."))
            Socket().use { probe ->
                probe.connect(InetSocketAddress(host, config.port), TCP_PROBE_TIMEOUT_MS)
            }
            client = Dadb.create(host, config.port, loadOrCreateKeyPair())
            val sdk = client.shell("getprop ro.build.version.sdk").allOutput.trim().toIntOrNull() ?: 0
            val model = client.shell("getprop ro.product.model").allOutput.trim().ifEmpty { "Inconnu" }
            val modeLabel = if (sdk >= 31) "Flyme Auto (SDK $sdk)" else "GKUI / Android Legacy (SDK $sdk)"
            emit(BoostStepResult(1, total, "Connexion ADB", BoostStepStatus.SUCCESS, "$model · $modeLabel"))

            // Étape 2 : Sauvegarde de sécurité avant toute modification
            emit(BoostStepResult(2, total, "Sauvegarde de sécurité", BoostStepStatus.RUNNING, "Export vers $BACKUP_REMOTE_DIR..."))
            val backupCmd = "mkdir -p $BACKUP_REMOTE_DIR && " +
                "getprop > $BACKUP_REMOTE_DIR/system_props.txt && " +
                "pm list packages -f > $BACKUP_REMOTE_DIR/packages_list.txt"
            val backupRes = safeShell(client, backupCmd)
            emit(
                if (backupRes != null && backupRes.exitCode == 0) {
                    BoostStepResult(2, total, "Sauvegarde de sécurité", BoostStepStatus.SUCCESS, "system_props.txt & packages_list.txt sauvegardés.")
                } else {
                    BoostStepResult(2, total, "Sauvegarde de sécurité", BoostStepStatus.WARNING, backupRes?.allOutput?.trim().orEmpty().ifEmpty { "Sauvegarde partielle" })
                }
            )

            // Étape 3 : Déblocage système Flyme Auto / fenêtres libres
            emit(BoostStepResult(3, total, "Déblocage système", BoostStepStatus.RUNNING, "Application des propriétés cockpit..."))
            val rudderVal = if (config.leftHandDrive) 0 else 1
            val slots = config.panelSlots.coerceIn(4, 10)
            val tweakCommands = buildList {
                if (sdk >= 31) {
                    add("setprop persist.cpaa.enable 1" to "CarPlay / AA")
                    add("setprop persist.sys.coolray_panel_slots $slots" to "Slots dock ($slots)")
                    add("setprop persist.sys.car.LR.RUDDER $rudderVal" to "Position volant ($rudderVal)")
                    add("setprop persist.sys.flyme_inject_safe 1" to "flyme_inject_safe")
                }
                add("settings put global enable_freeform_support 1" to "Fenêtres libres")
                add("settings put global force_resizable_activities 1" to "Redimensionnement forcé")
            }
            val tweakReport = runBatch(client, tweakCommands)
            emit(
                BoostStepResult(
                    3,
                    total,
                    "Déblocage système",
                    if (tweakReport.failed == 0) BoostStepStatus.SUCCESS else BoostStepStatus.WARNING,
                    "${tweakReport.succeeded}/${tweakCommands.size} réglages appliqués" +
                        if (tweakReport.warnings.isNotEmpty()) " (${tweakReport.warnings.joinToString(", ")})" else ""
                )
            )

            // Étape 4 : Synchronisation de la langue système
            val langTag = config.langTag.trim()
            emit(BoostStepResult(4, total, "Langue système", BoostStepStatus.RUNNING, "Passage en $langTag..."))
            val langReport = runBatch(
                client,
                listOf(
                    "setprop persist.sys.locale $langTag" to "persist.sys.locale",
                    "settings put system system_locales $langTag" to "system_locales"
                )
            )
            emit(
                BoostStepResult(
                    4,
                    total,
                    "Langue système",
                    if (langReport.failed == 0) BoostStepStatus.SUCCESS else BoostStepStatus.WARNING,
                    "Locale $langTag : ${langReport.succeeded}/2 appliqués"
                )
            )

            // Étape 5 : Installation silencieuse, permissions et activation du launcher
            val apk = config.launcherApk
            if (apk == null || !apk.isFile || apk.length() <= 0L) {
                emit(BoostStepResult(5, total, "Installation Launcher", BoostStepStatus.SKIPPED, "Aucun fichier APK fourni."))
            } else {
                emit(BoostStepResult(5, total, "Installation Launcher", BoostStepStatus.RUNNING, "Installation de ${apk.name}..."))
                client.install(apk, "-r", "-g")

                val pkg = config.launcherPackage.trim()
                val act = config.launcherActivity.trim()
                val component = if (act.startsWith("$pkg/")) act else "$pkg/$act"
                val permReport = runBatch(
                    client,
                    listOf(
                        "pm grant $pkg android.permission.WRITE_SECURE_SETTINGS" to "WRITE_SECURE_SETTINGS",
                        "pm grant $pkg android.permission.ACCESS_FINE_LOCATION" to "ACCESS_FINE_LOCATION",
                        "pm grant $pkg android.permission.BLUETOOTH_CONNECT" to "BLUETOOTH_CONNECT",
                        "pm grant $pkg android.permission.RECORD_AUDIO" to "RECORD_AUDIO",
                        "appops set $pkg SYSTEM_ALERT_WINDOW allow" to "SYSTEM_ALERT_WINDOW",
                        "appops set $pkg WRITE_SETTINGS allow" to "WRITE_SETTINGS",
                        "cmd package set-home-activity $component" to "set-home-activity",
                        "am start -n $component" to "Lancement accueil"
                    )
                )
                emit(
                    BoostStepResult(
                        5,
                        total,
                        "Installation Launcher",
                        if (permReport.failed == 0) BoostStepStatus.SUCCESS else BoostStepStatus.WARNING,
                        "APK installé · ${permReport.succeeded}/8 permissions & activation OK"
                    )
                )
            }
        } catch (e: Exception) {
            emit(
                BoostStepResult(
                    stepIndex = total,
                    totalSteps = total,
                    title = "Profil Boost interrompu",
                    status = BoostStepStatus.ERROR,
                    detail = e.message ?: e.javaClass.simpleName
                )
            )
        } finally {
            runCatching { client?.close() }
        }
    }.flowOn(Dispatchers.IO)

    private data class BatchReport(
        val succeeded: Int,
        val failed: Int,
        val warnings: List<String>
    )

    private fun runBatch(client: Dadb, commands: List<Pair<String, String>>): BatchReport {
        var ok = 0
        var ko = 0
        val warnings = mutableListOf<String>()
        for ((cmd, label) in commands) {
            val res = safeShell(client, cmd)
            val output = res?.allOutput?.trim().orEmpty().lowercase()
            val failed = res == null ||
                res.exitCode != 0 ||
                output.contains("permission denied") ||
                output.contains("securityexception") ||
                output.contains("failed")
            if (failed) {
                ko++
                warnings.add(label)
            } else {
                ok++
            }
        }
        return BatchReport(ok, ko, warnings)
    }

    private fun safeShell(client: Dadb, command: String): AdbShellResponse? = try {
        client.shell(command)
    } catch (_: Throwable) {
        null
    }

    companion object {
        private const val TCP_PROBE_TIMEOUT_MS = 5_000
        private const val KEY_DIR_NAME = "dadb_geely_keys"
        private const val PRIVATE_KEY_FILE = "adbkey"
        private const val PUBLIC_KEY_FILE = "adbkey.pub"
        private const val BACKUP_REMOTE_DIR = "/sdcard/AutoProBackup"

        private val HOST_REGEX = Regex("""^[a-zA-Z0-9.\-]{3,64}$""")
        private val LOCALE_REGEX = Regex("""^[a-z]{2,3}(-[A-Z]{2})?$""")
        private val PACKAGE_REGEX = Regex("""^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$""")
        private val ACTIVITY_REGEX = Regex("""^[a-zA-Z0-9_./]+$""")
    }
}

// ============================================================================================
// EXEMPLE D'APPEL DEPUIS UNE ACTIVITY / VIEWMODEL (Jetpack Compose)
// ============================================================================================
// val boostManager = remember { CockpitStudioBoostManager(context) }
// val scope = rememberCoroutineScope()
//
// fun startBoost(ip: String, apkFile: File?) {
//     scope.launch {
//         boostManager.runFullBoost(
//             BoostConfig(
//                 host = ip,
//                 port = 5555,
//                 langTag = "fr-FR",
//                 leftHandDrive = true,
//                 panelSlots = 6,
//                 launcherApk = apkFile
//             )
//         ).collect { step ->
//             // step.stepIndex / step.totalSteps, step.title, step.status, step.detail
//             appendLog("[${step.stepIndex}/${step.totalSteps}] ${step.title} : ${step.status} - ${step.detail}")
//         }
//     }
// }
