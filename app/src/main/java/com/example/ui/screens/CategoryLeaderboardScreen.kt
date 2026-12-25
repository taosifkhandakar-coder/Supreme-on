package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.Search
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.AppCategoryRankId
import com.example.domain.CategoryRankedAppEntry
import com.example.domain.RankingPeriod
import com.example.domain.TimeAndFormatUtils
import com.example.domain.TimeFilterState
import com.example.domain.fromRankingPeriod
import com.example.domain.toRankingPeriod
import com.example.ui.components.AppIconBadge
import com.example.ui.components.BatteryProgressBar
import com.example.ui.components.EmptyTelemetryState
import com.example.ui.components.GlobalLegendInfoButton
import com.example.ui.components.QualityTag
import com.example.ui.components.RegisterLegendContext
import com.example.ui.components.StandardTimeFilterBar
import com.example.ui.components.TelemetryCard
import com.example.ui.components.UsageOverviewPipeCard
import com.example.ui.components.UsagePipeCell
import com.example.ui.components.categoryAccent
import com.example.ui.components.categoryIcon
import com.example.ui.theme.LegendContext
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.theme.MonoValueSmall
import com.example.ui.viewmodel.SupremeViewModel
import java.util.Locale

@Composable
fun CategoryLeaderboardScreen(
    category: AppCategoryRankId,
    initialPeriod: RankingPeriod,
    originPackageName: String?,
    viewModel: SupremeViewModel,
    onBack: () -> Unit,
    onOpenAppDetail: (String) -> Unit,
    contentPadding: PaddingValues
) {
    BackHandler(onBack = onBack)
    RegisterLegendContext(LegendContext.CATEGORY_LEADERBOARD)

    val tc = LocalTelemetryColors.current
    var selectedCategoryName by rememberSaveable { mutableStateOf(category.name) }
    val selectedCategory = remember(selectedCategoryName) {
        AppCategoryRankId.entries.firstOrNull { it.name == selectedCategoryName } ?: category
    }
    val accent = categoryAccent(selectedCategory)
    var timeFilterEncoded by rememberSaveable {
        mutableStateOf(TimeFilterState.fromRankingPeriod(initialPeriod).encode())
    }
    val selectedTimeFilter = remember(timeFilterEncoded) {
        TimeFilterState.decode(timeFilterEncoded, TimeFilterState.fromRankingPeriod(initialPeriod))
    }
    val selectedPeriod = remember(selectedTimeFilter) {
        selectedTimeFilter.toRankingPeriod()
    }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    val categoryRowState = rememberLazyListState()
    var lastScrolledCat by remember { mutableStateOf<AppCategoryRankId?>(null) }

    LaunchedEffect(selectedCategory) {
        val idx = AppCategoryRankId.entries.indexOf(selectedCategory)
        if (idx >= 0) {
            categoryRowState.animateScrollToItem(idx)
        }
        if (lastScrolledCat != null && lastScrolledCat != selectedCategory) {
            listState.scrollToItem(0)
        }
        lastScrolledCat = selectedCategory
    }

    val appSettings by viewModel.settings.collectAsStateWithLifecycle()
    val snapshot by remember(selectedCategory, selectedPeriod) {
        viewModel.observeCategoryLeaderboard(selectedCategory, selectedPeriod)
    }.collectAsStateWithLifecycle(initialValue = null)

    var showMinRankDialog by rememberSaveable { mutableStateOf(false) }
    val minRankMinutes = remember(snapshot?.minOnBatteryForegroundMs, appSettings.rankingMinOnBatteryMinutes) {
        val ms = snapshot?.minOnBatteryForegroundMs
        if (ms != null) (ms / 60_000L).toInt().coerceIn(0, 120)
        else appSettings.rankingMinOnBatteryMinutes.coerceIn(0, 120)
    }
    val minRankLabel = if (minRankMinutes == 0) "No min" else "${minRankMinutes}m"

    val allApps = snapshot?.apps.orEmpty()
    val rankedCount = snapshot?.rankedCount ?: allApps.count { it.isRanked }
    val unrankedCount = snapshot?.unrankedCount ?: allApps.count { !it.isRanked }
    val filteredApps = remember(allApps, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) allApps
        else allApps.filter {
            it.appName.lowercase(Locale.ROOT).contains(q) ||
                it.packageName.lowercase(Locale.ROOT).contains(q)
        }
    }
    val filteredRanked = remember(filteredApps) { filteredApps.filter { it.isRanked && it.rank != null } }
    val filteredUnranked = remember(filteredApps) { filteredApps.filter { !it.isRanked || it.rank == null } }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("category_leaderboard_screen"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "cat_lb_topbar") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("category_leaderboard_back")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Icon(
                        imageVector = categoryIcon(selectedCategory),
                        contentDescription = selectedCategory.label,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = selectedCategory.label,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    QualityTag(
                        text = if (unrankedCount > 0) "$rankedCount ranked • $unrankedCount unranked" else "$rankedCount ranked",
                        accent = accent
                    )
                    GlobalLegendInfoButton()
                }
            }
        }

        item(key = "cat_lb_periods") {
            TelemetryCard(contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Switch Ranking Category (11)",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        QualityTag(text = selectedCategory.shortLabel, accent = accent)
                    }
                    LazyRow(
                        state = categoryRowState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cat_lb_category_switcher"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        itemsIndexed(
                            items = AppCategoryRankId.entries,
                            key = { _, cat -> cat.name }
                        ) { _, cat ->
                            val catAccent = categoryAccent(cat)
                            val isSelected = cat == selectedCategory
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedCategoryName = cat.name },
                                leadingIcon = {
                                    Icon(
                                        imageVector = categoryIcon(cat),
                                        contentDescription = null,
                                        tint = if (isSelected) catAccent else tc.textMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = cat.label,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = catAccent.copy(alpha = 0.18f),
                                    selectedLabelColor = catAccent
                                ),
                                modifier = Modifier.testTag("cat_lb_cat_${cat.name.lowercase()}")
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (minRankMinutes == 0) {
                                "All Apps Ranked • ${selectedPeriod.label}"
                            } else {
                                "≥$minRankLabel On-Battery to Rank • ${selectedPeriod.label}"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 6.dp)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .background(tc.emerald.copy(alpha = 0.14f))
                                    .border(0.8.dp, tc.emerald.copy(alpha = 0.45f), RoundedCornerShape(50))
                                    .clickable { showMinRankDialog = true }
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                                    .testTag("cat_lb_min_threshold_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Tune,
                                    contentDescription = "Set minimum time to be ranked",
                                    tint = tc.emerald,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = if (minRankMinutes == 0) "Min: Off" else "Min: $minRankLabel",
                                    style = MonoValueSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                    color = tc.emerald
                                )
                            }
                            QualityTag(text = selectedPeriod.shortLabel, accent = tc.cyan)
                        }
                    }
                    StandardTimeFilterBar(
                        state = selectedTimeFilter,
                        onStateChange = { timeFilterEncoded = it.encode() },
                        testTagPrefix = "cat_lb_filter",
                        showNavigator = false
                    )
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Filter apps by name or package") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cat_lb_search")
                    )
                }
            }
        }

        if (allApps.isNotEmpty()) {
            item(key = "cat_lb_overview") {
                val topRanked = allApps.firstOrNull { it.isRanked && it.rank != null }
                val origin = originPackageName?.let { pkg -> allApps.firstOrNull { it.packageName == pkg } }
                val totalLabel = snapshot?.formattedTotalValue ?: "Rate metric"
                val thirdCell = if (origin != null) {
                    if (origin.isRanked && origin.rank != null) {
                        UsagePipeCell(
                            icon = Icons.Filled.Leaderboard,
                            contentDescription = "Origin app rank",
                            primaryText = "#${origin.rank}/$rankedCount",
                            secondaryText = origin.sharePct?.let {
                                String.format(Locale.US, "%.1f%% share", it)
                            } ?: origin.formattedValue,
                            accent = tc.emerald,
                            highlighted = origin.rank <= 3
                        )
                    } else {
                        UsagePipeCell(
                            icon = Icons.Filled.Leaderboard,
                            contentDescription = "Origin app unranked",
                            primaryText = "Unranked",
                            secondaryText = "<$minRankLabel on battery",
                            accent = tc.textMuted,
                            highlighted = false
                        )
                    }
                } else {
                    UsagePipeCell(
                        icon = categoryIcon(selectedCategory),
                        contentDescription = "Category total",
                        primaryText = totalLabel,
                        secondaryText = if (snapshot?.isRateMetric == true) "rate" else "combined total",
                        accent = accent,
                        available = snapshot?.formattedTotalValue != null
                    )
                }
                UsageOverviewPipeCard(
                    rows = listOf(
                        listOf(
                            UsagePipeCell(
                                icon = Icons.Filled.Apps,
                                contentDescription = "Ranked and unranked apps count",
                                primaryText = "$rankedCount ranked",
                                secondaryText = if (unrankedCount > 0) "$unrankedCount unranked" else selectedPeriod.shortLabel,
                                accent = tc.cyan
                            ),
                            UsagePipeCell(
                                icon = Icons.Filled.EmojiEvents,
                                contentDescription = "Rank 1 leader",
                                primaryText = topRanked?.formattedValue ?: "—",
                                secondaryText = topRanked?.let { "#1 ${it.appName}" } ?: if (minRankMinutes == 0) "No app yet" else "No app ≥$minRankLabel yet",
                                accent = if (topRanked != null) tc.amber else tc.textMuted,
                                available = topRanked != null
                            ),
                            thirdCell
                        )
                    )
                )
            }
        }

        if (snapshot == null) {
            item(key = "cat_lb_loading") {
                TelemetryCard {
                    EmptyTelemetryState(
                        icon = Icons.Filled.Leaderboard,
                        title = "Computing ${selectedCategory.label} Rankings",
                        subtitle = "Evaluating apps for ${selectedPeriod.label}..."
                    )
                }
            }
        } else if (filteredApps.isEmpty()) {
            item(key = "cat_lb_empty") {
                TelemetryCard {
                    EmptyTelemetryState(
                        icon = Icons.Filled.Leaderboard,
                        title = if (allApps.isEmpty()) "No Activity in ${selectedCategory.label}" else "No Matching Apps",
                        subtitle = if (allApps.isEmpty()) {
                            "No apps recorded measurable ${selectedCategory.label.lowercase()} for ${selectedPeriod.label}."
                        } else {
                            "Try clearing or changing your search filter."
                        }
                    )
                }
            }
        } else {
            items(
                items = filteredRanked,
                key = { entry -> "cat_lb_${selectedCategory.name}_${selectedPeriod.name}_${entry.packageName}" }
            ) { entry ->
                CategoryLeaderboardAppRow(
                    entry = entry,
                    accent = accent,
                    isOriginApp = entry.packageName == originPackageName,
                    minRankLabel = minRankLabel,
                    iconDrawable = remember(entry.packageName) { viewModel.getAppIcon(entry.packageName) },
                    onClick = { onOpenAppDetail(entry.packageName) }
                )
            }
            if (filteredUnranked.isNotEmpty()) {
                item(key = "cat_lb_unranked_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (filteredRanked.isNotEmpty()) 6.dp else 0.dp, start = 2.dp, end = 2.dp)
                            .testTag("cat_lb_unranked_header"),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Unranked (${filteredUnranked.size})",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = tc.textMuted
                            )
                            QualityTag(text = "<$minRankLabel on battery", accent = tc.textMuted)
                        }
                        Text(
                            text = "Under $minRankMinutes min foreground on battery • Listed highest to lowest",
                            style = MaterialTheme.typography.labelSmall,
                            color = tc.textMuted.copy(alpha = 0.85f)
                        )
                    }
                }
                items(
                    items = filteredUnranked,
                    key = { entry -> "cat_lb_unranked_${selectedCategory.name}_${selectedPeriod.name}_${entry.packageName}" }
                ) { entry ->
                    CategoryLeaderboardAppRow(
                        entry = entry,
                        accent = accent,
                        isOriginApp = entry.packageName == originPackageName,
                        minRankLabel = minRankLabel,
                        iconDrawable = remember(entry.packageName) { viewModel.getAppIcon(entry.packageName) },
                        onClick = { onOpenAppDetail(entry.packageName) }
                    )
                }
            }
        }
    }

    if (showMinRankDialog) {
        var draftMin by remember(minRankMinutes) { mutableIntStateOf(minRankMinutes.coerceIn(0, 60)) }
        AlertDialog(
            onDismissRequest = { showMinRankDialog = false },
            title = { Text("Minimum Time to Rank") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (draftMin == 0) {
                            "No minimum: every active app is ranked immediately."
                        } else {
                            "Apps must accumulate at least ${draftMin}m of foreground time on battery to join rankings."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = tc.textMuted
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0, 5, 10, 15, 30).forEach { preset ->
                            FilterChip(
                                selected = draftMin == preset,
                                onClick = { draftMin = preset },
                                label = { Text(if (preset == 0) "Off" else "${preset}m") },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("cat_lb_min_preset_$preset")
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Threshold", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = if (draftMin == 0) "No min" else "${draftMin} min",
                            style = MonoValueSmall.copy(fontWeight = FontWeight.Bold),
                            color = tc.emerald
                        )
                    }
                    Slider(
                        value = draftMin.toFloat(),
                        onValueChange = { draftMin = it.toInt().coerceIn(0, 60) },
                        valueRange = 0f..60f,
                        steps = 59,
                        modifier = Modifier.testTag("cat_lb_min_slider")
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.setRankingMinOnBatteryMinutes(draftMin)
                        showMinRankDialog = false
                    },
                    modifier = Modifier.testTag("cat_lb_min_save_btn")
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { showMinRankDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun CategoryLeaderboardAppRow(
    entry: CategoryRankedAppEntry,
    accent: Color,
    isOriginApp: Boolean,
    minRankLabel: String,
    iconDrawable: android.graphics.drawable.Drawable?,
    onClick: () -> Unit
) {
    val tc = LocalTelemetryColors.current
    val isQualifiedRank = entry.isRanked && entry.rank != null
    val isTopThree = isQualifiedRank && entry.rank <= 3
    val rankColor = when {
        !isQualifiedRank -> tc.textMuted
        entry.rank == 1 -> tc.amber
        entry.rank == 2 -> tc.cyan
        entry.rank == 3 -> tc.emerald
        else -> tc.textMuted
    }
    val cardBorder = when {
        isOriginApp -> tc.emerald.copy(alpha = 0.65f)
        isTopThree -> rankColor.copy(alpha = 0.42f)
        !isQualifiedRank -> tc.cardBorder.copy(alpha = 0.55f)
        else -> tc.cardBorder.copy(alpha = 0.85f)
    }
    val rowAccent = if (isQualifiedRank) accent else tc.textMuted

    TelemetryCard(
        onClick = onClick,
        borderColor = cardBorder,
        contentPadding = PaddingValues(13.dp),
        modifier = Modifier.testTag(
            if (isQualifiedRank) "cat_lb_app_${entry.rank}" else "cat_lb_unranked_${entry.packageName}"
        )
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(rankColor.copy(alpha = if (isTopThree) 0.20f else 0.10f))
                    .border(0.8.dp, rankColor.copy(alpha = if (isQualifiedRank) 0.45f else 0.28f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isQualifiedRank) "#${entry.rank}" else "—",
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
                    color = when {
                        isTopThree -> rankColor
                        isQualifiedRank -> MaterialTheme.colorScheme.onSurface
                        else -> tc.textMuted
                    }
                )
            }

            AppIconBadge(
                drawable = iconDrawable,
                appName = entry.appName,
                sizeDp = 38
            )

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = entry.appName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isQualifiedRank) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isOriginApp) {
                        QualityTag(text = "SELECTED", accent = tc.emerald)
                    } else if (!isQualifiedRank) {
                        QualityTag(text = "UNRANKED", accent = tc.textMuted)
                    } else if (entry.isSystemApp) {
                        QualityTag(text = "SYS", accent = tc.textMuted)
                    }
                }
                Text(
                    text = if (isQualifiedRank) {
                        entry.packageName
                    } else {
                        "${TimeAndFormatUtils.formatDurationSeconds(entry.onBatteryForegroundMs)} / $minRankLabel on battery"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = tc.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = entry.formattedValue,
                    style = MonoValueSmall.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
                    color = rowAccent,
                    maxLines = 1,
                    softWrap = false
                )
                entry.sharePct?.let { pct ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(rowAccent.copy(alpha = 0.15f))
                            .border(0.7.dp, rowAccent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 1.5.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1f%% share", pct),
                            style = MonoValueSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                            color = rowAccent,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = "Open App Intelligence for ${entry.appName}",
                tint = tc.textMuted,
                modifier = Modifier.size(18.dp)
            )
        }

        if (entry.relativeFraction > 0f) {
            Spacer(Modifier.height(8.dp))
            BatteryProgressBar(
                fraction = entry.relativeFraction.coerceIn(0.03f, 1f),
                accent = rowAccent,
                heightDp = 5
            )
        }
    }
}
