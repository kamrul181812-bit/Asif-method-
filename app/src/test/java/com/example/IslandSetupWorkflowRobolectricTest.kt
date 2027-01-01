package com.example

import com.example.automation.AutomationEngine
import com.example.automation.AutomationUiBridge
import com.example.automation.AutomationWorkflow
import com.example.automation.UiNodeRef
import com.example.automation.UiTextNormalizer
import com.example.automation.WorkflowResult
import com.example.automation.workflows.IslandSetupWorkflow
import com.example.overlay.OverlayLayoutPlanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Scriptable in-memory AutomationUiBridge for deterministic Island state-machine tests.
 */
private class IslandFakeBridge : AutomationUiBridge {
    var connected: Boolean = true
    var activePkg: String? = OverlayLayoutPlanner.ISLAND_PACKAGE
    var signature: String = "sig-0"
    var nodes: List<UiNodeRef> = emptyList()
    var screenTexts: List<String> = emptyList()
    var installedApps: MutableSet<String> = mutableSetOf(OverlayLayoutPlanner.ISLAND_PACKAGE)

    var openAppCallCount = 0
    var openAppResult = true
    var scrollCount = 0
    var swipeCount = 0
    var homePressCount = 0
    var diagnosticCallCount = 0
    val clickedNodes = mutableListOf<UiNodeRef>()
    val clickedLabels = mutableListOf<String>()

    var onOpenApp: (String) -> Boolean = { pkg ->
        openAppCallCount++
        if (openAppResult) {
            activePkg = pkg
            true
        } else {
            false
        }
    }
    var onScroll: () -> Boolean = { false }
    var onSwipe: () -> Boolean = { false }
    var onClick: (UiNodeRef) -> Boolean = { true }
    var onAwaitEvent: suspend (Long) -> Boolean = {
        delay(5L)
        true
    }

    override fun isAccessibilityConnected(): Boolean = connected
    override fun activePackageName(): String? = activePkg
    override fun currentScreenSignature(): String = signature
    override fun screenAllTexts(): List<String> = screenTexts
    override fun snapshotNodes(): List<UiNodeRef> = nodes

    override fun findNodesByText(
        candidates: List<String>,
        exact: Boolean,
        clickableOnly: Boolean
    ): List<UiNodeRef> = nodes.filter { ref ->
        ref.isVisibleToUser && (!clickableOnly || ref.isClickable) &&
            candidates.any { c ->
                if (exact) UiTextNormalizer.equalsNormalized(ref.text, c)
                else UiTextNormalizer.containsPhrase(ref.text, c)
            }
    }

    override fun findNodesByContentDesc(
        candidates: List<String>,
        clickableOnly: Boolean
    ): List<UiNodeRef> = nodes.filter { ref ->
        ref.isVisibleToUser && (!clickableOnly || ref.isClickable) &&
            candidates.any { UiTextNormalizer.containsPhrase(ref.contentDescription, it) }
    }

    override fun findNodesByViewIdSuffix(suffixes: List<String>): List<UiNodeRef> =
        nodes.filter { ref -> suffixes.any { ref.viewIdResourceName.endsWith(it, ignoreCase = true) } }

    override fun findEditableInput(): UiNodeRef? = nodes.firstOrNull { it.isEditable }

    override fun clickNode(node: UiNodeRef): Boolean {
        clickedNodes.add(node)
        clickedLabels.add(
            node.text.ifBlank { node.contentDescription }.ifBlank {
                node.viewIdResourceName.substringAfterLast('/').ifBlank { "unlabeled:${node.className.substringAfterLast('.')}" }
            }
        )
        return onClick(node)
    }

    override fun setText(node: UiNodeRef, text: String): Boolean = false

    override fun scrollForward(): Boolean {
        scrollCount++
        return onScroll()
    }

    override fun performSafeSwipeUp(
        xFraction: Float,
        startYFraction: Float,
        endYFraction: Float,
        durationMs: Long
    ): Boolean {
        swipeCount++
        return onSwipe()
    }

    override fun diagnosticSnapshot(): String {
        diagnosticCallCount++
        return "pkg=$activePkg nodes=${nodes.size}"
    }

    override fun pressHome(): Boolean {
        homePressCount++
        return true
    }

