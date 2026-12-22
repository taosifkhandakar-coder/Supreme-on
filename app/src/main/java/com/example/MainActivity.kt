package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.domain.AppCategoryRankId
import com.example.domain.RankingPeriod
import androidx.compose.runtime.CompositionLocalProvider
import com.example.ui.components.CategoryLegendSheet
import com.example.ui.components.CategoryLegendState
import com.example.ui.components.FloatingBottomNavBar
import com.example.ui.components.GlobalRefreshFab
import com.example.ui.components.LocalCategoryLegendController
import com.example.ui.components.SupremeDestination
import com.example.ui.screens.AppDetailScreen
import com.example.ui.screens.BatteryScreen
import com.example.ui.screens.BatterySessionDetailScreen
import com.example.ui.screens.CategoryLeaderboardScreen
import com.example.ui.screens.DevicesScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.NetworkScreen
import com.example.ui.screens.NetworkSessionDetailScreen
import com.example.ui.screens.PermissionWizardScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.UsageScreen
import com.example.ui.screens.WeeklyAnalyticsScreen
import com.example.ui.theme.CategoryRegistry
import com.example.ui.theme.LegendContext
import com.example.ui.theme.SupremeOnTheme
import com.example.ui.viewmodel.SupremeViewModel
import kotlinx.coroutines.delay

private sealed interface SubScreenNavEntry {
    val id: String

    data class AppDetail(
        override val id: String,
        val packageName: String
    ) : SubScreenNavEntry

    data class CategoryLeaderboard(
        override val id: String,
        val category: AppCategoryRankId,
        val period: RankingPeriod,
        val originPackageName: String?
    ) : SubScreenNavEntry

    data class BatterySession(
        override val id: String,
        val sessionId: Long
    ) : SubScreenNavEntry

    data class NetworkSession(
        override val id: String,
        val sessionId: String
    ) : SubScreenNavEntry

    fun encode(): String = when (this) {
        is AppDetail -> "APP|$id|$packageName"
        is CategoryLeaderboard -> "CAT|$id|${category.name}|${period.name}|${originPackageName.orEmpty()}"
        is BatterySession -> "BAT|$id|$sessionId"
        is NetworkSession -> "NETS|$id|$sessionId"
    }

