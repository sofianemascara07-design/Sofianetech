package dz.autopro.cockpitstudio.pack

import android.content.Context
import dadb.AdbKeyPair
import dadb.AdbShellResponse
import dadb.Dadb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Moteur de déploiement ADB modulaire (architecture type Community Pack) basé sur `dadb`.
 *
 * Réutilise la paire de clés RSA ADB de `context.filesDir/dadb_geely_keys` pour éviter une
 * double autorisation sur l'écran du véhicule.
 *
 * Sécurité anti-brick intégrée :
 * - Validation stricte des packages, propriétés et chemins `/system/priv-app/...` (anti-injection & path traversal).
 * - Sauvegarde obligatoire avant tout remplacement `priv-app` (annulation si la sauvegarde échoue).
 * - Vérification effective du mode root (`uid=0`) et du remontage R/W avant l'écriture.
 * - Nettoyage ciblé du cache oat/dalvik du module plutôt qu'une purge globale de /data/dalvik-cache.
 */
class CommunityPackEngine(
    context: Context,
    private val onLog: (String) -> Unit,
    private val onProgress: (Float, String) -> Unit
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

    val defaultBackupDir: File
        get() = File(appContext.filesDir, BACKUP_DIR_NAME).apply { if (!exists()) mkdirs() }

    val localPacksDir: File
        get() = File(appContext.filesDir, LOCAL_PACKS_DIR_NAME).apply { if (!exists()) mkdirs() }

    private fun loadOrCreateKeyPair(): AdbKeyPair {
        val keyDir = File(appContext.filesDir, KEY_DIR_NAME).apply { if (!exists()) mkdirs() }
        val priv = File(keyDir, PRIVATE_KEY_FILE)
        val pub = File(keyDir, PUBLIC_KEY_FILE)
        if (!priv.exists() || !pub.exists() || priv.length() == 0L || pub.length() == 0L) {
            onLog("Génération des clés RSA ADB...")
            AdbKeyPair.generate(priv, pub)
            priv.setReadable(false, false)
            priv.setReadable(true, true)
        }
        return AdbKeyPair.read(priv, pub)
    }

    /**
     * Étape 1 : Connexion ADB Wi-Fi et identification matérielle/logicielle + contrôle `prop_check`.
     */
    suspend fun connectAndIdentify(
        rawIp: String,
        port: Int = DEFAULT_ADB_PORT,
        target: PackTarget? = null
    ): Result<PackDeviceInfo> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val host = rawIp.trim()
            if (!HOST_REGEX.matches(host)) {
                val msg = "Adresse IP invalide : « $host »"
                onLog("ERREUR : $msg")
                return@withLock Result.failure(IllegalArgumentException(msg))
            }
            if (port !in 1..65535) {
                val msg = "Port ADB invalide : $port"
                onLog("ERREUR : $msg")
                return@withLock Result.failure(IllegalArgumentException(msg))
            }

            closeInternal()
            report(0.15f, "Test TCP $host:$port...")
            onLog("[1/5] Connexion ADB à l'unité principale ($host:$port)...")

            try {
                Socket().use { it.connect(InetSocketAddress(host, port), TCP_TIMEOUT_MS) }
            } catch (e: Exception) {
                report(0f, "Port injoignable")
                onLog("ERREUR : $host:$port injoignable (${e.message ?: "timeout"}).")
                return@withLock Result.failure(e)
            }

            return@withLock try {
                report(0.45f, "Authentification RSA ADB...")
                val client = Dadb.create(host, port, loadOrCreateKeyPair())
                val ping = client.shell("echo PACK_OK")
                if (!ping.allOutput.contains("PACK_OK")) {
                    runCatching { client.close() }
                    throw IllegalStateException("Réponse shell invalide après connexion.")
                }

                dadb = client
                connectedHost = host
                connectedPort = port

                report(0.8f, "Lecture des propriétés véhicule...")
                val model = readProp(client, "ro.product.model")
                val firmware = readProp(client, "ro.build.display.id")
                val androidVer = readProp(client, "ro.build.version.release")
                val propKey = target?.propCheck?.takeIf { PROP_NAME_REGEX.matches(it) } ?: "ro.build.display.id"
                val propValue = readProp(client, propKey)
                val expectedPrefix = target?.expectedPrefix.orEmpty()
                val compatible = expectedPrefix.isEmpty() ||
                    propValue.startsWith(expectedPrefix, ignoreCase = true)

                val info = PackDeviceInfo(
                    host = host,
                    port = port,
                    model = model,
                    firmware = firmware,
                    androidVersion = androidVer,
                    propCheckKey = propKey,
                    propCheckValue = propValue,
                    expectedPrefix = expectedPrefix,
                    isCompatible = compatible
                )
                onLog("Véhicule détecté : $model | Firmware : $firmware | Android : $androidVer")
                if (expectedPrefix.isNotEmpty()) {
                    onLog(
                        if (compatible) {
                            "✓ Compatibilité vérifiée : $propKey commence par « $expectedPrefix »."
                        } else {
                            "⚠ Attention : $propKey=« $propValue » ne commence pas par « $expectedPrefix »."
                        }
                    )
                }
                report(1f, "Connecté à $model")
                Result.success(info)
            } catch (e: Exception) {
                closeInternal()
                report(0f, "Échec de connexion")
                onLog("ERREUR connexion ADB : ${e.message ?: e.javaClass.simpleName}")
                Result.failure(e)
            }
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        mutex.withLock {
            closeInternal()
            report(0f, "Déconnecté")
            onLog("Session ADB fermée.")
        }
    }

    override fun close() {
        closeInternal()
    }

    private fun closeInternal() {
        val current = dadb
        dadb = null
        connectedHost = null
        if (current != null) runCatching { current.close() }
    }

    /** Retourne la sauvegarde locale d'un paquet si elle existe et est non vide. */
    fun findBackupFile(targetPackage: String, backupDir: File = defaultBackupDir): File? {
        if (!PACKAGE_REGEX.matches(targetPackage)) return null
        val f = File(backupDir, "$targetPackage.apk")
        return f.takeIf { it.isFile && it.length() > 0L }
    }

    /** Déploie automatiquement un module selon son type (`overlay`, `priv-app`, `user-app`). */
    suspend fun installModule(
        module: PackModule,
        apkFile: File,
        backupDir: File = defaultBackupDir
    ): Result<Unit> {
        return when (module.type) {
            PackModuleType.OVERLAY -> {
                val overlayPkg = module.overlayPackage
                    ?: return Result.failure(IllegalArgumentException("overlay_package manquant pour ${module.id}"))
                installRroOverlay(apkFile, overlayPkg)
            }
            PackModuleType.PRIV_APP -> replacePrivApp(module, apkFile, backupDir)
            PackModuleType.USER_APP -> installUserApp(apkFile)
        }
    }

    /**
     * Sauvegarde automatique d'un APK distant avant modification (`pm path` + `dadb.pull`).
     * Retourne `null` si le paquet n'est pas installé sur le poste.
     */
    suspend fun backupPackage(
        targetPackage: String,
        backupDir: File = defaultBackupDir
    ): Result<File?> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val client = dadb ?: return@withLock failNotConnected()
            backupPackageLocked(client, targetPackage, backupDir)
        }
    }

    private fun backupPackageLocked(
        client: Dadb,
        targetPackage: String,
        backupDir: File
    ): Result<File?> {
        if (!PACKAGE_REGEX.matches(targetPackage)) {
            return Result.failure(IllegalArgumentException("Package invalide : $targetPackage"))
        }
        if (!backupDir.exists()) backupDir.mkdirs()

        val rawPath = safeShell(client, "pm path $targetPackage")?.allOutput.orEmpty()
        val remotePath = rawPath.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("package:") && it.endsWith(".apk") }
            ?.removePrefix("package:")
            ?.trim()

        if (remotePath.isNullOrEmpty()) {
            onLog("  -> Paquet $targetPackage introuvable sur le système (pas de sauvegarde existante).")
            return Result.success(null)
        }
        if (!REMOTE_APK_REGEX.matches(remotePath)) {
            return Result.failure(SecurityException("Chemin distant refusé : $remotePath"))
        }

        val destFile = File(backupDir, "$targetPackage.apk")
        onLog("  -> Sauvegarde de $targetPackage ($remotePath)...")
        return try {
            client.pull(destFile, remotePath)
            if (!destFile.isFile || destFile.length() <= 0L) {
                throw IllegalStateException("Fichier de sauvegarde vide après pull.")
            }
            onLog("  ✓ Sauvegarde enregistrée : ${destFile.name} (${destFile.length() / 1024L} Ko)")
            Result.success(destFile)
        } catch (e: Exception) {
            runCatching { destFile.delete() }
            val msg = "Échec de la sauvegarde de $targetPackage : ${e.message ?: e.javaClass.simpleName}"
            onLog("  ERREUR : $msg")
            Result.failure(IllegalStateException(msg, e))
        }
    }

    /**
     * Fonction 1 : Installation d'un Overlay RRO (traduction sans risque).
     */
    suspend fun installRroOverlay(
        apkFile: File,
        overlayPackage: String
    ): Result<Unit> = withSession("Installation Overlay RRO ($overlayPackage)") { client ->
        validateLocalApk(apkFile)
        require(PACKAGE_REGEX.matches(overlayPackage)) { "Package overlay invalide : $overlayPackage" }

        report(0.25f, "Installation de l'overlay...")
        onLog("[RRO] Installation de l'overlay $overlayPackage (${apkFile.name})...")
        client.install(apkFile, "-r")

        report(0.65f, "Activation de l'overlay...")
        execStep(client, "cmd overlay enable $overlayPackage", "overlay enable $overlayPackage")

        report(0.90f, "Priorité maximale...")
        execStep(
            client,
            "cmd overlay set-priority $overlayPackage highest",
            "overlay set-priority highest"
        )
        report(1f, "Overlay RRO activé")
        onLog("[RRO] ✓ $overlayPackage installé et activé.")
    }

    /**
     * Fonction 2 : Remplacement sécurisé d'un APK système dans `/system/priv-app`.
     * Oblige une sauvegarde préalable si le paquet existe, vérifie `uid=0` et le remontage R/W.
     */
    suspend fun replacePrivApp(
        module: PackModule,
        apkFile: File,
        backupDir: File = defaultBackupDir
    ): Result<Unit> = withSession("Déploiement système (${module.title})") { client ->
        validateLocalApk(apkFile)
        val systemDest = module.systemPath ?: error("system_path manquant pour ${module.id}")
        require(SYSTEM_PRIV_APP_REGEX.matches(systemDest) && !systemDest.contains("..")) {
            "Chemin système non autorisé : $systemDest"
        }

        // 1. Sauvegarde automatique obligatoire avant toute écriture système
        report(0.15f, "Sauvegarde de sécurité...")
        val backupResult = backupPackageLocked(client, module.targetPackage, backupDir)
        if (backupResult.isFailure) {
            throw IllegalStateException(
                "Opération annulée : la sauvegarde de ${module.targetPackage} a échoué (protection anti-brick)."
            )
        }

        // 2. Passage root + reconnexion éventuelle
        report(0.35f, "Passage en mode root ADB...")
        val rootClient = ensureRootAndRemount(client)

        // 3. Injection de l'APK système
        report(0.65f, "Injection vers $systemDest...")
        onLog("[SYSTEM] Injection de ${apkFile.name} vers $systemDest...")
        rootClient.push(apkFile, systemDest)

        val remoteSize = readRemoteSize(rootClient, systemDest)
        if (remoteSize != null && remoteSize != apkFile.length()) {
            throw IllegalStateException(
                "Taille incohérente après push ($remoteSize vs ${apkFile.length()} octets). Utilisez Rollback."
            )
        }

        // 4. Droits système + nettoyage ciblé du cache dalvik du module
        report(0.85f, "Droits 644 & root:root...")
        val chmodOk = execStep(rootClient, "chmod 644 $systemDest", "chmod 644")
        val chownOk = execStep(rootClient, "chown root:root $systemDest", "chown root:root")
        if (!chmodOk || !chownOk) {
            onLog("  ⚠ Droits non confirmés : vérifiez manuellement avant de redémarrer.")
        }

        // Purge ciblée (évite le bootloop d'un `rm -rf /data/dalvik-cache/*` complet)
        val appDirName = systemDest.substringBeforeLast('/').substringAfterLast('/')
        if (SAFE_NAME_REGEX.matches(appDirName)) {
            execStep(
                rootClient,
                "rm -rf /data/dalvik-cache/*/system@priv-app@$appDirName@* 2>/dev/null || true",
                "Cache dalvik ciblé ($appDirName)"
            )
        }

        report(1f, "Module système déployé")
        onLog("[SYSTEM] ✓ ${module.title} injecté. Un redémarrage est recommandé pour appliquer.")
    }

    /**
     * Fonction 3 : Installation d'une application standard (`-r -g`).
     */
    suspend fun installUserApp(apkFile: File): Result<Unit> =
        withSession("Installation application (${apkFile.name})") { client ->
            validateLocalApk(apkFile)
            report(0.35f, "Transfert et installation...")
            onLog("[APP] Installation de ${apkFile.name} avec -r -g...")
            client.install(apkFile, "-r", "-g")
            report(1f, "Application installée")
            onLog("[APP] ✓ ${apkFile.name} installée.")
        }

    /**
     * Fonction 4 : Rollback d'urgence / restauration selon le type de module.
     */
    suspend fun rollbackModule(
        module: PackModule,
        backupDir: File = defaultBackupDir,
        rebootAfterPrivApp: Boolean = false
    ): Result<Unit> = when (module.type) {
        PackModuleType.OVERLAY -> withSession("Rollback Overlay (${module.title})") { client ->
            val overlayPkg = module.overlayPackage
                ?: throw IllegalArgumentException("overlay_package manquant.")
            require(PACKAGE_REGEX.matches(overlayPkg)) { "Package overlay invalide : $overlayPkg" }
            report(0.4f, "Désactivation de l'overlay...")
            execStep(client, "cmd overlay disable $overlayPkg", "overlay disable")
            report(0.8f, "Suppression de l'overlay...")
            execStep(client, "pm uninstall $overlayPkg", "pm uninstall $overlayPkg")
            report(1f, "Overlay retiré")
        }

        PackModuleType.USER_APP -> withSession("Désinstallation (${module.title})") { client ->
            require(PACKAGE_REGEX.matches(module.targetPackage)) { "Package invalide : ${module.targetPackage}" }
            report(0.5f, "Désinstallation...")
            execStep(client, "pm uninstall ${module.targetPackage}", "pm uninstall ${module.targetPackage}")
            report(1f, "Application désinstallée")
        }

        PackModuleType.PRIV_APP -> withSession("Rollback système (${module.title})") { client ->
            val systemDest = module.systemPath ?: error("system_path manquant.")
            require(SYSTEM_PRIV_APP_REGEX.matches(systemDest) && !systemDest.contains("..")) {
                "Chemin système non autorisé : $systemDest"
            }
            val backupFile = findBackupFile(module.targetPackage, backupDir)
                ?: throw IllegalStateException("Aucune sauvegarde trouvée pour ${module.targetPackage}.")

            report(0.25f, "Passage root & remontage R/W...")
            val rootClient = ensureRootAndRemount(client)

            report(0.65f, "Restauration de ${backupFile.name}...")
            onLog("[ROLLBACK] Restauration de ${backupFile.name} vers $systemDest...")
            rootClient.push(backupFile, systemDest)

            report(0.85f, "Application des droits système...")
            execStep(rootClient, "chmod 644 $systemDest", "chmod 644")
            execStep(rootClient, "chown root:root $systemDest", "chown root:root")

            if (rebootAfterPrivApp) {
                report(0.95f, "Redémarrage du cockpit...")
                onLog("[ROLLBACK] Envoi de l'ordre de redémarrage...")
                val ok = execStep(rootClient, "svc power reboot", "svc power reboot")
                if (!ok) safeShell(rootClient, "reboot")
                closeInternal()
            }
            report(1f, "Rollback terminé")
            onLog("[ROLLBACK] ✓ ${module.title} restauré depuis la sauvegarde d'origine.")
        }
    }

    // -----------------------------------------------------------------------------------------
    // Helpers internes
    // -----------------------------------------------------------------------------------------

    private suspend fun withSession(
        label: String,
        block: suspend (Dadb) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val client = dadb ?: return@withLock failNotConnected()
            onLog("▶ $label...")
            try {
                block(client)
                Result.success(Unit)
            } catch (e: Exception) {
                report(0f, "Échec : ${e.message ?: "erreur"}")
                onLog("ERREUR [$label] : ${e.message ?: e.javaClass.simpleName}")
                Result.failure(e)
            }
        }
    }

    private suspend fun ensureRootAndRemount(current: Dadb): Dadb {
        onLog("[SYSTEM] Passage en root et remontage lecture/écriture...")
        val beforeId = safeShell(current, "id")?.allOutput.orEmpty()
        var activeClient = current

        if (!beforeId.contains("uid=0")) {
            runCatching { current.root() }
            // Laisse adbd redémarrer si le firmware accepte `adb root`
            delay(1_800L)
            val host = connectedHost
            if (host != null) {
                val reconnected = runCatching {
                    Dadb.create(host, connectedPort, loadOrCreateKeyPair())
                }.getOrNull()
                if (reconnected != null) {
                    runCatching { current.close() }
                    dadb = reconnected
                    activeClient = reconnected
                }
            }
        }

        val afterId = safeShell(activeClient, "id")?.allOutput.orEmpty()
        if (!afterId.contains("uid=0")) {
            throw IllegalStateException(
                "Mode root ADB refusé par le firmware ($afterId). Impossible de modifier /system/priv-app en sécurité."
            )
        }

        val remounted = execStep(
            activeClient,
            "mount -o rw,remount /system || mount -o rw,remount /",
            "Remontage R/W"
        )
        if (!remounted) {
            throw IllegalStateException("Impossible de remonter /system en lecture/écriture.")
        }
        return activeClient
    }

    private fun validateLocalApk(apkFile: File) {
        require(apkFile.isFile && apkFile.length() > 0L) {
            "Fichier APK introuvable ou vide : ${apkFile.name}"
        }
    }

    private fun readProp(client: Dadb, key: String): String {
        if (!PROP_NAME_REGEX.matches(key)) return "inconnu"
        return safeShell(client, "getprop $key")?.allOutput?.trim().orEmpty().ifEmpty { "inconnu" }
    }

    private fun readRemoteSize(client: Dadb, remotePath: String): Long? {
        val out = safeShell(client, "stat -c %s $remotePath 2>/dev/null || wc -c < $remotePath 2>/dev/null")
            ?.allOutput?.trim().orEmpty()
        return out.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && it.all(Char::isDigit) }
            ?.toLongOrNull()
    }

    private fun safeShell(client: Dadb, command: String): AdbShellResponse? = try {
        client.shell(command)
    } catch (e: Exception) {
        onLog("  ! Erreur shell (${command.take(36)}...) : ${e.message ?: e.javaClass.simpleName}")
        null
    }

    private fun execStep(client: Dadb, command: String, label: String): Boolean {
        val res = safeShell(client, command) ?: return false
        val out = res.allOutput.trim()
        val lower = out.lowercase()
        val failed = res.exitCode != 0 ||
            lower.contains("permission denied") ||
            lower.contains("read-only file system") ||
            lower.contains("securityexception") ||
            lower.contains("not found") ||
            lower.contains("failed")
        if (failed) {
            onLog("  ⚠ $label : ${out.lineSequence().firstOrNull()?.take(110).orEmpty().ifEmpty { "code=${res.exitCode}" }}")
            return false
        }
        onLog("  ✓ $label OK")
        return true
    }

    private fun <T> failNotConnected(): Result<T> {
        val msg = "Non connecté au véhicule. Lancez d'abord la connexion ADB."
        onLog("ERREUR : $msg")
        return Result.failure(IllegalStateException(msg))
    }

    private fun report(fraction: Float, label: String) {
        onProgress(fraction.coerceIn(0f, 1f), label)
    }

    companion object {
        const val DEFAULT_ADB_PORT = 5555
        private const val TCP_TIMEOUT_MS = 5_000
        private const val KEY_DIR_NAME = "dadb_geely_keys"
        private const val PRIVATE_KEY_FILE = "adbkey"
        private const val PUBLIC_KEY_FILE = "adbkey.pub"
        private const val BACKUP_DIR_NAME = "community_pack_backups"
        private const val LOCAL_PACKS_DIR_NAME = "community_packs"

        private val HOST_REGEX = Regex("""^[a-zA-Z0-9.\-]{3,64}$""")
        private val PROP_NAME_REGEX = Regex("""^[a-zA-Z0-9._\-]{2,64}$""")
        private val PACKAGE_REGEX = Regex("""^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z0-9_]+)+$""")
        private val REMOTE_APK_REGEX = Regex("""^/[a-zA-Z0-9._/\-]+\.apk$""")
        private val SYSTEM_PRIV_APP_REGEX = Regex("""^/system/priv-app/[a-zA-Z0-9._/\-]+\.apk$""")
        private val SAFE_NAME_REGEX = Regex("""^[a-zA-Z0-9._\-]+$""")
    }
}
