package com.example.automation

/**
 * Lightweight snapshot of an Accessibility UI element safe for cross-thread workflow inspection.
 * Never leaks recycled AccessibilityNodeInfo references outside the AccessibilityService.
 */
data class UiNodeRef(
    val text: String,
    val contentDescription: String,
    val viewIdResourceName: String,
    val className: String,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isEnabled: Boolean,
    val isScrollable: Boolean,
    val boundsKey: String,
    val isVisibleToUser: Boolean = true
)

/**
 * Observable live status of the single shared AutomationEngine.
 */
sealed interface AutomationState {
    data object Idle : AutomationState

    data class Running(
        val workflowName: String,
        val stepLabel: String,
        val detail: String = ""
    ) : AutomationState

    data class WaitingForUser(
        val workflowName: String,
        val reason: String
    ) : AutomationState

    data class Completed(
        val workflowName: String,
        val summary: String
    ) : AutomationState

    data class Failed(
        val workflowName: String,
        val failedStep: String,
        val reason: String
    ) : AutomationState

    data class Cancelled(
        val workflowName: String
    ) : AutomationState
}

/**
 * Result returned by an automation workflow execution.
 */
sealed class WorkflowResult {
    data class Success(val summary: String) : WorkflowResult()
    data class Skipped(val summary: String) : WorkflowResult()
    data class WaitingForUser(val reason: String) : WorkflowResult()
    data class Failed(val failedStep: String, val reason: String) : WorkflowResult()
}

/**
 * Abstraction over Android UI automation APIs (AccessibilityService + LauncherApps).
 * Allows workflow logic to stay modular and thoroughly unit-testable on the JVM.
 */
interface AutomationUiBridge {
    fun isAccessibilityConnected(): Boolean
    fun activePackageName(): String?
    fun currentScreenSignature(): String
    fun screenAllTexts(): List<String>

    /**
     * Returns a lightweight snapshot of the current active window's UI nodes collected in
     * one bounded traversal so workflows classify screens from a consistent tree state.
     */
    fun snapshotNodes(): List<UiNodeRef> = emptyList()

    fun findNodesByText(
        candidates: List<String>,
        exact: Boolean = false,
        clickableOnly: Boolean = false
    ): List<UiNodeRef>

    fun findNodesByContentDesc(
        candidates: List<String>,
        clickableOnly: Boolean = false
    ): List<UiNodeRef>

    fun findNodesByViewIdSuffix(suffixes: List<String>): List<UiNodeRef>
    fun findEditableInput(): UiNodeRef?

    fun clickNode(node: UiNodeRef): Boolean
    fun setText(node: UiNodeRef, text: String): Boolean
    fun scrollForward(): Boolean
    fun pressHome(): Boolean

    suspend fun awaitUiEvent(timeoutMs: Long): Boolean

    fun isAppInstalled(packageName: String): Boolean
    fun openApp(packageName: String): Boolean
    fun hasWorkProfile(): Boolean
    fun isAppInstalledInWorkProfile(packageName: String): Boolean?
    fun openAppInWorkProfile(packageName: String): Boolean
    fun openPlayListingInWorkProfile(packageName: String): Boolean
}

/**
 * Modular workflow definition executed by AutomationEngine.
 */
interface AutomationWorkflow {
    val name: String
    suspend fun execute(
        engine: AutomationEngine,
        onProgress: (step: String, detail: String) -> Unit,
        onWaitingForUser: (reason: String) -> Unit
    ): WorkflowResult
}
