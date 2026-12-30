package com.example.ui.screens.about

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.ui.components.AsifBackdrop
import com.example.ui.components.AsifLogoBadge
import com.example.ui.components.AsifTopBar
import com.example.ui.components.GlassCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.RoyalPurple

@Composable
fun AboutScreen(onBack: () -> Unit) {
    AsifBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 560.dp).fillMaxSize()) {
                AsifTopBar(
                    title = stringResource(R.string.action_about),
                    onBack = onBack
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        highlighted = true,
                        contentPadding = 18.dp
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AsifLogoBadge(size = 54.dp, glowActive = true)
                            Spacer(modifier = Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = stringResource(R.string.app_tagline),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                StatusPill(
                                    label = "Version ${BuildConfig.VERSION_NAME}",
                                    color = ElectricBlue
                                )
                            }
                        }
                    }

                    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        Text(
                            text = "How It Works",
                            style = MaterialTheme.typography.labelLarge,
                            color = ElectricBlue
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "• Tap the floating hub to expand/collapse shortcuts and silently reset every app's sequence to its first value.\n" +
                                "• Long-press an app icon to silently paste its next saved value and advance only that app's counter.\n" +
                                "• Drag the hub anywhere to dock it on the left or right edge.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    GlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = 14.dp) {
                        Text(
                            text = "Privacy & Limitations",
                            style = MaterialTheme.typography.labelLarge,
                            color = RoyalPurple
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "• All values are encrypted locally with Android Keystore AES-256-GCM.\n" +
                                "• Zero cloud sync, analytics, or clipboard uploads.\n" +
                                "• Some secure or custom third-party input fields block direct text insertion; in those cases values copy to clipboard automatically for manual paste.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
