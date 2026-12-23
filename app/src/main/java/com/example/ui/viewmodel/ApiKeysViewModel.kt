package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ApiKeysUiState(
    val tokenInput: String = "",
    val tokenConnected: Boolean = false,
    val githubUsername: String = "",
    val isVerifying: Boolean = false,
    val defaultRepoPrivate: Boolean = true,
    val geminiKeyInput: String = "",
    val geminiConfigured: Boolean = false,
    val infoMessage: String? = null,
    val errorMessage: String? = null
)

class ApiKeysViewModel(private val container: AppContainer) : ViewModel() {

    private val _uiState = MutableStateFlow(loadInitialState())
    val uiState: StateFlow<ApiKeysUiState> = _uiState.asStateFlow()

    private fun loadInitialState(): ApiKeysUiState {
        val prefs = container.securePreferences
        val existingToken = prefs.getGithubToken()
        val existingGemini = prefs.getGeminiApiKey()
        return ApiKeysUiState(
            tokenInput = existingToken,
            tokenConnected = existingToken.isNotBlank(),
            githubUsername = prefs.getGithubUser(),
            defaultRepoPrivate = prefs.isDefaultRepoPrivate(),
            geminiKeyInput = existingGemini,
            geminiConfigured = existingGemini.isNotBlank()
        )
    }

    fun updateTokenInput(value: String) {
        _uiState.update { it.copy(tokenInput = value, errorMessage = null) }
    }

    fun updateGeminiKeyInput(value: String) {
        _uiState.update { it.copy(geminiKeyInput = value, errorMessage = null) }
    }

    fun updateDefaultRepoPrivate(isPrivate: Boolean) {
        container.securePreferences.setDefaultRepoPrivate(isPrivate)
        _uiState.update { it.copy(defaultRepoPrivate = isPrivate) }
    }

    fun verifyAndSaveGitHubToken() {
        val candidate = _uiState.value.tokenInput.trim()
        if (candidate.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Please enter your GitHub Personal Access Token.") }
            return
        }
        val prefs = container.securePreferences
        val previousToken = prefs.getGithubToken()
        val previousUser = prefs.getGithubUser()

        viewModelScope.launch {
            _uiState.update { it.copy(isVerifying = true, errorMessage = null, infoMessage = null) }
            // Temporarily store so OkHttp interceptor sends the new token for verification.
            prefs.setGithubToken(candidate)
            val result = container.gitHubClient.verifyToken()
            result.onSuccess { user ->
                prefs.setGithubUser(user.login, user.avatarUrl.orEmpty())
                _uiState.update {
                    it.copy(
                        isVerifying = false,
                        tokenInput = candidate,
                        tokenConnected = true,
                        githubUsername = user.login,
                        infoMessage = "GitHub connected as @${user.login}."
                    )
                }
            }.onFailure { err ->
                // Restore previous valid token so working connections aren't lost on typo.
                if (previousToken.isNotBlank()) {
                    prefs.setGithubToken(previousToken)
                    prefs.setGithubUser(previousUser, "")
                } else {
                    prefs.clearGithubToken()
                }
                _uiState.update {
                    it.copy(
                        isVerifying = false,
                        tokenConnected = previousToken.isNotBlank(),
                        githubUsername = if (previousToken.isNotBlank()) previousUser else "",
                        errorMessage = err.message ?: "Invalid GitHub token. Check scopes (repo, workflow) and try again."
                    )
                }
            }
        }
    }

    fun clearGitHubToken() {
        container.securePreferences.clearGithubToken()
        _uiState.update {
            it.copy(
                tokenInput = "",
                tokenConnected = false,
                githubUsername = "",
                errorMessage = null,
                infoMessage = "GitHub token removed from this device."
            )
        }
    }

    fun saveGeminiApiKey() {
        val cleaned = _uiState.value.geminiKeyInput.trim()
        if (cleaned.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Enter a Gemini API key or tap Remove.") }
            return
        }
        container.securePreferences.setGeminiApiKey(cleaned)
        _uiState.update {
            it.copy(
                geminiKeyInput = cleaned,
                geminiConfigured = true,
                errorMessage = null,
                infoMessage = "Gemini API key saved securely."
            )
        }
    }

    fun clearGeminiApiKey() {
        container.securePreferences.clearGeminiApiKey()
        _uiState.update {
            it.copy(
                geminiKeyInput = "",
                geminiConfigured = false,
                errorMessage = null,
                infoMessage = "Gemini API key removed."
            )
        }
    }
}
