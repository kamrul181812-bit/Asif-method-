package com.example.ui.screens.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.db.UserSettings
import com.example.data.repository.AppDataRepository
import com.example.engine.SequenceEngine
import com.example.security.PinHasher
import com.example.service.FloatingLauncherService
import com.example.util.PermissionsHelper
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val repository: AppDataRepository,
    private val sequenceEngine: SequenceEngine
) : ViewModel() {

    val settings: StateFlow<UserSettings> = repository.settings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = UserSettings()
        )

    fun setLauncherEnabled(context: Context, enabled: Boolean, onMissingOverlay: () -> Unit) {
        if (enabled && !PermissionsHelper.hasOverlayPermission(context)) {
            onMissingOverlay()
            return
        }
        viewModelScope.launch {
            repository.updateSettings { it.copy(isLauncherEnabled = enabled) }
            if (enabled) FloatingLauncherService.start(context)
            else FloatingLauncherService.stop(context)
        }
    }

    fun setButtonSize(sizeDp: Int) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(buttonSizeDp = sizeDp.coerceIn(38, 64)) }
        }
    }

    fun setButtonOpacity(opacity: Float) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(buttonOpacity = opacity.coerceIn(0.4f, 1.0f)) }
        }
    }

    fun setDockSide(side: String) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(dockSide = side) }
        }
    }

    fun setIconSize(sizeDp: Int) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(iconSizeDp = sizeDp.coerceIn(30, 52)) }
        }
    }

    fun setAnimationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(animationsEnabled = enabled) }
        }
    }

    fun setDarkThemeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(darkThemeEnabled = enabled) }
        }
    }

    fun setHapticEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(hapticEnabled = enabled) }
        }
    }

    fun setClipboardFallbackOnly(enabled: Boolean) {
        viewModelScope.launch {
            repository.updateSettings { it.copy(useClipboardFallbackOnly = enabled) }
        }
    }

    fun enablePinLock(pin: String) {
        if (pin.length !in 4..8) return
        viewModelScope.launch {
            val hashed = PinHasher.hashPin(pin)
            repository.updateSettings {
                it.copy(
                    isAppLockEnabled = true,
                    appLockPinHash = hashed.hashBase64,
                    appLockPinSalt = hashed.saltBase64
                )
            }
        }
    }

    fun disablePinLock() {
        viewModelScope.launch {
            repository.updateSettings {
                it.copy(
                    isAppLockEnabled = false,
                    appLockPinHash = "",
                    appLockPinSalt = ""
                )
            }
        }
    }

    fun resetAllSequences() {
        viewModelScope.launch {
            sequenceEngine.resetAll()
        }
    }

    class Factory(
        private val repository: AppDataRepository,
        private val sequenceEngine: SequenceEngine
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(repository, sequenceEngine) as T
        }
    }
}