    companion object {
        fun decode(raw: String): SubScreenNavEntry? {
            val parts = raw.split("|")
            return when (parts.firstOrNull()) {
                "APP" -> if (parts.size >= 3) {
                    AppDetail(id = parts[1], packageName = parts.drop(2).joinToString("|"))
                } else null
                "CAT" -> if (parts.size >= 4) {
                    val cat = AppCategoryRankId.entries.firstOrNull { it.name == parts[2] } ?: return null
                    val per = RankingPeriod.entries.firstOrNull { it.name == parts[3] } ?: RankingPeriod.ALL_TIME
                    val orig = parts.getOrNull(4)?.takeIf { it.isNotEmpty() }
                    CategoryLeaderboard(id = parts[1], category = cat, period = per, originPackageName = orig)
                } else null
                "BAT" -> if (parts.size >= 3) {
                    parts[2].toLongOrNull()?.let { sid -> BatterySession(id = parts[1], sessionId = sid) }
                } else null
                "NETS" -> if (parts.size >= 3) {
                    NetworkSession(id = parts[1], sessionId = parts.drop(2).joinToString("|"))
                } else null
                else -> null
            }
        }
    }
}

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TARGET_TAB = "extra_target_tab"
        const val TARGET_TAB_NETWORK = "network"
    }

    private val externalTabRouteFlow = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleTargetTabIntent(intent)
        enableEdgeToEdge()
        setContent {
            val viewModel: SupremeViewModel = viewModel()
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val externalTabRoute by externalTabRouteFlow.collectAsStateWithLifecycle()

            SupremeOnTheme(themeMode = settings.themeMode) {
                SupremeOnAppShell(
                    viewModel = viewModel,
                    externalTabRoute = externalTabRoute,
                    onConsumeExternalTab = { externalTabRouteFlow.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleTargetTabIntent(intent)
    }

    private fun handleTargetTabIntent(intent: Intent?) {
        val tab = intent?.getStringExtra(EXTRA_TARGET_TAB)
        if (!tab.isNullOrBlank()) {
            externalTabRouteFlow.value = tab
        }
    }
}

@Composable
private fun SupremeOnAppShell(
    viewModel: SupremeViewModel,
    externalTabRoute: String? = null,
    onConsumeExternalTab: () -> Unit = {}
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    var isAppResumed by remember { mutableStateOf(true) }

    var currentTab by rememberSaveable { mutableStateOf(SupremeDestination.HOME) }
    var requestedSettingsPageKey by rememberSaveable { mutableStateOf<String?>(null) }
    var navBackStackRaw by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var nextNavSeq by rememberSaveable { mutableIntStateOf(1) }
    var showWizard by rememberSaveable { mutableStateOf(false) }
    var autoWizardChecked by rememberSaveable { mutableStateOf(false) }
    val saveableStateHolder = rememberSaveableStateHolder()

    LaunchedEffect(externalTabRoute) {
        if (!externalTabRoute.isNullOrBlank()) {
            val target = SupremeDestination.entries.firstOrNull { it.route == externalTabRoute }
            if (target != null) {
                navBackStackRaw = emptyList()
                showWizard = false
                currentTab = target
            }
            onConsumeExternalTab()
        }
    }

    val navBackStack = remember(navBackStackRaw) {
        navBackStackRaw.mapNotNull { SubScreenNavEntry.decode(it) }
    }
    val topNavEntry = navBackStack.lastOrNull()

    fun pushNavEntry(entry: SubScreenNavEntry) {
        navBackStackRaw = navBackStackRaw + entry.encode()
    }

    fun openAppDetail(packageName: String) {
        pushNavEntry(SubScreenNavEntry.AppDetail(id = "sub_${nextNavSeq++}", packageName = packageName))
    }

    fun openCategoryLeaderboard(category: AppCategoryRankId, period: RankingPeriod, originPkg: String?) {
        pushNavEntry(
            SubScreenNavEntry.CategoryLeaderboard(
                id = "sub_${nextNavSeq++}",
                category = category,
                period = period,
                originPackageName = originPkg
            )
        )
    }

    fun openBatterySession(sessionId: Long) {
        pushNavEntry(SubScreenNavEntry.BatterySession(id = "sub_${nextNavSeq++}", sessionId = sessionId))
    }

    fun openNetworkSession(sessionId: String) {
        pushNavEntry(SubScreenNavEntry.NetworkSession(id = "sub_${nextNavSeq++}", sessionId = sessionId))
    }

    fun popNavEntry() {
        val last = navBackStack.lastOrNull()
        if (last != null) {
            navBackStackRaw = navBackStackRaw.dropLast(1)
            saveableStateHolder.removeState(last.id)
        }
    }

    fun clearNavStack() {
        navBackStack.forEach { entry ->
            saveableStateHolder.removeState(entry.id)
        }
        navBackStackRaw = emptyList()
    }

    // Trigger immediate read-only refresh whenever returning to Supreme ON
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isAppResumed = true
                    viewModel.onActivityResumed()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isAppResumed = false
                    viewModel.onActivityPaused()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Show step-by-step Permission Setup Wizard on very first launch
    LaunchedEffect(settings.installEpochMs, settings.wizardCompleted) {
        if (!autoWizardChecked && settings.installEpochMs > 0L) {
            autoWizardChecked = true
            if (!settings.wizardCompleted) {
                showWizard = true
            }
        }
    }

    // Optional automatic UI refresh loop (strictly read-only; independent of background monitoring service)
    LaunchedEffect(settings.autoUiRefreshEnabled, isAppResumed) {
        while (settings.autoUiRefreshEnabled && isAppResumed) {
            delay(5_000L)
            viewModel.runAutoRefreshCycle()
        }
    }

    LaunchedEffect(statusBanner) {
        statusBanner?.let { msg ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(
                message = msg,
                duration = SnackbarDuration.Short
            )
            viewModel.clearStatusBanner()
        }
    }

    val legendState = remember { CategoryLegendState() }
    val activeLegendContext = when {
        showWizard -> LegendContext.PERMISSION_WIZARD
        topNavEntry is SubScreenNavEntry.AppDetail ->
            legendState.resolveContext("sub_app_detail", LegendContext.APP_DETAIL_OVERVIEW)
        topNavEntry is SubScreenNavEntry.CategoryLeaderboard -> LegendContext.CATEGORY_LEADERBOARD
        topNavEntry is SubScreenNavEntry.BatterySession -> LegendContext.BATTERY_SESSION_DETAIL
        topNavEntry is SubScreenNavEntry.NetworkSession -> LegendContext.NETWORK_SESSION_DETAIL
        else -> when (currentTab) {
            SupremeDestination.HOME -> LegendContext.HOME
            SupremeDestination.USAGE -> legendState.resolveContext("tab_usage", LegendContext.USAGE_BY_APP)
            SupremeDestination.WEEKLY -> legendState.resolveContext("tab_weekly", LegendContext.WEEKLY_OVERVIEW)
            SupremeDestination.BATTERY -> legendState.resolveContext("tab_battery", LegendContext.BATTERY_LIVE)
            SupremeDestination.NETWORK -> legendState.resolveContext("tab_network", LegendContext.NETWORK_OVERVIEW)
            SupremeDestination.DEVICES -> LegendContext.DEVICES
            SupremeDestination.SETTINGS -> LegendContext.SETTINGS
        }
    }

    CompositionLocalProvider(LocalCategoryLegendController provides legendState) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isExpanded = maxWidth >= 840.dp
            val onSubScreen = showWizard || topNavEntry != null

            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!isExpanded && !onSubScreen) {
                        FloatingBottomNavBar(
                            current = currentTab,
                            onSelect = { dest ->
                                clearNavStack()
                                showWizard = false
                                currentTab = dest
                            }
                        )
                    }
                }
            ) { innerPadding ->
                Row(modifier = Modifier.fillMaxSize()) {
                    if (isExpanded && !onSubScreen) {
                        NavigationRail(
                            modifier = Modifier.statusBarsPadding().navigationBarsPadding(),
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            SupremeDestination.entries.forEach { dest ->
                                val sel = dest == currentTab
                                NavigationRailItem(
                                    selected = sel,
                                    onClick = {
                                        clearNavStack()
                                        showWizard = false
                                        currentTab = dest
                                    },
                                    icon = {
                                        Icon(
                                            if (sel) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = { Text(dest.label) }
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .statusBarsPadding(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        // Generous bottom clearance prevents bottom nav or GlobalRefreshFab from covering bottom controls
                        val contentPad = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 10.dp,
                            bottom = innerPadding.calculateBottomPadding() + if (showWizard) 24.dp else 80.dp
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 760.dp)
                        ) {
                            when {
                                showWizard -> PermissionWizardScreen(
                                    viewModel = viewModel,
                                    onFinish = { showWizard = false },
                                    contentPadding = contentPad
                                )

                                topNavEntry != null -> saveableStateHolder.SaveableStateProvider(key = topNavEntry.id) {
                                    when (topNavEntry) {
                                        is SubScreenNavEntry.AppDetail -> AppDetailScreen(
                                            packageName = topNavEntry.packageName,
                                            viewModel = viewModel,
                                            onBack = { popNavEntry() },
                                            onOpenCategoryLeaderboard = { cat, period ->
                                                openCategoryLeaderboard(cat, period, topNavEntry.packageName)
                                            },
                                            contentPadding = contentPad
                                        )

                                        is SubScreenNavEntry.CategoryLeaderboard -> CategoryLeaderboardScreen(
                                            category = topNavEntry.category,
                                            initialPeriod = topNavEntry.period,
                                            originPackageName = topNavEntry.originPackageName,
                                            viewModel = viewModel,
                                            onBack = { popNavEntry() },
                                            onOpenAppDetail = { pkg -> openAppDetail(pkg) },
                                            contentPadding = contentPad
                                        )

                                        is SubScreenNavEntry.BatterySession -> BatterySessionDetailScreen(
                                            sessionId = topNavEntry.sessionId,
                                            viewModel = viewModel,
                                            onBack = { popNavEntry() },
                                            contentPadding = contentPad
                                        )

                                        is SubScreenNavEntry.NetworkSession -> NetworkSessionDetailScreen(
                                            sessionId = topNavEntry.sessionId,
                                            viewModel = viewModel,
                                            onBack = { popNavEntry() },
                                            onOpenAppDetail = { pkg -> openAppDetail(pkg) },
                                            contentPadding = contentPad
                                        )
                                    }
                                }

                                else -> saveableStateHolder.SaveableStateProvider(key = "tab_${currentTab.route}") {
                                    when (currentTab) {
                                        SupremeDestination.HOME -> HomeScreen(
                                            viewModel = viewModel,
                                            onOpenUsageTab = { currentTab = SupremeDestination.USAGE },
                                            onOpenAppDetail = { pkg -> openAppDetail(pkg) },
                                            onOpenPermissionWizard = { showWizard = true },
                                            onOpenRecoverSettings = {
                                                requestedSettingsPageKey = "SCREEN_TIME_RECOVERY"
                                                currentTab = SupremeDestination.SETTINGS
                                            },
                                            contentPadding = contentPad
                                        )

                                        SupremeDestination.USAGE -> UsageScreen(
                                            viewModel = viewModel,
                                            onOpenAppDetail = { pkg -> openAppDetail(pkg) },
                                            contentPadding = contentPad
                                        )

                                        SupremeDestination.WEEKLY -> WeeklyAnalyticsScreen(
                                            viewModel = viewModel,
                                            contentPadding = contentPad
                                        )

                                        SupremeDestination.BATTERY -> BatteryScreen(
                                            viewModel = viewModel,
                                            onOpenSessionDetail = { id -> openBatterySession(id) },
                                            onOpenAppDetail = { pkg -> openAppDetail(pkg) },
                                            contentPadding = contentPad
                                        )

                                        SupremeDestination.NETWORK -> NetworkScreen(
                                            viewModel = viewModel,
                                            onOpenAppDetail = { pkg -> openAppDetail(pkg) },
                                            onOpenNetworkSession = { sid -> openNetworkSession(sid) },
                                            contentPadding = contentPad
                                        )

                                        SupremeDestination.DEVICES -> DevicesScreen(
                                            viewModel = viewModel,
                                            contentPadding = contentPad
                                        )

                                        SupremeDestination.SETTINGS -> SettingsScreen(
                                            viewModel = viewModel,
                                            onOpenPermissionWizard = { showWizard = true },
                                            initialPageKey = requestedSettingsPageKey,
                                            onConsumeInitialPageKey = { requestedSettingsPageKey = null },
                                            contentPadding = contentPad
                                        )
                                    }
                                }
                            }
                        }

                        // Global compact icon-only floating refresh button pinned cleanly at right corner
                        if (!showWizard) {
                            GlobalRefreshFab(
                                onRefresh = { viewModel.manualRefreshVisibleUi() },
                                isRefreshing = isRefreshing,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .zIndex(10f)
                                    .padding(
                                        end = 16.dp,
                                        bottom = innerPadding.calculateBottomPadding() + 12.dp
                                    )
                            )
                        }
                    }
                }
            }
        }
    }

    if (legendState.isSheetOpen) {
        CategoryLegendSheet(
            spec = CategoryRegistry.legendSpecFor(activeLegendContext),
            onDismiss = { legendState.dismissLegend() }
        )
    }
    }
}
