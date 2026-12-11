package dz.autopro.cockpitstudio.pont

import dz.autopro.cockpitstudio.R
import java.io.File

enum class InstallStage {
    DOWNLOAD,
    VERIFY,
    BACKUP,
    INSTALL,
}

enum class InstallFailureReason {
    HASH_MISMATCH,
    DOWNLOAD,
    INSUFFICIENT_SPACE,
    SIGNATURE_CONFLICT,
    CANCELLED,
    GENERIC,
}

sealed class AppInstallOutcome {
    data class Success(
        val app: CatalogApp,
        val backup: Backup?,
    ) : AppInstallOutcome()

    data class Failed(
        val app: CatalogApp,
        val reason: InstallFailureReason,
        val detail: String = "",
    ) : AppInstallOutcome()
}

data class PontInstallErrorUi(
    val messageResId: Int,
    val arg1: String? = null,
    val arg2: String? = null,
)

fun mapInstallOutcomeToUi(outcome: AppInstallOutcome): PontInstallErrorUi {
    return when (outcome) {
        is AppInstallOutcome.Success -> PontInstallErrorUi(R.string.pont_install_success, outcome.app.name)
        is AppInstallOutcome.Failed -> when (outcome.reason) {
            InstallFailureReason.HASH_MISMATCH -> PontInstallErrorUi(R.string.pont_install_fail_hash)
            InstallFailureReason.DOWNLOAD -> PontInstallErrorUi(R.string.pont_install_fail_download)
            InstallFailureReason.INSUFFICIENT_SPACE -> PontInstallErrorUi(R.string.pont_install_fail_space)
            InstallFailureReason.SIGNATURE_CONFLICT -> PontInstallErrorUi(R.string.pont_install_fail_signature)
            InstallFailureReason.CANCELLED -> PontInstallErrorUi(R.string.pont_install_cancelled)
            InstallFailureReason.GENERIC -> PontInstallErrorUi(
                R.string.pont_install_fail_generic,
                outcome.app.name,
                outcome.detail.ifBlank { "-" },
            )
        }
    }
}

fun interface CatalogDownloader {
    fun download(app: CatalogApp, destFile: File, isCancelled: () -> Boolean): CatalogDownloadResult
}

fun interface AppMetadataPreparer {
    fun prepare(app: CatalogApp): CatalogApp?
}

data class BatchInstallSummary(
    val outcomes: Map<String, AppInstallOutcome>,
    val installedCount: Int,
    val failedCount: Int,
    val createdBackups: List<Backup>,
)

