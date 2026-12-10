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
    val translatedItemsSummary: List<String> = emptyList(),
    val arscStringsTranslated: Int = 0,
    val xmlStringsTranslated: Int = 0,
    val cloudDiagnosticNote: String = "",
    val remainingUntranslatedCount: Int = 0,
    val missingStringsFile: File? = null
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

    internal fun chunkForCloud(
        items: List<String>,
        maxItems: Int = 20,
        maxChars: Int = 4800
    ): List<List<String>> {
        if (items.isEmpty()) return emptyList()
        val batches = ArrayList<List<String>>()
        var current = ArrayList<String>(maxItems)
        var currentChars = 0
        for (item in items) {
            if (current.size >= maxItems || (current.isNotEmpty() && currentChars + item.length > maxChars)) {
                batches.add(current)
                current = ArrayList(maxItems)
                currentChars = 0
            }
            current.add(item)
            currentChars += item.length
        }
        if (current.isNotEmpty()) {
            batches.add(current)
        }
        return batches
    }

    fun processAndSign(
        inputApk: File,
        workDir: File,
        dict: DictionaryRepository,
        lang: TargetLang,
        signerP12Stream: InputStream,
        cloudBatchTranslator: ((List<String>) -> Map<String, String>)? = null,
        onProgress: ((String) -> Unit)? = null,
        cloudBatchDiagnosticTranslator: ((batch: List<String>, batchIndex: Int, totalBatches: Int) -> CloudBatchOutcome)? = null,
        onLog: ((String) -> Unit)? = null
    ): ApkBuildReport {
        AntiBrickGuard.validateTargetApkPath(inputApk.absolutePath)?.let {
            throw SecurityException(it)
        }

        workDir.mkdirs()
        val backupFile = File(workDir, "original_backup.apk")
        inputApk.copyTo(backupFile, overwrite = true)
        val backupSha = sha256File(backupFile)

        val effectiveCloudRunner: ((List<String>, Int, Int) -> CloudBatchOutcome)? = when {
            cloudBatchDiagnosticTranslator != null -> cloudBatchDiagnosticTranslator
            cloudBatchTranslator != null -> { batch, _, _ ->
                runCatching { CloudBatchOutcome(translations = cloudBatchTranslator(batch)) }
                    .getOrElse { exc ->
                        CloudBatchOutcome(errorReason = "Erreur Cloud : ${exc.message ?: exc.javaClass.simpleName}")
                    }
            }
            else -> null
        }

        var cloudTranslatedCount = 0
        var cloudRegexRejectedTotal = 0
        val cloudFailureReasons = LinkedHashSet<String>()
        if (effectiveCloudRunner != null) {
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

            // Prioriser les chaînes UI ARSC/XML puis les chaînes DEX triées par longueur (écrans + boutons puis longs textes)
            val prioritized = LinkedHashSet<String>()
            arscXmlMissing.filter { it.length <= 2000 }.sortedBy { it.length }.forEach { prioritized.add(it) }
            dexMissing.filter { it.length <= 2000 }.sortedBy { it.length }.forEach { prioritized.add(it) }

            if (prioritized.isEmpty()) {
                onLog?.invoke("Cloud AutoPro : aucune chaîne chinoise restante à envoyer.")
            } else {
                val ordered = prioritized.take(600)
                val batches = chunkForCloud(ordered, maxItems = 20, maxChars = 4800)
                onLog?.invoke("Cloud AutoPro : ${ordered.size} chaînes détectées -> ${batches.size} lots (max 20/lot · 1er appel 65s pour réveil Render).")

                var consecutiveAiUnavailable = 0
                var consecutiveTransportErrors = 0
                val batchQueue = ArrayDeque<List<String>>(batches)
                var logicalBatchIdx = 0
                val initialTotal = batches.size

                while (batchQueue.isNotEmpty()) {
                    val batch = batchQueue.removeFirst()
                    val displayTotal = maxOf(initialTotal, logicalBatchIdx + batchQueue.size + 1)
                    val waitHint = if (logicalBatchIdx == 0) " (réveil serveur Render, jusqu'à 65s...)" else ""
                    onProgress?.invoke("Traduction Cloud AutoPro : lot ${logicalBatchIdx + 1}/$displayTotal (${batch.size} textes)$waitHint")

                    val outcome = runCatching {
                        effectiveCloudRunner(batch, logicalBatchIdx, displayTotal)
                    }.getOrElse { exc ->
                        CloudBatchOutcome(errorReason = "Exception Cloud : ${exc.message ?: exc.javaClass.simpleName}")
                    }

                    // Si corps trop gros (HTTP 413) et lot > 1 texte, découper automatiquement en 2 sous-lots
                    if (outcome.bodyTooLarge && batch.size > 1) {
                        val mid = batch.size / 2
                        val left = batch.subList(0, mid)
                        val right = batch.subList(mid, batch.size)
                        onLog?.invoke("Lot ${logicalBatchIdx + 1} : HTTP 413 (corps trop gros pour ${batch.size} textes), découpage automatique en ${left.size}+${right.size}.")
                        cloudFailureReasons.add("HTTP 413 découpé (${left.size}+${right.size})")
                        batchQueue.addFirst(right)
                        batchQueue.addFirst(left)
                        logicalBatchIdx++
                        continue
                    }

                    var batchAccepted = 0
                    var localRegexRejected = 0
                    for ((src, rawDst) in outcome.translations) {
                        val normalizedDst = rawDst
                            .replace("\r\n", "\n")
                            .replace("\r", "\n")
                            .trim(' ', '\t')
                        if (normalizedDst.isBlank() ||
                            normalizedDst.startsWith("[${lang.apiName}]") ||
                            RegexParityGuard.containsCjk(normalizedDst)
                        ) {
                            localRegexRejected++
                            continue
                        }
                        val cleanDst = RegexParityGuard.sanitizeTranslation(normalizedDst)
                        val parity = RegexParityGuard.verifyParity(src, cleanDst)
                        if (!parity.first) {
                            localRegexRejected++
                            onLog?.invoke("Rejet regex Cloud (${parity.second}) : ${src.take(40)}")
                            continue
                        }
                        dict.putCloudTranslation(src, lang, cleanDst)
                        cloudTranslatedCount++
                        batchAccepted++
                    }

                    val totalBatchRejected = outcome.rejectedRegexCount + localRegexRejected
                    cloudRegexRejectedTotal += totalBatchRejected

                    if (outcome.errorReason != null) {
                        cloudFailureReasons.add(outcome.errorReason)
                        onLog?.invoke("Cloud lot ${logicalBatchIdx + 1}/$displayTotal échoué : ${outcome.errorReason} (tentatives: ${outcome.attemptsUsed})")
                    } else if (totalBatchRejected > 0 || outcome.fallbackPrefixCount > 0) {
                        onLog?.invoke("Cloud lot ${logicalBatchIdx + 1}/$displayTotal : +$batchAccepted validé(s), $totalBatchRejected rejeté(s) regex, ${outcome.fallbackPrefixCount} non traduit(s).")
                    } else {
                        onLog?.invoke("Cloud lot ${logicalBatchIdx + 1}/$displayTotal : +$batchAccepted traduction(s) validée(s).")
                    }

                    if (outcome.authRejected) {
                        onLog?.invoke("Arrêt Cloud : jeton refusé ou session expirée.")
                        break
                    }
                    if (outcome.aiUnavailableOnServer) {
                        consecutiveAiUnavailable++
                        if (consecutiveAiUnavailable >= 2) {
                            onLog?.invoke("Arrêt Cloud : IA indisponible côté serveur sur 2 lots consécutifs.")
                            break
                        }
                    } else {
                        consecutiveAiUnavailable = 0
                    }
                    if (batchAccepted == 0 && (outcome.serverSleepingOrTimeout || outcome.httpCode < 0)) {
                        consecutiveTransportErrors++
                        if (consecutiveTransportErrors >= 3) {
                            onLog?.invoke("Arrêt Cloud : 3 échecs réseau/délai consécutifs.")
                            break
                        }
                    } else if (batchAccepted > 0) {
                        consecutiveTransportErrors = 0
                    }

                    logicalBatchIdx++
                    if (batchQueue.isNotEmpty() && batchAccepted > 0) {
                        runCatching { Thread.sleep(250L) }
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
        var arscStringsTranslated = 0
        var xmlFilesTranslated = 0
        var xmlStringsTranslated = 0
        var dexStringsTranslated = 0
        var skippedStrings = 0
        var blockedErrors = 0
        val translatedItemsSummary = ArrayList<String>()
        val remainingMissing = LinkedHashSet<String>()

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
                            val activeDexFile = if (dexRes.modified && tempDexOut.exists()) tempDexOut else tempDexIn
                            DexBinaryTranslator.collectUntranslatedCjk(activeDexFile, dict, lang, remainingMissing)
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
                                arscStringsTranslated += res.translatedCount
                                skippedStrings += res.skippedStyledOrSystem
                                blockedErrors += res.errorCount
                                res.translatedItems.take(50).forEach { translatedItemsSummary.add("[ARSC] $it") }
                                finalBytes = res.bytes
                                ArscBinaryTranslator.collectUntranslatedCjk(finalBytes, false, dict, lang, remainingMissing)
                            } else if (isTranslatableResXml(name)) {
                                val res = ArscBinaryTranslator.translateBinaryXml(rawBytes, dict, lang)
                                if (res.translatedCount > 0) {
                                    xmlFilesTranslated++
                                    xmlStringsTranslated += res.translatedCount
                                    totalStrings += res.totalStrings
                                    translatedStrings += res.translatedCount
                                    skippedStrings += res.skippedStyledOrSystem
                                    blockedErrors += res.errorCount
                                    res.translatedItems.take(50).forEach { translatedItemsSummary.add("[$name] $it") }
                                }
                                finalBytes = res.bytes
                                ArscBinaryTranslator.collectUntranslatedCjk(finalBytes, true, dict, lang, remainingMissing)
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

        if (cloudTranslatedCount > 0) {
            runCatching {
                val saved = dict.flushLearnedCache()
                if (saved > 0) {
                    onLog?.invoke("Mémoire locale mise à jour : $saved traduction(s) Cloud enregistrées hors-ligne.")
                }
            }
        }

        val missingFile: File? = if (remainingMissing.isNotEmpty()) {
            runCatching {
                val outMissing = File(workDir, "chaines_manquantes.json")
                val arr = org.json.JSONArray()
                remainingMissing.sortedBy { it.length }.forEach { zh ->
                    arr.put(org.json.JSONObject().apply {
                        put("zh", zh)
                        put("fr", "")
                        put("en", "")
                        put("ar", "")
                    })
                }
                outMissing.writeText(arr.toString(2), Charsets.UTF_8)
                outMissing
            }.getOrNull()
        } else {
            null
        }

        val cloudDiagnosticNote = buildString {
            if (cloudFailureReasons.isNotEmpty()) {
                append(cloudFailureReasons.first())
                if (cloudFailureReasons.size > 1) {
                    append(" (+${cloudFailureReasons.size - 1} autre(s))")
                }
            } else if (cloudRegexRejectedTotal > 0) {
                append("$cloudRegexRejectedTotal rejet(s) RegexParity (%s/%d/\\n)")
            }
        }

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
            translatedItemsSummary = translatedItemsSummary,
            arscStringsTranslated = arscStringsTranslated,
            xmlStringsTranslated = xmlStringsTranslated,
            cloudDiagnosticNote = cloudDiagnosticNote,
            remainingUntranslatedCount = remainingMissing.size,
            missingStringsFile = missingFile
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
