package dz.autopro.cockpitstudio

import org.jf.dexlib2.AccessFlags
import org.jf.dexlib2.HiddenApiRestriction
import org.jf.dexlib2.Opcode
import org.jf.dexlib2.Opcodes
import org.jf.dexlib2.iface.Annotation
import org.jf.dexlib2.immutable.ImmutableClassDef
import org.jf.dexlib2.immutable.ImmutableMethod
import org.jf.dexlib2.immutable.ImmutableMethodImplementation
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction10x
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction21c
import org.jf.dexlib2.immutable.reference.ImmutableStringReference
import org.jf.dexlib2.writer.io.FileDataStore
import org.jf.dexlib2.writer.pool.DexPool
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class StudioMissingAndMemoryStep5Test {

    @Test
    fun validCloudTranslationEntersDictLocalJsonAndInvalidDoesNot() {
        val tempRoot = createTempTestDir("step5_memory")
        val dictLocalFile = File(tempRoot, "dict_local.json")
        val workDir = File(tempRoot, "work")
        val dummyApk = File.createTempFile("step5_mem_in_", ".apk")
        try {
            ZipOutputStream(dummyApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write(buildMinimalBinaryManifest("dz.autopro.step5mem"))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("resources.arsc"))
                zos.write(buildMinimalUtf8Arsc(listOf("云端全新菜单", "进度 %1\$d")))
                zos.closeEntry()
            }

            val dict = DictionaryRepository()
            dict.attachLocalMemoryFile(dictLocalFile, loadExisting = false)
            val signer = DeviceSignerKeyManager.generateEphemeralSigner()

            val report = ApkPipeline.processAndSign(
                inputApk = dummyApk,
                workDir = workDir,
                dict = dict,
                lang = TargetLang.FR,
                signerIdentity = signer,
                cloudBatchDiagnosticTranslator = { _, _, _ ->
                    CloudBatchOutcome(
                        translations = linkedMapOf(
                            "云端全新菜单" to "Nouveau menu Cloud",
                            "进度 %1\$d" to "%1\$d %." // Doit être rejeté (symbole % isolé)
                        ),
                        httpCode = 200
                    )
                }
            )

            assertEquals(1, report.cloudTranslatedStrings)
            assertTrue("dict_local.json must be created", dictLocalFile.exists())

            val parsed = JSONObject(dictLocalFile.readText(Charsets.UTF_8))
            val entrees = parsed.getJSONArray("entrees")
            assertEquals(1, entrees.length())
            val first = entrees.getJSONObject(0)
            assertEquals("云端全新菜单", first.getString("zh"))
            assertEquals("Nouveau menu Cloud", first.getString("fr"))
            assertEquals("dict_local.json", first.getString("src"))

            // Rechargement dans un nouveau DictionaryRepository : plus besoin du Cloud
            val reloaded = DictionaryRepository()
            reloaded.attachLocalMemoryFile(dictLocalFile, loadExisting = true)
            assertEquals("Nouveau menu Cloud", reloaded.translate("云端全新菜单", TargetLang.FR))
            assertNull(reloaded.translate("进度 %1\$d", TargetLang.FR))
            assertEquals(1, reloaded.localMemoryEntryCount())
        } finally {
            tempRoot.deleteRecursively()
            dummyApk.delete()
        }
    }

    @Test
    fun exportsMissingStringsAsTsvCompatibleWithDictToolsMerge() {
        val tempRoot = createTempTestDir("step5_tsv")
        val workDir = File(tempRoot, "work")
        val dummyDex = File.createTempFile("step5_tsv_dex_", ".dex")
        val dummyApk = File.createTempFile("step5_tsv_in_", ".apk")
        try {
            buildTestDexWithStrings(dummyDex, listOf("全新未知界面", "短"))
            ZipOutputStream(dummyApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write(buildMinimalBinaryManifest("dz.autopro.step5tsv"))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("resources.arsc"))
                zos.write(buildMinimalUtf8Arsc(listOf("无线网络扩展模式", "全新未知界面")))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write(dummyDex.readBytes())
                zos.closeEntry()
            }

            val dict = DictionaryRepository()
            val sampleDict = """
                {
                  "entrees": [
                    {"zh": "无线网络", "fr": "Wi-Fi", "exact": true, "src": "dictionnaire_menus.json"}
                  ]
                }
            """.trimIndent()
            dict.loadFusionneJson(sampleDict.byteInputStream(Charsets.UTF_8))

            val signer = DeviceSignerKeyManager.generateEphemeralSigner()
            val report = ApkPipeline.processAndSign(dummyApk, workDir, dict, TargetLang.FR, signer)

            val tsvFile = report.missingStringsFile
            assertNotNull(tsvFile)
            assertEquals("a_traduire.tsv", tsvFile!!.name)
            assertTrue(tsvFile.exists())

            val lines = tsvFile.readLines(Charsets.UTF_8)
            assertEquals(
                "chinois\tnb_apk\tsource\tlongueur\tcouverture\tfrancais\tremarque",
                lines[0]
            )
            assertEquals(4, lines.size)

            val rows = lines.drop(1).map { it.split('\t') }
            rows.forEach { cols ->
                assertEquals("Every TSV row must have 7 columns", 7, cols.size)
                assertEquals("1", cols[1])
            }

            val combinedRow = rows.first { it[0] == "全新未知界面" }
            assertEquals("arsc+dex", combinedRow[2])
            assertEquals("aucune", combinedRow[4])

            val partialRow = rows.first { it[0] == "无线网络扩展模式" }
            assertEquals("arsc", partialRow[2])
            assertEquals("partielle", partialRow[4])

            val shortRow = rows.last()
            assertEquals("短", shortRow[0])
            assertEquals("mot court : correspondance exacte seulement", shortRow[6])
        } finally {
            tempRoot.deleteRecursively()
            dummyDex.delete()
            dummyApk.delete()
        }
    }

    @Test
    fun countsDistinctChineseStringsOnApkImportInspection() {
        val dummyDex = File.createTempFile("step5_cnt_dex_", ".dex")
        val dummyApk = File.createTempFile("step5_cnt_in_", ".apk")
        try {
            buildTestDexWithStrings(dummyDex, listOf("共享中文词条", "仅代码中文"))
            ZipOutputStream(dummyApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write(buildMinimalBinaryManifest("dz.autopro.step5count"))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("resources.arsc"))
                zos.write(buildMinimalUtf8Arsc(listOf("共享中文词条", "仅资源中文", "EnglishOnly")))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write(dummyDex.readBytes())
                zos.closeEntry()
            }

            val count = PreInstallChecker.countDistinctChineseStrings(dummyApk)
            // Distinct CJK: 共享中文词条, 仅资源中文, 仅代码中文 -> 3
            assertEquals(3, count)
        } finally {
            dummyDex.delete()
            dummyApk.delete()
        }
    }

    private fun createTempTestDir(prefix: String): File {
        val dir = File(System.getProperty("java.io.tmpdir"), "${prefix}_${System.nanoTime()}")
        dir.mkdirs()
        return dir
    }

    private fun buildTestDexWithStrings(outFile: File, literals: List<String>) {
        val className = "Ldz/autopro/Step5TestScreen;"
        val instructions = ArrayList<ImmutableInstruction21c>()
        literals.forEachIndexed { idx, literal ->
            instructions.add(ImmutableInstruction21c(Opcode.CONST_STRING, idx % 8, ImmutableStringReference(literal)))
        }
        val allInstructions = instructions + ImmutableInstruction10x(Opcode.RETURN_VOID)
        val method = ImmutableMethod(
            className,
            "run",
            emptyList(),
            "V",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            emptySet<Annotation>(),
            emptySet<HiddenApiRestriction>(),
            ImmutableMethodImplementation(8, allInstructions, emptyList(), emptyList())
        )
        val cls = ImmutableClassDef(
            className,
            AccessFlags.PUBLIC.value,
            "Ljava/lang/Object;",
            emptyList<String>(),
            null,
            emptySet<Annotation>(),
            emptyList(),
            listOf(method)
        )
        val pool = DexPool(Opcodes.getDefault())
        pool.internClass(cls)
        pool.writeTo(FileDataStore(outFile))
    }

    private fun buildMinimalUtf8Arsc(strings: List<String>): ByteArray {
        val strOut = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for (i in strings.indices) {
            offsets[i] = strOut.size()
            val s = strings[i]
            val utf8 = s.toByteArray(Charsets.UTF_8)
            strOut.write(s.length)
            strOut.write(utf8.size)
            strOut.write(utf8)
            strOut.write(0)
        }
        while (strOut.size() % 4 != 0) strOut.write(0)
        val stringsBlob = strOut.toByteArray()

        val poolHeaderSize = 28
        val stringsStart = poolHeaderSize + strings.size * 4
        val poolSize = stringsStart + stringsBlob.size
        val tableHeaderSize = 12
        val totalSize = tableHeaderSize + poolSize

        val out = ByteArray(totalSize)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0, 0x0002)
        bb.putShort(2, tableHeaderSize.toShort())
        bb.putInt(4, totalSize)
        bb.putInt(8, 0)
        bb.putShort(tableHeaderSize, 0x0001)
        bb.putShort(tableHeaderSize + 2, poolHeaderSize.toShort())
        bb.putInt(tableHeaderSize + 4, poolSize)
        bb.putInt(tableHeaderSize + 8, strings.size)
        bb.putInt(tableHeaderSize + 12, 0)
        bb.putInt(tableHeaderSize + 16, 0x0100)
        bb.putInt(tableHeaderSize + 20, stringsStart)
        bb.putInt(tableHeaderSize + 24, 0)
        for (i in offsets.indices) {
            bb.putInt(tableHeaderSize + poolHeaderSize + i * 4, offsets[i])
        }
        System.arraycopy(stringsBlob, 0, out, tableHeaderSize + stringsStart, stringsBlob.size)
        return out
    }

    private fun buildMinimalBinaryManifest(packageName: String): ByteArray {
        val strings = listOf("manifest", "package", packageName)
        val strOut = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        for (i in strings.indices) {
            offsets[i] = strOut.size()
            val s = strings[i]
            val utf16 = s.toByteArray(Charsets.UTF_16LE)
            strOut.write(s.length and 0xFF)
            strOut.write((s.length ushr 8) and 0xFF)
            strOut.write(utf16)
            strOut.write(0)
            strOut.write(0)
        }
        while (strOut.size() % 4 != 0) strOut.write(0)
        val stringsBlob = strOut.toByteArray()

        val poolHeaderSize = 28
        val stringsStart = poolHeaderSize + strings.size * 4
        val poolSize = stringsStart + stringsBlob.size
        val startElemSize = 16 + 20 + 20
        val endElemSize = 24
        val totalSize = 8 + poolSize + startElemSize + endElemSize

        val out = ByteArray(totalSize)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        bb.putShort(0, 0x0003)
        bb.putShort(2, 8)
        bb.putInt(4, totalSize)

        val poolOff = 8
        bb.putShort(poolOff, 0x0001)
        bb.putShort(poolOff + 2, poolHeaderSize.toShort())
        bb.putInt(poolOff + 4, poolSize)
        bb.putInt(poolOff + 8, strings.size)
        bb.putInt(poolOff + 12, 0)
        bb.putInt(poolOff + 16, 0)
        bb.putInt(poolOff + 20, stringsStart)
        bb.putInt(poolOff + 24, 0)
        for (i in offsets.indices) {
            bb.putInt(poolOff + poolHeaderSize + i * 4, offsets[i])
        }
        System.arraycopy(stringsBlob, 0, out, poolOff + stringsStart, stringsBlob.size)

        val startOff = poolOff + poolSize
        bb.putShort(startOff, 0x0102)
        bb.putShort(startOff + 2, 16)
        bb.putInt(startOff + 4, startElemSize)
        bb.putInt(startOff + 8, 1)
        bb.putInt(startOff + 12, -1)
        bb.putInt(startOff + 16, -1)
        bb.putInt(startOff + 20, 0)
        bb.putShort(startOff + 24, 20)
        bb.putShort(startOff + 26, 20)
        bb.putShort(startOff + 28, 1)
        bb.putShort(startOff + 30, 0)
        bb.putShort(startOff + 32, 0)
        bb.putShort(startOff + 34, 0)
        val attrOff = startOff + 36
        bb.putInt(attrOff, -1)
        bb.putInt(attrOff + 4, 1)
        bb.putInt(attrOff + 8, 2)
        bb.putShort(attrOff + 12, 8)
        bb.put(attrOff + 14, 0)
        bb.put(attrOff + 15, 0x03)
        bb.putInt(attrOff + 16, 2)

        val endOff = startOff + startElemSize
        bb.putShort(endOff, 0x0103)
        bb.putShort(endOff + 2, 16)
        bb.putInt(endOff + 4, endElemSize)
        bb.putInt(endOff + 8, 1)
        bb.putInt(endOff + 12, -1)
        bb.putInt(endOff + 16, -1)
        bb.putInt(endOff + 20, 0)
        return out
    }
}
