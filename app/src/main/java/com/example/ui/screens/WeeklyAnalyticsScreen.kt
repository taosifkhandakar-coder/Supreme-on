package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.activity.compose.BackHandler
import com.example.domain.TimeAndFormatUtils
import com.example.domain.UsageMetricFilter
import com.example.domain.WeeklyCalendarUtils
import com.example.domain.WeeklySubTab
import com.example.domain.ScreenTimeDisplayMode
import com.example.ui.components.CompleteModeRecoveredHintBanner
import com.example.ui.components.FullModeProvenanceIndicator
import com.example.ui.components.GuruSegmentedBar
import com.example.ui.components.HistoricalWeekPickerDialog
import com.example.ui.components.RecoveredScreenTimeHelpDialog
import com.example.ui.components.RegisterLegendContext
import com.example.ui.components.ScreenTimeModeBottomSheet
import com.example.ui.components.ScreenTimeModeChip
import com.example.ui.components.SectionHeader
import com.example.ui.components.TelemetryCard
import com.example.ui.components.WeeklyBadgePill
import com.example.ui.theme.LegendContext
import com.example.ui.theme.LocalTelemetryColors
import com.example.ui.viewmodel.SupremeViewModel

@Composable
fun WeeklyAnalyticsScreen(
    viewModel: SupremeViewModel,
    contentPadding: PaddingValues
) {
    val controller = viewModel.weeklyAnalytics
    val tc = LocalTelemetryColors.current

    val activeSubTab by controller.activeSubTab.collectAsStateWithLifecycle()
    val selectedWeekStart by controller.selectedWeekStart.collectAsStateWithLifecycle()
    val historicalWeeks by controller.historicalWeeks.collectAsStateWithLifecycle()
    val overview by controller.weeklyOverviewState.collectAsStateWithLifecycle()
    val dayBasedAvg by controller.dayBasedAverageState.collectAsStateWithLifecycle()
    val independentDist by controller.independentDistributionState.collectAsStateWithLifecycle()
    val distSelectableApps by controller.distributionSelectableApps.collectAsStateWithLifecycle()
    val distCustomStart by controller.distributionCustomStart.collectAsStateWithLifecycle()
    val distCustomEnd by controller.distributionCustomEnd.collectAsStateWithLifecycle()
    val distCumCurve by controller.distributionCumulativeCurve.collectAsStateWithLifecycle()

    val comparison by controller.weeklyComparisonState.collectAsStateWithLifecycle()
    val multiweekSpan by controller.multiweekSpan.collectAsStateWithLifecycle()
    val multiweekCustomStart by controller.multiweekCustomStart.collectAsStateWithLifecycle()
    val multiweekCustomEnd by controller.multiweekCustomEnd.collectAsStateWithLifecycle()
    val screenTimeMode by viewModel.screenTimeDisplayMode.collectAsStateWithLifecycle()
    val recoveryOverview by viewModel.recoveryOverview.collectAsStateWithLifecycle()

    var showWeekPicker by remember { mutableStateOf(false) }
    var showDistAppPicker by remember { mutableStateOf(false) }
    var showModeSheet by remember { mutableStateOf(false) }
    var showRecoveryHelp by remember { mutableStateOf(false) }
    val todayWeekSat = WeeklyCalendarUtils.startOfSatFriWeek(TimeAndFormatUtils.todayLocalDate())
    val isCurrentWeek = selectedWeekStart >= todayWeekSat
    val weekEndFri = WeeklyCalendarUtils.endOfSatFriWeek(selectedWeekStart)
    val weekRangeLabel = WeeklyCalendarUtils.formatWeekRangeLabel(selectedWeekStart, weekEndFri)

    val showGeneralWeekNavigator = activeSubTab != WeeklySubTab.DISTRIBUTION &&
        activeSubTab != WeeklySubTab.WEEKDAYS

    RegisterLegendContext(
        when (activeSubTab) {
            WeeklySubTab.OVERVIEW -> LegendContext.WEEKLY_OVERVIEW
            WeeklySubTab.WEEKDAYS -> LegendContext.WEEKLY_WEEKDAYS
            WeeklySubTab.DISTRIBUTION -> LegendContext.WEEKLY_DISTRIBUTION
            WeeklySubTab.COMPARE -> LegendContext.WEEKLY_COMPARE
        }
    )

    BackHandler(enabled = activeSubTab != WeeklySubTab.OVERVIEW) {
        controller.selectSubTab(WeeklySubTab.OVERVIEW)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("weekly_analytics_screen"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "wk_top_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader(
                    title = "Weekly Analytics",
                    subtitle = "Sat–Fri usage trends & breakdown",
                    isScreenHeader = true,
                    modifier = Modifier.weight(1f)
                )
                ScreenTimeModeChip(
                    mode = screenTimeMode,
                    hasRecoveredData = recoveryOverview.hasAnyRecoveredData,
                    onClick = { showModeSheet = true }
                )
            }
        }

        if (recoveryOverview.hasAnyRecoveredData || recoveryOverview.conflictDaysCount > 0) {
            item(key = "wk_provenance_banner") {
                if (screenTimeMode == ScreenTimeDisplayMode.COMPLETE) {
                    CompleteModeRecoveredHintBanner(
                        recoveredMs = recoveryOverview.totalRecoveredDeviceScreenOnMs
                            .takeIf { it > 0L } ?: recoveryOverview.totalRecoveredAppMs,
                        onSwitchToFull = { viewModel.setScreenTimeDisplayMode(ScreenTimeDisplayMode.FULL) }
                    )
                } else {
                    FullModeProvenanceIndicator(
                        recoveredMs = recoveryOverview.totalRecoveredDeviceScreenOnMs
                            .takeIf { it > 0L } ?: recoveryOverview.totalRecoveredAppMs,
                        conflictDaysCount = recoveryOverview.conflictDaysCount,
                        onInfoClick = { showRecoveryHelp = true }
                    )
                }
            }
        }

        // Dedicated Sub-Tabs Segmented Bar matching UsageScreen
        item(key = "wk_subtabs_strip") {
            GuruSegmentedBar(
                items = WeeklySubTab.entries.map { it.label },
                selectedIndex = WeeklySubTab.entries.indexOf(activeSubTab).coerceAtLeast(0),
                onSelect = { idx -> controller.selectSubTab(WeeklySubTab.entries[idx]) },
                testTags = WeeklySubTab.entries.map { "weekly_subtab_${it.name.lowercase()}" },
                activeColor = if (activeSubTab == WeeklySubTab.DISTRIBUTION) tc.amber else tc.cyan
            )
        }

        // General Saturday–Friday Week Navigator (hidden on independent Distribution & all-time Weekdays)
        if (showGeneralWeekNavigator) {
            item(key = "wk_week_navigator") {
                TelemetryCard(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = { controller.goToPreviousWeek() },
                            modifier = Modifier.testTag("weekly_prev_week_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = "Previous week",
                                tint = tc.cyan
                            )
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(tc.cardElevated.copy(alpha = 0.72f))
                                .clickable { showWeekPicker = true }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("weekly_open_picker_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CalendarMonth,
                                contentDescription = null,
                                tint = tc.cyan,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.size(6.dp))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = weekRangeLabel,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (isCurrentWeek) "Current Week · Sat–Fri" else "Historical · Tap to pick",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = if (isCurrentWeek) tc.amber else tc.textMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        IconButton(
                            onClick = { controller.goToNextWeek() },
                            enabled = !isCurrentWeek,
                            modifier = Modifier.testTag("weekly_next_week_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Next week",
                                tint = if (!isCurrentWeek) tc.cyan else tc.textMuted.copy(alpha = 0.35f)
                            )
                        }
                    }

                    if (!isCurrentWeek) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            WeeklyBadgePill(
                                text = "Jump to Current Week",
                                tint = tc.cyan,
                                modifier = Modifier
                                    .clickable { controller.goToCurrentWeek() }
                                    .testTag("weekly_jump_current_button")
                            )
                        }
                    }
                }
            }
        }

        // Active Sub-Tab Content
        when (activeSubTab) {
            WeeklySubTab.OVERVIEW -> weeklyOverviewItems(
                overview = overview,
                isCurrentWeek = isCurrentWeek,
                onSwipePreviousWeek = { controller.goToPreviousWeek() },
                onSwipeNextWeek = { if (!isCurrentWeek) controller.goToNextWeek() }
            )

            WeeklySubTab.WEEKDAYS -> weeklyWeekdaysItems(snapshot = dayBasedAvg)

            WeeklySubTab.DISTRIBUTION -> weeklyIndependentDistributionItems(
                state = independentDist,
                customStart = distCustomStart,
                customEnd = distCustomEnd,
                getAppIcon = viewModel::getAppIcon,
                onSelectFilter = { controller.selectDistributionFilter(it) },
                onApplyCustomRange = { s, e -> controller.applyDistributionCustomRange(s, e) },
                onOpenAppPicker = { showDistAppPicker = true },
                onClearSelectedApp = { controller.selectDistributionApp(null) },
                cumState = distCumCurve,
                screenTimeMode = screenTimeMode,
                onSelectCumMetric = { controller.selectDistributionCumMetric(it) },
                onSelectCumDataSub = { controller.selectDistributionCumDataSub(it) },
                onSelectCumTransport = { controller.selectDistributionCumTransport(it) }
            )

            WeeklySubTab.COMPARE -> weeklyComparisonItems(
                snapshot = comparison,
                historicalWeeks = historicalWeeks,
                multiweekSpan = multiweekSpan,
                multiweekCustomStart = multiweekCustomStart,
                multiweekCustomEnd = multiweekCustomEnd,
                onSelectBaselineWeek = { controller.selectComparisonBaselineWeek(it) },
                onSelectMultiweekSpan = { controller.selectMultiweekSpan(it) },
                onApplyMultiweekCustomRange = { s, e -> controller.applyMultiweekCustomRange(s, e) }
            )
        }
    }

    if (showWeekPicker) {
        HistoricalWeekPickerDialog(
            title = "Select Saturday–Friday Week",
            weeks = historicalWeeks,
            selectedWeekStart = selectedWeekStart,
            onSelect = { controller.selectWeekStart(it) },
            onDismiss = { showWeekPicker = false }
        )
    }

    if (showDistAppPicker) {
        AppContributionPickerSheet(
            metric = UsageMetricFilter.TIME,
            participatingDaysCount = independentDist.result?.eligibleDaysCount ?: 0,
            apps = distSelectableApps,
            selectedPackageName = independentDist.selectedAppPkg,
            getAppIcon = viewModel::getAppIcon,
            onSelectApp = { controller.selectDistributionApp(it) },
            onDismiss = { showDistAppPicker = false }
        )
    }

    if (showModeSheet) {
        ScreenTimeModeBottomSheet(
            mode = screenTimeMode,
            overview = recoveryOverview,
            onSelectMode = viewModel::setScreenTimeDisplayMode,
            onOpenHelp = {
                showModeSheet = false
                showRecoveryHelp = true
            },
            onDismiss = { showModeSheet = false }
        )
    }

    if (showRecoveryHelp) {
        RecoveredScreenTimeHelpDialog(onDismiss = { showRecoveryHelp = false })
    }
}
