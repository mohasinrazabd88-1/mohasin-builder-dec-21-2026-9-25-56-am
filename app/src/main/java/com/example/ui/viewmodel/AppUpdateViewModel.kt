package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.BuildConfig
import com.example.core.AppUpdateHelper
import com.example.core.CustomUpdateInfo
import com.example.data.local.SecurePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

data class AppUpdateUiState(
    val isChecking: Boolean = false,
    val showDialog: Boolean = false,
    val customUpdate: CustomUpdateInfo? = null,
    val isDownloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val downloadedFile: File? = null,
    val needsInstallPermission: Boolean = false,
    val dialogError: String? = null,
    val currentVersionName: String = BuildConfig.VERSION_NAME,
    val currentVersionCode: Int = BuildConfig.VERSION_CODE
) {
    val downloadProgress: Float?
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null

    val hasDirectDownload: Boolean
        get() = customUpdate != null && AppUpdateHelper.isValidHttpUrl(customUpdate.apkUrl)

    val browserUrl: String
        get() = customUpdate?.apkUrl.orEmpty()

    val skipKey: String
        get() = customUpdate?.let { "custom:${it.versionCode}" }.orEmpty()

    val updateTagForFile: String
        get() = customUpdate?.let { "code_${it.versionCode}_${it.versionName}" }.orEmpty()
}

class AppUpdateViewModel(private val container: AppContainer) : ViewModel() {

