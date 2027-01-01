package com.example.automation

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import com.example.accessibility.SmartPasteAccessibilityService
import com.example.overlay.OverlayLayoutPlanner

/**
 * Production Android implementation of AutomationUiBridge backed by the single
 * SmartPasteAccessibilityService plus LauncherApps/UserManager for Work Profile support.
 */
class AndroidAutomationUiBridge(context: Context) : AutomationUiBridge {

    private val appContext = context.applicationContext
    private val packageManager: PackageManager = appContext.packageManager
    private val userManager: UserManager? =
        appContext.getSystemService(Context.USER_SERVICE) as? UserManager
    private val launcherApps: LauncherApps? =
        appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps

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

    override fun hasWorkProfile(): Boolean = findWorkProfileHandle() != null

    override fun isAppInstalledInWorkProfile(packageName: String): Boolean? {
        val workProfile = findWorkProfileHandle() ?: return null
        val apps = launcherApps ?: return null
        return try {
            val activities = apps.getActivityList(packageName, workProfile)
            activities.isNotEmpty()
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    override fun openAppInWorkProfile(packageName: String): Boolean {
        val workProfile = findWorkProfileHandle()
        val apps = launcherApps
        if (workProfile != null && apps != null) {
            try {
                val activities = apps.getActivityList(packageName, workProfile)
                val target = activities.firstOrNull()
                if (target != null) {
                    apps.startMainActivity(
                        ComponentName(target.componentName.packageName, target.componentName.className),
                        workProfile,
                        null,
                        null
                    )
                    return true
                }
            } catch (_: Exception) {
                // Fall through honestly if cross-profile launch is blocked.
            }
        }
        return false
    }

    override fun openPlayListingInWorkProfile(packageName: String): Boolean {
        // Attempt direct Play Store listing intent targeting Play Store package.
        return try {
            val marketIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("market://details?id=$packageName")
            ).apply {
                setPackage(OverlayLayoutPlanner.PLAY_STORE_PACKAGE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            appContext.startActivity(marketIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun findWorkProfileHandle(): UserHandle? {
        val um = userManager ?: return null
        val myHandle = Process.myUserHandle()
        return try {
            um.userProfiles.firstOrNull { it != myHandle }
        } catch (_: Exception) {
            null
        }
    }
}
