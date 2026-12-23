package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class StoredKeystore(
    val keystoreBytes: ByteArray,
    val storePassword: String,
    val keyAlias: String,
    val keyPassword: String
)

class SecurePreferences(context: Context) {

    private val prefs: SharedPreferences = createEncryptedPrefs(context.applicationContext)

    private val _tokenPresent = MutableStateFlow(getGithubToken().isNotBlank())
    val tokenPresent: StateFlow<Boolean> = _tokenPresent.asStateFlow()

    private val _githubUsername = MutableStateFlow(prefs.getString(KEY_GITHUB_USER, "").orEmpty())
    val githubUsername: StateFlow<String> = _githubUsername.asStateFlow()

    private val _geminiConfigured = MutableStateFlow(getGeminiApiKey().isNotBlank())
    val geminiConfigured: StateFlow<Boolean> = _geminiConfigured.asStateFlow()

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            // Fallback on unusual emulator environments without hardware keystore support
            context.getSharedPreferences(FILE_NAME_FALLBACK, Context.MODE_PRIVATE)
        }
    }

    fun getGithubToken(): String = prefs.getString(KEY_GITHUB_TOKEN, "").orEmpty().trim()

    fun setGithubToken(token: String) {
        val cleaned = token.trim()
        prefs.edit { putString(KEY_GITHUB_TOKEN, cleaned) }
        _tokenPresent.value = cleaned.isNotBlank()
    }

    fun clearGithubToken() {
        prefs.edit {
            remove(KEY_GITHUB_TOKEN)
            remove(KEY_GITHUB_USER)
            remove(KEY_GITHUB_AVATAR)
        }
        _tokenPresent.value = false
        _githubUsername.value = ""
    }

    fun getGithubUser(): String = prefs.getString(KEY_GITHUB_USER, "").orEmpty()

    fun setGithubUser(username: String, avatarUrl: String) {
        prefs.edit {
            putString(KEY_GITHUB_USER, username)
            putString(KEY_GITHUB_AVATAR, avatarUrl)
        }
        _githubUsername.value = username
    }

    fun getGeminiApiKey(): String = prefs.getString(KEY_GEMINI_API_KEY, "").orEmpty().trim()

    fun setGeminiApiKey(apiKey: String) {
        val cleaned = apiKey.trim()
        prefs.edit { putString(KEY_GEMINI_API_KEY, cleaned) }
        _geminiConfigured.value = cleaned.isNotBlank()
    }

    fun clearGeminiApiKey() {
        prefs.edit { remove(KEY_GEMINI_API_KEY) }
        _geminiConfigured.value = false
    }

    fun getGeminiModel(): String =
        prefs.getString(KEY_GEMINI_MODEL, DEFAULT_GEMINI_MODEL).orEmpty()
            .ifBlank { DEFAULT_GEMINI_MODEL }

    fun setGeminiModel(model: String) {
        prefs.edit { putString(KEY_GEMINI_MODEL, model) }
    }

    fun isDefaultRepoPrivate(): Boolean = prefs.getBoolean(KEY_DEFAULT_PRIVATE, true)

    fun setDefaultRepoPrivate(isPrivate: Boolean) {
        prefs.edit { putBoolean(KEY_DEFAULT_PRIVATE, isPrivate) }
    }

    fun getUpdateSource(): String =
        prefs.getString(KEY_UPDATE_SOURCE, UPDATE_SOURCE_CUSTOM_URL).orEmpty()
            .takeIf { it == UPDATE_SOURCE_CUSTOM_URL || it == UPDATE_SOURCE_GITHUB }
            ?: UPDATE_SOURCE_CUSTOM_URL

    fun setUpdateSource(source: String) {
        val normalized = if (source == UPDATE_SOURCE_GITHUB) UPDATE_SOURCE_GITHUB else UPDATE_SOURCE_CUSTOM_URL
        prefs.edit { putString(KEY_UPDATE_SOURCE, normalized) }
    }

    fun getCustomUpdateUrl(): String =
        prefs.getString(KEY_CUSTOM_UPDATE_URL, DEFAULT_CUSTOM_UPDATE_URL).orEmpty()
            .ifBlank { DEFAULT_CUSTOM_UPDATE_URL }

    fun setCustomUpdateUrl(url: String) {
        prefs.edit { putString(KEY_CUSTOM_UPDATE_URL, url.trim()) }
    }

    fun getUpdateRepo(): String =
        prefs.getString(KEY_UPDATE_REPO, DEFAULT_UPDATE_REPO).orEmpty()
            .ifBlank { DEFAULT_UPDATE_REPO }

    fun setUpdateRepo(repo: String) {
        val cleaned = repo.trim()
        prefs.edit { putString(KEY_UPDATE_REPO, cleaned) }
    }

    fun isAutoUpdateEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_UPDATE_ENABLED, true)

    fun setAutoUpdateEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_AUTO_UPDATE_ENABLED, enabled) }
    }

    fun getSkippedUpdateTag(): String = prefs.getString(KEY_SKIPPED_UPDATE_TAG, "").orEmpty()

    fun setSkippedUpdateTag(tag: String) {
        prefs.edit { putString(KEY_SKIPPED_UPDATE_TAG, tag.trim()) }
    }

    fun saveProjectKeystore(projectId: Long, keystore: StoredKeystore) {
        val b64 = Base64.encodeToString(keystore.keystoreBytes, Base64.NO_WRAP)
        prefs.edit {
            putString(ksKey(projectId, "data"), b64)
            putString(ksKey(projectId, "store_pw"), keystore.storePassword)
            putString(ksKey(projectId, "alias"), keystore.keyAlias)
            putString(ksKey(projectId, "key_pw"), keystore.keyPassword)
        }
    }

    fun getProjectKeystore(projectId: Long): StoredKeystore? {
        val b64 = prefs.getString(ksKey(projectId, "data"), null) ?: return null
        val storePw = prefs.getString(ksKey(projectId, "store_pw"), null) ?: return null
        val alias = prefs.getString(ksKey(projectId, "alias"), null) ?: return null
        val keyPw = prefs.getString(ksKey(projectId, "key_pw"), null) ?: return null
        return try {
            StoredKeystore(
                keystoreBytes = Base64.decode(b64, Base64.NO_WRAP),
                storePassword = storePw,
                keyAlias = alias,
                keyPassword = keyPw
            )
        } catch (_: Exception) {
            null
        }
    }

    fun deleteProjectKeystore(projectId: Long) {
        prefs.edit {
            remove(ksKey(projectId, "data"))
            remove(ksKey(projectId, "store_pw"))
            remove(ksKey(projectId, "alias"))
            remove(ksKey(projectId, "key_pw"))
        }
    }

    fun getOrCreateApkSignerPassword(): String {
        val existing = prefs.getString(KEY_APK_SIGNER_PW, null)
        if (!existing.isNullOrBlank()) return existing
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        val random = java.security.SecureRandom()
        val generated = buildString(24) {
            repeat(24) { append(chars[random.nextInt(chars.length)]) }
        }
        prefs.edit { putString(KEY_APK_SIGNER_PW, generated) }
        return generated
    }

    fun getLinkedFolderUri(): String = prefs.getString(KEY_LINKED_FOLDER_URI, "").orEmpty()

    fun setLinkedFolderUri(uriString: String) {
        prefs.edit { putString(KEY_LINKED_FOLDER_URI, uriString.trim()) }
    }

    private fun ksKey(projectId: Long, field: String): String = "ks_${projectId}_$field"

    companion object {
        private const val FILE_NAME = "mohasin_secure_prefs"
        private const val FILE_NAME_FALLBACK = "mohasin_secure_prefs_fallback"
        private const val KEY_GITHUB_TOKEN = "github_token"
        private const val KEY_GITHUB_USER = "github_user"
        private const val KEY_GITHUB_AVATAR = "github_avatar"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_DEFAULT_PRIVATE = "default_repo_private"
        private const val KEY_UPDATE_SOURCE = "auto_update_source"
        private const val KEY_CUSTOM_UPDATE_URL = "auto_update_custom_url"
        private const val KEY_UPDATE_REPO = "auto_update_repo"
        private const val KEY_AUTO_UPDATE_ENABLED = "auto_update_enabled"
        private const val KEY_SKIPPED_UPDATE_TAG = "skipped_update_tag"
        private const val KEY_APK_SIGNER_PW = "apk_editor_signer_pw"
        private const val KEY_LINKED_FOLDER_URI = "linked_saf_folder_uri"
        const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash"
        const val DEFAULT_UPDATE_REPO = "mohasinrazabd88-1/APK-builder"
        const val DEFAULT_CUSTOM_UPDATE_URL = "https://mohasin.free.nf/app-update.php"
        const val UPDATE_SOURCE_CUSTOM_URL = "custom_url"
        const val UPDATE_SOURCE_GITHUB = "github"
    }
}
