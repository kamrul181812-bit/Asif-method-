package com.example.ui.screens.installmanager

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.automation.AutomationState
import com.example.data.db.InstallQueueItem
import com.example.ui.components.AsifBackdrop
import com.example.ui.components.AsifTopBar
import com.example.ui.components.GlassCard
import com.example.ui.components.InstalledAppIcon
import com.example.ui.components.StatusPill
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.RoyalPurple
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.util.AppIconBitmapCache

@Composable
fun InstallManagerScreen(
    viewModel: InstallManagerViewModel,
    iconCache: AppIconBitmapCache,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isRunning = state.automationState is AutomationState.Running ||
        state.automationState is AutomationState.WaitingForUser

    AsifBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxSize()
            ) {
                AsifTopBar(
                    title = stringResource(R.string.action_install_manager),
                    subtitle = "${state.queue.size} app${if (state.queue.size == 1) "" else "s"} in Work queue",
                    onBack = onBack,
                    trailing = {
                        if (state.queue.isNotEmpty()) {
                            IconButton(
                                onClick = viewModel::resetStatuses,
                                modifier = Modifier.testTag("install_reset_statuses_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = "Reset queue statuses",
                                    tint = ElectricBlue
                                )
                            }
                        }
                    }
                )

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Add Play URL or package name card
                    item(key = "add_card") {
                        GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                            Text(
                                text = "Add App via Play URL or Package ID",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedTextField(
                                value = state.inputText,
                                onValueChange = viewModel::updateInput,
                                placeholder = { Text("https://play.google.com/store/apps/details?id=...") },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = ElectricBlue,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("install_url_input")
                            )

                            state.parsedPreview?.let { preview ->
                                Spacer(modifier = Modifier.height(6.dp))
                                if (preview.isValid && preview.packageName != null) {
                                    Text(
                                        text = "Detected: ${preview.packageName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StatusSuccess
                                    )
                                } else if (!preview.errorMessage.isNullOrBlank()) {
                                    Text(
                                        text = preview.errorMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusDanger
                                    )
                                }
                            }

                            state.feedbackMessage?.let { msg ->
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (state.feedbackIsError) StatusDanger else StatusSuccess
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                Button(
                                    onClick = viewModel::addAppFromInput,
                                    enabled = state.parsedPreview?.isValid == true,
                                    modifier = Modifier.testTag("install_add_app_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Add to Queue")
                                }
                            }
                        }
                    }

                    // Automation controls & live status
                    item(key = "automation_controls") {
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            highlighted = isRunning,
                            contentPadding = 14.dp
                        ) {
                            Text(
                                text = "Workflow Controls",
                                style = MaterialTheme.typography.labelLarge,
                                color = ElectricBlue
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            AutomationStatusSummary(state.automationState)
                            Spacer(modifier = Modifier.height(10.dp))

                            if (isRunning) {
                                Button(
                                    onClick = viewModel::stopAutomation,
                                    colors = ButtonDefaults.buttonColors(containerColor = StatusDanger),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("automation_stop_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Stop,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Stop Automation")
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = viewModel::startIslandSetup,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("run_island_setup_button")
                                    ) {
                                        Text("Island Setup", maxLines = 1)
                                    }
                                    Button(
                                        onClick = viewModel::startWorkPlayStoreInstall,
                                        enabled = state.queue.isNotEmpty(),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("run_work_play_install_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.PlayArrow,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Install All", maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    // Queue header
                    if (state.queue.isEmpty()) {
                        item(key = "empty_queue") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 28.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "No apps queued yet. Paste a Play Store URL or package ID above.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        itemsIndexed(state.queue, key = { _, item -> item.id }) { index, item ->
                            val (statusLabel, statusColor) = when (item.status) {
                                InstallQueueItem.STATUS_INSTALLED -> "Installed" to StatusSuccess
                                InstallQueueItem.STATUS_SKIPPED -> "Skipped" to ElectricBlue
                                InstallQueueItem.STATUS_FAILED -> "Failed" to StatusDanger
                                InstallQueueItem.STATUS_UNAVAILABLE -> "Unavailable" to StatusWarning
                                InstallQueueItem.STATUS_NEEDS_APPROVAL -> "Approval" to StatusWarning
                                else -> "Pending" to RoyalPurple
                            }

                            GlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("queue_item_${item.packageName}"),
                                contentPadding = 12.dp
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    InstalledAppIcon(
                                        packageName = item.packageName,
                                        contentDescription = item.displayName,
                                        iconCache = iconCache,
                                        size = 36.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.packageName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (item.statusNote.isNotBlank()) {
                                            Text(
                                                text = item.statusNote,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = statusColor,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    StatusPill(label = statusLabel, color = statusColor)
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    IconButton(
                                        onClick = { viewModel.moveItem(index, -1) },
                                        enabled = index > 0
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowUp,
                                            contentDescription = stringResource(R.string.cd_move_up),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.moveItem(index, 1) },
                                        enabled = index < state.queue.lastIndex
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = stringResource(R.string.cd_move_down),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    IconButton(
                                        onClick = { viewModel.removeItem(item.id) },
                                        modifier = Modifier.testTag("remove_queue_${item.packageName}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Remove from queue",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Recent Automation Logs
                    if (state.recentLogs.isNotEmpty()) {
                        item(key = "logs_header") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Recent Automation Activity",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = RoyalPurple,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = viewModel::clearLogs) {
                                    Text("Clear")
                                }
                            }
                        }
                        item(key = "logs_card") {
                            GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 12.dp) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    state.recentLogs.take(8).forEach { entry ->
                                        val color = when (entry.outcome) {
                                            "SUCCESS" -> StatusSuccess
                                            "SKIPPED" -> ElectricBlue
                                            "NEEDS_APPROVAL" -> StatusWarning
                                            else -> StatusDanger
                                        }
                                        Column {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = entry.workflowName,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = MaterialTheme.colorScheme.onBackground
                                                )
                                                StatusPill(label = entry.outcome.replace('_', ' '), color = color)
                                            }
                                            Text(
                                                text = entry.summary,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun AutomationStatusSummary(state: AutomationState) {
    when (state) {
        AutomationState.Idle -> {
            Text(
                text = "Ready. Use floating shortcuts (Island above hub, Work Play Store below) or launch directly here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        is AutomationState.Running -> {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                StatusPill(label = "${state.workflowName}: ${state.stepLabel}", color = ElectricBlue)
                if (state.detail.isNotBlank()) {
                    Text(
                        text = state.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        is AutomationState.WaitingForUser -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(label = "Approval Needed", color = StatusWarning)
                Text(
                    text = state.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusWarning
                )
            }
        }

        is AutomationState.Completed -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(label = "${state.workflowName} Done", color = StatusSuccess)
                Text(
                    text = state.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        is AutomationState.Failed -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(label = "${state.workflowName} Failed", color = StatusDanger)
                Text(
                    text = "${state.failedStep}: ${state.reason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = StatusDanger
                )
            }
        }

        is AutomationState.Cancelled -> {
            StatusPill(label = "${state.workflowName} Cancelled", color = StatusWarning)
        }
    }
}
