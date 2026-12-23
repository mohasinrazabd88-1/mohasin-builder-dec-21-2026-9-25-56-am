package com.example.core

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

enum class PackageBundleType(val label: String) {
    APK("APK"),
    APKS("APKS"),
    XAPK("XAPK"),
    APKM("APKM")
}

data class PackageBundleInfo(
    val sourceFile: File,
    val displayName: String,
    val bundleType: PackageBundleType,
    val totalSizeBytes: Long,
    val apkEntries: List<String>,
    val obbEntries: List<String>,
    val packageName: String?,
    val appLabel: String?,
    val versionName: String?,
    val versionCode: Long?
) {
    val isSplitBundle: Boolean get() = bundleType != PackageBundleType.APK || apkEntries.size > 1
}

sealed interface PackageInstallEvent {
    data object Idle : PackageInstallEvent
    data class Installing(val message: String, val progress: Float) : PackageInstallEvent
    data class ConfirmationLaunched(val label: String) : PackageInstallEvent
    data class Success(val message: String) : PackageInstallEvent
    data class Error(val message: String) : PackageInstallEvent
}

/**
 * Receives callbacks from Android PackageInstaller.Session.commit() and launches the
 * system install confirmation dialog when STATUS_PENDING_USER_ACTION is reported.
 */
class PackageInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val statusMessage = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        val pkgName = intent.getStringExtra(PackageInstaller.EXTRA_PACKAGE_NAME).orEmpty()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                    SplitApkInstaller.postEvent(
                        PackageInstallEvent.ConfirmationLaunched(
                            pkgName.ifBlank { "Package ready — confirm in Android installer" }
                        )
                    )
                } else {
                    SplitApkInstaller.postEvent(
                        PackageInstallEvent.Error("Android installer confirmation screen could not be opened.")
                    )
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                val msg = if (pkgName.isNotBlank()) "Installed successfully: $pkgName" else "App installed successfully!"
                SplitApkInstaller.postEvent(PackageInstallEvent.Success(msg))
            }

            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                SplitApkInstaller.postEvent(PackageInstallEvent.Error("Installation was cancelled."))
            }

            PackageInstaller.STATUS_FAILURE_CONFLICT -> {
                SplitApkInstaller.postEvent(
                    PackageInstallEvent.Error("Conflict with an existing app signature. Uninstall the old version first.")
                )
            }

            PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> {
                SplitApkInstaller.postEvent(
                    PackageInstallEvent.Error("This package is incompatible with your device CPU or Android version.")
                )
            }

            PackageInstaller.STATUS_FAILURE_STORAGE -> {
                SplitApkInstaller.postEvent(PackageInstallEvent.Error("Not enough free storage space to install."))
            }

            else -> {
                val detail = statusMessage.ifBlank { "Installation failed (code $status)." }
                SplitApkInstaller.postEvent(PackageInstallEvent.Error(detail))
            }
        }
    }
}

/**
 * Pure Kotlin + Android PackageInstaller helper for inspecting and installing
 * standalone .apk files and split-APK bundles (.apks, .xapk, .apkm).
 */
object SplitApkInstaller {

    private const val INSTALL_WORK_DIR = "edited_apks"
    private const val ACTION_INSTALL_RESULT = "com.example.ACTION_PACKAGE_INSTALL_RESULT"

    private val _events = MutableStateFlow<PackageInstallEvent>(PackageInstallEvent.Idle)
    val events: StateFlow<PackageInstallEvent> = _events.asStateFlow()

    fun postEvent(event: PackageInstallEvent) {
        _events.value = event
    }

    fun clearEvent() {
        _events.value = PackageInstallEvent.Idle
    }

