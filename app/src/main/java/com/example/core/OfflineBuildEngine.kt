package com.example.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import com.example.data.local.SecurePreferences
import com.example.data.local.StoredKeystore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class OfflineBuildKind(val label: String) {
    APK("Signed APK"),
    PROJECT_ZIP("Project ZIP")
}

data class OfflineBuildRecord(
    val id: String,
    val fileName: String,
    val filePath: String,
    val kind: OfflineBuildKind,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val sizeBytes: Long,
    val createdAt: Long,
    val signingMode: String
)

data class OfflineBuildLogEntry(
    val time: String,
    val message: String,
    val isError: Boolean = false
)

sealed interface OfflineKeystoreChoice {
    data object Automatic : OfflineKeystoreChoice
    data class CustomGenerate(val alias: String, val password: String) : OfflineKeystoreChoice
    data class ImportedFile(
        val bytes: ByteArray,
        val alias: String,
        val storePassword: String,
        val keyPassword: String
    ) : OfflineKeystoreChoice
}

data class OfflineWebAssetBundle(
    val displayName: String,
    val bytes: ByteArray,
    val isZip: Boolean
)

data class OfflineApkBuildRequest(
    val loadedApk: LoadedApkInfo,
    val manifestPatch: ApkManifestPatch,
    val replacementIcon: Bitmap? = null,
    val webAssetBundle: OfflineWebAssetBundle? = null,
    val keystoreChoice: OfflineKeystoreChoice = OfflineKeystoreChoice.Automatic
)

data class OfflineProjectZipRequest(
    val webAppConfig: WebAppConfig,
    val customIcon: Bitmap? = null,
    val includeKeystore: Boolean = false,
    val keystoreChoice: OfflineKeystoreChoice = OfflineKeystoreChoice.Automatic
)

data class OfflineBuildResult(
    val record: OfflineBuildRecord,
    val outputFile: File,
    val logs: List<OfflineBuildLogEntry>
)

/**
 * Completely standalone, zero-internet build engine that performs:
 * 1) Real on-device APK rebuilding, binary AXML patching, icon & HTML/web asset injection,
 *    zipalign, and JAR v1 + APK Signature Scheme v2 signing.
 * 2) Complete offline Android Gradle WebView project ZIP + optional keystore packaging.
 *
 * Outputs are stored durably in `filesDir/offline_builds/` (protected from cache clearing).
 */
object OfflineBuildEngine {

    private const val SIGNER_DIR = "apk_signer"
    private const val SIGNER_FILE = "editor_key.p12"
    private const val HISTORY_FILE = "offline_history.json"
    private const val MAX_WEB_ASSET_BYTES = 80L * 1024L * 1024L

