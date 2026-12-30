package com.example.ui.screens.backup

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.repository.AppDataRepository
import com.example.security.BackupCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface BackupUiStatus {
    data object Idle : BackupUiStatus
    data object Working : BackupUiStatus
    data class Success(val message: String) : BackupUiStatus
    data class Error(val message: String) : BackupUiStatus
}

class BackupViewModel(
    private val repository: AppDataRepository
) : ViewModel() {

    private val _status = MutableStateFlow<BackupUiStatus>(BackupUiStatus.Idle)
    val status: StateFlow<BackupUiStatus> = _status.asStateFlow()

    fun exportToUri(context: Context, uri: Uri, passphrase: String) {
        if (passphrase.length < 4) {
            _status.value = BackupUiStatus.Error("Passphrase must be at least 4 characters.")
            return
        }
        viewModelScope.launch {
            _status.value = BackupUiStatus.Working
            try {
                val json = repository.exportBackupJson()
                val encrypted = withContext(Dispatchers.Default) {
                    BackupCryptoManager.encryptBackup(json, passphrase.toCharArray())
                }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(encrypted.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: throw IllegalStateException("Unable to open destination file.")
                }
                _status.value = BackupUiStatus.Success("Encrypted backup saved locally.")
            } catch (e: Exception) {
                _status.value = BackupUiStatus.Error(e.message ?: "Export failed.")
            }
        }
    }

    fun importFromUri(context: Context, uri: Uri, passphrase: String, replaceExisting: Boolean) {
        if (passphrase.length < 4) {
            _status.value = BackupUiStatus.Error("Enter the backup passphrase.")
            return
        }
        viewModelScope.launch {
            _status.value = BackupUiStatus.Working
            try {
                val envelope = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    } ?: throw IllegalStateException("Unable to read backup file.")
                }
                val json = withContext(Dispatchers.Default) {
                    BackupCryptoManager.decryptBackup(envelope, passphrase.toCharArray())
                }
                val count = repository.importBackupJson(json, replaceExisting = replaceExisting)
                _status.value = BackupUiStatus.Success("Restored $count app configuration${if (count == 1) "" else "s"}.")
            } catch (_: javax.crypto.AEADBadTagException) {
                _status.value = BackupUiStatus.Error("Wrong passphrase or corrupted backup file.")
            } catch (e: Exception) {
                _status.value = BackupUiStatus.Error(e.message ?: "Restore failed.")
            }
        }
    }

    fun clearStatus() {
        _status.value = BackupUiStatus.Idle
    }

    class Factory(private val repository: AppDataRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BackupViewModel(repository) as T
        }
    }
}
