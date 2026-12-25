package com.example

import android.app.Application
import android.content.Context
import com.example.data.db.SupremeOnDatabase
import com.example.data.prefs.SettingsStore
import com.example.domain.AggregationAndCleanupEngine
import com.example.domain.BackupAndExportManager
import com.example.domain.NetworkSessionRepository
import com.example.domain.TrueBatteryRepository
import com.example.monitoring.AdvancedNetworkMonitor
import com.example.monitoring.LiveTelemetryBus
import com.example.monitoring.NetworkAndUsageStatsReader
import com.example.monitoring.ShizukuTrueBatteryClient
import com.example.monitoring.TrueBatteryCollector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(private val appContext: Context) {
    val database: SupremeOnDatabase
        get() = SupremeOnDatabase.getInstance(appContext)

    val settingsStore: SettingsStore by lazy { SettingsStore(appContext) }
    val telemetryBus: LiveTelemetryBus by lazy { LiveTelemetryBus() }
    val networkAndUsageReader: NetworkAndUsageStatsReader by lazy { NetworkAndUsageStatsReader(appContext) }
    val networkSessionRepository: NetworkSessionRepository by lazy { NetworkSessionRepository(database) }
    val advancedNetworkMonitor: AdvancedNetworkMonitor by lazy {
        AdvancedNetworkMonitor(
            context = appContext,
            sessionRepository = networkSessionRepository,
            statsReader = networkAndUsageReader
        )
    }
    val shizukuClient: ShizukuTrueBatteryClient by lazy { ShizukuTrueBatteryClient(appContext) }

    val trueBatteryCollector: TrueBatteryCollector by lazy {
        TrueBatteryCollector(
            context = appContext,
            db = database,
            settingsStore = settingsStore,
            statsReader = networkAndUsageReader,
            shizukuClient = shizukuClient,
            telemetryBus = telemetryBus
        )
    }

    val trueBatteryRepository: TrueBatteryRepository by lazy {
        TrueBatteryRepository(database.trueBatteryDao())
    }

    val aggregationEngine: AggregationAndCleanupEngine by lazy {
        AggregationAndCleanupEngine(database, settingsStore)
    }

    val screenTimeRecoveryEngine: com.example.domain.ScreenTimeRecoveryEngine by lazy {
        com.example.domain.ScreenTimeRecoveryEngine(
            context = appContext,
            db = database,
            settingsStore = settingsStore,
            statsReader = networkAndUsageReader,
            aggregationEngine = aggregationEngine
        )
    }

    val screenTimeRepository: com.example.domain.ScreenTimeRepository by lazy {
        com.example.domain.ScreenTimeRepository(
            recoveredDao = database.recoveredScreenDao(),
            settingsStore = settingsStore
        )
    }

    val estimationRepository: com.example.domain.EstimationRepository by lazy {
        com.example.domain.EstimationRepository(
            db = database,
            estimationDao = database.estimationDao()
        )
    }

    val estimationCoordinator: com.example.domain.EstimationCoordinator by lazy {
        com.example.domain.EstimationCoordinator(
            db = database,
            settingsStore = settingsStore,
            estimationRepository = estimationRepository,
            osNetworkHistoryProvider = { startMs, endMs, targetHours ->
                networkAndUsageReader.readHistoricalHourlyNetworkBuckets(
                    startMs = startMs,
                    endMs = endMs,
                    targetHours = targetHours
                )
            }
        )
    }

    val effectiveUsageRepository: com.example.domain.EffectiveUsageRepository by lazy {
        com.example.domain.EffectiveUsageRepository(
            usageDao = database.usageDao(),
            estimationDao = database.estimationDao(),
            trueBatteryDao = database.trueBatteryDao(),
            screenTimeRepository = screenTimeRepository,
            recoveredScreenDao = database.recoveredScreenDao()
        )
    }

    val backupAndExportManager: BackupAndExportManager
        get() = BackupAndExportManager(
            context = appContext,
            db = database,
            settingsStore = settingsStore,
            telemetryBus = telemetryBus,
            advancedNetworkMonitor = advancedNetworkMonitor,
            onRestoreCompleted = { reason ->
                estimationCoordinator.requestRecalculation(reason = reason, forceFull = true)
            },
            onReconstructRecoveredAfterRestore = { reason, windowStartOverrideMs ->
                if (com.example.monitoring.PermissionChecker.hasUsageAccess(appContext)) {
                    screenTimeRecoveryEngine.runRecovery(
                        reason = reason,
                        windowStartOverrideMs = windowStartOverrideMs
                    )
                    true
                } else {
                    false
                }
            }
        )
}

class SupremeOnApplication : Application() {
    lateinit var container: AppContainer
        private set
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
        container.aggregationEngine.onMeasuredDataChanged = { reason ->
            container.estimationCoordinator.requestRecalculation(reason = reason)
        }
        container.screenTimeRecoveryEngine.onRecoveryCompleted = { reason ->
            container.estimationCoordinator.requestRecalculation(reason = reason)
        }
        appScope.launch {
            try {
                val settings = container.settingsStore.getCurrent()
                if (!settings.screenTimeRepairV6Done) {
                    container.database.recoveredScreenDao().deleteAllRecoveredDataOnly()
                    container.database.estimationDao().deleteAllEstimatedData()
                    container.screenTimeRecoveryEngine.runRecovery(reason = "v6_repair")
                    container.settingsStore.update { it.copy(screenTimeRepairV6Done = true) }
                }
            } catch (_: Exception) {
                // Leave flag false so the one-time repair retries on next launch
            }
            try {
                container.estimationCoordinator.checkStartupVersionAndWeeklySafety()
            } catch (_: Exception) {
            }
        }
    }
}
