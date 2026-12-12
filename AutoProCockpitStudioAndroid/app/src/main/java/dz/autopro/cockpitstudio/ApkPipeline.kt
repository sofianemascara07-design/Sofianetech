package dz.autopro.cockpitstudio

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

data class ZipEntryLayout(
    val name: String,
    val method: Int,
    val localHeaderOffset: Long,
    val dataOffset: Long,
    val compressedSize: Long,
    val uncompressedSize: Long
)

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
    val missingStringsFile: File? = null,
    val minSdkVersion: Int = 21,
    val v1Signed: Boolean = true,
    val verifiedByApkVerifier: Boolean = true,
    val signerSha256: String = "",
    val manifestInfo: ApkManifestInfo = ApkManifestInfo()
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
        signerIdentity: SignerIdentity,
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
        val manifestInfo = ApkManifestReader.readFromApk(inputApk)
        val minSdk = manifestInfo.minSdkVersion.coerceAtLeast(1)
        val useV1Signing = minSdk < 24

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
        val remainingMissingSources = LinkedHashMap<String, LinkedHashSet<String>>()

        fun recordMissing(items: Iterable<String>, sourceTag: String) {
            for (s in items) {
                remainingMissing.add(s)
                remainingMissingSources.getOrPut(s) { LinkedHashSet() }.add(sourceTag)
            }
        }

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
                            val dexMissing = LinkedHashSet<String>()
                            DexBinaryTranslator.collectUntranslatedCjk(activeDexFile, dict, lang, dexMissing)
                            recordMissing(dexMissing, "dex")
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
                                val arscMissing = LinkedHashSet<String>()
                                ArscBinaryTranslator.collectUntranslatedCjk(finalBytes, false, dict, lang, arscMissing)
                                recordMissing(arscMissing, "arsc")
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
                                val xmlMissing = LinkedHashSet<String>()
                                ArscBinaryTranslator.collectUntranslatedCjk(finalBytes, true, dict, lang, xmlMissing)
                                recordMissing(xmlMissing, "xml")
                            } else {
                                finalBytes = rawBytes
                            }
                        }

                        val shouldStore = name == "resources.arsc" ||
                            name.endsWith(".so", ignoreCase = true) ||
                            srcEntry.method == ZipEntry.STORED

                        val outEntry = ZipEntry(name)
                        if (shouldStore) {
                            // Android 11+ exige resources.arsc STORED aligné 4 octets ; Android 15 (16 Ko) exige .so alignés 16384 octets (-P 16)
                            val align = if (name.endsWith(".so", ignoreCase = true)) 16384 else 4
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

        val sigSchemesLabel = if (useV1Signing) "v1 + v2 + v3" else "v2 + v3 (minSdk=$minSdk >= 24)"
        onProgress?.invoke("Signature cryptographique $sigSchemesLabel...")
        val privKey = signerIdentity.privateKey
        val cert = signerIdentity.certificate
        val signerConfig = ApkSigner.SignerConfig.Builder("AUTOPRO_DZ", privKey, listOf(cert)).build()
        if (signedApk.exists()) signedApk.delete()
        ApkSigner.Builder(listOf(signerConfig))
            .setInputApk(alignedUnsigned)
            .setOutputApk(signedApk)
            .setMinSdkVersion(minSdk)
            .setV1SigningEnabled(useV1Signing)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .build()
            .sign()

        alignedUnsigned.delete()

        onProgress?.invoke("Vérification cryptographique ApkVerifier...")
        val verifyRes = ApkVerifier.Builder(signedApk)
            .setMinCheckedPlatformVersion(minSdk)
            .build()
            .verify()
        if (!verifyRes.isVerified) {
            val reasons = verifyRes.allErrors
                .map { it.toString() }
                .distinct()
                .take(5)
                .joinToString(" ; ")
            signedApk.delete()
            throw IllegalStateException(
                "Vérification ApkVerifier échouée : ${reasons.ifBlank { "signature APK invalide" }}"
            )
        }
        val effectiveCert = verifyRes.signerCertificates.firstOrNull() ?: cert
        val signerSha256 = sha256Bytes(effectiveCert.encoded)
        onLog?.invoke("ApkVerifier OK ($sigSchemesLabel · SHA-256 signataire: ${signerSha256.take(16)}...)")

        if (cloudTranslatedCount > 0) {
            runCatching {
                val saved = dict.flushLearnedCache()
                if (saved > 0) {
                    onLog?.invoke("Mémoire locale dict_local.json mise à jour : $saved traduction(s) Cloud enregistrées hors-ligne.")
                }
            }
        }

        val missingFile: File? = if (remainingMissingSources.isNotEmpty()) {
            runCatching {
                val outMissing = File(workDir, "a_traduire.tsv")
                outMissing.writeText(buildMissingStringsTsv(remainingMissingSources, dict), Charsets.UTF_8)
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
            missingStringsFile = missingFile,
            minSdkVersion = minSdk,
            v1Signed = useV1Signing,
            verifiedByApkVerifier = true,
            signerSha256 = signerSha256,
            manifestInfo = manifestInfo
        )
    }

    fun buildMissingStringsTsv(
        missingSources: Map<String, Set<String>>,
        dict: DictionaryRepository
    ): String {
        val sb = StringBuilder()
        sb.append("chinois\tnb_apk\tsource\tlongueur\tcouverture\tfrancais\tremarque\n")
        val sorted = missingSources.entries
            .map { it.key to it.value }
            .sortedWith(compareBy({ it.first.length <= 3 }, { it.first.length }, { it.first }))
        for ((rawZh, srcTags) in sorted) {
            val cleanZh = rawZh
                .replace("\r\n", "\\n")
                .replace("\r", "\\n")
                .replace("\n", "\\n")
                .replace("\t", " ")
            val sourceLabel = srcTags.sorted().joinToString("+").ifBlank { "apk" }
            val coverage = if (dict.hasPartialCoverage(rawZh)) "partielle" else "aucune"
            val remark = if (rawZh.length <= 3) "mot court : correspondance exacte seulement" else ""
            sb.append(cleanZh)
                .append('\t')
                .append(1)
                .append('\t')
                .append(sourceLabel)
                .append('\t')
                .append(rawZh.length)
                .append('\t')
                .append(coverage)
                .append('\t')
                .append("")
                .append('\t')
                .append(remark)
                .append('\n')
        }
        return sb.toString()
    }

    fun inspectZipEntryLayout(apkFile: File): List<ZipEntryLayout> {
        val layouts = ArrayList<ZipEntryLayout>()
        RandomAccessFile(apkFile, "r").use { raf ->
            val fileLen = raf.length()
            if (fileLen < 22L) return emptyList()
            val searchStart = (fileLen - 65557L).coerceAtLeast(0L)
            val tailLen = (fileLen - searchStart).toInt()
            val tail = ByteArray(tailLen)
            raf.seek(searchStart)
            raf.readFully(tail)

            var eocdInTail = -1
            for (i in (tailLen - 22) downTo 0) {
                if (tail[i] == 0x50.toByte() &&
                    tail[i + 1] == 0x4b.toByte() &&
                    tail[i + 2] == 0x05.toByte() &&
                    tail[i + 3] == 0x06.toByte()
                ) {
                    val commentLen = (tail[i + 20].toInt() and 0xFF) or ((tail[i + 21].toInt() and 0xFF) shl 8)
                    if (i + 22 + commentLen == tailLen) {
                        eocdInTail = i
                        break
                    }
                }
            }
            if (eocdInTail < 0) return emptyList()

            val eocdBuf = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
            val entryCount = eocdBuf.getShort(eocdInTail + 10).toInt() and 0xFFFF
            val cdSize = eocdBuf.getInt(eocdInTail + 12).toLong() and 0xFFFFFFFFL
            val cdOffset = eocdBuf.getInt(eocdInTail + 16).toLong() and 0xFFFFFFFFL
            if (cdOffset + cdSize > fileLen) return emptyList()

            val cdBytes = ByteArray(cdSize.toInt())
            raf.seek(cdOffset)
            raf.readFully(cdBytes)
            val cdBuf = ByteBuffer.wrap(cdBytes).order(ByteOrder.LITTLE_ENDIAN)

            var pos = 0
            val lfhBuf = ByteArray(30)
            for (idx in 0 until entryCount) {
                if (pos + 46 > cdBytes.size) break
                if (cdBuf.getInt(pos) != 0x02014b50) break
                val method = cdBuf.getShort(pos + 10).toInt() and 0xFFFF
                val compSize = cdBuf.getInt(pos + 20).toLong() and 0xFFFFFFFFL
                val uncompSize = cdBuf.getInt(pos + 24).toLong() and 0xFFFFFFFFL
                val nameLen = cdBuf.getShort(pos + 28).toInt() and 0xFFFF
                val extraLen = cdBuf.getShort(pos + 30).toInt() and 0xFFFF
                val commentLen = cdBuf.getShort(pos + 32).toInt() and 0xFFFF
                val localOff = cdBuf.getInt(pos + 42).toLong() and 0xFFFFFFFFL
                if (pos + 46 + nameLen > cdBytes.size) break
                val name = String(cdBytes, pos + 46, nameLen, Charsets.UTF_8)

                if (localOff + 30 <= fileLen) {
                    raf.seek(localOff)
                    raf.readFully(lfhBuf)
                    val lfh = ByteBuffer.wrap(lfhBuf).order(ByteOrder.LITTLE_ENDIAN)
                    if (lfh.getInt(0) == 0x04034b50) {
                        val lhNameLen = lfh.getShort(26).toInt() and 0xFFFF
                        val lhExtraLen = lfh.getShort(28).toInt() and 0xFFFF
                        val dataOffset = localOff + 30L + lhNameLen + lhExtraLen
                        layouts.add(
                            ZipEntryLayout(
                                name = name,
                                method = method,
                                localHeaderOffset = localOff,
                                dataOffset = dataOffset,
                                compressedSize = compSize,
                                uncompressedSize = uncompSize
                            )
                        )
                    }
                }
                pos += 46 + nameLen + extraLen + commentLen
            }
        }
        return layouts
    }

    internal fun isSignatureFile(name: String): Boolean {
        val upper = name.uppercase().trimStart('/')
        if (!upper.startsWith("META-INF/")) return false
        val fileName = upper.removePrefix("META-INF/")
        if (fileName.contains('/')) return false
        return fileName == "MANIFEST.MF" ||
            fileName.endsWith(".SF") ||
            fileName.endsWith(".RSA") ||
            fileName.endsWith(".DSA") ||
            fileName.endsWith(".EC") ||
            fileName.endsWith(".MF")
    }

    private fun crc32(data: ByteArray): Long {
        val crc = CRC32()
        crc.update(data)
        return crc.value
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
