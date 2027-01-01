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
import kotlinx.coroutines.async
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
    var homePressCount = 0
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
        clickedLabels.add(node.text.ifBlank { node.contentDescription })
        return onClick(node)
    }

    override fun setText(node: UiNodeRef, text: String): Boolean = false

    override fun scrollForward(): Boolean {
        scrollCount++
        return onScroll()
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
    override fun openPlayListingInWorkProfile(packageName: String): Boolean = false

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
        unknownTimeoutMs: Long = 120L
    ) = IslandSetupWorkflow(
        countdownStepDelayMs = 1L,
        maxWorkflowDurationMs = maxDurationMs,
        stepWaitTimeoutMs = stepTimeoutMs,
        approvalWaitTimeoutMs = approvalTimeoutMs,
        unknownGraceTimeoutMs = unknownTimeoutMs,
        scrollSettleTimeoutMs = 20L,
        maxScrollsPerStage = 5,
        maxTransitions = 15
    )

    private fun btn(
        text: String,
        desc: String = "",
        bounds: String = "100,900,400,1000",
        clickable: Boolean = true,
        enabled: Boolean = true,
        visible: Boolean = true,
        id: String = ""
    ) = UiNodeRef(
        text = text,
        contentDescription = desc,
        viewIdResourceName = id,
        className = "android.widget.Button",
        isClickable = clickable,
        isEditable = false,
        isEnabled = enabled,
        isScrollable = false,
        boundsKey = bounds,
        isVisibleToUser = visible
    )

    private fun txt(value: String, bounds: String = "0,100,500,200") = UiNodeRef(
        text = value,
        contentDescription = "",
        viewIdResourceName = "",
        className = "android.widget.TextView",
        isClickable = false,
        isEditable = false,
        isEnabled = true,
        isScrollable = false,
        boundsKey = bounds,
        isVisibleToUser = true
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
    fun welcomeScreenScrollsWhenFirstConsentIsInitiallyOffScreenAndFailsSafelyIfNeverFound() = runTest {
        val bridge = IslandFakeBridge()
        bridge.setScreen(
            sig = "welcome-top",
            texts = listOf("Welcome to Island", "Isolate apps in a sandboxed work profile. Read privacy terms."),
            uiNodes = listOf(
                txt("Welcome to Island"),
                txt("Read privacy terms below."),
                // Off-screen consent node should NOT be clicked before scrolling makes it visible.
                btn("Accept", bounds = "100,2400,400,2500", visible = false)
            )
        )
        bridge.onScroll = { true }

        val engine = AutomationEngine({ bridge })
        val result = fastWorkflow().execute(engine, { _, _ -> }, { })

        assertTrue("Expected safe failure when scroll never reveals button, got $result", result is WorkflowResult.Failed)
        assertTrue("Should have attempted scrolling on Welcome screen", bridge.scrollCount >= 1)
        assertTrue("Must not click off-screen button or unrelated control", bridge.clickedLabels.isEmpty())
        assertEquals("Must not press Home on failure", 0, bridge.homePressCount)
    }

    @Test
    fun fullFlowScrollsWelcomeThenFirstConsentThenAcceptAndContinueThenNextThen15sCountdownAndHome() = runTest {
        val bridge = IslandFakeBridge()
        val progressLogs = mutableListOf<Pair<String, String>>()
        // Start on another app to confirm Island IS launched once when not already open.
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
                    uiNodes = listOf(txt("Welcome to Island"), btn("Accept", bounds = "50,800,300,900"))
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
                        uiNodes = listOf(txt("Island setup"), btn("Accept  &  Continue!", bounds = "50,900,400,1000"))
                    )
                }

                UiTextNormalizer.equalsNormalized(node.text, "Accept & Continue") -> {
                    bridge.setScreen(
                        sig = "next-screen",
                        texts = listOf("Island setup", "Almost ready"),
                        uiNodes = listOf(txt("Island setup"), btn("Next", bounds = "50,900,400,1000")),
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

        val engine = AutomationEngine({ bridge })
        val result = fastWorkflow().execute(
            engine,
            onProgress = { step, detail -> progressLogs.add(step to detail) },
            onWaitingForUser = { }
        )

        assertTrue("Expected Success, got $result", result is WorkflowResult.Success)
        assertEquals("Island must be launched exactly once", 1, bridge.openAppCallCount)
        assertEquals("Expected 2 scrolls to reveal first consent", 2, bridge.scrollCount)
        assertEquals(
            listOf("Accept", "Accept  &  Continue!", "Next"),
            bridge.clickedLabels
        )
        assertEquals("Home must be pressed once after verified completion", 1, bridge.homePressCount)

        val countdownDetails = progressLogs
            .filter { it.first == "Completed" && it.second.startsWith("Returning to Home screen in ") }
            .map { it.second }
        assertEquals("Must count down exact 15 seconds", 15, countdownDetails.size)
        assertEquals("Returning to Home screen in 15s", countdownDetails.first())
        assertEquals("Returning to Home screen in 1s", countdownDetails.last())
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
        assertEquals("Must NOT relaunch Island if already foreground", 0, bridge.openAppCallCount)
        assertEquals(listOf("Accept & Continue"), bridge.clickedLabels)
    }

    @Test
    fun detectsManualPressOfFirstConsentWhileWaitingAndContinues() = runTest {
        val bridge = IslandFakeBridge()
        val progress = mutableListOf<String>()
        bridge.setScreen(
            sig = "welcome-consent",
            texts = listOf("Welcome to Island", "Accept"),
            uiNodes = listOf(txt("Welcome to Island"), btn("Accept"))
        )
        // Simulate user pressing First Consent manually before/during automation click.
        bridge.onClick = {
            bridge.setScreen(
                sig = "accept-continue",
                texts = listOf("Island setup", "Accept & continue"),
                uiNodes = listOf(txt("Island setup"), btn("Accept & continue"))
            )
            if (bridge.clickedLabels.size == 1) {
                false // click rejected because user beat automation to it!
            } else {
                bridge.setScreen(
                    sig = "done",
                    texts = listOf("Mainland", "Island", "Scope"),
                    uiNodes = listOf(txt("Mainland"), txt("Island"), txt("Scope"))
                )
                true
            }
        }

        val result = fastWorkflow().execute(
            AutomationEngine({ bridge }),
            onProgress = { _, detail -> progress.add(detail) },
            onWaitingForUser = { }
        )

        assertTrue("Expected Success after detecting manual consent press, got $result", result is WorkflowResult.Success)
        assertTrue(progress.any { it.contains("manual progress", ignoreCase = true) })
        assertEquals(1, bridge.homePressCount)
    }

    @Test
    fun detectsManualPressOfAcceptAndContinueWhileWaitingAndContinues() = runTest {
        val bridge = IslandFakeBridge()
        val progress = mutableListOf<String>()
        bridge.setScreen(
            sig = "accept-continue",
            texts = listOf("Island setup", "Accept & Continue"),
            uiNodes = listOf(txt("Island setup"), btn("Accept & Continue"))
        )
        var ticks = 0
        bridge.onClick = { node ->
            if (UiTextNormalizer.equalsNormalized(node.text, "Accept & Continue")) {
                bridge.setScreen(
                    sig = "next-step",
                    texts = listOf("Island setup", "Next"),
                    uiNodes = listOf(txt("Island setup"), btn("Next"))
                )
                false // simulate manual press race
            } else {
                bridge.setScreen(
                    sig = "complete",
                    texts = listOf("Work profile is ready"),
                    uiNodes = listOf(txt("Work profile is ready"))
                )
                true
            }
        }
        bridge.onAwaitEvent = {
            ticks++
            delay(5L)
            true
        }

        val result = fastWorkflow().execute(
            AutomationEngine({ bridge }),
            onProgress = { _, detail -> progress.add(detail) },
            onWaitingForUser = { }
        )

        assertTrue("Expected Success after manual Accept & Continue, got $result", result is WorkflowResult.Success)
        assertTrue(progress.any { it.contains("manual progress", ignoreCase = true) })
        assertEquals(1, bridge.homePressCount)
    }

    @Test
    fun detectsManualPressOfNextWhileWaitingAndCompletes() = runTest {
        val bridge = IslandFakeBridge()
        val progress = mutableListOf<String>()
        bridge.setScreen(
            sig = "next-step",
            texts = listOf("Island setup", "Next"),
            uiNodes = listOf(txt("Island setup"), btn("Next"))
        )
        bridge.onClick = {
            bridge.setScreen(
                sig = "complete",
                texts = listOf("Mainland", "Island", "Clone"),
                uiNodes = listOf(txt("Mainland"), txt("Island"), txt("Clone"))
            )
            false // user tapped Next manually
        }

        val result = fastWorkflow().execute(
            AutomationEngine({ bridge }),
            onProgress = { _, detail -> progress.add(detail) },
            onWaitingForUser = { }
        )

        assertTrue("Expected Success after manual Next press, got $result", result is WorkflowResult.Success)
        assertTrue(progress.any { it.contains("manual progress", ignoreCase = true) })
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
            uiNodes = listOf(
                txt("Activate this device admin"),
                btn("Activate", bounds = "100,900,400,1000")
            ),
            pkg = "com.android.settings"
        )
        var waitTicks = 0
        bridge.onAwaitEvent = {
            waitTicks++
            delay(5L)
            if (waitTicks == 2) {
                // User approves device admin -> returns directly to "Next" step (NOT Welcome!)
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
            assertEquals("Must NEVER click Activate on system approval", "Next", node.text)
            bridge.setScreen(
                sig = "complete",
                texts = listOf("Mainland", "Island", "Scope"),
                uiNodes = listOf(txt("Mainland"), txt("Island"), txt("Scope"))
            )
            true
        }

        val result = fastWorkflow().execute(
            AutomationEngine({ bridge }),
            onProgress = { _, detail -> progress.add(detail) },
            onWaitingForUser = { waitingMessages.add(it) }
        )

        assertTrue("Expected Success after resuming from approval, got $result", result is WorkflowResult.Success)
        assertTrue("Should emit waiting message telling user what to approve", waitingMessages.any { it.contains("Waiting for you to approve", ignoreCase = true) })
        assertTrue("Should emit manual progress resume status", progress.any { it.contains("manual progress", ignoreCase = true) })
        assertEquals("Should only click Next after approval", listOf("Next"), bridge.clickedLabels)
        assertEquals("Should NOT relaunch Island", 0, bridge.openAppCallCount)
        assertEquals(1, bridge.homePressCount)
    }

    @Test
    fun returnsWaitingForUserWithoutPressingHomeWhenSystemApprovalTimesOut() = runTest {
        val bridge = IslandFakeBridge()
        bridge.setScreen(
            sig = "pin-lock",
            texts = listOf("Confirm your screen lock", "Enter your PIN"),
            uiNodes = listOf(txt("Confirm your screen lock")),
            pkg = "com.android.settings"
        )

        val result = fastWorkflow(approvalTimeoutMs = 40L).execute(AutomationEngine({ bridge }), { _, _ -> }, { })
        assertTrue("Expected WaitingForUser, got $result", result is WorkflowResult.WaitingForUser)
        assertEquals(0, bridge.clickedLabels.size)
        assertEquals(0, bridge.homePressCount)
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
        assertTrue("Expected Skipped, got $result", result is WorkflowResult.Skipped)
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
        assertTrue("Expected Failed on unknown screen, got $unknownRes", unknownRes is WorkflowResult.Failed)
        assertTrue(bridge.clickedLabels.isEmpty())
        assertEquals(0, bridge.homePressCount)

        // Two distinct conflicting consent buttons on Welcome screen -> must stop safely!
        bridge.setScreen(
            sig = "ambiguous-consent",
            texts = listOf("Welcome to Island", "Accept", "Agree"),
            uiNodes = listOf(
                txt("Welcome to Island"),
                btn("Accept", bounds = "10,800,200,900"),
                btn("Agree", bounds = "250,800,450,900")
            ),
            pkg = OverlayLayoutPlanner.ISLAND_PACKAGE
        )
        val ambigRes = fastWorkflow(unknownTimeoutMs = 30L).execute(AutomationEngine({ bridge }), { _, _ -> }, { })
        assertTrue("Expected Failed on ambiguous buttons, got $ambigRes", ambigRes is WorkflowResult.Failed)
        assertTrue(bridge.clickedLabels.isEmpty())
        assertEquals(0, bridge.homePressCount)
    }

    @Test
    fun failsHonestlyWhenAccessibilityDisabledOrLaunchFails() = runTest {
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
                onProgress("Welcome screen", "Scrolling downward")
                delay(5_000L)
                return WorkflowResult.Success("Done")
            }
        }

        assertTrue(engine.startWorkflow(slowWorkflow))
        delay(20L)
        assertFalse("Second start must be rejected", engine.startWorkflow(slowWorkflow))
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
        assertTrue("Expected timeout failure, got $timeoutRes", timeoutRes is WorkflowResult.Failed)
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
        assertTrue("Workflow must respond promptly to cancellation", cancelled)
        assertEquals(0, bridge.homePressCount)
    }
}
