package com.example.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.data.local.SecurePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile

data class LoadedApkInfo(
    val sourceFile: File,
    val displayName: String,
    val fileSizeBytes: Long,
    val entryCount: Int,
    val manifestInfo: ApkManifestInfo,
    val rasterIconPaths: List<String>,
    val iconPreview: Bitmap?
)

/**
 * Handles zero-permission SAF import, binary manifest inspection, optional launcher icon
 * replacement, repacking, zipalign, v1+v2 signing, and SAF export for local .apk files.
 */
object DirectApkEditorService {

    private const val WORK_DIR = "edited_apks"
    private const val SOURCE_APK_NAME = "source_work.apk"
    private const val SIGNER_DIR = "apk_signer"
    private const val SIGNER_FILE = "editor_key.p12"

    private val LAUNCHER_ICON_REGEX = Regex(
        """^res/[^/]*mipmap[^/]*/ic_launcher(?:_round|_foreground)?\.(png|webp)$""",
        RegexOption.IGNORE_CASE
    )

    suspend fun importApk(context: Context, uri: Uri): LoadedApkInfo = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, WORK_DIR).apply { mkdirs() }
        val target = File(dir, SOURCE_APK_NAME)
        val displayName = resolveDisplayName(context, uri) ?: "app.apk"

        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Could not open the selected APK file.")
        input.use { src ->
            target.outputStream().use { dst ->
                src.copyTo(dst, bufferSize = 64 * 1024)
            }
        }
        require(target.exists() && target.length() > 100L) {
            "Selected file is empty or unreadable."
        }
        inspectWorkingApk(target, displayName)
    }

    suspend fun importApkFromFile(context: Context, sourceFile: File, displayName: String = sourceFile.name): LoadedApkInfo =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, WORK_DIR).apply { mkdirs() }
            val target = File(dir, SOURCE_APK_NAME)
            sourceFile.copyTo(target, overwrite = true)
            require(target.exists() && target.length() > 100L) {
                "Selected APK file is empty or unreadable."
            }
            inspectWorkingApk(target, displayName)
        }

    private fun inspectWorkingApk(target: File, displayName: String): LoadedApkInfo {
        ZipFile(target).use { zip ->
            val manifestEntry = zip.getEntry("AndroidManifest.xml")
                ?: throw IllegalArgumentException("No AndroidManifest.xml found. Please select a valid APK file.")
            val manifestBytes = zip.getInputStream(manifestEntry).use { it.readBytes() }
            val info = AxmlEditor.inspect(manifestBytes)

            var entryCount = 0
            val iconPaths = mutableListOf<String>()
            val entriesEnum = zip.entries()
            while (entriesEnum.hasMoreElements()) {
                val ze = entriesEnum.nextElement()
                if (!ze.isDirectory) {
                    entryCount++
                    if (LAUNCHER_ICON_REGEX.matches(ze.name) && !ze.name.endsWith(".9.png", ignoreCase = true)) {
                        iconPaths.add(ze.name)
                    }
                }
            }

            // Try to decode the largest raster launcher icon for preview.
            var preview: Bitmap? = null
            val sortedIcons = iconPaths.sortedByDescending { path ->
                when {
                    "xxxhdpi" in path -> 5
                    "xxhdpi" in path -> 4
                    "xhdpi" in path -> 3
                    "hdpi" in path -> 2
                    "mdpi" in path -> 1
                    else -> 0
                }
            }
            for (path in sortedIcons) {
                val ze = zip.getEntry(path) ?: continue
                val decoded = runCatching {
                    zip.getInputStream(ze).use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
                if (decoded != null) {
                    preview = decoded
                    break
                }
            }

            return LoadedApkInfo(
                sourceFile = target,
                displayName = displayName,
                fileSizeBytes = target.length(),
                entryCount = entryCount,
                manifestInfo = info,
                rasterIconPaths = iconPaths,
                iconPreview = preview
            )
        }
    }

    suspend fun patchAndSignApk(
        context: Context,
        securePreferences: SecurePreferences,
        loaded: LoadedApkInfo,
        patch: ApkManifestPatch,
        replacementIcon: Bitmap?,
        onProgress: (String, Float) -> Unit
    ): File = withContext(Dispatchers.IO) {
        onProgress("Patching AndroidManifest.xml…", 0.08f)

        val replacements = mutableMapOf<String, ByteArray>()
        ZipFile(loaded.sourceFile).use { zip ->
            val manifestEntry = zip.getEntry("AndroidManifest.xml")
                ?: throw IllegalStateException("AndroidManifest.xml missing from working APK.")
            val originalManifest = zip.getInputStream(manifestEntry).use { it.readBytes() }
            val patchedManifest = AxmlEditor.patch(originalManifest, patch)
            replacements["AndroidManifest.xml"] = patchedManifest

            if (replacementIcon != null && loaded.rasterIconPaths.isNotEmpty()) {
                onProgress("Updating launcher icons…", 0.16f)
                for (iconPath in loaded.rasterIconPaths) {
                    val ze = zip.getEntry(iconPath) ?: continue
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    zip.getInputStream(ze).use { BitmapFactory.decodeStream(it, null, opts) }
                    val targetW = opts.outWidth.takeIf { it > 0 } ?: 192
                    val targetH = opts.outHeight.takeIf { it > 0 } ?: 192
                    val isWebp = iconPath.endsWith(".webp", ignoreCase = true)
                    replacements[iconPath] = resizeCenterCropToBytes(replacementIcon, targetW, targetH, isWebp)
                }
            }
        }

        onProgress("Loading local signing key…", 0.22f)
        val signerDir = File(context.filesDir, SIGNER_DIR)
        val keystoreFile = File(signerDir, SIGNER_FILE)
        val password = securePreferences.getOrCreateApkSignerPassword()
        val identity = ApkSigner.loadOrCreatePersistentIdentity(keystoreFile, password)

        val safeBase = (patch.appLabel ?: loaded.displayName.substringBeforeLast('.'))
            .replace(Regex("""[^A-Za-z0-9._-]+"""), "_")
            .trim('_')
            .ifBlank { "edited_app" }
            .take(40)
        val outputFile = File(File(context.cacheDir, WORK_DIR).apply { mkdirs() }, "${safeBase}_edited.apk")

        onProgress("Repacking & zipaligning APK…", 0.28f)
        ApkSigner.writeSignedApkFromSource(
            sourceApk = loaded.sourceFile,
            outputFile = outputFile,
            replacements = replacements,
            identity = identity,
            onProgress = { done, total ->
                if (total > 0) {
                    val frac = 0.28f + 0.65f * (done.toFloat() / total.toFloat())
                    onProgress("Signing APK ($done / $total files)…", frac)
                }
            }
        )

        onProgress("Finalizing v1 + v2 signatures…", 1f)
        outputFile
    }

    suspend fun copyFileToUri(context: Context, source: File, destUri: Uri): Unit = withContext(Dispatchers.IO) {
        val output = context.contentResolver.openOutputStream(destUri)
            ?: throw IllegalStateException("Could not open destination file for writing.")
        output.use { dst ->
            source.inputStream().use { src ->
                src.copyTo(dst, bufferSize = 64 * 1024)
            }
        }
    }

    suspend fun decodeBitmap(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sample = 1
            while (maxDim / sample > 1024) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        }.getOrNull()
    }

    private fun resizeCenterCropToBytes(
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

    private fun resolveDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }
}
