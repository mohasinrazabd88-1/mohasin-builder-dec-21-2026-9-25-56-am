package com.example.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

data class ZipValidationResult(
    val extractedDir: File,
    val rootPrefixStripped: String,
    val files: List<ExtractedProjectFile>,
    val totalBytes: Long,
    val hasSettingsGradle: Boolean,
    val hasAppBuildGradle: Boolean,
    val hasGradleWrapper: Boolean,
    val detectedProjectName: String,
    val isValid: Boolean,
    val errorMessage: String? = null
)

data class ExtractedProjectFile(
    val relativePath: String,
    val file: File,
    val sizeBytes: Long
)

object ZipProjectManager {

    private const val MAX_ENTRIES = 8000
    private const val MAX_TOTAL_BYTES = 250L * 1024L * 1024L // 250 MB safety cap

    private val IGNORED_SEGMENTS = setOf(
        ".git",
        ".gradle",
        ".idea",
        "__MACOSX",
        "build"
    )

    private val IGNORED_FILENAMES = setOf(
        "local.properties",
        ".DS_Store",
        "Thumbs.db"
    )

    suspend fun extractAndValidate(
        context: Context,
        zipUri: Uri,
        zipDisplayName: String
    ): ZipValidationResult = withContext(Dispatchers.IO) {
        val cacheRoot = File(context.cacheDir, "extracted_projects")
        cacheRoot.mkdirs()
        // Only prune stale extractions so an active upload is never wiped mid-push
        val cutoff = System.currentTimeMillis() - 2L * 60L * 60L * 1000L
        cacheRoot.listFiles()?.forEach { old ->
            if (old.lastModified() < cutoff) {
                old.deleteRecursively()
            }
        }
        val tempDir = File(cacheRoot, "raw_${System.currentTimeMillis()}")
        tempDir.mkdirs()

        val canonicalBase = tempDir.canonicalPath + File.separator
        var entryCount = 0
        var totalBytes = 0L

        val input = context.contentResolver.openInputStream(zipUri)
            ?: return@withContext ZipValidationResult(
                extractedDir = tempDir,
                rootPrefixStripped = "",
                files = emptyList(),
                totalBytes = 0L,
                hasSettingsGradle = false,
                hasAppBuildGradle = false,
                hasGradleWrapper = false,
                detectedProjectName = zipDisplayName.removeSuffix(".zip"),
                isValid = false,
                errorMessage = "Unable to open ZIP file. Please select it again."
            )

        try {
            input.use { rawStream ->
                ZipInputStream(rawStream.buffered()).use { zis ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        entryCount++
                        if (entryCount > MAX_ENTRIES) {
                            return@withContext ZipValidationResult(
                                extractedDir = tempDir,
                                rootPrefixStripped = "",
                                files = emptyList(),
                                totalBytes = totalBytes,
                                hasSettingsGradle = false,
                                hasAppBuildGradle = false,
                                hasGradleWrapper = false,
                                detectedProjectName = zipDisplayName.removeSuffix(".zip"),
                                isValid = false,
                                errorMessage = "ZIP contains too many files (max $MAX_ENTRIES)."
                            )
                        }

                        val normalized = entry.name.replace('\\', '/').trimStart('/')
                        if (normalized.isBlank() || shouldSkipEntry(normalized)) {
                            zis.closeEntry()
                            continue
                        }

                        val targetFile = File(tempDir, normalized)
                        val canonicalTarget = targetFile.canonicalPath
                        // Strict Zip Slip protection
                        if (!canonicalTarget.startsWith(canonicalBase)) {
                            zis.closeEntry()
                            continue
                        }

                        if (entry.isDirectory) {
                            targetFile.mkdirs()
                        } else {
                            targetFile.parentFile?.mkdirs()
                            FileOutputStream(targetFile).use { fos ->
                                while (true) {
                                    val read = zis.read(buffer)
                                    if (read <= 0) break
                                    totalBytes += read
                                    if (totalBytes > MAX_TOTAL_BYTES) {
                                        return@withContext ZipValidationResult(
                                            extractedDir = tempDir,
                                            rootPrefixStripped = "",
                                            files = emptyList(),
                                            totalBytes = totalBytes,
                                            hasSettingsGradle = false,
                                            hasAppBuildGradle = false,
                                            hasGradleWrapper = false,
                                            detectedProjectName = zipDisplayName.removeSuffix(".zip"),
                                            isValid = false,
                                            errorMessage = "Extracted ZIP exceeds the 250 MB safety limit."
                                        )
                                    }
                                    fos.write(buffer, 0, read)
                                }
                            }
                        }
                        zis.closeEntry()
                    }
                }
            }
        } catch (e: Exception) {
            return@withContext ZipValidationResult(
                extractedDir = tempDir,
                rootPrefixStripped = "",
                files = emptyList(),
                totalBytes = totalBytes,
                hasSettingsGradle = false,
                hasAppBuildGradle = false,
                hasGradleWrapper = false,
                detectedProjectName = zipDisplayName.removeSuffix(".zip"),
                isValid = false,
                errorMessage = "Failed to extract ZIP: ${e.message ?: "Unknown error"}"
            )
        }

