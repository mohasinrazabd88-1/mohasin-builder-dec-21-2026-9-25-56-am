package com.example

import com.example.core.ApkManifestPatch
import com.example.core.ApkSigner
import com.example.core.AxmlEditor
import com.example.core.ManifestPermissionPatcher
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.Signature
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class DirectApkEditorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun expandedPermissionCatalogIsUniqueAndValid() {
        val perms = ManifestPermissionPatcher.COMMON_PERMISSIONS
        assertTrue("Expected 40+ permissions", perms.size >= 40)
        assertEquals(perms.size, perms.map { it.name }.distinct().size)
        for (p in perms) {
            assertTrue("Invalid permission name: ${p.name}", ManifestPermissionPatcher.isValidPermissionName(p.name))
            assertTrue("Missing category for ${p.name}", p.category in ManifestPermissionPatcher.PERMISSION_CATEGORIES)
        }
    }

    @Test
    fun axmlEditorInspectsAndPatchesMetadataAndPermissions() {
        val axml = buildSampleAxml(utf8 = false)
        val info = AxmlEditor.inspect(axml)

        assertEquals("com.demo.sample", info.packageName)
        assertEquals("1.0.0", info.versionName)
        assertEquals(1, info.versionCode)
        assertEquals("Demo App", info.appLabel)
        assertFalse(info.appLabelIsResourceRef)
        assertEquals(24, info.minSdkVersion)
        assertEquals(35, info.targetSdkVersion)
        assertFalse(info.debuggable)
        assertEquals(
            listOf("android.permission.INTERNET", "android.permission.CAMERA"),
            info.permissions
        )

        val patched = AxmlEditor.patch(
            axml,
            ApkManifestPatch(
                appLabel = "My Edited App",
                versionName = "2.5.1",
                versionCode = 42,
                packageName = "com.demo.edited",
                debuggable = true,
                permissions = listOf(
                    "android.permission.INTERNET",
                    "NFC",
                    "com.custom.SPECIAL_ACCESS"
                )
            )
        )

        val after = AxmlEditor.inspect(patched)
        assertEquals("com.demo.edited", after.packageName)
        assertEquals("2.5.1", after.versionName)
        assertEquals(42, after.versionCode)
        assertEquals("My Edited App", after.appLabel)
        assertTrue(after.debuggable)
        assertEquals(
            listOf(
                "android.permission.INTERNET",
                "android.permission.NFC",
                "com.custom.SPECIAL_ACCESS"
            ),
            after.permissions
        )
    }

    @Test
    fun axmlEditorHandlesUtf8StringPool() {
        val axml = buildSampleAxml(utf8 = true)
        val info = AxmlEditor.inspect(axml)
        assertEquals("com.demo.sample", info.packageName)
        assertEquals("Demo App", info.appLabel)

        val patched = AxmlEditor.patch(
            axml,
            ApkManifestPatch(
                appLabel = "Updated UTF8",
                permissions = listOf("android.permission.RECORD_AUDIO")
            )
        )
        val after = AxmlEditor.inspect(patched)
        assertEquals("Updated UTF8", after.appLabel)
        assertEquals(listOf("android.permission.RECORD_AUDIO"), after.permissions)
    }

    @Test
    fun apkSignerProducesZipalignedV1AndValidV2SignedApk() {
        val srcApk = tempFolder.newFile("source.apk")
        val outApk = File(tempFolder.root, "signed.apk")
        val originalAxml = buildSampleAxml(utf8 = true)
        val fakeArsc = ByteArray(123) { (it % 127).toByte() }
        val fakeDex = "dex\n035\u0000PAYLOAD".toByteArray(StandardCharsets.UTF_8)

        ZipOutputStream(srcApk.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zos.write(originalAxml)
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(fakeDex)
            zos.closeEntry()

            val arscEntry = ZipEntry("resources.arsc").apply {
                method = ZipEntry.STORED
                size = fakeArsc.size.toLong()
                compressedSize = fakeArsc.size.toLong()
                crc = CRC32().apply { update(fakeArsc) }.value
            }
            zos.putNextEntry(arscEntry)
            zos.write(fakeArsc)
            zos.closeEntry()

            // Include an old signature entry that must be stripped.
            zos.putNextEntry(ZipEntry("META-INF/OLD.SF"))
            zos.write("old".toByteArray())
            zos.closeEntry()
        }

        val patchedAxml = AxmlEditor.patch(
            originalAxml,
            ApkManifestPatch(
                appLabel = "Patched APK",
                versionName = "3.0",
                versionCode = 9,
                permissions = listOf("android.permission.INTERNET", "android.permission.NFC")
            )
        )

        val identity = ApkSigner.generateIdentity("Test Signer")
        ApkSigner.writeSignedApkFromSource(
            sourceApk = srcApk,
            outputFile = outApk,
            replacements = mapOf("AndroidManifest.xml" to patchedAxml),
            identity = identity
        )

        // Verify ZIP entries, v1 signature files, stripped old sig, and patched manifest.
        ZipFile(outApk).use { zip ->
            assertEquals(null, zip.getEntry("META-INF/OLD.SF"))
            assertTrue(zip.getEntry("META-INF/MANIFEST.MF") != null)
            assertTrue(zip.getEntry("META-INF/MOHASIN.SF") != null)
            assertTrue(zip.getEntry("META-INF/MOHASIN.RSA") != null)

            val arsc = zip.getEntry("resources.arsc")!!
            assertEquals(ZipEntry.STORED, arsc.method)
            assertArrayEquals(fakeArsc, zip.getInputStream(arsc).readBytes())

            val manifestInZip = zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readBytes()
            val info = AxmlEditor.inspect(manifestInZip)
            assertEquals("Patched APK", info.appLabel)
            assertEquals("3.0", info.versionName)
            assertEquals(9, info.versionCode)
            assertEquals(listOf("android.permission.INTERNET", "android.permission.NFC"), info.permissions)
        }

        // Verify resources.arsc data offset is 4-byte aligned.
        assertEquals(0L, findStoredDataOffset(outApk, "resources.arsc") % 4L)

        // Cryptographically verify APK Signature Scheme v2 Signing Block.
        verifyApkV2Signature(outApk, identity.certificate.publicKey)
    }

    private fun findStoredDataOffset(apk: File, entryName: String): Long {
        val target = entryName.toByteArray(StandardCharsets.UTF_8)
        RandomAccessFile(apk, "r").use { raf ->
            var pos = 0L
            while (pos + 30 <= raf.length()) {
                raf.seek(pos)
                val sig = Integer.reverseBytes(raf.readInt())
                if (sig != 0x04034b50) break
                raf.seek(pos + 18)
                val compSize = Integer.reverseBytes(raf.readInt()).toLong() and 0xFFFFFFFFL
                raf.seek(pos + 26)
                val nameLen = java.lang.Short.reverseBytes(raf.readShort()).toInt() and 0xFFFF
                val extraLen = java.lang.Short.reverseBytes(raf.readShort()).toInt() and 0xFFFF
                val nameBytes = ByteArray(nameLen)
                raf.readFully(nameBytes)
                val dataOffset = pos + 30L + nameLen + extraLen
                if (nameBytes.contentEquals(target)) {
                    return dataOffset
                }
                pos = dataOffset + compSize
            }
        }
        error("Entry $entryName not found in local headers")
    }

    private fun verifyApkV2Signature(apk: File, publicKey: java.security.PublicKey) {
        val all = apk.readBytes()
        val buf = ByteBuffer.wrap(all).order(ByteOrder.LITTLE_ENDIAN)

        // Find EOCD
        var eocdPos = -1
        for (i in all.size - 22 downTo 0) {
            if (buf.getInt(i) == 0x06054b50) {
                eocdPos = i
                break
            }
        }
        assertTrue("EOCD must exist", eocdPos >= 0)
        val cdOffset = buf.getInt(eocdPos + 16)

        // Check magic right before Central Directory
        val magicBytes = all.copyOfRange(cdOffset - 16, cdOffset)
        assertEquals("APK Sig Block 42", String(magicBytes, StandardCharsets.US_ASCII))

        val blockSizeFooter = buf.getLong(cdOffset - 24)
        val sigBlockStart = (cdOffset - 8 - blockSizeFooter).toInt()
        val blockSizeHeader = buf.getLong(sigBlockStart)
        assertEquals(blockSizeHeader, blockSizeFooter)

        // Extract v2 pair
        var pairPos = sigBlockStart + 8
        val pairLen = buf.getLong(pairPos).toInt()
        val pairId = buf.getInt(pairPos + 8)
        assertEquals(0x7109871a, pairId)
        val v2Value = all.copyOfRange(pairPos + 12, pairPos + 8 + pairLen)

        // Parse signers -> signer -> signedData, signatures, publicKey
        val v2Buf = ByteBuffer.wrap(v2Value).order(ByteOrder.LITTLE_ENDIAN)
        val signersLen = v2Buf.getInt()
        val signerLen = v2Buf.getInt()
        val signerBytes = ByteArray(signerLen).also { v2Buf.get(it) }
        val sBuf = ByteBuffer.wrap(signerBytes).order(ByteOrder.LITTLE_ENDIAN)
        val signedDataLen = sBuf.getInt()
        val signedData = ByteArray(signedDataLen).also { sBuf.get(it) }
        val sigsSeqLen = sBuf.getInt()
        val sigsSeq = ByteArray(sigsSeqLen).also { sBuf.get(it) }
        val sigEntryLen = ByteBuffer.wrap(sigsSeq).order(ByteOrder.LITTLE_ENDIAN).getInt(0)
        val sigEntry = ByteBuffer.wrap(sigsSeq, 4, sigEntryLen).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x0103, sigEntry.getInt())
        val rawSigLen = sigEntry.getInt()
        val rawSig = ByteArray(rawSigLen).also { sigEntry.get(it) }

        // Verify RSA signature over signedData
        val verifier = Signature.getInstance("SHA256withRSA")
        verifier.initVerify(publicKey)
        verifier.update(signedData)
        assertTrue("v2 RSA signature must verify", verifier.verify(rawSig))

        // Verify top-level SHA-256 digest over [0, sigBlockStart), [cdOffset, eocdPos), and adjusted EOCD
        val sdBuf = ByteBuffer.wrap(signedData).order(ByteOrder.LITTLE_ENDIAN)
        val digestsLen = sdBuf.getInt()
        val dEntryLen = sdBuf.getInt()
        assertEquals(0x0103, sdBuf.getInt())
        val digestBytes = ByteArray(sdBuf.getInt()).also { sdBuf.get(it) }
        assertTrue(digestsLen > 0 && dEntryLen > 0)

        val eocdForDigest = all.copyOfRange(eocdPos, all.size)
        ByteBuffer.wrap(eocdForDigest).order(ByteOrder.LITTLE_ENDIAN).putInt(16, sigBlockStart)

        fun chunkDigest(data: ByteArray): ByteArray {
            val md = MessageDigest.getInstance("SHA-256")
            md.update(ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN).put(0xa5.toByte()).putInt(data.size).array())
            md.update(data)
            return md.digest()
        }
        val d1 = chunkDigest(all.copyOfRange(0, sigBlockStart))
        val d2 = chunkDigest(all.copyOfRange(cdOffset, eocdPos))
        val d3 = chunkDigest(eocdForDigest)
        val topMd = MessageDigest.getInstance("SHA-256")
        topMd.update(ByteBuffer.allocate(5).order(ByteOrder.LITTLE_ENDIAN).put(0x5a.toByte()).putInt(3).array())
        topMd.update(d1)
        topMd.update(d2)
        topMd.update(d3)
        assertArrayEquals("v2 content digest must match APK bytes", topMd.digest(), digestBytes)
    }

    /**
     * Builds a realistic binary AndroidManifest.xml (AXML) with resource map for testing.
     */
    private fun buildSampleAxml(utf8: Boolean): ByteArray {
        val strings = listOf(
            "label",          // 0 -> 0x01010001
            "name",           // 1 -> 0x01010003
            "minSdkVersion",  // 2 -> 0x0101020c
            "versionCode",    // 3 -> 0x0101021b
            "versionName",    // 4 -> 0x0101021c
            "targetSdkVersion", // 5 -> 0x01010270
            "android",        // 6
            "http://schemas.android.com/apk/res/android", // 7
            "manifest",       // 8
            "package",        // 9
            "com.demo.sample",// 10
            "1.0.0",          // 11
            "uses-sdk",       // 12
            "uses-permission",// 13
            "android.permission.INTERNET", // 14
            "android.permission.CAMERA",   // 15
            "application",    // 16
            "Demo App"        // 17
        )
        val resMap = intArrayOf(
            0x01010001, 0x01010003, 0x0101020c, 0x0101021b, 0x0101021c, 0x01010270
        )

        val strDataOut = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)
        strings.forEachIndexed { idx, s ->
            offsets[idx] = strDataOut.size()
            if (utf8) {
                val b = s.toByteArray(StandardCharsets.UTF_8)
                strDataOut.write(s.length)
                strDataOut.write(b.size)
                strDataOut.write(b)
                strDataOut.write(0)
            } else {
                strDataOut.write(s.length and 0xFF)
                strDataOut.write((s.length ushr 8) and 0xFF)
                for (ch in s) {
                    strDataOut.write(ch.code and 0xFF)
                    strDataOut.write((ch.code ushr 8) and 0xFF)
                }
                strDataOut.write(0)
                strDataOut.write(0)
            }
        }
        while (strDataOut.size() % 4 != 0) strDataOut.write(0)
        val strData = strDataOut.toByteArray()
        val poolHeader = 28
        val stringsStart = poolHeader + offsets.size * 4
        val poolSize = stringsStart + strData.size
        val pool = ByteBuffer.allocate(poolSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0001); putShort(poolHeader.toShort()); putInt(poolSize)
            putInt(strings.size); putInt(0); putInt(if (utf8) (1 shl 8) else 0)
            putInt(stringsStart); putInt(0)
            offsets.forEach { putInt(it) }
            put(strData)
        }.array()

        val rMapBuf = ByteBuffer.allocate(8 + resMap.size * 4).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0180); putShort(8); putInt(8 + resMap.size * 4)
            resMap.forEach { putInt(it) }
        }.array()

        fun startNs(prefix: Int, uri: Int) = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0100); putShort(16); putInt(24); putInt(1); putInt(-1); putInt(prefix); putInt(uri)
        }.array()

        fun endNs(prefix: Int, uri: Int) = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0101); putShort(16); putInt(24); putInt(10); putInt(-1); putInt(prefix); putInt(uri)
        }.array()

        fun attr(ns: Int, name: Int, rawVal: Int, type: Int, data: Int) =
            ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(ns); putInt(name); putInt(rawVal); putShort(8); put(0); put(type.toByte()); putInt(data)
            }.array()

        fun startEl(name: Int, attrs: List<ByteArray>): ByteArray {
            val sz = 36 + attrs.size * 20
            return ByteBuffer.allocate(sz).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0x0102); putShort(16); putInt(sz); putInt(1); putInt(-1)
                putInt(-1); putInt(name)
                putShort(20); putShort(20); putShort(attrs.size.toShort())
                putShort(0); putShort(0); putShort(0)
                attrs.forEach { put(it) }
            }.array()
        }

        fun endEl(name: Int) = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0103); putShort(16); putInt(24); putInt(1); putInt(-1); putInt(-1); putInt(name)
        }.array()

        val body = ByteArrayOutputStream().apply {
            write(pool)
            write(rMapBuf)
            write(startNs(6, 7))
            write(
                startEl(
                    8,
                    listOf(
                        attr(7, 3, -1, 0x10, 1),
                        attr(7, 4, 11, 0x03, 11),
                        attr(-1, 9, 10, 0x03, 10)
                    )
                )
            )
            write(startEl(12, listOf(attr(7, 2, -1, 0x10, 24), attr(7, 5, -1, 0x10, 35))))
            write(endEl(12))
            write(startEl(13, listOf(attr(7, 1, 14, 0x03, 14))))
            write(endEl(13))
            write(startEl(13, listOf(attr(7, 1, 15, 0x03, 15))))
            write(endEl(13))
            write(startEl(16, listOf(attr(7, 0, 17, 0x03, 17))))
            write(endEl(16))
            write(endEl(8))
            write(endNs(6, 7))
        }.toByteArray()

        return ByteBuffer.allocate(8 + body.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0003); putShort(8); putInt(8 + body.size); put(body)
        }.array()
    }
}
