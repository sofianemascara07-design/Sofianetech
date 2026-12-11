package dz.autopro.cockpitstudio.pont

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Backup(
    val id: String,
    val packageName: String,
    val versionName: String,
    val sha256: String,
    val createdAt: Long,
    val path: String,
)

sealed class BackupCreateResult {
    object NotInstalled : BackupCreateResult()
    data class Created(val backup: Backup) : BackupCreateResult()
    data class Failed(val detail: String) : BackupCreateResult()
}

class PontBackupStore(
    private val backupsDir: File,
) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "pont_backups"))

    private val indexFile: File
        get() = File(backupsDir, "backups_index.json")

    @Synchronized
    fun listBackups(): List<Backup> {
        if (!indexFile.isFile) return emptyList()
        return runCatching {
            val root = JSONObject(indexFile.readText(Charsets.UTF_8))
            val arr = root.optJSONArray("backups") ?: return emptyList()
            val out = ArrayList<Backup>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").trim()
                val pkg = obj.optString("packageName").trim()
                val ver = obj.optString("versionName").trim()
                val sha = obj.optString("sha256").trim()
                val createdAt = obj.optLong("createdAt", 0L)
                val path = obj.optString("path").trim()
                if (id.isNotEmpty() && pkg.isNotEmpty() && path.isNotEmpty() && File(path).isFile) {
                    out.add(Backup(id, pkg, ver, sha, createdAt, path))
                }
            }
            out.sortedByDescending { it.createdAt }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun createBackupBeforeInstall(
        adbClient: AdbClient,
        packageName: String,
    ): BackupCreateResult {
        val installed = adbClient.getInstalledPackageInfo(packageName)
            ?: return BackupCreateResult.NotInstalled

        if (!backupsDir.exists()) backupsDir.mkdirs()
        val safePkg = packageName.replace(Regex("[^A-Za-z0-9_.]"), "_")
        val timestamp = System.currentTimeMillis()
        val backupId = "${safePkg}_$timestamp"
        val destFile = File(backupsDir, "$backupId.apk")

        val dirCanonical = backupsDir.canonicalPath
        if (!destFile.canonicalPath.startsWith(dirCanonical + File.separator)) {
            return BackupCreateResult.Failed("Chemin de sauvegarde invalide")
        }

        val pullRes = adbClient.pullFile(installed.apkPath, destFile)
        if (pullRes is AdbTransferResult.Failed) {
            runCatching { destFile.delete() }
            return BackupCreateResult.Failed(pullRes.detail)
        }
        if (!destFile.isFile || destFile.length() <= 0L) {
            runCatching { destFile.delete() }
            return BackupCreateResult.Failed("Sauvegarde vide")
        }

        val sha256 = PontDigest.sha256(destFile)
        val backup = Backup(
            id = backupId,
            packageName = installed.packageName,
            versionName = installed.versionName,
            sha256 = sha256,
            createdAt = timestamp,
            path = destFile.absolutePath,
        )
        val updated = (listBackups().filter { it.id != backup.id } + backup)
        writeIndex(updated)
        return BackupCreateResult.Created(backup)
    }

    fun restoreBackup(
        adbClient: AdbClient,
        backup: Backup,
    ): AdbInstallResult {
        val localFile = File(backup.path)
        if (!localFile.isFile || localFile.length() <= 0L) {
            return AdbInstallResult.Failed("Fichier de sauvegarde introuvable")
        }
        val actualSha = PontDigest.sha256(localFile)
        if (!actualSha.equals(backup.sha256, ignoreCase = true)) {
            return AdbInstallResult.Failed("Empreinte SHA-256 de sauvegarde altérée")
        }
        val safeId = backup.id.replace(Regex("[^A-Za-z0-9_.-]"), "_").take(64)
        val remoteTmp = "/data/local/tmp/autopro_restore_$safeId.apk"
        try {
            val pushRes = adbClient.pushFile(localFile, remoteTmp)
            if (pushRes is AdbTransferResult.Failed) {
                return AdbInstallResult.Failed(pushRes.detail)
            }
            return adbClient.installRemoteApk(remoteTmp)
        } finally {
            adbClient.removeRemoteTempFile(remoteTmp)
        }
    }

    @Synchronized
    fun deleteBackup(backupId: String): Boolean {
        val current = listBackups()
        val target = current.firstOrNull { it.id == backupId } ?: return false
        runCatching { File(target.path).delete() }
        writeIndex(current.filter { it.id != backupId })
        return true
    }

    private fun writeIndex(backups: List<Backup>) {
        if (!backupsDir.exists()) backupsDir.mkdirs()
        val arr = JSONArray()
        for (b in backups) {
            arr.put(
                JSONObject().apply {
                    put("id", b.id)
                    put("packageName", b.packageName)
                    put("versionName", b.versionName)
                    put("sha256", b.sha256)
                    put("createdAt", b.createdAt)
                    put("path", b.path)
                }
            )
        }
        val root = JSONObject().put("backups", arr)
        indexFile.writeText(root.toString(2), Charsets.UTF_8)
    }
}
