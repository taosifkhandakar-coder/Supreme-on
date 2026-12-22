package com.example.domain

import com.example.data.db.RecoveredDailyScreenEntity
import com.example.data.db.RecoveredHourlyAppScreenEntity
import com.example.data.db.RecoveredHourlyDeviceScreenEntity
import com.example.data.db.RecoveredScreenDao
import com.example.data.prefs.SettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

enum class ScreenTimeDisplayMode(val key: String, val label: String, val shortLabel: String) {
    COMPLETE(
        key = "COMPLETE",
        label = "Complete (Measured Only)",
        shortLabel = "Complete"
    ),
    FULL(
        key = "FULL",
        label = "Full (Measured + Recovered)",
        shortLabel = "Full"
    );

    companion object {
        fun fromKey(key: String?): ScreenTimeDisplayMode =
            if (key.equals("FULL", ignoreCase = true)) FULL else COMPLETE
    }
}

/**
 * Mode-aware screen-time value carrying measured and recovered components separately so UI
 * switching between Complete and Full is instant with zero DB re-queries and zero mutation.
 */
data class ProvenanceDuration(
    val measuredMs: Long = 0L,
    val recoveredMs: Long = 0L
) {
    val hasRecovered: Boolean get() = recoveredMs > 0L
    val fullMs: Long get() = (measuredMs.coerceAtLeast(0L) + recoveredMs.coerceAtLeast(0L))

    fun displayMs(mode: ScreenTimeDisplayMode): Long = when (mode) {
        ScreenTimeDisplayMode.COMPLETE -> measuredMs.coerceAtLeast(0L)
        ScreenTimeDisplayMode.FULL -> fullMs
    }

    fun recoveredFraction(mode: ScreenTimeDisplayMode): Float = when (mode) {
        ScreenTimeDisplayMode.COMPLETE -> 0f
        ScreenTimeDisplayMode.FULL -> {
            val total = fullMs
            if (total <= 0L) 0f else (recoveredMs.coerceAtLeast(0L).toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }
    }
}

data class RecoveryOverviewSnapshot(
    val totalRecoveredAppMs: Long = 0L,
    val totalRecoveredDeviceScreenOnMs: Long = 0L,
    val conflictDaysCount: Int = 0
) {
    val hasAnyRecoveredData: Boolean
        get() = totalRecoveredAppMs > 0L || totalRecoveredDeviceScreenOnMs > 0L
}

/**
 * Central repository exposing screen-time display mode and separate recovered streams.
 * Measured battery mAh, energy, and drain rates NEVER pass through recovered additions.
 */
class ScreenTimeRepository(
    private val recoveredDao: RecoveredScreenDao,
    private val settingsStore: SettingsStore
) {
    val displayModeFlow: Flow<ScreenTimeDisplayMode> = settingsStore.settingsFlow
        .map { ScreenTimeDisplayMode.fromKey(it.screenTimeDisplayMode) }
        .distinctUntilChanged()

    val recoveryOverviewFlow: Flow<RecoveryOverviewSnapshot> = combine(
        recoveredDao.observeTotalRecoveredAppMs(),
        recoveredDao.observeTotalRecoveredDeviceScreenOnMs(),
        recoveredDao.observeConflictDaysCount()
    ) { appMs, devMs, conflicts ->
        RecoveryOverviewSnapshot(
            totalRecoveredAppMs = appMs,
            totalRecoveredDeviceScreenOnMs = devMs,
            conflictDaysCount = conflicts
        )
    }.distinctUntilChanged()

    fun observeRecoveredHourlyDeviceForDate(localDate: String): Flow<List<RecoveredHourlyDeviceScreenEntity>> =
        recoveredDao.observeRecoveredHourlyDeviceForDate(localDate)

    fun observeRecoveredHourlyAppsInRange(startDate: String, endDate: String): Flow<List<RecoveredHourlyAppScreenEntity>> =
        recoveredDao.observeRecoveredHourlyAppsInRange(startDate, endDate)

    fun observeRecoveredHourlyDeviceInRange(startDate: String, endDate: String): Flow<List<RecoveredHourlyDeviceScreenEntity>> =
        recoveredDao.observeRecoveredHourlyDeviceInRange(startDate, endDate)

    fun observeAllRecoveredHourlyApps(): Flow<List<RecoveredHourlyAppScreenEntity>> =
        recoveredDao.observeAllRecoveredHourlyApps()

    fun observeAllRecoveredHourlyDevice(): Flow<List<RecoveredHourlyDeviceScreenEntity>> =
        recoveredDao.observeAllRecoveredHourlyDevice()

    fun observeRecoveredHourlyAppsForPackage(pkg: String): Flow<List<RecoveredHourlyAppScreenEntity>> =
        recoveredDao.observeRecoveredHourlyAppsForPackage(pkg)

    fun observeAllRecoveredDaily(): Flow<List<RecoveredDailyScreenEntity>> =
        recoveredDao.observeAllRecoveredDaily()

    fun observeRecoveredDailyForDate(localDate: String): Flow<RecoveredDailyScreenEntity?> =
        recoveredDao.observeRecoveredDailyForDate(localDate)

    fun observeRecoveredDailyInRange(startDate: String, endDate: String): Flow<List<RecoveredDailyScreenEntity>> =
        recoveredDao.observeRecoveredDailyInRange(startDate, endDate)

    suspend fun setDisplayMode(mode: ScreenTimeDisplayMode) {
        settingsStore.update { it.copy(screenTimeDisplayMode = mode.key) }
    }
}
