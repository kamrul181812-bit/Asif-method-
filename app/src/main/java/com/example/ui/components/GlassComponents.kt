package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.ElectricBlue
import com.example.ui.theme.LocalAsifColors
import com.example.ui.theme.RoyalPurple
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.util.AppIconBitmapCache

/**
 * Full-bleed atmospheric backdrop with subtle radial purple and electric blue ambient glow.
 * Lightweight Canvas radial gradients — zero heavy blur passes.
 */
@Composable
fun AsifBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val extra = LocalAsifColors.current
    val bg = MaterialTheme.colorScheme.background
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bg)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            extra.glowPurple.copy(alpha = if (extra.isDark) 0.26f else 0.10f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.90f, size.height * 0.06f),
                        radius = size.maxDimension * 0.56f
                    ),
                    center = Offset(size.width * 0.90f, size.height * 0.06f),
                    radius = size.maxDimension * 0.56f
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            extra.glowBlue.copy(alpha = if (extra.isDark) 0.20f else 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.08f, size.height * 0.62f),
                        radius = size.maxDimension * 0.50f
                    ),
                    center = Offset(size.width * 0.08f, size.height * 0.62f),
                    radius = size.maxDimension * 0.50f
                )
            }
    ) {
        content()
    }
}

/**
 * Refined glassmorphism card with subtle specular top edge and optional accent outline.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    accentColor: Color = ElectricBlue,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val extra = LocalAsifColors.current
    val shape = RoundedCornerShape(20.dp)
    val borderBrush = if (highlighted) {
        Brush.linearGradient(
            listOf(
                accentColor.copy(alpha = 0.72f),
                RoyalPurple.copy(alpha = 0.58f)
            )
        )
    } else if (extra.isDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = 0.13f),
                extra.glassBorder.copy(alpha = 0.55f)
            )
        )
    } else {
        Brush.linearGradient(listOf(extra.glassBorder, extra.glassBorder))
    }

    val bgBrush = if (extra.isDark) {
        Brush.verticalGradient(
            listOf(
                extra.glassElevated.copy(alpha = 0.88f),
                extra.glassSurface.copy(alpha = 0.90f)
            )
        )
    } else {
        Brush.verticalGradient(listOf(extra.glassElevated, extra.glassSurface))
    }

    val surfaceModifier = modifier
        .clip(shape)
        .background(bgBrush, shape)
        .border(BorderStroke(1.dp, borderBrush), shape)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)

    Column(
        modifier = surfaceModifier.padding(contentPadding),
        content = content
    )
}

/**
 * Elevated diagonal-gradient hero surface used for the Dashboard Floating Launcher header.
 */
@Composable
fun HeroGlassCard(
    modifier: Modifier = Modifier,
    active: Boolean,
    contentPadding: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val extra = LocalAsifColors.current
    val shape = RoundedCornerShape(24.dp)
    val bgBrush = if (extra.isDark) {
        if (active) {
            Brush.linearGradient(
                listOf(
                    Color(0xF00E2038),
                    Color(0xF0171636)
                )
            )
        } else {
            Brush.linearGradient(
                listOf(
                    Color(0xE810182A),
                    Color(0xE8131B2E)
                )
            )
        }
    } else {
        if (active) {
            Brush.linearGradient(
                listOf(
                    Color(0xFFF0F9FF),
                    Color(0xFFF5F3FF)
                )
            )
        } else {
            Brush.linearGradient(listOf(Color.White, Color(0xFFF8FAFC)))
        }
    }

    val borderBrush = if (active) {
        Brush.linearGradient(
            listOf(
                ElectricBlue.copy(alpha = 0.78f),
                RoyalPurple.copy(alpha = 0.72f)
            )
        )
    } else {
        Brush.verticalGradient(
            listOf(
                if (extra.isDark) Color.White.copy(alpha = 0.16f) else extra.glassBorder,
                extra.glassBorder
            )
        )
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(bgBrush, shape)
            .border(BorderStroke(1.2.dp, borderBrush), shape)
            .padding(contentPadding),
        content = content
    )
}

/**
 * Crisp uppercase section divider header with optional trailing text action.
 */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(
                letterSpacing = 1.1.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (trailing != null) {
            trailing()
        }
    }
}

/**
 * Compact clickable KPI card for Dashboard overview counts.
 */
