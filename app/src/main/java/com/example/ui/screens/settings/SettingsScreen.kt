package com.example.ui.screens.settings

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Shop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.db.UserSettings
import com.example.ui.components.AsifBackdrop
import com.example.ui.components.AsifLogoBadge
import com.example.ui.components.AsifTopBar
import com.example.ui.components.GlassCard
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.RoyalPurple
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenBackup: () -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showPinDialog by remember { mutableStateOf(false) }

    AsifBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                AsifTopBar(
                    title = stringResource(R.string.action_settings),
                    onBack = onBack
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Live compact overlay preview
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        highlighted = true,
                        contentPadding = 14.dp
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "V2 Overlay Preview",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = "1+1 / 2+2 / 3+3 vertical • ${settings.dockSide.lowercase().replaceFirstChar { it.uppercase() }} edge",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "Island above • Work Play below • Chevron toggles",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ElectricBlue
                                )
                            }
                            val chevronSize = (settings.iconSizeDp * 0.48f).dp
                            Column(
                                modifier = Modifier.alpha(settings.buttonOpacity),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size((settings.iconSizeDp * 0.65f).dp)
                                        .clip(CircleShape)
                                        .background(ElectricBlue.copy(alpha = 0.22f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.RocketLaunch,
                                        contentDescription = null,
                                        tint = ElectricBlue,
                                        modifier = Modifier.size((settings.iconSizeDp * 0.34f).dp)
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    if (settings.dockSide == UserSettings.DOCK_RIGHT) {
                                        Box(
                                            modifier = Modifier
                                                .size(chevronSize)
                                                .clip(CircleShape)
                                                .background(ElectricBlue.copy(alpha = 0.18f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                                contentDescription = null,
                                                tint = ElectricBlue,
                                                modifier = Modifier.size(chevronSize * 0.72f)
                                            )
                                        }
                                    }
                                    AsifLogoBadge(
                                        size = (settings.buttonSizeDp * 0.76f).dp,
                                        glowActive = settings.isLauncherEnabled
                                    )
                                    if (settings.dockSide == UserSettings.DOCK_LEFT) {
                                        Box(
                                            modifier = Modifier
                                                .size(chevronSize)
                                                .clip(CircleShape)
                                                .background(ElectricBlue.copy(alpha = 0.18f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                                contentDescription = null,
                                                tint = ElectricBlue,
                                                modifier = Modifier.size(chevronSize * 0.72f)
                                            )
                                        }
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size((settings.iconSizeDp * 0.65f).dp)
                                        .clip(CircleShape)
                                        .background(RoyalPurple.copy(alpha = 0.22f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Shop,
                                        contentDescription = null,
                                        tint = RoyalPurple,
                                        modifier = Modifier.size((settings.iconSizeDp * 0.34f).dp)
                                    )
                                }
                            }
                        }
                    }

                    // Launcher master switch
                    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        SettingsSwitchRow(
                            title = "Floating Launcher",
                            subtitle = "Show floating button above other apps",
                            checked = settings.isLauncherEnabled,
                            testTag = "settings_launcher_switch",
                            onCheckedChange = {
                                viewModel.setLauncherEnabled(
                                    context = context,
                                    enabled = it,
                                    onMissingOverlay = onOpenPermissions
                                )
                            }
                        )
                    }

                    // Floating Appearance sliders + position
                    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        Text(
                            text = "Floating Appearance",
                            style = MaterialTheme.typography.labelLarge,
                            color = ElectricBlue
                        )
                        Spacer(modifier = Modifier.height(10.dp))

                        Text(
                            text = "Button size: ${settings.buttonSizeDp} dp",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Slider(
                            value = settings.buttonSizeDp.toFloat(),
                            onValueChange = { viewModel.setButtonSize(it.roundToInt()) },
                            valueRange = 38f..64f,
                            colors = SliderDefaults.colors(thumbColor = ElectricBlue, activeTrackColor = ElectricBlue)
                        )

                        Text(
                            text = "Icon size: ${settings.iconSizeDp} dp",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Slider(
                            value = settings.iconSizeDp.toFloat(),
                            onValueChange = { viewModel.setIconSize(it.roundToInt()) },
                            valueRange = 30f..52f,
                            colors = SliderDefaults.colors(thumbColor = RoyalPurple, activeTrackColor = RoyalPurple)
                        )

                        Text(
                            text = "Opacity: ${(settings.buttonOpacity * 100).roundToInt()}%",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Slider(
                            value = settings.buttonOpacity,
                            onValueChange = viewModel::setButtonOpacity,
                            valueRange = 0.4f..1.0f,
                            colors = SliderDefaults.colors(thumbColor = ElectricBlue, activeTrackColor = ElectricBlue)
                        )

                        Spacer(modifier = Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Dock position",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = settings.dockSide == UserSettings.DOCK_LEFT,
                                onClick = { viewModel.setDockSide(UserSettings.DOCK_LEFT) },
                                label = { Text("Left") },
                                modifier = Modifier.testTag("dock_left_chip")
                            )
                            FilterChip(
                                selected = settings.dockSide == UserSettings.DOCK_RIGHT,
                                onClick = { viewModel.setDockSide(UserSettings.DOCK_RIGHT) },
                                label = { Text("Right") },
                                modifier = Modifier.testTag("dock_right_chip")
                            )
                        }
                    }

                    // Behavior toggles
                    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        Text(
                            text = "Behavior",
                            style = MaterialTheme.typography.labelLarge,
                            color = ElectricBlue
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        SettingsSwitchRow(
                            title = "Animations",
                            subtitle = "Expand, press & edge-snap motion",
                            checked = settings.animationsEnabled,
                            testTag = "settings_animations_switch",
                            onCheckedChange = viewModel::setAnimationsEnabled
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 8.dp),
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        SettingsSwitchRow(
                            title = "Dark theme",
                            subtitle = "Deep obsidian navy palette",
                            checked = settings.darkThemeEnabled,
                            testTag = "settings_dark_theme_switch",
                            onCheckedChange = viewModel::setDarkThemeEnabled
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 8.dp),
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        SettingsSwitchRow(
                            title = "Haptic feedback",
                            subtitle = "Subtle pulse on long-press & reset",
                            checked = settings.hapticEnabled,
                            testTag = "settings_haptic_switch",
                            onCheckedChange = viewModel::setHapticEnabled
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 8.dp),
                            color = MaterialTheme.colorScheme.outlineVariant
                        )
                        SettingsSwitchRow(
                            title = "Clipboard-only mode",
                            subtitle = "Always copy to clipboard without direct insert",
                            checked = settings.useClipboardFallbackOnly,
                            testTag = "settings_clipboard_only_switch",
                            onCheckedChange = viewModel::setClipboardFallbackOnly
                        )
                    }

                    // Security & Data
                    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        Text(
                            text = "Security & Data",
                            style = MaterialTheme.typography.labelLarge,
                            color = RoyalPurple
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        SettingsSwitchRow(
                            title = "App PIN lock",
                            subtitle = if (settings.isAppLockEnabled) "Enabled on launch" else "Off",
                            checked = settings.isAppLockEnabled,
                            testTag = "settings_pin_lock_switch",
                            onCheckedChange = { enable ->
                                if (enable) showPinDialog = true else viewModel.disablePinLock()
                            }
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.resetAllSequences() },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_reset_all_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Reset All", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onOpenBackup,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("settings_backup_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Backup,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Backup", maxLines = 1)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    if (showPinDialog) {
        var pin by remember { mutableStateOf("") }
        var confirmPin by remember { mutableStateOf("") }
        val mismatch = confirmPin.isNotEmpty() && pin != confirmPin
        val valid = pin.length in 4..8 && pin == confirmPin

        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            icon = { Icon(Icons.Rounded.Lock, contentDescription = null, tint = ElectricBlue) },
            title = { Text("Set App PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) pin = it },
                        label = { Text("4–8 digit PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { if (it.length <= 8 && it.all(Char::isDigit)) confirmPin = it },
                        label = { Text("Confirm PIN") },
                        isError = mismatch,
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.enablePinLock(pin)
                        showPinDialog = false
                    },
                    enabled = valid
                ) {
                    Text("Enable")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
