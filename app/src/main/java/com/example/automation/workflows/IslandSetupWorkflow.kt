package com.example.automation.workflows

import com.example.automation.AutomationEngine
import com.example.automation.AutomationUiBridge
import com.example.automation.AutomationWorkflow
import com.example.automation.UiNodeRef
import com.example.automation.UiTextNormalizer
import com.example.automation.WorkflowResult
import com.example.overlay.OverlayLayoutPlanner
import kotlinx.coroutines.delay

/**
 * State-driven, resumable workflow for Island initial setup automation.
 *
 * Key design guarantees:
 * - Launches Island ONLY when it is not already the active foreground app (never relaunches on steps).
 * - On Island's Welcome screen, detects the bottom-right DOWN-arrow control by view ID,
 *   contentDescription/text, or unlabeled bottom-right icon metadata (never guessed tap coordinates).
 * - Falls back safely to ACTION_SCROLL_DOWN/FORWARD and then bounded dispatchGesture swipe up
 *   over the Welcome content area if the down-arrow node is not exposed.
 * - Detects manual progress at every stage (Welcome down-arrow, First consent, Accept & Continue,
 *   Next, Android system approval) and resumes automatically from the current screen.
 * - Never clicks security-sensitive Android approval prompts; pauses cleanly for user approval.
 * - Records privacy-safe UI structure diagnostics (never passwords or editable text) on stall/failure.
 * - Waits 15 seconds with a visible countdown and presses Home ONLY after verified completion.
 */
