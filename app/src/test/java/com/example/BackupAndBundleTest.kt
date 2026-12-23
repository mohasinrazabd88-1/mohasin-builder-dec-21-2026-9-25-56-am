package com.example

import com.example.core.AppBackupManager
import com.example.core.FileSortOrder
import com.example.core.InstalledAppItem
import com.example.core.PackageBundleType
import com.example.core.SplitApkInstaller
import com.example.core.WorkspaceFileManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class BackupAndBundleTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun backupFileNameSanitizesAndPicksExtension() {
        assertEquals(
            "My_App_v1.2.3.apk",
            AppBackupManager.buildBackupFileName("My App!", "1.2.3", isSplit = false)
        )
        assertEquals(
            "Split_Game_v4.0.apks",
            AppBackupManager.buildBackupFileName("Split / Game", "4.0", isSplit = true)
        )
    }

    @Test
    fun writeBackupCreatesSingleApkAndSplitApksBundle() {
        val baseApk = tempFolder.newFile("base.apk").apply { writeBytes("BASE_APK_BYTES".toByteArray()) }
        val splitArm = tempFolder.newFile("split_arm64.apk").apply { writeBytes("ARM64_BYTES".toByteArray()) }
        val splitEn = tempFolder.newFile("split_en.apk").apply { writeBytes("EN_BYTES".toByteArray()) }

        // Single APK backup
        val singleApp = InstalledAppItem(
            packageName = "com.demo.single",
            appName = "Single",
            versionName = "1.0",
            versionCode = 1L,
            isSystemApp = false,
            baseApkPath = baseApk.absolutePath,
            splitApkPaths = emptyList(),
            totalSizeBytes = baseApk.length(),
            iconBitmap = null
        )
        val singleOut = File(tempFolder.root, "single_out.apk")
        AppBackupManager.writeBackupToFile(singleApp, singleOut)
        assertEquals("BASE_APK_BYTES", singleOut.readText())

        // Split APKS bundle backup
        val splitApp = singleApp.copy(
            packageName = "com.demo.split",
            appName = "SplitApp",
            splitApkPaths = listOf(splitArm.absolutePath, splitEn.absolutePath)
        )
        val apksOut = File(tempFolder.root, "split_out.apks")
        AppBackupManager.writeBackupToFile(splitApp, apksOut)

        ZipFile(apksOut).use { zip ->
            assertTrue(zip.getEntry("base.apk") != null)
            assertTrue(zip.getEntry("split_arm64.apk") != null)
            assertTrue(zip.getEntry("split_en.apk") != null)
            assertTrue(zip.getEntry("manifest.json") != null)
        }

        val info = SplitApkInstaller.inspectBundleFile(apksOut, "SplitApp_v1.0.apks")
        assertEquals(PackageBundleType.APKS, info.bundleType)
        assertTrue(info.isSplitBundle)
        assertEquals("com.demo.split", info.packageName)
        assertEquals("SplitApp", info.appLabel)
        assertEquals("1.0", info.versionName)
        assertEquals(1L, info.versionCode)
        assertEquals("base.apk", info.apkEntries.first())
        assertEquals(3, info.apkEntries.size)
        assertTrue(info.obbEntries.isEmpty())
    }

    @Test
    fun inspectXapkDetectsMetadataSplitsAndObb() {
        val xapkFile = tempFolder.newFile("sample.xapk")
        val manifestJson = """
            {
              "xapk_version": 2,
              "package_name": "com.game.xapk",
              "name": "Cool Game",
              "version_name": "2.4.0",
              "version_code": "240"
            }
        """.trimIndent()

        ZipOutputStream(xapkFile.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifestJson.toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("config.arm64_v8a.apk"))
            zos.write("SPLIT".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("base.apk"))
            zos.write("BASE".toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("Android/obb/com.game.xapk/main.240.com.game.xapk.obb"))
            zos.write("OBB_DATA".toByteArray())
            zos.closeEntry()
        }

        val info = SplitApkInstaller.inspectBundleFile(xapkFile, "CoolGame.xapk")
        assertEquals(PackageBundleType.XAPK, info.bundleType)
        assertTrue(info.isSplitBundle)
        assertEquals("com.game.xapk", info.packageName)
        assertEquals("Cool Game", info.appLabel)
        assertEquals("2.4.0", info.versionName)
        assertEquals(240L, info.versionCode)
        assertEquals(listOf("base.apk", "config.arm64_v8a.apk"), info.apkEntries)
        assertEquals(1, info.obbEntries.size)
    }

    @Test
    fun workspaceFileManagerListsSortsAndCreatesFolders() {
        val root = tempFolder.newFolder("fm_root")
        assertTrue(WorkspaceFileManager.createLocalFolder(root, "SubFolder"))
        val alpha = File(root, "alpha.apk").apply { writeBytes(ByteArray(50)) }
        val zeta = File(root, "zeta.apks").apply { writeBytes(ByteArray(200)) }
        assertTrue(alpha.exists() && zeta.exists())

        val byName = WorkspaceFileManager.listLocalFolder(root, FileSortOrder.NAME)
        assertEquals(listOf("SubFolder", "alpha.apk", "zeta.apks"), byName.map { it.name })
        assertTrue(byName.first().isDirectory)
        assertFalse(byName.last().isDirectory)

        val bySize = WorkspaceFileManager.listLocalFolder(root, FileSortOrder.SIZE)
        assertEquals("SubFolder", bySize.first().name)
        assertEquals("zeta.apks", bySize[1].name)
        assertEquals("alpha.apk", bySize[2].name)

        assertEquals("bad_name_here", WorkspaceFileManager.sanitizeFileName("bad/name:here"))
    }
}
