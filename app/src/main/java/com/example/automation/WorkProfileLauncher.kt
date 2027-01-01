package com.example.automation

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserHandle
import android.os.UserManager

/**
 * Explicit outcome when attempting to launch an app strictly inside the Android Work Profile.
 * Never silently falls back to the personal/main profile.
 */
sealed class WorkProfileLaunchResult {
    data class Launched(val componentName: String, val userHandleLabel: String) : WorkProfileLaunchResult()
    data object NoWorkProfile : WorkProfileLaunchResult()
    data object ProfilePaused : WorkProfileLaunchResult()
    data class AppMissingInWorkProfile(val packageName: String) : WorkProfileLaunchResult()
    data class CrossProfileBlocked(val reason: String) : WorkProfileLaunchResult()

    val isSuccess: Boolean get() = this is Launched

    fun userMessage(): String = when (this) {
        is Launched -> "Opened in Work Profile."
        NoWorkProfile ->
            "No Android Work Profile was found. Complete Island setup first so a Work Profile exists."

        ProfilePaused ->
            "The Work Profile is paused or locked. Turn on / unlock Work Apps in Island and try again."

        is AppMissingInWorkProfile ->
            "$packageName is not installed or enabled inside the Work Profile. Enable or clone it in Island first."

        is CrossProfileBlocked ->
            "Android blocked launching the Work Profile app ($reason). Open Play Store inside Island's Work tab and try again."
    }
}

/**
 * Abstraction over Android UserManager + LauncherApps so Work Profile resolution and launching
 * are strictly profile-aware and fully unit-testable without falling back to startActivity().
 */
interface WorkProfileGateway {
    fun getPersonalUser(): UserHandle
    fun getUserProfiles(): List<UserHandle>
    fun isQuietModeEnabled(userHandle: UserHandle): Boolean
    fun findLauncherActivity(packageName: String, userHandle: UserHandle): ComponentName?
    fun startMainActivity(component: ComponentName, userHandle: UserHandle)
}

class AndroidWorkProfileGateway(context: Context) : WorkProfileGateway {
    private val appContext = context.applicationContext
    private val userManager: UserManager? =
        appContext.getSystemService(Context.USER_SERVICE) as? UserManager
    private val launcherApps: LauncherApps? =
        appContext.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps

    override fun getPersonalUser(): UserHandle = Process.myUserHandle()

    override fun getUserProfiles(): List<UserHandle> {
        return try {
            userManager?.userProfiles.orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    }

    override fun isQuietModeEnabled(userHandle: UserHandle): Boolean {
        val um = userManager ?: return false
        return try {
            um.isQuietModeEnabled(userHandle)
        } catch (_: Exception) {
            false
        }
    }

    override fun findLauncherActivity(packageName: String, userHandle: UserHandle): ComponentName? {
        val apps = launcherApps ?: return null
        return try {
            val activities = apps.getActivityList(packageName, userHandle)
            val first = activities.firstOrNull() ?: return null
            ComponentName(first.componentName.packageName, first.componentName.className)
        } catch (_: Exception) {
            null
        }
    }

    override fun startMainActivity(component: ComponentName, userHandle: UserHandle) {
        val apps = launcherApps
            ?: throw IllegalStateException("LauncherApps service unavailable")
        apps.startMainActivity(component, userHandle, null, null)
    }
}

/**
 * Resolves and launches apps strictly inside the Island-managed Android Work Profile.
 * Guarantees that personal-profile Context.startActivity() is never called as a fallback.
 */
class WorkProfileLauncher(private val gateway: WorkProfileGateway) {

    fun findWorkProfileHandle(): UserHandle? {
        val personal = gateway.getPersonalUser()
        val nonPersonal = gateway.getUserProfiles().filter { it != personal }
        return nonPersonal.firstOrNull()
    }

    fun hasWorkProfile(): Boolean = findWorkProfileHandle() != null

    fun isAppInstalledInWorkProfile(packageName: String): Boolean? {
        val workHandle = findWorkProfileHandle() ?: return null
        return try {
            gateway.findLauncherActivity(packageName, workHandle) != null
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    fun launchInWorkProfile(packageName: String): WorkProfileLaunchResult {
        val personal = gateway.getPersonalUser()
        val workHandle = findWorkProfileHandle() ?: return WorkProfileLaunchResult.NoWorkProfile
        if (workHandle == personal) {
            return WorkProfileLaunchResult.NoWorkProfile
        }
        if (gateway.isQuietModeEnabled(workHandle)) {
            return WorkProfileLaunchResult.ProfilePaused
        }
        val component = try {
            gateway.findLauncherActivity(packageName, workHandle)
        } catch (e: SecurityException) {
            return WorkProfileLaunchResult.CrossProfileBlocked(e.message ?: "permission denied")
        } catch (e: Exception) {
            return WorkProfileLaunchResult.CrossProfileBlocked(e.message ?: "query failed")
        } ?: return WorkProfileLaunchResult.AppMissingInWorkProfile(packageName)

        return try {
            gateway.startMainActivity(component, workHandle)
            WorkProfileLaunchResult.Launched(
                componentName = component.flattenToShortString(),
                userHandleLabel = workHandle.toString()
            )
        } catch (e: SecurityException) {
            WorkProfileLaunchResult.CrossProfileBlocked(e.message ?: "cross-profile launch denied")
        } catch (e: Exception) {
            WorkProfileLaunchResult.CrossProfileBlocked(e.message ?: "launch rejected")
        }
    }
}