class PontAppInstaller(
    private val adbClient: AdbClient,
    private val backupStore: PontBackupStore,
    private val cacheDir: File,
    private val metadataReader: ApkMetadataReader,
    private val downloader: CatalogDownloader,
    private val metadataPreparer: AppMetadataPreparer? = null,
) {

    fun installSelectedApps(
        apps: List<CatalogApp>,
        headUnitSdk: Int = 0,
        isCancelled: () -> Boolean = { false },
        onStage: (CatalogApp, InstallStage) -> Unit = { _, _ -> },
    ): BatchInstallSummary {
        val outcomes = LinkedHashMap<String, AppInstallOutcome>()
        val createdBackups = ArrayList<Backup>()
        var installedCount = 0
        var failedCount = 0

        for (rawApp in apps) {
            if (isCancelled()) {
                outcomes[rawApp.id] = AppInstallOutcome.Failed(rawApp, InstallFailureReason.CANCELLED)
                failedCount++
                continue
            }

            val outcome = installSingleApp(
                rawApp = rawApp,
                headUnitSdk = headUnitSdk,
                isCancelled = isCancelled,
                onStage = onStage,
            )
            outcomes[rawApp.id] = outcome
            when (outcome) {
                is AppInstallOutcome.Success -> {
                    installedCount++
                    if (outcome.backup != null) {
                        createdBackups.add(outcome.backup)
                    }
                }
                is AppInstallOutcome.Failed -> failedCount++
            }
        }

        return BatchInstallSummary(
            outcomes = outcomes,
            installedCount = installedCount,
            failedCount = failedCount,
            createdBackups = createdBackups,
        )
    }

    private fun installSingleApp(
        rawApp: CatalogApp,
        headUnitSdk: Int,
        isCancelled: () -> Boolean,
        onStage: (CatalogApp, InstallStage) -> Unit,
    ): AppInstallOutcome {
        val app = if (!rawApp.hasVerifiedDigest && metadataPreparer != null) {
            onStage(rawApp, InstallStage.DOWNLOAD)
            metadataPreparer.prepare(rawApp) ?: rawApp
        } else {
            rawApp
        }

        if (!app.hasVerifiedDigest) {
            return AppInstallOutcome.Failed(app, InstallFailureReason.HASH_MISMATCH, "digest_missing")
        }

        if (!cacheDir.exists()) cacheDir.mkdirs()
        val safeId = app.id.replace(Regex("[^A-Za-z0-9_.-]"), "_")
        val localApk = File(cacheDir, "pont_${safeId}_${System.nanoTime()}.apk")
        val remoteTmp = "/data/local/tmp/autopro_$safeId.apk"

        try {
            // 1. Téléchargement
            onStage(app, InstallStage.DOWNLOAD)
            val dl = downloader.download(app, localApk, isCancelled)
            when (dl) {
                is CatalogDownloadResult.Cancelled ->
                    return AppInstallOutcome.Failed(app, InstallFailureReason.CANCELLED)
                is CatalogDownloadResult.Failed ->
                    return AppInstallOutcome.Failed(app, InstallFailureReason.DOWNLOAD, dl.detail)
                CatalogDownloadResult.Ok -> Unit
            }
            if (isCancelled()) {
                return AppInstallOutcome.Failed(app, InstallFailureReason.CANCELLED)
            }

            // 2. Vérification stricte SHA-256 + taille + nom de package + minSdk
            onStage(app, InstallStage.VERIFY)
            val verify = PontApkVerifier.verifyDownloadedApk(
                app = app,
                apkFile = localApk,
                metadataReader = metadataReader,
                headUnitSdk = headUnitSdk,
            )
            if (verify is ApkVerifyResult.Failed) {
                return AppInstallOutcome.Failed(app, verify.reason, verify.detail)
            }

            // 3. Vérification de l'espace libre sur /data/local/tmp
            val freeKb = adbClient.getFreeSpaceKb("/data/local/tmp")
            val neededKb = (localApk.length() / 1024L) + 16_384L
            if (freeKb != null && freeKb < neededKb) {
                return AppInstallOutcome.Failed(app, InstallFailureReason.INSUFFICIENT_SPACE)
            }

            // 4. Sauvegarde obligatoire si l'application existe déjà sur le poste
            onStage(app, InstallStage.BACKUP)
            val createdBackup = when (val bRes = backupStore.createBackupBeforeInstall(adbClient, app.packageName)) {
                is BackupCreateResult.NotInstalled -> null
                is BackupCreateResult.Created -> bRes.backup
                is BackupCreateResult.Failed -> {
                    return AppInstallOutcome.Failed(app, InstallFailureReason.GENERIC, bRes.detail)
                }
            }
            if (isCancelled()) {
                return AppInstallOutcome.Failed(app, InstallFailureReason.CANCELLED)
            }

            // 5. Envoi + installation explicite sur le poste
            onStage(app, InstallStage.INSTALL)
            val pushRes = adbClient.pushFile(localApk, remoteTmp)
            if (pushRes is AdbTransferResult.Failed) {
                return AppInstallOutcome.Failed(app, InstallFailureReason.GENERIC, pushRes.detail)
            }

            return when (val inst = adbClient.installRemoteApk(remoteTmp)) {
                AdbInstallResult.Success -> AppInstallOutcome.Success(app, createdBackup)
                AdbInstallResult.InsufficientSpace ->
                    AppInstallOutcome.Failed(app, InstallFailureReason.INSUFFICIENT_SPACE)
                AdbInstallResult.SignatureConflict ->
                    AppInstallOutcome.Failed(app, InstallFailureReason.SIGNATURE_CONFLICT)
                is AdbInstallResult.Failed ->
                    AppInstallOutcome.Failed(app, InstallFailureReason.GENERIC, inst.detail)
            }
        } finally {
            runCatching { localApk.delete() }
            runCatching { adbClient.removeRemoteTempFile(remoteTmp) }
        }
    }
}
