package com.example.automation.workflows

import com.example.automation.AutomationEngine
import com.example.automation.AutomationWorkflow
import com.example.automation.WorkflowResult
import com.example.data.db.InstallQueueItem
import com.example.data.repository.InstallQueueRepository
import com.example.overlay.OverlayLayoutPlanner

/**
 * Reusable workflow definition for sequential Work Profile Play Store installation.
 *
 * Behaviour & safety rules:
 * - Never claims an app was installed without verified Play Store UI or LauncherApps state.
 * - Skips apps already installed in the Work Profile.
 * - Handles invalid, unavailable, incompatible, or approval-gated apps safely.
 * - Records every outcome persistently in install_queue_items.
 */
class WorkPlayStoreInstallWorkflow(
    private val queueRepository: InstallQueueRepository
) : AutomationWorkflow {

    override val name: String = WORKFLOW_NAME

    override suspend fun execute(
        engine: AutomationEngine,
        onProgress: (step: String, detail: String) -> Unit,
        onWaitingForUser: (reason: String) -> Unit
    ): WorkflowResult {
        val bridge = engine.bridge
        if (!bridge.isAccessibilityConnected()) {
            return WorkflowResult.Failed(
                failedStep = "Permission check",
                reason = "Accessibility Service is disabled. Enable it in Permissions first."
            )
        }

        val queue = queueRepository.getAllItems()
        if (queue.isEmpty()) {
            return WorkflowResult.Skipped("App installation list is empty. Add apps in Install Manager first.")
        }

        onProgress("Opening Work Play Store", "${queue.size} app(s) queued")
        val openedWorkStore = engine.openApp(
            packageName = OverlayLayoutPlanner.PLAY_STORE_PACKAGE,
            workProfile = true
        )
        if (!openedWorkStore) {
            return WorkflowResult.Failed(
                failedStep = "Open Work Play Store",
                reason = "Could not open Play Store in the Island Work Profile. Make sure the Work Profile is created and unlocked."
            )
        }

        engine.waitForScreen(
            timeoutMs = 8_000L,
            expectedPackage = OverlayLayoutPlanner.PLAY_STORE_PACKAGE
        )

        var installedCount = 0
        var skippedCount = 0
        var failedCount = 0

        for ((index, item) in queue.withIndex()) {
            val stepLabel = "App ${index + 1}/${queue.size}"
            if (!item.isValidPackage) {
                queueRepository.updateItemStatus(
                    item.id,
                    InstallQueueItem.STATUS_UNAVAILABLE,
                    "Invalid package identifier."
                )
                failedCount++
                continue
            }

            // Skip if already verified installed inside the Work Profile.
            val workInstalled = bridge.isAppInstalledInWorkProfile(item.packageName)
            if (workInstalled == true) {
                queueRepository.updateItemStatus(
                    item.id,
                    InstallQueueItem.STATUS_SKIPPED,
                    "Already installed in Work Profile."
                )
                skippedCount++
                continue
            }

            onProgress(stepLabel, "Opening ${item.displayName}")
            val openedListing = bridge.openPlayListingInWorkProfile(item.packageName)
            if (!openedListing) {
                // Fall back to searching inside the active Play Store window.
                val searched = searchPlayStoreForPackage(engine, item.packageName)
                if (!searched) {
                    queueRepository.updateItemStatus(
                        item.id,
                        InstallQueueItem.STATUS_FAILED,
                        "Could not open or search Play Store for ${item.packageName}."
                    )
                    failedCount++
                    continue
                }
            }

            engine.waitForScreen(
                timeoutMs = 8_000L,
                expectedPackage = OverlayLayoutPlanner.PLAY_STORE_PACKAGE
            )

            // Wait briefly for Play Store listing buttons or error text via UI events.
            val stateNode = engine.waitForElement(
                timeoutMs = 10_000L,
                textCandidates = INSTALL_LABELS + ALREADY_INSTALLED_LABELS + UNAVAILABLE_LABELS,
                descCandidates = INSTALL_LABELS + ALREADY_INSTALLED_LABELS
            )

            val screenTextJoined = bridge.screenAllTexts().joinToString(" ").lowercase()

            when {
                UNAVAILABLE_LABELS.any { screenTextJoined.contains(it.lowercase()) } -> {
                    queueRepository.updateItemStatus(
                        item.id,
                        InstallQueueItem.STATUS_UNAVAILABLE,
                        "Listing unavailable or incompatible on this device."
                    )
                    failedCount++
                }

                isAlreadyInstalledOnListing(screenTextJoined) -> {
                    queueRepository.updateItemStatus(
                        item.id,
                        InstallQueueItem.STATUS_SKIPPED,
                        "Already installed (verified on Play listing)."
                    )
                    skippedCount++
                }

                stateNode != null && INSTALL_LABELS.any {
                    stateNode.text.equals(it, ignoreCase = true) ||
                        stateNode.contentDescription.equals(it, ignoreCase = true)
                } -> {
                    onProgress(stepLabel, "Installing ${item.displayName}")
                    val clicked = engine.clickElement(stateNode)
                    if (!clicked) {
                        queueRepository.updateItemStatus(
                            item.id,
                            InstallQueueItem.STATUS_FAILED,
                            "Install button could not be clicked."
                        )
                        failedCount++
                        continue
                    }

                    // Check if Play Store requires manual approval (sign-in, age, payment, permissions).
                    val approvalNeeded = engine.verifyState(timeoutMs = 4_000L) {
                        val txt = bridge.screenAllTexts().joinToString(" ").lowercase()
                        APPROVAL_LABELS.any { txt.contains(it.lowercase()) }
                    }
                    if (approvalNeeded) {
                        onWaitingForUser("Play Store requires approval for ${item.displayName}. Please confirm.")
                        queueRepository.updateItemStatus(
                            item.id,
                            InstallQueueItem.STATUS_NEEDS_APPROVAL,
                            "Paused for Play Store user confirmation."
                        )
                        val cleared = engine.verifyState(timeoutMs = 45_000L) {
                            val txt = bridge.screenAllTexts().joinToString(" ").lowercase()
                            APPROVAL_LABELS.none { txt.contains(it.lowercase()) }
                        }
                        if (!cleared) {
                            return WorkflowResult.WaitingForUser(
                                "Paused on ${item.displayName} waiting for Play Store confirmation."
                            )
                        }
                    }

                    // Verify installation finished (NEVER claim installed without verification).
                    onProgress(stepLabel, "Verifying ${item.displayName} installation")
                    val verifiedInstalled = engine.verifyState(timeoutMs = INSTALL_VERIFY_TIMEOUT_MS) {
                        val workCheck = bridge.isAppInstalledInWorkProfile(item.packageName)
                        if (workCheck == true) return@verifyState true
                        val txt = bridge.screenAllTexts().joinToString(" ").lowercase()
                        isAlreadyInstalledOnListing(txt)
                    }

                    if (verifiedInstalled) {
                        queueRepository.updateItemStatus(
                            item.id,
                            InstallQueueItem.STATUS_INSTALLED,
                            "Verified installed in Work Profile."
                        )
                        installedCount++
                    } else {
                        queueRepository.updateItemStatus(
                            item.id,
                            InstallQueueItem.STATUS_FAILED,
                            "Installation not confirmed before timeout."
                        )
                        failedCount++
                    }
                }

                else -> {
                    queueRepository.updateItemStatus(
                        item.id,
                        InstallQueueItem.STATUS_UNAVAILABLE,
                        "Could not verify listing or Install button safely."
                    )
                    failedCount++
                }
            }
        }

        val summary = "Installed: $installedCount, Skipped: $skippedCount, Failed/Unavailable: $failedCount"
        return WorkflowResult.Success(summary)
    }

    private suspend fun searchPlayStoreForPackage(
        engine: AutomationEngine,
        packageName: String
    ): Boolean {
        val bridge = engine.bridge
        val searchTrigger = engine.waitForElement(
            timeoutMs = 6_000L,
            textCandidates = listOf("Search", "Search apps"),
            descCandidates = listOf("Search", "Search Google Play")
        ) ?: return false
        if (!engine.clickElement(searchTrigger)) return false

        val editable = engine.verifyState(timeoutMs = 4_000L) {
            bridge.findEditableInput() != null
        }
        if (!editable) return false
        val input = bridge.findEditableInput() ?: return false
        if (!bridge.setText(input, packageName)) return false

        // Require an exact package name mention in the visible listing or results before continuing.
        return engine.verifyState(timeoutMs = 6_000L) {
            val texts = bridge.screenAllTexts().joinToString(" ")
            texts.contains(packageName, ignoreCase = true)
        }
    }

    private fun isAlreadyInstalledOnListing(screenTextLower: String): Boolean {
        val hasOpen = screenTextLower.contains("open") &&
            (screenTextLower.contains("uninstall") || screenTextLower.contains("update"))
        return hasOpen || screenTextLower.contains("installed")
    }

    companion object {
        const val WORKFLOW_NAME = "Work Play Store Install"
        const val INSTALL_VERIFY_TIMEOUT_MS = 180_000L

        private val INSTALL_LABELS = listOf("Install", "Get")
        private val ALREADY_INSTALLED_LABELS = listOf("Open", "Uninstall")
        private val UNAVAILABLE_LABELS = listOf(
            "isn't compatible",
            "not compatible",
            "not available",
            "item not found",
            "we're sorry",
            "try again"
        )
        private val APPROVAL_LABELS = listOf(
            "sign in",
            "complete account setup",
            "verify it's you",
            "ask parent",
            "accept",
            "buy"
        )
    }
}
