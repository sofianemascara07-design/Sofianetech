package dz.autopro.cockpitstudio.geely

import android.content.Context
import dadb.AdbKeyPair
import dadb.AdbShellResponse
import dadb.Dadb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Résumé diagnostique retourné après connexion ADB Wi-Fi à un boîtier Geely (ECARX / Flyme Auto).
 */
data class GeelyDeviceDiagnostic(
    val host: String,
    val port: Int,
    val model: String,
    val manufacturer: String,
    val androidVersion: String,
    val currentLocale: String,
    val selinuxMode: String,
    val mcuOrPlatform: String,
    val hasAvmService: Boolean,
    val hasBacklightNode: Boolean,
    val ramSummary: String
)

/**
 * Contrôleur principal ADB réseau (`dadb`) pour configurer, traduire et piloter des cockpits
 * Geely (Coolray SX11A5, Monjaro FS11A3, Coolray Super Max — Flyme Auto / ECARX) via Wi-Fi :5555,
 * sans PC ni root sur le smartphone.
 *
 * Toutes les opérations s'exécutent sur `Dispatchers.IO`, sont protégées par un `Mutex`,
 * valident les entrées shell contre toute injection, et ferment proprement les sockets ADB.
 */
class GeelyCockpitMasterController(
    context: Context,
    private val onLog: (String) -> Unit
) : Closeable {

    private val appContext = context.applicationContext
    private val mutex = Mutex()

    @Volatile
    private var dadb: Dadb? = null

    @Volatile
    private var connectedHost: String? = null

    @Volatile
    private var connectedPort: Int = DEFAULT_ADB_PORT

    val isConnected: Boolean
        get() = dadb != null

    val activeEndpoint: String?
        get() = connectedHost?.let { "$it:$connectedPort" }

    /**
     * Charge la paire de clés RSA ADB depuis `context.filesDir` ou la génère si absente.
     */
    private fun loadOrCreateKeyPair(): AdbKeyPair {
        val keyDir = File(appContext.filesDir, KEY_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }
        val privateKeyFile = File(keyDir, PRIVATE_KEY_FILE)
        val publicKeyFile = File(keyDir, PUBLIC_KEY_FILE)

        if (!privateKeyFile.exists() || !publicKeyFile.exists() ||
            privateKeyFile.length() == 0L || publicKeyFile.length() == 0L
        ) {
            log("Génération de la paire de clés RSA ADB dans ${keyDir.name}...")
            AdbKeyPair.generate(privateKeyFile, publicKeyFile)
            privateKeyFile.setReadable(false, false)
            privateKeyFile.setReadable(true, true)
            log("Clés RSA ADB générées avec succès.")
        } else {
            log("Clés RSA ADB existantes chargées.")
        }
        return AdbKeyPair.read(privateKeyFile, publicKeyFile)
    }

    /**
     * Établit une connexion ADB Wi-Fi sécurisée vers `ip:port` et exécute un diagnostic rapide.
     */
    suspend fun connectAndDiagnose(
        rawIp: String,
        port: Int = DEFAULT_ADB_PORT
    ): Result<GeelyDeviceDiagnostic> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val host = rawIp.trim()
            if (!HOST_REGEX.matches(host)) {
                val msg = "Adresse IP ou hôte invalide : « $host »."
                log("ERREUR : $msg")
                return@withLock Result.failure(IllegalArgumentException(msg))
            }
            if (port !in 1..65535) {
                val msg = "Port ADB invalide : $port (attendu 1..65535)."
                log("ERREUR : $msg")
                return@withLock Result.failure(IllegalArgumentException(msg))
            }

            closeInternal()
            log("Vérification TCP vers $host:$port...")

            try {
                Socket().use { probe ->
                    probe.connect(InetSocketAddress(host, port), TCP_PROBE_TIMEOUT_MS)
                }
            } catch (e: Exception) {
                val msg = "Port $host:$port injoignable (${e.message ?: "timeout"}). Vérifiez le Wi-Fi et l'ADB réseau du véhicule."
                log("ERREUR : $msg")
                return@withLock Result.failure(e)
            }

            return@withLock try {
                val keyPair = loadOrCreateKeyPair()
                log("Connexion ADB `dadb` vers $host:$port...")
                val client = Dadb.create(host, port, keyPair)

                // Validation immédiate de l'autorisation ADB (déclenche la popup RSA si nécessaire).
                val ping = client.shell("echo AUTOPRO_OK")
                if (!ping.allOutput.contains("AUTOPRO_OK")) {
                    runCatching { client.close() }
                    val err = IllegalStateException("Session ADB ouverte mais réponse shell invalide.")
                    log("ERREUR : ${err.message}")
                    return@withLock Result.failure(err)
                }

                dadb = client
                connectedHost = host
                connectedPort = port
                log("Connecté à $host:$port. Lancement du diagnostic boîtier...")

                val diag = runDiagnosticLocked(client, host, port)
                log("Diagnostic : ${diag.manufacturer} ${diag.model} | Android ${diag.androidVersion} | Langue=${diag.currentLocale} | SELinux=${diag.selinuxMode}")
                log("Plateforme/MCU : ${diag.mcuOrPlatform} | RAM : ${diag.ramSummary}")
                log("Service AVM 360° : ${if (diag.hasAvmService) "détecté" else "non détecté"} | Rétroéclairage I2C : ${if (diag.hasBacklightNode) "présent" else "absent"}")
                Result.success(diag)
            } catch (e: Exception) {
                closeInternal()
                val msg = "Échec de connexion ADB : ${e.message ?: e.javaClass.simpleName}. Autorisez la clé sur l'écran du véhicule si demandé."
                log("ERREUR : $msg")
                Result.failure(e)
            }
        }
    }

    /**
     * Ferme proprement la session ADB active.
     */
    suspend fun disconnect() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (dadb != null) {
                log("Fermeture de la session ADB (${activeEndpoint ?: "active"})...")
            }
            closeInternal()
            log("Déconnecté.")
        }
    }

    override fun close() {
        closeInternal()
    }

    private fun closeInternal() {
        val current = dadb
        dadb = null
        connectedHost = null
        if (current != null) {
            runCatching { current.close() }
        }
    }

    private fun runDiagnosticLocked(client: Dadb, host: String, port: Int): GeelyDeviceDiagnostic {
        fun prop(name: String): String =
            safeShell(client, "getprop $name")?.allOutput?.trim().orEmpty().ifEmpty { "inconnu" }

        val model = prop("ro.product.model")
        val manufacturer = prop("ro.product.manufacturer")
        val androidVer = prop("ro.build.version.release")
        val locale = prop("persist.sys.locale").let {
            if (it == "inconnu") prop("ro.product.locale") else it
        }
        val selinux = safeShell(client, "getenforce")?.allOutput?.trim().orEmpty().ifEmpty { "inconnu" }
        val platform = listOf(
            "ro.mcu.version",
            "persist.sys.mcu.version",
            "ro.board.platform",
            "ro.hardware"
        ).firstNotNullOfOrNull { key ->
            val v = safeShell(client, "getprop $key")?.allOutput?.trim().orEmpty()
            v.takeIf { it.isNotEmpty() }
        } ?: "inconnu"

        val avmCheck = safeShell(client, "pm list packages com.ecarx.parking 2>/dev/null")?.allOutput.orEmpty()
        val backlightCheck = safeShell(client, "[ -e $BACKLIGHT_NODE ] && echo YES || echo NO")?.allOutput.orEmpty()
        val ramRaw = safeShell(client, "grep -E 'MemTotal|MemAvailable|MemFree' /proc/meminfo 2>/dev/null")?.allOutput.orEmpty()
        val ramSummary = parseRamSummary(ramRaw)

        return GeelyDeviceDiagnostic(
            host = host,
            port = port,
            model = model,
            manufacturer = manufacturer,
            androidVersion = androidVer,
            currentLocale = locale,
            selinuxMode = selinux,
            mcuOrPlatform = platform,
            hasAvmService = avmCheck.contains("com.ecarx.parking"),
            hasBacklightNode = backlightCheck.contains("YES"),
            ramSummary = ramSummary
        )
    }

    private fun parseRamSummary(memInfo: String): String {
        val totalKb = Regex("""MemTotal:\s*(\d+)""").find(memInfo)?.groupValues?.get(1)?.toLongOrNull()
        val availKb = Regex("""MemAvailable:\s*(\d+)""").find(memInfo)?.groupValues?.get(1)?.toLongOrNull()
            ?: Regex("""MemFree:\s*(\d+)""").find(memInfo)?.groupValues?.get(1)?.toLongOrNull()
        if (totalKb == null) return "indisponible"
        val totalMb = totalKb / 1024L
        return if (availKb != null) {
            "${availKb / 1024L} Mo libres / $totalMb Mo"
        } else {
            "$totalMb Mo total"
        }
    }

    // -----------------------------------------------------------------------------------------
    // A. Force Traduction Complète Cockpit & Combiné (Flyme Auto / ECARX / IPK)
    // -----------------------------------------------------------------------------------------

    /**
     * Force la langue système complète sur Flyme Auto / ECARX et déclenche le rechargement
     * immédiat des ressources cockpit + synchronisation de l'horloge vers le combiné IPK.
     */
    suspend fun forceFullCockpitTranslation(
        langTag: String = "fr-FR",
        language: String = "fr",
        country: String = "FR"
    ): Result<Unit> = withSession("Traduction complète cockpit ($langTag)") { client ->
        val safeTag = langTag.trim()
        val safeLang = language.trim()
        val safeCountry = country.trim()
        require(LOCALE_TAG_REGEX.matches(safeTag)) { "Code locale invalide : $safeTag" }
        require(LANG_CODE_REGEX.matches(safeLang)) { "Code langue invalide : $safeLang" }
        require(COUNTRY_CODE_REGEX.matches(safeCountry)) { "Code pays invalide : $safeCountry" }

        log("1/4 Passage SELinux en mode permissif (si autorisé)...")
        execStep(client, "setenforce 0", "SELinux permissif")

        log("2/4 Écriture des propriétés système de langue ($safeTag)...")
        val propCommands = listOf(
            "setprop persist.sys.locale $safeTag" to "persist.sys.locale",
            "setprop persist.sys.language $safeLang" to "persist.sys.language",
            "setprop persist.sys.country $safeCountry" to "persist.sys.country",
            "setprop ro.product.locale $safeTag" to "ro.product.locale",
            "settings put system system_locales $safeTag" to "system_locales",
            "settings put secure user_setup_complete 1" to "user_setup_complete"
        )
        for ((cmd, label) in propCommands) {
            execStep(client, cmd, label)
        }

        log("3/4 Rechargement à chaud des ressources Flyme Auto...")
        val reloadCommands = listOf(
            "am broadcast -a android.intent.action.LOCALE_CHANGED --receiver-foreground" to "Broadcast LOCALE_CHANGED",
            "am broadcast -a com.flyme.auto.action.LOCALE_CHANGED" to "Broadcast Flyme Auto LOCALE_CHANGED",
            "am force-stop com.flyme.auto.launcher" to "Redémarrage launcher Flyme Auto",
            "am force-stop com.flyme.auto.systemuiplugin" to "Redémarrage SystemUIPlugin",
            "am force-stop com.flyme.auto.hvac" to "Redémarrage module HVAC"
        )
        for ((cmd, label) in reloadCommands) {
            execStep(client, cmd, label)
        }

        log("4/4 Synchronisation de l'horloge et envoi au combiné d'instruments (IPK)...")
        val timeCommands = listOf(
            "setprop persist.sys.disable_networktime 0" to "Synchro heure réseau",
            "am broadcast -a android.intent.action.TIME_SET" to "Broadcast TIME_SET",
            "am broadcast -a android.intent.action.TIMEZONE_CHANGED" to "Broadcast TIMEZONE_CHANGED"
        )
        for ((cmd, label) in timeCommands) {
            execStep(client, cmd, label)
        }

        log("Traduction $safeTag appliquée. Un redémarrage cockpit est recommandé pour finaliser l'IPK.")
    }

    // -----------------------------------------------------------------------------------------
    // B. Installation & Activation du Launcher (AutoProdz Launcher Pro)
    // -----------------------------------------------------------------------------------------

    /**
     * Installe l'APK avec remplacement et octroi de toutes les permissions (`-r -g`),
     * applique les `appops` nécessaires aux widgets/boutons flottants et active le launcher
     * comme écran d'accueil par défaut.
     */
    suspend fun installAndSetLauncher(
        apkFile: File,
        launcherPackage: String = DEFAULT_LAUNCHER_PACKAGE,
        launcherActivity: String = DEFAULT_LAUNCHER_ACTIVITY
    ): Result<Unit> = withSession("Installation & activation du launcher") { client ->
        require(apkFile.isFile && apkFile.length() > 0L) {
            "Fichier APK introuvable ou vide : ${apkFile.name}"
        }
        val pkg = launcherPackage.trim()
        val act = launcherActivity.trim()
        require(PACKAGE_REGEX.matches(pkg)) { "Nom de package invalide : $pkg" }
        require(ACTIVITY_REGEX.matches(act)) { "Nom d'activité invalide : $act" }

        val fullComponent = if (act.startsWith("$pkg/")) {
            act
        } else {
            "$pkg/$act"
        }

        log("Transfert et installation de ${apkFile.name} (${apkFile.length() / 1024L} Ko) avec -r -g...")
        client.install(apkFile, "-r", "-g")
        log("APK installé avec permissions accordées.")

        log("Octroi des permissions spéciales (superposition, réglages, usage stats)...")
        execStep(client, "appops set $pkg SYSTEM_ALERT_WINDOW allow", "SYSTEM_ALERT_WINDOW")
        execStep(client, "appops set $pkg WRITE_SETTINGS allow", "WRITE_SETTINGS")
        execStep(client, "appops set $pkg GET_USAGE_STATS allow", "GET_USAGE_STATS")

        log("Définition comme écran d'accueil par défaut : $fullComponent")
        execStep(client, "cmd package set-home-activity $fullComponent", "set-home-activity")
        execStep(
            client,
            "am start -a android.intent.action.MAIN -c android.intent.category.HOME",
            "Lancement HOME"
        )
        log("AutoProdz Launcher Pro est installé et activé.")
    }

    // -----------------------------------------------------------------------------------------
    // C. Options Véhicule inspirées de Sunray Toolkit (Shell / Intents / VHAL)
    // -----------------------------------------------------------------------------------------

    /**
     * Débloque l'accès ADB TCP persistant et tente de passer SELinux en mode permissif
     * afin de faciliter l'accès au bus VHAL / HIDL `IVehicle`.
     */
    suspend fun unlockVehicleHardwareAccess(): Result<Unit> =
        withSession("Déblocage accès matériel VHAL / SELinux") { client ->
            execStep(client, "setenforce 0", "setenforce 0")
            execStep(client, "setprop persist.adb.tcp.port 5555", "ADB TCP persistant 5555")
            val enforced = safeShell(client, "getenforce")?.allOutput?.trim().orEmpty()
            val vhalCheck = safeShell(
                client,
                "service check android.hardware.automotive.vehicle@2.0::IVehicle/default 2>/dev/null || lshal 2>/dev/null | grep -m1 vehicle"
            )?.allOutput?.trim().orEmpty()
            log("État SELinux actuel : ${enforced.ifEmpty { "inconnu" }}")
            if (vhalCheck.isNotEmpty()) {
                log("Service VHAL détecté : ${vhalCheck.lineSequence().first()}")
            } else {
                log("Info : service VHAL HIDL non listé (permissions shell standard ou Android Automotive custom).")
            }
        }

    /**
     * Ouvre/bascule la caméra 360° (AVM) via le service OEM ECARX, avec fallback JSBD.
     */
    suspend fun toggleCamera360Avm(): Result<Unit> =
        withSession("Commande Caméra 360° (AVM)") { client ->
            val primary = execStep(
                client,
                "am startservice -n com.ecarx.parking/.AvmEnterService",
                "Service ECARX AVM"
            )
            if (!primary) {
                log("Bascule sur l'intent fallback JSBD...")
                execStep(client, "am broadcast -a com.jsbd.avm.OPEN", "Broadcast JSBD AVM")
            }
        }

    /**
     * Commande le store de toit ouvrant via VHAL `car_service` avec repli propriété/broadcast.
     */
    suspend fun controlSunshade(open: Boolean): Result<Unit> =
        withSession(if (open) "Ouverture du store de toit" else "Fermeture du store de toit") { client ->
            val targetPos = if (open) 100 else 0
            val propName = if (open) "open" else "close"
            // Tente d'abord via `cmd car_service` (Android Automotive VHAL standart : WINDOW_POS).
            val vhalOk = execStep(
                client,
                "cmd car_service set-property-value $VHAL_SUNSHADE_POS $VHAL_AREA_ROOF $targetPos",
                "VHAL store de toit ($targetPos%)"
            )
            if (!vhalOk) {
                log("Repli via propriété système / broadcast OEM toit ouvrant...")
                execStep(client, "setprop persist.ecarx.sunshade.cmd $propName", "Propriété sunshade")
                execStep(
                    client,
                    "am broadcast -a com.ecarx.action.SUNSHADE_CONTROL --ei state ${if (open) 1 else 0}",
                    "Broadcast sunshade OEM"
                )
            }
        }

    /**
     * Active ou désactive les feux de détresse via la propriété VHAL `289475073` (0x11400401 / HAZARD_LIGHTS_SWITCH).
     */
    suspend fun controlHazards(on: Boolean): Result<Unit> =
        withSession(if (on) "Activation feux de détresse" else "Arrêt feux de détresse") { client ->
            val value = if (on) 1 else 0
            val ok = execStep(
                client,
                "cmd car_service set-property-value $VHAL_HAZARD_LIGHTS_SWITCH 0 $value",
                "VHAL feux de détresse ($VHAL_HAZARD_LIGHTS_SWITCH=$value)"
            )
            if (!ok) {
                log("Info : la commande directe VHAL $VHAL_HAZARD_LIGHTS_SWITCH peut nécessiter un UID système ou un service car_service compatible.")
            }
        }

    /**
     * Éteint ou rallume le rétroéclairage matériel de l'écran central via le nœud I2C Geely.
     */
    suspend fun toggleScreenShield(screenOff: Boolean): Result<Unit> =
        withSession(if (screenOff) "Extinction rétroéclairage écran" else "Allumage rétroéclairage écran") { client ->
            val level = if (screenOff) 0 else 1
            val exists = safeShell(client, "[ -e $BACKLIGHT_NODE ] && echo YES || echo NO")?.allOutput.orEmpty()
            if (!exists.contains("YES")) {
                log("Nœud matériel introuvable ($BACKLIGHT_NODE) sur cette variante matérielle.")
                return@withSession
            }
            execStep(client, "echo $level > $BACKLIGHT_NODE", "Écriture rétroéclairage ($level)")
        }

    /**
     * Active le Wi-Fi de l'autoradio et autorise le scan Wi-Fi permanent pour accélérer la détection.
     */
    suspend fun enableWifiAndFastScan(): Result<Unit> =
        withSession("Activation Wi-Fi & scan rapide") { client ->
            execStep(client, "svc wifi enable", "svc wifi enable")
            execStep(client, "settings put global wifi_scan_always_enabled 1", "wifi_scan_always_enabled=1")
        }

    /**
     * Ferme proprement les applications tierces en arrière-plan tout en préservant la liste blanche
     * (launcher, navigation, services système / OEM).
     */
    suspend fun closeAllBackgroundApps(
        whitelistPackages: List<String> = DEFAULT_WHITELIST_PACKAGES
    ): Result<Int> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val client = dadb ?: return@withLock failNotConnected()
            log("Analyse des applications tierces pour nettoyage RAM...")
            try {
                val allowed = whitelistPackages
                    .map { it.trim() }
                    .filter { PACKAGE_REGEX.matches(it) }
                    .toSet()

                val rawList = safeShell(client, "pm list packages -3")?.allOutput.orEmpty()
                val candidates = rawList.lineSequence()
                    .map { it.trim() }
                    .filter { it.startsWith("package:") }
                    .map { it.removePrefix("package:").trim() }
                    .filter { pkg ->
                        PACKAGE_REGEX.matches(pkg) &&
                            pkg !in allowed &&
                            PROTECTED_PREFIXES.none { pkg.startsWith(it) }
                    }
                    .toList()

                if (candidates.isEmpty()) {
                    log("Aucune application tierce à fermer.")
                    return@withLock Result.success(0)
                }

                var stopped = 0
                for (pkg in candidates) {
                    val res = safeShell(client, "am force-stop $pkg")
                    if (res != null && res.exitCode == 0) {
                        stopped++
                    }
                }
                log("Nettoyage RAM terminé : $stopped / ${candidates.size} application(s) fermée(s).")
                Result.success(stopped)
            } catch (e: Exception) {
                log("ERREUR nettoyage RAM : ${e.message ?: e.javaClass.simpleName}")
                Result.failure(e)
            }
        }
    }

    /**
     * Redémarre proprement l'unité centrale afin de finaliser la traduction du cockpit et de l'IPK.
     */
    suspend fun rebootHeadUnit(): Result<Unit> =
        withSession("Redémarrage de l'unité centrale (cockpit & IPK)") { client ->
            log("Envoi de l'ordre de redémarrage (svc power reboot)...")
            val ok = execStep(client, "svc power reboot", "svc power reboot")
            if (!ok) {
                log("Tentative de repli via commande `reboot`...")
                safeShell(client, "reboot")
            }
            // La socket sera coupée par le redémarrage du poste : fermeture propre côté smartphone.
            closeInternal()
            log("Ordre de redémarrage transmis. Reconnectez-vous une fois l'écran rallumé.")
        }

    // -----------------------------------------------------------------------------------------
    // Utilitaires internes
    // -----------------------------------------------------------------------------------------

    private suspend fun withSession(
        label: String,
        block: (Dadb) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val client = dadb ?: return@withLock failNotConnected()
            log("▶ $label...")
            try {
                block(client)
                Result.success(Unit)
            } catch (e: Exception) {
                log("ERREUR [$label] : ${e.message ?: e.javaClass.simpleName}")
                Result.failure(e)
            }
        }
    }

    private fun <T> failNotConnected(): Result<T> {
        val msg = "Non connecté au véhicule. Connectez-vous d'abord via IP:5555."
        log("ERREUR : $msg")
        return Result.failure(IllegalStateException(msg))
    }

    private fun safeShell(client: Dadb, command: String): AdbShellResponse? {
        return try {
            client.shell(command)
        } catch (e: Exception) {
            log("  ! Erreur shell (${command.take(40)}...) : ${e.message ?: e.javaClass.simpleName}")
            null
        }
    }

    private fun execStep(client: Dadb, command: String, label: String): Boolean {
        val response = safeShell(client, command) ?: return false
        val combined = response.allOutput.trim()
        val lower = combined.lowercase()
        val hasShellError = response.exitCode != 0 ||
            lower.contains("permission denied") ||
            lower.contains("not found") ||
            lower.contains("unknown command") ||
            lower.contains("securityexception") ||
            lower.contains("failed")

        if (hasShellError) {
            val detail = combined.lineSequence().firstOrNull()?.take(120).orEmpty()
            log("  ⚠ $label : ${detail.ifEmpty { "code=${response.exitCode}" }}")
            return false
        }
        log("  ✓ $label OK")
        return true
    }

    private fun log(message: String) {
        onLog(message)
    }

    companion object {
        const val DEFAULT_ADB_PORT = 5555
        const val DEFAULT_LAUNCHER_PACKAGE = "dz.autoprodz.launcher"
        const val DEFAULT_LAUNCHER_ACTIVITY = "dz.autoprodz.launcher.MainActivity"

        private const val TCP_PROBE_TIMEOUT_MS = 5_000
        private const val KEY_DIR_NAME = "dadb_geely_keys"
        private const val PRIVATE_KEY_FILE = "adbkey"
        private const val PUBLIC_KEY_FILE = "adbkey.pub"

        private const val BACKLIGHT_NODE =
            "/sys/devices/platform/11007000.i2c/i2c-0/0-002d/control_backlight_status"

        // Propriétés VHAL (Android Automotive)
        private const val VHAL_HAZARD_LIGHTS_SWITCH = 289475073
        private const val VHAL_SUNSHADE_POS = 322964416
        private const val VHAL_AREA_ROOF = 1

        private val HOST_REGEX = Regex("""^[a-zA-Z0-9.\-]{3,64}$""")
        private val LOCALE_TAG_REGEX = Regex("""^[a-z]{2,3}(-[A-Z]{2})?$""")
        private val LANG_CODE_REGEX = Regex("""^[a-z]{2,3}$""")
        private val COUNTRY_CODE_REGEX = Regex("""^[A-Z]{2}$""")
        private val PACKAGE_REGEX = Regex("""^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$""")
        private val ACTIVITY_REGEX = Regex("""^[a-zA-Z0-9_./]+$""")

        private val PROTECTED_PREFIXES = listOf(
            "com.android.",
            "android.",
            "com.google.",
            "com.ecarx.",
            "com.flyme.",
            "com.geely.",
            "com.jsbd.",
            "com.autonavi.",
            "dz.autoprodz.",
            "dz.autopro."
        )

        val DEFAULT_WHITELIST_PACKAGES = listOf(
            DEFAULT_LAUNCHER_PACKAGE,
            "dz.autoprodz.launcher.standard",
            "dz.autopro.cockpitstudio",
            "com.google.android.apps.maps",
            "com.waze",
            "com.autonavi.amapauto"
        )
    }
}
