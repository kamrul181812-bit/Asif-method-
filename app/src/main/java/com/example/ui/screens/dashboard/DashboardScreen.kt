package com.example.ui.screens.dashboard

import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.automation.AutomationState
import com.example.ui.components.AsifBackdrop
import com.example.ui.components.AsifLogoBadge
import com.example.ui.components.DashboardActionTile
import com.example.ui.components.GlassCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.RoyalPurple
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning

@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel,
    onAddApp: () -> Unit,
    onManageApps: () -> Unit,
    onInstallManager: () -> Unit,
    onSettings: () -> Unit,
    onPermissions: () -> Unit,
    onBackup: () -> Unit,
    onAbout: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permSummary = when {
        state.overlayGranted && state.accessibilityGranted && state.notificationsGranted -> "All ready"
        state.overlayGranted -> "1 optional off"
        else -> "Overlay needed"
    }
    val permAccent = when {
        state.overlayGranted && state.accessibilityGranted -> StatusSuccess
        state.overlayGranted -> StatusWarning
        else -> MaterialTheme.colorScheme.error
    }

    val statusColor by animateColorAsState(
        targetValue = if (state.isLauncherEnabled) StatusSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "launcher_status_color"
    )

    AsifBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()) {
                // 1. App logo and name
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsifLogoBadge(size = 46.dp, glowActive = state.isLauncherEnabled)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.app_tagline),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    StatusPill(
                        label = "v2.0",
                        color = ElectricBlue
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                // 2. Floating Launcher ON/OFF switch
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    highlighted = state.isLauncherEnabled,
                    contentPadding = 16.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.floating_launcher_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                StatusPill(
                                    label = stringResource(
                                        if (state.isLauncherEnabled) R.string.launcher_status_on
                                        else R.string.launcher_status_off
                                    ),
                                    color = statusColor
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "${state.appCount} apps  •  ${state.totalValuesCount} values",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = state.isLauncherEnabled,
                            onCheckedChange = { viewModel.toggleLauncher(context, it) },
                            modifier = Modifier.testTag("launcher_toggle_switch"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = ElectricBlue,
                                uncheckedBorderColor = MaterialTheme.colorScheme.outline
                            )
                        )
                    }

                    if (state.appCount > 0) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(
                                onClick = { viewModel.resetAllSequences() },
                                modifier = Modifier.testTag("dashboard_reset_sequences_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = RoyalPurple
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.action_reset_all),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = RoyalPurple
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // 3. Add App & 4. Manage Apps
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardActionTile(
                        icon = Icons.Rounded.AddCircleOutline,
                        title = stringResource(R.string.action_add_app),
                        subtitle = "Installed apps",
                        accent = ElectricBlue,
                        onClick = onAddApp,
                        testTag = "nav_add_app_button",
                        modifier = Modifier.weight(1f)
                    )
                    DashboardActionTile(
                        icon = Icons.Rounded.Apps,
                        title = stringResource(R.string.action_manage_apps),
                        subtitle = "${state.appCount} configured",
                        accent = RoyalPurple,
                        onClick = onManageApps,
                        testTag = "nav_manage_apps_button",
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // 5. Settings & 6. Permissions status
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardActionTile(
                        icon = Icons.Rounded.Settings,
                        title = stringResource(R.string.action_settings),
                        subtitle = "Size & behavior",
                        accent = ElectricBlue,
                        onClick = onSettings,
                        testTag = "nav_settings_button",
                        modifier = Modifier.weight(1f)
                    )
                    DashboardActionTile(
                        icon = Icons.Rounded.Security,
                        title = stringResource(R.string.action_permissions),
                        subtitle = permSummary,
                        accent = permAccent,
                        onClick = onPermissions,
                        testTag = "nav_permissions_button",
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                // Live automation status banner (visible only while active or awaiting user approval)
                when (val autoState = state.automationState) {
                    is AutomationState.Running -> {
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            highlighted = true,
                            contentPadding = 12.dp
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${autoState.workflowName}: ${autoState.stepLabel}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = ElectricBlue
                                    )
                                    if (autoState.detail.isNotBlank()) {
                                        Text(
                                            text = autoState.detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                TextButton(onClick = viewModel::stopAutomation) {
                                    Icon(
                                        imageVector = Icons.Rounded.Stop,
                                        contentDescription = null,
                                        tint = StatusDanger,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Stop", color = StatusDanger)
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    is AutomationState.WaitingForUser -> {
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            highlighted = true,
                            contentPadding = 12.dp
                        ) {
                            Text(
                                text = "${autoState.workflowName}: Approval Needed",
                                style = MaterialTheme.typography.titleSmall,
                                color = StatusWarning
                            )
                            Text(
                                text = autoState.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    else -> Unit
                }

                // V2: App Install Manager (Work Play Store queue + Island Setup)
                DashboardActionTile(
                    icon = Icons.Rounded.SystemUpdateAlt,
                    title = stringResource(R.string.action_install_manager),
                    subtitle = "${state.installQueueCount} queued for Work Play Store",
                    accent = ElectricBlue,
                    onClick = onInstallManager,
                    testTag = "nav_install_manager_button",
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))

                // 7. Backup & Restore
                DashboardActionTile(
                    icon = Icons.Rounded.Backup,
                    title = stringResource(R.string.action_backup),
                    subtitle = "Encrypted local export & import",
                    accent = RoyalPurple,
                    onClick = onBackup,
                    testTag = "nav_backup_button",
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(10.dp))

                // 8. About & version info
                DashboardActionTile(
                    icon = Icons.Rounded.Info,
                    title = stringResource(R.string.action_about),
                    subtitle = stringResource(R.string.app_version_label),
                    accent = ElectricBlue,
                    onClick = onAbout,
                    testTag = "nav_about_button",
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }

    if (state.needsOverlayPermissionPrompt) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissOverlayPrompt() },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Overlay Permission Required") },
            text = {
                Text(
                    "Allow \"Display over other apps\" so the floating launcher can appear above other applications.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissOverlayPrompt()
                        onPermissions()
                    },
                    modifier = Modifier.testTag("overlay_prompt_open_permissions")
                ) {
                    Text("Open Permissions")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissOverlayPrompt() }) {
                    Text("Cancel")
                }
            }
        )
    }
}
