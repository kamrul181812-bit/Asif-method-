package com.example.di

import android.content.Context
import com.example.automation.AndroidAutomationUiBridge
import com.example.automation.AutomationEngine
import com.example.automation.workflows.IslandSetupWorkflow
import com.example.automation.workflows.WorkPlayStoreInstallWorkflow
import com.example.data.db.AppDatabase
import com.example.data.repository.AppDataRepository
import com.example.data.repository.InstallQueueRepository
import com.example.data.repository.InstalledAppsRepository
import com.example.engine.ClipboardPasteEngine
import com.example.engine.SequenceEngine
import com.example.security.KeystoreCryptoManager
import com.example.security.ValueCipher
import com.example.util.AppIconBitmapCache

/**
 * Manual dependency container keeping startup fast and avoiding reflection/annotation overhead.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase by lazy { AppDatabase.build(appContext) }
    val cipher: ValueCipher by lazy { KeystoreCryptoManager() }
    val repository: AppDataRepository by lazy { AppDataRepository(database, cipher) }
    val installQueueRepository: InstallQueueRepository by lazy {
        InstallQueueRepository(appContext, database)
    }
    val installedAppsRepository: InstalledAppsRepository by lazy { InstalledAppsRepository(appContext) }
    val iconCache: AppIconBitmapCache by lazy { AppIconBitmapCache(appContext) }
    val sequenceEngine: SequenceEngine by lazy { SequenceEngine(repository) }
    val pasteEngine: ClipboardPasteEngine by lazy { ClipboardPasteEngine(appContext) }

    val automationBridge: AndroidAutomationUiBridge by lazy {
        AndroidAutomationUiBridge(appContext)
    }
    val automationEngine: AutomationEngine by lazy {
        AutomationEngine(
            bridgeProvider = { automationBridge },
            logRepository = installQueueRepository
        )
    }

    fun startIslandSetup(): Boolean = automationEngine.startWorkflow(IslandSetupWorkflow())

    fun startWorkPlayStoreInstall(): Boolean =
        automationEngine.startWorkflow(WorkPlayStoreInstallWorkflow(installQueueRepository))
}
