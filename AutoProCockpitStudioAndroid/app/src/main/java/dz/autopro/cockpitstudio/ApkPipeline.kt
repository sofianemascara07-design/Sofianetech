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
    val dexStringsTranslated: Int,
    val cloudTranslatedStrings: Int,
    val skippedStrings: Int,
    val blockedErrors: Int,
    val outputSizeBytes: Long,
    val translatedItemsSummary: List<String> = emptyList()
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

    private val DEX_NAME_REGEX = Regex("""^classes\d*\.dex$""", RegexOption.IGNORE_CASE)

    fun isTranslatableResXml(entryName: String): Boolean {
        val lower = entryName.lowercase()
        if (!lower.endsWith(".xml")) return false
        if (lower == "androidmanifest.xml") return false
        return lower.startsWith("res/") || lower.startsWith("r/")
    }

    fun isDexEntry(entryName: String): Boolean {
        return DEX_NAME_REGEX.matches(entryName.trim())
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
            onProgress?.invoke("Analyse complète (ARSC + XML + code DEX)...")
            val arscXmlMissing = LinkedHashSet<String>()
            val dexMissing = LinkedHashSet<String>()
            val tempDexScan = File(workDir, "_scan_tmp.dex")
            ZipFile(inputApk).use { zipScan ->
                val entries = zipScan.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val name = entry.name
                    if (name == "resources.arsc") {
                        val bytes = zipScan.getInputStream(entry).use { it.readBytes() }
                        ArscBinaryTranslator.collectUntranslatedCjk(bytes, false, dict, lang, arscXmlMissing)
                    } else if (isTranslatableResXml(name)) {
                        val bytes = zipScan.getInputStream(entry).use { it.readBytes() }
                        ArscBinaryTranslator.collectUntranslatedCjk(bytes, true, dict, lang, arscXmlMissing)
                    } else if (isDexEntry(name)) {
                        onProgress?.invoke("Analyse bytecode $name...")
                        zipScan.getInputStream(entry).use { ins ->
                            tempDexScan.outputStream().use { out -> ins.copyTo(out) }
                        }
                        DexBinaryTranslator.collectUntranslatedCjk(tempDexScan, dict, lang, dexMissing)
                    }
                }
            }
            tempDexScan.delete()

            // Prioriser les chaînes UI ARSC/XML puis les chaînes DEX triées par longueur (écrans + boutons d'abord)
            val prioritized = LinkedHashSet<String>()
            arscXmlMissing.filter { it.length <= 600 }.sortedBy { it.length }.forEach { prioritized.add(it) }
            dexMissing.filter { it.length <= 600 }.sortedBy { it.length }.forEach { prioritized.add(it) }

            if (prioritized.isNotEmpty()) {
                val ordered = prioritized.take(450)
                val batches = ordered.chunked(45)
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
        val tempDexIn = File(workDir, "_dex_in.dex")
        val tempDexOut = File(workDir, "_dex_out.dex")

        var totalStrings = 0
        var translatedStrings = 0
        var xmlFilesTranslated = 0
        var dexStringsTranslated = 0
        var skippedStrings = 0
        var blockedErrors = 0
        val translatedItemsSummary = ArrayList<String>()

        onProgress?.invoke("Réécriture ARSC + XML + DEX + Alignement ZIP...")
        ZipFile(inputApk).use { zipIn ->
            CountingOutputStream(BufferedOutputStream(FileOutputStream(alignedUnsigned))).use { countOut ->
                ZipOutputStream(countOut).use { zipOut ->
                    val entries = zipIn.entries()
                    while (entries.hasMoreElements()) {
                        val srcEntry = entries.nextElement()
                        val name = srcEntry.name
                        if (srcEntry.isDirectory) continue
                        if (isSignatureFile(name)) continue

                        val finalBytes: ByteArray
                        if (isDexEntry(name)) {
                            onProgress?.invoke("Traduction $name (Compose/Kotlin/Java)...")
                            zipIn.getInputStream(srcEntry).use { ins ->
                                tempDexIn.outputStream().use { out -> ins.copyTo(out) }
                            }
                            val dexRes = DexBinaryTranslator.translateDexFile(tempDexIn, tempDexOut, dict, lang)
                            totalStrings += dexRes.totalDexStringsScanned
                            if (dexRes.modified && tempDexOut.exists()) {
                                translatedStrings += dexRes.translatedCount
                                dexStringsTranslated += dexRes.translatedCount
                                dexRes.translatedItems.take(50).forEach { translatedItemsSummary.add("[$name] $it") }
                                finalBytes = tempDexOut.readBytes()
                            } else {
                                finalBytes = tempDexIn.readBytes()
                            }
                            tempDexIn.delete()
                            tempDexOut.delete()
                        } else {
                            val rawBytes = zipIn.getInputStream(srcEntry).use { it.readBytes() }
                            if (name == "resources.arsc") {
                                val res = ArscBinaryTranslator.translate(rawBytes, dict, lang)
                                totalStrings += res.totalStrings
                                translatedStrings += res.translatedCount
                                skippedStrings += res.skippedStyledOrSystem
                                blockedErrors += res.errorCount
                                res.translatedItems.take(50).forEach { translatedItemsSummary.add("[ARSC] $it") }
                                finalBytes = res.bytes
                            } else if (isTranslatableResXml(name)) {
                                val res = ArscBinaryTranslator.translateBinaryXml(rawBytes, dict, lang)
                                if (res.translatedCount > 0) {
                                    xmlFilesTranslated++
                                    totalStrings += res.totalStrings
                                    translatedStrings += res.translatedCount
                                    skippedStrings += res.skippedStyledOrSystem
                                    blockedErrors += res.errorCount
                                    res.translatedItems.take(50).forEach { translatedItemsSummary.add("[$name] $it") }
                                }
                                finalBytes = res.bytes
                            } else {
                                finalBytes = rawBytes
                            }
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
        tempDexIn.delete()
        tempDexOut.delete()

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
            dexStringsTranslated = dexStringsTranslated,
            cloudTranslatedStrings = cloudTranslatedCount,
            skippedStrings = skippedStrings,
            blockedErrors = blockedErrors,
            outputSizeBytes = signedApk.length(),
            translatedItemsSummary = translatedItemsSummary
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
