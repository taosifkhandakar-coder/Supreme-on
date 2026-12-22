package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.drawable.Drawable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Usb
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.DateRangePreset
import com.example.monitoring.SubsystemStatus
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueMedium
import com.example.ui.theme.MonoValueSmall

enum class SupremeDestination(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    HOME("home", "Home", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    USAGE("usage", "Usage", Icons.Filled.Schedule, Icons.Outlined.Schedule),
    WEEKLY("weekly", "Weekly", Icons.Filled.CalendarMonth, Icons.Outlined.CalendarMonth),
    BATTERY("battery", "Battery", Icons.Filled.BatteryChargingFull, Icons.Outlined.BatteryChargingFull),
    NETWORK("network", "Network", Icons.Filled.Wifi, Icons.Outlined.Wifi),
    DEVICES("devices", "Devices", Icons.Filled.Usb, Icons.Outlined.Usb),
    SETTINGS("settings", "Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
}

@Composable
fun TelemetryCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    borderColor: Color? = null,
    containerColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val tc = LocalTelemetryColors.current
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
        shape = RoundedCornerShape(20.dp),
        color = containerColor ?: MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.9.dp, borderColor ?: tc.cardBorder.copy(alpha = 0.85f)),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(contentPadding), content = content)
    }
}

@Composable
fun GuruHeroCard(
    accent: Color,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val tc = LocalTelemetryColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
        tonalElevation = 2.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accent.copy(alpha = 0.08f),
                            Color.Transparent
                        )
                    )
                )
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    }
}

