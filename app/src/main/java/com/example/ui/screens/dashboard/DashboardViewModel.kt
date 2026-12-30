package com.example.ui.screens.dashboard

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.db.UserSettings
import com.example.data.repository.AppDataRepository
import com.example.engine.SequenceEngine
import com.example.service.FloatingLauncherService
import com.example.util.PermissionsHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DashboardUiState(
    val isLauncherEnabled: Boolean = false,
    val appCount: Int = 0,
    val totalValuesCount: Int = 0,
    val overlayGranted: Boolean = false,
    val accessibilityGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val needsOverlayPermissionPrompt: Boolean = false
)

class DashboardViewModel(
    private val repository: AppDataRepository,
    private val sequenceEngine: SequenceEngine
) : ViewModel() {

    private val _permSnapshot = MutableStateFlow(
        PermissionsHelper.PermissionStatusSnapshot(
            overlayGranted = false,
            accessibilityGranted = false,
            notificationsGranted = true,
            foregroundServiceCapable = true
        )
    )
    private val _needsOverlayPrompt = MutableStateFlow(false)

    val uiState: StateFlow<DashboardUiState> = combine(
        repository.settings,
        repository.appSummaries,
        _permSnapshot,
        _needsOverlayPrompt,
        FloatingLauncherService.isRunningState
    ) { settings: UserSettings, summaries, perms, needsPrompt, serviceRunning ->
        DashboardUiState(
            isLauncherEnabled = settings.isLauncherEnabled && perms.overlayGranted && serviceRunning,
            appCount = summaries.size,
            totalValuesCount = summaries.sumOf { it.valueCount },
            overlayGranted = perms.overlayGranted,
            accessibilityGranted = perms.accessibilityGranted,
            notificationsGranted = perms.notificationsGranted,
            needsOverlayPermissionPrompt = needsPrompt
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = DashboardUiState()
    )

    fun refreshPermissions(context: Context) {
        _permSnapshot.value = PermissionsHelper.snapshot(context)
        viewModelScope.launch {
            val settings = repository.getSettingsOnce()
            if (settings.isLauncherEnabled &&
                _permSnapshot.value.overlayGranted &&
                !FloatingLauncherService.isRunning
            ) {
                FloatingLauncherService.start(context)
            }
        }
    }

    fun toggleLauncher(context: Context, enable: Boolean) {
        refreshPermissions(context)
        if (enable && !PermissionsHelper.hasOverlayPermission(context)) {
            _needsOverlayPrompt.value = true
            return
        }
        viewModelScope.launch {
            repository.updateSettings { it.copy(isLauncherEnabled = enable) }
            if (enable) {
                FloatingLauncherService.start(context)
            } else {
                FloatingLauncherService.stop(context)
            }
        }
    }

    fun dismissOverlayPrompt() {
        _needsOverlayPrompt.value = false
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
            return DashboardViewModel(repository, sequenceEngine) as T
        }
    }
}
