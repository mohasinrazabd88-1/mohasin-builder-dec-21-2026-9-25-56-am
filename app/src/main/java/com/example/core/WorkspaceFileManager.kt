package com.example.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

enum class FileRootLocation(val label: String) {
    OFFLINE_BUILDS("Offline Builds"),
    BACKUPS("Backups"),
    EDITED_APKS("Edited APKs"),
    UPDATES("Downloads"),
    PHONE_FOLDER("Phone Folder")
}

enum class FileSortOrder(val label: String) {
    NEWEST("Newest"),
    NAME("Name"),
    SIZE("Size")
}

data class ManagedFileItem(
    val id: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModified: Long,
    val mimeType: String,
    val localFile: File? = null,
    val safUri: Uri? = null
) {
    val extension: String get() = name.substringAfterLast('.', "").lowercase()
    val isInstallablePackage: Boolean
        get() = !isDirectory && extension in setOf("apk", "apks", "xapk", "apkm")
    val isSingleApk: Boolean
        get() = !isDirectory && extension == "apk"
}

/**
 * Built-in File Manager operating over both app workspace folders (Backups, Edited APKs,
 * Updates) and any user-linked phone folder via zero-permission Storage Access Framework (SAF).
 */
object WorkspaceFileManager {

    fun getRootDir(context: Context, root: FileRootLocation): File? {
        return when (root) {
            FileRootLocation.OFFLINE_BUILDS -> AppStorageManager.getOfflineBuildsDir(context)
            FileRootLocation.BACKUPS -> AppBackupManager.getBackupsDir(context)
            FileRootLocation.EDITED_APKS -> File(context.cacheDir, "edited_apks").apply { mkdirs() }
            FileRootLocation.UPDATES -> File(context.cacheDir, "updates").apply { mkdirs() }
            FileRootLocation.PHONE_FOLDER -> null
        }
    }

    fun listLocalFolder(dir: File, sort: FileSortOrder): List<ManagedFileItem> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val items = dir.listFiles().orEmpty()
            .filter { !it.name.endsWith(".tmp", ignoreCase = true) }
            .map { file ->
                ManagedFileItem(
                    id = file.absolutePath,
                    name = file.name,
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isDirectory) file.listFiles()?.size?.toLong() ?: 0L else file.length(),
                    lastModified = file.lastModified(),
                    mimeType = guessMime(file.name, file.isDirectory),
                    localFile = file
                )
            }
        return sortItems(items, sort)
    }

    suspend fun listSafFolder(
        context: Context,
        treeUri: Uri,
        parentDocId: String?,
        sort: FileSortOrder
    ): List<ManagedFileItem> = withContext(Dispatchers.IO) {
        val docId = parentDocId ?: DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val items = mutableListOf<ManagedFileItem>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            while (cursor.moveToNext()) {
                val cDocId = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: cDocId
                val mime = cursor.getString(mimeIdx).orEmpty()
                val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                val size = if (cursor.isNull(sizeIdx)) 0L else cursor.getLong(sizeIdx)
                val mod = if (cursor.isNull(modIdx)) 0L else cursor.getLong(modIdx)
                val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, cDocId)
                items.add(
                    ManagedFileItem(
                        id = cDocId,
                        name = name,
                        isDirectory = isDir,
                        sizeBytes = size,
                        lastModified = mod,
                        mimeType = if (mime.isNotBlank()) mime else guessMime(name, isDir),
                        safUri = childUri
                    )
                )
            }
        }
        sortItems(items, sort)
    }

    fun sortItems(items: List<ManagedFileItem>, sort: FileSortOrder): List<ManagedFileItem> {
        val comparator = when (sort) {
            FileSortOrder.NEWEST -> compareBy<ManagedFileItem> { !it.isDirectory }
                .thenByDescending { it.lastModified }
                .thenBy { it.name.lowercase() }
            FileSortOrder.NAME -> compareBy<ManagedFileItem> { !it.isDirectory }
                .thenBy { it.name.lowercase() }
            FileSortOrder.SIZE -> compareBy<ManagedFileItem> { !it.isDirectory }
                .thenByDescending { it.sizeBytes }
                .thenBy { it.name.lowercase() }
        }
        return items.sortedWith(comparator)
    }

    fun createLocalFolder(parent: File, folderName: String): Boolean {
        val safe = sanitizeFileName(folderName)
        if (safe.isBlank()) return false
        return File(parent, safe).mkdirs()
    }

    fun renameItem(context: Context, item: ManagedFileItem, newName: String): Boolean {
        val safe = sanitizeFileName(newName)
        if (safe.isBlank()) return false
        return when {
            item.localFile != null -> {
                val target = File(item.localFile.parentFile, safe)
                if (target.exists()) false else item.localFile.renameTo(target)
            }
            item.safUri != null -> runCatching {
                DocumentsContract.renameDocument(context.contentResolver, item.safUri, safe) != null
            }.getOrDefault(false)
            else -> false
        }
    }

    fun deleteItem(context: Context, item: ManagedFileItem): Boolean {
        return when {
            item.localFile != null -> {
                if (item.localFile.isDirectory) item.localFile.deleteRecursively() else item.localFile.delete()
            }
            item.safUri != null -> runCatching {
                DocumentsContract.deleteDocument(context.contentResolver, item.safUri)
            }.getOrDefault(false)
            else -> false
        }
    }

    fun createSafFolder(context: Context, treeUri: Uri, parentDocId: String?, folderName: String): Boolean {
        val safe = sanitizeFileName(folderName)
        if (safe.isBlank()) return false
        return runCatching {
            val docId = parentDocId ?: DocumentsContract.getTreeDocumentId(treeUri)
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            DocumentsContract.createDocument(
                context.contentResolver,
                parentUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                safe
            ) != null
        }.getOrDefault(false)
    }

    fun openInputStream(context: Context, item: ManagedFileItem): InputStream? {
        return when {
            item.localFile != null -> item.localFile.inputStream()
            item.safUri != null -> context.contentResolver.openInputStream(item.safUri)
            else -> null
        }
    }

    fun takePersistableFolderPermission(context: Context, treeUri: Uri) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
    }

    fun sanitizeFileName(raw: String): String {
        return raw.trim()
            .replace(Regex("""[/\\:*?"<>|]+"""), "_")
            .replace("..", "_")
            .trim('.')
            .trim()
    }

    fun guessMime(name: String, isDir: Boolean): String {
        if (isDir) return DocumentsContract.Document.MIME_TYPE_DIR
        return when (name.substringAfterLast('.', "").lowercase()) {
            "apk" -> "application/vnd.android.package-archive"
            "apks", "xapk", "apkm", "zip" -> "application/zip"
            "jks", "p12", "keystore" -> "application/octet-stream"
            "txt", "log", "json", "xml", "yml", "yaml" -> "text/plain"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            else -> "application/octet-stream"
        }
    }
}
