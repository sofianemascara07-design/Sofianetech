package dz.autopro.cockpitstudio

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class SignerIdentity(
    val privateKey: PrivateKey,
    val certificate: X509Certificate,
    val sha256Hex: String
)

interface LocalPrivateKeyProtector {
    fun seal(rawPrivateKeyPkcs8: ByteArray): ByteArray
    fun unseal(sealedData: ByteArray): ByteArray
}

object PlainFilePrivateKeyProtector : LocalPrivateKeyProtector {
    override fun seal(rawPrivateKeyPkcs8: ByteArray): ByteArray = rawPrivateKeyPkcs8
    override fun unseal(sealedData: ByteArray): ByteArray = sealedData
}

object AndroidKeyStorePrivateKeyProtector : LocalPrivateKeyProtector {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val WRAP_ALIAS = "autopro_studio_signer_wrap_v1"
    private const val GCM_TAG_BITS = 128

    private fun getOrCreateWrapKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = runCatching { ks.getKey(WRAP_ALIAS, null) as? SecretKey }.getOrNull()
        if (existing != null) return existing

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            throw IllegalStateException("AndroidKeyStore AES/GCM requires API 23+")
        }
        val keyGen = javax.crypto.KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            WRAP_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    override fun seal(rawPrivateKeyPkcs8: ByteArray): ByteArray {
        val key = getOrCreateWrapKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(rawPrivateKeyPkcs8)
        val out = ByteArrayOutputStream(2 + iv.size + ciphertext.size)
        out.write(1) // format version
        out.write(iv.size and 0xFF)
        out.write(iv)
        out.write(ciphertext)
        return out.toByteArray()
    }

    override fun unseal(sealedData: ByteArray): ByteArray {
        if (sealedData.size < 4 || sealedData[0].toInt() != 1) {
            throw IllegalArgumentException("Format de clé privée chiffrée invalide.")
        }
        val ivLen = sealedData[1].toInt() and 0xFF
        if (2 + ivLen >= sealedData.size) {
            throw IllegalArgumentException("IV de clé privée invalide.")
        }
        val iv = sealedData.copyOfRange(2, 2 + ivLen)
        val ciphertext = sealedData.copyOfRange(2 + ivLen, sealedData.size)
        val key = getOrCreateWrapKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }
}

object DeviceSignerKeyManager {

    private const val SIGNER_DIR_NAME = "autopro_apk_signer_v1"
    private const val ENC_KEY_FILE = "signer_key.enc"
    private const val CERT_FILE = "signer_cert.der"
    private const val EXPORT_FORMAT = "autopro-signer-backup-v1"
    private const val PBKDF2_ITERATIONS = 120_000
    private const val MIN_PASSPHRASE_LENGTH = 6

