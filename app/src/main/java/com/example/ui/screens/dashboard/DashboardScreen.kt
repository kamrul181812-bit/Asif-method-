package com.example.ui.screens.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shop
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.R
import com.example.automation.AutomationState
import com.example.ui.components.AsifBackdrop
import com.example.ui.components.AsifLogoBadge
import com.example.ui.components.DashboardActionTile
import com.example.ui.components.FeedbackBanner
import com.example.ui.components.GlassCard
import com.example.ui.components.HeroGlassCard
import com.example.ui.components.MetricStatCard
import com.example.ui.components.SectionHeader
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
        state.overlayGranted && state.accessibilityGranted -> "Alerts optional"
        state.overlayGranted -> "Accessibility off"
        else -> "Overlay needed"
    }
    val permAccent = when {
        state.overlayGranted && state.accessibilityGranted -> StatusSuccess
        state.overlayGranted -> StatusWarning
        else -> StatusDanger
    }

    val statusColor by animateColorAsState(
        targetValue = if (state.isLauncherEnabled) StatusSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "launcher_status_color"
    )
    val automationBusy = state.automationState is AutomationState.Running ||
        state.automationState is AutomationState.WaitingForUser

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
            Column(
                modifier = Modifier
                    .widthIn(max = 580.dp)
                    .fillMaxWidth()
            ) {
                // Brand Identity Header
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
                        label = "v${BuildConfig.VERSION_NAME}",
                        color = ElectricBlue
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Hero Floating Launcher Control Card
                HeroGlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    active = state.isLauncherEnabled,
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
                                    style = MaterialTheme.typography.titleLarge,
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
                            Spacer(modifier = Modifier.height(5.dp))
                            Text(
                                text = if (state.isLauncherEnabled) {
                                    "Tap hub to reset • Chevron toggles shortcuts"
                                } else {
                                    "Enable overlay for quick paste & V2 workflows"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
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
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SurfaceActionPill(
                                icon = Icons.Rounded.RestartAlt,
                                label = stringResource(R.string.action_reset_all),
                                accent = RoyalPurple,
                                onClick = { viewModel.resetAllSequences() },
                                testTag = "dashboard_reset_sequences_button",
                                modifier = Modifier.weight(1f)
                            )
                            SurfaceActionPill(
                                icon = Icons.Rounded.Apps,
                                label = "Manage Values",
                                accent = ElectricBlue,
                                onClick = onManageApps,
                                testTag = "dashboard_manage_values_button",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Reset confirmation banner
                AnimatedVisibility(
                    visible = state.resetFeedbackMessage != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    state.resetFeedbackMessage?.let { msg ->
                        FeedbackBanner(
                            message = msg,
                            tone = StatusSuccess,
                            onDismiss = viewModel::dismissResetFeedback,
                            modifier = Modifier.padding(top = 10.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Compact Interactive Metrics Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricStatCard(
                        label = "Apps",
                        value = "${state.appCount}",
                        accent = ElectricBlue,
                        icon = Icons.Rounded.Apps,
                        onClick = onManageApps,
                        testTag = "metric_apps_card",
                        modifier = Modifier.weight(1f)
                    )
                    MetricStatCard(
                        label = "Values",
                        value = "${state.totalValuesCount}",
                        accent = RoyalPurple,
                        icon = Icons.Rounded.Code,
                        onClick = if (state.appCount > 0) onManageApps else onAddApp,
                        testTag = "metric_values_card",
                        modifier = Modifier.weight(1f)
                    )
                    MetricStatCard(
                        label = "Work Queue",
                        value = "${state.installQueueCount}",
                        accent = if (state.failedQueueCount > 0) StatusWarning else ElectricBlue,
                        icon = Icons.Rounded.SystemUpdateAlt,
                        onClick = onInstallManager,
                        testTag = "metric_queue_card",
                        modifier = Modifier.weight(1f)
                    )
                }

                // Live Automation Status Banner (Running / Approval / Completed / Failed / Cancelled)
                AnimatedVisibility(
                    visible = state.automationState !is AutomationState.Idle,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        AutomationBanner(
                            state = state.automationState,
                            onStop = viewModel::stopAutomation,
                            onResumeIsland = { viewModel.resumeIslandSetup(context) },
                            onOpenManager = onInstallManager,
                            onDismiss = viewModel::dismissAutomationState
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // V2 Automation Hub Section
                SectionHeader(
                    title = "Automation Hub",
                    trailing = {
                        StatusPill(
                            label = if (state.accessibilityGranted) "Engine Ready" else "Enable Access",
                            color = if (state.accessibilityGranted) StatusSuccess else StatusWarning
                        )
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AutomationLaunchCard(
                        icon = Icons.Rounded.RocketLaunch,
                        title = "Island Setup",
                        subtitle = "Auto-configure profile",
                        accent = ElectricBlue,
                        enabled = !automationBusy,
                        onClick = { viewModel.startIslandSetup(context) },
                        testTag = "dashboard_island_setup_button",
                        modifier = Modifier.weight(1f)
                    )
                    AutomationLaunchCard(
                        icon = Icons.Rounded.Shop,
                        title = "Work Install",
                        subtitle = when {
                            state.installQueueCount == 0 -> "Add apps first"
                            state.failedQueueCount > 0 -> "${state.failedQueueCount} need retry"
                            else -> "${state.installQueueCount} queued"
                        },
                        accent = RoyalPurple,
                        enabled = !automationBusy,
                        onClick = {
                            viewModel.startWorkPlayStoreInstall(
                                context = context,
                                onOpenInstallManagerWhenEmpty = onInstallManager
                            )
                        },
                        testTag = "dashboard_work_install_button",
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                DashboardActionTile(
                    icon = Icons.Rounded.AutoAwesome,
                    title = stringResource(R.string.action_install_manager),
                    subtitle = when {
                        state.installQueueCount == 0 -> "Manage Play Store queue & automation logs"
                        state.failedQueueCount > 0 -> "${state.pendingQueueCount} pending • ${state.failedQueueCount} need attention"
                        else -> "${state.installQueueCount} apps saved • Reorder & run workflows"
                    },
                    accent = ElectricBlue,
                    showChevron = true,
                    highlighted = state.failedQueueCount > 0,
                    onClick = onInstallManager,
                    testTag = "nav_install_manager_button",
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(modifier = Modifier.height(18.dp))

                // Clipboard & App Management Section
                SectionHeader(title = "Workspace")
                Spacer(modifier = Modifier.height(8.dp))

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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardActionTile(
                        icon = Icons.Rounded.Settings,
                        title = stringResource(R.string.action_settings),
                        subtitle = "Overlay & theme",
                        accent = ElectricBlue,
                        onClick = onSettings,
                        testTag = "nav_settings_button",
                        modifier = Modifier.weight(1f)
                    )
                    DashboardActionTile(
                        icon = Icons.Rounded.Backup,
                        title = stringResource(R.string.action_backup),
                        subtitle = "AES-256 export",
                        accent = RoyalPurple,
                        onClick = onBackup,
                        testTag = "nav_backup_button",
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    DashboardActionTile(
                        icon = Icons.Rounded.Security,
                        title = stringResource(R.string.action_permissions),
                        subtitle = permSummary,
                        accent = permAccent,
                        highlighted = !state.overlayGranted || !state.accessibilityGranted,
                        onClick = onPermissions,
                        testTag = "nav_permissions_button",
                        modifier = Modifier.weight(1f)
                    )
                    DashboardActionTile(
                        icon = Icons.Rounded.Info,
                        title = stringResource(R.string.action_about),
                        subtitle = stringResource(R.string.app_version_label),
                        accent = ElectricBlue,
                        onClick = onAbout,
                        testTag = "nav_about_button",
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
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

    state.needsAccessibilityPromptFor?.let { featureName ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissAccessibilityPrompt() },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Accessibility Needed") },
            text = {
                Text(
                    "$featureName uses the single Asif's Method Accessibility Service to detect screens and click setup or install buttons safely on demand.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissAccessibilityPrompt()
                        onPermissions()
                    },
                    modifier = Modifier.testTag("accessibility_prompt_open_permissions")
                ) {
                    Text("Open Permissions")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissAccessibilityPrompt() }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SurfaceActionPill(
    icon: ImageVector,
    label: String,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(shape)
            .background(accent.copy(alpha = 0.13f), shape)
            .border(BorderStroke(1.dp, accent.copy(alpha = 0.34f)), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AutomationLaunchCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier.testTag(testTag),
        highlighted = enabled,
        accentColor = accent,
        onClick = if (enabled) onClick else null,
        contentPadding = 13.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = if (enabled) 0.18f else 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(50))
                    .background(accent.copy(alpha = if (enabled) 0.16f else 0.06f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Run $title",
                    tint = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun AutomationBanner(
    state: AutomationState,
    onStop: () -> Unit,
    onResumeIsland: () -> Unit,
    onOpenManager: () -> Unit,
    onDismiss: () -> Unit
) {
    when (state) {
        is AutomationState.Running -> {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                highlighted = true,
                accentColor = ElectricBlue,
                contentPadding = 12.dp
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${state.workflowName}: ${state.stepLabel}",
                            style = MaterialTheme.typography.titleSmall,
                            color = ElectricBlue
                        )
                        if (state.detail.isNotBlank()) {
                            Text(
                                text = state.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    TextButton(
                        onClick = onStop,
                        modifier = Modifier.testTag("dashboard_stop_automation_button")
                    ) {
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
        }

        is AutomationState.WaitingForUser -> {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                highlighted = true,
                accentColor = StatusWarning,
                contentPadding = 12.dp
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${state.workflowName}: Approval Needed",
                            style = MaterialTheme.typography.titleSmall,
                            color = StatusWarning
                        )
                        Text(
                            text = state.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.workflowName == com.example.automation.workflows.IslandSetupWorkflow.WORKFLOW_NAME) {
                        TextButton(
                            onClick = onResumeIsland,
                            modifier = Modifier.testTag("dashboard_resume_island_button")
                        ) {
                            Text("Resume", color = ElectricBlue)
                        }
                    }
                    TextButton(onClick = onStop) {
                        Text("Stop", color = StatusDanger)
                    }
                }
            }
        }

        is AutomationState.Completed -> {
            FeedbackBanner(
                message = "${state.workflowName}: ${state.summary}",
                tone = StatusSuccess,
                icon = Icons.Rounded.CheckCircle,
                onDismiss = onDismiss
            )
        }

        is AutomationState.Failed -> {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                highlighted = true,
                accentColor = StatusDanger,
                contentPadding = 12.dp
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${state.workflowName} failed (${state.failedStep})",
                            style = MaterialTheme.typography.titleSmall,
                            color = StatusDanger
                        )
                        Text(
                            text = state.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.workflowName == com.example.automation.workflows.IslandSetupWorkflow.WORKFLOW_NAME) {
                        TextButton(
                            onClick = onResumeIsland,
                            modifier = Modifier.testTag("dashboard_retry_island_button")
                        ) {
                            Text("Resume", color = ElectricBlue)
                        }
                    } else {
                        TextButton(onClick = onOpenManager) {
                            Text("Review")
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        is AutomationState.Cancelled -> {
            FeedbackBanner(
                message = "${state.workflowName} cancelled safely.",
                tone = StatusWarning,
                onDismiss = onDismiss
            )
        }

        AutomationState.Idle -> Unit
    }
}
