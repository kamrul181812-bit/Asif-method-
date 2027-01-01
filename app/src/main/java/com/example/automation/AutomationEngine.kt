package com.example.automation

import com.example.data.db.AutomationLogEntry
import com.example.data.repository.InstallQueueRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Single reusable, event-driven automation engine for Asif's Method V2.
 *
 * Provides reusable actions:
 * - openApp / openWorkApp
 * - findElement
 * - clickElement
 * - scroll
 * - waitForElement
 * - waitForScreen
 * - verifyState
 * - returnHome
 * - stopAutomation
 *
 * Guarantees:
 * - Prevents duplicate concurrent workflows.
 * - Safe coroutine cancellation.
 * - Zero busy polling (waits on AccessibilityService UI events with bounded timeouts).
 */
class AutomationEngine(
    private val bridgeProvider: () -> AutomationUiBridge,
    private val logRepository: InstallQueueRepository? = null
) {
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val runMutex = Mutex()
    private var activeJob: Job? = null
    private var activeWorkflowName: String = ""

    private val _state = MutableStateFlow<AutomationState>(AutomationState.Idle)
    val state: StateFlow<AutomationState> = _state.asStateFlow()

    val bridge: AutomationUiBridge
        get() = bridgeProvider()

    fun isRunning(): Boolean = activeJob?.isActive == true

    /**
     * Returns a short human-readable summary of the active workflow for non-spammy
     * duplicate long-press feedback.
     */
    fun currentStatusSummary(): String {
        return when (val current = _state.value) {
            is AutomationState.Running ->
                "${current.workflowName}: ${current.stepLabel}"

            is AutomationState.WaitingForUser ->
                "${current.workflowName}: ${current.reason}"

            is AutomationState.Completed ->
                "${current.workflowName}: ${current.summary}"

            is AutomationState.Failed ->
                "${current.workflowName} failed (${current.failedStep})"

            is AutomationState.Cancelled ->
                "${current.workflowName} cancelled"

            AutomationState.Idle -> "Ready"
        }
    }

    /**
     * Launches a workflow only if no other workflow is currently active.
     * Returns false when a session is already running (preventing duplicates).
     */
    fun startWorkflow(workflow: AutomationWorkflow): Boolean {
        synchronized(this) {
            if (activeJob?.isActive == true) {
                return false
            }
            activeWorkflowName = workflow.name
            _state.value = AutomationState.Running(workflow.name, "Starting...")
            activeJob = engineScope.launch {
                runMutex.withLock {
                    try {
                        val result = workflow.execute(
                            engine = this@AutomationEngine,
                            onProgress = { step, detail ->
                                _state.value = AutomationState.Running(workflow.name, step, detail)
                            },
                            onWaitingForUser = { reason ->
                                _state.value = AutomationState.WaitingForUser(workflow.name, reason)
                            }
                        )
                        when (result) {
                            is WorkflowResult.Success -> {
                                _state.value = AutomationState.Completed(workflow.name, result.summary)
                                logRepository?.logAutomation(
                                    workflow.name,
                                    AutomationLogEntry.OUTCOME_SUCCESS,
                                    result.summary
                                )
                            }

                            is WorkflowResult.Skipped -> {
                                _state.value = AutomationState.Completed(workflow.name, result.summary)
                                logRepository?.logAutomation(
                                    workflow.name,
                                    AutomationLogEntry.OUTCOME_SKIPPED,
                                    result.summary
                                )
                            }

                            is WorkflowResult.WaitingForUser -> {
                                _state.value = AutomationState.WaitingForUser(workflow.name, result.reason)
                                logRepository?.logAutomation(
                                    workflow.name,
                                    AutomationLogEntry.OUTCOME_NEEDS_APPROVAL,
                                    result.reason
                                )
                            }

                            is WorkflowResult.Failed -> {
                                _state.value = AutomationState.Failed(
                                    workflowName = workflow.name,
                                    failedStep = result.failedStep,
                                    reason = result.reason
                                )
                                logRepository?.logAutomation(
                                    workflow.name,
                                    AutomationLogEntry.OUTCOME_FAILED,
                                    "${result.failedStep}: ${result.reason}"
                                )
                            }
                        }
                    } catch (_: CancellationException) {
                        _state.value = AutomationState.Cancelled(workflow.name)
                        logRepository?.logAutomation(
                            workflow.name,
                            AutomationLogEntry.OUTCOME_CANCELLED,
                            "Cancelled safely by user."
                        )
                    } catch (e: Exception) {
                        val msg = e.message ?: "Unexpected automation error."
                        _state.value = AutomationState.Failed(workflow.name, "Runtime", msg)
                        logRepository?.logAutomation(
                            workflow.name,
                            AutomationLogEntry.OUTCOME_FAILED,
                            msg
                        )
                    } finally {
                        synchronized(this@AutomationEngine) {
                            activeJob = null
                            activeWorkflowName = ""
                        }
                    }
                }
            }
            return true
        }
    }

    /**
     * Safely cancels the active workflow, if any.
     */
    fun stopAutomation() {
        val jobToCancel: Job?
        val name: String
        synchronized(this) {
            jobToCancel = activeJob
            name = activeWorkflowName
        }
        if (jobToCancel != null && jobToCancel.isActive) {
            jobToCancel.cancel()
            if (name.isNotEmpty()) {
                _state.value = AutomationState.Cancelled(name)
            }
        }
    }

    fun clearFinishedState() {
        if (!isRunning()) {
            _state.value = AutomationState.Idle
        }
    }

    // --- Reusable Action Primitives (Section 8) ---

    fun openApp(packageName: String, workProfile: Boolean = false): Boolean {
        return if (workProfile) bridge.openAppInWorkProfile(packageName)
        else bridge.openApp(packageName)
    }

    fun findElement(
        textCandidates: List<String> = emptyList(),
        descCandidates: List<String> = emptyList(),
        viewIdSuffixes: List<String> = emptyList(),
        exactText: Boolean = false,
        clickableOnly: Boolean = false
    ): UiNodeRef? {
        if (textCandidates.isNotEmpty()) {
            val byText = bridge.findNodesByText(textCandidates, exactText, clickableOnly)
                .firstOrNull { it.isEnabled }
            if (byText != null) return byText
        }
        if (descCandidates.isNotEmpty()) {
            val byDesc = bridge.findNodesByContentDesc(descCandidates, clickableOnly)
                .firstOrNull { it.isEnabled }
            if (byDesc != null) return byDesc
        }
        if (viewIdSuffixes.isNotEmpty()) {
            val byId = bridge.findNodesByViewIdSuffix(viewIdSuffixes)
                .firstOrNull { it.isEnabled }
            if (byId != null) return byId
        }
        return null
    }

    fun clickElement(node: UiNodeRef): Boolean = bridge.clickNode(node)

    fun scroll(): Boolean = bridge.scrollForward()

    suspend fun waitForElement(
        timeoutMs: Long,
        textCandidates: List<String> = emptyList(),
        descCandidates: List<String> = emptyList(),
        viewIdSuffixes: List<String> = emptyList(),
        exactText: Boolean = false,
        clickableOnly: Boolean = false,
        scrollIfMissing: Boolean = false,
        maxScrolls: Int = 3
    ): UiNodeRef? {
        val deadline = System.currentTimeMillis() + timeoutMs
        var scrollsDone = 0
        while (System.currentTimeMillis() < deadline) {
            val found = findElement(
                textCandidates = textCandidates,
                descCandidates = descCandidates,
                viewIdSuffixes = viewIdSuffixes,
                exactText = exactText,
                clickableOnly = clickableOnly
            )
            if (found != null) return found

            if (scrollIfMissing && scrollsDone < maxScrolls) {
                if (scroll()) {
                    scrollsDone++
                    bridge.awaitUiEvent(900L)
                    continue
                }
            }
            val remaining = (deadline - System.currentTimeMillis()).coerceIn(100L, 1200L)
            bridge.awaitUiEvent(remaining)
        }
        return null
    }

    suspend fun waitForScreen(
        timeoutMs: Long,
        previousSignature: String? = null,
        expectedPackage: String? = null
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val pkg = bridge.activePackageName()
            val sig = bridge.currentScreenSignature()
            val pkgOk = expectedPackage == null || pkg == expectedPackage
            val sigChanged = previousSignature == null || sig != previousSignature
            if (pkgOk && sigChanged && !pkg.isNullOrEmpty()) {
                return true
            }
            val remaining = (deadline - System.currentTimeMillis()).coerceIn(100L, 1000L)
            bridge.awaitUiEvent(remaining)
        }
        return false
    }

    suspend fun verifyState(
        timeoutMs: Long,
        predicate: () -> Boolean
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return true
            val remaining = (deadline - System.currentTimeMillis()).coerceIn(100L, 1000L)
            bridge.awaitUiEvent(remaining)
        }
        return predicate()
    }

    fun returnHome(): Boolean = bridge.pressHome()
}
