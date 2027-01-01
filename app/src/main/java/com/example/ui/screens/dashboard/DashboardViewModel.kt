package com.example.ui.screens.dashboard

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.automation.AutomationEngine
import com.example.automation.AutomationState
import com.example.automation.workflows.IslandSetupWorkflow
import com.example.automation.workflows.WorkPlayStoreInstallWorkflow
import com.example.data.db.InstallQueueItem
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
    val pendingQueueCount: Int = 0,
    val failedQueueCount: Int = 0,
    val overlayGranted: Boolean = false,
    val accessibilityGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val needsOverlayPermissionPrompt: Boolean = false,
    val needsAccessibilityPromptFor: String? = null,
    val resetFeedbackMessage: String? = null,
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
    private val _needsAccessibilityFor = MutableStateFlow<String?>(null)
    private val _resetFeedback = MutableStateFlow<String?>(null)

    val uiState: StateFlow<DashboardUiState> = combine(
        combine(repository.settings, repository.appSummaries, installQueueRepository.queueItems) { s, apps, q ->
            Triple(s, apps, q)
        },
        combine(_permSnapshot, _needsOverlayPrompt, _needsAccessibilityFor, _resetFeedback) { p, o, a, r ->
            Quadruple(p, o, a, r)
        },
        combine(FloatingLauncherService.isRunningState, automationEngine.state) { running, auto ->
            running to auto
        }
    ) { first, second, third ->
        val settings: UserSettings = first.first
        val summaries = first.second
        val queue = first.third
        val perms = second.first
        val needsOverlay = second.second
        val needsAccessibilityFor = second.third
        val resetFeedback = second.fourth
        val serviceRunning = third.first
        val autoState = third.second

        val pendingCount = queue.count { it.status == InstallQueueItem.STATUS_PENDING }
        val failedCount = queue.count {
            it.status == InstallQueueItem.STATUS_FAILED ||
                it.status == InstallQueueItem.STATUS_UNAVAILABLE ||
                it.status == InstallQueueItem.STATUS_NEEDS_APPROVAL
        }

        DashboardUiState(
            isLauncherEnabled = settings.isLauncherEnabled && perms.overlayGranted && serviceRunning,
            appCount = summaries.size,
            totalValuesCount = summaries.sumOf { it.valueCount },
            installQueueCount = queue.size,
            pendingQueueCount = pendingCount,
            failedQueueCount = failedCount,
            overlayGranted = perms.overlayGranted,
            accessibilityGranted = perms.accessibilityGranted,
            notificationsGranted = perms.notificationsGranted,
            needsOverlayPermissionPrompt = needsOverlay,
            needsAccessibilityPromptFor = needsAccessibilityFor,
            resetFeedbackMessage = resetFeedback,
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

    fun startIslandSetup(context: Context) {
        refreshPermissions(context)
        if (!_permSnapshot.value.accessibilityGranted || !automationEngine.bridge.isAccessibilityConnected()) {
            _needsAccessibilityFor.value = "Island Setup Automation"
            return
        }
        automationEngine.startWorkflow(IslandSetupWorkflow())
    }

    fun resumeIslandSetup(context: Context) {
        refreshPermissions(context)
        if (!_permSnapshot.value.accessibilityGranted || !automationEngine.bridge.isAccessibilityConnected()) {
            _needsAccessibilityFor.value = "Island Setup Automation"
            return
        }
        automationEngine.startWorkflow(IslandSetupWorkflow())
    }

    fun startWorkPlayStoreInstall(context: Context, onOpenInstallManagerWhenEmpty: () -> Unit) {
        refreshPermissions(context)
        if (uiState.value.installQueueCount == 0) {
            onOpenInstallManagerWhenEmpty()
            return
        }
        if (!_permSnapshot.value.accessibilityGranted) {
            _needsAccessibilityFor.value = "Work Play Store Installation"
            return
        }
        automationEngine.startWorkflow(WorkPlayStoreInstallWorkflow(installQueueRepository))
    }

    fun dismissOverlayPrompt() {
        _needsOverlayPrompt.value = false
    }

    fun dismissAccessibilityPrompt() {
        _needsAccessibilityFor.value = null
    }

    fun dismissResetFeedback() {
        _resetFeedback.value = null
    }

    fun dismissAutomationState() {
        automationEngine.clearFinishedState()
    }

    fun resetAllSequences() {
        viewModelScope.launch {
            sequenceEngine.resetAll()
            _resetFeedback.value = "All app sequences reset to value #1."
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
