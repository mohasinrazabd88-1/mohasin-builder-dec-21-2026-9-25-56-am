package com.example.ui.viewmodel

import android.net.Uri
import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.core.KeystoreGenerator
import com.example.data.local.StoredKeystore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class KeystoreGeneratorUiState(
    val appName: String = "Mohasin App",
    val keyAlias: String = "mohasin_release",
    val useCustomPassword: Boolean = false,
    val customPassword: String = "",
    val isGenerating: Boolean = false,
    val generated: StoredKeystore? = null,
    val generatedBase64: String = "",
    val sha256Fingerprint: String = "",
    val errorMessage: String? = null,
    val infoMessage: String? = null
)

class KeystoreGeneratorViewModel(private val container: AppContainer) : ViewModel() {

    private val _uiState = MutableStateFlow(KeystoreGeneratorUiState())
    val uiState: StateFlow<KeystoreGeneratorUiState> = _uiState.asStateFlow()

    fun updateAppName(value: String) {
        _uiState.update { it.copy(appName = value, errorMessage = null) }
    }

    fun updateKeyAlias(value: String) {
        _uiState.update { it.copy(keyAlias = value, errorMessage = null) }
    }

    fun updateUseCustomPassword(enabled: Boolean) {
        _uiState.update { it.copy(useCustomPassword = enabled, errorMessage = null) }
    }

    fun updateCustomPassword(value: String) {
        _uiState.update { it.copy(customPassword = value, errorMessage = null) }
    }

    fun generateKeystore() {
        val state = _uiState.value
        if (state.useCustomPassword && state.customPassword.trim().length < 6) {
            _uiState.update {
                it.copy(errorMessage = "Custom password must be at least 6 characters long.")
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isGenerating = true,
                    errorMessage = null,
                    infoMessage = null
                )
            }
            runCatching {
                withContext(Dispatchers.Default) {
                    val ks = KeystoreGenerator.generate(
                        appLabel = state.appName,
                        alias = state.keyAlias,
                        customPassword = if (state.useCustomPassword) state.customPassword else null
                    )
                    val b64 = Base64.encodeToString(ks.keystoreBytes, Base64.NO_WRAP)
                    val fp = KeystoreGenerator.computeSha256Fingerprint(ks)
                    Triple(ks, b64, fp)
                }
            }.onSuccess { (ks, b64, fp) ->
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        generated = ks,
                        generatedBase64 = b64,
                        sha256Fingerprint = fp,
                        infoMessage = "New keystore.jks created successfully!"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        errorMessage = "Failed to generate keystore: ${err.message ?: "Unknown error"}"
                    )
                }
            }
        }
    }

    fun saveKeystoreToUri(uri: Uri) {
        val ks = _uiState.value.generated ?: return
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    container.appContext.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(ks.keystoreBytes)
                    } ?: throw IllegalStateException("Could not save file")
                }
            }.onSuccess {
                _uiState.update {
                    it.copy(infoMessage = "keystore.jks saved successfully!", errorMessage = null)
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "Failed to save keystore.")
                }
            }
        }
    }

    fun notifyCopied(label: String) {
        _uiState.update { it.copy(infoMessage = "$label copied!", errorMessage = null) }
    }
}
