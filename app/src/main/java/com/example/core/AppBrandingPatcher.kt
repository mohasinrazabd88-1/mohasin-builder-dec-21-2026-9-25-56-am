package com.example.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Patches versionName/versionCode, app_name, and launcher icons directly inside an
 * extracted Android Gradle project directory before pushing to GitHub.
 */
object AppBrandingPatcher {

    private val DENSITIES = listOf(
        "mdpi" to 48,
        "hdpi" to 72,
        "xhdpi" to 96,
        "xxhdpi" to 144,
        "xxxhdpi" to 192
    )

    private val VERSION_CODE_REGEX = Regex("""(\bversionCode\b\s*=?\s*)(\d+)""")
    private val VERSION_NAME_REGEX = Regex("""(\bversionName\b\s*=?\s*)(["'])([^"']*)(["'])""")
    private val APP_NAME_REGEX = Regex("""(<string\s+name="app_name"[^>]*>)([\s\S]*?)(</string>)""")

    fun findAppBuildGradle(projectRoot: File): File? {
        return listOf("app/build.gradle.kts", "app/build.gradle")
            .map { File(projectRoot, it) }
            .firstOrNull { it.exists() && it.isFile }
    }

    /**
     * Reads versionName and versionCode from app/build.gradle(.kts), if present.
     */
    fun detectVersion(projectRoot: File): Pair<String, Int>? {
        val gradleFile = findAppBuildGradle(projectRoot) ?: return null
        val content = runCatching { gradleFile.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        return parseVersionFromGradle(content)
    }

    fun parseVersionFromGradle(content: String): Pair<String, Int>? {
        val code = VERSION_CODE_REGEX.find(content)?.groupValues?.getOrNull(2)?.toIntOrNull()
        val name = VERSION_NAME_REGEX.find(content)?.groupValues?.getOrNull(3)?.trim()
        if (code == null && name.isNullOrBlank()) return null
        return (name?.ifBlank { "1.0.0" } ?: "1.0.0") to (code ?: 1)
    }

    /**
     * Updates versionCode and versionName inside app/build.gradle(.kts).
     */
    fun patchVersion(projectRoot: File, versionName: String, versionCode: Int): Boolean {
        val gradleFile = findAppBuildGradle(projectRoot) ?: return false
        val original = gradleFile.readText(Charsets.UTF_8)
        val patched = applyVersionPatch(original, versionName, versionCode)
        if (patched != original) {
            gradleFile.writeText(patched, Charsets.UTF_8)
            return true
        }
        return false
    }

    fun applyVersionPatch(content: String, versionName: String, versionCode: Int): String {
        val safeCode = versionCode.coerceAtLeast(1)
        val safeName = versionName.trim().replace("\"", "").replace("'", "").ifBlank { "1.0.0" }
        var updated = replaceFirstMatch(VERSION_CODE_REGEX, content) { match ->
            "${match.groupValues[1]}$safeCode"
        }
        updated = replaceFirstMatch(VERSION_NAME_REGEX, updated) { match ->
            val openQuote = match.groupValues[2]
            val closeQuote = match.groupValues[4]
            "${match.groupValues[1]}$openQuote$safeName$closeQuote"
        }
        return updated
    }

    fun parseAppNameFromXml(xmlContent: String): String? {
        val raw = APP_NAME_REGEX.find(xmlContent)?.groupValues?.getOrNull(2)?.trim() ?: return null
        if (raw.isBlank()) return null
        return raw.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("\\'", "'")
    }

    fun applyAppNamePatch(xmlContent: String, appName: String): String {
        val cleanName = appName.trim()
        if (cleanName.isBlank() || !APP_NAME_REGEX.containsMatchIn(xmlContent)) return xmlContent
        val escaped = escapeXml(cleanName)
        return replaceFirstMatch(APP_NAME_REGEX, xmlContent) { match ->
            "${match.groupValues[1]}$escaped${match.groupValues[3]}"
        }
    }

    /**
     * Updates <string name="app_name"> inside app/src/main/res/values/strings.xml if present.
     */
    fun patchAppName(projectRoot: File, appName: String): Boolean {
        val cleanName = appName.trim()
        if (cleanName.isBlank()) return false
        val stringsFile = File(projectRoot, "app/src/main/res/values/strings.xml")
        if (!stringsFile.exists() || !stringsFile.isFile) return false
        val original = stringsFile.readText(Charsets.UTF_8)
        val updated = applyAppNamePatch(original, cleanName)
        if (updated != original) {
            stringsFile.writeText(updated, Charsets.UTF_8)
            return true
        }
        return false
    }

    private fun replaceFirstMatch(
        regex: Regex,
        input: String,
        transform: (MatchResult) -> String
    ): String {
        val match = regex.find(input) ?: return input
        return input.replaceRange(match.range, transform(match))
    }

    /**
     * Safely decodes a user-selected image Uri into a memory-friendly Bitmap.
     */
    fun loadLogoBitmap(context: Context, uri: Uri, maxDim: Int = 1024): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > maxDim) {
                sampleSize *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
        }.getOrNull()
    }

    /**
     * Generates PNG launcher icons for all Android densities plus an adaptive icon foreground
     * and replaces conflicting legacy .webp/.jpg ic_launcher assets.
     */
    fun applyCustomLogo(projectRoot: File, logoBitmap: Bitmap) {
        val resDir = File(projectRoot, "app/src/main/res")
        resDir.mkdirs()

        // Generate legacy & round mipmap PNGs across all densities
        for ((density, px) in DENSITIES) {
            val mipmapDir = File(resDir, "mipmap-$density")
            mipmapDir.mkdirs()
            // Remove conflicting default launcher icon files with different extensions
            listOf("ic_launcher.webp", "ic_launcher.jpg", "ic_launcher.jpeg", "ic_launcher_round.webp", "ic_launcher_round.jpg", "ic_launcher_round.jpeg")
                .forEach { oldName ->
                    val oldFile = File(mipmapDir, oldName)
                    if (oldFile.exists()) oldFile.delete()
                }

            val square = renderSquareIcon(logoBitmap, px, cornerRadiusRatio = 0.22f)
            savePng(square, File(mipmapDir, "ic_launcher.png"))
            square.recycle()

            val round = renderCircleIcon(logoBitmap, px)
            savePng(round, File(mipmapDir, "ic_launcher_round.png"))
            round.recycle()
        }

        // Generate adaptive icon foreground (432x432 with safe-zone inset so OEM masks don't clip)
        val drawableDir = File(resDir, "drawable")
        drawableDir.mkdirs()
        val oldFgXml = File(drawableDir, "ic_launcher_foreground.xml")
        if (oldFgXml.exists()) oldFgXml.delete()
        val adaptiveFg = renderAdaptiveForeground(logoBitmap, sizePx = 432)
        savePng(adaptiveFg, File(drawableDir, "ic_launcher_foreground_img.png"))
        adaptiveFg.recycle()

        // Ensure adaptive icon background XML exists cleanly
        val bgColorXml = File(drawableDir, "ic_launcher_background.xml")
        bgColorXml.writeText(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <vector xmlns:android="http://schemas.android.com/apk/res/android"
                android:width="108dp"
                android:height="108dp"
                android:viewportWidth="108"
                android:viewportHeight="108">
                <path
                    android:fillColor="#FFFFFF"
                    android:pathData="M0,0h108v108h-108z" />
            </vector>
            """.trimIndent() + "\n",
            Charsets.UTF_8
        )

        val anyDpiDir = File(resDir, "mipmap-anydpi-v26")
        anyDpiDir.mkdirs()
        val adaptiveXml = """
            <?xml version="1.0" encoding="utf-8"?>
            <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                <background android:drawable="@drawable/ic_launcher_background" />
                <foreground android:drawable="@drawable/ic_launcher_foreground_img" />
            </adaptive-icon>
        """.trimIndent() + "\n"
        File(anyDpiDir, "ic_launcher.xml").writeText(adaptiveXml, Charsets.UTF_8)
        File(anyDpiDir, "ic_launcher_round.xml").writeText(adaptiveXml, Charsets.UTF_8)
    }

    /**
     * Re-scans the project root directory to refresh the list of files to push after patching.
     */
    fun rebuildFileList(projectRoot: File): List<ExtractedProjectFile> {
        val rootCanonical = projectRoot.canonicalPath + File.separator
        val result = mutableListOf<ExtractedProjectFile>()
        projectRoot.walkTopDown().forEach { file ->
            if (file.isFile) {
                val rel = file.canonicalPath.removePrefix(rootCanonical).replace('\\', '/')
                if (rel.isNotBlank() && !shouldSkip(rel)) {
                    result.add(
                        ExtractedProjectFile(
                            relativePath = rel,
                            file = file,
                            sizeBytes = file.length()
                        )
                    )
                }
            }
        }
        return result.sortedBy { it.relativePath }
    }

    private fun shouldSkip(path: String): Boolean {
        val ignoredSegments = setOf(".git", ".gradle", ".idea", "__MACOSX", "build")
        val ignoredFiles = setOf("local.properties", ".DS_Store", "Thumbs.db")
        val segments = path.split('/').filter { it.isNotBlank() }
        if (segments.isEmpty()) return true
        if (segments.last() in ignoredFiles) return true
        if (segments.any { it in ignoredSegments }) return true
        if (segments.size >= 2 &&
            segments[0].equals(".github", ignoreCase = true) &&
            segments[1].equals("workflows", ignoreCase = true)
        ) {
            return true
        }
        return false
    }

    private fun renderSquareIcon(src: Bitmap, sizePx: Int, cornerRadiusRatio: Float): Bitmap {
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        val radius = sizePx * cornerRadiusRatio
        paint.color = Color.WHITE
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val cropped = centerCropSquare(src, sizePx)
        canvas.drawBitmap(cropped, 0f, 0f, paint)
        if (cropped !== src) cropped.recycle()
        return output
    }

    private fun renderCircleIcon(src: Bitmap, sizePx: Int): Bitmap {
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val half = sizePx / 2f
        paint.color = Color.WHITE
        canvas.drawCircle(half, half, half, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val cropped = centerCropSquare(src, sizePx)
        canvas.drawBitmap(cropped, 0f, 0f, paint)
        if (cropped !== src) cropped.recycle()
        return output
    }

    private fun renderAdaptiveForeground(src: Bitmap, sizePx: Int): Bitmap {
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val innerSize = (sizePx * 0.68f).roundToInt()
        val offset = (sizePx - innerSize) / 2f
        val cropped = centerCropSquare(src, innerSize)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(cropped, offset, offset, paint)
        if (cropped !== src) cropped.recycle()
        return output
    }

    private fun centerCropSquare(src: Bitmap, targetSize: Int): Bitmap {
        val side = min(src.width, src.height)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        val square = Bitmap.createBitmap(src, x, y, side, side)
        val scaled = Bitmap.createScaledBitmap(square, targetSize, targetSize, true)
        if (square !== src && square !== scaled) square.recycle()
        return scaled
    }

    private fun savePng(bitmap: Bitmap, dest: File) {
        dest.parentFile?.mkdirs()
        FileOutputStream(dest).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
    }

    internal fun escapeXml(input: String): String =
        input.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "\\'")
}
