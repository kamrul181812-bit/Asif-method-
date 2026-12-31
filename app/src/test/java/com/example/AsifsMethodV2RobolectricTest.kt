package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.automation.AutomationEngine
import com.example.automation.AutomationUiBridge
import com.example.automation.UiNodeRef
import com.example.automation.WorkflowResult
import com.example.automation.workflows.IslandSetupWorkflow
import com.example.automation.workflows.WorkPlayStoreInstallWorkflow
import com.example.data.db.AppDatabase
import com.example.data.db.ConfiguredApplication
import com.example.data.db.InstallQueueItem
import com.example.data.repository.InstallQueueRepository
import com.example.overlay.OverlayLayoutPlanner
import com.example.util.PlayStoreUrlParser
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private class FakeAutomationBridge : AutomationUiBridge {
    var connected: Boolean = true
    var activePkg: String? = OverlayLayoutPlanner.ISLAND_PACKAGE
    var signature: String = "sig-0"
    var screenTexts: List<String> = emptyList()
    var installedApps: MutableSet<String> = mutableSetOf()
    var workInstalledApps: MutableSet<String> = mutableSetOf()
    var nodes: List<UiNodeRef> = emptyList()
    var onClickAction: (UiNodeRef) -> Boolean = { true }
    var onOpenPlayListing: (String) -> Boolean = { true }
    var onOpenWorkApp: (String) -> Boolean = { true }
    var homePressed = false
    var scrollCount = 0

    override fun isAccessibilityConnected(): Boolean = connected
    override fun activePackageName(): String? = activePkg
    override fun currentScreenSignature(): String = signature
    override fun screenAllTexts(): List<String> = screenTexts

    override fun findNodesByText(
        candidates: List<String>,
        exact: Boolean,
        clickableOnly: Boolean
    ): List<UiNodeRef> = nodes.filter { ref ->
        (!clickableOnly || ref.isClickable) &&
            candidates.any { c ->
                if (exact) ref.text.equals(c, ignoreCase = true)
                else ref.text.contains(c, ignoreCase = true)
            }
    }

    override fun findNodesByContentDesc(
        candidates: List<String>,
        clickableOnly: Boolean
    ): List<UiNodeRef> = nodes.filter { ref ->
        (!clickableOnly || ref.isClickable) &&
            candidates.any { ref.contentDescription.contains(it, ignoreCase = true) }
    }

    override fun findNodesByViewIdSuffix(suffixes: List<String>): List<UiNodeRef> =
        nodes.filter { ref -> suffixes.any { ref.viewIdResourceName.endsWith(it, ignoreCase = true) } }

    override fun findEditableInput(): UiNodeRef? = nodes.firstOrNull { it.isEditable }

    override fun clickNode(node: UiNodeRef): Boolean = onClickAction(node)
    override fun setText(node: UiNodeRef, text: String): Boolean = true
    override fun scrollForward(): Boolean {
        scrollCount++
        return false
    }

    override fun pressHome(): Boolean {
        homePressed = true
        return true
    }

    override suspend fun awaitUiEvent(timeoutMs: Long): Boolean = true
    override fun isAppInstalled(packageName: String): Boolean = packageName in installedApps
    override fun openApp(packageName: String): Boolean = packageName in installedApps
    override fun hasWorkProfile(): Boolean = true
    override fun isAppInstalledInWorkProfile(packageName: String): Boolean =
        packageName in workInstalledApps

    override fun openAppInWorkProfile(packageName: String): Boolean = onOpenWorkApp(packageName)
    override fun openPlayListingInWorkProfile(packageName: String): Boolean =
        onOpenPlayListing(packageName)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AsifsMethodV2RobolectricTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var queueRepo: InstallQueueRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        queueRepo = InstallQueueRepository(context, database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun overlayPlannerProduces1Plus1_2Plus2_3Plus3_AndPagination() {
        // 0 user apps -> 1+1 (Island above, Work Play Store below)
        val layout11 = OverlayLayoutPlanner.planPage(emptyList(), 0)
        assertEquals(1, layout11.upperSlots.size)
        assertEquals(1, layout11.lowerSlots.size)
        assertEquals(OverlayLayoutPlanner.ShortcutKind.ISLAND_SETUP, layout11.upperSlots[0].kind)
        assertEquals(OverlayLayoutPlanner.ShortcutKind.WORK_PLAY_STORE, layout11.lowerSlots[0].kind)

        // 2 user apps -> 2+2
        val twoApps = listOf(
            ConfiguredApplication("pkg.a", "A", 0),
            ConfiguredApplication("pkg.b", "B", 1)
        )
        val layout22 = OverlayLayoutPlanner.planPage(twoApps, 0)
        assertEquals(2, layout22.upperSlots.size)
        assertEquals(2, layout22.lowerSlots.size)
        assertEquals(OverlayLayoutPlanner.ShortcutKind.ISLAND_SETUP, layout22.upperSlots[0].kind)
        assertEquals("pkg.a", layout22.upperSlots[1].packageName)
        assertEquals(OverlayLayoutPlanner.ShortcutKind.WORK_PLAY_STORE, layout22.lowerSlots[0].kind)
        assertEquals("pkg.b", layout22.lowerSlots[1].packageName)

        // 4 user apps -> 3+3
        val fourApps = twoApps + listOf(
            ConfiguredApplication("pkg.c", "C", 2),
            ConfiguredApplication("pkg.d", "D", 3)
        )
        val layout33 = OverlayLayoutPlanner.planPage(fourApps, 0)
        assertEquals(3, layout33.upperSlots.size)
        assertEquals(3, layout33.lowerSlots.size)
        assertEquals(1, layout33.totalPages)

        // 5 user apps -> 2 pages, Island & Work Play Store preserved on page 2
        val fiveApps = fourApps + ConfiguredApplication("pkg.e", "E", 4)
        val page2 = OverlayLayoutPlanner.planPage(fiveApps, 1)
        assertEquals(2, page2.totalPages)
        assertEquals(OverlayLayoutPlanner.ShortcutKind.ISLAND_SETUP, page2.upperSlots[0].kind)
        assertEquals(OverlayLayoutPlanner.ShortcutKind.WORK_PLAY_STORE, page2.lowerSlots[0].kind)
        assertEquals("pkg.e", page2.upperSlots[1].packageName)
    }

    @Test
    fun playStoreUrlParserExtractsAndValidatesPackages() {
        val webUrl = PlayStoreUrlParser.parse(
            "https://play.google.com/store/apps/details?id=com.whatsapp&hl=en&gl=US"
        )
        assertTrue(webUrl.isValid)
        assertEquals("com.whatsapp", webUrl.packageName)

        val marketUrl = PlayStoreUrlParser.parse("market://details?id=org.mozilla.firefox")
        assertTrue(marketUrl.isValid)
        assertEquals("org.mozilla.firefox", marketUrl.packageName)

        val rawPkg = PlayStoreUrlParser.parse("com.superproxy.app")
        assertTrue(rawPkg.isValid)
        assertEquals("com.superproxy.app", rawPkg.packageName)

        assertFalse(PlayStoreUrlParser.parse("https://example.com/app").isValid)
        assertFalse(PlayStoreUrlParser.parse("not_a_package").isValid)
        assertFalse(PlayStoreUrlParser.parse("   ").isValid)
    }

    @Test
    fun installQueueSupportsAddDuplicateRejectAndReorder() = runTest {
        val added1 = queueRepo.addFromInput("https://play.google.com/store/apps/details?id=com.one.app")
        assertTrue(added1 is InstallQueueRepository.AddResult.Added)

        val dup = queueRepo.addFromInput("com.one.app")
        assertTrue(dup is InstallQueueRepository.AddResult.Duplicate)

        val added2 = queueRepo.addFromInput("com.two.app")
        assertTrue(added2 is InstallQueueRepository.AddResult.Added)

        val items = queueRepo.getAllItems()
        assertEquals(listOf("com.one.app", "com.two.app"), items.map { it.packageName })

        queueRepo.reorderItems(listOf(items[1].id, items[0].id))
        val reordered = queueRepo.getAllItems()
        assertEquals(listOf("com.two.app", "com.one.app"), reordered.map { it.packageName })
    }

    @Test
    fun islandWorkflowHandlesMissingPermissionNotInstalledAndAlreadyComplete() = runTest {
        val bridge = FakeAutomationBridge()
        val engine = AutomationEngine({ bridge })
        val workflow = IslandSetupWorkflow()

        // Accessibility disabled
        bridge.connected = false
        val noPerm = workflow.execute(engine, { _, _ -> }, { })
        assertTrue(noPerm is WorkflowResult.Failed)

        // Island not installed
        bridge.connected = true
        bridge.installedApps.clear()
        val notInstalled = workflow.execute(engine, { _, _ -> }, { })
        assertTrue(notInstalled is WorkflowResult.Failed)

        // Already complete
        bridge.installedApps.add(OverlayLayoutPlanner.ISLAND_PACKAGE)
        bridge.screenTexts = listOf("Mainland", "Island", "Scope")
        val complete = workflow.execute(engine, { _, _ -> }, { })
        assertTrue(complete is WorkflowResult.Skipped)
    }

    @Test
    fun workPlayWorkflowSkipsEmptyAndRecordsInstalledSkippedUnavailable() = runTest {
        val bridge = FakeAutomationBridge()
        bridge.activePkg = OverlayLayoutPlanner.PLAY_STORE_PACKAGE
        val engine = AutomationEngine({ bridge }, queueRepo)
        val workflow = WorkPlayStoreInstallWorkflow(queueRepo)

        // Empty list
        val emptyRes = workflow.execute(engine, { _, _ -> }, { })
        assertTrue(emptyRes is WorkflowResult.Skipped)

        // Multi-app list: already installed, unavailable, and verified install
        queueRepo.addFromInput("com.already.installed")
        queueRepo.addFromInput("com.not.available")
        queueRepo.addFromInput("com.to.install")
        bridge.workInstalledApps.add("com.already.installed")

        var currentPkg = ""
        bridge.onOpenPlayListing = { pkg ->
            currentPkg = pkg
            if (pkg == "com.not.available") {
                bridge.screenTexts = listOf("Item not found")
                bridge.nodes = emptyList()
            } else if (pkg == "com.to.install") {
                bridge.screenTexts = listOf("Install")
                bridge.nodes = listOf(
                    UiNodeRef("Install", "Install", "install_btn", "Button", true, false, true, false, "0,0,10,10")
                )
            }
            true
        }
        bridge.onClickAction = {
            if (currentPkg == "com.to.install") {
                bridge.workInstalledApps.add("com.to.install")
                bridge.screenTexts = listOf("Open", "Uninstall")
            }
            true
        }

        val result = workflow.execute(engine, { _, _ -> }, { })
        assertTrue(result is WorkflowResult.Success)
        val statuses = queueRepo.getAllItems().associate { it.packageName to it.status }
        assertEquals(InstallQueueItem.STATUS_SKIPPED, statuses["com.already.installed"])
        assertEquals(InstallQueueItem.STATUS_UNAVAILABLE, statuses["com.not.available"])
        assertEquals(InstallQueueItem.STATUS_INSTALLED, statuses["com.to.install"])
    }
}
