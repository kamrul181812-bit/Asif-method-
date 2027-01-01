package com.example.automation.workflows

import com.example.automation.AutomationEngine
import com.example.automation.AutomationWorkflow
import com.example.automation.WorkflowResult
import com.example.overlay.OverlayLayoutPlanner
import kotlinx.coroutines.delay

/**
 * Reusable workflow definition for automating Island initial setup steps.
 *
 * Behaviour:
 * - Verifies Accessibility Service is enabled and Island is installed.
 * - Detects already-completed setup so it does not repeat setup.
 * - Uses Accessibility node matching (text/content description/resource IDs) — no fixed coordinates.
 * - Scrolls when "Accept & continue" is off-screen.
 * - Waits for screen transitions and clicks "Next" when shown.
 * - Pauses cleanly when system/Work Profile confirmations require user approval.
 * - Waits 10 seconds after verified completion and returns to the Android Home Screen.
 */
class IslandSetupWorkflow : AutomationWorkflow {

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

        if (!bridge.isAppInstalled(OverlayLayoutPlanner.ISLAND_PACKAGE)) {
            return WorkflowResult.Failed(
                failedStep = "Check Island",
                reason = "Island (${OverlayLayoutPlanner.ISLAND_PACKAGE}) is not installed on this device."
            )
        }

        onProgress("Opening Island", "Launching ${OverlayLayoutPlanner.ISLAND_PACKAGE}")
        if (!engine.openApp(OverlayLayoutPlanner.ISLAND_PACKAGE)) {
            return WorkflowResult.Failed(
                failedStep = "Open Island",
                reason = "Android could not launch Island."
            )
        }

        val opened = engine.waitForScreen(
            timeoutMs = 8_000L,
            expectedPackage = OverlayLayoutPlanner.ISLAND_PACKAGE
        )
        if (!opened) {
            // Allow system/managed-provisioning screen if it launched directly.
            val currentPkg = bridge.activePackageName().orEmpty()
            if (!isProvisioningPackage(currentPkg) && !isIslandAlreadyComplete(bridge.screenAllTexts())) {
                return WorkflowResult.Failed(
                    failedStep = "Wait for Island",
                    reason = "Island screen did not appear in time."
                )
            }
        }

        // Check if Island setup is already completed.
        if (isIslandAlreadyComplete(bridge.screenAllTexts())) {
            return WorkflowResult.Skipped("Island setup appears already completed. No action repeated.")
        }

        // Step 1: Find and click "Accept & continue" (scrolling if needed).
        onProgress("Accept & continue", "Scanning screen for setup prompt")
        val preAcceptSignature = bridge.currentScreenSignature()
        val acceptBtn = engine.waitForElement(
            timeoutMs = 10_000L,
            textCandidates = ACCEPT_LABELS,
            descCandidates = ACCEPT_LABELS,
            scrollIfMissing = true,
            maxScrolls = 4
        )

        if (acceptBtn == null) {
            // Re-check completion in case Island finished loading into its main dashboard.
            if (isIslandAlreadyComplete(bridge.screenAllTexts())) {
                return WorkflowResult.Skipped("Island setup is already complete.")
            }
            if (requiresSystemApproval(bridge.screenAllTexts())) {
                onWaitingForUser("Approve the system confirmation screen to continue Island setup.")
                val cleared = engine.verifyState(timeoutMs = 45_000L) {
                    !requiresSystemApproval(bridge.screenAllTexts())
                }
                if (!cleared) {
                    return WorkflowResult.WaitingForUser("Waiting for your approval on the system prompt.")
                }
            } else {
                return WorkflowResult.Failed(
                    failedStep = "Accept & continue",
                    reason = "Could not find \"Accept & continue\" button. Stopped safely without clicking unrelated controls."
                )
            }
        } else {
            if (!engine.clickElement(acceptBtn)) {
                return WorkflowResult.Failed(
                    failedStep = "Accept & continue",
                    reason = "Found \"Accept & continue\" but click was rejected by the screen."
                )
            }
            onProgress("Transitioning", "Waiting for next setup screen")
            val transitioned = engine.waitForScreen(
                timeoutMs = 12_000L,
                previousSignature = preAcceptSignature
            )
            if (!transitioned) {
                return WorkflowResult.Failed(
                    failedStep = "Transition check",
                    reason = "Screen did not change after clicking \"Accept & continue\"."
                )
            }
        }

        // Step 2: Advance through "Next" / "Continue" screens while handling loading & system approvals.
        var nextClicks = 0
        val maxNextSteps = 5
        var reachedComplete = false

