package com.example.automation

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.example.accessibility.SmartPasteAccessibilityService

/**
 * Production Android implementation of AutomationUiBridge backed by the single
 * SmartPasteAccessibilityService plus WorkProfileLauncher (UserManager + LauncherApps).
 *
 * Strictly enforces:
 * - Work Play Store launches ONLY via LauncherApps.startMainActivity(component, workUserHandle).
 * - Personal-profile Context.startActivity(market://...) is NEVER used for Work Profile installs.
 */
class AndroidAutomationUiBridge(
    context: Context,
    workProfileGateway: WorkProfileGateway = AndroidWorkProfileGateway(context)
) : AutomationUiBridge {

    private val appContext = context.applicationContext
    private val packageManager: PackageManager = appContext.packageManager
    private val workProfileLauncher = WorkProfileLauncher(workProfileGateway)

    private val service: SmartPasteAccessibilityService?
        get() = SmartPasteAccessibilityService.instance

    override fun isAccessibilityConnected(): Boolean = service != null

    override fun activePackageName(): String? = service?.currentActivePackage()

    override fun currentScreenSignature(): String = service?.currentScreenSignature().orEmpty()

    override fun screenAllTexts(): List<String> = service?.collectVisibleTexts().orEmpty()

    override fun snapshotNodes(): List<UiNodeRef> = service?.snapshotNodes().orEmpty()

    override fun findNodesByText(
        candidates: List<String>,
        exact: Boolean,
        clickableOnly: Boolean
    ): List<UiNodeRef> = service?.findNodesByText(candidates, exact, clickableOnly).orEmpty()

    override fun findNodesByContentDesc(
        candidates: List<String>,
        clickableOnly: Boolean
    ): List<UiNodeRef> = service?.findNodesByContentDesc(candidates, clickableOnly).orEmpty()

    override fun findNodesByViewIdSuffix(suffixes: List<String>): List<UiNodeRef> =
        service?.findNodesByViewIdSuffix(suffixes).orEmpty()

    override fun findEditableInput(): UiNodeRef? = service?.findEditableInputRef()

    override fun clickNode(node: UiNodeRef): Boolean = service?.clickByRef(node) == true

    override fun setText(node: UiNodeRef, text: String): Boolean =
        service?.setTextByRef(node, text) == true

    override fun scrollForward(): Boolean = service?.scrollActiveWindowForward() == true

    override fun pressHome(): Boolean = service?.performGlobalHome() == true

    override fun performSafeSwipeUp(
        xFraction: Float,
        startYFraction: Float,
        endYFraction: Float,
        durationMs: Long
    ): Boolean = service?.performSafeSwipeUp(xFraction, startYFraction, endYFraction, durationMs) == true

    override fun diagnosticSnapshot(): String = service?.buildDiagnosticSnapshot().orEmpty()

    override suspend fun awaitUiEvent(timeoutMs: Long): Boolean =
        service?.awaitUiEvent(timeoutMs) ?: false

    override fun isAppInstalled(packageName: String): Boolean {
        return try {
            packageManager.getLaunchIntentForPackage(packageName) != null ||
                packageManager.getApplicationInfo(packageName, 0) != null
        } catch (_: Exception) {
            false
        }
    }

    override fun openApp(packageName: String): Boolean {
        return try {
            val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            appContext.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    override fun hasWorkProfile(): Boolean = workProfileLauncher.hasWorkProfile()

    override fun isAppInstalledInWorkProfile(packageName: String): Boolean? =
        workProfileLauncher.isAppInstalledInWorkProfile(packageName)

    override fun openWorkAppDetailed(packageName: String): WorkProfileLaunchResult =
        workProfileLauncher.launchInWorkProfile(packageName)

    override fun openAppInWorkProfile(packageName: String): Boolean =
        workProfileLauncher.launchInWorkProfile(packageName).isSuccess

    /**
     * Intentionally disabled: launching market:// intents from the personal process opens the
     * personal Play Store instead of the Island Work Profile Play Store.
     */
    @Deprecated("Personal-profile market:// fallback is prohibited for Work Play Store.")
    override fun openPlayListingInWorkProfile(packageName: String): Boolean = false
}
