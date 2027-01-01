package com.example.ui.screens.permissions

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.accessibility.SmartPasteAccessibilityService
import com.example.ui.components.AsifBackdrop
import com.example.ui.components.AsifTopBar
import com.example.ui.components.GlassCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.util.PermissionsHelper

@Composable
fun PermissionsScreen(
    viewModel: PermissionsViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.snapshot.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var diagText by remember { mutableStateOf(SmartPasteAccessibilityService.latestDiagnostics()) }
    var diagCopied by remember { mutableStateOf(false) }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refresh(context)
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refresh(context)
                diagText = SmartPasteAccessibilityService.latestDiagnostics()
                diagCopied = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    AsifBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                AsifTopBar(
                    title = stringResource(R.string.action_permissions),
                    subtitle = "Transparent local-only access",
                    onBack = onBack
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PermissionRowCard(
                        title = "Display over other apps",
                        description = "Required to show the draggable floating launcher above other applications.",
                        granted = state.overlayGranted,
                        requiredLabel = "Required",
                        buttonLabel = if (state.overlayGranted) "Manage" else "Enable",
                        testTag = "perm_overlay_button",
                        onAction = {
                            context.startActivity(PermissionsHelper.createOverlaySettingsIntent(context))
                        }
                    )

                    PermissionRowCard(
                        title = "Accessibility Service",
                        description = "Used only when you long-press a shortcut to insert text directly into the focused input field. Never collects or logs passwords. If disabled, values copy to clipboard instead.",
                        granted = state.accessibilityGranted,
                        requiredLabel = "Smart Paste",
                        buttonLabel = if (state.accessibilityGranted) "Manage" else "Enable",
                        testTag = "perm_accessibility_button",
                        onAction = {
                            context.startActivity(PermissionsHelper.createAccessibilitySettingsIntent())
                        }
                    )

                    PermissionRowCard(
                        title = "Notifications",
                        description = "Shows the minimal persistent notification while the floating service is running on Android 13+.",
                        granted = state.notificationsGranted,
                        requiredLabel = "Recommended",
                        buttonLabel = if (state.notificationsGranted) "Manage" else "Enable",
                        testTag = "perm_notifications_button",
                        onAction = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !state.notificationsGranted) {
                                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                context.startActivity(PermissionsHelper.createNotificationSettingsIntent(context))
                            }
                        }
                    )

                    PermissionRowCard(
                        title = "Foreground Service",
                        description = "Install-time capability keeping the floating overlay alive smoothly without polling.",
                        granted = state.foregroundServiceCapable,
                        requiredLabel = "Active",
                        buttonLabel = null,
                        testTag = "perm_fgs_card",
                        onAction = {}
                    )

                    val serviceConnected = SmartPasteAccessibilityService.instance != null
                    GlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("perm_diagnostics_card"),
                        contentPadding = 14.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Automation Diagnostics",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.weight(1f)
                            )
                            StatusPill(
                                label = if (serviceConnected) "Connected" else "Offline",
                                color = if (serviceConnected) StatusSuccess else StatusWarning
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = if (diagText.isBlank()) {
                                "No UI snapshot recorded yet. Run Island Setup to capture privacy-safe structure logs (package, class, view ID, bounds — never passwords or typed text)."
                            } else {
                                diagText
                            },
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            ),
                            color = if (diagText.isBlank()) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                ElectricBlue
                            }
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    SmartPasteAccessibilityService.instance?.buildDiagnosticSnapshot()
                                    diagText = SmartPasteAccessibilityService.latestDiagnostics()
                                    diagCopied = false
                                },
                                enabled = serviceConnected,
                                modifier = Modifier.testTag("diag_refresh_button")
                            ) {
                                Text("Capture")
                            }
                            if (diagText.isNotBlank()) {
                                Button(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(diagText))
                                        diagCopied = true
                                    },
                                    modifier = Modifier.testTag("diag_copy_button")
                                ) {
                                    Text(if (diagCopied) "Copied" else "Copy")
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun PermissionRowCard(
    title: String,
    description: String,
    granted: Boolean,
    requiredLabel: String,
    buttonLabel: String?,
    testTag: String,
    onAction: () -> Unit
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        highlighted = granted,
        contentPadding = 14.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(
                label = if (granted) "Enabled" else requiredLabel,
                color = if (granted) StatusSuccess else StatusWarning
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (buttonLabel != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                if (granted) {
                    OutlinedButton(
                        onClick = onAction,
                        modifier = Modifier.testTag(testTag)
                    ) {
                        Text(buttonLabel)
                    }
                } else {
                    Button(
                        onClick = onAction,
                        modifier = Modifier.testTag(testTag)
                    ) {
                        Text(buttonLabel)
                    }
                }
            }
        }
    }
}
