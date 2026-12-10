package dz.autopro.cockpitstudio

import com.android.apksig.ApkSigner
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class ApkBuildReport(
    val signedApkFile: File,
    val backupFile: File,
    val backupSha256: String,
    val totalStrings: Int,
    val translatedStrings: Int,
    val xmlFilesTranslated: Int,
    val cloudTranslatedStrings: Int,
    val skippedStrings: Int,
    val blockedErrors: Int,
    val outputSizeBytes: Long
)

object ApkPipeline {

    private class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            bytesWritten += len
        }
    }

    fun isTranslatableResXml(entryName: String): Boolean {
        val lower = entryName.lowercase()
        if (!lower.endsWith(".xml")) return false
        return lower.startsWith("res/layout") ||
            lower.startsWith("res/menu") ||
            lower.startsWith("res/xml") ||
            lower.startsWith("res/navigation")
    }

    fun processAndSign(
        inputApk: File,
        workDir: File,
        dict: DictionaryRepository,
        lang: TargetLang,
        signerP12Stream: InputStream,
        cloudBatchTranslator: ((List<String>) -> Map<String, String>)? = null,
        onProgress: ((String) -> Unit)? = null
    ): ApkBuildReport {
        AntiBrickGuard.validateTargetApkPath(inputApk.absolutePath)?.let {
            throw SecurityException(it)
        }

        workDir.mkdirs()
        val backupFile = File(workDir, "original_backup.apk")
        inputApk.copyTo(backupFile, overwrite = true)
        val backupSha = sha256File(backupFile)

        var cloudTranslatedCount = 0
        if (cloudBatchTranslator != null) {
            onProgress?.invoke("Analyse des chaînes chinoises restantes (ARSC + XML)...")
            val missingCjk = LinkedHashSet<String>()
            ZipFile(inputApk).use { zipScan ->
                val entries = zipScan.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name
                    if (name == "resources.arsc") {
                        val bytes = zipScan.getInputStream(entry).use { it.readBytes() }
                        ArscBinaryTranslator.collectUntranslatedCjk(bytes, false, dict, lang, missingCjk)
                    } else if (isTranslatableResXml(name)) {
                        val bytes = zipScan.getInputStream(entry).use { it.readBytes() }
                        ArscBinaryTranslator.collectUntranslatedCjk(bytes, true, dict, lang, missingCjk)
                    }
                }
            }

            if (missingCjk.isNotEmpty()) {
                // Prioriser d'abord les libellés d'écran (courts/moyens) puis les textes longs (max 360)
                val ordered = missingCjk
                    .filter { it.length <= 600 }
                    .sortedBy { it.length }
                    .take(360)
                val batches = ordered.chunked(30)
                for ((idx, batch) in batches.withIndex()) {
                    onProgress?.invoke("Traduction Cloud AutoPro : lot ${idx + 1}/${batches.size} (${batch.size} textes)...")
                    val translated = runCatching { cloudBatchTranslator(batch) }.getOrDefault(emptyMap())
                    for ((src, dst) in translated) {
                        dict.putCloudTranslation(src, lang, dst)
                        cloudTranslatedCount++
                    }
                }
            }
        }

        val alignedUnsigned = File(workDir, "aligned_unsigned.apk")
        val signedApk = File(workDir, "AutoPro_Cockpit_Translated_Signed.apk")

        var totalStrings = 0
        var translatedStrings = 0
        var xmlFilesTranslated = 0
        var skippedStrings = 0
        var blockedErrors = 0

        onProgress?.invoke("Réécriture ARSC + Layouts XML + Alignement ZIP...")
        ZipFile(inputApk).use { zipIn ->
            CountingOutputStream(BufferedOutputStream(FileOutputStream(alignedUnsigned))).use { countOut ->
                ZipOutputStream(countOut).use { zipOut ->
                    val entries = zipIn.entries()
                    while (entries.hasMoreElements()) {
                        val srcEntry = entries.nextElement()
                        val name = srcEntry.name
                        if (srcEntry.isDirectory) continue
                        if (isSignatureFile(name)) continue

                        val rawBytes = zipIn.getInputStream(srcEntry).use { it.readBytes() }
                        val finalBytes: ByteArray
                        if (name == "resources.arsc") {
                            val res = ArscBinaryTranslator.translate(rawBytes, dict, lang)
                            totalStrings += res.totalStrings
                            translatedStrings += res.translatedCount
                            skippedStrings += res.skippedStyledOrSystem
                            blockedErrors += res.errorCount
                            finalBytes = res.bytes
                        } else if (isTranslatableResXml(name)) {
                            val res = ArscBinaryTranslator.translateBinaryXml(rawBytes, dict, lang)
                            if (res.translatedCount > 0) {
                                xmlFilesTranslated++
                                totalStrings += res.totalStrings
                                translatedStrings += res.translatedCount
                                skippedStrings += res.skippedStyledOrSystem
                                blockedErrors += res.errorCount
                            }
                            finalBytes = res.bytes
                        } else {
                            finalBytes = rawBytes
                        }

                        val shouldStore = name == "resources.arsc" ||
                            name.endsWith(".so", ignoreCase = true) ||
                            srcEntry.method == ZipEntry.STORED

                        val outEntry = ZipEntry(name)
                        if (shouldStore) {
                            val align = if (name.endsWith(".so", ignoreCase = true)) 4096 else 4
                            zipOut.flush()
                            val headerWithoutExtra = 30L + name.toByteArray(Charsets.UTF_8).size
                            val dataPos = countOut.bytesWritten + headerWithoutExtra
                            val rem = (dataPos % align).toInt()
                            val pad = if (rem == 0) 0 else align - rem

                            outEntry.method = ZipEntry.STORED
                            outEntry.size = finalBytes.size.toLong()
                            outEntry.compressedSize = finalBytes.size.toLong()
                            outEntry.crc = crc32(finalBytes)
                            if (pad > 0) {
                                outEntry.extra = ByteArray(pad)
                            }
                        } else {
                            outEntry.method = ZipEntry.DEFLATED
                        }

                        zipOut.putNextEntry(outEntry)
                        zipOut.write(finalBytes)
                        zipOut.closeEntry()
                    }
                }
            }
        }

        onProgress?.invoke("Signature cryptographique v1 + v2 + v3...")
        val (privKey, cert) = loadSignerKeystore(signerP12Stream)
        val signerConfig = ApkSigner.SignerConfig.Builder("AUTOPRO_DZ", privKey, listOf(cert)).build()
        val signerBuilder = ApkSigner.Builder(listOf(signerConfig))
            .setInputApk(alignedUnsigned)
            .setOutputApk(signedApk)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
        try {
            signerBuilder.build().sign()
        } catch (_: com.android.apksig.apk.MinSdkVersionException) {
            signerBuilder.setMinSdkVersion(21).build().sign()
        }

        alignedUnsigned.delete()

        return ApkBuildReport(
            signedApkFile = signedApk,
            backupFile = backupFile,
            backupSha256 = backupSha,
            totalStrings = totalStrings,
            translatedStrings = translatedStrings,
            xmlFilesTranslated = xmlFilesTranslated,
            cloudTranslatedStrings = cloudTranslatedCount,
            skippedStrings = skippedStrings,
            blockedErrors = blockedErrors,
            outputSizeBytes = signedApk.length()
        )
    }

    private fun isSignatureFile(name: String): Boolean {
        val upper = name.uppercase()
        return upper.startsWith("META-INF/") && (
            upper == "META-INF/MANIFEST.MF" ||
                upper.endsWith(".SF") ||
                upper.endsWith(".RSA") ||
                upper.endsWith(".DSA") ||
                upper.endsWith(".EC")
            )
    }

    private fun loadSignerKeystore(p12Stream: InputStream): Pair<PrivateKey, X509Certificate> {
        val pass = "autopro2026".toCharArray()
        val ks = KeyStore.getInstance("PKCS12")
        p12Stream.use { ks.load(it, pass) }
        val alias = ks.aliases().nextElement()
        val key = ks.getKey(alias, pass) as PrivateKey
        val cert = ks.getCertificate(alias) as X509Certificate
        return key to cert
    }

    private fun crc32(data: ByteArray): Long {
        val crc = CRC32()
        crc.update(data)
        return crc.value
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
