package dz.autopro.cockpitstudio.pont

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import dz.autopro.cockpitstudio.R
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class CatalogApp(
    val id: String,
    val name: String,
    val packageName: String,
    val versionName: String,
    val sizeBytes: Long,
    val source: String,
    val sha256: String,
    val apkUrl: String,
    val minSdk: Int,
    val category: String = "",
    val requiresLicense: Boolean = false,
    val locked: Boolean = false,
) {
    val hasVerifiedDigest: Boolean
        get() = PontDigest.isValidSha256Hex(sha256) && apkUrl.isNotBlank() && !locked
}

object PontDigest {
    private val HEX64_REGEX = Regex("^[a-fA-F0-9]{64}$")

    fun isValidSha256Hex(value: String): Boolean = HEX64_REGEX.matches(value.trim())

    fun sha256(file: File): String {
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

    fun sha256(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

data class ApkArchiveMetadata(
    val packageName: String,
    val minSdk: Int,
)

fun interface ApkMetadataReader {
    fun read(apkFile: File): ApkArchiveMetadata?
}

class AndroidApkMetadataReader(context: Context) : ApkMetadataReader {
    private val pm = context.applicationContext.packageManager

    @Suppress("DEPRECATION")
    override fun read(apkFile: File): ApkArchiveMetadata? {
        if (!apkFile.isFile) return null
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(0L))
        } else {
            pm.getPackageArchiveInfo(apkFile.absolutePath, 0)
        } ?: return null

        val pkgName = pkgInfo.packageName?.trim().orEmpty()
        if (pkgName.isEmpty()) return null

        val minSdk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            pkgInfo.applicationInfo?.minSdkVersion ?: 0
        } else {
            0
        }
        return ApkArchiveMetadata(packageName = pkgName, minSdk = minSdk)
    }
}

sealed class ApkVerifyResult {
    object Verified : ApkVerifyResult()
    data class Failed(
        val reason: InstallFailureReason,
        val detail: String,
    ) : ApkVerifyResult()
}

object PontApkVerifier {
    fun verifyDownloadedApk(
        app: CatalogApp,
        apkFile: File,
        metadataReader: ApkMetadataReader,
        headUnitSdk: Int = 0,
    ): ApkVerifyResult {
        if (!PontDigest.isValidSha256Hex(app.sha256)) {
            return ApkVerifyResult.Failed(InstallFailureReason.HASH_MISMATCH, "missing_sha256")
        }
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            return ApkVerifyResult.Failed(InstallFailureReason.HASH_MISMATCH, "empty_file")
        }
        if (app.sizeBytes > 0L && apkFile.length() != app.sizeBytes) {
            return ApkVerifyResult.Failed(
                InstallFailureReason.HASH_MISMATCH,
                "size_${apkFile.length()}_expected_${app.sizeBytes}",
            )
        }
        val actualHash = PontDigest.sha256(apkFile)
        if (!actualHash.equals(app.sha256.trim(), ignoreCase = true)) {
            return ApkVerifyResult.Failed(InstallFailureReason.HASH_MISMATCH, "sha256_mismatch")
        }

        val archiveMeta = metadataReader.read(apkFile)
            ?: return ApkVerifyResult.Failed(InstallFailureReason.HASH_MISMATCH, "invalid_apk_archive")

        if (!archiveMeta.packageName.equals(app.packageName.trim(), ignoreCase = false)) {
            return ApkVerifyResult.Failed(
                InstallFailureReason.HASH_MISMATCH,
                "package_${archiveMeta.packageName}_expected_${app.packageName}",
            )
        }
        if (archiveMeta.minSdk > 0 && headUnitSdk > 0 && archiveMeta.minSdk > headUnitSdk) {
            return ApkVerifyResult.Failed(
                InstallFailureReason.GENERIC,
                "Android SDK ${archiveMeta.minSdk}+ requis",
            )
        }
        return ApkVerifyResult.Verified
    }
}

data class CatalogLoadOutcome(
    val apps: List<CatalogApp>,
    val fromEmbeddedFallback: Boolean,
)

sealed class CatalogDownloadResult {
    object Ok : CatalogDownloadResult()
    object Cancelled : CatalogDownloadResult()
    data class Failed(val detail: String) : CatalogDownloadResult()
}

object PontCatalogRepository {