@Composable
fun MetricStatCard(
    label: String,
    value: String,
    accent: Color,
    icon: ImageVector,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier.testTag(testTag),
        onClick = onClick,
        contentPadding = 12.dp
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accent.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp)
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Consistent inline feedback banner for success, warning, error, or informational updates.
 */
@Composable
fun FeedbackBanner(
    message: String,
    tone: Color,
    icon: ImageVector? = null,
    onDismiss: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val resolvedIcon = icon ?: when (tone) {
        StatusSuccess -> Icons.Rounded.CheckCircle
        StatusDanger, StatusWarning -> Icons.Rounded.ErrorOutline
        else -> Icons.Rounded.Info
    }
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tone.copy(alpha = 0.12f), shape)
            .border(BorderStroke(1.dp, tone.copy(alpha = 0.35f)), shape)
            .padding(start = 12.dp, end = if (onDismiss != null) 4.dp else 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = resolvedIcon,
            contentDescription = null,
            tint = tone,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = tone,
            modifier = Modifier.weight(1f)
        )
        if (onDismiss != null) {
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss",
                    tint = tone,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * Reusable empty state presentation with accent icon badge, clear copy, and optional action.
 */
@Composable
fun EmptyStateCard(
    icon: ImageVector,
    title: String,
    message: String,
    accent: Color = ElectricBlue,
    actionLabel: String? = null,
    actionTestTag: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = 24.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(accent.copy(alpha = 0.14f))
                    .border(BorderStroke(1.dp, accent.copy(alpha = 0.3f)), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(28.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onAction,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    modifier = if (actionTestTag != null) Modifier.testTag(actionTestTag) else Modifier
                ) {
                    Text(actionLabel)
                }
            }
        }
    }
}

/**
 * Brand logo emblem rendered inside a subtle blue-to-purple gradient ring.
 */
@Composable
fun AsifLogoBadge(
    size: Dp = 44.dp,
    glowActive: Boolean = true,
    modifier: Modifier = Modifier
) {
    val ringBrush = if (glowActive) {
        Brush.linearGradient(listOf(ElectricBlue, RoyalPurple))
    } else {
        Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.outlineVariant,
                MaterialTheme.colorScheme.outlineVariant
            )
        )
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(ringBrush)
            .padding(2.dp)
            .clip(CircleShape)
            .background(Color(0xFF090F1F)),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.asif_logo_foreground_1798646147553),
            contentDescription = stringResource(R.string.cd_app_logo),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(CircleShape)
        )
    }
}

/**
 * Minimal top bar respecting status bar safe insets with 48.dp accessible back action.
 */
@Composable
fun AsifTopBar(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("top_bar_back_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.cd_back),
                tint = MaterialTheme.colorScheme.onBackground
            )
        }
        Spacer(modifier = Modifier.width(4.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailing != null) {
            trailing()
        }
    }
}

/**
 * Compact status indicator pill.
 */
@Composable
fun StatusPill(
    label: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val bg by animateColorAsState(
        targetValue = color.copy(alpha = 0.14f),
        animationSpec = tween(220),
        label = "status_pill_bg"
    )
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = bg,
        border = BorderStroke(1.dp, color.copy(alpha = 0.36f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = color,
                maxLines = 1
            )
        }
    }
}

/**
 * Polished icon action tile used on the Dashboard and management screens.
 */
@Composable
fun DashboardActionTile(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    accent: Color = MaterialTheme.colorScheme.primary,
    showChevron: Boolean = false,
    highlighted: Boolean = false,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier.testTag(testTag),
        highlighted = highlighted,
        accentColor = accent,
        onClick = onClick,
        contentPadding = 13.dp
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.15f))
                    .border(BorderStroke(1.dp, accent.copy(alpha = 0.25f)), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(19.dp)
                )
            }
            Spacer(modifier = Modifier.width(11.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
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
            if (showChevron) {
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Loads and displays an actual installed app's icon lazily from AppIconBitmapCache.
 */
@Composable
fun InstalledAppIcon(
    packageName: String,
    contentDescription: String,
    iconCache: AppIconBitmapCache,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(packageName) { mutableStateOf<Bitmap?>(iconCache.getCached(packageName)) }

    LaunchedEffect(packageName) {
        if (bitmap == null) {
            bitmap = iconCache.loadIcon(packageName, targetSizePx = 128)
        }
    }

    val currentBitmap = bitmap
    if (currentBitmap != null) {
        Image(
            bitmap = currentBitmap.asImageBitmap(),
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.Apps,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(size * 0.56f)
            )
        }
    }
}