    private val prefs = container.securePreferences
    private var autoCheckDone = false

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .cache(null)
            .build()
    }

    private val _uiState = MutableStateFlow(AppUpdateUiState())
    val uiState: StateFlow<AppUpdateUiState> = _uiState.asStateFlow()

    fun autoCheckOnLaunch() {
        if (autoCheckDone) return
        autoCheckDone = true
        if (!prefs.isAutoUpdateEnabled()) return
        checkForUpdates()
    }

    fun checkForUpdates() {
        if (_uiState.value.isChecking || _uiState.value.isDownloading) return

        val rawUrl = SecurePreferences.DEFAULT_CUSTOM_UPDATE_URL
        if (!AppUpdateHelper.isValidHttpUrl(rawUrl)) return

        viewModelScope.launch {
            _uiState.update { it.copy(isChecking = true, dialogError = null) }

            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val request = Request.Builder()
                        .url(rawUrl)
                        .cacheControl(CacheControl.Builder().noStore().build())
                        .header("Cache-Control", "no-store, no-cache, must-revalidate")
                        .header("Pragma", "no-cache")
                        .header("User-Agent", "MohasinBuilder/${BuildConfig.VERSION_NAME}")
                        .get()
                        .build()

                    httpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            error("HTTP ${response.code}")
                        }
                        val body = response.body?.string().orEmpty()
                        AppUpdateHelper.parseCustomUpdateJson(body)
                            ?: error("Invalid response")
                    }
                }
            }

            result.onSuccess { info ->
                val isNewer = AppUpdateHelper.isNewerCustomUpdate(info, BuildConfig.VERSION_CODE)
                val skipKey = "custom:${info.versionCode}"
                if (!isNewer || skipKey == prefs.getSkippedUpdateTag()) {
                    _uiState.update { it.copy(isChecking = false) }
                    return@onSuccess
                }

                val tagForFile = "code_${info.versionCode}_${info.versionName}"
                val cachedApk = AppUpdateHelper.getUpdateApkFile(container.appContext, tagForFile)
                val alreadyDownloaded = cachedApk.exists() && cachedApk.length() > 0L

                _uiState.update {
                    it.copy(
                        isChecking = false,
                        showDialog = true,
                        customUpdate = info,
                        downloadedFile = if (alreadyDownloaded) cachedApk else null,
                        needsInstallPermission = false,
                        dialogError = null
                    )
                }
            }.onFailure {
                _uiState.update { it.copy(isChecking = false) }
            }
        }
    }

    fun startDownloadAndInstall() {
        val state = _uiState.value
        val existingFile = state.downloadedFile
        if (existingFile != null && existingFile.exists() && existingFile.length() > 0L) {
            triggerInstall(existingFile)
            return
        }

        val info = state.customUpdate ?: return
        if (!AppUpdateHelper.isValidHttpUrl(info.apkUrl)) {
            _uiState.update { it.copy(dialogError = "Invalid APK download URL.") }
            return
        }

        val targetFile = AppUpdateHelper.getUpdateApkFile(container.appContext, state.updateTagForFile)
        val partFile = File(targetFile.parentFile, "${targetFile.name}.part")

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isDownloading = true,
                    downloadedBytes = 0L,
                    totalBytes = 0L,
                    dialogError = null,
                    needsInstallPermission = false
                )
            }
            AppUpdateHelper.cleanupOldUpdates(container.appContext, keepFileName = targetFile.name)

            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val request = Request.Builder()
                        .url(info.apkUrl)
                        .cacheControl(CacheControl.Builder().noStore().build())
                        .header("User-Agent", "MohasinBuilder/${BuildConfig.VERSION_NAME}")
                        .get()
                        .build()

                    httpClient.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) {
                            error("Download failed (HTTP ${response.code}).")
                        }
                        val body = response.body ?: error("Empty download response.")
                        val contentLength = body.contentLength().coerceAtLeast(0L)
                        var copied = 0L
                        var lastReported = 0L

                        partFile.parentFile?.mkdirs()
                        if (partFile.exists()) partFile.delete()

                        body.byteStream().use { input ->
                            FileOutputStream(partFile).use { output ->
                                val buffer = ByteArray(16 * 1024)
                                while (true) {
                                    val read = input.read(buffer)
                                    if (read == -1) break
                                    output.write(buffer, 0, read)
                                    copied += read
                                    if (copied - lastReported >= 64 * 1024L || (contentLength in 1..copied)) {
                                        lastReported = copied
                                        _uiState.update {
                                            it.copy(
                                                downloadedBytes = copied,
                                                totalBytes = if (contentLength > 0L) contentLength else 0L
                                            )
                                        }
                                    }
                                }
                                output.flush()
                            }
                        }

                        if (copied <= 0L) {
                            partFile.delete()
                            error("Downloaded file is empty.")
                        }
                        if (targetFile.exists()) targetFile.delete()
                        if (!partFile.renameTo(targetFile)) {
                            partFile.copyTo(targetFile, overwrite = true)
                            partFile.delete()
                        }
                        _uiState.update {
                            it.copy(
                                downloadedBytes = copied,
                                totalBytes = if (contentLength > 0L) contentLength else copied
                            )
                        }
                        targetFile
                    }
                }.onFailure {
                    if (partFile.exists()) partFile.delete()
                }
            }

            res.onSuccess { file ->
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        downloadedFile = file,
                        dialogError = null
                    )
                }
                triggerInstall(file)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isDownloading = false,
                        dialogError = err.message ?: "APK download failed. You can also try Browser."
                    )
                }
            }
        }
    }

    fun installDownloadedApk() {
        val file = _uiState.value.downloadedFile ?: return
        if (!file.exists()) {
            _uiState.update { it.copy(downloadedFile = null) }
            startDownloadAndInstall()
            return
        }
        triggerInstall(file)
    }

    private fun triggerInstall(file: File) {
        val ctx = container.appContext
        if (!AppUpdateHelper.canRequestPackageInstalls(ctx)) {
            _uiState.update {
                it.copy(
                    needsInstallPermission = true,
                    dialogError = "Allow “Install unknown apps” permission first, then tap Install again."
                )
            }
            AppUpdateHelper.openInstallPermissionSettings(ctx)
            return
        }
        val launched = AppUpdateHelper.launchApkInstaller(ctx, file)
        if (!launched) {
            _uiState.update {
                it.copy(dialogError = "Could not open the installer. Try downloading the update in your browser.")
            }
        } else {
            _uiState.update { it.copy(needsInstallPermission = false, dialogError = null) }
        }
    }

    fun openReleaseInBrowser() {
        val url = _uiState.value.browserUrl
        if (AppUpdateHelper.isValidHttpUrl(url)) {
            AppUpdateHelper.openInBrowser(container.appContext, url)
        }
    }

    fun openInstallPermissionSettings() {
        AppUpdateHelper.openInstallPermissionSettings(container.appContext)
    }

    fun dismissDialog() {
        if (_uiState.value.isDownloading) return
        _uiState.update { it.copy(showDialog = false, dialogError = null) }
    }

    fun skipThisVersion() {
        val key = _uiState.value.skipKey
        if (key.isNotBlank()) {
            prefs.setSkippedUpdateTag(key)
        }
        _uiState.update { it.copy(showDialog = false, dialogError = null) }
    }
}