    private fun timeNow(): String =
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())

    fun getOutputDir(context: Context): File =
        AppStorageManager.getOfflineBuildsDir(context)

    suspend fun loadHistory(context: Context): List<OfflineBuildRecord> = withContext(Dispatchers.IO) {
        val dir = getOutputDir(context)
        val historyFile = File(dir, HISTORY_FILE)
        val parsed = if (historyFile.exists()) {
            runCatching { parseHistoryJson(historyFile.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val knownPaths = mutableSetOf<String>()
        val valid = parsed.filter { rec ->
            val f = File(rec.filePath)
            val exists = f.exists() && f.isFile
            if (exists) knownPaths.add(f.absolutePath)
            exists
        }.toMutableList()

        // Also include any orphaned .apk/.zip files placed inside offline_builds/
        dir.listFiles().orEmpty()
            .filter { it.isFile && (it.extension.equals("apk", true) || it.extension.equals("zip", true)) }
            .forEach { file ->
                if (file.absolutePath !in knownPaths) {
                    val kind = if (file.extension.equals("apk", true)) OfflineBuildKind.APK else OfflineBuildKind.PROJECT_ZIP
                    valid.add(
                        OfflineBuildRecord(
                            id = "orphan_${file.name.hashCode()}",
                            fileName = file.name,
                            filePath = file.absolutePath,
                            kind = kind,
                            appName = file.nameWithoutExtension,
                            packageName = "",
                            versionName = "",
                            versionCode = 0,
                            sizeBytes = file.length(),
                            createdAt = file.lastModified(),
                            signingMode = if (kind == OfflineBuildKind.APK) "Signed" else "Project ZIP"
                        )
                    )
                }
            }
        valid.sortedByDescending { it.createdAt }
    }

    suspend fun deleteRecord(context: Context, record: OfflineBuildRecord): Boolean = withContext(Dispatchers.IO) {
        val file = File(record.filePath)
        val deleted = if (file.exists()) file.delete() else true
        val remaining = loadHistory(context).filterNot { it.id == record.id || it.filePath == record.filePath }
        saveHistoryList(getOutputDir(context), remaining)
        deleted
    }

    suspend fun buildOfflineApk(
        context: Context,
        securePreferences: SecurePreferences,
        request: OfflineApkBuildRequest,
        onProgress: (stepText: String, fraction: Float, log: OfflineBuildLogEntry) -> Unit
    ): OfflineBuildResult = withContext(Dispatchers.IO) {
        val logs = mutableListOf<OfflineBuildLogEntry>()
        fun emit(step: String, frac: Float, message: String) {
            val entry = OfflineBuildLogEntry(time = timeNow(), message = message)
            logs.add(entry)
            onProgress(step, frac.coerceIn(0f, 1f), entry)
        }

        val loaded = request.loadedApk
        val patch = request.manifestPatch
        emit("Validating base APK…", 0.05f, "Offline engine started (no internet required).")
        emit("Validating base APK…", 0.09f, "Base APK: ${loaded.displayName} (${FormatUtils.formatBytes(loaded.fileSizeBytes)})")

        val replacements = mutableMapOf<String, ByteArray>()
        ZipFile(loaded.sourceFile).use { zip ->
            val manifestEntry = zip.getEntry("AndroidManifest.xml")
                ?: throw IllegalStateException("AndroidManifest.xml is missing from the base APK.")
            val originalManifest = zip.getInputStream(manifestEntry).use { it.readBytes() }
            emit("Patching manifest…", 0.16f, "Patching binary AndroidManifest.xml (AXML)…")
            val patchedManifest = AxmlEditor.patch(originalManifest, patch)
            replacements["AndroidManifest.xml"] = patchedManifest
            emit(
                "Patching manifest…",
                0.22f,
                "Manifest ready · pkg=${patch.packageName ?: loaded.manifestInfo.packageName}, v${patch.versionName ?: loaded.manifestInfo.versionName} (${patch.versionCode ?: loaded.manifestInfo.versionCode}), perms=${patch.permissions.size}"
            )

            if (request.replacementIcon != null && loaded.rasterIconPaths.isNotEmpty()) {
                emit("Updating app icons…", 0.28f, "Generating ${loaded.rasterIconPaths.size} launcher icon asset(s)…")
                for (iconPath in loaded.rasterIconPaths) {
                    val ze = zip.getEntry(iconPath) ?: continue
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    zip.getInputStream(ze).use { BitmapFactory.decodeStream(it, null, opts) }
                    val targetW = opts.outWidth.takeIf { it > 0 } ?: 192
                    val targetH = opts.outHeight.takeIf { it > 0 } ?: 192
                    val isWebp = iconPath.endsWith(".webp", ignoreCase = true)
                    replacements[iconPath] = resizeIconToBytes(request.replacementIcon, targetW, targetH, isWebp)
                }
            }
        }

        // Optional offline HTML/website asset injection under assets/www/
        request.webAssetBundle?.let { bundle ->
            emit("Injecting web assets…", 0.34f, "Bundling ${bundle.displayName} into assets/www/…")
            val injected = extractWebAssetsToMap(bundle)
            replacements.putAll(injected)
            emit("Injecting web assets…", 0.38f, "Injected ${injected.size} asset file(s) into APK.")
        }

        // Resolve signing identity completely offline
        val signingModeLabel: String
        val identity: ApkSigningIdentity
        when (val ks = request.keystoreChoice) {
            is OfflineKeystoreChoice.Automatic -> {
                emit("Preparing signing key…", 0.44f, "Loading local RSA-2048 automatic signing identity…")
                val signerDir = File(context.filesDir, SIGNER_DIR)
                val keystoreFile = File(signerDir, SIGNER_FILE)
                val password = securePreferences.getOrCreateApkSignerPassword()
                identity = ApkSigner.loadOrCreatePersistentIdentity(keystoreFile, password)
                signingModeLabel = "Auto Key"
            }

            is OfflineKeystoreChoice.CustomGenerate -> {
                val safeAlias = ks.alias.trim().ifBlank { "mohasin_offline" }
                emit("Generating keystore…", 0.44f, "Generating RSA-2048 keystore (alias: $safeAlias)…")
                val generated = KeystoreGenerator.generate(
                    appLabel = patch.appLabel ?: loaded.displayName.substringBeforeLast('.'),
                    alias = safeAlias,
                    customPassword = ks.password.trim()
                )
                identity = ApkSigner.identityFromStoredKeystore(generated)
                signingModeLabel = "Custom ($safeAlias)"
            }

            is OfflineKeystoreChoice.ImportedFile -> {
                val safeAlias = ks.alias.trim()
                emit("Loading keystore…", 0.44f, "Loading imported keystore (alias: $safeAlias)…")
                identity = ApkSigner.loadIdentityFromBytes(
                    keystoreBytes = ks.bytes,
                    alias = safeAlias,
                    storePassword = ks.storePassword,
                    keyPassword = ks.keyPassword
                )
                signingModeLabel = "Imported ($safeAlias)"
            }
        }

        val appLabel = (patch.appLabel ?: loaded.manifestInfo.appLabel ?: loaded.displayName.substringBeforeLast('.'))
            .trim()
            .ifBlank { "OfflineApp" }
        val verName = (patch.versionName ?: loaded.manifestInfo.versionName).ifBlank { "1.0.0" }
        val verCode = (patch.versionCode ?: loaded.manifestInfo.versionCode).coerceAtLeast(1)
        val pkgName = (patch.packageName ?: loaded.manifestInfo.packageName).trim()
        val safeBase = sanitizeFileBase(appLabel)
        val fileName = "${safeBase}_v${sanitizeFileBase(verName)}_${System.currentTimeMillis() % 100000}.apk"
        val outFile = File(getOutputDir(context), fileName)

        emit("Zipalign & signing…", 0.50f, "Writing zipaligned entries with v1 + v2 signatures…")
        ApkSigner.writeSignedApkFromSource(
            sourceApk = loaded.sourceFile,
            outputFile = outFile,
            replacements = replacements,
            identity = identity,
            onProgress = { done, total ->
                if (total > 0) {
                    val frac = 0.50f + 0.45f * (done.toFloat() / total.toFloat())
                    onProgress("Signing APK ($done / $total)…", frac, OfflineBuildLogEntry(timeNow(), "Signed $done / $total entries"))
                }
            }
        )

        val record = OfflineBuildRecord(
            id = "apk_${System.currentTimeMillis()}",
            fileName = outFile.name,
            filePath = outFile.absolutePath,
            kind = OfflineBuildKind.APK,
            appName = appLabel,
            packageName = pkgName,
            versionName = verName,
            versionCode = verCode,
            sizeBytes = outFile.length(),
            createdAt = System.currentTimeMillis(),
            signingMode = signingModeLabel
        )
        appendHistory(context, record)
        emit("Build complete!", 1f, "Saved signed APK: ${outFile.name} (${FormatUtils.formatBytes(outFile.length())})")
        OfflineBuildResult(record = record, outputFile = outFile, logs = logs)
    }

    suspend fun buildOfflineProjectZip(
        context: Context,
        request: OfflineProjectZipRequest,
        onProgress: (stepText: String, fraction: Float, log: OfflineBuildLogEntry) -> Unit
    ): OfflineBuildResult = withContext(Dispatchers.IO) {
        val logs = mutableListOf<OfflineBuildLogEntry>()
        fun emit(step: String, frac: Float, message: String) {
            val entry = OfflineBuildLogEntry(time = timeNow(), message = message)
            logs.add(entry)
            onProgress(step, frac.coerceIn(0f, 1f), entry)
        }

        val cfg = request.webAppConfig
        emit("Generating project…", 0.12f, "Offline project packager started (no internet required).")
        val generated = WebAppProjectGenerator.generate(context, cfg)
        val projectRoot = generated.extractedDir
        try {
            emit("Project scaffolded…", 0.36f, "Created ${generated.files.size} Android Gradle files.")

            if (request.customIcon != null) {
                emit("Generating app icons…", 0.50f, "Rendering mdpi–xxxhdpi and adaptive launcher icons…")
                AppBrandingPatcher.applyCustomLogo(projectRoot, request.customIcon)
            }

            var signingMode = "Project ZIP"
            if (request.includeKeystore) {
                val signingDir = File(projectRoot, "signing").apply { mkdirs() }
                val stored: StoredKeystore? = when (val ks = request.keystoreChoice) {
                    is OfflineKeystoreChoice.Automatic -> {
                        emit("Generating keystore…", 0.62f, "Creating unique RSA-2048 keystore.jks…")
                        signingMode = "ZIP + Auto Key"
                        KeystoreGenerator.generate(appLabel = cfg.appName)
                    }
                    is OfflineKeystoreChoice.CustomGenerate -> {
                        val safeAlias = ks.alias.trim().ifBlank { "mohasin_release" }
                        emit("Generating keystore…", 0.62f, "Creating custom keystore.jks (alias: $safeAlias)…")
                        signingMode = "ZIP + Custom Key"
                        KeystoreGenerator.generate(appLabel = cfg.appName, alias = safeAlias, customPassword = ks.password)
                    }
                    is OfflineKeystoreChoice.ImportedFile -> {
                        emit("Attaching keystore…", 0.62f, "Bundling imported keystore (alias: ${ks.alias.trim()})…")
                        signingMode = "ZIP + Imported Key"
                        StoredKeystore(
                            keystoreBytes = ks.bytes,
                            storePassword = ks.storePassword,
                            keyAlias = ks.alias.trim(),
                            keyPassword = ks.keyPassword.ifBlank { ks.storePassword }
                        )
                    }
                }
                if (stored != null) {
                    File(signingDir, "keystore.jks").writeBytes(stored.keystoreBytes)
                    File(signingDir, "signing.properties").writeText(
                        buildString {
                            appendLine("storeFile=signing/keystore.jks")
                            appendLine("keyAlias=${stored.keyAlias}")
                            appendLine("storePassword=${stored.storePassword}")
                            appendLine("keyPassword=${stored.keyPassword}")
                        },
                        Charsets.UTF_8
                    )
                    emit("Attaching keystore…", 0.68f, "Included signing/keystore.jks and signing.properties.")
                }
            }

            val safeBase = sanitizeFileBase(cfg.appName)
            val fileName = "${safeBase}_project_v${sanitizeFileBase(cfg.versionName)}_${System.currentTimeMillis() % 100000}.zip"
            val outZip = File(getOutputDir(context), fileName)

            emit("Compressing ZIP…", 0.74f, "Packaging offline Android project archive…")
            zipDirectory(projectRoot, outZip)

            val record = OfflineBuildRecord(
                id = "zip_${System.currentTimeMillis()}",
                fileName = outZip.name,
                filePath = outZip.absolutePath,
                kind = OfflineBuildKind.PROJECT_ZIP,
                appName = cfg.appName.trim().ifBlank { "My Web App" },
                packageName = WebAppProjectGenerator.sanitizePackageName(cfg.packageName, cfg.appName),
                versionName = cfg.versionName.trim().ifBlank { "1.0.0" },
                versionCode = cfg.versionCode.coerceAtLeast(1),
                sizeBytes = outZip.length(),
                createdAt = System.currentTimeMillis(),
                signingMode = signingMode
            )
            appendHistory(context, record)
            emit("Package complete!", 1f, "Saved project ZIP: ${outZip.name} (${FormatUtils.formatBytes(outZip.length())})")
            OfflineBuildResult(record = record, outputFile = outZip, logs = logs)
        } finally {
            runCatching { projectRoot.deleteRecursively() }
        }
    }

    internal fun extractWebAssetsToMap(bundle: OfflineWebAssetBundle): Map<String, ByteArray> {
        if (!bundle.isZip) {
            return mapOf("assets/www/index.html" to bundle.bytes)
        }
        val entries = linkedMapOf<String, ByteArray>()
        var total = 0L
        try {
            ZipInputStream(ByteArrayInputStream(bundle.bytes).buffered()).use { zis ->
                while (true) {
                    val ze = zis.nextEntry ?: break
                    if (!ze.isDirectory) {
                        val safeRel = normalizeSafeAssetPath(ze.name)
                        if (safeRel != null) {
                            val bytes = zis.readBytes()
                            total += bytes.size
                            if (total > MAX_WEB_ASSET_BYTES) {
                                throw IllegalArgumentException("Web assets ZIP exceeds the 80 MB offline limit.")
                            }
                            entries["assets/www/$safeRel"] = bytes
                        }
                    }
                    zis.closeEntry()
                }
            }
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: java.io.IOException) {
            throw IllegalArgumentException(
                "Could not read \"${bundle.displayName}\". Please select a valid HTML website .zip archive (not an APK or corrupted file)."
            )
        }
        if (entries.isEmpty()) {
            throw IllegalArgumentException("No usable files found in the selected web assets ZIP.")
        }
        return entries
    }

    internal fun normalizeSafeAssetPath(rawName: String): String? {
        val cleaned = rawName.replace('\\', '/').trimStart('/')
        if (cleaned.isBlank() || cleaned.startsWith("__MACOSX/")) return null
        val segments = cleaned.split('/').filter { it.isNotBlank() && it != "." }
        if (segments.isEmpty() || segments.any { it == ".." }) return null
        return segments.joinToString("/")
    }

    private fun zipDirectory(root: File, outZip: File) {
        val rootPath = root.canonicalPath + File.separator
        outZip.parentFile?.mkdirs()
        ZipOutputStream(FileOutputStream(outZip).buffered()).use { zos ->
            root.walkTopDown()
                .filter { it.isFile }
                .sortedBy { it.canonicalPath }
                .forEach { file ->
                    val rel = file.canonicalPath.removePrefix(rootPath).replace('\\', '/')
                    if (rel.isBlank() || rel.contains("..")) return@forEach
                    zos.putNextEntry(ZipEntry(rel))
                    file.inputStream().use { it.copyTo(zos, bufferSize = 32 * 1024) }
                    zos.closeEntry()
                }
        }
    }

    private fun resizeIconToBytes(
        source: Bitmap,
        targetW: Int,
        targetH: Int,
        useWebp: Boolean
    ): ByteArray {
        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val srcRatio = source.width.toFloat() / source.height.coerceAtLeast(1)
        val dstRatio = targetW.toFloat() / targetH.coerceAtLeast(1)
        val srcRect = if (srcRatio > dstRatio) {
            val cropW = (source.height * dstRatio).toInt()
            val left = ((source.width - cropW) / 2).coerceAtLeast(0)
            Rect(left, 0, left + cropW, source.height)
        } else {
            val cropH = (source.width / dstRatio).toInt()
            val top = ((source.height - cropH) / 2).coerceAtLeast(0)
            Rect(0, top, source.width, top + cropH)
        }
        canvas.drawBitmap(source, srcRect, Rect(0, 0, targetW, targetH), null)
        val baos = ByteArrayOutputStream()
        val format = if (useWebp) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSLESS
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
        } else {
            Bitmap.CompressFormat.PNG
        }
        out.compress(format, 95, baos)
        out.recycle()
        return baos.toByteArray()
    }

    private fun sanitizeFileBase(raw: String): String =
        raw.trim()
            .replace(Regex("""[^A-Za-z0-9._-]+"""), "_")
            .trim('_')
            .ifBlank { "offline_app" }
            .take(36)

    private suspend fun appendHistory(context: Context, record: OfflineBuildRecord) {
        val existing = loadHistory(context).filterNot { it.id == record.id || it.filePath == record.filePath }
        val updated = listOf(record) + existing
        saveHistoryList(getOutputDir(context), updated)
    }

    private fun saveHistoryList(dir: File, items: List<OfflineBuildRecord>) {
        runCatching {
            dir.mkdirs()
            File(dir, HISTORY_FILE).writeText(serializeHistoryJson(items), Charsets.UTF_8)
        }
    }

    internal fun serializeHistoryJson(items: List<OfflineBuildRecord>): String {
        val sb = StringBuilder("[\n")
        items.forEachIndexed { idx, r ->
            sb.append("  {")
            sb.append("\"id\":\"").append(escapeJson(r.id)).append("\",")
            sb.append("\"fileName\":\"").append(escapeJson(r.fileName)).append("\",")
            sb.append("\"filePath\":\"").append(escapeJson(r.filePath)).append("\",")
            sb.append("\"kind\":\"").append(r.kind.name).append("\",")
            sb.append("\"appName\":\"").append(escapeJson(r.appName)).append("\",")
            sb.append("\"packageName\":\"").append(escapeJson(r.packageName)).append("\",")
            sb.append("\"versionName\":\"").append(escapeJson(r.versionName)).append("\",")
            sb.append("\"versionCode\":").append(r.versionCode).append(",")
            sb.append("\"sizeBytes\":").append(r.sizeBytes).append(",")
            sb.append("\"createdAt\":").append(r.createdAt).append(",")
            sb.append("\"signingMode\":\"").append(escapeJson(r.signingMode)).append("\"")
            sb.append("}")
            if (idx < items.lastIndex) sb.append(",")
            sb.append("\n")
        }
        sb.append("]")
        return sb.toString()
    }

    internal fun parseHistoryJson(json: String): List<OfflineBuildRecord> {
        val objRegex = Regex("""\{([^{}]*)\}""")
        return objRegex.findAll(json).mapNotNull { match ->
            val body = match.groupValues[1]
            val id = extractJsonString(body, "id") ?: return@mapNotNull null
            val fileName = extractJsonString(body, "fileName") ?: return@mapNotNull null
            val filePath = extractJsonString(body, "filePath") ?: return@mapNotNull null
            val kindName = extractJsonString(body, "kind").orEmpty()
            val kind = runCatching { OfflineBuildKind.valueOf(kindName) }.getOrDefault(OfflineBuildKind.APK)
            OfflineBuildRecord(
                id = id,
                fileName = fileName,
                filePath = filePath,
                kind = kind,
                appName = extractJsonString(body, "appName").orEmpty(),
                packageName = extractJsonString(body, "packageName").orEmpty(),
                versionName = extractJsonString(body, "versionName").orEmpty(),
                versionCode = extractJsonLong(body, "versionCode")?.toInt() ?: 0,
                sizeBytes = extractJsonLong(body, "sizeBytes") ?: 0L,
                createdAt = extractJsonLong(body, "createdAt") ?: 0L,
                signingMode = extractJsonString(body, "signingMode").orEmpty()
            )
        }.toList()
    }

    private fun extractJsonString(body: String, key: String): String? {
        val regex = Regex(""""$key"\s*:\s*"((?:\\.|[^"\\])*)"""")
        val raw = regex.find(body)?.groupValues?.getOrNull(1) ?: return null
        return raw.replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\n", "\n")
            .replace("\\r", "\r")
    }

    private fun extractJsonLong(body: String, key: String): Long? {
        val regex = Regex(""""$key"\s*:\s*(-?\d+)""")
        return regex.find(body)?.groupValues?.getOrNull(1)?.toLongOrNull()
    }

    private fun escapeJson(value: String): String =
        value.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
}
