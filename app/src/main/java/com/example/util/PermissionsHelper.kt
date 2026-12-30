package com.example.util

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat
import com.example.accessibility.SmartPasteAccessibilityService

/**
 * Checks real runtime permission states and builds the correct Android Settings intents
 * without ever attempting to silently grant restricted permissions.
 */
object PermissionsHelper {

    data class PermissionStatusSnapshot(
        val overlayGranted: Boolean,
        val accessibilityGranted: Boolean,
        val notificationsGranted: Boolean,
        val foregroundServiceCapable: Boolean
    )

    fun snapshot(context: Context): PermissionStatusSnapshot = PermissionStatusSnapshot(
        overlayGranted = hasOverlayPermission(context),
        accessibilityGranted = isAccessibilityServiceEnabled(context),
        notificationsGranted = hasNotificationPermission(context),
        foregroundServiceCapable = true
    )

    fun hasOverlayPermission(context: Context): Boolean =
        Settings.canDrawOverlays(context)

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val manager = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            ?: return false
        val enabledServices = manager.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_ALL_MASK
        )
        val pkg = context.packageName
        val className = SmartPasteAccessibilityService::class.java.name
        val shortName = "$pkg/${className}"
        return enabledServices.any { info ->
            val resolveService = info.resolveInfo?.serviceInfo ?: return@any false
            val matches = resolveService.packageName == pkg &&
                (resolveService.name == className || info.id.equals(shortName, ignoreCase = true))
            matches
        } || SmartPasteAccessibilityService.instance != null
    }

    fun createOverlaySettingsIntent(context: Context): Intent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun createAccessibilitySettingsIntent(): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun createNotificationSettingsIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}
