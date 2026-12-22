package com.example.domain

import com.example.data.db.EstimationDao
import com.example.data.db.EstimationStateEntity
import com.example.data.db.EstimationStatuses
import com.example.data.db.OperationReportEntity
import com.example.data.db.SupremeOnDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

data class EstimatedStorageSummary(
    val hourlyAppRows: Int = 0,
    val hourlyDeviceRows: Int = 0,
    val dailyRows: Int = 0,
    val trueBatteryAppRows: Int = 0,
    val trueBatteryDeviceRows: Int = 0,
    val profileRows: Int = 0,
    val reportRows: Int = 0,
    val minDate: String? = null,
    val maxDate: String? = null
) {
    val totalEstimatedRows: Int
        get() = hourlyAppRows + hourlyDeviceRows + dailyRows + trueBatteryAppRows + trueBatteryDeviceRows
}

class EstimationRepository(
    private val db: SupremeOnDatabase,
    private val estimationDao: EstimationDao = db.estimationDao()
) {
    private val maintenance = DatabaseMaintenanceCoordinator.forDatabase(db)

    val estimationStateFlow: Flow<EstimationStateEntity?> = estimationDao.observeEstimationState()
        .distinctUntilChanged()

    val estimationStatusFlow: Flow<EstimationStatus?> = combine(
        estimationDao.observeEstimationState(),
        estimationDao.observeAverageProfileConfidence()
    ) { state, avgConf ->
        if (state == null && avgConf <= 0.0) {
            null
        } else {
            EstimationStatus(
                status = state?.status ?: EstimationStatuses.IDLE,
                lastRunAtMs = state?.lastRunAtMs ?: 0L,
                appsProfiled = state?.appsProfiled ?: 0,
                rowsWritten = state?.rowsWritten ?: 0,
                avgConfidence = avgConf,
                lastTrigger = state?.lastTrigger.orEmpty(),
                lastError = state?.lastError
            )
        }
    }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    fun observeRecentReports(limit: Int = 50): Flow<List<OperationReportEntity>> =
        estimationDao.observeRecentOperationReports(limit)

    fun observeReportsByType(type: String, limit: Int = 50): Flow<List<OperationReportEntity>> =
        estimationDao.observeOperationReportsByType(type, limit)

    suspend fun saveOperationReport(report: OperationReportEntity): Long = withContext(Dispatchers.IO) {
        maintenance.withWriteAccess {
            estimationDao.saveOperationReportAndPrune(report, keep = 50)
        }
    }

    suspend fun getLatestReportByType(type: String): OperationReportEntity? = withContext(Dispatchers.IO) {
        estimationDao.getLatestReportByTypeSync(type)
    }

    suspend fun deleteAllEstimatedData(): Int = withContext(Dispatchers.IO) {
        maintenance.runExclusiveMaintenance("delete_all_estimated_data") {
            estimationDao.deleteAllEstimatedData()
        }
    }

    suspend fun deleteEstimatedDataInRange(startDate: String, endDate: String): Int = withContext(Dispatchers.IO) {
        maintenance.runExclusiveMaintenance("delete_estimated_range") {
            estimationDao.deleteEstimatedDataInRange(startDate, endDate)
        }
    }

    suspend fun getEstimatedStorageSummary(): EstimatedStorageSummary = withContext(Dispatchers.IO) {
        EstimatedStorageSummary(
            hourlyAppRows = estimationDao.countEstimatedHourlyApps(),
            hourlyDeviceRows = estimationDao.countEstimatedHourlyDevices(),
            dailyRows = estimationDao.countEstimatedDaily(),
            trueBatteryAppRows = estimationDao.countEstimatedTrueBatteryApps(),
            trueBatteryDeviceRows = estimationDao.countEstimatedTrueBatteryDevices(),
            profileRows = estimationDao.countAppProfiles(),
            reportRows = estimationDao.countOperationReports(),
            minDate = estimationDao.minEstimatedHourlyAppDate(),
            maxDate = estimationDao.maxEstimatedHourlyAppDate()
        )
    }
}
