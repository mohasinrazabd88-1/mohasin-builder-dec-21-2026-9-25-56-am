package com.example.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class StorageSummary(
    val totalCacheBytes: Long = 0L,
    val extractedCacheBytes: Long = 0L,
    val updatesCacheBytes: Long = 0L,
    val workCacheBytes: Long = 0L,
    val savedProjectsBytes: Long = 0L,
    val offlineBuildsBytes: Long = 0L,
    val offlineBuildsCount: Int = 0,
    val backupsBytes: Long = 0L,
    val savedProjectCount: Int = 0
)

/**
 * Manages durable local storage for built projects (`filesDir`) separately from disposable
 * app caches (`cacheDir`) so clearing cache never deletes saved projects or backups.
 */
object AppStorageManager {

    private const val SAVED_PROJECTS_DIR = "saved_projects"
    private const val SAVED_BUILDS_DIR = "saved_builds"
    private const val OFFLINE_BUILDS_DIR = "offline_builds"
    private const val MAX_SNAPSHOT_BYTES = 80L * 1024L * 1024L

    fun getSavedProjectsDir(context: Context): File =
        File(context.filesDir, SAVED_PROJECTS_DIR).apply { mkdirs() }

    fun getSavedBuildsDir(context: Context): File =
        File(context.filesDir, SAVED_BUILDS_DIR).apply { mkdirs() }

    fun getOfflineBuildsDir(context: Context): File =
        File(context.filesDir, OFFLINE_BUILDS_DIR).apply { mkdirs() }

    fun getProjectSnapshotDir(context: Context, projectId: Long): File =
        File(getSavedProjectsDir(context), "project_$projectId")

    fun hasSavedProjectSnapshot(context: Context, projectId: Long): Boolean {
        val dir = File(context.filesDir, "$SAVED_PROJECTS_DIR/project_$projectId")
        return dir.exists() && dir.isDirectory && (dir.listFiles()?.isNotEmpty() == true)
    }

    /**
     * Copies extracted project files into durable internal storage (`filesDir/saved_projects`)
     * so built projects remain safely saved even after app restarts or cache clearing.
     */
    suspend fun saveProjectSnapshot(
        context: Context,
        projectId: Long,
        sourceDir: File
    ): Boolean = withContext(Dispatchers.IO) {
        if (projectId <= 0L || !sourceDir.exists() || !sourceDir.isDirectory) return@withContext false
        val totalSize = computeDirSize(sourceDir)
        if (totalSize <= 0L || totalSize > MAX_SNAPSHOT_BYTES) return@withContext false

        val destDir = getProjectSnapshotDir(context, projectId)
        val tempDir = File(getSavedProjectsDir(context), "project_${projectId}_tmp")
        return@withContext runCatching {
            if (tempDir.exists()) tempDir.deleteRecursively()
            tempDir.mkdirs()
            sourceDir.copyRecursively(tempDir, overwrite = true)
            if (destDir.exists()) destDir.deleteRecursively()
            if (!tempDir.renameTo(destDir)) {
                tempDir.copyRecursively(destDir, overwrite = true)
                tempDir.deleteRecursively()
            }
            true
        }.getOrElse {
            if (tempDir.exists()) tempDir.deleteRecursively()
            false
        }
    }

    fun deleteSavedProject(context: Context, projectId: Long) {
        runCatching {
            val snapshotDir = File(context.filesDir, "$SAVED_PROJECTS_DIR/project_$projectId")
            if (snapshotDir.exists()) snapshotDir.deleteRecursively()
            val buildsDir = File(context.filesDir, "$SAVED_BUILDS_DIR/project_$projectId")
            if (buildsDir.exists()) buildsDir.deleteRecursively()
        }
    }

    suspend fun computeStorageSummary(context: Context): StorageSummary = withContext(Dispatchers.IO) {
        val cacheDir = context.cacheDir
        val extractedBytes = computeDirSize(File(cacheDir, "extracted_projects"))
        val updatesBytes = computeDirSize(File(cacheDir, "updates"))
        val totalCache = computeDirSize(cacheDir)
        val otherCache = (totalCache - extractedBytes - updatesBytes).coerceAtLeast(0L)

        val savedProjectsDir = getSavedProjectsDir(context)
        val savedBuildsDir = getSavedBuildsDir(context)
        val savedProjectDirs = savedProjectsDir.listFiles()?.filter { it.isDirectory }.orEmpty()
        val savedProjectsBytes = computeDirSize(savedProjectsDir) + computeDirSize(savedBuildsDir)
        val offlineDir = getOfflineBuildsDir(context)
        val offlineCount = offlineDir.listFiles()?.count {
            it.isFile && (it.extension.equals("apk", true) || it.extension.equals("zip", true))
        } ?: 0
        val offlineBytes = computeDirSize(offlineDir)
        val backupsBytes = computeDirSize(AppBackupManager.getBackupsDir(context))

        StorageSummary(
            totalCacheBytes = totalCache,
            extractedCacheBytes = extractedBytes,
            updatesCacheBytes = updatesBytes,
            workCacheBytes = otherCache,
            savedProjectsBytes = savedProjectsBytes,
            offlineBuildsBytes = offlineBytes,
            offlineBuildsCount = offlineCount,
            backupsBytes = backupsBytes,
            savedProjectCount = savedProjectDirs.size
        )
    }

    /**
     * Safely clears disposable app cache (`cacheDir`) without touching saved projects or backups.
     * Skips `extracted_projects` while a background build upload is actively running.
     */
    suspend fun clearAppCache(
        context: Context,
        skipActiveExtractions: Boolean
    ): Long = withContext(Dispatchers.IO) {
        val cacheDir = context.cacheDir
        if (!cacheDir.exists()) return@withContext 0L
        var freed = 0L
        cacheDir.listFiles()?.forEach { child ->
            if (skipActiveExtractions && child.name == "extracted_projects") {
                return@forEach
            }
            val size = computeDirSize(child)
            val deleted = if (child.isDirectory) child.deleteRecursively() else child.delete()
            if (deleted) {
                freed += size
            }
        }
        freed
    }

    internal fun computeDirSize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        var total = 0L
        file.listFiles()?.forEach { child ->
            total += computeDirSize(child)
        }
        return total
    }
}