@Composable
fun GuruIconCircle(
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
    iconSize: Dp = 17.dp
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.14f))
            .border(0.8.dp, tint.copy(alpha = 0.25f), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    isScreenHeader: Boolean = false,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val tc = LocalTelemetryColors.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (subtitle != null) {
                Spacer(Modifier.height(1.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (actionLabel != null && onAction != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(tc.cyan.copy(alpha = 0.12f))
                        .border(0.8.dp, tc.cyan.copy(alpha = 0.30f), RoundedCornerShape(50))
                        .clickable(onClick = onAction)
                        .minimumInteractiveComponentSize()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = actionLabel,
                        color = tc.cyan,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
            trailingContent?.invoke()
            if (isScreenHeader) {
                GlobalLegendInfoButton()
            }
        }
    }
}

@Composable
fun GuruSegmentedBar(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    testTags: List<String>? = null,
    activeColor: Color = LocalTelemetryColors.current.cyan,
    scrollable: Boolean = false,
    weights: List<Float>? = null
) {
    val tc = LocalTelemetryColors.current
    val trackShape = RoundedCornerShape(16.dp)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = trackShape,
        color = tc.cardElevated,
        border = BorderStroke(0.8.dp, tc.cardBorder.copy(alpha = 0.8f))
    ) {
        val rowMod = if (scrollable) {
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(4.dp)
        } else {
            Modifier
                .fillMaxWidth()
                .padding(4.dp)
        }
        Row(
            modifier = rowMod,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { idx, label ->
                val selected = idx == selectedIndex
                val bg by animateColorAsState(
                    targetValue = if (selected) activeColor.copy(alpha = 0.24f) else Color.Transparent,
                    label = "seg_bg_$idx"
                )
                val fg by animateColorAsState(
                    targetValue = if (selected) activeColor else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                    label = "seg_fg_$idx"
                )
                val borderCol = if (selected) activeColor.copy(alpha = 0.65f) else Color.Transparent
                val itemModifier = if (scrollable) {
                    Modifier
                } else {
                    Modifier.weight(weights?.getOrNull(idx)?.coerceAtLeast(0.1f) ?: 1f)
                }
                val tag = testTags?.getOrNull(idx)
                Box(
                    modifier = itemModifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(bg)
                        .border(if (selected) 1.1.dp else 0.8.dp, borderCol, RoundedCornerShape(12.dp))
                        .clickable { onSelect(idx) }
                        .let { if (tag != null) it.testTag(tag) else it }
                        .padding(horizontal = if (scrollable) 14.dp else 4.dp, vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold
                        ),
                        color = fg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
fun MetricTile(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color = LocalTelemetryColors.current.cyan,
    badge: String? = null,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = tc.cardElevated,
        border = BorderStroke(0.8.dp, tc.cardBorder.copy(alpha = 0.75f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                GuruIconCircle(
                    icon = icon,
                    tint = accent,
                    size = 26.dp,
                    iconSize = 14.dp
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = tc.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = value,
                style = MonoValueMedium.copy(fontSize = 15.5.sp),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (badge != null) {
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.11f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun GuruKvRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = MaterialTheme.colorScheme.onSurface,
    leadingIcon: ImageVector? = null,
    iconTint: Color = LocalTelemetryColors.current.cyan,
    labelMaxLines: Int = 2
) {
    val tc = LocalTelemetryColors.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        ) {
            if (leadingIcon != null) {
                GuruIconCircle(icon = leadingIcon, tint = iconTint, size = 24.dp, iconSize = 13.dp)
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted,
                maxLines = labelMaxLines,
                softWrap = labelMaxLines > 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = value,
            style = MonoValueSmall.copy(fontWeight = FontWeight.SemiBold),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun StatusPill(status: SubsystemStatus, modifier: Modifier = Modifier) {
    val tc = LocalTelemetryColors.current
    val (label, color) = when (status) {
        SubsystemStatus.ACTIVE -> "Active" to tc.emerald
        SubsystemStatus.INACTIVE -> "Inactive" to tc.textMuted
        SubsystemStatus.RESTRICTED -> "Restricted" to tc.amber
        SubsystemStatus.PERMISSION_REQUIRED -> "Perm Req" to tc.coral
        SubsystemStatus.UNAVAILABLE -> "Unavailable" to tc.textMuted
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.14f))
            .border(0.8.dp, color.copy(alpha = 0.40f), RoundedCornerShape(50))
            .padding(horizontal = 9.dp, vertical = 3.dp),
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
            style = MaterialTheme.typography.labelSmall,
            color = color
        )
    }
}

@Composable
fun QualityTag(text: String, accent: Color = LocalTelemetryColors.current.cyan) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(accent.copy(alpha = 0.14f))
            .border(0.7.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.5.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun AppIconBadge(
    drawable: Drawable?,
    appName: String,
    modifier: Modifier = Modifier,
    sizeDp: Int = 40
) {
    val tc = LocalTelemetryColors.current
    val bitmap = remember(drawable) {
        drawable?.let { d ->
            try {
                val bmp = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
                val c = AndroidCanvas(bmp)
                d.setBounds(0, 0, c.width, c.height)
                d.draw(c)
                bmp.asImageBitmap()
            } catch (_: Exception) {
                null
            }
        }
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "$appName icon",
            modifier = modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(if (sizeDp <= 32) 9.dp else 12.dp))
        )
    } else {
        Box(
            modifier = modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape(if (sizeDp <= 32) 9.dp else 12.dp))
                .background(tc.cardElevated)
                .border(0.8.dp, tc.cardBorder, RoundedCornerShape(if (sizeDp <= 32) 9.dp else 12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = appName.take(2).uppercase(),
                style = MaterialTheme.typography.labelLarge,
                color = tc.cyan
            )
        }
    }
}

/**
 * Battery Guru-inspired docked AMOLED navigation bar with animated pill indicator.
 * Strictly applies navigationBarsPadding() so system gesture pills / 3-button bars never overlap.
 */
@Composable
fun FloatingBottomNavBar(
    current: SupremeDestination,
    onSelect: (SupremeDestination) -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 6.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
            border = BorderStroke(0.9.dp, tc.cardBorder),
            shadowElevation = 12.dp,
            tonalElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SupremeDestination.entries.forEach { dest ->
                    val selected = dest == current
                    val pillBg by animateColorAsState(
                        if (selected) tc.cyan.copy(alpha = 0.16f) else Color.Transparent,
                        label = "nav_pill"
                    )
                    val fg by animateColorAsState(
                        if (selected) tc.cyan else tc.textMuted,
                        label = "nav_fg"
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(pillBg)
                            .clickable { onSelect(dest) }
                            .minimumInteractiveComponentSize()
                            .padding(vertical = 4.dp, horizontal = 1.dp)
                            .testTag("nav_${dest.route}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                            contentDescription = dest.label,
                            tint = fg,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = dest.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 8.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Clip
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact, icon-only global floating refresh button pinned at the right corner.
 * Refreshes visible UI cleanly without creating samples or altering measurements.
 */
@Composable
fun GlobalRefreshFab(
    onRefresh: () -> Unit,
    isRefreshing: Boolean = false,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val rotation = remember { Animatable(0f) }

    LaunchedEffect(isRefreshing) {
        if (isRefreshing) {
            while (true) {
                rotation.animateTo(
                    targetValue = rotation.value + 360f,
                    animationSpec = tween(durationMillis = 650, easing = LinearEasing)
                )
            }
        } else {
            rotation.snapTo(0f)
        }
    }

    val borderColor by animateColorAsState(
        targetValue = if (isRefreshing) tc.cyan else tc.cyan.copy(alpha = 0.45f),
        label = "refresh_border"
    )

    SmallFloatingActionButton(
        onClick = onRefresh,
        containerColor = if (isRefreshing) tc.cyan.copy(alpha = 0.24f) else tc.cardElevated,
        contentColor = tc.cyan,
        shape = CircleShape,
        modifier = modifier
            .size(48.dp)
            .border(1.2.dp, borderColor, CircleShape)
            .testTag("global_refresh_button")
    ) {
        Icon(
            imageVector = Icons.Filled.Refresh,
            contentDescription = if (isRefreshing) "Refreshing visible data" else "Refresh visible data",
            modifier = Modifier
                .size(20.dp)
                .rotate(rotation.value % 360f)
        )
    }
}

/**
 * Horizontal filter strip for all 10 time presets + Custom Date Range modal.
 */
@Composable
fun DateRangeFilterBar(
    selectedPreset: DateRangePreset,
    customStart: String,
    customEnd: String,
    onSelectPreset: (DateRangePreset) -> Unit,
    onApplyCustomRange: (String, String) -> Unit,
    earliestDate: String? = null,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    var showCustomDialog by remember { mutableStateOf(false) }

    val todayStr = com.example.domain.TimeAndFormatUtils.todayLocalDate()
    val mappedState = remember(selectedPreset, customStart, customEnd) {
        when (selectedPreset) {
            DateRangePreset.TODAY -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.TODAY, offset = 0)
            DateRangePreset.YESTERDAY -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.TODAY, offset = -1)
            DateRangePreset.THIS_WEEK -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.THIS_WEEK, offset = 0)
            DateRangePreset.LAST_7_DAYS -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.LAST_X_DAYS, lastXDays = 7, offset = 0)
            DateRangePreset.LAST_30_DAYS -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.LAST_X_DAYS, lastXDays = 30, offset = 0)
            DateRangePreset.THIS_MONTH -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.THIS_MONTH, offset = 0)
            DateRangePreset.LAST_MONTH -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.THIS_MONTH, offset = -1)
            DateRangePreset.THIS_YEAR -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.THIS_YEAR, offset = 0)
            DateRangePreset.LIFETIME -> com.example.domain.TimeFilterState(com.example.domain.StandardTimePreset.LIFETIME, offset = 0)
            DateRangePreset.CUSTOM -> com.example.domain.TimeFilterState(
                type = com.example.domain.StandardTimePreset.DATE_RANGE,
                rangeStart = customStart,
                rangeEnd = customEnd,
                offset = 0
            )
        }
    }
    var localStateRaw by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(mappedState.encode())
    }
    val localState = com.example.domain.TimeFilterState.decode(localStateRaw, fallback = mappedState)
    var lastSentPreset by remember { mutableStateOf<DateRangePreset?>(selectedPreset) }
    var lastSentStart by remember { mutableStateOf(customStart) }
    var lastSentEnd by remember { mutableStateOf(customEnd) }

    androidx.compose.runtime.LaunchedEffect(selectedPreset, customStart, customEnd) {
        val externalChanged = selectedPreset != lastSentPreset ||
            (selectedPreset == DateRangePreset.CUSTOM && (customStart != lastSentStart || customEnd != lastSentEnd))
        if (externalChanged) {
            localStateRaw = mappedState.encode()
            lastSentPreset = selectedPreset
            lastSentStart = customStart
            lastSentEnd = customEnd
        }
    }

    StandardTimeFilterBar(
        state = localState,
        onStateChange = { next ->
            localStateRaw = next.encode()
            val win = com.example.domain.resolveTimeFilter(
                state = next,
                todayDate = todayStr,
                earliestDate = earliestDate
            )
            when {
                next.type == com.example.domain.StandardTimePreset.TODAY && next.offset == 0 -> {
                    lastSentPreset = DateRangePreset.TODAY
                    onSelectPreset(DateRangePreset.TODAY)
                }
                next.type == com.example.domain.StandardTimePreset.TODAY && next.offset == -1 -> {
                    lastSentPreset = DateRangePreset.YESTERDAY
                    onSelectPreset(DateRangePreset.YESTERDAY)
                }
                next.type == com.example.domain.StandardTimePreset.THIS_WEEK && next.offset == 0 -> {
                    lastSentPreset = DateRangePreset.THIS_WEEK
                    onSelectPreset(DateRangePreset.THIS_WEEK)
                }
                next.type == com.example.domain.StandardTimePreset.LAST_X_DAYS && next.lastXDays == 7 && next.offset == 0 -> {
                    lastSentPreset = DateRangePreset.LAST_7_DAYS
                    onSelectPreset(DateRangePreset.LAST_7_DAYS)
                }
                next.type == com.example.domain.StandardTimePreset.LAST_X_DAYS && next.lastXDays == 30 && next.offset == 0 -> {
                    lastSentPreset = DateRangePreset.LAST_30_DAYS
                    onSelectPreset(DateRangePreset.LAST_30_DAYS)
                }
                next.type == com.example.domain.StandardTimePreset.THIS_MONTH && next.offset == 0 -> {
                    lastSentPreset = DateRangePreset.THIS_MONTH
                    onSelectPreset(DateRangePreset.THIS_MONTH)
                }
                next.type == com.example.domain.StandardTimePreset.THIS_MONTH && next.offset == -1 -> {
                    lastSentPreset = DateRangePreset.LAST_MONTH
                    onSelectPreset(DateRangePreset.LAST_MONTH)
                }
                next.type == com.example.domain.StandardTimePreset.THIS_YEAR && next.offset == 0 -> {
                    lastSentPreset = DateRangePreset.THIS_YEAR
                    onSelectPreset(DateRangePreset.THIS_YEAR)
                }
                next.type == com.example.domain.StandardTimePreset.LIFETIME -> {
                    lastSentPreset = DateRangePreset.LIFETIME
                    onSelectPreset(DateRangePreset.LIFETIME)
                }
                else -> {
                    lastSentPreset = DateRangePreset.CUSTOM
                    lastSentStart = win.startDate
                    lastSentEnd = win.endDate
                    onApplyCustomRange(win.startDate, win.endDate)
                }
            }
        },
        earliestDate = earliestDate,
        testTagPrefix = "filter",
        modifier = modifier
    )

    if (showCustomDialog) {
        var startInput by remember { mutableStateOf(customStart) }
        var endInput by remember { mutableStateOf(customEnd) }
        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = { Text("Custom Date Range") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Enter local calendar dates in YYYY-MM-DD format.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                    OutlinedTextField(
                        value = startInput,
                        onValueChange = { startInput = it },
                        label = { Text("Start Date (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("custom_start_date_input")
                    )
                    OutlinedTextField(
                        value = endInput,
                        onValueChange = { endInput = it },
                        label = { Text("End Date (YYYY-MM-DD)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("custom_end_date_input")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onApplyCustomRange(startInput.trim(), endInput.trim())
                        showCustomDialog = false
                    },
                    modifier = Modifier.testTag("apply_custom_range_button")
                ) {
                    Text("Apply", color = tc.cyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
fun EmptyTelemetryState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp, horizontal = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(62.dp)
                .clip(CircleShape)
                .background(tc.cyan.copy(alpha = 0.10f))
                .border(1.dp, tc.cyan.copy(alpha = 0.25f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = tc.cyan, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = tc.textMuted,
            textAlign = TextAlign.Center
        )
    }
}