        while (nextClicks < maxNextSteps) {
            val texts = bridge.screenAllTexts()

            if (isIslandAlreadyComplete(texts) || isSetupFinishedScreen(texts)) {
                reachedComplete = true
                break
            }

            if (requiresSystemApproval(texts)) {
                onWaitingForUser("System confirmation required. Please approve it to continue.")
                val approved = engine.verifyState(timeoutMs = 60_000L) {
                    !requiresSystemApproval(bridge.screenAllTexts())
                }
                if (!approved) {
                    return WorkflowResult.WaitingForUser("Paused for mandatory Android Work Profile confirmation.")
                }
                continue
            }

            if (isLoadingScreen(texts)) {
                onProgress("Setting up", "Waiting for Work Profile setup to finish loading")
                engine.bridge.awaitUiEvent(2_500L)
                continue
            }

            val nextBtn = engine.waitForElement(
                timeoutMs = 10_000L,
                textCandidates = NEXT_LABELS,
                descCandidates = NEXT_LABELS,
                scrollIfMissing = true,
                maxScrolls = 2
            )

            if (nextBtn != null) {
                val beforeNextSig = bridge.currentScreenSignature()
                onProgress("Advancing setup", "Clicking \"${nextBtn.text.ifBlank { "Next" }}\"")
                if (engine.clickElement(nextBtn)) {
                    nextClicks++
                    engine.waitForScreen(timeoutMs = 12_000L, previousSignature = beforeNextSig)
                } else {
                    return WorkflowResult.Failed(
                        failedStep = "Click Next",
                        reason = "Could not click the \"Next\" button."
                    )
                }
            } else {
                // Re-check whether setup landed cleanly on completion or main Island UI.
                if (isIslandAlreadyComplete(bridge.screenAllTexts()) || isSetupFinishedScreen(bridge.screenAllTexts())) {
                    reachedComplete = true
                }
                break
            }
        }

        if (!reachedComplete) {
            val finalTexts = bridge.screenAllTexts()
            if (isIslandAlreadyComplete(finalTexts) || isSetupFinishedScreen(finalTexts)) {
                reachedComplete = true
            }
        }

        if (!reachedComplete) {
            return WorkflowResult.Failed(
                failedStep = "Verify completion",
                reason = "Could not verify Island setup finished. Please inspect the current screen."
            )
        }

        // Wait 10 seconds after verified completion, then return to Android Home Screen.
        val totalSeconds = (HOME_RETURN_DELAY_MS / 1000L).toInt().coerceAtLeast(1)
        for (remaining in totalSeconds downTo 1) {
            onProgress("Completed", "Returning to Home screen in ${remaining}s")
            delay(1_000L)
        }
        engine.returnHome()
        return WorkflowResult.Success("Island setup completed and returned to Home screen.")
    }

    private fun isIslandAlreadyComplete(texts: List<String>): Boolean {
        val joined = texts.joinToString(" ").lowercase()
        val hasSetupPrompt = ACCEPT_LABELS.any { joined.contains(it.lowercase()) }
        if (hasSetupPrompt) return false
        val hasMainland = joined.contains("mainland")
        val hasIslandTab = joined.contains("island")
        val hasScope = joined.contains("scope") || joined.contains("discovery") || joined.contains("clone")
        return (hasMainland && hasIslandTab) || (hasIslandTab && hasScope)
    }

    private fun isSetupFinishedScreen(texts: List<String>): Boolean {
        val joined = texts.joinToString(" ").lowercase()
        return joined.contains("work profile is ready") ||
            joined.contains("all set") ||
            joined.contains("setup complete") ||
            joined.contains("finish setup")
    }

    private fun isLoadingScreen(texts: List<String>): Boolean {
        val joined = texts.joinToString(" ").lowercase()
        return joined.contains("setting up") ||
            joined.contains("creating work profile") ||
            joined.contains("please wait") ||
            joined.contains("preparing")
    }

    private fun requiresSystemApproval(texts: List<String>): Boolean {
        val joined = texts.joinToString(" ").lowercase()
        return joined.contains("activate this device admin") ||
            joined.contains("confirm your screen lock") ||
            joined.contains("confirm screen lock") ||
            joined.contains("enter your pin") ||
            joined.contains("verify your pattern") ||
            joined.contains("turn on work profile") ||
            joined.contains("security prompt")
    }

    private fun isProvisioningPackage(pkg: String): Boolean {
        return pkg.contains("managedprovisioning", ignoreCase = true) ||
            pkg.contains("permissioncontroller", ignoreCase = true) ||
            pkg.contains("settings", ignoreCase = true)
    }

    companion object {
        const val WORKFLOW_NAME = "Island Setup"
        const val HOME_RETURN_DELAY_MS = 10_000L

        private val ACCEPT_LABELS = listOf(
            "Accept & continue",
            "Accept and continue",
            "Accept"
        )
        private val NEXT_LABELS = listOf(
            "Next",
            "Continue",
            "Got it",
            "Done"
        )
    }
}