    override suspend fun awaitUiEvent(timeoutMs: Long): Boolean = onAwaitEvent(timeoutMs)
    override fun isAppInstalled(packageName: String): Boolean = packageName in installedApps
    override fun openApp(packageName: String): Boolean = onOpenApp(packageName)
    override fun hasWorkProfile(): Boolean = false
    override fun isAppInstalledInWorkProfile(packageName: String): Boolean? = false
    override fun openAppInWorkProfile(packageName: String): Boolean = false

    fun setScreen(sig: String, texts: List<String>, uiNodes: List<UiNodeRef>, pkg: String? = activePkg) {
        signature = sig
        screenTexts = texts
        nodes = uiNodes
        activePkg = pkg
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IslandSetupWorkflowRobolectricTest {

    private fun fastWorkflow(
        maxDurationMs: Long = 10_000L,
        stepTimeoutMs: Long = 200L,
        approvalTimeoutMs: Long = 300L,
        manualWaitTimeoutMs: Long = 150L,
        unknownTimeoutMs: Long = 120L
    ) = IslandSetupWorkflow(
        countdownStepDelayMs = 1L,
        maxWorkflowDurationMs = maxDurationMs,
        stepWaitTimeoutMs = stepTimeoutMs,
        approvalWaitTimeoutMs = approvalTimeoutMs,
        manualWaitTimeoutMs = manualWaitTimeoutMs,
        unknownGraceTimeoutMs = unknownTimeoutMs,
        scrollSettleTimeoutMs = 20L,
        maxAdvanceAttempts = 5,
        maxTransitions = 15
    )

    private fun btn(
        text: String,
        desc: String = "",
        l: Int = 100,
        t: Int = 900,
        r: Int = 400,
        b: Int = 1000,
        clickable: Boolean = true,
        enabled: Boolean = true,
        visible: Boolean = true,
        id: String = "",
        cls: String = "android.widget.Button",
        parentClickable: Boolean = false
    ) = UiNodeRef(
        text = text,
        contentDescription = desc,
        viewIdResourceName = id,
        className = cls,
        isClickable = clickable,
        isEditable = false,
        isEnabled = enabled,
        isScrollable = false,
        boundsKey = "$l,$t,$r,$b",
        isVisibleToUser = visible,
        left = l,
        top = t,
        right = r,
        bottom = b,
        parentClickable = parentClickable
    )

    private fun txt(value: String, l: Int = 0, t: Int = 100, r: Int = 1080, b: Int = 200) = UiNodeRef(
        text = value,
        contentDescription = "",
        viewIdResourceName = "",
        className = "android.widget.TextView",
        isClickable = false,
        isEditable = false,
        isEnabled = true,
        isScrollable = false,
        boundsKey = "$l,$t,$r,$b",
        isVisibleToUser = true,
        left = l,
        top = t,
        right = r,
        bottom = b
    )

    @Test
    fun textNormalizerHandlesCaseWhitespacePunctuationAndAmpersand() {
        assertTrue(UiTextNormalizer.equalsNormalized("  Accept  &  Continue! ", "accept and continue"))
        assertTrue(UiTextNormalizer.equalsNormalized("ACCEPT&CONTINUE", "accept and continue"))
        assertFalse(UiTextNormalizer.equalsNormalized("Accept", "Accept & Continue"))
        assertFalse(UiTextNormalizer.containsPhrase("This app is acceptable", "accept"))
        assertTrue(UiTextNormalizer.containsPhrase("Welcome to Island!", "welcome to island"))
    }

    @Test
    fun welcomeUnlabeledBottomRightDownArrowIsDetectedAndClickedToAdvance() = runTest {
        val bridge = IslandFakeBridge()
        val downArrow = btn(
            text = "",
            desc = "",
            l = 900,
            t = 2100,
            r = 1040,
            b = 2240,
            id = "",
            cls = "android.widget.ImageButton"
        )
        bridge.setScreen(
            sig = "welcome-page-1",
            texts = listOf("Welcome to Island", "Sandbox apps in a work profile"),
            uiNodes = listOf(
                txt("Welcome to Island", 40, 200, 1040, 320),
                txt("Sandbox apps in a work profile", 40, 400, 1040, 2240),
                downArrow
            )
        )
        bridge.onClick = { node ->
            when {
                node == downArrow -> {
                    bridge.setScreen(
                        sig = "welcome-page-consent",
                        texts = listOf("Welcome to Island", "Read privacy terms"),
                        uiNodes = listOf(
                            txt("Welcome to Island", 40, 200, 1040, 320),
                            btn("Accept", l = 600, t = 2000, r = 1000, b = 2140)
                        )
                    )
                }

                UiTextNormalizer.equalsNormalized(node.text, "Accept") -> {
                    bridge.setScreen(
                        sig = "accept-continue",
                        texts = listOf("Island setup", "Accept & Continue"),
                        uiNodes = listOf(
                            txt("Island setup"),
                            btn("Accept & Continue", l = 500, t = 2000, r = 1000, b = 2140)
                        )
                    )
                }

                UiTextNormalizer.equalsNormalized(node.text, "Accept & Continue") -> {
                    bridge.setScreen(
                        sig = "complete",
                        texts = listOf("Mainland", "Island", "Scope"),
                        uiNodes = listOf(txt("Mainland"), txt("Island"), txt("Scope"))
                    )
                }
            }
            true
        }

        val result = fastWorkflow().execute(AutomationEngine({ bridge }), { _, _ -> }, { })
        assertTrue("Expected Success via unlabeled down arrow, got $result", result is WorkflowResult.Success)
        assertEquals(
            listOf("unlabeled:ImageButton", "Accept", "Accept & Continue"),
            bridge.clickedLabels
        )
        assertEquals(0, bridge.swipeCount)
        assertEquals(1, bridge.homePressCount)
    }

    @Test
    fun welcomeUsesSafeSwipeFallbackWhenDownArrowAndScrollAreUnavailable() = runTest {
        val bridge = IslandFakeBridge()
        bridge.setScreen(
            sig = "welcome-no-arrow",
            texts = listOf("Welcome to Island", "Privacy terms"),
            uiNodes = listOf(txt("Welcome to Island"), txt("Privacy terms"))
        )
        bridge.onScroll = { false }
        bridge.onSwipe = {
            bridge.setScreen(
                sig = "welcome-consent-revealed",
                texts = listOf("Welcome to Island", "Agree to continue"),
                uiNodes = listOf(txt("Welcome to Island"), btn("Agree", l = 500, t = 1900, r = 980, b = 2050))
            )
            true
        }
        bridge.onClick = {
            bridge.setScreen(
                sig = "complete",
                texts = listOf("Mainland", "Island", "Scope"),
                uiNodes = listOf(txt("Mainland"), txt("Island"), txt("Scope"))
            )
            true
        }

        val result = fastWorkflow().execute(AutomationEngine({ bridge }), { _, _ -> }, { })
        assertTrue("Expected Success after safe swipe fallback, got $result", result is WorkflowResult.Success)
        assertEquals(1, bridge.swipeCount)
        assertEquals(listOf("Agree"), bridge.clickedLabels)
        assertEquals(1, bridge.homePressCount)
    }

    @Test
    fun welcomeWaitsForManualDownArrowTapWhenNoControlWorksAndAutoResumes() = runTest {
        val bridge = IslandFakeBridge()
        val waitMessages = mutableListOf<String>()
        val progress = mutableListOf<String>()
        bridge.setScreen(
            sig = "welcome-stuck",
            texts = listOf("Welcome to Island", "Terms of service"),
            uiNodes = listOf(txt("Welcome to Island"), txt("Terms of service"))
        )
        bridge.onScroll = { false }
        bridge.onSwipe = { false }
        var ticks = 0
        bridge.onAwaitEvent = {
            ticks++
            delay(5L)
            if (ticks == 2) {
                // User manually taps Island's down arrow!
                bridge.setScreen(
                    sig = "after-manual-down-arrow",
                    texts = listOf("Island setup", "Accept & Continue"),
                    uiNodes = listOf(txt("Island setup"), btn("Accept & Continue"))
                )
            }
            true
        }
        bridge.onClick = {
            bridge.setScreen(
                sig = "complete",
                texts = listOf("Mainland", "Island", "Scope"),
                uiNodes = listOf(txt("Mainland"), txt("Island"), txt("Scope"))
            )
            true
        }

        val result = fastWorkflow().execute(
            AutomationEngine({ bridge }),
            onProgress = { _, d -> progress.add(d) },
            onWaitingForUser = { waitMessages.add(it) }
        )

        assertTrue("Expected Success after manual down-arrow tap, got $result", result is WorkflowResult.Success)
        assertTrue(waitMessages.any { it.contains("down arrow", ignoreCase = true) })
        assertTrue(progress.any { it.contains("manual progress", ignoreCase = true) })
        assertTrue("Diagnostics should be recorded when Welcome stalls", bridge.diagnosticCallCount >= 1)
        assertEquals(listOf("Accept & Continue"), bridge.clickedLabels)
        assertEquals(1, bridge.homePressCount)
    }

    @Test
    fun fullFlowScrollsWelcomeThenFirstConsentThenAcceptAndContinueThenNextThen15sCountdownAndHome() = runTest {
        val bridge = IslandFakeBridge()
        val progressSteps = mutableListOf<String>()
        bridge.setScreen(
            sig = "home",
            texts = listOf("Launcher"),
            uiNodes = emptyList(),
            pkg = "com.android.launcher"
        )
        bridge.onOpenApp = { pkg ->
            bridge.openAppCallCount++
            bridge.setScreen(
                sig = "welcome-top",
                texts = listOf("Welcome to Island", "Privacy policy and sandbox terms"),
                uiNodes = listOf(txt("Welcome to Island"), txt("Privacy policy and sandbox terms")),
                pkg = pkg
            )
            true
        }
        bridge.onScroll = {
            if (bridge.scrollCount == 1) {
                bridge.setScreen(
                    sig = "welcome-mid",
                    texts = listOf("Welcome to Island", "Work profile details"),
                    uiNodes = listOf(txt("Welcome to Island"), txt("Work profile details"))
                )
            } else {
                bridge.setScreen(
                    sig = "welcome-bottom",
                    texts = listOf("Welcome to Island", "I agree to terms"),
                    uiNodes = listOf(txt("Welcome to Island"), btn("Accept", l = 50, t = 800, r = 300, b = 900))
                )
            }
            true
        }
        bridge.onClick = { node ->
            when {
                UiTextNormalizer.equalsNormalized(node.text, "Accept") -> {
                    bridge.setScreen(
                        sig = "accept-continue-screen",
                        texts = listOf("Island setup", "Set up a work profile"),
                        uiNodes = listOf(txt("Island setup"), btn("Accept  &  Continue!", l = 50, t = 900, r = 400, b = 1000))
                    )
                }

                UiTextNormalizer.equalsNormalized(node.text, "Accept & Continue") -> {
                    bridge.setScreen(
                        sig = "next-screen",
                        texts = listOf("Island setup", "Almost ready"),
                        uiNodes = listOf(txt("Island setup"), btn("Next", l = 50, t = 900, r = 400, b = 1000)),
                        pkg = "com.android.managedprovisioning"
                    )
                }

                UiTextNormalizer.equalsNormalized(node.text, "Next") -> {
                    bridge.setScreen(
                        sig = "complete",
                        texts = listOf("Mainland", "Island", "Scope"),
                        uiNodes = listOf(txt("Mainland"), txt("Island"), txt("Scope")),
                        pkg = OverlayLayoutPlanner.ISLAND_PACKAGE
                    )
                }
            }
            true
        }

        val result = fastWorkflow().execute(
            AutomationEngine({ bridge }),
            onProgress = { step, _ -> progressSteps.add(step) },
            onWaitingForUser = { }
        )

        assertTrue("Expected Success, got $result", result is WorkflowResult.Success)
        assertEquals("Island must be launched exactly once", 1, bridge.openAppCallCount)
        assertEquals(2, bridge.scrollCount)
        assertEquals(listOf("Accept", "Accept  &  Continue!", "Next"), bridge.clickedLabels)
        assertEquals(1, bridge.homePressCount)

        val countdownSteps = progressSteps.filter { it.startsWith("Returning Home in ") }
        assertEquals("Must count down exact 15 seconds", 15, countdownSteps.size)
        assertEquals("Returning Home in 15s", countdownSteps.first())
        assertEquals("Returning Home in 1s", countdownSteps.last())
    }

    @Test
    fun doesNotRelaunchIslandWhenAlreadyInForeground() = runTest {
        val bridge = IslandFakeBridge()
        bridge.setScreen(
            sig = "accept-continue-already-open",
            texts = listOf("Island", "Accept & Continue"),
            uiNodes = listOf(txt("Island"), btn("Accept & Continue")),
            pkg = OverlayLayoutPlanner.ISLAND_PACKAGE
        )
        bridge.onClick = {
            bridge.setScreen(
                sig = "complete",
                texts = listOf("Mainland", "Island", "Discovery"),
                uiNodes = listOf(txt("Mainland"), txt("Island"), txt("Discovery"))
            )
            true
        }

        val result = fastWorkflow().execute(AutomationEngine({ bridge }), { _, _ -> }, { })
        assertTrue(result is WorkflowResult.Success)
        assertEquals(0, bridge.openAppCallCount)
        assertEquals(listOf("Accept & Continue"), bridge.clickedLabels)
    }

    @Test
    fun detectsManualCompletionOfFirstConsentAcceptContinueAndNext() = runTest {
        val bridge = IslandFakeBridge()
        val progress = mutableListOf<String>()
        bridge.setScreen(
            sig = "welcome-consent",
            texts = listOf("Welcome to Island", "Accept"),
            uiNodes = listOf(txt("Welcome to Island"), btn("Accept"))
        )
        bridge.onClick = { node ->
            when {
                UiTextNormalizer.equalsNormalized(node.text, "Accept") -> {
                    bridge.setScreen(
                        sig = "accept-continue",
                        texts = listOf("Island setup", "Accept & continue"),
                        uiNodes = listOf(txt("Island setup"), btn("Accept & continue"))
                    )
                    false // user manually tapped Accept
                }

                UiTextNormalizer.equalsNormalized(node.text, "Accept & continue") -> {
                    bridge.setScreen(
                        sig = "next-step",
                        texts = listOf("Island setup", "Next"),
                        uiNodes = listOf(txt("Island setup"), btn("Next"))
                    )
                    false // user manually tapped Accept & continue
                }

                else -> {
                    bridge.setScreen(
                        sig = "done",
                        texts = listOf("Mainland", "Island", "Scope"),
                        uiNodes = listOf(txt("Mainland"), txt("Island"), txt("Scope"))
                    )
                    false // user manually tapped Next
                }
            }
        }

        val result = fastWorkflow().execute(
            AutomationEngine({ bridge }),
            onProgress = { _, d -> progress.add(d) },
            onWaitingForUser = { }
        )

        assertTrue("Expected Success after manual taps, got $result", result is WorkflowResult.Success)
        assertTrue(progress.count { it.contains("manual progress", ignoreCase = true) } >= 3)
        assertEquals(1, bridge.homePressCount)
    }

    @Test
    fun pausesOnAndroidSystemApprovalAndResumesFromCurrentScreenAfterApproval() = runTest {
        val bridge = IslandFakeBridge()
        val waitingMessages = mutableListOf<String>()
        val progress = mutableListOf<String>()
        bridge.setScreen(
            sig = "device-admin",
            texts = listOf("Activate this device admin", "Cancel", "Activate"),
            uiNodes = listOf(txt("Activate this device admin"), btn("Activate")),
            pkg = "com.android.settings"
        )
        var waitTicks = 0
        bridge.onAwaitEvent = {
            waitTicks++
            delay(5L)
            if (waitTicks == 2) {
                bridge.setScreen(
                    sig = "post-approval-next",
                    texts = listOf("Island setup", "Next"),
                    uiNodes = listOf(txt("Island setup"), btn("Next")),
                    pkg = OverlayLayoutPlanner.ISLAND_PACKAGE
                )
            }
            true
        }
        bridge.onClick = { node ->
            assertEquals("Next", node.text)
            bridge.setScreen(
                sig = "complete",
                texts = listOf("Mainland", "Island", "Scope"),
                uiNodes = listOf(txt("Mainland"), txt("Island"), txt("Scope"))
            )
            true
        }

        val result = fastWorkflow().execute(
            AutomationEngine({ bridge }),
            onProgress = { _, d -> progress.add(d) },
            onWaitingForUser = { waitingMessages.add(it) }
        )

        assertTrue(result is WorkflowResult.Success)
        assertTrue(waitingMessages.any { it.contains("approve on your phone", ignoreCase = true) })
        assertTrue(progress.any { it.contains("manual progress", ignoreCase = true) })
        assertEquals(listOf("Next"), bridge.clickedLabels)
        assertEquals(0, bridge.openAppCallCount)
        assertEquals(1, bridge.homePressCount)
    }

    @Test
    fun skipsWhenIslandAlreadySetUpWithoutClickingOrPressingHome() = runTest {
        val bridge = IslandFakeBridge()
        bridge.setScreen(
            sig = "already-setup",
            texts = listOf("Mainland", "Island", "Scope"),
            uiNodes = listOf(txt("Mainland"), txt("Island"), txt("Scope"))
        )

        val result = fastWorkflow().execute(AutomationEngine({ bridge }), { _, _ -> }, { })
        assertTrue(result is WorkflowResult.Skipped)
        assertTrue(bridge.clickedLabels.isEmpty())
        assertEquals(0, bridge.homePressCount)
    }

    @Test
    fun stopsSafelyOnUnknownScreenAndAmbiguousButtons() = runTest {
        val bridge = IslandFakeBridge()
        bridge.setScreen(
            sig = "unknown",
            texts = listOf("Random unexpected dialog", "Delete data"),
            uiNodes = listOf(txt("Random unexpected dialog"), btn("Delete data")),
            pkg = "com.other.app"
        )
        val unknownRes = fastWorkflow(unknownTimeoutMs = 30L).execute(AutomationEngine({ bridge }), { _, _ -> }, { })
        assertTrue(unknownRes is WorkflowResult.Failed)
        assertTrue(bridge.clickedLabels.isEmpty())
        assertEquals(0, bridge.homePressCount)

        bridge.setScreen(
            sig = "ambiguous-consent",
            texts = listOf("Welcome to Island", "Accept", "Agree"),
            uiNodes = listOf(
                txt("Welcome to Island"),
                btn("Accept", l = 10, t = 800, r = 200, b = 900),
                btn("Agree", l = 250, t = 800, r = 450, b = 900)
            ),
            pkg = OverlayLayoutPlanner.ISLAND_PACKAGE
        )
        val ambigRes = fastWorkflow(unknownTimeoutMs = 30L).execute(AutomationEngine({ bridge }), { _, _ -> }, { })
        assertTrue(ambigRes is WorkflowResult.Failed)
        assertTrue(bridge.clickedLabels.isEmpty())
        assertEquals(0, bridge.homePressCount)
    }

    @Test
    fun failsHonestlyWhenAccessibilityDisconnectedOrLaunchFails() = runTest {
        val bridge = IslandFakeBridge()
        bridge.connected = false
        val disabledRes = fastWorkflow().execute(AutomationEngine({ bridge }), { _, _ -> }, { })
        assertTrue(disabledRes is WorkflowResult.Failed)
        assertEquals(0, bridge.homePressCount)

        bridge.connected = true
        bridge.activePkg = "com.android.launcher"
        bridge.openAppResult = false
        val launchFailRes = fastWorkflow().execute(AutomationEngine({ bridge }), { _, _ -> }, { })
        assertTrue(launchFailRes is WorkflowResult.Failed)
        assertEquals(1, bridge.openAppCallCount)
        assertEquals(0, bridge.homePressCount)
    }

    @Test
    fun duplicateLongPressDoesNotStartSecondJobAndReportsLiveStatus() = runTest {
        val bridge = IslandFakeBridge()
        val engine = AutomationEngine({ bridge })
        val slowWorkflow = object : AutomationWorkflow {
            override val name = IslandSetupWorkflow.WORKFLOW_NAME
            override suspend fun execute(
                engine: AutomationEngine,
                onProgress: (step: String, detail: String) -> Unit,
                onWaitingForUser: (reason: String) -> Unit
            ): WorkflowResult {
                onProgress("Moving down", "Tapping Welcome control")
                delay(5_000L)
                return WorkflowResult.Success("Done")
            }
        }

        assertTrue(engine.startWorkflow(slowWorkflow))
        delay(20L)
        assertFalse(engine.startWorkflow(slowWorkflow))
        assertTrue(engine.currentStatusSummary().contains("Island Setup"))
        engine.stopAutomation()
    }

    @Test
    fun handlesTimeoutAndCancellationWithoutPressingHome() = runTest {
        val bridge = IslandFakeBridge()
        bridge.setScreen(
            sig = "loading-forever",
            texts = listOf("Creating work profile", "Please wait"),
            uiNodes = listOf(txt("Creating work profile"))
        )
        val timeoutRes = fastWorkflow(maxDurationMs = 60L).execute(AutomationEngine({ bridge }), { _, _ -> }, { })
        assertTrue(timeoutRes is WorkflowResult.Failed)
        assertEquals(0, bridge.homePressCount)

        var cancelled = false
        val job = launch {
            try {
                fastWorkflow(maxDurationMs = 5_000L).execute(AutomationEngine({ bridge }), { _, _ -> }, { })
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            }
        }
        delay(25L)
        job.cancel()
        job.join()
        assertTrue(cancelled)
        assertEquals(0, bridge.homePressCount)
    }
}
