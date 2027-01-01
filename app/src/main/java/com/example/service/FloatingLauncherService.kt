package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.AsifsMethodApp
import com.example.MainActivity
import com.example.R
import com.example.overlay.FloatingOverlayManager
import com.example.util.PermissionsHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Reliable ForegroundService that owns the FloatingOverlayManager window.
 *
 * Lifecycle guarantees:
 * - Single overlay window instance (prevents duplicates on repeated start intents).
 * - Restores cleanly when restarted by the OS if user left launcher enabled.
 * - Minimal persistent notification with zero sensitive values.
 * - Zero background polling; observes Room Flows reactively.
 */
class FloatingLauncherService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var overlayManager: FloatingOverlayManager? = null
    private var isStartedInForeground = false
    private var observersStarted = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        val container = (application as AsifsMethodApp).container

        overlayManager = FloatingOverlayManager(
            context = this,
            iconCache = container.iconCache,
            onAppLongPressed = { packageName ->
                serviceScope.launch(Dispatchers.IO) {
                    val dispatch = container.sequenceEngine.nextValueForApp(packageName) ?: return@launch
                    val settings = container.repository.getSettingsOnce()
                    serviceScope.launch(Dispatchers.Main.immediate) {
                        container.pasteEngine.pasteValue(
                            text = dispatch.valueText,
                            isSensitive = dispatch.isSensitive,
                            forceClipboardOnly = settings.useClipboardFallbackOnly
                        )
                    }
                }
            },
            onIslandLongPressed = {
                if (!PermissionsHelper.isAccessibilityServiceEnabled(this)) {
                    Toast.makeText(
                        this,
                        "Enable Accessibility Service in Permissions to run Island Setup.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@FloatingOverlayManager
                }
                if (!container.automationBridge.isAccessibilityConnected()) {
                    Toast.makeText(
                        this,
                        "Accessibility Service is not connected yet. Toggle it off and on in Settings.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@FloatingOverlayManager
                }
                val started = container.startIslandSetup()
                if (!started) {
                    Toast.makeText(
                        this,
                        "Already running — ${container.automationEngine.currentStatusSummary()}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onWorkPlayLongPressed = {
                if (!PermissionsHelper.isAccessibilityServiceEnabled(this)) {
                    Toast.makeText(
                        this,
                        "Enable Accessibility Service in Permissions to run Work Play Store install.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@FloatingOverlayManager
                }
                if (!container.automationBridge.isAccessibilityConnected()) {
                    Toast.makeText(
                        this,
                        "Accessibility Service is not connected yet. Toggle it off and on in Settings.",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@FloatingOverlayManager
                }
                if (!container.automationBridge.hasWorkProfile()) {
                    Toast.makeText(
                        this,
                        "No Android Work Profile found. Finish Island setup first (never opens personal Play Store).",
                        Toast.LENGTH_LONG
                    ).show()
                    return@FloatingOverlayManager
                }
                val started = container.startWorkPlayStoreInstall()
                if (!started) {
                    Toast.makeText(
                        this,
                        "Already running — ${container.automationEngine.currentStatusSummary()}",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            },
            onHubResetTapped = {
                serviceScope.launch(Dispatchers.IO) {
                    container.sequenceEngine.resetAll()
                }
            },
            onPositionCommitted = { dockSide, yFraction ->
                serviceScope.launch(Dispatchers.IO) {
                    container.repository.updateSettings {
                        it.copy(dockSide = dockSide, buttonYFraction = yFraction)
                    }
                }
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as AsifsMethodApp).container

        if (intent?.action == ACTION_STOP) {
            serviceScope.launch(Dispatchers.IO) {
                container.repository.updateSettings { it.copy(isLauncherEnabled = false) }
            }
            stopOverlayAndSelf()
            return START_NOT_STICKY
        }

        if (!PermissionsHelper.hasOverlayPermission(this)) {
            serviceScope.launch(Dispatchers.IO) {
                container.repository.updateSettings { it.copy(isLauncherEnabled = false) }
            }
            stopOverlayAndSelf()
            return START_NOT_STICKY
        }

        promoteToForegroundIfNeeded()
        overlayManager?.show()

        if (!observersStarted) {
            observersStarted = true
            startObservers()
        }

        _isRunning.value = true
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlayManager?.onConfigurationChanged()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        _isRunning.value = false
        overlayManager?.hide()
        overlayManager = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startObservers() {
        val container = (application as AsifsMethodApp).container

        serviceScope.launch {
            container.repository.configuredApps.collectLatest { apps ->
                overlayManager?.updateApps(apps)
            }
        }
        serviceScope.launch {
            container.repository.settings.collectLatest { settings ->
                overlayManager?.updateSettings(settings)
            }
        }
    }

    private fun promoteToForegroundIfNeeded() {
        if (isStartedInForeground) return
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        isStartedInForeground = true
    }

    private fun stopOverlayAndSelf() {
        _isRunning.value = false
        overlayManager?.hide()
        if (isStartedInForeground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            isStartedInForeground = false
        }
        stopSelf()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, FloatingLauncherService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openPending)
            .addAction(
                0,
                getString(R.string.notification_action_stop),
                stopPending
            )
            .build()
    }

    companion object {
        const val CHANNEL_ID = "asifs_method_launcher_channel"
        const val NOTIFICATION_ID = 4102
        const val ACTION_START = "com.example.action.START_FLOATING_LAUNCHER"
        const val ACTION_STOP = "com.example.action.STOP_FLOATING_LAUNCHER"

        private val _isRunning = kotlinx.coroutines.flow.MutableStateFlow(false)
        val isRunningState: kotlinx.coroutines.flow.StateFlow<Boolean> = _isRunning

        val isRunning: Boolean
            get() = _isRunning.value

        fun start(context: Context) {
            val intent = Intent(context, FloatingLauncherService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, FloatingLauncherService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
                context.stopService(Intent(context, FloatingLauncherService::class.java))
            }
        }
    }
}
