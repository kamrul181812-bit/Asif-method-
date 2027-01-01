package com.example.automation.workflows

import com.example.automation.AutomationEngine
import com.example.automation.AutomationWorkflow
import com.example.automation.UiNodeRef
import com.example.automation.UiTextNormalizer
import com.example.automation.WorkflowResult
import com.example.overlay.OverlayLayoutPlanner
import kotlinx.coroutines.delay

/**
 * Resumable, event-driven state machine for Island initial setup automation.
 *
 * Flow:
 * 1. Verify Accessibility Service is connected and Island is installed.
 * 2. Launch Island ONLY if it is not already the active foreground app.
 * 3. Repeatedly inspect and classify the current screen:
 *    - Welcome (scroll needed) -> scroll primary vertical container downward in controlled increments.
 *    - First Consent button -> click ONLY after positively identifying Welcome consent (distinct from Accept & Continue).
 *    - Accept & Continue -> click ONLY on the expected Island setup screen.
 *    - Next -> click ONLY in the expected Island / provisioning flow.
 *    - System Approval / Device Admin / Lock Screen -> PAUSE without clicking security prompts and auto-resume once approved.
 *    - Loading / Provisioning -> wait event-driven with bounded timeout.
 *    - Complete / Main Island -> if no step was needed, report Skipped; otherwise run verified 15s countdown then press Home.
 *    - Unknown / Ambiguous -> wait briefly for manual progress, then stop safely without clicking unrelated controls.
 */
