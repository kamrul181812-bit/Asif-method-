package com.example

import android.content.ComponentName
import android.content.Context
import android.os.Looper
import android.os.UserHandle
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.automation.AndroidAutomationUiBridge
import com.example.automation.AutomationEngine
import com.example.automation.AutomationUiBridge
import com.example.automation.UiNodeRef
import com.example.automation.WorkProfileGateway
import com.example.automation.WorkProfileLaunchResult
import com.example.automation.WorkProfileLauncher
import com.example.automation.WorkflowResult
import com.example.automation.workflows.WorkPlayStoreInstallWorkflow
import com.example.data.db.AppDatabase
import com.example.data.db.InstallQueueItem
import com.example.data.repository.InstallQueueRepository
import com.example.overlay.FloatingOverlayManager
import com.example.overlay.OverlayLayoutPlanner
import com.example.util.AppIconBitmapCache
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private class FakeWorkProfileGateway(
    private val personalUser: UserHandle,
    var profiles: List<UserHandle> = listOf(personalUser),
    var quietUsers: Set<UserHandle> = emptySet(),
    var activities: Map<Pair<String, UserHandle>, ComponentName> = emptyMap(),
    var throwOnLaunch: Exception? = null
) : WorkProfileGateway {
    val launched = mutableListOf<Pair<ComponentName, UserHandle>>()

    override fun getPersonalUser(): UserHandle = personalUser
    override fun getUserProfiles(): List<UserHandle> = profiles
    override fun isQuietModeEnabled(userHandle: UserHandle): Boolean = userHandle in quietUsers
    override fun findLauncherActivity(packageName: String, userHandle: UserHandle): ComponentName? =
        activities[packageName to userHandle]

    override fun startMainActivity(component: ComponentName, userHandle: UserHandle) {
        throwOnLaunch?.let { throw it }
        launched.add(component to userHandle)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkProfileAndOverlayRobolectricTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var queueRepo: InstallQueueRepository

    private val personalUser: UserHandle = UserHandle.getUserHandleForUid(0)
    private val workUser: UserHandle = UserHandle.getUserHandleForUid(100_000)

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
    fun workProfileLauncherUsesWorkUserHandleAndNeverPersonalUser() {
        val playComponent = ComponentName(
            OverlayLayoutPlanner.PLAY_STORE_PACKAGE,
            "com.android.vending.AssetBrowserActivity"
        )
        val gateway = FakeWorkProfileGateway(
            personalUser = personalUser,
            profiles = listOf(personalUser, workUser),
            activities = mapOf(
                (OverlayLayoutPlanner.PLAY_STORE_PACKAGE to personalUser) to playComponent,
                (OverlayLayoutPlanner.PLAY_STORE_PACKAGE to workUser) to playComponent
            )
        )
        val launcher = WorkProfileLauncher(gateway)

        assertTrue(launcher.hasWorkProfile())
        val result = launcher.launchInWorkProfile(OverlayLayoutPlanner.PLAY_STORE_PACKAGE)
        assertTrue("Expected Launched, got $result", result is WorkProfileLaunchResult.Launched)
        assertEquals(1, gateway.launched.size)
        assertEquals(playComponent, gateway.launched.first().first)
        assertEquals("Must launch strictly with Work UserHandle", workUser, gateway.launched.first().second)
    }

    @Test
    fun workProfileLauncherReportsExactFailuresWithoutPersonalFallback() {
        // 1. No Work Profile
        val noWorkGateway = FakeWorkProfileGateway(personalUser = personalUser, profiles = listOf(personalUser))
        val noWork = WorkProfileLauncher(noWorkGateway).launchInWorkProfile(OverlayLayoutPlanner.PLAY_STORE_PACKAGE)
        assertTrue(noWork is WorkProfileLaunchResult.NoWorkProfile)
        assertTrue(noWorkGateway.launched.isEmpty())

        // 2. Profile paused / quiet mode
        val pausedGateway = FakeWorkProfileGateway(
            personalUser = personalUser,
            profiles = listOf(personalUser, workUser),
            quietUsers = setOf(workUser)
        )
        val paused = WorkProfileLauncher(pausedGateway).launchInWorkProfile(OverlayLayoutPlanner.PLAY_STORE_PACKAGE)
        assertTrue(paused is WorkProfileLaunchResult.ProfilePaused)
        assertTrue(pausedGateway.launched.isEmpty())

        // 3. Play Store missing inside Work Profile (even though installed in personal profile!)
        val playComponent = ComponentName(
            OverlayLayoutPlanner.PLAY_STORE_PACKAGE,
            "com.android.vending.AssetBrowserActivity"
        )
        val missingGateway = FakeWorkProfileGateway(
            personalUser = personalUser,
            profiles = listOf(personalUser, workUser),
            activities = mapOf((OverlayLayoutPlanner.PLAY_STORE_PACKAGE to personalUser) to playComponent)
        )
        val missing = WorkProfileLauncher(missingGateway).launchInWorkProfile(OverlayLayoutPlanner.PLAY_STORE_PACKAGE)
        assertTrue(missing is WorkProfileLaunchResult.AppMissingInWorkProfile)
        assertTrue(missingGateway.launched.isEmpty())

        // 4. Cross-profile SecurityException
        val blockedGateway = FakeWorkProfileGateway(
            personalUser = personalUser,
            profiles = listOf(personalUser, workUser),
            activities = mapOf((OverlayLayoutPlanner.PLAY_STORE_PACKAGE to workUser) to playComponent),
            throwOnLaunch = SecurityException("Not allowed to start activity in user 10")
        )
        val blocked = WorkProfileLauncher(blockedGateway).launchInWorkProfile(OverlayLayoutPlanner.PLAY_STORE_PACKAGE)
        assertTrue(blocked is WorkProfileLaunchResult.CrossProfileBlocked)
        assertTrue(blockedGateway.launched.isEmpty())
    }

    @Test
    fun androidBridgeNeverUsesPersonalMarketIntentFallback() {
        val bridge = AndroidAutomationUiBridge(
            context,
            FakeWorkProfileGateway(personalUser = personalUser, profiles = listOf(personalUser))
        )
        @Suppress("DEPRECATION")
        assertFalse(
            "Personal-profile market:// fallback must always return false",
            bridge.openPlayListingInWorkProfile("com.whatsapp")
        )
        assertFalse(bridge.openWorkAppDetailed(OverlayLayoutPlanner.PLAY_STORE_PACKAGE).isSuccess)
    }

    @Test
    fun workPlayWorkflowFailsHonestWhenWorkProfileMissingAndNeverCallsPersonalFallback() = runTest {
        queueRepo.addFromInput("com.example.workapp")
        var personalFallbackCalled = false
        val bridge = object : AutomationUiBridge {
            override fun isAccessibilityConnected(): Boolean = true
            override fun activePackageName(): String? = "com.android.launcher"
            override fun currentScreenSignature(): String = "s"
            override fun screenAllTexts(): List<String> = emptyList()
            override fun findNodesByText(candidates: List<String>, exact: Boolean, clickableOnly: Boolean): List<UiNodeRef> = emptyList()
            override fun findNodesByContentDesc(candidates: List<String>, clickableOnly: Boolean): List<UiNodeRef> = emptyList()
            override fun findNodesByViewIdSuffix(suffixes: List<String>): List<UiNodeRef> = emptyList()
            override fun findEditableInput(): UiNodeRef? = null
            override fun clickNode(node: UiNodeRef): Boolean = false
            override fun setText(node: UiNodeRef, text: String): Boolean = false
            override fun scrollForward(): Boolean = false
            override fun pressHome(): Boolean = false
            override suspend fun awaitUiEvent(timeoutMs: Long): Boolean = true
            override fun isAppInstalled(packageName: String): Boolean = true
            override fun openApp(packageName: String): Boolean = false
            override fun hasWorkProfile(): Boolean = false
            override fun isAppInstalledInWorkProfile(packageName: String): Boolean? = null
            override fun openAppInWorkProfile(packageName: String): Boolean = false
            override fun openWorkAppDetailed(packageName: String): WorkProfileLaunchResult =
                WorkProfileLaunchResult.NoWorkProfile

            @Suppress("DEPRECATION")
            override fun openPlayListingInWorkProfile(packageName: String): Boolean {
                personalFallbackCalled = true
                return true
            }
        }

        val result = WorkPlayStoreInstallWorkflow(queueRepo).execute(
            AutomationEngine({ bridge }, queueRepo),
            { _, _ -> },
            { }
        )

        assertTrue("Expected Failed when no Work Profile exists, got $result", result is WorkflowResult.Failed)
        assertFalse("Must NEVER invoke personal-profile fallback", personalFallbackCalled)
        assertEquals(InstallQueueItem.STATUS_PENDING, queueRepo.getAllItems().first().status)
    }

    @Test
    fun overlayHasNoExtraArrowAndCentralLogoTapExpandsAndCollapsesShortcuts() {
        val manager = FloatingOverlayManager(
            context = context,
            iconCache = AppIconBitmapCache(context),
            onAppLongPressed = {},
            onIslandLongPressed = {},
            onWorkPlayLongPressed = {},
            onHubResetTapped = {},
            onPositionCommitted = { _, _ -> }
        )

        manager.show()
        shadowOf(Looper.getMainLooper()).idle()

        val rootField = FloatingOverlayManager::class.java.getDeclaredField("rootView").apply { isAccessible = true }
        val hubField = FloatingOverlayManager::class.java.getDeclaredField("hubView").apply { isAccessible = true }
        val root = rootField.get(manager) as LinearLayout
        val hub = hubField.get(manager) as View

        // Strictly 3 vertical children: top shortcuts, central hub, bottom shortcuts. No extra arrow beside hub!
        assertEquals("Overlay root must have ONLY top, hub, and bottom — no side arrow container", 3, root.childCount)
        assertTrue("Middle child must be the central hub itself", root.getChildAt(1) === hub)
        assertTrue(
            "Hub contentDescription must explain tap expand/collapse",
            hub.contentDescription.toString().contains("show or hide", ignoreCase = true)
        )
        assertFalse(manager.expandedForTest)

        // Single short tap expands shortcuts
        val down1 = MotionEvent.obtain(100L, 100L, MotionEvent.ACTION_DOWN, 50f, 50f, 0)
        val up1 = MotionEvent.obtain(100L, 180L, MotionEvent.ACTION_UP, 50f, 50f, 0)
        hub.dispatchTouchEvent(down1)
        hub.dispatchTouchEvent(up1)
        down1.recycle()
        up1.recycle()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Single tap on central logo must expand shortcuts", manager.expandedForTest)

        // Second short tap collapses shortcuts
        val down2 = MotionEvent.obtain(300L, 300L, MotionEvent.ACTION_DOWN, 50f, 50f, 0)
        val up2 = MotionEvent.obtain(300L, 370L, MotionEvent.ACTION_UP, 50f, 50f, 0)
        hub.dispatchTouchEvent(down2)
        hub.dispatchTouchEvent(up2)
        down2.recycle()
        up2.recycle()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("Second tap on central logo must collapse shortcuts", manager.expandedForTest)

        manager.hide()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
