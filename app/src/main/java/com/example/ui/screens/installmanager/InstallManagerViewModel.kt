package com.example.ui.screens.installmanager

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.automation.AutomationEngine
import com.example.automation.AutomationState
import com.example.automation.workflows.IslandSetupWorkflow
import com.example.automation.workflows.WorkPlayStoreInstallWorkflow
import com.example.data.db.AutomationLogEntry
import com.example.data.db.InstallQueueItem
import com.example.data.repository.InstallQueueRepository
import com.example.util.PlayStoreUrlParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class InstallManagerUiState(
    val inputText: String = "",
    val parsedPreview: PlayStoreUrlParser.ParseResult? = null,
    val feedbackMessage: String? = null,
    val feedbackIsError: Boolean = false,
    val queue: List<InstallQueueItem> = emptyList(),
    val pendingCount: Int = 0,
    val installedCount: Int = 0,
    val skippedCount: Int = 0,
    val failedCount: Int = 0,
    val recentLogs: List<AutomationLogEntry> = emptyList(),
    val automationState: AutomationState = AutomationState.Idle
)

class InstallManagerViewModel(
    private val queueRepository: InstallQueueRepository,
    private val automationEngine: AutomationEngine
) : ViewModel() {

    private val _input = MutableStateFlow("")
    private val _feedback = MutableStateFlow<Pair<String, Boolean>?>(null)

    val uiState: StateFlow<InstallManagerUiState> = combine(
        _input,
        _feedback,
        queueRepository.queueItems,
        queueRepository.recentLogs,
        automationEngine.state
    ) { input, feedback, queue, logs, autoState ->
        val preview = if (input.isBlank()) null else PlayStoreUrlParser.parse(input)
        val pending = queue.count { it.status == InstallQueueItem.STATUS_PENDING }
        val installed = queue.count { it.status == InstallQueueItem.STATUS_INSTALLED }
        val skipped = queue.count { it.status == InstallQueueItem.STATUS_SKIPPED }
        val failed = queue.count {
            it.status == InstallQueueItem.STATUS_FAILED ||
                it.status == InstallQueueItem.STATUS_UNAVAILABLE ||
                it.status == InstallQueueItem.STATUS_NEEDS_APPROVAL
        }
        InstallManagerUiState(
            inputText = input,
            parsedPreview = preview,
            feedbackMessage = feedback?.first,
            feedbackIsError = feedback?.second == true,
            queue = queue,
            pendingCount = pending,
            installedCount = installed,
            skippedCount = skipped,
            failedCount = failed,
            recentLogs = logs,
            automationState = autoState
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = InstallManagerUiState()
    )

    fun updateInput(value: String) {
        _input.value = value
        _feedback.value = null
    }

    fun dismissFeedback() {
        _feedback.value = null
    }

    fun addAppFromInput() {
        val raw = _input.value
        viewModelScope.launch {
            when (val result = queueRepository.addFromInput(raw)) {
                is InstallQueueRepository.AddResult.Added -> {
                    _input.value = ""
                    _feedback.value = "Added ${result.item.displayName} (${result.item.packageName})." to false
                }

                is InstallQueueRepository.AddResult.Duplicate -> {
                    _feedback.value = "${result.packageName} is already in your install list." to true
                }

                is InstallQueueRepository.AddResult.Invalid -> {
                    _feedback.value = result.reason to true
                }
            }
        }
    }

    fun removeItem(id: Long) {
        viewModelScope.launch {
            queueRepository.removeItem(id)
            _feedback.value = "App removed from install queue." to false
        }
    }

    fun moveItem(index: Int, delta: Int) {
        val list = uiState.value.queue.toMutableList()
        val target = index + delta
        if (index !in list.indices || target !in list.indices) return
        val item = list.removeAt(index)
        list.add(target, item)
        viewModelScope.launch {
            queueRepository.reorderItems(list.map { it.id })
        }
    }

    fun resetStatuses() {
        viewModelScope.launch {
            queueRepository.resetAllStatuses()
            _feedback.value = "All app statuses reset to Pending." to false
        }
    }

    fun retryFailedItems() {
        viewModelScope.launch {
            val resetCount = queueRepository.retryFailedItems()
            if (resetCount > 0) {
                _feedback.value = "Queued $resetCount failed item${if (resetCount == 1) "" else "s"} for retry." to false
                automationEngine.startWorkflow(WorkPlayStoreInstallWorkflow(queueRepository))
            } else {
                _feedback.value = "No failed items to retry." to false
            }
        }
    }

    fun clearQueue() {
        viewModelScope.launch {
            queueRepository.clearQueue()
            _feedback.value = "Install queue cleared." to false
        }
    }

    fun startIslandSetup() {
        val started = automationEngine.startWorkflow(IslandSetupWorkflow())
        if (!started) {
            _feedback.value = "Already running — ${automationEngine.currentStatusSummary()}" to true
        }
    }

    fun startWorkPlayStoreInstall() {
        val started = automationEngine.startWorkflow(WorkPlayStoreInstallWorkflow(queueRepository))
        if (!started) {
            _feedback.value = "Already running — ${automationEngine.currentStatusSummary()}" to true
        }
    }

    fun stopAutomation() {
        automationEngine.stopAutomation()
    }

    fun clearLogs() {
        viewModelScope.launch {
            queueRepository.clearLogs()
        }
    }

    class Factory(
        private val queueRepository: InstallQueueRepository,
        private val automationEngine: AutomationEngine
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return InstallManagerViewModel(queueRepository, automationEngine) as T
        }
    }
}
