package com.example.core

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedDataGenerator
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Date
import java.util.zip.CRC32
import java.util.zip.Deflater

data class ApkSigningIdentity(
    val privateKey: PrivateKey,
    val certificate: X509Certificate,
    val keyPair: KeyPair
)

/**
 * Pure Kotlin APK builder with:
 * - Proper zipalign (resources.arsc STORED + 4-byte aligned; .so STORED + 16KB aligned if uncompressed)
 * - JAR Signature Scheme v1 (META-INF/MANIFEST.MF, MOHASIN.SF, MOHASIN.RSA)
 * - APK Signature Scheme v2 (APK Sig Block 42, ID 0x7109871a, RSASSA-PKCS1-v1_5 SHA256)
 * Works cleanly on Android 7.0 through Android 16+ without external tools.
 */
object ApkSigner {

    private const val APK_SIG_BLOCK_V2_ID = 0x7109871a
    private const val SIG_ALG_RSA_PKCS1_V1_5_SHA256 = 0x0103
    private const val CHUNK_SIZE_BYTES = 1024 * 1024 // 1 MB per APK v2 spec
    private const val SIG_BLOCK_MAGIC = "APK Sig Block 42"

    private const val LOCAL_HEADER_SIG = 0x04034b50
    private const val CENTRAL_HEADER_SIG = 0x02014b50
    private const val EOCD_SIG = 0x06054b50

    private const val METHOD_STORED = 0
    private const val METHOD_DEFLATED = 8

    fun generateIdentity(commonName: String = "Mohasin APK Editor"): ApkSigningIdentity {
        val provider = BouncyCastleProvider()
        val random = SecureRandom()
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048, random)
        val kp = kpg.generateKeyPair()

        val now = System.currentTimeMillis()
        val dn = X500Name("CN=$commonName, OU=APK Editor, O=Mohasin Builder, C=BD")
        val serial = BigInteger(128, random).abs().max(BigInteger.ONE)
        val certBuilder = JcaX509v3CertificateBuilder(
            dn,
            serial,
            Date(now - 86_400_000L),
            Date(now + 1000L * 60L * 60L * 24L * 365L * 25L),
            dn,
            kp.public
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").setProvider(provider).build(kp.private)
        val cert = JcaX509CertificateConverter().setProvider(provider).getCertificate(certBuilder.build(signer))
        return ApkSigningIdentity(kp.private, cert, kp)
    }

    fun loadOrCreatePersistentIdentity(keystoreFile: File, password: String): ApkSigningIdentity {
        val alias = "mohasin_apk_editor"
        if (keystoreFile.exists() && keystoreFile.length() > 0L) {
            runCatching {
                val ks = KeyStore.getInstance("PKCS12")
                keystoreFile.inputStream().use { ks.load(it, password.toCharArray()) }
                val key = ks.getKey(alias, password.toCharArray()) as PrivateKey
                val cert = ks.getCertificate(alias) as X509Certificate
                return ApkSigningIdentity(key, cert, KeyPair(cert.publicKey, key))
            }
        }
        val identity = generateIdentity()
        keystoreFile.parentFile?.mkdirs()
        val ks = KeyStore.getInstance("PKCS12")
        ks.load(null, null)
        ks.setKeyEntry(alias, identity.privateKey, password.toCharArray(), arrayOf(identity.certificate))
        keystoreFile.outputStream().use { ks.store(it, password.toCharArray()) }
        return identity
    }

    fun identityFromStoredKeystore(stored: com.example.data.local.StoredKeystore): ApkSigningIdentity =
        loadIdentityFromBytes(
            keystoreBytes = stored.keystoreBytes,
            alias = stored.keyAlias,
            storePassword = stored.storePassword,
            keyPassword = stored.keyPassword
        )

