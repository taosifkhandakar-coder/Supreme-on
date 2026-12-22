package com.example.domain

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

enum class DateRangePreset(val label: String) {
    TODAY("Today"),
    YESTERDAY("Yesterday"),
    THIS_WEEK("This Week"),
    LAST_7_DAYS("Last 7 Days"),
    LAST_30_DAYS("Last 30 Days"),
    THIS_MONTH("This Month"),
    LAST_MONTH("Last Month"),
    THIS_YEAR("This Year"),
    LIFETIME("Lifetime"),
    CUSTOM("Custom")
}

data class LocalDateRange(
    val startDate: String, // YYYY-MM-DD
    val endDate: String,   // YYYY-MM-DD
    val startEpochMs: Long,
    val endEpochMs: Long
)

data class HourSlice(
    val hourStartEpoch: Long,
    val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val hourOfDay: Int,
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

data class DaySlice(
    val dayStartEpoch: Long,
    val localDate: String,
    val year: Int,
    val month: Int,
    val dayOfMonth: Int,
    val startMs: Long,
    val endMs: Long
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

object TimeAndFormatUtils {
    private val dateFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd", Locale.US)
    }

    private val dateTimeFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("MMM dd, HH:mm:ss", Locale.US)
    }

    private val shortTimeFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("HH:mm:ss", Locale.US)
    }

    private val monthNameFormatter = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("MMMM", Locale.US)
    }

    fun formatLocalDate(epochMs: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val sdf = dateFormatter.get()!!
        sdf.timeZone = tz
        return sdf.format(Date(epochMs))
    }

    fun todayLocalDate(nowMs: Long = System.currentTimeMillis()): String = formatLocalDate(nowMs)

    fun formatDateTime(epochMs: Long): String {
        val sdf = dateTimeFormatter.get()!!
        sdf.timeZone = TimeZone.getDefault()
        return sdf.format(Date(epochMs))
    }

    fun formatClockTime(epochMs: Long): String {
        val sdf = shortTimeFormatter.get()!!
        sdf.timeZone = TimeZone.getDefault()
        return sdf.format(Date(epochMs))
    }

    fun monthName(month1To12: Int): String {
        val cal = Calendar.getInstance()
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.set(Calendar.MONTH, (month1To12 - 1).coerceIn(0, 11))
        return monthNameFormatter.get()!!.format(cal.time)
    }

    fun startOfLocalDay(epochMs: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        val cal = Calendar.getInstance(tz)
        cal.timeInMillis = epochMs
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun startOfLocalHour(epochMs: Long, tz: TimeZone = TimeZone.getDefault()): Long {
        val cal = Calendar.getInstance(tz)
        cal.timeInMillis = epochMs
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun parseLocalDateStartMs(localDate: String, tz: TimeZone = TimeZone.getDefault()): Long {
        return try {
            val parts = localDate.split("-")
            val cal = Calendar.getInstance(tz)
            cal.set(Calendar.YEAR, parts[0].toInt())
            cal.set(Calendar.MONTH, parts[1].toInt() - 1)
            cal.set(Calendar.DAY_OF_MONTH, parts[2].toInt())
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            cal.timeInMillis
        } catch (_: Exception) {
            startOfLocalDay(System.currentTimeMillis(), tz)
        }
    }

    fun parseLocalDateEndMs(localDate: String, tz: TimeZone = TimeZone.getDefault()): Long {
        val cal = Calendar.getInstance(tz)
        cal.timeInMillis = parseLocalDateStartMs(localDate, tz)
        cal.add(Calendar.DAY_OF_MONTH, 1)
        return cal.timeInMillis - 1L
    }

    /**
     * Splits an arbitrary [startMs, endMs] interval cleanly across local calendar hour & midnight
     * boundaries (including DST changes) so tomorrow's data never bleeds into today.
     */
    fun splitAcrossLocalHours(
        startMs: Long,
        endMs: Long,
        tz: TimeZone = TimeZone.getDefault()
    ): List<HourSlice> {
        if (endMs <= startMs) return emptyList()
        val result = mutableListOf<HourSlice>()
        var cursor = startMs
        val cal = Calendar.getInstance(tz)
        while (cursor < endMs) {
            cal.timeInMillis = cursor
            val year = cal.get(Calendar.YEAR)
            val month = cal.get(Calendar.MONTH) + 1
            val day = cal.get(Calendar.DAY_OF_MONTH)
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            val localDate = String.format(Locale.US, "%04d-%02d-%02d", year, month, day)

            val offsetWithinHourMs =
                cal.get(Calendar.MINUTE) * 60_000L +
                    cal.get(Calendar.SECOND) * 1_000L +
                    cal.get(Calendar.MILLISECOND)
            val hourStart = cursor - offsetWithinHourMs
            val candidateEpoch = hourStart + 3_600_000L
            cal.timeInMillis = hourStart
            cal.add(Calendar.HOUR_OF_DAY, 1)
            val calendarNextHour = cal.timeInMillis
            val nextHourStart = if (calendarNextHour in (cursor + 1L)..candidateEpoch) {
                calendarNextHour
            } else {
                candidateEpoch
            }
            val sliceEnd = minOf(endMs, nextHourStart)
            if (sliceEnd > cursor) {
                result.add(
                    HourSlice(
                        hourStartEpoch = hourStart,
                        localDate = localDate,
                        year = year,
                        month = month,
                        dayOfMonth = day,
                        hourOfDay = hour,
                        startMs = cursor,
                        endMs = sliceEnd
                    )
                )
            }
            cursor = if (nextHourStart > cursor) nextHourStart else cursor + 3_600_000L
        }
        return result
    }

    /**
     * Splits an arbitrary [startMs, endMs] interval across local calendar days (midnight boundaries).
     * Used by daily-aggregated telemetry such as True Battery Use (1 aggregate per app per day).
     */
    fun splitAcrossLocalDays(
        startMs: Long,
        endMs: Long,
        tz: TimeZone = TimeZone.getDefault()
    ): List<DaySlice> {
        if (endMs <= startMs) return emptyList()
        val result = mutableListOf<DaySlice>()
        var cursor = startMs
        val cal = Calendar.getInstance(tz)
        while (cursor < endMs) {
            cal.timeInMillis = cursor
            val year = cal.get(Calendar.YEAR)
            val month = cal.get(Calendar.MONTH) + 1
            val day = cal.get(Calendar.DAY_OF_MONTH)
            val localDate = String.format(Locale.US, "%04d-%02d-%02d", year, month, day)

            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val dayStart = cal.timeInMillis
            cal.add(Calendar.DAY_OF_MONTH, 1)
            val nextDayStart = cal.timeInMillis
            val sliceEnd = minOf(endMs, nextDayStart)
            if (sliceEnd > cursor) {
                result.add(
                    DaySlice(
                        dayStartEpoch = dayStart,
                        localDate = localDate,
                        year = year,
                        month = month,
                        dayOfMonth = day,
                        startMs = cursor,
                        endMs = sliceEnd
                    )
                )
            }
            cursor = if (nextDayStart > cursor) nextDayStart else cursor + 86_400_000L
        }
        return result
    }

    fun resolveDateRange(
        preset: DateRangePreset,
        customStartDate: String? = null,
        customEndDate: String? = null,
        installEpochMs: Long = 0L,
        nowMs: Long = System.currentTimeMillis()
    ): LocalDateRange {
        val tz = TimeZone.getDefault()
        val cal = Calendar.getInstance(tz)
        cal.timeInMillis = nowMs
        val today = formatLocalDate(nowMs, tz)
        val todayEnd = parseLocalDateEndMs(today, tz)

        val (startStr, endStr) = when (preset) {
            DateRangePreset.TODAY -> today to today
            DateRangePreset.YESTERDAY -> {
                cal.add(Calendar.DAY_OF_MONTH, -1)
                val y = formatLocalDate(cal.timeInMillis, tz)
                y to y
            }
            DateRangePreset.THIS_WEEK -> {
                cal.set(Calendar.DAY_OF_WEEK, cal.firstDayOfWeek)
                formatLocalDate(cal.timeInMillis, tz) to today
            }
            DateRangePreset.LAST_7_DAYS -> {
                cal.add(Calendar.DAY_OF_MONTH, -6)
                formatLocalDate(cal.timeInMillis, tz) to today
            }
            DateRangePreset.LAST_30_DAYS -> {
                cal.add(Calendar.DAY_OF_MONTH, -29)
                formatLocalDate(cal.timeInMillis, tz) to today
            }
            DateRangePreset.THIS_MONTH -> {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                formatLocalDate(cal.timeInMillis, tz) to today
            }
            DateRangePreset.LAST_MONTH -> {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.add(Calendar.MONTH, -1)
                val start = formatLocalDate(cal.timeInMillis, tz)
                cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                val end = formatLocalDate(cal.timeInMillis, tz)
                start to end
            }
            DateRangePreset.THIS_YEAR -> {
                cal.set(Calendar.DAY_OF_YEAR, 1)
                formatLocalDate(cal.timeInMillis, tz) to today
            }
            DateRangePreset.LIFETIME -> {
                val installDate = if (installEpochMs > 0L) formatLocalDate(installEpochMs, tz) else "2020-01-01"
                installDate to today
            }
            DateRangePreset.CUSTOM -> {
                val s = customStartDate?.takeIf { it.length == 10 } ?: today
                val e = customEndDate?.takeIf { it.length == 10 } ?: today
                if (s <= e) s to e else e to s
            }
        }

        val rawStartMs = parseLocalDateStartMs(startStr, tz)
        val clampedStartMs = if (installEpochMs > 0L && preset != DateRangePreset.CUSTOM) {
            maxOf(rawStartMs, startOfLocalDay(installEpochMs, tz))
        } else {
            rawStartMs
        }
        val endMs = minOf(parseLocalDateEndMs(endStr, tz), todayEnd)
        return LocalDateRange(
            startDate = startStr,
            endDate = endStr,
            startEpochMs = clampedStartMs,
            endEpochMs = maxOf(clampedStartMs, endMs)
        )
    }

    /** Second-level precision duration formatter: e.g. "1h 23m 55s", "4m 12s", "42s". */
    fun formatDurationSeconds(durationMs: Long): String {
        val totalSec = (durationMs.coerceAtLeast(0L)) / 1000L
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return when {
            hours > 0 -> "${hours}h ${minutes}m ${seconds}s"
            minutes > 0 -> "${minutes}m ${seconds}s"
            else -> "${seconds}s"
        }
    }

    /**
     * Floating timer duration formatter:
     * - Full (HH:MM:SS): always "HH:MM:SS"
     * - Hybrid (compact = true): "+MM:SS" below 1 hour, "H:MM" at or above 1 hour
     */
    fun formatFloatingTimerDuration(durationMs: Long, compact: Boolean): String {
        val totalSec = (durationMs.coerceAtLeast(0L)) / 1000L
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (!compact) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else if (hours > 0L) {
            String.format(Locale.US, "%d:%02d", hours, minutes)
        } else {
            String.format(Locale.US, "+%02d:%02d", minutes, seconds)
        }
    }

    /** Compact remaining-time formatter for dashboards & overlays (e.g. "6h 42m", "48m"). */
    fun formatRemainingHoursMinutes(durationMs: Long?): String {
        if (durationMs == null || durationMs <= 0L) return "—"
        val totalMin = (durationMs / 60_000L).coerceAtLeast(1L)
        val hours = totalMin / 60L
        val minutes = totalMin % 60L
        return if (hours > 0L) "${hours}h ${minutes}m" else "${minutes}m"
    }

    fun formatBytes(bytes: Long?): String {
        if (bytes == null) return "Unavailable"
        val absB = abs(bytes).toDouble()
        return when {
            absB >= 1_073_741_824.0 -> String.format(Locale.US, "%.2f GB", bytes / 1_073_741_824.0)
            absB >= 1_048_576.0 -> String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)
            absB >= 1_024.0 -> String.format(Locale.US, "%.1f KB", bytes / 1_024.0)
            else -> "$bytes B"
        }
    }

    fun formatMah(mah: Double?): String =
        if (mah == null || mah.isNaN() || mah.isInfinite()) "Unavailable"
        else String.format(Locale.US, "%.1f mAh", mah)

    fun formatEnergyJ(joules: Double?): String =
        if (joules == null || joules.isNaN() || joules.isInfinite()) "Unavailable"
        else if (abs(joules) >= 1000.0) String.format(Locale.US, "%.2f kJ", joules / 1000.0)
        else String.format(Locale.US, "%.0f J", joules)

    fun formatPowerW(watts: Double?): String =
        if (watts == null || watts.isNaN() || watts.isInfinite()) "Unavailable"
        else String.format(Locale.US, "%.2f W", watts)

    fun currentMaToMahPerSec(ma: Double): Double = ma / 3600.0

    fun formatCurrentPerSecValue(ma: Double): String {
        val perSec = currentMaToMahPerSec(ma)
        val normalized = if (abs(perSec) < 0.0005) 0.0 else perSec
        return String.format(Locale.US, "%.3f", normalized)
    }

    fun formatCurrentMa(ma: Double?): String =
        if (ma == null || ma.isNaN() || ma.isInfinite()) "Unavailable"
        else "${formatCurrentPerSecValue(ma)} mAh"

    fun formatMahPerHour(rate: Double?): String =
        if (rate == null || rate.isNaN() || rate.isInfinite()) "—"
        else String.format(Locale.US, "%.0f mAh/h", rate)

    fun formatMahWithBatteryPct(mah: Double?, capacityMah: Double?): String {
        if (mah == null || mah.isNaN() || mah.isInfinite()) return "Unavailable"
        val mahText = String.format(Locale.US, "%.0f mAh", mah)
        if (capacityMah == null || capacityMah <= 0.0 || capacityMah.isNaN() || capacityMah.isInfinite()) {
            return mahText
        }
        val pct = (mah / capacityMah) * 100.0
        return String.format(Locale.US, "%s (%.1f%%)", mahText, pct)
    }

    fun formatPctPerHour(rate: Double?): String =
        if (rate == null || rate.isNaN() || rate.isInfinite()) "—"
        else String.format(Locale.US, "%.1f %%/h", rate)

    fun formatEnergyWh(joules: Double?): String =
        if (joules == null || joules.isNaN() || joules.isInfinite()) "Unavailable"
        else String.format(Locale.US, "%.2f Wh", joules / 3600.0)

    fun formatSignedMah(mah: Double?, isPositive: Boolean): String {
        if (mah == null || mah.isNaN() || mah.isInfinite()) return "Unavailable"
        val sign = if (isPositive) "+" else "-"
        return String.format(Locale.US, "%s%.1f mAh", sign, abs(mah))
    }
}
