package dz.autopro.cockpitstudio

import com.android.apksig.ApkVerifier
import org.jf.dexlib2.AccessFlags
import org.jf.dexlib2.DexFileFactory
import org.jf.dexlib2.HiddenApiRestriction
import org.jf.dexlib2.Opcode
import org.jf.dexlib2.Opcodes
import org.jf.dexlib2.iface.Annotation
import org.jf.dexlib2.iface.instruction.formats.Instruction21c
import org.jf.dexlib2.iface.reference.StringReference
import org.jf.dexlib2.iface.value.StringEncodedValue
import org.jf.dexlib2.immutable.ImmutableClassDef
import org.jf.dexlib2.immutable.ImmutableField
import org.jf.dexlib2.immutable.ImmutableMethod
import org.jf.dexlib2.immutable.ImmutableMethodImplementation
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction10x
import org.jf.dexlib2.immutable.instruction.ImmutableInstruction21c
import org.jf.dexlib2.immutable.reference.ImmutableStringReference
import org.jf.dexlib2.immutable.value.ImmutableStringEncodedValue
import org.jf.dexlib2.writer.io.FileDataStore
import org.jf.dexlib2.writer.pool.DexPool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class StudioEngineTest {

    @Test
    fun blocksClosedLinuxArk1668Units() {
        val blocked = AntiBrickGuard.evaluate(platformOverride = "ark1668", manufacturerOverride = "CarbitLink")
        assertFalse(blocked.safe)
        assertNotNull(blocked.blockedReason)

        val allowed = AntiBrickGuard.evaluate(platformOverride = "qcm6125", manufacturerOverride = "Qualcomm")
        assertTrue(allowed.safe)
    }

    @Test
    fun enforcesRegexParityAndApostrophes() {
        val dict = DictionaryRepository()
        val sampleCoolray = """[{"chinois":"冷却液温度过高","francais":"Surchauffe d'eau %1${'$'}s","english":"Coolant temp %1${'$'}s","arabe":"حرارة %1${'$'}s"}]"""
        dict.loadCoolrayJson(ByteArrayInputStream(sampleCoolray.toByteArray(Charsets.UTF_8)))

        val translated = dict.translate("冷却液温度过高", TargetLang.FR)
        // L'entrée dictionary sans placeholder vs avec placeholder doit valider RegexParity
        assertEquals(null, translated)

        val validPair = RegexParityGuard.verifyParity("你好 %1\$s\n", "Bonjour %1\$s\n")
        assertTrue(validPair.first)
        assertFalse(RegexParityGuard.verifyParity("你好 %1\$s", "Bonjour").first)
        assertEquals("L\u2019huile", RegexParityGuard.sanitizeTranslation("L'huile"))
    }

    @Test
    fun translatesBinaryArscAndSignsRealApk() {
        val dict = DictionaryRepository()
        val masterFile = File("src/main/assets/dicts/dictionnaire_menus.json")
        assertTrue("Master dictionary asset must exist", masterFile.exists())
        masterFile.inputStream().use { dict.loadMasterJson(it) }
        val extraFile = File("src/main/assets/dicts/mycar_cockpit_extra.json")
        assertTrue("Extra MyCar dictionary asset must exist", extraFile.exists())
        extraFile.inputStream().use { dict.loadExtraJson(it) }
        assertTrue(dict.totalEntries >= 1400)
        assertEquals("Étape 1 / 6", dict.translate("步骤 1 / 6", TargetLang.FR))
        assertEquals("Étape 2", dict.translate("第 2 步", TargetLang.FR))

        val arsc = buildMinimalUtf8Arsc(listOf("导航", "保存", "com.android.settings"))
        val layoutXml = buildMinimalBinaryLayoutXml(listOf("LinearLayout", "TextView", "工具准备", "首页"))
        val dummyDex = File.createTempFile("studio_test_in_", ".dex")
        val dummyApk = File.createTempFile("studio_test_in_", ".apk")
        val workDir = File(dummyApk.parentFile, "studio_test_work_${System.nanoTime()}")
        val outDexCheck = File.createTempFile("studio_test_out_", ".dex")
        try {
            buildMinimalTestDex(dummyDex)

            ZipOutputStream(dummyApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("resources.arsc"))
                zos.write(arsc)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("res/layout/activity_home.xml"))
                zos.write(layoutXml)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("classes.dex"))
                zos.write(dummyDex.readBytes())
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write(buildMinimalBinaryManifest("dz.autopro.test"))
                zos.closeEntry()
            }

            val p12File = File("src/main/assets/signer/autopro_apk_signer.p12")
            assertTrue("PKCS12 signer keystore must exist", p12File.exists())

            val report = p12File.inputStream().use { p12 ->
                ApkPipeline.processAndSign(dummyApk, workDir, dict, TargetLang.FR, p12)
            }

            assertTrue(report.signedApkFile.exists())
            val countedDetails = report.translatedItemsSummary.joinToString("\n")
            assertEquals("Counted items:\n$countedDetails", 6, report.translatedStrings)
            assertEquals("XML count mismatch:\n$countedDetails", 1, report.xmlFilesTranslated)
            assertEquals("DEX count mismatch:\n$countedDetails", 2, report.dexStringsTranslated)

            // Vérifier la signature cryptographique v1/v2/v3 via Google ApkVerifier
            val verifyRes = ApkVerifier.Builder(report.signedApkFile)
                .setMinCheckedPlatformVersion(21)
                .build()
                .verify()
            assertTrue(
                "Signed APK must verify cleanly: errors=${verifyRes.allErrors} warnings=${verifyRes.warnings}",
                verifyRes.isVerified
            )

            // Vérifier ARSC (STORED), res/layout XML et classes.dex traduits et valides
            ZipFile(report.signedApkFile).use { zf ->
                val arscEntry = zf.getEntry("resources.arsc")
                assertNotNull(arscEntry)
                assertEquals(ZipEntry.STORED, arscEntry.method)
                val outArsc = zf.getInputStream(arscEntry).use { it.readBytes() }
                assertTrue(String(outArsc, Charsets.UTF_8).contains("Navigation"))
                assertTrue(String(outArsc, Charsets.UTF_8).contains("Enregistrer"))

                val xmlEntry = zf.getEntry("res/layout/activity_home.xml")
                assertNotNull(xmlEntry)
                val outXmlText = String(zf.getInputStream(xmlEntry).use { it.readBytes() }, Charsets.UTF_16LE)
                assertTrue(outXmlText.contains("LinearLayout"))
                assertTrue(outXmlText.contains("Préparation des outils"))
                assertTrue(outXmlText.contains("Accueil"))

                val dexEntry = zf.getEntry("classes.dex")
                assertNotNull(dexEntry)
                zf.getInputStream(dexEntry).use { ins ->
                    outDexCheck.outputStream().use { out -> ins.copyTo(out) }
                }
                val parsedDex = DexFileFactory.loadDexFile(outDexCheck, null)
                val dexStrings = HashSet<String>()
                for (cls in parsedDex.classes) {
                    for (field in cls.fields) {
                        (field.initialValue as? StringEncodedValue)?.let { dexStrings.add(it.value) }
                    }
                    for (m in cls.methods) {
                        m.implementation?.instructions?.forEach { ins ->
                            if (ins is Instruction21c && ins.opcode == Opcode.CONST_STRING) {
                                (ins.reference as? StringReference)?.let { dexStrings.add(it.string) }
                            }
                        }
                    }
                }
                assertTrue("const-string in DEX must be translated", dexStrings.contains("Instructions de première utilisation"))
                assertTrue("static String field in DEX must be translated", dexStrings.contains("J\u2019ai compris"))
                assertTrue("ASCII key in DEX must stay untouched", dexStrings.contains("com.autopro.test.key"))
            }
        } finally {
            dummyDex.delete()
            outDexCheck.delete()
            dummyApk.delete()
            workDir.deleteRecursively()
        }
    }

    private fun buildMinimalTestDex(outFile: File) {
        val className = "Ldz/autopro/MyCarScreenKt;"
        val field = ImmutableField(
            className,
            "BTN_OK",
            "Ljava/lang/String;",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value or AccessFlags.FINAL.value,
            ImmutableStringEncodedValue("我已了解"),
            emptySet<Annotation>(),
            emptySet<HiddenApiRestriction>()
        )
        val method = ImmutableMethod(
            className,
            "renderHome",
            emptyList(),
            "V",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            emptySet<Annotation>(),
            emptySet<HiddenApiRestriction>(),
            ImmutableMethodImplementation(
                2,
                listOf(
                    ImmutableInstruction21c(Opcode.CONST_STRING, 0, ImmutableStringReference("首次使用说明")),
                    ImmutableInstruction21c(Opcode.CONST_STRING, 1, ImmutableStringReference("com.autopro.test.key")),
                    ImmutableInstruction10x(Opcode.RETURN_VOID)
                ),
                emptyList(),
                emptyList()
            )
        )
        val cls = ImmutableClassDef(
            className,
            AccessFlags.PUBLIC.value,
            "Ljava/lang/Object;",
            emptyList<String>(),
            null,
            emptySet<Annotation>(),
            listOf(field),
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
        // ResTable_header
        bb.putShort(0, 0x0002)
        bb.putShort(2, tableHeaderSize.toShort())
        bb.putInt(4, totalSize)
        bb.putInt(8, 0)
        // ResStringPool_header
        bb.putShort(tableHeaderSize, 0x0001)
        bb.putShort(tableHeaderSize + 2, poolHeaderSize.toShort())
        bb.putInt(tableHeaderSize + 4, poolSize)
        bb.putInt(tableHeaderSize + 8, strings.size)
        bb.putInt(tableHeaderSize + 12, 0)
        bb.putInt(tableHeaderSize + 16, 0x0100) // UTF8_FLAG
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

        // ResXMLTree_header (8 bytes)
        bb.putShort(0, 0x0003)
        bb.putShort(2, 8)
        bb.putInt(4, totalSize)

        // ResStringPool_header (UTF-16LE)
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

        // RES_XML_START_ELEMENT_TYPE (<manifest package="...">)
        val startOff = poolOff + poolSize
        bb.putShort(startOff, 0x0102)
        bb.putShort(startOff + 2, 16)
        bb.putInt(startOff + 4, startElemSize)
        bb.putInt(startOff + 8, 1) // lineNumber
        bb.putInt(startOff + 12, -1) // comment
        bb.putInt(startOff + 16, -1) // ns
        bb.putInt(startOff + 20, 0) // name = "manifest"
        bb.putShort(startOff + 24, 20) // attributeStart
        bb.putShort(startOff + 26, 20) // attributeSize
        bb.putShort(startOff + 28, 1) // attributeCount
        bb.putShort(startOff + 30, 0) // idIndex
        bb.putShort(startOff + 32, 0) // classIndex
        bb.putShort(startOff + 34, 0) // styleIndex
        // Attribute 0: package="..."
        val attrOff = startOff + 36
        bb.putInt(attrOff, -1) // ns
        bb.putInt(attrOff + 4, 1) // name = "package"
        bb.putInt(attrOff + 8, 2) // rawValue = packageName
        bb.putShort(attrOff + 12, 8) // typedValue.size
        bb.put(attrOff + 14, 0) // typedValue.res0
        bb.put(attrOff + 15, 0x03) // typedValue.dataType = TYPE_STRING
        bb.putInt(attrOff + 16, 2) // typedValue.data = packageName

        // RES_XML_END_ELEMENT_TYPE (</manifest>)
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

    private fun buildMinimalBinaryLayoutXml(strings: List<String>): ByteArray {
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
        val totalSize = 8 + poolSize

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
        return out
    }
}
