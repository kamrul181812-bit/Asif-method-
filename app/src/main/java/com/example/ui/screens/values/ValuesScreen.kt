package com.example.ui.screens.values

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.DecryptedSavedValue
import com.example.ui.components.AsifBackdrop
import com.example.ui.components.AsifTopBar
import com.example.ui.components.GlassCard
import com.example.ui.components.InstalledAppIcon
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.RoyalPurple
import com.example.util.AppIconBitmapCache

@Composable
fun ValuesScreen(
    viewModel: ValuesViewModel,
    iconCache: AppIconBitmapCache,
    onBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showAddDialog by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<DecryptedSavedValue?>(null) }
    var deletingItem by remember { mutableStateOf<DecryptedSavedValue?>(null) }

    AsifBackdrop {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.navigationBars,
            floatingActionButton = {
                FloatingActionButton(
                    onClick = { showAddDialog = true },
                    containerColor = ElectricBlue,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.testTag("add_value_fab")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.cd_add_value)
                    )
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(modifier = Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                    AsifTopBar(
                        title = state.appLabel,
                        subtitle = "${state.values.size} value${if (state.values.size == 1) "" else "s"} • Encrypted locally",
                        onBack = onBack,
                        trailing = {
                            Box(modifier = Modifier.padding(end = 12.dp)) {
                                InstalledAppIcon(
                                    packageName = state.packageName,
                                    contentDescription = state.appLabel,
                                    iconCache = iconCache,
                                    size = 32.dp
                                )
                            }
                        }
                    )

                    if (state.values.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(32.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = ElectricBlue,
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "No values added yet",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Tap + to add values in the exact order you want them pasted.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Button(
                                    onClick = { showAddDialog = true },
                                    modifier = Modifier.testTag("empty_add_value_button")
                                ) {
                                    Text("Add Value")
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 92.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            itemsIndexed(state.values, key = { _, item -> item.id }) { index, item ->
                                val isMasked = item.isSensitive && item.id !in state.revealedIds
                                val displayText = if (isMasked) {
                                    "•".repeat(item.plaintext.length.coerceIn(6, 14))
                                } else {
                                    item.plaintext
                                }

                                GlassCard(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("saved_value_card_${item.id}"),
                                    contentPadding = 12.dp
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(RoyalPurple.copy(alpha = 0.2f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = "${index + 1}",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = RoyalPurple
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = item.label,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onBackground,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (item.isSensitive) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Lock,
                                                        contentDescription = "Sensitive",
                                                        tint = ElectricBlue,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                }
                                            }
                                            Text(
                                                text = displayText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (item.isSensitive) {
                                            IconButton(
                                                onClick = { viewModel.toggleReveal(item.id) },
                                                modifier = Modifier.testTag("toggle_reveal_${item.id}")
                                            ) {
                                                Icon(
                                                    imageVector = if (isMasked) Icons.Rounded.Visibility
                                                    else Icons.Rounded.VisibilityOff,
                                                    contentDescription = stringResource(R.string.cd_toggle_visibility),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { viewModel.moveValue(index, -1) },
                                            enabled = index > 0
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                                contentDescription = stringResource(R.string.cd_move_up),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { viewModel.moveValue(index, 1) },
                                            enabled = index < state.values.lastIndex
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                                contentDescription = stringResource(R.string.cd_move_down),
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { editingItem = item },
                                            modifier = Modifier.testTag("edit_value_${item.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Edit,
                                                contentDescription = stringResource(R.string.cd_edit_value),
                                                tint = ElectricBlue,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = { deletingItem = item },
                                            modifier = Modifier.testTag("delete_value_${item.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = stringResource(R.string.cd_delete_value),
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        ValueEditorDialog(
            title = "Add Value",
            initialLabel = "",
            initialValue = "",
            initialSensitive = false,
            onDismiss = { showAddDialog = false },
            onSave = { label, value, sensitive ->
                viewModel.addValue(label, value, sensitive)
                showAddDialog = false
            }
        )
    }

    editingItem?.let { current ->
        ValueEditorDialog(
            title = "Edit Value",
            initialLabel = current.label,
            initialValue = current.plaintext,
            initialSensitive = current.isSensitive,
            onDismiss = { editingItem = null },
            onSave = { label, value, sensitive ->
                viewModel.updateValue(current, label, value, sensitive)
                editingItem = null
            }
        )
    }

    deletingItem?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingItem = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Delete \"${target.label}\"?") },
            text = { Text("This value will be removed from the sequence.") },
            confirmButton = {
                Button(onClick = {
                    viewModel.deleteValue(target.id)
                    deletingItem = null
                }) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingItem = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ValueEditorDialog(
    title: String,
    initialLabel: String,
    initialValue: String,
    initialSensitive: Boolean,
    onDismiss: () -> Unit,
    onSave: (label: String, value: String, sensitive: Boolean) -> Unit
) {
    var label by remember { mutableStateOf(initialLabel) }
    var text by remember { mutableStateOf(initialValue) }
    var isSensitive by remember { mutableStateOf(initialSensitive) }
    var revealInput by remember { mutableStateOf(!initialSensitive) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Name") },
                    placeholder = { Text("e.g. Server Address") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("value_label_input")
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Content") },
                    placeholder = { Text("Text to paste") },
                    visualTransformation = if (isSensitive && !revealInput) {
                        PasswordVisualTransformation()
                    } else {
                        VisualTransformation.None
                    },
                    trailingIcon = {
                        if (isSensitive) {
                            IconButton(onClick = { revealInput = !revealInput }) {
                                Icon(
                                    imageVector = if (revealInput) Icons.Rounded.VisibilityOff
                                    else Icons.Rounded.Visibility,
                                    contentDescription = stringResource(R.string.cd_toggle_visibility)
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("value_content_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Sensitive (mask & flag clipboard)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = isSensitive,
                        onCheckedChange = {
                            isSensitive = it
                            if (it) revealInput = false
                        },
                        modifier = Modifier.testTag("value_sensitive_switch")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(label, text, isSensitive) },
                enabled = label.isNotBlank() && text.isNotEmpty(),
                modifier = Modifier.testTag("value_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