        // Automatically detect and strip a single wrapping root folder (e.g., MyApp-main/)
        val rootPrefix = detectSingleWrapperFolder(tempDir)
        val projectRoot = if (rootPrefix.isNotEmpty()) File(tempDir, rootPrefix) else tempDir

        val projectFiles = mutableListOf<ExtractedProjectFile>()
        val rootCanonical = projectRoot.canonicalPath + File.separator
        projectRoot.walkTopDown().forEach { f ->
            if (f.isFile) {
                val rel = f.canonicalPath.removePrefix(rootCanonical).replace('\\', '/')
                if (rel.isNotBlank() && !shouldSkipEntry(rel)) {
                    projectFiles.add(
                        ExtractedProjectFile(
                            relativePath = rel,
                            file = f,
                            sizeBytes = f.length()
                        )
                    )
                }
            }
        }

        val pathsLower = projectFiles.map { it.relativePath.lowercase() }.toSet()
        val hasSettings = "settings.gradle" in pathsLower || "settings.gradle.kts" in pathsLower
        val hasAppBuild = "app/build.gradle" in pathsLower || "app/build.gradle.kts" in pathsLower
        val hasWrapper = "gradlew" in pathsLower &&
            "gradle/wrapper/gradle-wrapper.properties" in pathsLower

        val detectedName = detectProjectName(projectRoot, zipDisplayName, rootPrefix)
        val totalCleanBytes = projectFiles.sumOf { it.sizeBytes }

        val valid = hasSettings && hasAppBuild && projectFiles.isNotEmpty()
        val errorMsg = when {
            projectFiles.isEmpty() -> "No project files found inside the ZIP."
            !hasSettings -> "Missing settings.gradle or settings.gradle.kts."
            !hasAppBuild -> "Missing app/build.gradle or app/build.gradle.kts."
            else -> null
        }

        ZipValidationResult(
            extractedDir = projectRoot,
            rootPrefixStripped = rootPrefix,
            files = projectFiles.sortedBy { it.relativePath },
            totalBytes = totalCleanBytes,
            hasSettingsGradle = hasSettings,
            hasAppBuildGradle = hasAppBuild,
            hasGradleWrapper = hasWrapper,
            detectedProjectName = detectedName,
            isValid = valid,
            errorMessage = errorMsg
        )
    }

    private fun shouldSkipEntry(path: String): Boolean {
        val segments = path.split('/').filter { it.isNotBlank() }
        if (segments.isEmpty()) return true
        val fileName = segments.last()
        if (fileName in IGNORED_FILENAMES) return true
        if (segments.any { it in IGNORED_SEGMENTS }) return true
        // Skip pre-existing workflow YAMLs inside uploaded ZIPs so tokens without workflow
        // scope don't fail the main file push and duplicate CI runs aren't triggered.
        if (segments.size >= 2 &&
            segments[0].equals(".github", ignoreCase = true) &&
            segments[1].equals("workflows", ignoreCase = true)
        ) {
            return true
        }
        return false
    }

    private fun detectSingleWrapperFolder(dir: File): String {
        val children = dir.listFiles()?.filter { it.name != "__MACOSX" }.orEmpty()
        if (children.size == 1 && children[0].isDirectory) {
            return children[0].name
        }
        return ""
    }

    private fun detectProjectName(
        projectRoot: File,
        zipDisplayName: String,
        wrapperName: String
    ): String {
        val settingsFile = listOf("settings.gradle.kts", "settings.gradle")
            .map { File(projectRoot, it) }
            .firstOrNull { it.exists() }
        if (settingsFile != null) {
            val content = runCatching { settingsFile.readText() }.getOrNull().orEmpty()
            val match = Regex("""rootProject\.name\s*=\s*["']([^"']+)["']""").find(content)
            val found = match?.groupValues?.getOrNull(1)?.trim()
            if (!found.isNullOrBlank()) return found
        }
        if (wrapperName.isNotBlank()) return wrapperName
        return zipDisplayName.removeSuffix(".zip").ifBlank { "android-project" }
    }
}
