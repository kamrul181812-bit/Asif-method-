package com.example.ui.screens.dashboard

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.automation.AutomationEngine
import com.example.automation.AutomationState
import com.example.data.db.UserSettings
import com.example.data.repository.AppDataRepository
import com.example.data.repository.InstallQueueRepository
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
    val installQueueCount: Int = 0,
    val overlayGranted: Boolean = false,
    val accessibilityGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val needsOverlayPermissionPrompt: Boolean = false,
    val automationState: AutomationState = AutomationState.Idle
)

class DashboardViewModel(
    private val repository: AppDataRepository,
    private val installQueueRepository: InstallQueueRepository,
    private val sequenceEngine: SequenceEngine,
    private val automationEngine: AutomationEngine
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
        combine(repository.settings, repository.appSummaries, installQueueRepository.queueItems) { s, apps, q ->
            Triple(s, apps, q)
        },
        combine(_permSnapshot, _needsOverlayPrompt, FloatingLauncherService.isRunningState, automationEngine.state) { p, n, r, a ->
            Quadruple(p, n, r, a)
        }
    ) { first, second ->
        val settings: UserSettings = first.first
        val summaries = first.second
        val queue = first.third
        val perms = second.first
        val needsPrompt = second.second
        val serviceRunning = second.third
        val autoState = second.fourth

        DashboardUiState(
            isLauncherEnabled = settings.isLauncherEnabled && perms.overlayGranted && serviceRunning,
            appCount = summaries.size,
            totalValuesCount = summaries.sumOf { it.valueCount },
            installQueueCount = queue.size,
            overlayGranted = perms.overlayGranted,
            accessibilityGranted = perms.accessibilityGranted,
            notificationsGranted = perms.notificationsGranted,
            needsOverlayPermissionPrompt = needsPrompt,
            automationState = autoState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = DashboardUiState()
    )

    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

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

    fun stopAutomation() {
        automationEngine.stopAutomation()
    }

    class Factory(
        private val repository: AppDataRepository,
        private val installQueueRepository: InstallQueueRepository,
        private val sequenceEngine: SequenceEngine,
        private val automationEngine: AutomationEngine
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DashboardViewModel(
                repository,
                installQueueRepository,
                sequenceEngine,
                automationEngine
            ) as T
        }
    }
}
