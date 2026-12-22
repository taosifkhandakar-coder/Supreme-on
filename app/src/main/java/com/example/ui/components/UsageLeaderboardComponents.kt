package com.example.ui.components

import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueLarge
import com.example.ui.theme.MonoValueSmall

data class UsagePipeCell(
    val icon: ImageVector,
    val contentDescription: String,
    val primaryText: String,
    val secondaryText: String? = null,
    val accent: Color,
    val available: Boolean = true,
    val highlighted: Boolean = false,
    val weight: Float = 1f
)

data class UsageStarMetric(
    val primaryValue: String,
    val subLabel: String,
    val accent: Color,
    val barFraction: Float
)

/**
 * Compact overview summary pipe card for the top of the Usage "By App" tab,
 * following the Ranking page's high-contrast, low-text pipe aesthetic.
 */
@Composable
fun UsageOverviewPipeCard(
    rows: List<List<UsagePipeCell>>,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    TelemetryCard(
        contentPadding = PaddingValues(10.dp),
        modifier = modifier
    ) {
        UsageMultiRowPipeBox(rows = rows)
    }
}

/**
 * Unified Ranking-style app card for the Usage "By App" tab (Time, Battery Used,
 * Network Used, and All). Whichever sort option is active becomes the top-right
 * star presentation and drives the indicator bar, while all remaining metrics
 * render in zero-truncation narrow pipe rows below.
 */
@Composable
fun UsageAppLeaderboardCard(
    rank: Int,
    appName: String,
    packageName: String,
    iconDrawable: Drawable?,
    starMetric: UsageStarMetric,
    pipeRows: List<List<UsagePipeCell>>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val rankAccent = when (rank) {
        1 -> tc.amber
        2 -> tc.cyan
        3 -> tc.emerald
        else -> tc.textMuted
    }

    TelemetryCard(
        onClick = onClick,
        borderColor = if (rank <= 3) rankAccent.copy(alpha = 0.38f) else tc.cardBorder.copy(alpha = 0.88f),
        contentPadding = PaddingValues(14.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(rankAccent.copy(alpha = if (rank <= 3) 0.20f else 0.12f))
                    .border(0.8.dp, rankAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "#$rank",
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
                    color = if (rank <= 3) rankAccent else MaterialTheme.colorScheme.onSurface
                )
            }
            AppIconBadge(drawable = iconDrawable, appName = appName, sizeDp = 38)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = appName,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = packageName,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = tc.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = starMetric.primaryValue,
                    style = MonoValueLarge.copy(fontSize = 16.5.sp, fontWeight = FontWeight.Bold),
                    color = starMetric.accent,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = starMetric.subLabel,
                    style = MonoValueSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Medium),
                    color = tc.textMuted,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = "Open details",
                tint = tc.textMuted,
                modifier = Modifier.size(18.dp)
            )
        }

        Spacer(Modifier.height(10.dp))
        BatteryProgressBar(
            fraction = starMetric.barFraction.coerceIn(0f, 1f),
            accent = starMetric.accent,
            heightDp = 6
        )

        if (pipeRows.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            UsageMultiRowPipeBox(rows = pipeRows)
        }
    }
}

/**
 * Ranking-style hierarchy row card for the Usage "By Date" tab (Years -> Months -> Days -> Hours -> Apps),
 * displaying the star metric on the top-right and companion metrics in a clean icon+value pipe bar below.
 */
@Composable
fun UsageHierarchyPipeCard(
    badgeText: String,
    title: String,
    starValue: String,
    starSubLabel: String? = null,
    pipeCells: List<UsagePipeCell>,
    progressFraction: Float,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(tc.cardElevated.copy(alpha = 0.72f))
            .border(0.8.dp, tc.cardBorder.copy(alpha = 0.85f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.18f))
                    .border(0.8.dp, accent.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeText,
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 11.5.sp),
                    color = accent,
                    maxLines = 1
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = starValue,
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
                    color = accent,
                    maxLines = 1,
                    softWrap = false
                )
                if (starSubLabel != null) {
                    Text(
                        text = starSubLabel,
                        style = MonoValueSmall.copy(fontSize = 9.5.sp),
                        color = tc.textMuted,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = "Drill down",
                tint = tc.textMuted,
                modifier = Modifier.size(18.dp)
            )
        }

        if (progressFraction > 0f) {
            Spacer(Modifier.height(8.dp))
            BatteryProgressBar(
                fraction = progressFraction.coerceIn(0.03f, 1f),
                accent = accent,
                heightDp = 5
            )
        }

        if (pipeCells.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            UsageMultiRowPipeBox(rows = listOf(pipeCells))
        }
    }
}

@Composable
fun UsageMultiRowPipeBox(
    rows: List<List<UsagePipeCell>>,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(tc.cardElevated)
            .border(0.8.dp, tc.cardBorder.copy(alpha = 0.78f), RoundedCornerShape(10.dp))
    ) {
        rows.filter { it.isNotEmpty() }.forEachIndexed { rowIdx, cells ->
            if (rowIdx > 0) {
                HorizontalDivider(
                    thickness = 0.7.dp,
                    color = tc.cardBorder.copy(alpha = 0.65f)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                cells.forEachIndexed { cellIdx, cell ->
                    if (cellIdx > 0) {
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 2.dp, vertical = 2.dp)
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(tc.cardBorder.copy(alpha = 0.85f))
                        )
                    }
                    UsagePipeStatCell(
                        cell = cell,
                        modifier = Modifier.weight(cell.weight)
                    )
                }
            }
        }
    }
}

@Composable
private fun UsagePipeStatCell(
    cell: UsagePipeCell,
    modifier: Modifier = Modifier
) {
    val tc = LocalTelemetryColors.current
    val cellShape = RoundedCornerShape(7.dp)
    Column(
        modifier = modifier
            .clip(cellShape)
            .then(
                if (cell.highlighted) {
                    Modifier
                        .background(cell.accent.copy(alpha = 0.14f))
                        .border(0.7.dp, cell.accent.copy(alpha = 0.45f), cellShape)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 4.dp, vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = cell.icon,
                contentDescription = cell.contentDescription,
                tint = if (cell.available) cell.accent else tc.textMuted.copy(alpha = 0.6f),
                modifier = Modifier.size(12.dp)
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = cell.primaryText,
                style = MonoValueSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = when {
                    !cell.available -> tc.textMuted
                    cell.highlighted -> cell.accent
                    else -> MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (cell.secondaryText != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = cell.secondaryText,
                style = MonoValueSmall.copy(
                    fontSize = 9.5.sp,
                    fontWeight = if (cell.highlighted) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (cell.available) cell.accent.copy(alpha = 0.90f) else tc.textMuted.copy(alpha = 0.65f),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
