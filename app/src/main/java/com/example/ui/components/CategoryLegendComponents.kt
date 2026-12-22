package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CategoryId
import com.example.ui.theme.CategoryRegistry
import com.example.ui.theme.CategoryVisual
import com.example.ui.theme.LegendContext
import com.example.ui.theme.LegendScreenSpec
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall

@Stable
class CategoryLegendState {
    var isSheetOpen: Boolean by mutableStateOf(false)
        private set

    private val activeSubContextByRoute = mutableStateMapOf<String, LegendContext>()

    fun reportSubContext(context: LegendContext) {
        if (activeSubContextByRoute[context.routeKey] != context) {
            activeSubContextByRoute[context.routeKey] = context
        }
    }

    fun resolveContext(routeKey: String, fallback: LegendContext): LegendContext =
        activeSubContextByRoute[routeKey] ?: fallback

    fun openLegend() {
        isSheetOpen = true
    }

    fun dismissLegend() {
        isSheetOpen = false
    }
}

val LocalCategoryLegendController = staticCompositionLocalOf<CategoryLegendState?> { null }

/**
 * Registers the current screen or subtab's LegendContext so tapping the global Info (ⓘ) button
 * opens a guide tailored strictly to the visible view.
 */
@Composable
fun RegisterLegendContext(context: LegendContext) {
    val controller = LocalCategoryLegendController.current
    LaunchedEffect(context) {
        controller?.reportSubContext(context)
    }
}

/**
 * Standardized CategoryVisual + theme-resolved Color lookup for composables.
 */
@Composable
fun categoryVisual(id: CategoryId): Pair<CategoryVisual, Color> {
    val tc = LocalTelemetryColors.current
    val visual = CategoryRegistry.get(id)
    return visual to visual.color(tc)
}

@Composable
fun categoryColor(id: CategoryId): Color {
    val tc = LocalTelemetryColors.current
    return CategoryRegistry.get(id).color(tc)
}

/**
 * Compact badge rendering the permanent category symbol (e.g. SOT, WiFi, ↓, °C).
 */
@Composable
fun CategorySymbolChip(
    category: CategoryId,
    modifier: Modifier = Modifier
) {
    val (visual, color) = categoryVisual(category)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .border(0.8.dp, color.copy(alpha = 0.38f), RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = visual.symbol,
            style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = color,
            maxLines = 1
        )
    }
}

/**
 * Global context-aware Information (ⓘ) icon button placed consistently in top headers.
 * Preserves a full >= 48.dp touch target while keeping a sleek 34.dp circular visual indicator.
 */
@Composable
fun GlobalLegendInfoButton(
    modifier: Modifier = Modifier,
    tint: Color = LocalTelemetryColors.current.cyan,
    contentDescription: String = "Symbol and color guide"
) {
    val tc = LocalTelemetryColors.current
    val controller = LocalCategoryLegendController.current ?: return

    IconButton(
        onClick = { controller.openLegend() },
        modifier = modifier.testTag("global_category_legend_button")
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(tc.cardElevated)
                .border(0.9.dp, tint.copy(alpha = 0.42f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = contentDescription,
                tint = tint,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryLegendSheet(
    spec: LegendScreenSpec,
    onDismiss: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.testTag("category_legend_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    GuruIconCircle(
                        icon = Icons.Outlined.Info,
                        tint = tc.cyan,
                        size = 38.dp,
                        iconSize = 20.dp
                    )
                    Column {
                        Text(
                            text = "Symbol & Color Guide",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = spec.screenTitle,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = tc.cyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_category_legend_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close symbol and color guide",
                        tint = tc.textMuted
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = spec.summary,
                style = MaterialTheme.typography.bodySmall,
                color = tc.textMuted
            )

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = tc.cardBorder.copy(alpha = 0.6f))
            Spacer(Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp),
                contentPadding = PaddingValues(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(
                    items = spec.categories.distinct(),
                    key = { it.name }
                ) { categoryId ->
                    val visual = CategoryRegistry.get(categoryId)
                    val color = visual.color(tc)
                    CategoryLegendRow(visual = visual, color = color)
                }

                if (spec.notes.isNotEmpty()) {
                    item(key = "legend_notes") {
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = tc.cardElevated,
                            border = BorderStroke(0.8.dp, tc.cyan.copy(alpha = 0.28f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                spec.notes.forEach { note ->
                                    Text(
                                        text = note.title,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = tc.cyan
                                    )
                                    Text(
                                        text = note.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = tc.textMuted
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

@Composable
private fun CategoryLegendRow(
    visual: CategoryVisual,
    color: Color
) {
    val tc = LocalTelemetryColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = tc.cardElevated,
        border = BorderStroke(0.8.dp, color.copy(alpha = 0.26f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            GuruIconCircle(
                icon = visual.icon,
                tint = color,
                size = 34.dp,
                iconSize = 18.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CategorySymbolChip(category = visual.id)
                    Text(
                        text = visual.displayName,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!visual.unit.isNullOrBlank()) {
                        Text(
                            text = visual.unit,
                            style = MonoValueSmall.copy(fontSize = 9.5.sp),
                            color = tc.textMuted,
                            maxLines = 1
                        )
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = visual.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = tc.textMuted
                )
            }
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color)
                    .border(0.6.dp, color.copy(alpha = 0.55f), CircleShape)
            )
        }
    }
}