    private const val MAX_DOWNLOAD_BYTES = 250L * 1024L * 1024L

    fun loadEmbeddedFallback(context: Context): List<CatalogApp> {
        return context.resources.openRawResource(R.raw.catalog).use { parseCatalogJson(it) }
    }

    fun parseCatalogJson(input: InputStream): List<CatalogApp> {
        val raw = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parseCatalogJson(raw)
    }

    fun parseCatalogJson(raw: String): List<CatalogApp> {
        val root = JSONObject(raw)
        val arr = root.optJSONArray("apps") ?: return emptyList()
        val list = ArrayList<CatalogApp>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val app = parseSingleApp(obj) ?: continue
            list.add(app)
        }
        return list
    }

    private fun parseSingleApp(obj: JSONObject): CatalogApp? {
        val id = obj.optString("id").trim()
        val name = obj.optString("name").trim()
        val packageName = obj.optString("packageName").trim()
        if (id.isEmpty() || name.isEmpty() || packageName.isEmpty()) return null
        return CatalogApp(
            id = id,
            name = name,
            packageName = packageName,
            versionName = obj.optString("versionName", "1.0").trim().ifEmpty { "1.0" },
            sizeBytes = obj.optLong("sizeBytes", 0L).coerceAtLeast(0L),
            source = obj.optString("source", "AutoPro Coffre").trim().ifEmpty { "AutoPro Coffre" },
            sha256 = obj.optString("sha256", "").trim().lowercase(),
            apkUrl = obj.optString("apkUrl", "").trim(),
            minSdk = obj.optInt("minSdk", 21).coerceAtLeast(1),
            category = obj.optString("category", "").trim(),
            requiresLicense = obj.optBoolean("requiresLicense", false),
            locked = obj.optBoolean("locked", false),
        )
    }

    fun resolveApkUrl(apiBaseUrl: String, rawApkUrl: String): String {
        val trimmed = rawApkUrl.trim()
        if (trimmed.isEmpty()) return ""
        return when {
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("/") -> "${apiBaseUrl.trimEnd('/')}$trimmed"
            else -> ""
        }
    }

    fun fetchCatalog(
        apiBaseUrl: String,
        licenseKey: String,
        hwid: String,
        fallbackContext: Context,
        bearerToken: String = "",
    ): CatalogLoadOutcome {
        val urlStr = "${apiBaseUrl.trimEnd('/')}/api/pont/catalog"
        val remoteApps = runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/json")
                if (bearerToken.isNotBlank()) setRequestProperty("Authorization", "Bearer $bearerToken")
                if (licenseKey.isNotBlank() && !licenseKey.contains("*")) {
                    setRequestProperty("x-license-key", licenseKey)
                }
                if (hwid.isNotBlank()) setRequestProperty("x-device-hwid", hwid)
            }
            try {
                if (conn.responseCode !in 200..299) {
                    return@runCatching null
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val parsed = parseCatalogJson(body)
                parsed.ifEmpty { null }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()

        return if (remoteApps != null) {
            CatalogLoadOutcome(apps = remoteApps, fromEmbeddedFallback = false)
        } else {
            CatalogLoadOutcome(apps = loadEmbeddedFallback(fallbackContext), fromEmbeddedFallback = true)
        }
    }

    fun prepareAppMetadata(
        apiBaseUrl: String,
        appId: String,
        licenseKey: String,
        hwid: String,
        bearerToken: String = "",
    ): CatalogApp? {
        val safeId = appId.trim()
        if (!Regex("^[a-z0-9-]+$").matches(safeId)) return null
        val urlStr = "${apiBaseUrl.trimEnd('/')}/api/pont/prepare/$safeId"
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 40_000
                setRequestProperty("Accept", "application/json")
                if (bearerToken.isNotBlank()) setRequestProperty("Authorization", "Bearer $bearerToken")
                if (licenseKey.isNotBlank() && !licenseKey.contains("*")) {
                    setRequestProperty("x-license-key", licenseKey)
                }
                if (hwid.isNotBlank()) setRequestProperty("x-device-hwid", hwid)
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val root = JSONObject(body)
                val appJson = root.optJSONObject("app") ?: return@runCatching null
                parseSingleApp(appJson)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    fun downloadApkToFile(
        resolvedUrl: String,
        destFile: File,
        licenseKey: String,
        hwid: String,
        isCancelled: () -> Boolean,
        bearerToken: String = "",
    ): CatalogDownloadResult {
        if (!resolvedUrl.startsWith("https://", ignoreCase = true)) {
            return CatalogDownloadResult.Failed("URL APK non sécurisée")
        }
        return runCatching {
            destFile.parentFile?.mkdirs()
            val initialHost = URL(resolvedUrl).host
            var currentUrl = resolvedUrl
            var activeConn: HttpURLConnection? = null
            try {
                for (hop in 0..3) {
                    if (isCancelled()) {
                        runCatching { destFile.delete() }
                        return@runCatching CatalogDownloadResult.Cancelled
                    }
                    val urlObj = URL(currentUrl)
                    val sameOrigin = urlObj.host.equals(initialHost, ignoreCase = true)
                    val conn = (urlObj.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 12_000
                        readTimeout = 45_000
                        instanceFollowRedirects = false
                        if (sameOrigin) {
                            if (bearerToken.isNotBlank()) setRequestProperty("Authorization", "Bearer $bearerToken")
                            if (licenseKey.isNotBlank() && !licenseKey.contains("*")) {
                                setRequestProperty("x-license-key", licenseKey)
                            }
                            if (hwid.isNotBlank()) setRequestProperty("x-device-hwid", hwid)
                        }
                    }
                    val code = conn.responseCode
                    if (code in setOf(301, 302, 303, 307, 308)) {
                        val location = conn.getHeaderField("Location").orEmpty().trim()
                        conn.disconnect()
                        if (location.isEmpty() || hop == 3) {
                            return@runCatching CatalogDownloadResult.Failed("Redirection HTTP $code")
                        }
                        val nextUrl = URL(urlObj, location).toString()
                        if (!nextUrl.startsWith("https://", ignoreCase = true)) {
                            return@runCatching CatalogDownloadResult.Failed("Redirection APK non sécurisée")
                        }
                        currentUrl = nextUrl
                        continue
                    }
                    activeConn = conn
                    break
                }
                val conn = activeConn
                    ?: return@runCatching CatalogDownloadResult.Failed("Trop de redirections")
                if (conn.responseCode !in 200..299) {
                    return@runCatching CatalogDownloadResult.Failed("HTTP ${conn.responseCode}")
                }
                val contentLength = conn.contentLengthLong
                if (contentLength > MAX_DOWNLOAD_BYTES) {
                    return@runCatching CatalogDownloadResult.Failed("APK trop volumineux")
                }
                var total = 0L
                val buf = ByteArray(16 * 1024)
                conn.inputStream.use { ins ->
                    destFile.outputStream().buffered().use { fos ->
                        while (true) {
                            if (isCancelled()) {
                                runCatching { destFile.delete() }
                                return@runCatching CatalogDownloadResult.Cancelled
                            }
                            val read = ins.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_DOWNLOAD_BYTES) {
                                runCatching { destFile.delete() }
                                return@runCatching CatalogDownloadResult.Failed("Limite de taille dépassée")
                            }
                            fos.write(buf, 0, read)
                        }
                    }
                }
                if (total <= 0L) {
                    runCatching { destFile.delete() }
                    CatalogDownloadResult.Failed("Fichier vide")
                } else {
                    CatalogDownloadResult.Ok
                }
            } finally {
                activeConn?.disconnect()
            }
        }.getOrElse { exc ->
            runCatching { destFile.delete() }
            CatalogDownloadResult.Failed(exc.message ?: "network")
        }
    }

    fun formatMegabytes(sizeBytes: Long): String {
        if (sizeBytes <= 0L) return "-"
        val mb = sizeBytes.toDouble() / (1024.0 * 1024.0)
        return String.format(java.util.Locale.US, "%.1f", mb)
    }

    fun parseAndroidApiLevel(release: String): Int {
        val clean = release.trim().substringBefore('.').toIntOrNull() ?: return 0
        return when (clean) {
            5 -> 21
            6 -> 23
            7 -> 24
            8 -> 26
            9 -> 28
            10 -> 29
            11 -> 30
            12 -> 31
            13 -> 33
            14 -> 34
            15 -> 35
            16 -> 36
            else -> if (clean >= 21) clean else 0
        }
    }
}
