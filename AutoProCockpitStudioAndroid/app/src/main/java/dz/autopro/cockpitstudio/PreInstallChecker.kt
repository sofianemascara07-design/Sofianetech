package dz.autopro.cockpitstudio

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.android.apksig.ApkVerifier
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

data class InstalledAppInspection(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val signerSha256s: Set<String>
)

sealed class PreInstallVerdict {
    data class BlockedSystem(
        val message: String,
        val reason: String
    ) : PreInstallVerdict()

    data class SignatureMismatchNeedsUninstall(
        val message: String,
        val packageName: String,
        val targetVersionCode: Long,
        val installedVersionCode: Long
    ) : PreInstallVerdict()

    data class DowngradeBlocked(
        val message: String,
        val packageName: String,
        val targetVersionCode: Long,
        val installedVersionCode: Long
    ) : PreInstallVerdict()

    data class ReadyNewInstall(
        val packageName: String,
        val targetVersionCode: Long
    ) : PreInstallVerdict()

    data class ReadyUpdate(
        val packageName: String,
        val targetVersionCode: Long,
        val installedVersionCode: Long
    ) : PreInstallVerdict()
}

data class ApkOriginInspection(
    val manifestInfo: ApkManifestInfo,
    val originalApkSha256: String,
    val originalSignerSha256s: Set<String>,
    val isSystemBlocked: Boolean,
    val systemBlockMessage: String?,
    val chineseStringCount: Int = 0
)

object PreInstallChecker {

    const val SYSTEM_APP_BLOCK_MESSAGE =
        "Application système : elle ne peut pas être remplacée par une copie signée par AutoPro."
    const val UNINSTALL_ORIGINAL_FIRST_MESSAGE =
        "Désinstaller d’abord l’application d’origine. Ses données seront perdues"
    const val DOWNGRADE_BLOCKED_MESSAGE =
        "Une version plus récente est déjà installée."

    private val SYSTEM_UID_PREFIXES = listOf(
        "android.uid.system",
        "android.uid.phone",
        "android.uid.bluetooth",
        "android.uid.nfc",
        "android.uid.radio",
        "android.uid.shell"
    )

    fun isSystemSharedUserId(sharedUserId: String): Boolean {
        val clean = sharedUserId.trim().lowercase()
        if (clean.isEmpty()) return false
        if (clean == "android" || clean == "system") return true
        return SYSTEM_UID_PREFIXES.any { prefix ->
            clean == prefix || clean.startsWith("$prefix.") || clean.startsWith(prefix)
        }
    }

    fun evaluatePreInstall(
        manifestInfo: ApkManifestInfo,
        targetSignerSha256s: Set<String>,
        installedInfo: InstalledAppInspection?,
        frameworkSignerSha256s: Set<String>
    ): PreInstallVerdict {
        if (isSystemSharedUserId(manifestInfo.sharedUserId)) {
            return PreInstallVerdict.BlockedSystem(
                message = SYSTEM_APP_BLOCK_MESSAGE,
                reason = "sharedUserId=${manifestInfo.sharedUserId}"
            )
        }

        val normTarget = targetSignerSha256s.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val normFramework = frameworkSignerSha256s.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        if (normTarget.isNotEmpty() && normFramework.isNotEmpty() && normTarget.intersect(normFramework).isNotEmpty()) {
            return PreInstallVerdict.BlockedSystem(
                message = SYSTEM_APP_BLOCK_MESSAGE,
                reason = "framework_signer_match"
            )
        }

        if (installedInfo == null) {
            return PreInstallVerdict.ReadyNewInstall(
                packageName = manifestInfo.packageName,
                targetVersionCode = manifestInfo.versionCode
            )
        }

        val normInstalled = installedInfo.signerSha256s.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        val sameKey = normTarget.isNotEmpty() && normInstalled.isNotEmpty() && normTarget.intersect(normInstalled).isNotEmpty()
        if (!sameKey) {
            return PreInstallVerdict.SignatureMismatchNeedsUninstall(
                message = UNINSTALL_ORIGINAL_FIRST_MESSAGE,
                packageName = manifestInfo.packageName,
                targetVersionCode = manifestInfo.versionCode,
                installedVersionCode = installedInfo.versionCode
            )
        }

        if (manifestInfo.versionCode > 0L &&
            installedInfo.versionCode > 0L &&
            manifestInfo.versionCode < installedInfo.versionCode
        ) {
            return PreInstallVerdict.DowngradeBlocked(
                message = DOWNGRADE_BLOCKED_MESSAGE,
                packageName = manifestInfo.packageName,
                targetVersionCode = manifestInfo.versionCode,
                installedVersionCode = installedInfo.versionCode
            )
        }

        return PreInstallVerdict.ReadyUpdate(
            packageName = manifestInfo.packageName,
            targetVersionCode = manifestInfo.versionCode,
            installedVersionCode = installedInfo.versionCode
        )
    }

    fun inspectPickedInputApk(context: Context, apkFile: File): ApkOriginInspection {
        val manifest = runCatching { ApkManifestReader.readFromApk(apkFile) }.getOrDefault(ApkManifestInfo())
        val apkSha256 = runCatching { sha256File(apkFile) }.getOrDefault("")
        val signerSha256s = extractApkSignerSha256s(apkFile)
        val frameworkSigners = readFrameworkSignerSha256s(context)
        val blockedByUid = isSystemSharedUserId(manifest.sharedUserId)
        val blockedByFrameworkSigner = signerSha256s.isNotEmpty() &&
            frameworkSigners.isNotEmpty() &&
            signerSha256s.intersect(frameworkSigners).isNotEmpty()
        val systemBlocked = blockedByUid || blockedByFrameworkSigner

        val chineseCount = countDistinctChineseStrings(apkFile)

        return ApkOriginInspection(
            manifestInfo = manifest,
            originalApkSha256 = apkSha256,
            originalSignerSha256s = signerSha256s,
            isSystemBlocked = systemBlocked,
            systemBlockMessage = if (systemBlocked) SYSTEM_APP_BLOCK_MESSAGE else null,
            chineseStringCount = chineseCount
        )
    }

