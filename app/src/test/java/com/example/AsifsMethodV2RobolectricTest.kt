package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.automation.AutomationEngine
import com.example.automation.AutomationUiBridge
import com.example.automation.AutomationWorkflow
import com.example.automation.UiNodeRef
import com.example.automation.WorkflowResult
import com.example.automation.workflows.IslandSetupWorkflow
import com.example.automation.workflows.WorkPlayStoreInstallWorkflow
import com.example.data.db.AppDatabase
import com.example.data.db.ConfiguredApplication
import com.example.data.db.DatabaseMigrations
import com.example.data.db.InstallQueueItem
import com.example.data.repository.AppDataRepository
import com.example.data.repository.InstallQueueRepository
import com.example.overlay.OverlayLayoutPlanner
import com.example.security.ValueCipher
import com.example.util.PlayStoreUrlParser
import kotlinx.coroutines.delay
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

private class TestPassthroughCipher : ValueCipher {
    override fun encrypt(plaintext: String): String = "enc:$plaintext"
    override fun decrypt(ciphertext: String): String = ciphertext.removePrefix("enc:")
}

private class FakeAutomationBridge : AutomationUiBridge {
    var connected: Boolean = true
    var activePkg: String? = OverlayLayoutPlanner.ISLAND_PACKAGE
    var signature: String = "sig-0"
    var screenTexts: List<String> = emptyList()
    var installedApps: MutableSet<String> = mutableSetOf()
    var workInstalledApps: MutableSet<String> = mutableSetOf()
    var separateWorkProfile: Boolean = true
    var nodes: List<UiNodeRef> = emptyList()
    var onClickAction: (UiNodeRef) -> Boolean = { true }
    var onOpenPlayListing: (String) -> Boolean = { true }
    var onOpenWorkApp: (String) -> Boolean = { true }
    var onSetTextAction: (UiNodeRef, String) -> Boolean = { _, _ -> true }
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
    override fun setText(node: UiNodeRef, text: String): Boolean = onSetTextAction(node, text)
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
    override fun hasWorkProfile(): Boolean = separateWorkProfile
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
    private lateinit var appRepo: AppDataRepository
    private lateinit var queueRepo: InstallQueueRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        appRepo = AppDataRepository(database, TestPassthroughCipher())
        queueRepo = InstallQueueRepository(context, database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun overlayPlannerProduces1Plus1_2Plus2_3Plus3_AndPagination() {
        val layout11 = OverlayLayoutPlanner.planPage(emptyList(), 0)
        assertEquals(1, layout11.upperSlots.size)
        assertEquals(1, layout11.lowerSlots.size)
        assertEquals(OverlayLayoutPlanner.ShortcutKind.ISLAND_SETUP, layout11.upperSlots[0].kind)
        assertEquals(OverlayLayoutPlanner.ShortcutKind.WORK_PLAY_STORE, layout11.lowerSlots[0].kind)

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

        val fourApps = twoApps + listOf(
            ConfiguredApplication("pkg.c", "C", 2),
            ConfiguredApplication("pkg.d", "D", 3)
        )
        val layout33 = OverlayLayoutPlanner.planPage(fourApps, 0)
        assertEquals(3, layout33.upperSlots.size)
        assertEquals(3, layout33.lowerSlots.size)
        assertEquals(1, layout33.totalPages)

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
    fun installQueueSupportsAddDuplicateReorderAndRetryFailedOnly() = runTest {
        val added1 = queueRepo.addFromInput("https://play.google.com/store/apps/details?id=com.one.app")
        assertTrue(added1 is InstallQueueRepository.AddResult.Added)

        val dup = queueRepo.addFromInput("com.one.app")
        assertTrue(dup is InstallQueueRepository.AddResult.Duplicate)

        val added2 = queueRepo.addFromInput("com.two.app")
        assertTrue(added2 is InstallQueueRepository.AddResult.Added)

        val added3 = queueRepo.addFromInput("com.three.app")
        assertTrue(added3 is InstallQueueRepository.AddResult.Added)

        val items = queueRepo.getAllItems()
        assertEquals(listOf("com.one.app", "com.two.app", "com.three.app"), items.map { it.packageName })

        queueRepo.reorderItems(listOf(items[1].id, items[0].id, items[2].id))
        val reordered = queueRepo.getAllItems()
        assertEquals(listOf("com.two.app", "com.one.app", "com.three.app"), reordered.map { it.packageName })

        // Mark statuses and verify retryFailedItems resets ONLY failed/unavailable/approval items
        queueRepo.updateItemStatus(reordered[0].id, InstallQueueItem.STATUS_INSTALLED, "OK")
        queueRepo.updateItemStatus(reordered[1].id, InstallQueueItem.STATUS_FAILED, "Timeout")
        queueRepo.updateItemStatus(reordered[2].id, InstallQueueItem.STATUS_UNAVAILABLE, "Missing")

        val resetCount = queueRepo.retryFailedItems()
        assertEquals(2, resetCount)

        val afterRetry = queueRepo.getAllItems().associate { it.packageName to it.status }
        assertEquals(InstallQueueItem.STATUS_INSTALLED, afterRetry["com.two.app"])
        assertEquals(InstallQueueItem.STATUS_PENDING, afterRetry["com.one.app"])
        assertEquals(InstallQueueItem.STATUS_PENDING, afterRetry["com.three.app"])
    }

    @Test
    fun automationEnginePreventsDuplicateSessionsAndSupportsStop() = runTest {
        val bridge = FakeAutomationBridge()
        val engine = AutomationEngine({ bridge })
        val slowWorkflow = object : AutomationWorkflow {
            override val name = "Slow Test"
            override suspend fun execute(
                engine: AutomationEngine,
                onProgress: (step: String, detail: String) -> Unit,
                onWaitingForUser: (reason: String) -> Unit
            ): WorkflowResult {
                delay(10_000L)
                return WorkflowResult.Success("Done")
            }
        }

        assertTrue(engine.startWorkflow(slowWorkflow))
        assertFalse(engine.startWorkflow(slowWorkflow))
        assertTrue(engine.isRunning())
        engine.stopAutomation()
    }

    @Test
    fun islandWorkflowHandlesMissingPermissionNotInstalledAndAlreadyComplete() = runTest {
        val bridge = FakeAutomationBridge()
        val engine = AutomationEngine({ bridge })
        val workflow = IslandSetupWorkflow()

        bridge.connected = false
        val noPerm = workflow.execute(engine, { _, _ -> }, { })
        assertTrue(noPerm is WorkflowResult.Failed)

        bridge.connected = true
        bridge.installedApps.clear()
        val notInstalled = workflow.execute(engine, { _, _ -> }, { })
        assertTrue(notInstalled is WorkflowResult.Failed)

        bridge.installedApps.add(OverlayLayoutPlanner.ISLAND_PACKAGE)
        bridge.screenTexts = listOf("Mainland", "Island", "Scope")
        val complete = workflow.execute(engine, { _, _ -> }, { })
        assertTrue(complete is WorkflowResult.Skipped)
    }

    @Test
    fun workPlayWorkflowSkipsEmptyHandlesFalsePositivesAndRecordsOutcomes() = runTest {
        val bridge = FakeAutomationBridge()
        bridge.separateWorkProfile = true
        bridge.activePkg = OverlayLayoutPlanner.PLAY_STORE_PACKAGE
        val engine = AutomationEngine({ bridge }, queueRepo)
        val workflow = WorkPlayStoreInstallWorkflow(queueRepo)

        val emptyRes = workflow.execute(engine, { _, _ -> }, { })
        assertTrue(emptyRes is WorkflowResult.Skipped)

        queueRepo.addFromInput("com.already.installed")
        queueRepo.addFromInput("com.not.available")
        queueRepo.addFromInput("com.to.install")
        bridge.workInstalledApps.add("com.already.installed")

        var personalFallbackCalled = false
        bridge.onOpenPlayListing = {
            personalFallbackCalled = true
            false
        }

        var currentPkg = ""
        val searchBtn = UiNodeRef("Search", "Search Google Play", "search_bar", "TextView", true, false, true, false, "0,0,10,10")
        val searchInput = UiNodeRef("", "Search", "search_box", "EditText", true, true, true, false, "0,0,10,10")
        bridge.nodes = listOf(searchBtn, searchInput)

        bridge.onSetTextAction = { _, pkg ->
            currentPkg = pkg
            if (pkg == "com.not.available") {
                bridge.screenTexts = listOf(pkg, "Item not found")
                bridge.nodes = listOf(searchBtn, searchInput)
            } else if (pkg == "com.to.install") {
                bridge.screenTexts = listOf(
                    pkg,
                    "Install",
                    "Installed on 10M+ devices and accepts secure payments."
                )
                bridge.nodes = listOf(
                    searchBtn,
                    searchInput,
                    UiNodeRef("Install", "Install", "install_btn", "Button", true, false, true, false, "0,10,10,20")
                )
            }
            true
        }
        bridge.onClickAction = { clicked ->
            if (clicked.text == "Install" && currentPkg == "com.to.install") {
                bridge.workInstalledApps.add("com.to.install")
                bridge.screenTexts = listOf(currentPkg, "Open", "Uninstall")
                bridge.nodes = listOf(
                    searchBtn,
                    searchInput,
                    UiNodeRef("Open", "Open", "open_btn", "Button", true, false, true, false, "0,10,10,20"),
                    UiNodeRef("Uninstall", "Uninstall", "uninstall_btn", "Button", true, false, true, false, "10,10,20,20")
                )
            }
            true
        }

        val result = workflow.execute(engine, { _, _ -> }, { })
        assertTrue(result is WorkflowResult.Success)
        assertFalse("Must never call personal-profile market:// fallback", personalFallbackCalled)
        val statuses = queueRepo.getAllItems().associate { it.packageName to it.status }
        assertEquals(InstallQueueItem.STATUS_SKIPPED, statuses["com.already.installed"])
        assertEquals(InstallQueueItem.STATUS_UNAVAILABLE, statuses["com.not.available"])
        assertEquals(InstallQueueItem.STATUS_INSTALLED, statuses["com.to.install"])
    }

    @Test
    fun backupSupportsV1AndV2PayloadsIncludingInstallQueue() = runTest {
        // Import a V1 backup JSON (no installQueue array)
        val v1Json = """
            {
              "version": 1,
              "createdAt": 1700000000,
              "apps": [
                {
                  "packageName": "com.example.v1app",
                  "appLabel": "V1 App",
                  "sortOrder": 0,
                  "values": [
                    { "label": "Host", "value": "10.0.0.1", "isSensitive": false, "sortOrder": 0 }
                  ]
                }
              ]
            }
        """.trimIndent()
        val importedV1 = appRepo.importBackupJson(v1Json, replaceExisting = true)
        assertEquals(1, importedV1)
        assertEquals(1, appRepo.getDecryptedValuesForApp("com.example.v1app").size)

        // Add V2 install queue item, export V2 backup, wipe, and re-import V2 backup
        queueRepo.addFromInput("com.example.workapp")
        val exportedV2 = appRepo.exportBackupJson()
        database.applicationDao().deleteAll()
        queueRepo.clearQueue()

        appRepo.importBackupJson(exportedV2, replaceExisting = true)
        assertEquals("10.0.0.1", appRepo.getDecryptedValuesForApp("com.example.v1app").first().plaintext)
        assertEquals(listOf("com.example.workapp"), queueRepo.getAllItems().map { it.packageName })
    }

    @Test
    fun roomMigration1To2PreservesV1DataAndCreatesV2Tables() {
        val dbName = "migration_test_v1_v2.db"
        context.deleteDatabase(dbName)

        // Create raw V1 schema directly with SQLite and seed V1 records
        val v1Helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `configured_applications` (`packageName` TEXT NOT NULL, `appLabel` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `saved_values` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `packageName` TEXT NOT NULL, `label` TEXT NOT NULL, `encryptedValue` TEXT NOT NULL, `isSensitive` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`packageName`) REFERENCES `configured_applications`(`packageName`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_values_packageName_sortOrder` ON `saved_values` (`packageName`, `sortOrder`)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `sequence_states` (`packageName` TEXT NOT NULL, `currentIndex` INTEGER NOT NULL, `lastUpdatedAt` INTEGER NOT NULL, PRIMARY KEY(`packageName`), FOREIGN KEY(`packageName`) REFERENCES `configured_applications`(`packageName`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `user_settings` (`id` INTEGER NOT NULL, `isLauncherEnabled` INTEGER NOT NULL, `buttonSizeDp` INTEGER NOT NULL, `buttonOpacity` REAL NOT NULL, `dockSide` TEXT NOT NULL, `iconSizeDp` INTEGER NOT NULL, `animationsEnabled` INTEGER NOT NULL, `darkThemeEnabled` INTEGER NOT NULL, `hapticEnabled` INTEGER NOT NULL, `buttonYFraction` REAL NOT NULL, `isAppLockEnabled` INTEGER NOT NULL, `appLockPinHash` TEXT NOT NULL, `appLockPinSalt` TEXT NOT NULL, `useClipboardFallbackOnly` INTEGER NOT NULL, PRIMARY KEY(`id`))")

                        db.execSQL("INSERT INTO `configured_applications` VALUES ('com.v1.kept', 'Kept App', 0, 1000)")
                        db.execSQL("INSERT INTO `saved_values` (`packageName`, `label`, `encryptedValue`, `isSensitive`, `sortOrder`, `createdAt`, `updatedAt`) VALUES ('com.v1.kept', 'Server', 'enc:myhost', 0, 0, 1000, 1000)")
                        db.execSQL("INSERT INTO `sequence_states` VALUES ('com.v1.kept', 2, 1000)")
                        db.execSQL("INSERT INTO `user_settings` VALUES (1, 1, 50, 0.85, 'LEFT', 40, 1, 1, 1, 0.5, 0, '', '', 0)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
        )
        v1Helper.writableDatabase.close()
        v1Helper.close()

        // Open with Room V2 + MIGRATION_1_2 and trigger migration immediately
        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(*DatabaseMigrations.ALL)
            .allowMainThreadQueries()
            .build()
        migratedDb.openHelper.writableDatabase

        val raw: SQLiteDatabase = SQLiteDatabase.openDatabase(
            context.getDatabasePath(dbName).absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
        raw.use { sqlite ->
            sqlite.rawQuery("SELECT appLabel FROM configured_applications WHERE packageName='com.v1.kept'", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("Kept App", c.getString(0))
            }
            sqlite.rawQuery("SELECT currentIndex FROM sequence_states WHERE packageName='com.v1.kept'", null).use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(2, c.getInt(0))
            }
            sqlite.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='install_queue_items'", null).use { c ->
                assertTrue(c.moveToFirst())
            }
            sqlite.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='automation_logs'", null).use { c ->
                assertTrue(c.moveToFirst())
            }
        }
        migratedDb.close()
        context.deleteDatabase(dbName)
    }
}
