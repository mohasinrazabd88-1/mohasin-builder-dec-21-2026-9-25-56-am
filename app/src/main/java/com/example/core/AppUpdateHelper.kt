package com.example.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.data.remote.GitHubReleaseAsset
import java.io.File
import java.net.URI

data class CustomUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val notes: String,
    val apkUrl: String
)

object AppUpdateHelper {

    private val VERSION_NUMBER_REGEX = Regex("""\d+""")
    private val JSON_VERSION_CODE_INT = Regex(""""versionCode"\s*:\s*(\d+)""")
    private val JSON_VERSION_CODE_STR = Regex(""""versionCode"\s*:\s*"(\d+)"""")

    /**
     * Validates that a URL uses http or https and includes a non-empty host.
     */
    fun isValidHttpUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isBlank()) return false
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase()
            (scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Pure-Kotlin parser for website auto-update JSON:
     * { "versionCode": 2, "versionName": "1.0.2", "notes": "...", "apkUrl": "https://..." }
     * Safe for plain JVM unit tests without org.json Android stubs.
     */
    fun parseCustomUpdateJson(json: String): CustomUpdateInfo? {
        val trimmed = json.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return null

        val versionCode = JSON_VERSION_CODE_INT.find(trimmed)?.groupValues?.get(1)?.toIntOrNull()
            ?: JSON_VERSION_CODE_STR.find(trimmed)?.groupValues?.get(1)?.toIntOrNull()
            ?: return null
        if (versionCode <= 0) return null

        val apkUrl = extractJsonString(trimmed, "apkUrl")?.trim().orEmpty()
        if (!isValidHttpUrl(apkUrl)) return null

        val versionName = extractJsonString(trimmed, "versionName")?.trim().orEmpty()
            .ifBlank { versionCode.toString() }
        val notes = extractJsonString(trimmed, "notes")?.trim().orEmpty()

        return CustomUpdateInfo(
            versionCode = versionCode,
            versionName = versionName,
            notes = notes,
            apkUrl = apkUrl
        )
    }

    fun isNewerCustomUpdate(remote: CustomUpdateInfo, currentVersionCode: Int): Boolean {
        return remote.versionCode > currentVersionCode
    }

    private fun extractJsonString(json: String, key: String): String? {
        val pattern = Regex(""""${Regex.escape(key)}"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        val raw = pattern.find(json)?.groupValues?.get(1) ?: return null
        return unescapeJsonString(raw)
    }

    private fun unescapeJsonString(raw: String): String {
        val sb = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                when (val next = raw[i + 1]) {
                    '\\' -> sb.append('\\')
                    '"' -> sb.append('"')
                    '/' -> sb.append('/')
                    'b' -> sb.append('\b')
                    'f' -> sb.append('\u000C')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        if (i + 5 < raw.length) {
                            val hex = raw.substring(i + 2, i + 6)
                            val codePoint = hex.toIntOrNull(16)
                            if (codePoint != null) {
                                sb.append(codePoint.toChar())
                                i += 6
                                continue
                            }
                        }
                        sb.append("\\u")
                    }
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(c)
                i += 1
            }
        }
        return sb.toString()
    }

    /**
     * Parses either "owner/repo" or a full GitHub URL like "https://github.com/owner/repo"
     * into (owner, repo).
     */
    fun parseRepoSlug(raw: String): Pair<String, String>? {
        val cleaned = raw.trim()
            .removePrefix("https://github.com/")
            .removePrefix("http://github.com/")
            .removePrefix("github.com/")
            .trim('/')
            .removeSuffix(".git")
        val parts = cleaned.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val owner = parts[0].trim()
        val repo = parts[1].trim()
        val validPart = Regex("""^[A-Za-z0-9._-]+$""")
        if (!owner.matches(validPart) || !repo.matches(validPart)) return null
        return owner to repo
    }

    /**
     * Compares numeric version parts from a GitHub Release tag (e.g. "v1.2.0", "release-2.1")
     * against the installed app version name (e.g. "1.0", "1.1.3").
     */
    fun isNewerVersion(remoteTag: String, currentVersionName: String): Boolean {
        val remoteParts = extractVersionParts(remoteTag)
        val currentParts = extractVersionParts(currentVersionName)
        if (remoteParts.isEmpty() || currentParts.isEmpty()) return false
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    fun formatCleanVersion(tag: String): String {
        val trimmed = tag.trim()
        if (trimmed.isBlank()) return ""
        return if (trimmed.startsWith("v", ignoreCase = true) && trimmed.length > 1 && trimmed[1].isDigit()) {
            "v${trimmed.substring(1)}"
        } else {
            trimmed
        }
    }

    private val VERSION_SEGMENT_REGEX = Regex("""(\d+(?:\.\d+)*)""")

    internal fun extractVersionParts(version: String): List<Int> {
        val match = VERSION_SEGMENT_REGEX.find(version.trim()) ?: return emptyList()
        return match.value.split('.')
            .mapNotNull { it.toIntOrNull() }
    }

    /**
     * Picks the best APK asset from a GitHub Release: prefers a release APK over a debug APK.
     */
    fun selectBestApkAsset(assets: List<GitHubReleaseAsset>): GitHubReleaseAsset? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null
        return apks.firstOrNull { it.name.contains("release", ignoreCase = true) }
            ?: apks.firstOrNull { !it.name.contains("debug", ignoreCase = true) }
            ?: apks.first()
    }

    fun getUpdateApkFile(context: Context, tagName: String): File {
        val safeTag = tagName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "latest" }
        val dir = File(context.cacheDir, "updates")
        dir.mkdirs()
        return File(dir, "mohasin_builder_$safeTag.apk")
    }

    fun cleanupOldUpdates(context: Context, keepFileName: String? = null) {
        val dir = File(context.cacheDir, "updates")
        if (!dir.exists()) return
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name != keepFileName) {
                file.delete()
            }
        }
    }

    fun canRequestPackageInstalls(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openInBrowser(context: Context, url: String) {
        if (url.isBlank()) return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