class IslandSetupWorkflow(
    private val countdownStepDelayMs: Long = 1_000L,
    private val maxWorkflowDurationMs: Long = 180_000L,
    private val stepWaitTimeoutMs: Long = 12_000L,
    private val approvalWaitTimeoutMs: Long = 90_000L,
    private val manualWaitTimeoutMs: Long = 20_000L,
    private val unknownGraceTimeoutMs: Long = 8_000L,
    private val scrollSettleTimeoutMs: Long = 900L,
    private val maxAdvanceAttempts: Int = 8,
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
        WELCOME_ADVANCE,
        AMBIGUOUS,
        UNKNOWN
    }

    data class ScreenClassification(
        val kind: ScreenKind,
        val targetNode: UiNodeRef? = null,
        val reason: String = "",
        val pageFingerprint: String = ""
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
                reason = "Accessibility Service is disabled or disconnected. Open Android Settings > Accessibility > Asif's Method Assistant, turn it ON, and wait a second before retrying."
            )
        }

        if (!bridge.isAppInstalled(OverlayLayoutPlanner.ISLAND_PACKAGE)) {
            return WorkflowResult.Failed(
                failedStep = "Check Island",
                reason = "Island (${OverlayLayoutPlanner.ISLAND_PACKAGE}) is not installed on this device."
            )
        }

        val initialPkg = bridge.activePackageName().orEmpty()
        if (!isIslandOrProvisioningPackage(initialPkg)) {
            onProgress("Opening Island", "Launching ${OverlayLayoutPlanner.ISLAND_PACKAGE}")
            if (!engine.openApp(OverlayLayoutPlanner.ISLAND_PACKAGE)) {
                return WorkflowResult.Failed(
                    failedStep = "Opening Island",
                    reason = "Android could not launch Island."
                )
            }
            val appeared = waitForIslandForeground(
                bridge = bridge,
                timeoutMs = remainingMs(workflowDeadline, stepWaitTimeoutMs)
            )
            if (!appeared) {
                val postLaunch = inspectScreen(bridge, inActiveIslandFlow = false)
                if (postLaunch.kind == ScreenKind.UNKNOWN) {
                    bridge.diagnosticSnapshot()
                    return WorkflowResult.Failed(
                        failedStep = "Opening Island",
                        reason = "Island did not become the active foreground window in time."
                    )
                }
            }
        } else {
            onProgress("Reading Welcome screen", "Island is already open — inspecting current state")
        }

        var performedAnyAction = false
        var sawManualProgress = false
        var awaitingAfterApproval = false
        var inActiveIslandFlow = isIslandOrProvisioningPackage(bridge.activePackageName().orEmpty())
        var advanceAttempts = 0
        var stalledAdvanceAttempts = 0
        var swipeAttempts = 0
        var transitions = 0
        var reachedVerifiedComplete = false
        var loggedWelcomeDiag = false
        val passedStages = mutableSetOf<ScreenKind>()

        while (System.currentTimeMillis() < workflowDeadline && transitions < maxTransitions) {
            val currentPkg = bridge.activePackageName().orEmpty()
            val currentSig = bridge.currentScreenSignature()
            if (isIslandOrProvisioningPackage(currentPkg)) {
                inActiveIslandFlow = true
            }

            val classification = inspectScreen(bridge, inActiveIslandFlow)
            val beforeFingerprint = "$currentPkg|$currentSig|${classification.pageFingerprint}"

            when (classification.kind) {
                ScreenKind.COMPLETE -> {
                    onProgress("Verifying completion", "Island main screen verified")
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
                    passedStages.add(ScreenKind.FIRST_CONSENT)
                    passedStages.add(ScreenKind.ACCEPT_AND_CONTINUE)
                    val hint = classification.reason.ifBlank {
                        "Android Work Profile or security confirmation"
                    }
                    onWaitingForUser("Waiting for Android approval — Please approve on your phone: $hint")
                    val cleared = waitForScreenChange(
                        bridge = bridge,
                        beforeFingerprint = beforeFingerprint,
                        beforePackage = currentPkg,
                        timeoutMs = remainingMs(workflowDeadline, approvalWaitTimeoutMs)
                    ) {
                        inspectScreen(bridge, inActiveIslandFlow = true).kind != ScreenKind.SYSTEM_APPROVAL
                    }
                    if (!cleared) {
                        return WorkflowResult.WaitingForUser(
                            "Waiting for Android approval — Please approve on your phone: $hint"
                        )
                    }
                    sawManualProgress = true
                    awaitingAfterApproval = false
                    inActiveIslandFlow = true
                    advanceAttempts = 0
                    stalledAdvanceAttempts = 0
                    swipeAttempts = 0
                    onProgress("Resuming", "Detected manual progress — continuing…")
                }

                ScreenKind.LOADING -> {
                    onProgress("Provisioning", "Waiting for Island Work Profile setup to finish…")
                    val changed = waitForScreenChange(
                        bridge = bridge,
                        beforeFingerprint = beforeFingerprint,
                        beforePackage = currentPkg,
                        timeoutMs = remainingMs(workflowDeadline, scrollSettleTimeoutMs.coerceAtLeast(100L))
                    )
                    if (changed) {
                        advanceAttempts = 0
                        stalledAdvanceAttempts = 0
                    }
                }

                ScreenKind.WELCOME_ADVANCE -> {
                    if (!loggedWelcomeDiag) {
                        loggedWelcomeDiag = true
                        bridge.diagnosticSnapshot()
                    }
                    onProgress("Reading Welcome screen", "Looking for down arrow or consent button")

                    if (advanceAttempts >= maxAdvanceAttempts) {
                        bridge.diagnosticSnapshot()
                        onWaitingForUser(
                            "Waiting for your tap — Tap the bottom-right down arrow in Island, or press Resume after advancing."
                        )
                        val manualMoved = waitForScreenChange(
                            bridge = bridge,
                            beforeFingerprint = beforeFingerprint,
                            beforePackage = currentPkg,
                            timeoutMs = remainingMs(workflowDeadline, manualWaitTimeoutMs)
                        )
                        if (manualMoved) {
                            sawManualProgress = true
                            advanceAttempts = 0
                            stalledAdvanceAttempts = 0
                            swipeAttempts = 0
                            onProgress("Resuming", "Detected manual progress — continuing…")
                            continue
                        }
                        return WorkflowResult.WaitingForUser(
                            "Waiting for your tap — Could not reach the first consent button automatically. Tap the down arrow in Island, then tap Resume."
                        )
                    }

                    advanceAttempts++
                    val downArrow = classification.targetNode
                    var advanced = false
                    var triedAnyMethod = false

                    // Strategy 1: Click actual bottom-right down-arrow node via Accessibility ACTION_CLICK.
                    if (downArrow != null) {
                        triedAnyMethod = true
                        val arrowLabel = downArrow.contentDescription
                            .ifBlank { downArrow.viewIdResourceName.substringAfterLast('/') }
                            .ifBlank { "down arrow" }
                        onProgress("Moving down", "Tapping Welcome control ($arrowLabel)")
                        val clicked = engine.clickElement(downArrow)
                        if (clicked) {
                            performedAnyAction = true
                        }
                        advanced = waitForScreenChange(
                            bridge = bridge,
                            beforeFingerprint = beforeFingerprint,
                            beforePackage = currentPkg,
                            timeoutMs = remainingMs(workflowDeadline, scrollSettleTimeoutMs)
                        )
                    }

                    // Strategy 2: Accessible container scroll forward/down.
                    if (!advanced) {
                        val scrolled = engine.scroll()
                        if (scrolled) {
                            triedAnyMethod = true
                            onProgress("Moving down", "Scrolling Welcome content downward ($advanceAttempts/$maxAdvanceAttempts)")
                            performedAnyAction = true
                            advanced = waitForScreenChange(
                                bridge = bridge,
                                beforeFingerprint = beforeFingerprint,
                                beforePackage = currentPkg,
                                timeoutMs = remainingMs(workflowDeadline, scrollSettleTimeoutMs)
                            )
                        }
                    }

                    // Strategy 3: Bounded Accessibility gesture swipe up on Welcome content area.
                    if (!advanced && swipeAttempts < MAX_GESTURE_SWIPES) {
                        swipeAttempts++
                        val swiped = bridge.performSafeSwipeUp()
                        if (swiped) {
                            triedAnyMethod = true
                            onProgress("Moving down", "Swiping Welcome page downward ($swipeAttempts/$MAX_GESTURE_SWIPES)")
                            performedAnyAction = true
                            advanced = waitForScreenChange(
                                bridge = bridge,
                                beforeFingerprint = beforeFingerprint,
                                beforePackage = currentPkg,
                                timeoutMs = remainingMs(workflowDeadline, scrollSettleTimeoutMs)
                            )
                        }
                    }

                    // Always re-scan fresh hierarchy even if no Accessibility event fired.
                    val recheck = inspectScreen(bridge, inActiveIslandFlow = inActiveIslandFlow)
                    if (recheck.kind != ScreenKind.WELCOME_ADVANCE) {
                        stalledAdvanceAttempts = 0
                        swipeAttempts = 0
                        if (recheck.kind == ScreenKind.FIRST_CONSENT ||
                            recheck.kind == ScreenKind.ACCEPT_AND_CONTINUE ||
                            recheck.kind == ScreenKind.NEXT_STEP
                        ) {
                            onProgress(stageTitle(recheck.kind), "Next step found")
                        }
                        continue
                    }

                    if (!advanced) {
                        stalledAdvanceAttempts++
                        if (!triedAnyMethod || stalledAdvanceAttempts >= 2) {
                            bridge.diagnosticSnapshot()
                            onWaitingForUser(
                                "Waiting for your tap — Tap the down arrow at bottom-right of Island's Welcome screen."
                            )
                            val userAdvanced = waitForScreenChange(
                                bridge = bridge,
                                beforeFingerprint = beforeFingerprint,
                                beforePackage = currentPkg,
                                timeoutMs = remainingMs(workflowDeadline, manualWaitTimeoutMs)
                            )
                            if (userAdvanced) {
                                sawManualProgress = true
                                stalledAdvanceAttempts = 0
                                swipeAttempts = 0
                                onProgress("Resuming", "Detected manual progress — continuing…")
                                continue
                            }
                            return WorkflowResult.WaitingForUser(
                                "Waiting for your tap — Island's Welcome page did not expose a usable scroll control. Tap the down arrow manually, then tap Resume."
                            )
                        }
                    } else {
                        stalledAdvanceAttempts = 0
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

                    // Mark earlier stages implicitly completed when user manually jumped ahead.
                    markEarlierStagesPassed(classification.kind, passedStages)

                    onProgress(stageName, "Clicking \"$label\"")
                    val clicked = engine.clickElement(target)
                    if (!clicked) {
                        // User may have tapped this control at the exact same moment.
                        val afterPkg = bridge.activePackageName().orEmpty()
                        val afterCheck = inspectScreen(bridge, inActiveIslandFlow = inActiveIslandFlow)
                        val afterFp = "$afterPkg|${bridge.currentScreenSignature()}|${afterCheck.pageFingerprint}"
                        if (afterFp != beforeFingerprint || afterPkg != currentPkg) {
                            sawManualProgress = true
                            passedStages.add(classification.kind)
                            transitions++
                            advanceAttempts = 0
                            stalledAdvanceAttempts = 0
                            swipeAttempts = 0
                            onProgress("Resuming", "Detected manual progress — continuing…")
                            continue
                        }
                        bridge.diagnosticSnapshot()
                        return WorkflowResult.Failed(
                            failedStep = stageName,
                            reason = "Found \"$label\" but the click action was rejected."
                        )
                    }

                    performedAnyAction = true
                    passedStages.add(classification.kind)
                    transitions++
                    advanceAttempts = 0
                    stalledAdvanceAttempts = 0
                    swipeAttempts = 0

                    val transitioned = waitForScreenChange(
                        bridge = bridge,
                        beforeFingerprint = beforeFingerprint,
                        beforePackage = currentPkg,
                        timeoutMs = remainingMs(workflowDeadline, stepWaitTimeoutMs)
                    )
                    if (!transitioned) {
                        val recheck = inspectScreen(bridge, inActiveIslandFlow = inActiveIslandFlow)
                        if (recheck.kind == ScreenKind.COMPLETE) {
                            reachedVerifiedComplete = true
                            break
                        }
                        if (recheck.kind == classification.kind) {
                            // Give user a chance to tap it manually before failing.
                            onWaitingForUser("Waiting for your tap — Tap \"$label\" in Island to continue.")
                            val manualMoved = waitForScreenChange(
                                bridge = bridge,
                                beforeFingerprint = beforeFingerprint,
                                beforePackage = currentPkg,
                                timeoutMs = remainingMs(workflowDeadline, unknownGraceTimeoutMs)
                            )
                            if (manualMoved) {
                                sawManualProgress = true
                                onProgress("Resuming", "Detected manual progress — continuing…")
                                continue
                            }
                            bridge.diagnosticSnapshot()
                            return WorkflowResult.Failed(
                                failedStep = stageName,
                                reason = "Screen did not change after clicking \"$label\"."
                            )
                        }
                    }
                }

                ScreenKind.AMBIGUOUS -> {
                    bridge.diagnosticSnapshot()
                    onWaitingForUser("Waiting for your tap — Multiple matching buttons found; please choose manually.")
                    val resolved = waitForScreenChange(
                        bridge = bridge,
                        beforeFingerprint = beforeFingerprint,
                        beforePackage = currentPkg,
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
                            "Ambiguous controls on screen. Stopped safely without clicking."
                        }
                    )
                }

                ScreenKind.UNKNOWN -> {
                    onProgress("Verifying completion", "Waiting for recognizable Island screen or manual progress…")
                    val changed = waitForScreenChange(
                        bridge = bridge,
                        beforeFingerprint = beforeFingerprint,
                        beforePackage = currentPkg,
                        timeoutMs = remainingMs(workflowDeadline, unknownGraceTimeoutMs)
                    )
                    if (changed) {
                        sawManualProgress = true
                        advanceAttempts = 0
                        stalledAdvanceAttempts = 0
                        swipeAttempts = 0
                        onProgress("Resuming", "Detected manual progress — continuing…")
                        continue
                    }
                    bridge.diagnosticSnapshot()
                    return WorkflowResult.Failed(
                        failedStep = "Inspect screen",
                        reason = "Unrecognized screen detected. Stopped safely without clicking unrelated controls. Check Diagnostics in Permissions or press Resume after advancing."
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
            bridge.diagnosticSnapshot()
            return WorkflowResult.Failed(
                failedStep = "Verifying completion",
                reason = if (System.currentTimeMillis() >= workflowDeadline) {
                    "Timed out before Island setup completion could be verified."
                } else {
                    "Exceeded safe step limit before Island setup completion could be verified."
                }
            )
        }

        // Exact 15-second visible countdown before returning Home — ONLY after verified completion.
        val totalSeconds = (HOME_RETURN_DELAY_MS / 1000L).toInt().coerceAtLeast(1)
        for (remaining in totalSeconds downTo 1) {
            onProgress("Returning Home in ${remaining}s", "Island setup verified complete")
            delay(countdownStepDelayMs)
        }
        engine.returnHome()
        return WorkflowResult.Success("Island setup completed and returned to Home screen.")
    }

    /**
     * Classifies the CURRENT active screen using one consistent UI snapshot so every decision
     * reflects the real foreground state (including manual advances).
     */
    internal fun inspectScreen(
        bridge: AutomationUiBridge,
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
        val pageFingerprint = buildPageFingerprint(pkg, snapshotNodes, combinedTexts)

        // 1. Android security / device-admin / lock-screen / permission confirmations take priority.
        val approvalHint = detectSystemApprovalReason(pkg, joinedNormalized)
        if (approvalHint != null) {
            return ScreenClassification(
                ScreenKind.SYSTEM_APPROVAL,
                reason = approvalHint,
                pageFingerprint = pageFingerprint
            )
        }

        // 2. Gather enabled visible candidates (never confusing Accept & Continue with First Consent).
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
            return ScreenClassification(ScreenKind.COMPLETE, pageFingerprint = pageFingerprint)
        }

        // 4. Provisioning / loading screen (only when no actionable button is ready).
        if (!hasActionButton && isLoadingScreen(joinedNormalized)) {
            return ScreenClassification(ScreenKind.LOADING, pageFingerprint = pageFingerprint)
        }

        // 5. Reject genuinely ambiguous duplicate text buttons.
        if (acceptContinueCandidates.size > 1) {
            return ScreenClassification(
                ScreenKind.AMBIGUOUS,
                reason = "Found ${acceptContinueCandidates.size} different \"Accept & Continue\" buttons.",
                pageFingerprint = pageFingerprint
            )
        }
        if (acceptContinueCandidates.isEmpty() && firstConsentCandidates.size > 1) {
            return ScreenClassification(
                ScreenKind.AMBIGUOUS,
                reason = "Found ${firstConsentCandidates.size} conflicting consent buttons on Welcome screen.",
                pageFingerprint = pageFingerprint
            )
        }
        if (acceptContinueCandidates.isEmpty() && firstConsentCandidates.isEmpty() && nextCandidates.size > 1) {
            return ScreenClassification(
                ScreenKind.AMBIGUOUS,
                reason = "Found ${nextCandidates.size} conflicting \"Next\" buttons.",
                pageFingerprint = pageFingerprint
            )
        }

        // 6. Strictly prioritize "Accept & Continue" over First Consent.
        if (acceptContinueCandidates.size == 1 && inKnownContext) {
            return ScreenClassification(
                ScreenKind.ACCEPT_AND_CONTINUE,
                acceptContinueCandidates.first(),
                pageFingerprint = pageFingerprint
            )
        }

        // 7. Welcome screen first consent/accept button.
        if (firstConsentCandidates.size == 1 && (hasWelcomeContext || isIslandPkg)) {
            return ScreenClassification(
                ScreenKind.FIRST_CONSENT,
                firstConsentCandidates.first(),
                pageFingerprint = pageFingerprint
            )
        }

        // 8. "Next" / "Got it" / "Continue" / "Done" inside expected Island or provisioning flow.
        if (nextCandidates.size == 1 && (isIslandPkg || isProvPkg || hasWelcomeContext)) {
            return ScreenClassification(
                ScreenKind.NEXT_STEP,
                nextCandidates.first(),
                pageFingerprint = pageFingerprint
            )
        }

        // 9. Welcome page where consent isn't visible yet -> look for the bottom-right down-arrow control!
        if (!hasActionButton && hasWelcomeContext && !isIslandMainDashboard(joinedNormalized)) {
            val downArrow = findWelcomeDownArrow(snapshotNodes)
            return ScreenClassification(
                kind = ScreenKind.WELCOME_ADVANCE,
                targetNode = downArrow,
                reason = if (downArrow != null) "Welcome down-arrow found" else "Welcome page needs scroll/swipe",
                pageFingerprint = pageFingerprint
            )
        }

        // 10. Island package showing a scrollable/intro screen with an explicit down-arrow even if prose is minimal.
        if (!hasActionButton && isIslandPkg && !isIslandMainDashboard(joinedNormalized)) {
            val downArrow = findWelcomeDownArrow(snapshotNodes)
            if (downArrow != null) {
                return ScreenClassification(
                    kind = ScreenKind.WELCOME_ADVANCE,
                    targetNode = downArrow,
                    reason = "Island intro down-arrow found",
                    pageFingerprint = pageFingerprint
                )
            }
        }

        return ScreenClassification(ScreenKind.UNKNOWN, pageFingerprint = pageFingerprint)
    }

    /**
     * Finds the circled bottom-right DOWN-arrow / chevron control on Island's Welcome page.
     *
     * Priority:
     * 1. Explicit view ID resource name (next, forward, scroll_down, down, arrow_down, more).
     * 2. Accessible contentDescription/text (scroll down, down arrow, next page, forward, more).
     * 3. Unlabeled clickable/parentClickable ImageButton/ImageView/Button positioned in the
     *    bottom-right strip of the current visible hierarchy (bounds computed dynamically).
     */
    internal fun findWelcomeDownArrow(nodes: List<UiNodeRef>): UiNodeRef? {
        val eligible = nodes.filter { node ->
            node.isVisibleToUser && node.isEnabled && (node.isClickable || node.parentClickable) &&
                !isExcludedArrowLabel(node)
        }
        if (eligible.isEmpty()) return null

        // Priority 1: Resource ID match (never accepts skip/back/prev/close/accept&continue).
        val byId = eligible.filter { node ->
            val idSuffix = node.viewIdResourceName.substringAfterLast('/').lowercase()
            idSuffix.isNotEmpty() && DOWN_ARROW_ID_TOKENS.any { token ->
                idSuffix == token || idSuffix.endsWith("_$token") || idSuffix.contains(token)
            }
        }
        if (byId.size == 1) return byId.first()
        if (byId.size > 1) return pickBottomRightMost(byId)

        // Priority 2: Content description / short label match.
        val byDesc = eligible.filter { node ->
            val normDesc = UiTextNormalizer.normalize(node.contentDescription)
            val normText = UiTextNormalizer.normalize(node.text)
            DOWN_ARROW_DESC_LABELS.any { label ->
                normDesc == label || normText == label ||
                    (normDesc.isNotEmpty() && UiTextNormalizer.containsPhrase(normDesc, label))
            }
        }
        if (byDesc.size == 1) return byDesc.first()
        if (byDesc.size > 1) return pickBottomRightMost(byDesc)

        // Priority 3: Unlabeled ImageButton / ImageView / Button strictly in bottom-right corner.
        val withBounds = nodes.filter { it.hasValidBounds }
        val maxRight = withBounds.maxOfOrNull { it.right } ?: return null
        val maxBottom = withBounds.maxOfOrNull { it.bottom } ?: return null
        if (maxRight < 300 || maxBottom < 400) return null

        val cornerCandidates = eligible.filter { node ->
            if (!node.hasValidBounds) return@filter false
            val isUnlabeled = node.text.isBlank() && node.contentDescription.isBlank()
            val cls = node.className
            val isIconClass = cls.contains("ImageButton", ignoreCase = true) ||
                cls.contains("ImageView", ignoreCase = true) ||
                cls.endsWith("Button", ignoreCase = true) ||
                node.parentClickable
            val isReasonableIconSize = node.width <= (maxRight * 0.35f) &&
                node.height <= (maxBottom * 0.20f)
            val inBottomRight = node.centerX >= (maxRight * 0.62f) &&
                node.centerY >= (maxBottom * 0.72f)
            isUnlabeled && isIconClass && isReasonableIconSize && inBottomRight
        }

        if (cornerCandidates.isEmpty()) return null
        // Collapse parent+child icon wrappers sharing nearly the same center before checking ambiguity.
        val uniqueByArea = cornerCandidates
            .groupBy { "${it.centerX / 24},${it.centerY / 24}" }
            .values
            .map { group -> group.firstOrNull { it.isClickable } ?: group.first() }
        return if (uniqueByArea.size == 1) uniqueByArea.first() else null
    }

    private fun pickBottomRightMost(candidates: List<UiNodeRef>): UiNodeRef {
        return candidates.maxWith(
            compareBy<UiNodeRef> { it.isClickable }
                .thenBy { if (it.hasValidBounds) it.centerY else 0 }
                .thenBy { if (it.hasValidBounds) it.centerX else 0 }
        )
    }

    private fun isExcludedArrowLabel(node: UiNodeRef): Boolean {
        val combined = UiTextNormalizer.normalize(
            "${node.text} ${node.contentDescription} ${node.viewIdResourceName.substringAfterLast('/')}"
        )
        return EXCLUDED_ARROW_TOKENS.any { token ->
            combined == token || UiTextNormalizer.containsPhrase(combined, token)
        }
    }

    private fun buildPageFingerprint(
        pkg: String,
        nodes: List<UiNodeRef>,
        texts: List<String>
    ): String {
        val textKey = texts.take(18).joinToString("|") { UiTextNormalizer.normalize(it) }
        val boundsKey = nodes.take(12).joinToString(";") { it.boundsKey }
        return "$pkg#${nodes.size}#$textKey#$boundsKey"
    }

    private fun markEarlierStagesPassed(kind: ScreenKind, passedStages: MutableSet<ScreenKind>) {
        when (kind) {
            ScreenKind.FIRST_CONSENT -> passedStages.add(ScreenKind.WELCOME_ADVANCE)
            ScreenKind.ACCEPT_AND_CONTINUE -> {
                passedStages.add(ScreenKind.WELCOME_ADVANCE)
                passedStages.add(ScreenKind.FIRST_CONSENT)
            }

            ScreenKind.NEXT_STEP -> {
                passedStages.add(ScreenKind.WELCOME_ADVANCE)
                passedStages.add(ScreenKind.FIRST_CONSENT)
                passedStages.add(ScreenKind.ACCEPT_AND_CONTINUE)
            }

            else -> Unit
        }
    }

    private fun collectFallbackNodes(bridge: AutomationUiBridge): List<UiNodeRef> {
        val allLabels = ACCEPT_AND_CONTINUE_LABELS + FIRST_CONSENT_LABELS + NEXT_LABELS
        return (bridge.findNodesByText(allLabels, exact = true, clickableOnly = false) +
            bridge.findNodesByContentDesc(allLabels, clickableOnly = false))
    }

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
        bridge: AutomationUiBridge,
        timeoutMs: Long
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val pkg = bridge.activePackageName().orEmpty()
            if (isIslandOrProvisioningPackage(pkg)) return true
            val slice = (deadline - System.currentTimeMillis()).coerceIn(40L, 900L)
            bridge.awaitUiEvent(slice)
        }
        return isIslandOrProvisioningPackage(bridge.activePackageName().orEmpty())
    }

    private suspend fun waitForScreenChange(
        bridge: AutomationUiBridge,
        beforeFingerprint: String,
        beforePackage: String,
        timeoutMs: Long,
        extraPredicate: (() -> Boolean)? = null
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val pkgNow = bridge.activePackageName().orEmpty()
            val sigNow = bridge.currentScreenSignature()
            val checkNow = inspectScreen(bridge, inActiveIslandFlow = isIslandOrProvisioningPackage(pkgNow))
            val fpNow = "$pkgNow|$sigNow|${checkNow.pageFingerprint}"
            val changed = extraPredicate?.invoke() ?: (fpNow != beforeFingerprint || pkgNow != beforePackage)
            if (changed) return true
            val slice = (deadline - System.currentTimeMillis()).coerceIn(40L, 700L)
            bridge.awaitUiEvent(slice)
        }
        val pkgFinal = bridge.activePackageName().orEmpty()
        val sigFinal = bridge.currentScreenSignature()
        val checkFinal = inspectScreen(bridge, inActiveIslandFlow = isIslandOrProvisioningPackage(pkgFinal))
        val fpFinal = "$pkgFinal|$sigFinal|${checkFinal.pageFingerprint}"
        return extraPredicate?.invoke() ?: (fpFinal != beforeFingerprint || pkgFinal != beforePackage)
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
                (UiTextNormalizer.containsPhrase(normJoined, "set up your work profile") && isProvisioningPackage(pkg)) ->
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
        ScreenKind.NEXT_STEP -> "Next"
        ScreenKind.WELCOME_ADVANCE -> "Moving down"
        ScreenKind.SYSTEM_APPROVAL -> "Waiting for Android approval"
        ScreenKind.LOADING -> "Provisioning"
        ScreenKind.COMPLETE -> "Verifying completion"
        ScreenKind.AMBIGUOUS -> "Verify button"
        ScreenKind.UNKNOWN -> "Inspect screen"
    }

    companion object {
        const val WORKFLOW_NAME = "Island Setup"
        const val HOME_RETURN_DELAY_MS = 15_000L
        private const val MAX_GESTURE_SWIPES = 4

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

        private val DOWN_ARROW_ID_TOKENS = listOf(
            "next",
            "forward",
            "scroll_down",
            "arrow_down",
            "down_arrow",
            "down",
            "more",
            "bottom_next",
            "intro_next",
            "indicator_next",
            "action_next",
            "fab"
        )

        private val DOWN_ARROW_DESC_LABELS = listOf(
            "scroll down",
            "down arrow",
            "move down",
            "page down",
            "down",
            "next page",
            "next slide",
            "forward",
            "more",
            "see more",
            "continue down"
        )

        private val EXCLUDED_ARROW_TOKENS = listOf(
            "back",
            "previous",
            "prev",
            "skip",
            "close",
            "cancel",
            "dismiss",
            "decline",
            "exit",
            "accept and continue"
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
