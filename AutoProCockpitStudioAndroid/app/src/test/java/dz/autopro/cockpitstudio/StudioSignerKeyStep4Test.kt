package dz.autopro.cockpitstudio

import com.android.apksig.ApkVerifier
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.interfaces.RSAPrivateKey
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class StudioSignerKeyStep4Test {

    @Test
    fun generatesStableRsa2048KeyWithCnAutoProSignerAcrossReloads() {
        val tempRoot = createTempTestDir("signer_stable")
        try {
            val first = DeviceSignerKeyManager.loadOrCreateSignerInDir(tempRoot)
            assertEquals("RSA", first.privateKey.algorithm)
            assertTrue(first.privateKey is RSAPrivateKey)
            assertEquals(2048, (first.privateKey as RSAPrivateKey).modulus.bitLength())
            assertTrue(
                "Subject must contain CN=AutoPro Signer, got ${first.certificate.subjectX500Principal.name}",
                first.certificate.subjectX500Principal.name.contains("CN=AutoPro Signer")
            )
            assertEquals(64, first.sha256Hex.length)

            val reloaded = DeviceSignerKeyManager.loadOrCreateSignerInDir(tempRoot)
            assertEquals(first.sha256Hex, reloaded.sha256Hex)
            assertEquals(first.certificate.encoded.toList(), reloaded.certificate.encoded.toList())
            assertEquals(first.privateKey.encoded.toList(), reloaded.privateKey.encoded.toList())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun exportsAndImportsEncryptedBackupWithPassphraseVerification() {
        val dirSource = createTempTestDir("signer_src")
        val dirTarget = createTempTestDir("signer_dst")
        try {
            val original = DeviceSignerKeyManager.loadOrCreateSignerInDir(dirSource)

            // Reject short passphrase on export
            var shortRejected = false
            try {
                DeviceSignerKeyManager.exportIdentityToEncryptedJson(original, "123")
            } catch (_: IllegalArgumentException) {
                shortRejected = true
            }
            assertTrue("Short passphrase must be rejected", shortRejected)

            val backupJson = DeviceSignerKeyManager.exportIdentityToEncryptedJson(original, "AutoPro-Secret-2026")
            val parsed = JSONObject(backupJson)
            assertEquals("autopro-signer-backup-v1", parsed.getString("format"))
            assertFalse(backupJson.contains("AutoPro-Secret-2026"))

            // Wrong passphrase fails
            var wrongRejected = false
            try {
                DeviceSignerKeyManager.importIdentityFromEncryptedJsonToDir(dirTarget, backupJson, "mauvais-mot")
            } catch (_: IllegalArgumentException) {
                wrongRejected = true
            }
            assertTrue("Wrong passphrase must fail decryption", wrongRejected)

            // Tampered ciphertext fails AES-GCM / AAD verification
            val tampered = JSONObject(backupJson).apply {
                val orig = getString("encryptedPrivateKey")
                val flipped = (if (orig.first() == 'A') "B" else "A") + orig.drop(1)
                put("encryptedPrivateKey", flipped)
            }.toString()
            var tamperedRejected = false
            try {
                DeviceSignerKeyManager.importIdentityFromEncryptedJsonToDir(dirTarget, tampered, "AutoPro-Secret-2026")
            } catch (_: Exception) {
                tamperedRejected = true
            }
            assertTrue("Tampered backup JSON must fail", tamperedRejected)

            // Valid passphrase restores exact same signer key & certificate into target dir
            val imported = DeviceSignerKeyManager.importIdentityFromEncryptedJsonToDir(
                dirTarget,
                backupJson,
                "AutoPro-Secret-2026"
            )
            assertEquals(original.sha256Hex, imported.sha256Hex)
            assertEquals(original.certificate.encoded.toList(), imported.certificate.encoded.toList())
            assertEquals(original.privateKey.encoded.toList(), imported.privateKey.encoded.toList())

            val persistedReload = DeviceSignerKeyManager.loadOrCreateSignerInDir(dirTarget)
            assertEquals(original.sha256Hex, persistedReload.sha256Hex)
        } finally {
            dirSource.deleteRecursively()
            dirTarget.deleteRecursively()
        }
    }

    @Test
    fun signedApkUsingPersistedDeviceKeyVerifiesCleanlyAcrossRestarts() {
        val signerDir = createTempTestDir("signer_apk")
        val work1 = createTempTestDir("signer_work1")
        val work2 = createTempTestDir("signer_work2")
        val dummyApk = File.createTempFile("step4_in_", ".apk")
        try {
            ZipOutputStream(dummyApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write(buildMinimalBinaryManifest("dz.autopro.step4signer"))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("resources.arsc"))
                zos.write(buildMinimalUtf8Arsc(listOf("导航")))
                zos.closeEntry()
            }

            val dict = DictionaryRepository()
            val id1 = DeviceSignerKeyManager.loadOrCreateSignerInDir(signerDir)
            val rep1 = ApkPipeline.processAndSign(dummyApk, work1, dict, TargetLang.FR, id1)

            val id2 = DeviceSignerKeyManager.loadOrCreateSignerInDir(signerDir)
            val rep2 = ApkPipeline.processAndSign(dummyApk, work2, dict, TargetLang.FR, id2)

            assertEquals(rep1.signerSha256, rep2.signerSha256)
            val v1 = ApkVerifier.Builder(rep1.signedApkFile).setMinCheckedPlatformVersion(21).build().verify()
            val v2 = ApkVerifier.Builder(rep2.signedApkFile).setMinCheckedPlatformVersion(21).build().verify()
            assertTrue("v1 verify=${v1.allErrors}", v1.isVerified)
            assertTrue("v2 verify=${v2.allErrors}", v2.isVerified)
            assertEquals(
                v1.signerCertificates.first().encoded.toList(),
                v2.signerCertificates.first().encoded.toList()
            )
        } finally {
            signerDir.deleteRecursively()
            work1.deleteRecursively()
            work2.deleteRecursively()
            dummyApk.delete()
        }
    }

    private fun createTempTestDir(prefix: String): File {
        val dir = File(System.getProperty("java.io.tmpdir"), "${prefix}_${System.nanoTime()}")
        dir.mkdirs()
        return dir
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