    fun loadIdentityFromBytes(
        keystoreBytes: ByteArray,
        alias: String,
        storePassword: String,
        keyPassword: String = storePassword
    ): ApkSigningIdentity {
        require(keystoreBytes.isNotEmpty()) { "Keystore file is empty." }
        val cleanAlias = alias.trim()
        require(cleanAlias.isNotBlank()) { "Key alias cannot be empty." }
        val storeChars = storePassword.toCharArray()
        val keyChars = keyPassword.ifBlank { storePassword }.toCharArray()

        var lastError: Exception? = null
        val types = listOf("PKCS12", "JKS", "BKS")
        for (type in types) {
            try {
                val ks = KeyStore.getInstance(type)
                java.io.ByteArrayInputStream(keystoreBytes).use { ks.load(it, storeChars) }
                val resolvedAlias = if (ks.containsAlias(cleanAlias)) {
                    cleanAlias
                } else {
                    val aliases = ks.aliases().toList()
                    aliases.firstOrNull { it.equals(cleanAlias, ignoreCase = true) }
                        ?: throw IllegalArgumentException("Alias \"$cleanAlias\" not found in keystore.")
                }
                val privateKey = ks.getKey(resolvedAlias, keyChars) as? PrivateKey
                    ?: throw IllegalArgumentException("No private key found for alias \"$resolvedAlias\".")
                val cert = ks.getCertificate(resolvedAlias) as? X509Certificate
                    ?: throw IllegalArgumentException("No X.509 certificate found for alias \"$resolvedAlias\".")
                return ApkSigningIdentity(privateKey, cert, KeyPair(cert.publicKey, privateKey))
            } catch (e: IllegalArgumentException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalArgumentException(
            lastError?.message ?: "Could not open keystore. Check the file format and passwords."
        )
    }

    fun isOldSignatureEntry(name: String): Boolean {
        val upper = name.uppercase()
        if (!upper.startsWith("META-INF/")) return false
        return upper == "META-INF/MANIFEST.MF" ||
            upper.endsWith(".SF") ||
            upper.endsWith(".RSA") ||
            upper.endsWith(".DSA") ||
            upper.endsWith(".EC") ||
            upper.startsWith("META-INF/SIG-")
    }

    /**
     * Streams entries directly from [sourceApk] (applying optional [replacements]) into a
     * zipaligned, v1+v2 signed [outputFile] using minimal RAM even for large APKs.
     */
    fun writeSignedApkFromSource(
        sourceApk: File,
        outputFile: File,
        replacements: Map<String, ByteArray>,
        identity: ApkSigningIdentity,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ) {
        outputFile.parentFile?.mkdirs()
        val tempUnsigned = File(outputFile.parentFile, "${outputFile.name}.unsigned.tmp")
        try {
            val manifestSb = StringBuilder()
            manifestSb.append("Manifest-Version: 1.0\r\n")
            manifestSb.append("Built-By: Mohasin Builder\r\n")
            manifestSb.append("Created-By: 1.0 (Mohasin APK Editor)\r\n\r\n")

            val perEntrySections = mutableListOf<Pair<String, String>>()
            val cdRecords = mutableListOf<CentralDirRecord>()
            var offset = 0L

            java.util.zip.ZipFile(sourceApk).use { zip ->
                val allEntries = zip.entries().toList().filter { !it.isDirectory && !isOldSignatureEntry(it.name) }
                val total = allEntries.size
                val writtenNames = mutableSetOf<String>()

                tempUnsigned.outputStream().buffered().use { out ->
                    allEntries.forEachIndexed { idx, ze ->
                        val name = ze.name
                        // Reject Zip Slip path traversal entries safely.
                        if (name.contains("..") || name.startsWith("/")) return@forEachIndexed
                        writtenNames.add(name)

                        val data = replacements[name] ?: zip.getInputStream(ze).use { it.readBytes() }
                        val sha256B64 = Base64.getEncoder().encodeToString(sha256(data))
                        val section = "Name: $name\r\nSHA-256-Digest: $sha256B64\r\n\r\n"
                        manifestSb.append(section)
                        perEntrySections.add(name to section)

                        val storedPreferred = ze.method == java.util.zip.ZipEntry.STORED || name == "resources.arsc"
                        val alignment = when {
                            name == "resources.arsc" -> 4
                            storedPreferred && name.endsWith(".so", ignoreCase = true) -> 16384
                            storedPreferred -> 4
                            else -> 1
                        }
                        val rec = writeZipEntry(out, name, data, storedPreferred, alignment, offset)
                        offset = rec.nextOffset
                        cdRecords.add(rec)
                        if (idx % 20 == 0 || idx == total - 1) {
                            onProgress?.invoke(idx + 1, total)
                        }
                    }

                    // Write any newly introduced replacement entries not present in the source APK.
                    for ((name, data) in replacements) {
                        if (name in writtenNames || isOldSignatureEntry(name)) continue
                        if (name.contains("..") || name.startsWith("/")) continue
                        val sha256B64 = Base64.getEncoder().encodeToString(sha256(data))
                        val section = "Name: $name\r\nSHA-256-Digest: $sha256B64\r\n\r\n"
                        manifestSb.append(section)
                        perEntrySections.add(name to section)

                        val storedPreferred = name == "resources.arsc"
                        val rec = writeZipEntry(out, name, data, storedPreferred, if (storedPreferred) 4 else 1, offset)
                        offset = rec.nextOffset
                        cdRecords.add(rec)
                    }

                    // Write v1 JAR signature entries.
                    val manifestBytes = manifestSb.toString().toByteArray(StandardCharsets.UTF_8)
                    val manifestSha256B64 = Base64.getEncoder().encodeToString(sha256(manifestBytes))
                    val sfSb = StringBuilder()
                    sfSb.append("Signature-Version: 1.0\r\n")
                    sfSb.append("Created-By: 1.0 (Mohasin APK Editor)\r\n")
                    sfSb.append("SHA-256-Digest-Manifest: $manifestSha256B64\r\n")
                    sfSb.append("X-Android-APK-Signed: 2\r\n\r\n")
                    for ((name, section) in perEntrySections) {
                        val secHash = Base64.getEncoder().encodeToString(sha256(section.toByteArray(StandardCharsets.UTF_8)))
                        sfSb.append("Name: $name\r\nSHA-256-Digest: $secHash\r\n\r\n")
                    }
                    val sfBytes = sfSb.toString().toByteArray(StandardCharsets.UTF_8)
                    val rsaBytes = createPkcs7Signature(sfBytes, identity)

                    val sigEntries = listOf(
                        "META-INF/MANIFEST.MF" to manifestBytes,
                        "META-INF/MOHASIN.SF" to sfBytes,
                        "META-INF/MOHASIN.RSA" to rsaBytes
                    )
                    for ((name, bytes) in sigEntries) {
                        val rec = writeZipEntry(out, name, bytes, stored = false, alignment = 1, currentOffset = offset)
                        offset = rec.nextOffset
                        cdRecords.add(rec)
                    }

                    val cdOffset = offset
                    val cdOut = ByteArrayOutputStream()
                    for (rec in cdRecords) {
                        cdOut.write(encodeCentralDirHeader(rec))
                    }
                    val cdBytes = cdOut.toByteArray()
                    out.write(cdBytes)
                    val eocdBytes = encodeEocd(cdRecords.size, cdBytes.size, cdOffset.toInt())
                    out.write(eocdBytes)
                    out.flush()
                }
            }

            insertV2SigningBlock(tempUnsigned, outputFile, identity)
        } finally {
            if (tempUnsigned.exists()) tempUnsigned.delete()
        }
    }

    /**
     * Writes a zipaligned APK file containing [entries], adds v1 JAR signatures, and injects
     * an APK Signature Scheme v2 signing block right before the Central Directory.
     */
    fun writeSignedApk(
        outputFile: File,
        entries: List<ApkEntryData>,
        identity: ApkSigningIdentity
    ) {
        outputFile.parentFile?.mkdirs()
        val tempUnsigned = File(outputFile.parentFile, "${outputFile.name}.unsigned.tmp")
        try {
            val manifestSb = StringBuilder()
            manifestSb.append("Manifest-Version: 1.0\r\n")
            manifestSb.append("Built-By: Mohasin Builder\r\n")
            manifestSb.append("Created-By: 1.0 (Mohasin APK Editor)\r\n\r\n")

            val perEntrySections = mutableListOf<Pair<String, String>>()
            val cdRecords = mutableListOf<CentralDirRecord>()
            var offset = 0L

            tempUnsigned.outputStream().buffered().use { out ->
                // 1. Write all non-signature entries.
                for (entry in entries) {
                    if (isOldSignatureEntry(entry.name)) continue
                    val data = entry.data
                    val sha256B64 = Base64.getEncoder().encodeToString(sha256(data))
                    val section = "Name: ${entry.name}\r\nSHA-256-Digest: $sha256B64\r\n\r\n"
                    manifestSb.append(section)
                    perEntrySections.add(entry.name to section)

                    val storedPreferred = entry.stored || entry.name == "resources.arsc"
                    val alignment = when {
                        entry.name == "resources.arsc" -> 4
                        storedPreferred && entry.name.endsWith(".so", ignoreCase = true) -> 16384
                        storedPreferred -> 4
                        else -> 1
                    }
                    val rec = writeZipEntry(out, entry.name, data, storedPreferred, alignment, offset)
                    offset = rec.nextOffset
                    cdRecords.add(rec)
                }

                // 2. Build & write v1 JAR signature entries.
                val manifestBytes = manifestSb.toString().toByteArray(StandardCharsets.UTF_8)
                val manifestSha256B64 = Base64.getEncoder().encodeToString(sha256(manifestBytes))
                val sfSb = StringBuilder()
                sfSb.append("Signature-Version: 1.0\r\n")
                sfSb.append("Created-By: 1.0 (Mohasin APK Editor)\r\n")
                sfSb.append("SHA-256-Digest-Manifest: $manifestSha256B64\r\n")
                sfSb.append("X-Android-APK-Signed: 2\r\n\r\n")
                for ((name, section) in perEntrySections) {
                    val secHash = Base64.getEncoder().encodeToString(sha256(section.toByteArray(StandardCharsets.UTF_8)))
                    sfSb.append("Name: $name\r\nSHA-256-Digest: $secHash\r\n\r\n")
                }
                val sfBytes = sfSb.toString().toByteArray(StandardCharsets.UTF_8)
                val rsaBytes = createPkcs7Signature(sfBytes, identity)

                val sigEntries = listOf(
                    "META-INF/MANIFEST.MF" to manifestBytes,
                    "META-INF/MOHASIN.SF" to sfBytes,
                    "META-INF/MOHASIN.RSA" to rsaBytes
                )
                for ((name, bytes) in sigEntries) {
                    val rec = writeZipEntry(out, name, bytes, stored = false, alignment = 1, currentOffset = offset)
                    offset = rec.nextOffset
                    cdRecords.add(rec)
                }

                // 3. Write Central Directory + EOCD.
                val cdOffset = offset
                val cdOut = ByteArrayOutputStream()
                for (rec in cdRecords) {
                    cdOut.write(encodeCentralDirHeader(rec))
                }
                val cdBytes = cdOut.toByteArray()
                out.write(cdBytes)
                val eocdBytes = encodeEocd(cdRecords.size, cdBytes.size, cdOffset.toInt())
                out.write(eocdBytes)
                out.flush()
            }

            // 4. Compute APK Signature Scheme v2 Signing Block & write final signed APK.
            insertV2SigningBlock(tempUnsigned, outputFile, identity)
        } finally {
            if (tempUnsigned.exists()) tempUnsigned.delete()
        }
    }

    private fun insertV2SigningBlock(unsignedApk: File, signedApk: File, identity: ApkSigningIdentity) {
        val fileLen = unsignedApk.length()
        require(fileLen >= 22) { "Generated APK is unexpectedly small." }

        val eocdOffset: Long
        val cdOffset: Long
        val eocdBytes: ByteArray
        RandomAccessFile(unsignedApk, "r").use { raf ->
            eocdOffset = findEocdOffset(raf)
            eocdBytes = ByteArray((fileLen - eocdOffset).toInt())
            raf.seek(eocdOffset)
            raf.readFully(eocdBytes)
            val eocdBuf = ByteBuffer.wrap(eocdBytes).order(ByteOrder.LITTLE_ENDIAN)
            cdOffset = eocdBuf.getInt(16).toLong() and 0xFFFFFFFFL
        }

        // Section 3 uses EOCD with centralDirOffset temporarily set to original cdOffset (same as signing block offset).
        val section3 = eocdBytes.copyOf()
        ByteBuffer.wrap(section3).order(ByteOrder.LITTLE_ENDIAN).putInt(16, cdOffset.toInt())

        val topDigest = computeApkV2Digest(unsignedApk, cdOffset, eocdOffset, section3)
        val sigBlock = buildApkV2SigningBlock(topDigest, identity)

        // Update final EOCD centralDirOffset to point after the inserted signing block.
        val finalEocd = eocdBytes.copyOf()
        val newCdOffset = cdOffset + sigBlock.size.toLong()
        ByteBuffer.wrap(finalEocd).order(ByteOrder.LITTLE_ENDIAN).putInt(16, newCdOffset.toInt())

        RandomAccessFile(unsignedApk, "r").use { raf ->
            signedApk.outputStream().buffered().use { out ->
                // Copy [0, cdOffset)
                copyRange(raf, 0L, cdOffset, out)
                // Insert APK Signing Block
                out.write(sigBlock)
                // Copy [cdOffset, eocdOffset)
                copyRange(raf, cdOffset, eocdOffset - cdOffset, out)
                // Write updated EOCD
                out.write(finalEocd)
                out.flush()
            }
        }
    }

    private fun copyRange(raf: RandomAccessFile, start: Long, length: Long, out: java.io.OutputStream) {
        raf.seek(start)
        var remaining = length
        val buffer = ByteArray(64 * 1024)
        while (remaining > 0L) {
            val toRead = minOf(remaining, buffer.size.toLong()).toInt()
            val read = raf.read(buffer, 0, toRead)
            if (read <= 0) break
            out.write(buffer, 0, read)
            remaining -= read
        }
    }

    private fun findEocdOffset(raf: RandomAccessFile): Long {
        val len = raf.length()
        val maxSearch = minOf(len, 65557L).toInt()
        val tail = ByteArray(maxSearch)
        raf.seek(len - maxSearch)
        raf.readFully(tail)
        val buf = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
        for (i in maxSearch - 22 downTo 0) {
            if (buf.getInt(i) == EOCD_SIG) {
                val commentLen = buf.getShort(i + 20).toInt() and 0xFFFF
                if (i + 22 + commentLen == maxSearch) {
                    return len - maxSearch + i
                }
            }
        }
        error("ZIP End of Central Directory not found.")
    }

    private fun computeApkV2Digest(
        apkFile: File,
        cdOffset: Long,
        eocdOffset: Long,
        eocdForDigest: ByteArray
    ): ByteArray {
        val chunkDigests = mutableListOf<ByteArray>()
        RandomAccessFile(apkFile, "r").use { raf ->
            hashChunksFromFile(raf, 0L, cdOffset, chunkDigests)
            hashChunksFromFile(raf, cdOffset, eocdOffset - cdOffset, chunkDigests)
        }
        hashChunksFromBytes(eocdForDigest, chunkDigests)

        val topMd = MessageDigest.getInstance("SHA-256")
        val header = ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN)
        header.put(0x5a.toByte())
        header.putInt(chunkDigests.size)
        topMd.update(header.array())
        for (d in chunkDigests) {
            topMd.update(d)
        }
        return topMd.digest()
    }

    private fun hashChunksFromFile(
        raf: RandomAccessFile,
        start: Long,
        length: Long,
        outDigests: MutableList<ByteArray>
    ) {
        raf.seek(start)
        var remaining = length
        val buffer = ByteArray(64 * 1024)
        while (remaining > 0L) {
            val chunkLen = minOf(remaining, CHUNK_SIZE_BYTES.toLong()).toInt()
            val md = MessageDigest.getInstance("SHA-256")
            val prefix = ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN)
            prefix.put(0xa5.toByte())
            prefix.putInt(chunkLen)
            md.update(prefix.array())

            var chunkRem = chunkLen
            while (chunkRem > 0) {
                val read = raf.read(buffer, 0, minOf(chunkRem, buffer.size))
                if (read <= 0) error("Unexpected EOF while hashing APK.")
                md.update(buffer, 0, read)
                chunkRem -= read
            }
            outDigests.add(md.digest())
            remaining -= chunkLen
        }
    }