    private val OID_SHA256_WITH_RSA = byteArrayOf(
        0x06, 0x09, 0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 0x01, 0x01, 0x0b
    )
    private val OID_COMMON_NAME = byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x03)
    private val OID_ORGANIZATION = byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x0a)
    private val OID_COUNTRY = byteArrayOf(0x06, 0x03, 0x55, 0x04, 0x06)

    @Synchronized
    fun loadOrCreateSigner(context: Context): SignerIdentity {
        val dir = File(context.applicationContext.noBackupFilesDir, SIGNER_DIR_NAME)
        val protector = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            AndroidKeyStorePrivateKeyProtector
        } else {
            PlainFilePrivateKeyProtector
        }
        return loadOrCreateSignerInDir(dir, protector)
    }

    @Synchronized
    fun peekExistingSignerSha256(context: Context): String? {
        val dir = File(context.applicationContext.noBackupFilesDir, SIGNER_DIR_NAME)
        val keyFile = File(dir, ENC_KEY_FILE)
        val certFile = File(dir, CERT_FILE)
        if (!keyFile.isFile || !certFile.isFile || keyFile.length() == 0L || certFile.length() == 0L) {
            return null
        }
        return runCatching {
            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(certFile.readBytes())) as X509Certificate
            sha256Hex(cert.encoded)
        }.getOrNull()
    }

    @Synchronized
    fun loadOrCreateSignerInDir(
        signerDir: File,
        protector: LocalPrivateKeyProtector = PlainFilePrivateKeyProtector
    ): SignerIdentity {
        if (!signerDir.exists()) signerDir.mkdirs()
        val keyFile = File(signerDir, ENC_KEY_FILE)
        val certFile = File(signerDir, CERT_FILE)

        if (keyFile.isFile && certFile.isFile && keyFile.length() > 0L && certFile.length() > 0L) {
            val loaded = runCatching {
                val rawPkcs8 = protector.unseal(keyFile.readBytes())
                val privKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(rawPkcs8))
                val cert = CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(certFile.readBytes())) as X509Certificate
                SignerIdentity(
                    privateKey = privKey,
                    certificate = cert,
                    sha256Hex = sha256Hex(cert.encoded)
                )
            }.getOrNull()
            if (loaded != null) {
                return loaded
            }
        }

        val generated = generateEphemeralSigner()
        saveIdentityToDir(signerDir, generated, protector)
        return generated
    }

    fun generateEphemeralSigner(commonName: String = "AutoPro Signer"): SignerIdentity {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, SecureRandom())
        val kp = kpg.generateKeyPair()
        val cert = buildSelfSignedX509(kp, commonName = commonName)
        return SignerIdentity(
            privateKey = kp.private,
            certificate = cert,
            sha256Hex = sha256Hex(cert.encoded)
        )
    }

    @Synchronized
    fun exportSignerJson(
        context: Context,
        passphrase: String
    ): String {
        val identity = loadOrCreateSigner(context)
        return exportIdentityToEncryptedJson(identity, passphrase)
    }

    @Synchronized
    fun importSignerJson(
        context: Context,
        encryptedJson: String,
        passphrase: String
    ): SignerIdentity {
        val dir = File(context.applicationContext.noBackupFilesDir, SIGNER_DIR_NAME)
        val protector = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            AndroidKeyStorePrivateKeyProtector
        } else {
            PlainFilePrivateKeyProtector
        }
        return importIdentityFromEncryptedJsonToDir(dir, encryptedJson, passphrase, protector)
    }

    fun exportIdentityToEncryptedJson(identity: SignerIdentity, passphrase: String): String {
        val chars = passphrase.toCharArray()
        require(chars.size >= MIN_PASSPHRASE_LENGTH) {
            "La phrase secrète doit contenir au moins $MIN_PASSPHRASE_LENGTH caractères."
        }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val aesKey = deriveAesKey(chars, salt)
        chars.fill('\u0000')

        val rawPkcs8 = identity.privateKey.encoded
        val certDer = identity.certificate.encoded
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, aesKey, GCMParameterSpec(128, iv))
        cipher.updateAAD(certDer)
        val encryptedKey = cipher.doFinal(rawPkcs8)

        return JSONObject().apply {
            put("format", EXPORT_FORMAT)
            put("iterations", PBKDF2_ITERATIONS)
            put("salt", b64Encode(salt))
            put("iv", b64Encode(iv))
            put("certificateDer", b64Encode(certDer))
            put("encryptedPrivateKey", b64Encode(encryptedKey))
            put("sha256", identity.sha256Hex)
        }.toString(2)
    }

    @Synchronized
    fun importIdentityFromEncryptedJsonToDir(
        signerDir: File,
        encryptedJson: String,
        passphrase: String,
        protector: LocalPrivateKeyProtector = PlainFilePrivateKeyProtector
    ): SignerIdentity {
        val chars = passphrase.toCharArray()
        if (chars.isEmpty()) {
            throw IllegalArgumentException("Phrase secrète requise pour importer la clé.")
        }
        val obj = runCatching { JSONObject(encryptedJson) }.getOrElse {
            chars.fill('\u0000')
            throw IllegalArgumentException("Fichier de clé invalide.")
        }
        if (obj.optString("format") != EXPORT_FORMAT) {
            chars.fill('\u0000')
            throw IllegalArgumentException("Format de sauvegarde de clé non reconnu.")
        }
        val salt = b64Decode(obj.optString("salt"))
        val iv = b64Decode(obj.optString("iv"))
        val certDer = b64Decode(obj.optString("certificateDer"))
        val encryptedKey = b64Decode(obj.optString("encryptedPrivateKey"))
        val iterations = obj.optInt("iterations", PBKDF2_ITERATIONS).coerceIn(10_000, 600_000)

        val aesKey = deriveAesKey(chars, salt, iterations)
        chars.fill('\u0000')

        val rawPkcs8 = runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, aesKey, GCMParameterSpec(128, iv))
            cipher.updateAAD(certDer)
            cipher.doFinal(encryptedKey)
        }.getOrElse {
            throw IllegalArgumentException("Phrase secrète incorrecte ou fichier de clé corrompu.")
        }

        val privKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(rawPkcs8))
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
        verifyKeyPairMatchesCertificate(privKey, cert)

        val identity = SignerIdentity(
            privateKey = privKey,
            certificate = cert,
            sha256Hex = sha256Hex(cert.encoded)
        )
        saveIdentityToDir(signerDir, identity, protector)
        return identity
    }

    private fun saveIdentityToDir(
        signerDir: File,
        identity: SignerIdentity,
        protector: LocalPrivateKeyProtector
    ) {
        if (!signerDir.exists()) signerDir.mkdirs()
        val keyFile = File(signerDir, ENC_KEY_FILE)
        val certFile = File(signerDir, CERT_FILE)
        val sealedKey = protector.seal(identity.privateKey.encoded)

        val tmpKey = File(signerDir, "$ENC_KEY_FILE.tmp")
        val tmpCert = File(signerDir, "$CERT_FILE.tmp")
        tmpKey.writeBytes(sealedKey)
        tmpKey.setReadable(false, false)
        tmpKey.setReadable(true, true)
        tmpCert.writeBytes(identity.certificate.encoded)
        if (keyFile.exists()) keyFile.delete()
        if (certFile.exists()) certFile.delete()
        tmpKey.renameTo(keyFile)
        tmpCert.renameTo(certFile)
    }

    private fun verifyKeyPairMatchesCertificate(privateKey: PrivateKey, certificate: X509Certificate) {
        val probe = "autopro_key_probe".toByteArray(Charsets.UTF_8)
        val sig = Signature.getInstance("SHA256withRSA")
        sig.initSign(privateKey)
        sig.update(probe)
        val signed = sig.sign()

        val ver = Signature.getInstance("SHA256withRSA")
        ver.initVerify(certificate.publicKey)
        ver.update(probe)
        require(ver.verify(signed)) { "La clé privée ne correspond pas au certificat." }
    }

    private fun deriveAesKey(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int = PBKDF2_ITERATIONS
    ): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase, salt, iterations, 256)
        val secret = factory.generateSecret(spec)
        return SecretKeySpec(secret.encoded, "AES")
    }

    private fun buildSelfSignedX509(kp: KeyPair, commonName: String): X509Certificate {
        val serialBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        serialBytes[0] = (serialBytes[0].toInt() and 0x7F).toByte()
        if (serialBytes[0].toInt() == 0) serialBytes[0] = 0x01

        val sigAlgId = derSequence(OID_SHA256_WITH_RSA, byteArrayOf(0x05, 0x00))
        val name = derSequence(
            derSet(derSequence(OID_COUNTRY, derPrintableString("DZ"))),
            derSet(derSequence(OID_ORGANIZATION, derUtf8String("AutoPro DZ"))),
            derSet(derSequence(OID_COMMON_NAME, derUtf8String(commonName)))
        )

        val calStart = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            add(Calendar.DAY_OF_YEAR, -1)
        }
        val calEnd = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            add(Calendar.YEAR, 24)
        }
        val validity = derSequence(
            derX509Time(calStart),
            derX509Time(calEnd)
        )

        val versionField = derExplicitTag(0, derInteger(BigInteger.valueOf(2)))
        val serialField = derInteger(BigInteger(1, serialBytes))
        val tbs = derSequence(
            versionField,
            serialField,
            sigAlgId,
            name,
            validity,
            name,
            kp.public.encoded
        )

        val signer = Signature.getInstance("SHA256withRSA")
        signer.initSign(kp.private)
        signer.update(tbs)
        val signatureBytes = signer.sign()

        val fullCert = derSequence(
            tbs,
            sigAlgId,
            derBitString(signatureBytes)
        )
        return CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(fullCert)) as X509Certificate
    }

    private fun derX509Time(cal: Calendar): ByteArray {
        val year = cal.get(Calendar.YEAR)
        return if (year < 2050) {
            val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            derTag(0x17, fmt.format(cal.time).toByteArray(Charsets.US_ASCII))
        } else {
            val fmt = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            derTag(0x18, fmt.format(cal.time).toByteArray(Charsets.US_ASCII))
        }
    }

    private fun derSequence(vararg parts: ByteArray): ByteArray = derTag(0x30, concat(*parts))
    private fun derSet(vararg parts: ByteArray): ByteArray = derTag(0x31, concat(*parts))
    private fun derExplicitTag(tagNumber: Int, inner: ByteArray): ByteArray = derTag(0xA0 or tagNumber, inner)
    private fun derInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())
    private fun derUtf8String(value: String): ByteArray = derTag(0x0C, value.toByteArray(Charsets.UTF_8))
    private fun derPrintableString(value: String): ByteArray = derTag(0x13, value.toByteArray(Charsets.US_ASCII))
    private fun derBitString(bytes: ByteArray): ByteArray {
        val content = ByteArray(bytes.size + 1)
        content[0] = 0x00
        System.arraycopy(bytes, 0, content, 1, bytes.size)
        return derTag(0x03, content)
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val len = content.size
        val out = ByteArrayOutputStream(len + 6)
        out.write(tag)
        when {
            len < 128 -> out.write(len)
            len <= 0xFF -> {
                out.write(0x81)
                out.write(len)
            }
            len <= 0xFFFF -> {
                out.write(0x82)
                out.write(len ushr 8)
                out.write(len and 0xFF)
            }
            else -> {
                out.write(0x83)
                out.write(len ushr 16)
                out.write((len ushr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val total = parts.sumOf { it.size }
        val out = ByteArrayOutputStream(total)
        for (p in parts) out.write(p)
        return out.toByteArray()
    }

    private const val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    private fun b64Encode(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val hasB1 = i + 1 < data.size
            val hasB2 = i + 2 < data.size
            val b1 = if (hasB1) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) data[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            sb.append(B64_ALPHABET[(triple ushr 18) and 0x3F])
            sb.append(B64_ALPHABET[(triple ushr 12) and 0x3F])
            sb.append(if (hasB1) B64_ALPHABET[(triple ushr 6) and 0x3F] else '=')
            sb.append(if (hasB2) B64_ALPHABET[triple and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }

    private fun b64Decode(text: String): ByteArray {
        val clean = text.filter { !it.isWhitespace() }
        if (clean.isEmpty()) return ByteArray(0)
        require(clean.length % 4 == 0) { "Données Base64 invalides." }
        val out = ByteArrayOutputStream((clean.length * 3) / 4)
        var i = 0
        while (i < clean.length) {
            val c0 = b64Val(clean[i])
            val c1 = b64Val(clean[i + 1])
            val ch2 = clean[i + 2]
            val ch3 = clean[i + 3]
            val c2 = if (ch2 == '=') -1 else b64Val(ch2)
            val c3 = if (ch3 == '=') -1 else b64Val(ch3)
            require(c0 >= 0 && c1 >= 0) { "Caractère Base64 invalide." }
            if (c2 < 0) {
                require(c3 < 0 && i + 4 == clean.length) { "Remplissage Base64 invalide." }
                out.write((c0 shl 2) or (c1 ushr 4))
            } else if (c3 < 0) {
                require(i + 4 == clean.length) { "Remplissage Base64 invalide." }
                out.write((c0 shl 2) or (c1 ushr 4))
                out.write(((c1 and 0x0F) shl 4) or (c2 ushr 2))
            } else {
                out.write((c0 shl 2) or (c1 ushr 4))
                out.write(((c1 and 0x0F) shl 4) or (c2 ushr 2))
                out.write(((c2 and 0x03) shl 6) or c3)
            }
            i += 4
        }
        return out.toByteArray()
    }

    private fun b64Val(c: Char): Int = when (c) {
        in 'A'..'Z' -> c.code - 'A'.code
        in 'a'..'z' -> c.code - 'a'.code + 26
        in '0'..'9' -> c.code - '0'.code + 52
        '+' -> 62
        '/' -> 63
        else -> -1
    }

    private fun sha256Hex(data: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(data).joinToString("") { "%02x".format(it) }
    }
}