class IslandSetupWorkflow(
    private val countdownStepDelayMs: Long = 1_000L,
    private val maxWorkflowDurationMs: Long = 180_000L,
    private val stepWaitTimeoutMs: Long = 12_000L,
    private val approvalWaitTimeoutMs: Long = 90_000L,
    private val unknownGraceTimeoutMs: Long = 8_000L,
    private val scrollSettleTimeoutMs: Long = 900L,
    private val maxScrollsPerStage: Int = 8,
    private val maxTransitions: Int = 18
) : AutomationWorkflow {

    override val name: String = WORKFLOW_NAME

    enum class ScreenKind {
        COMPLETE,
        SYSTEM_APPROVAL,
        LOADING,
        ACCEPT_AND_CONTINUE,
        NEXT_STEP,
        FIRST_CONSENT,
        WELCOME_NEEDS_SCROLL,
        AMBIGUOUS,
        UNKNOWN
    }

    data class ScreenClassification(
        val kind: ScreenKind,
        val targetNode: UiNodeRef? = null,
        val reason: String = ""
    )

    override suspend fun execute(
        engine: AutomationEngine,
        onProgress: (step: String, detail: String) -> Unit,
        onWaitingForUser: (reason: String) -> Unit
    ): WorkflowResult {
        val bridge = engine.bridge
        val workflowDeadline = System.currentTimeMillis() + maxWorkflowDurationMs

        if (!bridge.isAccessibilityConnected()) {
            return WorkflowResult.Failed(
                failedStep = "Permission check",
                reason = "Accessibility Service is disabled. Enable Asif's Method in Accessibility settings first."
            )
        }

        if (!bridge.isAppInstalled(OverlayLayoutPlanner.ISLAND_PACKAGE)) {
            return WorkflowResult.Failed(
                failedStep = "Check Island",
                reason = "Island (${OverlayLayoutPlanner.ISLAND_PACKAGE}) is not installed on this device."
            )
        }

        // Launch Island only if it is not already the active foreground app (prevents relaunch loops).
        val initialPkg = bridge.activePackageName().orEmpty()
        val alreadyInIslandFlow = isIslandOrProvisioningPackage(initialPkg)
        if (!alreadyInIslandFlow) {
            onProgress("Opening Island", "Launching ${OverlayLayoutPlanner.ISLAND_PACKAGE}")
            if (!engine.openApp(OverlayLayoutPlanner.ISLAND_PACKAGE)) {
                return WorkflowResult.Failed(
                    failedStep = "Open Island",
                    reason = "Android could not launch Island."
                )
            }
            val launchWaitMs = remainingMs(workflowDeadline, stepWaitTimeoutMs)
            val appeared = waitForIslandForeground(bridge, launchWaitMs)
            if (!appeared) {
                val postLaunchSnapshot = inspectScreen(bridge, inActiveIslandFlow = false)
                if (postLaunchSnapshot.kind != ScreenKind.COMPLETE &&
                    postLaunchSnapshot.kind != ScreenKind.SYSTEM_APPROVAL &&
                    postLaunchSnapshot.kind != ScreenKind.ACCEPT_AND_CONTINUE &&
                    postLaunchSnapshot.kind != ScreenKind.FIRST_CONSENT &&
                    postLaunchSnapshot.kind != ScreenKind.WELCOME_NEEDS_SCROLL
                ) {
                    return WorkflowResult.Failed(
                        failedStep = "Wait for Island",
                        reason = "Island screen did not appear in time."
                    )
                }
            }
        } else {
            onProgress("Inspecting screen", "Island is already open — resuming from current step")
        }

        var performedAnyAction = false
        var sawManualProgress = false
        var awaitingAfterApproval = false
        var inActiveIslandFlow = isIslandOrProvisioningPackage(bridge.activePackageName().orEmpty())
        var scrollsUsedOnWelcome = 0
        var stalledScrollCount = 0
        var transitions = 0
        var reachedVerifiedComplete = false
        val passedStages = mutableSetOf<ScreenKind>()

        while (System.currentTimeMillis() < workflowDeadline && transitions < maxTransitions) {
            val currentPkg = bridge.activePackageName().orEmpty()
            val currentSig = bridge.currentScreenSignature()
            if (isIslandOrProvisioningPackage(currentPkg)) {
                inActiveIslandFlow = true
            }

            val classification = inspectScreen(
                bridge = bridge,
                inActiveIslandFlow = inActiveIslandFlow
            )

            when (classification.kind) {
                ScreenKind.COMPLETE -> {
                    if (!performedAnyAction && !sawManualProgress && !awaitingAfterApproval) {
                        return WorkflowResult.Skipped(
                            "Island setup appears already completed. No action repeated."
                        )
                    }
                    reachedVerifiedComplete = true
                    break
                }

                ScreenKind.SYSTEM_APPROVAL -> {
                    awaitingAfterApproval = true
                    val hint = classification.reason.ifBlank {
                        "Android system confirmation or Work Profile prompt"
                    }
                    onWaitingForUser("Waiting for you to approve: $hint")
                    val cleared = waitForScreenChange(
                        bridge = bridge,
                        previousSignature = currentSig,
                        previousPackage = currentPkg,
                        timeoutMs = remainingMs(workflowDeadline, approvalWaitTimeoutMs)
                    ) {
                        inspectScreen(bridge, inActiveIslandFlow = true).kind != ScreenKind.SYSTEM_APPROVAL
                    }
                    if (!cleared) {
                        return WorkflowResult.WaitingForUser("Waiting for you to approve: $hint")
                    }
                    sawManualProgress = true
                    awaitingAfterApproval = false
                    inActiveIslandFlow = true
                    scrollsUsedOnWelcome = 0
                    stalledScrollCount = 0
                    onProgress("Resuming", "Detected manual progress — continuing…")
                }

                ScreenKind.LOADING -> {
                    onProgress("Setting up", "Waiting for Island Work Profile provisioning to finish…")
                    val waitMs = remainingMs(workflowDeadline, scrollSettleTimeoutMs.coerceAtLeast(100L))
                    val changed = waitForScreenChange(
                        bridge = bridge,
                        previousSignature = currentSig,
                        previousPackage = currentPkg,
                        timeoutMs = waitMs
                    )
                    if (changed) {
                        scrollsUsedOnWelcome = 0
                        stalledScrollCount = 0
                    }
                }

                ScreenKind.WELCOME_NEEDS_SCROLL -> {
                    if (scrollsUsedOnWelcome >= maxScrollsPerStage) {
                        return WorkflowResult.Failed(
                            failedStep = "Welcome screen",
                            reason = "Scrolled $maxScrollsPerStage times to find the first consent button, but it did not appear. Stopped safely."
                        )
                    }
                    scrollsUsedOnWelcome++
                    onProgress(
                        "Welcome screen",
                        "Scrolling downward to reveal first consent button ($scrollsUsedOnWelcome/$maxScrollsPerStage)"
                    )
                    val scrolled = engine.scroll()
                    bridge.awaitUiEvent(remainingMs(workflowDeadline, scrollSettleTimeoutMs))

                    val afterSig = bridge.currentScreenSignature()
                    val afterClassification = inspectScreen(bridge, inActiveIslandFlow = inActiveIslandFlow)

                    if (afterClassification.kind != ScreenKind.WELCOME_NEEDS_SCROLL) {
                        stalledScrollCount = 0
                        if (afterClassification.kind == ScreenKind.FIRST_CONSENT ||
                            afterClassification.kind == ScreenKind.ACCEPT_AND_CONTINUE ||
                            afterClassification.kind == ScreenKind.NEXT_STEP
                        ) {
                            onProgress("Welcome screen", "Next step found")
                        }
                        continue
                    }

                    if (!scrolled || afterSig == currentSig) {
                        stalledScrollCount++
                        if (stalledScrollCount >= 2) {
                            // Give user a short grace window to scroll/tap manually before failing safely.
                            val manualChanged = waitForScreenChange(
                                bridge = bridge,
                                previousSignature = currentSig,
                                previousPackage = currentPkg,
                                timeoutMs = remainingMs(workflowDeadline, unknownGraceTimeoutMs)
                            )
                            if (manualChanged) {
                                sawManualProgress = true
                                stalledScrollCount = 0
                                onProgress("Resuming", "Detected manual progress — continuing…")
                                continue
                            }
                            return WorkflowResult.Failed(
                                failedStep = "Welcome screen",
                                reason = "Could not scroll further to find the first consent button. Stopped safely."
                            )
                        }
                    } else {
                        stalledScrollCount = 0
                    }
                }

                ScreenKind.FIRST_CONSENT,
                ScreenKind.ACCEPT_AND_CONTINUE,
                ScreenKind.NEXT_STEP -> {
                    val target = classification.targetNode ?: run {
                        return WorkflowResult.Failed(
                            failedStep = stageTitle(classification.kind),
                            reason = "Button reference vanished before click. Stopped safely."
                        )
                    }
                    val stageName = stageTitle(classification.kind)
                    val label = UiTextNormalizer.displayLabel(target, stageName)

                    // Guard against repeating an already-passed identical step if the screen didn't move.
                    val isRevisitAfterLaterStage = classification.kind in passedStages &&
                        passedStages.any { it != classification.kind }
                    if (classification.kind in passedStages && !isRevisitAfterLaterStage) {
                        val progressed = waitForScreenChange(
                            bridge = bridge,
                            previousSignature = currentSig,
                            previousPackage = currentPkg,
                            timeoutMs = remainingMs(workflowDeadline, unknownGraceTimeoutMs)
                        )
                        if (progressed) {
                            sawManualProgress = true
                            onProgress("Resuming", "Detected manual progress — continuing…")
                            continue
                        }
                        return WorkflowResult.Failed(
                            failedStep = stageName,
                            reason = "Screen remained on \"$label\" after previous action. Stopped safely."
                        )
                    }

                    onProgress(stageName, "Next step found — clicking \"$label\"")
                    val clicked = engine.clickElement(target)
                    if (!clicked) {
                        // Check if the user manually pressed the button at the exact same moment.
                        val changedAnyway = bridge.currentScreenSignature() != currentSig ||
                            bridge.activePackageName().orEmpty() != currentPkg
                        if (changedAnyway) {
                            sawManualProgress = true
                            passedStages.add(classification.kind)
                            transitions++
                            scrollsUsedOnWelcome = 0
                            stalledScrollCount = 0
                            onProgress("Resuming", "Detected manual progress — continuing…")
                            continue
                        }
                        return WorkflowResult.Failed(
                            failedStep = stageName,
                            reason = "Found \"$label\" but the click action was rejected."
                        )
                    }

                    performedAnyAction = true
                    passedStages.add(classification.kind)
                    transitions++
                    scrollsUsedOnWelcome = 0
                    stalledScrollCount = 0

                    onProgress("Transitioning", "Waiting for next setup screen after \"$label\"")
                    val transitioned = waitForScreenChange(
                        bridge = bridge,
                        previousSignature = currentSig,
                        previousPackage = currentPkg,
                        timeoutMs = remainingMs(workflowDeadline, stepWaitTimeoutMs)
                    )
                    if (!transitioned) {
                        val recheck = inspectScreen(bridge, inActiveIslandFlow = inActiveIslandFlow)
                        if (recheck.kind == ScreenKind.COMPLETE) {
                            reachedVerifiedComplete = true
                            break
                        }
                        if (recheck.kind == classification.kind) {
                            return WorkflowResult.Failed(
                                failedStep = stageName,
                                reason = "Screen did not change after clicking \"$label\"."
                            )
                        }
                    }
                }

                ScreenKind.AMBIGUOUS -> {
                    onWaitingForUser("Multiple matching buttons detected — waiting for your manual choice.")
                    val resolved = waitForScreenChange(
                        bridge = bridge,
                        previousSignature = currentSig,
                        previousPackage = currentPkg,
                        timeoutMs = remainingMs(workflowDeadline, unknownGraceTimeoutMs)
                    )
                    if (resolved) {
                        sawManualProgress = true
                        onProgress("Resuming", "Detected manual progress — continuing…")
                        continue
                    }
                    return WorkflowResult.Failed(
                        failedStep = "Verify button",
                        reason = classification.reason.ifBlank {
                            "Ambiguous button choices on screen. Stopped safely without clicking."
                        }
                    )
                }

                ScreenKind.UNKNOWN -> {
                    onProgress("Inspecting screen", "Waiting for recognizable Island setup screen or manual progress…")
                    val changed = waitForScreenChange(
                        bridge = bridge,
                        previousSignature = currentSig,
                        previousPackage = currentPkg,
                        timeoutMs = remainingMs(workflowDeadline, unknownGraceTimeoutMs)
                    )
                    if (changed) {
                        sawManualProgress = true
                        scrollsUsedOnWelcome = 0
                        stalledScrollCount = 0
                        onProgress("Resuming", "Detected manual progress — continuing…")
                        continue
                    }
                    return WorkflowResult.Failed(
                        failedStep = "Inspect screen",
                        reason = "Unrecognized screen detected. Stopped safely without clicking unrelated controls."
                    )
                }
            }
        }

        if (!reachedVerifiedComplete) {
            val finalCheck = inspectScreen(bridge, inActiveIslandFlow = inActiveIslandFlow)
            if (finalCheck.kind == ScreenKind.COMPLETE) {
                if (!performedAnyAction && !sawManualProgress && !awaitingAfterApproval) {
                    return WorkflowResult.Skipped(
                        "Island setup appears already completed. No action repeated."
                    )
                }
                reachedVerifiedComplete = true
            }
        }

        if (!reachedVerifiedComplete) {
            return WorkflowResult.Failed(
                failedStep = "Verify completion",
                reason = if (System.currentTimeMillis() >= workflowDeadline) {
                    "Timed out before Island setup completion could be verified."
                } else {
                    "Exceeded safe step limit before Island setup completion could be verified."
                }
            )
        }

        // Wait exactly 15 seconds after verified completion before pressing Android Home.
        val totalSeconds = (HOME_RETURN_DELAY_MS / 1000L).toInt().coerceAtLeast(1)
        for (remaining in totalSeconds downTo 1) {
            onProgress("Completed", "Returning to Home screen in ${remaining}s")
            delay(countdownStepDelayMs)
        }
        engine.returnHome()
        return WorkflowResult.Success("Island setup completed and returned to Home screen.")
    }

    /**
     * Classifies the current screen using one consistent UI snapshot so every decision
     * reflects the real active state.
     */
    internal fun inspectScreen(
        bridge: com.example.automation.AutomationUiBridge,
        inActiveIslandFlow: Boolean
    ): ScreenClassification {
        val pkg = bridge.activePackageName().orEmpty()
        val isIslandPkg = pkg == OverlayLayoutPlanner.ISLAND_PACKAGE
        val isProvPkg = isProvisioningPackage(pkg)
        val snapshotNodes = bridge.snapshotNodes().filter { it.isVisibleToUser }
        val fallbackTexts = bridge.screenAllTexts()
        val combinedTexts = buildList {
            snapshotNodes.forEach { n ->
                if (n.text.isNotBlank()) add(n.text)
                if (n.contentDescription.isNotBlank()) add(n.contentDescription)
            }
            addAll(fallbackTexts)
        }.distinct()
        val joinedNormalized = UiTextNormalizer.normalize(combinedTexts.joinToString(" "))

        // 1. Check mandatory Android security / device-admin / lock-screen / permission approvals first.
        val approvalHint = detectSystemApprovalReason(pkg, joinedNormalized)
        if (approvalHint != null) {
            return ScreenClassification(ScreenKind.SYSTEM_APPROVAL, reason = approvalHint)
        }

        // 2. Collect button candidates cleanly (never mixing Accept & Continue with First Consent).
        val candidatePool = if (snapshotNodes.isNotEmpty()) {
            snapshotNodes
        } else {
            collectFallbackNodes(bridge)
        }.filter { it.isEnabled && it.isVisibleToUser }

        val acceptContinueCandidates = deduplicateCandidates(
            candidatePool.filter { UiTextNormalizer.matchesExactLabel(it, ACCEPT_AND_CONTINUE_LABELS) }
        )
        val firstConsentCandidates = deduplicateCandidates(
            candidatePool.filter {
                !UiTextNormalizer.matchesExactLabel(it, ACCEPT_AND_CONTINUE_LABELS) &&
                    UiTextNormalizer.matchesExactLabel(it, FIRST_CONSENT_LABELS)
            }
        )
        val nextCandidates = deduplicateCandidates(
            candidatePool.filter {
                !UiTextNormalizer.matchesExactLabel(it, ACCEPT_AND_CONTINUE_LABELS) &&
                    !UiTextNormalizer.matchesExactLabel(it, FIRST_CONSENT_LABELS) &&
                    UiTextNormalizer.matchesExactLabel(it, NEXT_LABELS)
            }
        )

        val hasActionButton = acceptContinueCandidates.isNotEmpty() ||
            firstConsentCandidates.isNotEmpty() ||
            nextCandidates.isNotEmpty()

        val hasWelcomeContext = isIslandWelcomeContext(isIslandPkg, joinedNormalized)
        val inKnownContext = isIslandPkg || isProvPkg || hasWelcomeContext || inActiveIslandFlow

        // 3. Complete / main Island UI (only when no active setup/consent prompt is showing).
        if (!hasActionButton && (isIslandMainDashboard(joinedNormalized) || isSetupFinishedMessage(joinedNormalized))) {
            return ScreenClassification(ScreenKind.COMPLETE)
        }

        // 4. Loading / provisioning screen (only when no actionable button is ready).
        if (!hasActionButton && isLoadingScreen(joinedNormalized)) {
            return ScreenClassification(ScreenKind.LOADING)
        }

        // 5. Reject clearly ambiguous duplicate controls on the same screen.
        if (acceptContinueCandidates.size > 1) {
            return ScreenClassification(
                ScreenKind.AMBIGUOUS,
                reason = "Found ${acceptContinueCandidates.size} different \"Accept & Continue\" buttons."
            )
        }
        if (acceptContinueCandidates.isEmpty() && firstConsentCandidates.size > 1) {
            return ScreenClassification(
                ScreenKind.AMBIGUOUS,
                reason = "Found ${firstConsentCandidates.size} conflicting consent buttons on Welcome screen."
            )
        }
        if (acceptContinueCandidates.isEmpty() && firstConsentCandidates.isEmpty() && nextCandidates.size > 1) {
            return ScreenClassification(
                ScreenKind.AMBIGUOUS,
                reason = "Found ${nextCandidates.size} conflicting \"Next\" buttons."
            )
        }

        // 6. Explicitly prioritize "Accept & Continue" over First Consent so stages are never confused.
        if (acceptContinueCandidates.size == 1 && inKnownContext) {
            return ScreenClassification(ScreenKind.ACCEPT_AND_CONTINUE, acceptContinueCandidates.first())
        }

        // 7. Welcome screen first consent/accept button (strictly inside Island Welcome context).
        if (firstConsentCandidates.size == 1 && (hasWelcomeContext || isIslandPkg)) {
            return ScreenClassification(ScreenKind.FIRST_CONSENT, firstConsentCandidates.first())
        }

        // 8. "Next" / "Got it" / "Continue" / "Done" inside expected Island or provisioning flow.
        if (nextCandidates.size == 1 && (isIslandPkg || isProvPkg || hasWelcomeContext)) {
            return ScreenClassification(ScreenKind.NEXT_STEP, nextCandidates.first())
        }

        // 9. Welcome screen visible, first consent button not on screen yet -> scroll downward.
        if (!hasActionButton && hasWelcomeContext && !isIslandMainDashboard(joinedNormalized)) {
            return ScreenClassification(ScreenKind.WELCOME_NEEDS_SCROLL)
        }

        return ScreenClassification(ScreenKind.UNKNOWN)
    }

    private fun collectFallbackNodes(bridge: com.example.automation.AutomationUiBridge): List<UiNodeRef> {
        val allLabels = ACCEPT_AND_CONTINUE_LABELS + FIRST_CONSENT_LABELS + NEXT_LABELS
        return (bridge.findNodesByText(allLabels, exact = true, clickableOnly = false) +
            bridge.findNodesByContentDesc(allLabels, clickableOnly = false))
    }

    /**
     * Collapses parent+child duplicates that share the same normalized label (preferring
     * the directly clickable node) while preserving genuinely distinct conflicting buttons.
     */
    private fun deduplicateCandidates(nodes: List<UiNodeRef>): List<UiNodeRef> {
        if (nodes.size <= 1) return nodes
        val groupedByBounds = nodes.groupBy { it.boundsKey }
        val perBounds = groupedByBounds.values.map { group ->
            group.firstOrNull { it.isClickable } ?: group.first()
        }
        val groupedByLabel = perBounds.groupBy {
            UiTextNormalizer.normalize(it.text.ifBlank { it.contentDescription })
        }
        return if (groupedByLabel.size == 1 && perBounds.count { it.isClickable } == 1) {
            listOf(perBounds.first { it.isClickable })
        } else {
            perBounds
        }
    }

    private suspend fun waitForIslandForeground(
        bridge: com.example.automation.AutomationUiBridge,
        timeoutMs: Long
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val pkg = bridge.activePackageName().orEmpty()
            if (isIslandOrProvisioningPackage(pkg)) return true
            val slice = (deadline - System.currentTimeMillis()).coerceIn(50L, 1_000L)
            bridge.awaitUiEvent(slice)
        }
        return isIslandOrProvisioningPackage(bridge.activePackageName().orEmpty())
    }

    private suspend fun waitForScreenChange(
        bridge: com.example.automation.AutomationUiBridge,
        previousSignature: String,
        previousPackage: String,
        timeoutMs: Long,
        extraPredicate: (() -> Boolean)? = null
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val sigNow = bridge.currentScreenSignature()
            val pkgNow = bridge.activePackageName().orEmpty()
            val predicateMet = extraPredicate?.invoke() ?: (sigNow != previousSignature || pkgNow != previousPackage)
            if (predicateMet) return true
            val slice = (deadline - System.currentTimeMillis()).coerceIn(50L, 900L)
            bridge.awaitUiEvent(slice)
        }
        val sigFinal = bridge.currentScreenSignature()
        val pkgFinal = bridge.activePackageName().orEmpty()
        return extraPredicate?.invoke() ?: (sigFinal != previousSignature || pkgFinal != previousPackage)
    }

    private fun remainingMs(deadline: Long, desiredMs: Long): Long {
        val left = deadline - System.currentTimeMillis()
        return desiredMs.coerceAtMost(left.coerceAtLeast(100L))
    }

    private fun isIslandWelcomeContext(isIslandPkg: Boolean, normJoined: String): Boolean {
        if (normJoined.contains("welcome to island")) return true
        val hasWelcomeCue = WELCOME_CONTEXT_PHRASES.any { UiTextNormalizer.containsPhrase(normJoined, it) }
        if (isIslandPkg && hasWelcomeCue) return true
        return UiTextNormalizer.containsPhrase(normJoined, "island") &&
            (UiTextNormalizer.containsPhrase(normJoined, "terms") ||
                UiTextNormalizer.containsPhrase(normJoined, "privacy") ||
                UiTextNormalizer.containsPhrase(normJoined, "sandbox") ||
                UiTextNormalizer.containsPhrase(normJoined, "welcome"))
    }

    private fun isIslandMainDashboard(normJoined: String): Boolean {
        val hasMainland = UiTextNormalizer.containsPhrase(normJoined, "mainland")
        val hasIsland = UiTextNormalizer.containsPhrase(normJoined, "island")
        val hasTabMarker = UiTextNormalizer.containsPhrase(normJoined, "scope") ||
            UiTextNormalizer.containsPhrase(normJoined, "discovery") ||
            UiTextNormalizer.containsPhrase(normJoined, "clone") ||
            UiTextNormalizer.containsPhrase(normJoined, "god mode")
        return (hasMainland && hasIsland) || (hasIsland && hasTabMarker)
    }

    private fun isSetupFinishedMessage(normJoined: String): Boolean {
        return SETUP_COMPLETE_PHRASES.any { UiTextNormalizer.containsPhrase(normJoined, it) }
    }

    private fun isLoadingScreen(normJoined: String): Boolean {
        return LOADING_PHRASES.any { UiTextNormalizer.containsPhrase(normJoined, it) }
    }

    private fun detectSystemApprovalReason(pkg: String, normJoined: String): String? {
        return when {
            UiTextNormalizer.containsPhrase(normJoined, "activate this device admin") ||
                UiTextNormalizer.containsPhrase(normJoined, "device administrator") ->
                "Activate device admin prompt"

            UiTextNormalizer.containsPhrase(normJoined, "confirm your screen lock") ||
                UiTextNormalizer.containsPhrase(normJoined, "confirm screen lock") ||
                UiTextNormalizer.containsPhrase(normJoined, "enter your pin") ||
                UiTextNormalizer.containsPhrase(normJoined, "verify your pattern") ||
                UiTextNormalizer.containsPhrase(normJoined, "enter your password") ->
                "Screen lock verification"

            UiTextNormalizer.containsPhrase(normJoined, "turn on work profile") ||
                UiTextNormalizer.containsPhrase(normJoined, "create work profile") ||
                UiTextNormalizer.containsPhrase(normJoined, "set up your work profile") && isProvisioningPackage(pkg) ->
                "Android Work Profile creation prompt"

            UiTextNormalizer.containsPhrase(normJoined, "security prompt") ->
                "System security confirmation"

            pkg.contains("permissioncontroller", ignoreCase = true) &&
                (UiTextNormalizer.containsPhrase(normJoined, "allow") ||
                    UiTextNormalizer.containsPhrase(normJoined, "permission")) ->
                "Android permission dialog"

            else -> null
        }
    }

    private fun isIslandOrProvisioningPackage(pkg: String): Boolean {
        return pkg == OverlayLayoutPlanner.ISLAND_PACKAGE || isProvisioningPackage(pkg)
    }

    private fun isProvisioningPackage(pkg: String): Boolean {
        return pkg.contains("managedprovisioning", ignoreCase = true) ||
            pkg.contains("permissioncontroller", ignoreCase = true) ||
            pkg.contains("settings", ignoreCase = true)
    }

    private fun stageTitle(kind: ScreenKind): String = when (kind) {
        ScreenKind.FIRST_CONSENT -> "First consent"
        ScreenKind.ACCEPT_AND_CONTINUE -> "Accept & Continue"
        ScreenKind.NEXT_STEP -> "Next step"
        ScreenKind.WELCOME_NEEDS_SCROLL -> "Welcome screen"
        ScreenKind.SYSTEM_APPROVAL -> "Approval needed"
        ScreenKind.LOADING -> "Setting up"
        ScreenKind.COMPLETE -> "Completed"
        ScreenKind.AMBIGUOUS -> "Verify button"
        ScreenKind.UNKNOWN -> "Inspect screen"
    }

    companion object {
        const val WORKFLOW_NAME = "Island Setup"
        const val HOME_RETURN_DELAY_MS = 15_000L

        private val ACCEPT_AND_CONTINUE_LABELS = listOf(
            "Accept & continue",
            "Accept and continue",
            "Accept continue",
            "Agree & continue",
            "Agree and continue",
            "Allow & continue",
            "Allow and continue"
        )

        private val FIRST_CONSENT_LABELS = listOf(
            "Accept",
            "Agree",
            "I agree",
            "I accept",
            "Accept terms",
            "Accept & start",
            "Accept and start",
            "Get started",
            "OK"
        )

        private val NEXT_LABELS = listOf(
            "Next",
            "Continue",
            "Got it",
            "Done",
            "Finish"
        )

        private val WELCOME_CONTEXT_PHRASES = listOf(
            "welcome",
            "privacy",
            "terms",
            "terms of service",
            "sandbox",
            "isolated",
            "work profile",
            "device owner",
            "setup",
            "get started",
            "clone",
            "scroll"
        )

        private val SETUP_COMPLETE_PHRASES = listOf(
            "work profile is ready",
            "all set",
            "setup complete",
            "setup finished",
            "finish setup"
        )

        private val LOADING_PHRASES = listOf(
            "creating work profile",
            "setting up work profile",
            "setting up",
            "please wait",
            "preparing",
            "initializing",
            "configuring"
        )
    }
}