    private fun hashChunksFromBytes(data: ByteArray, outDigests: MutableList<ByteArray>) {
        var offset = 0
        while (offset < data.size) {
            val chunkLen = minOf(data.size - offset, CHUNK_SIZE_BYTES)
            val md = MessageDigest.getInstance("SHA-256")
            val prefix = ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN)
            prefix.put(0xa5.toByte())
            prefix.putInt(chunkLen)
            md.update(prefix.array())
            md.update(data, offset, chunkLen)
            outDigests.add(md.digest())
            offset += chunkLen
        }
    }

    private fun buildApkV2SigningBlock(topDigest: ByteArray, identity: ApkSigningIdentity): ByteArray {
        val digestEntry = ByteBuffer.allocate(4 + 4 + topDigest.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(SIG_ALG_RSA_PKCS1_V1_5_SHA256)
            .putInt(topDigest.size)
            .put(topDigest)
            .array()
        val digestsSeq = lengthPrefixed(digestEntry)

        val certBytes = identity.certificate.encoded
        val certsSeq = lengthPrefixed(certBytes)

        val signedData = ByteArrayOutputStream().apply {
            write(lengthPrefixed(digestsSeq))
            write(lengthPrefixed(certsSeq))
            write(lengthPrefixed(ByteArray(0))) // additional-attributes (empty)
        }.toByteArray()

        val sig = Signature.getInstance("SHA256withRSA")
        sig.initSign(identity.privateKey)
        sig.update(signedData)
        val rawSignature = sig.sign()

        val sigEntry = ByteBuffer.allocate(4 + 4 + rawSignature.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(SIG_ALG_RSA_PKCS1_V1_5_SHA256)
            .putInt(rawSignature.size)
            .put(rawSignature)
            .array()
        val sigsSeq = lengthPrefixed(sigEntry)
        val pubKeyBytes = identity.keyPair.public.encoded

        val signer = ByteArrayOutputStream().apply {
            write(lengthPrefixed(signedData))
            write(lengthPrefixed(sigsSeq))
            write(lengthPrefixed(pubKeyBytes))
        }.toByteArray()

        val v2Value = lengthPrefixed(lengthPrefixed(signer))

        val idValuePairSize = 8L + 4L + v2Value.size.toLong()
        val sizeOfBlock = idValuePairSize + 8L + 16L // excluding initial 8-byte size field

        val totalSize = (8L + sizeOfBlock).toInt()
        val block = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        block.putLong(sizeOfBlock)
        block.putLong(4L + v2Value.size.toLong())
        block.putInt(APK_SIG_BLOCK_V2_ID)
        block.put(v2Value)
        block.putLong(sizeOfBlock)
        block.put(SIG_BLOCK_MAGIC.toByteArray(StandardCharsets.US_ASCII))
        return block.array()
    }

    private fun lengthPrefixed(data: ByteArray): ByteArray {
        val buf = ByteBuffer.allocate(4 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(data.size)
        buf.put(data)
        return buf.array()
    }

    private fun createPkcs7Signature(sfBytes: ByteArray, identity: ApkSigningIdentity): ByteArray {
        val provider = BouncyCastleProvider()
        val certStore = JcaCertStore(listOf(identity.certificate))
        val gen = CMSSignedDataGenerator()
        val contentSigner = JcaContentSignerBuilder("SHA256withRSA")
            .setProvider(provider)
            .build(identity.privateKey)
        gen.addSignerInfoGenerator(
            JcaSignerInfoGeneratorBuilder(
                JcaDigestCalculatorProviderBuilder().setProvider(provider).build()
            ).setDirectSignature(true).build(contentSigner, identity.certificate)
        )
        gen.addCertificates(certStore)
        val signedData = gen.generate(CMSProcessableByteArray(sfBytes), false)
        return signedData.encoded
    }

    private fun writeZipEntry(
        out: java.io.OutputStream,
        name: String,
        rawData: ByteArray,
        stored: Boolean,
        alignment: Int,
        currentOffset: Long
    ): CentralDirRecord {
        val nameBytes = name.toByteArray(StandardCharsets.UTF_8)
        val crc = CRC32().apply { update(rawData) }.value
        val method = if (stored) METHOD_STORED else METHOD_DEFLATED
        val payload = if (stored) rawData else deflateRaw(rawData)

        // Compute extra padding bytes so STORED payload starts at exact alignment offset.
        val extraLen = if (stored && alignment > 1) {
            val dataStart = currentOffset + 30L + nameBytes.size.toLong()
            val rem = (dataStart % alignment.toLong()).toInt()
            if (rem == 0) 0 else alignment - rem
        } else {
            0
        }
        val extra = ByteArray(extraLen)

        val lfh = ByteBuffer.allocate(30 + nameBytes.size + extra.size).order(ByteOrder.LITTLE_ENDIAN)
        lfh.putInt(LOCAL_HEADER_SIG)
        lfh.putShort(20.toShort()) // version needed
        lfh.putShort(0x0800.toShort()) // UTF-8 filename flag
        lfh.putShort(method.toShort())
        lfh.putShort(0.toShort()) // mod time
        lfh.putShort(0x5421.toShort()) // mod date (fixed deterministic)
        lfh.putInt(crc.toInt())
        lfh.putInt(payload.size)
        lfh.putInt(rawData.size)
        lfh.putShort(nameBytes.size.toShort())
        lfh.putShort(extra.size.toShort())
        lfh.put(nameBytes)
        lfh.put(extra)

        out.write(lfh.array())
        out.write(payload)

        val nextOffset = currentOffset + lfh.capacity().toLong() + payload.size.toLong()
        return CentralDirRecord(
            nameBytes = nameBytes,
            method = method,
            crc = crc.toInt(),
            compressedSize = payload.size,
            uncompressedSize = rawData.size,
            localHeaderOffset = currentOffset.toInt(),
            nextOffset = nextOffset
        )
    }

    private fun encodeCentralDirHeader(rec: CentralDirRecord): ByteArray {
        val buf = ByteBuffer.allocate(46 + rec.nameBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(CENTRAL_HEADER_SIG)
        buf.putShort(20.toShort()) // version made by
        buf.putShort(20.toShort()) // version needed
        buf.putShort(0x0800.toShort()) // UTF-8 filename flag
        buf.putShort(rec.method.toShort())
        buf.putShort(0.toShort()) // mod time
        buf.putShort(0x5421.toShort()) // mod date
        buf.putInt(rec.crc)
        buf.putInt(rec.compressedSize)
        buf.putInt(rec.uncompressedSize)
        buf.putShort(rec.nameBytes.size.toShort())
        buf.putShort(0.toShort()) // extra len
        buf.putShort(0.toShort()) // comment len
        buf.putShort(0.toShort()) // disk number
        buf.putShort(0.toShort()) // internal attrs
        buf.putInt(0) // external attrs
        buf.putInt(rec.localHeaderOffset)
        buf.put(rec.nameBytes)
        return buf.array()
    }

    private fun encodeEocd(entryCount: Int, cdSize: Int, cdOffset: Int): ByteArray {
        val buf = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(EOCD_SIG)
        buf.putShort(0.toShort()) // disk number
        buf.putShort(0.toShort()) // cd start disk
        buf.putShort(entryCount.toShort())
        buf.putShort(entryCount.toShort())
        buf.putInt(cdSize)
        buf.putInt(cdOffset)
        buf.putShort(0.toShort()) // comment len
        return buf.array()
    }

    private fun deflateRaw(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        deflater.setInput(input)
        deflater.finish()
        val out = ByteArrayOutputStream(input.size.coerceAtLeast(16))
        val buffer = ByteArray(16 * 1024)
        while (!deflater.finished()) {
            val count = deflater.deflate(buffer)
            if (count > 0) out.write(buffer, 0, count)
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    data class ApkEntryData(
        val name: String,
        val data: ByteArray,
        val stored: Boolean
    )

    private data class CentralDirRecord(
        val nameBytes: ByteArray,
        val method: Int,
        val crc: Int,
        val compressedSize: Int,
        val uncompressedSize: Int,
        val localHeaderOffset: Int,
        val nextOffset: Long
    )
}