    fun countDistinctChineseStrings(apkFile: File): Int {
        if (!apkFile.isFile || apkFile.length() <= 0L) return 0
        val emptyDict = DictionaryRepository()
        val found = LinkedHashSet<String>()
        val tempDex = File.createTempFile("autopro_inspect_", ".dex")
        try {
            runCatching {
                ZipFile(apkFile).use { zip ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.isDirectory) continue
                        val name = entry.name
                        when {
                            name == "resources.arsc" -> {
                                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                                ArscBinaryTranslator.collectUntranslatedCjk(bytes, false, emptyDict, TargetLang.FR, found)
                            }
                            ApkPipeline.isTranslatableResXml(name) -> {
                                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                                ArscBinaryTranslator.collectUntranslatedCjk(bytes, true, emptyDict, TargetLang.FR, found)
                            }
                            ApkPipeline.isDexEntry(name) -> {
                                zip.getInputStream(entry).use { ins ->
                                    tempDex.outputStream().use { out -> ins.copyTo(out) }
                                }
                                DexBinaryTranslator.collectUntranslatedCjk(tempDex, emptyDict, TargetLang.FR, found)
                            }
                        }
                    }
                }
            }
        } finally {
            tempDex.delete()
        }
        return found.size
    }

    fun inspectBeforeInstall(
        context: Context,
        signedApk: File,
        expectedSignerSha256: String? = null
    ): PreInstallVerdict {
        val manifest = runCatching { ApkManifestReader.readFromApk(signedApk) }.getOrDefault(ApkManifestInfo())
        val targetSigners = extractApkSignerSha256s(signedApk).ifEmpty {
            expectedSignerSha256?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { setOf(it) } ?: emptySet()
        }
        val frameworkSigners = readFrameworkSignerSha256s(context)
        val installed = if (manifest.packageName.isNotBlank()) {
            readInstalledAppInspection(context, manifest.packageName)
        } else {
            null
        }
        return evaluatePreInstall(
            manifestInfo = manifest,
            targetSignerSha256s = targetSigners,
            installedInfo = installed,
            frameworkSignerSha256s = frameworkSigners
        )
    }

    fun extractApkSignerSha256s(apkFile: File): Set<String> {
        if (!apkFile.isFile || apkFile.length() <= 0L) return emptySet()
        val fromVerifier = runCatching {
            val res = ApkVerifier.Builder(apkFile).build().verify()
            res.signerCertificates.map { sha256Bytes(it.encoded) }.toSet()
        }.getOrNull().orEmpty()
        if (fromVerifier.isNotEmpty()) return fromVerifier

        return runCatching {
            java.util.jar.JarFile(apkFile).use { jf ->
                val out = LinkedHashSet<String>()
                val entries = jf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val upper = entry.name.uppercase()
                    if (!entry.isDirectory && upper.startsWith("META-INF/") &&
                        (upper.endsWith(".RSA") || upper.endsWith(".DSA") || upper.endsWith(".EC"))
                    ) {
                        jf.getInputStream(entry).use { ins ->
                            val certFactory = java.security.cert.CertificateFactory.getInstance("X.509")
                            val certs = certFactory.generateCertificates(ins)
                            for (c in certs) {
                                out.add(sha256Bytes(c.encoded))
                            }
                        }
                    }
                }
                out
            }
        }.getOrDefault(emptySet())
    }

    fun readFrameworkSignerSha256s(context: Context): Set<String> {
        val out = LinkedHashSet<String>()
        readInstalledAppInspection(context, "android")?.let { out.addAll(it.signerSha256s) }
        val frameworkApk = File("/system/framework/framework-res.apk")
        if (frameworkApk.isFile && frameworkApk.canRead()) {
            out.addAll(extractApkSignerSha256s(frameworkApk))
        }
        return out
    }

    @Suppress("DEPRECATION")
    fun readInstalledAppInspection(context: Context, packageName: String): InstalledAppInspection? {
        val pm = context.packageManager
        val pkgInfo = runCatching {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                    pm.getPackageInfo(
                        packageName,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                    )
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                    pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                }
                else -> {
                    pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
                }
            }
        }.getOrNull() ?: return null

        val signers = LinkedHashSet<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo
            if (signingInfo != null) {
                val certs = if (signingInfo.hasMultipleSigners()) {
                    signingInfo.apkContentsSigners
                } else {
                    signingInfo.signingCertificateHistory
                }
                certs?.forEach { sig ->
                    signers.add(sha256Bytes(sig.toByteArray()))
                }
            }
        } else {
            pkgInfo.signatures?.forEach { sig ->
                signers.add(sha256Bytes(sig.toByteArray()))
            }
        }

        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode
        } else {
            pkgInfo.versionCode.toLong()
        }

        return InstalledAppInspection(
            packageName = packageName,
            versionCode = versionCode,
            versionName = pkgInfo.versionName.orEmpty(),
            signerSha256s = signers
        )
    }

    fun openSystemUninstallDialogIntent(packageName: String): Intent {
        return Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    private fun sha256Bytes(data: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(data).joinToString("") { "%02x".format(it) }
    }

    private fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { ins ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = ins.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