    fun detectBundleType(fileName: String): PackageBundleType {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "xapk" -> PackageBundleType.XAPK
            "apks" -> PackageBundleType.APKS
            "apkm" -> PackageBundleType.APKM
            else -> PackageBundleType.APK
        }
    }

    suspend fun copyUriAndInspect(context: Context, uri: Uri, fallbackName: String): PackageBundleInfo =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, INSTALL_WORK_DIR).apply { mkdirs() }
            val ext = fallbackName.substringAfterLast('.', "apk").lowercase().ifBlank { "apk" }
            val target = File(dir, "install_staging.$ext")
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Could not open the selected package file.")
            input.use { src ->
                target.outputStream().use { dst ->
                    src.copyTo(dst, bufferSize = 64 * 1024)
                }
            }
            inspectBundleFile(target, fallbackName)
        }

    fun inspectBundleFile(file: File, displayName: String = file.name): PackageBundleInfo {
        require(file.exists() && file.length() > 0L) { "Package file is empty or missing." }
        var bundleType = detectBundleType(displayName)
        val apkEntries = mutableListOf<String>()
        val obbEntries = mutableListOf<String>()
        var pkgName: String? = null
        var appLabel: String? = null
        var versionName: String? = null
        var versionCode: Long? = null

        ZipFile(file).use { zip ->
            val hasAndroidManifest = zip.getEntry("AndroidManifest.xml") != null
            val entriesEnum = zip.entries()
            while (entriesEnum.hasMoreElements()) {
                val ze: ZipEntry = entriesEnum.nextElement()
                if (ze.isDirectory) continue
                val n = ze.name
                // Reject path traversal entries.
                if (n.contains("..") || n.startsWith("/")) continue
                val lower = n.lowercase()
                when {
                    lower.endsWith(".apk") -> apkEntries.add(n)
                    lower.endsWith(".obb") -> obbEntries.add(n)
                }
            }

            if (hasAndroidManifest && apkEntries.isEmpty()) {
                bundleType = PackageBundleType.APK
                val manifestBytes = zip.getInputStream(zip.getEntry("AndroidManifest.xml")).use { it.readBytes() }
                runCatching { AxmlEditor.inspect(manifestBytes) }.getOrNull()?.let { info ->
                    pkgName = info.packageName.ifBlank { null }
                    appLabel = info.appLabel
                    versionName = info.versionName.ifBlank { null }
                    versionCode = info.versionCode.takeIf { it > 0 }?.toLong()
                }
            } else {
                if (bundleType == PackageBundleType.APK && apkEntries.isNotEmpty()) {
                    bundleType = PackageBundleType.APKS
                }
                // Parse optional XAPK / APKS manifest.json metadata (pure Kotlin, JVM-test safe)
                val metaEntry = zip.getEntry("manifest.json") ?: zip.getEntry("info.json")
                if (metaEntry != null) {
                    runCatching {
                        val jsonText = zip.getInputStream(metaEntry).bufferedReader().use { it.readText() }
                        pkgName = extractJsonString(jsonText, "package_name") ?: extractJsonString(jsonText, "pname")
                        appLabel = extractJsonString(jsonText, "name") ?: extractJsonString(jsonText, "app_name")
                        versionName = extractJsonString(jsonText, "version_name") ?: extractJsonString(jsonText, "release_version")
                        versionCode = extractJsonNumberOrString(jsonText, "version_code")
                    }
                }
            }
        }

        // Sort APKs so base.apk is always written first into PackageInstaller session.
        val orderedApks = apkEntries.sortedWith(
            compareBy<String> { path ->
                val fileName = path.substringAfterLast('/').lowercase()
                when {
                    fileName == "base.apk" -> 0
                    fileName.startsWith("base") -> 1
                    else -> 2
                }
            }.thenBy { it.lowercase() }
        )

        if (bundleType != PackageBundleType.APK && orderedApks.isEmpty()) {
            throw IllegalArgumentException("No .apk files found inside this ${bundleType.label} archive.")
        }

        return PackageBundleInfo(
            sourceFile = file,
            displayName = displayName,
            bundleType = bundleType,
            totalSizeBytes = file.length(),
            apkEntries = orderedApks,
            obbEntries = obbEntries,
            packageName = pkgName,
            appLabel = appLabel,
            versionName = versionName,
            versionCode = versionCode
        )
    }

    suspend fun installBundle(context: Context, bundle: PackageBundleInfo): Boolean = withContext(Dispatchers.IO) {
        if (!bundle.isSplitBundle) {
            postEvent(PackageInstallEvent.ConfirmationLaunched(bundle.appLabel ?: bundle.displayName))
            return@withContext AppUpdateHelper.launchApkInstaller(context, bundle.sourceFile)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            postEvent(
                PackageInstallEvent.Error("Allow \"Install unknown apps\" for Mohasin Builder in Android Settings first.")
            )
            return@withContext false
        }

        val installer = context.packageManager.packageInstaller
        var sessionId = -1
        try {
            postEvent(PackageInstallEvent.Installing("Preparing PackageInstaller session…", 0.08f))
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            if (!bundle.packageName.isNullOrBlank()) {
                params.setAppPackageName(bundle.packageName)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
            }

            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                ZipFile(bundle.sourceFile).use { zip ->
                    val total = bundle.apkEntries.size
                    bundle.apkEntries.forEachIndexed { idx, entryName ->
                        val ze = zip.getEntry(entryName) ?: return@forEachIndexed
                        val safeSplitName = entryName.substringAfterLast('/')
                            .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                            .ifBlank { "split_$idx.apk" }
                        val sizeBytes = if (ze.size > 0L) ze.size else -1L
                        postEvent(
                            PackageInstallEvent.Installing(
                                "Streaming $safeSplitName (${idx + 1}/$total)…",
                                0.12f + 0.78f * ((idx + 1).toFloat() / total.toFloat())
                            )
                        )
                        zip.getInputStream(ze).use { input ->
                            session.openWrite(safeSplitName, 0, sizeBytes).use { out ->
                                input.copyTo(out, bufferSize = 64 * 1024)
                                session.fsync(out)
                            }
                        }
                    }
                }

                postEvent(PackageInstallEvent.Installing("Committing install session…", 0.96f))
                val callbackIntent = Intent(context, PackageInstallReceiver::class.java).apply {
                    action = ACTION_INSTALL_RESULT
                    setPackage(context.packageName)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    PendingIntent.FLAG_MUTABLE
                } else {
                    0
                }
                val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags)
                session.commit(pendingIntent.intentSender)
            }
            true
        } catch (e: Exception) {
            if (sessionId >= 0) {
                runCatching { installer.abandonSession(sessionId) }
            }
            postEvent(PackageInstallEvent.Error(e.message ?: "Failed to install ${bundle.bundleType.label} bundle."))
            false
        }
    }

    fun installSingleApkStream(context: Context, inputStream: InputStream, displayName: String, sizeBytes: Long): Boolean {
        val dir = File(context.cacheDir, INSTALL_WORK_DIR).apply { mkdirs() }
        val safeName = displayName.replace(Regex("""[^A-Za-z0-9._-]"""), "_").ifBlank { "package.apk" }
        val target = File(dir, safeName)
        inputStream.use { src ->
            target.outputStream().use { dst ->
                src.copyTo(dst, bufferSize = 64 * 1024)
            }
        }
        return if (target.length() > 0L && sizeBytes >= 0L) {
            AppUpdateHelper.launchApkInstaller(context, target)
        } else {
            AppUpdateHelper.launchApkInstaller(context, target)
        }
    }

    fun shareLocalFile(context: Context, file: File): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val mime = when (file.extension.lowercase()) {
                "apk" -> "application/vnd.android.package-archive"
                "apks", "xapk", "apkm", "zip" -> "application/zip"
                else -> "*/*"
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Share ${file.name}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    private fun extractJsonString(json: String, key: String): String? {
        val pattern = Regex(""""$key"\s*:\s*"((?:\\.|[^"\\])*)"""")
        val raw = pattern.find(json)?.groupValues?.getOrNull(1) ?: return null
        val unescaped = raw.replace("\\\"", "\"").replace("\\\\", "\\")
        return unescaped.takeIf { it.isNotBlank() }
    }

    private fun extractJsonNumberOrString(json: String, key: String): Long? {
        extractJsonString(json, key)?.toLongOrNull()?.takeIf { it > 0L }?.let { return it }
        val pattern = Regex(""""$key"\s*:\s*(\d+)""")
        return pattern.find(json)?.groupValues?.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L }
    }

    fun readFileStream(file: File): InputStream = FileInputStream(file)
}
