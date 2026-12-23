package com.example.core

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class InstalledAppItem(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val isSystemApp: Boolean,
    val baseApkPath: String,
    val splitApkPaths: List<String>,
    val totalSizeBytes: Long,
    val iconBitmap: Bitmap?
) {
    val isSplitApp: Boolean get() = splitApkPaths.isNotEmpty()
    val suggestedBackupFileName: String
        get() = AppBackupManager.buildBackupFileName(appName, versionName, isSplitApp)
}

/**
 * Play-compliant installed app discovery and backup engine.
 * Discovers launchable apps using <queries> (no QUERY_ALL_PACKAGES required) and backs up
 * both standalone apps (.apk) and split-APK apps (.apks bundle with manifest.json).
 */
object AppBackupManager {

    const val BACKUPS_FOLDER_NAME = "backups"

    fun getBackupsDir(context: Context): File {
        return File(context.filesDir, BACKUPS_FOLDER_NAME).apply { mkdirs() }
    }

    fun buildBackupFileName(appName: String, versionName: String, isSplit: Boolean): String {
        val safeName = appName
            .replace(Regex("""[^A-Za-z0-9._-]+"""), "_")
            .trim('_')
            .ifBlank { "app" }
            .take(40)
        val safeVer = versionName
            .replace(Regex("""[^A-Za-z0-9._-]+"""), "_")
            .trim('_')
            .ifBlank { "1" }
            .take(20)
        val ext = if (isSplit) "apks" else "apk"
        return "${safeName}_v${safeVer}.$ext"
    }

    suspend fun loadInstalledApps(context: Context): List<InstalledAppItem> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(launcherIntent, 0)
        }

        val uniquePackages = linkedMapOf<String, ApplicationInfo>()
        for (ri in resolveInfos) {
            val ai = ri.activityInfo?.applicationInfo ?: continue
            uniquePackages.putIfAbsent(ai.packageName, ai)
        }

        val items = mutableListOf<InstalledAppItem>()
        for ((pkg, ai) in uniquePackages) {
            val basePath = ai.sourceDir ?: continue
            val baseFile = File(basePath)
            if (!baseFile.exists()) continue

            val splitPaths = ai.splitSourceDirs?.filter { File(it).exists() }.orEmpty()
            val totalBytes = baseFile.length() + splitPaths.sumOf { File(it).length() }
            val isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0

            val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg)
            val pkgInfo = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
            }.getOrNull()

            val verName = pkgInfo?.versionName.orEmpty().ifBlank { "1.0" }
            val verCode = if (pkgInfo != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
                else {
                    @Suppress("DEPRECATION")
                    pkgInfo.versionCode.toLong()
                }
            } else {
                1L
            }

            val iconBmp = runCatching {
                drawableToBitmap(pm.getApplicationIcon(ai), 96)
            }.getOrNull()

            items.add(
                InstalledAppItem(
                    packageName = pkg,
                    appName = label,
                    versionName = verName,
                    versionCode = verCode,
                    isSystemApp = isSystem,
                    baseApkPath = basePath,
                    splitApkPaths = splitPaths,
                    totalSizeBytes = totalBytes,
                    iconBitmap = iconBmp
                )
            )
        }

        items.sortedWith(compareBy<InstalledAppItem> { it.isSystemApp }.thenBy { it.appName.lowercase() })
    }

    suspend fun backupToVault(context: Context, app: InstalledAppItem): File = withContext(Dispatchers.IO) {
        val dir = getBackupsDir(context)
        val outFile = File(dir, app.suggestedBackupFileName)
        writeBackupToFile(app, outFile)
        outFile
    }

    suspend fun backupToUri(context: Context, app: InstalledAppItem, destUri: Uri): Unit = withContext(Dispatchers.IO) {
        val out = context.contentResolver.openOutputStream(destUri)
            ?: throw IllegalStateException("Could not open the selected destination file.")
        out.use { stream ->
            if (!app.isSplitApp) {
                File(app.baseApkPath).inputStream().use { src ->
                    src.copyTo(stream, bufferSize = 64 * 1024)
                }
            } else {
                ZipOutputStream(stream).use { zos ->
                    zos.setLevel(ZipOutputStream.STORED)
                    writeSplitBundleEntries(zos, app)
                }
            }
        }
    }

    /**
     * Pure JVM-testable helper that writes a single `.apk` or multi-APK `.apks` bundle
     * (containing base.apk, split_*.apk, and manifest.json metadata) into [outFile].
     */
    fun writeBackupToFile(app: InstalledAppItem, outFile: File) {
        outFile.parentFile?.mkdirs()
        if (!app.isSplitApp) {
            File(app.baseApkPath).inputStream().use { src ->
                FileOutputStream(outFile).use { dst ->
                    src.copyTo(dst, bufferSize = 64 * 1024)
                }
            }
        } else {
            ZipOutputStream(FileOutputStream(outFile)).use { zos ->
                writeSplitBundleEntries(zos, app)
            }
        }
    }

    private fun writeSplitBundleEntries(zos: ZipOutputStream, app: InstalledAppItem) {
        val splitItems = mutableListOf<Pair<String, String>>()

        // Always include base.apk first
        val baseFile = File(app.baseApkPath)
        zos.putNextEntry(ZipEntry("base.apk"))
        baseFile.inputStream().use { it.copyTo(zos, bufferSize = 64 * 1024) }
        zos.closeEntry()
        splitItems.add("base.apk" to "base")

        // Include every split APK
        app.splitApkPaths.forEachIndexed { idx, path ->
            val splitFile = File(path)
            if (!splitFile.exists()) return@forEachIndexed
            val safeName = splitFile.name.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                .ifBlank { "split_$idx.apk" }
            val entryName = if (safeName == "base.apk") "split_${idx}_base.apk" else safeName
            zos.putNextEntry(ZipEntry(entryName))
            splitFile.inputStream().use { it.copyTo(zos, bufferSize = 64 * 1024) }
            zos.closeEntry()
            splitItems.add(entryName to entryName.substringBeforeLast('.'))
        }

        // Embed manifest.json so both Mohasin Builder and standard XAPK/APKS tools read metadata
        val splitsJson = splitItems.joinToString(",\n    ") { (file, id) ->
            """{"file": "${escapeJson(file)}", "id": "${escapeJson(id)}"}"""
        }
        val metaJson = """
            {
              "package_name": "${escapeJson(app.packageName)}",
              "name": "${escapeJson(app.appName)}",
              "version_name": "${escapeJson(app.versionName)}",
              "version_code": ${app.versionCode},
              "split_apks": [
                $splitsJson
              ]
            }
        """.trimIndent()
        zos.putNextEntry(ZipEntry("manifest.json"))
        zos.write(metaJson.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun escapeJson(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private fun drawableToBitmap(drawable: Drawable, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }
}
