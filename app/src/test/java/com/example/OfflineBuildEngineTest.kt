package com.example

import com.example.core.ApkSigner
import com.example.core.KeystoreGenerator
import com.example.core.OfflineBuildEngine
import com.example.core.OfflineBuildKind
import com.example.core.OfflineBuildRecord
import com.example.core.OfflineWebAssetBundle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OfflineBuildEngineTest {

    @Test
    fun historyJsonRoundTripPreservesFieldsAndEscapesQuotes() {
        val records = listOf(
            OfflineBuildRecord(
                id = "apk_1",
                fileName = "my_app_v1.0.apk",
                filePath = "/data/files/offline_builds/my_app_v1.0.apk",
                kind = OfflineBuildKind.APK,
                appName = "Mohasin \"Pro\" App",
                packageName = "com.mohasin.pro",
                versionName = "1.0.2",
                versionCode = 5,
                sizeBytes = 4_250_000L,
                createdAt = 1_700_000_000_000L,
                signingMode = "Custom (my_alias)"
            ),
            OfflineBuildRecord(
                id = "zip_2",
                fileName = "site_project.zip",
                filePath = "/data/files/offline_builds/site_project.zip",
                kind = OfflineBuildKind.PROJECT_ZIP,
                appName = "Offline Site",
                packageName = "com.mohasin.site",
                versionName = "2.0.0",
                versionCode = 10,
                sizeBytes = 128_512L,
                createdAt = 1_700_000_123_000L,
                signingMode = "ZIP + Auto Key"
            )
        )

        val json = OfflineBuildEngine.serializeHistoryJson(records)
        val parsed = OfflineBuildEngine.parseHistoryJson(json)
        assertEquals(2, parsed.size)
        assertEquals(records[0], parsed[0])
        assertEquals(records[1], parsed[1])
    }

    @Test
    fun normalizeSafeAssetPathRejectsTraversalAndMacOsArtifacts() {
        assertEquals("index.html", OfflineBuildEngine.normalizeSafeAssetPath("index.html"))
        assertEquals("css/style.css", OfflineBuildEngine.normalizeSafeAssetPath("\\css\\style.css"))
        assertEquals("js/app.js", OfflineBuildEngine.normalizeSafeAssetPath("./js/app.js"))
        assertNull(OfflineBuildEngine.normalizeSafeAssetPath("../secret.txt"))
        assertNull(OfflineBuildEngine.normalizeSafeAssetPath("assets/../../evil.so"))
        assertNull(OfflineBuildEngine.normalizeSafeAssetPath("__MACOSX/._index.html"))
        assertNull(OfflineBuildEngine.normalizeSafeAssetPath("   "))
    }

    @Test
    fun extractWebAssetsHandlesSingleHtmlAndZipSafely() {
        val singleHtml = OfflineWebAssetBundle(
            displayName = "index.html",
            bytes = "<html><body>Offline</body></html>".toByteArray(),
            isZip = false
        )
        val singleMap = OfflineBuildEngine.extractWebAssetsToMap(singleHtml)
        assertEquals(setOf("assets/www/index.html"), singleMap.keys)

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("index.html"))
            zos.write("<h1>Hi</h1>".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("js/main.js"))
            zos.write("console.log('ok');".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("../evil.txt"))
            zos.write("blocked".toByteArray())
            zos.closeEntry()
        }
        val zipBundle = OfflineWebAssetBundle(
            displayName = "site.zip",
            bytes = baos.toByteArray(),
            isZip = true
        )
        val zipMap = OfflineBuildEngine.extractWebAssetsToMap(zipBundle)
        assertEquals(setOf("assets/www/index.html", "assets/www/js/main.js"), zipMap.keys)
    }

    @Test
    fun loadIdentityFromBytesSupportsGeneratedKeystoreAndRejectsBadPasswordOrAlias() {
        val stored = KeystoreGenerator.generate(
            appLabel = "OfflineTest",
            alias = "offline_key",
            customPassword = "strongPassword123"
        )

        val loaded = ApkSigner.identityFromStoredKeystore(stored)
        assertNotNull(loaded.privateKey)
        assertNotNull(loaded.certificate)

        val caseInsensitive = ApkSigner.loadIdentityFromBytes(
            keystoreBytes = stored.keystoreBytes,
            alias = "OFFLINE_KEY",
            storePassword = stored.storePassword,
            keyPassword = stored.keyPassword
        )
        assertNotNull(caseInsensitive.certificate)

        val badAlias = runCatching {
            ApkSigner.loadIdentityFromBytes(
                keystoreBytes = stored.keystoreBytes,
                alias = "missing_alias",
                storePassword = stored.storePassword
            )
        }
        assertTrue(badAlias.isFailure)

        val badPw = runCatching {
            ApkSigner.loadIdentityFromBytes(
                keystoreBytes = stored.keystoreBytes,
                alias = "offline_key",
                storePassword = "wrongPassword"
            )
        }
        assertTrue(badPw.isFailure)
    }

    @Test
    fun truncatedZipProducesFriendlyError() {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("index.html"))
            zos.write("<html><body>Hello</body></html>".repeat(10).toByteArray())
            zos.closeEntry()
        }
        val truncated = baos.toByteArray().copyOf(baos.size() / 2)
        val bundle = OfflineWebAssetBundle("broken.zip", truncated, isZip = true)
        val result = runCatching { OfflineBuildEngine.extractWebAssetsToMap(bundle) }
        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected friendly message, got: $msg", msg.contains("valid HTML website .zip"))
    }
}
